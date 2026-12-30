# ANONERO 2.5.2

## Highlights

ANONERO 2.5.2 is a maintenance release that consolidates the new cross-app visual identity, fixes banner spacing, and tightens documentation and contributor guidance. Package IDs, signing identities, wallet formats and existing preferences remain unchanged.

## Branding and Visual Identity

- Introduce a shared ANONERO visual system: portal mark with dual chevrons for the ecosystem, angular A for ANON and angular N for NERO, with coherent light, dark, OLED, monochrome and inverse variants.
- Add vector adaptive icons for both apps, separate monochrome layers, explicit splash marks, flavor-specific notification glyphs and a neutral private notification icon for Stealth Mode.
- Fix NERO notifications that previously displayed the ANON mark, and make the transaction progress mark legible in light themes and correctly branded in NERO.
- Add shared color, shape, layout, motion and typography tokens, semantic success/warning/information roles, high-contrast schemes and an optional API 31+ dynamic-color parameter that never overrides OLED black.
- Add local banner, social preview, palette and typography assets under `branding/`, with a complete brand manual, reproducible asset generator and provenance records.
- Remove obsolete or duplicate launcher artwork, the unused Tor-style drawable and unused custom icons.

## Bug Fixes and Stability

- Correct spacing between the wordmark, subtitle and role line in the ANONERO banner.
- Remove redundant or obsolete documentation wording and fix the broken changelog anchor in the privacy guide.
- Keep existing wallet, backup, transport, LWS and privacy controls unchanged.

## Documentation and Community

- Update README and documentation index with the new local brand banner and links to the visual manual and design system.
- Document static analysis and repository linters, including the requirement to run them after changes.
- Align contributor and agent procedures with strict sequential prompt handling, parallel read-only reconnaissance, mandatory synchronization barriers and authorization scoping.

## Compatibility and Known Limitations

- Android version code 15 replaces the published code 14. ANON and NERO retain their existing package IDs and signing certificates.
- Monero remains v0.18.5.5 and the monero-lws native reader remains v1.0.6.
- LWS remains experimental. NERO requires a trusted full node to import missing key images. Signed-file broadcast remains disabled in both apps.
- Tor remains the default transport. Review the threat model before using an untrusted full node or external provider.
- Visual rendering on physical launchers, themed icons, splash transitions, TalkBack and large fonts still requires device verification.

## Installation and Upgrade

Android 10 (API 29) or later is required. Download `ANON-2.5.2.apk` or `NERO-2.5.2.apk`, `SHA256SUMS`, and optional `SHA256SUMS.asc`. Verify your recovery information before updating. Install the matching APK over the existing app; never uninstall a working wallet to bypass a signature mismatch.

## Download Verification

```sh
apk=ANON-2.5.2.apk
sha256sum "$apk"
apksigner verify --verbose --print-certs "$apk"
aapt2 dump badging "$apk"
```

Compare the exact filename and SHA-256 digest with `SHA256SUMS`. Check package ID, version `2.5.2`, version code `15`, and the signer certificate against the trusted [signing record](https://github.com/daviduhden/ANONERO/blob/v2.5.2/docs/android-release-signing.md). Reviewed certificate SHA-256 values are `fef0f95389f16772a0e51d6b0fd5be3d376c63a5add0d5034f8d05ee956d7877` for ANON and `913287af46665e23a5e980e040b44a7b1621bfba1db9c604862e0eb2f9c0fa53` for NERO. Stop if any check fails.

## Full Changelog

See [CHANGELOG.md](https://github.com/daviduhden/ANONERO/blob/v2.5.2/CHANGELOG.md) for the source change record and [release history](https://github.com/daviduhden/ANONERO/blob/v2.5.2/docs/reference/release-history.md) for verification evidence.
