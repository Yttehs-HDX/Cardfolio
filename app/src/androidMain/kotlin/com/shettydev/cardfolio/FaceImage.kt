package com.shettydev.cardfolio

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.io.File
import kotlin.math.max

private const val MAX_DECODE_SIDE = 2560

private fun imageCacheKey(file: File): String =
    "${file.absolutePath}:${file.lastModified()}:${file.length()}"

data class CropTransform(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f)

internal data class CropGeometry(val width: Float = 1f, val height: Float = 1f)

internal fun cropGeometry(imageRatio: Float, viewportRatio: Float, fit: String): CropGeometry {
    if (fit != "Crop" || imageRatio <= 0f || viewportRatio <= 0f ||
        !imageRatio.isFinite() || !viewportRatio.isFinite()) return CropGeometry()
    return CropGeometry(max(1f, imageRatio / viewportRatio), max(1f, viewportRatio / imageRatio))
}

internal fun transformCrop(
    current: CropTransform,
    zoomChange: Float,
    dx: Float,
    dy: Float,
    anchorX: Float = 0f,
    anchorY: Float = 0f,
    geometry: CropGeometry = CropGeometry()
): CropTransform {
    val zoom = (current.zoom * zoomChange).coerceIn(1f, 4f)
    val limitX = max(0f, (geometry.width * zoom - 1f) / 2f)
    val limitY = max(0f, (geometry.height * zoom - 1f) / 2f)
    val factor = zoom / current.zoom.coerceAtLeast(1f)
    fun bounded(value: Float, limit: Float) = if (limit == 0f) 0f else value.coerceIn(-limit, limit)
    return CropTransform(zoom,
        bounded(current.x * factor + (1f - factor) * anchorX + dx, limitX),
        bounded(current.y * factor + (1f - factor) * anchorY + dy, limitY))
}

internal data class CropAxisPlacement(val layerOffset: Float, val alignmentBias: Float)

internal fun cropAxisPlacement(offset: Float, zoom: Float, baseSize: Float): CropAxisPlacement {
    val layerLimit = max(0f, (zoom - 1f) / 2f)
    val layerOffset = offset.coerceIn(-layerLimit, layerLimit)
    val overflow = max(0f, (baseSize - 1f) * zoom)
    val bias = if (overflow == 0f) 0f else (-(offset - layerOffset) * 2f / overflow).coerceIn(-1f, 1f)
    return CropAxisPlacement(layerOffset, bias)
}

