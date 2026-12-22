# ANONERO 2.2.0

Anonymity is ANONERO's primary goal, with privacy and security as required
supporting pillars. ANON is the full Monero wallet. NERO is its view-only companion.

## Changes since 2.1.0

- ANON shows the signing address and verifies each message signature against the selected account before offering it for copying.
- Pay to Many checks that the wallet, profile and account still match before opening transaction review.
- Coin control rejects malformed and duplicate selections. Freeze and thaw check the output before and after the change.
- History and output refreshes serialize access to native rows. Wallet diagnostics omit additional transaction details.
- Incomplete proxy settings block connections until corrected. Clipboard expiration checks a temporary marker without reading the next copied text.

## Install or update

Android 10 (API 29) or later is required. Choose `arm64-v8a` or `armeabi-v7a` for the matching ARM device, or `universal` for both. There is no x86 build.

Verify your recovery information before updating. Install the matching APK over your existing app. ANON uses `dev.uhden.anon` and NERO uses `dev.uhden.nero`. Older `io.anonero.*` packages are separate installations. Never uninstall a working wallet to bypass a signature mismatch.

## Verify the download

Download your APK and `SHA256SUMS`. For NERO, substitute `NERO-2.2.0-universal.apk` in the example below. If you have the detached signature, verify it with `gpg --verify SHA256SUMS.asc SHA256SUMS` using an independently trusted key.

```sh
apk=ANON-2.2.0-universal.apk
sha256sum "$apk"
apksigner verify --verbose --print-certs "$apk"
aapt2 dump badging "$apk"
```

Compare the exact filename and SHA-256 digest with `SHA256SUMS`. Check the package ID, version 2.2.0, version code 10 and signing certificate against a trusted copy of the [signing record](https://github.com/daviduhden/ANONERO/blob/v2.2.0/docs/android-release-signing.md). Stop if any check fails.

## Privacy and limitations

Embedded Tor remains the default. External options include Orbot, InviZible Pro for Tor or I2P, i2pd, I2P for Android, custom SOCKS5 and the system VPN. Verify VPN inclusion and use Android lockdown where available. Remote nodes can observe requests. A light wallet server receives your address and private view key and can identify incoming payments. Only approve an operator you trust.

Traffic timing and shared routes can link sessions. Stealth mode and decoy wallets cannot defeat forensic inspection. NERO can prepare unsigned payments for ANON but cannot relay returned signed transaction files. Review each recipient, amount, fee and change before signing.
