package com.shettydev.cardfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Picks a vivid accent from card-face pixels for the reverse of the card.
 *
 * Pixels are bucketed by hue; each bucket is weighted by squared saturation so a colourful logo or
 * illustration wins over a large flat background. Unreadable buckets (grey, transparent, almost
 * black or white) are ignored. The chosen hue is kept; saturation and lightness are lifted into a
 * range that stays visible on the dark reverse surface.
 */
internal fun accentFromPixels(pixels: IntArray): Color? {
    if (pixels.isEmpty()) return null
    val weights = DoubleArray(HUE_BUCKETS)
    val saturations = DoubleArray(HUE_BUCKETS)
    val lightnesses = DoubleArray(HUE_BUCKETS)
    val counts = IntArray(HUE_BUCKETS)
    for (pixel in pixels) {
        if (((pixel ushr 24) and 0xFF) < 128) continue
        val r = ((pixel shr 16) and 0xFF) / 255f
        val g = ((pixel shr 8) and 0xFF) / 255f
        val b = (pixel and 0xFF) / 255f
        val high = max(r, max(g, b))
        val low = min(r, min(g, b))
        val delta = high - low
        if (delta < 1e-4f) continue
        val lightness = (high + low) / 2f
        if (lightness < 0.12f || lightness > 0.92f) continue
        val saturation = if (lightness > 0.5f) delta / (2f - high - low) else delta / (high + low)
        if (saturation < 0.20f) continue
        val hue = when (high) {
            r -> ((g - b) / delta + if (g < b) 6f else 0f)
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        } / 6f
        val bucket = ((hue * HUE_BUCKETS).toInt() % HUE_BUCKETS + HUE_BUCKETS) % HUE_BUCKETS
        weights[bucket] += (saturation * saturation).toDouble()
        saturations[bucket] += saturation.toDouble()
        lightnesses[bucket] += lightness.toDouble()
        counts[bucket]++
    }
    val best = weights.indices.maxByOrNull { weights[it] } ?: return null
    if (counts[best] == 0) return null
    val hue = (best + 0.5f) / HUE_BUCKETS
    val saturation = max(0.55f, (saturations[best] / counts[best]).toFloat())
    val lightness = (lightnesses[best] / counts[best]).toFloat().coerceIn(0.55f, 0.72f)
    return Color.hsl(hue * 360f, saturation, lightness)
}

/** Decoded small bitmaps are cheap, but keep the last few faces to avoid re-reading on every flip. */
internal object CardFaceAccentCache {
    private val cache = LruCache<String, Color>(8)

    suspend fun accent(path: String): Color? = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile) return@withContext null
        val key = "${file.path}:${file.lastModified()}"
        cache.get(key)?.let { return@withContext it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        var sample = 1
        while (bounds.outWidth / sample > MAX_SAMPLE_SIDE || bounds.outHeight / sample > MAX_SAMPLE_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(path, options) ?: return@withContext null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        bitmap.recycle()
        accentFromPixels(pixels)?.also { cache.put(key, it) }
    }

    private const val MAX_SAMPLE_SIDE = 96
}

@Composable
internal fun rememberCardFaceAccent(imagePath: String?): Color? {
    if (imagePath.isNullOrBlank()) return null
    val accent by produceState<Color?>(initialValue = null, imagePath) {
        value = CardFaceAccentCache.accent(imagePath)
    }
    return accent
}

private const val HUE_BUCKETS = 12
