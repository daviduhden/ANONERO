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

"""Verify lint XML reports and print a bounded Markdown summary.

--verify-only fails closed on missing reports, malformed XML and lint errors; summary mode prints
only per-flavor counts and the artifact name. Raw lint messages are never copied into
the workflow summary.
"""

from __future__ import annotations

import argparse
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def reports_dir_default() -> Path:
    return Path("app/build/reports")


def lint_report(path: Path) -> tuple[int, int]:
    root = ET.parse(path).getroot()
    if root.tag != "issues":
        raise ValueError(f"Expected <issues> root element, found <{root.tag}>")
    issues = root.findall(".//issue")
    errors = sum(1 for issue in issues if issue.get("severity") in {"Error", "Fatal"})
    warnings = sum(1 for issue in issues if issue.get("severity") == "Warning")
    return errors, warnings


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--variant", choices=("Debug", "StageNet", "Release"), default="Debug")
    parser.add_argument("--reports-dir", type=Path, default=reports_dir_default())
    parser.add_argument("--artifact", default="")
    parser.add_argument("--verify-only", action="store_true")
    args = parser.parse_args()

    reports_by_flavor = {}
    missing = []
    for flavor in ("anon", "nero"):
        report = args.reports_dir / f"lint-results-{flavor}{args.variant}.xml"
        if not report.is_file():
            missing.append((flavor, report))
            continue
        try:
            errors, warnings = lint_report(report)
        except (ET.ParseError, ValueError) as exc:
            print(f"::error::Invalid lint XML for {flavor}: {exc}", file=sys.stderr)
            return 1
        reports_by_flavor[flavor] = (errors, warnings)

    if args.verify_only:
        failed = bool(missing)
        for flavor, report in missing:
            print(f"::error::Missing lint XML report for {flavor}: {report}", file=sys.stderr)
        for flavor, (errors, _) in reports_by_flavor.items():
            if errors:
                print(f"::error::{flavor}{args.variant} has {errors} lint errors", file=sys.stderr)
                failed = True
        return int(failed)

    print(f"## Android Lint (ANON + NERO, {args.variant})")
    print()
    for flavor in ("anon", "nero"):
        if flavor in reports_by_flavor:
            errors, warnings = reports_by_flavor[flavor]
            print(f"- {flavor.upper()}: {errors} error(s), {warnings} warning(s)")
        else:
            print(f"- {flavor.upper()}: report not produced")
    if args.artifact:
        print()
        print(f"Report artifact: `{args.artifact}`")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
