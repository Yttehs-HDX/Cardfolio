package com.shettydev.cardfolio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties

internal class DialogFrame(val modifier: Modifier, val properties: DialogProperties)

internal val LocalDialogFrame = compositionLocalOf<DialogFrame?> { null }

@Composable
internal expect fun Modifier.formBackGesture(onDismiss: () -> Unit): Modifier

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
internal fun AccountFormDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    val frame = LocalDialogFrame.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = frame?.properties ?: DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = (frame?.modifier ?: Modifier).fillMaxSize().formBackGesture(onDismissRequest)) {
            Column(
                Modifier.safeDrawingPadding().imePadding().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
                    ProvideTextStyle(MaterialTheme.typography.headlineSmall, title)
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) { text() }
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        dismissButton()
                        confirmButton()
                    }
                }
            }
        }
    }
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
