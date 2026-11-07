package com.cardfolio.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CardEditorSaveTest {
    @get:Rule val compose = createComposeRule()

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
