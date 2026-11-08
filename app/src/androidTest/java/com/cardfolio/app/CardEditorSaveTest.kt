package com.cardfolio.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class CardEditorSaveTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cardWithoutImageCanBeSaved() {
        var saves = 0
        var image: android.net.Uri? = null
        compose.setContent { MaterialTheme { CardEditor(null, {}, save = { _, _, _, selected, _, _, _, _, done -> saves++; image = selected; done(true) }) } }
        compose.onNodeWithText("未选择图片，将使用预设卡面").assertIsDisplayed()
        compose.onNodeWithText("名称").performTextInput("预设卡")
        compose.onNodeWithText("保存").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, saves); assertNull(image) }
    }

    @Test fun saveIsNotReenteredWhilePending() {
        val card = DisplayCard(WalletEntry("entry", "face", "Card", "", ""), CardFace("face", "/missing"))
        var saves = 0
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent { MaterialTheme { CardEditor(card, {}, save = { _, _, _, _, _, _, _, _, _ -> saves++ }) } }
            compose.mainClock.advanceTimeBy(1000)
            compose.onNodeWithText("保存").performClick()
            compose.onNodeWithText("保存").performClick()
        } finally { compose.mainClock.autoAdvance = true }
        compose.waitForIdle()
        assertEquals(1, saves)
    }
}
