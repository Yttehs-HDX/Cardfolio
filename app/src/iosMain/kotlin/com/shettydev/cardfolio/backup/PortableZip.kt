package com.shettydev.cardfolio.backup
import kotlinx.cinterop.*
import com.shettydev.cardfolio.closeAfter
import platform.Foundation.*
import platform.UIKit.*

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.Closeable
import okio.FileHandle
import okio.FileSystem
import okio.Path
import okio.Sink
import okio.Source
import okio.Timeout
import okio.buffer
import platform.zlib.*
import platform.zlib.MAX_WBITS
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_FINISH
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.deflate
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2
import platform.zlib.z_stream

private const val LOCAL_HEADER = 0x04034b50L
private const val CENTRAL_HEADER = 0x02014b50L
private const val END_HEADER = 0x06054b50L
private const val DATA_DESCRIPTOR = 0x08074b50L
private const val UTF8_FLAG = 0x0800
private const val DEFLATE_METHOD = 8
private const val STORED_METHOD = 0
private const val UINT32_MAX = 0xffffffffL

actual class PortableZipReader actual constructor(path: Path) : Closeable {
    private val file: FileHandle = FileSystem.SYSTEM.openReadOnly(path)
    private val byName: Map<String, Entry>
    actual val entries: List<PortableZipEntry>

    init {
        val parsed = try {
            parseEntries()
        } catch (failure: Throwable) {
            runCatching { file.close() }
            throw failure
        }
        byName = parsed.associateBy { it.name }
        entries = parsed.map { PortableZipEntry(it.name, it.uncompressedSize, it.isDirectory) }
    }

    private fun parseEntries(): List<Entry> {
        val size = file.size()
        require(size >= 22) { "Truncated ZIP archive" }
        val tailSize = minOf(size, 65_557L)
        val bytes = ByteArray(tailSize.toInt())
        readFileFully(file, size - tailSize, bytes, "Truncated ZIP archive")
        var end = -1
        for (index in bytes.size - 22 downTo 0) {
            if (readInt(bytes, index) == END_HEADER && index + 22 + readShort(bytes, index + 20) == bytes.size) {
                end = index
                break
            }
        }
        check(end >= 0) { "Missing ZIP directory" }
        val disk = readShort(bytes, end + 4)
        val centralDisk = readShort(bytes, end + 6)
        val diskCount = readShort(bytes, end + 8)
        val count = readShort(bytes, end + 10)
        val centralSize = readInt(bytes, end + 12) and UINT32_MAX
        val centralOffset = readInt(bytes, end + 16) and UINT32_MAX
        check(disk == 0 && centralDisk == 0 && diskCount == count) { "Multi-disk ZIP is unsupported" }
        check(count != 0xffff && centralSize != UINT32_MAX && centralOffset != UINT32_MAX) { "ZIP64 is unsupported" }
        check(centralOffset <= size && centralSize <= size - centralOffset) { "Invalid ZIP directory" }
        val parsed = mutableListOf<Entry>()
        file.source(centralOffset).buffer().closeAfter { central ->
            repeat(count) {
                val header = ByteArray(46)
                central.readFully(header)
                check(readInt(header, 0) == CENTRAL_HEADER) { "Invalid ZIP directory entry" }
                val flags = readShort(header, 8)
                val method = readShort(header, 10)
                val crc = readInt(header, 16) and UINT32_MAX
                val compressedSize = readInt(header, 20) and UINT32_MAX
                val uncompressedSize = readInt(header, 24) and UINT32_MAX
                val nameSize = readShort(header, 28).toInt()
                val extraSize = readShort(header, 30).toInt()
                val commentSize = readShort(header, 32).toInt()
                val localOffset = readInt(header, 42) and UINT32_MAX
                check(flags and 0x0001 == 0) { "Encrypted ZIP entries are unsupported" }
                check(method == STORED_METHOD || method == DEFLATE_METHOD) { "Unsupported ZIP compression" }
                check(compressedSize != UINT32_MAX && uncompressedSize != UINT32_MAX && localOffset != UINT32_MAX) { "ZIP64 is unsupported" }
                val nameBytes = ByteArray(nameSize)
                central.readFully(nameBytes)
                skipOrThrow(central, extraSize.toLong())
                skipOrThrow(central, commentSize.toLong())
                val name = nameBytes.decodeToString()
                parsed += Entry(name, method, crc, compressedSize, uncompressedSize, localOffset, name.endsWith('/'))
            }
        }
        check(parsed.map { it.name }.distinct().size == parsed.size) { "Duplicate ZIP entry" }
        return parsed
    }

    actual fun entry(name: String): PortableZipEntry? = byName[name]?.let {
        PortableZipEntry(it.name, it.uncompressedSize, it.isDirectory)
    }

    actual fun open(name: String): BufferedSource {
        val entry = byName[name] ?: throw IllegalArgumentException("Missing ZIP entry $name")
        if (entry.isDirectory) return Buffer()
        check(entry.localOffset <= file.size() - 30L) { "Invalid ZIP local header" }
        val header = ByteArray(30)
        readFileFully(file, entry.localOffset, header, "Truncated ZIP local header")
        check(readInt(header, 0) == LOCAL_HEADER) { "Invalid ZIP local header" }
        val dataOffset = entry.localOffset + 30 + readShort(header, 26) + readShort(header, 28)
        check(dataOffset <= file.size() && entry.compressedSize <= file.size() - dataOffset) { "Invalid ZIP entry bounds" }
        val compressed = BoundedSource(file.source(dataOffset), entry.compressedSize)
        val decoded = if (entry.method == DEFLATE_METHOD) {
            try {
                InflaterSource(compressed)
            } catch (failure: Throwable) {
                compressed.close()
                throw failure
            }
        } else {
            compressed
        }
        return try {
            ChecksumSource(decoded, entry.uncompressedSize, entry.crc).buffer()
        } catch (failure: Throwable) {
            decoded.close()
            throw failure
        }
    }

    override fun close() = file.close()


    private data class Entry(
        val name: String,
        val method: Int,
        val crc: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localOffset: Long,
        val isDirectory: Boolean,
    )
}

