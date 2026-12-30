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

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.ZipFile

internal class BackupSizeException : IOException("Backup exceeds the supported size")

/** Match both import limits before allowing an encrypted file to leave private staging. */
internal fun requireBackupSize(
    file: File,
    maximum: Long,
): Long {
    if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) throw IOException("Backup file unavailable")
    val size = Files.size(file.toPath())
    if (size <= 0L) throw IOException("Empty backup file")
    if (size > maximum) throw BackupSizeException()
    return size
}

/**
 * Check actual bytes even when no trustworthy length exists. Never treat a zero read
 * as progress or write a chunk after the caller has lost the preview or wallet.
 */
internal fun copyBackupBytes(
    source: InputStream,
    destination: OutputStream,
    limit: Long,
    expected: Long? = null,
    checkCurrent: () -> Unit = {},
): Long {
    if (limit < 0 || (expected != null && expected !in 0..limit)) throw BackupSizeException()
    val maximum = expected ?: limit
    val buffer = ByteArray(64 * 1024)
    var count = 0L
    try {
        while (true) {
            checkCurrent()
            val read = source.read(buffer)
            if (read == -1) break
            if (read !in 1..buffer.size) throw IOException("Backup stream stalled")
            if (read > maximum - count) throw BackupSizeException()
            checkCurrent()
            destination.write(buffer, 0, read)
            count += read
        }
        checkCurrent()
        if (expected != null && count != expected) throw IOException("Incomplete backup file")
        return count
    } finally {
        buffer.fill(0)
    }
}

/**
 * Extracts the flat MAIN-wallet layout emitted by ANONERO, without replacing files.
 *
 * Entry names are checked against the flat layout before writing. Extraction creates
 * regular files in a fresh staging directory and copies entry bytes without restoring
 * ZIP file attributes. On failure it attempts to remove only that staging tree.
 */
internal object BackupArchive {
    // Metadata, wallet cache, keys and optional address sidecar exhaust the flat layout.
    private const val MAX_ENTRIES = 4
    private const val METADATA_NAME = "anon.json"
    internal const val MAX_ENTRY_BYTES = 256L * 1024 * 1024
    internal const val MAX_TOTAL_BYTES = 512L * 1024 * 1024

    private fun isAllowedName(
        name: String,
        walletName: String,
    ): Boolean =
        name.isNotEmpty() && name.none { it == '/' || it == '\\' || it == ':' || it == '\u0000' } &&
            (
                name == METADATA_NAME || name == walletName ||
                    name == "$walletName.keys" || name == "$walletName.address.txt"
            )

    fun isValidDirectory(
        directory: File,
        walletName: String,
    ): Boolean {
        if (Files.isSymbolicLink(directory.toPath()) || !directory.isDirectory) return false
        val files = directory.listFiles() ?: return false
        if (files.any {
                !isAllowedName(it.name, walletName) || !it.isFile ||
                    Files.isSymbolicLink(it.toPath())
            }
        ) {
            return false
        }
        return files.any { it.name == METADATA_NAME } &&
            files.any { it.name == "$walletName.keys" }
    }

    /** A successful export must fit the entry and aggregate limits of this same reader. */
    fun requireExportable(
        directory: File,
        walletName: String,
    ): List<File> {
        if (!isValidDirectory(directory, walletName)) throw IOException("Invalid backup staging directory")
        val entries = directory.listFiles()?.toList() ?: throw IOException("Could not list backup files")
        var total = 0L
        for (file in entries) {
            val size = requireBackupSize(file, MAX_ENTRY_BYTES)
            if (size > MAX_TOTAL_BYTES - total) throw BackupSizeException()
            total += size
        }
        return entries
    }

    fun copyEntry(
        source: File,
        destination: File,
        checkCurrent: () -> Unit,
    ) {
        val size = requireBackupSize(source, MAX_ENTRY_BYTES)
        Files.newInputStream(source.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
            Files.newOutputStream(destination.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
                copyBackupBytes(input, output, MAX_ENTRY_BYTES, size, checkCurrent)
            }
        }
    }

