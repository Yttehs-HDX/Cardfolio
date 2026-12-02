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
            GHash(hashKey).also { it.update(nonce) }.finish(0, nonce.size.toLong() * 8)
        }
        val ghash = GHash(hashKey).also { it.update(aad) }
        ghash.pad()
        val counter = initialCounter.copyOf()
        val input = ByteArray(32 * 1024)
        val held = ByteArray(16)
        var heldSize = 0
        var total = 0L

        fun process(bytes: ByteArray, offset: Int, count: Int) {
            if (count == 0) return
            require(total + count <= limit) { "Plaintext exceeds the allowed size" }
            val output = cryptBytes(key, counter, bytes, offset, count)
            ghash.update(output)
            destination.write(output, 0, count)
            total += count
        }

        while (true) {
            val count = source.read(input)
            if (count < 0) break
            if (count == 0) continue
            if (encrypt) {
                process(input, 0, count)
            } else if (count >= 16) {
                process(held, 0, heldSize)
                heldSize = 0
                process(input, 0, count - 16)
                input.copyInto(held, 0, count - 16, count)
                heldSize = 16
            } else {
                val overflow = maxOf(0, heldSize + count - 16)
                process(held, 0, overflow)
                held.copyInto(held, 0, overflow, heldSize)
                heldSize -= overflow
                input.copyInto(held, heldSize, 0, count)
                heldSize += count
            }
        }
        val expected = ghash.finish(aad.size.toLong() * 8, total * 8)
        val mask = aesEcb(key, initialCounter)
        for (index in expected.indices) expected[index] = (expected[index].toInt() xor mask[index].toInt()).toByte()
        if (encrypt) {
            destination.write(expected)
        } else {
            check(heldSize == 16 && constantTimeEquals(expected, held)) { "Authentication failed" }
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

private fun cryptBytes(key: ByteArray, counter: ByteArray, input: ByteArray, offset: Int, count: Int): ByteArray {
    val blockCount = (count + 15) / 16
    val counters = ByteArray(blockCount * 16)
    for (block in 0 until blockCount) {
        counters.copyInto(counters, block * 16, 0, 16)
        incrementCounter(counter)
    }
    val mask = aesEcb(key, counters)
    return ByteArray(count) { index -> (input[offset + index].toInt() xor mask[index].toInt()).toByte() }
}

private fun incrementCounter(counter: ByteArray) {
    for (index in 15 downTo 12) {
        val next = (counter[index].toInt() and 0xff) + 1
        counter[index] = next.toByte()
        if (next <= 0xff) return
    }
}

private class GHash(private val hashKey: ByteArray) {
    private val state = ByteArray(16)
    private val pending = ByteArray(16)
    private var pendingSize = 0

    fun update(bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            val count = minOf(16 - pendingSize, bytes.size - offset)
            bytes.copyInto(pending, pendingSize, offset, offset + count)
            pendingSize += count
            offset += count
            if (pendingSize == 16) {
                multiply(pending)
                pendingSize = 0
            }
        }
    }

    fun finish(aadBits: Long, cipherBits: Long): ByteArray {
        val lengths = ByteArray(16)
        writeLong(lengths, 0, aadBits)
        writeLong(lengths, 8, cipherBits)
        pad()
        multiply(lengths)
        return state.copyOf()
    }

    fun pad() {
        if (pendingSize != 0) {
            pending.fill(0, pendingSize)
            multiply(pending)
            pendingSize = 0
        }
    }

    private fun multiply(block: ByteArray) {
        val product = ByteArray(16)
        val value = hashKey.copyOf()
        for (bit in 0 until 128) {
            if (state[bit / 8].toInt() and (0x80 ushr (bit % 8)) != 0) {
                for (index in product.indices) product[index] = (product[index].toInt() xor value[index].toInt()).toByte()
            }
            val carry = value[15].toInt() and 1
            for (index in 15 downTo 1) {
                value[index] = ((value[index].toInt() ushr 1) or ((value[index - 1].toInt() and 1) shl 7)).toByte()
            }
            value[0] = ((value[0].toInt() ushr 1) or (carry shl 7)).toByte()
            if (carry != 0) value[0] = (value[0].toInt() xor 0xe1).toByte()
        }
        product.copyInto(state)
    }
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
