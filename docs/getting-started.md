# Getting started with ANON and NERO

**ANON** can create and restore wallets, sign payments and send them.
**NERO** lets you monitor a wallet and prepare unsigned payments on a
device without the spend key. If you plan to use two devices, read the
[offline signing guide](user/offline-signing.md) first. Neither app
broadcasts a signed file returned by an offline signer.

## Choose the right download

1. Check that the device runs Android 10 or later on ARM. From the
   [project releases](https://github.com/daviduhden/ANONERO/releases),
   choose the app and architecture. Use `arm64-v8a` for 64-bit ARM,
   `armeabi-v7a` for 32-bit ARM or the universal APK if you are unsure
   which ARM version you need. Names such as `ANON-2.4.0.apk` and
   `NERO-2.4.0.apk` identify universal copies.
2. Download `SHA256SUMS` from the same release. [Verify the checksum,
   package and signing certificate](android-release-signing.md) before
   installing. A matching checksum alone cannot identify the publisher.
3. Open the verified APK in Android's installer. If prompted, allow installs
   from that source only for as long as needed.

**Upgrading?** Check the app identity and recovery material first. ANON
and NERO have separate storage. Older packages beginning with `io.anonero.`
also have separate storage. Keep the old installation until you can open
the intended wallet and verify its primary address and history.

## Protect your wallet before receiving funds

- **New ANON wallet.** Choose **Create Wallet**. Keep the seed words in
  order and store the seed passphrase separately, both offline. Your
  PIN cannot recover the wallet. [Follow the setup steps](user/wallet-setup.md).
- **Existing ANON wallet.** Choose **Restore Wallet** and either
  [restore from seed](user/wallet-setup.md#restore-anon-from-words) or
  [restore from an encrypted backup](user/backups.md). Preserve your
  original files and check the recovered address.
- **View-only NERO.** Choose **Restore Wallet** and [import view
  credentials](user/wallet-setup.md#set-up-a-view-only-wallet-in-nero).
  Keep the private spend key and seed on the signing side.

In ANON's main profile, **Settings → Export Backup** creates an encrypted
copy. Keep the [backup password and wallet credentials](user/backups.md)
separate. Check that you can recover access before relying on the wallet.

## Connect and sync

The default is embedded Tor. Use a compatible onion node. If you need a
different provider, use **Proxy** on the welcome screen or **Settings →
Network & Nodes** after setup. [Choose a route and node](user/networking.md)
before entering connection details. Keep an offline signer disconnected.

For an online wallet, let synchronization finish. Check the active account
before [receiving or sending](user/payments.md). In NERO, update
[key images](user/offline-signing.md) to account for spent funds.

## Changing light wallet servers

An optional light wallet server receives your address and private view key.
It can track incoming payments even after you stop using it. Read the
[LWS requirements and consent steps](user/light-wallet-server.md) before
switching. Changing the setting requires a restart.

## Next steps

Review [device privacy and locking](user/privacy.md), compare
[wallet features](features.md) or [troubleshoot a problem](user/troubleshooting.md).
Never send credentials, wallet files or payment details with a help request.
