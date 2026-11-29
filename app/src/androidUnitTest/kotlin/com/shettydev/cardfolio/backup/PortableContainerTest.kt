package com.shettydev.cardfolio.backup

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class PortableContainerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val sections = listOf("cards", "profiles", "accounts", "ledger", "bindings", "remote", "preferences")
    private fun sources() = sections.map { name ->
        PortableContainer.EntrySource("cardfolio-backup/data/$name.json") { ByteArrayInputStream("[]".toByteArray()) }
    } + PortableContainer.EntrySource("cardfolio-backup/images/01234567-89ab-cdef-0123-456789abcdef") {
        ByteArrayInputStream("test image bytes".toByteArray())
    }
    private fun fresh() = File(tmp.root, "${System.nanoTime()}.cardfolio")
    private fun write(file: File) = PortableContainer.write(file, "0.1.0", 1234, 10, mapOf("cards" to 1), sources())

    @Test fun roundTripChecksFilesAndCounts() {
        val file = fresh()
        val manifest = write(file)
        assertEquals(1, manifest.version)
        assertEquals(1, manifest.counts["cards"])
        assertEquals(8, manifest.files.size)
        assertEquals(manifest, PortableContainer.validate(file))
    }

    @Test fun incompleteWriteDoesNotLeaveArchive() {
        val file = fresh()
        val bad = sources().dropLast(1) + PortableContainer.EntrySource(
            "cardfolio-backup/images/01234567-89ab-cdef-0123-456789abcdef"
        ) { throw java.io.IOException("interrupted") }
        assertThrows(java.io.IOException::class.java) { PortableContainer.write(file, "0.1", 1, 10, emptyMap(), bad) }
        assertFalse(file.exists())
    }

    @Test fun existingDestinationIsNeverOverwritten() {
        val file = fresh()
        file.writeText("existing")
        assertThrows(IllegalStateException::class.java) { write(file) }
        assertEquals("existing", file.readText())
    }

    @Test fun changedDataIsRejected() {
        val source = fresh().also { write(it) }
        val altered = fresh()
        rewrite(source, altered) { name, bytes -> if (name.endsWith("cards.json")) "{}".toByteArray() else bytes }
        val failure = assertThrows(IllegalArgumentException::class.java) { PortableContainer.validate(altered) }
        assertEquals("Entry integrity check failed", failure.message)
    }

    @Test fun pathTraversalAndUnknownEntriesAreRejected() {
        val source = fresh().also { write(it) }
        val altered = fresh()
        ZipFile(source).use { input ->
            ZipOutputStream(altered.outputStream()).use { out ->
                input.entries().toList().forEach { entry ->
                    out.putNextEntry(ZipEntry(entry.name))
                    input.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                }
                out.putNextEntry(ZipEntry("cardfolio-backup/images/../../escape"))
                out.write(1)
                out.closeEntry()
            }
        }
        assertThrows(IllegalArgumentException::class.java) { PortableContainer.validate(altered) }
    }

    @Test fun duplicateEntryNamesAreRejected() {
        val source = fresh().also { write(it) }
        val bytes = source.readBytes()
        val old = "cardfolio-backup/data/remote.json".toByteArray()
        val replacement = "cardfolio-backup/data/ledger.json".toByteArray()
        var matches = 0
        for (i in 0..bytes.size - old.size) {
            if (old.indices.all { bytes[i + it] == old[it] }) {
                replacement.copyInto(bytes, i)
                matches++
            }
        }
        assertEquals(2, matches)
        source.writeBytes(bytes)
        assertThrows(IllegalArgumentException::class.java) { PortableContainer.validate(source) }
    }

    @Test fun oversizedUncompressedDataIsRejectedAndRemoved() {
        val file = fresh()
        val oversized = sources().map { source ->
            if (source.name.endsWith("cards.json")) PortableContainer.EntrySource(source.name) {
                object : java.io.InputStream() {
                    var remaining = 16 * 1024 * 1024 + 1
                    override fun read(): Int = if (remaining-- > 0) 0 else -1
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (remaining <= 0) return -1
                        val count = minOf(length, remaining)
                        java.util.Arrays.fill(buffer, offset, offset + count, 0)
                        remaining -= count
                        return count
                    }
                }
            } else source
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableContainer.write(file, "0.1", 1, 10, emptyMap(), oversized)
        }
        assertFalse(file.exists())
    }

    @Test fun claimedOversizedEntryIsRejected() {
        val source = fresh().also { write(it) }
        val altered = fresh()
        rewrite(source, altered) { name, bytes ->
            if (name == PortableContainer.MANIFEST) String(bytes).replaceFirst("\"size\":2", "\"size\":16777217").toByteArray() else bytes
        }
        assertThrows(IllegalArgumentException::class.java) { PortableContainer.validate(altered) }
    }

    @Test fun unsupportedVersionAndDuplicateManifestFieldAreRejected() {
        val source = fresh().also { write(it) }
        for (replacement in listOf("\"version\":2", "\"version\":1,\"version\":1")) {
            val altered = fresh()
            rewrite(source, altered) { name, bytes ->
                if (name == PortableContainer.MANIFEST) String(bytes).replace("\"version\":1", replacement).toByteArray() else bytes
            }
            assertThrows(IllegalArgumentException::class.java) { PortableContainer.validate(altered) }
        }
    }

    @Test fun truncatedArchiveIsRejected() {
        val file = fresh().also { write(it) }
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size - 20))
        assertThrows(Exception::class.java) { PortableContainer.validate(file) }
    }

    @Test fun manifestRejectsCoercedJsonTypes() {
        val source = fresh().also { write(it) }
        for ((original, replacement) in listOf(
            "\"version\":1" to "\"version\":\"1\"",
            "\"version\":1" to "\"version\":1.0",
            "\"appVersion\":\"0.1.0\"" to "\"appVersion\":1",
            "\"createdAt\":1234" to "\"createdAt\":\"1234\""
        )) {
            val altered = fresh()
            rewrite(source, altered) { name, bytes ->
                if (name == PortableContainer.MANIFEST) String(bytes).replace(original, replacement).toByteArray() else bytes
            }
            assertThrows(IllegalArgumentException::class.java) { PortableContainer.validate(altered) }
        }
    }

    private fun rewrite(source: File, target: File, transform: (String, ByteArray) -> ByteArray) {
        ZipFile(source).use { input ->
            ZipOutputStream(target.outputStream()).use { out ->
                input.entries().toList().forEach { entry ->
                    out.putNextEntry(ZipEntry(entry.name))
                    val bytes = input.getInputStream(entry).use { it.readBytes() }
                    out.write(transform(entry.name, bytes))
                    out.closeEntry()
                }
            }
        }
    }
}
