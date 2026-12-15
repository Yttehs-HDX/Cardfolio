package com.shettydev.cardfolio.backup
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import kotlin.experimental.ExperimentalNativeApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import okio.BufferedSink
import okio.BufferedSource
import platform.CoreCrypto.CCKeyDerivationPBKDF
import platform.CoreCrypto.CC_SHA256_CTX
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.CC_SHA256_Final
import platform.CoreCrypto.CC_SHA256_Init
import platform.CoreCrypto.CC_SHA256_Update
import platform.CoreCrypto.CCCrypt
import platform.CoreCrypto.kCCAlgorithmAES
import platform.CoreCrypto.kCCEncrypt
import platform.CoreCrypto.kCCOptionECBMode
import platform.CoreCrypto.kCCPBKDF2
import platform.CoreCrypto.kCCPRFHmacAlgSHA256
import platform.CoreCrypto.kCCSuccess
import platform.CoreCrypto.kCCKeySizeAES256
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import platform.Security.SecRandomCopyBytes
import platform.posix.size_tVar

actual class PortableCryptoException actual constructor(cause: Throwable?) : Exception(cause)

private class IosPortableHash : PortableHash {
    private val context = nativeHeap.alloc<CC_SHA256_CTX>()
    private var finalized = false

    init {
        check(CC_SHA256_Init(context.ptr) == 1)
    }

    override fun update(bytes: ByteArray, offset: Int, byteCount: Int) {
        check(!finalized)
        require(offset >= 0 && byteCount >= 0 && offset + byteCount <= bytes.size)
        if (byteCount == 0) return
        bytes.usePinned { check(CC_SHA256_Update(context.ptr, it.addressOf(offset).reinterpret<UByteVar>(), byteCount.toUInt()) == 1) }
    }

    override fun digest(): ByteArray {
        check(!finalized)
        val output = ByteArray(CC_SHA256_DIGEST_LENGTH)
        return try {
            output.usePinned { check(CC_SHA256_Final(it.addressOf(0).reinterpret<UByteVar>(), context.ptr) == 1) }
            finalized = true
            output
        } finally {
            nativeHeap.free(context)
        }
    }
}

actual object PortableCrypto {
    actual fun randomBytes(count: Int): ByteArray {
        require(count >= 0)
        val bytes = ByteArray(count)
        if (count == 0) return bytes
        return bytes.usePinned {
            check(SecRandomCopyBytes(kSecRandomDefault, count.toULong(), it.addressOf(0)) == errSecSuccess)
            bytes
        }
    }

    actual fun newSha256(): PortableHash = IosPortableHash()

    actual fun encrypt(
        password: String,
        salt: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        iterations: Int,
        source: BufferedSource,
        destination: BufferedSink,
    ) {
        crypt(password, salt, nonce, aad, iterations, source, destination, true, Long.MAX_VALUE)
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
    ): Long = crypt(password, salt, nonce, aad, iterations, source, destination, false, maxPlaintextBytes)

    private fun crypt(
        password: String,
        salt: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        iterations: Int,
        source: BufferedSource,
        destination: BufferedSink,
        encrypt: Boolean,
        limit: Long,
    ): Long = try {
        require(nonce.isNotEmpty()) { "Invalid AES-GCM nonce" }
        require(iterations > 0) { "Invalid PBKDF2 iteration count" }
        val key = deriveKey(password, salt, iterations)
        val hashKey = aesEcb(key, ByteArray(16))
        val initialCounter = if (nonce.size == 12) {
            nonce.copyOf(16).also { it[15] = 1 }
        } else {
            GHash(hashKey).also { it.updatePadded(nonce) }.finish(0, nonce.size.toLong() * 8)
        }
        val ghash = GHash(hashKey).also { it.updatePadded(aad) }
        val counter = initialCounter.copyOf()
        incrementCounter(counter)
        val tagSize = if (encrypt) 0L else 16L
        val chunkSize = 32 * 1024L
        var total = 0L
        // Keep the tag buffered and consume whole counter blocks until the final chunk.
        while (true) {
            val full = source.request(chunkSize + tagSize)
            val count = if (full) chunkSize else source.buffer.size - tagSize
            check(count >= 0) { "Missing authentication tag" }
            if (count == 0L) break
            require(total + count <= limit) { "Plaintext exceeds the allowed size" }
            val bytes = source.readByteArray(count)
            val counters = ByteArray((bytes.size + 15) / 16 * 16)
            for (offset in counters.indices step 16) {
                counter.copyInto(counters, offset)
                incrementCounter(counter)
            }
            val mask = aesEcb(key, counters)
            if (!encrypt) ghash.updatePadded(bytes)
            for (index in bytes.indices) bytes[index] = (bytes[index].toInt() xor mask[index].toInt()).toByte()
            if (encrypt) ghash.updatePadded(bytes)
            destination.write(bytes)
            total += count
            if (!full) break
        }
        val expected = ghash.finish(aad.size.toLong() * 8, total * 8)
        val mask = aesEcb(key, initialCounter)
        for (index in expected.indices) expected[index] = (expected[index].toInt() xor mask[index].toInt()).toByte()
        if (encrypt) {
            destination.write(expected)
        } else {
            check(constantTimeEquals(expected, source.readByteArray(tagSize))) { "Authentication failed" }
        }
        destination.flush()
        total
    } catch (failure: Exception) {
        throw PortableCryptoException(failure)
    }
}

