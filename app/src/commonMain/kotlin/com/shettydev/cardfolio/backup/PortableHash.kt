package com.shettydev.cardfolio.backup

/** Incremental SHA-256 supplied by the platform so large archives never buffer in memory. */
interface PortableHash {
    fun update(bytes: ByteArray, offset: Int = 0, byteCount: Int = bytes.size)
    fun digest(): ByteArray
}
