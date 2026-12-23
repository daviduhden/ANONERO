# ANONERO 2.3.0

ANONERO is an anonymity-focused Monero wallet for Android. **Anonymity is the primary goal**, supported by privacy and security controls. ANON is the full wallet; NERO is its view-only companion. No configuration guarantees anonymity, privacy, or fund safety.

## Highlights

- NERO can now prepare and export unsigned multi-recipient payments through the same airgapped key-image flow as single Send, while signed-file relay remains disabled.
- Transport, LWS, active-node, and activity state are isolated per profile and fail closed across reconnects, route changes, background sync, and profile wipes.
- Transaction review, QR/UR exchange, backup validation, node setup, and wallet lifecycle paths were hardened for consistency and recovery.
- The Compose interface, accessibility, and English, Spanish, Russian, and Simplified Chinese translations were expanded and standardized.

## New Features

- NERO supports unsigned Pay to Many construction and export with unknown key-image preflight, refreshed wallet snapshots after imports, and disabled signed-file relay.
- Versioned view-only key payloads are validated before importing credentials into NERO.
- Send accepts standard `tx_payment_id` long payment IDs and binds imported payment IDs to review; Pay to Many rejects scanned URIs carrying a payment ID.
- Airgapped QR/UR exchange includes a 2 MiB payload limit, animated-QR fragmentation preflight, non-regular and symbolic-link scratch-file rejection, file-only fallback, encode-failure handling, and scratch cleanup on cancellation or lock.
- Onboarding uses a dedicated node setup flow and navigates directly to the home screen while preserving route payloads until explicit exit.

## Anonymity and Privacy

- MAIN and DECOY keep separate transport, LWS consent/configuration, and active RPC endpoint keys; DECOY starts with embedded Tor and LWS disabled and never inherits MAIN's proxy or node selection.
- Profile removal clears only the active profile's settings and key material; the shared node catalog clears only when no profile remains.
- Notifications use secret, silent, badge-free channels without exact heights, block counts, Tor ports, balances, addresses, or transaction counts in stealth mode; stale activity notifications are canceled on service teardown.
- The file provider is limited to diagnostic files under the cache log directory and never exposes wallet files, backups, transaction exports, or Keystore material.
- The lock overlay consumes Back, pointer, and accessibility traversal input; dialogs and sheets close and clear drafts on lock, and seed confirmation cannot proceed when seed loading fails.
- Offline balances are masked, wrong-typed preference values fail closed, and clipboard expiry no longer reads a later clipboard payload.
- Android framework cleartext traffic is denied, and wake-lock and battery-optimization request permissions were removed while keeping the advisory settings shortcut.

## Security

- Native JNI exports contain C++ exceptions, validate handles and inputs, release listener references under the mutex, invalidate closed handles, use RAII conversions, check numeric narrowing, reject invalid hash variants and empty message verification inputs, and preserve exact restore-height handling.
- Sensitive native temporaries and seed/key buffers are wiped after use, with scoped RAII cleanup and explicit zeroization where native APIs leave plaintext buffers.
- The native build uses C++17 and aligns arm64-v8a ELF LOAD segments for 16 KiB page devices; release verification checks packaged library alignment.
- The Monero patch series includes fixes for UR ownership and alignment, Polyseed buffer wiping and restore height, coin-control lifetime and locking, and HTTPS daemon TLS enforcement.
- Backup validation distinguishes unauthenticated legacy v1 CBC archives from authenticated ANONBAK2 v2/v3/v4 archives, rejects version 0, validates and untrusts restored nodes, and refuses incompatible or cleartext legacy active endpoints.
- Node addresses require strict explicit hosts and ports, node passwords are masked, and newly added or restored nodes remain untrusted until explicitly selected.
- Clearnet full-node RPC requires TLS except direct loopback in system-VPN mode; remote custom SOCKS5 proxies require TLS for both LWS and RPC.
- ProGuard/R8 keep rules follow the `dev.uhden` JNI namespace, and public JNI controls that could re-enable native logging were removed.
- Build-time Bouncy Castle 1.87 is forced across the root AGP classpath and every project configuration, removing AGP's transitive 1.80.2 artifacts from the dependency graph while the app runtime retains the reviewed 1.87 provider.
- Wallet mutations, transport and LWS writes, transaction construction, imports, exports, broadcasts, and review-state loads are serialized and bound to the displayed wallet, profile, and account.
- Light-wallet, offline, and unapplied-route lock transitions close the native wallet and require a fresh PIN-authenticated open when background sync cannot remove spend capability. Background-sync faults enter the same fresh-unlock recovery path, clear clipboard, spend-cache, route payloads and pending drafts, and complete the handoff on the process-owned scope before removing the overlay. Failed Keystore migration refuses unlock while retaining `.premigrate` recovery snapshots.
- Authenticated v2 backup decryption stages plaintext in a temporary file and moves it into place only after `doFinal()` verifies the GCM tag, deleting staged data on authentication failure. Restore bounds provider input and decrypted output before archive extraction and retries failed extraction cleanup on preview discard.
- Cleared onboarding hosts remove all profile-scoped node keys instead of reconnecting to a previously saved node; saved transports without a compatible node stay offline until one is added or selected. Decoy creation/duress changes use synchronous submission latches and retain an unacknowledged seed across lock/recreation until acknowledged.

