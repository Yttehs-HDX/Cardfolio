package com.shettydev.cardfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shettydev.cardfolio.finance.Money

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDetailScreen(
    card: DisplayCard?,
    balance: CardBalance?,
    sharedFace: Modifier = Modifier,
    onBack: () -> Unit,
    onBind: () -> Unit,
    onManageBalance: () -> Unit = {},
    onToggleTotalInclusion: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    cardCurrency: String,
    history: CardHistoryUiState = CardHistoryUiState.Idle,
    historyHidden: Boolean = false,
    onHistoryVisible: (String) -> Unit = {},
    onHistoryRange: (HistoryRange) -> Unit = {},
    onHistoryRetry: () -> Unit = {},
) {
    var flipped by remember(card?.entry?.id) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(flipped, card?.entry?.id, history, historyHidden) {
        val entryId = card?.entry?.id ?: return@LaunchedEffect
        if (flipped && (history is CardHistoryUiState.Idle || history.entryId != entryId)) {
            onHistoryVisible(entryId)
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(CardfolioResources.string.detail_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(CardfolioResources.string.detail_back)) }
        }, actions = {
            if (card != null) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, stringResource(CardfolioResources.string.topbar_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(CardfolioResources.string.action_edit)) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            modifier = Modifier.testTag("detail-menu-edit"),
                            onClick = { menuOpen = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(CardfolioResources.string.detail_bind_account)) },
                            leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                            modifier = Modifier.testTag("detail-menu-bind"),
                            onClick = { menuOpen = false; onBind() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(CardfolioResources.string.detail_manage_balance)) },
                            leadingIcon = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = null) },
                            modifier = Modifier.testTag("detail-menu-balance"),
                            onClick = { menuOpen = false; onManageBalance() },
                        )
                        if (card.showBalance) {
                            DropdownMenuItem(
                                text = { Text(stringResource(CardfolioResources.string.detail_include_in_total)) },
                                leadingIcon = { Icon(Icons.Default.Payments, contentDescription = null) },
                                trailingIcon = {
                                    Switch(
                                        checked = card.includeInTotal,
                                        onCheckedChange = null,
                                        modifier = Modifier.testTag("detail-total-switch"),
                                    )
                                },
                                modifier = Modifier.testTag("detail-menu-total"),
                                onClick = { menuOpen = false; onToggleTotalInclusion() },
                            )
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        DropdownMenuItem(
                            text = { Text(stringResource(CardfolioResources.string.detail_remove_from_profile)) },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            modifier = Modifier.testTag("detail-menu-remove"),
                            colors = MenuDefaults.itemColors(
                                textColor = MaterialTheme.colorScheme.error,
                                leadingIconColor = MaterialTheme.colorScheme.error,
                            ),
                            onClick = { menuOpen = false; onRemove() },
                        )
                    }
                }
            }
        })
    }) { padding ->
        if (card == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(CardfolioResources.string.detail_unavailable))
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
                Column(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CardFaceView(
                        card,
                        sharedFace.fillMaxWidth().testTag("detail-card-face")
                            .clickable(onClickLabel = stringResource(CardfolioResources.string.detail_flip)) { flipped = !flipped },
                        balance = balance,
                        highResolution = true,
                        flipped = flipped,
                        onFlipChange = { flipped = it },
                        history = history,
                        historyHidden = historyHidden,
                        preferredCurrency = cardCurrency,
                        onHistoryRange = onHistoryRange,
                        onHistoryRetry = onHistoryRetry,
                    )
                    CardInfoSection(
                        entry = card.entry,
                        supportedCurrencies = card.supportedCurrencies,
                        spendCurrencyAuto = card.spendCurrencyAuto,
                        effectiveCurrency = cardCurrency,
                    )
                    balance?.takeIf { it.perCurrency.size > 1 }?.let { multi ->
                        PerCurrencyNote(multi.perCurrency)
                    }
                    balance?.takeIf { it.missingAccounts.isNotEmpty() }?.let { partial ->
                        PartialBalanceNote(partial.missingAccounts)
                    }
                }
            }
        }
    }
}

/**
 * The exact per-currency totals behind the card's single converted amount. The face only has room
 * for a count once more than two currencies are involved, so this is where the real numbers stay
 * readable.
 */
@Composable
private fun PerCurrencyNote(subtotals: List<Money>) {
    Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(CardfolioResources.string.balance_per_currency),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            subtotals.forEach { money ->
                Text(
                    money.format(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("detail-currency-${money.currencyCode}"),
                )
            }
        }
    }
}

