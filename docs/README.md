# ANONERO documentation

![ANONERO — Anonymity by Design](../branding/social/anonero-banner.svg)

## Use the wallet

The wallet guides describe the [published 2.5.2 apps](reference/release-history.md).
Check [what changed in your version](../CHANGELOG.md). Architecture
and build guides describe the matching source tree; newer commits can differ
from a downloaded APK.

1. [Choose ANON or NERO](user/features.md), then
   [select a download](user/getting-started.md).
2. [Check the APK and signer](android-release-signing.md#check-the-signer-before-installing)
   before installing. [Keep a working installation during an update](user/getting-started.md#update-an-existing-installation).
3. [Identify the credentials you need](user/wallet-setup.md#know-which-secret-you-need).
   The [glossary](reference/terminology.md) explains wallet and privacy terms.

| Task | Guide |
| --- | --- |
| Set up one phone to send and receive | [Create an ANON wallet](user/wallet-setup.md#create-a-wallet-in-anon) and [save a backup](user/backups.md) |
| Recover a wallet | [Restore from words](user/wallet-setup.md#restore-anon-from-words) or [restore a backup file](user/backups.md#restore-from-a-file) |
| Watch a wallet on another phone | [Set up NERO](user/wallet-setup.md#set-up-a-view-only-wallet-in-nero) and [update key images](user/offline-signing.md#update-outputs-and-key-images) |
| Connect and synchronize | [Choose a route and node](user/networking.md) and [understand LWS disclosure](user/light-wallet-server.md) |
| Receive a payment | [Choose an account and a fresh address](user/payments.md#choose-or-create-an-account) |
| Spend XMR | [Review one or more recipients](user/payments.md#pay-one-or-more-recipients) or [choose or freeze outputs](user/payments.md#choose-or-freeze-outputs) |
| Sign on a disconnected device | [Exchange transaction data by QR code](user/offline-signing.md) and plan for a separate broadcaster |
| Check a signed message | [Sign or verify a message](user/payments.md#sign-or-verify-a-message) |
| Limit what appears on my phone | [Locking, stealth, decoy and duress](user/privacy.md) |
| Resolve an error | [Troubleshoot a problem](user/troubleshooting.md) or [handle an interrupted submission](user/troubleshooting.md#submission-was-interrupted) |

## Understand the risks

The [threat model](security/threat-model.md) explains who can see your
data and how protections can fail. Check the
[route compatibility matrix](architecture/network-transport.md#choose-a-route)
and [what each participant can observe](architecture/network-transport.md#what-each-participant-can-observe)
before choosing a provider. [Report vulnerabilities privately](../.github/SECURITY.md).

## Develop and review changes

| Question | Reference |
| --- | --- |
| Where do I start? | [Contributing](../CONTRIBUTING.md), [repository layout and conventions](development/README.md), [build from source](build-and-release.md#build-from-source) |
| Who owns wallet state? | [Android startup, profiles and persistence](architecture/overview.md), [Compose navigation, privacy and accessibility](architecture/design-system.md) |
| How does Kotlin reach Monero? | [JNI ownership and callbacks](architecture/jni-boundary.md), [local native patches](../external-libs/patches/README.md) |
| Which code makes network requests? | [Transport and RPC](architecture/network-transport.md), [native LWS requests](architecture/light-wallet-server.md) |
| What does the build depend on? | [Declared toolchain and upstream pins](architecture/dependencies.md#build-toolchain), [native archive build](build-and-release.md#native-build) |
| How do I reproduce a problem? | [Choose tests](development/README.md#choosing-tests), [debug a session](development/README.md#debug-a-wallet-session), [diagnose CI failures](development/ci.md) |
| What defines the visual identity? | [Brand manual](../branding/guidelines.md), [design system](architecture/design-system.md), [asset provenance](../branding/licenses/provenance.md) |

## Maintain and verify releases

- [Build and release procedure](build-and-release.md#prepare-a-release),
  [signing and key custody](android-release-signing.md#release-maintainers)
  and [GitHub security settings](development/github-security.md).
- [Validation scenarios and device matrix](development/validation.md)
  describe the checks to perform for a candidate.
- [Release evidence](reference/release-history.md) links published
  versions to commits and workflow results. [Public releases](https://github.com/daviduhden/ANONERO/releases)
  provide the installation files.
