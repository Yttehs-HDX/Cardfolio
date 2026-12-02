package com.shettydev.cardfolio.backup
import com.shettydev.cardfolio.closeAfter

import com.shettydev.cardfolio.PlatformServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.buffer
import okio.Buffer
import okio.Path
import okio.use

/**
 * Optional outer encryption for a portable archive. The plaintext archive is encrypted as one
 * AES-256-GCM stream. The CFE1 header is authenticated as additional data.
 */
internal object PortableEncryption {
    private val MAGIC = byteArrayOf(0x43, 0x46, 0x45, 0x31)
    private const val VERSION = 1
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val ITERATIONS = 210_000
    private const val MAX_ITERATIONS = 2_000_000
    private const val MAX_PASSWORD = 1024
    private const val MAX_ARCHIVE = 600L * 1024 * 1024

    class PasswordRequiredException : Exception("Backup is encrypted")
    class WrongPasswordException(cause: Throwable? = null) : Exception("Wrong password or damaged backup", cause)

    private data class Header(val bytes: ByteArray, val salt: ByteArray, val nonce: ByteArray, val iterations: Int)

    fun isEncrypted(file: Path): Boolean {
        if (PortableFiles.size(file) < MAGIC.size) return false
        val prefix = PortableFiles.fileSystem.source(file).buffer().closeAfter { it.readByteArray(MAGIC.size.toLong()) }
        return prefix.contentEquals(MAGIC)
    }

    suspend fun encrypt(platform: PlatformServices, source: Path, destination: Path, password: String) =
        withContext(Dispatchers.Default) {
            require(source.toString() != destination.toString()) { "Source and destination must differ" }
            require(password.length in 8..MAX_PASSWORD) { "Password must be 8 to $MAX_PASSWORD characters" }
            require(PortableFiles.size(source) in 1..MAX_ARCHIVE) { "Archive size is invalid" }
            val salt = PortableCrypto.randomBytes(SALT_BYTES)
            val nonce = PortableCrypto.randomBytes(NONCE_BYTES)
            val header = header(salt, nonce, ITERATIONS)
            try {
                PortableFiles.sink(destination).closeAfter { output ->
                    output.write(header)
                    output.flush()
                    PortableFiles.source(source).closeAfter { input ->
                        PortableCrypto.encrypt(password, salt, nonce, header, ITERATIONS, input, output)
                    }
                    output.flush()
                    platform.syncFile(destination.toString())
                }
            } catch (failure: Throwable) {
                PortableFiles.delete(destination)
                throw failure
            }
        }

    suspend fun decrypt(platform: PlatformServices, source: Path, destination: Path, password: String) =
        withContext(Dispatchers.Default) {
            require(source.toString() != destination.toString()) { "Source and destination must differ" }
            require(password.isNotEmpty() && password.length <= MAX_PASSWORD) { "Invalid password" }
            try {
                PortableFiles.source(source).closeAfter { input ->
                    val header = readHeader(input)
                    PortableFiles.sink(destination).closeAfter { output ->
                        PortableCrypto.decrypt(password, header.salt, header.nonce, header.bytes, header.iterations, input, output, MAX_ARCHIVE)
                        output.flush()
                        platform.syncFile(destination.toString())
                    }
                }
            } catch (failure: PortableCryptoException) {
                PortableFiles.delete(destination)
                throw WrongPasswordException(failure)
            } catch (failure: Throwable) {
                PortableFiles.delete(destination)
                throw failure
            }
        }

    private fun header(salt: ByteArray, nonce: ByteArray, iterations: Int): ByteArray =
        Buffer().apply {
            write(MAGIC)
            writeByte(VERSION)
            writeInt(iterations)
            writeByte(salt.size)
            write(salt)
            writeByte(nonce.size)
            write(nonce)
        }.readByteArray()

    private fun readHeader(source: okio.BufferedSource): Header {
        val magic = source.readByteArray(MAGIC.size.toLong())
        require(magic.contentEquals(MAGIC)) { "Not an encrypted Cardfolio backup" }
        require(source.readByte().toInt() and 0xff == VERSION) { "Unsupported encrypted backup version" }
        val iterations = source.readInt()
        require(iterations in 10_000..MAX_ITERATIONS) { "Unsupported key derivation cost" }
        val salt = source.readByteArray((source.readByte().toInt() and 0xff).toLong())
        require(salt.size in SALT_BYTES..32) { "Invalid salt" }
        val nonce = source.readByteArray((source.readByte().toInt() and 0xff).toLong())
        require(nonce.size in NONCE_BYTES..16) { "Invalid nonce" }
        return Header(header(salt, nonce, iterations), salt, nonce, iterations)
    }
}
