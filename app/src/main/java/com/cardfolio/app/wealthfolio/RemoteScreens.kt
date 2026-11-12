package com.cardfolio.app.wealthfolio

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.util.Currency
import java.util.Date
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cardfolio.app.PredictiveBackLayer
import com.cardfolio.app.WalletViewModel

private val COMMON_CURRENCIES = listOf("CNY", "USD", "EUR", "HKD", "GBP", "JPY", "SGD")

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RemoteSetupScreen(back: () -> Unit, complete: (String) -> Unit, active: Boolean = true, vm: RemoteViewModel = viewModel()) {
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
            title = { Text("添加 Wealthfolio") },
            navigationIcon = { IconButton(onClick = back, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
        )
    }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(restMode, onClick = { restMode = true; token = ""; vm.clearRestProfiles(); selectedProfileId = "" }, enabled = !busy); Text("REST", Modifier.clickable(enabled = !busy) { restMode = true; token = ""; vm.clearRestProfiles(); selectedProfileId = "" })
                RadioButton(!restMode, onClick = { restMode = false; password = ""; proof = ""; vm.clearRestProfiles(); selectedProfileId = "" }, enabled = !busy); Text("MCP", Modifier.clickable(enabled = !busy) { restMode = false; password = ""; proof = ""; vm.clearRestProfiles(); selectedProfileId = "" })
            }
            Text(if (restMode) "REST 密码会话具有服务器账户的普通权限；Cardfolio 仅读取数据。密码由设备 Keystore 加密保存。" else "使用官方 MCP 的只读令牌。MCP 不回显 Profile 身份，请核对所填 ID。")
            OutlinedTextField(name, { name = it }, label = { Text("卡包名称") }, enabled = !busy, singleLine = true)
            OutlinedTextField(url, { url = it; vm.clearRestProfiles(); selectedProfileId = "" }, label = { Text("HTTPS 服务器地址") }, enabled = !busy, singleLine = true)
            if (restMode) {
                OutlinedTextField(password, { password = it; vm.clearRestProfiles(); selectedProfileId = "" }, label = { Text("服务器密码") }, enabled = !busy, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Button(enabled = !busy && url.isNotBlank() && password.isNotEmpty(), onClick = { vm.discoverRestProfiles(url, password, skipTls) }) { Text("获取远程 Profile") }
                if (restProfilesLoaded && restProfiles.isEmpty()) Text("没有可访问的远程 Profile。")
                restProfiles.forEach { item -> TextButton(enabled = !busy, onClick = { selectedProfileId = item.id; proof = "" }) { Text(item.name + (if (item.locked) " · 已锁定" else "") + (if (item.id == selectedProfileId) " ✓" else "")) } }
                if (selectedRestProfile?.locked == true) OutlinedTextField(proof, { proof = it }, label = { Text("Profile 密码或恢复码") }, enabled = !busy, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            } else {
                OutlinedTextField(remoteProfileId, { remoteProfileId = it }, label = { Text("远程 Profile ID") }, enabled = !busy, singleLine = true)
                OutlinedTextField(token, { token = it }, label = { Text("只读令牌") }, enabled = !busy, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(skipTls, { skipTls = it; vm.clearRestProfiles(); selectedProfileId = "" }, enabled = !busy); Text("跳过此连接的证书和主机验证") }
            if (skipTls) Text("服务器身份不会被验证，请仅在可信网络使用。", color = MaterialTheme.colorScheme.error)
            Button(enabled = !busy && name.isNotBlank() && url.isNotBlank() && if (restMode) selectedRestProfile != null && password.isNotEmpty() && (selectedRestProfile.locked.not() || proof.isNotEmpty()) else remoteProfileId.isNotBlank() && token.isNotBlank(), onClick = {
                if (restMode) selectedRestProfile?.let { vm.createRest(name, url, it, password, proof.ifEmpty { null }, skipTls) } else vm.create(name, url, remoteProfileId, token, skipTls)
            }) { Text(if (busy) "正在连接…" else "测试连接并保存") }
        }
    }
    }
    PredictiveBackLayer(
        onBack = { if (busy) false else { back(); true } },
        active = active,
        predictive = !busy,
    ) { screen() }
    error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("连接失败") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RemoteAccountsScreen(profileId: String, back: () -> Unit, hideBalances: Boolean, active: Boolean = true, vm: RemoteViewModel = viewModel(key = "remote:$profileId")) {
    val connection by remember(profileId) { vm.connection(profileId) }.collectAsStateWithLifecycle(initialValue = null)
    val accounts by remember(profileId) { vm.accounts(profileId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val connections by remember(profileId) { vm.connections(profileId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val busy by vm.busy.collectAsStateWithLifecycle(); val error by vm.error.collectAsStateWithLifecycle()
    val refreshedProfile by vm.refreshedProfile.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val addedConnection by vm.addedConnection.collectAsStateWithLifecycle()
    var reauth by remember { mutableStateOf(false) }; var token by remember { mutableStateOf("") }
    var chooseProfile by remember { mutableStateOf(false) }
    var addProfile by rememberSaveable { mutableStateOf(false) }
    var deletingConnection by remember { mutableStateOf<RemoteConnectionEntity?>(null) }
    var pendingSelection by rememberSaveable { mutableStateOf<String?>(null) }
    var remoteId by rememberSaveable { mutableStateOf("") }
    var newUrl by rememberSaveable { mutableStateOf("") }
    var newSkipTls by rememberSaveable { mutableStateOf(false) }
    var newToken by remember { mutableStateOf("") }
    var newRestMode by rememberSaveable { mutableStateOf(true) }
    var newPassword by remember { mutableStateOf("") }
    var newProof by remember { mutableStateOf("") }
    var newSelectedProfile by rememberSaveable { mutableStateOf("") }
    var reauthProof by remember { mutableStateOf("") }
    val restProfiles by vm.restProfiles.collectAsStateWithLifecycle()
    val restProfilesLoaded by vm.restProfilesLoaded.collectAsStateWithLifecycle()
    val selectedRestProfile = restProfiles.firstOrNull { it.id == newSelectedProfile }
    LaunchedEffect(addedConnection) {
        addedConnection?.let { id -> pendingSelection = id; newToken = ""; newPassword = ""; newProof = ""; vm.clearRestProfiles(); addProfile = false; vm.consumeAddedConnection() }
    }
    LaunchedEffect(connection?.id, busy, error) {
        if (pendingSelection != null && (connection?.id == pendingSelection || (!busy && error != null))) pendingSelection = null
    }
    val visibleAccounts = if (pendingSelection == null) accounts.filter { it.connectionId == connection?.id } else emptyList()
    val canLeave = !busy && pendingSelection == null
    val screen: @Composable () -> Unit = {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text("远程账户") },
                navigationIcon = {
                    IconButton(onClick = back, enabled = !busy && pendingSelection == null) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh(profileId) }, enabled = !busy && !refreshing && pendingSelection == null) {
                        if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.Refresh, "刷新")
                    }
                },
            )
        }) { padding ->
            Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                    if (pendingSelection != null) "正在切换远程 Profile…" else connection?.displayName ?: "远程 Profile",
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
                                    contentDescription = if (verified) "身份已验证" else "身份未验证",
                                    tint = if (verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        if (pendingSelection == null) {
                            connection?.remoteProfileId?.let { Text("远程 Profile ID：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            if (connection?.authMode == "REST") connection?.displayName?.let { Text("远程 Profile：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            Text(
                                when {
                                    connection == null -> "尚未连接远程 Profile。"
                                    connection?.authMode == "REST" && connection?.skipTls == true -> "REST 解锁响应的 Profile ID 已匹配；TLS 未验证服务器身份。"
                                    connection?.authMode == "REST" -> "REST Profile 身份已通过服务器解锁响应验证。"
                                    else -> "远程 Profile 身份未验证：服务器没有返回身份确认，请核对 ID。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                connection?.syncedAt?.let { "上次同步：" + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "尚未同步",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            connection?.lastFailure?.let { Text(if (it == "AUTH") "认证失败，显示上次缓存" else "刷新失败，显示上次缓存", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            if (connection != null && connection?.lastFailure == null) {
                                Text(if (refreshedProfile == profileId) "本次读取成功" else "显示上次缓存", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (connection?.truncated == true) {
                                Text(
                                    "服务器账户列表已截断${connection?.originalCount?.let { "（总数 $it）" }.orEmpty()}，结果可能不完整。未返回的账户保留上次缓存；服务器不支持继续加载。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { chooseProfile = true }, enabled = !busy) { Text("选择远程 Profile") }
                            OutlinedButton(onClick = { reauth = true }, enabled = !busy) { Text("重新认证") }
                        }
                    }
                }

                if (busy || refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (visibleAccounts.isEmpty()) {
                    Text("没有缓存账户", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                        if (account.stale) Text("缓存", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            )
                            remoteDetailValue(account, connection, hideBalances)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (connection?.authMode != "REST" && account.type in setOf("SECURITIES", "CRYPTOCURRENCY") && account.value != null) {
                                Text("资产市值暂不支持", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            account.cachedAt?.let {
                                Text("账户读取：" + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            account.updatedAt?.let {
                                Text("估值计算时间：${formatRemoteTime(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    PredictiveBackLayer(onBack = { back(); true }, active = active, predictive = canLeave) { screen() }
    if (chooseProfile) AlertDialog(onDismissRequest = { chooseProfile = false }, title = { Text("选择远程 Profile") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("REST Profile 在解锁时验证身份；MCP 不回显身份。切换后使用各自的缓存和卡面绑定。")
            connections.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(modifier = Modifier.weight(1f), enabled = !busy && item.id != connection?.id, onClick = { pendingSelection = item.id; vm.select(profileId, item.id); chooseProfile = false }) {
                        Text(item.url + "\n" + item.remoteProfileId + (if (item.authMode == "REST") " · REST · ${item.displayName.orEmpty()}" else "") + if (item.id == connection?.id) " ✓" else "")
                    }
                    if (connections.size > 1) TextButton(enabled = !busy, onClick = { deletingConnection = item }) { Text("删除") }
                }
            }
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = { chooseProfile = false; remoteId = ""; newToken = ""; newPassword = ""; newProof = ""; newSelectedProfile = ""; vm.clearRestProfiles(); newUrl = connection?.url.orEmpty(); newSkipTls = connection?.skipTls == true; newRestMode = true; addProfile = true }) { Text("添加远程 Profile") } }, dismissButton = { TextButton(onClick = { chooseProfile = false }) { Text("关闭") } })
    deletingConnection?.let { item -> AlertDialog(onDismissRequest = { deletingConnection = null }, title = { Text("删除远程连接？") }, text = { Text("将删除此连接的本地凭据、缓存和卡面绑定，不会修改远程账户。") }, confirmButton = { TextButton(enabled = !busy, onClick = { if (item.id == connection?.id) pendingSelection = connections.firstOrNull { it.id != item.id }?.id; vm.deleteConnection(profileId, item.id); deletingConnection = null; chooseProfile = false }) { Text("删除") } }, dismissButton = { TextButton(onClick = { deletingConnection = null }) { Text("取消") } }) }
    if (addProfile) AlertDialog(onDismissRequest = { if (!busy) { addProfile = false; newToken = "" } }, title = { Text("添加远程 Profile") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(newRestMode, onClick = { newRestMode = true; newToken = ""; vm.clearRestProfiles(); newSelectedProfile = "" }, enabled = !busy); Text("REST", Modifier.clickable(enabled = !busy) { newRestMode = true; newToken = ""; vm.clearRestProfiles(); newSelectedProfile = "" })
                RadioButton(!newRestMode, onClick = { newRestMode = false; newPassword = ""; newProof = ""; vm.clearRestProfiles(); newSelectedProfile = "" }, enabled = !busy); Text("MCP", Modifier.clickable(enabled = !busy) { newRestMode = false; newPassword = ""; newProof = ""; vm.clearRestProfiles(); newSelectedProfile = "" })
            }
            Text(if (newRestMode) "REST 密码会话具有服务器账户的普通权限；Cardfolio 仅读取数据。" else "MCP 不回显 Profile 身份，请核对 ID。")
            OutlinedTextField(newUrl, { newUrl = it; vm.clearRestProfiles(); newSelectedProfile = "" }, label = { Text("HTTPS 服务器地址") }, enabled = !busy, singleLine = true)
            if (newRestMode) {
                OutlinedTextField(newPassword, { newPassword = it; vm.clearRestProfiles(); newSelectedProfile = "" }, label = { Text("服务器密码") }, enabled = !busy, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                TextButton(enabled = !busy && newUrl.isNotBlank() && newPassword.isNotEmpty(), onClick = { vm.discoverRestProfiles(newUrl, newPassword, newSkipTls) }) { Text("获取远程 Profile") }
                if (restProfilesLoaded && restProfiles.isEmpty()) Text("没有可访问的远程 Profile。")
                restProfiles.forEach { item -> TextButton(enabled = !busy, onClick = { newSelectedProfile = item.id; newProof = "" }) { Text(item.name + (if (item.locked) " · 已锁定" else "") + (if (item.id == newSelectedProfile) " ✓" else "")) } }
                if (selectedRestProfile?.locked == true) OutlinedTextField(newProof, { newProof = it }, label = { Text("Profile 密码或恢复码") }, enabled = !busy, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            } else {
                OutlinedTextField(remoteId, { remoteId = it }, label = { Text("远程 Profile ID") }, enabled = !busy, singleLine = true)
                OutlinedTextField(newToken, { newToken = it }, label = { Text("只读令牌") }, enabled = !busy, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(newSkipTls, { newSkipTls = it; vm.clearRestProfiles(); newSelectedProfile = "" }, enabled = !busy); Text("跳过此连接的证书和主机验证") }
            if (newSkipTls) Text("服务器身份不会被验证，请仅在可信网络使用。", color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = !busy && newUrl.isNotBlank() && if (newRestMode) selectedRestProfile != null && newPassword.isNotEmpty() && (!selectedRestProfile.locked || newProof.isNotEmpty()) else remoteId.isNotBlank() && newToken.isNotBlank(), onClick = {
        pendingSelection = ""
        if (newRestMode) selectedRestProfile?.let { vm.addRestProfile(profileId, newUrl, it, newPassword, newProof.ifEmpty { null }, newSkipTls) } else vm.addRemoteProfile(profileId, newUrl, remoteId, newToken, newSkipTls)
    }) { Text("测试并选择") } }, dismissButton = { TextButton(enabled = !busy, onClick = { newToken = ""; newPassword = ""; newProof = ""; addProfile = false }) { Text("取消") } })
    if (reauth) AlertDialog(onDismissRequest = { reauth = false; token = ""; reauthProof = "" }, title = { Text("重新认证") }, text = { Column {
        OutlinedTextField(token, { token = it }, label = { Text(if (connection?.authMode == "REST") "服务器密码" else "只读令牌") }, visualTransformation = PasswordVisualTransformation())
        if (connection?.authMode == "REST") OutlinedTextField(reauthProof, { reauthProof = it }, label = { Text("Profile 密码或恢复码（如需要）") }, visualTransformation = PasswordVisualTransformation())
    } }, confirmButton = { TextButton(onClick = { if (connection?.authMode == "REST") vm.reauthenticateRest(profileId, token, reauthProof.ifEmpty { null }) else vm.reauthenticate(profileId, token); token = ""; reauthProof = ""; reauth = false }, enabled = token.isNotBlank()) { Text("验证并保存") } }, dismissButton = { TextButton(onClick = { token = ""; reauthProof = ""; reauth = false }) { Text("取消") } })
    error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败，保留已有缓存") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@Composable fun RemoteBindingDialog(entryId: String, vm: WalletViewModel, showBalance: Boolean, displayCurrency: String?, dismiss: () -> Unit) {
    val accounts by vm.remoteAccounts.collectAsStateWithLifecycle()
    val connection by vm.remoteConnection.collectAsStateWithLifecycle()
    val initial by remember(entryId, connection?.id) { vm.remoteBindingIds(entryId) }.collectAsState(initial = null)
    var selected by remember(entryId, connection?.id) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(initial) { if (selected == null && initial != null) selected = initial }
    val checked = selected ?: initial.orEmpty()
    var query by rememberSaveable(entryId, connection?.id) { mutableStateOf("") }
    var currency by remember(entryId, connection?.id, displayCurrency) { mutableStateOf(displayCurrency) }
    var choosingCurrency by remember { mutableStateOf(false) }
    val available = accounts.filter { it.connectionId == connection?.id }
    val byId = available.associateBy { it.accountId }
    val missing = checked.filter { it !in byId }
    val filtered = available.filter { it.name.contains(query.trim(), ignoreCase = true) }
    val currencies = (checked.mapNotNull { byId[it]?.currency } + COMMON_CURRENCIES + listOfNotNull(currency))
        .distinct()
        .sorted()
    val mixed = checked.mapNotNull { byId[it]?.currency }.distinct().size > 1
    AlertDialog(onDismissRequest = dismiss, title = { Text("绑定远程账户") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(connection?.url.orEmpty())
            Text(connection?.remoteProfileId?.let { "远程 Profile：$it（${if (connection?.authMode == "REST" && connection?.skipTls != true) "身份已验证" else if (connection?.authMode == "REST") "ID 已匹配，服务器身份未验证" else "身份未验证"}）" } ?: "正在加载远程 Profile")
            if (connection?.truncated == true) Text("结果不完整；仅搜索已加载的账户，服务器不支持继续加载。", color = MaterialTheme.colorScheme.error)
            else Text("仅搜索本地已加载账户。")
            OutlinedTextField(query, { query = it }, label = { Text("搜索账户名称") }, singleLine = true)
            TextButton(onClick = { vm.setCardBalance(entryId, !showBalance) }) { Text(if (showBalance) "关闭卡面余额" else "显示卡面余额") }
            connection?.let { selectedConnection ->
                TextButton(onClick = { vm.setRemoteBindings(entryId, emptySet(), currency, selectedConnection.id); dismiss() }) { Text("不绑定") }
                filtered.forEach { account ->
                    val isChecked = account.accountId in checked
                    Row(Modifier.fillMaxWidth().clickable {
                        selected = if (isChecked) checked - account.accountId else checked + account.accountId
                    }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isChecked, onCheckedChange = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(account.name + " · " + account.currency)
                            Text(account.type, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                missing.forEach { accountId ->
                    Row(Modifier.fillMaxWidth().clickable { selected = checked - accountId }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = true, onCheckedChange = null)
                        Text("已绑定账户不可用 · $accountId", Modifier.padding(start = 8.dp))
                    }
                }
                if (available.isEmpty()) Text("没有缓存账户，请先刷新连接。") else if (filtered.isEmpty()) Text("本地结果中没有匹配账户。")
                if (checked.isNotEmpty()) {
                    TextButton(onClick = { choosingCurrency = true }) { Text("合计币种：" + (currency ?: "自动")) }
                    if (mixed && currency == null) Text("不同币种需要选择合计币种后才能相加。")
                    Text("汇率来自 Frankfurter/ECB，仅供参考。", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }, confirmButton = {
        TextButton(enabled = initial != null, onClick = {
            connection?.let { vm.setRemoteBindings(entryId, checked, currency, it.id) }
            dismiss()
        }) { Text("完成") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
    if (choosingCurrency) {
        AlertDialog(onDismissRequest = { choosingCurrency = false }, title = { Text("合计币种") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { currency = null; choosingCurrency = false }) { Text("自动（同币种直接相加）") }
                currencies.forEach { code ->
                    TextButton(onClick = { currency = code; choosingCurrency = false }) { Text(code + if (code == currency) " ✓" else "") }
                }
            }
        }, confirmButton = { TextButton(onClick = { choosingCurrency = false }) { Text("关闭") } })
    }
}


private fun remoteAccountIcon(type: String) = when (type) {
    "CREDIT_CARD" -> Icons.Default.CreditCard
    "SECURITIES", "CRYPTOCURRENCY" -> Icons.AutoMirrored.Filled.TrendingUp
    else -> Icons.Default.AccountBalance
}

private fun formatRemoteAmount(value: String?, currency: String): String? {
    val decimal = value?.toBigDecimalOrNull() ?: return null
    val digits = runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)
    val format = NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }
    return format.format(decimal.setScale(digits, RoundingMode.HALF_EVEN)) + " " + currency
}

private fun formatRemoteTime(value: String): String {
    val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return value
    return java.text.DateFormat.getDateTimeInstance().format(Date.from(instant))
}

private fun remotePrimaryValue(account: RemoteAccountEntity, connection: RemoteConnectionEntity?, hideBalances: Boolean): String = when {
    hideBalances -> "余额已隐藏"
    account.value == null && account.type == "CREDIT_CARD" -> "暂不支持"
    account.value == null && account.type in setOf("SECURITIES", "CRYPTOCURRENCY") && connection?.authMode != "REST" -> "暂不支持"
    account.value == null -> "不可用"
    else -> formatRemoteAmount(account.value, account.currency) ?: "不可用"
}

private fun remoteDetailValue(account: RemoteAccountEntity, connection: RemoteConnectionEntity?, hideBalances: Boolean): String? = when {
    hideBalances -> null
    account.value == null && account.type == "CREDIT_CARD" -> "当前欠款暂不支持"
    account.value == null && account.type in setOf("SECURITIES", "CRYPTOCURRENCY") && connection?.authMode != "REST" -> "资产市值暂不支持"
    account.value == null -> "${account.valueType ?: "余额"}不可用"
    else -> account.valueType ?: "余额"
}
