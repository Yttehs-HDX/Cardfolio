package com.shettydev.cardfolio.backup

import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import okio.Path.Companion.toOkioPath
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

        PortableEncryption.encrypt(UnitTestPlatform, source.toOkioPath(), ciphertext.toOkioPath(), password)
        assertTrue(PortableEncryption.isEncrypted(ciphertext.toOkioPath()))
        assertFalse(ciphertext.readBytes().copyOfRange(0, 8).contentEquals(bytes.copyOfRange(0, 8)))

        PortableEncryption.decrypt(UnitTestPlatform, ciphertext.toOkioPath(), restored.toOkioPath(), password)
        assertArrayEquals(bytes, restored.readBytes())
    }

    @Test
    fun wrongPasswordFailsClosed() = runBlocking {
        val source = temp("source")
        val ciphertext = temp("ciphertext")
        val restored = temp("restored")
        source.writeBytes("plain backup".toByteArray())
        PortableEncryption.encrypt(UnitTestPlatform, source.toOkioPath(), ciphertext.toOkioPath(), password)

        var failed = false
        try {
            PortableEncryption.decrypt(UnitTestPlatform, ciphertext.toOkioPath(), restored.toOkioPath(), "not the password")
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
        PortableEncryption.encrypt(UnitTestPlatform, source.toOkioPath(), ciphertext.toOkioPath(), password)
        val bytes = ciphertext.readBytes()
        bytes[bytes.size - 1] = (bytes.last().toInt() xor 1).toByte()
        ciphertext.writeBytes(bytes)

        var failed = false
        try {
            PortableEncryption.decrypt(UnitTestPlatform, ciphertext.toOkioPath(), restored.toOkioPath(), password)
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
            PortableContainer.EntrySource("cardfolio-backup/data/$name.json") { output -> output.write(bytes) }
        }
        PortableContainer.write(UnitTestPlatform, plain.toOkioPath(), "test", 1_000, 10, emptyMap<String, Int>(), sources)

        PortableEncryption.encrypt(UnitTestPlatform, plain.toOkioPath(), ciphertext.toOkioPath(), password)
        PortableEncryption.decrypt(UnitTestPlatform, ciphertext.toOkioPath(), decrypted.toOkioPath(), password)

        val manifest = PortableContainer.validate(UnitTestPlatform, decrypted.toOkioPath())
        assertEquals(10, manifest.schemaVersion)
        assertEquals(plain.readBytes().size, decrypted.readBytes().size)
    }

    @Test
    fun plaintextArchiveIsNotReportedAsEncrypted() {
        val file = temp("plain")
        file.writeBytes("PK\u0003\u0004not-encrypted".toByteArray())
        assertFalse(PortableEncryption.isEncrypted(file.toOkioPath()))
    }

    @Test
    fun shortPasswordIsRejectedForNewArchives() = runBlocking {
        val source = temp("source")
        val ciphertext = temp("ciphertext")
        source.writeBytes("x".toByteArray())
        var failed = false
        try {
            PortableEncryption.encrypt(UnitTestPlatform, source.toOkioPath(), ciphertext.toOkioPath(), "short")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        assertTrue(ciphertext.length() == 0L)
    }
}