private fun deriveKey(password: String, salt: ByteArray, iterations: Int): ByteArray {
    val passwordBytes = password.encodeToByteArray()
    val key = ByteArray(kCCKeySizeAES256.toInt())
    val status = run {
        salt.usePinned { saltPin ->
            key.usePinned { keyPin ->
                CCKeyDerivationPBKDF(
                    kCCPBKDF2,
                    password,
                    passwordBytes.size.toULong(),
                    saltPin.addressOf(0).reinterpret<UByteVar>(),
                    salt.size.toULong(),
                    kCCPRFHmacAlgSHA256,
                    iterations.toUInt(),
                    keyPin.addressOf(0).reinterpret<UByteVar>(),
                    key.size.toULong(),
                )
            }
        }
    }
    check(status == 0) { "PBKDF2 failed" }
    return key
}

private fun aesEcb(key: ByteArray, input: ByteArray): ByteArray {
    require(input.size % 16 == 0)
    if (input.isEmpty()) return input
    val output = ByteArray(input.size)
    val moved = memScoped {
        val value = alloc<size_tVar>()
        key.usePinned { keyPin ->
            input.usePinned { inputPin ->
                output.usePinned { outputPin ->
                    val status = CCCrypt(
                        kCCEncrypt,
                        kCCAlgorithmAES,
                        kCCOptionECBMode,
                        keyPin.addressOf(0).reinterpret<UByteVar>(),
                        key.size.toULong(),
                        null,
                        inputPin.addressOf(0).reinterpret<UByteVar>(),
                        input.size.toULong(),
                        outputPin.addressOf(0).reinterpret<UByteVar>(),
                        output.size.toULong(),
                        value.ptr,
                    )
                    check(status == kCCSuccess) { "AES failed" }
                }
            }
        }
        value.value.toInt()
    }
    check(moved == output.size) { "Incomplete AES output" }
    return output
}

private fun incrementCounter(counter: ByteArray) {
    for (index in 15 downTo 12) {
        val next = (counter[index].toInt() and 0xff) + 1
        counter[index] = next.toByte()
        if (next <= 0xff) return
    }
}

private const val GHASH_REDUCTION = -0x1F00000000000000L

private class GHash(hashKey: ByteArray) {
    private val hashHi = readLong(hashKey, 0)
    private val hashLo = readLong(hashKey, 8)
    private var stateHi = 0L
    private var stateLo = 0L

    fun updatePadded(bytes: ByteArray) {
        var offset = 0
        while (offset + 16 <= bytes.size) {
            absorbLongs(readLong(bytes, offset), readLong(bytes, offset + 8))
            offset += 16
        }
        if (offset < bytes.size) {
            val last = bytes.copyInto(ByteArray(16), startIndex = offset)
            absorbLongs(readLong(last, 0), readLong(last, 8))
        }
    }

    fun finish(aadBits: Long, cipherBits: Long): ByteArray {
        absorbLongs(aadBits, cipherBits)
        val result = ByteArray(16)
        writeLong(result, 0, stateHi)
        writeLong(result, 8, stateLo)
        return result
    }

    private fun absorbLongs(blockHi: Long, blockLo: Long) {
        val xHi = stateHi xor blockHi
        val xLo = stateLo xor blockLo
        var zHi = 0L
        var zLo = 0L
        var vHi = hashHi
        var vLo = hashLo
        for (bit in 63 downTo 0) {
            val mask = -((xHi ushr bit) and 1L)
            zHi = zHi xor (vHi and mask)
            zLo = zLo xor (vLo and mask)
            val carry = -(vLo and 1L)
            vLo = (vLo ushr 1) or (vHi shl 63)
            vHi = (vHi ushr 1) xor (GHASH_REDUCTION and carry)
        }
        for (bit in 63 downTo 0) {
            val mask = -((xLo ushr bit) and 1L)
            zHi = zHi xor (vHi and mask)
            zLo = zLo xor (vLo and mask)
            val carry = -(vLo and 1L)
            vLo = (vLo ushr 1) or (vHi shl 63)
            vHi = (vHi ushr 1) xor (GHASH_REDUCTION and carry)
        }
        stateHi = zHi
        stateLo = zLo
    }
}

private fun readLong(source: ByteArray, offset: Int): Long {
    var value = 0L
    for (index in 0 until 8) value = (value shl 8) or (source[offset + index].toLong() and 0xff)
    return value
}

private fun writeLong(target: ByteArray, offset: Int, value: Long) {
    for (index in 0 until 8) target[offset + index] = (value ushr ((7 - index) * 8)).toByte()
}

private fun constantTimeEquals(first: ByteArray, second: ByteArray): Boolean {
    if (first.size != second.size) return false
    var difference = 0
    for (index in first.indices) difference = difference or (first[index].toInt() xor second[index].toInt())
    return difference == 0
}
