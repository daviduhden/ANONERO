#!/usr/bin/env python3
#
# Copyright (c) 2026, David Uhden Collado
# Copyright (c) 2022-2026, r4v3r23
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

"""Static localization checks for ANONERO.

This script never executes project code. It validates the Android resource
catalogs and cross-references Kotlin resource usage:

* every base string/plural has an entry in each supported locale;
* no locale adds keys that the base does not define;
* no duplicated keys inside one resource configuration;
* format placeholders (%1$s, %2$02d, ...) match the base string;
* each plural defines the quantities its language requires;
* every reference resolves to a shared resource or a verified product label;
* XML is well formed and UTF-8;
* plural quantities and possible untranslated English values;
* a conservative scan for hardcoded user-facing Compose/notification/XML text,
  including multiline and interpolated prose literals.

Run from the repository root: python3 scripts/check-i18n.py
"""

from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"


def string_catalogs(directory: Path) -> list[Path]:
    # Keep the primary catalog mandatory; discover feature catalogs in every locale
    # so a new resource file cannot evade parity/placeholder/reference checks.
    primary = directory / "strings.xml"
    return [primary, *sorted(path for path in directory.glob("strings*.xml") if path != primary)]


BASE_FILES = string_catalogs(RES / "values")
LOCALES = {
    "es-ES": string_catalogs(RES / "values-es-rES"),
    "ru-RU": string_catalogs(RES / "values-ru-rRU"),
    "zh-Hans": string_catalogs(RES / "values-b+zh+Hans"),
}
BASE_QUANTITIES = {"one", "other"}
REQUIRED_QUANTITIES = {
    "es-ES": {"one", "many", "other"},
    "ru-RU": {"one", "few", "many", "other"},
    "zh-Hans": {"other"},
}
# Locales whose value is intentionally identical to the English base: proper
# names, endonyms, URLs, and pure format strings. Keep this list narrow.
_ALL_LOCALES = {"es-ES", "ru-RU", "zh-Hans"}
UNTRANSLATED_ALLOWLIST: dict[str, set[str]] = {
    key: _ALL_LOCALES
    for key in (
        "language_chinese",
        "language_english",
        "language_russian",
        "language_spanish",
        "lws_host_example",
        "network_invizible_i2p",
        "network_invizible_tor",
        "network_i2p",
        "network_lws",
        "network_onion",
        "network_orbot",
        "onion_address_example",
        "polyseed",
        "settings_app_version",
    )
}
UNTRANSLATED_ALLOWLIST.update(
    {
        "network_clearnet": {"es-ES", "ru-RU"},
        "network_status_error": {"es-ES"},
        "total": {"es-ES"},
    }
)
TECHNICAL_WORDS = {
    "ANON",
    "Android",
    "InviZible",
    "Keystore",
    "Monero",
    "Orbot",
    "I2P",
    "LWS",
    "NERO",
    "PIN",
    "RPC",
    "SOCKS5",
    "TLS",
    "Tor",
    "UTF-8",
    "VPN",
    "XMR",
}