## Networking and Transports

- Embedded Tor publishes only loopback listeners with valid ports, confirms daemon-off before stop or wipe succeeds, rejects stale listener callbacks with run tokens, and keeps external transport modes from starting the embedded runtime.
- VPN loss or replacement fails closed, VPN callback registration retries only on a later authorization, and I2P Java package presence is rechecked on reconnect.
- Wallet open, wipe, transport changes, and reconnects are serialized; route identity is compared so preference-only changes preserve a healthy route, and failed route changes roll back proxies or remain offline while clearing native and UI trust.
- Background sync and offline signers require a current applied route; failed startup or route changes do not leave background traffic active.
- Embedded Tor startup and timeout failures release the provider and stop the runtime; rapid stop/start and endpoint recovery are serialized.
- LWS configuration normalizes strict IPv4/IPv6 hosts, binds consent to the approved baseline and transport snapshot, preserves the saved endpoint when disabling, loads corrupt records disabled, and surfaces pending enable, disable, and restart status.
- External-provider editors keep per-mode drafts, explain loopback SOCKS5 behavior, map provider and Tor failures, prevalidate node compatibility, and share compatible-node filtering.
- Reconnect attempts use bounded exponential backoff and reset after healthy refreshes; external SOCKS providers are re-probed before route reuse.

## Wallet Improvements

- Account, subaddress, label, note, and freeze mutations are serialized with rollback on failed native writes; subaddress labels use one shared validation codec.
- Single-recipient and multi-recipient construction and unsigned export are bound to the displayed wallet, profile, and account; account changes clear coin selections and failed pending wrappers are disposed.
- Coin control rejects malformed and duplicate selections, and freeze/thaw verifies the output before and after the change.
- The receive screen issues a fresh subaddress when opened or requested and retains the displayed address across lock/unlock and configuration recreation; backups use the account-0 primary address; restore previews hide seeds and node credentials.
- Fresh NERO wallets reach key-image preflight before view-only balance rejection in Send and Pay to Many, and resubmit from refreshed form state after import; view-only creation persists its restore height.
- Failed unsigned imports preserve an existing draft, imported outputs refresh offline, and reviewed NERO unsigned exports can be retried without re-creating the draft.
- Wallet history and output refreshes serialize native snapshot reads, and diagnostics omit transaction details.
- Light-wallet unlock gating, sync progress, consent checks, and startup failure reporting were tightened.

## User Interface

- The light and dark Material theme completes neutral surface, outline, error, and on-surface-variant tokens; dialogs use theme-aware colors, IME padding, and bounded scrolling.
- Receive, Transactions, and TransactionDetail include loading, empty, failure, and retry states; subaddress screens mask balances offline; Send validates amounts inline and offers an explicit sweep chip.
- Onboarding forms are scrollable and labeled; restore forms block Back and duplicate submission while busy; PIN fields announce errors and include a backspace description.
- LWS settings show truthful disabled fields and save feedback; Decoy creation shows progress and blocks duplicate submission; camera failures provide recovery and dismissal releases the camera.
- Log and Tor log views follow the theme and use 24-hour timestamps; daemon status and option rows expose accessible semantics.
- English, Spanish (Spain), Russian, and Simplified Chinese copy was standardized for terminology, grammar, plurals, placeholders, punctuation, file sizes, timestamps, and accessibility descriptions. Tor log event rows are localized instead of showing fixed English labels.
- The localization checker now validates locale parity, plurals, placeholders, printf formats, duplicate keys, untranslated values, whitespace, unresolved resource references, and hardcoded Kotlin, Compose, notification, and XML UI text.

## Stability and Performance

- Hot screens avoid per-recomposition LiveData collectors; foreground notifications are deduplicated; sync progress is throttled; manual refresh and blockchain rescans are serialized and coalesced.
- Daemon status uses a single flow collector, and startup filesystem and PackageManager work moved off the main thread.
- Lock and refresh transitions use snapshot state; pending transaction ownership survives export failure; Pay to Many busy state resets on cancellation; Home route drafts survive composition disposal.
- Clipboard ownership markers handle ambiguous access, restore submissions are protected against double taps, node menus respect lock state, and wipe no longer retains the Activity.
- Synthetic regression coverage expanded across preferences, PIN throttling, profiles, localization, backup envelopes, QR/UR, JNI invalid and closed handles, wallet close/reopen, and static policy checks.
- Manual workflow helpers share verification logic, enforce signature verification for Java setup, keep lint caches read-only, and scope publication tokens to the publishing step.

## Bug Fixes

