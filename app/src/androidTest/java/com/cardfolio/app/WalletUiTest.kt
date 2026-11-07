package com.cardfolio.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WalletUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun opensEditorFromEmptyWallet() {
        compose.onNodeWithText("添加卡片", useUnmergedTree = true).performClick()
        compose.onNodeWithText("选择图片").assertIsDisplayed()
        compose.onNodeWithText("名称").assertIsDisplayed()
    }
}
