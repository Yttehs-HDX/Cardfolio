package com.shettydev.cardfolio

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Rule
import org.junit.Test

class CardPresetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cardWithoutImageRendersPresetFace() {
        val card = DisplayCard(WalletEntry("entry", "face", "预设卡", "", ""), CardFace("face", ""))
        compose.setContent { MaterialTheme { CardFaceView(card, Modifier.fillMaxWidth()) } }
        compose.onNodeWithContentDescription("预设卡").assertIsDisplayed()
    }
}
