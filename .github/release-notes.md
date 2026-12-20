**Experimental beta for Android 10 (API 29) and later on ARM devices.**
Use a test wallet first. Keep an independent recovery backup and verify that
you can restore it before using this build with funds. Do not send anyone
your seed, PIN, wallet files, or backup password.

## What's in this beta

- **ANON** is the full wallet. **NERO** is view-only and cannot spend funds.
  Choose the app that matches your intended use.
- ANON's version 4 encrypted backups use a separate backup password.
  The Kotlin restore path checks the entire backup version before choosing
  credentials. Keep your older backups until you have verified recovery.
- The Kotlin wallet session layer tracks wallet ownership across operations.
  The build checks the Kotlin/JNI interface and the native C++ archive
  checksums before linking the Android wallet library.
- Imported payments show wallet2 destinations even if a previous payment
  left multiple recipients in navigation state.
- Changing LWS consent pauses the current connection. Restart after saving.
  Clearnet LWS over custom SOCKS5 now requires TLS even for loopback.
- NERO cannot broadcast imported signed transaction files. Keep the
  original payment details and verify all destinations before signing.

## Network and privacy

Embedded Tor is the default for onion nodes. External options include Orbot
and InviZible Pro for Tor, and i2pd, InviZible Pro, or I2P for Android for
I2P nodes. Start and configure external routers separately. The app also
offers a system VPN mode for clearnet nodes and a custom SOCKS5 proxy.

A VPN or proxy can see routing metadata. A remote node sees the queries
it serves. An optional light wallet server receives your address and view
key. No transport guarantees anonymity or prevents traffic correlation.

## Known limitations

External routing depends on your configuration. Emulator coverage cannot
establish reliability on every physical device, including devices with
16 KiB memory pages. This beta does not support x86 or x86_64.
Historical io.anonero packages remain separate installations. Their private
data does not automatically transfer to these apps.

## Download, verify, and install

1. Download one APK and SHA256SUMS from this pre-release. Choose
   `arm64-v8a` for 64-bit ARM, `armeabi-v7a` for 32-bit ARM, or
   `universal` if unsure. The files `anon-release.apk` and
   `nero-release.apk` are identical to the respective universal builds.
2. With Android SDK Build Tools on your path, verify the downloaded file.
   For example, for ANON on 64-bit ARM run the following commands in
   the download directory. Substitute the exact filename for other builds.

   ```sh
   apk=ANON-2.0.0-beta.3-arm64-v8a.apk
   sha256sum "$apk"
   apksigner verify --verbose --print-certs "$apk"
   aapt2 dump badging "$apk"
   ```

3. Compare the hash with the exact filename in SHA256SUMS and the signer
   SHA-256 certificate digest with the independently trusted
   [signing record](https://github.com/daviduhden/ANONERO/blob/v2.0.0-beta.3/docs/android-release-signing.md).
   Check for version `2.0.0-beta.3`, code `7`, and the correct application ID
   (`dev.uhden.anon` or `dev.uhden.nero`). Stop if any check fails.
4. Open the verified APK with Android's package installer. Allow installation
   from the selected source only as needed. An in-place update requires
   the same application ID and signing identity. Do not uninstall a working
   wallet to resolve a signature mismatch.
