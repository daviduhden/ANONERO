# ANONERO documentation

## Use the wallet

New to ANONERO? [Compare ANON and NERO](user/features.md), then
[install or update the app](user/getting-started.md). Before you open an APK,
[verify its package and signer](android-release-signing.md#check-the-signer-before-installing).
The [glossary](reference/terminology.md) explains keys, accounts, outputs
and the differences between anonymity, privacy and security.

| I want to… | Start here |
| --- | --- |
| Use one phone to send and receive | [Create an ANON wallet](user/wallet-setup.md#create-a-wallet-in-anon) and [save a backup](user/backups.md) |
| Recover a wallet | [Restore from words](user/wallet-setup.md#restore-anon-from-words) or [restore a backup file](user/backups.md#restore-from-a-file) |
| Watch a wallet on another phone | [Set up NERO](user/wallet-setup.md#set-up-a-view-only-wallet-in-nero) and [update key images](user/offline-signing.md#update-outputs-and-key-images) |
| Connect and synchronize | [Choose a route and node](user/networking.md) and [understand LWS disclosure](user/light-wallet-server.md) |
| Receive a payment | [Choose an account and a fresh address](user/payments.md#choose-or-create-an-account) |
| Spend XMR | [Review one or more recipients](user/payments.md#pay-one-or-more-recipients) or [choose or freeze outputs](user/payments.md#choose-or-freeze-outputs) |
| Sign on a disconnected device | [Exchange transaction data by QR code](user/offline-signing.md) and check the separate broadcast requirement |
| Check a signed message | [Sign or verify a message](user/payments.md#sign-or-verify-a-message) |
| Limit what appears on my phone | [Locking, stealth, decoy and duress](user/privacy.md) |
| Resolve an error | [Troubleshooting](user/troubleshooting.md) or [report a vulnerability privately](../.github/SECURITY.md) |

## Understand the risks

The [threat model](security/threat-model.md) explains assets, observers, trust
and failure modes. Check [route compatibility](architecture/network-transport.md#choose-a-route)
and [what each participant can observe](architecture/network-transport.md#what-each-participant-can-observe)
before choosing a provider.

## Develop and review changes

1. Read [Contributing](../CONTRIBUTING.md) and the [development guide](development/README.md).
   [Build from source](build-and-release.md#build-from-source) using the
   [declared toolchain](architecture/dependencies.md#build-toolchain).
2. Follow the [Android lifecycle](architecture/overview.md) from startup
   to lock and close. Trace [JNI ownership and callbacks](architecture/jni-boundary.md),
   [network routing](architecture/network-transport.md) and
   [native LWS requests](architecture/light-wallet-server.md).
3. Identify [upstream dependencies](architecture/dependencies.md) and
   [local native patches](../external-libs/patches/README.md).
   [Choose tests](development/README.md#choosing-tests), [debug a session](development/README.md#debug-a-wallet-session)
   and [diagnose CI failures](development/ci.md).

## Maintain and verify releases

- [Build and release procedure](build-and-release.md#prepare-a-release),
  [signing and key custody](android-release-signing.md#release-maintainers)
  and [GitHub security settings](development/github-security.md).
- [Validation plan and device matrix](development/validation.md) for future checks.
- [Release evidence](reference/release-history.md) and [changes by version](../CHANGELOG.md)
  for previous builds. Get APKs from [public releases](https://github.com/daviduhden/ANONERO/releases).
