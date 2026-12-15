package com.shettydev.cardfolio.backup

import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import okio.BufferedSink
import okio.BufferedSource

actual class PortableCryptoException actual constructor(cause: Throwable?) : Exception(cause)

actual object PortableCrypto {
    actual fun randomBytes(count: Int): ByteArray = ByteArray(count).also { SecureRandom().nextBytes(it) }

    actual fun newSha256(): PortableHash = JcaSha256()

    actual fun encrypt(
        password: String,
        salt: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        iterations: Int,
        source: BufferedSource,
        destination: BufferedSink,
    ) {
        try {
            val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, aad, iterations)
            val output = object : OutputStream() {
                override fun write(value: Int) { destination.writeByte(value) }
                override fun write(bytes: ByteArray, offset: Int, length: Int) { destination.write(bytes, offset, length) }
                override fun flush() = destination.flush()
                override fun close() = Unit
            }
            CipherOutputStream(output, cipher).use { encrypted ->
                source.inputStream().use { input -> input.copyTo(encrypted, 32 * 1024) }
            }
            destination.flush()
        } catch (failure: GeneralSecurityException) {
            throw PortableCryptoException(failure)
        }
    }

    actual fun decrypt(
        password: String,
        salt: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        iterations: Int,
        source: BufferedSource,
        destination: BufferedSink,
        maxPlaintextBytes: Long,
    ): Long {
        try {
            if (!source.request(16L)) throw PortableCryptoException(null)
            val cipher = cipher(Cipher.DECRYPT_MODE, password, salt, nonce, aad, iterations)
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                val plain = cipher.update(buffer, 0, count) ?: continue
                total += plain.size
                require(total <= maxPlaintextBytes) { "Archive size limit exceeded" }
                destination.write(plain)
            }
            val tail = cipher.doFinal()
            total += tail.size
            require(total <= maxPlaintextBytes) { "Archive size limit exceeded" }
            destination.write(tail)
            destination.flush()
            return total
        } catch (failure: GeneralSecurityException) {
            throw PortableCryptoException(failure)
        }
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray, aad: ByteArray, iterations: Int): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(aad)
        }
    }

    private class JcaSha256 : PortableHash {
        private val digest = MessageDigest.getInstance("SHA-256")
        override fun update(bytes: ByteArray, offset: Int, byteCount: Int) = digest.update(bytes, offset, byteCount)
        override fun digest(): ByteArray = digest.digest()
    }
}
