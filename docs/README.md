# ANONERO documentation

## Use the wallet

Start with [installation and first use](user/getting-started.md). Check the
[APK and signing certificate](android-release-signing.md#check-the-signer-before-installing)
before installing. The [feature guide](user/features.md) compares ANON and NERO.
For an older build, check [changes by version](../CHANGELOG.md).

1. [Create, restore or watch a wallet](user/wallet-setup.md).
2. [Protect recovery information and make a backup](user/backups.md).
3. [Choose a route and node](user/networking.md). Read about
   [Light Wallet Server mode](user/light-wallet-server.md) before sharing
   a private view key.
4. [Receive, send and review payments](user/payments.md) or
   [exchange data between NERO and an offline ANON](user/offline-signing.md).
5. [Control what appears on your device](user/privacy.md) and
   [troubleshoot common problems](user/troubleshooting.md).

## Understand the risks

- [Wallet and privacy terms](reference/terminology.md) explains what
  different keys and protections do.
- [Route compatibility](architecture/network-transport.md#choose-a-route)
  and [provider visibility](architecture/network-transport.md#what-each-participant-can-observe)
  explain where data travels.
- The [threat model](security/threat-model.md) describes trust, failure modes
  and remaining limitations. [Report vulnerabilities privately](../.github/SECURITY.md).

## Develop and review changes

Read [Contributing](../CONTRIBUTING.md) and the [development guide](development/README.md)
for layout, coding conventions and common changes. Then
[build from source](build-and-release.md#6-build-from-source-as-a-contributor),
[choose tests](development/README.md#choosing-tests) and
[debug a session](development/README.md#debug-a-wallet-session).

- [Android architecture](architecture/overview.md) follows the wallet
  from startup through refresh, storage, lock and close.
- [Kotlin and C++](architecture/jni-boundary.md) covers JNI calls,
  callbacks, object ownership and errors.
- [Network transport](architecture/network-transport.md) and the
  [native LWS client](architecture/light-wallet-server.md) describe
  routing, wallet2 and the server protocol.
- [Dependencies](architecture/dependencies.md) and
  [native patch history](../external-libs/patches/README.md) identify
  upstream code, local changes and license obligations.

## Maintain a release

Use the [build and release procedure](build-and-release.md),
[signing guide](android-release-signing.md#release-maintainers),
[CI troubleshooting guide](development/ci.md) and
[repository security settings](development/github-security.md).
Compare [recorded evidence](reference/release-history.md) with the
[device matrix](development/validation.md) and [outstanding checks](development/validation.md).
Only [published releases](https://github.com/daviduhden/ANONERO/releases)
provide installation files for users.
