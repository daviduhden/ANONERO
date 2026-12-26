---
name: wallet-privacy
description: "Use when implementing or reviewing Stealth Mode, Decoy Wallet, Duress PIN, lock and auto-lock behavior, notifications, logs, clipboard handling, or secure wipe. Distinguishes local anonymity and coercion mitigation from network anonymity."
---

# Wallet anonymity, privacy, and coercion controls

## Scope and priority

ANONERO's primary goal is anonymity, with privacy and security as required pillars. This
skill covers local-exposure controls (stealth, notifications, clipboard, recents, wipe) and
coercion controls (decoy, duress). They reduce local observability and some physical-access
risks; they do **not** provide network anonymity, transaction unlinkability, or plausible
deniability. Network anonymity belongs to `tor-networking` and `monero-lws`.

## When to use

- Changing stealth notifications, hidden amounts, auto-lock, or log suppression.
- Changing decoy wallet creation, duress PIN, profile selection, or profile removal.
- Changing the lock screen, background sync lock, secure wipe, clipboard, or
  notification content.
- Reviewing whether a change leaks main/decoy data across profiles.

## Read first

- `AGENTS.md`
- `app/AGENTS.md`
- `app/src/main/java/dev/uhden/util/PrivacySettings.kt`
- `app/src/main/java/dev/uhden/util/WalletProfiles.kt`
- `app/src/main/java/dev/uhden/util/PinHash.kt`
- `app/src/main/java/dev/uhden/util/PinThrottle.kt`
- `app/src/main/java/dev/uhden/ui/home/LockScreen.kt`
- `app/src/main/java/dev/uhden/ui/home/settings/DecoySettings.kt`
- `app/src/main/java/dev/uhden/ui/home/settings/SecureWipe.kt`
- `app/src/main/java/dev/uhden/services/AnonWalletHandler.kt`
- `app/src/main/java/dev/uhden/services/AnonNeroService.kt`
- `app/src/main/java/dev/uhden/ui/MainActivity.kt`
- `app/src/main/java/dev/uhden/ui/viewmodels/AppViewModel.kt`

## Anonymity contribution

| Control | Primary property | Not provided |
| --- | --- | --- |
| Stealth mode | Local observability reduction | Network anonymity, transaction privacy |
| Hidden amounts | Shoulder-surfing resistance | On-chain confidentiality (Monero supplies that) |
| Auto-lock/background sync | Reduced unlocked-window exposure | Protection from root/forensics |
| Decoy wallet | Separation of wallet files and identities on device | Plausible deniability, network anonymity |
| Duress PIN | Coercion path to a decoy profile | Proof of coercion resistance |
| Secure wipe | Reduced residual local data | Erasure of backups, remote copies, or forensic traces |

## Threat model

Protect against:

- a thief or casual observer with the unlocked/locked device;
- shoulder surfing, recents thumbnails, screenshots, and notification previews;
- an attacker who extracts app files but not the Keystore;
- a coerced user who needs a second wallet/PIN.

Not protected against:

- root, forensic imaging, or a compromised OS;
- an attacker who can execute code in the app context and read memory;
- a compromised Keystore/TEE;
- network metadata correlation by a node/LWS/Tor observer;
- a camera pointed at the screen;
- an accessibility service or screen-capture-privileged app that the OS allows.

State these limits explicitly in reviews and user-facing text.

## Stealth mode invariants

- `FLAG_SECURE` is set unconditionally in `MainActivity`; stealth mode does not replace
  it.
- Stealth notifications must not contain balances, heights, addresses, transaction
  counts, or the product name. Use the existing `StealthMode.notificationTitle/Body`
  and `incomingBody` with a single stealth snapshot in each builder. Include
  startup, progress bars, service restarts and stale notices when toggling.
  Check all locales and confirm the status bar still enforces secret visibility.
- `AnonLogTree` suppresses persisted logs while stealth is enabled.
- Hidden amounts and auto-lock are UI-level reductions, not encryption.
- Auto-lock enters background sync on `onStop` only when stealth and auto-lock are
  enabled. Do not weaken the `isChangingConfigurations`/`isFinishing`/permission-prompt
  guards.

## Decoy and duress invariants

- Main wallet file: `anon`. Decoy wallet file: `anon-alt`.
- Separate Keystore-wrapped secret, PIN hash, passphrase hash, and restore height for
  each profile.
- `WalletSession.profile` is **not persisted**. Every process start begins at MAIN;
  the entered PIN selects the profile. Do not persist “last used profile”.
- `WalletProfileStore.resolvePin` always performs both PIN derivations, using a dummy
  derivation when no decoy exists, so timing does not reveal whether a duress PIN is
  configured.
- A duress PIN must never equal the main PIN. A decoy passphrase must never equal the
  main passphrase. Enforce both at configuration time.
- Decoy setup is available only from the main profile and is refused in the decoy
  session and in the view-only `nero` build.
- The decoy cannot be exported through the encrypted backup path; its seed is the
  recovery path.
