# Android application — Agent Instructions

Apply the [root rules](../AGENTS.md) to all work under `app/`. Read the
[wallet safeguards](../.agents/wallet-safety.md) before changing any
wallet, UI, network or secret boundary. Select the applicable
[procedures](../.agents/SKILLS.md). Check the
[task register](../.agents/TASKS.md) for active scope and incomplete work.

## 1. Module facts

- Keep one `:app` module, the `dev.uhden` namespace, Android 10 (API 29)
  and both `arm64-v8a` and `armeabi-v7a`. Do not add `x86_64`.
- Check [app/build.gradle.kts](build.gradle.kts) and the
  [toolchain table](../docs/architecture/dependencies.md#build-toolchain).
  Preserve both CMake versions and the common NDK revision unless a
  coordinated upgrade is explicitly in scope. Declare dependencies in
  [gradle/libs.versions.toml](../gradle/libs.versions.toml).
- Preserve `anon` (`dev.uhden.anon`) and `nero` (`dev.uhden.nero`).
  Keep `BuildConfig.VIEW_ONLY` false for ANON and true for NERO.
  Enforce the role where the wallet acts. NERO can prepare unsigned
  payments. It cannot sign. Neither app may relay imported signed files.
- Keep `debug`, debug-signed `stageNet` and unsigned `release` builds.
  Never configure a debug signer for release. The
  [release workflow](../.github/workflows/release.yml) signs the two
  packages in separate protected environments.

## 2. Source layout

Kotlin paths below are relative to `app/src/main/java/dev/uhden/`.
Start with the [architecture](../docs/architecture/overview.md).

| Files | Responsibility |
| --- | --- |
| `AnonApplication.kt`, `AnonConfig.kt`, `di/AppModule.kt` | Process context, startup, paths, logging, crash handling and Koin |
| `model/` | Wallet2 wrappers, managed and auxiliary handles, native declarations |
| `services/` | Wallet state, lifecycle, sync, notifications and embedded Tor |
| `network/` | Transports, endpoint policy and node selection |
| `store/` | DataStore repositories and diagnostic policy |
| `ui/` | Activity, navigation, screens, theme and ViewModels |
| `util/` | Profiles, credentials, backups, settings, language and formatting |
| `app/src/main/res/` | Shared strings, XML policy, icons and themes |
| `app/src/dev/uhden/anon/`, `app/src/dev/uhden/nero/` | Product roots with launcher foregrounds and names |
| `app/src/test/`, `app/src/androidTest/` | JVM and instrumented coverage for authorized CI |

[app/CMakeLists.txt](CMakeLists.txt) builds the JNI adapter with static
archives from `external-libs/<abi>/`. Follow
[app/src/main/cpp/AGENTS.md](src/main/cpp/AGENTS.md) for native changes.

## 3. State and concurrency rules

Follow the [Kotlin procedure](../.agents/skills/android-kotlin/SKILL.md)
for operation ownership and lock ordering.

- Keep `WalletState` as the UI source of wallet, account, history,
  output, sync and connection state. Keep form state with its screen.
  Use application context for long jobs. Never retain activities,
  fragments, views or composable state in a singleton.
- `WalletManager` owns one managed wallet. Reserve unmanaged calls
  for backup copies and decoy provisioning. Retain ownership on failed
  close. Keep recovery files and refuse replacement until closure.
- Keep wallet2 and disk operations off Main, including reads. JNI invokes
  `MoneroHandlerThread` on the calling wallet2 thread. Keep listener work
  bounded. Use structured concurrency, rethrow `CancellationException`
  before generic catches and avoid `GlobalScope`, `runBlocking` and
  `Thread.sleep`.
- Serialize open, close, profile changes, lock, wipe and transport
  application. Serialize refresh, resync, account, subaddress, label,
  note and output changes under `walletNetworkMutex`. Recheck captured
  owners and lock state inside it. Use a nonwaiting profile guard there.
  Backup export can already hold provisioning while waiting for the
  network lock. Never suspend while holding the wallet state monitor.
- Reject duplicate setup, restore and wipe submissions before dispatch.
  Consume Back while busy. Reject partial targets. Commit setup settings
  before catalog insertion. Revert rejected mutations where possible
  and keep failure visible.

## 4. Persistence

- Use `WALLET_PREFERENCES` for Koin injection of `AnonConfig.PREFS`
  (`anonPref`). `KeyStoreHelper` uses the separate `wallet` preferences
  file for wrapped secrets. For new durable writes, use `commitEdit`
  on IO and check its Boolean. AndroidX synchronous edit returns Unit.
  Memory can change on failed commit. Check rollback and preserve key
  absence as well as previous values.
- Keep constants in `util/Prefs.kt` or their owning model. Specify
  defaults, migration, scope and removal. Isolate MAIN and DECOY files,
  Keystore secrets, hashes, restore heights, active RPC credentials,
  LWS and transport settings. Preserve MAIN legacy names. A saved node
  catalog, logs, cache, Tor state and external providers can link profiles.
- Review `store/NodeDataStore.kt` and `store/LogsDataStore.kt`.
  Preserve `model/node/Node.kt` keys including `host`, `rpcPort`,
  `network` and optional `tls` for `useTls`. Node JSON uses lowercase
  network names. Backup metadata uses historical `NetworkType_*`
  spellings. Keep both contracts and validate the build network.
- Before provisioning a proven empty target, reset its LWS consent.
  Only explicit MAIN onboarding may retain its selected node. Restore
  and decoy creation also clear active node fields. See
  [Additional anonymity implementation invariants](#additional-anonymity-implementation-invariants).
- Require an independent v4 archive password in both Compose and
  `BackupHelper`. Keep credentials out of saved state. Preserve older
  readers, distinguish PIN-keyed copies and never retry with a PIN
  after a v4 seed credential failure. For v1, require confirmation of
  the file's origin before the PIN prompt and consume approval once
  for the exact staged preview. Reject a blank recovery seed.
  See [migration checks](../.agents/skills/compatibility-migrations/SKILL.md).
- Limit `anon.json` to 1 MiB of UTF-8 data on export, extraction and
  preview. Preserve the 256 MiB wallet entry and 512 MiB aggregate
  limits and reject symbolic links. Keep legacy archive and Keystore
  readers separate from new writes. Never replace a signing alias
  while upgrading a profile.
- Keep wallet files, secrets and decrypted archives in app-private
  storage. Share only fresh diagnostics under `cache/logs` through
  FileProvider. Use the document picker for approved encrypted backups
  and transaction exports. Cover temporary exchange files in
  `AnonConfig.clearSpendCacheFiles` and wipe cleanup.
- Preserve the document deadline across activity recreation and reject
  stale results after screen-off, timeout or a session change. Keep the
  permission grace period separate. Cancel obscured gestures in the
  main window and review separate windows independently.

## 5. Anonymity, privacy, and security in the Android layer

Apply the [privacy procedure](../.agents/skills/wallet-privacy/SKILL.md)
to lock, notification, diagnostics, clipboard and destructive flows.

- Keep `FLAG_SECURE`, `allowBackup="false"`, both XML backup exclusions
  and the foreground service's `exported="false"` and `stopWithTask="true"`.
  Review every new permission, exported component, intent, URI grant
  and deep link. Never expose wallet data through implicit intents.
- Exclude trackers, analytics, crash reporting, remote configuration
  and new persistent identifiers. Review linkability of every new log,
  notification, clipboard item and network value. Keep `Timber` events
  within `DiagnosticPolicy` in all builds. Suppress persistence in
  stealth. Never forward arbitrary exceptions or add a logcat tree.
  Preserve the narrow recursion fallback and severity constants.
- Keep wallet discovery independent of provider startup. Authenticate
  before acquiring transport. Keep embedded Tor as the default. Apply
  a route to both the manager and wallet. Pause refresh and revoke
  incompatible state on change. Never bypass Tor, I2P or a custom
  SOCKS5 proxy. Check TLS for both RPC and LWS. I2P Java needs a
  user-configured SOCKS tunnel. Package presence cannot prove readiness.
- Only a selected system VPN allows online operation without SOCKS.
  Require an active VPN and loss monitoring. Android cannot establish
  per-app routing from that signal. A custom clearnet provider still
  needs its explicit destination policy and proxy.
- Reset session state after successful close and authenticated open.
  A failed close blocks profile switching. A PIN match alone cannot
  dismiss a lock. Keep the overlay until native resume or fresh open
  succeeds. Clear stale diagnostics, notifications and clipboard on
  session changes. A screen transition cannot prove native key disposal,
  callback quiescence or socket closure.

## 6. UI and localization

Use the [design system](../docs/architecture/design-system.md),
[branding skill](../.agents/skills/branding/SKILL.md),
[Compose procedure](../.agents/skills/jetpack-compose/SKILL.md) and
[localization procedure](../.agents/skills/localization/SKILL.md).
All logos, adaptive icons, colors, typography and imagery must follow the
[brand manual](../branding/guidelines.md). Distinguish development controls
from [published features](../docs/user/features.md).

- Only live recreation with retained owners may restore navigation.
  A cold start requires wallet discovery and authentication. Carry
  opaque tokens in routes. Keep payment data, backup URIs, addresses
  and keys out of bundles. Expire missing payloads. Clear drafts on
  lock, owner change or completion. Routine composition disposal can
  happen on rotation.
- Check every dialog and sheet above the activity overlay. Block Back,
  pointer and accessibility access to underlying controls while locked.
  Reject stale callbacks before publishing, sharing or submitting.
- Use shared Material components and theme roles. Provide localized
  labels on actionable icons. Document decorative exceptions. Exclude
  sensitive content from previews, test tags, error text and semantics.
- Use `stringResource` or `pluralStringResource` with complete messages
  in `app/src/main/res/values/strings*.xml`. Keep Spain Spanish, Russian
  and Simplified Chinese in sync. Only product defaults may define
  nontranslatable `app_name`. A localized override can replace the
  launcher identity.

## 7. Error handling

Preserve Boolean and sentinel contracts across JNI. Prefer typed
outcomes when failures differ. Map failures to stable, localized errors.
Never display unreviewed exceptions or wallet2 messages. Check every
proxy, init, login, store, password change, close and commit result.
Keep previous credentials recoverable after migration failure. Report
partial cleanup and ambiguous submission separately from rejection.
A completed coroutine cannot establish success.

## 8. Validation

Local work is static only. Do not run builds, tests or emulators.
Follow the [verification rules](../.agents/verification.md). Inspect
source, XML, TOML and diffs. Run the relevant static checks, including
`python3 scripts/check-i18n.py`, before handoff. Check the
[register](../.agents/TASKS.md) for unresolved resources in onboarding,
PIN checks, seed display and backup export. Keep onboarding, PIN, seed
and backup keys complete in all four catalogs; parity alone does not
prove that every referenced identifier exists. Unresolved identifiers
block a complete build.

Review the manual [test workflow](../.github/workflows/test.yml) for
`unit`, `lint`, `jni-contract`, `i18n`, `native-language-policy`,
`native`, `assemble` and `instrumented`. Separate historical results,
current static evidence and unverified behavior. Layout, accessibility,
lifecycle and native integration need
[validation](../docs/development/validation.md) on the relevant revision.

## 9. Checklist

- [ ] Both flavors retain their role, package, launcher and signing path.
- [ ] Wallet2 stays off Main under a single owner and cancellation works.
- [ ] Profile boundaries, transport revocation and cleanup are covered.
- [ ] New keys have defaults, migration, isolation and removal rules.
- [ ] No credential or private metadata enters logs, saved state or previews.
- [ ] All four catalogs and both product labels have been checked.
- [ ] Dependencies stay in the catalog. Report static and runtime gaps.

## Additional anonymity implementation invariants

Check [transport policy](../docs/architecture/network-transport.md)
and [LWS integration](../docs/architecture/light-wallet-server.md)
against current Kotlin and native paths. The following rules concern
the development tree.

1. `LwsConfig.load` is for the editor. `loadForSession` decides whether
   stored settings can permit a session. A null result blocks both
   backends. A failed write must revoke the decision and leave previous
   fields editable. Do not restore an enabled flag or assume RPC consent.
2. On IO under the network mutex, recheck the initiating wallet, profile,
   route and saved baseline under the profile guard. Revoke the applied
   route before saving a change. Bind view-key consent to the exact
   endpoint. Recheck native endpoint and proxy before login. Switching
   backends requires reopening. A same-mode LWS change may take effect
   before restart.
3. Keep daemon trust disabled on RPC startup and reconnect and around
   untrusted LWS login. A catalog label cannot authorize wallet2 trust.
   `KeyImageApproval` grants one explicit full-node import. Verify the
   endpoint, wallet, profile, account and route under the network lock.
   Keep the daemon untrusted throughout the call and recheck in
   `finally`. On failure fault the session and revoke the route. For
   direct VPN access verify the process network before authorization.
   Do not unbind a lost VPN until the old route is revoked and a new
   proxy route is being established.
4. An archive cannot grant connection consent. After a successful
   restore, optional legacy nodes can enter the shared catalog only as
   validated untrusted candidates without credentials, and only if
   DECOY is empty. Check later automatic selection separately. Retain
   the wallet on catalog failure. The 2.4.0 restore path can activate a
   compatible legacy node. Keep that warning in the release guide.

## Wallet review and platform failures

- Keep managed and auxiliary deletion under `withWalletPathClosed`,
  which includes `withUnmanagedPathClosed`. For wipe, remove only the
  authenticated profile inside the successful close callback. An earlier
  idle check cannot prevent replacement. Require confirmed auxiliary
  close before reporting backup or decoy success.
- Reject locked mutation. Check refreshed freeze state. Require every
  explicitly selected coin. Reject an unresolved selection before sweep.
  Capture recipients, ordered rows, account and native draft identity
  before review. Revalidate at confirmation. Equal totals alone cannot
  authenticate recipients. Record any missing identity check as a
  blocker.
- Serialize service notification changes on Main. Require secret
  visibility and one stealth snapshot for both foreground and incoming
  notifications, from initial display through progress and restarts.
  Use `StealthMode` formatting. Hide balances, heights, counts and
  addresses. Cache only successful deliveries. Retry failed redaction
  and cancellation of stale incoming notices without removing a new
  neutral notice.
