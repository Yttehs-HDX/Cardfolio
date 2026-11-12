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
    onSave: (CardKind, String?, String?) -> Unit,
) {
    var kind by remember(entry.id, entry.cardKind) { mutableStateOf(entry.cardKind) }
    var network by remember(entry.id, entry.network) { mutableStateOf(entry.network.orEmpty()) }
    var tier by remember(entry.id, entry.tier) { mutableStateOf(entry.tier.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("卡片信息") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CardMetadataFields(
                    kind = kind,
                    network = network,
                    tier = tier,
                    onKindChange = { kind = it },
                    onNetworkChange = { network = it },
                    onTierChange = { tier = it },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    kind,
                    if (kind.acceptsNetwork) network.trim().takeIf { it.isNotEmpty() } else null,
                    if (CardRole.PAYMENT in kind.roles) tier.trim().takeIf { it.isNotEmpty() } else null,
                )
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
    tier: String,
    onKindChange: (CardKind) -> Unit,
    onNetworkChange: (String) -> Unit,
    onTierChange: (String) -> Unit,
) {
    val selectedNetworks = networkTokens(network)
    val tierOptions = cardTierOptions(selectedNetworks)
    fun changeNetwork(next: String) {
        onNetworkChange(next)
        if (tier.isNotBlank() && tier !in cardTierOptions(networkTokens(next))) onTierChange("")
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "消费卡用于刷卡或展示；账户卡代表账户本身；交通卡用于公交、地铁等出行。可以同时选择多项。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CardRole.entries.forEach { role ->
                FilterChip(
                    selected = role in kind.roles,
                    onClick = { onKindChange(kind.toggle(role)) },
                    label = { Text(role.label) },
                )
            }
        }
        if (kind.acceptsNetwork) {
            Text("卡组织（可选）", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedNetworks.isEmpty(),
                    onClick = { changeNetwork("") },
                    label = { Text("无卡组织") },
                )
                CARD_NETWORKS.forEach { name ->
                    val selected = name in selectedNetworks
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val next = selectedNetworks.toMutableSet()
                            if (selected) next.remove(name) else next.add(name)
                            changeNetwork(joinNetworks(next))
                        },
                        label = { Text(name) },
                    )
                }
            }
            if (CardRole.PAYMENT in kind.roles && tierOptions.isNotEmpty()) {
                Text("卡片等级（可选）", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = tier.isBlank(),
                        onClick = { onTierChange("") },
                        label = { Text("未设置") },
                    )
                    (if (tier.isNotBlank() && tier !in tierOptions) tierOptions + tier else tierOptions).forEach { option ->
                        FilterChip(
                            selected = tier == option,
                            onClick = { onTierChange(if (tier == option) "" else option) },
                            label = { Text(option) },
                        )
                    }
                }
                Text(
                    "等级由卡组织决定；例如 Mastercard 的 Platinum、World。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                value = network,
                onValueChange = { changeNetwork(it.take(120)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("自定义卡组织") },
                supportingText = { Text("可多选；没有卡组织可以留空") },
                singleLine = true,
            )
        } else {
            Text(
                "账户卡通常没有卡组织；如果它也是银行卡或交通卡，请同时选择对应类型。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
