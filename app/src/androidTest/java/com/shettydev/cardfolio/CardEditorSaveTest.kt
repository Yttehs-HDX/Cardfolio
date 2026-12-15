package com.shettydev.cardfolio

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class CardEditorSaveTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cardWithoutImageCanBeSaved() {
        var saves = 0
        var image: String? = null
        compose.setContent { MaterialTheme { CardEditor(null, {}, save = { _, _, _, _, selected, _, _, _, _, _, _, _, _, _, _, _, _, done -> saves++; image = selected; done(true) }) } }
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
            compose.setContent { MaterialTheme { CardEditor(card, {}, save = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> saves++ }) } }
            compose.mainClock.advanceTimeBy(1000)
            compose.onNodeWithText("保存").performClick()
            compose.onNodeWithText("保存").performClick()
        } finally { compose.mainClock.autoAdvance = true }
        compose.waitForIdle()
        assertEquals(1, saves)
    }

    @Test fun overlayTogglesAreCapturedOnSave() {
        var captured: CardOverlaySettings? = null
        compose.setContent { MaterialTheme { CardEditor(null, {}, save = { _, _, _, _, _, _, _, _, _, _, overlay, _, _, _, _, _, _, done -> captured = overlay; done(true) }) } }
        compose.onNodeWithText("名称").performTextInput("卡片")
        compose.onNodeWithText("显示名称").performScrollTo().performClick()
        compose.onNodeWithText("显示金额").performScrollTo().performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle {
            assertEquals(CardOverlaySettings(showAccountName = false, showAmount = false), captured)
        }
    }

    @Test fun draggingLabelsAndResetUpdatesOverlayPositions() {
        val saves = mutableListOf<CardOverlaySettings>()
        compose.setContent { MaterialTheme { CardEditor(null, {}, save = { _, _, _, _, _, _, _, _, _, _, overlay, _, _, _, _, _, _, done -> saves += overlay; done(true) }) } }
        compose.onNodeWithText("名称").performTextInput("卡片")
        val screenWidth = compose.onRoot().fetchSemanticsNode().boundsInRoot.width
        compose.onNodeWithTag("editor-card-info-account-name", useUnmergedTree = true).performTouchInput {
            swipe(center, center + Offset(screenWidth, 0f))
        }
        compose.onNodeWithTag("editor-card-info-amount", useUnmergedTree = true).performTouchInput { swipeLeft() }
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle {
            val saved = saves.last()
            assertEquals(1f, saved.accountNameX, 0f)
            assertEquals(0f, saved.accountNameY, 0f)
            assertEquals(0f, saved.amountX, 0f)
            assertEquals(1f, saved.amountY, 0f)
        }
        compose.onNodeWithText("恢复默认位置").performScrollTo().performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(CardOverlaySettings(), saves.last()) }
    }

    @Test fun providerSuggestionAndCategoryChoiceAreCaptured() {
        var capturedProvider: String? = null
        var capturedCategory: String? = null
        compose.setContent {
            MaterialTheme {
                CardEditor(
                    null,
                    {},
                    providerSuggestions = listOf("招商银行", "中国银行"),
                    save = { _, _, provider, category, _, _, _, _, _, _, _, _, _, _, _, _, _, done ->
                        capturedProvider = provider
                        capturedCategory = category
                        done(true)
                    },
                )
            }
        }
        compose.onNodeWithText("名称").performTextInput("卡片")
        compose.onNodeWithText("提供方").performTextInput("招")
        compose.onNodeWithText("已有提供方").assertIsDisplayed()
        compose.onNodeWithText("招商银行").performClick()
        compose.onNodeWithText("信用卡").performScrollTo().performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle {
            assertEquals("招商银行", capturedProvider)
            assertEquals("信用卡", capturedCategory)
        }
    }

    @Test fun spendAndDisplayCurrencyPickersOpenFromEditor() {
        compose.setContent {
            MaterialTheme {
                CardEditor(null, {}, save = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> })
            }
        }
        compose.onNodeWithTag("editor-spend-currencies").performScrollTo().performClick()
        compose.onNodeWithText("添加其他币种代码").assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithTag("editor-display-currency").performScrollTo().performClick()
        compose.onNodeWithText("搜索或输入 ISO 4217 代码").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
    }

    @Test fun spendCurrencyStaysAvailableOnAccountOnlyCards() {
        compose.setContent {
            MaterialTheme {
                CardEditor(null, {}, save = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> })
            }
        }
        // PAYMENT -> BOTH -> ACCOUNT, so the card is no longer a pure payment card.
        compose.onNodeWithText("账户卡").performScrollTo().performClick()
        compose.onNodeWithText("消费卡").performScrollTo().performClick()
        compose.onNodeWithTag("editor-spend-currencies").performScrollTo().assertIsDisplayed()
    }

    @Test fun metadataAndOverlayStyleAreCaptured() {
        var capturedKind: CardKind? = null
        var capturedNetwork: String? = null
        var capturedTiers: Map<String, String>? = null
        var capturedOverlay: CardOverlaySettings? = null
        compose.setContent {
            MaterialTheme {
                CardEditor(null, {}, save = { _, _, _, _, _, _, _, _, _, _, overlay, kind, network, tiers, _, _, _, done ->
                    capturedOverlay = overlay
                    capturedKind = kind
                    capturedNetwork = network
                    capturedTiers = tiers
                    done(true)
                })
            }
        }
        compose.onNodeWithText("名称").performTextInput("Custom")
        compose.onNodeWithText("账户卡").performScrollTo().performClick()
        compose.onNodeWithText("Visa").performScrollTo().performClick()
        compose.onNodeWithTag("tier-chip-Visa-Signature").performScrollTo().performClick()
        compose.onNodeWithText("金色").performScrollTo().performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle {
            assertEquals(CardKind.BOTH, capturedKind)
            assertEquals("Visa", capturedNetwork)
            assertEquals(mapOf("Visa" to "Signature"), capturedTiers)
            assertEquals(0xFFFFD54FL, capturedOverlay?.textColor)
        }
    }
}
