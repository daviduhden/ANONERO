# Set up ANON or NERO

Start with a [verified installation](getting-started.md). These steps
use the English screens in version 2.5.1. Choose a private space away
from cameras and screen sharing. A keyboard that records what you type
can capture recovery information.

## Know which secret you need

| Item | Purpose |
| --- | --- |
| Seed | The ordered recovery words for a spending wallet |
| Seed passphrase | Used with the words to recover the intended wallet and to view sensitive information in ANON |
| Wallet PIN | Unlocks the local wallet. Some backup copies also require the original PIN. |
| Backup password | Opens a [version 4 backup](backups.md#identify-the-credentials) |
| Private view key | Lets NERO find incoming payments for the wallet |

Keep the seed and its passphrase offline and separate. Anyone who
obtains both may be able to spend your funds. Android Keystore protects
a separate secret for the wallet file on this device. A PIN alone
cannot recreate the wallet on another device.

## Choose how the wallet connects

**Reusing a device?** If the installation previously held another
wallet, [check for old server approvals](light-wallet-server.md#if-this-installation-held-another-wallet)
before connecting. Keep the device offline if an earlier removal was
interrupted.

For an online wallet, choose a [route and compatible node](networking.md)
before setup. The default route uses embedded Tor with an onion node.
The wallet can contact this full node before you open Settings. In
2.5.1 starts full nodes untrusted; key-image import asks for explicit one-time trust. NERO requires a node during setup
even if you plan to [use LWS](light-wallet-server.md). Choose an
operator you trust and check the complete RPC address and port.

When changing a saved address,
clear the old username and password before choosing **Next**. Enter only
the credentials intended for that node. Never use your wallet PIN or
seed passphrase as a node password.

For an [offline signer](offline-signing.md), keep the ANON device
disconnected, leave the node field empty and choose **Next**. Leave
the light wallet server disabled. A blank node field cannot isolate
the rest of the phone from the network.

## Create a wallet in ANON

1. Choose **Create Wallet** and enter your
   [connection choice](#choose-how-the-wallet-connects).
2. Enter and confirm a unique seed passphrase. ANON requires at least
   four characters. Choose a long one and record it exactly.
3. Choose and confirm a wallet PIN of 5 to 12 digits. Use a different
   PIN from the one that unlocks your phone.
4. Write the 16 Polyseed words in order. Check each word before
   continuing. If the words fail to display, retry on that screen.
   Wait for a complete recovery record before receiving money.
5. [Check and record the full primary address](#check-recovery-information)
   privately. Use it to compare wallets after a restore. A fresh
   receiving subaddress will look different. In the main profile you
   can also [save an encrypted backup](backups.md).

## Check recovery information

In ANON, open **Settings → Seed**. **Enter Seed
Phrase** asks for the **seed passphrase**. Keep the recovery words out
of this field. Before choosing **View**, make sure no one can see the
screen. This action can expose both private keys, the recovery words,
the primary address and the restore height.

Tap the word list to switch between **Legacy Seed** and **Polyseed**
where available. A legacy wallet can show the same 25 words under
both labels. Count the words and keep each complete list separate.
Close this screen when finished. To give someone a payment address,
use [Receive](payments.md#receive-on-a-fresh-subaddress).

## Restore ANON from words

**Keep the only working installation intact.** Use a fresh installation
with no wallet data. Setup refuses to overwrite a wallet or partial
recovery. If you have a file instead, use [backup restore](backups.md).

1. Choose **Restore Wallet → Restore from Seed**. Enter the words in
   order, either 16 for Polyseed or 25 for a legacy seed. The words
   can be visible as you type. Avoid the clipboard.
2. The **restore height** tells the wallet where to start searching the
   blockchain. Enter a whole block number at or before the first
   payment. For example, if the earliest payment was at block 3,000,000,
   entering `2999000` includes it. Starting at `3001000` can miss it.
   Legacy recovery requires a height. Polyseed includes creation time,
   so you can leave the height blank.
3. [Choose the connection](#choose-how-the-wallet-connects). Enter and
   confirm the **original seed passphrase**. ANON's setup screen
   requires at least four characters for both formats. If the original
   wallet used an empty or shorter passphrase, stop and use a recovery
   method that supports it. Adding characters can recover a different
   wallet even when all the words are correct.
4. Choose and confirm a PIN of 5 to 12 digits for this installation.
   Compare the full primary address with your private record. If it
   differs, stop. Check the words, their order, the passphrase and the
   network before using the wallet.
5. For an online wallet, wait for the scan to finish and check known
   payments. You may need to recreate [accounts and subaddresses](payments.md)
   or restore a backup for local information such as notes.

If you go back from the passphrase screen, you may need to enter the
words again. If recovery was interrupted, first check whether the wallet
already opens with your PIN. Keep any [partial recovery](troubleshooting.md#unlock-restore-or-upgrade-failed)
intact.

## Set up a view-only wallet in NERO

1. On the trusted ANON device, [open the Seed screen](#check-recovery-information)
   and choose **Export [ИΞR0] keys**. Shield the QR code. It gives its
   holder access to private information about incoming payments.
2. In NERO choose **Restore Wallet**. On the view-key screen, use
   **Scan** to read the QR directly, or enter the primary address,
   private view key and restore height. Never enter seed words, a seed
   passphrase or a private spend key in NERO.
3. **If a scan fails, stop.** Earlier entries can remain in the form.
   Go back to the welcome screen, reopen **Restore Wallet** and scan
   again. Compare the full primary address and restore height with the
   trusted ANON device before you continue.
4. Choose **Next** and configure a [compatible node](networking.md).
   Choose and confirm a PIN of 5 to 12 digits. Wait for synchronization.
5. Check [key images and offline signing](offline-signing.md) before
   relying on the spendable balance. A view key alone may miss spends.

Keep the signing wallet's recovery material. View credentials cannot
recover spending access. To replace a lost NERO installation, repeat
the view-key setup on a trusted device.
