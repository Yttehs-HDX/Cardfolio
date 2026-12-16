package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun Modifier.formBackGesture(onDismiss: () -> Unit): Modifier = this

@Composable
internal actual fun <T : Any> DialogItem(
    item: T?,
    usePlatformDefaultWidth: Boolean,
    content: @Composable (T) -> Unit,
) {
    if (item != null) content(item)
}
