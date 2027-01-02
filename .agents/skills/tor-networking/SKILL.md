---
name: tor-networking
description: "Use for embedded Tor, external Tor or I2P, VPN, SOCKS5, RPC and LWS route selection, provider lifecycle, DNS exposure or connection failures. Pair with monero-lws for server consent and protocol review."
---

# Tor and network anonymity

## Anonymity hierarchy

Keep embedded Tor as the default. Tor modes target `.onion` services.
I2P modes target `.i2p` services. System VPN uses clearnet and shifts
trust to the VPN operator. A custom SOCKS5 proxy reaches the network
the user explicitly selects. Its operator and route determine the
privacy limits. No failure permits switching to an unapproved route.

## When to use

Apply this procedure to route configuration, provider lifecycle,
connection state, node selection, wallet2 networking and external
links. Use [monero-lws](../monero-lws/SKILL.md) as well for view-key
disclosure, native scanning and server consent.

## Read first

Read the [wallet safeguards](../../wallet-safety.md), the
[route matrix](../../../docs/architecture/network-transport.md#choose-a-route)
and [threat model](../../../docs/security/threat-model.md). Record the
asset, observers, failure paths and rollback before editing.
Trace the [manifest](../../../app/src/main/AndroidManifest.xml)
and these files under [the Android package](../../../app/src/main/java/dev/uhden/).

| Concern | Files to inspect |
| --- | --- |
| Startup and teardown | `ui/MainActivity.kt`, `services/AnonNeroService.kt`, `services/TorService.kt` |
| Network policy | `network/TransportModels.kt`, `network/TransportController.kt`, `network/NodeSelectionPolicy.kt` |
| Profile and consent | `util/PrivacySettings.kt`, `util/WalletProfiles.kt`, `services/KeyImageApproval.kt` |
| Wallet binding | `services/AnonWalletHandler.kt`, `services/WalletState.kt`, `services/MoneroHandlerThread.kt` |
| UI and stored choices | `ui/home/settings/ProxySettings.kt`, `NetworkSettings.kt`, `NetworkEditorState.kt`, `NodeSettings.kt`, `LwsSettings.kt` |

Compare Kotlin setters with [JNI](../../../app/src/main/cpp/anonero.cpp)
and the [native patches](../../../external-libs/patches/README.md).
Keep wallet discovery in `MainActivity` independent of provider startup.

## Invariants

- `TransportController` owns the selected route. Preserve embedded
  Tor, Orbot, InviZible Pro with Tor, i2pd, InviZible Pro with I2P,
  official I2P for Android, system VPN and custom SOCKS5. Onboarding
  `ProxySettings` must delegate to the common editor.
- Start the embedded daemon only after authentication when a wallet
  needs that provider. Constructing a runtime object and starting a
  daemon are distinct. Avoid pre-unlock readiness waits. Never start
  embedded Tor on behalf of an external provider.
- Use numeric or loopback proxy addresses and ports from 1 through
  65535. External Tor and I2P require loopback. Keep the explicit
  `socks5://` scheme, bracket IPv6 in the URI and forbid credentials
  or a user-supplied scheme in the host field.
- Probe external SOCKS5 with a bounded no-authentication greeting
  only. Never send a destination or wallet data in that probe. Recheck
  the official I2P package and its listener on reconnect. A matching
  reply cannot establish provider identity or destination reachability.
- Only a monitored system VPN may clear both SOCKS proxies for an
  online session. Require an active default `TRANSPORT_VPN` network
  and a registered callback. Bind the process to that handle before
  publishing a direct route and verify the binding on reuse.
  A custom clearnet route still requires
  its configured SOCKS5 proxy. An offline signer clears both proxies
  and remains offline.
- RPC and LWS share the same route. Require TLS for clearnet except
  direct system VPN loopback. Require TLS for **every** destination
  through a remote custom proxy. A SOCKS destination on loopback can
  refer to the proxy machine.
- Preserve `usesCleartextTraffic="false"`. Native HTTP needs its own
  checks. Patch 0008 requires TLS for a case-insensitive `https://`
  address or the JNI `use_tls` flag in `WalletImpl::doInit`. The
  separate manager-level RPC client retains autodetection. Keep its
  RPC methods out of HTTPS and LWS traffic. Authorize its native
  authorization gate only for plaintext clearnet RPC, never TLS/LWS,
  onion or I2P, and revoke it on lock, route loss, fault, wipe, close,
  reset or `setDaemon(null)` without a blocking empty-address write.
  Confirm former-endpoint traffic on both ABIs before relying on it.
- Keep full-node and LWS initialization untrusted, including after
  reconnect. A catalog label affects ranking only. Review one-time
  [key image approval](../../../docs/architecture/network-transport.md#full-rpc-node)
  against the displayed credential-free URL, exact owner and live
  authorization. Keep wallet-wide trust disabled. Check native refresh
  overlap and reset failures.
- Do not add a connection, DNS resolver, download or HTTP client
  outside the selected route. An external browser uses its own
  settings. Preserve the explicit warning and confirmation for
  the optional I2P download link. Keep endpoints, bridge addresses,
  wallet data and Tor event details out of diagnostics.

## Procedure

1. Trace each caller from the profile and UI draft through saved
   policy, provider acquisition, wallet setup and the final native
   request. Check the owner and session again after suspension.
2. Use `LwsConfig.loadForSession` before choosing either backend.
   A null result blocks both. Verify the destination with
   `NodeSelectionPolicy.accepts` or `LwsConfig.validateTransport`,
   including the validity of the selected transport. No alternate
   server or unapproved full-node fallback is allowed.
3. Compare manual selection, automatic selection and startup.
   Keep the Monero chain, host, port, TLS and destination guards
   common to all. Test an offline wallet with a populated catalog.
   **Apply** with automatic selection on can connect it even if
   startup had no RPC host. Do not equate a blank host with device
   isolation or treat a backup as permission to contact a node.
4. Let `AnonWalletHandler.applyProxy` acquire the endpoint and
   apply it to both `WalletManager` and the live `Wallet`. If either
   setter fails, restore both or keep the wallet offline until a
   fresh open. Recheck exact proxy binding before LWS login.
5. For transport edits compare route identity by mode, proxy and
   destination network. Preference-only edits can keep the provider.
   Revoke an old route under the transport lock before applying the
   replacement. Serialize wallet open, profile switch, wipe and
   configuration writes with wallet networking.
6. Require the current wallet's applied authorization immediately
   before networked construction and broadcast. Recheck stale
   callbacks before publishing status, height or progress. A provider
   marked ready cannot establish wallet connectivity or scan success.
7. For LWS, trace startup, `reapplyLightWallet` and reconnect.
   Check the [session rules](../monero-lws/SKILL.md#session-changes-and-recovery)
   before permitting any view-key disclosure.
8. On failure revoke authorization, pause refresh, take the wallet
   offline and clear trust and transient sync state. Check cleanup
   results and fault the session when controls fail. Propagate
   cancellation after cleanup. Keep static review separate from
   authorized CI and device evidence.

## Threat model

Use the [observer table](../../../docs/architecture/network-transport.md#what-each-participant-can-observe).
Tor and I2P can still reveal timing and volume to observers.
The local network can see connections to relays, a VPN or a remote
proxy. A VPN may exclude the wallet or handle DNS separately. A remote
SOCKS operator can see the requested destination even with TLS.

An untrusted node can misreport chain state. LWS additionally receives
the address and private view key. Reusing an operator, RPC login or
external provider can link profiles. Treat proxy bypass, unauthorized
DNS and silent operator replacement as critical failures.

## Static checks

```sh
rg -n 'OkHttp|HttpURLConnection|URL\(|Socket\(|DatagramSocket|InetAddress' app/src/main/java
rg -n 'setProxy|applyProxy|WALLET_USE_TOR|WALLET_PROXY' app/src/main/java
rg -n 'setTrustedDaemon|lightWalletLogin|loadForSession|KeyImageApproval' app/src/main/java
rg -n 'MainActivity|socksFlow|socksSnapshot|stopAndWait' app/src/main/java
rg -n 'usesCleartextTraffic|net.i2p' app/src/main/AndroidManifest.xml
```

Read `TransportPolicyTest`, `TransportPersistenceJvmTest`,
`TransportPersistenceTest`, `NodeSelectionPolicyTest`,
`TorListenerStateTest`, `NetworkEditorStateTest` and
`KeyImageApprovalTest`. Extend affected synthetic cases. Inspect
source guards for stale assumptions when routing or file names move.

## Completion criteria

- [ ] Both products and profiles keep the expected startup policy.
- [ ] The provider, destination, proxy strings and TLS checks agree.
- [ ] No failed or stale operation authorizes an alternate route.
- [ ] Trust reset, profile replacement, listener loss, cancellation
      and failure of each write have regression coverage.
- [ ] The app cannot infer a working route from a transport label.
- [ ] Report unverified DNS, IPv6, TLS, bridge use, provider identity,
      VPN coverage and socket lifetime separately from static checks.

## Connection and cancellation pitfalls

Keep one ordered Tor action consumer. Publish only validated loopback
listeners for the active run. Embedded acquisition waits up to 60
seconds. Failure releases the provider. On an unexpected daemon stop,
invalidate the endpoint, rotate the run token and retry after ten
seconds only while wanted. A failed start may leave a partial daemon.
Keep the running guard set and request a confirmed stop.

`stop()` and `dispose()` enqueue work. Use `stopAndWait()` where
confirmation matters. Never delete Tor directories after a timeout
or failed action. Bound activity teardown. Clear the in-memory event
list on startup, stop, disposal, lock, profile changes and wipe.
Keep the foreground service nonsticky. Reject null starts and starts
without a managed wallet. Recreate a canceled service scope when
needed after task removal.

On transient Tor restart, reauthorize only for the captured wallet,
profile, route and LWS snapshot. Exercise same-port reuse and delayed
events. Canceled acquisition or revalidation must invalidate the
generation, release the provider and clear its endpoint.

Reject VPN authorization if callback registration or capability lookup
fails. Retry registration on a later authorization. Exercise loss,
replacement without a gap and recovery. Reject the old network handle.
VPN reappearance alone cannot authorize traffic. Keep the process
binding on loss or release. Replace it directly on VPN reauthorization.
Clear only the controller's binding when acquiring a proxy after
successful wallet revocation. Exercise binding and readback failures
in `VpnProcessBindingTest`. Verify native sockets and DNS on devices
during the interval before Android reports a change.

## Restored transport settings and literal parsing

Preserve MAIN's legacy keys. DECOY uses separate `decoyNetwork*`
and active node keys. The catalog, cache, logs and Tor directories
remain shared. Migrate legacy MAIN settings only if all modern route
and selection keys are absent. A decoy with only node-selection flags
can use the embedded default. Reject unknown enums, wrong types,
partial routes and invalid proxies before acquisition. An empty
custom endpoint represents blocked settings. Do not rewrite preferences
during reads. Complete record replacement can escape these checks.

Use the same raw proxy input at validation and acquisition. Bound it
at 47 characters before splitting. Exercise bracketed IPv6 with a
dotted tail, nested brackets, zones, numeric lookalikes and
`localhost` normalization to `127.0.0.1`. Validate without DNS and
use locale-independent case conversion for node names.

Check `TransportConfig.save` commit results. A failed write can change
in-memory values. Keep the previous authoritative policy, attempt to
restore just the captured profile's network settings and invalidate
authorization. Test a stale legacy proxy beside partial modern settings
and explicit recovery in both products. Roll back a reader change
without migrating data and keep malformed records offline.

## Maintenance & Continuous Learning

Update the [route matrix](../../../docs/architecture/network-transport.md)
and [user guide](../../../docs/user/networking.md) when a provider
changes. Embedded Tor has no bridge settings. Review external bridges
on the selected provider and require controlled observations before
claiming DNS behavior, socket closure or circuit isolation. Apply the
[documentation procedure](../documentation/SKILL.md).
