package com.shettydev.cardfolio

import androidx.compose.runtime.Composable

@Composable
internal actual fun <T : Any> DialogItem(
    item: T?,
    usePlatformDefaultWidth: Boolean,
    content: @Composable (T) -> Unit,
) {
    if (item != null) content(item)
}
