---
name: monero-lws
description: "Use when changing the optional Monero Light Wallet Server integration: LWS configuration and validation, login, trust policy, sync behavior, or the LWS settings UI. Distinguishes anonymity and privacy requirements from connectivity requirements."
---

# Monero Light Wallet Server integration

## Anonymity and privacy boundary

LWS is an external index, not an anonymity service. Even when reached through Tor or I2P,
the operator sees the wallet's public address, private view key, incoming amounts, and
approximate timing. The transport hides the network path only as far as its model allows.
Do not describe LWS as anonymous, private by default, or trustless. Prefer a self-operated
server and explicit user consent; never switch operators silently.

## When to use

- Adding, changing, or reviewing LWS configuration, validation, save/load, or UI.
- Changing light-wallet login, trust, sync, or reconnect behavior.
- Auditing whether LWS traffic uses the selected transport or whether the server is
  treated as trusted.
- Explaining what an LWS operator can see.

Use `tor-networking` for the shared transport, proxy, VPN, and fail-closed mechanics.

## Read first

- `AGENTS.md`
- [Native LWS architecture](../../../docs/architecture/light-wallet-server.md)
- [Transport policy](../../../docs/architecture/network-transport.md)
- [Security model](../../../docs/security/threat-model.md)
- `external-libs/AGENTS.md`, `external-libs/lws/lws_client.h` and
  `external-libs/lws/lws_contract.cpp`
- `external-libs/patches/0011-lws-client.patch` and
  `external-libs/patches/0012-lws-outputs.patch`
- `app/src/main/java/dev/uhden/util/PrivacySettings.kt` (`LwsConfig`,
  `LwsValidationError`)
- `app/src/main/java/dev/uhden/network/TransportModels.kt` and
  `TransportController.kt` (`TransportConfig`, `NodeNetwork`, `validateTransport`)
- `app/src/main/java/dev/uhden/ui/home/settings/LwsSettings.kt`
- `app/src/main/java/dev/uhden/ui/home/settings/NetworkSettings.kt`
- `app/src/main/java/dev/uhden/services/AnonWalletHandler.kt`
- `app/src/main/java/dev/uhden/services/MoneroHandlerThread.kt`
- `app/src/main/java/dev/uhden/model/Wallet.kt`
- `app/src/main/java/dev/uhden/ui/home/settings/ProxySettings.kt`
- `app/src/test/java/dev/uhden/util/LwsConfigTest.kt`

## Anonymity, privacy, and connectivity

Keep these separate in design and review:

**Anonymity and privacy requirements**

- LWS sees the wallet’s public address and private view key. It can see incoming
  transactions, amounts, and approximate timing, and can lie about chain state.
- The spend key never leaves the device.
- LWS traffic uses the transport selected in `TransportController`, through the same
  wallet2 SOCKS/direct setting as RPC. Do not add a separate LWS proxy or a second HTTP
  client.
- The destination must match the transport network: Tor modes reach `.onion`, I2P modes
  reach `.i2p`, system VPN reaches clearnet, and a custom proxy reaches the network the
  user explicitly configured. A mismatch fails closed. `validateTransport` also rejects
  an invalid `TransportConfig` instead of reporting compatibility for a blocked route.
- Clearnet LWS except system VPN loopback requires TLS (`https://`). `.onion` and `.i2p`
  endpoints rely on their transport, but a **remote** `CUSTOM_PROXY` still requires TLS
  because SOCKS5 does not encrypt the device-to-proxy hop carrying the view key.
- The user must consent before the view key is sent to a different LWS server. Consent
  is an explicit `LwsConsentApproval(baseline, approved)` binding the saved baseline the
  user saw and the exact approved server; a bare boolean or stale dialog must not
  authorize a changed baseline. Never silently switch LWS operators; auto-reconnect to
  the already authorized server is fine.
- Disabling LWS preserves the previously saved host, port, and TLS fields
  (`previous.copy(enabled = false)`) so the editor still works when the draft is invalid
  and re-enabling compares against the real prior server.
- The LWS must be treated as an untrusted remote index:
  `setTrustedDaemon(false)` before login and after login, including failure paths.
  Cleanup that clears trust must inspect the checked Boolean result and record a
  background-sync fault/session reopen requirement if it fails.

**Connectivity requirements**

- Host, port, and TLS flag are stored separately; host is a DNS name, `.onion` address,
  `.i2p` address, strict IPv4 literal, or strict IPv6 literal. IPv6 may be entered with
  or without brackets; `normalizeHost` strips brackets for storage and `address`
  brackets it in the URI. `localhost` normalizes to `127.0.0.1`. Outer whitespace is
  rejected by `validateHost`; normalization trims input before storage.
- Reject scheme, credentials, path, whitespace, embedded port, malformed brackets,
  zones, non-literal bracketed hosts, and invalid ports.
