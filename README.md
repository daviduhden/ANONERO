# ANONERO

ANONERO is an anonymity-focused Monero wallet for Android. **Anonymity is the primary
product goal**; privacy and security are required supporting pillars. Choose **ANON** to
send and receive Monero or **NERO** to monitor a wallet without putting its spend key on
the device. No configuration guarantees anonymity, privacy, or fund safety.

| App | What you can do | Android application ID |
| --- | --- | --- |
| ANON | Create or restore a wallet, receive funds, and sign transactions | `dev.uhden.anon` |
| NERO | Track incoming payments with view-only access | `dev.uhden.nero` |

Download published packages from [GitHub Releases](https://github.com/daviduhden/ANONERO/releases).
The [changelog](CHANGELOG.md) distinguishes source changes from installed releases.
Check [outstanding validation](TODO.md) before relying on a build.
NERO can export unsigned payments. Neither build relays a returned signed
transaction file; use external broadcast.

## Optional light wallet mode

The source uses Monero v0.18.5.5 with the monero-lws v1.0.6 wire reader
inside `libanonero.so`. The server receives your address and private view key.
It can link incoming payments even over Tor. Use a server you control.
The experimental client requires approval for full scanning and support for
4,096 subaddresses. See the [native LWS guide](docs/architecture/light-wallet-server.md)
for compatibility and recovery limits.

## Install

You need Android 10 (API 29) or later on an ARM device. The universal APK
includes both supported ARM architectures. It does not support x86 devices.

1. Look for a signed APK and `SHA256SUMS` on [GitHub Releases](https://github.com/daviduhden/ANONERO/releases).
   A pre-release is experimental. Try it with a disposable wallet first.
2. [Verify the APK and signing certificate](docs/android-release-signing.md)
   before installing. If Android rejects an update, keep the working app installed.
3. Follow the [getting started guide](docs/getting-started.md) to protect
   your recovery information and connect to a node. Historical `io.anonero.*`
   packages are separate installations; keep the old app until you verify the
   restored address.

**Keep your recovery information offline.** Anyone with your seed and any
required seed passphrase can spend your funds. Never share them with support.
The maintainers cannot recover your wallet and are not responsible for lost
or stolen funds.

## Understand what you share

The default connection uses embedded Tor with an onion node. Changing the
route changes who can observe your connection. A remote node sees the requests
it handles. An optional light wallet server also receives your address and
private view key. No route guarantees anonymity.

Read the [feature guide](docs/features.md) and [security model](docs/security-model.md)
before choosing a wallet or network configuration.

## Get help or contribute

- Browse the [documentation](docs/README.md) for user and developer guides.
- [Report a security issue privately](.github/SECURITY.md). Keep wallet data
  out of public issues, logs, and screenshots.
- Read [how to contribute](CONTRIBUTING.md) before submitting changes.

## License and credits

ANONERO includes code derived from [Monerujo](https://github.com/m2049r/xmrwallet).
See the [Apache License 2.0](LICENSE), [third-party notices](NOTICE), and
[native patch origins and licenses](external-libs/patches/README.md).

Development and releases use a single branch, `main`. Immutable annotated release tags add a
`v` prefix to the semantic version, such as `v2.4.0`. The [release checklist](TODO.md)
tracks the required device and CI evidence. The workflow stages a private
draft. An operator with explicit advance authorization can publish that
same draft through GitHub CLI after the [release checks](docs/build-and-release.md)
pass. Install only published assets.
