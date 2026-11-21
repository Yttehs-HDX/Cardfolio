package com.shettydev.cardfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** One vivid hue cluster from a card face, weighted by how much of the image it covers. */
internal data class FaceColorSeed(val hue: Float, val saturation: Float, val weight: Double)

/**
 * Accents for the reverse of a card. [primary] drives interaction, [secondary] sentiment, and
 * [tertiary] ambient tints; all three appear in the chart line gradient.
 */
internal data class FaceAccentPalette(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val onPrimary: Color,
)

/**
 * Clusters vivid, opaque pixels by hue and keeps up to [limit] distinct colours.
 *
 * Each bucket is weighted by squared saturation so a colourful logo or illustration wins over a
 * large flat background. Grey, transparent, almost black and almost white pixels do not vote.
 * Buckets below 12% of the strongest weight, or within 15 degrees of an already chosen hue, are
 * skipped.
 */
internal fun faceColorSeeds(pixels: IntArray, limit: Int = 3): List<FaceColorSeed> {
    if (pixels.isEmpty()) return emptyList()
    val weights = DoubleArray(HUE_BUCKETS)
    val saturations = DoubleArray(HUE_BUCKETS)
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
        counts[bucket]++
    }
    val top = weights.maxOrNull() ?: 0.0
    if (top <= 0.0) return emptyList()
    val seeds = mutableListOf<FaceColorSeed>()
    weights.indices
        .filter { counts[it] > 0 }
        .sortedByDescending { weights[it] }
        .forEach { bucket ->
            if (weights[bucket] < top * MIN_SHARE) return@forEach
            val hue = (bucket + 0.5f) * (360f / HUE_BUCKETS)
            if (seeds.any { hueDistance(it.hue, hue) < MIN_HUE_DISTANCE }) return@forEach
            seeds += FaceColorSeed(hue, (saturations[bucket] / counts[bucket]).toFloat(), weights[bucket])
            if (seeds.size == limit) return seeds
        }
    return seeds
}

/**
 * Keeps the card's hue but borrows the Material role's tone and chroma discipline: the hue is
 * pulled 30% toward the app's primary, the saturation is blended with the role's, and the
 * lightness is solved so the relative luminance matches the role. This keeps the accent readable
 * on the current surface instead of producing a raw saturated colour.
 */
internal fun harmonizedAccent(seed: FaceColorSeed, role: Color, harmonizeHue: Float): Color {
    val hue = blendHue(seed.hue, harmonizeHue, HARMONIZE)
    val saturation = (seed.saturation * 0.5f + role.hslSaturation() * 0.5f).coerceIn(0.35f, 0.65f)
    val lightness = lightnessFor(hue, saturation, role.luminance())
    return Color.hsl(hue, saturation, lightness)
}

/** Black or white, whichever has the larger WCAG contrast against [background]. */
internal fun contrastContentColor(background: Color): Color =
    if (background.luminance() > 0.179f) Color.Black else Color.White

internal object CardFaceAccentCache {
    private val cache = LruCache<String, List<FaceColorSeed>>(8)

    suspend fun seeds(path: String): List<FaceColorSeed> = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile) return@withContext emptyList()
        val key = "${file.path}:${file.lastModified()}"
        cache.get(key)?.let { return@withContext it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext emptyList()
        var sample = 1
        while (bounds.outWidth / sample > MAX_SAMPLE_SIDE || bounds.outHeight / sample > MAX_SAMPLE_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(path, options) ?: return@withContext emptyList()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        bitmap.recycle()
        faceColorSeeds(pixels).also { cache.put(key, it) }
    }

    private const val MAX_SAMPLE_SIDE = 96
}

/** Null while the image is decoding or when the face has no vivid colour to offer. */
@Composable
internal fun rememberFaceAccentPalette(imagePath: String?): FaceAccentPalette? {
    if (imagePath.isNullOrBlank()) return null
    val seeds by produceState<List<FaceColorSeed>?>(initialValue = null, imagePath) {
        value = CardFaceAccentCache.seeds(imagePath)
    }
    val current = seeds?.takeIf { it.isNotEmpty() } ?: return null
    val scheme = MaterialTheme.colorScheme
    val harmonizeHue = scheme.primary.hslHue()
    return remember(current, scheme.primary, scheme.secondary, scheme.tertiary) {
        val primary = harmonizedAccent(current[0], scheme.primary, harmonizeHue)
        val secondary = current.getOrNull(1)?.let { harmonizedAccent(it, scheme.secondary, harmonizeHue) } ?: scheme.secondary
        val tertiary = current.getOrNull(2)?.let { harmonizedAccent(it, scheme.tertiary, harmonizeHue) } ?: scheme.tertiary
        FaceAccentPalette(primary, secondary, tertiary, contrastContentColor(primary))
    }
}

private fun lightnessFor(hue: Float, saturation: Float, targetLuminance: Float): Float {
    var low = 0f
    var high = 1f
    repeat(24) {
        val mid = (low + high) / 2f
        if (Color.hsl(hue, saturation, mid).luminance() < targetLuminance) low = mid else high = mid
    }
    return (low + high) / 2f
}

private fun hueDistance(a: Float, b: Float): Float {
    val delta = kotlin.math.abs(a - b) % 360f
    return min(delta, 360f - delta)
}

private fun blendHue(from: Float, to: Float, amount: Float): Float {
    val delta = ((to - from + 540f) % 360f) - 180f
    return (from + delta * amount + 360f) % 360f
}

private fun Color.hslHue(): Float {
    val high = max(red, max(green, blue))
    val low = min(red, min(green, blue))
    val delta = high - low
    if (delta < 1e-4f) return 0f
    val hue = when (high) {
        red -> ((green - blue) / delta + if (green < blue) 6f else 0f)
        green -> (blue - red) / delta + 2f
        else -> (red - green) / delta + 4f
    }
    return (hue / 6f) * 360f
}

private fun Color.hslSaturation(): Float {
    val high = max(red, max(green, blue))
    val low = min(red, min(green, blue))
    if (high - low < 1e-4f) return 0f
    val lightness = (high + low) / 2f
    return if (lightness > 0.5f) (high - low) / (2f - high - low) else (high - low) / (high + low)
}

private const val HUE_BUCKETS = 12
private const val MIN_SHARE = 0.12
private const val MIN_HUE_DISTANCE = 15f
private const val HARMONIZE = 0.12f
