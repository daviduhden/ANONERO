# Protect the wallet on your device

These steps use the English screens in version 2.5.2. Hiding an amount
from someone nearby has no effect on what a node or
[light wallet server](light-wallet-server.md) can learn. The
[threat model](../security/threat-model.md) explains the limits.

## Lock the wallet and limit previews

1. Set a device screen lock and a separate wallet PIN. To change the
   active wallet's PIN, open **Settings → Change PIN**. Enter the
   current PIN, then choose and confirm a new PIN of 5 to 12 digits.
   Wait for **PIN changed successfully**. Keep the
   [credentials for earlier backups](backups.md#identify-the-credentials).
2. In **Settings**, enable **Stealth mode** to hide amounts, redact
   notification text and suppress new persistent app logs. Stealth is
   off by default. **Auto-lock in stealth mode** starts enabled and
   applies when stealth is on.
3. Before handing over the phone, close sensitive screens and return
   to the Android home screen. Reopen the wallet privately to check
   that it asks for a PIN. Leave it locked. If you can still see wallet
   data, keep the phone with you and lock the device.
4. After unlocking, check the wallet and account. A lock can discard a
   draft. Recheck all payment details and the status of any
   [interrupted payment](troubleshooting.md#submission-was-interrupted).

The length of a hidden amount in 2.4.0 can still reveal how many
digits it has. [Payment details](payments.md#read-history-and-add-a-note)
can expose other information even while amounts are hidden.

**During setup and recovery**, keep the device in your control.
Before a wallet opens, its automatic lock cannot cover seed words,
view keys or the backup password form. Lock the device itself if you
need to step away.

An open wallet requests a lock when Android signals that you are leaving.
With both switches enabled it also requests a lock when the activity
stops. A permission prompt or a file picker can leave it unlocked.
Resizing the window or using another app alongside the wallet can
leave sensitive screens visible.

In the development build, finish choosing a document within 30 seconds.
If the picker expires or Android signals screen-off, unlock again and
restart the selection. Opening a browser, share target or settings
screen follows the usual app-switch lock policy.

### What keeps running

- **ANON with a full node** can continue scanning when the connection
  is ready and the wallet enters background sync without spend access.
- **ANON offline or using a light wallet server** normally closes the
  wallet on lock. The same applies if its route is unavailable. Unlock
  requires opening the wallet again with a PIN.
- **NERO** locks its interface. Its view-only wallet can stay open and
  continue to receive data.

If a lock or unlock fails, keep the device secured. A PIN prompt alone
cannot tell you whether the wallet finished closing or still holds
sensitive data in memory.

### Notifications, screenshots and clipboard

The app requests screen capture protection even with stealth off. A
privileged recorder, accessibility service, compromised device or
external camera may still observe sensitive content. Notification
timing, the app icon and earlier previews can reveal activity. Check
the notification after enabling stealth. Android can delay or reject
an update. [Retries during synchronization](../../CHANGELOG.md#251)
are included since version 2.5.1.

Wallet copy buttons mark clipboard entries sensitive. After 60 seconds
the app tries to remove its own copy. **Locking or wiping can clear the
current clipboard even if another app has replaced the text.** Android
may deny access, and clipboard history or other apps may retain copies.
Keep seeds and private keys off the clipboard.

## Set up a decoy in ANON

A decoy is a separate wallet with its own funds and credentials. Its
duress PIN opens that wallet without alerting anyone or erasing the main
wallet. Someone who can inspect the device's files may discover both
profiles. A decoy cannot provide plausible deniability or guarantee
safety under coercion. NERO has no decoy setup.

1. From ANON's main wallet open **Settings → Decoy wallet & duress PIN**.
   Verify the current PIN and choose **Set up decoy wallet**.
2. Enter and confirm a different seed passphrase of at least eight
   characters. Choose **Continue** and confirm a duress PIN of 5 to
   12 digits that differs from your main PIN.
3. Record the decoy seed and passphrase offline and separately before
   continuing. Main-wallet backups exclude the decoy. If setup is
   interrupted, preserve the files and check whether you can open the
   decoy and [verify its recovery information](wallet-setup.md#check-recovery-information).
4. When opening ANON from a fresh start, enter the duress PIN for
   the decoy or the regular PIN for the main wallet. To end an open
   session, use Android Back on the transaction screen and choose
   **Exit**. Reopen ANON and check the intended wallet privately.

A PIN check inside an open wallet verifies that wallet. When a lock
closes the wallet, the next PIN prompt can open a wallet again.
Check the full primary address against your private record before
receiving or sending funds. A different account in one wallet still
shares that wallet's recovery words.

Configure the decoy's route and active node separately. A fresh decoy
profile defaults to embedded Tor with LWS off. If the device held an
earlier decoy, [check for old server approvals](light-wallet-server.md#if-this-installation-held-another-wallet)
before connecting. The saved node list, logs, cache, Tor state and
external providers can link both profiles. Separate files cannot
establish separate circuits.

To change the duress PIN, return to **Decoy wallet & duress PIN** from
the main wallet and choose **Change duress PIN**. Verify the decoy's
recovery material before choosing **Remove decoy wallet**. Removal
deletes the decoy wallet file, its local key and duress PIN.

## Wipe only after confirming recovery

**Secure Wipe can permanently remove access to funds.** Verify the
active wallet and its recovery material on a separate trusted device
first. For NERO, confirm that you still have access to the signing
wallet. Avoid using wipe to troubleshoot an unlock or recovery error.

The wipe confirmation requires an explicit acknowledgment; a keyboard
Done action cannot substitute for it.
Only enter a passphrase when you are ready to remove that wallet.

1. Open **Settings → Secure Wipe**. Read the warning. Choose **Cancel**
   if you have any doubt.
2. In ANON, enter the active wallet's seed passphrase. NERO asks for
   confirmation without a seed passphrase. Choose **Wipe** only once.
3. Wait for completion. An error can occur after some files have already
   been removed. Preserve anything left and check your recovery options
   before uninstalling or clearing Android app data.

Wipe targets the active profile's wallet, keys and connection settings.
It can also clear shared logs, cache and Tor state and reset PIN delays.
The app clears the saved node list when no wallet remains. A surviving
profile may need to reconnect. Wipe cannot erase external backups,
clipboard history, remote records or all traces on flash storage.

## Appearance and language

In **Settings → Theme**, choose **System**, **Light**, **Dark** or **OLED**.
**Settings → Language** offers the system language, English, Spanish
(Spain), Russian and Simplified Chinese.
