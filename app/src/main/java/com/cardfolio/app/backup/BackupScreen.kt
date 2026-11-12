package com.cardfolio.app.backup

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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.cardfolio.app.PredictiveBackLayer
import java.text.DateFormat
import java.util.Date
import java.util.UUID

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupScreen(
    state: BackupScreenState,
    prepareExport: (String?) -> Unit,
    publishExport: (Uri) -> Unit,
    openImport: (Uri) -> Unit,
    restore: () -> Unit = {},
    unlockImport: (String) -> Unit = {},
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
    val suggestedFileName = remember { state.suggestedFileName ?: "Cardfolio-${UUID.randomUUID().toString().take(8)}.cardfolio" }
    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.cardfolio")) { uri ->
        if (uri != null) publishExport(uri)
    }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openImport(uri)
    }
    val screen: @Composable () -> Unit = {
        Scaffold(topBar = {
        TopAppBar(title = { Text("备份与恢复") }, navigationIcon = {
            IconButton(enabled = !state.busy, onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                ListItem(
                    headlineContent = { Text("恢复会替换当前设备上的全部数据") },
                    supportingContent = { Text("卸载应用可能删除本地卡片与财务数据，请先导出备份。") },
                    leadingContent = { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("导出备份", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (encrypt) "加密备份使用密码保护，密码丢失后无法恢复。" else "未加密备份包含敏感财务信息，任何获得文件的人都可能读取。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = encrypt, onCheckedChange = { encrypt = it }, enabled = !state.busy)
                        Text("加密备份（推荐）")
                    }
                    if (encrypt) {
                        OutlinedTextField(
                            password, { password = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                            visualTransformation = PasswordVisualTransformation(), label = { Text("备份密码") },
                            supportingText = { Text("至少 8 个字符") }, singleLine = true
                        )
                        OutlinedTextField(
                            confirmation, { confirmation = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                            visualTransformation = PasswordVisualTransformation(), label = { Text("确认密码") },
                            isError = confirmation.isNotEmpty() && confirmation != password,
                            supportingText = if (confirmation.isNotEmpty() && confirmation != password) ({ Text("两次输入的密码不一致") }) else null,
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
                        Text("准备导出备份")
                    }
                    state.exportCreatedAt?.let {
                        Text(
                            "备份于 ${DateFormat.getDateTimeInstance().format(Date(it))} 开始准备，数据取自准备期间。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.readyToExport) {
                        Button(enabled = !state.busy, onClick = { createDocument.launch(suggestedFileName) }, modifier = Modifier.fillMaxWidth()) {
                            Text("选择保存位置")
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
                    Text("从备份恢复", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(enabled = !state.busy, onClick = { openDocument.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text("选择备份并预览")
                    }
                    if (state.needsPassword) {
                        Text("此备份已加密，请输入备份密码。", style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(
                            importPassword, { importPassword = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                            visualTransformation = PasswordVisualTransformation(), label = { Text("备份密码") }, singleLine = true
                        )
                        Button(
                            enabled = !state.busy && importPassword.isNotEmpty(),
                            onClick = {
                                val entered = importPassword
                                importPassword = ""
                                unlockImport(entered)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("解锁并预览") }
                    }
                    state.preview?.let { preview ->
                        val counts = preview.counts
                        Text("备份时间：${DateFormat.getDateTimeInstance().format(Date(preview.createdAt))}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "卡片 ${counts["entries"] ?: 0} · 卡包 ${counts["profiles"] ?: 0} · 账户 ${counts["financial_accounts"] ?: 0}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "交易 ${counts["transactions"] ?: 0} · 快照 ${counts["balance_snapshots"] ?: 0} · 图片 ${counts["images"] ?: 0}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "恢复会删除当前所有卡包、卡片、账户、账本和远程缓存；远程连接需要重新认证。",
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
                            Text("恢复此备份")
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
        title = { Text(if (encrypt) "导出加密备份？" else "导出未加密备份？") },
        text = {
            Text(
                if (encrypt) "文件将使用密码加密，密码不会保存在应用中。请妥善保管密码，丢失后无法恢复备份内容。"
                else "文件包含卡片、账户和交易等敏感信息。任何获得文件的人都可能读取这些内容。"
            )
        },
        confirmButton = {
            TextButton(onClick = {
                confirmExport = false
                val secret = if (encrypt) password else null
                password = ""
                confirmation = ""
                prepareExport(secret)
            }) { Text("确认导出") }
        },
        dismissButton = { TextButton(onClick = { confirmExport = false }) { Text("取消") } }
    )
    if (confirmRestore) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text("用备份替换当前数据？") },
        text = { Text("将删除当前设备上的所有卡包、卡片、账户、账本和远程缓存，并写入备份内容。远程连接凭据不在备份中，恢复后需要重新登录。此操作无法撤销。") },
        confirmButton = { TextButton(enabled = !state.busy, onClick = { confirmRestore = false; restore() }) { Text("恢复并替换") } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("取消") } }
    )
    if (state.restored) AlertDialog(
        onDismissRequest = close,
        title = { Text("恢复完成") },
        text = { Text(state.message ?: "数据已恢复。") },
        confirmButton = { TextButton(onClick = close) { Text("完成") } }
    )
}
