# Network transport and service selection

Use **Network & Nodes** to choose how the wallet reaches a service. The
onboarding screen `ProxySettings` presents the transport controls from the
same `NetworkSettings` editor. A transport chooses the route. A full Monero
RPC node or a light wallet server (LWS) handles requests at the destination.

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

The policy lives in [the network package](../../app/src/main/java/dev/uhden/network/).
[AnonWalletHandler](../../app/src/main/java/dev/uhden/services/AnonWalletHandler.kt)
coordinates the wallet and the selected provider.

1. **Load the policy.** `TransportConfig` reads `anonPref` for the active
   profile. MAIN retains the legacy transport keys; DECOY uses separate
   `decoyNetwork*` keys (embedded Tor by default and never inheriting MAIN's
   proxy or node selection). Active RPC node keys are also profile-scoped
   (`nodePreferenceKey`); the saved node catalog remains shared. For legacy
   MAIN settings, Tor disabled with a nonempty proxy host and a valid port
   selects custom proxy mode. Otherwise migration selects embedded Tor. The
   migrated endpoint must still pass validation. Only migrate when all modern
   transport keys are absent. Malformed enums, wrong types or a missing custom
   endpoint block acquisition. Reapply a complete route in the network
   editor. The loader never repairs a partial record from legacy keys.
   Numeric proxy literals are limited to 47 characters including brackets
   and are checked without a DNS lookup. A wrong-typed modern preference fails
   closed as an incomplete route; a wrong-typed LWS record loads disabled with
   an empty host until the user saves a valid configuration. Transport and LWS
   preference writes share the wallet network lock; LWS writes recheck the
   captured transport snapshot and require a typed `LwsConsentApproval` bound to
   the saved baseline and approved server before commit. Disabling LWS preserves
   the previous endpoint fields. Saving a changed LWS configuration pauses the
   old session and requires a wallet restart.