PLACEHOLDER = re.compile(r"%(?:\d+\$)?[-#+0,(]*\d*(?:\.\d+)?[bBhHsScCdoxXeEfgGaAtTn]")
NUMBERED_PLACEHOLDER = re.compile(r"%\d+\$")
KOTLIN_UI_PATTERNS = [
    re.compile(r'\bText\(\s*(?:text\s*=\s*)?"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\bText\(\s*[^,()\n]+,\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\btext\s*=\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(
        r'\b(?:contentDescription|stateDescription|onClickLabel|onLongClickLabel)\s*=\s*"((?:[^"\\]|\\.)*)"',
        re.DOTALL,
    ),
    re.compile(r'\btoastState\.show\(\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\bshowSnackbar\(\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\bsetContentTitle\(\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\bsetContentText\(\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\bsetTicker\(\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\bsetSubText\(\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\bsetMessage\(\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(r'\bsetTitle\(\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
    re.compile(
        r'\b(?:title|supporting|placeholder|subtitle|message|label)\s*=\s*"((?:[^"\\]|\\.)*)"',
        re.DOTALL,
    ),
    re.compile(r'\b(?:makeText|Snackbar\.make)\s*\(\s*[^,\n]+,\s*"((?:[^"\\]|\\.)*)"', re.DOTALL),
]
# Reviewed non-localized system metadata values in XML (not in-app UI).
XML_UI_ALLOWLIST = {
    "Keeps the wallet synchronised with the Monero network",
}
XML_UI_PATTERNS = [
    re.compile(
        r'\bandroid:(?:text|hint|contentDescription|title|label|description|value)\s*=\s*"([^"]+)"'
    ),
]
INTERPOLATION = re.compile(r"\$\{[^}]*\}|\$[A-Za-z_][A-Za-z0-9_]*")
PROSE_TOKEN = re.compile(r"[A-Za-z]{2,}")
# Technical literals that are intentionally not translated. Keep this list
# narrow: a value added here is a reviewed exception, not a generic escape.
HARDCODED_ALLOWLIST = {
    "",  # layout placeholder
    "UTF-8",
    "test",
    "Test",
    "lws.example.onion",  # LWS host format example, not UI prose
    "animatedProgress",  # animation labels, not user-visible text
    "wipe-progress",  # animation label, not user-visible text
    "blur-radius",
    "color",
    "error_anim",
}


def fail(message: str) -> None:
    print(f"::error::{message}")


def parse_catalog(paths: list[Path]) -> tuple[dict[str, str], dict[str, list[str]]]:
    # Flatten each plural quantity into a separate key for placeholder checks.
    # Keep the quantity list separately for locale-specific validation.
    strings: dict[str, str] = {}
    plurals: dict[str, list[str]] = {}
    resource_names: set[str] = set()
    for path in paths:
        if not path.is_file():
            raise SystemExit(f"missing resource file: {path}")
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as exc:
            raise SystemExit(f"invalid XML in {path}: {exc}") from exc
        for element in root:
            name = element.get("name")
            if not name:
                continue
            if element.tag == "string":
                if name in resource_names:
                    raise SystemExit(f"duplicate resource '{name}' in {path}")
                resource_names.add(name)
                strings[name] = "".join(element.itertext())
            elif element.tag == "plurals":
                if name in resource_names:
                    raise SystemExit(f"duplicate resource '{name}' in {path}")
                resource_names.add(name)
                quantities = [item.get("quantity", "") for item in element.findall("item")]
                if len(quantities) != len(set(quantities)):
                    raise SystemExit(f"duplicate plural quantity in '{name}' in {path}")
                plurals[name] = quantities
                for item in element.findall("item"):
                    strings[f"{name}[{item.get('quantity')}]"] = "".join(item.itertext())
    return strings, plurals


def non_translatable_names(paths: list[Path]) -> set[str]:
    """Resources marked translatable=false stay in the base catalog only."""
    names: set[str] = set()
    for path in paths:
        root = ET.parse(path).getroot()
        for element in root:
            if element.tag in {"string", "plurals"} and element.get("translatable") == "false":
                name = element.get("name")
                if name:
                    names.add(name)
    return names


def unescape_percent(text: str) -> str:
    """Mask literal %% escapes before scanning for printf placeholders."""
    return text.replace("%%", "")


def placeholders(text: str) -> Counter[str]:
    return Counter(PLACEHOLDER.findall(unescape_percent(text)))


def format_errors(text: str) -> list[str]:
    """Catch format constructs AAPT/Java formatting would reject at runtime."""
    errors: list[str] = []
    unescaped = unescape_percent(text)
    stripped = PLACEHOLDER.sub("", unescaped)
    if "%" in stripped:
        errors.append("stray '%' outside a printf placeholder")
    matches = PLACEHOLDER.findall(unescaped)
    numbered = [bool(re.match(r"%\d+\$", match)) for match in matches]
    if any(numbered) and not all(numbered):
        errors.append("mixes numbered and unnumbered placeholders")
    return errors


def has_prose(value: str) -> bool:
    """True when the literal contains translatable words rather than only placeholders."""
    tokens = PROSE_TOKEN.findall(value)
    return any(token not in TECHNICAL_WORDS for token in tokens)


def hardcoded_ui_literals(source: str) -> list[tuple[int, str]]:
    """Return line/value pairs for hardcoded user-visible literals in Kotlin source."""
    found: list[tuple[int, str]] = []
    seen_positions: set[int] = set()
    for pattern in KOTLIN_UI_PATTERNS:
        for match in pattern.finditer(source):
            position = match.start(1)
            if position in seen_positions:
                continue
            seen_positions.add(position)
            value = match.group(1)
            if value in HARDCODED_ALLOWLIST:
                continue
            # Numbers, separators and interpolation alone are data formatting, not prose.
            prose = INTERPOLATION.sub("", value)
            if not has_prose(prose):
                continue
            line = source.count("\n", 0, position) + 1
            found.append((line, value))
    return found


def resource_xml_literals(path: Path) -> list[tuple[int, str]]:
    errors: list[tuple[int, str]] = []
    text = path.read_text(encoding="utf-8")
    for pattern in XML_UI_PATTERNS:
        for match in pattern.finditer(text):
            value = match.group(1)
            if value.startswith(("@", "?")) or value in XML_UI_ALLOWLIST:
                continue
            if not has_prose(value):
                continue
            line = text.count("\n", 0, match.start(1)) + 1
            errors.append((line, value))
    return errors


def android_escape_errors(path: Path) -> list[str]:
    """AAPT rejects unescaped apostrophes and unknown backslash escapes in string text."""
    errors: list[str] = []
    # Inspect the original XML spelling because XML parsing resolves entity references.
    text = path.read_text(encoding="utf-8")
    element = re.compile(r"<(?:string|item)\b[^>]*>(.*?)</(?:string|item)>", re.DOTALL)
    for match in element.finditer(text):
        body = match.group(1)
        line = text.count("\n", 0, match.start(1)) + 1
        in_quotes = False
        i = 0
        while i < len(body):
            char = body[i]
            if char == "\\":
                nxt = body[i + 1 : i + 2]
                if nxt in "nt'\"\\@?":
                    i += 2
                    continue
                if nxt == "u" and re.fullmatch(r"[0-9A-Fa-f]{4}", body[i + 2 : i + 6] or ""):
                    i += 6
                    continue
                errors.append(f"{path.relative_to(ROOT)}:{line}: invalid string escape")
                i += 1
                continue
            if char == '"':
                in_quotes = not in_quotes
            elif char == "'" and not in_quotes:
                errors.append(f"{path.relative_to(ROOT)}:{line}: unescaped apostrophe")
            i += 1
    return errors


def display_path(path: Path) -> Path | str:
    try:
        return path.relative_to(ROOT)
    except ValueError:
        return path


def raw_whitespace_errors(path: Path) -> list[str]:
    """Flag raw newlines/tabs or edge whitespace that AAPT would collapse or trim."""
    errors: list[str] = []
    text = path.read_text(encoding="utf-8")
    element = re.compile(r"<(?:string|item)\b[^>]*>(.*?)</(?:string|item)>", re.DOTALL)
    for match in element.finditer(text):
        body = match.group(1)
        line = text.count("\n", 0, match.start(1)) + 1
        if "\n" in body or "\r" in body or "\t" in body:
            errors.append(f"{display_path(path)}:{line}: raw whitespace in string resource")
        elif body != body.strip():
            errors.append(f"{display_path(path)}:{line}: edge whitespace in string resource")
    return errors


def check_product_labels(src: Path) -> list[str]:
    """Only the default product resource may define the launcher label."""
    errors = []
    expected = {
        src / "dev/uhden" / flavor / "res/values/strings.xml": flavor.upper()
        for flavor in ("anon", "nero")
    }
    for path in src.glob("**/res/values*/*.xml"):
        labels = [
            item
            for item in ET.parse(path).getroot()
            if item.get("name") == "app_name"
            and (item.tag == "string" or item.get("type") == "string")
        ]
        if not labels:
            continue
        name = expected.pop(path, None)
        if name is None:
            errors.append(f"{path.relative_to(src)} overrides the product label")
        elif (
            len(labels) != 1
            or labels[0].tag != "string"
            or labels[0].get("translatable") != "false"
            or labels[0].text != name
            or len(labels[0])
        ):
            errors.append(f"Expected one non-translatable {name} label")
    errors.extend(f"Missing product label for {name}" for name in expected.values())
    return errors


def main() -> int:
    label_errors = check_product_labels(ROOT / "app/src")
    for message in label_errors:
        fail(message)
    errors = len(label_errors)
    supported_dirs = {
        RES / "values",
        RES / "values-es-rES",
        RES / "values-ru-rRU",
        RES / "values-b+zh+Hans",
    }
    for directory in sorted(RES.glob("values*")):
        if (
            directory.is_dir()
            and directory not in supported_dirs
            and list(directory.glob("strings*.xml"))
        ):
            fail(f"unsupported locale resource directory: {directory.relative_to(ROOT)}")
            errors += 1
    base_strings, base_plurals = parse_catalog(BASE_FILES)
    base_names = {key for key in base_strings if not key.endswith("]") and "[" not in key}
    base_non_translatable = non_translatable_names(BASE_FILES)
    required_base_names = base_names - base_non_translatable
    required_base_plurals = set(base_plurals) - base_non_translatable
    for name, quantities in base_plurals.items():
        missing_base_quantities = BASE_QUANTITIES - set(quantities)
        if missing_base_quantities:
            fail(f"base: plural '{name}' is missing quantities {sorted(missing_base_quantities)}")
            errors += 1
    for name, value in base_strings.items():
        for message in format_errors(value):
            fail(f"base: format error in '{name}': {message}")
            errors += 1

    for locale, files in LOCALES.items():
        strings, plurals = parse_catalog(files)
        names = {key for key in strings if "[" not in key}
        missing = required_base_names - names
        extra = names - base_names
        if missing:
            fail(f"{locale}: missing {len(missing)} base strings: {sorted(missing)}")
            errors += 1
        if extra:
            fail(f"{locale}: keys not present in base: {sorted(extra)}")
            errors += 1
        missing_plurals = required_base_plurals - set(plurals)
        extra_plurals = set(plurals) - set(base_plurals)
        if missing_plurals:
            fail(f"{locale}: missing plurals: {sorted(missing_plurals)}")
            errors += 1
        if extra_plurals:
            fail(f"{locale}: plurals not present in base: {sorted(extra_plurals)}")
            errors += 1
        for name, quantities in plurals.items():
            missing_quantities = REQUIRED_QUANTITIES[locale] - set(quantities)
            if missing_quantities:
                fail(
                    f"{locale}: plural '{name}' is missing quantities {sorted(missing_quantities)}"
                )
                errors += 1
        for name in sorted(set(strings)):
            if name in base_strings:
                base_value = base_strings[name]
            elif name.endswith("]") and "[" in name:
                plural_name = name.split("[", 1)[0]
                quantity = name.split("[", 1)[1][:-1]
                if plural_name not in base_plurals:
                    continue
                base_value = base_strings.get(f"{plural_name}[{quantity}]") or base_strings.get(
                    f"{plural_name}[other]"
                )
                if base_value is None:
                    continue
            else:
                continue
            base_placeholders = placeholders(base_value)
            locale_placeholders = placeholders(strings[name])
            if base_placeholders != locale_placeholders:
                fail(
                    f"{locale}: placeholder mismatch in '{name}': "
                    f"{dict(base_placeholders)} != {dict(locale_placeholders)}"
                )
                errors += 1
            for message in format_errors(strings[name]):
                fail(f"{locale}: format error in '{name}': {message}")
                errors += 1
            if (
                locale not in UNTRANSLATED_ALLOWLIST.get(name, set())
                and strings[name].strip() == base_value.strip()
                and has_prose(base_value)
            ):
                fail(f"{locale}: possible untranslated value for '{name}': {strings[name]!r}")
                errors += 1

    declared = {"string": base_names, "plurals": set(base_plurals)}
    reference = re.compile(r"\bR\.(string|plurals)\.([A-Za-z0-9_]+)")
    src_root = ROOT / "app/src"
    kotlin_files = [
        path
        for path in src_root.rglob("*.kt")
        if "test" not in path.relative_to(src_root).parts
        and "androidTest" not in path.relative_to(src_root).parts
    ]
    for path in kotlin_files:
        text = path.read_text(encoding="utf-8")
        for kind, name in reference.findall(text):
            if kind == "string" and name == "app_name" and not label_errors:
                continue
            if name not in declared[kind]:
                fail(f"{path.relative_to(ROOT)}: unresolved R.{kind}.{name}")
                errors += 1

    xml_reference = re.compile(r"@(string|plurals)/([A-Za-z0-9_]+)")
    xml_files = list((ROOT / "app/src").rglob("*.xml"))
    for path in xml_files:
        text = path.read_text(encoding="utf-8")
        for kind, name in xml_reference.findall(text):
            if kind == "string" and name == "app_name" and not label_errors:
                continue
            if name not in declared[kind]:
                fail(f"{path.relative_to(ROOT)}: unresolved @{kind}/{name}")
                errors += 1

    for path in kotlin_files:
        source = path.read_text(encoding="utf-8")
        for line_number, value in hardcoded_ui_literals(source):
            fail(f"{path.relative_to(ROOT)}:{line_number}: hardcoded UI text '{value}'")
            errors += 1

    for path in sorted((ROOT / "app/src").glob("**/res/values*/*.xml")):
        for message in android_escape_errors(path):
            fail(message)
            errors += 1
        for message in raw_whitespace_errors(path):
            fail(message)
            errors += 1
    literal_xml_files = set((ROOT / "app/src").glob("**/res/**/*.xml")) | set(
        (ROOT / "app/src").glob("**/AndroidManifest.xml")
    )
    for path in sorted(literal_xml_files):
        for line_number, value in resource_xml_literals(path):
            fail(f"{path.relative_to(ROOT)}:{line_number}: hardcoded XML text '{value}'")
            errors += 1

    if errors:
        print(f"i18n check failed with {errors} problem(s)")
        return 1
    print(
        "i18n check passed: "
        f"{len(base_names)} strings, {len(base_plurals)} plurals, "
        f"{len(LOCALES)} locales, ANON and NERO labels"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
