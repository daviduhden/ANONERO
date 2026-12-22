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

import com.sparrowwallet.hummingbird.ResultType
import com.sparrowwallet.hummingbird.URDecoder
import com.sparrowwallet.hummingbird.UREncoder
import dev.uhden.model.AnonUrRegistryTypes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files

class SpendExportFileTest {
    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun staleAndFailedExportFilesAreRemoved() {
        val destination = directory.newFile("export").apply { writeText("stale") }
        val exported =
            prepareSpendExport(destination) { file ->
                assertFalse(file.exists())
                file.writeText("partial")
                false
            }
        assertFalse(exported)
        assertFalse(destination.exists())
    }

    @Test
    fun thrownExportErrorRemovesPartialOutput() {
        val destination = File(directory.root, "export")
        assertThrows(IOException::class.java) {
            prepareSpendExport(destination) { file ->
                file.writeText("partial")
                throw IOException("fixture")
            }
        }
        assertFalse(destination.exists())
    }

    @Test
    fun successRequiresNonemptyOutputAndRetainsIt() {
        val destination = File(directory.root, "export")
        assertFalse(prepareSpendExport(destination) { it.createNewFile() })
        assertFalse(destination.exists())
        assertTrue(prepareSpendExport(destination) { file -> file.writeText("complete").let { true } })
        assertTrue(destination.isRegularNonEmptyExport())
    }

    @Test
    fun qrReadUsesAnActualByteLimit() {
        val exact = byteArrayOf(1, 2, 3, 4)
        assertArrayEquals(exact, ByteArrayInputStream(exact).readBoundedQrExport(4))
        assertNull(ByteArrayInputStream(exact).readBoundedQrExport(3))
        assertNull(ByteArrayInputStream(byteArrayOf()).readBoundedQrExport(4))
    }

    @Test
    fun qrImportSizeMatchesTheExportBound() {
        val limit = 2 * 1024 * 1024
        assertFalse(isValidQrImportSize(0))
        assertFalse(isValidQrImportSize(-1))
        assertTrue(isValidQrImportSize(1))
        assertTrue(isValidQrImportSize(limit))
        assertFalse(isValidQrImportSize(limit + 1))
    }

    @Test
    fun qrFileReadRejectsAFileOneByteOverTheLimitWithoutReadingIt() {
        val file = directory.newFile("oversized")
        RandomAccessFile(file, "rw").use { it.setLength(2L * 1024 * 1024 + 1) }
        assertNull(file.readQrExport())
    }

    @Test
    fun symbolicLinkIsNeitherAValidExportNorAReadableQrPayload() {
        val target = directory.newFile("target").apply { writeText("payload") }
        val link = File(directory.root, "link")
        try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
        } catch (_: UnsupportedOperationException) {
            // If symlinks are unavailable, the absent path must still be rejected.
        } catch (_: IOException) {
            // Same fallback: never emit a skipped JUnit result for an unsupported host.
        } catch (_: SecurityException) {
            // Same fallback: never emit a skipped JUnit result for an unsupported host.
        }
        assertFalse(link.isRegularNonEmptyExport())
        assertNull(link.readQrExport())
    }

    @Test
    fun syntheticUrExportCanBeFragmentedAndDecoded() {
        val payload = ByteArray(317) { index -> ((index * 7 + 11) and 0xff).toByte() }
        val ur = encodeQrExport(AnonUrRegistryTypes.XMR_TX_UNSIGNED, payload)
        assertNotNull(ur)
        val encoder = UREncoder(requireNotNull(ur), QR_MAX_FRAGMENT_LENGTH, QR_MIN_FRAGMENT_LENGTH, 0)
        val decoder = URDecoder()
        var result: URDecoder.Result? = null
        var fragments = 0
        while (result == null && fragments < 2_000) {
            decoder.receivePart(encoder.nextPart().toString())
            result = decoder.result
            fragments++
        }
        assertNotNull(result)
        assertEquals(ResultType.SUCCESS, requireNotNull(result).type)
        assertTrue(fragments > 1)
        assertArrayEquals(payload, requireNotNull(result.ur).toBytes())
        assertFalse(isValidQrImportSize(2 * 1024 * 1024 + 1))
    }
}
