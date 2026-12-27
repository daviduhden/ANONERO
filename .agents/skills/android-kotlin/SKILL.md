---
name: android-kotlin
description: "Use when changing ANONERO's Android/Kotlin application layer: ViewModels, coroutines and Flow, Koin wiring, lifecycle, services, DataStore or SharedPreferences, or wallet-state plumbing. Not for Compose-only UI work or native JNI changes."
---

# Android and Kotlin application layer

## When to use

- Adding or changing a ViewModel, screen state holder, service, repository, or Koin
  binding.
- Changing coroutine/Flow behavior, background sync, wallet lifecycle, or persistence.
- Reviewing Kotlin code for threading, lifecycle, state-ownership, or profile-isolation
  defects.

Do not use for pure Compose layout changes (use `jetpack-compose`) or C++/JNI changes
(use `native-jni`).

## Read first

- `AGENTS.md`
- `app/AGENTS.md`
- `app/src/main/java/dev/uhden/di/AppModule.kt`
- `app/src/main/java/dev/uhden/AnonApplication.kt`
- `app/src/main/java/dev/uhden/services/WalletState.kt`
- `app/src/main/java/dev/uhden/services/AnonWalletHandler.kt`
- `app/src/main/java/dev/uhden/services/MoneroHandlerThread.kt`
- `app/src/main/java/dev/uhden/model/WalletManager.kt`
- `app/src/main/java/dev/uhden/util/Prefs.kt`
- `app/src/main/java/dev/uhden/util/WalletProfiles.kt`

## Invariants

- `WalletState` is the single UI-facing source of truth for balances, history,
  accounts, subaddresses, coins, sync progress, connection status, and offline state.
- `WalletManager` manages exactly one live wallet. Unmanaged wallets are only for
  copies (backup re-keying) and decoy provisioning, and must be closed.
- Every wallet2 call is off the main thread. This includes `init`, `refresh`,
  `store`, `setPassword`, `setProxy`, `setDaemon`, `lightWalletLogin`, balances,
  history, coins, and transaction construction.
- JNI calls `MoneroHandlerThread` synchronously on the calling wallet2 thread.
  JNI retains the target. Install the listener while offline under the startup
  failure guard. Keep callback work bounded and publish through `WalletState`.
- Do not introduce `GlobalScope`, `runBlocking`, `Thread.sleep`, or a second wallet
  state cache.
- Catch `CancellationException` and rethrow it before generic `Exception` handling.
- When correctness depends on a successful disk write, use `SharedPreferences.commitEdit`
  and handle its Boolean result. Android can update in-memory preferences before reporting
  disk failure. The AndroidX Unit-returning edit extension cannot report that failure.
  Commit the same editor that received the mutations, including when a wrapper delegates
  fluent setter calls to another editor.
- Never log seeds, passphrases, PINs, wallet passwords, Keystore material, or node
  credentials. `Timber` output is persisted.
- No analytics, telemetry, crash reporting, remote config, tracking IDs, or new
  persistent identifiers. Review every new preference key, log line, and network value
  for linkability and metadata exposure.
- Main/decoy profiles must never read, copy, or wipe each other implicitly.

## Procedure

1. **Identify the owner.** Decide whether the change belongs in `WalletState`, a
   screen ViewModel, `AnonWalletHandler`, `TorService`, or a repository. Do not add a
   parallel state holder.
2. **Trace the data flow.** Kotlin UI -> ViewModel -> `WalletState` -> `Wallet` ->
   JNI. Note whether the path touches the wallet thread, disk, Tor, or a profile.
3. **Add the smallest API.** Prefer a `StateFlow`/`SharedFlow` in `WalletState` or a
   `LiveData`/`StateFlow` in the ViewModel. Keep wallet mutation methods suspended and
   serialized with `walletNetworkMutex` when they change account, subaddress, label,
   note or output state; recheck the captured wallet/owner inside the lock and keep the
   network -> profile-mutation lock order. Do not suspend while holding the `WalletState`
   monitor.
4. **Wire Koin.** Add the dependency in `AppModule.kt`, using an existing qualifier for
   `WALLET_PREFERENCES`. Do not create a second `SharedPreferences` instance with a
   different name.
