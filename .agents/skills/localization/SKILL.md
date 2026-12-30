---
name: localization
description: "Use for ANON and NERO Android strings, plurals, accessibility text, notifications, language selection, translated security warnings, product labels and localization diagnostics."
---

# Android localization

## When to use

Use this for visible or spoken UI text, notification channels, manifest
labels, errors, dates, counts and language switching. Pair with
[Compose](../jetpack-compose/SKILL.md) for rendering,
[wallet privacy](../wallet-privacy/SKILL.md) for disclosure and
[documentation](../documentation/SKILL.md) for published instructions.

## Read first

Read [AGENTS.md](../../../AGENTS.md), [app/AGENTS.md](../../../app/AGENTS.md)
and [scripts/check-i18n.py](../../../scripts/check-i18n.py). Trace the
actual consumer, all alternative actions and the product-specific
resource sets in [app/build.gradle.kts](../../../app/build.gradle.kts).
Check the [design system](../../../docs/architecture/design-system.md)
and [active register](../../TASKS.md) for affected screens and unresolved
labels. A matching set of existing keys across locales can still omit
every translation of a newly referenced resource.

## Procedure and pitfalls

1. Locate the base name in `app/src/main/res/values/strings*.xml`.
   Every locale needs its primary `strings.xml`. The checker also
   discovers feature catalogs such as `strings_privacy.xml`. Compare
   keys across the entire directory. Catalog filenames can differ
   between locales. Do not duplicate names across files.
2. Write a complete US English message. Use `stringResource` or
   `pluralStringResource` in Compose and resources from the appropriate
   localized context in services. Avoid concatenating fragments.
   Translate one message for each distinct outcome, including pending,
   failed, accepted, uncertain and canceled operations.
3. Translate each changed key in the same authorized change. Keep the
   language tags from `util/LocaleController.kt` distinct from resource
   directory qualifiers. Follow the quantities required by the checker.

   | Directory under `app/src/main/res/` | Language choice | Required plural quantities |
   | --- | --- | --- |
   | `values` | US English default, `en` | `one`, `other` |
   | `values-es-rES` | Spain Spanish, `es-ES` | `one`, `many`, `other` |
   | `values-ru-rRU` | Russian, `ru-RU` | `one`, `few`, `many`, `other` |
   | `values-b+zh+Hans` | Simplified Chinese, `zh-Hans` | `other` |

4. Compare the plural selector and formatting arguments separately.
   Preserve argument numbers, types, flags, widths and repetition.
   Reorder numbered placeholders as the language requires. Check a
   locale-only quantity against the base `other` when needed. Use
   `%%` for a literal percent in formatted text. Preserve UTF-8, XML
   escaping and Android escapes. Avoid raw line breaks, tabs, leading
   and trailing spaces in values. Review apostrophes in the source XML.
5. Check every caller. Localize default account and subaddress labels
   for display. Preserve user-entered labels, protocol tokens, backup
   formats and signed text. Format dates for the active locale and
   retain the 24-hour log display. Keep amounts exact in atomic units.
   Never localize the serialization of payment or QR data.
6. Verify both launcher identities. Keep one nontranslatable `app_name`
   in each product's `res/values/strings.xml` under
   `app/src/dev/uhden/anon` and `app/src/dev/uhden/nero`. Use ANON and
   NERO respectively. A shared, localized or variant override can
   replace the intended label. Keep all languages packaged together.

## Security and terminology review

Check each warning against the underlying action and order of events.
Separate seed words, seed passphrase, wallet PIN and backup password.
Distinguish view access from spend authority. Describe who receives
credentials, which endpoint is approved and what cannot be undone.
Preserve amounts, signs, units, recipient order and conditions for
retry. Never request an automatic retry of an uncertain payment.

Use established terms in context. For Spanish, check `monedero`,
`frase de paso`, `modo discreto` and `PIN de coacción`. For Russian,
check `подадрес`, `PIN принуждения` and `seed-фраза`. For Simplified
Chinese, check `查看密钥`, `密钥映像`, `明网` and `代币控制`. Inspect
older synonyms at their call sites before changing terminology.

Map untrusted native or provider failures to fixed, localized resources.
Do not place raw exceptions, credentials or sensitive wallet data in
toasts, logs, accessibility labels or notifications. Check initial,
progress, incoming and stale notifications in both apps. Keep stealth
wording neutral. Verify the spoken result as well as visible controls.

## Review a language change

Trace `AppLanguage` and `LocaleController` in
`app/src/main/java/dev/uhden/util/LocaleController.kt`. Check startup
in `AnonApplication.kt`, activity wrapping and channel refresh in
`ui/MainActivity.kt`, and the selector in `ui/home/settings/Settings.kt`.

- The empty tag follows the system. Unknown settings fall back to that
  choice. Persist the selection on IO before applying it on Main.
  Failed writes can change memory. Check attempted rollback and keep
  failure visible without reporting success or forcing a restart.
- API 29–32 use a wrapped activity context and resource updates for
  both application and activity. Check recreation and service text.
  API 33+ uses `LocaleManager`. Recheck a prior saved choice after an
  upgrade and the return to system language.
- Activity recreation must preserve a valid session and lock boundary.
  Never persist private form data, reopen a wallet, restart a provider
  or replay an operation to change language. Check process death as a
  separate case.

## Static checks and completion criteria

Run `python3 scripts/check-i18n.py` from the repository root after
catalog writers finish. Inspect resource references even if key parity
passes. Search for raw UI text, wrong formats, unsupported directories,
duplicate keys and untranslated prose. The checker scans production
Kotlin and XML references. Review JVM and instrumented fixtures
separately. Investigate identical translations individually. Do not
expand allowlists to hide warnings.

For an unresolved `R.string` or `R.plurals`, inspect every use and
the expected arguments before adding a key. Check onboarding, PIN,
recovery, backup warnings and accessibility together. Record missing
identifiers and affected flows in the register. Unresolved references
block a complete build. When edits are restricted to documentation,
preserve the resource files and report the gap.

Check `LocaleAndStealthPersistenceTest` and the
[device matrix](../../../docs/development/validation.md#device-matrix).
With authorization, verify both products, all four languages and the
system option, including large fonts, keyboard visibility, TalkBack,
launcher labels, errors and redaction. Report missing language review
and unverified runtime behavior. Static parity establishes neither
translation quality nor accessibility.

## Maintenance & Continuous Learning

When a locale or product changes, reconcile directories, quantities,
tags, fallback, packaging, launcher names and checker fixtures.
Review the [language instructions](../../../docs/user/privacy.md#appearance-and-language)
and apply the [documentation procedure](../documentation/SKILL.md).
