# Changes

## Unreleased

- Sign messages with the displayed ANON account and check the returned signature
  before showing it. Clear the form on account changes or lock.
- Keep multi-recipient payments tied to the selected wallet, profile and account.
- Reject ambiguous output changes and invalid or duplicate key images. Serialize
  native snapshot reads and load history notes before publishing a new list.
- Block incomplete modern proxy settings and keep legacy migration separate.
- Remove sensitive fields from native diagnostics. Expire wallet clipboard entries
  without retaining their text or reading a later clipboard payload.

## 2.1.0

- Center the ANON restore options and allow scrolling on smaller screens.
- Center single and paired dialog actions, including when labels require a second row.
- Align proxy and network actions and center multiline QR and wallet button labels.
- Improve destructive action contrast and add four Android layout regressions.

## 2.0.0

- Use the uppercase ANON and NERO names in every locale. Keep each launcher icon with its own application resources.
- Validate the original wallet status and watch-only mode before enabling
  background sync. Preserve ownership when cleanup fails.
- Bind pending review to the ordered payment request and account. Show change,
  transaction count and minimum ring size for parsed imported sets. Require
  a successful wallet store before exporting a signature.
- Check VPN monitoring before direct authorization. Recheck LWS consent and
  pause the previous connection on changes. Custom SOCKS5 now requires TLS
  for every clearnet LWS destination, including proxy-side loopback.
- Limit fallback to explicit StrongBox unavailability and verify cleanup.
  Remove alias and exception details from Keystore diagnostics.
- Give each diagnostic export its own temporary file, omit the Android API
  level and check the session again before opening the share sheet.
- Redact stealth notifications at startup and during progress. Improve screen
  reader labels, camera permission recovery, long payment reviews and warnings
  in English, Spanish, Russian and Simplified Chinese.
- Compare JNI source types and strengthen APK checks and artifact selection
  during partial reruns. Keep release publication manual and owner-gated.
- Recheck native inputs after download, stagger the single Maven Central
  throttle retry and stage a verified release draft from main.
- Require annotated version tags such as `v2.0.0` and check ARM ELF
  architecture and target SDK before and after signing.
- Address ARM32 shift warnings in bc-ur and the null default argument
  in easylogging++ during container builds.
- Report oversized QR encoding failures without displaying stale data.
  Clarify the one-transaction import limit and remove obsolete NERO
  backup-export instructions. Refresh Core KTX, Activity Compose, ZXing
  and Sonner. Address the Boost.Histogram install selection diagnostic.
