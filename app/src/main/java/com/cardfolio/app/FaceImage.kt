package com.cardfolio.app

import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlin.math.max

data class CropTransform(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f)

internal fun transformCrop(current: CropTransform, zoomChange: Float, dx: Float, dy: Float, anchorX: Float = 0f, anchorY: Float = 0f): CropTransform {
    val zoom = (current.zoom * zoomChange).coerceIn(1f, 4f)
    val limit = max(0f, (zoom - 1f) / 2f)
    if (limit == 0f) return CropTransform(zoom)
    val factor = zoom / current.zoom.coerceAtLeast(1f)
    return CropTransform(zoom,
        (current.x * factor + (1f - factor) * anchorX + dx).coerceIn(-limit, limit),
        (current.y * factor + (1f - factor) * anchorY + dy).coerceIn(-limit, limit))
}

@Composable
fun FaceImage(model: Any, description: String, fit: String, transform: CropTransform, onTransform: ((CropTransform) -> Unit)? = null) {
    val currentTransform by rememberUpdatedState(transform)
    val currentCallback by rememberUpdatedState(onTransform)
    val gesture = if (onTransform == null) Modifier else Modifier.pointerInput(Unit) {
        detectTransformGestures { centroid, pan, zoom, _ ->
            currentCallback?.invoke(transformCrop(currentTransform, zoom, pan.x / size.width.coerceAtLeast(1), pan.y / size.height.coerceAtLeast(1), centroid.x / size.width.coerceAtLeast(1) - .5f, centroid.y / size.height.coerceAtLeast(1) - .5f))
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().then(gesture)) {
        AsyncImage(model = model, contentDescription = description, contentScale = if (fit == "Fit") ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = transform.zoom; scaleY = transform.zoom
                translationX = transform.x * size.width; translationY = transform.y * size.height
            })
    }
}
