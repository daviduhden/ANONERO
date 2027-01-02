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
import org.bouncycastle.util.encoders.Base64
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Backup encryption formats.
 *
 * New backups use `encryptFile`/`decryptFile`: `ANONBAK2` magic, PBKDF2-HMAC-SHA256 at
 * 600,000 iterations, AES-256-GCM with a 12-byte IV and 128-bit tag. The legacy
 * `Salted__` v1 string and file readers exist only to keep old backups restorable.
 */
object EncryptUtil {
    const val DEFAULT_ITR = 11000
    const val SALT_PREFIX = "Salted__"
    const val BUFFER_SIZE = 4096

    private const val LEGACY_BLOCK_BYTES = 16
    private const val LEGACY_SALT_BYTES = 8
    private const val LEGACY_HEADER_BYTES = 16
    private const val MAX_LEGACY_TEXT_CHARS = 2 * 1024 * 1024

    // The magic selects the encryption envelope. The archive metadata independently
    // records the credential used for the enclosed wallet files.
    private const val V2_MAGIC = "ANONBAK2"
    private const val V2_ITERATIONS = 600_000
    private const val V2_SALT_BYTES = 16
    private const val V2_IV_BYTES = 12
    private const val V2_TAG_BITS = 128

    private fun v2Key(
        passphrase: String,
        salt: ByteArray,
    ): SecretKeySpec {
        val password = passphrase.toCharArray()
        val spec =
            try {
                PBEKeySpec(password, salt, V2_ITERATIONS, 256)
            } finally {
                password.fill('\u0000')
            }
        try {
            val encoded = checkNotNull(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
            try {
                return SecretKeySpec(encoded, "AES")
            } finally {
                encoded.fill(0)
            }
        } finally {
            spec.clearPassword()
        }
    }

    /** Read historical Base64 text only. New backups always use [encryptFile]. */
    fun decrypt(
        password: String,
        toDecrypt: String,
    ): String {
        require(toDecrypt.length in 1..MAX_LEGACY_TEXT_CHARS) { "Invalid legacy backup length" }
        val bytes = Base64.decode(toDecrypt)
        try {
            val size = bytes.size - LEGACY_HEADER_BYTES
            requireLegacyLength(size.toLong())
            require(bytes.copyOfRange(0, SALT_PREFIX.length).contentEquals(SALT_PREFIX.toByteArray())) {
                "Unknown backup format"
            }
            val salt = bytes.copyOfRange(SALT_PREFIX.length, LEGACY_HEADER_BYTES)
            val plaintext = legacyDecryptor(password, salt).doFinal(bytes, LEGACY_HEADER_BYTES, size)
            try {
                return plaintext.toString(Charsets.UTF_8)
            } finally {
                plaintext.fill(0)
            }
        } finally {
            bytes.fill(0)
        }
    }

    private fun requireLegacyLength(size: Long) {
        require(size >= LEGACY_BLOCK_BYTES && size % LEGACY_BLOCK_BYTES == 0L) { "Invalid legacy backup length" }
    }

    /** Both v1 readers use the original provider-checked padding. The format has no authentication tag. */
    private fun legacyDecryptor(
        password: String,
        salt: ByteArray,
    ): Cipher {
        val passwordBytes = password.toByteArray()
        try {
            val generator = PKCS5S2ParametersGenerator(SHA256Digest())
            generator.init(passwordBytes, salt, DEFAULT_ITR)
            val material = (generator.generateDerivedMacParameters(48 * 8) as KeyParameter).key
            try {
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(material, 0, 32, "AES"), IvParameterSpec(material, 32, 16))
                return cipher
            } finally {
                material.fill(0)
            }
        } finally {
            passwordBytes.fill(0)
        }
    }