- Default port is 8443; default scheme is `http://` for Tor/I2P and must be `https://` for
  clearnet except system VPN loopback. Remote custom SOCKS5 proxies require TLS for both
  LWS and full RPC nodes.
- `LwsConfig.validateTransport(config, transport)` is the single compatibility gate,
  shared with the settings UI, `AnonWalletHandler`, and the transport-change path.
- Saving a changed enabled/disabled LWS configuration validates and pauses the previous
  session, then requires a wallet restart to apply. A transport change can apply through
  `reapplyLightWallet(wallet, profile)` (stop refresh, re-apply proxy,
  `wallet.init(0, lightWallet = true)`, login, restart refresh); do not pretend an
  endpoint change applies to in-flight requests.
- Light-wallet sync height may legitimately trail the chain; do not apply the full-node
  height-difference reconnect rule to it.

## Invariants

- Limit wallet authentication to the public address and private view key.
  The operator can also observe full-scan and subaddress coverage requests,
  decoy queries and signed transaction submission. Review timing and
  correlation before adding fields or headers. Never send local address
  counters, wallet birth height, a seed or a secret spend key.
- `setTrustedDaemon(false)` before and after `lightWalletLogin()`. A failed login must
  leave trust false.
- `LwsConfig.validateTransport` must remain the only transport gate. Do not re-introduce
  `mode.usesEmbeddedTor` checks around LWS.
- `LwsConfig.validateHost` must remain strict: non-empty, <= 253 chars, no outer or
  inner whitespace, no `://`, `/`, `@`; DNS labels are alphanumeric with hyphen and
  alphanumeric ends, all-numeric hosts must be strict IPv4, and IPv6 must be a strict
  literal (optionally bracketed, no zone or malformed groups).
- `LwsConfig.validatePort` must remain 1..65535.
- Clearnet HTTP requires system VPN loopback (`localhost` or strict IPv4/IPv6 loopback
  such as `127.0.0.1` or `::1`; `localhost` normalizes to `127.0.0.1`).
- Loading an enabled record that is semantically invalid disables it (`copy(enabled =
  false)`) without crashing; saving enabled requires `validate(...) == null`.
- Do not log the host together with view-key material or wallet addresses in sensitive
  paths.
- Do not silently fall back to a full node if LWS login fails, and do not silently fall
  back to another LWS operator.
- Do not make LWS mandatory. It is optional and opt-in.
- LWS is optional in both flavors; NERO remains view-only and never gains spend
  capability. The settings path and the same consent/trust/transport rules apply.

## Procedure

1. **Classify the change.** Is it a privacy rule, a connectivity rule, or UI-only?
2. **Trace startup.** `AnonWalletHandler.startService` loads `LwsConfig`, overrides the
   daemon host/port, sets offline state, applies the proxy, constructs a `Node`,
   `wallet.init(0, lightWallet = true)`, logs in, and starts refresh.
3. **Preserve trust.** Set false before login and in every catch/failure path. Do not
   move `setTrustedDaemon(true)` into a shared path.
4. **Preserve transport binding.** Load `TransportConfig`, call
   `LwsConfig.validateTransport`, and let `TransportController` produce the endpoint. Do
   not call `TorService` from LWS and do not start embedded Tor for an external provider.
5. **Validate configuration.** Use `LwsConfig.validate` and `validateTransport`; add
   stable error codes, not raw exception text, for UI.
6. **Handle reconnect.** `MoneroHandlerThread.scheduleReconnect` invokes
   `AnonWalletHandler.reconnectCurrentWallet`, which re-inits and re-logs in for light
   wallets. `AnonWalletHandler.reapplyLightWallet(wallet, profile)` is the
   transport-change path. Keep the trust flag false in both. Cancellation during
   revalidation or reconnect must revoke the applied route and leave the wallet offline.
7. **Handle transport changes.** Pause refresh, apply the new proxy, re-init LWS, log in,
   and restart refresh. Validate LWS/transport compatibility before persisting a
   transport change, and keep the wallet offline and surface the error if incompatible;
   never connect over the previous transport. Offline signer startup clears both manager
   and wallet proxies before `init`.
8. **Update UI text.** The privacy warning, network compatibility status, TLS switch, and
   consent dialog are user-facing security disclosures; keep them accurate and
   translated.
9. **Prepare regression coverage.** Extend `LwsConfigTest`, transport tests and
   the native codec fixture where relevant. Reserve execution for authorized CI.

## Static checks

```sh
grep -rn "setTrustedDaemon" app/src/main/java/dev/uhden
grep -rn "lightWalletLogin\|isLightWallet\|lightWallet" app/src/main/java/dev/uhden
grep -rn "LwsConfig\|PREFS_LWS" app/src/main/java/dev/uhden
grep -rn "usesEmbeddedTor\|requires Tor\|LWS requires" app/src/main/java/dev/uhden
grep -rn "setDaemon\|setProxy\|reapplyLightWallet" app/src/main/java/dev/uhden/services/AnonWalletHandler.kt
python3 scripts/check-i18n.py
```

