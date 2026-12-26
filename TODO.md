# Validation for 2.4.0 and later changes

This checklist covers the `v2.4.0` candidate and later changes; historical
evidence is recorded in [PROGRESS.md](PROGRESS.md). Keep runtime, device and
legal claims tied to recorded evidence while any gate remains open. Record
results against the exact commit, flavor, device, ABI and attempt. Retain
private reports separately and exclude wallet data, secrets and network
identifiers.

## Critical for funds and anonymity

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
- [ ] Verify SOCKS DNS, HTTP/TLS behavior, VPN loss and exclusions, in-flight
  refresh and LWS consent on real devices. Exercise LWS IPv6 literal entry and
  bracketed URIs, A to B to A and stale-baseline consent dialogs, disable with an
  invalid draft preserving the previous endpoint, invalid saved LWS records loading
  disabled, and remote custom SOCKS5 proxy TLS enforcement for both LWS and RPC. Exercise embedded Tor crash/restart,
  rapid stop/start, stale listener callbacks, loopback endpoint rejection,
  confirmed daemon-off before wipe and new SOCKS endpoint recovery. Confirm
  external modes never invoke the embedded runtime and Orbot/InviZible/i2pd/I2P
  Java use loopback unauthenticated SOCKS5 (HTTP/SAM/control ports rejected).
  Review native full-node trust separately from saved node ranking. Check
  cross-profile transport/active-node/LWS isolation, surviving profile after wipe,
  shared node-catalog/Tor-directory limits and pre-unlock startup behavior.
- [ ] Verify wallet open/wipe/reconnect serialization against in-flight native
  calls, transport-loss trust/sync cleanup, offline-signer and background-sync
  traffic gates, VPN registration retry, and legacy backup node validation/TLS
  fallback. Confirm native refresh/proxy/offline exception containment.
- [ ] Exercise native/JNI safety regressions on both ARM ABIs with CheckJNI:
  listener callback delivery during close, stale history/coins handles, failed
  staging disposal, restore-height verification, invalid hash variants, non-empty
  message verification, R8/minified smoke build only if minification is enabled,
  and patch-series lock/UR/Polyseed/coin-control regressions. Validate 16 KiB ELF
  alignment for all packaged libraries and verify patch hunk counts with
  `git apply --numstat`.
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

## Release evidence

- [ ] Complete the [device matrix](ROADMAP.md) and resolve regressions from
  2.1.0, 2.2.0 and earlier releases.
- [ ] Review compiler diagnostics including bc-ur shifts, easylogging++ nullability,
  deprecated APIs and Boost build output for each ABI. Check actual native
  linkage, CheckJNI, callbacks during teardown and memory pressure.
- [ ] Obtain clean owner-authorized Tests and Release results on the candidate
  with both lint reports, JVM and instrumented evidence and no skipped gates.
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
