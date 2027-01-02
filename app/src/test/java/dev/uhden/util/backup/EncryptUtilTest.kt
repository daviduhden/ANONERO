/*
 * Copyright (c) 2026, David Uhden Collado
 * Copyright (c) 2022-2026, r4v3r23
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

package dev.uhden.util.backup

import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.params.KeyParameter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class EncryptUtilTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(
        name: String,
        bytes: ByteArray,
    ): File = tmp.newFile(name).apply { writeBytes(bytes) }

    @Test
    fun `v2 roundtrips`() {
        val payload = "the seed and everything else".toByteArray()
        val input = file("in", payload)
        val enc = tmp.newFile("enc")
        val dec = tmp.newFile("dec")
        EncryptUtil.encryptFile("passphrase", input, enc)
        assertTrue(enc.readBytes().decodeToString().startsWith("ANONBAK2"))
        assertTrue(EncryptUtil.decryptFile("passphrase", enc, dec))
        assertArrayEquals(payload, dec.readBytes())
    }

    @Test
    fun `v2 refuses a wrong passphrase instead of yielding garbage`() {
        val enc = tmp.newFile("enc")
        EncryptUtil.encryptFile("right", file("in", ByteArray(64) { it.toByte() }), enc)
        try {
            EncryptUtil.decryptFile("wrong", enc, tmp.newFile("dec"))
            fail("a wrong passphrase must not produce output")
        } catch (expected: Exception) {
        }
    }

    @Test
    fun `truncated and unknown envelopes are rejected before output is trusted`() {
        listOf(
            ByteArray(0),
            ByteArray(7),
            "ANONBAK2".toByteArray(),
            "ANONBAK2".toByteArray() + ByteArray(15),
            "ANONBAK2".toByteArray() + ByteArray(27),
            "Salted__".toByteArray(),
            "Salted__".toByteArray() + ByteArray(7),
            "Unknown!".toByteArray() + ByteArray(8),
        ).forEachIndexed { index, bytes ->
            val input = file("malformed-$index", bytes)
            assertThrows(IllegalArgumentException::class.java) {
                EncryptUtil.decryptFile("passphrase", input, tmp.newFile())
            }
        }
    }

    @Test
    fun `legacy decrypt rejects wrong password and invalid length`() {
        val payload = "legacy backup content".toByteArray()
        val salt = ByteArray(8) { (it + 2).toByte() }
        val generator = PKCS5S2ParametersGenerator(SHA256Digest())
        generator.init("passphrase".toByteArray(), salt, EncryptUtil.DEFAULT_ITR)
        val secret = (generator.generateDerivedMacParameters(48 * 8) as KeyParameter).key
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(secret.copyOfRange(0, 32), "AES"),
            IvParameterSpec(secret.copyOfRange(32, 48)),
        )
        val encoded = Base64.getEncoder().encodeToString("Salted__".toByteArray() + salt + cipher.doFinal(payload))
        assertEquals(payload.decodeToString(), EncryptUtil.decrypt("passphrase", encoded))
        assertEquals(payload.decodeToString(), EncryptUtil.decrypt("passphrase", encoded.chunked(16).joinToString("\r\n")))
        assertThrows(IllegalArgumentException::class.java) { EncryptUtil.decrypt("passphrase", "AAAA") }
        assertThrows(IllegalArgumentException::class.java) { EncryptUtil.decrypt("passphrase", "A".repeat(2 * 1024 * 1024 + 1)) }
    }

    @Test
    fun `v2 refuses a tampered file`() {
        val enc = tmp.newFile("enc")
        EncryptUtil.encryptFile("passphrase", file("in", "irreplaceable".toByteArray()), enc)
        val bytes = enc.readBytes()
        bytes[bytes.size - 20] = (bytes[bytes.size - 20].toInt() xor 1).toByte()
        enc.writeBytes(bytes)
        try {
            EncryptUtil.decryptFile("passphrase", enc, tmp.newFile("dec"))
            fail("a tampered backup must fail, not restore silently altered data")
        } catch (expected: Exception) {
        }
    }

    @Test
    fun `v2 authentication failure leaves no plaintext output`() {
        val enc = tmp.newFile("enc")
        EncryptUtil.encryptFile("passphrase", file("in", "irreplaceable".toByteArray()), enc)
        val bytes = enc.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        enc.writeBytes(bytes)
        val dec = File(tmp.root, "tampered-output")
        assertThrows(Exception::class.java) {
            EncryptUtil.decryptFile("passphrase", enc, dec)
        }
        assertFalse(dec.exists())
        val previous = file("previous", byteArrayOf(1, 2, 3))
        val names = tmp.root.list()!!.toSet()
        assertThrows(Exception::class.java) { EncryptUtil.decryptFile("passphrase", enc, previous) }
        assertArrayEquals(byteArrayOf(1, 2, 3), previous.readBytes())
        assertEquals(names, tmp.root.list()!!.toSet())
    }

    @Test
    fun `v2 decrypt enforces plaintext size cap without creating output`() {
        val enc = tmp.newFile("bounded-enc")
        EncryptUtil.encryptFile("passphrase", file("bounded-in", ByteArray(256) { 7 }), enc)
        val dec = File(tmp.root, "bounded-dec")
        assertThrows(IllegalArgumentException::class.java) {
            EncryptUtil.decryptFile("passphrase", enc, dec, maxOutputBytes = 64L)
        }
        assertFalse(dec.exists())
    }

    // Construct the legacy CBC fixture independently of the current AEAD writer.
    @Test
    fun `v1 backups still restore`() {
        val payload = "legacy backup content, PKCS5 padded".toByteArray()
        val salt = ByteArray(8) { (it + 1).toByte() }
        val generator = PKCS5S2ParametersGenerator(SHA256Digest())
        generator.init("passphrase".toByteArray(), salt, EncryptUtil.DEFAULT_ITR)
        val secret = (generator.generateDerivedMacParameters(48 * 8) as KeyParameter).key
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(secret.copyOfRange(0, 32), "AES"),
            IvParameterSpec(secret.copyOfRange(32, 48)),
        )
        val legacy = file("legacy", "Salted__".toByteArray() + salt + cipher.doFinal(payload))
        val dec = tmp.newFile("dec")
        assertTrue(!EncryptUtil.decryptFile("passphrase", legacy, dec))
        assertArrayEquals(payload, dec.readBytes())
        val encoded = Base64.getEncoder()
        val bytes = legacy.readBytes()
        assertFalse(EncryptUtil.decryptFile("passphrase", legacy, dec, maxOutputBytes = payload.size.toLong()))
        assertArrayEquals(payload, dec.readBytes())
        val previous = file("previous", byteArrayOf(1, 2, 3))
        val names = tmp.root.list()!!.toSet()
        assertThrows(IllegalArgumentException::class.java) {
            EncryptUtil.decryptFile("passphrase", legacy, previous, maxOutputBytes = payload.size - 1L)
        }
        assertArrayEquals(byteArrayOf(1, 2, 3), previous.readBytes())
        assertEquals(names, tmp.root.list()!!.toSet())
        assertEquals(payload.decodeToString(), EncryptUtil.decrypt("passphrase", encoded.encodeToString(bytes)))
        assertThrows(IllegalArgumentException::class.java) {
            EncryptUtil.decrypt("passphrase", encoded.encodeToString(bytes.copyOf(16)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            EncryptUtil.decrypt("passphrase", encoded.encodeToString(bytes.copyOf().also { it[0] = 0 }))
        }

        // Encode one block whose last byte claims two padding bytes, but only one is present.
        val raw = Cipher.getInstance("AES/CBC/NoPadding")
        raw.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret.copyOfRange(0, 32), "AES"), IvParameterSpec(secret.copyOfRange(32, 48)))
        val inconsistent = raw.doFinal(ByteArray(16).also { it[15] = 2 })
        assertThrows(BadPaddingException::class.java) {
            EncryptUtil.decrypt("passphrase", encoded.encodeToString(bytes.copyOf(16) + inconsistent))
        }
        legacy.writeBytes(bytes.copyOf(16) + inconsistent)
        assertThrows(BadPaddingException::class.java) { EncryptUtil.decryptFile("passphrase", legacy, previous) }
        assertArrayEquals(byteArrayOf(1, 2, 3), previous.readBytes())
        legacy.writeBytes(bytes.copyOf(bytes.size - 1))
        assertThrows(IllegalArgumentException::class.java) { EncryptUtil.decryptFile("passphrase", legacy, previous) }
        assertArrayEquals(byteArrayOf(1, 2, 3), previous.readBytes())
        assertEquals(names, tmp.root.list()!!.toSet())
    }
}
