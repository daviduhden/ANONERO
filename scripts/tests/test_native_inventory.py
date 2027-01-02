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


"""Exercise native archive installation with synthetic files in CI."""

import hashlib
import os
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


class NativePatchGuardTest(unittest.TestCase):
    def test_key_image_approval_preserves_untrusted_state_and_checks_both_rpcs(self):
        patches = ROOT / "external-libs/patches"
        name = "0014-approved-key-image-import.patch"
        patch = (patches / name).read_text(encoding="utf-8")
        self.assertIn(name, (patches / "apply.sh").read_text(encoding="utf-8"))
        self.assertIn("Wallet::importApprovedKeyImages", patch)
        self.assertIn("core.get_daemon_address() != daemon_address", patch)
        self.assertIn("!core.watch_only()", patch)
        self.assertIn("core.light_wallet() || core.is_trusted_daemon() || core.is_offline()", patch)
        self.assertIn("impl->checkBackgroundSync(", patch)
        self.assertNotIn("set_trusted_daemon(", patch)
        self.assertNotIn("setTrustedDaemon(", patch)
        self.assertEqual(patch.count("core.import_key_images("), 1)
        self.assertEqual(patch.count("+      THROW_WALLET_EXCEPTION_IF(m_offline,"), 2)

    def test_patch_application_stays_direct_and_checks_commit_ur(self):
        apply = (ROOT / "external-libs/patches/apply.sh").read_text(encoding="utf-8")
        self.assertNotIn("--3way", apply)
        self.assertIn('git -C "$MONERO" apply --index "$patch"', apply)
        self.assertIn("awk -f check-commit-ur.awk", apply)

    def test_bytewords_style_failure_is_independent_of_assertions(self):
        patches = ROOT / "external-libs/patches"
        name = "0013-bc-ur-bytewords.patch"
        patch = (patches / name).read_text(encoding="utf-8")
        self.assertEqual(patch.count("-    assert(false);"), 2)
        self.assertEqual(
            patch.count('+    throw std::runtime_error("Invalid Bytewords style.");'), 2
        )
        self.assertIn(name, (patches / "apply.sh").read_text(encoding="utf-8"))
        container = (patches.parent / "Containerfile").read_text(encoding="utf-8")
        self.assertEqual(container.count("external/bc-ur/src/bytewords.cpp"), 2)
        self.assertIn("/external-libs/" + name, container)

    def test_added_native_code_does_not_regress_dead_or_tautological_checks(self):
        coin_control = (ROOT / "external-libs/patches/0005-coin-control.patch").read_text(
            encoding="utf-8"
        )
        self.assertNotIn("amountSum", coin_control)
        self.assertNotIn("maxAllowedSpend", coin_control)
        polyseed = (ROOT / "external-libs/patches/0004-polyseed.patch").read_text(encoding="utf-8")
        self.assertNotIn("status < sizeof(error_desc)", polyseed)
        self.assertIn("static_cast<size_t>(status)", polyseed)

    def test_upstream_commit_and_patched_commit_ur_have_distinct_log_policy(self):
        guard = ROOT / "external-libs/patches/check-commit-ur.awk"
        log = '    LOG_PRINT_L3("m_pending_tx size: " << m_pending_tx.size());\n'
        original = "bool PendingTransactionImpl::commit() {\n" + log + "}\n"
        start = "std::string PendingTransactionImpl::commitUR(int limit) {\n"
        clean = start + "    return result;\n}\n"
        for method, expected in (
            (clean, 0),
            (start + log + "}\n", 1),
            ("", 1),
            (start, 1),
            (clean + clean, 1),
        ):
            with self.subTest(method=method):
                result = subprocess.run(
                    ["awk", "-f", str(guard)], input=original + method, text=True, check=False
                )
                self.assertEqual(result.returncode, expected)


class NativeCollectionTest(unittest.TestCase):
    def test_collection_requires_every_jni_import(self):
        cmake = (ROOT / "app/CMakeLists.txt").read_text(encoding="utf-8")
        imports = set(re.findall(r"\${ANON_ABI}/([\w/-]+\.a)\)", cmake))
        linux_only = {"libz.a", "monero/libwallet-crypto.a"}
        self.assertTrue(linux_only < imports)
        for target in ("android32", "android64", "linux"):
            with self.subTest(target=target), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                ndk = root / "ndk"
                prefix = root / "prefix"
                if target != "linux":
                    prefix = ndk / "toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr"
                monero = root / "monero"
                libraries = monero / "build/release/lib"
                libraries.mkdir(parents=True)
                env = dict(
                    os.environ,
                    TARGET=target,
                    NDK=str(ndk),
                    PREFIX=str(prefix),
                    MONERO=str(monero),
                    OUT=str(root / "out"),
                    WORK=str(root),
                    SRC=str(root / "src"),
                )
                required = imports if target == "linux" else imports - linux_only
                for name in required:
                    parent = libraries if name.startswith("monero/") else prefix / "lib"
                    parent.mkdir(parents=True, exist_ok=True)
                    (parent / Path(name).name).touch()
                command = ["bash", str(ROOT / "external-libs/build.sh"), "collect"]
                failed = subprocess.run(
                    command,
                    cwd=root,
                    env=env,
                    capture_output=True,
                    text=True,
                    timeout=10,
                )
                self.assertEqual(failed.returncode, 1, repr(failed))
                self.assertCountEqual(
                    failed.stderr.splitlines(),
                    [f"Missing or invalid archive: {name}" for name in required]
                    + [f"incomplete build for {target}"],
                )
                for parent in (libraries, prefix / "lib"):
                    for path in parent.glob("*.a"):
                        path.write_bytes(b"synthetic archive")
                subprocess.run(command, cwd=root, env=env, check=True, timeout=10)

                # Reuse OUT to ensure a previous collection cannot mask a missing source.
                archive = prefix / "lib/libcrypto.a"
                archive.unlink()
                missing = subprocess.run(
                    command, cwd=root, env=env, capture_output=True, text=True, timeout=10
                )
                self.assertEqual(missing.returncode, 1, repr(missing))
                self.assertIn("Missing or invalid archive: libcrypto.a", missing.stderr)

                # A nonempty symlink target must not satisfy a required import.
                archive.symlink_to("libssl.a")
                failed = subprocess.run(
                    command,
                    cwd=root,
                    env=env,
                    capture_output=True,
                    text=True,
                    timeout=10,
                )
                self.assertEqual(failed.returncode, 1, repr(failed))
                self.assertIn("Missing or invalid archive: libcrypto.a", failed.stderr)


