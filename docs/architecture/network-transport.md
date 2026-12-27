# Network transport and service selection

A transport chooses the route. A full Monero RPC node or a light
wallet server (LWS) handles requests at the destination. Both backends
use the same transport policy. The **Network & Nodes** editor and
onboarding's `ProxySettings` share the `NetworkSettings` controls.

## Choose a route

| Mode | Endpoint ANONERO uses | Allowed destination |
| --- | --- | --- |
| `EMBEDDED_TOR` (default) | SOCKS5 listener from the embedded Tor runtime | `.onion` |
| `ORBOT` | Orbot's local SOCKS5 listener | `.onion` |
| `INVIZIBLE_TOR` | InviZible Pro's local Tor listener | `.onion` |
| `I2PD` | Local i2pd SOCKS5 tunnel | `.i2p` |
| `INVIZIBLE_I2P` | InviZible Pro's local I2P listener | `.i2p` |
| `I2P_JAVA` | SOCKS client tunnel in I2P for Android | `.i2p` |
| `SYSTEM_VPN` | Android's active VPN, with the wallet proxy cleared | Clearnet |
| `CUSTOM_PROXY` | User-specified SOCKS5 proxy, possibly remote | Explicitly selected network |

The same destination rules apply to full node RPC and LWS. The custom
proxy network must match the service. Clearnet requires TLS except for
direct loopback in system VPN mode. A remote custom SOCKS5 proxy always
requires TLS, even for an onion or I2P destination. A loopback address
reached through SOCKS can refer to the proxy machine.

### What each participant can observe

| Participant | Information available or potentially linkable |
| --- | --- |
| Local network or internet provider | Connection to a relay, proxy or VPN, traffic size and timing. A remote SOCKS5 handshake can expose the requested host. |
| Embedded Tor (kmp-tor) or external Tor provider | The local client handles destinations. A guard sees the connecting IP. An onion service can correlate requests by timing. |
| i2pd, InviZible Pro or I2P for Android | The local router handles tunnel destinations. The service can link repeated sessions. External providers manage their own logs and tunnels. |
| VPN operator | Client IP, destinations, timing and potentially DNS. Android's VPN indicator cannot prove that the wallet is included. |
| Custom SOCKS5 operator | Client address and requested destination. SOCKS5 provides no payload encryption. TLS still leaves connection metadata visible. |
| Full node (RPC) | Sync requests, broadcast transactions and timing. The wallet scans locally without giving the node its private view key. |
| Light wallet server | Public address, private view key, incoming payments, scan requests, decoy queries and submitted transactions. This exposure persists across route changes. |

