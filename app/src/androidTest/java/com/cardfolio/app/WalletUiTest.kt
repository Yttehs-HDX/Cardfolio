package com.cardfolio.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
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

    @Test fun backFromEditorReturnsToWallet() {
        compose.onNodeWithContentDescription("添加卡片").performClick()
        compose.onNodeWithText("选择图片").assertIsDisplayed()
        Espresso.pressBack()
        compose.onNodeWithText("Stack").assertIsDisplayed()
        compose.onNodeWithText("选择图片").assertDoesNotExist()
    }
}
