package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * Amount text used by the card face, keeping loading and unsupported states explicit.
 *
 * An incomplete amount keeps its real total and gains a marker ([R.string.balance_partial_amount],
 * so the punctuation and spacing stay translatable). The detail page spells the missing accounts
 * out from [CardBalance.missingAccounts].
 */
@Composable
internal fun CardBalance.amountDisplay(): String = when {
    loading -> stringResource(R.string.state_loading)
    isPartial -> stringResource(R.string.balance_partial_amount, amount!!.format())
    amount != null -> amount!!.format()
    subtotals.isNotEmpty() -> subtotals.joinToString(" · ") { it.format() }
    unavailable.isNotEmpty() -> unavailable.composedText()
    note.isNotEmpty() -> note.composedText()
    else -> stringResource(R.string.state_balance_unavailable)
}

/**
 * True when the shown amount knowingly leaves some bound accounts out of its sum. Kept pure so a
 * unit test can prove the renderer still reads [CardBalance.missingAccounts].
 */
internal val CardBalance.isPartial: Boolean
    get() = amount != null && missingAccounts.isNotEmpty()