These observations can overlap if one operator runs several services.
See the [threat model](../security/threat-model.md#network-anonymity-and-remote-services)
for consent, TLS and recovery boundaries.

### Configure an external provider

Start the provider separately. Enter its SOCKS5 host and port in **Network
& Nodes**, select a compatible service and apply the configuration. The editor
keeps drafts per mode so selecting a different provider cannot silently reuse
the previous endpoint, and states that the port must be an unauthenticated
SOCKS5 listener, not HTTP, SAM or control. External Tor and I2P providers
require loopback. A custom proxy can also use a remote numeric address. The
editor expects a port between 1 and 65535 and does not accept proxy
credentials.

For **I2P Java**, start the router in I2P for Android and create a SOCKS
client tunnel in I2PTunnel. Bind the tunnel to `127.0.0.1` and copy the port
shown by the tunnel into ANONERO. The SAM and I2CP ports speak different
protocols. ANONERO checks for one of the recognized Android packages and
then checks the listener separately. An installed app can have a stopped
router or a missing tunnel.

If an external provider is unavailable, the wallet stays offline. Restart
the provider and reapply the settings. ANONERO does not start external apps
or switch to a different route on failure.

## Follow a connection

The handler authorizes one configuration for one wallet session. A
reachable proxy alone cannot authorize transmission of a view key.

```mermaid
flowchart TD
    Start[Authenticated wallet and profile] --> Check{Valid policy and destination?}
    Check -->|No| Offline[Keep wallet offline]
    Check -->|Yes| Mode{Selected route}
    Mode -->|System VPN| VPN[Require VPN and loss callback]
    Mode -->|Tor, I2P or custom| SOCKS[Acquire SOCKS5 endpoint]
    VPN --> Current{Route and session still current?}
    SOCKS --> Current
    Current -->|No| Offline
    Current -->|Yes| Bind[Apply route to manager and live wallet]
    Bind --> Backend{Backend}
    Backend -->|Full node| RPC[Initialize RPC and apply daemon trust]
    Backend -->|LWS| LWS[Check consent and untrusted login]
    RPC --> Ready{Binding valid after initialization?}
    LWS --> Ready
    Ready -->|Yes| Sync[Start refresh]
    Ready -->|No| Offline
    Sync -->|Authorization lost| Offline
```

| Decision | Source |
| --- | --- |
| Stored configuration, proxy syntax and route identity | [app/src/main/java/dev/uhden/network/TransportModels.kt](../../app/src/main/java/dev/uhden/network/TransportModels.kt) |
| Full node validation and ranking | [app/src/main/java/dev/uhden/network/NodeSelectionPolicy.kt](../../app/src/main/java/dev/uhden/network/NodeSelectionPolicy.kt) |
| Light wallet settings, host validation and consent | [app/src/main/java/dev/uhden/util/PrivacySettings.kt](../../app/src/main/java/dev/uhden/util/PrivacySettings.kt) |
| Provider acquisition and VPN monitoring | [app/src/main/java/dev/uhden/network/TransportController.kt](../../app/src/main/java/dev/uhden/network/TransportController.kt) |
| Embedded Tor lifecycle | [app/src/main/java/dev/uhden/services/TorService.kt](../../app/src/main/java/dev/uhden/services/TorService.kt) |
| Wallet authorization and reconnects | [app/src/main/java/dev/uhden/services/AnonWalletHandler.kt](../../app/src/main/java/dev/uhden/services/AnonWalletHandler.kt) |

### Load the profile and destination

`TransportConfig` reads `anonPref` for the active profile. MAIN keeps
legacy preference names. DECOY uses separate `decoyNetwork*` keys and
starts with embedded Tor. Each profile has its own active RPC endpoint.
The saved catalog is shared.

Only a MAIN profile with all modern transport keys absent can migrate
the old proxy settings. Tor disabled with a nonempty host and a valid
port selects custom proxy mode. Otherwise migration selects embedded
Tor. The migrated endpoint must pass validation. Corrupt types,
unknown modes and incomplete custom routes block acquisition. Reapply
the complete settings in the editor.

`NodeSelectionPolicy` checks the full RPC host, port, destination network
and Monero chain. The editor accepts an optional scheme. The stored host
cannot include a scheme, path, user information or trailing dot. Unqualified
clearnet input defaults to HTTPS. Host normalization lowercases names
independently of locale and maps `localhost` to `127.0.0.1`. Numeric
lookalikes such as `0x7f.0.0.1` fail validation.

### Authorize and apply the endpoint

`TransportController.authorize` acquires an endpoint for the current
configuration generation. Embedded Tor waits up to 60 seconds for a
loopback listener with a valid port. External proxies receive a bounded
SOCKS5 probe offering no authentication. It closes without sending a
destination. The parser checks numeric literals without DNS, limits
input to 47 characters including brackets and rejects scoped IPv6.
I2P Java package presence is checked again on reconnect.

System VPN requires an active default VPN and a registered loss
callback. Failed registration or capability lookup denies the direct
route. Registration can retry on a subsequent authorization attempt.
A new process must register again.

Cancellation during acquisition invalidates the authorization generation,
releases the provider and clears the endpoint. Timeout or failure stops
embedded Tor. Canceled revalidation also invalidates the route.

The handler rechecks the wallet, profile and authorization. It sets
`socks5://host:port` on both `WalletManager` and the live `Wallet`,
using brackets around IPv6 addresses. System VPN clears both proxies.
On partial failure, the handler attempts to restore both settings. A
failed rollback keeps the wallet offline until reopened. The transport
lock protects the applied route and embedded recovery state.

The handler initializes the selected backend and applies its trust
policy. Before starting refresh it checks the binding again. If the
route fails, it clears applied and recovery state, pauses refresh,
marks the wallet offline, clears daemon trust and discards transient
sync state. Startup failure also stops embedded Tor. An offline signer
stays offline with daemon trust disabled.

## Full nodes and light wallet servers

### Full RPC node

Automatic selection and preference for trusted nodes default to off.
New and restored nodes start without the catalog trust label. When
automatic selection is enabled, it keeps a compatible current node. Otherwise it applies the optional trusted-node preference,
then sorts by name, host and port. Add nodes manually. The wallet learns
availability through its RPC connection without contacting every candidate
or querying a public directory.

The catalog's trusted flag affects ordering. Independently, the handler sets
wallet2's trusted-daemon flag for full RPC connections. This matters for
operations such as key-image import. Review those callers before changing
the flag. A remote operator can still misreport chain state or record
requests. Choose the operator accordingly.

### Light wallet server

An LWS receives the public address and private view key. Its operator can
observe incoming payments and their timing. `LwsConfig` stores separate
settings for MAIN and DECOY. MAIN retains its legacy preferences. DECOY
starts disabled. Enabling LWS or changing the host, port or TLS setting of
an enabled server requires consent. Using one operator for both profiles
can still link them. Older app versions with shared settings lack this
separation.

`LwsConfig.validate` checks the host and port. The host can be a DNS name,
an onion or I2P name, a strict IPv4 literal, or a strict IPv6 literal with or
without brackets. IPv6 is stored normalized without brackets and bracketed in
`LwsConfig.address`. `localhost` normalizes to `127.0.0.1`. `validateHost`
rejects outer/inner whitespace, malformed brackets, zones and numeric
lookalikes. An all-numeric host that is not a valid IPv4 literal is rejected
before any resolver sees it. `validateTransport` rejects an invalid
`TransportConfig`, enforces the [destination network](#choose-a-route), and
requires TLS for clearnet (except system VPN loopback) and for any non-loopback
`CUSTOM_PROXY`. Through SOCKS even a loopback address refers to the proxy
side. A DNS name beginning with `127.` does not qualify for the loopback
exemption.

The handler uses the same wallet2 proxy for LWS and RPC. The
[HTTPS patch](../../external-libs/patches/0008-enforce-tls-for-https-daemon-address.patch)
requires TLS for an HTTPS daemon address to prevent a cleartext retry.
`loginToUntrustedLws` maintains the untrusted daemon policy across login.
A rejected login leaves the wallet offline without switching operators or
backends. The patch covers `WalletImpl::doInit`. Upstream
`WalletManagerImpl::setDaemonAddress` uses its own autodetect HTTP client, so
keep manager-level RPC off these paths until the native patch covers this
client and device checks pass on both ABIs.

`AnonWalletHandler.saveLwsSettings` serializes consent with initialization
and reconnects, compares the saved profile, verifies the typed baseline and
approved server, and pauses an active backend before switching. Disabling
preserves the prior endpoint fields. Re-enabling requires approval.
The editor rejects invalid ports without selecting a default. A failed
preference commit triggers a disable attempt and reports failure. If both
writes fail, disk state is uncertain. Verify settings before reopening. An
enabled record missing its explicit host, port or TLS flag loads disabled.
A wrong-typed value also clears the loaded host. Editor defaults cannot
authorize an endpoint.

The two backends share the wallet file. Restart the wallet after enabling
or disabling LWS or changing the server. A transport change can reapply
an active LWS configuration. If the wallet is still in light mode after
LWS was disabled, restart before using full RPC.

## Changes, failures and recovery

- **Saved settings.** The editor serializes configuration changes for the
  active profile. A preference-only change can retain an available provider
  and route identity ignores those preferences. A failed preferences commit
  can still change in-memory values. Restore the captured profile's network
  settings, preserve unrelated keys and invalidate the authorization.
- **Provider replacement.** Release the previous provider on a route change.
  Discard obsolete results from suspended acquisitions. A generation check
  cannot revoke an endpoint already handed to native code or prove an old
  socket has closed.
- **Reconnect pacing and revalidation.** Wallet listener reconnects are
  serialized through the handler's wallet network lock with bounded exponential
  backoff (5 seconds up to 60 seconds), reset only after consecutive healthy
  refreshes. Before reusing an external SOCKS route, the controller probes the
  provider again. A failed probe invalidates the authorization, clears the
  route and requires fresh authorization. Embedded Tor and system-VPN routes
  recheck their live generation/VPN state. Failed authorization or reconnect
  leaves the wallet offline with daemon trust cleared.
- **Embedded Tor.** `TorService` starts only after PIN/profile authentication and
  serializes start/stop actions through one ordered consumer. Each run has a
  token. Stop, dispose and unexpected daemon-off transitions rotate it and clear
  the cached SOCKS endpoint, so a late listener callback cannot republish an old
  port. Stop waits for the runtime to confirm the daemon is off and fails closed
  on timeout or action failure. Wipe relies on that confirmation before removing
  Tor directories. A synchronous start failure abandons the run, keeps the
  daemon-may-be-running guard set and queues a confirmed stop so a partial start
  is not assumed off. An unexpected stop retries while the runtime is still
  wanted. The in-memory Tor event log is a bounded list state cleared on start,
  stop, dispose, profile change and wipe (and when locking UI), so earlier
  sessions cannot repopulate a log sheet.
  External modes do not invoke the embedded runtime when it was never started.
  When a new endpoint appears, the handler reauthorizes and reapplies it only for
  the captured current wallet, profile, transport and LWS snapshot. Any change
  or failure leaves the wallet paused and offline. There is no pre-unlock Tor
  bootstrap or blocking splash wait.
- **VPN loss.** The controller checks `TRANSPORT_VPN` on the active network.
  Losing it invalidates authorization and pauses refresh. Recovery requires
  authorization again. Android per-app exclusions, bypass rules and routing
  races can affect sockets and DNS even when the capability is present.

## Check the limits of the policy

Use `TransportPolicyTest`, `NodeSelectionPolicyTest` and `LwsConfigTest` for
input rules and selection. Check profile isolation with
`LwsProfileIsolationTest`. On devices, exercise provider loss during login,
overlapping route changes, invalid certificates, VPN exclusions, listener
restart and delayed callbacks after switching wallets. Use controlled
endpoints and synthetic wallet data. Include both startup and reconnection
when inspecting traffic.

Transport settings, active RPC endpoint credentials and LWS settings belong
to each profile. Both profiles share the saved node catalog, logs, cache and persistent
Tor directories. A profile switch releases the route and stops embedded
Tor before the next profile starts. External providers
control their own state and cannot be restarted by the app. Separate accounts
or subaddresses share a wallet and synchronization context. The app provides
no per-wallet Tor circuit isolation guarantee. See the
[security model](../security/threat-model.md) and [JNI contract](jni-boundary.md)
for related limits.

## Bridges and circuit separation

Embedded Tor requests an automatic SOCKS port. The app does not configure
bridge lines or launch a pluggable transport helper. A provider configured
outside the app controls its own bridge settings. Before adding an embedded
helper, review its executable provenance, endpoint storage, DNS and bootstrap
traffic, and behavior on helper death. Fail closed without retrying a direct
route. Do not put bridge addresses in diagnostics.

A separate SOCKS port or a new connection alone cannot establish isolation.
Before claiming per-profile circuits, verify that each wallet2 and LWS path
can carry distinct ephemeral isolation credentials through the selected
provider. Use controlled endpoints and inspect circuit reuse across reconnects
and profile changes without recording wallet identifiers.

## Native LWS route checks

The [wire adapter](light-wallet-server.md) uses wallet2's existing HTTP
client and the [selected route](#choose-a-route).

Before and after login, compare the wallet and manager proxy strings with
the authorized endpoint, the saved profile and exact URL. Monero's SOCKS
connector parses literal addresses locally and passes hostnames to the
proxy. Skip WalletImpl's locality and full-node sync probes for light
sessions. A rejected proxy installs a failing connector and returns failure.
Endpoint changes must invalidate scan and fee authorization. Never turn off
certificate validation if the Android OpenSSL trust store is unavailable.
Provider routing, bridge use, DNS behavior, VPN inclusion and the interval
between network loss and socket closure require live observation.
