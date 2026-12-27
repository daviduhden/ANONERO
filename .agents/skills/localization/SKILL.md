---
name: localization
description: "Use for Android strings, plural rules, translated security text, product labels, and localization diagnostics in ANON and NERO."
---

# Android localization

## When to use

Use this for UI, notifications, accessibility text, manifest references and
product labels. Pair it with [Compose](../jetpack-compose/SKILL.md) for
rendering and [wallet privacy](../wallet-privacy/SKILL.md) for lock or stealth
behavior. Use [documentation](../documentation/SKILL.md) for repository prose.

## Read first

Read [AGENTS.md](../../../AGENTS.md), [app/AGENTS.md](../../../app/AGENTS.md)
and [scripts/check-i18n.py](../../../scripts/check-i18n.py). Locate the
resource consumers and the matching catalogs under `app/src/main/res`.

## Procedure and pitfalls

1. Write a complete US English sentence in the appropriate `values/strings*.xml`
   catalog. Use numbered placeholders and retain their argument types and
   counts when reordering the translation. Preserve Android escaping.
2. Update every supported locale in the same change. The checker requires
   the following plural quantities, even where an English equivalent uses
   fewer forms.

   | Resource directory | Required quantities |
   | --- | --- |
   | `values` | `one`, `other` |
   | `values-es-rES` | `one`, `many`, `other` |
   | `values-ru-rRU` | `one`, `few`, `many`, `other` |
   | `values-b+zh+Hans` | `other` |

3. Check the quantity selector and formatting arguments separately. Compare
   translated warnings against the same action, recipient, consent and
   recovery conditions. Keep sensitive data and native error text out of
   messages. Verify that lock and stealth redaction cover every locale.
4. Keep `app_name` exclusively in the product-specific `res/values/strings.xml`
   files under `app/src/dev/uhden/anon` and `app/src/dev/uhden/nero`. Use the
   nontranslatable labels ANON and NERO. A localized override can replace the
   launcher identity. Review any identical translations individually before
   editing the checker's narrow allowlist.

## Static checks and completion criteria

Run `python3 scripts/check-i18n.py` from the repository root when authorized
and after catalog writers finish. Inspect each changed call site and XML
reference. Check that the selected values convey the same action, risk and
failure recovery in all four languages. Record unresolved language review.
Rendering, truncation, TalkBack order and the actual launcher label require
CI or device evidence for both products. Static parity cannot establish them.

## Maintenance & Continuous Learning

When a locale or product changes, reconcile the directory list, quantities,
label paths, supported language selection and checker fixtures. Review the
[language instructions](../../../docs/user/privacy.md#appearance-and-language)
and apply the [documentation procedure](../documentation/SKILL.md).