5. **Handle failure.** Return a typed failure or a safe default that cannot be mistaken
   for success. Do not fall through to a direct connection or an unverified state.
6. **Persist deliberately.** Add keys to `util/Prefs.kt`, decide profile-awareness,
   default value, and wipe behavior. If the value is security-relevant, use `commit`.
7. **Test only in CI.** Add a JVM unit test if the logic is pure Kotlin (formatting,
   parsing, migration). Do not run it locally. Instrumented/device behavior needs CI.
8. **Static review.** See checks below; then state what remains unverified.

## Static checks

```sh
grep -rn "GlobalScope\|runBlocking\|Thread.sleep" app/src/main/java
grep -rn "android.util.Log" app/src/main/java
grep -rn "WalletManager.instance" app/src/main/java/dev/uhden/ui
grep -rn "!!" app/src/main/java/dev/uhden/services app/src/main/java/dev/uhden/util
grep -rn "putString\|putBoolean\|putLong\|putInt" app/src/main/java/dev/uhden | grep -v Prefs.kt
python3 scripts/check-i18n.py
python3 scripts/check-jni-contract.py
```

Review every new `catch` for swallowed cancellation or swallowed wallet failure.
Review every new preference key for profile isolation and wipe coverage.

## Completion criteria

- [ ] State owner identified; no duplicate source of truth.
- [ ] Wallet calls are off the main thread.
- [ ] Cancellation is preserved.
- [ ] Security-relevant writes are durable and redacted.
- [ ] Main/decoy isolation is unchanged or explicitly extended.
- [ ] New persisted keys have defaults, profile behavior, and wipe coverage.
- [ ] Static checks pass.
- [ ] Runtime claims are marked unverified until CI.


For auxiliary wallets use retained ownership and an atomic closed-path deletion action.
Keep resource ownership after false/throwing close; do not merely log and forget it. Account
and output mutation methods reject locked sessions, preserve cancellation and surface failure.
Use immutable snapshots across IO dispatch, bind asynchronous validation to checked inputs,
and discard results after wallet/input changes. `scripts/check-kotlin-cancellation.py`
guards unqualified catch imports; it is not Kotlin compilation.

Serialize MAIN onboarding and backup restore from the empty-target check through
wallet/credential setup. When nested, take the MAIN provisioning mutex before the
backup mutex. Do not treat a temporarily hidden closing wallet as an empty slot.

Bind send and startup inputs to the captured wallet/profile before suspending. Recheck eligibility before using snapshots for a native operation. Parse saved node configuration using the build network without initializing JNI. Clear onboarding seed, passphrase, key-payload and cached wallet references on completion/onCleared, and keep provisioning methods self-contained on the IO dispatcher. Hash/parse/restore settings with strict explicit node ports and durable preference commits; do not rely on the main dispatcher for wallet2 or file operations.

Sensitive UI work must authenticate against an explicit profile and call only the captured
wallet after checking it still owns that profile's path. Recheck before publishing a
secret result or starting destructive work. Scope secure wipe to the authenticated
path and stop shared cleanup when a new or closing managed wallet has reserved the slot.
Snapshot guards complement native lifetime checks. They do not provide JNI quiescence.

Read optional startup, theme, locale and display preferences through the
`safeString`/`safeBoolean`/`safeInt`/`safeLong` helpers in `util/Prefs.kt` so a
wrong-typed restored value cannot crash the process. Keep authorization reads
fail-closed: `LwsConfig.load` disables a corrupt record, `TransportConfig.load`
blocks an incomplete or wrong-typed route, corrupt PIN/passphrase hashes do not
match and corrupt throttle state stays locked. Check stealth and auto-lock
separately. Each wrong-typed entry reads as enabled without overriding
the other preference. Do not use safe defaults to turn a corrupt
configuration into a direct connection or valid view-key consent. Serialize
transport and LWS preference writes through the handler's wallet network lock
and recheck the transport snapshot before committing consent.

## Lifecycle and persistence pitfalls

Keep the UseKtx exception confined to the implementation of commitEdit. The
AndroidX extension returns Unit for synchronous edits. PIN, transport and wipe
callers must observe a false disk-write result. Review Android test variant
compiler logs even when unit tests and main source compilations are clean.

