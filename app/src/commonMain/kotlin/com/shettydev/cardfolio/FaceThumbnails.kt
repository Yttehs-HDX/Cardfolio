package com.shettydev.cardfolio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/**
 * Persistent, display-sized copies of card faces.
 *
 * Coil's memory cache dies with the process, so without this every cold start decodes the
 * full stored image again. A [MAX_SIDE] copy cuts the decoded pixel count on the startup
 * path. The file name includes the source mtime, length and target size, so replacing an
 * image cannot serve stale pixels.
 */
internal object FaceThumbnails {
    private const val MAX_SIDE = 1280
    private const val QUALITY = 90
    private const val DIRECTORY = "card-face-thumbs"
    private const val FILE_PREFIX = "thumb-"
    private const val TEMP_PREFIX = "tmp-"
    private const val TEMP_AGE_MILLIS = 60L * 60L * 1000L
    private const val HEX = "0123456789abcdef"

    private val generation = Mutex()

    /** Returns the already-generated thumbnail, or null when the source is missing or uncached. */
    fun cached(platform: PlatformServices, sourcePath: String, maxSide: Int = MAX_SIDE): Path? {
        if (sourcePath.isBlank()) return null
        val source = sourcePath.toPath()
        if (!isNonEmptyFile(source)) return null
        return target(platform, source, maxSide).takeIf(::isNonEmptyFile)
    }

    /** Generates the thumbnail when needed. Cache failures never reach the UI. */
    suspend fun ensure(platform: PlatformServices, sourcePath: String, maxSide: Int = MAX_SIDE): Path? =
        withContext(Dispatchers.Default) {
            try {
                generation.withLock { ensureLocked(platform, sourcePath, maxSide) }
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
    suspend fun prewarm(platform: PlatformServices, sourcePaths: Collection<String>) = withContext(Dispatchers.Default) {
        try {
            generation.withLock {
                val directory = directory(platform)
                if (FileSystem.SYSTEM.metadataOrNull(directory)?.isDirectory != true) {
                    FileSystem.SYSTEM.createDirectories(directory)
                }
                val cutoff = Clock.System.now().toEpochMilliseconds() - TEMP_AGE_MILLIS
                val files = FileSystem.SYSTEM.listOrNull(directory) ?: return@withLock
                files.forEach { file ->
                    val modified = FileSystem.SYSTEM.metadataOrNull(file)?.lastModifiedAtMillis ?: 0L
                    if (file.name.startsWith(TEMP_PREFIX) && modified < cutoff) {
                        runCatching { FileSystem.SYSTEM.delete(file) }
                    }
                }
                sourcePaths.asSequence().filter { it.isNotBlank() }.distinct().forEach { path ->
                    ensureLocked(platform, path)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // A cache miss only costs one slow decode; the wallet stays usable.
        }
    }

    /** Removes every cached size for a face whose source file is about to be deleted. */
    fun delete(platform: PlatformServices, sourcePath: String) {
        if (sourcePath.isBlank()) return
        val prefix = stablePrefix(platform, sourcePath)
        FileSystem.SYSTEM.listOrNull(directory(platform))?.forEach { file ->
            if (file.name.startsWith(prefix)) runCatching { FileSystem.SYSTEM.delete(file) }
        }
    }

    private fun ensureLocked(platform: PlatformServices, sourcePath: String, maxSide: Int = MAX_SIDE): Path? {
        if (sourcePath.isBlank()) return null
        val source = sourcePath.toPath()
        if (!isNonEmptyFile(source)) return null
        val target = target(platform, source, maxSide)
        if (isNonEmptyFile(target)) return target
        return if (FaceImages.writeWebp(platform, source, target, maxSide, QUALITY)) target else null
    }

    private fun target(platform: PlatformServices, source: Path, maxSide: Int): Path {
        val metadata = FileSystem.SYSTEM.metadataOrNull(source)
        val version = digest(platform, "${metadata?.lastModifiedAtMillis ?: 0L}|${metadata?.size ?: 0L}|$maxSide")
        return directory(platform) / "${stablePrefix(platform, source.toString())}$version.webp"
    }

    private fun directory(platform: PlatformServices): Path = platform.filesDir.toPath() / DIRECTORY

    private fun isNonEmptyFile(path: Path): Boolean {
        val metadata = FileSystem.SYSTEM.metadataOrNull(path) ?: return false
        return metadata.isRegularFile && (metadata.size ?: 0L) > 0L
    }

    private fun stablePrefix(platform: PlatformServices, sourcePath: String): String =
        "$FILE_PREFIX${digest(platform, sourcePath)}-"

    private fun digest(platform: PlatformServices, value: String): String {
        val bytes = platform.sha256(value.encodeToByteArray()).take(12)
        return buildString(bytes.size * 2) {
            bytes.forEach { byte ->
                val value = byte.toInt() and 0xff
                append(HEX[(value ushr 4) and 0x0f])
                append(HEX[value and 0x0f])
            }
        }
    }
}
