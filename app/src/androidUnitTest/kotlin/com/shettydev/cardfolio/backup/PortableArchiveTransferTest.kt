package com.shettydev.cardfolio.backup

import kotlinx.coroutines.runBlocking
import okio.Buffer
import okio.IOException
import okio.Sink
import okio.buffer
import okio.Timeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class PortableArchiveTransferTest {
    private val scope = unitTestAppScope()

    @Test fun streamCopyAndReadbackHaveTheSameDigest() = runBlocking {
        val bytes = ByteArray(100_000) { (it * 31).toByte() }
        val input = Buffer().write(bytes)
        val output = Buffer()
        val written = PortableArchiveTransfer.transfer(scope, input, output, bytes.size.toLong())
        val writtenBytes = output.readByteArray()
        val readBack = PortableArchiveTransfer.transfer(scope, Buffer().write(writtenBytes), null, written.size)
        assertArrayEquals(bytes, writtenBytes)
        assertEquals(written, readBack)
    }

    @Test fun sizeLimitAndInterruptedOutputFailWithoutChangingTheSource() = runBlocking {
        val bytes = ByteArray(100_000) { it.toByte() }
        val original = bytes.copyOf()
        try {
            PortableArchiveTransfer.transfer(scope, Buffer().write(bytes), Buffer(), 100)
            fail("Oversized input accepted")
        } catch (_: IllegalArgumentException) { }
        val broken = object : Sink {
            override fun write(source: Buffer, byteCount: Long) { throw IOException("Synthetic output failure") }
            override fun flush() = Unit
            override fun timeout(): Timeout = Timeout.NONE
            override fun close() = Unit
        }.buffer()
        try {
            PortableArchiveTransfer.transfer(scope, Buffer().write(bytes), broken, bytes.size.toLong())
            fail("Output failure accepted")
        } catch (_: IOException) { }
        assertArrayEquals(original, bytes)
    }

    @Test fun stalledProviderTerminatesInsteadOfHanging() = runBlocking {
        val stalled = object : okio.Source {
            override fun read(sink: Buffer, byteCount: Long): Long = 0L
            override fun timeout(): Timeout = Timeout.NONE
            override fun close() = Unit
        }.buffer()
        // okio reports a zero-byte read as end of input, so transfer returns instead of looping.
        val digest = PortableArchiveTransfer.transfer(scope, stalled, null, 100)
        assertEquals(0L, digest.size)
    }
}
