package com.shettydev.cardfolio.backup

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.shettydev.cardfolio.PredictiveBackLayer
import com.shettydev.cardfolio.R
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

internal data class BackupScreenState(
    val busy: Boolean = false,
    val readyToExport: Boolean = false,
    val exportCreatedAt: Long? = null,
    val suggestedFileName: String? = null,
    val preview: PortableRestorePrototype.Preview? = null,
    val message: String? = null,
    val restored: Boolean = false,
    val needsPassword: Boolean = false
)

private val exportNameFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT)

/**
 * Sortable, filename-safe export name. Uses the prepared snapshot time when there is one and
 * [now] otherwise. Colons are excluded so FAT and SD-card volumes accept the name.
 */
internal fun exportFileName(
    createdAt: Long?,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): String = "Cardfolio-${exportNameFormat.format(Instant.ofEpochMilli(createdAt ?: now).atZone(zone))}.cardfolio"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupScreen(
    state: BackupScreenState,
    prepareExport: (String?) -> Unit,
    publishExport: (Uri) -> Unit,
    openImport: (Uri) -> Unit,
    restore: () -> Unit = {},
    unlockImport: (String) -> Unit = {},
    restoreOnly: Boolean = false,
    handleBack: Boolean = true,
    close: () -> Unit
) {
    var confirmExport by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    var encrypt by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var importPassword by remember { mutableStateOf("") }
    val passwordReady = password.length >= 8 && password == confirmation
    val suggestedFileName = remember(state.suggestedFileName, state.exportCreatedAt) {
        state.suggestedFileName ?: exportFileName(state.exportCreatedAt, System.currentTimeMillis())
    }
    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.cardfolio")) { uri ->
        if (uri != null) publishExport(uri)
    }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openImport(uri)
    }
    val screen: @Composable () -> Unit = {
        Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(if (restoreOnly) R.string.profile_restore_backup else R.string.settings_backup)) }, navigationIcon = {
            IconButton(enabled = !state.busy, onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().imePadding().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.backup_replace_warning)) },
                    supportingContent = { if (!restoreOnly) Text(stringResource(R.string.settings_uninstall_warning)) },
                    leadingContent = { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                )
            }

            if (!restoreOnly) Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.backup_export_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (encrypt) stringResource(R.string.backup_encrypt_hint) else stringResource(R.string.backup_plain_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = encrypt, onCheckedChange = { encrypt = it }, enabled = !state.busy)
                        Text(stringResource(R.string.backup_encrypt_checkbox))
                    }
                    if (encrypt) {
                        OutlinedTextField(
                            password, { password = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                            visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.backup_password)) },
                            supportingText = { Text(stringResource(R.string.backup_password_min)) }, singleLine = true
                        )
                        OutlinedTextField(
                            confirmation, { confirmation = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                            visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.backup_confirm_password)) },
                            isError = confirmation.isNotEmpty() && confirmation != password,
                            supportingText = if (confirmation.isNotEmpty() && confirmation != password) ({ Text(stringResource(R.string.backup_password_mismatch)) }) else null,
                            singleLine = true
                        )
                    }
                    Button(
                        enabled = !state.busy && (!encrypt || passwordReady),
                        onClick = { confirmExport = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.backup_prepare_export))
                    }
                    state.exportCreatedAt?.let {
                        Text(
                            stringResource(R.string.backup_prepared_at, DateFormat.getDateTimeInstance().format(Date(it))),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.readyToExport) {
                        Button(enabled = !state.busy, onClick = { createDocument.launch(suggestedFileName) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.backup_choose_location))
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.backup_restore_title), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(enabled = !state.busy, onClick = { openDocument.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.backup_choose_preview))
                    }
                    if (state.needsPassword) {
                        Text(stringResource(R.string.backup_encrypted_prompt), style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(
                            importPassword, { importPassword = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                            visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.backup_password)) }, singleLine = true
                        )
                        Button(
                            enabled = !state.busy && importPassword.isNotEmpty(),
                            onClick = {
                                val entered = importPassword
                                importPassword = ""
                                unlockImport(entered)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.backup_unlock_preview)) }
                    }
                    state.preview?.let { preview ->
                        val counts = preview.counts
                        Text(stringResource(R.string.backup_time, DateFormat.getDateTimeInstance().format(Date(preview.createdAt))), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(R.string.backup_counts_cards, counts["entries"] ?: 0, counts["profiles"] ?: 0, counts["financial_accounts"] ?: 0),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.backup_counts_records, counts["transactions"] ?: 0, counts["balance_snapshots"] ?: 0, counts["images"] ?: 0),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.backup_restore_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FilledTonalButton(
                            enabled = !state.busy,
                            onClick = { confirmRestore = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(R.string.backup_restore_this))
                        }
                    }
                }
            }

            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.message?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    }
    if (handleBack) {
        PredictiveBackLayer(
            onBack = { if (state.busy) false else { close(); true } },
            predictive = !state.busy,
        ) { screen() }
    } else {
        screen()
    }
    if (confirmExport) AlertDialog(
        onDismissRequest = { confirmExport = false },
        title = { Text(stringResource(if (encrypt) R.string.backup_export_encrypted_title else R.string.backup_export_plain_title)) },
        text = {
            Text(
                if (encrypt) stringResource(R.string.backup_export_encrypted_body)
                else stringResource(R.string.backup_export_plain_body)
            )
        },
        confirmButton = {
            TextButton(onClick = {
                confirmExport = false
                val secret = if (encrypt) password else null
                password = ""
                confirmation = ""
                prepareExport(secret)
            }) { Text(stringResource(R.string.backup_confirm_export)) }
        },
        dismissButton = { TextButton(onClick = { confirmExport = false }) { Text(stringResource(R.string.action_cancel)) } }
    )
    if (confirmRestore) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text(stringResource(R.string.backup_replace_title)) },
        text = { Text(stringResource(R.string.backup_replace_body)) },
        confirmButton = { TextButton(enabled = !state.busy, onClick = { confirmRestore = false; restore() }) { Text(stringResource(R.string.backup_restore_replace)) } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(stringResource(R.string.action_cancel)) } }
    )
    if (state.restored) AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.backup_restored_title)) },
        text = { Text(state.message ?: stringResource(R.string.backup_default_message)) },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_done)) } }
    )
}
