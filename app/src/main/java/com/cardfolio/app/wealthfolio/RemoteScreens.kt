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
            Button(enabled = !busy && name.isNotBlank() && url.isNotBlank() && remoteProfileId.isNotBlank() && token.isNotBlank(), onClick = { vm.create(name, url, remoteProfileId, token, skipTls) { token = ""; complete(it) } }) { Text(if (busy) "正在连接…" else "测试连接并保存") }
        }
    }
    error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("连接失败") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RemoteAccountsScreen(profileId: String, back: () -> Unit, hideBalances: Boolean, vm: RemoteViewModel = viewModel(key = "remote:$profileId")) {
    val connection by remember(profileId) { vm.connection(profileId) }.collectAsStateWithLifecycle(initialValue = null)
    val accounts by remember(profileId) { vm.accounts(profileId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val busy by vm.busy.collectAsStateWithLifecycle(); val error by vm.error.collectAsStateWithLifecycle()
    val refreshedProfile by vm.refreshedProfile.collectAsStateWithLifecycle()
    BackHandler { if (!busy) back() }
    var reauth by remember { mutableStateOf(false) }; var token by remember { mutableStateOf("") }
    Scaffold(topBar = { TopAppBar(title = { Text("远程账户") }, navigationIcon = { TextButton(onClick = back, enabled = !busy) { Text("返回") } }, actions = { TextButton(onClick = { vm.refresh(profileId) }, enabled = !busy) { Text("刷新") } }) }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(connection?.url.orEmpty())
            Text(connection?.remoteProfileId?.let { "远程 Profile ID：$it" }.orEmpty())
            Text("远程 Profile 身份未验证：服务器没有返回身份确认，请核对 ID。")
            Text(connection?.syncedAt?.let { "上次同步：" + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "尚未同步")
            connection?.lastFailure?.let { Text(if (it == "AUTH") "认证失败，显示上次缓存" else "刷新失败，显示上次缓存", color = MaterialTheme.colorScheme.error) }
            if (connection != null && connection?.lastFailure == null) Text(if (refreshedProfile == profileId) "本次读取成功" else "显示上次缓存")
            if (connection?.truncated == true) Text("服务器账户列表已截断，结果可能不完整。未返回的账户保留上次缓存。", color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { reauth = true }, enabled = !busy) { Text("重新认证") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (accounts.isEmpty()) Text("没有缓存账户")
            accounts.forEach { account ->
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
    if (reauth) AlertDialog(onDismissRequest = { reauth = false; token = "" }, title = { Text("重新认证") }, text = { OutlinedTextField(token, { token = it }, label = { Text("只读令牌") }, visualTransformation = PasswordVisualTransformation()) }, confirmButton = { TextButton(onClick = { vm.reauthenticate(profileId, token); token = ""; reauth = false }, enabled = token.isNotBlank()) { Text("验证并保存") } }, dismissButton = { TextButton(onClick = { token = ""; reauth = false }) { Text("取消") } })
    error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("刷新失败，仍显示上次缓存") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@Composable fun RemoteBindingDialog(entryId: String, vm: WalletViewModel, showBalance: Boolean, dismiss: () -> Unit) {
    val accounts by vm.remoteAccounts.collectAsStateWithLifecycle()
    val current by remember(entryId) { vm.remoteBinding(entryId) }.collectAsState(initial = null)
    AlertDialog(onDismissRequest = dismiss, title = { Text("绑定远程账户") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton(onClick = { vm.setCardBalance(entryId, !showBalance) }) { Text(if (showBalance) "关闭卡面余额" else "显示卡面余额") }
            Text("不绑定", Modifier.fillMaxWidth().clickable { vm.bindRemote(entryId, null); dismiss() }.padding(12.dp))
            accounts.forEach { account -> Text(account.name + " · " + account.currency + if (current?.accountId == account.accountId) " ✓" else "", Modifier.fillMaxWidth().clickable { vm.bindRemote(entryId, account.accountId); dismiss() }.padding(12.dp)) }
            if (accounts.isEmpty()) Text("没有缓存账户，请先刷新连接。")
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
}
