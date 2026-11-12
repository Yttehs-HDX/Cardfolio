package com.cardfolio.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CardBalanceInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tappingCardAmountTogglesVisibility() {
        var toggled = false
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(320.dp, 200.dp)) {
                    CardInfoOverlay(
                        accountName = "Card",
                        amountText = "1,234.56",
                        statusText = "现金余额",
                        archived = false,
                        settings = CardOverlaySettings(),
                        textColor = Color.Black,
                        shadow = false,
                        onAmountClick = { toggled = true },
                    )
                }
            }
        }
        compose.onNodeWithTag("card-info-amount", useUnmergedTree = true).performClick()
        compose.runOnIdle { assertTrue(toggled) }
    }

    @Test fun cardAmountTapDoesNotOpenCardDetail() {
        var toggled = false
        var opened = false
        val card = DisplayCard(WalletEntry("id", "face", "Card", "", ""), CardFace("face", ""))
        compose.setContent {
            MaterialTheme {
                CardFaceView(
                    card,
                    Modifier.fillMaxWidth().clickable { opened = true },
                    balance = CardBalance("Card", com.cardfolio.app.finance.Money.parse("12.34", "USD"), false),
                    onBalanceClick = { toggled = true },
                )
            }
        }
        compose.onNodeWithTag("card-info-amount", useUnmergedTree = true).performClick()
        compose.runOnIdle {
            assertTrue(toggled)
            org.junit.Assert.assertFalse(opened)
        }
    }

    @Test fun technicalLabelsAreOnlyShownInExpandedDetail() {
        val card = DisplayCard(WalletEntry("id", "face", "Card", "", ""), CardFace("face", ""))
        val balance = CardBalance("Card", com.cardfolio.app.finance.Money.parse("12.34", "USD"), false, label = "3 个账户 · 现金余额")
        compose.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column {
                    CardFaceView(card, Modifier.fillMaxWidth(), expanded = false, balance = balance)
                    CardFaceView(card, Modifier.fillMaxWidth(), expanded = true, balance = balance)
                }
            }
        }
        compose.onAllNodesWithText("3 个账户 · 现金余额").assertCountEquals(1)
    }
}
