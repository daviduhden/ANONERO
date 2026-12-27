# Validation plan for future releases

Use this plan to decide what to verify for a change and record gaps
before distribution. The [release history](../reference/release-history.md) describes past
results. Unchecked items here require fresh evidence for the candidate.
They do not imply that a published version failed a test.

Use disposable wallets and controlled endpoints. Never use real funds
or production credentials for automated tests. Keep private reports
separate and exclude secrets, wallet data and network identifiers.
Record the commit, app, build type, ABI, Android version, device or
emulator, workflow attempt, expected behavior and observed result.
Keep build, physical device, live network and legal evidence distinct.

- [Candidate checks](#candidate-ci)
- [Device matrix](#device-matrix)
- [Failure and recovery scenarios](#failure-and-recovery-scenarios)
- [Distribution decision](#distribution-decision)

## Candidate CI

Select a commit on `main`. Use a protected annotated `v<SemVer>` tag for distribution.
Compare both flavors on the same SHA. Preserve initial reports and review
compiler warnings even after a successful retry. Require JVM results,
Android Lint and JNI assembly for every flavor and build type, static
checker regressions, localization, native archives and API 35
instrumentation for both debug products. Follow the [CI guide](ci.md).

## Device matrix

Cover API 29, 35 and 37, both ARM ABIs and a 16 KiB arm64 device. Record the
observed result for each applicable app. Emulator translation alone does not
cover native hardware behavior.

| Exercise | Required result |
| --- | --- |
| Sign Unicode and embedded NUL on account 1, change account during PIN entry | Verify the exact text with account 1. Reject account 0 and discard stale results. |
| Duplicate output key, spent output, concurrent refresh during freeze or thaw | Refuse ambiguous targets. Verify the persisted flag after reopen. |
| Switch accounts during multi-recipient preparation | Discard the old form and prevent review under a different owner. |
| Replace a wallet clipboard copy, deny clipboard access, then lock | Expiry leaves unrelated text alone. Clipboard exceptions cannot prevent locking. |
| New wallet, Polyseed, legacy restoration, NERO view-only import | Reopen the same wallet and restore height. Reject a spend wallet in NERO. |
| Lock during refresh, low memory, restart, failed Keystore operations | No unlock on failure, no background spend capability or crossed profiles. |
| Accounts, new subaddresses, freeze/thaw, coin control, history and notes | Changes survive reopen. No accidental reuse, partial list or account-wide sweep. |
| Single payment, pay to many, altered recipients, failed store and disconnect | Exact atomic rows and fees. Block mismatches. Reconcile acceptance before any retry. |
| NERO pay to many with missing key images | Export outputs, scan key images, keep form inputs and exact rows, and block signed-file relay. |
| Message signing, output and key-image exchange, multipart QR | Verify the correct message. Reject changed data and incomplete imports. Dismissal releases the camera. |
| Offline ANON signing with NERO single and multi-recipient requests | Check all outputs, change and fees. Refuse mismatched sessions or unverified NERO relay. |
| Corrupt preference types and stale legacy routes | No crash or unauthorized route/LWS login. Disable corrupt LWS consent, keep stealth redaction, lock corrupt throttle state, and remove wrapped/legacy secrets. |
| Failed pending construction, restored backup v1–v4 and interrupted wipe | No reviewable failed draft. Reject v0 and envelope/version mismatches. Legacy and current key material, active-profile transport/active-node/LWS keys and notifications are cleared; surviving profile keeps its settings. |
| Embedded Tor crash/restart, rapid stop/start and stale callback | Reject non-loopback/invalid ports, confirm daemon-off before wipe deletion, reapply only the captured session, and remain offline on any mismatch; external modes never start it. |
| Profile switch, transport apply, reconnect and wipe | Route and active-node/LWS keys stay per profile; preference-only changes keep the route; failures clear trust/sync state and leave no active native call racing close. |
| VPN loss/replacement, registration failure and offline signer | No direct fallback or stale authorization; registration retries fail closed; background sync/offline signer emit no traffic without an applied route. |
| Legacy backup nodes and restored active endpoint | Strict host validation, TLS default for clearnet, untrusted import, incompatible legacy active node leaves onboarding node setup. |
| Lock overlay, open dialogs/sheets, Back/TalkBack and seed-load failure | No underlying interaction while locked, no dialog above the overlay, and no seed confirmation without a loaded seed. |
| Restore preview duplicate submit, outside tap and process recreation | One extraction attempt, no stuck spinner, and state persists across recreation. |
| Backup migration, low disk space, interrupted restore, failed close | Original recovery material remains available. No plaintext export or profile substitution. |
| Stealth, clipboard, notifications, recents and decoy wipe | No stale activity notice, progress or secret in stealth. Other profile remains usable. |
| Four locales, light/dark, TalkBack, large text, narrow portrait width and tablet | No hidden recipients or unreachable actions. Inspect launch screens, icon identity, dialogs and denied camera recovery. |

Verify the restore chooser and confirmation dialogs with large text. MainActivity is
portrait-locked; test non-locked Compose dialogs and previews in landscape where applicable.
Check single actions, button pairs, wrapped labels, cancellation and dismissal.

Repeat RPC and supported LWS checks over embedded Tor, Orbot, InviZible Tor,
i2pd, InviZible I2P, I2P for Android, custom SOCKS5 and system VPN. Use
controlled traffic capture outside the app. Check startup and reconnection
with invalid TLS, DNS failures, proxy restarts, IPv4/IPv6 proxy literals,
VPN replacement and exhaustion of callback registration. Deny mismatched
networks. Confirm no cleartext fallback or login to an unapproved server.

## Failure and recovery scenarios

Use the matrix for the expected result and the following cases to
exercise failures that a normal device walkthrough can miss.

### Wallet access and recovery

- [ ] Race output and history refresh with account changes, close and background
  sync. Audit pending handle disposal against concurrent review, export and close.
- [ ] Run clean native builds with the updated patches for both ARM targets.
  Exercise nonzero-account message signing and clipboard access denial.
- [ ] Check corrupt preferences with a stale legacy proxy and RPC destination.
  No connection or LWS login may occur until a valid configuration is chosen.
  Cover wrong-typed wrapped secrets, PIN throttle, stealth, transport and LWS
  values, plus legacy `walletKey-` removal and failed key deletion.
- [ ] Validate opening, wrong credentials, failed setup and failed close on both
  ABIs. Confirm rejected sessions cannot sync or overwrite recovery files.
- [ ] Restore both v4 copy types and legacy v1–v3 backups on a second disposable
  device. Interrupt migration, encryption and rollback. Check profile isolation,
  missing keys, low storage and process death before removing any recovery copy.
  Reject version 0 and mismatched legacy/AEAD envelopes; exercise duplicate restore
  submit and outside dismissal.

### Payments and offline exchange

- [ ] Exercise payments and sweeps on a private test network. Compare recipients,
  fees, change, account and selected inputs before signing. Reject unsupported imported
  multi-transaction sets. Check that failed storage withholds signed export and
  accepted broadcasts cannot be accidentally retried.
- [ ] Verify offline ANON and view-only NERO exchange. Include single- and
  multi-destination unsigned requests, fresh NERO wallets with unknown key images,
  output/key-image import refreshes, long `tx_payment_id` URIs and immediate review
  navigation. Exercise bounded UR payloads around the 2 MiB limit, animated QR encode
  failure and file-only fallback, rejected UR scans in recipient fields, symlink scratch
  files, failed unsigned imports preserving an existing draft, QR cancellation cleanup,
  restore from versioned key payloads, and confirm signed-file relay stays disabled in both
  builds. Keep NERO signed-file relay blocked pending native validation of the same
  submitted object, including substituted outputs, fees and change. Do not promise
  end-to-end relay.

### Network and native boundaries

- [ ] Verify SOCKS DNS, HTTP/TLS behavior, VPN loss and exclusions, in-flight
  refresh and LWS consent on real devices. Exercise LWS IPv6 literal entry and
  bracketed URIs, A to B to A and stale-baseline consent dialogs, disable with an
  invalid draft preserving the previous endpoint, invalid saved LWS records loading
  disabled, and remote custom SOCKS5 proxy TLS enforcement for both LWS and RPC.
- [ ] Exercise embedded Tor crash/restart,
  rapid stop/start, stale listener callbacks, loopback endpoint rejection,
  confirmed daemon-off before wipe and new SOCKS endpoint recovery. Confirm
  external modes never invoke the embedded runtime and Orbot/InviZible/i2pd/I2P
  Java use loopback unauthenticated SOCKS5 (HTTP/SAM/control ports rejected).
  Review native full-node trust separately from saved node ranking. Check
  cross-profile transport/active-node/LWS isolation, surviving profile after wipe,
  shared node-catalog/Tor-directory limits and pre-unlock startup behavior.
- [ ] Verify wallet open/wipe/reconnect serialization against in-flight native
  calls, transport-loss trust/sync cleanup, offline-signer and background-sync
  traffic gates, VPN registration retry, and legacy backup node validation and
  TLS defaults. Confirm native refresh/proxy/offline exception containment.
- [ ] Exercise native/JNI safety regressions on both ARM ABIs with CheckJNI:
  listener callback delivery during close, stale history/coins handles, failed
  staging disposal, restore-height verification, invalid hash variants, non-empty
  message verification, R8/minified smoke build only if minification is enabled,
  and patch-series lock/UR/Polyseed/coin-control regressions. Validate 16 KiB ELF
  alignment for all packaged libraries and verify patch hunk counts with
  `git apply --numstat`.

### Interface and lifecycle

- [ ] Verify localized layouts and copy on device in all four languages: long
  Spanish/Russian strings, Chinese terminology, plurals at 0/1/2/5/many counts,
  accessibility descriptions, notification channels and onboarding/error dialogs.
  Confirm hardware/device rendering matches the static catalog checks.
- [ ] Verify UI/UX regressions on a constrained Android device in light, dark and
  system themes: 320 dp width, 200% font scale, TalkBack traversal (MainActivity is
  portrait-locked; exercise non-locked Compose previews/dialogs in landscape where applicable),
  IME-open dialogs/forms, PIN error announcements, camera-denied/bind-failure
  recovery, LWS disabled/save feedback, Decoy creation progress, wipe lock/unlock
  and failure exit, onboarding completion without a second PIN prompt, and route
  payload cleanup on back vs rotation. Check long Spanish, Russian and Chinese
  translations and contrast of neutral surface/outline/error tokens.
- [ ] Profile resource use on a constrained Android device: idle background sync,
  embedded Tor startup, long sync progress, notification updates, wallet history
  refresh, log persistence, backup encryption/copy and QR export memory. Verify no
  duplicate refresh/rescans, bounded notification churn, and no regressions in
  fail-closed transport or lock behavior.
- [ ] Exercise stabilization regressions: lock during open/restore, refresh/resync during
  close, backgrounding during permission prompts and document pickers, rotation during
  wipe/restore/onboarding, clipboard access denial and marker recovery, cancellation of
  Send/PayToMany preparation, and partial wipe/restore recovery on disposable devices.
- [ ] Exercise Kotlin lifecycle/concurrency regressions: double-tap onboarding save,
  node preference rollback and cancellation, account/subaddress/freeze store failure
  rollback, lock-screen cleanup updates, theme/system-bar switching, offline masking and
  LWS consent with a changed transport snapshot. Verify on Android 10 and current API
  levels.
- [ ] Validate lock, stealth, background sync, decoy, duress and wipe during
  interrupted operations. Check Back, pointer and TalkBack isolation of the lock
  overlay, open dialogs/sheets, seed-load failure, QR lock transitions and stale
  notification cleanup. Check KeyStore failures with and without StrongBox.
- [ ] Exercise process death during onboarding credential commit before wallet
  creation, backup restore before binding, and profile wipe after native close.
  Verify startup reconciliation or a retryable cleanup path; a partial profile must
  not permanently block onboarding or leave a stale unlocked session.
- [ ] Verify on device the implemented fail-closed lock for ANON LWS, offline, and
  unapplied-route sessions where wallet2 cannot remove spend capability with background
  sync: the native wallet closes and unlock requires a fresh PIN-authenticated reopen.
  Verify backup export serialization with lock/transport transitions and recovery seed
  failure paths.

## Distribution decision

Verify every APK. For each [previous stable release](../reference/release-history.md),
check an in-place update with the matching package ID and signer.
Compare launch, sync, memory and battery measurements under the same test
conditions. Advance only after explicit review of the remaining risks.

Before approval, lock during LWS consent, log export, QR import, backup
password entry and transaction review. Verify dismissal or denial of each
sensitive action, including late file-picker results. Repeat with low disk
space and after a profile change. Record the result and any unresolved risk for each case.

- [ ] Complete the [device matrix](#device-matrix) and resolve regressions from
  previous releases.
- [ ] Review compiler diagnostics including bc-ur shifts, easylogging++ nullability,
  deprecated APIs and Boost build output for each ABI. Check actual native
  linkage, CheckJNI, callbacks during teardown and memory pressure.
- [ ] Obtain clean owner-authorized Tests and Release results on the candidate
  with lint and JVM reports for all six variants, both instrumented results
  and no skipped required gates.
- [ ] Verify both app updates in place, signer pins, APK inventories, 16 KiB
  devices, library loading and checksums. Complete the third-party license and
  notice inventory (Android/native artifacts, patch provenance, fonts and
  artwork), resolve LGPL/GPL static-linking, source/notice distribution,
  copyright-year, custom signing-alias and tag-signature policy questions, and
  protect release environments before publication.
- [ ] Obtain separate owner decisions for any tag, workflow or publication.
- [ ] Confirm main-only deployment and protection of the exact candidate tag.
  Keep required reviewers. Review the draft ID, tag, notes, APK signatures
  and remote digests before authorized publication.
