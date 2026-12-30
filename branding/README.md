# ANONERO brand system

This directory is the human-facing source of truth for the ANONERO visual
identity. It covers the ANONERO project mark, the ANON spending wallet and
the NERO view-only wallet. The artwork is original project artwork under the
Apache License 2.0; see [licenses](licenses/README.md) and
[provenance](licenses/provenance.md).

The complete usage manual is [guidelines.md](guidelines.md). Keep visual
changes aligned with the implementation in `app/src/main/java/dev/uhden/ui/theme`
and the flavor resources under `app/src/dev/uhden/anon` and
`app/src/dev/uhden/nero`.

## Directory map

| Path | Purpose |
| --- | --- |
| `logos/anonero/` | Primary ecosystem mark and wordmark, color and monochrome variants |
| `logos/anon/` | Spending-wallet mark and wordmark |
| `logos/nero/` | View-only-wallet mark and wordmark |
| `icons/adaptive/` | SVG sources for adaptive foreground, background and monochrome layers |
| `icons/monochrome/` | Notification and stealth silhouettes |
| `colors/` | Palette plate and machine-readable color tokens |
| `typography/` | Type specimen and usage guidance |
| `social/` | README banner and GitHub social-preview artwork (SVG and PNG) |
| `release-assets/` | Generic release card and banner artwork |
| `licenses/` | Asset licensing, provenance and third-party notes |

## Regenerating assets

SVG files and Android vector drawables are generated from the geometry in
[`generate_assets.py`](generate_assets.py). PNG derivatives are written only
when `rsvg-convert` is installed; no network access or design application is
required.

```sh
python3 branding/generate_assets.py
```

The generator writes the SVG masters, Android vector layers and deterministic
PNG exports listed in the directory map. Review the resulting SVG/XML before
committing. Do not hand-edit generated path data in Android resources; change
the shared geometry and regenerate.

## Using assets

- Use the ANONERO mark for the project and documentation; use the ANON mark
  only for the spending wallet and the NERO mark only for the view-only wallet.
- Keep the product names uppercase: `ANONERO`, `ANON`, `NERO`.
- Do not add third-party logos, remote image URLs, tracking images, badges that
  imply unverified guarantees or fabricated screenshots.
- On Android, use `BrandMark` for in-app marks, flavor-specific notification
  icons for normal notifications, and `ic_stat_private` in Stealth Mode.
- GitHub social preview upload is a repository-maintainer action; the ready
  image is [social/social-preview.png](social/social-preview.png). This
  repository does not change remote GitHub settings automatically.

## Related human and implementation references

- [Visual guidelines](guidelines.md)
- [Design system](../docs/architecture/design-system.md)
- [Android release signing and verification](../docs/android-release-signing.md)
- [README](../README.md)
