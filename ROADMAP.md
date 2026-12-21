# Validation path after 2.1.0

Use disposable wallets and controlled endpoints. Never use real funds or
production credentials for automated tests. Run builds and tests only in
authorized CI. Check the [release blockers](TODO.md) after each stage.

## 1. Candidate CI

Select a commit on `main`. Use a protected annotated `v<SemVer>` tag for distribution.
Compare both flavors on the same SHA. Preserve initial reports and review
compiler warnings even after a successful retry. Require Kotlin tests,
static checker regressions, localization, Android Lint, native archives,
JNI linkage and API 35 instrumentation. Follow the [CI guide](docs/ci/README.md).

## 2. Device matrix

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
| Message signing, output and key-image exchange, multipart QR | Verify the correct message. Reject changed data and incomplete imports. Dismissal releases the camera. |
| Offline ANON signing with NERO requests | Check all outputs, change and fees. Refuse mismatched sessions or unverified NERO relay. |
| Backup migration, low disk space, interrupted restore, failed close | Original recovery material remains available. No plaintext export or profile substitution. |
| Stealth, clipboard, notifications, recents and decoy wipe | No stale activity notice, progress or secret in stealth. Other profile remains usable. |
| Four locales, light/dark, TalkBack, large text, narrow landscape and tablet | No hidden recipients or unreachable actions. Inspect launch screens, icon identity, dialogs and denied camera recovery. |

Verify the restore chooser and confirmation dialogs in portrait and landscape with large text.
Check single actions, button pairs, wrapped labels, cancellation and dismissal.

Repeat RPC and supported LWS checks over embedded Tor, Orbot, InviZible Tor,
i2pd, InviZible I2P, I2P for Android, custom SOCKS5 and system VPN. Use
controlled traffic capture outside the app. Check startup and reconnection
with invalid TLS, DNS failures, proxy restarts, IPv4/IPv6 proxy literals,
VPN replacement and exhaustion of callback registration. Deny mismatched
networks. Confirm no cleartext fallback or login to an unapproved server.

## 3. Distribution decision

Verify every APK and update matching 2.0.0 and 2.1.0 installations in place.
Compare launch, sync, memory and battery measurements under the same test
conditions. Advance only after explicit review of the remaining risks.

Before approval, lock during LWS consent, log export, QR import, backup
password entry and transaction review. Verify dismissal or denial of each
sensitive action, including late file-picker results. Repeat with low disk
space and after a profile change. Record the supervisor's verdict per case.