- Wiping from the decoy removes only the decoy profile’s files, Keystore secret,
  hashes, restore height, LWS/transport preferences and active RPC endpoint keys. It
  must not delete or lock the main wallet. A shared node catalog is cleared only when no
  profile remains; logs/cache/Tor directories are shared device scope.
- `removeProfile` is the only sanctioned removal path; do not ad-hoc delete wallet
  files or preference keys.
- On a profile switch, close the previous wallet and reset `WalletSession`; if close
  fails, refuse the switch rather than leave both profiles’ keys referenced.
- Clear logs on every successful unlock so a decoy session cannot read the main
  session’s diagnostics and vice versa.
- Do not reveal which profile was opened in notifications, recents, or UI labels.

## Secure wipe invariants

- Require the seed passphrase, not just a tap.
- Stop the foreground service, pause/stop wallet sync, close the wallet, remove the
  active profile (including its LWS/transport/active-node keys), reset live transport
  state, wait for embedded Tor stop confirmation and delete both Tor directories, then
  clear only shared non-credential state (logs, cache, PIN throttle; shared node catalog
  only when no profile remains).
- Do not clear the entire preference file; that would strand the other profile.
- Delete cache backups, extracted restores, and airgapped export files.
- A failed wallet close must fail the wipe, not report success.

## Release hardening checks

- A background-sync fault and any failed light-wallet/offline lock close must set
  `freshWalletUnlockRequired`, clear clipboard, spend-cache files, route payloads and
  pending drafts through the WalletState disposal seam (so JVM tests do not initialize
  native WalletManager), and leave the overlay up. Fresh unlock must run on the process-owned
  wallet scope and clear the lock only after the Main-thread handoff and log/clipboard/
  notification sanitation. Never route a fault back through normal `exitBackgroundSync`.
- On NERO, a fresh view-only wallet has unknown key images and a zero view-only balance.
  Send and Pay to Many must offer the key-image preflight before rejecting the amount,
  then resubmit only after the imported images reach the current wallet state.
  LWS cannot authorize this import. Show the trusted full-node requirement
  before opening a scanner when the current route cannot complete it.
- Clearing the host in onboarding selects offline-signer mode and must remove all
  profile-scoped node keys; failed preference commits restore presence and previous values.
  Saving a transport with no compatible node may persist configuration but must revoke the
  route, mark the wallet offline and report that a node is required.
- The Receive screen issues a fresh subaddress on entry or explicit request only. Keep
  the displayed subaddress across lock/unlock and configuration recreation; never reissue
  from a `locked` transition. Decoy creation/duress changes need a synchronous submission
  latch, and an unacknowledged decoy seed belongs in a screen ViewModel so lock/recreation
  does not discard the only display.
- Backup extraction must bound provider input and decrypted output before archive limits,
  and pending plaintext extraction cleanup must be retried on preview discard.

## Procedure

1. **Name the adversary and asset.** Which profile, key, balance, address, or activity
   is exposed, and to whom?
2. **Draw the isolation matrix.** Rows: main, decoy. Columns: wallet file, Keystore
   alias, PIN hash, passphrase hash, restore height, logs, notifications, cache,
   backup. Confirm no cross-cell access.
3. **Trace every read/write.** `WalletSession`, `WalletProfileStore`, `Prefs.kt`,
   `AnonWalletHandler`, `AppViewModel`, `AnonApplication` cleanup.
4. **Check the failure path.** Missing decoy key, wrong PIN, failed close, failed
   Keystore load, failed wipe. Fail closed without revealing profile existence.
5. **Check logs/notifications/clipboard.** Any new log line, notification field, toast,
   or clipboard use must be reviewed for leakage.
6. **Update the threat model and UI limitations.** If a limitation changes, update the
   settings text and this skill.
7. **Test pure logic in JVM.** `WalletProfileStore`, PIN throttling, and preference
   key isolation can be unit-tested. Runtime lock/notification behavior needs CI/device
   testing.

## Static checks

```sh
grep -rn "WalletSession\|WalletProfile\|PREFS_DURESS\|PREFS_DECOY" app/src/main/java/dev/uhden
grep -rn "isDecoy\|DECOY\|duress" app/src/main/java/dev/uhden
grep -rn "notificationTitle\|notificationBody\|incomingBody" app/src/main/java/dev/uhden
grep -rn "FLAG_SECURE\|allowBackup" app/src/main/java app/src/main/AndroidManifest.xml
grep -rn "deleteRecursively\|removeProfile\|wipe(" app/src/main/java/dev/uhden
grep -rn "Timber" app/src/main/java/dev/uhden/ui/home/settings/DecoySettings.kt
```

Look specifically for a main-profile key read while `WalletSession.isDecoy` is true, or
a decoy key read from the main path.

## Completion criteria

