package com.shettydev.cardfolio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CardMetadataFieldsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun eachNetworkKeepsItsOwnTier() {
        var saved = emptyMap<String, String>()
        compose.setContent {
            MaterialTheme {
                var kind by remember { mutableStateOf(CardKind.PAYMENT) }
                var network by remember { mutableStateOf("Mastercard, Visa") }
                var tiers by remember { mutableStateOf(emptyMap<String, String>()) }
                saved = tiers
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CardMetadataFields(
                        kind = kind,
                        network = network,
                        networkTiers = tiers,
                        onKindChange = { kind = it },
                        onNetworkChange = { network = it },
                        onNetworkTiersChange = { tiers = it },
                    )
                }
            }
        }
        compose.onNodeWithTag("tier-chip-Mastercard-World").performScrollTo().performClick()
        compose.onNodeWithTag("tier-chip-Visa-Signature").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(mapOf("Mastercard" to "World", "Visa" to "Signature"), saved)
        }
    }

    @Test fun deselectingNetworkDropsItsTier() {
        var saved = emptyMap<String, String>()
        compose.setContent {
            MaterialTheme {
                var kind by remember { mutableStateOf(CardKind.PAYMENT) }
                var network by remember { mutableStateOf("Mastercard, Visa") }
                var tiers by remember { mutableStateOf(mapOf("Mastercard" to "World", "Visa" to "Signature")) }
                saved = tiers
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CardMetadataFields(
                        kind = kind,
                        network = network,
                        networkTiers = tiers,
                        onKindChange = { kind = it },
                        onNetworkChange = { network = it },
                        onNetworkTiersChange = { tiers = it },
                    )
                }
            }
        }
        compose.onAllNodesWithText("Mastercard").onFirst().performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(mapOf("Visa" to "Signature"), saved)
        }
    }
}
