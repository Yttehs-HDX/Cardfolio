package com.cardfolio.app

import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick

/** Opens the wallet overflow menu and selects an action by its visible label. */
internal fun SemanticsNodeInteractionsProvider.openWalletMenu(label: String) {
    onNodeWithContentDescription("更多操作").performClick()
    onNodeWithText(label).performClick()
}
