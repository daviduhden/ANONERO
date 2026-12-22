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

"""CI-only mutation coverage for the static JNI contract guard."""

import importlib.util
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location(
    "jni_contract", ROOT / "scripts/check-jni-contract.py"
)
assert SPEC is not None and SPEC.loader is not None
JNI = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(JNI)


class ConstructorContractTest(unittest.TestCase):
    def setUp(self):
        # Apply source mutations to isolated copies so each case starts with the
        # current Kotlin/JNI pair.
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        root = Path(self.directory.name)
        self.models = root / "dev/uhden/model"
        self.models.mkdir(parents=True)
        for name in (*JNI.MODEL_CONSTRUCTORS, "WalletListener"):
            source = JNI.KOTLIN_ROOT / "dev/uhden/model" / f"{name}.kt"
            (self.models / source.name).write_text(
                source.read_text(encoding="utf-8"), encoding="utf-8"
            )
        self.cpp = root / "adapter.cpp"
        self.cpp.write_text(JNI.CPP.read_text(encoding="utf-8"), encoding="utf-8")
        proguard = root / "app/proguard-rules.pro"
        proguard.parent.mkdir(parents=True, exist_ok=True)
        proguard.write_text(
            (ROOT / "app/proguard-rules.pro").read_text(encoding="utf-8"), encoding="utf-8"
        )
        self.proguard = proguard
        root_patch = patch.object(JNI, "ROOT", root)
        root_patch.start()
        self.addCleanup(root_patch.stop)
        self.kotlin_patch = patch.object(JNI, "KOTLIN_ROOT", root)
        self.native_patch = patch.object(JNI, "CPP", self.cpp)
        self.kotlin_patch.start()
        self.native_patch.start()
        self.addCleanup(self.kotlin_patch.stop)
        self.addCleanup(self.native_patch.stop)

    def mutate(self, path, before, after):
        source = path.read_text(encoding="utf-8")
        self.assertIn(before, source)
        path.write_text(source.replace(before, after, 1), encoding="utf-8")

    def signature_errors(self):
        exports, errors = JNI.native_exports()
        self.assertEqual(errors, [])
        return JNI.kotlin_external_symbols(exports)[1]

    def test_wallet_export_types_match(self):
        self.assertEqual(self.signature_errors(), [])

    def test_native_receiver_drift_is_rejected(self):
        self.mutate(
            self.cpp,
            "Wallet_isAddressValid(JNIEnv *env, jclass",
            "Wallet_isAddressValid(JNIEnv *env, jobject",
        )
        self.assertTrue(any("isAddressValid" in error for error in self.signature_errors()))

    def test_wrong_return_width_is_rejected(self):
        self.mutate(self.models / "Wallet.kt", "getBalanceAll(): Long", "getBalanceAll(): Int")
        self.assertTrue(any("getBalanceAll" in error for error in self.signature_errors()))

    def test_wrong_array_type_is_rejected(self):
        self.mutate(self.cpp, "jlongArray amounts", "jbyteArray amounts")
        self.assertTrue(any("expected JNI types" in error for error in self.signature_errors()))

    def test_duplicate_export_is_rejected(self):
        with self.cpp.open("a", encoding="utf-8") as adapter:
            adapter.write(
                "\nJNIEXPORT jlong JNICALL Java_dev_uhden_model_Wallet_getBalanceAll(JNIEnv *, jobject) {}\n"
            )
        self.assertTrue(any("duplicate JNI" in error for error in JNI.native_exports()[1]))

    def test_coin_selection_contract(self):
        self.assertEqual(JNI.coin_selection_errors(), [])

    def test_nullable_key_images_require_review(self):
        self.mutate(
            self.models / "Wallet.kt",
            "keyImages: ArrayList<String>,\n    ): Long",
            "keyImages: ArrayList<String>?,\n    ): Long",
        )
        self.assertTrue(any("non-null" in error for error in JNI.coin_selection_errors()))

    def test_missing_selection_cannot_be_automatic(self):
        self.mutate(self.cpp, "arrayList == nullptr || class_ArrayList", "class_ArrayList")
        self.assertTrue(any("missing list" in error for error in JNI.coin_selection_errors()))

    def test_duplicate_key_images_cannot_be_silently_removed(self):
        self.mutate(self.cpp, "!selected.emplace(canonical, hexLength).second", "false")
        self.assertTrue(any("duplicate key" in error for error in JNI.coin_selection_errors()))

    def test_wallet2_must_receive_the_validated_selection(self):
        self.mutate(self.cpp, "_key_images);", "{});")
        self.assertTrue(
            any("pass the converted selection" in error for error in JNI.coin_selection_errors())
        )

    def test_r8_keep_rules_match_jni_lookup(self):
        self.assertEqual(JNI.r8_keep_errors(), [])
        self.mutate(
            self.proguard,
            "-keep class dev.uhden.model.CoinsInfo { *; }",
            "-keep class dev.uhden.model.Other { *; }",
        )
        self.assertTrue(any("CoinsInfo" in error for error in JNI.r8_keep_errors()))

    def test_r8_keep_fields_are_bound_to_each_jni_class(self):
        self.mutate(
            self.proguard,
            " -keepclassmembers class dev.uhden.model.Wallet {\n     long handle;\n",
            " -keepclassmembers class dev.uhden.model.Wallet {\n",
        )
        errors = JNI.r8_keep_errors()
        self.assertTrue(
            any("Wallet.handle" in error and "missing JNI field keep" in error for error in errors)
        )

    def test_current_contracts_match(self):
        self.assertEqual(JNI.model_constructor_errors(), [])

    def test_same_descriptor_parameter_reorder_is_rejected(self):
        self.mutate(
            self.models / "CoinsInfo.kt",
            "val hash: String,\n    val pub_key: String,",
            "val pub_key: String,\n    val hash: String,",
        )
        self.assertTrue(any("order changed" in error for error in JNI.model_constructor_errors()))

    def test_primitive_boxing_requires_review(self):
        self.mutate(self.models / "CoinsInfo.kt", "val amount: Long,", "val amount: Long?,")
        self.assertTrue(
            any("nullable primitive" in error for error in JNI.model_constructor_errors())
        )

    def test_native_descriptor_drift_is_rejected(self):
        self.mutate(self.cpp, '"(JLjava/lang/String;)V"', '"(ILjava/lang/String;)V"')
        self.assertTrue(
            any("expected JNI constructor" in error for error in JNI.model_constructor_errors())
        )

    def test_wallet_callbacks_match(self):
        self.assertEqual(JNI.wallet_callback_errors(), [])

    def test_wallet_callback_wrong_native_lookup_is_rejected(self):
        self.mutate(self.cpp, '"newBlock", "(J)V"', '"newBlock", "(I)V"')
        self.assertTrue(any("newBlock" in error for error in JNI.wallet_callback_errors()))

    def test_wallet_callback_boxing_requires_review(self):
        self.mutate(self.models / "WalletListener.kt", "height: Long", "height: Long?")
        self.assertTrue(any("newBlock" in error for error in JNI.wallet_callback_errors()))

    def test_unsupported_constructor_type_is_rejected(self):
        self.mutate(self.models / "CoinsInfo.kt", "val amount: Long,", "val amount: Double,")
        self.assertTrue(any("unsupported" in error for error in JNI.model_constructor_errors()))


if __name__ == "__main__":
    unittest.main()
