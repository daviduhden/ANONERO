# Getting started with ANON and NERO

## Choose the right download

Use **ANON** if this device needs to sign transactions. Use **NERO** for
view-only access. NERO cannot spend funds, and neither build can relay a signed
transaction file returned by the offline signer; export it for external broadcast.
View-only access still exposes sensitive payment information.

On the [release page](https://github.com/daviduhden/ANONERO/releases), choose
one APK for your app. Use `arm64-v8a` for 64-bit ARM, `armeabi-v7a` for
32-bit ARM, or `universal` if you are unsure which ARM version you need.
`ANON-2.4.0.apk` and `NERO-2.4.0.apk` are universal copies with both ARM
architectures.
Both apps require Android 10 or later.

Download `SHA256SUMS` from the same release and [check the APK](android-release-signing.md).
Open the verified file in Android's installer. If prompted, allow installs
from that source only for as long as needed.

**Upgrading from an older app?** Packages starting with `io.anonero.` have
separate storage. Keep the old installation until you have restored access
and checked the wallet address in the new app.

## Protect your wallet before receiving funds

For a new ANON wallet, write down the seed in order and store it offline.
ANON requires a seed passphrase. Store it separately. Check that you can recover the same
address before relying on the wallet. A phone PIN or an app PIN alone cannot
recover a lost wallet.

For an existing ANON wallet, choose **Restore from Seed** for seed recovery
or **Restore from backup** for an encrypted backup. Keep the original copy
intact until recovery succeeds. With NERO, use view-only credentials and
keep the spend key on the signing device.

### Save an encrypted ANON backup

In ANON's main profile, open **Settings** and choose **Export Backup**.
Use a separate backup password of at least 12 characters. Store the file
and password separately. Backup export is unavailable in NERO.

- For a version 4 backup, keep both the backup password and the original seed
  passphrase. If the wallet copy still uses a legacy PIN, you also need that
  PIN. Older apps may reject this format.
- For a legacy backup, keep the original PIN if the file was encrypted with
  it. Keep any associated passphrase as well.
- Check **Backup Preview** before completing a restore. If recovery fails,
  check the backup format and credentials before trying again. Never send
  the file to someone offering to recover it.

## Connect and sync

Start with the default embedded Tor route and an `.onion` node. Let the
wallet sync before relying on the balance. If it stays offline, check the
node address and port, then check whether the selected route is ready.

| Route | What to check |
| --- | --- |
| External Tor | Start Orbot or InviZible Pro and check its SOCKS port. Use an onion node. |
| I2P | Start i2pd, InviZible Pro, or I2P for Android and use an `.i2p` destination. |
| System VPN | Check that the VPN includes the wallet app before using a clearnet node. |
| Custom SOCKS5 | Check the proxy address, port, and supported destinations with the operator. |

Switching routes can reveal new information to a provider. Review the
[network trust boundaries](security-model.md) before changing settings.
Enable a light wallet server only if you trust it with your address and
private view key.

If you need help, describe the app version, Android version, and failing
step without including wallet data, addresses, or proxy credentials.
Follow the [security policy](../.github/SECURITY.md) for private reports.

## Changing light wallet servers

The operator receives your public address and view key and can track incoming
payments. Check the exact host, port and TLS setting before confirming.
Changing this consent pauses the current connection. Restart after saving.
For a clearnet server use TLS, including when a custom proxy connects to
its own loopback address. Only system VPN loopback can omit clearnet TLS.
If saving fails, verify the stored settings before reconnecting. Disabling
the server cannot withdraw information it has already received.
