---
name: android-kotlin
description: "Use for ANONERO Kotlin application logic, ViewModels, coroutines, Flow, Koin, lifecycle, service ownership, persistence and wallet state. Pair with the Compose or JNI procedure when a change crosses those boundaries."
---

# Android and Kotlin application layer

## Scope and prerequisites

Read the [root rules](../../../AGENTS.md), [Android rules](../../../app/AGENTS.md),
[wallet safeguards](../../wallet-safety.md) and
[architecture](../../../docs/architecture/overview.md). Document the
asset, linkability, owner, failure modes, mitigations, compatibility,
evidence and rollback before changing a boundary. Use the
[Compose procedure](../jetpack-compose/SKILL.md) for UI and
[native procedure](../native-jni/SKILL.md) for JNI lifetime and ABI.

## Find the state owner

Start in `app/src/main/java/dev/uhden/`. Trace one operation from its
screen through a ViewModel, service or repository to its durable store
or native call. Trace callbacks, cancellation and ownership in reverse.

- `AnonApplication.kt` and `di/AppModule.kt` establish application
  context, startup work and Koin lifetimes. Keep one process owner for
  shared services. Use a screen ViewModel for local input and progress.
  Never retain activities, views or navigation controllers in long jobs.
- `services/WalletState.kt` owns the UI view of balances, history,
  accounts, subaddresses, coins, sync, connectivity and lock state.
  Expose changes through the existing flows. Do not duplicate the cache.
- `services/AnonWalletHandler.kt` coordinates wallet and route operations.
  `network/TransportController.kt` manages provider selection.
  `services/TorService.kt` owns embedded Tor only.
- `model/WalletManager.kt` owns one managed wallet. Check reservation
  and close in `model/ManagedWalletSlot.kt`. Backup copies and decoy
  creation use auxiliary handles. Keep ownership and recovery files
  after a false or throwing close. Retry before deletion.
- JNI retains `services/MoneroHandlerThread.kt` as a listener. Install
  it offline inside the startup failure guard. Wallet callbacks run
  synchronously on the calling wallet2 thread. Keep callbacks bounded
  and publish through `WalletState`.

## Serialize work and handle interruption

1. Capture the wallet object, profile, account and immutable inputs
   before suspension. Check them under the owning lock and again before
   publication. Resolve the managed wallet at the expected file. A path
   alone cannot identify a session. Reject locked, closing, stale and
   replaced owners. Kotlin identity checks cannot prove JNI quiescence.
2. Keep wallet2 calls off Main, including reads, init, password changes,
   refresh, login, proxy updates, store and transaction construction.
   Dispatch file checks, PackageManager IPC, hashing and durable writes
   to IO. Update Compose state on Main. Keep operations self-contained
   so callers cannot accidentally run expensive work on Main.
3. Use structured concurrency. Avoid `GlobalScope`, `runBlocking` and
   `Thread.sleep`. Rethrow `CancellationException` before generic catches.
   Restrict noncancellable cleanup to the resources already acquired.
   Make failures observable, including false returns from native calls.
4. Serialize refresh, resync, account, label, note, subaddress and
   output mutations with `walletNetworkMutex`. Recheck the selected
   account and outputs inside it. Use the shared label bounds. Revert
   failed mutations where supported. Never suspend inside the
   `WalletState` or managed slot monitor.
5. Check every nested lock against `util/WalletProfiles.kt` and
   `util/backup/BackupHelper.kt`. For export, provisioning precedes
   the backup mutex, then the wallet network mutex. Restore acquires
   provisioning before the backup mutex. While holding the network
   mutex, use the nonwaiting `tryProfileMutation` or
   `tryProfileMutationSuspend` and fail if busy. Waiting there for
   provisioning can deadlock against export. Take the network mutex
   before `transportApplyMutex` when both are needed.
6. Close native handles outside the slot monitor. Keep authenticated
   removal inside the successful close callback and the auxiliary
   closed-path guard. Never infer availability from a temporarily hidden
   closing wallet. Recheck for a replacement before shared cleanup.

## Follow setup, unlock and lock through completion

- In `ui/onboard/OnboardViewModel.kt` latch a submission before
  dispatch. Under provisioning, check the target files, wrapped secret,
  credential keys and managed slot before creating a wallet. Keep the
  reservation through credential setup. Serialize backup restore too.
  Reset prior endpoint consent only after proving an empty target.
  Never discard a failed close or overwrite a partial recovery.
- Hold onboarding words, passphrase, view-key payload and provisioned
  owner in memory only. Recheck the exact authorized MAIN wallet,
  credential, primary address and spend capability before returning
  new seed words. A replacement handle after lock requires a fresh
  authenticated open and identity checks. Clear references on completion
  and `onCleared`. Never save a hash, recovery proof or secret in a
  bundle, navigation argument or log.
- Trace `ui/viewmodels/AppViewModel.kt` through the open mutex,
  session cleanup and main-thread service handoff. Inspect cancellation
  on both dispatcher changes. Close only the captured wallet before
  delivery. After delivery preserve service ownership. Wait for explicit
  startup readiness before clearing a fresh-unlock gate; a queued
  service launch cannot establish readiness. Keep offline-signer
  success offline and preserve later lock/fault state.
