---
name: tor-networking
description: "Use when changing ANONERO network connectivity: embedded/external Tor, I2P, system VPN, SOCKS5 proxies, daemon or LWS routing, or fail-closed networking behavior. Use monero-lws for LWS protocol and trust details."
---

# Tor and network anonymity

## Anonymity hierarchy

Network anonymity is the primary goal of transport policy. Tor, I2P, VPN, and custom
proxies are not equivalent:

- Tor modes target `.onion` services and are the preferred path.
- I2P modes target `.i2p` services with I2P's separate threat model.
- System VPN reaches clearnet and shifts trust to the VPN operator.
- A custom SOCKS5 proxy can reach the explicitly selected network, including
  clearnet. Its privacy properties depend on the provider and route.

Do not add a path that silently bypasses the selected transport. Do not describe VPN or
clearnet custom-proxy use as anonymous or equivalent to onion/I2P.

## When to use

- Starting, stopping, restarting, or observing the embedded Tor daemon.
- Selecting a transport and applying its SOCKS5 proxy or direct VPN path to wallet2.
- Changing daemon/LWS routing or the authenticated transport readiness flow.
- Reviewing a change for a clearnet fallback, DNS leak, or silent privacy downgrade.

Use `monero-lws` in addition when the change is LWS-specific.

## Read first

- `AGENTS.md`
- `app/src/main/java/dev/uhden/services/TorService.kt`
- `app/src/main/java/dev/uhden/services/AnonWalletHandler.kt`
- `app/src/main/java/dev/uhden/services/MoneroHandlerThread.kt`
- `app/src/main/java/dev/uhden/ui/TorSplash.kt`
- `app/src/main/java/dev/uhden/ui/home/settings/ProxySettings.kt`
- `app/src/main/java/dev/uhden/util/PrivacySettings.kt`
- `app/src/main/AndroidManifest.xml`

## Invariants

- Embedded Tor is the default (`TransportMode.EMBEDDED_TOR`). Do not change the default.
- `TransportController` is the single policy owner. Allowed modes: embedded Tor,
  Orbot, InviZible Tor, system VPN, i2pd, InviZible I2P, official I2P Java, custom SOCKS5. Tor/I2P/custom
  require their proxy and never fall back to clearnet. Transport and active RPC
  node keys are profile-scoped; MAIN keeps legacy keys, DECOY uses `decoyNetwork*`
  and `decoy*` node keys and never inherits MAIN's endpoint. The node catalog,
  cache, logs and Tor directories remain shared documented limits.
- `AnonWalletHandler.applyProxy()` acquires the endpoint from `TransportController` and
  applies it to both `WalletManager` and the live `Wallet`; rollback must restore both
  or keep the wallet offline until reopened. Embedded Tor waits up to 60 seconds; a
  timeout/failure releases the provider and stops embedded Tor. An endpoint or
  compatibility splash timeout must not authorize a direct connection.
- Only system VPN may clear SOCKS for an online connection. Require an active
  `TRANSPORT_VPN` and working monitoring. On loss, set the wallet offline
  and pause refresh. Never fall back to the default network. An explicitly
  selected custom clearnet route still requires its configured SOCKS5 proxy.
- LWS uses the same selected transport as RPC. Reject an LWS destination whose network
  does not match the transport (`.onion` on Tor, `.i2p` on I2P, clearnet on system VPN or
  an explicit custom-clearnet proxy), and reject an invalid `TransportConfig` at the same
  gate. Clearnet LWS except system VPN loopback requires TLS. A remote custom SOCKS5
  proxy (non-loopback host) requires TLS for LWS and RPC because SOCKS5 does not encrypt
  the device-to-proxy payload carrying the view key or RPC traffic.
- Proxy endpoints are numeric/loopback and validated for port 1..65535. External
  Tor/I2P modes must use loopback. Do not accept a hostname that requires DNS before
  the proxy.
- wallet2 receives an explicit `socks5://` URI (bracketed IPv6 when needed). The intent
  is that `.onion`/`.i2p` resolution happens at the proxy rather than relying on default
  SOCKS4a; wallet2's actual SOCKS/HTTPS/DNS parsing is unverified without the pinned
  native source and device captures. Do not present remote DNS resolution as proven.
- `TorService` owns the embedded `TorRuntime` only; external modes never start it and
  do not invoke it when it was never started. Never start it before PIN/profile
  authentication or block pre-unlock UI on its readiness. `wanted` distinguishes an
  intentional stop from a crash. Serialize actions and tag listener events with a run
  token; publish only loopback listeners with valid ports. On an unexpected stop, clear
  the cached SOCKS endpoint and retry after ten seconds while still wanted. A
  synchronous start failure abandons the run, keeps the daemon-may-be-running guard set,
  and queues a confirmed stop so a partial start cannot be assumed off. Stop/dispose must
  wait for runtime state daemon-off (bounded timeout) and fail closed on timeout/action
  failure; wipe relies on that confirmation before deleting Tor directories. Dispose is
  serialized through the same consumer and clears the in-memory Tor event log; event
  logs are a `StateFlow<List<String>>` that is also cleared on start, stop, profile
  change and wipe so no cross-session accumulator survives. `MainActivity` should await
  only bounded teardown; an immediate process kill is not proof that the daemon stopped.
