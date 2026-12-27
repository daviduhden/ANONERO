# Getting started with ANON and NERO

**ANON** holds the keys that can spend Monero (XMR). Use it to create
or recover a wallet and send payments. **NERO** watches an existing
wallet with a private view key. It can prepare a payment, but someone
with the spending keys must sign it.

## Choose a setup

| What you want to do | What you need |
| --- | --- |
| Receive and spend on one device | ANON with a connection to a Monero node |
| Check incoming payments without carrying spending keys | NERO and the signing wallet's view credentials |
| Keep spending keys off the network | Disconnected ANON, online NERO and a separate way to broadcast a signed payment |

For the third setup, read [offline signing](offline-signing.md)
before transferring keys. Neither app can broadcast an imported signed
file. A device with NERO can still reveal incoming payments.

## Choose the right download

1. Check that the device runs Android 10 or later on ARM. From the
   [project releases](https://github.com/daviduhden/ANONERO/releases),
   choose ANON or NERO. An APK is an Android installation file.
   Use `arm64-v8a` for 64-bit ARM, `armeabi-v7a` for 32-bit ARM or the
   universal APK if you are unsure which ARM version you need. Universal
   covers both ARM versions. It does not add support for Intel devices.
   For example, names such as `ANON-2.4.0.apk` and `NERO-2.4.0.apk`
   identify universal copies. Use the version in the published release.
2. Download `SHA256SUMS` from the same release. [Check the checksum,
   package and signing certificate](../android-release-signing.md#check-the-signer-before-installing).
   The checksum detects a changed download. The certificate identifies
   the signing key. Stop if either check fails or you cannot establish
   who signed the file.
3. Open the verified APK in Android's installer. If prompted, allow
   installs from that source only for as long as needed. Check the app
   name when you open it. A fresh installation shows **Restore Wallet**.
   Only ANON also offers **Create Wallet**.

## Update an existing installation

Before updating, confirm you have the [recovery material](wallet-setup.md)
for each wallet, including any decoy. Keep your original files.
Install the verified update over the same app. If Android refuses,
[check the package and signer](troubleshooting.md#unlock-restore-or-upgrade-failed)
before doing anything that might erase data.

ANON (`dev.uhden.anon`) and NERO (`dev.uhden.nero`) keep separate data.
Older packages beginning with `io.anonero.` also have separate storage.
If you see a welcome screen instead of your usual PIN prompt, check
which app you opened. Keep the old installation until you can open the
intended wallet and verify its primary address and history.

## Protect your wallet before receiving funds

- [Create a wallet in ANON](wallet-setup.md#create-a-wallet-in-anon).
  Record the recovery words and seed passphrase offline. Keep them
  separate. The wallet PIN only unlocks this installation.
- [Restore from words](wallet-setup.md#restore-anon-from-words)
  or [restore an encrypted backup](backups.md#restore-from-a-file).
  Compare the recovered address with a record you already trust.
- [Set up NERO](wallet-setup.md#set-up-a-view-only-wallet-in-nero).
  Keep the private spend key and seed on the signing device.

## Connect and sync

A node supplies the blockchain data your wallet uses to find payments.
A route determines how the app reaches it. The default route, embedded
Tor, needs a compatible onion node. To use another provider, choose
**Proxy** on the welcome screen or **Settings → Network & Nodes**
after setup. [Check the route and node](networking.md) first.
Keep an offline signer disconnected.

Let the online wallet catch up. Check the active account before
[receiving or sending](payments.md). In NERO, update
[key images](offline-signing.md#update-outputs-and-key-images)
to account for spent funds.

## Changing light wallet servers

An optional light wallet server receives your address and private view
key. It can track incoming payments even after you stop using it. Read
[what you disclose](light-wallet-server.md) before enabling this
mode or changing servers. Applying the change requires a restart.

## Next steps

Review [device privacy and locking](privacy.md), compare
[wallet features](features.md) or [troubleshoot a problem](troubleshooting.md).
Never send credentials, wallet files or payment details with a help request.