actual class PortableZipWriter actual constructor(private val destination: BufferedSink) : Closeable {
    private var current: EntryWriter? = null
    private val records = mutableListOf<Record>()
    private var written = 0L
    private var closed = false

    actual fun putNextEntry(name: String): BufferedSink {
        check(!closed) { "ZIP writer is closed" }
        check(current == null) { "Previous ZIP entry is still open" }
        val bytes = name.encodeToByteArray()
        require(bytes.isNotEmpty() && bytes.size <= 0xffff && !name.startsWith('/')) { "Invalid ZIP entry name" }
        val offset = written
        writeInt(LOCAL_HEADER)
        writeShort(20)
        writeShort(UTF8_FLAG or 0x0008)

        writeShort(DEFLATE_METHOD)
        writeShort(0)
        writeShort(0x0021)
        writeInt(0L)
        writeInt(0L)
        writeInt(0L)
        writeShort(bytes.size)

        writeShort(0)
        write(bytes)
        val entry = EntryWriter(destination) { compressedSize, uncompressedSize, crc ->
            written += compressedSize
            writeInt(DATA_DESCRIPTOR)
            writeInt(crc)
            writeInt(compressedSize)
            writeInt(uncompressedSize)
            records += Record(bytes, offset, crc, compressedSize, uncompressedSize)
            current = null
        }
        current = entry
        return entry.buffer()
    }

    override fun close() {
        if (closed) return
        current?.closeEntry()
        val centralOffset = written
        for (record in records) {
            writeInt(CENTRAL_HEADER)
            writeShort(20)
            writeShort(20)
            writeShort(UTF8_FLAG or 0x0008)
            writeShort(DEFLATE_METHOD)
            writeShort(0)
            writeShort(0x0021)
            writeInt(record.crc)
            writeInt(record.compressedSize)
            writeInt(record.uncompressedSize)
            writeShort(record.name.size)
            writeShort(0)
            writeShort(0)
            writeShort(0)
            writeShort(0)
            writeInt(0L)
            writeInt(record.offset)
            write(record.name)
        }
        val centralSize = written - centralOffset
        check(records.size <= 0xffff && centralSize <= UINT32_MAX && centralOffset <= UINT32_MAX) { "ZIP64 is required" }
        writeInt(END_HEADER)
        writeShort(0)
        writeShort(0)
        writeShort(records.size)
        writeShort(records.size)
        writeInt(centralSize)
        writeInt(centralOffset)
        writeShort(0)
        destination.flush()
        closed = true
    }

    private fun writeInt(value: Long) {
        require(value in 0..UINT32_MAX)
        write(ByteArray(4) { ((value ushr (it * 8)) and 0xff).toByte() })
    }

    private fun writeShort(value: Int) {
        require(value in 0..0xffff)
        write(byteArrayOf(value.toByte(), (value ushr 8).toByte()))
    }

    private fun write(bytes: ByteArray) {
        destination.write(bytes)
        written += bytes.size
    }

    private data class Record(
        val name: ByteArray,
        val offset: Long,
        val crc: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
    )
}

