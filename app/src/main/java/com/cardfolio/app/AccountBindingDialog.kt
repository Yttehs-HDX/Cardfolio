package com.cardfolio.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun AccountBindingDialog(entryId: String, vm: WalletViewModel, showBalance: Boolean, dismiss: () -> Unit) {
    val accounts by vm.bindableAccounts.collectAsState()
    val current by remember(entryId) { vm.binding(entryId) }.collectAsState(initial = null)
    AlertDialog(onDismissRequest = dismiss, title = { Text("绑定账户") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            androidx.compose.material3.TextButton(onClick = { vm.setCardBalance(entryId, !showBalance) }) { Text(if (showBalance) "关闭卡面余额" else "显示卡面余额") }
            Text("不绑定", Modifier.fillMaxWidth().clickable { vm.bind(entryId, null); dismiss() }.padding(12.dp))
            accounts.forEach { account ->
                Text(account.name + " · " + account.currencyCode + if (current?.accountId == account.id) " ✓" else "", Modifier.fillMaxWidth().clickable { vm.bind(entryId, account.id); dismiss() }.padding(12.dp))
            }
            if (accounts.isEmpty()) Text("没有可绑定的账户，请先创建账户。")
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
}
