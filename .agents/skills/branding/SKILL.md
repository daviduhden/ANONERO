---
name: branding
description: "Use when changing ANONERO, ANON or NERO visual identity, logos, adaptive icons, palettes, typography, iconography, splash/notification artwork, GitHub imagery or brand documentation."
---

# ANONERO visual identity

## When to use

Use for any logo, launcher/splash/notification asset, theme token, typography,
iconography, branding manual, social image or visual presentation change.
Pair it with [Android Kotlin](../android-kotlin/SKILL.md),
[Jetpack Compose](../jetpack-compose/SKILL.md),
[localization](../localization/SKILL.md) and
[wallet privacy](../wallet-privacy/SKILL.md) as applicable.

## Read first

Read [AGENTS.md](../../../AGENTS.md), the
[branding manual](../../../branding/guidelines.md),
[branding index](../../../branding/README.md),
[design system](../../../docs/architecture/design-system.md) and
[provenance](../../../branding/licenses/provenance.md). Check
[Android resources](../../../app/AGENTS.md) for minSdk and flavor rules.

## Master resources and conventions

- Source of truth: `branding/` SVG masters and `branding/generate_assets.py`.
- Shared geometry: portal frame, ANON angular A, NERO angular N, ANONERO
  opposing chevrons with center node. ANON vs NERO must be distinguishable in
  monochrome, not only by color.
- Palette: Brand Orange `#FF6601`, Deep Orange `#B34700` for light primary,
  Brand Ink `#101012`, Brand Black `#000000`, Brand Paper/White. Keep OLED
  pure black and dynamic color optional/API 31-gated.
- Typography: bundled Roboto Mono for display, amounts and identifiers;
  platform sans-serif for prose across English, Spanish, Russian and Chinese.
  Define all 15 Material 3 roles and use `WalletType` helpers.
- Tokens live in `ui/theme/Theme.kt`, `Color.kt`, `Type.kt`, `Shape.kt`,
  `WalletLayout.kt` and `WalletMotion.kt`. Shared brand marks use
  `components/BrandMark.kt`.
- Flavor resources under `app/src/dev/uhden/anon` and `.../nero` own product
  marks and notification glyphs. Shared adaptive XML lives in
  `app/src/main/res/mipmap-anydpi`. Keep monochrome layers separate from
  colored foregrounds.

## Procedure

1. Choose the product role: ANONERO project, ANON spending wallet or NERO
   view-only wallet. Never use an ANON-only mark for NERO notifications,
   status, splash or progress states.
2. Edit SVG geometry in `branding/`. Run `python3 branding/generate_assets.py`
   only when this task authorizes file writes and the generator does not compile
   or execute project code or tests; it updates Android vectors, SVGs and
   deterministic PNG exports. Otherwise report the regeneration needed. Do not
   hand-edit generated Android path data independently.
3. Verify adaptive icons fit the 66 dp safe circle, retain a monochrome vector
   layer and work on black launcher background. Check notification icons are
   simple 24 dp single-color silhouettes; Stealth Mode uses the neutral
   private glyph.
4. Use `BrandMark` for in-app marks on a contrasting tile so light, dark and
   OLED themes remain legible. Keep meaningful content descriptions aligned
   with the flavor app name; decorative marks use null.
5. Update the human manual (`branding/guidelines.md`), design-system docs and
   `branding/licenses/provenance.md` for new resources. Preserve copyright and
   license headers. Do not copy third-party icons or trademarks without exact
   attribution and compatible license.
6. Run relevant installed static checks after each change using
   [static analysis](../static-analysis/SKILL.md): `ktlint`, `clang-format
   --dry-run --Werror`, `ruff check`, `ruff format --check`, `shfmt -d`,
   `shellcheck`, `yamllint`, `actionlint`, `zizmor --offline`,
   `check-i18n.py`, `check-anonymity-boundaries.py`,
   `validate-agent-knowledge.py --scope worktree` and `git diff --check`.
   Record unavailable tools; never build or run tests locally.

## Restrictions

- Never change package IDs, app names, signing identities, version numbers or
  wallet logic for branding. Preserve Android 10 (API 29), both ARM ABIs,
  Kotlin/Compose and the existing dependency versions unless separately
  authorized.
- No remote images, telemetry, trackers, runtime font downloads, Google Play
  Services or claims of absolute anonymity/security.
- No fabricated screenshots or fake wallet data. Use synthetic previews only.
- Do not weaken `FLAG_SECURE`, secure dialogs, stealth, decoy or duress
  behavior. Static visual resources cannot be verified for launcher masks,
  splash, TalkBack or contrast without authorized device/CI evidence.

## Checks and acceptance

- No missing/duplicate/unreferenced drawable references; shared adaptive XML
  references existing flavor foreground/monochrome resources.
- Light, dark, OLED, monochrome, inverse and small-size variants are coherent;
  mark contrast is legible in `BrandMark` and launcher/splash layers.
- `branding/licenses/provenance.md` records new assets and unresolved
  third-party provenance; existing notices remain intact.
- Documentation links resolve and agent knowledge validation passes.

## Maintenance & Continuous Learning

Keep `branding/guidelines.md`, `branding/README.md`, this skill, the design
system and the Android theme/resources synchronized. Re-run asset generation
and static linters after edits; record unverified runtime/device items in the
validation plan rather than claiming visual verification.