Treat callback registration as part of VPN readiness. Check the registration
result before reading network capabilities. Keep durable preferences off the UI
thread and bind queued LWS changes to the wallet displayed when editing began.
For asynchronous payment feedback, use the published terminal state.
Serialize node onboarding submissions off the main dispatcher, disable duplicate taps,
commit preferences before catalog insertion and roll back the same keys on failure.
Validate subaddress labels with the shared trim/nonblank bound. React to theme mode and
system night changes when applying edge-to-edge system bars. Launch lock transitions from
a process scope rather than an Activity-coroutine scope that is cancelled on configuration
changes, and update Compose state from the main dispatcher in lock-screen cleanup paths.

## Lock transitions during consent, QR exchange and review

A person holding a locked device can interact with a dialog window above
the activity overlay. A delayed or repeated camera callback may reach a
different session. Protect the LWS view key, recipient identity, diagnostic
timestamps and offline exports by hiding modal content on lock, clearing
pending consent and checking wallet, profile and lock again at dispatch.
Reject simultaneous UR imports, incomplete writes and unsigned sets outside
the single-transaction review contract. Reserve broadcast before dispatch
so Back cannot expose a second payment while the first is being submitted.
Keep existing archive, UR, JNI and route formats. These checks do not stop
an in-flight native operation or revoke access to an already shared file.

In authorized CI and on disposable devices, lock while a consent dialog,
diagnostic export, backup field, QR sheet or document picker is open. Verify
that a stale session cannot publish data, that interrupted imports and false
stores show failure, and that rejected multi-transaction sets cannot be
signed. Exercise rapid Back and rotation during submission. If a regression
appears, withhold distribution, preserve wallet files and revert the affected
UI and owner checks together before revalidating the prior candidate.

Keep route drafts and in-memory payloads alive until the destination is actually
finished; never clear shared wallet payloads from a composable `onDispose` that also
runs on rotation. Serialize refresh/resync with the wallet network lock and recheck
the captured wallet/profile and lock state inside it. A background/lock transition
must publish failure rather than swallowing pause/offline exceptions, and an unlock
must keep the overlay until native restore and refresh restart complete. Move unlock
transitions to a process scope or ViewModel so composition destruction cannot turn a
valid unlock into a permanent background-sync fault. Avoid retaining Activity
instances in ViewModel operations; use application context for service/notification
cleanup. Startup filesystem checks, PackageManager IPC and preference commits must run
off Main. Preserve clipboard ownership markers on ambiguous background access.
Keep a newly opened wallet under the unlock mutex until main-thread service
handoff. Cancel before and after the dispatcher change. Close only the
captured wrapper on failed delivery and preserve service ownership after
delivery. Ensure the PIN throttle writes and native close stay off Main.

Publish the background-sync lock state and clear clipboard/cache/route payloads before
waiting on `walletNetworkMutex` or `transportApplyMutex`; keep only native sync/pending
disposal work under those locks. Serialize backup export with `walletNetworkMutex` and
require a nonblank recovery seed before publishing an archive. Failed LWS commits leave
LWS disabled while restoring the previous endpoint fields; failed node preference
commits restore each key's presence and value. Route network-setting failures through
the handler's fail-closed trust/route revocation, clear secure `TextFieldState` text and
undo history on disposal, and issue a fresh receive subaddress when Receive opens.

Use the Gradle product roots `app/src/dev/uhden/anon` and
`app/src/dev/uhden/nero` for product-specific resources. Keep shared Kotlin
and JNI in `dev.uhden`. Follow the [localization procedure](../localization/SKILL.md).
A localized `app_name` can supersede the default launcher label. Check both products in all supported locales, including
the resolved Android label, regular notifications and stealth redaction.

For NERO payments, permit a view-only balance lookup only on an explicit
`KeyImageAction.CONTINUE`. Exchange leaves the preflight before checking
funds. LWS must surface the trusted-node requirement without opening the
scanner. Check both flavors for unused branch expressions in successful jobs.

## Maintenance & Continuous Learning

When callback ownership changes, trace cancellation and late delivery after
lock, profile switch and process recreation. Document which component owns
recovery.

Review the [Android lifecycle](../../../docs/architecture/overview.md)
and apply the [documentation procedure](../documentation/SKILL.md).
