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

Tor and I2P can conceal the device's network address from a remote service.
The service can still correlate request patterns, synchronization, repeated
connections and broadcast timing. External providers also control their own
logs and lifecycle. A VPN shifts trust to its operator. A custom proxy can
observe the client and the requested destination. A SOCKS handshake alone
gives no assurance about the onward route.

### Configure an external provider

Start the provider separately. Enter its SOCKS5 host and port in **Network
& Nodes**, select a compatible service and apply the configuration. External
Tor and I2P providers require loopback. A custom proxy can also use a remote
numeric address. The editor expects a port between 1 and 65535. It does not
accept proxy credentials.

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

The policy lives in [the network package](../../app/src/main/java/io/anonero/network/).
[AnonWalletHandler](../../app/src/main/java/io/anonero/services/AnonWalletHandler.kt)
coordinates the wallet and the selected provider.

1. **Load the policy.** `TransportConfig` reads `anonPref`. For legacy settings,
   Tor disabled with a nonempty proxy host and a valid port selects custom
   proxy mode. Otherwise migration selects embedded Tor. The migrated endpoint
   must still pass validation. Only migrate when all modern transport
   keys are absent. Malformed enums, wrong types or a missing custom
   endpoint block acquisition. Reapply a complete route in the network
   editor. The loader never repairs a partial record from legacy keys.
   Numeric proxy literals are limited to 47 characters including brackets
   and are checked without a DNS lookup.
2. **Check the destination.** `NodeSelectionPolicy` checks the complete RPC
   host and port, the allowed destination network and the wallet's Monero
   network when known. A host field cannot carry a path, user information or
   URL scheme. An LWS uses its own validation rules below.
3. **Authorize the route.** `TransportController.authorize` acquires an
   endpoint for the current configuration generation. Embedded Tor waits up
   to 60 seconds for a SOCKS listener. External providers use a bounded
   connection to the configured endpoint. The probe offers SOCKS5 without
   authentication and closes without sending a destination. Proxy literals
   are parsed without DNS. The parser normalizes localhost and rejects
   malformed or scoped IPv6 addresses.
4. **Apply the endpoint.** The handler checks that the wallet, profile and
   authorization remain current. It applies the explicit `socks5://host:port`
   URI to both `WalletManager` and the live `Wallet`. IPv6 addresses use
   brackets. The proxy receives the destination name for resolution. The
   VPN route clears both proxies. If application fails partway through, the
   handler attempts to restore the previous manager setting and reports
   failure.
5. **Start refresh.** The handler configures the daemon, initializes the
   selected backend and applies its trust policy. It checks the wallet and
   configuration again before activating the binding. If a change or failure
   invalidates the route, keep refresh paused and the wallet offline.

A configured proxy can become unavailable between steps. A successful native
proxy setter confirms that wallet2 accepted the connector. Device tests are
needed to trace actual DNS, IPv4, IPv6 and TLS behavior.

## Full nodes and light wallet servers

### Full RPC node

Automatic selection uses the saved catalog. It keeps a compatible current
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
an onion or I2P name, or an IPv4 literal. IPv6 proxy support does not extend
to this field. `validateTransport` enforces the destination network in the
table above. Clearnet LWS requires TLS except for loopback in system VPN
mode. Through SOCKS even a loopback address refers to the proxy side.
A DNS name
beginning with `127.` does not qualify for the loopback exemption.

The handler uses the same wallet2 proxy for LWS and RPC. The
[HTTPS patch](../../external-libs/patches/0008-enforce-tls-for-https-daemon-address.patch)
requires TLS for an HTTPS daemon address to prevent a cleartext retry.
`loginToUntrustedLws` maintains the untrusted daemon policy across login.
A rejected login leaves the wallet offline without switching operators or
backends.

`AnonWalletHandler.saveLwsSettings` serializes consent with initialization
and reconnects, compares the saved profile and pauses an active backend
before switching. The editor rejects invalid ports without selecting a default.
A failed preference commit triggers a disable attempt and reports failure.
If both writes fail, disk state is uncertain. Verify settings before reopening.

The two backends share the wallet file. Restart the wallet after enabling
or disabling LWS or changing the server. A transport change can reapply
an active LWS configuration. If the wallet is still in light mode after
LWS was disabled, restart before using full RPC.

System VPN authorization requires an active default VPN and a registered
loss callback. Registration or capability lookup failure denies the direct
route. A new process must register again after registration failure.

## Changes, failures and recovery

- **Saved settings.** The editor serializes configuration changes. A
  preference-only change can retain an available provider. A failed
  preferences commit can still change in-memory values. Restore the network
  settings, preserve unrelated keys and invalidate the authorization.
- **Provider replacement.** Release the previous provider on a route change.
  Discard obsolete results from suspended acquisitions. A generation check
  cannot revoke an endpoint already handed to native code or prove an old
  socket has closed.
- **Embedded Tor.** `TorService` clears the cached SOCKS endpoint when the
  listener disappears. It distinguishes an intentional stop from a crash
  and retries an unexpected stop while the runtime is still wanted.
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

The RPC catalog and transport remain shared across profiles. Separate
accounts or subaddresses also share a wallet and synchronization context.
The app provides no per-wallet Tor circuit isolation guarantee. See the
[security model](../security-model.md) and [JNI contract](jni-boundary.md)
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
