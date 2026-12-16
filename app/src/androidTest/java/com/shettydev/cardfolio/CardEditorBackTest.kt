package com.shettydev.cardfolio

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CardEditorBackTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dirtyDraftRequiresConfirmationBeforeClosing() {
        var closed = false
        compose.setContent { MaterialTheme { CardEditor(null, { closed = true }) { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, done -> done(false) } } }
        compose.onNodeWithText("名称").performTextInput("未保存的草稿")
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("放弃未保存的更改？").assertIsDisplayed()
        compose.onNodeWithText("继续编辑").performClick()
        compose.runOnIdle { assertFalse(closed) }
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("放弃更改").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun jumpsBetweenSectionsKeepTheDraft() {
        compose.setContent { MaterialTheme { CardEditor(null, {}) { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, done -> done(false) } } }
        compose.onNodeWithText("名称").performTextInput("旅行卡")
        fun jump(title: String) {
            compose.onNodeWithContentDescription("更多操作").performClick()
            compose.onNode(hasText(title) and hasClickAction()).performClick()
        }
        jump("卡面账户信息")
        compose.onNodeWithText("显示金额").assertIsDisplayed()
        jump("卡面预览")
        compose.onNodeWithText("选择图片").assertIsDisplayed()
        jump("基本信息")
        compose.onNode(hasSetTextAction() and hasText("旅行卡")).assertIsDisplayed()
    }

    @Test fun unchangedDraftClosesWithoutPrompt() {
        var closed = false
        compose.setContent { MaterialTheme { CardEditor(null, { closed = true }) { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, done -> done(false) } } }
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }
}
