package com.shettydev.cardfolio

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class LedgerUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun snapshotAndIncomeAreSavedAndListed() {
        val name = "Ledger ${System.nanoTime()}"
        compose.openWalletMenu("设置")
        compose.onNodeWithText("账户管理").performClick()
        compose.onNodeWithContentDescription("新建账户").performClick()
        compose.onNodeWithText("账户名称").performTextInput(name)
        compose.onNodeWithText("货币代码（ISO 4217）").performTextClearance()
        compose.onNodeWithText("货币代码（ISO 4217）").performTextInput("TWD")
        compose.onNodeWithText("保存").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("余额与历史").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("余额与历史").performClick()
        compose.onNodeWithText("设置余额").performClick()
        compose.onNodeWithText("金额（TWD）").performTextInput("100")
        compose.onNodeWithText("保存").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("历史记录").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("收入").performClick()
        compose.onNodeWithText("金额（TWD）").performTextInput("50")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("50").assertExists()
        compose.onNodeWithText("保存").performTouchInput { doubleClick() }
        val income = hasText("收入 ·", substring = true)
        val history = compose.onNodeWithTag("ledger-list")
        fun showHistory() {
            compose.waitUntil(10000) {
                compose.onAllNodesWithText("保存").fetchSemanticsNodes().isEmpty() &&
                    compose.onAllNodesWithTag("ledger-list").fetchSemanticsNodes().isNotEmpty()
            }
            history.performScrollToNode(income)
        }
        showHistory()
        compose.onAllNodes(income).assertCountEquals(1)
        compose.onNodeWithTag("ledger-list").performScrollToNode(hasText("余额快照 ·", substring = true))
        compose.onNode(hasText("余额快照 ·", substring = true)).assertExists()
        compose.activityRule.scenario.recreate()
        showHistory()
        compose.onAllNodesWithText("编辑")[0].performScrollTo().performClick()
        compose.onNodeWithText("金额（TWD）").performTextReplacement("75")
        compose.onNodeWithText("保存").performClick()
        showHistory()
        compose.waitUntil(10000) { compose.onAllNodes(income and hasText("75", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("撤销")[0].performScrollTo().performClick()
        compose.onNodeWithText("确认撤销").performClick()
        compose.waitUntil(10000) { compose.onAllNodes(hasText("已撤销", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("删除账户").performScrollTo().performClick()
        compose.onNodeWithText("删除", useUnmergedTree = true).performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("账户").fetchSemanticsNodes().isNotEmpty() }
    }
}
