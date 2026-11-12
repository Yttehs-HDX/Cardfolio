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

    @Test fun savesNetworkForDualUseCard() {
        var saved: Pair<CardKind, String?>? = null
        compose.setContent {
            MaterialTheme {
                CardMetadataDialog(
                    WalletEntry("card", "face", "Everyday card", "", "", CardKind.PAYMENT, null),
                    onDismiss = {},
                    onSave = { kind, network -> saved = kind to network },
                )
            }
        }
        compose.onNodeWithText("账户卡").performClick()
        compose.onNodeWithText("Visa").performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(CardKind.BOTH to "Visa", saved) }
    }

    @Test fun transitCardCanReplacePaymentRole() {
        var saved: Pair<CardKind, String?>? = null
        compose.setContent {
            MaterialTheme {
                CardMetadataDialog(
                    WalletEntry("card", "face", "Transit card", "", "", CardKind.PAYMENT, null),
                    onDismiss = {},
                    onSave = { kind, network -> saved = kind to network },
                )
            }
        }
        compose.onNodeWithText("交通卡").performClick()
        compose.onNodeWithText("消费卡").performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(CardKind.TRANSIT to null, saved) }
    }

    @Test fun lastRoleCannotBeDeselected() {
        var saved: Pair<CardKind, String?>? = null
        compose.setContent {
            MaterialTheme {
                CardMetadataDialog(
                    WalletEntry("card", "face", "Transit card", "", "", CardKind.TRANSIT, null),
                    onDismiss = {},
                    onSave = { kind, network -> saved = kind to network },
                )
            }
        }
        compose.onNodeWithText("交通卡").performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(CardKind.TRANSIT to null, saved) }
    }

    @Test fun accountCardClearsHiddenNetwork() {
        var saved: Pair<CardKind, String?>? = null
        compose.setContent {
            MaterialTheme {
                CardMetadataDialog(
                    WalletEntry("card", "face", "Account card", "", "", CardKind.ACCOUNT, "Visa"),
                    onDismiss = {},
                    onSave = { kind, network -> saved = kind to network },
                )
            }
        }
        compose.onNodeWithText("卡组织（可选）").assertDoesNotExist()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle {
            assertEquals(CardKind.ACCOUNT to null, saved)
            assertNull(saved?.second)
        }
    }
}