@Composable
private fun PartialBalanceNote(missingAccounts: List<MissingBalanceAccount>) {
    Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(CardfolioResources.string.balance_partial_unavailable_total),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                missingAccounts.forEach { account ->
                    Text(
                        account.reason?.text()?.let { "${account.accountName} · $it" } ?: account.accountName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CardInfoSection(
    entry: WalletEntry,
    supportedCurrencies: Set<String>,
    spendCurrencyAuto: Boolean,
    effectiveCurrency: String,
) {
    val networks = networkTokens(entry.network)
    val network = entry.network?.trim()?.takeIf { it.isNotEmpty() }
    val showsNetwork = entry.cardKind.acceptsNetwork
    val showsTier = showsNetwork && CardRole.PAYMENT in entry.cardKind.roles && networks.isNotEmpty()
    val assignedTiers = if (!showsTier) emptyList() else {
        networks.mapNotNull { name ->
            entry.networkTiers[name]?.trim()?.takeIf { it.isNotEmpty() }?.let { name to it }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.CreditCard,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(CardfolioResources.string.detail_info_title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(CardfolioResources.string.detail_info_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(
                Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(
                    entry.name.ifBlank { stringResource(CardfolioResources.string.state_unnamed_card) },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    entry.description.ifBlank { stringResource(CardfolioResources.string.detail_no_description) },
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(
                    Modifier.padding(top = 14.dp, bottom = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                )
                val category = entry.category.trim()
                SpecRow(stringResource(CardfolioResources.string.detail_type), cardCategoryLabel(category).ifBlank { stringResource(CardfolioResources.string.state_none) }, muted = category.isBlank())
                val provider = entry.provider.trim()
                SpecRow(stringResource(CardfolioResources.string.detail_provider), provider.ifBlank { stringResource(CardfolioResources.string.state_none) }, muted = provider.isBlank())
                SpecRow(
                    stringResource(CardfolioResources.string.detail_spend_currencies),
                    when {
                        spendCurrencyAuto -> stringResource(
                            CardfolioResources.string.detail_spend_currency_auto,
                            effectiveCurrency,
                            currencyName(effectiveCurrency),
                        )
                        supportedCurrencies.isEmpty() -> stringResource(CardfolioResources.string.state_none)
                        else -> supportedCurrencies.sorted().joinToString(" · ")
                    },
                    muted = !spendCurrencyAuto && supportedCurrencies.isEmpty(),
                )
                SpecRow(stringResource(CardfolioResources.string.detail_card_type), entry.cardKind.displayLabel())
                if (showsNetwork) SpecRow(stringResource(CardfolioResources.string.detail_network), network?.let { cardNetworkLabel(it) } ?: stringResource(CardfolioResources.string.state_none), muted = network == null)
                if (showsTier) {
                    if (assignedTiers.isEmpty()) {
                        SpecRow(stringResource(CardfolioResources.string.detail_tier), stringResource(CardfolioResources.string.state_none), muted = true)
                    } else if (assignedTiers.size == 1) {
                        // The network is already listed above; repeat it only when tiers need disambiguating.
                        val (tierNetwork, tier) = assignedTiers.single()
                        SpecRow(stringResource(CardfolioResources.string.detail_tier)) { CardTierValue(tierNetwork, tier) }
                    } else {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                stringResource(CardfolioResources.string.detail_tier),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                assignedTiers.forEach { (name, tier) ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            cardNetworkLabel(name),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        CardTierValue(name, tier)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecRow(label: String, value: String, muted: Boolean = false) {
    SpecRow(label) {
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun SpecRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.weight(1.3f), contentAlignment = Alignment.CenterEnd) { content() }
    }
}

/** Tier chip styling shared by single- and multi-network rows. */
@Composable
private fun CardTierValue(network: String, tier: String) {
    if (isPremiumCardTier(tier, listOf(network))) {
        PremiumTierBadge(cardTierLabel(network, tier))
    } else {
        Text(
            cardTierLabel(network, tier),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Metallic badge for the two most premium tiers of a card network. */
@Composable
private fun PremiumTierBadge(tier: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(Brush.linearGradient(listOf(Color(0xFFF7E9B5), Color(0xFFE4C25C), Color(0xFFC49A2E))))
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            Icons.Default.WorkspacePremium,
            contentDescription = null,
            tint = Color(0xFF3B2A05),
            modifier = Modifier.size(14.dp),
        )
        Text(
            tier,
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF3B2A05),
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
        )
    }
}
