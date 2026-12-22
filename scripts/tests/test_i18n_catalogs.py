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

"""CI-only coverage for discoverable feature translation catalogs."""

import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "check-i18n.py"
SPEC = importlib.util.spec_from_file_location("i18n_contract", SCRIPT)
assert SPEC is not None and SPEC.loader is not None
I18N = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(I18N)


class CatalogDiscoveryTest(unittest.TestCase):
    def test_feature_file_is_discovered_without_editing_checker(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            primary = root / "strings.xml"
            feature = root / "strings_feature.xml"
            primary.write_text(
                '<resources><string name="base">Base</string></resources>', encoding="utf-8"
            )
            feature.write_text(
                '<resources><string name="new_feature">Feature</string></resources>',
                encoding="utf-8",
            )
            catalogs = I18N.string_catalogs(root)
            self.assertEqual(catalogs, [primary, feature])
            strings, _ = I18N.parse_catalog(catalogs)
            self.assertEqual(strings["new_feature"], "Feature")

    def test_missing_primary_catalog_cannot_silently_pass(self):
        with (
            tempfile.TemporaryDirectory() as directory,
            self.assertRaisesRegex(SystemExit, "missing resource file"),
        ):
            I18N.parse_catalog(I18N.string_catalogs(Path(directory)))

    def test_product_labels_reject_locale_overrides_and_swapped_names(self):
        with tempfile.TemporaryDirectory() as directory:
            src = Path(directory)
            for flavor in ("anon", "nero"):
                path = src / "dev/uhden" / flavor / "res/values/strings.xml"
                path.parent.mkdir(parents=True)
                path.write_text(
                    f'<resources><string name="app_name" translatable="false">{flavor.upper()}</string></resources>',
                    encoding="utf-8",
                )
            self.assertEqual(I18N.check_product_labels(src), [])
            override = src / "main/res/values-es-rES/labels.xml"
            override.parent.mkdir(parents=True)
            override.write_text(
                '<resources><string name="app_name">Other</string></resources>', encoding="utf-8"
            )
            self.assertEqual(len(I18N.check_product_labels(src)), 1)
            path.write_text(
                path.read_text(encoding="utf-8").replace("NERO", "ANON"), encoding="utf-8"
            )
            self.assertEqual(len(I18N.check_product_labels(src)), 2)


class StaticLocalizationTest(unittest.TestCase):
    def test_placeholders_compare_counts_not_only_unique_names(self):
        self.assertEqual(
            I18N.placeholders("%1$s has %2$d items"),
            I18N.placeholders("%2$d items in %1$s"),
        )
        self.assertNotEqual(I18N.placeholders("%1$s %1$s"), I18N.placeholders("%1$s"))
        self.assertNotEqual(I18N.placeholders("%1$s"), I18N.placeholders("%1$d"))

    def test_format_errors_reject_stray_percent_and_mixed_numbering(self):
        self.assertEqual(I18N.format_errors("100%% ready"), [])
        self.assertEqual(I18N.format_errors("100%% done"), [])
        self.assertEqual(I18N.placeholders("100%% done"), I18N.placeholders(""))
        self.assertEqual(I18N.format_errors("%1$s has %2$d items"), [])
        self.assertEqual(I18N.format_errors("%1$02d and %2$,d"), [])
        self.assertEqual(len(I18N.format_errors("Done %")), 1)
        self.assertEqual(len(I18N.format_errors("100% ready")), 1)
        self.assertEqual(len(I18N.format_errors("50% off")), 1)
        self.assertEqual(len(I18N.format_errors("%1$s and %d")), 1)

    def test_raw_string_whitespace_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "strings.xml"
            path.write_text(
                r"""<resources>
                <string name="escaped">Line\nBreak</string>
                <string name="raw">Line
Break</string>
                <string name="edge"> spaced </string>
                </resources>""",
                encoding="utf-8",
            )
            messages = I18N.raw_whitespace_errors(path)
            self.assertEqual(len(messages), 2)

    def test_spanish_requires_many_plural_quantity(self):
        self.assertIn("many", I18N.REQUIRED_QUANTITIES["es-ES"])
        self.assertIn("few", I18N.REQUIRED_QUANTITIES["ru-RU"])
        self.assertEqual(I18N.REQUIRED_QUANTITIES["zh-Hans"], {"other"})

    def test_hardcoded_ui_literals_cover_multiline_labels_and_interpolation(self):
        source = """
        Text(text = "Literal label")
        Text(modifier = Modifier, text = "Named later label")
        Text(Modifier, "Positional label")
        Text(
            "Multiline prose"
        )
        Text("Hello $name")
        Text("$count ${address}")
        Text(stringResource(R.string.localized))
        Icon(contentDescription = "Close dialog")
        toastState.show("Saved")
        Toast.makeText(context, "Literal toast", Toast.LENGTH_SHORT).show()
        builder.setMessage("Literal message")
        Text("${index}. ${word}")
        """
        values = [value for _, value in I18N.hardcoded_ui_literals(source)]
        self.assertIn("Literal label", values)
        self.assertIn("Named later label", values)
        self.assertIn("Positional label", values)
        self.assertIn("Multiline prose", values)
        self.assertIn("Hello $name", values)
        self.assertIn("Close dialog", values)
        self.assertIn("Saved", values)
        self.assertIn("Literal toast", values)
        self.assertIn("Literal message", values)
        self.assertNotIn("$count ${address}", values)
        self.assertNotIn("${index}. ${word}", values)

    def test_resource_xml_literals_ignore_references(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "layout.xml"
            path.write_text(
                """<layout>
                <TextView android:text="Hardcoded label" />
                <TextView android:text="@string/localized" />
                <ImageView android:contentDescription="Close" />
                <application android:label="Literal app" />
                <property android:value="Literal metadata" />
                </layout>""",
                encoding="utf-8",
            )
            values = [value for _, value in I18N.resource_xml_literals(path)]
            self.assertEqual(
                values,
                ["Hardcoded label", "Close", "Literal app", "Literal metadata"],
            )

    def test_duplicate_across_catalog_files_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "strings.xml").write_text(
                '<resources><string name="same">First</string></resources>', encoding="utf-8"
            )
            (root / "strings_i18n.xml").write_text(
                '<resources><string name="same">Second</string></resources>', encoding="utf-8"
            )
            with self.assertRaisesRegex(SystemExit, "duplicate resource"):
                I18N.parse_catalog(I18N.string_catalogs(root))

    def test_duplicate_string_and_plural_names_are_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "strings.xml"
            path.write_text(
                """<resources>
                <string name="same">Text</string>
                <plurals name="same">
                    <item quantity="one">One</item>
                    <item quantity="other">Other</item>
                </plurals>
                </resources>""",
                encoding="utf-8",
            )
            with self.assertRaisesRegex(SystemExit, "duplicate resource"):
                I18N.parse_catalog([path])
