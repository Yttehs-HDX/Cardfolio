package com.shettydev.cardfolio

/**
 * okio's Closeable has no `use` in common code (kotlin.io.use is JVM-only), so
 * shared source sets need this helper to release streams on every target.
 */
internal inline fun <T : okio.Closeable, R> T.closeAfter(block: (T) -> R): R =
    try {
        block(this)
    } finally {
        close()
    }
