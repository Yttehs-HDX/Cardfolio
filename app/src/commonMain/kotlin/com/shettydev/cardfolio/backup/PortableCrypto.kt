package com.shettydev.cardfolio.backup

import okio.BufferedSink
import okio.BufferedSource

/** Authentication and key-derivation failures are intentionally indistinguishable to callers. */
expect class PortableCryptoException(cause: Throwable?) : Exception

/**
 * Platform crypto boundary for CFE1. PBKDF2 uses UTF-8 password bytes, SHA-256,
 * the supplied iteration count and a 256-bit key. AES-GCM uses a 128-bit tag and authenticates
 * [aad]. Encryption and decryption stream directly between Okio buffers.
 */
expect object PortableCrypto {
    fun randomBytes(count: Int): ByteArray
    fun newSha256(): PortableHash

    fun encrypt(
        password: String,
        salt: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        iterations: Int,
        source: BufferedSource,
        destination: BufferedSink,
    )

    fun decrypt(
        password: String,
        salt: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        iterations: Int,
        source: BufferedSource,
        destination: BufferedSink,
        maxPlaintextBytes: Long,
    ): Long
}
