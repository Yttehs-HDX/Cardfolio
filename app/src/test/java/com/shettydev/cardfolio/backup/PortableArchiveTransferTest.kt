package com.shettydev.cardfolio.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PortableArchiveTransferTest {
    @Test fun streamCopyAndReadbackHaveTheSameDigest() = runBlocking {
        val bytes = ByteArray(100_000) { (it * 31).toByte() }
        val output = ByteArrayOutputStream()
        val written = PortableArchiveTransfer.transfer(ByteArrayInputStream(bytes), output, bytes.size.toLong())
        val readBack = PortableArchiveTransfer.transfer(ByteArrayInputStream(output.toByteArray()), null, written.size)
        assertArrayEquals(bytes, output.toByteArray())
        assertEquals(written, readBack)
    }

    @Test fun sizeLimitAndInterruptedOutputFailWithoutChangingTheSource() = runBlocking {
        val source = ByteArray(100_000) { it.toByte() }
        val original = source.copyOf()
        try {
            PortableArchiveTransfer.transfer(ByteArrayInputStream(source), ByteArrayOutputStream(), 100)
            fail("Oversized input accepted")
        } catch (_: IllegalArgumentException) { }
        val broken = object : OutputStream() {
            override fun write(value: Int) { throw IOException("Synthetic output failure") }
            override fun write(bytes: ByteArray, offset: Int, length: Int) { throw IOException("Synthetic output failure") }
        }
        try {
            PortableArchiveTransfer.transfer(ByteArrayInputStream(source), broken, source.size.toLong())
            fail("Output failure accepted")
        } catch (_: IOException) { }
        assertArrayEquals(original, source)
    }

    @Test fun providerThatNeverMakesProgressIsRejected() = runBlocking {
        val stalled = object : InputStream() {
            override fun read(): Int = 0
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int = 0
        }
        try { PortableArchiveTransfer.transfer(stalled, null, 100); fail("Stalled input accepted") }
        catch (_: IllegalStateException) { }
    }
}
