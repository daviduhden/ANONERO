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
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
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
 * 600,000 iterations, AES-256-GCM with a 12-byte IV and 128-bit tag. The legacy string
 * methods and the `Salted__` v1 reader exist only to keep old backups restorable; do not
 * use them for new data.
 */
object EncryptUtil {
    const val DEFAULT_ITR = 11000
    const val SALT_PREFIX = "Salted__"
    const val BUFFER_SIZE = 4096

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
    ): SecretKeySpec =
        SecretKeySpec(
            SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(passphrase.toCharArray(), salt, V2_ITERATIONS, 256))
                .encoded,
            "AES",
        )

    fun encrypt(
        password: String,
        toEncrypt: String,
    ): String {
        val salt = SecureRandom().generateSeed(8)
        // Derive 48 byte key
        var keySpec: SecretKeySpec?
        var ivSpec: IvParameterSpec?
        PKCS5S2ParametersGenerator(SHA256Digest()).let { generator ->
            generator.init(password.toByteArray(), salt, DEFAULT_ITR)
            (generator.generateDerivedMacParameters(48 * 8) as KeyParameter).key.let { secretKey ->
                val bytes = secretKey.copyOfRange(0, 32)
                keySpec = SecretKeySpec(bytes, "AES")
                ivSpec = IvParameterSpec(secretKey.copyOfRange(32, secretKey.size))
                generator.password.fill('*'.code.toByte())
                secretKey.fill('*'.code.toByte())
            }
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec)
        val cipherText = cipher.doFinal(toEncrypt.toByteArray())
        return Base64
            .encode(SALT_PREFIX.toByteArray() + salt + cipherText)
            .decodeToString()
            .replace("(.{64})".toRegex(), "$1\n")
    }

    fun decrypt(
        password: String,
        toDecrypt: String,
    ): String {
        val encryptedBytes = Base64.decode(toDecrypt.lines().joinToString(""))
        require(encryptedBytes.size >= 32 && (encryptedBytes.size - 16) % 16 == 0) { "Invalid legacy backup length" }
        require(encryptedBytes.copyOfRange(0, 8).contentEquals(SALT_PREFIX.toByteArray())) { "Unknown backup format" }
        val salt = encryptedBytes.copyOfRange(8, 16)
        // Derive 48 byte key
        var keySpec: SecretKeySpec?
        var ivSpec: IvParameterSpec?
        PKCS5S2ParametersGenerator(SHA256Digest()).let { generator ->
            generator.init(password.toByteArray(), salt, DEFAULT_ITR)
            (generator.generateDerivedMacParameters(48 * 8) as KeyParameter).key.let { secretKey ->
                // Decryption key is bytes 0 - 31 of the derived secret key.
                val bytes = secretKey.copyOfRange(0, 32)
                keySpec = SecretKeySpec(bytes, "AES")
                // Initialization vector (IV) is bytes 32 - 47 of the derived secret key.
                ivSpec = IvParameterSpec(secretKey.copyOfRange(32, secretKey.size))
                generator.password.fill('*'.code.toByte())
                secretKey.fill('*'.code.toByte())
            }
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
        return cipher.doFinal(encryptedBytes, 16, encryptedBytes.size - 16).toString(Charsets.UTF_8)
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
     * Decrypts the envelope selected by its magic. Keep [outputFile] in private staging
     * and discard it on failure. Authenticated v2 payloads move into place only after
     * [javax.crypto.Cipher.doFinal] verifies the GCM tag; only the legacy v1 CBC format
     * writes directly because it has no authentication tag. Returns true only for the
     * authenticated format.
     */
    fun decryptFile(
        key: String,
        inputFile: File,
        outputFile: File,
        maxOutputBytes: Long = Long.MAX_VALUE,
    ): Boolean {
        if (maxOutputBytes < 0L) throw IllegalArgumentException("Invalid backup output limit")
        val magic = ByteArray(V2_MAGIC.length)
        FileInputStream(inputFile).use { input ->
            if (!readFully(input, magic)) throw IllegalArgumentException("Backup header is truncated")
        }
        if (magic.decodeToString() == V2_MAGIC) {
            decryptFileV2(key, inputFile, outputFile, maxOutputBytes)
            return true
        }
        decryptFileV1(key, inputFile, outputFile, maxOutputBytes)
        return false
    }

    private fun readFully(
        input: java.io.InputStream,
        buffer: ByteArray,
    ): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read <= 0) return false
            offset += read
        }
        return true
    }

    private fun skipFully(
        input: java.io.InputStream,
        count: Long,
    ) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() < 0) throw IllegalArgumentException("Backup header is truncated")
                remaining -= 1
            } else {
                remaining -= skipped
            }
        }
    }

    private fun decryptFileV2(
        key: String,
        inputFile: File,
        outputFile: File,
        maxOutputBytes: Long,
    ) {
        val parent =
            outputFile.absoluteFile.parentFile
                ?: throw IllegalArgumentException("Invalid backup output path")
        val staged = File.createTempFile("${outputFile.name}.", ".tmp", parent)
        try {
            FileInputStream(inputFile).use { input ->
                skipFully(input, V2_MAGIC.length.toLong())
                val salt = ByteArray(V2_SALT_BYTES)
                val iv = ByteArray(V2_IV_BYTES)
                if (!readFully(input, salt) || !readFully(input, iv)) {
                    throw IllegalArgumentException("Backup header is truncated")
                }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, v2Key(key, salt), GCMParameterSpec(V2_TAG_BITS, iv))
                BufferedInputStream(input).use { encrypted ->
                    staged.outputStream().use { plaintext ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var written = 0L

                        fun writeBounded(
                            bytes: ByteArray,
                            length: Int,
                        ) {
                            written += length
                            if (written > maxOutputBytes) {
                                throw IllegalArgumentException("Backup plaintext is too large")
                            }
                            plaintext.write(bytes, 0, length)
                        }
                        while (true) {
                            val read = encrypted.read(buffer)
                            if (read < 0) break
                            if (read == 0) throw IllegalArgumentException("Backup stream stalled")
                            val updated = cipher.update(buffer, 0, read)
                            if (updated != null && updated.isNotEmpty()) {
                                writeBounded(updated, updated.size)
                            }
                        }
                        val finalBytes = cipher.doFinal()
                        if (finalBytes != null && finalBytes.isNotEmpty()) {
                            writeBounded(finalBytes, finalBytes.size)
                        }
                    }
                }
            }
            Files.move(
                staged.toPath(),
                outputFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (failure: Exception) {
            staged.delete()
            throw failure
        }
    }

    private fun decryptFileV1(
        key: String,
        inputFile: File,
        outputFile: File,
        maxOutputBytes: Long,
    ) {
        FileInputStream(inputFile).use { fis ->
            val prefix = ByteArray(16)
            if (!readFully(fis, prefix)) throw IllegalArgumentException("Backup header is truncated")
            if (!prefix.copyOfRange(0, 8).contentEquals(SALT_PREFIX.toByteArray())) {
                throw IllegalArgumentException("Unknown backup format")
            }
            // Extract salt from the input file, 0-8 is the salt prefix, 8-16 is the salt
            val salt = prefix.copyOfRange(8, 16)
            var keySpec: SecretKeySpec?
            var ivSpec: IvParameterSpec?
            PKCS5S2ParametersGenerator(SHA256Digest()).let { generator ->
                generator.init(key.toByteArray(), salt, DEFAULT_ITR)
                (generator.generateDerivedMacParameters(48 * 8) as KeyParameter).key.let { secretKey ->
                    val bytes = secretKey.copyOfRange(0, 32)
                    keySpec = SecretKeySpec(bytes, "AES")
                    ivSpec = IvParameterSpec(secretKey.copyOfRange(32, secretKey.size))
                    generator.password.fill('*'.code.toByte())
                    secretKey.fill('*'.code.toByte())
                }
            }
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
            val cis = CipherInputStream(BufferedInputStream(fis), cipher)
            cis.use { decrypted ->
                outputFile.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var written = 0L
                    while (true) {
                        val read = decrypted.read(buffer)
                        if (read < 0) break
                        if (read == 0) throw IllegalArgumentException("Backup stream stalled")
                        written += read
                        if (written > maxOutputBytes) {
                            throw IllegalArgumentException("Backup plaintext is too large")
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
        }
    }
}
