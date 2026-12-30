#!/usr/bin/env python3
#
# Copyright (c) 2026, David Uhden Collado
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
"""Generate original ANONERO brand SVG masters and optional raster exports.

The geometry is defined once here so every mark, wordmark, social card and
Android adaptive layer remains aligned. PNG exports require rsvg-convert; SVG
masters have no build-time dependency.
"""

from __future__ import annotations

import hashlib
import shutil
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent
ORANGE = "#FF6601"
DARK_ORANGE = "#B34700"
INK = "#101012"
BLACK = "#000000"
WHITE = "#FFFFFF"
MUTED = "#A1A1AA"
SURFACE = "#17171A"

HEADER = """<!--
  Copyright (c) 2026, David Uhden Collado
  Original ANONERO brand artwork; Apache License 2.0.
  See branding/guidelines.md and branding/licenses/provenance.md.
-->
"""

LETTERS: dict[str, tuple[int, list[str]]] = {
    "A": (36, ["M0 56 L18 0 L36 56", "M8 38 H28"]),
    "N": (36, ["M0 56 V0 L36 56 V0"]),
    "O": (36, ["M18 0 C6 0 0 10 0 28 C0 46 6 56 18 56 C30 56 36 46 36 28 C36 10 30 0 18 0 Z"]),
    "E": (30, ["M30 0 H0 V56 H30", "M0 28 H24"]),
    "R": (34, ["M0 56 V0 H20 C30 0 34 6 34 15 C34 24 30 30 20 30 H0", "M20 30 L34 56"]),
}


def word_paths(word: str, x: float, y: float, scale: float, color: str, stroke: float = 6) -> str:
    offset = 0.0
    parts = [
        f'<g transform="translate({x:g} {y:g}) scale({scale:g})" '
        f'fill="none" stroke="{color}" stroke-width="{stroke:g}" '
        f'stroke-linecap="round" stroke-linejoin="round">'
    ]
    for char in word:
        width, paths = LETTERS[char]
        for path in paths:
            parts.append(f'<path transform="translate({offset:g} 0)" d="{path}"/>')
        offset += width + 12
    parts.append("</g>")
    return "\n".join(parts)


def word_width(word: str) -> float:
    return sum(LETTERS[char][0] for char in word) + 12 * (len(word) - 1)


def mark_paths(glyph: str, frame: str, ink: str) -> str:
    """Return the shared portal frame and the product glyph on a 108 canvas."""
    paths = [
        '<g fill="none" stroke-linecap="round" stroke-linejoin="round">',
        f'<path d="M40 31 H68 Q77 31 77 40 V68" stroke="{frame}" stroke-width="4"/>',
        f'<path d="M68 77 H40 Q31 77 31 68 V40" stroke="{frame}" stroke-width="4"/>',
    ]
    if glyph == "anonero":
        paths.extend(
            [
                f'<path d="M42 49 L54 37 L66 49" stroke="{ink}" stroke-width="4.5"/>',
                f'<path d="M42 59 L54 71 L66 59" stroke="{ink}" stroke-width="4.5"/>',
                f'<path d="M54 51 L57 54 L54 57 L51 54 Z" fill="{ink}" stroke="none"/>',
            ]
        )
    elif glyph == "anon":
        paths.append(
            f'<path d="M42 66 L54 39 L66 66 M47 58 H61" stroke="{ink}" stroke-width="4.5"/>'
        )
    elif glyph == "nero":
        paths.append(f'<path d="M42 66 V40 L66 66 V40" stroke="{ink}" stroke-width="4.5"/>')
    else:
        raise ValueError(f"Unknown glyph: {glyph}")
    paths.append("</g>")
    return "\n".join(paths)


def mark_svg(
    glyph: str,
    frame: str,
    ink: str,
    *,
    background: str | None = None,
    size: int = 128,
    title: str,
) -> str:
    bg = f'<rect width="108" height="108" rx="24" fill="{background}"/>\n' if background else ""
    return (
        f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}'
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" '
        f'viewBox="0 0 108 108" role="img" aria-label="{title}">\n'
        f"<title>{title}</title>\n{bg}{mark_paths(glyph, frame, ink)}\n</svg>\n"
    )


