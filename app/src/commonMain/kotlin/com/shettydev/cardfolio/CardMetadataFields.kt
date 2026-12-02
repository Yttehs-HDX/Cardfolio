package com.shettydev.cardfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private fun joinNetworks(values: Collection<String>): String {
    val tokens = values.toSet()
    return (CARD_NETWORKS.filter { it in tokens } + tokens.filter { it !in CARD_NETWORKS }).joinToString(", ")
}

/** Kind, network and per-network tier controls used by the card editor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardMetadataFields(
    kind: CardKind,
    network: String,
    networkTiers: Map<String, String>,
    onKindChange: (CardKind) -> Unit,
    onNetworkChange: (String) -> Unit,
    onNetworkTiersChange: (Map<String, String>) -> Unit,
) {
    val selectedNetworks = networkTokens(network)
    val tieredNetworks = selectedNetworks.mapNotNull { name ->
        val options = CARD_NETWORK_TIERS.entries
            .firstOrNull { it.key.equals(name.trim(), ignoreCase = true) }
            ?.value
            .orEmpty()
        if (options.isEmpty()) null else name to options
    }
    fun changeNetwork(next: String) {
        onNetworkChange(next)
        onNetworkTiersChange(sanitizeNetworkTiers(networkTiers, networkTokens(next)))
    }
    fun changeTier(networkName: String, tier: String) {
        val next = networkTiers.toMutableMap()
        if (tier.isBlank()) next.remove(networkName) else next[networkName] = tier
        onNetworkTiersChange(next)
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        MetadataSection(
            title = stringResource(CardfolioResources.string.metadata_kind_title),
            caption = stringResource(CardfolioResources.string.metadata_kind_caption),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CardRole.entries.forEach { role ->
                    FilterChip(
                        selected = role in kind.roles,
                        onClick = { onKindChange(kind.toggle(role)) },
                        label = { Text(stringResource(role.labelRes)) },
                    )
                }
            }
        }
        if (kind.acceptsNetwork) {
            MetadataSection(
                title = stringResource(CardfolioResources.string.metadata_network_title),
                caption = stringResource(CardfolioResources.string.metadata_network_caption),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedNetworks.isEmpty(),
                        onClick = { changeNetwork("") },
                        label = { Text(stringResource(CardfolioResources.string.metadata_no_network)) },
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
                            label = { Text(cardNetworkLabel(name)) },
                        )
                    }
                }
            }
            if (CardRole.PAYMENT in kind.roles && tieredNetworks.isNotEmpty()) {
                MetadataSection(
                    title = stringResource(CardfolioResources.string.metadata_tier_title),
                    caption = stringResource(CardfolioResources.string.metadata_tier_caption),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        tieredNetworks.forEach { (networkName, options) ->
                            val selectedTier = networkTiers[networkName].orEmpty()
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    cardNetworkLabel(networkName),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FilterChip(
                                        selected = selectedTier.isBlank(),
                                        onClick = { changeTier(networkName, "") },
                                        modifier = Modifier.testTag("tier-chip-$networkName-none"),
                                        label = { Text(stringResource(CardfolioResources.string.metadata_tier_unset)) },
                                    )
                                    val all = if (selectedTier.isNotBlank() && selectedTier !in options) options + selectedTier else options
                                    all.forEach { option ->
                                        val premium = isPremiumCardTier(option, listOf(networkName))
                                        val premiumIcon: (@Composable () -> Unit)? = if (premium) {
                                            {
                                                Icon(
                                                    Icons.Default.WorkspacePremium,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                                    tint = PremiumTierGold,
                                                )
                                            }
                                        } else null
                                        FilterChip(
                                            selected = selectedTier == option,
                                            onClick = { changeTier(networkName, if (selectedTier == option) "" else option) },
                                            modifier = Modifier.testTag("tier-chip-$networkName-$option"),
                                            label = { Text(cardTierLabel(networkName, option)) },
                                            leadingIcon = premiumIcon,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            MetadataSection(
                title = stringResource(CardfolioResources.string.metadata_custom_network_title),
                caption = stringResource(CardfolioResources.string.metadata_custom_network_caption),
            ) {
                OutlinedTextField(
                    value = network,
                    onValueChange = { changeNetwork(it.take(120)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(CardfolioResources.string.metadata_network_name)) },
                    singleLine = true,
                )
            }
        } else {
            Text(
                stringResource(CardfolioResources.string.metadata_account_card_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetadataSection(
    title: String,
    caption: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}