## Completion criteria

- [ ] A mempool row has zero height and cannot undo a confirmed spend.
- [ ] A local pending record remains reserved when the server omits it.
      Confirmation checks all locally verified input images before removal.
- [ ] The server cannot expand the subaddress window through mempool claims.
      Only locally verified outputs can extend labels inside the fixed bounds.
- [ ] View key/spend key handling is unchanged and documented.
- [ ] Trust is false before and after login, including failures.
- [ ] LWS uses the selected transport and rejects a destination from another network.
- [ ] Clearnet LWS except system VPN loopback requires TLS, and a remote custom SOCKS5
      proxy requires TLS for every destination.
- [ ] No LWS path calls `TorService` directly or starts embedded Tor for external modes.
- [ ] Host/port/scheme validation remains strict.
- [ ] No full-node or different-operator fallback on LWS failure.
- [ ] User consent precedes first view-key disclosure to a new server.
- [ ] LWS is documented as an untrusted index, not as anonymity or a trustless service.
- [ ] Light-wallet sync semantics preserved.
- [ ] UI discloses server trust, transport network, and TLS requirement in all locales.
- [ ] Runtime behavior marked unverified until CI/device testing.


Use profile-aware `LwsConfig.load/save`; MAIN preserves `lws*`, DECOY uses `decoyLws*`,
disabled by default. Never inherit operator consent between profiles. All consumers,
including service notifications/startup/node settings, must use this boundary. The TLS
loopback exemption uses strict DNS-free literal validation, never `startsWith("127.")`.
Profile-specific settings do not establish transport/circuit isolation or prevent linking
when the same operator is explicitly chosen for both profiles.

After suspending for proxy acquisition, compare the active wallet/profile, LWS settings, and transport against the validated snapshot before configuring the native client. This guard is not a lifecycle lease for native I/O.

## Session changes and recovery

A transport edit belongs to the wallet and profile that initiated it. Capture
both before dispatch. After waiting for settings persistence and for the
network mutex, reject a changed owner or inactive LWS backend. Bind shared
proxy and daemon helpers to that same wallet. An enabled preference on an
active full-node wallet takes effect only at the intended wallet restart.

Treat applying daemon trust as a checked operation. All LWS logins use
Wallet.loginToUntrustedLws so a failure before login prevents disclosure
and a failure restoring the untrusted state prevents refresh. Offline cleanup
may attempt to clear trust after pausing the wallet.

When `LwsConfig.save` cannot commit, restore the previous endpoint fields but
force `enabled = false`; do not leave view-key disclosure enabled in memory. Test
consecutive saves on the same screen, including A to B to A, disable
then enable, stale dialogs and a profile switch during startup. Check the
saved baseline again inside the handler and compare both `baseline` and
`approved` in `LwsConsentApproval`. Malformed ports must never become 8443.
The TLS exception cannot cross a SOCKS boundary, and a remote custom SOCKS5
proxy requires TLS for both LWS and RPC. Confirm the previous session stays
paused after write failure, including a failed disable attempt where the
saved endpoint is preserved. Clear Tor event state on profile/wipe changes
and verify local validation/static checks only; runtime DNS/TLS/wallet2
behavior remains unverified without CI/native/device evidence.

### Native wire and scan review

Compare the server dispatch table, RPC writers, import status strings and
REST fixtures against the [adapter](../../../external-libs/lws/lws_client.h).
Preserve the server lookahead and fixed coverage window. Never disclose local
restore height or counters. Require explicit scan approval, matching heights
and prior output continuity. Keep private view-key copies scoped and remove
upstream diagnostic excerpts before compiling. Check the CI fixture with
malformed and incomplete responses. Its synthetic transport cannot verify
a live server or the Android trust store.

Keep wallet2 offline during LWS endpoint setup. After initialization, call
`requireLwsSession` before enabling the native HTTP connector, immediately
before login and again after login. Keep refresh paused until the last check.
Review all three paths in `scripts/check-anonymity-boundaries.py` whenever
startup, transport changes or reconnect move between methods.

Verify that all profile keys exist before treating saved LWS settings as
enabled. Never fill a missing TLS flag or port with editor defaults for login.
Derive progress from the scan height, clear it on completion or disconnection
and keep NERO's trusted-node requirement for importing unknown key images.

## Maintenance & Continuous Learning

Review the pinned client and server together whenever a wire field changes.
Document what the operator learns and distinguish parser checks from evidence
of live synchronization.

Review the [native request flow](../../../docs/architecture/light-wallet-server.md)
and apply the [documentation procedure](../documentation/SKILL.md).