- [ ] No cross-profile file, key, hash, log, notification, or cache access.
- [ ] Profile is not persisted.
- [ ] PIN timing does not reveal decoy configuration.
- [ ] Main and duress PIN/passphrase collisions are rejected.
- [ ] Wipe removes only the active profile and shared non-credential state.
- [ ] Stealth notifications and logs contain no sensitive values.
- [ ] `FLAG_SECURE` and the lock overlay are intact.
- [ ] Controls are documented as local-exposure/coercion mitigations, not network
      anonymity or plausible deniability.
- [ ] Threat-model limitations are documented.
- [ ] Runtime behavior marked unverified until CI/device testing.


Diagnostic persistence now accepts warning/error events through `DiagnosticPolicy` exact
constants, with fixed fallback/tag and minute timestamps in every build. Do not reintroduce
an independent DebugTree, raw throwable forwarding to Android crash logging, hardware
fingerprints in exports or routine lifecycle logs. Startup removes old diagnostic store/
exports before consumers; clear invalidates queued writes and mutation rechecks stealth.
Fixed native errors remain outside Kotlin stealth suppression. Notification visibility is
SECRET in both builders. MAIN/DECOY have independent LWS settings/consent, transport
settings and active RPC endpoint keys; profile removal must clear only that profile's
keys. Shared node catalog, cache, logs, Tor directories and external providers can still
correlate profiles.


Auxiliary close failures retain ownership and recovery files; retry closure before deleting
backing files/credentials or publishing decoy success. Profile deletion runs inside the
registry's closed-path guard. This does not serialize the earlier Keystore provisioning
phase globally or establish forensic/coercion resistance. Restore cleanup preserves the
transport cache; explicit wipe retains full cache cleanup. Hidden amounts also covers the
Pay to Many total. Java/native strings are not erased by hiding fields or redacting logs.

A clipboard clear or expiry attempt that cannot read the primary clip description or
`hasPrimaryClip()` must retain the persisted ownership marker and retry when foregrounded;
access denial is not evidence that the clipboard is empty. Wipe must not keep a
`MainActivity` reference, must reject concurrent invocations across rotation, and must
reset session/profile state after confirmed profile removal. Do not return success when
residual wipe cleanup fails; surface the failure while keeping the session fail-closed.

## Maintenance & Continuous Learning

When this subsystem changes, reconcile this procedure with the implementation and
record reusable constraints, root causes and remaining verification limits. Check the
closest AGENTS.md and the skills index for stale guidance. Run the read-only
`python3 scripts/validate-agent-knowledge.py --scope worktree` before review; inspect
AK004 warnings for relevance and run regression tests only in authorized CI.

Publish the lock overlay and discard clipboard/route/cache drafts before waiting
on network or transport locks, and for an open wallet even before native
initialization. Serialize backup export with the wallet network lock and reject
a blank recovery seed before writing an archive. If native background sync cannot
start, keep the faulted session locked and offline; for an ANON LWS session,
close the native wallet and require a fresh PIN-authenticated open instead of
reporting it as normally locked. If that close fails, mark the session faulted,
locked, and offline. Require fresh authenticated wallet opening to clear the
fault. Proxy and node setup must check the fault after asynchronous acquisition
and before enabling network activity.

Run authenticated profile deletion in the successful managed-close callback,
under the slot monitor and the auxiliary path guard. Resolve the manager before
entering the monitor. An idle check after close permits a second session to open
and close before the old request deletes its replacement. Keep suspending
shared-store cleanup and wallet2 shutdown outside the slot monitor.

The full-screen background-sync lock must consume system Back and pointer input
and remove the underlying navigation subtree from accessibility semantics. Dialog
windows can sit above the activity overlay: close and clear every dialog/sheet and
draft when locked in wallet, address, settings, transaction and onboarding screens.
Do not render hidden lock shortcuts into semantics. Wipe relies on profile removal to clear that profile's LWS, transport and active-node
keys, resets the live transport controller, confirms embedded Tor stopped before removing
its directories, and cancels foreground and activity notification IDs. Corrupt stealth and throttle preference types keep
redaction and throttling enabled rather than falling back to zero attempts.

Decoy provisioning, explicit recovery removal and duress credential changes share
one process-wide provisioning mutex with MAIN setup and authenticated wipe. A recovery close must never
run against the auxiliary wallet of a still-active setup. Check for orphaned
files, snapshots and credentials under that guard before writing a new secret.
Verify the synchronous preference commit before publishing creation or PIN
change success.

Do not overwrite a path previously shared by FileProvider. Use a fresh cache
file per explicit diagnostic share. Check the log generation, wallet and
stealth decision before granting access. On clear, invalidate pending exports,
delete session files and keep diagnostics inaccessible after cleanup failure.
Check DiagnosticIsolationTest and device URI access before and after a switch.
Exclude hardware and Android API identifiers from the exported text.

Clipboard failure must never interrupt a lock or wipe. Use application context
for expiry, one fresh marker per copy and no clipboard payload in the timer.
Never infer ownership from identical text. Recheck replacement, denied access
and successful copy feedback on API 29 and 33+. Preserve explicit clearing
at security boundaries even when the process lost its expiry job.
