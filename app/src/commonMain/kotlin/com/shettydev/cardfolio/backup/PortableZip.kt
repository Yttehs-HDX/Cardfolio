package com.shettydev.cardfolio.backup

import okio.BufferedSink
import okio.BufferedSource
import okio.Closeable
import okio.Path

data class PortableZipEntry(
    val name: String,
    val size: Long?,
    val isDirectory: Boolean,
)

/** Random-access reader for one private archive file. */
expect class PortableZipReader(path: Path) : Closeable {
    val entries: List<PortableZipEntry>
    fun entry(name: String): PortableZipEntry?
    fun open(name: String): BufferedSource
}

/** Streaming writer. Closing an entry sink closes only that entry, not the archive. */
expect class PortableZipWriter(destination: BufferedSink) : Closeable {
    fun putNextEntry(name: String): BufferedSink
}

expect object PortableZip {
    fun reader(path: Path): PortableZipReader
    fun writer(destination: BufferedSink): PortableZipWriter
}
