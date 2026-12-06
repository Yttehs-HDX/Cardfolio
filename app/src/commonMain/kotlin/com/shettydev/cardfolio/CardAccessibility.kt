package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/** Semantics for opening a card and describing its balance state. */
@Composable
internal fun Modifier.cardAccessibility(
    card: DisplayCard,
    profileName: String,
    bindingCount: Int?,
    balanceHidden: Boolean,
    open: () -> Unit,
    balance: CardBalance? = null,
): Modifier {
    val category = if (card.entry.category.isBlank()) stringResource(CardfolioResources.string.accessibility_unset_category) else cardCategoryLabel(card.entry.category)
    val provider = card.entry.provider.trim().takeIf { it.isNotEmpty() }
        ?.let { stringResource(CardfolioResources.string.accessibility_provider, it) }
        .orEmpty()
    val connections = bindingCount?.let { pluralStringResource(CardfolioResources.plurals.connections_count, it, it) }
        ?: stringResource(CardfolioResources.string.accessibility_connections_unavailable)
    val description = stringResource(CardfolioResources.string.accessibility_card, card.entry.name, provider, category, profileName, connections)
    val balanceState = when {
        balanceHidden || !card.face.overlay.showAmount -> stringResource(CardfolioResources.string.state_balance_hidden)
        balance == null -> stringResource(CardfolioResources.string.state_balance_unavailable)
        // The face shows the amount plus a translation-only marker; a screen reader needs the
        // meaning, since the dagger is not spoken.
        balance?.isPartial == true -> listOf(
            stringResource(CardfolioResources.string.accessibility_balance_visible),
            stringResource(CardfolioResources.string.balance_partial_unavailable_total),
        ).joinToString(" · ")
        else -> stringResource(CardfolioResources.string.accessibility_balance_visible)
    }
    val openLabel = stringResource(CardfolioResources.string.accessibility_open_card)
    return semantics(mergeDescendants = true) {
        contentDescription = description
        stateDescription = balanceState
        onClick(label = openLabel) { open(); true }
    }
}
