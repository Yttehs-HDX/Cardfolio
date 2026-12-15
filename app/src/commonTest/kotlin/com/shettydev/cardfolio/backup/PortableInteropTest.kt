package com.shettydev.cardfolio.backup

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import okio.Buffer
import okio.ByteString.Companion.decodeHex
import okio.FileSystem
import okio.ForwardingSource
import okio.buffer
import okio.use

class PortableInteropTest {
    private val salt = ByteArray(16) { 3 }
    private val nonce = ByteArray(12) { 5 }
    private val header = "CFE1-header".encodeToByteArray()
    private val secret = "跨平台-test"

    @Test
    fun opensIndependentAesGcmVectorAndRejectsTampering() {
        // PBKDF2-HMAC-SHA256 and AES-256-GCM vectors generated with OpenSSL via Node crypto.
        val sealed = "f93a13a5ba21db513abc7f0079a7b2a8f04ee9e7e76c45c47ad17409cdc4398c4d60e4".decodeHex().toByteArray()
        fun open(bytes: ByteArray, aad: ByteArray = header): String {
            val output = Buffer()
            PortableCrypto.decrypt(secret, salt, nonce, aad, 10_000, Buffer().write(bytes), output, 64)
            return output.readUtf8()
        }
        assertEquals("Cardfolio 跨平台", open(sealed))
        assertFailsWith<PortableCryptoException> { open(sealed, header.reversedArray()) }
        for (index in listOf(0, sealed.lastIndex)) {
            val changed = sealed.copyOf()
            changed[index] = (changed[index].toInt() xor 1).toByte()
            assertFailsWith<PortableCryptoException> { open(changed) }
        }
    }

    @Test
    fun acceptsExtendedNonceAndRejectsMissingTag() {
        val sealed = "e952617977d14f58cb149314fbe1f4c9144c06b405574e45ea14aa9686fadb7d75fc0a".decodeHex()
        val output = Buffer()
        val extended = ByteArray(16) { 5 }
        PortableCrypto.decrypt(secret, salt, extended, header, 10_000, Buffer().write(sealed), output, 64)
        assertEquals("Cardfolio 跨平台", output.readUtf8())
        assertFailsWith<PortableCryptoException> {
            PortableCrypto.decrypt(secret, salt, extended, header, 10_000, Buffer().write(sealed, 0, 15), Buffer(), 64)
        }
    }

    @Test
    fun encryptionMatchesIndependentVectorAcrossUnevenReads() {
        val plain = ByteArray(65_549) { (it % 251).toByte() }
        val encrypted = Buffer()
        PortableCrypto.encrypt(secret, salt, nonce, header, 10_000, fragmented(Buffer().write(plain), 503), encrypted)
        assertEquals("4800ffde89ab9ef04d27fa9cd25929a463e082df245f768f79067f160e07c9ff", encrypted.snapshot().sha256().hex())
        val output = Buffer()
        PortableCrypto.decrypt(secret, salt, nonce, header, 10_000, fragmented(encrypted, 1031), output, plain.size.toLong())
        assertContentEquals(plain, output.readByteArray())
    }

    private fun fragmented(input: Buffer, chunk: Long) = object : ForwardingSource(input) {
        override fun read(sink: Buffer, byteCount: Long) = super.read(sink, minOf(byteCount, chunk))
    }.buffer()

    @Test
    fun zipPreservesMultiSegmentImageAndFollowingEntry() {
        val image = Random(73).nextBytes(147_457)
        val file = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "${PortableCrypto.randomBytes(16).hex()}.zip"
        try {
            PortableFiles.sink(file).use { sink ->
                PortableZip.writer(sink).use { zip ->
                    zip.putNextEntry("image").use { it.write(image) }
                    zip.putNextEntry("manifest").use { it.writeUtf8("卡面") }
                }
            }
            PortableZip.reader(file).use { zip ->
                assertContentEquals(image, zip.open("image").use { it.readByteArray() })
                assertEquals("卡面", zip.open("manifest").use { it.readUtf8() })
            }
        } finally {
            FileSystem.SYSTEM.delete(file)
        }
    }
}
