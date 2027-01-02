---
name: wallet-privacy
description: "Use when changing or reviewing ANONERO locking, credential checks, main and decoy isolation, duress PINs, stealth, notification privacy, diagnostics, clipboard behavior or secure wipe."
---

# Wallet privacy and coercion controls

## Scope and prerequisites

Read the [root rules](../../../AGENTS.md), [Android rules](../../../app/AGENTS.md),
[wallet safeguards](../../wallet-safety.md) and
[threat model](../../../docs/security/threat-model.md). Record the asset,
observer, data flow, profile boundaries, failure cases, compatibility,
mitigations, regression evidence and rollback before changing a control.
For network exposure also use [transport](../tor-networking/SKILL.md)
and [LWS](../monero-lws/SKILL.md). Review key storage with the
[cryptographic security procedure](../cryptographic-security/SKILL.md).

Trace a shoulder surfer, someone with the phone, an observer of
notifications or files, and someone coercing the user. A PIN or mask
cannot defeat privileged capture, an external camera, compromised
Android, an untrusted keyboard or accessibility service, memory access
or a compromised Keystore. Local controls cannot guarantee network
anonymity, transaction unlinkability, plausible deniability or erasure.

## Trace each profile

Start under `app/src/main/java/dev/uhden/`. Compare MAIN and DECOY in
`util/WalletProfiles.kt`, `util/WalletPinSession.kt`, `util/Prefs.kt`
and `util/PrivacySettings.kt`. For each store, identify who creates,
reads, changes, restores and removes it. Include partial setup.

| Boundary | Check |
| --- | --- |
| Profile files | MAIN uses `anon`, DECOY uses `anon-alt`. Keep separate Keystore secrets, PIN and passphrase hashes and restore heights. |
| Connections | Isolate active RPC fields and credentials, LWS consent and transport settings. MAIN retains legacy keys. DECOY starts with embedded Tor, no selected node and LWS disabled. |
| Shared storage | The node catalog, logs, cache, Tor directories and PIN delays are shared within the app. External providers can also link profiles. |
| Recovery | ANON exports encrypted backups only from MAIN. The decoy needs its own seed and passphrase. NERO imports view credentials and cannot recover spending access. |

Check the manifest and backup rules. Reject implicit cross-profile reads,
copies, deletion, stale consent and activation by the archive. Check
later automatic selection separately. After proving a target empty,
clear prior consent with
`resetEndpointConsent` before provisioning. Only explicit MAIN onboarding
may retain a selected node. Clearing its host for an offline signer
removes all active node fields. Failed commits must restore key presence
and values or leave the session blocked. Inspect rollback failures too.

## Verify the PIN and the wallet

1. Trace `ui/viewmodels/AppViewModel.kt` and `ui/home/LockScreen.kt`.
   Keep `WalletSession.profile` in memory. Start each process at MAIN.
   A fresh open can resolve either PIN. An in-session check must bind
   to the exact wallet, profile, backing path and stored credential.
   Recheck them and the unlocked state after suspension, before exposing
   a seed or changing data. Never serialize a PIN, hash or proof.
2. Check `util/PinThrottle.kt`. Record the attempt on disk before
   checking the PIN. The fifth counted attempt starts a 30-second delay.
   Subsequent delays rise to five minutes. Check reboot, corrupt state,
   write failures and reset after success. A failed reset must not
   invalidate a successful open.
3. Review both gates in `WalletProfileStore.resolvePin` and
   `util/PinHash.kt`. Preserve dummy work for an absent decoy. Check
   legacy, missing and malformed hashes separately. Do not promise
   indistinguishable timing or reveal which check failed.
4. Refuse profile replacement on failed close. Clear session diagnostics,
   clipboard and stale notifications at the unlock boundary. Keep
   profile identity out of lock prompts, recents and notifications.

## Review lock, display and notification behavior

