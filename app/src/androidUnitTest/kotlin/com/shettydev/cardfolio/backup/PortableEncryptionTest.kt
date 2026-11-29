package com.shettydev.cardfolio.backup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

class PortableEncryptionTest {
    private val password = "correct horse battery staple"

    private fun temp(name: String): File = File.createTempFile("cardfolio-encryption-$name-", ".bin").apply { deleteOnExit() }

    @Test
    fun encryptedArchiveRoundTripsAndLeavesNoPlaintextPrefix() = runBlocking {
        val source = temp("source")
        val ciphertext = temp("ciphertext")
        val restored = temp("restored")
        val bytes = ByteArray(2 * 1024 * 1024).also { Random(7).nextBytes(it) }
        source.writeBytes(bytes)

        PortableEncryption.encrypt(source, ciphertext, password)
        assertTrue(PortableEncryption.isEncrypted(ciphertext))
        assertFalse(ciphertext.readBytes().copyOfRange(0, 8).contentEquals(bytes.copyOfRange(0, 8)))

        PortableEncryption.decrypt(ciphertext, restored, password)
        assertArrayEquals(bytes, restored.readBytes())
    }

    @Test
    fun wrongPasswordFailsClosed() = runBlocking {
        val source = temp("source")
        val ciphertext = temp("ciphertext")
        val restored = temp("restored")
        source.writeBytes("plain backup".toByteArray())
        PortableEncryption.encrypt(source, ciphertext, password)

        var failed = false
        try {
            PortableEncryption.decrypt(ciphertext, restored, "not the password")
        } catch (_: PortableEncryption.WrongPasswordException) {
            failed = true
        }
        assertTrue(failed)
        assertFalse(restored.exists())
    }

    @Test
    fun tamperedCiphertextFailsClosed() = runBlocking {
        val source = temp("source")
        val ciphertext = temp("ciphertext")
        val restored = temp("restored")
        source.writeBytes(ByteArray(4096) { it.toByte() })
        PortableEncryption.encrypt(source, ciphertext, password)
        val bytes = ciphertext.readBytes()
        bytes[bytes.size - 1] = (bytes.last().toInt() xor 1).toByte()
        ciphertext.writeBytes(bytes)

        var failed = false
        try {
            PortableEncryption.decrypt(ciphertext, restored, password)
        } catch (_: PortableEncryption.WrongPasswordException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun encryptedContainerStillValidatesAfterDecryption() = runBlocking {
        val plain = temp("plain-archive").also { it.delete() }
        val ciphertext = temp("encrypted-archive")
        val decrypted = temp("decrypted-archive")
        val names = listOf("cards", "profiles", "accounts", "ledger", "bindings", "remote", "preferences")
        val sources: List<PortableContainer.EntrySource> = names.map { name: String ->
            val bytes = """{"$name":[]}""".toByteArray()
            PortableContainer.EntrySource("cardfolio-backup/data/$name.json") { bytes.inputStream() }
        }
        PortableContainer.write(plain, "test", 1_000, 10, emptyMap<String, Int>(), sources)

        PortableEncryption.encrypt(plain, ciphertext, password)
        PortableEncryption.decrypt(ciphertext, decrypted, password)

        val manifest = PortableContainer.validate(decrypted)
        assertEquals(10, manifest.schemaVersion)
        assertEquals(plain.readBytes().size, decrypted.readBytes().size)
    }

    @Test
    fun plaintextArchiveIsNotReportedAsEncrypted() {
        val file = temp("plain")
        file.writeBytes("PK\u0003\u0004not-encrypted".toByteArray())
        assertFalse(PortableEncryption.isEncrypted(file))
    }

    @Test
    fun shortPasswordIsRejectedForNewArchives() = runBlocking {
        val source = temp("source")
        val ciphertext = temp("ciphertext")
        source.writeBytes("x".toByteArray())
        var failed = false
        try {
            PortableEncryption.encrypt(source, ciphertext, "short")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        assertTrue(ciphertext.length() == 0L)
    }
}
