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
- [Window and accessibility coverage](#window-and-accessibility-coverage)
- [Failure and recovery scenarios](#failure-and-recovery-scenarios)
- [Distribution decision](#distribution-decision)

## Candidate CI

Select a commit on `main`. Use a protected annotated `v<SemVer>` tag for distribution.
Compare both flavors on the same SHA. Preserve initial reports and review
compiler warnings even after a successful retry. Require JVM results,
Android Lint and JNI assembly for every flavor and build type, static
checker regressions, localization, native archives and API 35
instrumentation for both debug products. Follow the [CI guide](ci.md).
Check the variant in each report. A job that fails during task selection
produces no test verdict. An omitted emulator job cannot count as a pass.

## Device matrix

Cover API 29, 35 and 37, both ARM ABIs and a 16 KiB arm64 device. Record the
observed result for each applicable app. Emulator translation alone does not
cover native hardware behavior.

| Exercise | Required result |
| --- | --- |
| Sign Unicode and embedded NUL on account 1, change account during PIN entry | Verify the exact text with account 1. Reject account 0 and discard stale results. |
| Duplicate output key, spent output, concurrent refresh during freeze or thaw | Refuse ambiguous targets. Verify the persisted flag after reopen. |
| Switch accounts during multi-recipient preparation | Discard the old form and prevent review under a different owner. |
| Replace a wallet copy before expiry, deny access, lock and restart | Timed expiry must leave unrelated text alone. Check explicit clearing separately because lock or wipe can clear a replacement clip. Failures must not prevent locking. |
| New wallet, Polyseed, legacy restoration, NERO view-only import | Reopen the same wallet and restore height. Reject a spend wallet in NERO. |
| Lock during refresh, low memory, restart, failed Keystore operations | No unlock on failure, no background spend capability or crossed profiles. |
| Accounts, new subaddresses, freeze/thaw, coin control, history and notes | Changes survive reopen. No accidental reuse, partial list or account-wide sweep. |
| Single payment, pay to many, altered recipients, failed store and disconnect | Exact atomic rows and fees. Block mismatches. Reconcile acceptance before any retry. |
| NERO pay to many with missing key images | Export outputs, scan key images, keep form inputs and exact rows, and block signed-file relay. |
| Message signing, output and key-image exchange, multipart QR | Verify the correct message. Reject changed data and incomplete imports. Dismissal releases the camera. |
| Offline ANON signing with NERO single and multi-recipient requests | Check all outputs, change and fees. Reject mismatched sessions and signed-file relay in both products. |
| Corrupt preference types and stale legacy routes | Deny unapproved RPC and LWS access. Keep stealth redaction and PIN throttling. Preserve existing recovery material. |
| Failed pending construction or incompatible backup | Reject unusable drafts, version 0 and envelope/version mismatches. Read the supported v1–v4 fixtures. |
| Interrupted profile wipe | A failed close blocks deletion. On completed removal, clear the profile's old and current credentials, endpoint settings and stale notifications. Reopen the surviving profile. |
| Embedded Tor crash or rapid restart | Reject stale callbacks, non-loopback hosts and invalid ports. Confirm daemon shutdown before state deletion. External modes must not start embedded Tor. |
| Profile switch, route apply, reconnect and wipe | Keep service choice per profile. An ordering preference alone must not replace the live route. Check trust and sync cleanup on failure and guard close against overlapping calls. |
| VPN loss, replacement, binding or registration failure | No direct fallback or stale authorization. Check binding readback, retries and app exclusion. |
| Offline signer at startup and after settings changes | No traffic without an applied route. Check automatic selection with an empty host and a compatible catalog. Keep a signing device physically disconnected. |
| Legacy node in an archive | For the 2.5.2 reader, require validated untrusted catalog candidates only, no restored credentials, active endpoint or LWS consent. Verify the [older behavior](../security/threat-model.md#network-settings-in-a-restored-wallet) separately. |
| Lock overlay, open dialogs/sheets, Back/TalkBack and seed-load failure | No underlying interaction while locked, no dialog above the overlay, and no seed confirmation without a loaded seed. |
| Restore preview, duplicate submit, outside tap and process death | Allow at most one extraction. A live recreation must not replay it. After process loss, reject stale picker results and require a fresh authorized action. |
| Backup migration, low disk space, interrupted restore, failed close | Original recovery material remains available. No plaintext export or profile substitution. |
| Stealth, clipboard, notifications, recents and decoy wipe | No stale activity notice, progress or secret in stealth. Other profile remains usable. |
| Four locales, light/dark, TalkBack, large text, narrow portrait width and tablet | No hidden recipients or unreachable actions. Inspect launch screens, icon identity, dialogs and denied camera recovery. |

### Window and accessibility coverage

Record usable window width and height in dp, font scale, density,
orientation and posture for each observation. Screen diagonals help
select representative hardware. They cannot establish that a layout
adapts to a window.

| Window or device | Exercise | Inspect |
| --- | --- | --- |
| Small phone, including 320 dp width and a short window | Open the keyboard in restore, PIN, send, backup and network forms | Focus, scrolling, errors, cancel and confirm remain reachable. Check 48 dp targets and unclipped amounts. |
| Standard and large phones | Switch tabs, select an account, filter history and review a multi-recipient payment | Back reaches the expected owner. No duplicate destinations or hidden recipient, fee or action. |
| 7- and 8-inch tablets | Use portrait, landscape and split screen with a physical keyboard | Check column widths, reading order, visible focus, tab traversal and long labels. |
| 10-, 11- and 13-inch tablets | Resize continuously across compact, medium, expanded, large and extra-large widths | Preserve the selected owner, safe navigation and scroll state. Record any unused space, clipping, forced orientation or missing adaptation. |
| Folding devices | Fold and unfold, then try book and tabletop postures with vertical and horizontal hinges | QR modules, addresses, amounts, credentials and confirmation buttons remain clear of the hinge. Recheck lock state and any operation in progress. |
| Resizable windows on supported Android versions | Switch apps, change height, change density, hide the IME and recreate the host | No unexpected authorization, secret restoration, connection attempt or replay of a payment or wipe. |

Repeat with English (US), Spanish (Spain), Russian and Simplified
Chinese. Exercise light, dark and system modes and OLED where the
candidate provides it. Check normal and 200% font size, TalkBack,
touch, gestures, keyboard, mouse or trackpad and reduced motion.
Inspect system bars, contrast, status labels and both visible and
spoken masking. Compare screenshots only from safe synthetic fixtures.
Never bypass secure windows to collect a reference image.

The [activity](../../app/src/main/AndroidManifest.xml) requests portrait.
If a configuration is unavailable, record that limitation and inspect
the corresponding isolated layout where possible. A preview cannot
validate activity behavior, hinge placement or authentication. See the
[UI reference](../architecture/design-system.md#accessibility-and-window-changes)
for the current layout limits.

Repeat RPC and supported LWS checks over embedded Tor, Orbot, InviZible Tor,
i2pd, InviZible I2P, I2P for Android, custom SOCKS5 and system VPN. Use
controlled traffic capture outside the app. Check startup and reconnection
with invalid TLS, DNS failures, proxy restarts, IPv4/IPv6 proxy literals,
VPN replacement and exhaustion of callback registration. Check new
native sockets and DNS during VPN loss before callback delivery. Check
both profiles when switching from VPN to Tor or I2P after network
revocation. Deny mismatched networks. Confirm no cleartext fallback
or login to an unapproved server.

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
  values, plus legacy `walletKey-` removal and failed key deletion. Simulate a
  failed LWS write plus failed compensation and restart: the repair marker must
  keep both backends blocked until an explicit save. Restore over a non-default
  route and confirm node setup sees the cleared transport configuration.
- [ ] For an [interrupted MAIN migration](../security/threat-model.md#interrupted-password-migration),
  compare a missing, empty, wrong-typed, malformed and unreadable nonempty
  secret reference. Only a missing reference may restore legacy snapshots;
  corrupt references must preserve live files and snapshots and block backup
  classification as PIN-keyed. Check keys-only and cache-only snapshots, both
  together and failed cleanup after the new verifier was committed.
  Preserve the originals and compare the wallet identity and metadata
  after each successful recovery. Exclude legacy PIN opens in DECOY.
- [ ] Validate opening, wrong credentials, failed setup and failed close on both
  ABIs. Confirm rejected sessions cannot sync or overwrite recovery files.
  A recoverable missing-node, provider or LWS-login startup failure must leave the
  authenticated wallet offline with Settings and Secure Wipe reachable, while a
  failed account/label store must either roll back with verified readback or fault
  the session closed.
- [ ] Restore both v4 copy types and legacy v1–v3 backups on a second disposable
  device. Interrupt migration, encryption and rollback. Check profile isolation,
  missing keys, low storage and process death before removing any recovery copy.
  Reject version 0 and mismatched legacy or authenticated envelopes.
  Try a duplicate restore and dismissal from outside the dialog.
- [ ] On API 29 and 35, cancel the v1 warning and verify that no wallet
  is installed. Confirm once, back out of PIN entry and require a new
  confirmation while retaining the legacy passphrase. Check locking,
  rotation, duplicate taps and a second file with identical metadata.
  Verify that v2 through v4 keep their original prompts. Check all four
  languages on a short screen and with a screen reader.

### Payments and offline exchange

- [ ] Edit or scan a new recipient after selecting sweep. Verify the
  displayed amount, sweep choice and actual draft. Replace a pending
  object before the review screen first reads it and again after that
  read. Include equal totals with different rows and a different single
  amount for the same address. Keep hidden reviews non-actionable.
- [ ] Exercise payments and sweeps in `stageNet` builds with disposable
  stagenet funds and controlled endpoints. Both debug and release use
  mainnet. Compare recipients, fees, change, account and selected
  inputs before signing. Reject unsupported imported multi-transaction
  sets. Check that failed storage withholds signed export and accepted
  broadcasts cannot be accidentally retried.
- [ ] Use synthetic history rows and outputs that differ by one
  atomic unit. Compare the account, address, history, coin selection,
  available balance and final review against those values. Distinguish
  failed from pending at zero confirmations. Compare masked values
  and accessibility output. Check that switching from **Send** to
  **Pay to many** cannot silently imply a retained manual selection.
- [ ] Verify offline ANON and view-only NERO exchange. Include single- and
  multi-destination unsigned requests, fresh NERO wallets with unknown key images,
  output/key-image import refreshes, long `tx_payment_id` URIs and immediate review
  navigation. Exercise bounded UR payloads around the 2 MiB limit, animated QR encode
  failure and file-only fallback, rejected UR scans in recipient fields, symlink scratch
  files, failed unsigned imports preserving an existing draft, QR cancellation cleanup,
  restore from versioned key payloads, and confirm signed-file relay stays disabled in both
  builds. Cover substituted outputs, fees and change. Exercise file
  export cancellation, a late provider callback, partial writes and
  an import of the wrong payload for the current role, including output/key-image
  direction in both apps. Back out of PIN entry on legacy and v4 restore previews
  and verify the retry credential path.

### Network and native boundaries

- [ ] Verify SOCKS DNS, HTTP/TLS behavior, VPN loss and exclusions, in-flight
  refresh and LWS consent on real devices. Exercise LWS IPv6 literal entry and
  bracketed URIs, A to B to A and stale-baseline consent dialogs, disable with an
  invalid draft preserving the previous endpoint and TLS enforcement
  through remote custom proxies for both services. Compare a pristine
  profile with missing, malformed and partially rolled back settings.
  No invalid consent record may authorize either backend. Apply a new
  approved endpoint in light mode before restarting and check which
  server receives each request.
- [ ] Open a full-node wallet and switch to an offline ANON signer in
  the same process. Exercise both proxy clear failures and a late
  callback. Verify no requests reach the old operator. Check the
  [native manager and wallet separately](../architecture/network-transport.md#authorize-and-apply-the-endpoint)
  before allowing a new route. A cleared Kotlin field cannot prove
  disconnection.
- [ ] Check key image approval against the actual RPC URL, account,
  wallet and applied route. Race lock, native refresh, endpoint change
  and cancellation before and during import. Confirm trust remains
  disabled throughout. Reject mismatched native URLs, signing wallets,
  LWS and background sessions. Verify revocation before each RPC and
  the fault path on failed trust reset. Observe what the daemon receives
  even when the Kotlin operation is canceled.
- [ ] Exercise embedded Tor crash/restart,
  rapid stop/start, stale listener callbacks, rejection of non-loopback
  listeners and invalid ports,
  confirmed daemon-off before wipe and new SOCKS endpoint recovery. Confirm
  external modes never invoke the embedded runtime and Orbot/InviZible/i2pd/I2P
  Java use loopback unauthenticated SOCKS5 (HTTP/SAM/control ports rejected).
  Review native full-node trust separately from saved node ranking. Check
  cross-profile transport/active-node/LWS isolation, surviving profile after wipe,
  shared node-catalog/Tor-directory limits and pre-unlock startup behavior.
- [ ] Verify wallet open/wipe/reconnect serialization against in-flight native
  calls, transport-loss trust/sync cleanup, offline-signer and background-sync
  traffic gates, VPN registration retry, and legacy backup node validation and
  TLS defaults. Confirm checked height failure sentinels, manager-level RPC/DNS
  revocation after a prior RPC session, fresh-unlock startup failure and lock
  during onboarding, and failed draft disposal blocking close. Confirm native
  refresh/proxy/offline exception containment. Switch away during onboarding
  passphrase, seed, node, restore dialog and key-import fields; return to the
  welcome step with focus/IME cleared and no dialog above the overlay, and
  verify a running CREATE flow still reaches seed display. Corrupt PIN throttle
  values must quarantine for five minutes and then allow a counted attempt.
- [ ] On both ARM ABIs, use CheckJNI to exercise listener callbacks
  during close, stale history and coin handles, failed staging disposal,
  restore heights, invalid hash variants and nonempty message verification.
  Check R8 only if minification is enabled. Cover the lock, UR, Polyseed
  and coin control patches. Inspect patch structure with `git apply --numstat`.
  Verify application to the exact pinned sources separately. Check 16 KiB
  ELF LOAD alignment for every packaged `arm64-v8a` library. Record ZIP
  alignment, packaging mode and actual loading on a 16 KiB device separately.

### Interface and lifecycle

- [ ] Check all four languages on device. Include long Spanish and Russian
  strings, Chinese terminology, plural forms, spoken descriptions,
  notification channels and onboarding and error dialogs. Compare
  rendered text with the catalogs. Use counts of 0, 1, 2, 5 and 21.
- [ ] Follow the [window matrix](#window-and-accessibility-coverage)
  through the entire setup and recovery flow. Check PIN announcements,
  camera denial and bind failure, LWS repair or save failure, decoy
  progress, wipe acknowledgment, lock and error exits. Check that
  setup completes without an unintended second PIN prompt. Distinguish
  Back and live recreation from a cold process restart.
- [ ] Profile idle and long syncs, Tor startup, notification updates,
  history refresh, logging, backup creation and QR export on a constrained
  device. Inspect memory, duplicate refreshes, rescans and notification
  frequency. Recheck transport and lock failures under load.
- [ ] Lock during open and restore. Refresh during close. Background the
  app during permission prompts or file selection. Rotate during wipe,
  restore or onboarding. Deny clipboard access, check marker recovery
  and cancel single and multi-recipient preparation. Inspect recovery
  after partial wipe and restore on disposable devices.
- [ ] Return a document before and after the 30-second deadline.
  Check screen-off, sleep, cancellation and rotation during selection.
  An expired result must never open a document or write a prepared file.
  Recheck browser and share launches and a deferred lock during a
  permission prompt. Verify ordinary selection still works in stealth.
- [ ] Double-tap onboarding save. Interrupt node preference writes.
  Force account, subaddress and freeze store failures and check rollback.
  Exercise lock-screen cleanup, theme and system bar changes, offline
  masking and LWS consent with a changed route. Repeat on Android 10
  and current API levels.
- [ ] Validate lock, stealth, background sync, decoy, duress and wipe during
  interrupted operations. Check Back, pointer and TalkBack isolation of the lock
  overlay, open dialogs/sheets, seed-load failure, QR lock transitions and stale
  notification cleanup. Switch to another app and return, then tap the returned
  PIN keypad with slight finger movement and confirm gaps remain blocked. Check
  KeyStore failures with and without StrongBox.
- [ ] Check new Android Keystore signing keys and existing signing aliases
  on upgrade. Verify that a provider refusal leaves old keys and wrapped
  credentials usable. Exercise current and legacy profile reads.
- [ ] Restore known-good copies of each supported archive version on a
  separate device. Check export and restore at the 1 MiB metadata limit,
  including multibyte text, the wallet file and total limits, interrupted
  writes and a failed authentication check. Preserve the previous copy.
- [ ] Check confirmation with Android reporting full and partial
  obscuration on press, movement and release. Require a fresh clear
  gesture after cancellation. Verify overlay hiding on Android 12 and
  later, normal touch input on Android 10, and TalkBack on both apps.
- [ ] Exercise process death during onboarding credential commit before wallet
  creation, backup restore before binding, and profile wipe after native close.
  Verify startup recovery or a retryable cleanup path. A partial profile
  must never leave a stale unlocked session or block onboarding permanently.
- [ ] Verify the [lock transitions](../architecture/overview.md#ownership-during-refresh-lock-and-close)
  on device, including ANON LWS, offline and unapplied routes. Require a
  fresh authenticated open after close or a fault. In NERO, check what
  stays live under the overlay. Verify backup serialization with lock
  and transport changes and recovery seed failure paths.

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
