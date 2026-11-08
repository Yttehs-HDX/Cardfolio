package com.cardfolio.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val COMMON_CURRENCIES = listOf("CNY", "USD", "EUR", "HKD", "GBP", "JPY", "SGD")

@Composable
fun AccountBindingDialog(entryId: String, vm: WalletViewModel, showBalance: Boolean, displayCurrency: String?, dismiss: () -> Unit) {
    val accounts by vm.allAccounts.collectAsState()
    val initial by remember(entryId) { vm.bindingIds(entryId) }.collectAsState(initial = null)
    var selected by remember(entryId) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(initial) { if (selected == null && initial != null) selected = initial }
    val checked = selected ?: initial.orEmpty()
    var query by rememberSaveable(entryId) { mutableStateOf("") }
    var currency by remember(entryId, displayCurrency) { mutableStateOf(displayCurrency) }
    var choosingCurrency by remember { mutableStateOf(false) }
    val byId = accounts.associateBy { it.id }
    val missing = checked.filter { it !in byId }
    val filtered = accounts.filter { it.name.contains(query.trim(), ignoreCase = true) }
    val currencies = (checked.mapNotNull { byId[it]?.currencyCode } + COMMON_CURRENCIES + listOfNotNull(currency))
        .distinct()
        .sorted()
    val mixed = checked.mapNotNull { byId[it]?.currencyCode }.distinct().size > 1

    AlertDialog(onDismissRequest = dismiss, title = { Text("绑定账户") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton(onClick = { vm.setCardBalance(entryId, !showBalance) }) { Text(if (showBalance) "关闭卡面余额" else "显示卡面余额") }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("搜索账户名称") }, singleLine = true)
            TextButton(onClick = { vm.setBindings(entryId, emptySet(), currency); dismiss() }) { Text("不绑定") }
            filtered.forEach { account ->
                val isChecked = account.id in checked
                val enabled = !account.archived || isChecked
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = enabled) {
                            selected = if (isChecked) checked - account.id else checked + account.id
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = isChecked, onCheckedChange = null, enabled = enabled)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(account.name + " · " + account.currencyCode)
                        if (account.archived) Text("已归档", style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                    }
                }
            }
            missing.forEach { id ->
                Row(Modifier.fillMaxWidth().clickable { selected = checked - id }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = true, onCheckedChange = null)
                    Text("账户不可用 · $id", Modifier.padding(start = 8.dp))
                }
            }
            if (accounts.isEmpty()) Text("没有可绑定的账户，请先创建账户。")
            if (checked.isNotEmpty()) {
                TextButton(onClick = { choosingCurrency = true }) { Text("合计币种：" + (currency ?: "自动")) }
                if (mixed && currency == null) Text("不同币种需要选择合计币种后才能相加。")
                Text("汇率来自 Frankfurter/ECB，仅供参考。", style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
        }
    }, confirmButton = { TextButton(enabled = initial != null, onClick = { vm.setBindings(entryId, checked, currency); dismiss() }) { Text("完成") } }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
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
