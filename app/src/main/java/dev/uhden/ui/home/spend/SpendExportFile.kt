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

package dev.uhden.ui.home.spend

import com.sparrowwallet.hummingbird.UR
import com.sparrowwallet.hummingbird.UREncoder
import dev.uhden.AnonConfig
import dev.uhden.model.AnonUrRegistryTypes
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption

private const val MAX_QR_EXPORT_BYTES = 2 * 1024 * 1024
internal const val QR_MIN_FRAGMENT_LENGTH = 10
internal const val QR_MAX_FRAGMENT_LENGTH = 60

internal fun isValidQrImportSize(size: Int): Boolean = size in 1..MAX_QR_EXPORT_BYTES

/** Builds a UR and verifies animated QR fragmentation before exposing it to the UI. */
internal fun encodeQrExport(
    type: AnonUrRegistryTypes,
    payload: ByteArray,
): UR? =
    try {
        val ur = UR.fromBytes(type.type, payload)
        UREncoder(ur, QR_MAX_FRAGMENT_LENGTH, QR_MIN_FRAGMENT_LENGTH, 0).nextPart()
        ur
    } catch (_: Exception) {
        null
    }

internal fun prepareUnsignedExport(
    cacheDir: File,
    write: (File) -> Boolean,
): Boolean = prepareSpendExport(File(cacheDir, AnonConfig.EXPORT_UNSIGNED_TX_FILE), write)

/**
 * Replaces a scratch artifact and accepts it only when the writer reports success and
 * produces a nonempty regular file. Discards incomplete output and preserves the
 * original exception if cleanup also fails.
 */
internal fun prepareSpendExport(
    file: File,
    write: (File) -> Boolean,
): Boolean {
    val path = file.toPath()
    Files.deleteIfExists(path)
    try {
        val complete = write(file) && file.isRegularNonEmptyExport()
        if (!complete) Files.deleteIfExists(path)
        return complete
    } catch (failure: Throwable) {
        try {
            Files.deleteIfExists(path)
        } catch (cleanup: IOException) {
            failure.addSuppressed(cleanup)
        } catch (cleanup: SecurityException) {
            failure.addSuppressed(cleanup)
        }
        throw failure
    }
}

internal fun File.isRegularNonEmptyExport(): Boolean = Files.isRegularFile(toPath(), LinkOption.NOFOLLOW_LINKS) && length() > 0L

/** Larger files can be exported directly without building a QR payload in memory. */
internal fun File.readQrExport(): ByteArray? {
    if (!isRegularNonEmptyExport() || length() > MAX_QR_EXPORT_BYTES) return null
    return try {
        Files.newInputStream(toPath(), LinkOption.NOFOLLOW_LINKS).use {
            it.readBoundedQrExport(MAX_QR_EXPORT_BYTES)
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

internal fun InputStream.readBoundedQrExport(limit: Int): ByteArray? {
    require(limit > 0)
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var remaining = limit
    while (remaining > 0) {
        val read = read(buffer, 0, minOf(buffer.size, remaining))
        if (read < 0) break
        if (read == 0) throw IOException("Export stream returned no bytes")
        output.write(buffer, 0, read)
        remaining -= read
    }
    // Read one extra byte to distinguish an exact fit from a truncated payload.
    if (remaining == 0 && read() != -1) return null
    return output.toByteArray().takeIf { it.isNotEmpty() }
}
