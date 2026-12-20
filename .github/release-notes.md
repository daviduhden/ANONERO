# ANONERO 2.0.0

ANON is the full Monero wallet. NERO is the view-only companion. Both
require Android 10 or later on ARM. Choose ANON to create or restore a
spending wallet. Keep the seed and any seed passphrase offline. Keep the
separate password for version 4 encrypted backups.

## Changes since 2.0.0-beta.2

- The launcher and wallet header now show ANON or NERO in all supported languages. Stealth mode keeps a neutral wallet header.
- Wallet opening checks the native status and wallet type before enabling
  background synchronization. Interrupted unlocks and failed cleanup have
  additional ownership checks.
- Payment review checks the destination order, account and amounts. Imported
  unsigned payments must contain one transaction. Signing uses the reviewed
  object. QR imports of outputs and key images check wallet storage.
- LWS configuration changes pause the old connection. Restart after saving.
  The custom SOCKS5 path requires TLS for clearnet LWS endpoints, including
  loopback addresses as seen by the proxy.
- Stealth notifications reveal less activity. Diagnostic exports use separate
  temporary files. Payment review, camera permission recovery, screen reader
  labels and warnings have been revised across the four supported languages.

## Using the wallets

ANON supports accounts, subaddresses, coin control, freezing and thawing
outputs, multiple recipients, and message signing and verification. NERO can
prepare unsigned payments for offline signing in ANON. NERO cannot relay
returned signed transaction files. Verify every recipient, amount, fee and
change before signing. Keep the original request available for comparison.

Embedded Tor is the default. External options include Orbot, InviZible Pro
for Tor or I2P, i2pd, I2P for Android, custom SOCKS5 and the system VPN.
Configure external providers separately. Check VPN inclusion and use Android
lockdown where available. Remote nodes can observe requests. A light wallet
server receives your address and private view key and can identify incoming
payments. Only approve an operator you trust. Shared routes, timing and
traffic volume can link sessions. Stealth and decoy wallets cannot defeat
forensic inspection.

## Install or update

Download the APK for your app and `SHA256SUMS` from release `v2.0.0`. Choose
`arm64-v8a`, `armeabi-v7a` or `universal` for both ARM architectures.
There is no x86 build. For example, with Android SDK Build Tools installed,
check ANON as follows. Substitute `NERO-2.0.0-universal.apk` for NERO.

```sh
apk=ANON-2.0.0-universal.apk
sha256sum "$apk"
apksigner verify --verbose --print-certs "$apk"
aapt2 dump badging "$apk"
```

If `SHA256SUMS.asc` is attached, verify it with `gpg --verify SHA256SUMS.asc SHA256SUMS` and independently confirm the owner’s key fingerprint.
Compare the exact filename and digest with SHA256SUMS. Check version 2.0.0, version code 8,
the correct package ID (`dev.uhden.anon` or `dev.uhden.nero`) and the
signing certificate against an independently trusted copy of the
[signing record](https://github.com/daviduhden/ANONERO/blob/v2.0.0/docs/android-release-signing.md).
Stop if any check fails. Verify recovery on a separate device before
updating. Use Android's package installer to update the matching app in
place. Never uninstall a working wallet to bypass a signature mismatch.
Older `io.anonero.*` packages remain separate installations.