private fun newZStream() = nativeHeap.alloc<z_stream> {
    zalloc = null
    zfree = null
    opaque = null
    next_in = null
    avail_in = 0u
}

private class EntryWriter(
    private val destination: BufferedSink,
    private val onFinish: (Long, Long, Long) -> Unit,
) : Sink {
    private val stream = newZStream()
    private val input = ByteArray(32 * 1024)
    private val output = ByteArray(32 * 1024)
    private val crc = PortableCrc32()
    private var closed = false

    init {
        val status = deflateInit2(stream.ptr, -1, Z_DEFLATED, -MAX_WBITS, 8, Z_DEFAULT_STRATEGY)
        if (status != Z_OK) {
            nativeHeap.free(stream)
            error("Cannot initialize deflate")
        }
    }

    override fun write(source: Buffer, byteCount: Long) {
        check(!closed)
        var remaining = byteCount
        while (remaining > 0) {
            val count = minOf(remaining, input.size.toLong()).toInt()
            source.readExact(input, 0, count, "Truncated ZIP entry source")
            crc.update(input, 0, count)
            try {
                input.usePinned {
                    stream.next_in = it.addressOf(0).reinterpret<UByteVar>()
                    stream.avail_in = count.toUInt()
                    while (stream.avail_in > 0u) {
                        val beforeIn = stream.avail_in
                        pump(Z_NO_FLUSH)
                        val progressed = stream.avail_in < beforeIn || stream.avail_out < output.size.toUInt()
                        check(progressed) { "Deflate made no progress" }
                    }
                }
            } finally {
                stream.next_in = null
            }
            remaining -= count
        }
    }

    fun closeEntry() {
        if (closed) return
        closed = true
        try {
            stream.next_in = null
            stream.avail_in = 0u
            while (true) {
                val status = pump(Z_FINISH)
                if (status == Z_STREAM_END) break
                val produced = output.size - stream.avail_out.toInt()
                check(produced > 0) { "Deflate made no progress" }
            }
            val compressedSize = stream.total_out.toLong()
            val uncompressedSize = stream.total_in.toLong()
            check(compressedSize <= UINT32_MAX && uncompressedSize <= UINT32_MAX) { "ZIP64 is required" }
            onFinish(compressedSize, uncompressedSize, crc.digest())
        } finally {
            deflateEnd(stream.ptr)
            nativeHeap.free(stream)
        }
    }

    override fun close() = closeEntry()
    override fun flush() = destination.flush()
    override fun timeout(): Timeout = destination.timeout()

    private fun pump(flush: Int): Int {
        val status = output.usePinned {
            stream.next_out = it.addressOf(0).reinterpret<UByteVar>()
            stream.avail_out = output.size.toUInt()
            deflate(stream.ptr, flush)
        }
        stream.next_out = null
        check(
            status == Z_OK || status == Z_STREAM_END ||
                (flush == Z_FINISH && status == Z_BUF_ERROR)
        ) { "Deflate failed with status $status" }
        val produced = output.size - stream.avail_out.toInt()
        if (produced > 0) destination.write(output, 0, produced)
        return status
    }
}

private class InflaterSource(private val compressed: BoundedSource) : Source {

    private val stream = newZStream()
    private val input = ByteArray(32 * 1024)
    private val output = ByteArray(32 * 1024)
    private val staged = Buffer()
    private var inputOffset = 0
    private var finished = false
    private var closed = false

    init {
        val status = inflateInit2(stream.ptr, -MAX_WBITS)
        if (status != Z_OK) {
            nativeHeap.free(stream)
            error("Cannot initialize inflate")
        }
    }

