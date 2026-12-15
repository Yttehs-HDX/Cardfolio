package com.shettydev.cardfolio.backup

import kotlinx.coroutines.runBlocking
import okio.Buffer
import okio.Path.Companion.toPath
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import okio.Path.Companion.toOkioPath
import java.util.zip.ZipOutputStream

class PortableContainerTest {
    @Test fun streamedCrcMatchesStandardZipChecksum() {
        val crc = PortableCrc32()
        crc.update("1234".encodeToByteArray())
        crc.update("_56789_".encodeToByteArray(), 1, 5)
        assertEquals(0xcbf43926L, crc.digest())
    }
    @get:Rule val tmp = TemporaryFolder()
    private val sections = listOf("cards", "profiles", "accounts", "ledger", "bindings", "remote", "preferences")
    private fun sources() = sections.map { name ->
        PortableContainer.EntrySource("cardfolio-backup/data/$name.json") { output -> output.write("[]".toByteArray()) }
    } + PortableContainer.EntrySource("cardfolio-backup/images/01234567-89ab-cdef-0123-456789abcdef") { output -> output.write("test image bytes".toByteArray()) }
    private fun fresh() = File(tmp.root, "${System.nanoTime()}.cardfolio")
    private suspend fun write(file: File) = PortableContainer.write(
        UnitTestPlatform, file.toOkioPath(), "0.1.0", 1234, 10, mapOf("cards" to 1), sources(),
    )
    private fun validate(file: File) = PortableContainer.validate(UnitTestPlatform, file.toOkioPath())

    @Test fun roundTripChecksFilesAndCounts(): Unit = runBlocking {
        val file = fresh()
        val manifest = write(file)
        assertEquals(1, manifest.version)
        assertEquals(1, manifest.counts["cards"])
        assertEquals(8, manifest.files.size)
        assertEquals(manifest, validate(file))
    }

    @Test fun incompleteWriteDoesNotLeaveArchive(): Unit = runBlocking {
        val file = fresh()
        val bad = sources().dropLast(1) + PortableContainer.EntrySource(
            "cardfolio-backup/images/01234567-89ab-cdef-0123-456789abcdef"
        ) { throw IOException("interrupted") }
        assertThrows(IOException::class.java) {
            runBlocking { PortableContainer.write(UnitTestPlatform, file.toOkioPath(), "0.1", 1, 10, emptyMap(), bad) }
        }
        assertFalse(file.exists())
    }

    @Test fun existingDestinationIsNeverOverwritten(): Unit = runBlocking {
        val file = fresh()
        file.writeText("existing")
        assertThrows(IllegalStateException::class.java) { runBlocking { write(file) } }
        assertEquals("existing", file.readText())
    }

    @Test fun changedDataIsRejected(): Unit = runBlocking {
        val source = fresh().also { write(it) }
        val altered = fresh()
        rewrite(source, altered) { name, bytes -> if (name.endsWith("cards.json")) "{}".toByteArray() else bytes }
        val failure = assertThrows(IllegalArgumentException::class.java) { validate(altered) }
        assertEquals("Entry integrity check failed", failure.message)
    }

    @Test fun pathTraversalAndUnknownEntriesAreRejected(): Unit = runBlocking {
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
        assertThrows(IllegalArgumentException::class.java) { validate(altered) }
    }

    @Test fun duplicateEntryNamesAreRejected(): Unit = runBlocking {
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
        assertThrows(IllegalArgumentException::class.java) { validate(source) }
    }

    @Test fun oversizedUncompressedDataIsRejectedAndRemoved(): Unit = runBlocking {
        val file = fresh()
        val oversized = sources().map { source ->
            if (source.name.endsWith("cards.json")) PortableContainer.EntrySource(source.name) { output ->
                var remaining = 16 * 1024 * 1024 + 1
                val zeros = ByteArray(32768)
                while (remaining > 0) {
                    val count = minOf(zeros.size, remaining)
                    output.write(zeros, 0, count)
                    remaining -= count
                }
            } else source
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { PortableContainer.write(UnitTestPlatform, file.toOkioPath(), "0.1", 1, 10, emptyMap(), oversized) }
        }
        assertFalse(file.exists())
    }

    @Test fun claimedOversizedEntryIsRejected(): Unit = runBlocking {
        val source = fresh().also { write(it) }
        val altered = fresh()
        rewrite(source, altered) { name, bytes ->
            if (name == PortableContainer.MANIFEST) String(bytes).replaceFirst("\"size\":2", "\"size\":16777217").toByteArray() else bytes
        }
        assertThrows(IllegalArgumentException::class.java) { validate(altered) }
    }

    @Test fun unsupportedVersionAndDuplicateManifestFieldAreRejected(): Unit = runBlocking {
        val source = fresh().also { write(it) }
        for (replacement in listOf("\"version\":2", "\"version\":1,\"version\":1")) {
            val altered = fresh()
            rewrite(source, altered) { name, bytes ->
                if (name == PortableContainer.MANIFEST) String(bytes).replace("\"version\":1", replacement).toByteArray() else bytes
            }
            assertThrows(IllegalArgumentException::class.java) { validate(altered) }
        }
    }

    @Test fun truncatedArchiveIsRejected(): Unit = runBlocking {
        val file = fresh().also { write(it) }
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size - 20))
        assertThrows(Exception::class.java) { validate(file) }
    }

    @Test fun manifestRejectsCoercedJsonTypes(): Unit = runBlocking {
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
            assertThrows(IllegalArgumentException::class.java) { validate(altered) }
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