- Fixed lock overlay timing so clipboard, cache, and route drafts clear before waiting on wallet network or transport locks.
- Serialized backup export with the wallet network lock and rejected blank recovery seeds before writing archives.
- Failed LWS commits leave LWS disabled while restoring the previous endpoint fields; failed node preference commits restore each key's presence and value.
- Strict node-store loading rejects wrong primitive types and unknown networks instead of coercing or partially accepting corrupt records.
- New and decoy wallets use wallet2's generated restore height when no explicit height is supplied, and Node JSON password round trips preserve the stored credential field.
- Failed network settings changes revoke the applied route and clear native and UI daemon trust.
- Fixed LWS host lookalike validation, invalid node setup rollback, node JSON password round trips, and case-insensitive native HTTPS enforcement.
- Fixed QR export return and cancellation cleanup, stale scratch-file handling, and review actions that could outlive a failed or replaced wallet session.
- Preserved Send and Pay to Many drafts across recreation, kept offline/view-only validation inline, skipped the seed-passphrase prompt when wiping NERO, and bound external activity and document-picker leave guards with bounded permission-prompt timeouts.
- Fixed the NERO adaptive launcher foreground to use a transparent alpha mask so Android 13+ themed icons retain the logo silhouette, and removed an unused unverified mnemonic word list from packaged resources.
- Fixed shake animation configuration, dead transaction dialog wiring, stale note-save identity checks, LWS failed-commit field restoration, node onboarding rollback presence, notification-permission timeouts, and external-activity locks; transport preference failures now revoke the route and fail closed.
- Fixed workflow helper ordering so checkout precedes repository script invocation.

## Compatibility

- Android 10 (API 29) or later is required.
- Supported ABIs are `arm64-v8a` and `armeabi-v7a`; universal APKs contain both. There is no x86 build.
- Application IDs remain `dev.uhden.anon` and `dev.uhden.nero`. Historical `io.anonero.*` packages remain separate installations.
- Existing production signing certificates remain unchanged.
- Backup formats v1 through v4, legacy PIN verification paths, preference key names, and the LWS host/port/TLS format remain compatible; DECOY adds separate preference keys without reading MAIN's settings.
- The Kotlin/JNI namespace and source tree align with `dev.uhden` while package IDs and persisted wallet formats remain unchanged.

## Known Limitations

- No transport guarantees anonymity. Embedded Tor is the default; external Tor, I2P, custom SOCKS5, and system VPN providers must be configured and operated by the user. `TRANSPORT_VPN` confirms a VPN network exists, not that Android routes all traffic exclusively through it.
- Timing, shared routes, and endpoint observation can link activity. LWS receives your public address, private view key, and incoming payment metadata; use it only with an operator you trust.
- Wallet2 SOCKS, DNS, IPv6 authority, TLS, and provider behavior remain subject to device, network, and provider validation; in-place update compatibility and device security depend on the installed device and must be verified independently.
- The shared node catalog, logs, cache, and Tor state directory remain device-scoped and do not provide per-profile circuit isolation.
- Stealth mode and the decoy wallet reduce casual exposure; they are not plausible deniability and cannot defeat root, forensic, accessibility, or screen-capture-privileged access. Secure wipe cannot guarantee physical flash erasure.
- Signed-file relay is disabled in both ANON and NERO. NERO can export unsigned transactions for an offline signer; export returned signed files for external broadcast.
- Android distribution is through GitHub Releases only; ANONERO is not published on Google Play.

## Installation and Verification

Android 10 (API 29) or later is required. Download `ANON-2.3.0.apk` or `NERO-2.3.0.apk` for the universal APK containing both ARM architectures, or select the matching `arm64-v8a` or `armeabi-v7a` APK. `ANON-2.3.0.apk`/`NERO-2.3.0.apk` and `anon-release.apk`/`nero-release.apk` are byte-identical aliases of the versioned universal files `ANON-2.3.0-universal.apk`/`NERO-2.3.0-universal.apk`.

Verify your recovery information before updating. Install the matching APK over the existing app. Never uninstall a working wallet to bypass a signature mismatch.

Download your APK and `SHA256SUMS`, which covers all ten signed APKs in the release. For NERO, substitute `NERO-2.3.0.apk` in the example below.

```sh
apk=ANON-2.3.0.apk
sha256sum "$apk"
apksigner verify --verbose --print-certs "$apk"
aapt2 dump badging "$apk"
```

Compare the exact filename and SHA-256 digest with `SHA256SUMS`. Check the package ID (`dev.uhden.anon` for ANON, `dev.uhden.nero` for NERO), version 2.3.0, version code 11, and the signer certificate against the trusted [signing record](https://github.com/daviduhden/ANONERO/blob/v2.3.0/docs/android-release-signing.md). The reviewed certificate SHA-256 values are `fef0f95389f16772a0e51d6b0fd5be3d376c63a5add0d5034f8d05ee956d7877` for ANON and `913287af46665e23a5e980e040b44a7b1621bfba1db9c604862e0eb2f9c0fa53` for NERO. Stop if any check fails.
