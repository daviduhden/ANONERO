# ANONERO

ANONERO is a Monero wallet for Android. It aims to make it harder to
connect your identity with your wallet activity. You control the keys
and choose how the wallet reaches the Monero network.

This project builds on [Monerujo](https://github.com/m2049r/xmrwallet).
It splits spending and monitoring into two Android apps, uses embedded Tor
by default and supports exchanging transaction data by QR code.

## Choose an app

| App | Choose it when you want to | Package |
| --- | --- | --- |
| **ANON** | Create or restore a wallet, receive XMR, send payments or sign offline | `dev.uhden.anon` |
| **NERO** | Watch incoming payments and prepare unsigned transactions without keeping the private spend key on that phone | `dev.uhden.nero` |

Both apps support accounts and subaddresses. ANON can pay multiple
recipients and export encrypted backups. A NERO balance can be incomplete
until you import spending information. Neither app broadcasts a returned
signed transaction file. Read the [offline workflow](docs/user/offline-signing.md)
before moving funds.

## Install or update

1. Use an ARM phone running Android 10 or later. Download the matching
   universal APK and `SHA256SUMS` from [published releases](https://github.com/daviduhden/ANONERO/releases).
   A source tag alone does not mean an APK is available.
2. [Check the checksum, package and signing certificate](docs/android-release-signing.md).
   Update over the existing installation. If Android refuses an update,
   keep the working app installed. Historical `io.anonero.*` packages
   install separately.
3. Follow [Getting started](docs/user/getting-started.md). Keep your recovery
   words and any seed passphrase offline. Anyone with both can spend your
   funds. The maintainers cannot recover them for you.

## Decide what to share

The default route uses Tor and an onion node. External Tor and I2P
providers, a system VPN and custom SOCKS5 are also available. Each route
changes who can observe your connections. A node can correlate request
timing even when it cannot see your home IP address.

Optional [Light Wallet Server](docs/user/light-wallet-server.md) mode
shares your address and **private view key** with the server. It can
identify incoming payments even after you disconnect. Review the
[network choices](docs/user/networking.md) and [threat model](docs/security/threat-model.md).
No configuration guarantees anonymity or protects a compromised device.

## Learn more

- [Wallet guides and developer documentation](docs/README.md)
- [Changes by version](CHANGELOG.md) and [contributing](CONTRIBUTING.md)
- [Report a vulnerability privately](.github/SECURITY.md)

ANONERO's modifications use the [Apache License 2.0](LICENSE).
See [credits and third-party notices](NOTICE) and
[native patch licenses](external-libs/patches/README.md) for inherited
code and dependencies.
