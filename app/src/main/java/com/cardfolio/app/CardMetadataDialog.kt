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

private fun networkTokens(value: String): List<String> =
    value.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

private fun joinNetworks(values: Collection<String>): String {
    val tokens = values.toSet()
    return (CARD_NETWORKS.filter { it in tokens } + tokens.filter { it !in CARD_NETWORKS }).joinToString(", ")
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
    val selectedNetworks = networkTokens(network)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "消费卡用于刷卡或展示；账户卡代表账户本身。可以同时选择两项。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val paymentSelected = kind != CardKind.ACCOUNT
        val accountSelected = kind != CardKind.PAYMENT
        fun combined(payment: Boolean, account: Boolean): CardKind = when {
            payment && account -> CardKind.BOTH
            payment -> CardKind.PAYMENT
            account -> CardKind.ACCOUNT
            else -> kind
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = paymentSelected,
                onClick = {
                    if (paymentSelected && !accountSelected) return@FilterChip
                    onKindChange(combined(!paymentSelected, accountSelected))
                },
                label = { Text("消费卡") },
            )
            FilterChip(
                selected = accountSelected,
                onClick = {
                    if (accountSelected && !paymentSelected) return@FilterChip
                    onKindChange(combined(paymentSelected, !accountSelected))
                },
                label = { Text("账户卡") },
            )
        }
        if (kind.acceptsNetwork) {
            Text("卡组织（可选）", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedNetworks.isEmpty(),
                    onClick = { onNetworkChange("") },
                    label = { Text("无卡组织") },
                )
                CARD_NETWORKS.forEach { name ->
                    val selected = name in selectedNetworks
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val next = selectedNetworks.toMutableSet()
                            if (selected) next.remove(name) else next.add(name)
                            onNetworkChange(joinNetworks(next))
                        },
                        label = { Text(name) },
                    )
                }
            }
            OutlinedTextField(
                value = network,
                onValueChange = { onNetworkChange(it.take(120)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("自定义卡组织") },
                supportingText = { Text("可多选；没有卡组织可以留空") },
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
