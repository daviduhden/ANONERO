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

"""CI-only tests for the bounded Android Lint summary helper."""

import contextlib
import importlib.util
import io
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location(
    "lint_summary", ROOT / ".github/scripts/lint-summary.py"
)
assert SPEC is not None and SPEC.loader is not None
LINT_SUMMARY = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(LINT_SUMMARY)


class LintSummaryTest(unittest.TestCase):
    def write_report(self, directory: Path, flavor: str, variant: str, body: str) -> None:
        directory.mkdir(parents=True, exist_ok=True)
        (directory / f"lint-results-{flavor}{variant}.xml").write_text(body, encoding="utf-8")

    def run_main(self, *arguments: str) -> tuple[int, str, str]:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            patch.object(sys, "argv", ["lint-summary.py", *arguments]),
            contextlib.redirect_stdout(stdout),
            contextlib.redirect_stderr(stderr),
        ):
            code = LINT_SUMMARY.main()
        return code, stdout.getvalue(), stderr.getvalue()

    def test_counts_errors_warnings_and_artifact(self):
        with tempfile.TemporaryDirectory() as directory:
            reports = Path(directory)
            self.write_report(
                reports,
                "anon",
                "Debug",
                """<issues>
                <issue severity="Error" />
                <issue severity="Fatal" />
                <issue severity="Warning" />
                <issue severity="Information" />
                </issues>""",
            )
            self.write_report(
                reports,
                "nero",
                "Debug",
                '<issues><issue severity="Warning" /></issues>',
            )
            code, stdout, stderr = self.run_main(
                "--variant",
                "Debug",
                "--reports-dir",
                str(reports),
                "--artifact",
                "lint-reports-anon-nero-1-1",
            )
            self.assertEqual(code, 0)
            self.assertEqual(stderr, "")
            self.assertIn("ANON: 2 error(s), 1 warning(s)", stdout)
            self.assertIn("NERO: 0 error(s), 1 warning(s)", stdout)
            self.assertIn("lint-reports-anon-nero-1-1", stdout)

    def test_verify_only_rejects_lint_errors_without_printing_diagnostics(self):
        with tempfile.TemporaryDirectory() as directory:
            reports = Path(directory)
            for variant in ("Debug", "StageNet", "Release"):
                self.write_report(reports, "anon", variant, "<issues/>")
                for severity in ("Fatal", "Error", "Warning"):
                    body = f'<issues><issue severity="{severity}" message="private"/></issues>'
                    self.write_report(reports, "nero", variant, body)
                    code, stdout, stderr = self.run_main(
                        "--variant", variant, "--reports-dir", directory, "--verify-only"
                    )
                    self.assertEqual(code, int(severity != "Warning"))
                    self.assertNotIn("private", stdout + stderr)

    def test_verify_only_fails_closed_on_missing_or_invalid_reports(self):
        with tempfile.TemporaryDirectory() as directory:
            reports = Path(directory)
            self.write_report(reports, "anon", "Release", "<issues />")
            code, _, stderr = self.run_main(
                "--variant", "Release", "--reports-dir", str(reports), "--verify-only"
            )
            self.assertEqual(code, 1)
            self.assertIn("Missing lint XML report for nero", stderr)
            self.write_report(reports, "nero", "Release", "<issues>")
            code, _, stderr = self.run_main(
                "--variant", "Release", "--reports-dir", str(reports), "--verify-only"
            )
            self.assertEqual(code, 1)
            self.assertIn("Invalid lint XML for nero", stderr)
            self.write_report(reports, "nero", "Release", "<issues />")
            code, stdout, stderr = self.run_main(
                "--variant", "Release", "--reports-dir", str(reports), "--verify-only"
            )
            self.assertEqual((code, stdout, stderr), (0, "", ""))
            self.write_report(reports, "nero", "Release", "<not-issues />")
            code, _, stderr = self.run_main(
                "--variant", "Release", "--reports-dir", str(reports), "--verify-only"
            )
            self.assertEqual(code, 1)
            self.assertIn("Invalid lint XML for nero", stderr)


if __name__ == "__main__":
    unittest.main()
