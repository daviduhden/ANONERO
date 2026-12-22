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

"""CI-only mutation coverage for the native diagnostic and patch checker."""

import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CHECKER = ROOT / "scripts/check-native-diagnostics.py"
ADAPTER = ROOT / "app/src/main/cpp/anonero.cpp"
PATCHES = ROOT / "external-libs/patches"


class NativeDiagnosticsCheckerTest(unittest.TestCase):
    def fixture(self) -> tuple[tempfile.TemporaryDirectory, Path]:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        (root / "scripts").mkdir(parents=True)
        shutil.copy2(CHECKER, root / "scripts" / CHECKER.name)
        (root / "app/src/main/cpp").mkdir(parents=True)
        shutil.copy2(ADAPTER, root / "app/src/main/cpp/anonero.cpp")
        shutil.copytree(PATCHES, root / "external-libs/patches")
        return directory, root

    def run_checker(self, root: Path) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [sys.executable, str(root / "scripts/check-native-diagnostics.py")],
            cwd=root,
            capture_output=True,
            text=True,
            check=False,
            timeout=20,
        )

    def test_current_sources_pass(self):
        _, root = self.fixture()
        result = self.run_checker(root)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("Native diagnostic static policy passed", result.stdout)

    def test_unchecked_string_array_element_cast_is_rejected(self):
        _, root = self.fixture()
        adapter = root / "app/src/main/cpp/anonero.cpp"
        source = adapter.read_text(encoding="utf-8")
        before = "!env->IsInstanceOf(element_ref.get(), static_cast<jclass>(stringClass.get()))"
        self.assertIn(before, source)
        adapter.write_text(source.replace(before, "false", 1), encoding="utf-8")
        result = self.run_checker(root)
        self.assertEqual(result.returncode, 1)
        self.assertIn("java2cpp_string_array: check runtime element type", result.stderr)

    def test_stale_patch_hunk_counts_are_rejected(self):
        _, root = self.fixture()
        patch = root / "external-libs/patches/0001-use-proper-error-handling-in-get_seed.patch"
        source = patch.read_text(encoding="utf-8")
        header = re.search(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@", source, re.MULTILINE)
        self.assertIsNotNone(header)
        declared_new = int(header.group(4) or "1")
        replacement = header.group(0).replace(
            f"+{header.group(3)},{declared_new}",
            f"+{header.group(3)},{declared_new + 1}",
            1,
        )
        if replacement == header.group(0):
            old = f"+{header.group(3)}"
            replacement = header.group(0).replace(old, f"+{header.group(3)},{declared_new + 1}", 1)
        mutated = source[: header.start()] + replacement + source[header.end() :]
        self.assertNotEqual(mutated, source)
        patch.write_text(mutated, encoding="utf-8")
        result = self.run_checker(root)
        self.assertEqual(result.returncode, 1)
        self.assertIn("stale patch hunk counts", result.stderr)


if __name__ == "__main__":
    unittest.main()
