package com.shettydev.cardfolio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shettydev.cardfolio.backup.BackupScreen
import com.shettydev.cardfolio.backup.BackupViewModel

@Composable
fun CardfolioRoot(controller: ProfileController) {
    val selection by controller.selection.collectAsStateWithLifecycle()
    val error by controller.error.collectAsStateWithLifecycle()
    val busy by controller.busy.collectAsStateWithLifecycle()
    var profilesOpen by remember { mutableStateOf(false) }
    var remoteSetup by rememberSaveable { mutableStateOf(false) }
    var backupOpen by rememberSaveable { mutableStateOf(false) }
    var backupRestoreOnly by rememberSaveable { mutableStateOf(false) }
    val backup = rememberCardfolioViewModel("backup") { scope, _ -> BackupViewModel(scope) }
    val backupState by backup.state.collectAsStateWithLifecycle()
    // Preferences and database rows change separately. Avoid opening a transient profile during replacement.
    val replacing = backupState.restoring || backupState.restored
    val current = selection.current
    val overlayOpen = backupOpen || remoteSetup
    val layerEnter = fadeIn(tween(220)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 6 }
    val layerExit = fadeOut(tween(150)) + slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { it / 6 }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (overlayOpen) Modifier.inactiveLayer() else Modifier)) {
            if (!selection.ready || replacing) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (selection.profiles.isEmpty()) {
                FirstWalletScreen(controller, busy, openRemote = { remoteSetup = true }, openBackup = { backupRestoreOnly = true; backupOpen = true })
            } else if (current == null || busy) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else key(current.id) {
                if (current.sourceType == "MANUAL" || current.sourceType == "WEALTHFOLIO") {
                    val wallet = rememberCardfolioViewModel("wallet:${current.id}") { scope, _ ->
                        WalletViewModel(scope, current.id, current.sourceType == "WEALTHFOLIO")
                    }
                    WalletScreen(
                        wallet,
                        openProfiles = { if (wallet.canSwitchProfile()) profilesOpen = true },
                        openBackup = { backupRestoreOnly = false; backupOpen = true },
                    )
                    DialogWhen(profilesOpen) {
                        ProfileDialog(selection, busy, wallet::canSwitchProfile, controller, { profilesOpen = false; remoteSetup = true }) { profilesOpen = false }
                    }
                } else {
                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(current.name, style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(CardfolioResources.string.profile_unsupported_connection, profileSourceLabel(current.sourceType)))
                        Button(onClick = { profilesOpen = true }) { Text(stringResource(CardfolioResources.string.profile_switch)) }
                        TextButton(onClick = { backupRestoreOnly = false; backupOpen = true }) {
                            Text(stringResource(CardfolioResources.string.profile_backup_restore))
                        }
                    }
                    DialogWhen(profilesOpen) {
                        ProfileDialog(selection, busy, { true }, controller, { profilesOpen = false; remoteSetup = true }) { profilesOpen = false }
                    }
                }
            }
        }
        AnimatedVisibility(visible = backupOpen, enter = layerEnter, exit = layerExit) {
            BackupScreen(backupState, backup::prepareExport, backup::publish, backup::openImport, restore = backup::restore, unlockImport = backup::unlockImport, restoreOnly = backupRestoreOnly, handleBack = backupOpen) { backup.closeScreen(); backupOpen = false }
        }
        AnimatedVisibility(visible = remoteSetup, enter = layerEnter, exit = layerExit) {
            com.shettydev.cardfolio.wealthfolio.RemoteSetupScreen(back = { remoteSetup = false }, complete = { id -> remoteSetup = false; controller.select(id) }, active = remoteSetup)
        }
    }
    DialogItem(error) { AppAlertDialog(onDismissRequest = controller::clearError, title = { Text(stringResource(CardfolioResources.string.error_operation_failed)) }, text = { Text(it) }, confirmButton = { TextButton(onClick = controller::clearError) { Text(stringResource(CardfolioResources.string.action_ok)) } }) }
}

@Composable
private fun profileSourceLabel(source: String): String = when (source) {
    "WEALTHFOLIO" -> stringResource(CardfolioResources.string.profile_source_wealthfolio)
    else -> stringResource(CardfolioResources.string.profile_source_manual)
}

