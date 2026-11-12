package com.cardfolio.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Edits the meaning of a card without touching its artwork or account bindings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardMetadataDialog(
    entry: WalletEntry,
    onDismiss: () -> Unit,
    onSave: (CardKind, String?) -> Unit,
) {
    var kind by remember(entry.id, entry.cardKind) { mutableStateOf(entry.cardKind) }
    var network by remember(entry.id, entry.network) { mutableStateOf(entry.network.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("卡片信息") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CardMetadataFields(
                    kind = kind,
                    network = network,
                    onKindChange = { kind = it },
                    onNetworkChange = { network = it },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(kind, if (kind.acceptsNetwork) network.trim().takeIf { it.isNotEmpty() } else null)
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** Shared kind/network controls used by the card dialog and the card editor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardMetadataFields(
    kind: CardKind,
    network: String,
    onKindChange: (CardKind) -> Unit,
    onNetworkChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "消费卡用于刷卡或展示；账户卡代表账户本身；既用于刷卡又代表账户的卡，请选择“两者都是”。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CardKind.entries.forEach { option ->
                FilterChip(
                    selected = kind == option,
                    onClick = { onKindChange(option) },
                    label = { Text(option.label) },
                )
            }
        }
        if (kind.acceptsNetwork) {
            Text("卡组织（可选）", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = network.isBlank(),
                    onClick = { onNetworkChange("") },
                    label = { Text("无卡组织") },
                )
                CARD_NETWORKS.forEach { name ->
                    FilterChip(
                        selected = network == name,
                        onClick = { onNetworkChange(if (network == name) "" else name) },
                        label = { Text(name) },
                    )
                }
            }
            OutlinedTextField(
                value = network,
                onValueChange = { onNetworkChange(it.take(32)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("自定义卡组织") },
                supportingText = { Text("没有卡组织可以留空") },
                singleLine = true,
            )
        } else {
            Text(
                "账户卡通常没有卡组织；如果它也是银行卡，请选择“两者都是”。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
