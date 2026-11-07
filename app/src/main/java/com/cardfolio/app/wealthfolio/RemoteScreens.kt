package com.cardfolio.app.wealthfolio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cardfolio.app.WalletViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RemoteSetupScreen(back: () -> Unit, complete: (String) -> Unit, vm: RemoteViewModel = viewModel()) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var remoteProfileId by rememberSaveable { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var skipTls by rememberSaveable { mutableStateOf(false) }
    val busy by vm.busy.collectAsStateWithLifecycle(); val error by vm.error.collectAsStateWithLifecycle()
    val createdProfile by vm.createdProfile.collectAsStateWithLifecycle()
    LaunchedEffect(createdProfile) { createdProfile?.let { id -> token = ""; complete(id); vm.consumeCreatedProfile() } }
    BackHandler { if (!busy) back() }
    Scaffold(topBar = { TopAppBar(title = { Text("添加 Wealthfolio") }, navigationIcon = { TextButton(onClick = back, enabled = !busy) { Text("返回") } }) }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("使用官方 MCP 的只读令牌。Profile ID 可从服务器管理界面获取；账户由服务端列出。")
            Text("远程 Profile 身份未验证：MCP 响应不回显身份，请核对所填 ID。")
            OutlinedTextField(name, { name = it }, label = { Text("卡包名称") }, enabled = !busy, singleLine = true)
            OutlinedTextField(url, { url = it }, label = { Text("HTTPS 服务器地址") }, enabled = !busy, singleLine = true)
            OutlinedTextField(remoteProfileId, { remoteProfileId = it }, label = { Text("远程 Profile ID") }, enabled = !busy, singleLine = true)
            OutlinedTextField(token, { token = it }, label = { Text("只读令牌") }, enabled = !busy, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(skipTls, { skipTls = it }, enabled = !busy); Text("跳过此连接的证书和主机验证") }
            if (skipTls) Text("服务器身份不会被验证，请仅在可信网络使用。", color = MaterialTheme.colorScheme.error)
            Button(enabled = !busy && name.isNotBlank() && url.isNotBlank() && remoteProfileId.isNotBlank() && token.isNotBlank(), onClick = { vm.create(name, url, remoteProfileId, token, skipTls) }) { Text(if (busy) "正在连接…" else "测试连接并保存") }
        }
    }
    error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("连接失败") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RemoteAccountsScreen(profileId: String, back: () -> Unit, hideBalances: Boolean, vm: RemoteViewModel = viewModel(key = "remote:$profileId")) {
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
    LaunchedEffect(addedConnection) {
        addedConnection?.let { id -> pendingSelection = id; newToken = ""; addProfile = false; vm.consumeAddedConnection() }
    }
    LaunchedEffect(connection?.id, busy, error) {
        if (pendingSelection != null && (connection?.id == pendingSelection || (!busy && error != null))) pendingSelection = null
    }
    BackHandler { if (!busy && pendingSelection == null) back() }
    val visibleAccounts = if (pendingSelection == null) accounts.filter { it.connectionId == connection?.id } else emptyList()
    Scaffold(topBar = { TopAppBar(title = { Text("远程账户") }, navigationIcon = { TextButton(onClick = back, enabled = !busy && pendingSelection == null) { Text("返回") } }, actions = { TextButton(onClick = { vm.refresh(profileId) }, enabled = !busy && !refreshing && pendingSelection == null) { Text("刷新") } }) }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (pendingSelection != null) "正在切换远程 Profile…" else connection?.url.orEmpty())
            if (pendingSelection == null) Text(connection?.remoteProfileId?.let { "远程 Profile ID：$it" }.orEmpty())
            Text("远程 Profile 身份未验证：服务器没有返回身份确认，请核对 ID。")
            Text(connection?.syncedAt?.let { "上次同步：" + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "尚未同步")
            connection?.lastFailure?.let { Text(if (it == "AUTH") "认证失败，显示上次缓存" else "刷新失败，显示上次缓存", color = MaterialTheme.colorScheme.error) }
            if (connection != null && connection?.lastFailure == null) Text(if (refreshedProfile == profileId) "本次读取成功" else "显示上次缓存")
            if (connection?.truncated == true) Text("服务器账户列表已截断${connection?.originalCount?.let { "（总数 $it）" }.orEmpty()}，结果可能不完整。未返回的账户保留上次缓存；服务器不支持继续加载。", color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { chooseProfile = true }, enabled = !busy) { Text("选择远程 Profile") }
            TextButton(onClick = { reauth = true }, enabled = !busy) { Text("重新认证") }
            if (busy || refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (visibleAccounts.isEmpty()) Text("没有缓存账户")
            visibleAccounts.forEach { account ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    Text(account.name, style = MaterialTheme.typography.titleMedium)
                    Text("${account.type} · ${account.currency}")
                    Text(if (hideBalances) "余额已隐藏" else if (account.value == null && account.type in setOf("SECURITIES", "CRYPTOCURRENCY", "CREDIT_CARD")) "${account.valueType ?: "账户价值"}暂不支持" else if (account.value == null) "${account.valueType ?: "余额"}不可用" else "${account.valueType}: ${account.value} ${account.currency}")
                    if (account.type in setOf("SECURITIES", "CRYPTOCURRENCY") && account.value != null) Text("资产市值暂不支持")
                    if (account.stale) Text("未在本次结果中，显示缓存")
                    account.cachedAt?.let { Text("账户读取：" + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))) }
                    account.updatedAt?.let { Text("数据时间：$it") }
                } }
            }
        }
    }
    if (chooseProfile) AlertDialog(onDismissRequest = { chooseProfile = false }, title = { Text("选择远程 Profile") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Profile 身份未由 MCP 响应验证。切换后使用各自的缓存和卡面绑定。")
            connections.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(modifier = Modifier.weight(1f), enabled = !busy && item.id != connection?.id, onClick = { pendingSelection = item.id; vm.select(profileId, item.id); chooseProfile = false }) {
                        Text(item.url + "\n" + item.remoteProfileId + if (item.id == connection?.id) " ✓" else "")
                    }
                    if (connections.size > 1) TextButton(enabled = !busy, onClick = { deletingConnection = item }) { Text("删除") }
                }
            }
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = { chooseProfile = false; remoteId = ""; newToken = ""; newUrl = connection?.url.orEmpty(); newSkipTls = connection?.skipTls == true; addProfile = true }) { Text("添加远程 Profile") } }, dismissButton = { TextButton(onClick = { chooseProfile = false }) { Text("关闭") } })
    deletingConnection?.let { item -> AlertDialog(onDismissRequest = { deletingConnection = null }, title = { Text("删除远程连接？") }, text = { Text("将删除此连接的本地凭据、缓存和卡面绑定，不会修改远程账户。") }, confirmButton = { TextButton(enabled = !busy, onClick = { if (item.id == connection?.id) pendingSelection = connections.firstOrNull { it.id != item.id }?.id; vm.deleteConnection(profileId, item.id); deletingConnection = null; chooseProfile = false }) { Text("删除") } }, dismissButton = { TextButton(onClick = { deletingConnection = null }) { Text("取消") } }) }
    if (addProfile) AlertDialog(onDismissRequest = { if (!busy) { addProfile = false; newToken = "" } }, title = { Text("添加远程 Profile") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("填写服务器、Profile ID 和对应只读令牌；MCP 不回显身份，请自行核对。")
            OutlinedTextField(newUrl, { newUrl = it }, label = { Text("HTTPS 服务器地址") }, enabled = !busy, singleLine = true)
            OutlinedTextField(remoteId, { remoteId = it }, label = { Text("远程 Profile ID") }, enabled = !busy, singleLine = true)
            OutlinedTextField(newToken, { newToken = it }, label = { Text("只读令牌") }, enabled = !busy, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(newSkipTls, { newSkipTls = it }, enabled = !busy); Text("跳过此连接的证书和主机验证") }
            if (newSkipTls) Text("服务器身份不会被验证，请仅在可信网络使用。", color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = !busy && newUrl.isNotBlank() && remoteId.isNotBlank() && newToken.isNotBlank(), onClick = {
        pendingSelection = ""
        vm.addRemoteProfile(profileId, newUrl, remoteId, newToken, newSkipTls)
    }) { Text("测试并选择") } }, dismissButton = { TextButton(enabled = !busy, onClick = { newToken = ""; addProfile = false }) { Text("取消") } })
    if (reauth) AlertDialog(onDismissRequest = { reauth = false; token = "" }, title = { Text("重新认证") }, text = { OutlinedTextField(token, { token = it }, label = { Text("只读令牌") }, visualTransformation = PasswordVisualTransformation()) }, confirmButton = { TextButton(onClick = { vm.reauthenticate(profileId, token); token = ""; reauth = false }, enabled = token.isNotBlank()) { Text("验证并保存") } }, dismissButton = { TextButton(onClick = { token = ""; reauth = false }) { Text("取消") } })
    error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败，保留已有缓存") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@Composable fun RemoteBindingDialog(entryId: String, vm: WalletViewModel, showBalance: Boolean, dismiss: () -> Unit) {
    val accounts by vm.remoteAccounts.collectAsStateWithLifecycle()
    val connection by vm.remoteConnection.collectAsStateWithLifecycle()
    val current by remember(entryId) { vm.remoteBinding(entryId) }.collectAsState(initial = null)
    var query by rememberSaveable(entryId, connection?.id) { mutableStateOf("") }
    val available = accounts.filter { it.connectionId == connection?.id }
    val filtered = available.filter { it.name.contains(query.trim(), ignoreCase = true) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("绑定远程账户") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(connection?.url.orEmpty())
            Text(connection?.remoteProfileId?.let { "远程 Profile：$it（身份未验证）" } ?: "正在加载远程 Profile")
            if (connection?.truncated == true) Text("结果不完整；仅搜索已加载的账户，服务器不支持继续加载。", color = MaterialTheme.colorScheme.error)
            else Text("仅搜索本地已加载账户。")
            OutlinedTextField(query, { query = it }, label = { Text("搜索账户名称") }, singleLine = true)
            if (current != null && current?.connectionId == connection?.id && available.none { it.accountId == current?.accountId }) Text("已绑定账户不可用，请重新选择。")
            TextButton(onClick = { vm.setCardBalance(entryId, !showBalance) }) { Text(if (showBalance) "关闭卡面余额" else "显示卡面余额") }
            connection?.let { selected ->
                Text("不绑定", Modifier.fillMaxWidth().clickable { vm.bindRemote(entryId, null, selected.id); dismiss() }.padding(12.dp))
                filtered.forEach { account ->
                    val selectedAccount = current?.connectionId == selected.id && current?.accountId == account.accountId
                    Text(account.name + " · " + account.currency + if (selectedAccount) " ✓" else "", Modifier.fillMaxWidth().clickable { vm.bindRemote(entryId, account.accountId, selected.id); dismiss() }.padding(start = 12.dp, top = 12.dp, end = 12.dp))
                    Text(account.type, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
                }
            }
            if (available.isEmpty()) Text("没有缓存账户，请先刷新连接。") else if (filtered.isEmpty()) Text("本地结果中没有匹配账户。")
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
}