@Composable
private fun FirstWalletScreen(controller: ProfileController, busy: Boolean, openRemote: () -> Unit, openBackup: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.AccountBalanceWallet,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.height(24.dp))
            Text("Cardfolio", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(CardfolioResources.string.profile_create_first), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(CardfolioResources.string.profile_create_first_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                label = { Text(stringResource(CardfolioResources.string.profile_name_label)) },
                placeholder = { Text(stringResource(CardfolioResources.string.profile_name_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank() && !busy) controller.create(name) }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { controller.create(name) },
                enabled = !busy && name.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(stringResource(CardfolioResources.string.profile_create)) }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = openRemote, enabled = !busy) { Text(stringResource(CardfolioResources.string.profile_connect_wealthfolio)) }
            TextButton(onClick = openBackup, enabled = !busy) { Text(stringResource(CardfolioResources.string.profile_restore_backup)) }
        }
    }
}

private class ProfileNameEditor(val profile: ProfileEntity? = null) {
    var name by mutableStateOf(profile?.name.orEmpty())
}

@Composable
private fun ProfileDialog(selection: ProfileSelection, busy: Boolean, canChange: () -> Boolean, controller: ProfileController, openRemote: () -> Unit, close: () -> Unit) {
    var editor by remember { mutableStateOf<ProfileNameEditor?>(null) }
    var deleting by remember { mutableStateOf<ProfileEntity?>(null) }
    AppAlertDialog(
        onDismissRequest = close,
        title = {
            Text(
                stringResource(CardfolioResources.string.profile_dialog_title),
                color = MaterialTheme.colorScheme.primary,
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column {
                        selection.profiles.forEachIndexed { index, profile ->
                            val current = profile.id == selection.current?.id
                            val contentColor = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                            Row(
                                Modifier.fillMaxWidth().background(
                                    if (current) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    Modifier.weight(1f).heightIn(min = 64.dp)
                                        .clickable(enabled = !busy && !current) {
                                            if (canChange()) {
                                                controller.select(profile.id)
                                                close()
                                            }
                                        }
                                        .padding(start = 16.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        if (profile.sourceType == "WEALTHFOLIO") Icons.Default.Cloud else Icons.Default.AccountBalanceWallet,
                                        contentDescription = null,
                                        tint = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                profile.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = contentColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (current) Icon(
                                                Icons.Default.Check,
                                                contentDescription = stringResource(CardfolioResources.string.state_current_profile),
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Text(
                                            if (current) stringResource(CardfolioResources.string.profile_current_subtitle, profileSourceLabel(profile.sourceType)) else profileSourceLabel(profile.sourceType),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                val renameDescription = stringResource(CardfolioResources.string.profile_rename_description, profile.name)
                                IconButton(
                                    enabled = !busy,
                                    onClick = { editor = ProfileNameEditor(profile) },
                                ) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = renameDescription,
                                        tint = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                if (selection.profiles.size > 1) {
                                    val deleteDescription = stringResource(CardfolioResources.string.profile_delete_description, profile.name)
                                    IconButton(
                                        enabled = !busy,
                                        onClick = { deleting = profile },
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = deleteDescription,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                            if (index < selection.profiles.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
                if (selection.profiles.size <= 1) {
                    HelpCard(stringResource(CardfolioResources.string.profile_keep_one))
                }
                FilledTonalButton(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    enabled = !busy,
                    onClick = { editor = ProfileNameEditor() },
                ) {
                    Text(stringResource(CardfolioResources.string.profile_create_manual))
                }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    enabled = !busy,
                    onClick = openRemote,
                ) {
                    Text(stringResource(CardfolioResources.string.profile_add_wealthfolio))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = close) { Text(stringResource(CardfolioResources.string.action_close)) }
        },
    )
    DialogItem(editor) { draft ->
        val profile = draft.profile
        AppAlertDialog(
            onDismissRequest = { editor = null },
            title = {
                Text(stringResource(if (profile == null) CardfolioResources.string.profile_create_title else CardfolioResources.string.profile_rename_title))
            },
            text = {
                OutlinedTextField(
                    draft.name,
                    { draft.name = it.take(60) },
                    label = { Text(stringResource(CardfolioResources.string.label_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(enabled = !busy && draft.name.isNotBlank(), onClick = {
                    if (canChange()) {
                        if (profile == null) controller.create(draft.name) else controller.rename(profile.id, draft.name)
                        editor = null
                        close()
                    }
                }) { Text(stringResource(CardfolioResources.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { editor = null }) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
        )
    }
    DialogItem(deleting) { profile -> AppAlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(CardfolioResources.string.profile_delete_title)) }, text = { Text(stringResource(if (profile.sourceType == "WEALTHFOLIO") CardfolioResources.string.profile_delete_wealthfolio_body else CardfolioResources.string.profile_delete_manual_body, profile.name)) }, confirmButton = { TextButton(enabled = !busy, onClick = { if (canChange()) { controller.delete(profile.id); deleting = null; close() } }) { Text(stringResource(CardfolioResources.string.action_delete)) } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(CardfolioResources.string.action_cancel)) } }) }
}
