package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
    val category = if (card.entry.category.isBlank()) stringResource(R.string.accessibility_unset_category) else cardCategoryLabel(card.entry.category)
    val provider = card.entry.provider.trim().takeIf { it.isNotEmpty() }
        ?.let { stringResource(R.string.accessibility_provider, it) }
        .orEmpty()
    val connections = bindingCount?.let { pluralStringResource(R.plurals.connections_count, it, it) }
        ?: stringResource(R.string.accessibility_connections_unavailable)
    val description = stringResource(R.string.accessibility_card, card.entry.name, provider, category, profileName, connections)
    val balanceState = when {
        balanceHidden || !card.showBalance -> stringResource(R.string.state_balance_hidden)
        // The face shows the amount plus a translation-only marker; a screen reader needs the
        // meaning, since the dagger is not spoken.
        balance?.isPartial == true -> listOf(
            stringResource(R.string.accessibility_balance_visible),
            stringResource(R.string.balance_partial_unavailable_total),
        ).joinToString(" · ")
        else -> stringResource(R.string.accessibility_balance_visible)
    }
    val openLabel = stringResource(R.string.accessibility_open_card)
    return semantics(mergeDescendants = true) {
        contentDescription = description
        stateDescription = balanceState
        onClick(label = openLabel) { open(); true }
    }
}
