# ANONERO visual identity guidelines

## 1. Brand idea

ANONERO is an independent, free and open-source Monero wallet for Android.
The visual identity expresses anonymity, privacy, security, self-custody and
financial sovereignty without promises of absolute anonymity. It is sober,
geometric and technical: a dark field, a precise portal frame and one warm
orange accent. There are no speculative charts, coin symbols, locks or shields
as brand substitutes and no borrowed third-party marks.

The shared phrase for external communication is **Anonymity by Design**.
It describes design intent, not a guarantee. Do not use absolute claims such
as “untraceable”, “anonymous guaranteed” or “unhackable”.

## 2. Brand architecture

| Identity | Role | Mark | Product names |
| --- | --- | --- | --- |
| **ANONERO** | Project, documentation and ecosystem | Split portal frame with two opposing chevrons and central node | `ANONERO` |
| **ANON** | Spending wallet with spend keys and signing/broadcast capability | Portal frame with angular `A` glyph | `ANON` |
| **NERO** | View-only wallet that can prepare unsigned payments | Portal frame with angular `N` glyph | `NERO` |

ANON and NERO share the same geometry, proportions, typography and palette.
They differ by glyph, not only by color, so they remain distinguishable in
monochrome and at small sizes. Do not describe NERO as signing or broadcasting
a payment. Do not describe ANONERO as affiliated with or endorsed by Monero,
Tor, Android or the original Monero wallet project.

## 3. Logo system

Master files live in `branding/logos/`. Use SVG for documentation and media;
use the generated Android vectors for the apps.

| Variant | Light background | Dark background | Monochrome |
| --- | --- | --- | --- |
| ANONERO | `anonero-mark.svg`, `anonero-horizontal-light.svg`, `anonero-vertical-light.svg` | `anonero-mark-inverse.svg`, `anonero-horizontal-dark.svg`, `anonero-vertical-dark.svg` | `anonero-mark-mono.svg`, `anonero-wordmark-mono.svg` |
| ANON | `anon-mark.svg`, `anon-horizontal-light.svg`, `anon-vertical-light.svg` | `anon-mark-inverse.svg`, `anon-horizontal-dark.svg`, `anon-vertical-dark.svg` | `anon-mark-mono.svg`, `anon-wordmark-mono.svg` |
| NERO | `nero-mark.svg`, `nero-horizontal-light.svg`, `nero-vertical-light.svg` | `nero-mark-inverse.svg`, `nero-horizontal-dark.svg`, `nero-vertical-dark.svg` | `nero-mark-mono.svg`, `nero-wordmark-mono.svg` |

The app-icon variants on a rounded opaque black tile are `*-mark-app.svg` and
`*-mark-app.png`.

### Construction and clearance

- Mark canvas: 108 × 108 units with rounded-square portal arcs (stroke 4) and
  the inner glyph (stroke 4.5); the outer frame occupies the central area.
- Wordmarks use a monoline geometric alphabet with stroke 6. Keep the mark
  height and wordmark cap height aligned; do not stretch, shear, rotate or
  outline the wordmark.
- Clear space: at least the width of the portal frame stroke times three on
  every side. Backgrounds should be neutral black, near-black or white; use
  the inverse variant on dark surfaces.
- Minimum sizes: horizontal logo 160 px wide; mark 24 px for app surfaces and
  48 px for documentation. Below 24 px use the notification silhouette.
- App icons keep artwork inside the 66 dp adaptive safe circle. Do not place
  text inside the launcher foreground.

### Incorrect use

- Recoloring the ANONERO orange to unauthorized brand colors or using red/
  error colors for ordinary branding.
- Putting the white mark directly on a white surface without a black tile.
- Combining the mark with a lock, shield, Monero coin or third-party logo.
- Using the ANON glyph for NERO notifications or the NERO glyph for ANON.
- Adding shadows, bevels, gradients, stickers or speculative price graphics.
- Using the logo to imply official affiliation or endorsement.

## 4. Color system

`branding/colors/tokens.json` and `branding/colors/palette.svg` describe the
shared base. Android maps the tokens into Material 3 schemes in
`app/src/main/java/dev/uhden/ui/theme/Theme.kt` and `Color.kt`.

| Token | Value | Use |
| --- | --- | --- |
| Brand Orange | `#FF6601` | Primary action, progress, active navigation in dark/OLED |
| Deep Orange | `#B34700` | Light-theme primary with AA text contrast on white |
| Brand Ink | `#101012` | Dark surface, documentation backgrounds |
| Brand Black | `#000000` | OLED and launcher/splash background |
| Brand Graphite | `#262628` | Elevated dark surface |
| Brand Muted | `#A1A1AA` | Secondary text on dark surfaces |
| Brand Paper / White | `#F7F7F7` / `#FFFFFF` | Light surfaces |
| Success | `#146C38` light / `#81DDA1` dark | Success state paired with text/icon |
| Warning | `#8A5A00` light / `#FFD08A` dark | Warning state paired with text/icon |
| Information | `#1D5F8A` light / `#9ED3FF` dark | Informational state paired with text/icon |
| Error | `#C62828` light / `#FF8A80` dark | Error state paired with text/icon |

Requirements:

- Keep the default project palette as the identity. Dynamic color is an
  optional API 31+ parameter and must not override pure-black OLED surfaces.
- High-contrast schemes strengthen Material text and outline pairs in light
  and dark modes; OLED remains pure black and semantic wallet roles stay
  paired with their matching foregrounds. Never rely on color alone to
  communicate security, errors, warnings or ANON/NERO differences.
- QR codes remain black on white with a four-module quiet zone.
- Camera overlays require a strong scrim or outlined markers over arbitrary
  video; verify contrast on device.

## 5. Typography

The bundled **Roboto Mono** family (weights Light, Regular, Medium, SemiBold
and Bold) is distributed under Apache-2.0. Use it for brand display headings,
amounts, addresses, identifiers, PIN digits and technical values. Use the
platform sans-serif fallback for prose across English, Spanish, Russian and
Simplified Chinese; the app loads no remote fonts at runtime.

| Role | Family | Usage |
| --- | --- | --- |
| Display / Headline | Roboto Mono | Brand headers and major screen titles |
| Title / Body / Label | Platform fallback | Prose, controls and dialogs |
| Amounts / identifiers | Roboto Mono, `tnum` where available | Balances, fees, heights, addresses, signatures |

Keep all 15 Material 3 roles defined in `Type.kt`. Use `WalletType.amount`,
`WalletType.identifier` and `WalletType.numeric` rather than ad hoc font
changes. Verify large fonts (200%), long translations and CJK/Russian fallback
on device. `branding/typography/type-specimen.svg` shows the hierarchy.

## 6. Iconography

- Prefer Material Icons/Symbols available through the existing dependency and
  the project's `AnonIcons` for product-specific controls.
- Use one visual weight per context; avoid mixing filled and stroked symbols
  in the same navigation group. Keep 24 dp grid geometry, consistent corner
  treatment and localized content descriptions for actionable icons.
- Do not introduce third-party brand logos for Tor, I2P, VPN or Monero. Use
  neutral descriptive symbols or plain text labels.
- Review `AnonIcons.kt` provenance before redistribution: some existing paths
  match third-party icon libraries and require upstream notices or original
  replacement. Do not add new copied icon paths under a project-only header.
- Notification icons are 24 dp single-color silhouettes. ANON and NERO use
  their respective glyphs; Stealth Mode deliberately swaps the small icon to
  the neutral private diamond. Launcher identity remains static per package.

## 7. Material 3 Expressive and adaptive behavior

The app uses the Material 3 APIs available from the pinned Compose BOM.
Centralized roles live in `Theme.kt` (`ColorScheme`, `Typography`, `Shapes`),
`Color.kt` (`WalletColors`), `Type.kt` (`WalletType`), `Shape.kt`
(`BrandShapes`), `WalletLayout.kt` (`WalletLayout`) and `WalletMotion.kt`
(`WalletMotion`).

- Use expressive shape roles (`BrandShapes.button`, `card`, `dialog`, `pill`)
  for new surfaces while keeping familiar Material 3 control semantics.
- Keep navigation, actions and confirmation data inside the readable width;
  use adaptive columns only where content remains readable and wallet work is
  never replayed on resize.
- Motion tokens honor Compose's system duration scale. Do not add decorative
  motion that delays security states, QR exchange or unlock feedback.
- Splash uses the flavor splash mark on an opaque black background, with no
  wallet/profile text or animated identity. Launcher identity is static per
  package; normal notification icons use the product glyph while Stealth Mode
  uses a neutral private glyph. Neither varies by wallet/profile, and Stealth
  Mode does not hide package identity.

## 8. Accessibility and privacy

- Target WCAG 2.2 AA contrast for text (4.5:1 normal, 3:1 large) and non-text
  states (3:1). Static token checks do not replace device rendering.
- Pair color with text, icons or shape; use live regions for errors and keep
  hidden-amount semantics.
- `FLAG_SECURE`, secure dialogs, notification redaction, decoy isolation and
  duress behavior are security controls. Branding must not weaken them.
- Do not put balances, profile names, seeds, addresses or network endpoints in
  icons, marketing images, previews, notification channels or splash assets.
- Physical device checks are required for launcher masks, themed icons, splash
  transitions, notification rendering, light/dark/OLED and large fonts.

## 9. Social and release assets

- `branding/social/anonero-banner.svg` / `.png`: README header and docs.
- `branding/social/social-preview.svg` / `.png`: 1280 × 640 GitHub social
  preview source. Uploading to GitHub repository settings is a maintainer
  action and requires explicit authorization outside this repository.
- `branding/release-assets/`: generic release card/banner; keep release notes
  factual and link to verified release records.
- Prefer SVG in Markdown; include PNG only when a destination requires it.
  Never use remote-hosted images or badges that track readers.

## 10. Licensing and contribution checks

New artwork in this directory is original project artwork under Apache-2.0.
See [licenses/provenance.md](licenses/provenance.md). Preserve copyright and
license headers, record the source SVG and generation command, and do not
introduce third-party marks or copied paths without compatible licensing and
complete attribution. Update this manual, the Android theme resources,
`branding/licenses/provenance.md`, the design-system page and the branding
skill whenever the system changes.