def horizontal_svg(glyph: str, word: str, *, dark: bool, brand: bool) -> str:
    frame = ORANGE
    ink = WHITE if dark else INK
    width = 136 + word_width(word) + 20
    height = 128
    return (
        f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}'
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" '
        f'viewBox="0 0 {width} {height}" role="img" aria-label="{word}">\n'
        f"<title>{word} horizontal logo</title>\n"
        f'<g transform="translate(10 10)">{mark_paths(glyph, frame, ink)}</g>\n'
        f"{word_paths(word, 136, 36, 1, ink)}\n</svg>\n"
    )


def vertical_svg(glyph: str, word: str, *, dark: bool) -> str:
    frame = ORANGE
    ink = WHITE if dark else INK
    width = max(180, int(word_width(word)) + 40)
    x = (width - word_width(word)) / 2
    return (
        f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}'
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="220" '
        f'viewBox="0 0 {width} 220" role="img" aria-label="{word}">\n'
        f"<title>{word} vertical logo</title>\n"
        f'<g transform="translate({(width - 108) / 2:g} 8)">{mark_paths(glyph, frame, ink)}</g>\n'
        f"{word_paths(word, x, 146, 1, ink)}\n</svg>\n"
    )


def banner_svg(width: int, height: int, *, title: str, subtitle: str, compact: bool = False) -> str:
    mark_x = 72
    text_x = 220
    # Keep the mark optically centered against the full text column and leave
    # clear air below the wordmark before the subtitle and role line.
    mark_y = 106 if compact else 92
    word_y = 88 if compact else 110
    subtitle_y = 194 if compact else 212
    role_y = 232 if compact else 252
    return f"""<?xml version="1.0" encoding="UTF-8"?>
{HEADER}<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}" role="img" aria-label="ANONERO">
<title>{title}</title>
<rect width="{width}" height="{height}" fill="{INK}"/>
<g opacity="0.18" stroke="{ORANGE}" stroke-width="1" fill="none">
<path d="M0 {height - 64} H{width}"/><path d="M{width - 180} 0 V{height}"/>
<path d="M24 {height - 24} H{width - 24}"/>
</g>
<g transform="translate({mark_x} {mark_y})">{mark_paths("anonero", ORANGE, WHITE)}</g>
{word_paths("ANONERO", text_x, word_y, 1.05, WHITE)}
<text x="{text_x}" y="{subtitle_y}" fill="{MUTED}" font-family="sans-serif" font-size="{20 if compact else 24}" letter-spacing="2">{subtitle}</text>
<text x="{text_x}" y="{role_y}" fill="{ORANGE}" font-family="sans-serif" font-size="{16 if compact else 18}" letter-spacing="3">ANON · SPENDING WALLET     NERO · VIEW-ONLY WALLET</text>
</svg>
"""


def social_svg() -> str:
    width, height = 1280, 640
    return f"""<?xml version="1.0" encoding="UTF-8"?>
{HEADER}<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}" role="img" aria-label="ANONERO social preview">
<title>ANONERO — privacy-first Monero wallet for Android</title>
<rect width="1280" height="640" fill="{INK}"/>
<g opacity="0.2" stroke="{ORANGE}" stroke-width="1" fill="none">
<path d="M0 520 H1280"/><path d="M980 0 V640"/><path d="M1020 0 V640"/>
<path d="M980 520 L1020 560 M1020 520 L980 560"/>
</g>
<g transform="translate(96 112) scale(1.55)">{mark_paths("anonero", ORANGE, WHITE)}</g>
{word_paths("ANONERO", 300, 150, 1.85, WHITE)}
<text x="304" y="310" fill="{ORANGE}" font-family="sans-serif" font-size="25" letter-spacing="5">ANONYMITY BY DESIGN</text>
<text x="304" y="360" fill="{MUTED}" font-family="sans-serif" font-size="21" letter-spacing="1">Independent open-source Monero wallet for Android</text>
<text x="304" y="394" fill="{MUTED}" font-family="sans-serif" font-size="21" letter-spacing="1">Self-custody · Embedded Tor · Android 10+ · ARM</text>
<g font-family="sans-serif" font-size="22" letter-spacing="3">
<rect x="304" y="454" width="292" height="64" rx="18" fill="none" stroke="{ORANGE}" stroke-width="1.5"/>
<text x="330" y="493" fill="{WHITE}">ANON · SPENDING</text>
<rect x="618" y="454" width="292" height="64" rx="18" fill="none" stroke="{MUTED}" stroke-width="1.5"/>
<text x="642" y="493" fill="{WHITE}">NERO · VIEW-ONLY</text>
</g>
<circle cx="1102" cy="516" r="30" fill="none" stroke="{ORANGE}" stroke-width="2"/>
<circle cx="1102" cy="516" r="8" fill="{ORANGE}"/>
</svg>
"""