- Trace `ui/MainActivity.kt` from `onUserLeaveHint` and `onStop`.
  Preserve unconditional `FLAG_SECURE`. Stealth defaults off and its
  auto-lock defaults on. Both must be enabled for the extra stop check.
  A wrong-typed entry reads as enabled independently of the other.
  Test failed attempts to disable protection. Preserve guards for
  rotation and shutdown. Only an Open or Create Document request gets
  the 30-second picker allowance. Preserve its elapsed time during
  recreation and cancel late results, including after screen-off or
  sleep. Keep the five-second permission guard separate. A deferred
  leave must still lock on expiry. Never exempt a share or browser.
  Publish the lock before delivering a canceled result and leave
  storage and native transitions on the process-owned wallet scope.
- Trace `services/WalletState.kt` and `services/AnonWalletHandler.kt`.
  Publish the overlay and clear clipboard, spend cache and route drafts
  before waiting for network or transport locks, including during
  initialization and when no wallet is open yet. Latch a pending lock
  request across wallet opening. Clear onboarding focus, IME, dialogs,
  local fields and ViewModel state on lock, return to the welcome step,
  and dismiss only an unconfigured no-wallet overlay. While provisioning
  is running, retain only the CREATE passphrase required to display the
  new seed. Use the disposal hook so JVM checks need no native wallet
  manager. Dispose of pending native work under the locks.
- For ANON with a ready full node, check that native background sync
  removes spend access. For LWS, offline or unapplied routes, require
  close and a fresh PIN-authenticated open. NERO can retain its view-only
  wallet behind an interface lock. Keep a failed pause, close or sync
  transition locked and offline. Require `freshWalletUnlockRequired`
  and reject normal resume, proxy or node activation after a fault.
  A lock overlay alone proves nothing about native key retention.
- Keep unlock on a process-owned scope through the main-thread handoff.
  Preserve the overlay until wallet startup, route application and
  cleanup succeed; a failed startup stays locked or offline. Request
  notification service startup through an activity-independent,
  rotation-safe trigger. Consume Back and pointer input. Remove covered
  content and hidden shortcuts from accessibility. Dismiss dialogs and
  sheets above the activity, clear retained review requests and drafts,
  and recheck delayed camera, picker and consent events.
- Check every locale and both apps in `services/AnonNeroService.kt`.
  Use one stealth snapshot with `StealthMode.notificationTitle`,
  `notificationBody` and `incomingBody` per builder. Require secret
  visibility for foreground and incoming notices. In stealth omit
  names, amounts, heights, counts, addresses and progress details.
  Inspect initial content, restarts, toggles, cancellation and stale
  retries. Include Pay to Many totals in masking checks. Android can
  retain a preview or expose timing even after an update.

## Check diagnostics and clipboard

Trace `AnonApplication.kt`, `AnonLogTree` and `store/DiagnosticPolicy.kt`.
Persist only reviewed warning and error constants, fixed fallback and
tag, and minute timestamps. Exclude raw exceptions, debug trees, device
or API identifiers, wallet values and routine activity. Recheck stealth
before writing. Native errors require separate review. Remove earlier
stores and exports before startup consumers. Invalidate queued writes
and exports on clear. Deny access after failed cleanup.

Use a fresh FileProvider path per explicit share. Check log generation,
active wallet, lock and stealth before granting access. Never overwrite
an already shared path. Remove session files on clear. Revoking a grant
cannot recall another app's copy.

Check both `SecureClipboard` paths in `util/PrivacySettings.kt`.

- Copy uses a fresh random marker and sensitive flag. Keep the payload
  out of the timer. Verify copy feedback. Expiry after 60 seconds and
  foreground recovery check ownership by marker, never by text. Retain
  the marker when permission, description or clip presence is unclear.
  Use application context. Inspect replacement during a pending clear.
- Explicit security clears at lock or wipe can remove an unrelated
  replacement clip and must work without the original timer. Android
  can refuse access. Clipboard failure must never interrupt a lock or
  wipe. Document the limits of history and external copies.

