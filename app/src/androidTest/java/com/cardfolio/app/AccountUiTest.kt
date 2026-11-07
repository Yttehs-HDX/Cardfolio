package com.cardfolio.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun createEditArchiveAndRestoreAccount() {
        val name = "Test ${System.nanoTime()}"
        compose.onNodeWithContentDescription("账户管理").performClick()
        compose.onNodeWithContentDescription("新建账户").performClick()
        compose.onNodeWithText("账户名称").performTextInput(name)
        val currency = compose.onNodeWithText("货币代码（ISO 4217）")
        currency.performTextClearance()
        currency.performTextInput("TWD")
        compose.onNodeWithText("保存").performTouchInput { doubleClick() }
        compose.waitUntil(10000) { compose.onAllNodesWithText("账户详情").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(name).assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(name).assertCountEquals(1)
        compose.onNodeWithText(name).performClick()
        compose.onNodeWithText("编辑").performClick()
        compose.onNodeWithText(name).performTextReplacement("${name} updated")
        compose.onNodeWithText("保存").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("${name} updated").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("归档账户").performClick()
        compose.onNodeWithText("确认").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("恢复账户").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("恢复账户").performClick()
        compose.onNodeWithText("确认").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("归档账户").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("删除账户").performClick()
        compose.onNodeWithText("删除", useUnmergedTree = true).performClick()
    }
}
