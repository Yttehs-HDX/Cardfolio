package com.shettydev.cardfolio

import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick

/** Opens the wallet overflow menu and selects an action by its visible label. */
internal fun SemanticsNodeInteractionsProvider.openWalletMenu(label: String) {
    onNodeWithContentDescription("更多操作").performClick()
    onNodeWithText(label).performClick()
}

/** Leaves the detail page and any open dialog before using wallet-level controls. */
internal fun ComposeTestRule.returnToWallet() {
    repeat(3) {
        if (onAllNodesWithTag("wallet-balance-subtitle").fetchSemanticsNodes().isNotEmpty()) return
        if (onAllNodesWithText("卡片详情").fetchSemanticsNodes().isEmpty()) return
        onNodeWithContentDescription("返回卡包").performClick()
        waitForIdle()
    }
    waitUntil(30000) { onAllNodesWithTag("wallet-balance-subtitle").fetchSemanticsNodes().isNotEmpty() }
}

/** Toggles the global balance visibility from the wallet title bar. */
internal fun ComposeTestRule.setWalletBalancesHidden(hidden: Boolean) {
    returnToWallet()
    val hiddenNow = onAllNodesWithText("余额已隐藏").fetchSemanticsNodes().isNotEmpty()
    if (hiddenNow != hidden) onNodeWithTag("wallet-balance-subtitle").performClick()
    waitUntil(30000) {
        onAllNodesWithText("余额已隐藏").fetchSemanticsNodes().isNotEmpty() == hidden
    }
}
