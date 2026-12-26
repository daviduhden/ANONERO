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


"""Inspect packaged wallet JNI exports and dynamic dependencies with the pinned Android NDK."""

import os
import re
import shutil
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile

NDK = Path(os.environ["ANDROID_SDK_ROOT"]) / "ndk" / os.environ["ANDROID_NDK"]
READELF = NDK / "toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
SYSTEM = {"libc.so", "libm.so", "libdl.so", "liblog.so", "libz.so", "libandroid.so"}


def inspect(apk: Path, expected: set[str]) -> None:
    with ZipFile(apk) as archive, TemporaryDirectory() as work:
        entries = archive.namelist()
        wallets = [name for name in entries if name.endswith("/libanonero.so")]
        if not wallets or len(set(wallets)) != len(wallets):
            sys.exit(f"{apk}: missing or duplicate wallet library")
        if any(name.endswith("/libanonero_lws.so") for name in entries):
            sys.exit(f"{apk}: unexpected second wallet engine")
        for entry in wallets:
            elf = Path(work) / "libanonero.so"
            with archive.open(entry) as src, elf.open("wb") as dst:
                shutil.copyfileobj(src, dst)
            output = subprocess.check_output(
                [READELF, "--wide", "--dynamic", "--dyn-syms", elf], text=True
            )
            needed = set(re.findall(r"\(NEEDED\).*?\[([^\]]+)\]", output))
            if "libc.so" not in needed or needed - SYSTEM:
                sys.exit(f"{apk} {entry}: unexpected DT_NEEDED list {sorted(needed)}")
            exported = set(
                re.findall(
                    r"\bFUNC\s+GLOBAL\s+DEFAULT\s+\d+\s+(Java_\w+|JNI_OnLoad)\b",
                    output,
                )
            )
            if expected != exported:
                sys.exit(f"{apk} {entry}: JNI symbol mismatch {sorted(expected ^ exported)}")
            print(f"{apk} {entry}: {len(exported)} JNI exports, dependencies {sorted(needed)}")


if __name__ == "__main__":
    source = Path("app/src/main/cpp/anonero.cpp").read_text(encoding="utf-8")
    expected = set(re.findall(r"\bJava_dev_uhden_\w+\b", source))
    if not expected or len(sys.argv) < 2:
        sys.exit("Expected JNI exports and at least one APK")
    expected.add("JNI_OnLoad")
    for arg in sys.argv[1:]:
        inspect(Path(arg), expected)
