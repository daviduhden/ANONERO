# ANONERO 2.4.0

## Highlights

This release focuses on how ANON and NERO connect to an optional Light Wallet Server (LWS), check the results of a scan and handle a change of network. If you use a full node, you do not need to enable LWS.

## Monero Core Updates

The wallet uses [Monero v0.18.5.5](https://github.com/monero-project/monero/releases/tag/v0.18.5.5). The upstream changes include fixes to incoming transaction scanning, offline transaction handling and HTTP communication. ANON continues to construct and sign payments locally. NERO remains view-only.

## Native Light Wallet Server Integration

The wallet uses the JSON reader from [monero-lws v1.0.6](https://github.com/vtnerd/monero-lws/tree/v1.0.6) inside the existing native wallet library. The adapter checks scan heights, output ownership, fee fields and subaddress coverage before applying a refresh. The app does not run a server on your phone.

## Anonymity and Privacy

- Review your saved LWS endpoint before updating. An enabled server receives your public address and private view key and can link incoming payments and wallet activity. Changing servers cannot withdraw a key already shared.
- LWS requests a scan from height zero and the same subaddress window for every wallet. This avoids disclosing the restore height or the number of addresses you have used. It can expose earlier activity to the operator.
- The wallet checks the active profile and network settings around login. An incomplete saved endpoint must be confirmed again. No server needs your seed or private spend key.

## Wallet Improvements and Localization

- The LWS scan can trail the chain without forcing a reconnection. The wallet checks the server's reported progress before showing a completed scan.
- English, Spanish, Russian and Simplified Chinese settings explain the account scan and its privacy implications.

## Compatibility and Known Limitations

- LWS requires server support for at least 4,096 subaddresses across 16 accounts with 256 addresses each. The server may require separate approval for registration and the historical scan. A server with subaddress support disabled cannot meet these requirements.
- A server can omit payments or supply misleading data. Check unexpected balances and interrupted submissions against a trusted full node before retrying. Large responses may exceed the wallet's limits.
- NERO needs a trusted full node to import missing key images. Broadcasting a signed file from either app remains disabled.
- Tor is the default transport. Configure bridges through an external provider. Check that a system VPN includes the wallet before using that mode.

## Installation and Verification

Android 10 (API 29) or later is required. Download `ANON-2.4.0.apk` or `NERO-2.4.0.apk` for the universal APK containing both ARM architectures, or select the matching `arm64-v8a` or `armeabi-v7a` APK. `ANON-2.4.0.apk`/`NERO-2.4.0.apk` and `anon-release.apk`/`nero-release.apk` are byte-identical aliases of the versioned universal files `ANON-2.4.0-universal.apk`/`NERO-2.4.0-universal.apk`.

Verify your recovery information before updating. Install the matching APK over the existing app. Never uninstall a working wallet to bypass a signature mismatch.

Download your APK and `SHA256SUMS`, which covers all ten signed APKs in the release. For NERO, substitute `NERO-2.4.0.apk` in the example below.

```sh
apk=ANON-2.4.0.apk
sha256sum "$apk"
apksigner verify --verbose --print-certs "$apk"
aapt2 dump badging "$apk"
```

Compare the exact filename and SHA-256 digest with `SHA256SUMS`. Check the package ID (`dev.uhden.anon` for ANON, `dev.uhden.nero` for NERO), version 2.4.0, version code 12, and the signer certificate against the trusted [signing record](https://github.com/daviduhden/ANONERO/blob/v2.4.0/docs/android-release-signing.md). The reviewed certificate SHA-256 values are `fef0f95389f16772a0e51d6b0fd5be3d376c63a5add0d5034f8d05ee956d7877` for ANON and `913287af46665e23a5e980e040b44a7b1621bfba1db9c604862e0eb2f9c0fa53` for NERO. Stop if any check fails.
