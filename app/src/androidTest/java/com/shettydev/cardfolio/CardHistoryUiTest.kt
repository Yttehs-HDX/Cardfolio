package com.shettydev.cardfolio

import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CardHistoryUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun compactOfflineRefreshDoesNotFlipTheCard() {
        val card = DisplayCard(WalletEntry("entry", "face", "旅行卡", "", ""), CardFace("face", ""))
        val end = LocalDate(2026, 1, 31)
        val request = HistoryRequest.create("entry", "c", listOf("a"), emptyList(), HistoryRange.MONTH, end)
        val points = listOf(HistoryPoint(request.startDate, "12".toBigDecimal()), HistoryPoint(end, "25".toBigDecimal()))
        val series = HistorySeries("remote:USD", "USD", 1, points, 0, false, null, setOf(HistorySource.REMOTE))
        val state = CardHistoryUiState.Ready("entry", CardHistory(request, listOf(series), 1769832000000L), HistoryReadStatus.OFFLINE)
        var flips = 0
        var refreshes = 0
        compose.setContent {
            MaterialTheme {
                CardFaceView(card, Modifier.width(280.dp), flipped = true, history = state,
                    onFlipChange = { flips++ }, onHistoryRetry = { refreshes++ })
            }
        }
        compose.onNodeWithText("缓存", substring = true, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("刷新").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, refreshes)
            assertEquals(0, flips)
        }
    }
}
