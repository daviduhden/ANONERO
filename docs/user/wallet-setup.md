# Set up ANON or NERO

Start with a [verified installation](../getting-started.md). Use a private space.
Anyone who sees the seed and its passphrase may be able to spend your funds.
Keep cameras, screen sharing, cloud notes and keyboard history in mind.

## Create a wallet in ANON

1. Choose **Create Wallet**. For a networked wallet, enter the host and port
   of a [compatible full node](networking.md). The default route uses embedded
   Tor and needs an onion node. For an [offline signer](offline-signing.md),
   leave the host blank and keep the device disconnected.
2. Enter and confirm a unique seed passphrase of at least four characters.
   Choose a long one and store it offline, separate from the seed.
   The same words with a different passphrase can produce a different wallet.
3. Choose and confirm an app PIN of at least five digits. This unlocks
   the app on this device.
   Android Keystore protects a separate wallet secret. The PIN alone cannot
   recreate the wallet on another device.
4. Write the 16 Polyseed words in order. Check each word before continuing.
   If the app cannot display the words, retry on that screen. Wait until
   you have a complete recovery record before receiving money.
5. Record the primary address privately so you can check a later recovery.
   In the main profile, you can also [save an encrypted backup](backups.md).

**Settings → Seed** provides access to sensitive recovery information in
ANON. Close the screen as soon as you finish. Never share the words in a
support request.

## Restore ANON from words

1. Keep the original installation and any backups intact. Use a fresh
   installation with no existing wallet data. Setup refuses to overwrite a
   wallet or partial recovery.
2. Select **Restore Wallet → Restore from Seed**. Enter the words in order.
   The app accepts 16-word Polyseed and 25-word legacy seeds.
3. Enter a restore height for a legacy seed. It is optional for Polyseed.
   This is the block where scanning should begin. Choose a height at or
   before the first payment. Starting too late can hide earlier payments.
4. Choose the node, supply the original seed passphrase and set the PIN for
   this installation. A new PIN cannot fix an incorrect seed passphrase.
5. Compare the primary address with your private record. For an online
   wallet, wait for the scan to finish and check known payments. If the
   address differs, stop. Check the words, their order and the passphrase
   before using the wallet.

A seed restores the wallet keys. You may need to recreate accounts and
subaddresses or restore a [backup](backups.md) to recover local information
such as notes. Keep the backup until you have checked what was restored.

## Set up a view-only wallet in NERO

1. In ANON, open **Settings → Seed** and choose the option to export NERO
   keys. Protect the QR code like a private record of incoming payments.
2. In NERO, choose **Restore Wallet**. Scan the view-key QR code directly,
   or enter the primary address, private view key and restore height.
   Never enter seed words, a seed passphrase or a private spend key in NERO.
3. Configure a compatible full node and set a PIN. Compare the address
   with the signing wallet and wait for synchronization.
4. Check [key images and offline signing](offline-signing.md) before relying
   on the spendable balance. A view key alone may miss spends.

Keep the signing wallet's recovery material. View-only credentials cannot
recover spending access. To replace a lost NERO installation, repeat the
view-key setup on a trusted device.