@Composable
fun FaceImage(
    model: Any,
    description: String?,
    fit: String,
    transform: CropTransform,
    highResolution: Boolean = false,
    onTransform: ((CropTransform) -> Unit)? = null
) {
    var viewportWidth by remember { mutableIntStateOf(0) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var imageRatio by remember(model) { mutableFloatStateOf(0f) }
    val viewportRatio = if (viewportHeight > 0) viewportWidth.toFloat() / viewportHeight else 0f
    val geometry = cropGeometry(imageRatio, viewportRatio, fit)
    val currentGeometry by rememberUpdatedState(geometry)
    val currentTransform by rememberUpdatedState(transform)
    val currentCallback by rememberUpdatedState(onTransform)
    val gesture = if (onTransform == null) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var working = currentTransform
            var pastSlop = false
            var totalZoom = 1f
            var totalPan = androidx.compose.ui.geometry.Offset.Zero
            do {
                val event = awaitPointerEvent()
                if (event.changes.any { it.isConsumed } || event.changes.none { it.pressed }) break
                val zoom = event.calculateZoom()
                val pan = event.calculatePan()
                if (!pastSlop) {
                    totalZoom *= zoom; totalPan += pan
                    val size = event.calculateCentroidSize(useCurrent = false)
                    pastSlop = abs(1f - totalZoom) * size > viewConfiguration.touchSlop || totalPan.getDistance() > viewConfiguration.touchSlop
                }
                if (pastSlop) {
                    val centroid = event.calculateCentroid(useCurrent = false)
                    val width = size.width.coerceAtLeast(1)
                    val height = size.height.coerceAtLeast(1)
                    working = transformCrop(working, zoom, pan.x / width, pan.y / height,
                        centroid.x / width - .5f, centroid.y / height - .5f, currentGeometry)
                    currentCallback?.invoke(working)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }
    val horizontal = cropAxisPlacement(transform.x, transform.zoom, geometry.width)
    val vertical = cropAxisPlacement(transform.y, transform.zoom, geometry.height)
    val alignment: Alignment = BiasAlignment(horizontal.alignmentBias, vertical.alignmentBias)
    val context = LocalContext.current
    val source = model as? File
    // The original files can be many megapixels. Coil's memory cache dies with the process,
    // so the wallet uses the persistent display-sized copy. Detail/editor views keep the
    // original for zooming, but draw the cached copy underneath until the original is ready.
    val thumbnail = remember(model, context) {
        source?.let { FaceThumbnails.cached(context.applicationContext, it.absolutePath) }
    }
    val displayModel = remember(model, highResolution, thumbnail) {
        if (!highResolution && thumbnail != null) thumbnail else model
    }
    val thumbnailKey = remember(thumbnail) { thumbnail?.let(::imageCacheKey) }
    val cacheKey = remember(displayModel) { (displayModel as? File)?.let(::imageCacheKey) }
    // Decode extra pixels only when zoom makes them visible; bucket the scale so a pinch
    // does not start a new request on every frame. The cap bounds bitmap memory.
    val decodeScale = if (!highResolution) 1 else when {
        transform.zoom > 2.5f -> 3
        transform.zoom > 1.25f -> 2
        else -> 1
    }
    val thumbnailRequest = remember(thumbnail, thumbnailKey) {
        thumbnail?.let {
            ImageRequest.Builder(context).data(it)
                .apply {
                    if (thumbnailKey != null) {
                        memoryCacheKey(thumbnailKey)
                        placeholderMemoryCacheKey(thumbnailKey)
                    }
                }
                .build()
        }
    }
    // A thumbnail is small and usually already in Coil's memory after the wallet drew it.
    // Start it before the first layout so a shared-element detail entry never shows an empty
    // card for a frame. The original waits for the measured viewport to avoid decoding it
    // twice; it is drawn over the thumbnail when ready.
    val request = remember(displayModel, viewportWidth, viewportHeight, decodeScale, cacheKey, thumbnailRequest, thumbnailKey) {
        when {
            !highResolution && thumbnailRequest != null -> thumbnailRequest
            viewportWidth <= 0 || viewportHeight <= 0 -> null
            else -> ImageRequest.Builder(context).data(displayModel)
                .size(
                    (viewportWidth * decodeScale).coerceAtMost(MAX_DECODE_SIDE),
                    (viewportHeight * decodeScale).coerceAtMost(MAX_DECODE_SIDE)
                )
                .apply {
                    if (cacheKey != null) memoryCacheKey(cacheKey)
                    val placeholder = if (highResolution) thumbnailKey else cacheKey
                    if (placeholder != null) placeholderMemoryCacheKey(placeholder)
                }
                .build()
        }
    }
    var highResolutionLoaded by remember(request) { mutableStateOf(false) }
    val imageScale = if (fit == "Fit") ContentScale.Fit else ContentScale.Crop
    val imageModifier = Modifier.fillMaxSize().graphicsLayer {
        scaleX = transform.zoom; scaleY = transform.zoom
        translationX = horizontal.layerOffset * size.width
        translationY = vertical.layerOffset * size.height
    }
    Box(Modifier.fillMaxSize().onSizeChanged { viewportWidth = it.width; viewportHeight = it.height }.clipToBounds().then(gesture)) {
        // The detail transition composes before the original is decoded. Keep the cached
        // wallet bitmap underneath so the card never blanks out or resizes mid-transition.
        if (highResolution && !highResolutionLoaded && thumbnailRequest != null) {
            AsyncImage(model = thumbnailRequest, contentDescription = null,
                contentScale = imageScale,
                alignment = alignment,
                onSuccess = { state ->
                    val drawable = state.result.drawable
                    if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                        imageRatio = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                    }
                },
                modifier = imageModifier)
        }
        if (request != null) {
            AsyncImage(model = request, contentDescription = description,
                contentScale = imageScale,
                alignment = alignment,
                onSuccess = { state ->
                    if (highResolution) highResolutionLoaded = true
                    val drawable = state.result.drawable
                    if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                        imageRatio = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                    }
                },
                modifier = imageModifier)
        }
    }
}