- A stale SOCKS port must never remain usable after Tor dies. Clear it before restart.
  The foreground service is non-sticky so a headless restart cannot carry network
  activity without authentication; `onStartCommand(null)` (and a start without a managed
  wallet session) must not start headlessly, and a service scope cancelled by
  `onTaskRemoved` must be recreated before a later start. Cancellation while acquiring an
  external route must increment the generation, release the provider, clear the endpoint
  and publish a non-READY state; cancellation during revalidation invalidates the route
  in the same way.
- Transport changes release the old provider, stop embedded Tor when leaving it, clear
  incompatible proxy state, and re-select a node on the new network. Compare route
  identity (mode, proxy, destination network) rather than node-selection preferences
  when reusing an applied route. Clear applied/recovery state under the transport lock
  on failure, clear native/UI daemon trust and sync state, and serialize wallet open,
  wipe and profile switches with transport changes. Switching profiles releases the route
  and stops embedded Tor.
- Do not add a new HTTP client, socket, DNS resolver, or download path that bypasses
  wallet2’s proxy setting.
- Do not log Tor control data or wallet credentials. SOCKS host/port is not a secret,
  but do not add new endpoint logging in sensitive paths.
- `usesCleartextTraffic="false"` keeps the Android framework from opening cleartext
  connections. Wallet2/LWS HTTP is native and must still follow the selected transport,
  including TLS for clearnet RPC/LWS except direct loopback in system-VPN mode, and TLS
  through a remote custom SOCKS5 proxy. Do not add a framework HTTP client or enable
  cleartext to work around a proxy error.
- Patch 0008 forces TLS for `WalletImpl::doInit` (case-insensitive `https://` plus the
  explicit JNI `use_tls` flag), but upstream `WalletManagerImpl::setDaemonAddress` keeps
  its own autodetect HTTP client. Keep application code from calling manager-level RPC
  methods over HTTPS/LWS unless that native path is patched and device-tested.

## Procedure

1. **Trace the connection.** Identify the caller, the destination, and where the proxy
   is applied. Confirm the path goes through `wallet2`, not an independent client.
   Confirm the active profile's keys and transport route are used, not another profile's.
2. **Preserve readiness semantics.** Wait for `socksFlow`/`socks`, do not poll a stale
   value, and re-apply when Tor restarts.
3. **Preserve failure semantics.** On Tor failure, pause refresh, mark disconnected,
   and return an error. Do not set a fallback proxy or connect directly.
4. **Handle restart.** If the daemon dies, the cached endpoint must be cleared and the
   wallet must be re-proxied when the new endpoint appears. Stop confirmation must observe
   daemon-off; do not report a successful stop from an action exception or timeout.
5. **Keep LWS on the selected transport.** Use `LwsConfig.validateTransport` and let
   `AnonWalletHandler.reapplyLightWallet()` apply the endpoint on transport changes. LWS
   must not obtain a proxy from `TorService` directly, and must not start embedded Tor
   when an external provider is selected.
6. **Validate proxy input.** Numeric address or loopback, port 1..65535, no scheme or
   credentials in the host. External Tor/I2P endpoints must be loopback.
7. **Validate node network.** `.onion` only on Tor modes, `.i2p` only on I2P modes,
   clearnet only on system VPN/custom-clearnet. Manual and automatic selection share
   `NodeSelectionPolicy`.
8. **Test in CI/device.** Tor/I2P/VPN behavior, restart, and transport transitions cannot
   be proven statically.

## Threat model

- Tor hides the network path from the destination and local network observers. It does
  not hide timing, transaction amounts, wallet sync patterns, the fact that Tor is used,
  or guarantee resistance to traffic correlation.
- I2P provides a different anonymity model and is not interchangeable with Tor. A VPN
  hides the path from the destination but exposes it to the VPN operator.
- A malicious or compromised daemon/LWS can lie about chain state. LWS additionally
  sees the view key and incoming transaction metadata.
- A proxy bypass leaks the user’s IP to the node/LWS. Treat it as a critical defect.
- A DNS lookup before the proxy can leak the destination. Manual proxy input is
  numeric for this reason. A remote custom SOCKS5 proxy sees and can tamper with
  unencrypted payloads on the device-to-proxy hop; TLS is required there.
- wallet2 `socks5://` parsing, bracketed IPv6 authority handling, remote DNS behavior
  and TLS certificate verification require controlled-proxy/device evidence.

## Static checks

```sh
grep -rn "OkHttp\|HttpURLConnection\|URL(\|Socket(\|DatagramSocket\|InetAddress" app/src/main/java
grep -rn "setProxy\|applyProxy\|WALLET_USE_TOR\|WALLET_PROXY" app/src/main/java
grep -rn "setTrustedDaemon\|lightWalletLogin" app/src/main/java
grep -rn "TorSplash\|socksFlow\|socks" app/src/main/java
grep -rn "usesCleartextTraffic" app/src/main/AndroidManifest.xml
```

