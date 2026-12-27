# Android application — Agent Instructions

These instructions apply to `app/`. The root `AGENTS.md` remains authoritative for
anonymity, privacy, security, language, build, and Git policy. Read it first.

## 1. Module facts

- Single module: `:app`. Namespace: `dev.uhden`. Application ID root: `dev.uhden`.
- Keep Android 10 (API 29) as the minimum. Verify compile and target
  levels against the [toolchain table](../docs/architecture/dependencies.md#build-toolchain).
- Map each product source set to its application ID path under `src/dev/uhden/`. Keep its launcher foreground and non-translatable `app_name` together. Never override the name in a shared locale.
- Flavors: `anon` (full wallet) and `nero` (view-only, `BuildConfig.VIEW_ONLY = true`).
- Build types: `debug`, `release`, `stageNet` (debuggable, stagenet suffix).
- ABIs: `arm64-v8a` and `armeabi-v7a`. Do not add `x86_64`.
- The JNI adapter is built by `app/CMakeLists.txt`; Monero static archives come from
  `external-libs/<abi>/`.
- Check both CMake versions and the shared NDK revision when changing
  either the JNI build or the external archives.
- Dependencies are declared in `gradle/libs.versions.toml`. Do not add a dependency
  directly in `app/build.gradle.kts` without a catalog entry.
- Release builds are unsigned by design. `.github/workflows/release.yml` signs
  `dev.uhden.anon` and `dev.uhden.nero` in separate protected environments. Never configure a debug signing key for
  release.

## 2. Source layout

| Path | Responsibility |
| --- | --- |
| `src/main/java/dev/uhden/AnonApplication.kt` | Process initialization, Koin, logging, crash handler |
| `src/main/java/dev/uhden/AnonConfig.kt` | App context, paths, network, file names |
| `src/main/java/dev/uhden/di/AppModule.kt` | Koin graph |
| `src/main/java/dev/uhden/model/` | Wallet2 models, `external` methods, wallet handles |
| `src/main/java/dev/uhden/services/` | Tor, wallet lifecycle, sync, state, foreground service |
| `src/main/java/dev/uhden/store/` | DataStore repositories (logs, nodes) |
| `src/main/java/dev/uhden/ui/` | Compose UI, navigation, theme, components |
| `src/main/java/dev/uhden/util/` | Security, backup, formatting, profile, locale utilities |
| `src/main/cpp/` | C++ JNI adapter (see its own `AGENTS.md`) |
| `src/main/res/` | Strings, themes, drawables, file-provider paths |
| `src/test/` | JVM unit tests, executed only in CI |
| `src/androidTest/` | Instrumented tests, executed only in CI |

## 3. State and concurrency rules

- `WalletState` is the single UI-facing state owner. Add flows there or in a
  screen-scoped ViewModel; do not duplicate wallet balances, history, or sync state.
- `WalletManager` owns one managed wallet. Use `openWalletUnmanaged` /
  `createWalletUnmanaged` only for explicit copy/decoy work, and always close them.
- Never call wallet2 from the main thread. Balance, history, coins, store, refresh,
  init, proxy, login, and transaction methods block on native I/O.
- JNI invokes `MoneroHandlerThread` callbacks synchronously on the calling wallet2
  thread. The listener starts no JVM thread. Keep callback work bounded and publish
  UI changes through `WalletState`.
- Use structured concurrency. Do not use `GlobalScope`, `runBlocking`, or
  `Thread.sleep` in application code.
- Catch `CancellationException` and rethrow it before generic exception handling.
- Do not hold `Activity`, `Fragment`, `View`, or composable state in long-lived
  singletons. `AnonConfig.context` is the application context only.
- Security-sensitive state changes (wallet open/close, profile switch, proxy change,
  lock/unlock, wipe) must be serialized or guarded; concurrent calls can leave the
  process with keys or a proxy from the wrong profile.
- Navigation drafts live in process-memory route payloads until lock/account change or
  completion; do not clear them from a composable `onDispose` that also runs on
  rotation. Restore and wipe must consume Back while busy and must not retain an
  Activity in a ViewModel operation. Refresh/resync, lock transitions and snapshot
  updates share the wallet state/network locks and keep failures visible; a lock
  failure keeps the overlay and native wallet fail-closed rather than reporting success.
- `WalletState` account, subaddress, label, note and freeze mutations are suspend
  functions serialized under `walletNetworkMutex`; recheck the captured owner inside the
  lock, roll back failed writes where the native API permits, and keep native/IO work off
  Main. Onboarding submissions must be disabled while saving, commit preferences before
  catalog insertion and preserve `CancellationException`.

Explicit coin actions must resolve all requested outputs. A failed selection must not
be treated as an account-wide sweep. Recheck wallet identity after asynchronous preflight.

## 4. Persistence

- The `SharedPreferences` file `anonPref` (`AnonConfig.PREFS`), injected under the Koin
  qualifier `WALLET_PREFERENCES`, holds wallet flags, hashes, proxy/LWS settings, restore
  heights, and profile-specific keys. `KeyStoreHelper` uses a separate `wallet`
  preferences file (`WALLET_PASS_PREFS_NAME`) for wrapped wallet secrets.
- Use `commit = true` for security-relevant writes that must be durable before the
  next step (PIN hash, Keystore migration, profile removal, LWS config).
- Node and log lists use DataStore (`store/NodeDataStore.kt`, `store/LogsDataStore.kt`).
- Profile-scoped transport mode, proxy endpoint, custom node network, and auto-select
  preferences live in `network/TransportModels.kt`. MAIN keeps the legacy keys; DECOY uses
  separate keys and inherits neither MAIN's proxy nor node selection. The saved node
  catalog, logs, cache, and Tor directories remain device-scoped and are covered by the
  documented wipe rules.
- Node records gain `useTls`; do not change the persisted `host`/`rpcPort`/`network` keys
  without a migration. `NetworkType_*` names remain part of the JSON contract.
- Cache files are ephemeral. Any new airgapped export/import file must be covered by
  `AnonConfig.clearSpendCacheFiles` and the wipe path.
- Never write wallet files, keys, seeds, or decrypted backups outside app-private
  storage. The `FileProvider` exposes only `cache/logs`; backups and exports stay
  in app-private cache files or the system document picker.
- Adding a persisted key requires:
  - a constant in `util/Prefs.kt` or `model/node/Node.kt`;
  - profile-awareness if it can differ between main and decoy;
  - a clear/default value and a migration note;
  - inclusion in the correct wipe/remove path.

## 5. Anonymity, privacy, and security in the Android layer

- Treat anonymity as the primary product goal. Do not add analytics, telemetry, crash
  reporting, remote config, persistent tracking identifiers, or new correlation surfaces.
  Review any new log, notification, clipboard use, or network identifier for linkability.
- Keep `FLAG_SECURE` set on the main window. Do not remove it for screenshots,
  debugging, or “sharing”.
- Keep `android:allowBackup="false"` and both backup-exclusion XML files intact.
- Keep the foreground service `exported="false"` and `stopWithTask="true"`.
- Never bypass Tor, I2P or a custom proxy. A custom proxy can reach
  clearnet only when selected for that network. Check TLS requirements
  for both RPC and LWS. Only system VPN permits a connection without
  SOCKS. Require `TRANSPORT_VPN` and monitor loss. Android cannot prove
  per-app routing. I2P Java needs a user-created I2PTunnel SOCKS tunnel.
  Check the listener independently of package detection.
- Apply the transport to both `WalletManager` and the live `Wallet`; a transport change
  must pause refresh, clear incompatible state, and fail closed.
- Do not add exported components, deep links, implicit intents carrying wallet data,
  or new permissions without a review.
- Notification content must go through `StealthMode.notificationBody/title` where
  applicable. Do not include balances, heights, addresses, or transaction counts in
  stealth mode.
- Logs are persisted and user-shareable. Use `Timber`, never `android.util.Log`, except
  for the existing `AnonLogTree` recursion fallback and the `Log` severity constants
  used by the Logs screen. Redact credentials and sensitive wallet data.
  `AnonLogTree` must not log in stealth mode.
- The lock screen must remain on top until background sync has actually exited. Do
  not hide it on a PIN match alone.
- On unlock, clear the previous session's logs (`AppViewModel.openWallet`) and cancel
  stale notifications.
- Profile switching must close the previous wallet and reset `WalletSession` before
  opening another. If close fails, refuse the switch.

## 6. UI and localization

- All user-visible text belongs in `res/values/strings.xml` (or `strings_i18n.xml`)
  with translations in `es-rES`, `ru-rRU`, and `b+zh+Hans`.
- Run the static check `python3 scripts/check-i18n.py` before handing off. It verifies
  key parity, plural quantities, placeholder parity, unresolved `R.string` references,
  and hardcoded Compose text.
- Use `stringResource` / `pluralStringResource`; do not concatenate translated
  sentences. Use placeholders.
- Keep accessibility labels for actionable icons. Decorative images may use `null`,
  but document why.
- Prefer existing theme tokens and components over new hardcoded colors or one-off
  widgets.
- UI must not expose secrets in previews, screenshot tests, or error toasts.

## 7. Error handling

- Convert native/wallet2 failures into stable, localized UI errors. Do not show raw
  wallet2 error strings unless they are known to be safe and non-secret.
- Never silently proceed after a failed `setProxy`, `init`, `lightWalletLogin`,
  `store`, `setPassword`, or `commit`.
- A failed security migration must roll back or leave the previous credential usable.
- Preserve the existing meaning of `Boolean`/sentinel native returns; if a new native
  call can fail in more than one way, prefer a typed result or document every value.

## 8. Validation

- Do not run Gradle, unit tests, instrumented tests, or the emulator locally.
- Allowed: reading, `grep`/`rg`, `git diff`, XML/TOML parsing, `python3
  scripts/check-i18n.py`, `python3 scripts/check-jni-contract.py`, `bash -n`.
- CI is authoritative. Relevant jobs: `unit`, `lint`, `jni-contract`, `i18n`,
  `native-language-policy`, `native`, `instrumented`.
- For UI-only changes, state that runtime rendering and accessibility behavior remain
  unverified until CI/device testing.

## 9. Checklist

- [ ] No main-thread wallet calls.
- [ ] No new state owner duplicating `WalletState`.
- [ ] Both `anon` and `nero` flavors considered, including `VIEW_ONLY`.
- [ ] Main/decoy profile isolation preserved.
- [ ] No new plaintext secret, log, notification, or cache leak.
- [ ] Strings added to every supported locale.
- [ ] Persisted keys have defaults, profile behavior, and wipe coverage.
- [ ] No new dependency outside the version catalog.
- [ ] Static checks pass; runtime claims are marked unverified.

## Additional anonymity implementation invariants

Use `LwsConfig.load/save` with the intended profile; never read legacy MAIN LWS keys in
consumers or copy MAIN consent into DECOY. Diagnostic persistence uses `DiagnosticPolicy`
reviewed constants in all builds; do not plant another logcat tree or forward arbitrary
throwables to system logging. Both notification builders require SECRET lock-screen
visibility. Every authenticated wallet open resets session state after previous close
succeeds. These guards do not prove native callback lifetime or transport socket closure.


Auxiliary wallet paths must use WalletManager retained ownership. Profile deletion uses
`withUnmanagedPathClosed`; checking a path before a separate deletion is insufficient.
Backups/decoys report success only after confirmed auxiliary close. Account/output mutations
reject locked sessions; freeze/thaw verifies the refreshed flag rather than trusting a void
JNI call. Payment address checks must be bound to the exact immutable input snapshot and
revalidated at submission. Background/IO failures must surface through localized UI state.

V4 export must check the independent archive password in both Compose and BackupHelper. Keep both credential inputs out of saved state.

## Wallet review and platform failures

Keep LWS edits on the IO dispatcher under the wallet network mutex. Recheck
the initiating wallet and profile under the provisioning guard before writing.
Changes must revoke the applied route before saving. For pending transactions,
capture the request used for JNI and check the account and ordered rows before
confirmation. A completed coroutine alone cannot signal payment acceptance.
Check stealth redaction in the initial notification builder and on progress.
Serialize service notification updates on the main thread. Cache only successful
deliveries, including their stealth setting. Retry failed redaction and stale
incoming notice cancellation during sync without removing a new neutral notice.
