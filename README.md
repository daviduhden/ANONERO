# ANONERO

![ANONERO — Anonymity by Design](branding/social/anonero-banner.svg)

ANONERO is an independent, free and open-source Monero (XMR) wallet for
Android. Its primary goal is anonymity, making it harder to link you to
your wallet activity. You control the keys and choose how the wallet
reaches the network.

**Anonymity by Design.** ANONERO is not affiliated with or endorsed by
Monero or other independent projects.

This fork of [Monerujo](https://github.com/m2049r/xmrwallet) separates
spending and view-only use into two apps. Both use embedded Tor by default.

## Which app do I need?

| If you want to… | Choose |
| --- | --- |
| Create or recover a wallet, receive XMR and pay one or more people on one phone | **ANON** holds your spending keys and can sign and send payments. |
| Watch an existing wallet without carrying the spending keys | **NERO** uses your address and private view key. It can prepare unsigned payments. |
| Keep signing keys on a disconnected device | **NERO** prepares the payment. **ANON** reviews and signs it offline. Neither app can broadcast an imported signed file. |

[Both apps](docs/user/features.md#choosing-a-wallet) support accounts
and subaddresses. NERO needs updated
[key images](docs/user/offline-signing.md#update-outputs-and-key-images)
to recognize spent funds. For two devices, plan how to broadcast the
signed payment before exchanging [QR codes](docs/user/offline-signing.md).

## Install or update

1. Use **Android 10 or later** on a 32-bit or 64-bit ARM device. Get
   your app's universal APK and `SHA256SUMS` from the same
   [GitHub release](https://github.com/daviduhden/ANONERO/releases).
2. [Verify the checksum, package and signing certificate](docs/android-release-signing.md#check-the-signer-before-installing).
   Check the certificate against a fingerprint you trust independently.
3. [Install and set up your wallet](docs/user/getting-started.md).
   Before receiving funds in ANON, store your recovery words and seed
   passphrase separately, offline. The project cannot recover them.

**Updating?** Keep the existing app and its data. [Check recovery and
saved servers](docs/user/getting-started.md#update-an-existing-installation)
before installing over the same package. Keep a working installation
if Android refuses the update. Older `io.anonero.*` packages have
separate storage.

## What stays private?

With a conventional Monero node, your wallet scans locally. For
embedded Tor, supply an onion node. Other options include external
Tor with bridges, I2P, a system VPN or a custom SOCKS5 proxy. [Compare routes](docs/user/networking.md)
and [network terms](docs/reference/terminology.md#how-a-wallet-connects)
before choosing a provider. A node can correlate request timing even
when it cannot see your home IP address.

An optional, experimental [Light Wallet Server](docs/user/light-wallet-server.md)
receives your address and **private view key**. Its operator can keep
identifying incoming payments after you disconnect. Neither a network
route nor [stealth mode](docs/user/privacy.md) guarantees anonymity or
protects keys on a compromised device. See the [threat model](docs/security/threat-model.md).

## Guides and support

- [Wallet guides](docs/README.md#use-the-wallet) · [Troubleshooting](docs/user/troubleshooting.md)
- [Changes by version](CHANGELOG.md) · [Build from source](docs/build-and-release.md#build-from-source) · [Contributing](CONTRIBUTING.md)
- [Brand guidelines](branding/guidelines.md) · [Design system](docs/architecture/design-system.md)
- [Report a vulnerability privately](.github/SECURITY.md)

ANONERO's modifications use the [Apache License 2.0](LICENSE).
See [credits and third-party notices](NOTICE) and
[native patch licenses](external-libs/patches/README.md) for inherited
code and dependencies.
