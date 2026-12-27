# ANONERO

ANONERO is a Monero wallet for Android. Its primary goal is anonymity,
making it harder to connect your identity with your wallet activity.
You keep control of your keys and decide how to connect to the network.

Built on [Monerujo](https://github.com/m2049r/xmrwallet), this fork
separates spending and monitoring into two apps. It uses embedded Tor
by default and can exchange transaction data between devices by QR code.

## Which app do I need?

| Choose | What you can do |
| --- | --- |
| **ANON** | Create or restore a wallet, receive XMR, pay one or more recipients and sign transactions. Choose this for a single phone that can spend. |
| **NERO** | Monitor incoming payments and prepare unsigned transactions without putting the private spend key on that phone. You need view credentials for an existing wallet. |

Both apps support accounts and subaddresses. NERO needs current spending
information to identify spent funds. For a two-device setup, read the
[offline signing guide](docs/user/offline-signing.md) first. Neither
app broadcasts a signed file returned from an offline signer.

## Install or update

1. Use an ARM device running **Android 10 or later**. Download the
   universal APK for your app and `SHA256SUMS` from
   [GitHub Releases](https://github.com/daviduhden/ANONERO/releases).
2. [Check the file, package and signing certificate](docs/android-release-signing.md#check-the-signer-before-installing).
   For updates, install over the same app. If Android refuses an update,
   keep the working installation and verify your recovery information.
   Historical `io.anonero.*` packages have separate storage.
3. [Set up the wallet](docs/user/getting-started.md). Before receiving funds,
   store your recovery words and seed passphrase separately, offline.
   The maintainers cannot recover them for you.

## What stays private?

Embedded Tor is the default route. Supply a compatible onion node
when setting up an online wallet with this route. You can also
use [external Tor, I2P, a system VPN or custom SOCKS5](docs/user/networking.md).
A node can correlate request timing even when it cannot see your home
IP address. Stealth mode limits what someone nearby sees on the device.

With a full node, your wallet scans locally. An optional
[Light Wallet Server](docs/user/light-wallet-server.md) receives your
address and **private view key**. Its operator can identify incoming
payments even after you disconnect. No route guarantees anonymity or
protects keys on a compromised phone. Read the [threat model](docs/security/threat-model.md).

## Guides and support

- [Wallet guides](docs/README.md) · [Troubleshooting](docs/user/troubleshooting.md)
- [Changes by version](CHANGELOG.md) · [Contributing](CONTRIBUTING.md)
- [Report a vulnerability privately](.github/SECURITY.md)

ANONERO's modifications use the [Apache License 2.0](LICENSE).
See [credits and third-party notices](NOTICE) and
[native patch licenses](external-libs/patches/README.md) for inherited
code and dependencies.
