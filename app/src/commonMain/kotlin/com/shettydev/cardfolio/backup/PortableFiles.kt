package com.shettydev.cardfolio.backup

import com.shettydev.cardfolio.PlatformServices
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.Closeable
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.Path.Companion.toPath

internal expect val platformFileSystem: FileSystem

internal object PortableFiles {
    val fileSystem: FileSystem = platformFileSystem

    fun path(value: String): Path = value.toPath()

    fun tempFile(platform: PlatformServices, prefix: String, suffix: String, directory: String = platform.cacheDir): Path {
        val parent = path(directory)
        if (!fileSystem.exists(parent)) fileSystem.createDirectories(parent)
        while (true) {
            val candidate = parent / "$prefix${platform.randomUuid()}$suffix"
            if (!fileSystem.exists(candidate)) {
                fileSystem.sink(candidate).close()
                return candidate
            }
        }
    }

    fun tempDirectory(platform: PlatformServices, prefix: String, directory: String = platform.cacheDir): Path {
        val parent = path(directory)
        if (!fileSystem.exists(parent)) fileSystem.createDirectories(parent)
        while (true) {
            val candidate = parent / "$prefix${platform.randomUuid()}"
            if (!fileSystem.exists(candidate)) {
                fileSystem.createDirectories(candidate)
                return candidate
            }
        }
    }

    fun delete(path: Path) {
        fileSystem.deleteRecursively(path, mustExist = false)
    }

    fun size(path: Path): Long = fileSystem.metadata(path).size ?: error("Missing file size")

    fun source(path: Path): BufferedSource = fileSystem.source(path).buffer()

    fun sink(path: Path): BufferedSink = fileSystem.sink(path).buffer()
}

internal fun PortableHash.update(source: BufferedSource, byteCount: Long? = null): Long {
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    var emptyReads = 0
    while (true) {
        val count = source.read(buffer)
        if (count < 0) break
        if (count == 0) {
            check(++emptyReads <= 16) { "Input made no progress" }
            continue
        }
        emptyReads = 0
        total += count
        if (byteCount != null) require(total <= byteCount) { "Input size changed" }
        update(buffer, 0, count)
    }
    if (byteCount != null) require(total == byteCount) { "Input size changed" }
    return total
}

internal fun ByteArray.hex(): String {
    val digits = "0123456789abcdef"
    val result = CharArray(size * 2)
    forEachIndexed { index, value ->
        val number = value.toInt() and 0xff
        result[index * 2] = digits[number shr 4]
        result[index * 2 + 1] = digits[number and 0x0f]
    }
    return result.concatToString()
}

internal fun readLimited(source: BufferedSource, limit: Long): ByteArray {
    val output = Buffer()
    val buffer = ByteArray(8192)
    var total = 0L
    var emptyReads = 0
    while (true) {
        val count = source.read(buffer)
        if (count < 0) break
        if (count == 0) {
            check(++emptyReads <= 16) { "Input made no progress" }
            continue
        }
        emptyReads = 0
        total += count
        require(total <= limit) { "JSON document is too large" }
        output.write(buffer, 0, count)
    }
    return output.readByteArray()
}

internal fun copyBuffered(source: BufferedSource, destination: BufferedSink, limit: Long): Long {
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    var emptyReads = 0
    while (true) {
        val count = source.read(buffer)
        if (count < 0) break
        if (count == 0) {
            check(++emptyReads <= 16) { "Input made no progress" }
            continue
        }
        emptyReads = 0
        total += count
        require(total <= limit) { "File is too large" }
        destination.write(buffer, 0, count)
    }
    return total
}

/** Pins an image directory and verifies each opened file through close on platforms that support it. */
interface PortableImageDirectory : Closeable {
    data class Image(val name: String, val size: Long, val sha256: ByteArray)

    fun containsParent(path: String): Boolean
    fun capture(name: String): Image
    fun openSource(image: Image): BufferedSource
}

internal class PortableCrc32 {
    private var value = 0xffffffffL

    fun update(bytes: ByteArray, offset: Int = 0, byteCount: Int = bytes.size) {
        require(offset >= 0 && byteCount >= 0 && offset + byteCount <= bytes.size)
        for (index in offset until offset + byteCount) {
            val tableIndex = ((value xor (bytes[index].toInt() and 0xff).toLong()) and 0xffL).toInt()
            value = (value ushr 8) xor TABLE[tableIndex]
        }
    }

    fun digest(): Long = value xor 0xffffffffL

    private companion object {
        val TABLE = LongArray(256) { index ->
            var current = index.toLong()
            repeat(8) { current = if (current and 1L != 0L) (current ushr 1) xor 0xedb88320L else current ushr 1 }
            current
        }
    }
}
