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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun archive(vararg names: String): File =
        tmp.newFile().also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                names.forEach { name ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write("archive fixture".toByteArray())
                    zip.closeEntry()
                }
            }
        }

    private fun expectRejected(block: () -> Unit) {
        try {
            block()
            fail("Invalid backup must be rejected")
        } catch (_: IOException) {
        }
    }

    @Test
    fun `metadata limits count UTF-8 bytes at export extraction and read time`() {
        val limit = BackupArchive.MAX_METADATA_BYTES.toInt()
        val text = "é".repeat(limit / 2)
        val export = tmp.newFolder()
        val metadata = File(export, "anon.json")
        expectRejected { BackupArchive.writeMetadata(export, text + "x") }
        assertFalse(metadata.exists())
        BackupArchive.writeMetadata(export, text)
        assertEquals(text, BackupArchive.readMetadata(export))
        File(export, "anon.keys").writeBytes(ByteArray(limit + 1))
        assertEquals(2, BackupArchive.requireExportable(export, "anon").size)

        fun archiveFromExport(): File =
            tmp.newFile().also { file ->
                ZipOutputStream(file.outputStream()).use { zip ->
                    for (name in listOf("anon.keys", "anon.json")) {
                        zip.putNextEntry(ZipEntry(name))
                        File(export, name).inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }

        val destination = File(tmp.root, "bounded")
        BackupArchive.extract(archiveFromExport(), destination, "anon")
        assertEquals(text, BackupArchive.readMetadata(destination))
        assertEquals(limit + 1L, File(destination, "anon.keys").length())

        metadata.appendText("x")
        expectRejected { BackupArchive.readMetadata(export) }
        expectRejected { BackupArchive.requireExportable(export, "anon") }
        val oversized = File(tmp.root, "too-large")
        expectRejected { BackupArchive.extract(archiveFromExport(), oversized, "anon") }
        assertFalse(oversized.exists())
    }

    @Test
    fun `metadata copy counts actual bytes and rejects contradictory lengths`() {
        val limit = BackupArchive.entryLimit("anon.json")
        val bytes = ByteArray(limit.toInt() + 1)
        val output = ByteArrayOutputStream()
        expectRejected { copyBackupBytes(bytes.inputStream(), output, limit) }
        assertTrue(output.size() <= limit)
        expectRejected { copyBackupBytes(bytes.inputStream(), output, limit, expected = 1L) }
        expectRejected { copyBackupBytes(byteArrayOf(1).inputStream(), output, limit, expected = 2L) }
    }

    @Test
    fun `metadata refuses occupied files links and invalid UTF-8`() {
        val staged = tmp.newFolder()
        val metadata = File(staged, "anon.json")
        val existing = tmp.newFile().apply { writeText("existing") }
        Files.createSymbolicLink(metadata.toPath(), existing.toPath())
        expectRejected { BackupArchive.readMetadata(staged) }
        expectRejected { BackupArchive.writeMetadata(staged, "replacement") }
        assertEquals("existing", existing.readText())
        Files.delete(metadata.toPath())
        metadata.writeBytes(byteArrayOf(0xc3.toByte()))
        expectRejected { BackupArchive.readMetadata(staged) }
    }

    @Test
    fun `restore installation rejects an occupied link and rolls back only new files`() {
        val source = File(tmp.root, "source")
        BackupArchive.extract(archive("anon.json", "anon", "anon.keys"), source, "anon")
        val target = tmp.newFolder()
        val existing = tmp.newFile().apply { writeText("existing") }
        val link = File(target, "anon.keys").toPath()
        Files.createSymbolicLink(link, existing.toPath())
        expectRejected { BackupArchive.installWalletFiles(source, target, "anon") }
        assertFalse(File(target, "anon").exists())
        assertTrue(Files.isSymbolicLink(link))
        assertEquals("existing", existing.readText())
    }

    @Test
    fun `ambiguous wallet names cannot change the extraction layout`() {
        listOf("", ".", "..", "anon.json").forEachIndexed { index, name ->
            val destination = File(tmp.root, "ambiguous-$index")
            expectRejected { BackupArchive.extract(archive("anon.json", "$name.keys"), destination, name) }
            assertFalse(destination.exists())
        }
    }

    @Test
    fun `restore copy failure removes only files created by the current attempt`() {
        val staged = File(tmp.root, "staged")
        BackupArchive.extract(archive("anon.json", "anon", "anon.keys"), staged, "anon")
        val target = tmp.newFolder()
        val existing = File(target, "anon.keys").apply { writeText("existing fixture") }
        expectRejected { BackupArchive.installWalletFiles(staged, target, "anon") }
        assertEquals("existing fixture", existing.readText())
        assertFalse(File(target, "anon").exists())
        assertTrue(BackupArchive.isValidDirectory(staged, "anon"))
    }

    @Test
    fun `flat metadata keys cache and sidecars extract unchanged`() {
        val names = arrayOf("anon.json", "anon.keys", "anon", "anon.address.txt")
        val source = archive(*names)
        val destination = File(tmp.root, "extract")
        BackupArchive.extract(source, destination, "anon")
        assertTrue(BackupArchive.isValidDirectory(destination, "anon"))
        assertEquals(names.toSet(), destination.listFiles()!!.map { it.name }.toSet())
        names.forEach { assertEquals("archive fixture", File(destination, it).readText()) }
    }

    @Test
    fun `invalid trailing entry is rejected before writing valid preceding files`() {
        val invalidNames =
            listOf(
                "../outside",
                "/absolute",
                "nested/anon.keys",
                "anon/../anon.keys",
                "..\\outside",
                "C:\\outside",
                "anon.keys/",
                "anon-alt.keys",
                "unrelated",
            )
        invalidNames.forEachIndexed { index, name ->
            val source = archive("anon.json", "anon.keys", name)
            val destination = File(tmp.root, "extract-$index")
            expectRejected { BackupArchive.extract(source, destination, "anon") }
            assertFalse(destination.exists())
        }
        assertFalse(File(tmp.root, "outside").exists())
    }

    @Test
    fun `oversized directory is rejected before extraction`() {
        val source = archive("anon.json", "anon.keys", "anon", "anon.address.txt", "extra")
        val destination = File(tmp.root, "oversized")
        try {
            BackupArchive.extract(source, destination, "anon")
            fail("Oversized directory must be rejected")
        } catch (failure: IOException) {
            assertEquals("Too many backup archive entries", failure.message)
        }
        assertFalse(destination.exists())
    }

    @Test
    fun `missing exact metadata or wallet keys is rejected`() {
        listOf(arrayOf("anon.json"), arrayOf("anon.keys"), arrayOf("anon.json", "anon.other.keys"))
            .forEachIndexed { index, names ->
                val destination = File(tmp.root, "missing-$index")
                expectRejected { BackupArchive.extract(archive(*names), destination, "anon") }
                assertFalse(destination.exists())
            }
    }

    @Test
    fun `duplicate central directory names are rejected`() {
        // ZipOutputStream rejects duplicate names itself; replace equal-length names
        // in both headers to model an archive received from an untrusted producer.
        val source = archive("anon.json", "anon.keys", "anon.kezs")
        val bytes = source.readBytes()
        val from = "anon.kezs".toByteArray()
        val to = "anon.keys".toByteArray()
        var replacements = 0
        for (offset in 0..bytes.size - from.size) {
            if (from.indices.all { bytes[offset + it] == from[it] }) {
                to.copyInto(bytes, offset)
                replacements++
            }
        }
        assertEquals(2, replacements)
        source.writeBytes(bytes)
        val destination = File(tmp.root, "duplicates")
        expectRejected { BackupArchive.extract(source, destination, "anon") }
        assertFalse(destination.exists())
    }

    @Test
    fun `existing extraction is not overwritten or merged`() {
        val destination = tmp.newFolder("existing")
        val existing = File(destination, "anon.keys").apply { writeText("existing fixture") }
        expectRejected {
            BackupArchive.extract(archive("anon.json", "anon.keys"), destination, "anon")
        }
        assertEquals("existing fixture", existing.readText())
        assertFalse(File(destination, "anon.json").exists())
    }

    @Test
    fun `symbolic link destination is rejected without modifying its target`() {
        val outside = tmp.newFolder("outside")
        val destination = File(tmp.root, "link")
        Files.createSymbolicLink(destination.toPath(), outside.toPath())
        expectRejected {
            BackupArchive.extract(archive("anon.json", "anon.keys"), destination, "anon")
        }
        assertTrue(outside.listFiles()!!.isEmpty())
    }

    @Test
    fun `restore directory validation refuses symlinks and unexpected files`() {
        val destination = tmp.newFolder("validate")
        File(destination, "anon.json").writeText("metadata fixture")
        val keys = File(destination, "anon.keys").apply { writeText("wallet fixture") }
        assertTrue(BackupArchive.isValidDirectory(destination, "anon"))
        val unexpected = File(destination, "anon-alt.keys").apply { writeText("other fixture") }
        assertFalse(BackupArchive.isValidDirectory(destination, "anon"))
        assertTrue(unexpected.delete())
        assertTrue(keys.delete())
        val outside = tmp.newFile("outside-keys")
        Files.createSymbolicLink(keys.toPath(), outside.toPath())
        assertFalse(BackupArchive.isValidDirectory(destination, "anon"))
    }

    @Test
    fun `restore archives are confined to private staging and removed after use`() {
        val staging = tmp.newFolder("tmp_backup")
        val retained = File(staging, "retained-copy").apply { writeText("retained fixture") }
        val contents =
            BackupArchive.withTemporaryRestoreArchive(tmp.root) { scratch ->
                assertEquals(staging, scratch.parentFile)
                File(scratch, "backup.zip").apply { writeText("archive fixture") }.readText()
            }
        assertEquals("archive fixture", contents)
        assertEquals(setOf(retained), staging.listFiles()!!.toSet())
    }

    @Test
    fun `restore staging is removed even after partial archive failure`() {
        expectRejected {
            BackupArchive.withTemporaryRestoreArchive(tmp.root) { scratch ->
                File(scratch, "backup.zip").writeText("partial fixture")
                throw IOException("archive read failed")
            }
        }
        assertTrue(File(tmp.root, "tmp_backup").listFiles()!!.isEmpty())
    }

    @Test
    fun `restore staging rejects a symbolic link parent`() {
        val target = tmp.newFolder("target")
        Files.createSymbolicLink(File(tmp.root, "tmp_backup").toPath(), target.toPath())
        expectRejected {
            BackupArchive.withTemporaryRestoreArchive(tmp.root) {
                fail("Archive must not be written through the link")
            }
        }
        assertTrue(target.listFiles()!!.isEmpty())
    }

    @Test
    fun `staging cleanup does not follow symbolic links`() {
        val outside = tmp.newFolder("keep")
        val sentinel = File(outside, "sentinel").apply { writeText("keep fixture") }
        val destination = tmp.newFolder("partial")
        File(destination, "anon.json").writeText("partial fixture")
        Files.createSymbolicLink(File(destination, "link").toPath(), outside.toPath())
        BackupArchive.removeExtractionDirectory(destination)
        assertFalse(destination.exists())
        assertEquals("keep fixture", sentinel.readText())
    }
}
