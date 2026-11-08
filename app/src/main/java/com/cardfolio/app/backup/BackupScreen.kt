package com.cardfolio.app.backup

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    val restored: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupScreen(
    state: BackupScreenState,
    prepareExport: () -> Unit,
    publishExport: (Uri) -> Unit,
    openImport: (Uri) -> Unit,
    restore: () -> Unit = {},
    handleBack: Boolean = true,
    close: () -> Unit
) {
    var confirmExport by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    val suggestedFileName = remember { state.suggestedFileName ?: "Cardfolio-${UUID.randomUUID().toString().take(8)}.cardfolio" }
    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.cardfolio")) { uri ->
        if (uri != null) publishExport(uri)
    }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openImport(uri)
    }
    if (handleBack) BackHandler { if (!state.busy) close() }
    Scaffold(topBar = {
        TopAppBar(title = { Text("备份与恢复") }, navigationIcon = {
            IconButton(enabled = !state.busy, onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("恢复会用备份替换当前设备上的全部数据。")
            Text("卸载应用可能删除本地卡片与财务数据，请先导出备份。")
            Text("备份未加密，包含敏感财务信息。请选择可信位置保存。")
            Button(enabled = !state.busy, onClick = { confirmExport = true }) { Text("准备导出备份") }
            state.exportCreatedAt?.let { Text("备份于 ${DateFormat.getDateTimeInstance().format(Date(it))} 开始准备，数据取自准备期间。") }
            if (state.readyToExport) Button(enabled = !state.busy, onClick = { createDocument.launch(suggestedFileName) }) { Text("选择保存位置") }
            HorizontalDivider()
            OutlinedButton(enabled = !state.busy, onClick = { openDocument.launch(arrayOf("*/*")) }) { Text("选择备份并预览") }
            state.preview?.let { preview ->
                val counts = preview.counts
                Text("备份时间：${DateFormat.getDateTimeInstance().format(Date(preview.createdAt))}")
                Text("卡片 ${counts["entries"] ?: 0} · 卡包 ${counts["profiles"] ?: 0} · 账户 ${counts["financial_accounts"] ?: 0}")
                Text("交易 ${counts["transactions"] ?: 0} · 快照 ${counts["balance_snapshots"] ?: 0} · 图片 ${counts["images"] ?: 0}")
                Text("恢复会删除当前所有卡包、卡片、账户、账本和远程缓存；远程连接需要重新认证。")
                Button(enabled = !state.busy, onClick = { confirmRestore = true }) { Text("恢复此备份") }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.message?.let { Text(it) }
        }
    }
    if (confirmExport) AlertDialog(
        onDismissRequest = { confirmExport = false },
        title = { Text("导出未加密备份？") },
        text = { Text("文件包含卡片、账户和交易等敏感信息。任何获得文件的人都可能读取这些内容。") },
        confirmButton = { TextButton(onClick = { confirmExport = false; prepareExport() }) { Text("确认导出") } },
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
