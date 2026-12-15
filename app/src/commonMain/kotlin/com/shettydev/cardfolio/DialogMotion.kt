package com.shettydev.cardfolio

import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties

internal class DialogFrame(val modifier: Modifier, val properties: DialogProperties)

internal val LocalDialogFrame = compositionLocalOf<DialogFrame?> { null }

@Composable
internal expect fun <T : Any> DialogItem(
    item: T?,
    usePlatformDefaultWidth: Boolean = true,
    content: @Composable (T) -> Unit,
)

@Composable
internal fun DialogWhen(
    visible: Boolean,
    usePlatformDefaultWidth: Boolean = true,
    content: @Composable () -> Unit,
) {
    DialogItem(if (visible) Unit else null, usePlatformDefaultWidth) { content() }
}

@Composable
internal fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val frame = LocalDialogFrame.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        title = title,
        text = text,
        modifier = frame?.modifier ?: Modifier,
        properties = frame?.properties ?: DialogProperties(),
    )
}
