package com.shettydev.cardfolio

import com.benasher44.uuid.uuid4
import okio.FileSystem
import okio.Path

private const val TEMP_PREFIX = "tmp-"

/**
 * Writes card faces through the platform codec.
 *
 * Imported photos are converted once and the original bytes are discarded, so the wallet
 * only keeps a compact image. The same encoder produces the display-sized copies in
 * [FaceThumbnails]. Android encodes WebP; iOS uses its native image representation.
 */
internal object FaceImages {
    /** Matches the largest size Coil can request; detail and editor views keep this file. */
    const val STORED_MAX_SIDE = 2560
    const val STORED_QUALITY = 92

    /** Returns true only when [target] contains a complete image written from [source]. */
    fun writeWebp(
        platform: PlatformServices,
        source: Path,
        target: Path,
        maxSide: Int,
        quality: Int,
    ): Boolean {
        if (maxSide <= 0) return false
        return try {
            val image = platform.decodeImage(source.toString(), maxSide) ?: return false
            writeEncodedImage(platform, image, target, quality, ".webp")
        } catch (_: Exception) {
            false
        }
    }
}

/** Encodes to a temporary file and publishes it with one atomic move. */
internal fun writeEncodedImage(
    platform: PlatformServices,
    image: DecodedImage,
    target: Path,
    quality: Int,
    extension: String,
): Boolean {
    val directory = target.parent ?: return false
    return try {
        FileSystem.SYSTEM.createDirectories(directory)
        val temporary = directory / "$TEMP_PREFIX${uuid4()}$extension"
        try {
            if (!platform.encodeImage(image, temporary.toString(), quality.coerceIn(0, 100))) {
                return false
            }
            FileSystem.SYSTEM.atomicMove(temporary, target)
            true
        } finally {
            runCatching { FileSystem.SYSTEM.delete(temporary) }
        }
    } catch (_: Exception) {
        false
    }
}