    // Envelope layout in bytes: ANONBAK2 || salt(16) || iv(12) || GCM ciphertext and tag.
    fun encryptFile(
        key: String,
        inputFile: File,
        outputFile: File,
    ) {
        val salt = ByteArray(V2_SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(V2_IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, v2Key(key, salt), GCMParameterSpec(V2_TAG_BITS, iv))
        FileInputStream(inputFile).use { input ->
            FileOutputStream(outputFile).use { fileOut ->
                fileOut.write(V2_MAGIC.toByteArray())
                fileOut.write(salt)
                fileOut.write(iv)
                CipherOutputStream(BufferedOutputStream(fileOut), cipher).use { encrypted ->
                    input.copyTo(encrypted, BUFFER_SIZE)
                }
            }
        }
    }

    /**
     * Read the header and payload from one open file. Only replace [outputFile] after
     * the provider has finalized the private staging file. Only v2 authenticates it.
     */
    fun decryptFile(
        key: String,
        inputFile: File,
        outputFile: File,
        maxOutputBytes: Long = Long.MAX_VALUE,
    ): Boolean {
        require(maxOutputBytes >= 0L) { "Invalid backup output limit" }
        val parent = outputFile.absoluteFile.parentFile ?: throw IllegalArgumentException("Invalid backup output path")
        val staged = Files.createTempFile(parent.toPath(), "backup-", ".tmp")
        try {
            val authenticated =
                FileInputStream(inputFile).use { input ->
                    val magic = readHeader(input, V2_MAGIC.length)
                    val v2 = magic.contentEquals(V2_MAGIC.toByteArray())
                    val size = input.channel.size()
                    val cipher =
                        if (v2) {
                            val salt = readHeader(input, V2_SALT_BYTES)
                            val iv = readHeader(input, V2_IV_BYTES)
                            val plaintextSize = size - V2_MAGIC.length - V2_SALT_BYTES - V2_IV_BYTES - V2_TAG_BITS / 8
                            require(plaintextSize in 0..maxOutputBytes) { "Invalid backup length" }
                            Cipher.getInstance("AES/GCM/NoPadding").apply {
                                init(Cipher.DECRYPT_MODE, v2Key(key, salt), GCMParameterSpec(V2_TAG_BITS, iv))
                            }
                        } else {
                            require(magic.contentEquals(SALT_PREFIX.toByteArray())) { "Unknown backup format" }
                            val ciphertextSize = size - LEGACY_HEADER_BYTES
                            requireLegacyLength(ciphertextSize)
                            require(ciphertextSize - LEGACY_BLOCK_BYTES <= maxOutputBytes) { "Backup plaintext is too large" }
                            legacyDecryptor(key, readHeader(input, LEGACY_SALT_BYTES))
                        }
                    Files.newOutputStream(staged, LinkOption.NOFOLLOW_LINKS, StandardOpenOption.WRITE).use { output ->
                        decryptPayload(input, output, cipher, size - input.channel.position(), maxOutputBytes)
                    }
                    v2
                }
            Files.move(staged, outputFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return authenticated
        } catch (failure: Throwable) {
            try {
                Files.deleteIfExists(staged)
            } catch (cleanup: Exception) {
                failure.addSuppressed(cleanup)
            }
            throw failure
        }
    }

    private fun readHeader(
        input: InputStream,
        size: Int,
    ): ByteArray {
        val bytes = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val read = input.read(bytes, offset, size - offset)
            require(read > 0) { "Backup header is truncated" }
            offset += read
        }
        return bytes
    }

    private fun decryptPayload(
        input: InputStream,
        output: OutputStream,
        cipher: Cipher,
        ciphertextSize: Long,
        maxOutputBytes: Long,
    ) {
        var remaining = ciphertextSize
        var written = 0L

        fun writeBounded(bytes: ByteArray?) {
            if (bytes == null || bytes.isEmpty()) return
            try {
                require(bytes.size <= maxOutputBytes - written) { "Backup plaintext is too large" }
                output.write(bytes)
                written += bytes.size
            } finally {
                bytes.fill(0)
            }
        }

        val buffer = ByteArray(BUFFER_SIZE)
        try {
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                require(read > 0 && read <= remaining) { "Invalid backup stream length" }
                remaining -= read
                writeBounded(cipher.update(buffer, 0, read))
            }
            require(remaining == 0L) { "Backup stream is truncated" }
            writeBounded(cipher.doFinal())
        } finally {
            buffer.fill(0)
        }
    }
}
