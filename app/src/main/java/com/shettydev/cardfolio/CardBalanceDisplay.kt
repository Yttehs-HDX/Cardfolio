package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** Amount text used by the card face, keeping loading and unsupported states explicit. */
@Composable
internal fun CardBalance.amountDisplay(): String = when {
    loading -> stringResource(R.string.state_loading)
    amount != null -> amount!!.format()
    subtotals.isNotEmpty() -> subtotals.joinToString(" · ") { it.format() }
    unavailable.isNotEmpty() -> unavailable.composedText()
    note.isNotEmpty() -> note.composedText()
    else -> stringResource(R.string.state_balance_unavailable)
}
