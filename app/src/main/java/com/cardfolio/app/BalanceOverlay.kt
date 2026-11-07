package com.cardfolio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun BalanceOverlay(balance: CardBalance, modifier: Modifier = Modifier) {
    Column(modifier.padding(8.dp).background(Color.Black.copy(alpha = .78f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
        Text(balance.accountName + if (balance.archived) " · 已归档" else "", color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        balance.label?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelSmall) }
        val unavailable = balance.unavailable ?: when {
            balance.label?.startsWith("资产市值") == true -> "暂不支持"
            balance.label?.startsWith("当前欠款") == true -> "暂不支持"
            else -> "余额不可用"
        }
        Text(if (balance.loading) "加载余额…" else balance.amount?.format() ?: unavailable, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        balance.note?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelSmall) }
        balance.dataTime?.let { Text("估值计算：$it", color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
        balance.syncedAt?.let { Text("同步：" + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(it)), color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
    }
}
