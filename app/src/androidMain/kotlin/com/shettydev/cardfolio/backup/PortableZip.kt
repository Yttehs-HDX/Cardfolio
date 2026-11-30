package com.shettydev.cardfolio.backup

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import okio.BufferedSink
import okio.BufferedSource
import okio.Closeable
import okio.ForwardingSink
import okio.Path
import okio.buffer
import okio.sink
import okio.source

actual class PortableZipReader actual constructor(path: Path) : Closeable {
    private val zip = ZipFile(File(path.toString()))

    actual val entries: List<PortableZipEntry>
        get() = zip.entries().toList().map { PortableZipEntry(it.name, it.size, it.isDirectory) }

    actual fun entry(name: String): PortableZipEntry? = zip.getEntry(name)?.let {
        PortableZipEntry(it.name, it.size, it.isDirectory)
    }

    actual fun open(name: String): BufferedSource =
        zip.getInputStream(requireNotNull(zip.getEntry(name)) { "Missing ZIP entry" }).source().buffer()

    override fun close() = zip.close()
}

actual class PortableZipWriter actual constructor(destination: BufferedSink) : Closeable {
    private val zip = ZipOutputStream(destination.outputStream())

    actual fun putNextEntry(name: String): BufferedSink {
        zip.putNextEntry(ZipEntry(name))
        // ZipOutputStream writes through a BufferedSink of its own, so the entry must be
        // flushed before it is closed or the payload never reaches the archive.
        val sink = zip.sink()
        return object : ForwardingSink(sink) {
            override fun close() {
                flush()
                zip.closeEntry()
            }
        }.buffer()
    }

    override fun close() = zip.close()
}

actual object PortableZip {
    actual fun reader(path: Path): PortableZipReader = PortableZipReader(path)
    actual fun writer(destination: BufferedSink): PortableZipWriter = PortableZipWriter(destination)
}