    /** Install only wallet files from the locked preview. Roll back files created by this attempt. */
    fun installWalletFiles(
        source: File,
        target: File,
        walletName: String,
    ) {
        if (!isValidDirectory(source, walletName)) throw IOException("Invalid backup staging directory")
        val entries = source.listFiles() ?: throw IOException("Could not list backup files")
        var totalSize = 0L
        val installable =
            entries.filter { it.name != METADATA_NAME }.sortedBy { it.name }.map { entry ->
                val attributes =
                    try {
                        Files.readAttributes(
                            entry.toPath(),
                            BasicFileAttributes::class.java,
                            LinkOption.NOFOLLOW_LINKS,
                        )
                    } catch (_: IOException) {
                        throw IOException("Backup file unavailable")
                    }
                if (!attributes.isRegularFile) throw IOException("Backup file unavailable")
                val size = attributes.size()
                if (size > MAX_ENTRY_BYTES || size > MAX_TOTAL_BYTES - totalSize) {
                    throw BackupSizeException()
                }
                totalSize += size
                entry to size
            }
        val created = mutableListOf<File>()
        try {
            var totalCopied = 0L
            for ((entry, size) in installable) {
                val output = File(target, entry.name)
                if (!output.createNewFile()) throw IOException("Restore target is occupied")
                created.add(output)
                val limit = minOf(MAX_ENTRY_BYTES, MAX_TOTAL_BYTES - totalCopied)
                totalCopied +=
                    Files.newInputStream(entry.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
                        Files
                            .newOutputStream(
                                output.toPath(),
                                LinkOption.NOFOLLOW_LINKS,
                                StandardOpenOption.WRITE,
                                StandardOpenOption.TRUNCATE_EXISTING,
                            ).use { out ->
                                copyBackupBytes(input, out, limit, expected = size)
                            }
                    }
            }
        } catch (failure: Exception) {
            for (file in created) {
                if (!file.delete()) failure.addSuppressed(IOException("Could not remove incomplete restore file"))
            }
            throw failure
        }
    }

    fun extract(
        archive: File,
        destination: File,
        walletName: String,
    ) {
        if (Files.isSymbolicLink(destination.toPath()) || destination.exists()) {
            throw IOException("Backup extraction requires a fresh directory")
        }
        ZipFile(archive).use { zip ->
            if (zip.size() > MAX_ENTRIES) throw IOException("Too many backup archive entries")
            val entries = zip.entries().asSequence().toList()
            val names = HashSet<String>()
            // Validate the whole directory before writing any plaintext, including
            // entries after otherwise valid metadata and wallet files.
            entries.forEach { entry ->
                if (entry.isDirectory || !isAllowedName(entry.name, walletName) ||
                    !names.add(entry.name)
                ) {
                    throw IOException("Invalid backup archive entry")
                }
                if (entry.size > MAX_ENTRY_BYTES) {
                    throw IOException("Backup archive entry is too large")
                }
            }
            if (METADATA_NAME !in names || "$walletName.keys" !in names) {
                throw IOException("Backup archive is missing required files")
            }
            if (!destination.mkdirs()) throw IOException("Could not create backup extraction directory")
            try {
                val root = destination.canonicalFile
                var total = 0L
                entries.forEach { entry ->
                    val output = File(root, entry.name)
                    if (output.canonicalFile.parentFile != root || !output.createNewFile()) {
                        throw IOException("Invalid backup extraction target")
                    }
                    zip.getInputStream(entry).use { input ->
                        output.outputStream().use { out ->
                            // Bound actual decompression even when the archive's size
                            // metadata is absent or inaccurate.
                            total +=
                                copyBackupBytes(
                                    input,
                                    out,
                                    minOf(MAX_ENTRY_BYTES, MAX_TOTAL_BYTES - total),
                                    expected = entry.size.takeIf { it >= 0L },
                                )
                        }
                    }
                }
            } catch (e: Exception) {
                try {
                    removeExtractionDirectory(destination)
                } catch (cleanup: Exception) {
                    e.addSuppressed(cleanup)
                }
                throw e
            }
        }
    }

    internal fun <T> withTemporaryRestoreArchive(
        cacheDir: File,
        action: (File) -> T,
    ): T {
        val root = File(cacheDir, "tmp_backup").toPath()
        if (Files.isSymbolicLink(root)) throw IOException("Invalid backup staging directory")
        Files.createDirectories(root)
        // Do not reuse or delete export scratch: it can contain a retained wallet.
        val scratch = Files.createTempDirectory(root, "restore-").toFile()
        var failure: Throwable? = null
        try {
            return action(scratch)
        } catch (e: Throwable) {
            failure = e
            throw e
        } finally {
            try {
                removeExtractionDirectory(scratch)
            } catch (cleanup: Exception) {
                val original = failure ?: throw cleanup
                original.addSuppressed(cleanup)
            }
        }
    }

    // Removes only a generated staging tree; symbolic links are never followed.
    fun removeExtractionDirectory(directory: File) {
        val path = directory.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(
            path,
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(
                    dir: Path,
                    exc: IOException?,
                ): FileVisitResult {
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }
}
