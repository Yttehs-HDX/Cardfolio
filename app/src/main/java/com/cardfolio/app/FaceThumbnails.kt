package com.cardfolio.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Persistent, display-sized WebP copies of card faces.
 *
 * Coil's memory cache dies with the process, so a cold start used to decode every original
 * photo again. Card faces are commonly 1-2 MP and gallery imports can be much larger; a
 * [MAX_SIDE] WebP copy cuts both the decoded pixel count and the codec cost on the startup
 * path. The file name includes the source mtime, length and target size, so replacing an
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
        return generate(source, target, maxSide)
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

    private fun generate(source: File, target: File, maxSide: Int): File? {
        val directory = target.parentFile ?: return null
        if (!directory.isDirectory && !directory.mkdirs()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null
        var sample = 1
        while (width / (sample * 2) >= maxSide || height / (sample * 2) >= maxSide) sample *= 2
        var bitmap = BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        bitmap = orient(bitmap, readOrientation(source))
        bitmap = shrink(bitmap, maxSide)
        var temporary: File? = null
        try {
            temporary = File.createTempFile(TEMP_PREFIX, ".webp", directory)
            FileOutputStream(temporary).use { output ->
                check(bitmap.compress(webpFormat(), QUALITY, output))
                output.fd.sync()
            }
            if (!temporary!!.renameTo(target) && !(target.isFile && target.length() > 0L)) return null
            return target
        } catch (_: Exception) {
            return null
        } finally {
            temporary?.delete()
            bitmap.recycle()
        }
    }

    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP

    private fun readOrientation(source: File): Int = try {
        ExifInterface(source.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun orient(source: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return source
        }
        return replace(source) { Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true) }
    }

    private fun shrink(source: Bitmap, maxSide: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxSide) return source
        val scale = maxSide.toFloat() / longest
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        return replace(source) { Bitmap.createScaledBitmap(source, width, height, true) }
    }

    private inline fun replace(source: Bitmap, create: () -> Bitmap): Bitmap {
        val replacement = try { create() } catch (_: Exception) { return source }
        if (replacement !== source) source.recycle()
        return replacement
    }
}
