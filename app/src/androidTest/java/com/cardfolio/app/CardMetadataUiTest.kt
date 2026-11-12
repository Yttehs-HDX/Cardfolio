package com.cardfolio.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.*
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class CardMetadataUiTest {
    @get:Rule val compose = createComposeRule()

    private fun dialog(entry: WalletEntry, onSave: (CardKind, String?, String?) -> Unit) {
        compose.setContent {
            MaterialTheme {
                CardMetadataDialog(entry, onDismiss = {}, onSave = onSave)
            }
        }
    }

    @Test fun savesTierForDualUseCard() {
        var saved: Triple<CardKind, String?, String?>? = null
        dialog(WalletEntry("card", "face", "Everyday card", "", "", CardKind.PAYMENT, null)) { kind, network, tier ->
            saved = Triple(kind, network, tier)
        }
        compose.onNodeWithText("账户卡").performClick()
        compose.onNodeWithText("Visa").performClick()
        compose.onNodeWithText("Platinum").performScrollTo().performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(Triple(CardKind.BOTH, "Visa", "Platinum"), saved) }
    }

    @Test fun tierMenuAppearsOnlyAfterATieredNetworkIsSelected() {
        var saved: Triple<CardKind, String?, String?>? = null
        dialog(WalletEntry("card", "face", "Card", "", "", CardKind.PAYMENT, null)) { kind, network, tier ->
            saved = Triple(kind, network, tier)
        }
        compose.onNodeWithText("卡片等级（可选）").assertDoesNotExist()
        compose.onAllNodesWithText("Mastercard").onFirst().performScrollTo().performClick()
        compose.onNodeWithText("卡片等级（可选）").assertIsDisplayed()
        compose.onNodeWithText("World").performScrollTo().performClick()
        compose.onAllNodesWithText("Mastercard").onFirst().performClick()
        compose.onNodeWithText("银联").performScrollTo().performClick()
        compose.onNodeWithText("World").assertDoesNotExist()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(Triple(CardKind.PAYMENT, "银联", null), saved) }
    }

    @Test fun tierIsDroppedWhenPaymentRoleIsRemoved() {
        var saved: Triple<CardKind, String?, String?>? = null
        dialog(WalletEntry("card", "face", "Card", "", "", CardKind.PAYMENT, "Mastercard", "World")) { kind, network, tier ->
            saved = Triple(kind, network, tier)
        }
        compose.onNodeWithText("交通卡").performClick()
        compose.onNodeWithText("消费卡").performClick()
        compose.onNodeWithText("卡片等级（可选）").assertDoesNotExist()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(Triple(CardKind.TRANSIT, "Mastercard", null), saved) }
    }

    @Test fun transitCardCanReplacePaymentRole() {
        var saved: Triple<CardKind, String?, String?>? = null
        dialog(WalletEntry("card", "face", "Transit card", "", "", CardKind.PAYMENT, null)) { kind, network, tier ->
            saved = Triple(kind, network, tier)
        }
        compose.onNodeWithText("交通卡").performClick()
        compose.onNodeWithText("消费卡").performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(Triple(CardKind.TRANSIT, null, null), saved) }
    }

    @Test fun lastRoleCannotBeDeselected() {
        var saved: Triple<CardKind, String?, String?>? = null
        dialog(WalletEntry("card", "face", "Transit card", "", "", CardKind.TRANSIT, null)) { kind, network, tier ->
            saved = Triple(kind, network, tier)
        }
        compose.onNodeWithText("交通卡").performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(Triple(CardKind.TRANSIT, null, null), saved) }
    }

    @Test fun accountCardClearsHiddenNetworkAndTier() {
        var saved: Triple<CardKind, String?, String?>? = null
        dialog(WalletEntry("card", "face", "Account card", "", "", CardKind.ACCOUNT, "Visa", "Platinum")) { kind, network, tier ->
            saved = Triple(kind, network, tier)
        }
        compose.onNodeWithText("卡组织（可选）").assertDoesNotExist()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle {
            assertEquals(Triple(CardKind.ACCOUNT, null, null), saved)
            assertNull(saved?.second)
            assertNull(saved?.third)
        }
    }
}
