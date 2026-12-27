# Validation path for 2.4.0 and later changes

Use disposable wallets and controlled endpoints. Never use real funds or
production credentials for automated tests. Use the authorized CI run for release evidence.
Record physical device results separately. Check the [release blockers](TODO.md) after each stage.

## 1. Candidate CI

Select a commit on `main`. Use a protected annotated `v<SemVer>` tag for distribution.
Compare both flavors on the same SHA. Preserve initial reports and review
compiler warnings even after a successful retry. Require Kotlin tests,
static checker regressions, localization, Android Lint, native archives,
JNI linkage and API 35 instrumentation. Follow the [CI guide](docs/development/ci.md).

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

## 3. Distribution decision

Verify every APK and update matching 2.0.0, 2.1.0, 2.2.0 and 2.3.0 installations in place
where those releases are installed.
Compare launch, sync, memory and battery measurements under the same test
conditions. Advance only after explicit review of the remaining risks.

Before approval, lock during LWS consent, log export, QR import, backup
password entry and transaction review. Verify dismissal or denial of each
sensitive action, including late file-picker results. Repeat with low disk
space and after a profile change. Record the result and any unresolved risk for each case.
