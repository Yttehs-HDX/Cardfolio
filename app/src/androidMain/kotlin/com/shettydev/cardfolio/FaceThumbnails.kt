package com.shettydev.cardfolio

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Persistent, display-sized WebP copies of card faces.
 *
 * Coil's memory cache dies with the process, so without this every cold start decoded the
 * full stored image again. A [MAX_SIDE] copy cuts the decoded pixel count on the startup
 * path; the file name includes the source mtime, length and target size, so replacing an
 * image can never serve stale pixels.
 */
internal object FaceThumbnails {
    private const val MAX_SIDE = 1280
    private const val QUALITY = 90
    private const val DIRECTORY = "card-face-thumbs"
    private const val FILE_PREFIX = "thumb-"
    private const val TEMP_PREFIX = "tmp-"
    private const val TEMP_AGE_MILLIS = 60L * 60L * 1000L

    private val generation = Mutex()

    /** Returns the already-generated thumbnail, or null when the source is missing or uncached. */
    fun cached(context: Context, sourcePath: String, maxSide: Int = MAX_SIDE): File? {
        if (sourcePath.isBlank()) return null
        val source = File(sourcePath)
        if (!source.isFile) return null
        val target = target(context, source, maxSide)
        return target.takeIf { it.isFile && it.length() > 0L }
    }

    /** Generates the thumbnail when needed. Cache failures never reach the UI. */
    suspend fun ensure(context: Context, sourcePath: String, maxSide: Int = MAX_SIDE): File? =
        withContext(Dispatchers.IO) {
            try {
                generation.withLock { ensureLocked(context, sourcePath, maxSide) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
        }

    /**
     * Fills the cache for [sourcePaths] off the UI thread. Generation is serialized so a
     * wallet start cannot compete with itself through a burst of parallel decodes.
     */
    suspend fun prewarm(context: Context, sourcePaths: Collection<String>) = withContext(Dispatchers.IO) {
        try {
            generation.withLock {
                val directory = directory(context)
                if (!directory.isDirectory && !directory.mkdirs()) return@withLock
                val cutoff = System.currentTimeMillis() - TEMP_AGE_MILLIS
                directory.listFiles()?.forEach { file ->
                    if (file.name.startsWith(TEMP_PREFIX) && file.lastModified() < cutoff) file.delete()
                }
                sourcePaths.asSequence().filter { it.isNotBlank() }.distinct().forEach { path ->
                    ensureLocked(context, path)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // A cache miss only costs one slow decode; the wallet stays usable.
        }
    }

    /** Removes every cached size for a face whose source file is about to be deleted. */
    fun delete(context: Context, sourcePath: String) {
        if (sourcePath.isBlank()) return
        val prefix = stablePrefix(sourcePath)
        directory(context).listFiles()?.forEach { file ->
            if (file.name.startsWith(prefix)) file.delete()
        }
    }

    private fun ensureLocked(context: Context, sourcePath: String, maxSide: Int = MAX_SIDE): File? {
        if (sourcePath.isBlank()) return null
        val source = File(sourcePath)
        if (!source.isFile) return null
        val target = target(context, source, maxSide)
        if (target.isFile && target.length() > 0L) return target
        return if (FaceImages.writeWebp(source, target, maxSide, QUALITY)) target else null
    }

    private fun target(context: Context, source: File, maxSide: Int): File {
        val version = digest("${source.lastModified()}|${source.length()}|$maxSide")
        return File(directory(context), "${stablePrefix(source.absolutePath)}$version.webp")
    }

    private fun directory(context: Context): File = File(context.filesDir, DIRECTORY)

    private fun stablePrefix(sourcePath: String): String = "$FILE_PREFIX${digest(sourcePath)}-"

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray())
        .take(12)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
