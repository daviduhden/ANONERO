---
name: monero-lws
description: "Use for optional Monero Light Wallet Server configuration, consent, wallet2 login, native REST responses, scanning, recovery or UI in either app. Covers operator exposure, daemon trust and transport binding."
---

# Monero Light Wallet Server integration

## Anonymity and privacy boundary

The LWS operator receives the public address and private view key.
It can link incoming amounts and timing to scan requests, decoy
queries and signed submissions. Login failure cannot undo disclosure.
A different provider or route may add observers. Prefer a server the
user controls. Never switch operators silently, send the seed or
private spend key, or promise anonymity through LWS.

## When to use

Apply this procedure to LWS settings, storage, migration, login,
refresh, transaction construction or relay. Pair it with
[transport review](../tor-networking/SKILL.md) for all route changes.
Preserve opt-in use in both flavors and NERO's view-only role.

## Read first

Read [wallet safeguards](../../wallet-safety.md), the
[native LWS contract](../../../docs/architecture/light-wallet-server.md),
[backend decision table](../../../docs/architecture/network-transport.md#light-wallet-server)
and [threat model](../../../docs/security/threat-model.md). Record the
asset, disclosure, failure paths and rollback before editing.
Under [the Android package](../../../app/src/main/java/dev/uhden/),
trace each boundary in order.

| Boundary | Files to inspect |
| --- | --- |
| Profile and consent | `util/PrivacySettings.kt`, `util/Prefs.kt`, `util/WalletProfiles.kt` |
| Editor and backend state | `ui/home/settings/LwsSettings.kt`, `NetworkEditorState.kt`, `NetworkSettings.kt`, `NodeSettings.kt`, `ProxySettings.kt` |
| Route | `network/TransportModels.kt`, `TransportController.kt`, `NodeSelectionPolicy.kt` |
| Wallet lifetime | `services/AnonWalletHandler.kt`, `MoneroHandlerThread.kt`, `WalletState.kt`, `model/Wallet.kt`, `WalletManager.kt` |

For native changes read the [JNI rules](../../../app/src/main/cpp/AGENTS.md)
and [native build rules](../../../external-libs/AGENTS.md). Compare
`anonero.cpp`, patches 0011 and 0012, `external-libs/lws/lws_client.h`
and `lws_contract.cpp` against the pinned revisions.

## Anonymity, privacy, and connectivity

Use the [destination and TLS rules](../../../docs/architecture/network-transport.md#choose-a-route)
for RPC and LWS. Keep the existing wallet2 HTTP connector. Never add
an independent LWS proxy, browser check, DNS resolver or HTTP client.
An available provider cannot authorize disclosure.

Keep `LwsConfig.validateTransport` as the common compatibility check.
It rejects invalid transports and mismatched networks. Require TLS for
clearnet except direct system VPN loopback. A remote custom SOCKS5
proxy requires TLS for all networks. A loopback service reached over
SOCKS may run on the proxy machine.

## Invariants

- Validate the host separately from port and TLS. Use
  `LwsConfig.validateHost` and `validatePort`. Reject blank names,
  names over 253 characters, whitespace, schemes, paths, credentials,
  embedded ports, numeric lookalikes, bad brackets and IPv6 zones.
  Require valid DNS labels or strict IPv4 or IPv6 literals. Normalize
  `localhost` to `127.0.0.1`. Store IPv6 without brackets and bracket
  it in the URL. Loopback detection must use parsed literals.
- Accept ports from 1 through 65535. Port 8443 is an editor default.
  Never substitute it for missing or malformed authorization data.
- MAIN retains `lws*` preferences. DECOY uses `decoyLws*`. A fresh
  profile starts with LWS disabled. Check for settings left by a prior
  wallet even when file and credential checks allow creation. Never
  transfer consent to a new wallet. Review the
  [profile reset](../../../docs/architecture/overview.md#creating-a-new-profile)
  and its failure paths. Profile separation cannot ensure separate circuits.
- `LwsConfig.load` supplies editable fields. Use `loadForSession` for
  every backend decision. Only a pristine profile or an intact explicit
  choice can select RPC or LWS. A null result blocks both. An invalid
  enabled record must never look like permission to use a full node.
- Bind `LwsConsentApproval(baseline, approved, transport)` to the
  initiating profile and wallet. Require consent before enabling or
  re-enabling LWS and when the host, port or TLS setting changes on an
  enabled endpoint. Compare the route the user reviewed before saving.
- Never grant daemon trust in light mode. An LWS cannot authorize a
  key image import. Keep [RPC approval](../../../docs/architecture/network-transport.md#full-rpc-node)
  separate from LWS login and from the catalog trust label.
- Keep endpoints, keys, wallet data and server responses out of
  diagnostics. Use localized error codes for UI failures.

## Procedure

1. Trace the editor draft, saved profile snapshot and active wallet
   mode separately. Cover loading, invalid data, pending enable,
   pending disable and active sessions. A failed read or commit must
   not display a successful save.
2. Follow `saveLwsSettings` under the wallet network lock. Recheck
   owner, profile, lock, baseline, approved endpoint and route at
   every relevant suspension and under the provisioning guard.
   Revoke the current route before writing changed settings.
3. For startup, reconnect and `reapplyLightWallet`, verify the
   session choice, host, port, TLS and destination before acquisition.
   Acquire the route through `TransportController`. No light-wallet
   code should start embedded Tor for an external provider.
4. Keep HTTP offline during setup. Apply the same authorized proxy
   to manager and wallet. Initialize with `lightWallet = true` and
   no RPC credentials. Check `requireLwsSession` before enabling HTTP,
   immediately before login and after login. Compare the exact URL,
   wallet, manager, profile, proxy strings and route generation.
5. Call `Wallet.loginToUntrustedLws`. Check the return value of
   `setTrustedDaemon(false)` before and after login, including failure
   paths. Withhold refresh on failure. If clearing trust fails, fault
   the session and require an authenticated reopen.
6. Confirm the final binding before refresh. A scan can legitimately
   trail the chain. Use the scan height for progress and clear stale
   progress on completion, invalid state or disconnection. Never use
   the full-node lag rule to restart a light scan.
7. Trace lock, cancellation, route loss and reconnect during every
   network phase. Drop stale results and leave failed sessions offline.
   Route checks cannot interrupt a blocking native call or prove
   socket closure. No failure authorizes a different backend.
8. Keep consent, repair, TLS, operator exposure and restart notices
   consistent in all four languages. Compare the source with the
   published tag before changing the [user guide](../../../docs/user/light-wallet-server.md).

## Static checks

```sh
rg -n 'LwsConfig|LwsConsentApproval|PREFS_.*LWS' app/src/main/java
rg -n 'loginToUntrustedLws|lightWalletLogin|setTrustedDaemon|requireLwsSession' app/src/main
rg -n 'lws_client::invoke|m_response_limit' external-libs/patches
python3 scripts/check-i18n.py
```

Read `scripts/check-anonymity-boundaries.py` alongside all three
login paths. A matching source marker cannot establish runtime safety.
Check `LwsConfigTest`, `LwsPersistenceTest`, `LwsProfileIsolationTest`,
`NetworkEditorStateTest`, `UntrustedLwsLoginTest` and
`WalletStateSyncTest`. Add synthetic regressions for changed behavior.
Reserve application and native execution for authorized CI.

## Completion criteria

- [ ] Missing, partial, mistyped and noncanonical settings select only
      the intended state. Explicit disabled recovery and fresh consent
      both work without guessing an endpoint.
- [ ] No credential or consent crosses profiles or wallet replacement.
      A reconnect requires fresh login to the approved endpoint.
      Failed saves and rejected edits cannot approve a different server.
- [ ] The provider, destination and TLS policy agree with the exact
      approved endpoint before login. No silent fallback exists.
- [ ] View-key disclosures and additional operator observations are
      documented. No logs contain wallet data or response excerpts.
- [ ] Native review covers the wire contract and recovery cases below.
- [ ] Report static evidence, tests added, tests actually run and open
      device checks separately.

## Session changes and recovery

Disabling must preserve the previous endpoint fields, including when
the draft is invalid. If the first write fails, `LwsConfig.save`
attempts to restore the prior host, port and TLS setting and remove
the decision flag. The partial record requires explicit repair.
If both writes fail, disk state is uncertain. Keep the route revoked.
Check persisted state on reopen. Never treat an editor's disabled
default as a successful repair.

Switching between RPC and LWS requires reopening the wallet. If
already in light mode, applying transport settings can use a newly
approved endpoint before restart. A compatible new route can reuse
existing endpoint consent. Exercise consecutive edits on one screen,
A to B to A, disable then re-enable, canceled confirmation, changed
route, profile replacement, same-mode reapply and failure of each write.

### Native wire and scan review

Compare server dispatch, RPC writers, import status strings and
fixtures with the [adapter](../../../external-libs/lws/lws_client.h).
Match every requested path to the HTTP limits in 0011 and the calls
in 0012. Keep the receive and body budgets, deadline, complete JSON
validation and reader collection limits. Wipe scoped view-key and
request copies. Do not promise complete erasure.

Preserve fixed coverage and server lookahead. Never send local address
counters or restore height. Require free approved scanning, matching
heights, verified output ownership and continuity of prior transfers.
Pool rows must have zero height. They cannot expand address coverage
or undo confirmed spends. Only locally verified confirmed outputs
can extend address indices inside the scan window.

Keep pending inputs reserved if the operator omits a transaction.
For confirmation compare every locally verified input image before
removing a pending record. A matching hash alone is insufficient.
Never retry an interrupted submission automatically.

The Linux codec fixture checks synthetic replies, including malformed
and incomplete input. It cannot verify live server behavior, Android
trust stores or socket limits. Record missing coverage against the
[native verification matrix](../../../docs/build-and-release.md#native-lws-verification).

## Maintenance & Continuous Learning

Review the pinned client and server together whenever a wire field
changes. Update the [native request flow](../../../docs/architecture/light-wallet-server.md)
and apply the [documentation procedure](../documentation/SKILL.md).
Keep changes in disclosure, repair and authorization visible in
technical references and distinguish them from released behavior.
