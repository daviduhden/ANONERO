# Network transport and service selection

A transport chooses the route. A full Monero RPC node or a light
wallet server (LWS) handles requests at the destination. Both backends
use the same transport policy.

This reference describes the **2.5.2 source**. For the published
[2.4.0 release](../reference/release-history.md), follow the
[node](../user/networking.md) and [LWS](../user/light-wallet-server.md)
guides. Check these differences when evaluating upgrades.

| Decision | Version 2.4.0 | 2.5.2 |
| --- | --- | --- |
| RPC daemon trust | Enabled on connection to a full node | Disabled during initialization, reconnect and [key image import](#full-rpc-node). |
| Incomplete LWS settings | Can load as disabled and permit a saved RPC node | [Session loading](#light-wallet-server) blocks both backends until an explicit choice. |
| Profile reuse | A surviving approval may authorize an earlier server for a different wallet | [Provisioning](overview.md#creating-a-new-profile) clears the profile's earlier LWS settings. |
| Restore of a compatible legacy node | May restore an active node and RPC credentials | Optional [catalog candidates](#full-rpc-node) without credentials. Later automatic selection can still connect. |

Transport readiness, wallet connectivity and scan progress are
separate states. A successful provider check cannot establish which
operator received traffic or whether the wallet is synchronized.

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
| Full node (RPC) | Sync requests, RPC login if configured, submissions and timing. Spent-status queries can link key images. The wallet scans locally without sending its private view key. |
| Light wallet server | Public address, private view key, incoming payments, scan requests, decoy queries and submitted transactions. Disclosure can occur before a login fails. |

These observations can overlap if one operator runs several services.
See the [threat model](../security/threat-model.md#network-anonymity-and-remote-services)
for consent, TLS and recovery boundaries.

### Configure an external provider

The **Network & Nodes** editor and onboarding's `ProxySettings` share
the `NetworkSettings` controls. `TransportDraft` keeps separate host
and port inputs for each mode. A new or invalid custom route requires
a destination choice. The saved transport remains visible while edits
are pending. **Apply** can reconnect an open wallet. Onboarding can
save a route before there is a wallet to connect.

External Tor and I2P providers require a loopback SOCKS5 listener.
A custom proxy can also use a remote numeric address. All require
an unauthenticated SOCKS5 port from 1 through 65535. HTTP, SAM and
control ports use different protocols.

For **I2P Java**, start the router in I2P for Android and create a SOCKS
client tunnel in I2PTunnel. Bind the tunnel to `127.0.0.1` and copy the port
shown by the tunnel into ANONERO. The SAM and I2CP ports speak different
protocols. ANONERO checks for one of the recognized Android packages and
then checks the listener separately. An installed app can have a stopped
router or a missing tunnel. The optional download link opens a
separate browser after confirmation. The wallet cannot select that
browser's route.

ANONERO does not start an external provider. A failed acquisition or
revalidation leaves the wallet offline. Restart the provider and
reapply the intended settings. The app does not continuously probe a
SOCKS listener or verify the identity of the software behind it.

## Follow a connection

The handler authorizes one configuration for one wallet session. A
reachable proxy alone cannot authorize transmission of a view key.

```mermaid
flowchart TD
    Start[Authenticated wallet and profile] --> Consent{Intact backend choice?}
    Consent -->|No| Offline[Keep wallet offline]
    Consent -->|Yes| Check{Valid route and nonempty host?}
    Check -->|No| Offline
    Check -->|Yes| Mode{Selected route}
    Mode -->|System VPN| VPN[Require VPN and loss callback]
    Mode -->|Tor, I2P or custom| SOCKS[Acquire SOCKS5 endpoint]
    VPN --> Current{Route and session still current?}
    SOCKS --> Current
    Current -->|No| Offline
    Current -->|Yes| Bind[Apply route to manager and live wallet]
    Bind --> Backend{Backend}
    Backend -->|Full node| Node{Compatible node chosen?}
    Node -->|No| Offline
    Node -->|Yes| RPC[Initialize RPC with trust disabled]
    Backend -->|LWS| LWS[Check consent and untrusted login]
    RPC --> Ready{Binding valid after initialization?}
    LWS --> Ready
    Ready -->|Yes| Sync[Start refresh]
    Ready -->|No| Offline
    Sync -->|Authorization lost| Offline
```

Startup checks an enabled LWS endpoint before acquiring the route.
With LWS disabled and a blank RPC host, startup skips acquisition.
With a nonempty RPC host, startup can start Tor or probe a proxy
**before** checking the RPC node and considering a replacement.
Rejecting a node therefore does not imply that the provider was
never contacted. The diagram shows the 2.5.2 trust settings.

| Decision | Source |
| --- | --- |
| Stored configuration, proxy syntax and route identity | [app/src/main/java/dev/uhden/network/TransportModels.kt](../../app/src/main/java/dev/uhden/network/TransportModels.kt) |
| Full node validation and ranking | [app/src/main/java/dev/uhden/network/NodeSelectionPolicy.kt](../../app/src/main/java/dev/uhden/network/NodeSelectionPolicy.kt) |
| Light wallet settings, host validation and consent | [app/src/main/java/dev/uhden/util/PrivacySettings.kt](../../app/src/main/java/dev/uhden/util/PrivacySettings.kt) |
| Provider acquisition and VPN monitoring | [app/src/main/java/dev/uhden/network/TransportController.kt](../../app/src/main/java/dev/uhden/network/TransportController.kt) |
| Embedded Tor lifecycle | [app/src/main/java/dev/uhden/services/TorService.kt](../../app/src/main/java/dev/uhden/services/TorService.kt) |
| Wallet authorization and reconnects | [app/src/main/java/dev/uhden/services/AnonWalletHandler.kt](../../app/src/main/java/dev/uhden/services/AnonWalletHandler.kt) |
| Saved mode, pending changes and repair | [app/src/main/java/dev/uhden/ui/home/settings/NetworkEditorState.kt](../../app/src/main/java/dev/uhden/ui/home/settings/NetworkEditorState.kt) |
| One-time RPC approval | [app/src/main/java/dev/uhden/services/KeyImageApproval.kt](../../app/src/main/java/dev/uhden/services/KeyImageApproval.kt) |

### Load the profile and destination

`TransportConfig` reads `anonPref` for the active profile. MAIN keeps
legacy preference names. DECOY uses separate `decoyNetwork*` keys and
starts with embedded Tor. Each profile has its own active RPC endpoint.
The saved catalog is shared.

Only a MAIN profile with all modern transport keys absent can migrate
the old proxy settings. Tor disabled with a nonempty host and a valid
port selects custom proxy mode. Otherwise migration selects embedded
Tor. The migrated endpoint must pass validation. Corrupt types,
unknown modes and missing destination network values in modern
records block acquisition. DECOY can load its node-selection flags
alone with the embedded default. Reapply a complete route in the
editor to replace a blocked configuration.

`NodeSelectionPolicy` checks the full RPC host, port, destination network
and Monero chain. The editor accepts an optional scheme. The stored host
cannot include a scheme, path, user information or trailing dot. Unqualified
non-loopback clearnet input defaults to HTTPS. The parser lowercases names
independently of locale and maps `localhost` to `127.0.0.1`. Numeric
lookalikes such as `0x7f.0.0.1` fail validation.

### Authorize and apply the endpoint

`TransportController.authorize` acquires an endpoint for the current
configuration generation. Embedded Tor waits up to 60 seconds for a
loopback listener with a valid port. External proxies receive a bounded
SOCKS5 probe offering no authentication. The connect and socket read
timeouts are each three seconds. The probe closes without sending a
destination. The parser checks numeric literals without DNS, limits
input to 47 characters including brackets and rejects scoped IPv6.
I2P Java package presence is checked again on reconnect.

System VPN requires an active default VPN and a registered loss callback.
Before publishing a direct route, the controller binds the process to
that network. This covers new wallet2 sockets and name lookups outside
the JVM. The active VPN, process binding and authorization must refer
to the same network on reuse. Failed registration, binding or readback
denies the direct route. A later authorization can retry.

Cancellation during acquisition invalidates the authorization generation,
releases the provider and clears the endpoint. A timeout or failed Tor
acquisition requests a stop. Canceled revalidation invalidates the route.

The handler rechecks the wallet, profile and authorization. It sets
`socks5://host:port` on both `WalletManager` and the live `Wallet`,
using brackets around IPv6 addresses. System VPN clears both proxies
for an online session. If applying an online route fails partway
through, `applyEndpoint` tries to restore both proxy settings.
The transport lock protects the applied route and embedded recovery
state. On failed rollback, 2.4.0 attempts to pause refresh and set
offline mode. The 2.5.2 source also records a session fault
and requires a fresh authenticated open.

Startup with no endpoint takes a separate path.
[WalletManager.setDaemon(null)](../../app/src/main/java/dev/uhden/model/WalletManager.kt)
clears the address and credentials in Kotlin and invokes
`clearDaemonAuthorizationJ`, which atomically revokes manager-level
RPC and DNS exports without a blocking `setDaemonAddressJ`; that
authorization is granted only for a plaintext clearnet RPC endpoint.
The native manager's internal address is not rewritten, so
former-endpoint traffic still requires device verification. The handler
checks the manager and wallet proxy clears in sequence. An error aborts
startup without restoring a previous route. The wallet receives an
empty address at initialization. Never use manager-level RPC as an
offline connectivity check.

The handler initializes the selected backend and applies its trust
policy. Before starting refresh it checks the binding again. If the
route fails, it clears the applied authorization, marks the wallet
offline and discards transient sync state. Native revocation attempts
to take the wallet offline, pause refresh and clear daemon trust.
A failed control operation faults the session. A transient Tor
restart may retain a recovery snapshot. Startup failure requests
Tor shutdown if the selected mode uses embedded Tor.

## Full nodes and light wallet servers

### Full RPC node

Automatic selection and preference for trusted nodes default to off.
New and restored nodes have no catalog trust label. A restore can add
untrusted candidates to the shared catalog after the wallet is bound.
The current restore path clears active endpoint choices. A 2.4.0
restore can retain a compatible legacy v1 node as active.

| Event | Node selection |
| --- | --- |
| Startup with LWS off and no RPC host | Leave the wallet offline without acquiring a route. |
| Startup with a saved RPC host | Keep a compatible endpoint. If incompatible, select a compatible catalog entry only when automatic selection is on. |
| Save a selection preference | Store the change separately from the transport. A preference change alone does not initiate a connection. |
| Apply a route in full-node mode | With automatic selection on, prefer a compatible current catalog record, then rank compatible entries. With it off, require a compatible active record or stay offline. |
| Explicit node choice | Validate the chain, network, host, port and TLS policy before connecting. |

**Apply** can connect a wallet that started with no host when automatic
selection is on. Leaving a node blank does not enforce device isolation.
Ranking uses the optional trusted label, then name, host and port.
It does not measure latency or contact every candidate.

The catalog label has no authority over wallet2. Patch
[0011](../../external-libs/patches/0011-lws-client.patch) initializes
both backends with daemon trust disabled and removes the automatic
local-address trust decision. JNI rejects initialization if trust is
still set. An operator can still misreport chain state or log requests.

During key image import, the scanner displays the RPC URL without
credentials. `KeyImageApproval` checks the account, wallet, profile,
authorization, endpoint and proxy binding for one approved import.
Under the wallet network lock, the importer verifies untrusted state
before the call and in `finally`. Failed reset faults the session and
triggers route revocation. Patch
[0014](../../external-libs/patches/0014-approved-key-image-import.patch)
requires an exact match to the native RPC URL for this import. It
leaves the wallet-wide trust flag off and checks offline state at both
RPCs. A request already in flight can still reach the approved node.
Native init and LWS login reset trust and offline state on failure.
Height readbacks use checked JNI wrappers that distinguish a failed
read (`-1`) from a valid zero scan height.

### Light wallet server

An LWS receives the public address and private view key. Its operator can
observe incoming payments and their timing. `LwsConfig` stores separate
settings for MAIN and DECOY. MAIN retains its legacy preference names.
A fresh profile starts with LWS disabled. Enabling LWS or changing
the host, port or TLS choice of an enabled server requires consent.
Using one operator can link the profiles. In **2.4.0**, an intact
approval left in a reused profile can also apply to another wallet.
See [profile creation](overview.md#creating-a-new-profile) for the
development reset and [recovery precautions](../user/light-wallet-server.md#if-this-installation-held-another-wallet)
before connecting.

`LwsConfig.load` returns editable fields. `loadForSession` evaluates
a single profile preference snapshot before the handler chooses a
backend. Neither a blank editor nor a failed read grants consent.

| Stored profile settings | Session decision |
| --- | --- |
| No LWS keys | LWS starts off. Apply the full-node rules above. |
| Four typed fields and an explicit disabled flag | LWS stays off. Retain the saved endpoint for editing. |
| Four typed fields and an enabled flag | Require a valid canonical host and port, then compatible transport and TLS policy. |
| Partial record, wrong type or invalid enabled endpoint | Block both backends. Save with LWS off or review and approve the endpoint again. |

This distinction cannot detect replacement of a complete, internally
consistent record, or tell deletion of all four keys from first use.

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
keep manager-level RPC off these paths. JNI now gates manager-level RPC and
DNS exports behind an atomic authorization enabled only for a plaintext
clearnet RPC endpoint and cleared on lock, route revocation, fault, wipe,
close, reset or `setDaemon(null)`, pending device traffic checks on both
ABIs.

`AnonWalletHandler.saveLwsSettings` serializes edits with startup and
reconnect. It checks the initiating wallet and profile, the saved
baseline, the approved endpoint and the route shown for consent.
An effective change revokes the existing session before writing.
Disabling preserves the previous endpoint. Re-enabling requires
approval. The editor rejects invalid ports without selecting a default.

After a failed commit, `LwsConfig.save` attempts to restore the previous
endpoint fields and remove the decision flag. The resulting incomplete
record requires repair. If both writes fail, disk state is uncertain.
The user must check saved settings before reconnecting.

Switching between RPC and LWS requires reopening the wallet. If it is
already in light mode, **Apply** can invoke `reapplyLightWallet` with
the latest saved and approved endpoint before a restart. A compatible
route change can reuse consent for the same server. It can expose the
same wallet to additional network observers. Saving settings alone
cannot recall data from an earlier request.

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
  port. `stop()` queues work. The ordered consumer waits for a
  daemon-off event when Tor may be running. `stopAndWait()` reports
  failure on timeout or action failure. Wipe requires its confirmation
  before removing Tor directories. A synchronous start failure
  abandons the run and requests a confirmed stop in case the daemon
  started partially. An unexpected stop retries after ten seconds
  while the runtime is still wanted. Startup, stop, disposal, lock,
  profile change and wipe clear the bounded in-memory event list.
  The service can construct a runtime object even for external modes.
  Only the embedded provider requests daemon startup.
  When a new endpoint appears, the handler reauthorizes and reapplies it only for
  the captured current wallet, profile, transport and LWS snapshot. Any change
  or failure leaves the wallet paused and offline. There is no pre-unlock Tor
  bootstrap or blocking splash wait.
- **VPN loss.** The controller checks `TRANSPORT_VPN` on the active network.
  Losing it invalidates authorization and pauses refresh. The process
  stays bound so new traffic cannot inherit the replacement default
  network. A fresh authorization can bind directly to a new VPN.
  Only a switch to a proxy after wallet network revocation can clear
  the controller's binding. Android per-app exclusions, bypass rules and
  existing sockets still need device checks.

## Check the limits of the policy

Use `TransportPolicyTest`, `VpnProcessBindingTest`, `NodeSelectionPolicyTest` and `LwsConfigTest` for
input rules and selection. Check profile isolation with
`LwsProfileIsolationTest`. On devices, exercise provider loss during login,
overlapping route changes, invalid certificates, VPN exclusions, listener
restart and delayed callbacks after switching wallets. Use controlled
endpoints and synthetic wallet data. Include both startup and reconnection
when inspecting traffic.

Each profile has its own transport settings, active RPC credentials
and LWS settings. Both profiles share the saved node catalog, logs,
cache and persistent Tor directories. When switching profiles,
`TransportController.selectProfile` releases the route and asks
embedded Tor to stop. It loads the new settings without waiting for
the daemon to shut down. External providers manage their own state.
Accounts and subaddresses share a wallet and synchronization context.
The app cannot guarantee separate Tor circuits. See the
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

Startup, reconnect and `reapplyLightWallet` call `requireLwsSession`
before enabling the HTTP connector, before login and after login.
The checks compare the saved profile and exact URL, wallet identity,
route generation and proxy strings. Those strings reflect successful
setter calls. JNI exposes no native proxy getter.

The SOCKS connector is intended to pass hostnames to the proxy.
The wallet API skips full-node initialization probes in light mode.
A rejected proxy installs a failing connector and returns failure.
Reinitialization invalidates scan and fee authorization. Certificate
or trust-store failures must block the connection. Provider routing,
bridge use, DNS behavior, VPN inclusion and the interval between
network loss and socket closure require live observation.