def release_banner_svg() -> str:
    return banner_svg(
        1280,
        320,
        title="ANONERO release banner",
        subtitle="FREE AND OPEN SOURCE · MONERO · ANDROID · TOR",
        compact=True,
    )


def main() -> None:
    files: dict[Path, str] = {}
    # Primary ANONERO marks.
    files[ROOT / "logos/anonero/anonero-mark.svg"] = mark_svg(
        "anonero", ORANGE, INK, title="ANONERO mark on light backgrounds"
    )
    files[ROOT / "logos/anonero/anonero-mark-inverse.svg"] = mark_svg(
        "anonero", ORANGE, WHITE, title="ANONERO mark on dark backgrounds"
    )
    files[ROOT / "logos/anonero/anonero-mark-mono.svg"] = mark_svg(
        "anonero", WHITE, WHITE, title="ANONERO monochrome mark"
    )
    files[ROOT / "logos/anonero/anonero-mark-app.svg"] = mark_svg(
        "anonero", ORANGE, WHITE, background=BLACK, title="ANONERO app icon"
    )
    files[ROOT / "logos/anonero/anonero-horizontal-light.svg"] = horizontal_svg(
        "anonero", "ANONERO", dark=False, brand=True
    )
    files[ROOT / "logos/anonero/anonero-horizontal-dark.svg"] = horizontal_svg(
        "anonero", "ANONERO", dark=True, brand=True
    )
    files[ROOT / "logos/anonero/anonero-vertical-light.svg"] = vertical_svg(
        "anonero", "ANONERO", dark=False
    )
    files[ROOT / "logos/anonero/anonero-vertical-dark.svg"] = vertical_svg(
        "anonero", "ANONERO", dark=True
    )
    files[ROOT / "logos/anonero/anonero-wordmark-mono.svg"] = (
        f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}'
        f'<svg xmlns="http://www.w3.org/2000/svg" width="340" height="80" viewBox="0 0 340 80">'
        f"<title>ANONERO monochrome wordmark</title>{word_paths('ANONERO', 12, 12, 1, WHITE)}</svg>\n"
    )
    # App marks and wordmarks.
    for glyph, word in (("anon", "ANON"), ("nero", "NERO")):
        base = ROOT / f"logos/{glyph}"
        files[base / f"{glyph}-mark.svg"] = mark_svg(
            glyph, ORANGE, INK, title=f"{word} mark on light backgrounds"
        )
        files[base / f"{glyph}-mark-inverse.svg"] = mark_svg(
            glyph, ORANGE, WHITE, title=f"{word} mark on dark backgrounds"
        )
        files[base / f"{glyph}-mark-mono.svg"] = mark_svg(
            glyph, WHITE, WHITE, title=f"{word} monochrome mark"
        )
        files[base / f"{glyph}-mark-app.svg"] = mark_svg(
            glyph, ORANGE, WHITE, background=BLACK, title=f"{word} app icon"
        )
        files[base / f"{glyph}-horizontal-light.svg"] = horizontal_svg(
            glyph, word, dark=False, brand=False
        )
        files[base / f"{glyph}-horizontal-dark.svg"] = horizontal_svg(
            glyph, word, dark=True, brand=False
        )
        files[base / f"{glyph}-vertical-light.svg"] = vertical_svg(glyph, word, dark=False)
        files[base / f"{glyph}-vertical-dark.svg"] = vertical_svg(glyph, word, dark=True)
        files[base / f"{glyph}-wordmark-mono.svg"] = (
            f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}'
            f'<svg xmlns="http://www.w3.org/2000/svg" width="{int(word_width(word)) + 24}" height="80" '
            f'viewBox="0 0 {int(word_width(word)) + 24} 80"><title>{word} monochrome wordmark</title>'
            f"{word_paths(word, 12, 12, 1, WHITE)}</svg>\n"
        )
    # Adaptive icon master layers (SVG source mirrors Android Vector Drawable geometry).
    for glyph in ("anon", "nero"):
        files[ROOT / f"icons/adaptive/{glyph}-foreground.svg"] = mark_svg(
            glyph, ORANGE, WHITE, title=f"{glyph.upper()} adaptive foreground"
        )
        files[ROOT / f"icons/adaptive/{glyph}-monochrome.svg"] = mark_svg(
            glyph, WHITE, WHITE, title=f"{glyph.upper()} monochrome layer"
        )
    files[ROOT / "icons/adaptive/background.svg"] = (
        f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}'
        f'<svg xmlns="http://www.w3.org/2000/svg" width="108" height="108" viewBox="0 0 108 108">'
        f'<title>Adaptive icon background</title><rect width="108" height="108" fill="{BLACK}"/></svg>\n'
    )
    stat_paths = {
        "anon": "M5 19 L12 5 L19 19 M8 15 H16",
        "nero": "M6 19 V5 L18 19 V5",
    }
    for glyph, stat_path in stat_paths.items():
        files[ROOT / f"icons/monochrome/{glyph}-stat.svg"] = (
            f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}'
            f'<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24" role="img" '
            f'aria-label="{glyph.upper()} notification glyph">'
            f"<title>{glyph.upper()} notification glyph</title>"
            f'<path d="{stat_path}" fill="none" stroke="{WHITE}" stroke-width="2.2" '
            f'stroke-linecap="round" stroke-linejoin="round"/></svg>\n'
        )
    files[ROOT / "icons/monochrome/private-stat.svg"] = (
        f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}'
        f'<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24">'
        f"<title>Neutral stealth notification glyph</title>"
        f'<path d="M12 4 L20 12 L12 20 L4 12 Z" fill="none" stroke="{WHITE}" stroke-width="2.5" stroke-linejoin="round"/>'
        f'<path d="M12 10.2 L15 12 L12 13.8 L9 12 Z" fill="{WHITE}"/></svg>\n'
    )
    # Social and release assets.
    files[ROOT / "social/anonero-banner.svg"] = banner_svg(
        1280,
        320,
        title="ANONERO banner",
        subtitle="ANONYMITY BY DESIGN · MONERO · ANDROID · TOR",
        compact=True,
    )
    files[ROOT / "social/social-preview.svg"] = social_svg()
    files[ROOT / "release-assets/anonero-release-banner.svg"] = release_banner_svg()
    files[ROOT / "release-assets/anonero-release-card.svg"] = social_svg()
    # Palette and typography plates.
    swatches = [
        ("Brand Orange", ORANGE),
        ("Deep Orange", DARK_ORANGE),
        ("Ink", INK),
        ("Graphite", "#262628"),
        ("Muted", "#A1A1AA"),
        ("Paper", "#F7F7F7"),
        ("White", WHITE),
        ("Success", "#146C38"),
        ("Warning", "#8A5A00"),
        ("Information", "#1D5F8A"),
        ("Error", "#C62828"),
    ]
    palette_svg = [
        f'<?xml version="1.0" encoding="UTF-8"?>\n{HEADER}',
        '<svg xmlns="http://www.w3.org/2000/svg" width="960" height="320" viewBox="0 0 960 320">',
        f'<title>ANONERO color tokens</title><rect width="960" height="320" fill="{INK}"/>',
    ]
    for i, (name, color) in enumerate(swatches):
        col = i % 6
        row = i // 6
        x = 32 + col * 148
        y = 32 + row * 136
        palette_svg.extend(
            [
                f'<rect x="{x}" y="{y}" width="128" height="76" rx="14" fill="{color}" stroke="{MUTED}" stroke-width="1"/>',
                f'<text x="{x}" y="{y + 98}" fill="{WHITE}" font-family="sans-serif" font-size="13">{name}</text>',
                f'<text x="{x}" y="{y + 116}" fill="{MUTED}" font-family="monospace" font-size="11">{color}</text>',
            ]
        )
    palette_svg.append("</svg>\n")
    files[ROOT / "colors/palette.svg"] = "\n".join(palette_svg)
    files[ROOT / "colors/tokens.json"] = (
        "{\n"
        f'  "brand": {{"orange": "{ORANGE}", "darkOrange": "{DARK_ORANGE}", "black": "{BLACK}", "ink": "{INK}"}},\n'
        '  "semantic": {"success": "#146C38", "warning": "#8A5A00", "information": "#1D5F8A", "error": "#C62828"},\n'
        '  "surfaces": {"light": "#FFFFFF", "paper": "#F7F7F7", "dark": "#101012", "oled": "#000000"},\n'
        '  "identity": {"anon": "spending wallet · A glyph", "nero": "view-only wallet · N glyph", "anonero": "ecosystem · dual-chevron portal"}\n'
        "}\n"
    )
    type_svg = f"""<?xml version="1.0" encoding="UTF-8"?>
{HEADER}<svg xmlns="http://www.w3.org/2000/svg" width="960" height="360" viewBox="0 0 960 360" role="img" aria-label="ANONERO typography">
<title>ANONERO typography specimen</title>
<rect width="960" height="360" fill="{INK}"/>
<text x="40" y="62" fill="{WHITE}" font-family="sans-serif" font-size="28" font-weight="600">ANONERO Typography</text>
<text x="40" y="104" fill="{ORANGE}" font-family="monospace" font-size="20">Display / Headline · Roboto Mono</text>
<text x="40" y="148" fill="{WHITE}" font-family="sans-serif" font-size="20">Body and interface prose use the platform sans-serif fallback.</text>
<text x="40" y="184" fill="{MUTED}" font-family="sans-serif" font-size="16">Localized copy: English · Español · Русский · 简体中文</text>
<text x="40" y="240" fill="{ORANGE}" font-family="monospace" font-size="20">1,234.56789012 XMR</text>
<text x="40" y="280" fill="{WHITE}" font-family="monospace" font-size="16">4A1f...7c2D  ·  height 3,456,789  ·  fee 0.00001234</text>
<text x="40" y="324" fill="{MUTED}" font-family="sans-serif" font-size="14">Numeric identifiers use tabular figures where available; no remote fonts are loaded at runtime.</text>
</svg>
"""
    files[ROOT / "typography/type-specimen.svg"] = type_svg
    files[ROOT / "licenses/README.md"] = (
        "# Brand asset licensing\n\n"
        "New artwork under `branding/` is original project artwork by David Uhden\n"
        "Collado and is distributed under the repository's Apache License 2.0. Keep\n"
        "the copyright header in SVG and Android resource files.\n\n"
        "See [provenance](provenance.md) for per-asset records, prior artwork, fonts\n"
        "and third-party icon references. Do not add third-party logos or copied\n"
        "icon paths without their license and attribution.\n"
    )
    # Android Vector Drawable derivatives. Keep these in sync with the SVG masters
    # by regenerating through this script rather than editing path data by hand.
    app_flavors = ROOT.parent / "app/src/dev/uhden"

    def vector_paths(glyph: str, frame: str, ink: str, stroke: float = 4.0) -> list[str]:
        def path(data: str, color: str, width: float = stroke) -> str:
            return (
                f'    <path android:pathData="{data}" android:fillColor="@android:color/transparent" '
                f'android:strokeColor="{color}" android:strokeWidth="{width:g}" '
                f'android:strokeLineCap="round" android:strokeLineJoin="round"/>'
            )

        result = [
            path("M40 31 H68 Q77 31 77 40 V68", frame),
            path("M68 77 H40 Q31 77 31 68 V40", frame),
        ]
        if glyph == "anonero":
            result.extend(
                [
                    path("M42 49 L54 37 L66 49", ink, 4.5),
                    path("M42 59 L54 71 L66 59", ink, 4.5),
                    '    <path android:pathData="M54 51 L57 54 L54 57 L51 54 Z" android:fillColor="'
                    + ink
                    + '"/>',
                ]
            )
        elif glyph == "anon":
            result.append(path("M42 66 L54 39 L66 66 M47 58 H61", ink, 4.5))
        else:
            result.append(path("M42 66 V40 L66 66 V40", ink, 4.5))
        return result

    header_xml = """<?xml version="1.0" encoding="utf-8"?>
<!--
  Copyright (c) 2026, David Uhden Collado
  Original ANONERO brand artwork; Apache License 2.0. Generated from
  branding/generate_assets.py; do not edit paths independently.
-->
"""
    for flavor, glyph in (("anon", "anon"), ("nero", "nero")):
        drawable = app_flavors / flavor / "res/drawable"
        drawable.mkdir(parents=True, exist_ok=True)
        for name, frame, ink, size_dp in (
            ("ic_launcher_foreground", ORANGE, WHITE, 108),
            ("ic_launcher_monochrome", WHITE, WHITE, 108),
            ("ic_brand_mark", WHITE, WHITE, 64),
        ):
            content = (
                header_xml + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
                f'    android:width="{size_dp}dp" android:height="{size_dp}dp"\n'
                '    android:viewportWidth="108" android:viewportHeight="108">\n'
                + "\n".join(vector_paths(glyph, frame, ink))
                + "\n</vector>\n"
            )
            files[drawable / f"{name}.xml"] = content
        splash = (
            header_xml
            + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            + '    android:width="288dp" android:height="288dp"\n'
            + '    android:viewportWidth="288" android:viewportHeight="288">\n'
            + '  <group android:scaleX="1.7" android:scaleY="1.7" android:translateX="52.2" android:translateY="52.2">\n'
            + "\n".join("  " + line for line in vector_paths(glyph, ORANGE, WHITE))
            + "\n  </group>\n</vector>\n"
        )
        files[drawable / "ic_splash_mark.xml"] = splash
        stat_data = "M5 19 L12 5 L19 19 M8 15 H16" if glyph == "anon" else "M6 19 V5 L18 19 V5"
        files[drawable / "ic_stat_notify.xml"] = (
            header_xml
            + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            + '    android:width="24dp" android:height="24dp"\n'
            + '    android:viewportWidth="24" android:viewportHeight="24">\n'
            + f'  <path android:pathData="{stat_data}" android:fillColor="@android:color/transparent" '
            + 'android:strokeColor="#FFFFFFFF" android:strokeWidth="2.2"\n'
            + '      android:strokeLineCap="round" android:strokeLineJoin="round"/>\n'
            + "</vector>\n"
        )
    files[ROOT.parent / "app/src/main/res/drawable/ic_stat_private.xml"] = (
        header_xml
        + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        + '    android:width="24dp" android:height="24dp"\n'
        + '    android:viewportWidth="24" android:viewportHeight="24">\n'
        + '  <path android:pathData="M12 4 L20 12 L12 20 L4 12 Z" '
        + 'android:fillColor="@android:color/transparent" android:strokeColor="#FFFFFFFF" '
        + 'android:strokeWidth="2.5" android:strokeLineJoin="round"/>\n'
        + '  <path android:pathData="M12 10.2 L15 12 L12 13.8 L9 12 Z" android:fillColor="#FFFFFFFF"/>\n'
        + "</vector>\n"
    )
    for path, content in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
    print(f"Wrote {len(files)} brand source files")
    # Raster exports are optional and deterministic when rsvg-convert is installed.
    if shutil.which("rsvg-convert"):
        png_jobs = [
            ("social/anonero-banner.svg", "social/anonero-banner.png", "1280x320"),
            ("social/social-preview.svg", "social/social-preview.png", "1280x640"),
            (
                "release-assets/anonero-release-banner.svg",
                "release-assets/anonero-release-banner.png",
                "1280x320",
            ),
            ("logos/anonero/anonero-mark-app.svg", "logos/anonero/anonero-mark-app.png", "512x512"),
            ("logos/anon/anon-mark-app.svg", "logos/anon/anon-mark-app.png", "512x512"),
            ("logos/nero/nero-mark-app.svg", "logos/nero/nero-mark-app.png", "512x512"),
            ("colors/palette.svg", "colors/palette.png", "960x320"),
            ("typography/type-specimen.svg", "typography/type-specimen.png", "960x360"),
            ("icons/adaptive/anon-foreground.svg", "icons/adaptive/anon-foreground.png", "432x432"),
            ("icons/adaptive/nero-foreground.svg", "icons/adaptive/nero-foreground.png", "432x432"),
        ]
        for source, target, size in png_jobs:
            subprocess.run(
                [
                    "rsvg-convert",
                    "--width",
                    str(size.split("x")[0]),
                    "--height",
                    str(size.split("x")[1]),
                    str(ROOT / source),
                    "-o",
                    str(ROOT / target),
                ],
                check=True,
            )
        manifest_lines = [
            "PNG derivatives generated by branding/generate_assets.py",
            "Tool: rsvg-convert (local system version; regenerate deterministically).",
            "Source SVG -> output PNG | dimensions | SHA-256",
        ]
        for source, target, size in png_jobs:
            digest = hashlib.sha256((ROOT / target).read_bytes()).hexdigest()
            manifest_lines.append(f"{source} -> {target} | {size} | {digest}")
        rsvg_version = subprocess.run(
            ["rsvg-convert", "--version"], check=False, capture_output=True, text=True
        ).stdout.strip()
        manifest_lines.insert(2, f"rsvg-convert: {rsvg_version or 'unknown'}")
        (ROOT / "licenses/png-manifest.txt").write_text(
            "\n".join(manifest_lines) + "\n", encoding="utf-8"
        )
        print(f"Exported {len(png_jobs)} PNG derivatives")
    else:
        print("rsvg-convert not found; SVG masters only")


if __name__ == "__main__":
    main()
