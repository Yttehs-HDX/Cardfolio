package com.shettydev.cardfolio.backup
import com.shettydev.cardfolio.closeAfter

import com.shettydev.cardfolio.PlatformServices
import okio.Buffer
import okio.BufferedSink
import okio.Path
import okio.Sink
import okio.Timeout
import okio.buffer
import okio.use

/** Container validation alone does not validate the Cardfolio data inside the entries. */
internal object PortableContainer {
    const val VERSION = 1
    const val MANIFEST = "cardfolio-backup/manifest.json"
    private const val PREFIX = "cardfolio-backup/"
    private const val MAX_ARCHIVE = 600L * 1024 * 1024
    private const val MAX_TOTAL = 512L * 1024 * 1024
    internal const val MAX_IMAGE_BYTES = 128L * 1024 * 1024
    internal const val MAX_DATA = 16L * 1024 * 1024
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
        val files: Map<String, FileInfo>,
    )
    data class EntrySource(val name: String, val write: suspend (BufferedSink) -> Unit)

    private fun allowed(name: String) = name in dataNames || imageName.matches(name)
    private fun limit(name: String) = if (name in dataNames) MAX_DATA else MAX_IMAGE_BYTES

    /** The destination must be a fresh private file. Failed writes remove only that file. */
    suspend fun write(
        platform: PlatformServices,
        destination: Path,
        appVersion: String,
        createdAt: Long,
        schemaVersion: Int,
        counts: Map<String, Int>,
        entries: List<EntrySource>,
    ): Manifest {
        require(entries.size <= MAX_ENTRIES - 1 && entries.map { it.name }.toSet().size == entries.size)
        require(entries.map { it.name }.containsAll(dataNames) && entries.all { allowed(it.name) })
        requireValidUnicode(appVersion)
        require(appVersion.isNotBlank() && appVersion.length <= 128 && createdAt > 0 && schemaVersion > 0)
        require(counts.size <= 64 && counts.all { (key, value) -> key.matches(Regex("[a-z_]{1,40}")) && value in 0..1_000_000 })
        val fileSystem = PortableFiles.fileSystem
        check(!fileSystem.exists(destination)) { "Destination already exists" }
        try {
            val files = linkedMapOf<String, FileInfo>()
            var total = 0L
            PortableFiles.sink(destination).closeAfter { stream ->
                PortableZip.writer(stream).closeAfter { zip ->
                    entries.forEach { entry ->
                        val hash = platform.newSha256()
                        var size = 0L
                        zip.putNextEntry(entry.name).closeAfter { output ->
                            val hashing = object : Sink {
                                override fun write(source: Buffer, byteCount: Long) {
                                    source.require(byteCount)
                                    val bytes = source.readByteArray(byteCount)
                                    size += byteCount
                                    total += byteCount
                                    hash.update(bytes)
                                    output.write(bytes)
                                }

                                override fun flush() = output.flush()
                                override fun timeout(): Timeout = output.timeout()
                                override fun close() = Unit
                            }.buffer()
                            entry.write(hashing)
                            // The entry sink is closed by `use`; its buffered wrapper must be
                            // flushed first or the payload never reaches the archive.
                            hashing.flush()
                        }
                        files[entry.name] = FileInfo(size, hash.digest().hex())
                    }
                    zip.putNextEntry(MANIFEST).closeAfter { output ->
                        val writer = PortableJsonWriter(output)
                        writeManifest(writer, Manifest(VERSION, appVersion, createdAt, schemaVersion, counts, files))
                        writer.flush()
                    }
                }
            }
            return validate(platform, destination)
        } catch (failure: Throwable) {
            PortableFiles.delete(destination)
            throw failure
        }
    }

    /** Verifies ZIP structure, paths, byte limits and file hashes, but not domain records or image decoding. */
    fun validate(platform: PlatformServices, file: Path): Manifest {
        require(PortableFiles.size(file) in 1..MAX_ARCHIVE) { "Archive size is invalid" }
        checkDirectoryBounds(file)
        PortableZip.reader(file).closeAfter { zip ->
            val all = zip.entries
            require(all.size <= MAX_ENTRIES) { "Too many archive entries" }
            require(all.isNotEmpty() && all.none { it.isDirectory })
            require(all.map { it.name }.toSet().size == all.size) { "Duplicate archive entry" }
            require(all.all { it.name == MANIFEST || allowed(it.name) }) { "Unexpected archive path" }
            val manifestEntry = zip.entry(MANIFEST) ?: error("Missing manifest")
            val manifestSize = requireNotNull(manifestEntry.size)
            require(manifestSize in 1..MAX_MANIFEST)
            val manifest = zip.open(MANIFEST).closeAfter { input ->
                val bytes = readLimited(input, MAX_MANIFEST)
                val reader = PortableJsonReader(Buffer().apply { write(bytes, 0, bytes.size) })
                readManifest(reader).also { reader.requireEndDocument() }
            }
            require(manifest.version == VERSION) { "Unsupported backup version" }
            require(manifest.appVersion.isNotBlank() && manifest.appVersion.length <= 128 && manifest.createdAt > 0 && manifest.schemaVersion > 0)
            require(manifest.counts.size <= 64 && manifest.counts.all { (key, value) -> key.matches(Regex("[a-z_]{1,40}")) && value in 0..1_000_000 })
            require(manifest.files.keys.containsAll(dataNames) && manifest.files.keys.all(::allowed))
            require(all.map { it.name }.toSet() == manifest.files.keys + MANIFEST) { "Manifest file list mismatch" }
            var total = 0L
            manifest.files.forEach { (name, info) ->
                require(digestPattern.matches(info.sha256)) { "Invalid digest" }
                require(info.size in 0..limit(name)) { "Claimed entry size is out of range" }
                requireNotNull(zip.entry(name))
                total += info.size
                require(total <= MAX_TOTAL) { "Archive size limit exceeded" }
                val hash = platform.newSha256()
                var actual = 0L
                zip.open(name).closeAfter { input ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        actual += read
                        require(actual <= info.size && actual <= limit(name)) { "Entry integrity check failed" }
                        hash.update(buffer, 0, read)
                    }
                }
                require(actual == info.size && hash.digest().hex() == info.sha256) { "Entry integrity check failed" }
            }
            return manifest
        }
    }

    private fun checkDirectoryBounds(file: Path) {
        val fileSystem = PortableFiles.fileSystem
        val length = PortableFiles.size(file)
        require(length >= 22)
        val end = fileSystem.source(file).buffer().closeAfter { it.skip(length - 22); it.readByteArray(22) }
        require(end.intLe(0) == 0x06054b50)
        val disk = end.shortLe(4)
        val directoryDisk = end.shortLe(6)
        val diskEntries = end.shortLe(8)
        val entries = end.shortLe(10)
        val size = end.intLe(12).toLong() and 0xffffffffL
        val offset = end.intLe(16).toLong() and 0xffffffffL
        val commentLength = end.shortLe(20)
        require(disk == 0 && directoryDisk == 0 && diskEntries == entries && entries in 1..MAX_ENTRIES)
        require(commentLength == 0 && size <= 8L * 1024 * 1024 && offset + size == length - 22)
    }

    private fun writeManifest(writer: PortableJsonWriter, manifest: Manifest) {
        writer.beginObject()
        writer.name("format").value("cardfolio-backup")
        writer.name("version").value(manifest.version)
        writer.name("appVersion").value(manifest.appVersion)
        writer.name("createdAt").value(manifest.createdAt)
        writer.name("schemaVersion").value(manifest.schemaVersion)
        writer.name("counts").beginObject()
        manifest.counts.entries.sortedBy { it.key }.associate { it.key to it.value }.forEach { (key, value) -> writer.name(key).value(value) }
        writer.endObject()
        writer.name("files").beginObject()
        manifest.files.entries.sortedBy { it.key }.associate { it.key to it.value }.forEach { (name, info) ->
            writer.name(name).beginObject().name("size").value(info.size).name("sha256").value(info.sha256).endObject()
        }
        writer.endObject().endObject()
    }

    private fun readManifest(reader: PortableJsonReader): Manifest {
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
                "format" -> format = reader.nextString()
                "version" -> version = reader.nextLong().also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) }.toInt()
                "appVersion" -> app = reader.nextString()
                "createdAt" -> created = reader.nextLong()
                "schemaVersion" -> schema = reader.nextLong().also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) }.toInt()
                "counts" -> {
                    val values = linkedMapOf<String, Int>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(key !in values && values.size < 64)
                        values[key] = reader.nextLong().also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) }.toInt()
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
                            when (field) {
                                "size" -> size = reader.nextLong()
                                "sha256" -> hash = reader.nextString()
                                else -> error("Unknown file field")
                            }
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
        require(format == "cardfolio-backup")
        return Manifest(requireNotNull(version), requireNotNull(app), requireNotNull(created), requireNotNull(schema), requireNotNull(counts), requireNotNull(files))
    }

    private fun ByteArray.intLe(offset: Int): Int =
        (this[offset].toInt() and 0xff) or ((this[offset + 1].toInt() and 0xff) shl 8) or
            ((this[offset + 2].toInt() and 0xff) shl 16) or ((this[offset + 3].toInt() and 0xff) shl 24)

    private fun ByteArray.shortLe(offset: Int): Int =
        (this[offset].toInt() and 0xff) or ((this[offset + 1].toInt() and 0xff) shl 8)
}
