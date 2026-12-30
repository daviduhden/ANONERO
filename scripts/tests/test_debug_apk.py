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

"""CI-only regression checks for Debug JNI packaging."""

import importlib.util
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

SPEC = importlib.util.spec_from_file_location(
    "check_debug_apk", Path(__file__).resolve().parents[1] / "check-debug-apk.py"
)
assert SPEC is not None and SPEC.loader is not None
CHECK = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CHECK)


class DebugApkTest(unittest.TestCase):
    def test_missing_abi_and_swapped_elf_are_rejected(self):
        expected = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "debug.apk"
            for layout in ({"arm64-v8a": (2, 183)}, {**expected, "arm64-v8a": (1, 40)}, expected):
                with ZipFile(apk, "w") as archive:
                    for abi, (elf_class, machine) in layout.items():
                        header = bytearray(20)
                        header[:6] = b"\x7fELF" + bytes([elf_class, 1])
                        header[16:20] = bytes([3, 0, machine, 0])
                        archive.writestr(f"lib/{abi}/libanonero.so", header)
                if layout == expected:
                    CHECK.verify(apk)
                else:
                    with self.assertRaises(ValueError):
                        CHECK.verify(apk)

    def test_splits_require_distinct_arm_outputs_and_universal(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name, abis in (
                ("arm", ["armeabi-v7a"]),
                ("arm64", ["arm64-v8a"]),
                ("universal", ["arm64-v8a", "armeabi-v7a"]),
            ):
                with ZipFile(root / f"{name}.apk", "w") as archive:
                    for abi in abis:
                        elf_class, machine = CHECK.EXPECTED[abi]
                        header = bytearray(20)
                        header[:6] = b"\x7fELF" + bytes([elf_class, 1])
                        header[16:20] = bytes([3, 0, machine, 0])
                        archive.writestr(f"lib/{abi}/libanonero.so", header)
            CHECK.verify_splits(root)
            universal = root / "universal.apk"
            universal.unlink()
            with self.assertRaises(ValueError):
                CHECK.verify_splits(root)
            universal.write_bytes((root / "arm.apk").read_bytes())
            with self.assertRaises(ValueError):
                CHECK.verify_splits(root)

    def test_debug_verifier_reads_instrumentation_target_from_manifest_tree(self):
        import os
        import stat
        import subprocess
        import tempfile

        verifier = Path(__file__).resolve().parents[2] / ".github/scripts/verify-debug-apks.sh"
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            aapt2 = root / "sdk/build-tools/37.0.0/aapt2"
            aapt2.parent.mkdir(parents=True)
            aapt2.write_text(
                """#!/usr/bin/env bash
set -euo pipefail
mode="${1:-}:${2:-}"
target="${!#}"
case "$mode" in
    dump:badging)
        case "$target" in
            *app-anon-debug.apk)
                printf "package: name='dev.uhden.anon.debug' versionCode='15' versionName='2.5.2'\n"
                printf "sdkVersion:'29'\ntargetSdkVersion:'37'\n"
                ;;
            *app-nero-debug.apk)
                printf "package: name='dev.uhden.nero.debug' versionCode='15' versionName='2.5.2'\n"
                printf "sdkVersion:'29'\ntargetSdkVersion:'37'\n"
                ;;
            *app-anon-debug-androidTest.apk)
                printf "package: name='dev.uhden.anon.debug.test' versionCode='15' versionName='2.5.2'\n"
                ;;
            *app-nero-debug-androidTest.apk)
                printf "package: name='dev.uhden.nero.debug.test' versionCode='15' versionName='2.5.2'\n"
                ;;
            *) exit 1 ;;
        esac
        ;;
    dump:xmltree)
        case "$target" in
            *app-anon-debug-androidTest.apk) package=dev.uhden.anon.debug ;;
            *app-nero-debug-androidTest.apk) package=dev.uhden.nero.debug ;;
            *) exit 1 ;;
        esac
        package="${FAKE_INSTRUMENTATION_TARGET:-$package}"
        printf 'N: android=http://schemas.android.com/apk/res/android\n'
        printf '  E: manifest (line=7)\n'
        printf '    E: instrumentation (line=14)\n'
        printf '      A: http://schemas.android.com/apk/res/android:name(0x01010003)="androidx.test.runner.AndroidJUnitRunner"\n'
        printf '      A: http://schemas.android.com/apk/res/android:targetPackage(0x01010021)="%s" (Raw: "%s")\n' "$package" "$package"
        ;;
    *) exit 1 ;;
esac
""",
                encoding="utf-8",
            )
            aapt2.chmod(aapt2.stat().st_mode | stat.S_IXUSR)
            (root / "scripts").mkdir()
            (root / "scripts/check-debug-apk.py").write_text(
                "raise SystemExit(0)\n", encoding="utf-8"
            )
            for flavor in ("anon", "nero"):
                debug_dir = root / f"app/build/outputs/apk/{flavor}/debug"
                test_dir = root / f"app/build/outputs/apk/androidTest/{flavor}/debug"
                debug_dir.mkdir(parents=True)
                test_dir.mkdir(parents=True)
                (debug_dir / f"app-{flavor}-debug.apk").write_bytes(b"debug")
                (test_dir / f"app-{flavor}-debug-androidTest.apk").write_bytes(b"test")
            env = {
                **os.environ,
                "ANDROID_SDK_ROOT": str(root / "sdk"),
                "ANDROID_BUILD_TOOLS": "37.0.0",
                "ANDROID_MIN_SDK": "29",
                "ANDROID_TARGET_SDK": "37",
            }
            ok = subprocess.run(
                ["bash", str(verifier), "--require-test-apks"],
                cwd=root,
                env=env,
                capture_output=True,
                text=True,
                timeout=10,
                check=False,
            )
            self.assertEqual(ok.returncode, 0, ok.stdout + ok.stderr)
            bad = subprocess.run(
                ["bash", str(verifier), "--require-test-apks"],
                cwd=root,
                env={**env, "FAKE_INSTRUMENTATION_TARGET": "dev.uhden.other"},
                capture_output=True,
                text=True,
                timeout=10,
                check=False,
            )
            self.assertNotEqual(bad.returncode, 0)
            self.assertIn("targetPackage is 'dev.uhden.other'", bad.stderr)

    def test_release_checks_reject_executable_in_place_of_shared_library(self):
        import subprocess
        import sys
        import textwrap

        workflow = Path(__file__).resolve().parents[2] / ".github/workflows/release.yml"
        checks = workflow.read_text().split("""python3 - "$apk" <<'PYTHON'""")[1:]
        self.assertEqual(len(checks), 2)
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "ANON-example-arm64-v8a.apk"
            for elf_type, machine in ((3, 183), (2, 183), (3, 40)):
                with ZipFile(apk, "w") as archive:
                    header = bytearray(20)
                    header[:6] = b"\x7fELF\x02\x01"
                    header[16:20] = bytes([elf_type, 0, machine, 0])
                    archive.writestr("lib/arm64-v8a/libanonero.so", header)
                for check in checks:
                    script = textwrap.dedent(check.split("\n          PYTHON", 1)[0])
                    result = subprocess.run(
                        [sys.executable, "-c", script, str(apk)],
                        capture_output=True,
                        text=True,
                        timeout=10,
                        check=False,
                    )
                    self.assertEqual(
                        result.returncode,
                        0 if (elf_type, machine) == (3, 183) else 1,
                        result.stderr,
                    )
