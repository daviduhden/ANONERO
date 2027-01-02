# Wallet safety checks

Use this checklist before editing a wallet, security, UI, storage or
network boundary. Apply the [engineering review](engineering.md#critical-anonymity-privacy-and-security-tasks).
The [threat model](../docs/security/threat-model.md) distinguishes
implemented controls from limits and assumptions. The requirements
below are review criteria. Verify their actual coverage in each path.

## Anonymity, privacy, and security invariants

1. Minimize metadata, persistent identifiers, observable requests and
   unnecessary trust. Do not introduce tracking, telemetry, external
   diagnostics, an unapproved network path or a silent downgrade.
2. Refuse uncertain spending, missing keys, failed authentication and
   incomplete review. Never trade fund safety or recovery for anonymity.
   Stop and report conflicts before weakening a safeguard.
3. Keep the seed and spending material inside authorized wallet,
   recovery, backup and display paths. Allow private view-key transfer
   to another wallet only through explicit user action. For network
   disclosure, bind the login and every later request carrying the key
   to the approved LWS endpoint, profile and session.
4. Never put secrets in logs, notifications, clipboard, crash messages,
   intents, routes, persisted UI state or fixtures. Only use synthetic
   values for examples and tests. Do not log addresses, amounts,
   credentials or identifying provider details.
5. Protect MAIN and DECOY independently. Preserve separate wallet files,
   wrapped secrets, hashes, restore heights, service settings and active
   node keys. The saved node catalog, diagnostics, cache and embedded Tor
   directories are shared. Do not infer circuit isolation from profiles.
6. Treat each native result, handle, callback, imported file, QR code and
   remote response as untrusted. Never let a C++ exception cross JNI.
   Keep the existing Monero cryptographic and transaction engine.

### Required anonymity review for every feature

Identify exposed information, who could associate it with prior
activities and how to reduce the exposure without harming funds.
Include failure behavior, remaining risks, compatibility, checks and
rollback. Preserve reusable findings in the affected guides. Keep
private diagnostics out of tracked documentation.

## Compatibility guards

### Wallet lifecycle contracts

- Keep one managed slot reserved through native close. A hidden wallet
  can still own its files. Auxiliary backup and decoy wallets remain
  in the retained registry until close succeeds. Guard deletion against
  both owners. Never publish success or delete credentials on failure.
- Validate acquisition before background setup. Reject mismatched
  watch-only state. Check Kotlin declarations, native types, model
  constructors and callback descriptors against the
  [JNI contract](../docs/architecture/jni-boundary.md). Propagate
  conversion errors. Partial lists cannot represent successful
  history or output snapshots. CI must also check generated descriptors,
  linkage and native lifetime on both ABIs.
- Publish the overlay and clear sensitive route data, clipboard and
  cache before waiting for network locks. Block Back, pointer and
  accessibility access underneath. Dismiss dialogs and sheets. Clear
  exposed drafts. A failed seed load must block confirmation.
- Keep spending unavailable while locked. In ANON, require successful
  native background sync with an applied full-node route or close the
  session for LWS, offline or unapplied routes. NERO can hold a live
  view-only session under the overlay. A transition fault can leave
  keys live. Keep the lock and require a fresh PIN-authenticated open.
- Keep the overlay until native unlock or fresh open and session cleanup
  complete through main-thread handoff. Use the process-owned wallet
  scope. Route draft disposal through the `WalletState` callback installed
  by `AnonWalletHandler` so JVM fault tests do not load the native library.
- Recheck decoy creation and duress PIN submission before launching a
  second operation. Preserve an unacknowledged seed only in the protected
  live flow, never in saved state. Do not disclose a profile through
  errors, labels or navigation. Profile removal must cover legacy and
  current key references and only its own service and active-node keys.

### Network authorization

- Follow the [provider matrix](../docs/architecture/network-transport.md#choose-a-route)
  for both RPC and LWS. Embedded Tor is the default. Keep the shared
  transport editor on legacy onboarding paths. Clearing the host must
  clear active node fields. A missing compatible node leaves the wallet
  offline. Never invent a destination.
- Require the selected proxy in Tor, I2P and custom SOCKS modes. Reject
  malformed hosts, ports and endpoint networks. Remote custom proxies
  require TLS. Never infer a local LWS through SOCKS. Only system VPN
  permits proxy-free network access and a cleartext loopback exception.
  Require the active VPN and successful monitoring. After registration
  failure, retry only on a new authorization. Detection cannot prove
  coverage of this app or existing sockets.
- Serialize open, wipe, route changes, LWS writes and reconnects with
  the wallet network lock. Recheck wallet, profile, service and applied
  proxies after waiting. Distinguish route changes from node ordering.
  Refresh callbacks cannot authorize reconnecting an offline wallet.
  Fresh unlock must wait for route/wallet startup readiness; a lock
  requested while no wallet is visible still clears sensitive state.
- Clear applied and recovery state under the transport lock on failure.
  Revoke native access, trust, UI connectivity and synchronization
  status. A failed revocation needs fresh authentication. Check failed
  node writes for exact restoration of key presence as well as value.
  Clearing the manager endpoint or locking/closing the wallet must
  revoke native manager RPC/DNS authorization without a blocking
  empty-address write. Authorize manager RPC/DNS only for plaintext
  clearnet RPC, never TLS, LWS, onion or I2P.
- Reject failed pending-draft disposal or close until ownership is
  reconciled. A failed disposal retains the wrapper; closing must not
  silently free a handle still reachable by review.
- Serialize embedded Tor actions. Identify each listener update by run.
  Require a valid loopback endpoint. Reject stale callbacks and recover
  only the captured wallet, profile, route and LWS snapshot. Stop Tor
  after failed wallet startup. Preserve the guard for a possibly running
  daemon and schedule confirmed shutdown after a partial start. Never
  treat an asynchronous stop request as observed shutdown.
- Clear transient Tor events on start, stop, disposal, profile switch,
  lock and wipe. Finish diagnostic cleanup even across cancellation.
  Allow only reviewed, fixed persistent events.

### Native light wallet contract

Keep `LwsConfig.load` for editing. A session must use
`loadForSession` with the correct profile. An invalid or partial choice
cannot authorize RPC fallback or view-key disclosure. On failed writes,
retain the previous editable fields and revoke the decision. Test
failure of that recovery write separately. Recheck the latest baseline,
host, port, TLS and route on approval. Enabling or changing the server
requires informed consent. Disabling preserves the saved endpoint.

Keep `setTrustedDaemon(false)` before and after LWS login. Recheck the
profile, proxies and exact URL around login. Never transmit a seed or
spend key. Review decoy, coverage and submission queries for linkability.
Keep scan origin and provisioning independent of local activity. A
pending import cannot count as a complete scan. Require coherent heights,
owned outputs, consistent totals and current authorization before
publishing a snapshot. Preserve snapshot-before-transfer lock ordering.
Release both locks before callbacks.

Keep the [client contract](../docs/architecture/light-wallet-server.md),
fixtures, localized disclosure and pins synchronized. Require live ARM
interoperability and routing evidence separately from the isolated codec.

### Account-scoped operations

- Capture `WalletState.accountOwner` before dispatch. Recheck
  `isCurrentAccount` before using or publishing account data. Never
  default a missing signing address to account zero. Serialize each
  native history or output refresh through conversion using one wrapper.
- Match the original ordered rows, account, amounts, sweep decision,
  payment ID, draft kind and exact native draft through construction,
  review and execution. Capture the wrapper identity and single amount
  in the process-only request; clear the retained request on lock.
  Reject replacement before the first review lookup as well as
  afterwards and reject wrong-kind or cross-role imports. Dispose of
  failed native objects. Imported signing summaries come from wallet2.
  Require an explicit visible review.
- Switching from Send with a manual coin selection to Pay to many must
  not silently imply that the selection is retained. Require an explicit
  transition or carry the selection into construction.
- Keep signed-file relay disabled in both builds. Any future change
  requires wallet2 validation of actual outputs, fees, payment ID and
  change against the intended payment and submission of that same
  object. Preserve the private declaration and static call-site guard.
  Include substitution and multiple-transaction fixtures in CI.
- In NERO, check unknown key images before enforcing a view-only balance.
  Recheck the actual full-node target before the approved import.
  Consume the decision once and compare the native RPC URL under the
  snapshot lock. Keep wallet-wide trust disabled and verify reset
  after every attempt. Check concurrent native refresh independently.
  Refresh after import before resubmission.
- On Receive, issue a fresh address for a new request. Keep the selected
  index stable across recomposition and live-entry recreation without
  persisting a private payment request. Reject callbacks for old owners.
  Clipboard expiry may inspect its one-copy marker only. Distinguish
  explicit clearing on lock from timed expiry.

### Recovery and exchange

- Reject backup export in NERO and DECOY before accessing MAIN scratch
  files. Serialize export with the network lock. Reject blank recovery
  seeds. Preserve the [archive credential matrix](../docs/security/threat-model.md#archive-authentication-and-credentials)
  and readers. New writes require authenticated v4 with an independent
  password. Never weaken parameters or retry a PIN on a seed-keyed v4
  failure. Keep v1 CBC read-only.
- Bound encrypted, decrypted, per-entry and total bytes separately.
  Keep plaintext archives in private `tmp_backup`, extracted files in
  private `tmp_extract` and retry cleanup on discard and startup.
  Keep seeds and node credentials out of previews.
- Verify empty targets before clearing stale endpoint approval. Never
  import an active server, RPC credentials or a trust flag from an
  archive. Validate optional catalog candidates, their serialized
  network and TLS policy, and protect the other profile. Review automatic
  selection separately.
- Wrong types must not grant access. Distinguish wrapped-secret
  `ABSENT`, `PRESENT` and `CORRUPT`: only absence enters the legacy
  snapshot/PIN path; corrupt fails closed, preserves recovery files and
  rejects misleading backup classification. Deny malformed credential
  hashes, keep corrupt PIN throttles locked and preserve stealth
  redaction. For migration details see
  [compatibility](skills/compatibility-migrations/SKILL.md).
- Serialize QR and file exchange with wallet ownership. Bound animated
  QR payloads to 2 MiB. Clean up scratch files on each exit and preserve
  a valid draft when a replacement import fails. Use
  `NeroKeyPayloadCodec` for versioned view-only transfers. Reject
  unknown versions, malformed keys and role-mismatched operations.
  Document that exported signed files need an external broadcaster.
