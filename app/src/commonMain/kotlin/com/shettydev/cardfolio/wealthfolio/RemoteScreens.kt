package com.shettydev.cardfolio.wealthfolio

import com.shettydev.cardfolio.LocalHomeIndicatorInset
import com.shettydev.cardfolio.HelpCard

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.shettydev.cardfolio.PasswordField
import com.shettydev.cardfolio.dismissKeyboardOnTap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.RoundingMode
import kotlinx.datetime.Instant
import com.shettydev.cardfolio.AppAlertDialog
import com.shettydev.cardfolio.AccountFormDialog
import com.shettydev.cardfolio.BindingAccountRow
import com.shettydev.cardfolio.BindingCurrencyCard
import com.shettydev.cardfolio.BindingCurrencyDialog
import com.shettydev.cardfolio.BindingGroup
import com.shettydev.cardfolio.DialogItem
import com.shettydev.cardfolio.DialogWhen
import com.shettydev.cardfolio.AccountTotalSwitch
import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.Platform
import com.shettydev.cardfolio.PredictiveBackLayer
import com.shettydev.cardfolio.CardfolioResources
import com.shettydev.cardfolio.rememberCardfolioViewModel
import com.shettydev.cardfolio.remoteAccountIdentity
import com.shettydev.cardfolio.stringResource
import com.shettydev.cardfolio.text
import com.shettydev.cardfolio.WalletViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionMode(rest: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        repeat(2) { index ->
            val isRest = index == 0
            SegmentedButton(
                selected = rest == isRest,
                enabled = enabled,
                onClick = { if (rest != isRest) onChange(isRest) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (isRest) "REST" else "MCP") }
        }
    }
}