- For `ui/MainActivity.kt` and `WalletState`, keep lock transitions
  independent of activity recreation. Latch a lock request even when
  no wallet is visible, clear focus, IME, dialogs, local fields and
  sensitive setup state, return to the welcome step, and dismiss only
  an unconfigured no-wallet overlay while preserving active CREATE
  provisioning through seed display. Publish the overlay and clear
  sensitive drafts, clipboard and cache before waiting for network or
  transport locks. Keep native disposal under serialization and close
  under the documented wallet-then-transport lock order. On failure,
  preserve the locked offline state and require a fresh authenticated
  open. Keep normal unlock covered through native restore and refresh
  restart. Check the different ANON and NERO paths in the
  [wallet privacy procedure](../wallet-privacy/SKILL.md).
- Preserve in-memory route payloads through rotation until completion,
  lock or account invalidation. A composable's `onDispose` can run
  during recreation. Clear secure field text and undo history when
  disposing fields. Close dialogs above the overlay and recheck delayed
  results. Never reconstruct a pending payment, QR export or consent
  after process death from identifiers alone.

## Persist deliberately

1. Use Koin's `WALLET_PREFERENCES` qualifier for `AnonConfig.PREFS`.
   Inspect `util/Prefs.kt`, `util/WalletProfiles.kt` and `store/`
   before adding a key. Specify owner, default, legacy reader, rollback
   and removal. Preserve MAIN keys and DECOY isolation. Review linkable
   values, logs and network requests. Exclude telemetry, tracking IDs
   and raw credential or wallet data from diagnostics.
2. Use `SharedPreferences.commitEdit` when correctness needs disk
   confirmation. Commit the same editor that received mutations even
   with delegating wrappers. Check the Boolean. Keep the `UseKtx`
   exception local to this helper. AndroidX synchronous edit returns
   Unit. In-memory changes can precede a failed write. Restore key
   presence and values where applicable and check rollback too.
3. Use `safeString`, `safeBoolean`, `safeInt` and `safeLong` for
   optional startup and display preferences. Keep PIN, passphrase and
   throttle reads fail-closed. Wrong-typed stealth and auto-lock entries
   independently enable protection. A failed write must never publish a
   tentative reduction in protection.
4. Inspect `ui/onboard/NodeSetup.kt`. Parse the build network and
   explicit port without initializing JNI. Clear stale credentials on
   endpoint changes and all active keys for offline setup. Serialize
   submissions and commit before catalog insertion. Revoke the route,
   publish offline status and explain when a saved configuration has
   no compatible node.
5. Trace `network/TransportModels.kt` and `util/PrivacySettings.kt`.
   Keep embedded Tor as the default. Reject malformed transport records.
   `LwsConfig.load` supplies editor values. Use `loadForSession` for
   runtime decisions. A null result blocks both LWS and full-node
   fallback. After a failed LWS write, preserve the editable endpoint
   and revoke consent. Never treat a partial record as a valid disable.
6. Serialize changes through the handler. Recheck the original wallet,
   profile, saved endpoint and route before committing consent. An
   approved same-mode LWS change can take effect before restart.
   Revoke trust and route on failure. Require successful VPN callback
   registration before considering network capabilities. Review
   [routing](../tor-networking/SKILL.md) and
   [view-key disclosure](../monero-lws/SKILL.md).

## Check financial and product boundaries

- Bind review to the original input and native transaction. Reserve
  submission before dispatch. Back, rotation, stale callbacks and
  delayed refresh must never submit twice or turn an unknown outcome
  into success. Check the terminal payment result.
- In NERO, permit a view-only balance lookup only after an explicit
  `KeyImageAction.CONTINUE`. Exchange leaves preflight before checking
  funds. Require a trusted full node for key image import. Block LWS
  before scanning. Reject simultaneous QR imports, incomplete writes
  and unsigned sets outside the single-transaction review contract.
  Preserve disabled signed-file relay in both apps.
- Require a nonblank recovery seed before publishing an archive.
  Preserve archive, exchange and JNI formats. A lock cannot revoke
  an already shared file or reliably cancel an in-flight native call.
- Verify product-specific resources under `app/src/dev/uhden/anon`
  and `app/src/dev/uhden/nero`. Use the
  [localization procedure](../localization/SKILL.md) for launcher and
  notification identity. Check theme mode, system night changes and
  edge-to-edge bars after recreation.

## Static checks and completion criteria

```sh
root=app/src/main/java/dev/uhden
rg -n 'GlobalScope|runBlocking|Thread\.sleep|android\.util\.Log' "$root"
rg -n 'WalletManager\.instance|!!|catch\s*\(' "$root"
rg -n 'put(String|Boolean|Long|Int)|commitEdit|\.apply\(' "$root"
rg -n 'withLock|tryProfileMutation|synchronized' "$root"
python3 scripts/check-kotlin-cancellation.py
python3 scripts/check-i18n.py
python3 scripts/check-jni-contract.py
```

Record owners, lock order, cancellation behavior, persistence failures,
profile isolation and stale-callback handling for the changed path.
The static guards cannot establish compilation or runtime safety.
Review successful and failed CI logs for both products and Android
test variants, including warnings. With authorization, add regression
coverage for false writes, interrupted unlock, lock during consent or
export, rejected imports and rapid Back during submission. Follow the
[validation matrix](../../../docs/development/validation.md). Report
missing evidence explicitly. On regression, preserve wallet files and
withhold distribution. Plan rollback of related UI and owner checks
together, preserving data compatibility.

## Maintenance & Continuous Learning

When a callback or lifetime changes, trace late delivery after lock,
profile switch and process recreation. Document the recovery owner,
update [architecture](../../../docs/architecture/overview.md) and use
the [documentation procedure](../documentation/SKILL.md).
