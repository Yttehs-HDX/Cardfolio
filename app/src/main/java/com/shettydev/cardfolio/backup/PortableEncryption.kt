package com.shettydev.cardfolio.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Optional outer encryption for a portable archive. The plaintext archive is encrypted as one
 * AES-256-GCM stream, so the manifest, counts, paths and image bytes are all confidential.
 * The header (magic, KDF parameters, salt, nonce) is authenticated as AAD.
 */
internal object PortableEncryption {
    private val MAGIC = byteArrayOf(0x43, 0x46, 0x45, 0x31) // CFE1
    private const val VERSION = 1
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val ITERATIONS = 210_000
    private const val MAX_ITERATIONS = 2_000_000
    private const val MAX_PASSWORD = 1024
    private const val MAX_ARCHIVE = 600L * 1024 * 1024
    private const val BUFFER = 32 * 1024

    class PasswordRequiredException : Exception("Backup is encrypted")
    class WrongPasswordException(cause: Throwable? = null) : Exception("Wrong password or damaged backup", cause)

    fun isEncrypted(file: File): Boolean {
        if (file.length() < MAGIC.size) return false
        val prefix = ByteArray(MAGIC.size)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < prefix.size) {
                val read = input.read(prefix, offset, prefix.size - offset)
                if (read < 0) break
                offset += read
            }
            return offset == prefix.size && prefix.contentEquals(MAGIC)
        }
    }

    suspend fun encrypt(source: File, destination: File, password: String) = withContext(Dispatchers.IO) {
        require(source.absolutePath != destination.absolutePath) { "Source and destination must differ" }
        require(password.length in 8..MAX_PASSWORD) { "Password must be 8 to $MAX_PASSWORD characters" }
        require(source.length() in 1..MAX_ARCHIVE) { "Archive size is invalid" }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val nonce = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }
        val header = header(salt, nonce, ITERATIONS)
        try {
            FileOutputStream(destination).use { fileOutput ->
                fileOutput.write(header)
                val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, header, ITERATIONS)
                CipherOutputStream(fileOutput, cipher).use { encrypted ->
                    source.inputStream().use { input -> input.copyTo(encrypted, BUFFER) }
                }
            }
        } catch (failure: Throwable) {
            destination.delete()
            throw failure
        }
    }

    suspend fun decrypt(source: File, destination: File, password: String) = withContext(Dispatchers.IO) {
        require(source.absolutePath != destination.absolutePath) { "Source and destination must differ" }
        require(password.isNotEmpty() && password.length <= MAX_PASSWORD) { "Invalid password" }
        try {
            FileInputStream(source).use { fileInput ->
                val input = DataInputStream(fileInput.buffered())
                val header = readHeader(input)
                val cipher = cipher(Cipher.DECRYPT_MODE, password, header.salt, header.nonce, header.bytes, header.iterations)
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(BUFFER)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        val plain = cipher.update(buffer, 0, read) ?: continue
                        total += plain.size
                        require(total <= MAX_ARCHIVE) { "Archive size limit exceeded" }
                        output.write(plain)
                    }
                    val tail = cipher.doFinal() ?: ByteArray(0)
                    total += tail.size
                    require(total <= MAX_ARCHIVE) { "Archive size limit exceeded" }
                    output.write(tail)
                    output.fd.sync()
                }
            }
        } catch (failure: AEADBadTagException) {
            destination.delete()
            throw WrongPasswordException(failure)
        } catch (failure: GeneralSecurityException) {
            destination.delete()
            throw WrongPasswordException(failure)
        } catch (failure: Throwable) {
            destination.delete()
            throw failure
        }
    }

    private data class Header(val bytes: ByteArray, val salt: ByteArray, val nonce: ByteArray, val iterations: Int)

    private fun header(salt: ByteArray, nonce: ByteArray, iterations: Int): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.write(MAGIC)
            output.writeByte(VERSION)
            output.writeInt(iterations)
            output.writeByte(salt.size)
            output.write(salt)
            output.writeByte(nonce.size)
            output.write(nonce)
        }
        return bytes.toByteArray()
    }

    private fun readHeader(input: DataInputStream): Header {
        val magic = ByteArray(MAGIC.size)
        input.readFully(magic)
        require(magic.contentEquals(MAGIC)) { "Not an encrypted Cardfolio backup" }
        require(input.readUnsignedByte() == VERSION) { "Unsupported encrypted backup version" }
        val iterations = input.readInt()
        require(iterations in 10_000..MAX_ITERATIONS) { "Unsupported key derivation cost" }
        val salt = ByteArray(input.readUnsignedByte())
        require(salt.size in SALT_BYTES..32) { "Invalid salt" }
        input.readFully(salt)
        val nonce = ByteArray(input.readUnsignedByte())
        require(nonce.size in NONCE_BYTES..16) { "Invalid nonce" }
        input.readFully(nonce)
        return Header(header(salt, nonce, iterations), salt, nonce, iterations)
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray, aad: ByteArray, iterations: Int): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(aad)
        }
    }
}
