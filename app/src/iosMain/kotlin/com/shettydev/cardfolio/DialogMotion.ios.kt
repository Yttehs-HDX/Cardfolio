package com.shettydev.cardfolio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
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

private val blockDialogInput = Modifier.clearAndSetSemantics { }.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
