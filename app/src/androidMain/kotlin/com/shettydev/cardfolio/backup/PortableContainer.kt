package com.shettydev.cardfolio.backup

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import com.google.gson.Strictness
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Container validation alone does not validate the Cardfolio data inside the entries. */
internal object PortableContainer {
    const val VERSION = 1
    const val MANIFEST = "cardfolio-backup/manifest.json"
    private const val PREFIX = "cardfolio-backup/"
    private const val MAX_ARCHIVE = 600L * 1024 * 1024
    private const val MAX_TOTAL = 512L * 1024 * 1024
    internal const val MAX_IMAGE_BYTES = 128L * 1024 * 1024
    private const val MAX_DATA = 16L * 1024 * 1024
    private const val MAX_MANIFEST = 1024L * 1024
    private const val MAX_ENTRIES = 10016
    private val dataNames = setOf("cards", "profiles", "accounts", "ledger", "bindings", "remote", "preferences")
        .mapTo(mutableSetOf()) { "${PREFIX}data/$it.json" }
    private val imageName = Regex("cardfolio-backup/images/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val digestPattern = Regex("[0-9a-f]{64}")

    data class FileInfo(val size: Long, val sha256: String)
    data class Manifest(
        val version: Int,
        val appVersion: String,
        val createdAt: Long,
        val schemaVersion: Int,
        val counts: Map<String, Int>,
        val files: Map<String, FileInfo>
    )
    data class EntrySource(val name: String, val open: () -> InputStream)

    private fun allowed(name: String) = name in dataNames || imageName.matches(name)
    private fun limit(name: String) = if (name in dataNames) MAX_DATA else MAX_IMAGE_BYTES
    private fun digest(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    /** The destination must be a fresh private file. Failed writes remove only that file. */
    fun write(destination: File, appVersion: String, createdAt: Long, schemaVersion: Int,
              counts: Map<String, Int>, entries: List<EntrySource>): Manifest {
        require(entries.size <= MAX_ENTRIES - 1 && entries.map { it.name }.toSet().size == entries.size)
        require(entries.map { it.name }.containsAll(dataNames) && entries.all { allowed(it.name) })
        requireValidUnicode(appVersion)
        require(appVersion.isNotBlank() && appVersion.length <= 128 && createdAt > 0 && schemaVersion > 0)
        require(counts.size <= 64 && counts.all { (key, value) -> key.matches(Regex("[a-z_]{1,40}")) && value in 0..1_000_000 })
        check(destination.createNewFile()) { "Destination already exists" }
        try {
            val files = linkedMapOf<String, FileInfo>()
            var total = 0L
            destination.outputStream().buffered().use { stream ->
                ZipOutputStream(stream).use { zip ->
                    entries.forEach { entry ->
                        zip.putNextEntry(ZipEntry(entry.name))
                        val hash = MessageDigest.getInstance("SHA-256")
                        var size = 0L
                        entry.open().use { input ->
                            val buffer = ByteArray(32768)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                size += read
                                total += read
                                require(size <= limit(entry.name) && total <= MAX_TOTAL) { "Archive size limit exceeded" }
                                hash.update(buffer, 0, read)
                                zip.write(buffer, 0, read)
                            }
                        }
                        zip.closeEntry()
                        files[entry.name] = FileInfo(size, digest(hash.digest()))
                    }
                    zip.putNextEntry(ZipEntry(MANIFEST))
                    val writer = JsonWriter(OutputStreamWriter(zip, StandardCharsets.UTF_8))
                    writeManifest(writer, Manifest(VERSION, appVersion, createdAt, schemaVersion, counts, files))
                    writer.flush()
                    zip.closeEntry()
                }
            }
            return validate(destination)
        } catch (t: Throwable) {
            destination.delete()
            throw t
        }
    }

    /** Verifies ZIP structure, paths, byte limits and file hashes, but not domain records or image decoding. */
    fun validate(file: File): Manifest {
        require(file.length() in 1..MAX_ARCHIVE) { "Archive size is invalid" }
        checkDirectoryBounds(file)
        ZipFile(file).use { zip ->
            val all = mutableListOf<ZipEntry>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                require(all.size < MAX_ENTRIES) { "Too many archive entries" }
                all.add(entries.nextElement())
            }
            require(all.isNotEmpty() && all.none { it.isDirectory })
            require(all.map { it.name }.toSet().size == all.size) { "Duplicate archive entry" }
            require(all.all { it.name == MANIFEST || allowed(it.name) }) { "Unexpected archive path" }
            val manifestEntry = zip.getEntry(MANIFEST) ?: error("Missing manifest")
            require(manifestEntry.size in 1..MAX_MANIFEST)
            val manifest = zip.getInputStream(manifestEntry).use { input ->
                val bytes = readLimited(input, MAX_MANIFEST)
                val decoder = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                JsonReader(InputStreamReader(bytes.inputStream(), decoder)).use { readManifest(it) }
            }
            require(manifest.version == VERSION) { "Unsupported backup version" }
            require(manifest.appVersion.isNotBlank() && manifest.appVersion.length <= 128 && manifest.createdAt > 0 && manifest.schemaVersion > 0)
            require(manifest.counts.size <= 64 && manifest.counts.all { (key, value) -> key.matches(Regex("[a-z_]{1,40}")) && value in 0..1_000_000 })
            require(manifest.files.keys.containsAll(dataNames) && manifest.files.keys.all(::allowed))
            require(all.map { it.name }.toSet() == manifest.files.keys + MANIFEST) { "Manifest file list mismatch" }
            var total = 0L
            manifest.files.forEach { (name, info) ->
                require(info.size in 0..limit(name) && digestPattern.matches(info.sha256))
                val entry = requireNotNull(zip.getEntry(name))
                require(entry.size == info.size) { "Entry size mismatch" }
                total += info.size
                require(total <= MAX_TOTAL) { "Archive size limit exceeded" }
                val hash = MessageDigest.getInstance("SHA-256")
                var actual = 0L
                zip.getInputStream(entry).use { input ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        actual += read
                        require(actual <= info.size && actual <= limit(name))
                        hash.update(buffer, 0, read)
                    }
                }
                require(actual == info.size && digest(hash.digest()) == info.sha256) { "Entry integrity check failed" }
            }
            return manifest
        }
    }

    private fun checkDirectoryBounds(file: File) {
        require(file.length() >= 22)
        val end = ByteArray(22)
        RandomAccessFile(file, "r").use { it.seek(file.length() - 22); it.readFully(end) }
        val eocd = ByteBuffer.wrap(end).order(ByteOrder.LITTLE_ENDIAN)
        require(eocd.int == 0x06054b50)
        val disk = eocd.short.toInt() and 0xffff
        val directoryDisk = eocd.short.toInt() and 0xffff
        val diskEntries = eocd.short.toInt() and 0xffff
        val entries = eocd.short.toInt() and 0xffff
        val size = eocd.int.toLong() and 0xffffffffL
        val offset = eocd.int.toLong() and 0xffffffffL
        val commentLength = eocd.short.toInt() and 0xffff
        require(disk == 0 && directoryDisk == 0 && diskEntries == entries && entries in 1..MAX_ENTRIES)
        require(commentLength == 0 && size <= 8L * 1024 * 1024 && offset + size == file.length() - 22)
    }

    private fun readLimited(input: InputStream, limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var count = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            count += read
            require(count <= limit)
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun writeManifest(writer: JsonWriter, m: Manifest) {
        writer.beginObject()
        writer.name("format").value("cardfolio-backup")
        writer.name("version").value(m.version)
        writer.name("appVersion").value(m.appVersion)
        writer.name("createdAt").value(m.createdAt)
        writer.name("schemaVersion").value(m.schemaVersion)
        writer.name("counts").beginObject()
        m.counts.toSortedMap().forEach { (key, value) -> writer.name(key).value(value) }
        writer.endObject()
        writer.name("files").beginObject()
        m.files.toSortedMap().forEach { (name, info) ->
            writer.name(name).beginObject().name("size").value(info.size).name("sha256").value(info.sha256).endObject()
        }
        writer.endObject().endObject()
    }

    private fun readManifest(reader: JsonReader): Manifest {
        reader.strictness = Strictness.STRICT
        var format: String? = null
        var version: Int? = null
        var app: String? = null
        var created: Long? = null
        var schema: Int? = null
        var counts: Map<String, Int>? = null
        var files: Map<String, FileInfo>? = null
        val seen = mutableSetOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            require(seen.add(name)) { "Duplicate manifest field" }
            when (name) {
                "format" -> format = reader.strictString()
                "version" -> version = reader.strictInteger().toInt()
                "appVersion" -> app = reader.strictString()
                "createdAt" -> created = reader.strictInteger().toLong()
                "schemaVersion" -> schema = reader.strictInteger().toInt()
                "counts" -> {
                    val values = linkedMapOf<String, Int>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(key !in values && values.size < 64)
                        values[key] = reader.strictInteger().toInt()
                    }
                    reader.endObject()
                    counts = values
                }
                "files" -> {
                    val values = linkedMapOf<String, FileInfo>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(key !in values && values.size < MAX_ENTRIES && allowed(key))
                        var size: Long? = null
                        var hash: String? = null
                        val fields = mutableSetOf<String>()
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val field = reader.nextName()
                            require(fields.add(field))
                            when (field) { "size" -> size = reader.strictInteger().toLong(); "sha256" -> hash = reader.strictString(); else -> error("Unknown file field") }
                        }
                        reader.endObject()
                        values[key] = FileInfo(requireNotNull(size), requireNotNull(hash))
                    }
                    reader.endObject()
                    files = values
                }
                else -> error("Unknown manifest field")
            }
        }
        reader.endObject()
        require(reader.peek() == JsonToken.END_DOCUMENT && format == "cardfolio-backup")
        return Manifest(requireNotNull(version), requireNotNull(app), requireNotNull(created), requireNotNull(schema), requireNotNull(counts), requireNotNull(files))
    }

    private fun JsonReader.strictString(): String {
        require(peek() == JsonToken.STRING) { "Expected string" }
        return requireValidUnicode(nextString())
    }

    private fun JsonReader.strictInteger(): String {
        require(peek() == JsonToken.NUMBER) { "Expected integer" }
        return nextString().also { require(it.matches(Regex("-?(0|[1-9][0-9]*)"))) { "Expected integer" } }
    }
}
