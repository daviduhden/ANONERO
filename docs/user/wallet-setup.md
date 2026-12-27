# Set up ANON or NERO

Start with a [verified installation](getting-started.md). Choose a
private space away from cameras and screen sharing. A keyboard that
records what you type can capture recovery information.

## Know which secret you need

| Item | Purpose |
| --- | --- |
| Seed | The ordered recovery words for a spending wallet |
| Seed passphrase | Used with the words to recover the intended wallet and to view sensitive information in ANON |
| Wallet PIN | Unlocks the current installation |
| Backup password | Opens a [version 4 backup](backups.md) |

Keep the seed and its passphrase offline and separate. Anyone who
obtains both may be able to spend your funds. Android Keystore protects
a separate secret for the wallet file on this device. A PIN alone
cannot recreate the wallet on another device.

## Create a wallet in ANON

1. Choose **Create Wallet**. For an online wallet, enter the
   [node address](networking.md#start-with-embedded-tor) and choose
   **Next**. For an [offline signer](offline-signing.md), keep the
   device disconnected and leave the node blank.
2. Enter and confirm a unique seed passphrase. ANON requires at least
   four characters. Choose a long one and record it exactly.
3. Choose and confirm a wallet PIN of at least five digits.
4. Write the 16 Polyseed words in order. Check each word before
   continuing. If the words fail to display, retry on that screen.
   Wait for a complete recovery record before receiving money.
5. Record the primary address privately. It gives you something to
   compare after a restore. In the main profile, you can also
   [save an encrypted backup](backups.md).

## Check recovery information

In ANON, open **Settings → Seed**. The dialog titled **Enter Seed
Phrase** asks for the **seed passphrase** in the passphrase field.
Do not paste your recovery words there. Choose **View**.

This screen can expose the private spend key, private view key, seed,
primary address and restore height. Never send a screenshot or show
the entire screen to someone who needs a payment address. Close it once
you finish. Tap the word list to switch between **Legacy Seed** and
**Polyseed** where available. A legacy wallet can show the same 25
words under both labels. Count the words and keep each complete list
separate.

## Restore ANON from words

**Keep the only working installation intact.** Use a fresh installation
with no wallet data. Setup refuses to overwrite a wallet or partial
recovery. If you have a file instead, use [backup restore](backups.md).

1. Choose **Restore Wallet → Restore from Seed**. Enter the words in
   order, either 16 for Polyseed or 25 for a legacy seed.
2. The **restore height** tells the wallet where to start searching the
   blockchain. Enter a whole block number at or before the first
   payment. For example, if the earliest payment was at block 3,000,000,
   entering `2999000` includes it. Starting at `3001000` can miss it.
   Legacy recovery requires a height. Polyseed includes creation time,
   so you can leave the height blank.
3. Choose the node, or leave it blank for an offline signer. Enter and
   confirm the **original seed passphrase**. ANON's setup screen
   requires at least four characters for both formats. If the original
   wallet used an empty or shorter passphrase, stop and use a recovery
   method that supports it. Adding characters can recover a different
   wallet even when all the words are correct.
4. Set the PIN for this installation. Compare the full primary address
   with your private record. If it differs, stop. Check the words,
   their order, the passphrase and the network before using the wallet.
5. For an online wallet, wait for the scan to finish and check known
   payments. You may need to recreate [accounts and subaddresses](payments.md)
   or restore a backup for local information such as notes.

## Set up a view-only wallet in NERO

1. On the trusted ANON device, [open the Seed screen](#check-recovery-information)
   and choose **Export [ИΞR0] keys**. Shield the QR code. It gives its
   holder access to private information about incoming payments.
2. In NERO choose **Restore Wallet**. On the view-key screen, use
   **Scan** to read the QR directly, or enter the primary address,
   private view key and restore height. Never enter seed words, a seed
   passphrase or a private spend key in NERO.
3. Choose **Next**, configure a [compatible node](networking.md) and
   set a PIN. NERO requires a node during setup. Compare the address
   with the signing wallet and wait for synchronization.
4. Check [key images and offline signing](offline-signing.md) before
   relying on the spendable balance. A view key alone may miss spends.

Keep the signing wallet's recovery material. View credentials cannot
recover spending access. To replace a lost NERO installation, repeat
the view-key setup on a trusted device.
