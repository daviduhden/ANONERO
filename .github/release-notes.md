# ANONERO 2.5.1

## Highlights

This release expands wallet history and receiving controls, adds an OLED theme, and tightens transaction review, locking, backups and network authorization. ANON and NERO keep their existing package IDs and signing identities.

## Wallet and Interface

- Separate wallet overview from account history, add local transaction search and filters, and distinguish the active transport route from synchronization status.
- Add an OLED theme and a Receive action that copies the address or the payment request shown in the QR code.
- Require visible transaction review before signing or exporting, and defer NERO unsigned export preparation until review.
- Bind review to the exact native draft, app role and single-recipient amount; reject stale, replaced or wrong-role drafts and clear retained review data on lock.
- Add Pay-to-Many selection confirmation and fix camera result delivery, Receive retries, route validation, role-aware Sign/Verify feedback, button contrast, clipboard race ordering and Back handling during backup and exchange writes.
- Preserve custom account labels in history when amounts are visible.

## Privacy, Locking and Backups

- Separate LWS editor defaults from session authorization; clear earlier endpoint consent when provisioning a new profile and treat restored nodes as optional untrusted catalog entries.
- Require explicit full-node consent for key image import, keep full-node daemon trust off by default, and reset trust and offline state after initialization or login failures.
- Distinguish missing, present and corrupt wrapped wallet secrets, preserve recovery files, reject PIN fallback for corrupt references, validate restored-node network records and bound restore installation.
- Keep recoverable node, provider and LWS startup failures offline without locking the user out of Settings or Secure Wipe; wait for wallet startup readiness before clearing a fresh unlock and latch lock requests during onboarding or slow opens.
- Fix the background lock screen becoming unresponsive after switching apps by keeping pointer blocking behind the unlock controls without canceling keypad taps.
- Clear onboarding focus, IME, dialogs, local fields and ViewModel state on lock and return safely to the welcome step, preserving an active CREATE flow through seed display. Quarantine corrupt or negative PIN throttle records into a bounded five-minute wait.
- Serialize wallet teardown with transport revocation and retry failed stealth notification redaction during synchronization.
- Reload transport preferences after restoring a backup, preserve legacy backup passphrases when returning from PIN entry, and enforce QR exchange direction by app role.
- Persist a local LWS repair marker when a preference write and its compensation both fail, so an older enabled endpoint is not silently reused after restart.
- Harden account and label mutations by verifying rollback/readback and faulting the session if an unsaved change cannot be discarded safely.
- Fix decoy endpoint isolation, credential clearing after host edits and Receive/clipboard race handling.

## Localization and Accessibility

- Complete onboarding, PIN, seed, backup, payment and network strings in English, Spanish, Russian and Simplified Chinese.
- Add explicit Pay-to-Many confirmation copy, role mismatch feedback and clearer accessibility labels and loading/error states.

## Compatibility and Known Limitations

- Android version code 14 replaces the published code 12. ANON and NERO retain their existing package IDs and signing certificates.
- Monero remains v0.18.5.5 and the native wallet retains the monero-lws v1.0.6 JSON reader.
- LWS remains experimental. NERO requires a trusted full node to import missing key images. Signed-file broadcast remains disabled in both apps.
- Tor remains the default transport. Configure bridges through an external provider and confirm that a system VPN includes the wallet before using that mode.
- The native wallet2 key-image import trust flag remains wallet-wide during the explicit approved import. Review the threat model before using an untrusted full node.

## Installation and Verification

Android 10 (API 29) or later is required. Download `ANON-2.5.1.apk` or `NERO-2.5.1.apk` for the universal APK containing both ARM architectures, or select the matching `arm64-v8a` or `armeabi-v7a` APK. `ANON-2.5.1.apk`/`NERO-2.5.1.apk` and `anon-release.apk`/`nero-release.apk` are byte-identical aliases of the versioned universal files `ANON-2.5.1-universal.apk`/`NERO-2.5.1-universal.apk`.

Verify your recovery information before updating. Install the matching APK over the existing app. Never uninstall a working wallet to bypass a signature mismatch.

Download your APK and `SHA256SUMS`, which covers all ten signed APKs in the release. For NERO, substitute `NERO-2.5.1.apk` in the example below.

```sh
apk=ANON-2.5.1.apk
sha256sum "$apk"
apksigner verify --verbose --print-certs "$apk"
aapt2 dump badging "$apk"
```

Compare the exact filename and SHA-256 digest with `SHA256SUMS`. Check the package ID (`dev.uhden.anon` for ANON, `dev.uhden.nero` for NERO), version 2.5.1, version code 14, and the signer certificate against the trusted [signing record](https://github.com/daviduhden/ANONERO/blob/v2.5.1/docs/android-release-signing.md). The reviewed certificate SHA-256 values are `fef0f95389f16772a0e51d6b0fd5be3d376c63a5add0d5034f8d05ee956d7877` for ANON and `913287af46665e23a5e980e040b44a7b1621bfba1db9c604862e0eb2f9c0fa53` for NERO. Stop if any check fails.

## Full Changelog

See [CHANGELOG.md](https://github.com/daviduhden/ANONERO/blob/v2.5.1/CHANGELOG.md) for the complete change record and [release history](https://github.com/daviduhden/ANONERO/blob/v2.5.1/docs/reference/release-history.md) for verification evidence.
