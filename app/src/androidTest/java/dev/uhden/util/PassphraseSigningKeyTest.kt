/*
 * Copyright (c) 2026, David Uhden Collado
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package dev.uhden.util

import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PassphraseSigningKeyTest {
    @Test
    fun newKeysAreSigningOnlyAndRepeatedInitializationPreservesTheVerifier() {
        val provider = KeyStoreHelper.SecurityConstants.KEYSTORE_PROVIDER_ANDROID_KEYSTORE
        val alias = "passphrase-test-" + UUID.randomUUID()
        val store = KeyStore.getInstance(provider)
        store.load(null)
        check(!store.containsAlias(alias))
        try {
            fun signFixture(): ByteArray {
                ensurePassphraseSigningKey(alias)
                val key = store.getKey(alias, null) as PrivateKey
                val factory = KeyFactory.getInstance(key.algorithm, provider)
                val info = factory.getKeySpec(key, KeyInfo::class.java)
                assertEquals(3072, info.keySize)
                assertTrue((info.purposes and KeyProperties.PURPOSE_SIGN) != 0)
                assertEquals(0, info.purposes and (KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT))
                val signature = Signature.getInstance(KeyStoreHelper.SecurityConstants.SIGNATURE_SHA256_WITH_RSA)
                signature.initSign(key)
                signature.update(byteArrayOf(1, 2, 3))
                return signature.sign()
            }

            assertArrayEquals(signFixture(), signFixture())
        } finally {
            store.deleteEntry(alias)
        }
    }
}