2. **Check the destination.** `NodeSelectionPolicy` checks the complete RPC
   host and port, the allowed destination network and the required wallet
   Monero network. Clearnet RPC requires TLS except direct loopback in
   system-VPN mode; a remote custom SOCKS5 proxy also requires TLS. A host field
   cannot carry a path, user information, trailing dot or URL scheme;
   unqualified clearnet input defaults to HTTPS and `localhost` is normalized to
   `127.0.0.1`. Numeric lookalikes such as `0x7f.0.0.1` are rejected. Host
   canonicalization uses locale-independent lowercase. Automatic selection and
   the trusted-node preference default to off. New and restored nodes start
   without the catalog trust label. See [full nodes and light wallet servers](#full-nodes-and-light-wallet-servers)
   for wallet2 daemon trust and LWS validation.
3. **Authorize the route.** `TransportController.authorize` acquires an
   endpoint for the current configuration generation. Embedded Tor waits up
   to 60 seconds for a SOCKS listener. External providers use a bounded
   connection to the configured endpoint. The probe offers SOCKS5 without
   authentication and closes without sending a destination. Proxy literals
   are parsed without DNS. The parser normalizes localhost and rejects
   malformed or scoped IPv6 addresses. Embedded Tor must publish a loopback
   listener with a valid port; an invalid listener is rejected. Acquisition
   timeout or failure releases the provider and stops embedded Tor rather
   than leaving it active without an applied route. Cancellation while acquiring
   a route also increments the generation, releases the provider, clears the
   endpoint and publishes a non-READY state; cancellation during revalidation
   invalidates the route. I2P Java package presence is checked again on
   reconnect.
4. **Apply the endpoint.** The handler checks that the wallet, profile and
   authorization remain current. It applies the explicit `socks5://host:port`
   URI to both `WalletManager` and the live `Wallet`. IPv6 addresses use
   brackets. The explicit `socks5://` URI is intended to make the proxy resolve
   the destination name, but wallet2's actual DNS/SOCKS behavior remains
   unverified without native/device evidence. The VPN route clears both proxies.
   If application fails partway through, the
   handler attempts to restore both the manager and live wallet proxy and
   otherwise keeps the wallet offline until reopened. Applied and embedded
   recovery state are mutated only under the transport lock; preference-only
   changes compare route identity rather than the full policy snapshot.
5. **Start refresh.** The handler configures the daemon, initializes the
   selected backend and applies its trust policy. It checks the wallet and
   configuration again before activating the binding. If a change or failure
   invalidates the route, clear applied/recovery state, pause refresh, mark
   the wallet offline, clear daemon trust and discard transient sync state.
   A failed startup also stops embedded Tor. The offline signer keeps daemon
   trust disabled and stays offline.

A configured proxy can become unavailable between steps. A successful native
proxy setter confirms that wallet2 accepted the connector. Device tests are
needed to trace actual DNS, IPv4, IPv6 and TLS behavior.

## Full nodes and light wallet servers

### Full RPC node

Automatic selection is off by default; when enabled it uses the saved catalog. It keeps a compatible current
node when available. Otherwise it applies the optional trusted-node preference,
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
`LwsConfig.address`; `localhost` normalizes to `127.0.0.1`. `validateHost`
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
backends. The patch covers `WalletImpl::doInit`; upstream
`WalletManagerImpl::setDaemonAddress` uses its own autodetect HTTP client, so
manager-level RPC methods must not be used over HTTPS/LWS without extending
the native patch and verifying it on both ABIs.

`AnonWalletHandler.saveLwsSettings` serializes consent with initialization
and reconnects, compares the saved profile, verifies the typed baseline and
approved server, and pauses an active backend before switching. Disabling
preserves the prior endpoint fields; re-enabling compares against that endpoint.
The editor rejects invalid ports without selecting a default. A failed
preference commit triggers a disable attempt and reports failure. If both
writes fail, disk state is uncertain. Verify settings before reopening. An
enabled record that is semantically invalid loads disabled instead of being
used or crashing.

The two backends share the wallet file. Restart the wallet after enabling
or disabling LWS or changing the server. A transport change can reapply
an active LWS configuration. If the wallet is still in light mode after
LWS was disabled, restart before using full RPC.

System VPN authorization requires an active default VPN and a registered
loss callback. Registration failure denies the direct route and is retried
only on a later authorization attempt; capability lookup failure also denies
the route. A new process must register again.

## Changes, failures and recovery

- **Saved settings.** The editor serializes configuration changes for the
  active profile. A preference-only change can retain an available provider
  and route identity ignores those preferences. A failed preferences commit
  can still change in-memory values: restore the captured profile's network
  settings, preserve unrelated keys and invalidate the authorization.
- **Provider replacement.** Release the previous provider on a route change.
  Discard obsolete results from suspended acquisitions. A generation check
  cannot revoke an endpoint already handed to native code or prove an old
  socket has closed.
- **Reconnect pacing and revalidation.** Wallet listener reconnects are
  serialized through the handler's wallet network lock with bounded exponential
  backoff (5 seconds up to 60 seconds), reset only after consecutive healthy
  refreshes. Before reusing an external SOCKS route, the controller probes the
  provider again; a failed probe invalidates the authorization, clears the
  route and requires fresh authorization. Embedded Tor and system-VPN routes
  recheck their live generation/VPN state. Failed authorization or reconnect
  leaves the wallet offline with daemon trust cleared.
- **Embedded Tor.** `TorService` starts only after PIN/profile authentication and
  serializes start/stop actions through one ordered consumer. Each run has a
  token; stop, dispose and unexpected daemon-off transitions rotate it and clear
  the cached SOCKS endpoint, so a late listener callback cannot republish an old
  port. Stop waits for the runtime to confirm the daemon is off and fails closed
  on timeout or action failure; wipe relies on that confirmation before removing
  Tor directories. A synchronous start failure abandons the run, keeps the
  daemon-may-be-running guard set and queues a confirmed stop so a partial start
  is not assumed off; an unexpected stop retries while the runtime is still
  wanted. The in-memory Tor event log is a bounded list state cleared on start,
  stop, dispose, profile change and wipe (and when locking UI), so earlier
  sessions cannot repopulate a log sheet.
  External modes do not invoke the embedded runtime when it was never started.
  When a new endpoint appears, the handler reauthorizes and reapplies it only for
  the captured current wallet, profile, transport and LWS snapshot; any change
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
to each profile. The saved node catalog, logs, cache and the persistent Tor
directories remain device-shared, and switching profiles releases the route
and stops embedded Tor before the next profile starts. External providers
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