## Review decoy setup and irreversible actions

1. Inspect `ui/home/settings/DecoySettings.kt`. Require authenticated
   ANON MAIN for setup, duress changes and explicit removal. Reject
   matching PINs and matching passphrases, including after a PIN change.
   Serialize with MAIN setup and wipe. Check orphaned files, snapshots,
   credentials and retained auxiliary handles before generating a key.
   Reject duplicate submissions synchronously. A failed close retains
   ownership and recovery files. Require durable credentials and
   successful closure before reporting creation.
2. Keep unacknowledged seed state in memory across recreation. After
   lock, require fresh authorization before showing it again. Reject
   missing or incomplete words. Protect recovery before removal. A
   duress PIN opens a separate wallet and never triggers deletion.
3. Trace `ui/home/settings/SecureWipe.kt` into `AnonWalletHandler.wipe`.
   Verify the active ANON seed passphrase. NERO has no passphrase field.
   Verify its expected empty-passphrase credential and reject a missing
   verifier. Require deliberate confirmation and reject repeated taps,
   keyboard shortcuts and replay after rotation. In 2.4.0, keyboard
   Done can trigger ANON wipe. Keep the published warning until the
   installed release changes.
4. Resolve the manager before taking its slot monitor. Recheck the
   unlocked owner under serialization, revoke network access and call
   `removeProfile` for the authenticated path in the successful managed
   close callback under the slot monitor and auxiliary closed-path guard.
   A later idle check can race replacement. Keep native shutdown and
   suspending cleanup outside the monitor. Never delete on failed close.
5. On successful close reset session state. Stop shared cleanup if a
   replacement has reserved the slot. Use application context to stop
   the service and cancel both notices. Check clipboard, PIN delays,
   transport reset and confirmed Tor stop before removing both Tor
   directories. Clear logs, cache, temporary backups, extracted restores
   and offline exports. Clear the node catalog only without a remaining
   wallet. Never clear all preferences. Report partial failure honestly
   and keep the affected session closed.

## Static checks and completion criteria

```sh
root=app/src/main/java/dev/uhden
rg -n 'WalletSession|WalletProfile|PREFS_DURESS|PREFS_DECOY' "$root"
rg -n 'notificationTitle|notificationBody|incomingBody|Timber' "$root"
rg -n 'FLAG_SECURE|allowBackup|FileProvider' app/src/main
rg -n 'SecureClipboard|removeProfile|deleteRecursively|wipe\(' "$root"
```

Check lock-time revocation, preference isolation, exposure after failed
cleanup and rollback for each changed path. Review `ProfileKeyIsolationTest`,
`PinThrottlePersistenceTest`, `PrivacySettingsTest`,
`DiagnosticIsolationTest` and `WipeConfirmationDialogTest`. Add regression
coverage when authorized. Preserve these related boundaries.

- Receive issues a fresh subaddress on entry or request. Keep it across
  lock and rotation. NERO must resolve unknown spends before checking
  funds. Key image imports require an approved full node. Block LWS
  before opening a scanner.
- Serialize export with the wallet network lock. Reject a blank seed.
  Bound provider and decrypted input before extraction. Retry cleanup
  after discard and preserve the transport cache during normal restore.

Follow the [validation plan](../../../docs/development/validation.md).
Only with authorization, verify prompts, lock, profile changes, failed
close, notification refresh, URI access and clipboard replacement on
disposable devices including API 29 and 33+. Use synthetic data. Report
untested behavior explicitly. Withhold affected distribution on failure
and preserve recoverable files and credentials.

## Maintenance & Continuous Learning

Compare the published [device privacy guide](../../../docs/user/privacy.md)
and [setup steps](../../../docs/user/wallet-setup.md) with the tagged UI.
Record what a changed boundary can revoke and what another app or
provider may retain. Update the threat model, applicable warnings and
[documentation](../documentation/SKILL.md) without presenting pending
development work as a released safeguard.
