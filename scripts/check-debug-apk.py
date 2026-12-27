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

"""Verify JNI libraries in an unsplit Debug APK or a complete ABI split set.

An unsplit APK must contain exactly one little-endian ET_DYN libanonero.so for
arm64-v8a and armeabi-v7a with the expected ELF class and machine; extra or missing
libanonero.so entries fail closed.
"""

import struct
import sys
from pathlib import Path
from zipfile import ZipFile

# ELF class and e_machine for the production Android ABIs.
EXPECTED = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}


def wallet_abis(apk: Path) -> frozenset[str]:
    with ZipFile(apk) as archive:
        members = [
            entry for entry in archive.infolist() if entry.filename.endswith("/libanonero.so")
        ]
        abis = frozenset(entry.filename.split("/")[1] for entry in members)
        if not abis or not abis.issubset(EXPECTED):
            raise ValueError("Missing or unsupported wallet ABI")
        if sorted(entry.filename for entry in members) != sorted(
            f"lib/{abi}/libanonero.so" for abi in abis
        ):
            raise ValueError("Expected one JNI library for each supported ABI")
        for entry in members:
            abi = entry.filename.split("/")[1]
            with archive.open(entry) as library:
                header = library.read(20)
            if len(header) != 20 or header[:4] != b"\x7fELF" or header[5] != 1:
                raise ValueError(f"Invalid little-endian ELF header for {abi}")
            file_type, machine = struct.unpack_from("<HH", header, 16)
            if file_type != 3 or (header[4], machine) != EXPECTED[abi]:
                raise ValueError(f"Unexpected ELF type or architecture for {abi}")
        return abis


def verify(apk: Path) -> None:
    if wallet_abis(apk) != EXPECTED.keys():
        raise ValueError("Unsplit APK must include both ARM libraries")


def verify_splits(directory: Path) -> None:
    files = sorted(directory.glob("*.apk"))
    if len(files) != 3 or any(not apk.is_file() or apk.is_symlink() for apk in files):
        raise ValueError(f"Expected three regular APKs in {directory}")
    expected = {frozenset([abi]) for abi in EXPECTED} | {frozenset(EXPECTED)}
    if {wallet_abis(apk) for apk in files} != expected:
        raise ValueError(f"Expected both ARM splits and a universal APK in {directory}")


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "--splits":
        verify_splits(Path(sys.argv[2]))
    elif len(sys.argv) == 2:
        verify(Path(sys.argv[1]))
    else:
        sys.exit("Expected an unsplit APK or --splits DIRECTORY")
