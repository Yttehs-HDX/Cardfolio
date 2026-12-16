package com.shettydev.cardfolio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.window.DialogProperties
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun <T : Any> DialogItem(
    item: T?,
    usePlatformDefaultWidth: Boolean,
    content: @Composable (T) -> Unit,
) {
    var lastItem by remember { mutableStateOf<T?>(null) }
    val displayed = item ?: lastItem ?: return
    val visible = item != null
    val reduced = UIAccessibilityIsReduceMotionEnabled()
    if (visible) SideEffect { lastItem = item }
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(visible, reduced) {
        when {
            reduced -> progress.snapTo(if (visible) 1f else 0f)
            visible -> progress.animateTo(1f, tween(220, easing = LinearOutSlowInEasing))
            else -> progress.animateTo(0f, tween(160, easing = FastOutLinearInEasing))
        }
        if (!visible) lastItem = null
    }

    val fraction = progress.value
    val modifier = Modifier.graphicsLayer {
        alpha = fraction
        scaleX = 0.92f + 0.08f * fraction
        scaleY = scaleX
    }.then(if (visible) Modifier else blockDialogInput)
    val properties = DialogProperties(
        usePlatformDefaultWidth = usePlatformDefaultWidth,
        dismissOnClickOutside = visible,
        dismissOnBackPress = visible,
        scrimColor = Color.Black.copy(alpha = 0.6f * fraction),
    )
    CompositionLocalProvider(LocalDialogFrame provides DialogFrame(modifier, properties)) {
        content(displayed)
    }
}

// Compose dialogs have a separate input layer from the presenting UIKit controller.
@Composable
internal actual fun Modifier.formBackGesture(onDismiss: () -> Unit): Modifier {
    val dismiss by rememberUpdatedState(onDismiss)
    return pointerInput(Unit) {
        val edge = 32.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val direction = when {
                down.position.x <= edge -> 1f
                down.position.x >= size.width - edge -> -1f
                else -> return@awaitEachGesture
            }
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var dragging = false
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                val delta = change.position - down.position
                val distance = delta.x * direction
                tracker.addPosition(change.uptimeMillis, change.position)
                if (!dragging) {
                    if (delta.getDistance() < viewConfiguration.touchSlop) {
                        if (!change.pressed) break
                        continue
                    }
                    if (distance <= abs(delta.y)) break
                    dragging = true
                }
                change.consume()
                if (!change.pressed) {
                    if (distance > size.width * 0.3f || (distance > 0 && tracker.calculateVelocity().x * direction > 300.dp.toPx())) dismiss()
                    break
                }
            }
        }
    }
}

private val blockDialogInput = Modifier.clearAndSetSemantics { }.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
