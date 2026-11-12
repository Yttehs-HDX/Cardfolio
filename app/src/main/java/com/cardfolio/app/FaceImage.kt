package com.cardfolio.app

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
    // The original files can be many megapixels. Coil's memory cache dies with the process,
    // so use the persistent display-sized copy for the wallet; detail/editor views keep the
    // original for zooming. The thumbnail is created after the first frame (see prewarm).
    val displayModel = remember(model, highResolution, context) {
        val source = model as? File
        if (!highResolution && source != null) {
            FaceThumbnails.cached(context.applicationContext, source.absolutePath) ?: model
        } else model
    }
    // Decode extra pixels only when zoom makes them visible; bucket the scale so a pinch
    // does not start a new request on every frame. The cap bounds bitmap memory.
    val decodeScale = if (!highResolution) 1 else when {
        transform.zoom > 2.5f -> 3
        transform.zoom > 1.25f -> 2
        else -> 1
    }
    val cacheKey = remember(displayModel) {
        (displayModel as? File)?.let { "${it.absolutePath}:${it.lastModified()}:${it.length()}" }
    }
    // Wait for the measured viewport before starting the request. Passing the bare model
    // first would decode the full-size original and immediately replace it with the sized
    // request once onSizeChanged fires.
    val request = remember(displayModel, viewportWidth, viewportHeight, decodeScale, cacheKey) {
        if (viewportWidth <= 0 || viewportHeight <= 0) null
        else ImageRequest.Builder(context).data(displayModel)
            .size(
                (viewportWidth * decodeScale).coerceAtMost(MAX_DECODE_SIDE),
                (viewportHeight * decodeScale).coerceAtMost(MAX_DECODE_SIDE)
            )
            .apply { if (cacheKey != null) memoryCacheKey(cacheKey) }
            .build()
    }
    Box(Modifier.fillMaxSize().onSizeChanged { viewportWidth = it.width; viewportHeight = it.height }.clipToBounds().then(gesture)) {
        if (request != null) {
            AsyncImage(model = request, contentDescription = description,
                contentScale = if (fit == "Fit") ContentScale.Fit else ContentScale.Crop,
                alignment = alignment,
                onSuccess = { state ->
                    val drawable = state.result.drawable
                    if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                        imageRatio = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                    }
                },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = transform.zoom; scaleY = transform.zoom
                    translationX = horizontal.layerOffset * size.width
                    translationY = vertical.layerOffset * size.height
                })
        }
    }
}
