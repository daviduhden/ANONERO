# Brand asset provenance and licensing

## New ANONERO artwork

Unless a file states otherwise, the SVG masters, generated PNG derivatives and
Android vector drawables authored for the 2026 branding refresh are original
ANONERO artwork by David Uhden Collado, licensed under the repository's Apache
License 2.0. SVG files carry the copyright and license header. Android XML
files identify `branding/generate_assets.py` as their generator.

The shared geometry consists of two rounded portal arcs, three product glyphs
(`anonero`: opposing chevrons with a diamond center node; `anon`: angular A;
`nero`: angular N), monoline wordmark paths, a dark/ink/orange palette and
deterministic SVG-to-PNG exports. No third-party logo paths, stock images or
generated images are used. Generated vector drawables name the generator in
their header; the shared adaptive-icon XML files in `app/src/main/res/mipmap-anydpi`
are maintained alongside them.

## Superseded project artwork

Before this refresh, the ANON launcher foreground was a brush wordmark vector
and the NERO launcher foreground was a 432 × 432 PNG; both carried or sat
beside headers naming David Uhden Collado (2026) and r4v3r23 (2022–2026).
Those files and their full history remain in Git history. This refresh
replaces the launcher layers with original geometric vectors recorded here.
The existing project co-attribution remains in source-file headers and Git
history; the root [NOTICE](../../NOTICE) names the upstream Monerujo and
Roboto Mono credits. Do not remove those attributions when redistributing the
project.

The prior `anon_notification.xml`, `ic_anon.xml`, `ic_tor.xml` and NERO
`drawable-nodpi/ic_launcher_foreground.png` were removed/replaced during the
branding refresh. `ic_tor.xml` was unused and resembled a Tor mark without a
recorded license/trademark note; no Tor logo is shipped by this refresh.

## Fonts and third-party visual dependencies

- **Roboto Mono** (bundled `app/src/main/res/font/robotomono_*.ttf`):
  Copyright 2015 The Roboto Mono Project Authors, Apache-2.0; credited in the
  root [NOTICE](../../NOTICE). Do not rename, modify or redistribute the fonts
  without retaining the copyright, license text and any trademark notices.
- **Material Icons / AndroidX**: pulled from `material-icons-extended`,
  Apache-2.0; preserve the dependency notices in release packaging.
- **QR renderer**: `app/src/main/java/dev/uhden/ui/components/qr/QrCodeView.kt`
  cites `com.github.lightsparkdev:compose-qr-code`; verify and record the
  exact upstream adaptation/license notice before redistribution.
- **`AnonIcons.kt`**: several existing paths appear to match Lucide/Heroicons/
  Bootstrap/Material Symbols geometry without per-path notices. Treat this as
  an open licensing audit item: either add exact upstream version/copyright/
  license notices and license texts, or replace the paths with original
  artwork. Do not add new copied icons under a project-only header.

## Rules for future assets

1. Prefer original SVG/Vector Drawable geometry generated from this directory.
2. Keep binary raster provenance in [png-manifest.txt](png-manifest.txt)
   (source SVG, tool/version, dimensions, hash when changed).
3. Do not copy third-party icon paths, logos or screenshots without recording
   project, revision, copyright, license and required notice text.
4. Preserve all existing copyright/license headers and legal notices. Adding
   a new asset never removes an older attribution.
5. Do not use remote images, counters, trackers or analytics in documentation.
6. Remote GitHub social-preview or release publication changes require separate
   maintainer authorization; this directory only prepares local assets.