@Composable
private fun CertificateOption(skip: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = skip, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(skip, onCheckedChange = null, enabled = enabled)
        Text(stringResource(CardfolioResources.string.remote_skip_tls), style = MaterialTheme.typography.bodyMedium)
    }
    if (skip) HelpCard(stringResource(CardfolioResources.string.remote_skip_tls_warning), warning = true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RemoteSetupScreen(back: () -> Unit, complete: (String) -> Unit, active: Boolean = true, vm: RemoteViewModel = rememberCardfolioViewModel("remote-setup") { scope, _ -> RemoteViewModel(scope) }) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var remoteProfileId by rememberSaveable { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var restMode by rememberSaveable { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var proof by remember { mutableStateOf("") }
    var selectedProfileId by rememberSaveable { mutableStateOf("") }
    var skipTls by rememberSaveable { mutableStateOf(false) }
    val busy by vm.busy.collectAsStateWithLifecycle(); val error by vm.error.collectAsStateWithLifecycle()
    val restProfiles by vm.restProfiles.collectAsStateWithLifecycle()
    val restProfilesLoaded by vm.restProfilesLoaded.collectAsStateWithLifecycle()
    val selectedRestProfile = restProfiles.firstOrNull { it.id == selectedProfileId }
    val createdProfile by vm.createdProfile.collectAsStateWithLifecycle()
    LaunchedEffect(createdProfile) { createdProfile?.let { id -> token = ""; password = ""; proof = ""; vm.clearRestProfiles(); complete(id); vm.consumeCreatedProfile() } }
    val screen: @Composable () -> Unit = {
        Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(CardfolioResources.string.remote_add_wealthfolio_title)) },
            navigationIcon = { IconButton(onClick = back, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.action_back)) } },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().dismissKeyboardOnTap().verticalScroll(rememberScrollState()).padding(bottom = LocalHomeIndicatorInset.current).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ConnectionMode(restMode, !busy) { rest ->
                restMode = rest
                if (rest) {
                    token = ""
                } else {
                    password = ""
                    proof = ""
                }
                vm.clearRestProfiles()
                selectedProfileId = ""
            }
            HelpCard(stringResource(if (restMode) CardfolioResources.string.remote_rest_help else CardfolioResources.string.remote_mcp_help))
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(CardfolioResources.string.profile_name_label)) }, enabled = !busy, singleLine = true)
            OutlinedTextField(url, { url = it; vm.clearRestProfiles(); selectedProfileId = "" }, Modifier.fillMaxWidth(), label = { Text(stringResource(CardfolioResources.string.remote_server_url)) }, enabled = !busy, singleLine = true)
            if (restMode) {
                PasswordField(password, { password = it; vm.clearRestProfiles(); selectedProfileId = "" }, label = { Text(stringResource(CardfolioResources.string.remote_server_password)) }, enabled = !busy)
                OutlinedButton(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy && url.isNotBlank() && password.isNotEmpty(), onClick = { vm.discoverRestProfiles(url, password, skipTls) }) { Text(stringResource(CardfolioResources.string.remote_fetch_profiles)) }
                if (restProfilesLoaded && restProfiles.isEmpty()) Text(stringResource(CardfolioResources.string.remote_no_profiles))
                restProfiles.forEach { item -> TextButton(enabled = !busy, onClick = { selectedProfileId = item.id; proof = "" }) { Text(item.name + (if (item.locked) stringResource(CardfolioResources.string.remote_locked_suffix) else "") + (if (item.id == selectedProfileId) " ✓" else "")) } }
                if (selectedRestProfile?.locked == true) PasswordField(proof, { proof = it }, label = { Text(stringResource(CardfolioResources.string.remote_profile_proof)) }, enabled = !busy)
            } else {
                OutlinedTextField(remoteProfileId, { remoteProfileId = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(CardfolioResources.string.remote_profile_id)) }, enabled = !busy, singleLine = true)
                PasswordField(token, { token = it }, label = { Text(stringResource(CardfolioResources.string.remote_readonly_token)) }, enabled = !busy)
            }
            CertificateOption(skipTls, !busy) { skipTls = it; vm.clearRestProfiles(); selectedProfileId = "" }
            Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy && name.isNotBlank() && url.isNotBlank() && if (restMode) selectedRestProfile != null && password.isNotEmpty() && (selectedRestProfile.locked.not() || proof.isNotEmpty()) else remoteProfileId.isNotBlank() && token.isNotBlank(), onClick = {
                if (restMode) selectedRestProfile?.let { vm.createRest(name, url, it, password, proof.ifEmpty { null }, skipTls) } else vm.create(name, url, remoteProfileId, token, skipTls)
            }) { Text(stringResource(if (busy) CardfolioResources.string.remote_connecting else CardfolioResources.string.remote_test_save)) }
        }
    }
    }
    PredictiveBackLayer(
        onBack = { if (busy) false else { back(); true } },
        active = active,
        predictive = !busy,
    ) { screen() }
    DialogItem(error) { AppAlertDialog(onDismissRequest = vm::clearError, title = { Text(stringResource(CardfolioResources.string.remote_connection_failed)) }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text(stringResource(CardfolioResources.string.action_ok)) } }) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun RemoteAccountsScreen(profileId: String, back: () -> Unit, hideBalances: Boolean, walletVm: WalletViewModel, active: Boolean = true, vm: RemoteViewModel = rememberCardfolioViewModel("remote:$profileId") { scope, _ -> RemoteViewModel(scope) }) {
    val excludedAccounts by walletVm.excludedAccounts.collectAsStateWithLifecycle()
    val connection by remember(profileId) { vm.connection(profileId) }.collectAsStateWithLifecycle(initialValue = null)
    val accounts by remember(profileId) { vm.accounts(profileId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val connections by remember(profileId) { vm.connections(profileId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val busy by vm.busy.collectAsStateWithLifecycle(); val error by vm.error.collectAsStateWithLifecycle()
    val refreshedProfile by vm.refreshedProfile.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val addedConnection by vm.addedConnection.collectAsStateWithLifecycle()
    val updatedConnection by vm.updatedConnection.collectAsStateWithLifecycle()
    var reauth by remember { mutableStateOf(false) }; var token by remember { mutableStateOf("") }
    var chooseProfile by remember { mutableStateOf(false) }
    var addProfile by rememberSaveable { mutableStateOf(false) }
    var deletingConnection by remember { mutableStateOf<RemoteConnectionEntity?>(null) }
    var editingConnection by remember { mutableStateOf(false) }
    var editUrl by rememberSaveable { mutableStateOf("") }
    var editSkipTls by rememberSaveable { mutableStateOf(false) }
    var editCredential by remember { mutableStateOf("") }
    var editProof by remember { mutableStateOf("") }
    var pendingSelection by rememberSaveable { mutableStateOf<String?>(null) }
    var remoteId by rememberSaveable { mutableStateOf("") }
    var newUrl by rememberSaveable { mutableStateOf("") }
    var newSkipTls by rememberSaveable { mutableStateOf(false) }
    var newRestMode by rememberSaveable { mutableStateOf(true) }
    var newSelectedProfile by rememberSaveable { mutableStateOf("") }
    var reauthProof by remember { mutableStateOf("") }
    val restProfiles by vm.restProfiles.collectAsStateWithLifecycle()
    val restProfilesLoaded by vm.restProfilesLoaded.collectAsStateWithLifecycle()
    val selectedRestProfile = restProfiles.firstOrNull { it.id == newSelectedProfile }
    LaunchedEffect(addedConnection) {
        addedConnection?.let { id -> pendingSelection = id; vm.clearRestProfiles(); addProfile = false; vm.consumeAddedConnection() }
    }
    LaunchedEffect(connection?.id, busy, error) {
        if (pendingSelection != null && (connection?.id == pendingSelection || (!busy && error != null))) pendingSelection = null
    }
    LaunchedEffect(updatedConnection) {
        updatedConnection?.let {
            editingConnection = false
            editUrl = ""
            editSkipTls = false
            editCredential = ""
            editProof = ""
            vm.consumeUpdatedConnection()
        }
    }
    val visibleAccounts = if (pendingSelection == null) accounts.filter { it.connectionId == connection?.id } else emptyList()
    val canLeave = !busy && pendingSelection == null
    val screen: @Composable () -> Unit = {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text(stringResource(CardfolioResources.string.remote_accounts_title)) },
                navigationIcon = {
                    IconButton(onClick = back, enabled = !busy && pendingSelection == null) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh(profileId) }, enabled = !busy && !refreshing && pendingSelection == null) {
                        if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.Refresh, stringResource(CardfolioResources.string.remote_refresh))
                    }
                },
            )
        }) { padding ->
            Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = LocalHomeIndicatorInset.current).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (pendingSelection != null) stringResource(CardfolioResources.string.remote_switching_profile) else connection?.displayName ?: stringResource(CardfolioResources.string.remote_profile),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (pendingSelection == null) {
                                    Text(
                                        connection?.url.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (connection != null && pendingSelection == null) {
                                val verified = connection?.authMode == "REST" && connection?.skipTls != true
                                Icon(
                                    if (verified) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = if (verified) stringResource(CardfolioResources.string.remote_identity_verified) else stringResource(CardfolioResources.string.remote_identity_unverified),
                                    tint = if (verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        if (pendingSelection == null) {
                            val remoteId = connection?.remoteProfileId
                            if (remoteId != null) Text(stringResource(CardfolioResources.string.remote_profile_id_line, remoteId), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val displayName = connection?.displayName
                            if (connection?.authMode == "REST" && displayName != null) Text(stringResource(CardfolioResources.string.remote_profile_line, displayName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                when {
                                    connection == null -> stringResource(CardfolioResources.string.remote_not_connected)
                                    connection?.authMode == "REST" && connection?.skipTls == true -> stringResource(CardfolioResources.string.remote_identity_rest_skip_tls)
                                    connection?.authMode == "REST" -> stringResource(CardfolioResources.string.remote_identity_rest_verified)
                                    else -> stringResource(CardfolioResources.string.remote_identity_mcp_unverified)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val syncedAt = connection?.syncedAt
                            val syncText = if (syncedAt != null) {
                                stringResource(CardfolioResources.string.remote_last_sync, formatRemoteTimestamp(syncedAt))
                            } else {
                                stringResource(CardfolioResources.string.remote_not_synced)
                            }
                            Text(
                                syncText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val failure = connection?.lastFailure
                            if (failure != null) {
                                Text(if (failure == "AUTH") stringResource(CardfolioResources.string.remote_auth_failed_cache) else stringResource(CardfolioResources.string.remote_refresh_failed_cache), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            if (connection != null && connection?.lastFailure == null) {
                                Text(if (refreshedProfile == profileId) stringResource(CardfolioResources.string.remote_read_success) else stringResource(CardfolioResources.string.remote_showing_cache), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (connection?.truncated == true) {
                                val originalCount = connection?.originalCount
                                val countText = if (originalCount != null) stringResource(CardfolioResources.string.remote_truncated_count, originalCount) else ""
                                Text(
                                    stringResource(CardfolioResources.string.remote_truncated_base, countText),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { chooseProfile = true }, enabled = !busy) { Text(stringResource(CardfolioResources.string.remote_choose_profile)) }
                            OutlinedButton(onClick = {
                                editUrl = connection?.url.orEmpty()
                                editSkipTls = connection?.skipTls == true
                                editCredential = ""
                                editProof = ""
                                editingConnection = true
                            }, enabled = !busy && connection != null) { Text(stringResource(CardfolioResources.string.remote_edit_connection)) }
                            OutlinedButton(onClick = { reauth = true }, enabled = !busy) { Text(stringResource(CardfolioResources.string.remote_reauth)) }
                        }
                    }
                }

                if (busy || refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (visibleAccounts.isEmpty()) {
                    Text(stringResource(CardfolioResources.string.remote_no_cached_accounts), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                visibleAccounts.forEach { account ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ListItem(
                                headlineContent = { Text(account.name, style = MaterialTheme.typography.titleMedium) },
                                supportingContent = { Text("${account.type} · ${account.currency}", style = MaterialTheme.typography.bodySmall) },
                                leadingContent = { Icon(remoteAccountIcon(account.type), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                trailingContent = {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(remotePrimaryValue(account, connection, hideBalances), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                                        if (account.stale) Text(stringResource(CardfolioResources.string.remote_cache_badge), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            )
                            remoteDetailValue(account, connection, hideBalances)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (connection?.authMode != "REST" && account.type in setOf("SECURITIES", "CRYPTOCURRENCY") && account.value != null) {
                                Text(stringResource(CardfolioResources.string.remote_value_securities_unsupported), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            val cachedAt = account.cachedAt
                            if (cachedAt != null) {
                                Text(stringResource(CardfolioResources.string.remote_account_read, formatRemoteTimestamp(cachedAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val updatedAt = account.updatedAt
                            if (updatedAt != null) {
                                Text(stringResource(CardfolioResources.string.remote_valuation_time, formatRemoteTime(updatedAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val identity = remoteAccountIdentity(profileId, account.connectionId, account.accountId)
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            AccountTotalSwitch(
                                accountName = account.name,
                                identity = identity,
                                excluded = identity in excludedAccounts,
                                onIncludedChange = { included -> walletVm.setAccountIncluded(identity, included) },
                            )
                        }
                    }
                }
            }
        }
    }
    PredictiveBackLayer(onBack = { back(); true }, active = active, predictive = canLeave) { screen() }
    DialogWhen(chooseProfile) {
        AppAlertDialog(onDismissRequest = { chooseProfile = false }, title = { Text(stringResource(CardfolioResources.string.remote_choose_profile)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HelpCard(stringResource(CardfolioResources.string.remote_choose_profile_help))
                connections.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(modifier = Modifier.weight(1f), enabled = !busy && item.id != connection?.id, onClick = { pendingSelection = item.id; vm.select(profileId, item.id); chooseProfile = false }) {
                            Text(item.url + "\n" + item.remoteProfileId + (if (item.authMode == "REST") " · REST · ${item.displayName.orEmpty()}" else "") + if (item.id == connection?.id) " ✓" else "")
                        }
                        if (connections.size > 1) TextButton(enabled = !busy, onClick = { deletingConnection = item }) { Text(stringResource(CardfolioResources.string.action_delete)) }
                    }
                }
            }
        }, confirmButton = { TextButton(enabled = !busy, onClick = { chooseProfile = false; remoteId = ""; newSelectedProfile = ""; vm.clearRestProfiles(); newUrl = connection?.url.orEmpty(); newSkipTls = connection?.skipTls == true; newRestMode = true; addProfile = true }) { Text(stringResource(CardfolioResources.string.remote_add_profile)) } }, dismissButton = { TextButton(onClick = { chooseProfile = false }) { Text(stringResource(CardfolioResources.string.action_close)) } })
    }
    DialogItem(deletingConnection) { item -> AppAlertDialog(onDismissRequest = { deletingConnection = null }, title = { Text(stringResource(CardfolioResources.string.remote_delete_connection_title)) }, text = { Text(stringResource(CardfolioResources.string.remote_delete_connection_body)) }, confirmButton = { TextButton(enabled = !busy, onClick = { if (item.id == connection?.id) pendingSelection = connections.firstOrNull { it.id != item.id }?.id; vm.deleteConnection(profileId, item.id); deletingConnection = null; chooseProfile = false }) { Text(stringResource(CardfolioResources.string.action_delete)) } }, dismissButton = { TextButton(onClick = { deletingConnection = null }) { Text(stringResource(CardfolioResources.string.action_cancel)) } }) }
    DialogWhen(addProfile) {
        var newToken by remember { mutableStateOf("") }
        var newPassword by remember { mutableStateOf("") }
        var newProof by remember { mutableStateOf("") }
        AppAlertDialog(onDismissRequest = { if (!busy) addProfile = false }, title = { Text(stringResource(CardfolioResources.string.remote_add_profile)) }, text = {
            Column(Modifier.dismissKeyboardOnTap().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ConnectionMode(newRestMode, !busy) { rest ->
                    newRestMode = rest
                    if (rest) {
                        newToken = ""
                    } else {
                        newPassword = ""
                        newProof = ""
                    }
                    vm.clearRestProfiles()
                    newSelectedProfile = ""
                }
                HelpCard(stringResource(if (newRestMode) CardfolioResources.string.remote_rest_help_short else CardfolioResources.string.remote_mcp_help_short))
                OutlinedTextField(newUrl, { newUrl = it; vm.clearRestProfiles(); newSelectedProfile = "" }, Modifier.fillMaxWidth(), label = { Text(stringResource(CardfolioResources.string.remote_server_url)) }, enabled = !busy, singleLine = true)
                if (newRestMode) {
                    PasswordField(newPassword, { newPassword = it; vm.clearRestProfiles(); newSelectedProfile = "" }, label = { Text(stringResource(CardfolioResources.string.remote_server_password)) }, enabled = !busy)
                    OutlinedButton(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy && newUrl.isNotBlank() && newPassword.isNotEmpty(), onClick = { vm.discoverRestProfiles(newUrl, newPassword, newSkipTls) }) { Text(stringResource(CardfolioResources.string.remote_fetch_profiles)) }
                    if (restProfilesLoaded && restProfiles.isEmpty()) Text(stringResource(CardfolioResources.string.remote_no_profiles))
                    restProfiles.forEach { item -> TextButton(enabled = !busy, onClick = { newSelectedProfile = item.id; newProof = "" }) { Text(item.name + (if (item.locked) stringResource(CardfolioResources.string.remote_locked_suffix) else "") + (if (item.id == newSelectedProfile) " ✓" else "")) } }
                    if (selectedRestProfile?.locked == true) PasswordField(newProof, { newProof = it }, label = { Text(stringResource(CardfolioResources.string.remote_profile_proof)) }, enabled = !busy)
                } else {
                    OutlinedTextField(remoteId, { remoteId = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(CardfolioResources.string.remote_profile_id)) }, enabled = !busy, singleLine = true)
                    PasswordField(newToken, { newToken = it }, label = { Text(stringResource(CardfolioResources.string.remote_readonly_token)) }, enabled = !busy)
                }
                CertificateOption(newSkipTls, !busy) { newSkipTls = it; vm.clearRestProfiles(); newSelectedProfile = "" }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }, confirmButton = { TextButton(enabled = !busy && newUrl.isNotBlank() && if (newRestMode) selectedRestProfile != null && newPassword.isNotEmpty() && (!selectedRestProfile.locked || newProof.isNotEmpty()) else remoteId.isNotBlank() && newToken.isNotBlank(), onClick = {
            pendingSelection = ""
            if (newRestMode) selectedRestProfile?.let { vm.addRestProfile(profileId, newUrl, it, newPassword, newProof.ifEmpty { null }, newSkipTls) } else vm.addRemoteProfile(profileId, newUrl, remoteId, newToken, newSkipTls)
        }) { Text(stringResource(CardfolioResources.string.remote_test_select)) } }, dismissButton = { TextButton(enabled = !busy, onClick = { addProfile = false }) { Text(stringResource(CardfolioResources.string.action_cancel)) } })
    }
    DialogWhen(editingConnection) {
        AppAlertDialog(onDismissRequest = { if (!busy) { editingConnection = false; editCredential = ""; editProof = "" } }, title = { Text(stringResource(CardfolioResources.string.remote_edit_connection)) }, text = {
            Column(Modifier.dismissKeyboardOnTap().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HelpCard(stringResource(CardfolioResources.string.remote_edit_connection_help))
                OutlinedTextField(editUrl, { editUrl = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(CardfolioResources.string.remote_server_url)) }, enabled = !busy, singleLine = true)
                PasswordField(editCredential, { editCredential = it }, label = { Text(stringResource(if (connection?.authMode == "REST") CardfolioResources.string.remote_edit_password_keep else CardfolioResources.string.remote_edit_token_keep)) }, enabled = !busy, next = connection?.authMode == "REST")
                if (connection?.authMode == "REST") PasswordField(editProof, { editProof = it }, label = { Text(stringResource(CardfolioResources.string.remote_edit_proof_keep)) }, enabled = !busy)
                CertificateOption(editSkipTls, !busy) { editSkipTls = it }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }, confirmButton = { TextButton(enabled = !busy && editUrl.isNotBlank(), onClick = {
            connection?.let { vm.updateConnection(profileId, it.id, editUrl, editSkipTls, editCredential.ifBlank { null }, editProof.ifBlank { null }) }
        }) { Text(stringResource(CardfolioResources.string.remote_validate_save)) } }, dismissButton = { TextButton(enabled = !busy, onClick = { editingConnection = false; editCredential = ""; editProof = "" }) { Text(stringResource(CardfolioResources.string.action_cancel)) } })
    }
    DialogWhen(reauth) {
        AppAlertDialog(onDismissRequest = { reauth = false; token = ""; reauthProof = "" }, title = { Text(stringResource(CardfolioResources.string.remote_reauth_title)) }, text = { Column(Modifier.dismissKeyboardOnTap().verticalScroll(rememberScrollState())) {
            PasswordField(token, { token = it }, label = { Text(stringResource(if (connection?.authMode == "REST") CardfolioResources.string.remote_server_password else CardfolioResources.string.remote_readonly_token)) }, next = connection?.authMode == "REST")
            if (connection?.authMode == "REST") PasswordField(reauthProof, { reauthProof = it }, label = { Text(stringResource(CardfolioResources.string.remote_profile_proof_optional)) })
        } }, confirmButton = { TextButton(onClick = { if (connection?.authMode == "REST") vm.reauthenticateRest(profileId, token, reauthProof.ifEmpty { null }) else vm.reauthenticate(profileId, token); token = ""; reauthProof = ""; reauth = false }, enabled = token.isNotBlank()) { Text(stringResource(CardfolioResources.string.remote_validate_save)) } }, dismissButton = { TextButton(onClick = { token = ""; reauthProof = ""; reauth = false }) { Text(stringResource(CardfolioResources.string.action_cancel)) } })
    }
    DialogItem(error) { AppAlertDialog(onDismissRequest = vm::clearError, title = { Text(stringResource(CardfolioResources.string.remote_error_title)) }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text(stringResource(CardfolioResources.string.action_ok)) } }) }
}

private val COMMON_CURRENCIES = listOf("CNY", "USD", "EUR", "HKD", "GBP", "JPY", "SGD")

@Composable fun RemoteBindingDialog(entryId: String, vm: WalletViewModel, displayCurrency: String?, suggestedCurrency: String, dismiss: () -> Unit) {
    val accounts by vm.remoteAccounts.collectAsStateWithLifecycle()
    val connection by vm.remoteConnection.collectAsStateWithLifecycle()
    val initial by remember(entryId, connection?.id) { vm.remoteBindingIds(entryId) }.collectAsState(initial = null)
    var selected by remember(entryId, connection?.id) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(initial) { if (selected == null && initial != null) selected = initial }
    val checked = selected ?: initial.orEmpty()
    var query by rememberSaveable(entryId, connection?.id) { mutableStateOf("") }
    var currency by remember(entryId, connection?.id, displayCurrency) { mutableStateOf(displayCurrency ?: suggestedCurrency) }
    var explicitCurrency by remember(entryId, connection?.id, displayCurrency) { mutableStateOf(displayCurrency != null) }
    var choosingCurrency by remember { mutableStateOf(false) }
    val available = accounts.filter { it.connectionId == connection?.id }
    val byId = available.associateBy { it.accountId }
    val missing = checked.filter { it !in byId }
    val filtered = available.filter { it.name.contains(query.trim(), ignoreCase = true) }
    val currencies = (checked.mapNotNull { byId[it]?.currency } + COMMON_CURRENCIES + listOf(currency))
        .distinct()
        .sorted()
    AccountFormDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(CardfolioResources.string.remote_binding_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BindingGroup {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val url = connection?.url.orEmpty()
                        if (url.isNotBlank()) {
                            Text(
                                url,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        val connectionId = connection?.remoteProfileId
                        val identity = when {
                            connection?.authMode == "REST" && connection?.skipTls != true -> stringResource(CardfolioResources.string.remote_identity_verified)
                            connection?.authMode == "REST" -> stringResource(CardfolioResources.string.remote_identity_id_matched_unverified)
                            else -> stringResource(CardfolioResources.string.remote_identity_unverified_short)
                        }
                        Text(
                            connectionId?.let { stringResource(CardfolioResources.string.remote_binding_profile, it, identity) } ?: stringResource(CardfolioResources.string.remote_binding_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (connectionId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (connection?.truncated == true) {
                            Text(
                                stringResource(CardfolioResources.string.remote_binding_truncated),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else {
                            Text(
                                stringResource(CardfolioResources.string.remote_binding_local_only),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(CardfolioResources.string.remote_binding_search)) },
                    singleLine = true,
                )
                connection?.let { selectedConnection ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { vm.setRemoteBindings(entryId, emptySet(), currency, selectedConnection.id); dismiss() }) {
                            Text(stringResource(CardfolioResources.string.remote_binding_unbind))
                        }
                    }
                    if (filtered.isNotEmpty()) {
                        BindingGroup {
                            filtered.forEachIndexed { index, account ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    )
                                }
                                val isChecked = account.accountId in checked
                                BindingAccountRow(
                                    title = account.name + " · " + account.currency,
                                    supporting = account.type,
                                    checked = isChecked,
                                    onToggle = {
                                        if (!explicitCurrency && checked.isEmpty() && !isChecked) currency = account.currency
                                        selected = if (isChecked) checked - account.accountId else checked + account.accountId
                                    },
                                )
                            }
                        }
                    }
                    if (missing.isNotEmpty()) {
                        BindingGroup {
                            missing.forEachIndexed { index, accountId ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    )
                                }
                                BindingAccountRow(
                                    title = stringResource(CardfolioResources.string.remote_binding_account_unavailable, accountId),
                                    checked = true,
                                    onToggle = { selected = checked - accountId },
                                )
                            }
                        }
                    }
                    if (available.isEmpty()) {
                        Text(
                            stringResource(CardfolioResources.string.remote_binding_no_cache),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (filtered.isEmpty()) {
                        Text(
                            stringResource(CardfolioResources.string.remote_binding_no_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (checked.isNotEmpty()) {
                        BindingCurrencyCard(
                            label = stringResource(CardfolioResources.string.remote_binding_currency, currency),
                            hint = stringResource(CardfolioResources.string.remote_binding_fx),
                            onClick = { choosingCurrency = true },
                        )
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(enabled = initial != null, onClick = {
                connection?.let { vm.setRemoteBindings(entryId, checked, currency, it.id) }
                dismiss()
            }) { Text(stringResource(CardfolioResources.string.action_done)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(CardfolioResources.string.action_cancel)) } },
    )
    DialogWhen(choosingCurrency) {
        BindingCurrencyDialog(
            title = stringResource(CardfolioResources.string.remote_binding_choose_currency),
            currencies = currencies,
            selected = currency,
            onSelect = { code ->
                currency = code
                explicitCurrency = true
                choosingCurrency = false
            },
            onClose = { choosingCurrency = false },
        )
    }
}


private fun remoteAccountIcon(type: String) = when (type) {
    "CREDIT_CARD" -> Icons.Default.CreditCard
    "SECURITIES", "CRYPTOCURRENCY" -> Icons.AutoMirrored.Filled.TrendingUp
    else -> Icons.Default.AccountBalance
}

private fun formatRemoteAmount(value: String?, currency: String): String? {
    val decimal = value?.let { runCatching { BigDecimal.parseString(it) }.getOrNull() } ?: return null
    val digits = (Platform.currencyFractionDigits(currency) ?: 2).coerceAtLeast(0)
    val rounded = decimal.roundToDigitPositionAfterDecimalPoint(digits.toLong(), RoundingMode.ROUND_HALF_TO_EVEN)
    val locale = AppLocale.currentLocale()
    return Platform.formatNumber(rounded.toPlainString(), locale, digits, digits, true) + " " + currency
}

private fun formatRemoteTimestamp(value: Long): String {
    val locale = AppLocale.currentLocale()
    return Platform.formatDate(value, Platform.bestDatePattern("yMMMdHm", locale), locale)
}

private fun formatRemoteTime(value: String): String {
    val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return value
    return formatRemoteTimestamp(instant.toEpochMilliseconds())
}

@Composable
private fun remotePrimaryValue(account: RemoteAccountEntity, connection: RemoteConnectionEntity?, hideBalances: Boolean): String = when {
    hideBalances -> stringResource(CardfolioResources.string.state_balance_hidden)
    account.value == null && account.type == "CREDIT_CARD" -> stringResource(CardfolioResources.string.remote_status_unsupported)
    account.value == null && account.type in setOf("SECURITIES", "CRYPTOCURRENCY") && connection?.authMode != "REST" -> stringResource(CardfolioResources.string.remote_status_unsupported)
    account.value == null -> stringResource(CardfolioResources.string.remote_status_unavailable)
    else -> formatRemoteAmount(account.value, account.currency) ?: stringResource(CardfolioResources.string.remote_status_unavailable)
}

@Composable
private fun remoteDetailValue(account: RemoteAccountEntity, connection: RemoteConnectionEntity?, hideBalances: Boolean): String? = when {
    hideBalances -> null
    account.value == null && account.type == "CREDIT_CARD" -> stringResource(CardfolioResources.string.remote_value_credit_unsupported)
    account.value == null && account.type in setOf("SECURITIES", "CRYPTOCURRENCY") && connection?.authMode != "REST" -> stringResource(CardfolioResources.string.remote_value_securities_unsupported)
    account.value == null -> {
        val label = remoteValueType(account.valueType)?.text() ?: stringResource(CardfolioResources.string.remote_status_value_fallback)
        AppLocale.text(CardfolioResources.string.remote_status_value_unavailable, label)
    }
    else -> remoteValueType(account.valueType)?.text() ?: AppLocale.text(CardfolioResources.string.remote_status_value_fallback)
}
