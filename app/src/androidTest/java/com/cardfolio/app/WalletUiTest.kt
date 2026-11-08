package com.cardfolio.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WalletUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun opensEditorFromEmptyWallet() {
        compose.onNodeWithContentDescription("添加卡片").performClick()
        compose.onNodeWithText("选择图片").assertIsDisplayed()
        compose.onNodeWithText("名称").assertIsDisplayed()
    }

    @Test fun savesCardWithoutImage() {
        compose.onNodeWithContentDescription("添加卡片").performClick()
        compose.onNodeWithText("名称").performTextInput("预设卡")
        compose.onNodeWithText("保存").performClick()
        compose.waitUntil(10000) {
            compose.onAllNodesWithContentDescription("预设卡", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("预设卡", substring = true).assertIsDisplayed()
    }

    @Test fun backFromEditorReturnsToWallet() {
        compose.onNodeWithContentDescription("添加卡片").performClick()
        compose.onNodeWithText("选择图片").assertIsDisplayed()
        Espresso.pressBack()
        compose.onNodeWithText("Stack").assertIsDisplayed()
        compose.onNodeWithText("选择图片").assertDoesNotExist()
    }
}