class NativeInventoryTest(unittest.TestCase):
    lws_inputs = (
        "external-libs/lws/lws_client.h",
        "external-libs/lws/lws_contract.cpp",
        "external-libs/lws/redact.patch",
        "external-libs/build.sh",
    )

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.sha = subprocess.check_output(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True
        ).strip()
        monero = subprocess.check_output(
            ["git", "rev-parse", "HEAD:external-libs/monero"], cwd=ROOT, text=True
        ).strip()
        rows = [f"source_sha={self.sha}", f"monero_sha={monero}", "monero_describe=fixture"]
        for name in (
            "external-libs/patches/sample.patch",
            *self.lws_inputs,
            "native-out/arm64-v8a/monero/libwallet_api.a",
            "native-out/armeabi-v7a/monero/libwallet_api.a",
            "native-out/arm64-v8a/monero/libwallet.a",
            "native-out/armeabi-v7a/monero/libwallet.a",
            "native-out/include/wallet2_api.h",
            "native-out/VERSION",
        ):
            path = self.root / name.replace("native-out/", "native-artifact/")
            path.parent.mkdir(parents=True, exist_ok=True)
            data = name.encode()
            path.write_bytes(data)
            rows.append(f"{hashlib.sha256(data).hexdigest()}  {name}")
        self.artifact = self.root / "native-artifact"
        self.manifest = self.artifact / "NATIVE-MANIFEST.txt"
        self.manifest.write_text("\n".join(rows) + "\n")

    def check_install(self, expected_error=None):
        # A synthetic rejection can print a workflow command. Keep it inside
        # the assertion so the runner only annotates real test failures.
        result = subprocess.run(
            ["bash", str(ROOT / ".github/scripts/install-native-archives.sh")],
            cwd=self.root,
            env={**os.environ, "GIT_DIR": str(ROOT / ".git"), "GITHUB_SHA": self.sha},
            capture_output=True,
            text=True,
            check=False,
            timeout=10,
        )
        self.assertEqual(result.returncode, 0 if expected_error is None else 1, repr(result))
        self.assertEqual(result.stderr, "")
        if expected_error is not None:
            self.assertIn(expected_error, result.stdout)
            self.assertFalse((self.root / "external-libs/arm64-v8a").exists())
        else:
            self.assertIn(f"Verified native archives for {self.sha}", result.stdout)

    def test_verified_files_only(self):
        self.check_install()
        self.assertTrue((self.root / "external-libs/include/wallet2_api.h").is_file())
        self.assertFalse((self.root / "external-libs/NATIVE-MANIFEST.txt").exists())

    def test_stale_commit(self):
        self.manifest.write_text(self.manifest.read_text().replace(self.sha, "stale"))
        self.check_install("::error::Native archive provenance does not match the checkout")

    def test_extra_file(self):
        (self.artifact / "include/extra.h").touch()
        self.check_install("native-out/include/extra.h")

    def test_tampered_archive(self):
        (self.artifact / "arm64-v8a/monero/libwallet_api.a").write_bytes(b"changed")
        self.check_install("native-out/arm64-v8a/monero/libwallet_api.a")

    def test_changed_patch(self):
        (self.root / "external-libs/patches/sample.patch").write_bytes(b"changed")
        self.check_install("external-libs/patches/sample.patch")

    def test_missing_wallet_even_when_removed_from_manifest(self):
        for abi in ("arm64-v8a", "armeabi-v7a"):
            with self.subTest(abi=abi):
                name = f"{abi}/monero/libwallet.a"
                path = self.artifact / name
                original = self.manifest.read_text()
                data = path.read_bytes()
                try:
                    path.unlink()
                    self.manifest.write_text(
                        "".join(line for line in original.splitlines(True) if name not in line)
                    )
                    self.check_install(f"Missing native artifact {name}")
                finally:
                    self.manifest.write_text(original)
                    path.write_bytes(data)

    def test_changed_lws_input(self):
        for name in self.lws_inputs:
            with self.subTest(name=name):
                path = self.root / name
                original = path.read_bytes()
                try:
                    path.write_bytes(b"changed")
                    self.check_install(name)
                finally:
                    path.write_bytes(original)