    override fun read(sink: Buffer, byteCount: Long): Long {
        check(!closed)
        require(byteCount > 0)
        if (finished) return -1
        while (true) {
            if (stream.avail_in == 0u && compressed.remaining > 0) {
                val count = compressed.read(staged, input.size.toLong())
                check(count > 0) { "Truncated deflate stream" }
                staged.readExact(input, 0, count.toInt(), "Truncated deflate stream")
                inputOffset = 0
                stream.avail_in = count.toUInt()
            }
            val capacity = minOf(byteCount, output.size.toLong()).toInt()
            val beforeIn = stream.avail_in
            val status = input.usePinned { inputPin ->
                stream.next_in = if (beforeIn == 0u) null else inputPin.addressOf(inputOffset).reinterpret<UByteVar>()
                output.usePinned { outputPin ->
                    stream.next_out = outputPin.addressOf(0).reinterpret<UByteVar>()
                    stream.avail_out = capacity.toUInt()
                    inflate(stream.ptr, Z_NO_FLUSH)
                }
            }
            stream.next_in = null
            stream.next_out = null
            val consumed = beforeIn - stream.avail_in
            inputOffset += consumed.toInt()
            val produced = capacity - stream.avail_out.toInt()
            if (produced > 0) sink.write(output, 0, produced)
            if (status == Z_STREAM_END) {
                finished = true
                check(stream.avail_in == 0u && compressed.remaining == 0L) { "Trailing compressed bytes" }
                return if (produced > 0) produced.toLong() else -1
            }
            check(status == Z_OK || status == Z_BUF_ERROR) { "Inflate failed with status $status" }
            if (produced > 0) return produced.toLong()
            check(consumed > 0u) { "Truncated deflate stream" }
        }
    }

    override fun timeout(): Timeout = compressed.timeout()

    override fun close() {
        if (!closed) {
            inflateEnd(stream.ptr)
            nativeHeap.free(stream)
            compressed.close()
            closed = true
        }
    }
}

private class BoundedSource(private val source: Source, var remaining: Long) : Source {
    override fun read(sink: Buffer, byteCount: Long): Long {
        require(byteCount > 0)
        if (remaining == 0L) return -1
        val count = source.read(sink, minOf(byteCount, remaining))
        check(count >= 0) { "Truncated ZIP entry" }
        remaining -= count
        return count
    }

    override fun timeout(): Timeout = source.timeout()
    override fun close() = source.close()
}

private class ChecksumSource(
    private val source: Source,
    private val expectedSize: Long,
    private val expectedCrc: Long,
) : Source {
    private val input = ByteArray(32 * 1024)
    private val buffer = Buffer()
    private val crc = PortableCrc32()
    private var size = 0L

    override fun read(sink: Buffer, byteCount: Long): Long {
        val count = source.read(buffer, minOf(byteCount, input.size.toLong()))
        if (count < 0) {
            check(size == expectedSize) { "ZIP entry size mismatch" }
            check(crc.digest() == expectedCrc) { "ZIP entry checksum mismatch" }
        } else if (count > 0) {
            val length = count.toInt()
            buffer.readExact(input, 0, length, "Truncated ZIP entry")
            size += count
            check(size <= expectedSize) { "ZIP entry exceeds its declared size" }
            crc.update(input, 0, length)
            sink.write(input, 0, length)
        }
        return count
    }

    override fun timeout(): Timeout = source.timeout()
    override fun close() = source.close()
}

actual object PortableZip {
    actual fun reader(path: Path): PortableZipReader = PortableZipReader(path)
    actual fun writer(destination: BufferedSink): PortableZipWriter = PortableZipWriter(destination)
}

private fun Buffer.readExact(target: ByteArray, offset: Int, byteCount: Int, message: String) {
    var position = offset
    var remaining = byteCount
    while (remaining > 0) {
        val count = read(target, position, remaining)
        check(count > 0) { message }
        position += count
        remaining -= count
    }
}

private fun readFileFully(file: FileHandle, fileOffset: Long, target: ByteArray, message: String) {
    var position = 0
    while (position < target.size) {
        val count = file.read(fileOffset + position, target, position, target.size - position)
        check(count > 0) { message }
        position += count
    }
}

private fun skipOrThrow(source: BufferedSource, byteCount: Long) {
    var remaining = byteCount
    val scratch = Buffer()
    while (remaining > 0) {
        val read = source.read(scratch, remaining)
        if (read <= 0) throw IllegalStateException("Truncated ZIP directory")
        scratch.clear()
        remaining -= read
    }
}

private fun readShort(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

private fun readInt(bytes: ByteArray, offset: Int): Long =
    readShort(bytes, offset).toLong() or (readShort(bytes, offset + 2).toLong() shl 16)
