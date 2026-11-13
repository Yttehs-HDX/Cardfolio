package com.shettydev.cardfolio

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Hides a layer that another full-screen layer covers. */
internal fun Modifier.inactiveLayer(): Modifier = clearAndSetSemantics {}.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

/**
 * A full-screen navigation layer that follows the predictive back gesture.
 * [active] is false while another layer covers this one. [onBack] returns true
 * when the layer leaves the screen and false when it stays, so the layer can
 * snap back after a confirmation dialog.
 */
@Composable
internal fun PredictiveBackLayer(
    onBack: () -> Boolean,
    active: Boolean = true,
    predictive: Boolean = active,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    // A covered layer stays composed while a layer above it is on top; it must not
    // register a fallback that could swallow the gesture during that layer's exit.
    if (active && !predictive) BackHandler { }
    PredictiveBackHandler(enabled = active && predictive) { events ->
        try {
            events.collect { progress.snapTo(it.progress) }
            if (!onBack()) progress.animateTo(0f, tween(180))
        } catch (cancellation: CancellationException) {
            scope.launch { progress.animateTo(0f, tween(180)) }
            throw cancellation
        }
    }
    Box(
        (if (active) modifier else modifier.inactiveLayer()).fillMaxSize().graphicsLayer {
            val value = progress.value
            translationX = size.width * 0.16f * value * direction
            scaleX = 1f - 0.04f * value
            scaleY = 1f - 0.04f * value
            alpha = 1f - 0.4f * value
        }
    ) { content() }
}
