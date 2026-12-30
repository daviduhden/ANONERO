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

package dev.uhden.ui.home.spend.qr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class SpendQrExchangeTest {
    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun onlyTheExpectedWalletRoleCanExportEachPayload() {
        for (type in ExportType.entries) {
            val nero = type == ExportType.UN_SIGNED_TX || type == ExportType.OUTPUT
            assertEquals(nero, exportAllowed(type, viewOnly = true))
            assertEquals(!nero, exportAllowed(type, viewOnly = false))
        }
    }

    @Test
    fun cachedPathReuseDoesNotReuseThePickerAuthorization() {
        val path = directory.newFile("example")
        assertNull(path.exportIdentity())
        path.writeText("one")
        val first = checkNotNull(path.exportIdentity())
        assertEquals(first, path.exportIdentity())
        val old = File(directory.root, "old")
        Files.move(path.toPath(), old.toPath())
        path.writeText("two")
        Files.setLastModifiedTime(path.toPath(), first.modified)
        assertNotEquals(first, path.exportIdentity())
        assertTrue(path.delete())
        Files.createSymbolicLink(path.toPath(), old.toPath())
        assertNull(path.exportIdentity())
    }

    @Test
    fun successfulCopyRequiresExactlyTheExpectedBytes() {
        val input = byteArrayOf(1, 2, 3)
        val output = ByteArrayOutputStream()
        assertTrue(copyCurrentExport(input.inputStream(), output, 3L) { true })
        assertArrayEquals(input, output.toByteArray())
        for (length in listOf(-1L, 0L, 2L, 4L)) {
            assertFalse(copyCurrentExport(input.inputStream(), ByteArrayOutputStream(), length) { true })
        }
    }

    @Test
    fun stopBeforeWritingWhenTheOwnerChangesDuringARead() {
        val output = ByteArrayOutputStream()
        var checks = 0
        assertFalse(copyCurrentExport(byteArrayOf(1).inputStream(), output, 1L) { ++checks == 1 })
        assertEquals(0, output.size())
    }

    @Test
    fun doNotContinueOrReportSuccessAfterAPartialWrite() {
        val input = ByteArray(DEFAULT_BUFFER_SIZE + 1) { 1 }
        val output = ByteArrayOutputStream()
        assertFalse(copyCurrentExport(input.inputStream(), output, input.size.toLong()) { output.size() == 0 })
        assertEquals(DEFAULT_BUFFER_SIZE, output.size())
    }
}
