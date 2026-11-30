package com.shettydev.cardfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

internal object AndroidImageCodec {
    fun decode(path: String, maxSide: Int): DecodedImage? {
        if (maxSide <= 0) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        var bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: return null
        bitmap = orient(bitmap, path)
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest > maxSide) {
            val scale = maxSide.toFloat() / longest
            val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val replacement = Bitmap.createScaledBitmap(bitmap, width, height, true)
            if (replacement !== bitmap) {
                bitmap.recycle()
                bitmap = replacement
            }
        }
        return try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            DecodedImage(bitmap.width, bitmap.height, pixels)
        } finally {
            bitmap.recycle()
        }
    }

    fun encode(image: DecodedImage, path: String, quality: Int): Boolean {
        if (image.width <= 0 || image.height <= 0 || image.argb.size != image.width * image.height) return false
        val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.setPixels(image.argb, 0, image.width, 0, 0, image.width, image.height)
            val target = File(path)
            val parent = target.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs()) return false
            val png = target.extension.equals("png", ignoreCase = true)
            val temporary = File.createTempFile("encoded-", if (png) ".png" else ".webp", parent)
            try {
                FileOutputStream(temporary).use { output ->
                    val format = if (png) {
                        Bitmap.CompressFormat.PNG
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                    }
                    check(bitmap.compress(format, quality.coerceIn(0, 100), output))
                    output.fd.sync()
                }
                if (!temporary.renameTo(target) && !(target.isFile && target.length() > 0)) return false
                true
            } finally {
                temporary.delete()
            }
        } catch (_: Exception) {
            false
        } finally {
            bitmap.recycle()
        }
    }

    fun renderAccountCard(name: String, width: Int, height: Int): DecodedImage? {
        if (width <= 0 || height <= 0) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(36, 48, 83))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            paint.textSize = width * 52f / 960f
            canvas.drawText(name.take(24), width * 56f / 960f, height * 115f / 605f, paint)
            paint.textSize = width * 25f / 960f
            canvas.drawText("ACCOUNT", width * 56f / 960f, height * 530f / 605f, paint)
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            DecodedImage(width, height, pixels)
        } finally {
            bitmap.recycle()
        }
    }

    private fun orient(source: Bitmap, path: String): Bitmap {
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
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
        return try {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true).also {
                if (it !== source) source.recycle()
            }
        } catch (_: Exception) {
            source
        }
    }
}