Any new network client outside wallet2 is a red flag unless it is explicitly Tor-only
and reviewed as a new trust boundary.

## Completion criteria

- [ ] No clearnet fallback.
- [ ] Proxy applied to manager and live wallet.
- [ ] Fail-closed on Tor/LWS failure.
- [ ] Stale SOCKS port cannot be reused.
- [ ] Proxy literals are validated without DNS; custom SOCKS5 declares an explicit
      destination network and requires TLS for non-loopback LWS/RPC.
- [ ] LWS uses the selected transport and rejects cross-network destinations.
- [ ] VPN and custom-proxy modes are documented as trust shifts, not network anonymity.
- [ ] No new unproxied network client or DNS path.
- [ ] Runtime/network behavior marked unverified until CI/device testing.


The current source guards validate full numeric proxy literals without InetAddress,
canonicalize localhost, validate complete RPC hosts in both selection gates, invalidate
missing Tor listeners and reject stale suspended authorization publication. Keep cancellation
propagation. These guards cannot revoke an endpoint already returned, prove socket closure
or provide authenticated SOCKS circuit isolation; see `docs/architecture/network-transport.md`.


Onboarding ProxySettings delegates to the common editor; do not restore handler-level
manual proxy mutation or independent legacy preference writes. TransportConfig.save must
report Editor.commit failure; controller keeps the prior authoritative config, attempts
network-only restoration and drops authorization. VPN loss invalidates generations; VPN
reappearance alone does not authorize traffic. Preference-only changes preserve the current
provider. These guards do not prove old native sockets have closed or per-app VPN routing.

Probe external SOCKS5 endpoints with a bounded no-auth greeting and no destination request. A matching reply proves protocol readiness at that instant only, not provider identity or DNS safety.

## Connection and cancellation pitfalls

Require the current wallet's applied transport authorization immediately before
networked transaction construction or broadcast. Settings validity alone does
not establish that wallet2 uses the selected provider. Treat that check as an
entry guard and validate in-flight shutdown and DNS routing on a device.

Run embedded Tor actions through one ordered consumer and tag listener events
with the active run token. Intentional stop/dispose and daemon-off transitions
rotate the token and clear the endpoint, so a late listener cannot republish a
revoked port. On a transient embedded-Tor restart, reauthorize and reapply the
new SOCKS endpoint only for the captured current wallet, profile, transport and
LWS snapshot; any mismatch or failure leaves the wallet paused and offline.
Never start Tor before PIN/profile authentication; do not derive pre-unlock
network behavior from shared RPC or profile-specific LWS preferences. Verify
stop/start order, same-port reuse and daemon-restart recovery on a device;
static token checks do not prove runtime socket closure.

Reject VPN authorization if default-network callback registration fails.
Retry registration only on a later authorization attempt, check both registration
and capability lookup failure, then replace a connected VPN without a gap. The old
handle must stay invalid. A SOCKS destination on loopback belongs to the proxy, so
require TLS for every custom-clearnet LWS destination. Normalize `localhost` to
`127.0.0.1` and use locale-independent host canonicalization.

## Restored transport settings and literal parsing

Treat partially restored preferences as untrusted. A stale legacy SOCKS endpoint
or a previous RPC hostname could route traffic to a different operator, linking
sessions and exposing wallet metadata. Migrate only when the modern transport
keys are absent. Unknown enums, wrong preference types and incomplete custom
routes must fail validation before provider acquisition. An empty custom
endpoint is the blocked editor state. Reading preferences must not rewrite them.
Keep the legacy MAIN keys and current on-disk format unchanged; DECOY keys are
separate. This check cannot detect replacement of a complete, internally consistent
configuration. External provider modes are probed for loopback unauthenticated SOCKS5;
I2P Java package presence is rechecked on reconnect. Provider endpoints are not
cryptographically identified.

Check the same raw proxy literal at validation and acquisition. Bound the text
before splitting it, allowing 47 characters for bracketed IPv6 with a dotted
tail. Android and Compose may already have allocated the source string.
Exercise valid IPv6, nested brackets, an old proxy alongside a partial modern
record and explicit recovery in both flavors. Device checks still need to
confirm no DNS or connection attempt before recovery. Roll back the reader
change without migrating data and keep malformed records offline.

Use TransportConfig.matchesAppliedProxy and LwsConfig.matchesSession around
native login. Match the exact acquired listener, saved profile and HTTP scheme.
Review the wallet2 connector and WalletImpl locality checks for DNS leakage.
Exercise bridge routing through the configured external Tor provider.
Embedded Tor has no bridge settings. For LWS, use the
[session checks](../monero-lws/SKILL.md) before disclosing the view key.
Provider availability alone cannot authorize a different server.

## Maintenance & Continuous Learning

When a provider changes, update the route matrix and trace authorization from
acquisition through loss and reconnect. Keep DNS and packet observations
separate from policy checks.

Review the [route matrix and observer limits](../../../docs/architecture/network-transport.md)
and apply the [documentation procedure](../documentation/SKILL.md).
