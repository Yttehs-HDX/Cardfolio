package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import com.shettydev.cardfolio.finance.Money

/**
 * Amount text used by the card face, keeping loading and unsupported states explicit.
 *
 * An incomplete amount keeps its real total and gains a marker ([CardfolioResources.string.balance_partial_amount],
 * so the punctuation and spacing stay translatable). The detail page spells the missing accounts
 * out from [CardBalance.missingAccounts].
 */
@Composable
internal fun CardBalance.amountDisplay(): String = when {
    loading -> stringResource(CardfolioResources.string.state_loading)
    isPartial -> stringResource(CardfolioResources.string.balance_partial_amount, amount!!.format())
    amount != null -> amount!!.format()
    // The face is a fixed ID-1 shape with no room for a growing list. Two currencies still fit
    // on one line; more than that becomes a count, because a joined string overflows the card and
    // paints over the artwork. The detail page keeps the exact per-currency subtotals.
    faceShowsCurrencyList(subtotals) -> subtotals.joinToString(" · ") { it.format() }
    subtotals.isNotEmpty() -> stringResource(CardfolioResources.string.balance_multi_currency_count, subtotals.size)
    unavailable.isNotEmpty() -> unavailable.composedText()
    note.isNotEmpty() -> note.composedText()
    else -> stringResource(CardfolioResources.string.state_balance_unavailable)
}

/**
 * Whether the fixed-size card face can print one subtotal per currency. Past two currencies the
 * joined string is wider than the card and paints over the artwork, so the face shows a count
 * instead. Pure so the width rule is testable without a Compose runtime.
 */
internal fun faceShowsCurrencyList(subtotals: List<Money>): Boolean = subtotals.size in 1..2

/**
 * True when the shown amount knowingly leaves some bound accounts out of its sum. Kept pure so a
 * unit test can prove the renderer still reads [CardBalance.missingAccounts].
 */
internal val CardBalance.isPartial: Boolean
    get() = amount != null && missingAccounts.isNotEmpty()
