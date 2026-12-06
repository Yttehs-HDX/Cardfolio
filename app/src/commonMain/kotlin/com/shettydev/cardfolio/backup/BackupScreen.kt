package com.shettydev.cardfolio.backup

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.CardfolioResources
import com.shettydev.cardfolio.Platform
import com.shettydev.cardfolio.PredictiveBackLayer
import com.shettydev.cardfolio.stringResource
import kotlin.time.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

internal data class BackupScreenState(
    val busy: Boolean = false,
    val readyToExport: Boolean = false,
    val exportCreatedAt: Long? = null,
    val suggestedFileName: String? = null,
    val preview: PortableRestorePrototype.Preview? = null,
    val message: String? = null,
    val restored: Boolean = false,
    val needsPassword: Boolean = false,
)

/** Sortable, filename-safe export name with no colons for FAT and SD-card volumes. */
internal fun exportFileName(
    createdAt: Long?,
    now: Long = Clock.System.now().toEpochMilliseconds(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): String {
    val date = Instant.fromEpochMilliseconds(createdAt ?: now).toLocalDateTime(zone)
    fun Int.pad() = toString().padStart(2, '0')
    return "Cardfolio-${date.year.toString().padStart(4, '0')}-${date.monthNumber.pad()}-${date.dayOfMonth.pad()}-${date.hour.pad()}${date.minute.pad()}.cardfolio"
}
private fun formatBackupDateTime(epochMillis: Long): String {
    val locale = AppLocale.currentLocale()
    return Platform.formatDateTime(epochMillis, Platform.bestDatePattern("yyyyMMMEdHm", locale))
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupScreen(
    state: BackupScreenState,
    prepareExport: (String?) -> Unit,
    publishExport: (String) -> Unit,
    openImport: (String) -> Unit,
    restore: () -> Unit = {},
    unlockImport: (String) -> Unit = {},
    restoreOnly: Boolean = false,
    handleBack: Boolean = true,
    close: () -> Unit,
) {
    var confirmExport by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    var encrypt by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var importPassword by remember { mutableStateOf("") }
    val passwordReady = password.length >= 8 && password == confirmation
    val suggestedFileName = remember(state.suggestedFileName, state.exportCreatedAt) {
        state.suggestedFileName ?: exportFileName(state.exportCreatedAt)
    }
    val createDocument = rememberBackupCreateDocument { uri -> if (uri != null) publishExport(uri) }
    val openDocument = rememberBackupOpenDocument { uri -> if (uri != null) openImport(uri) }
    val screen: @Composable () -> Unit = {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text(stringResource(if (restoreOnly) CardfolioResources.string.profile_restore_backup else CardfolioResources.string.settings_backup)) },
                navigationIcon = {
                    IconButton(enabled = !state.busy, onClick = close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.action_back))
                    }
                },
            )
        }) { padding ->
            Column(
                Modifier.fillMaxSize().imePadding().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    ListItem(
                        headlineContent = { Text(stringResource(CardfolioResources.string.backup_replace_warning)) },
                        supportingContent = { if (!restoreOnly) Text(stringResource(CardfolioResources.string.settings_uninstall_warning)) },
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
                        Text(stringResource(CardfolioResources.string.backup_export_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (encrypt) stringResource(CardfolioResources.string.backup_encrypt_hint) else stringResource(CardfolioResources.string.backup_plain_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(checked = encrypt, onCheckedChange = { encrypt = it }, enabled = !state.busy)
                            Text(stringResource(CardfolioResources.string.backup_encrypt_checkbox))
                        }
                        if (encrypt) {
                            OutlinedTextField(
                                password, { password = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                label = { Text(stringResource(CardfolioResources.string.backup_password)) },
                                supportingText = { Text(stringResource(CardfolioResources.string.backup_password_min)) },
                                singleLine = true,
                            )
                            OutlinedTextField(
                                confirmation, { confirmation = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                label = { Text(stringResource(CardfolioResources.string.backup_confirm_password)) },
                                isError = confirmation.isNotEmpty() && confirmation != password,
                                supportingText = if (confirmation.isNotEmpty() && confirmation != password) {
                                    { Text(stringResource(CardfolioResources.string.backup_password_mismatch)) }
                                } else null,
                                singleLine = true,
                            )
                        }
                        Button(
                            enabled = !state.busy && (!encrypt || passwordReady),
                            onClick = { confirmExport = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(CardfolioResources.string.backup_prepare_export))
                        }
                        state.exportCreatedAt?.let {
                            Text(
                                stringResource(
                                    CardfolioResources.string.backup_prepared_at,
                                    formatBackupDateTime(it),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state.readyToExport) {
                            Button(enabled = !state.busy, onClick = { createDocument(suggestedFileName) }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(CardfolioResources.string.backup_choose_location))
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
                        Text(stringResource(CardfolioResources.string.backup_restore_title), style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(enabled = !state.busy, onClick = openDocument, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(CardfolioResources.string.backup_choose_preview))
                        }
                        if (state.needsPassword) {
                            Text(stringResource(CardfolioResources.string.backup_encrypted_prompt), style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(
                                importPassword, { importPassword = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                label = { Text(stringResource(CardfolioResources.string.backup_password)) },
                                singleLine = true,
                            )
                            Button(
                                enabled = !state.busy && importPassword.isNotEmpty(),
                                onClick = {
                                    val entered = importPassword
                                    importPassword = ""
                                    unlockImport(entered)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(CardfolioResources.string.backup_unlock_preview)) }
                        }
                        state.preview?.let { preview ->
                            val counts = preview.counts
                            Text(
                                stringResource(
                                    CardfolioResources.string.backup_time,
                                    formatBackupDateTime(preview.createdAt),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                stringResource(
                                    CardfolioResources.string.backup_counts_cards,
                                    counts["entries"] ?: 0,
                                    counts["profiles"] ?: 0,
                                    counts["financial_accounts"] ?: 0,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(
                                    CardfolioResources.string.backup_counts_records,
                                    counts["transactions"] ?: 0,
                                    counts["balance_snapshots"] ?: 0,
                                    counts["images"] ?: 0,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(CardfolioResources.string.backup_restore_warning),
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
                                Text(stringResource(CardfolioResources.string.backup_restore_this))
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
        title = { Text(stringResource(if (encrypt) CardfolioResources.string.backup_export_encrypted_title else CardfolioResources.string.backup_export_plain_title)) },
        text = {
            Text(
                if (encrypt) stringResource(CardfolioResources.string.backup_export_encrypted_body)
                else stringResource(CardfolioResources.string.backup_export_plain_body),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                confirmExport = false
                val secret = if (encrypt) password else null
                password = ""
                confirmation = ""
                prepareExport(secret)
            }) { Text(stringResource(CardfolioResources.string.backup_confirm_export)) }
        },
        dismissButton = { TextButton(onClick = { confirmExport = false }) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
    )
    if (confirmRestore) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text(stringResource(CardfolioResources.string.backup_replace_title)) },
        text = { Text(stringResource(CardfolioResources.string.backup_replace_body)) },
        confirmButton = {
            TextButton(enabled = !state.busy, onClick = { confirmRestore = false; restore() }) {
                Text(stringResource(CardfolioResources.string.backup_restore_replace))
            }
        },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
    )
    if (state.restored) AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(CardfolioResources.string.backup_restored_title)) },
        text = { Text(state.message ?: stringResource(CardfolioResources.string.backup_default_message)) },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(CardfolioResources.string.action_done)) } },
    )
}
