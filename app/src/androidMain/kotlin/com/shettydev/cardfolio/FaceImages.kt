package com.shettydev.cardfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Writes card faces as WebP files.
 *
 * Imported photos are converted once and the original bytes are discarded, so the wallet
 * only ever keeps a compact image and startup never pays for a full PNG/JPEG decode. The
 * same encoder produces the smaller display-sized copies in [FaceThumbnails].
 */
internal object FaceImages {
    /** Matches the largest size Coil can request; detail and editor views keep this file. */
    const val STORED_MAX_SIDE = 2560
    const val STORED_QUALITY = 92
    private const val TEMP_PREFIX = "tmp-"

    /** Returns true only when [target] contains a complete WebP written from [source]. */
    fun writeWebp(source: File, target: File, maxSide: Int, quality: Int): Boolean {
        if (maxSide <= 0) return false
        val directory = target.parentFile ?: return false
        if (!directory.isDirectory && !directory.mkdirs()) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return false
        var sample = 1
        while (width / (sample * 2) >= maxSide || height / (sample * 2) >= maxSide) sample *= 2
        var bitmap = BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return false
        bitmap = orient(bitmap, readOrientation(source))
        bitmap = shrink(bitmap, maxSide)
        var temporary: File? = null
        try {
            temporary = File.createTempFile(TEMP_PREFIX, ".webp", directory)
            FileOutputStream(temporary).use { output ->
                check(bitmap.compress(webpFormat(), quality.coerceIn(0, 100), output))
                output.fd.sync()
            }
            if (!temporary!!.renameTo(target) && !(target.isFile && target.length() > 0L)) return false
            return true
        } catch (_: Exception) {
            return false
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
