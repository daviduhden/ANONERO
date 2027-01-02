# Changes

Entries describe changes in source. Check [published releases](https://github.com/daviduhden/ANONERO/releases)
for available APKs. A tag or successful build alone does not establish
public availability.

## Unreleased

- Bind direct VPN traffic to the selected network and scope NERO key
  image approval to one import at the reviewed full node.
- Reject obscured gestures in the main window, bound document selection
  time and discard expired results.
- Limit backup metadata to 1 MiB on export and restore. Preserve legacy
  readers and existing Android Keystore signing aliases.
- Ask for confirmation before entering the PIN for each version 1
  backup restore. Explain why the origin of the file matters.

- Restore CodeQL Java/Kotlin compatibility by pinning Kotlin 2.4.21 below
  the hosted extractor's 2.4.30 limit, holding automatic Kotlin version
  updates until CodeQL supports newer releases, routing Gradle autobuild
  through `testClasses` instead of `assemble`, and documenting the retry
  requirements.

## 2.5.2

- Consolidate the ANONERO visual identity with original portal marks for ANONERO, ANON and NERO, vector adaptive/monochrome/splash icons and flavor-specific notification glyphs. Stealth Mode uses a neutral notification icon.
- Add shared theme colors, semantic wallet roles, complete Material 3 typography roles, shapes, layout and motion tokens, high-contrast schemes and an optional API 31+ dynamic-color parameter.
- Add the `branding/` asset system, manual, generator, provenance records, README banner, social preview, palette and typography plates, plus the branding skill and AGENTS guidance.
- Remove duplicate adaptive icon XML, NERO raster foreground, unused notification/ANON mark drawables and dead custom icons; fix NERO notification branding and light-theme transaction progress contrast.
- Fix banner spacing, stale 2.5.0/2.4.0 documentation references, broken changelog anchor and documentation/agent maintenance guidance.
- Keep the existing ANON and NERO package IDs and signing identities. Android version code 15 replaces code 14.

## 2.5.1

- Organize the [wallet guides](docs/README.md#use-the-wallet) around
  installation, recovery, payments and private network use. Document
  the limits of offline exchange, wallet locking and backup restoration.
- Separate wallet overview and account history, add local transaction
  search and filters, and distinguish transport from synchronization.
- Add an OLED theme and a Receive button that copies the address or
  the payment request shown in the QR code.
- Require visible transaction review before signing or exporting, and
  defer preparation of a NERO unsigned export until review.
- Separate LWS editor defaults from session authorization. Clear earlier
  endpoint consent when provisioning a new profile. Treat restored
  nodes as optional catalog entries.
- Retry failed stealth notification updates during wallet synchronization.
- Complete the missing onboarding, PIN, seed and backup strings in all four catalogs,
  add explicit Pay-to-Many selection confirmation copy, and reconcile the static
  localization and anonymity-boundary guards.
- Bind transaction review to the exact process-local native draft, kind and
  single-recipient amount; reject stale, replaced and wrong-role drafts and clear
  retained review data on lock.
- Separate wrapped-wallet-secret `ABSENT`, `PRESENT` and `CORRUPT` states so corrupt
  references preserve recovery files and reject PIN fallback or misleading backups.
  Validate restored-node network records and bound restore installation copies.
- Wait for wallet startup readiness before clearing a fresh unlock, latch lock requests
  during onboarding or slow opens, and serialize teardown with transport revocation.
- Fix the background lock overlay consuming pointer changes above its own keypad, which
  canceled unlock taps after switching apps; keep pointer blocking behind the unlock
  controls and cover jittered touches plus covered-content blocking in an instrumented test.
- Revoke native manager RPC/DNS authorization when switching offline, reset trust and
  offline state on init/login failure, expose checked height readbacks, and retain
  failed draft disposals until close can succeed.
- Fix camera result delivery for NERO key import, credential clearing after host edits,
  decoy endpoint isolation, Back handling during backup and exchange writes, button
  contrast, role-aware Sign/Verify feedback, route validation, Receive retries and
  clipboard race ordering. Enforce QR exchange direction by app role, preserve legacy
  backup passphrases when returning from PIN entry, and drop Send route payloads when
  switching to Pay to Many.
- Remove unused Haze and Sonner dependencies from the Android catalog.
- Request JVM tests, Android Lint and native packaging checks for both products across
  debug, stageNet and release builds in the manual test suite.
- Keep recoverable startup route/provider/LWS failures offline without locking out Settings or Secure Wipe; reload transport preferences after backup restore, persist a fail-closed LWS repair marker after double write failure, and verify account/label rollback.
- Clear onboarding focus, IME, dialogs, local fields and ViewModel state on lock and return to the welcome step, while preserving active CREATE provisioning through seed display. Quarantine corrupt or negative PIN throttle records into a bounded five-minute wait before a counted attempt.
- Fix the LWS repair-marker persistence test for its two fallback commits and remove redundant Kotlin compiler warnings before release.
- Keep the existing ANON and NERO package IDs and signing identities. Android version code 14 replaces the published code 12.

## 2.4.0

- Update Monero to v0.18.5.5 and use the monero-lws v1.0.6 JSON reader in the native wallet.
- Check server approval, subaddress coverage, scan heights, fees and output ownership before using a light wallet snapshot. Reject mismatched profiles and transport settings around login.
- Verify native source pins, run a network-isolated codec fixture and check wallet JNI exports and ELF dependencies in manual CI.
- Require complete saved LWS settings and recheck the selected route throughout login.
- Clear stale LWS scan progress, require a trusted full node for NERO key image import and restore owned subaddress indices within the fixed scan window.
- Keep the existing ANON and NERO package IDs and signing identities. Android version code 12 replaces code 11.

## 2.3.0

- Harden lock, backup, LWS/node preference rollback, route failure, receive address,
  secure field disposal, and workflow helper ordering: publish the lock overlay before
  waiting on network locks, serialize backup export with the wallet network lock and
  require a nonblank recovery seed, leave LWS disabled on a failed commit, restore
  previous endpoint fields, clear native trust on failed route changes, issue fresh
  receive subaddresses, clear secure fields on disposal, and require checkout before
  invoking workflow helper scripts.
- Close the native wallet and require a fresh PIN-authenticated open when lock cannot remove
  spend capability during background sync; refuse unlock on failed Keystore migration while
  retaining recovery snapshots; stage v2 backup plaintext until GCM authentication succeeds;
  zeroize native secret temporaries; strictly validate node-store JSON types and network names;
  preserve Send/Pay to Many drafts and offline validation; guard external activity and
  document-picker leaves with bounded timeouts; and skip the seed-passphrase prompt when wiping
  NERO.
- Close remaining 2.3.0 stabilization gaps: background-sync faults enter fresh-unlock recovery
  with sensitive lock-state cleanup and process-scope handoff; NERO fresh wallets reach
  key-image preflight and resubmit from refreshed state; onboarding host clearing removes
  node keys; transport saves without a compatible node stay offline; Receive retains its
  address across lock/recreation; decoy submission is latched and pending seeds survive
  lifecycle changes; backup input/decrypted output is bounded and extraction cleanup retries;
  LWS failures restore the full saved endpoint; node rollback preserves key presence;
  view-only restore height persists; notification and external-activity guards are bounded;
  and dead UI wiring plus shake/note-save regressions are fixed.
- Improve source and repository comprehension: document wallet/session ownership,
  locking, native resource lifetimes, fail-closed transport, profile isolation and
  anonymity limits; remove obsolete TODO comments; align validation and release-status
  documentation with the `v2.2.0` baseline and subsequent changes without claiming
  unverified runtime or publication guarantees.
- Expand synthetic regression coverage across Kotlin, JNI and persistence boundaries:
  add an in-memory preferences fixture and tests for corrupt/legacy LWS and transport
  records, PIN throttling/reboot/oversize legacy PINs, profile key isolation, locale,
  stealth and theme rollback, node/transaction compatibility, sync state, log
  serialization, backup envelope validation, JNI invalid-handle and closed-handle
  behavior, disposable wallet close/reopen and duplicate-open rejection; check
  `java2cpp_string_array` element types before `jstring` casts and add native
  diagnostics checker mutation tests.
- Align the Kotlin/JNI namespace and source tree with the `dev.uhden` application ID
  root: move `io/anonero` packages to `dev/uhden`, update package declarations,
  JNI exports, class descriptors, ProGuard keep rules, static checkers and active
  documentation, while retaining historical `io.anonero.*` legacy-package notes.
- Harden manual GitHub Actions presentation and gates: share wrapper, SDK, disk,
  APK and lint helpers under `.github/scripts/`, enforce `verify-signature: true`
  for Java setup, keep lint caches read-only, name mixed-flavor artifacts with
  `anon-nero` and run/attempt suffixes, add bounded step summaries, restrict
  verified debug APK uploads to successful runs, scope the publish token to its
  `gh` step, and tighten workflow synchronization checks (owner `if`, pre-suite
  jobs, secret scoping, commented tag gates and exact release asset names).
- Complete and homogenize localization: fix Spanish register/grammar and
  `wallet_target_not_empty` agreement, normalize Russian and Chinese Monero/security
  terminology, clean up English source copy and Russian/Chinese punctuation, replace
  raw XML newlines with escaped line breaks, localize default subaddress/account
  labels and transaction/backup timestamps, format file sizes with the user locale,
  compose multi-fragment messages from single templates, map QR/UR failures through
  typed resource IDs instead of exception text, and add generic QR/scanner/PIN-dot
  accessibility descriptions. Expand the i18n checker to enforce Spanish `many`
  plurals and locale-only plural quantities, per-locale untranslated allowlists,
  placeholder counts and printf-format syntax, duplicates across catalogs, raw/edge
  whitespace, unresolved `R.string`/`@string` references, unsupported locale
  directories, and hardcoded multiline/interpolated Compose, notification and XML UI
  text across main and flavor resources.
- Improve the Compose visual system and UX: complete neutral light/dark Material
  tokens (`surfaceContainer*`, outline, on-surface-variant and error containers),
  use theme-aware dialog/error/status colors, add IME padding and bounded scrolling
  to centered dialogs, show localized bottom-navigation labels, apply shared scaffold
  padding on Transactions, and enforce explicit `SecureOn` properties on sensitive
  bottom sheets. Add loading, empty, failure and retry states for Receive,
  Transactions, TransactionDetail and subaddress details; guard the Send amount with
  inline validation and an explicit sweep chip; keep onboarding forms scrollable and
  labeled; add PIN error live regions, length hints and a real backspace description;
  restore the wipe prompt after lock with a failure exit; make LWS disabled fields
  and save feedback truthful; show Decoy creation progress with single-submit guards;
  add camera failure recovery, theme-aware log/Tor log views with 24-hour timestamps,
  accessible daemon status and selectable option rows; navigate onboarding directly
  to `HomeScreenRoute`, stop error-dialog back-stack pops, preserve route payloads
  until explicit exit and clear onboarding secrets on back. Normalize Spanish,
  Russian and Chinese terminology, replace concatenated wallet failure titles and
  hardcoded/interpolated UI copy, and localize default subaddress labels.
- Reduce runtime resource use on constrained devices: avoid per-recomposition
  LiveData collectors in hot screens, deduplicate foreground notifications and extend
  the unchanged-state fallback interval, throttle high-frequency sync progress
  publications, serialize/coalesce manual refresh and blockchain rescan requests,
  reuse a single daemon-status flow collector, avoid main-thread PackageManager and
  startup filesystem work, and validate backup export source before truncation.
- Stabilize lifecycle, sync and crash recovery: fail closed and serialize lock/refresh
  transitions with snapshot state, keep pending transaction ownership through export
  failure, reset PayToMany busy state on cancellation, preserve Home route drafts across
  composition disposal, keep clipboard ownership markers on ambiguous access, block
  restore Back/double-submit while busy, scope node menus to lock state, remove Activity
  retention from wipe, reset wiped sessions, avoid main-thread startup filesystem and
  PackageManager calls, and move unlock transitions out of composition scope.
- Modernize the C++ JNI adapter and native bindings: catch native exceptions at
  every export, cache listener method IDs with checked initialization, release
  listener globals under the mutex, invalidate borrowed/disposed handles after
  successful native close, use RAII byte-array/list conversions and checked
  numeric narrowing, reject invalid hash variants and empty message verification
  inputs, restore exact wallet restore-height handling, fail closed on unavailable
  network/secret/restore metadata, align R8 keep rules, add C++17/16 KiB build
  flags, and fix patch-series UB/locking/ownership/secret-wiping regressions.
- Modernize Android/Kotlin state and lifecycle handling: serialize WalletState account,
  subaddress, label, note and freeze mutations under the wallet network lock with
  rollback of failed native writes, validate/trim subaddress labels through one shared
  codec, keep Compose cleanup and lock-screen state on the main dispatcher, launch lock
  transitions from the process scope, serialize onboarding node saves off Main with
  preference-before-catalog rollout, react to theme/system-night changes for edge-to-edge
  system bars, and mask account/coin balances in offline mode. Fix LWS light-wallet
  unlock gating, publish light-wallet sync progress, bind consent to the approved
  transport snapshot, and surface failed LWS startup status.
- Harden ANON/NERO interoperability: accept standard `tx_payment_id` long payment IDs,
  bind payment IDs to pending review and display imported ones, validate versioned
  view-only key payloads, bound UR imports/exports with a 2 MiB QR limit, preflight
  animated QR fragmentation and reject non-regular scratch files, show file-only fallback
  and disable the QR CTA when encoding fails, reject UR imports from per-recipient scans,
  serialize QR/native transaction and review operations with wallet lifecycle locks,
  preserve reviewed drafts on failed imports, refresh imported outputs offline, retry
  reviewed NERO unsigned exports, and remove QR scratch files on cancellation. Restore
  previews hide seeds and node credentials, restore forms clear inputs on dispose, backups
  use the account-0 primary address, and signed-file relay is consistently
  disabled/labeled in both builds. Add synthetic UR codec, payment-ID URI,
  imported-review, unsigned-policy, key-payload, symlink/limit and cache cleanup tests.
- Harden LWS configuration and consent around strict IPv6 host normalization,
  typed baseline/approved consent, transport-invalid rejection, preservation of the
  saved endpoint on disable, remote custom SOCKS5 TLS enforcement, and UI pending
  enable/disable/restart status. Fail closed on cancellation/route cleanup, partial
  embedded Tor start, Tor event-log retention, diagnostic clear/export cancellation,
  headless foreground-service starts, unchecked daemon-trust cleanup, offline-signer
  proxy clearing, and JNI height-read exception containment. Fix node JSON password
  round-trip compatibility and case-insensitive native HTTPS enforcement.
- Harden node selection and setup: require the wallet network when validating nodes,
  reject trailing-dot and numeric-lookalike hosts, preserve TLS/scheme and localized
  errors in onboarding node setup, keep onboarding preferences profile-scoped, delay
  restore service startup until a missing node is configured, serialize catalog add and
  connect, dedupe/remove exact node records, observe preference changes for active-node
  status, roll back failed active-node commits, surface connection errors outside the
  node form, and prevalidate LWS/node compatibility before persisting a transport.
- Build and export unsigned pay-to-many transactions in NERO through the same
  airgapped key-image flow as single Send. Use `hasUnknownKeyImages()` for the
  preflight, refresh wallet snapshots after imports, and keep signed-file broadcast
  disabled.
- Bind single-recipient construction and unsigned export to the displayed wallet,
  profile and account, clear coin selections across account changes, dispose failed
  native pending wrappers, and use the active account's view-only balance.
- Serialize embedded Tor actions, reject stale listener callbacks with run tokens,
  and reapply a replaced SOCKS endpoint only for the captured wallet session and
  configuration. Never start Tor before wallet authentication.
- Require TLS for clearnet full-node RPC except direct loopback in system-VPN mode,
  default node input to HTTPS, disable automatic node selection and trusted preference
  defaults, and leave the catalog trust label off for new nodes.
  This version still grants daemon trust to connected full nodes.
  Deny Android framework cleartext traffic and drop the wake-lock
  and battery-optimization permissions while keeping the advisory
  battery-optimization settings shortcut.
- Scope transport settings and active RPC endpoint keys to each
  profile. A fresh DECOY selects embedded Tor with LWS off. It has
  separate proxy and node choices from MAIN. Wiping one profile
  removes its keys. The saved node list clears when no profile remains.
  Parse hosts independently of locale and normalize loopback aliases.
  During backup restore, validate nodes, clear the catalog trust
  label and reject incompatible or cleartext legacy active endpoints.
- Harden embedded Tor lifecycle: publish only loopback listeners with valid ports,
  confirm runtime daemon-off before stop succeeds or wipe deletes Tor state, fail
  closed on start/timeout with provider release and daemon stop, and avoid invoking the
  runtime for never-started external modes. Retry VPN callback registration only on a
  later authorization and recheck I2P Java package presence on reconnect.
- Serialize wallet open, wipe, transport changes and reconnects; compare route identity
  so preference-only changes no longer break reconnects; roll back both manager and
  wallet proxies or stay offline; clear native/UI trust and transient sync state on
  route failure; force native offline before entering background sync without a route.
  External-provider editors keep per-mode endpoint drafts, explain loopback SOCKS5
  ports, map provider/Tor errors, prevalidate nodes and share compatible-node filtering.
- Harden remaining native transport/refresh JNI exports with null checks and fixed
  exception containment, and extend native diagnostic static checks accordingly.
- Serialize wallet listener reconnects through the network lock with bounded
  exponential backoff and reset after healthy refreshes. Re-probe external SOCKS
  providers before route reuse and fail closed when authorization or the probe fails.
- Minimize notifications: secret silent badge-free channels, no exact sync height,
  block count or embedded Tor port, and cancel stale activity notifications on service
  teardown. Limit FileProvider to diagnostic logs, enforce masked onboarding secrets,
  and remove public JNI controls that could re-enable native logging.
- Distinguish unauthenticated legacy v1 CBC backups from authenticated ANONBAK2
  v2/v3/v4, reject version 0, and remove legacy wallet-key material during profile
  deletion.
- Treat wrong-typed preferences as fail-closed inputs: keep stealth redaction,
  auto-lock and PIN throttling enabled, disable corrupt LWS records, reject malformed
  numeric hosts, and avoid crashes during startup, onboarding and network screens.
- Parse node addresses with strict explicit ports, mask node passwords, and require
  durable commits before continuing setup. Serialize transport/LWS writes and wipe
  the active profile's transport keys, live route state and stale notifications.
- Block Back, pointer and accessibility traversal of the lock overlay, close dialogs and
  clear drafts on lock, and move remaining wallet2 refresh/resync work off the main
  thread. Prevent duplicate restore submissions and outside dismissal, and block seed
  confirmation when loading fails.
- Keep log sharing usable during onboarding while bound to the current session, clear
  stale QR exports on lock/session changes, fix onboarding back-stack/restore mode and
  clear onboarding secrets on completion.
- Force the reviewed Bouncy Castle 1.87 set across the root AGP buildscript
  classpath, settings beforeProject hook and all project configurations, applying
  AGP from the root buildscript classpath so the submitted dependency graph no
  longer carries AGP's transitive 1.80.2 artifacts.
- Harden the anonymity, native-diagnostic and release-sync checks; consume only
  approved shared test jobs and release gates; fix shell/ktlint gate failures.

## 2.2.0

- Sign messages with the displayed ANON account and check the returned signature
  before showing it. Clear the form on account changes or lock.
- Keep multi-recipient payments tied to the selected wallet, profile and account.
- Reject ambiguous output changes and invalid or duplicate key images. Serialize
  native snapshot reads and load history notes before publishing a new list.
- Block incomplete modern proxy settings and keep legacy migration separate.
- Remove sensitive fields from native diagnostics. Expire wallet clipboard entries
  without retaining their text or reading a later clipboard payload.

## 2.1.0

- Center the ANON restore options and allow scrolling on smaller screens.
- Center single and paired dialog actions, including when labels require a second row.
- Align proxy and network actions and center multiline QR and wallet button labels.
- Improve destructive action contrast and add four Android layout regressions.

## 2.0.0

- Use the uppercase ANON and NERO names in every locale. Keep each launcher icon with its own application resources.
- Validate the original wallet status and watch-only mode before enabling
  background sync. Preserve ownership when cleanup fails.
- Bind pending review to the ordered payment request and account. Show change,
  transaction count and minimum ring size for parsed imported sets. Require
  a successful wallet store before exporting a signature.
- Check VPN monitoring before direct authorization. Recheck LWS consent and
  pause the previous connection on changes. Custom SOCKS5 now requires TLS
  for every clearnet LWS destination, including proxy-side loopback.
- Limit fallback to explicit StrongBox unavailability and verify cleanup.
  Remove alias and exception details from Keystore diagnostics.
- Give each diagnostic export its own temporary file, omit the Android API
  level and check the session again before opening the share sheet.
- Redact stealth notifications at startup and during progress. Improve screen
  reader labels, camera permission recovery, long payment reviews and warnings
  in English, Spanish, Russian and Simplified Chinese.
- Compare JNI source types and strengthen APK checks and artifact selection
  during partial reruns. Keep release publication manual and owner-gated.
- Recheck native inputs after download, stagger the single Maven Central
  throttle retry and stage a verified release draft from main.
- Extend the bounded Maven Central throttle retry to pre-task compile/lint
  classpath resolution, route connected instrumentation through the same
  wrapper, reject v1/v4 signing schemes and duplicate ZIP entries in signed
  APK verification, remove current native patch warnings, and add static
  workflow, SDK-cleanup and signer-format regression guards.
- Require annotated version tags such as `v2.0.0` and check ARM ELF
  architecture and target SDK before and after signing.
- Address ARM32 shift warnings in bc-ur and the null default argument
  in easylogging++ during container builds.
- Report oversized QR encoding failures without displaying stale data.
  Clarify the one-transaction import limit and remove obsolete NERO
  backup-export instructions. Refresh Core KTX, Activity Compose, ZXing
  and Sonner. Address the Boost.Histogram install selection diagnostic.
