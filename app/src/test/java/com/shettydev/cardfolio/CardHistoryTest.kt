package com.shettydev.cardfolio

import com.shettydev.cardfolio.wealthfolio.RemoteAccountHistory
import com.shettydev.cardfolio.wealthfolio.RemoteValuationPoint
import com.shettydev.cardfolio.wealthfolio.RemoteValueStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate

class CardHistoryTest {
    private val today = LocalDate.of(2026, 1, 31)
    private val year = HistoryRequest.create("card", "connection", listOf("a", "b"), HistoryRange.YEAR, today)

    private fun point(date: String, value: String, status: RemoteValueStatus = RemoteValueStatus.COMPLETE) =
        RemoteValuationPoint(LocalDate.parse(date), BigDecimal(value), status, "2026-02-01T00:00:00Z")

    private fun history(id: String, currency: String, vararg points: RemoteValuationPoint) =
        RemoteAccountHistory(id, currency, points.toList())

    @Test fun sameCurrencyAccountsSumEveryDateWithAnyCompleteValuation() {
        val result = aggregateCardHistory(
            listOf(
                history("a", "USD", point("2026-01-01", "100"), point("2026-01-02", "110")),
                history("b", "USD", point("2026-01-02", "50"), point("2026-01-03", "60")),
            ),
            year,
            42L,
        )
        val series = result.series.single()
        assertEquals("USD", series.currency)
        assertEquals(2, series.accountCount)
        assertTrue(series.aggregated)
        assertEquals(
            listOf(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"), LocalDate.parse("2026-01-03")),
            series.points.map { it.date },
        )
        assertEquals(listOf(BigDecimal("100"), BigDecimal("160"), BigDecimal("60")), series.points.map { it.total })
        assertEquals(2, series.skippedDates)
        assertEquals(42L, result.fetchedAt)
    }

    @Test fun sparseAccountDoesNotCollapseTheOtherAccountsCurve() {
        val result = aggregateCardHistory(
            listOf(
                history(
                    "a", "CNY",
                    point("2026-01-01", "100"),
                    point("2026-01-02", "110"),
                    point("2026-01-03", "120"),
                ),
                history("b", "CNY", point("2026-01-03", "5")),
            ),
            year,
            7L,
        )
        val series = result.series.single()
        assertEquals(2, series.accountCount)
        assertEquals(3, series.points.size)
        assertEquals(listOf(BigDecimal("100"), BigDecimal("110"), BigDecimal("125")), series.points.map { it.total })
        assertEquals(2, series.skippedDates)
    }

    @Test fun differentCurrenciesAreNeverAddedTogether() {
        val result = aggregateCardHistory(
            listOf(
                history("a", "USD", point("2026-01-02", "100")),
                history("b", "EUR", point("2026-01-02", "90")),
            ),
            year,
            1L,
        )
        assertEquals(listOf("EUR", "USD"), result.series.map { it.currency })
        assertEquals(BigDecimal("90"), result.series.first { it.currency == "EUR" }.points.single().total)
        assertEquals(BigDecimal("100"), result.series.first { it.currency == "USD" }.points.single().total)
        assertTrue(result.series.none { it.aggregated })
    }

    @Test fun partialAndUnavailableValuationsAreSkippedNotZeroFilled() {
        val result = aggregateCardHistory(
            listOf(history(
                "a", "USD",
                point("2026-01-01", "100"),
                point("2026-01-02", "999", RemoteValueStatus.PARTIAL),
                point("2026-01-03", "0", RemoteValueStatus.UNAVAILABLE),
                point("2026-01-04", "120"),
            )),
            year,
            1L,
        )
        val series = result.series.single()
        assertEquals(listOf(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-04")), series.points.map { it.date })
        assertEquals(listOf(BigDecimal("100"), BigDecimal("120")), series.points.map { it.total })
        assertEquals(2, series.skippedDates)
    }

    @Test fun duplicateAccountHistoryIsRejected() {
        try {
            aggregateCardHistory(
                listOf(
                    history("a", "USD", point("2026-01-01", "1")),
                    history("a", "USD", point("2026-01-01", "2")),
                ),
                year,
                1L,
            )
            fail("expected duplicate rejection")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun emptyUpstreamDataProducesNoSeries() {
        val result = aggregateCardHistory(emptyList(), year, 1L)
        assertTrue(result.series.isEmpty())
    }

    @Test fun duplicateBoundAccountIdsCountOnceAndCacheKeyIsIsolated() {
        val request = HistoryRequest.create("card", "connection", listOf("b", "a", "a"), HistoryRange.MONTH, today)
        assertEquals(listOf("a", "b"), request.accountIds)
        val otherConnection = request.copy(connectionId = "other")
        val otherRange = HistoryRequest.create("card", "connection", listOf("a", "b"), HistoryRange.YEAR, today)
        assertTrue(request.cacheKey != otherConnection.cacheKey)
        assertTrue(request.cacheKey != otherRange.cacheKey)
    }

    @Test fun dayRangeIncludesYesterdayAsBaselineAndWeekUsesInclusiveWindow() {
        val day = HistoryRequest.create("card", "connection", listOf("a"), HistoryRange.DAY, today)
        assertEquals(LocalDate.parse("2026-01-30"), day.startDate)
        assertEquals(today, day.endDate)
        val week = HistoryRequest.create("card", "connection", listOf("a"), HistoryRange.WEEK, today)
        assertEquals(LocalDate.parse("2026-01-25"), week.startDate)
        assertEquals(today, week.endDate)
    }

    @Test fun changeFractionIsRelativeToAbsoluteStartAndHandlesZero() {
        assertEquals(0, BigDecimal("0.25").compareTo(requireNotNull(historyChangeFraction(BigDecimal("100"), BigDecimal("125")))))
        assertEquals(0, BigDecimal("-0.25").compareTo(requireNotNull(historyChangeFraction(BigDecimal("100"), BigDecimal("75")))))
        assertEquals(0, BigDecimal("0.5").compareTo(requireNotNull(historyChangeFraction(BigDecimal("-100"), BigDecimal("-50")))))
        assertNull(historyChangeFraction(BigDecimal.ZERO, BigDecimal("10")))
    }

    @Test fun requestedRangeSurvivesLoadingAndError() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val gate = CompletableDeferred<List<RemoteAccountHistory>>()
            val controller = CardHistoryController(scope, loader = { gate.await() }, clock = { 1L }, today = { today })
            controller.show(HistoryRequest.create("card", "connection", listOf("a"), HistoryRange.WEEK, today))
            assertEquals(HistoryRange.WEEK, controller.state.value.range)
            controller.changeRange(HistoryRange.DAY)
            assertEquals(HistoryRange.DAY, controller.state.value.range)
            gate.completeExceptionally(IOException("offline"))
            val error = controller.state.value as CardHistoryUiState.Error
            assertEquals(HistoryRange.DAY, error.range)
        } finally {
            scope.cancel()
        }
    }

    @Test fun eligibilityMarksManualMcpCardAndUnsupportedAccounts() {
        val account = mapOf("a" to HistoryAccount("a", "USD", "CASH"))
        assertEquals(HistorySupport.MANUAL, historySupport(false, "REST", setOf("a"), account))
        assertEquals(HistorySupport.NO_CONNECTION, historySupport(true, null, setOf("a"), account))
        assertEquals(HistorySupport.UNBOUND, historySupport(true, "REST", emptySet(), account))
        assertEquals(HistorySupport.MCP, historySupport(true, "MCP", setOf("a"), account))
        assertEquals(HistorySupport.MISSING_ACCOUNT, historySupport(true, "REST", setOf("missing"), account))
        assertEquals(
            HistorySupport.CREDIT_CARD,
            historySupport(true, "REST", setOf("card"), mapOf("card" to HistoryAccount("card", "USD", "CREDIT_CARD"))),
        )
        assertEquals(
            HistorySupport.UNSUPPORTED_ACCOUNT,
            historySupport(true, "REST", setOf("loan"), mapOf("loan" to HistoryAccount("loan", "USD", "LOAN"))),
        )
        assertEquals(HistorySupport.SUPPORTED, historySupport(true, "REST", setOf("a", "b"), account + ("b" to HistoryAccount("b", "EUR", "SECURITIES"))))
        assertEquals(R.string.history_message_manual, historySupportMessageRes(HistorySupport.MANUAL))
        assertEquals(R.string.history_message_mcp, historySupportMessageRes(HistorySupport.MCP))
        assertEquals(0, historySupportMessageRes(HistorySupport.SUPPORTED))
    }

    @Test fun controllerCachesSuccessfulFlipAndDoesNotReload() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            var calls = 0
            val controller = CardHistoryController(scope, loader = {
                calls++
                listOf(history("a", "USD", point("2026-01-01", "10")))
            }, clock = { 7L }, today = { today })
            val request = HistoryRequest.create("card", "connection", listOf("a"), HistoryRange.MONTH, today)
            controller.show(request)
            val first = controller.state.value as CardHistoryUiState.Ready
            controller.show(request)
            val second = controller.state.value as CardHistoryUiState.Ready
            assertEquals(1, calls)
            assertTrue(second.fromCache)
            assertEquals(first.history.fetchedAt, second.history.fetchedAt)
        } finally {
            scope.cancel()
        }
    }

    @Test fun controllerDiscardsLateResultFromPreviousConnection() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val old = CompletableDeferred<List<RemoteAccountHistory>>()
            val calls = mutableListOf<HistoryRequest>()
            val controller = CardHistoryController(scope, loader = { request ->
                calls += request
                if (request.connectionId == "old") old.await()
                else listOf(history("a", "USD", point("2026-01-01", "2")))
            }, clock = { 1L }, today = { today })
            controller.show(HistoryRequest.create("card", "old", listOf("a"), HistoryRange.MONTH, today))
            assertTrue(controller.state.value is CardHistoryUiState.Loading)
            controller.show(HistoryRequest.create("card", "new", listOf("a"), HistoryRange.MONTH, today))
            old.complete(listOf(history("a", "USD", point("2026-01-01", "1"))))
            val state = controller.state.value as CardHistoryUiState.Ready
            assertEquals("new", state.history.request.connectionId)
            assertEquals(BigDecimal("2"), state.history.series.single().points.single().total)
            assertEquals(2, calls.size)
        } finally {
            scope.cancel()
        }
    }

    @Test fun controllerReportsFailureAndRetryUsesFreshRequest() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            var fail = true
            var calls = 0
            val controller = CardHistoryController(scope, loader = {
                calls++
                if (fail) {
                    fail = false
                    throw IOException("offline")
                }
                listOf(history("a", "USD", point("2026-01-01", "3")))
            }, clock = { 1L }, today = { today })
            val request = HistoryRequest.create("card", "connection", listOf("a"), HistoryRange.MONTH, today)
            controller.show(request)
            val error = controller.state.value as CardHistoryUiState.Error
            assertEquals(TextRef.Raw("offline"), error.message)
            controller.retry()
            val ready = controller.state.value as CardHistoryUiState.Ready
            assertEquals(2, calls)
            assertEquals(BigDecimal("3"), ready.history.series.single().points.single().total)
        } finally {
            scope.cancel()
        }
    }

    @Test fun controllerRangeChangeUsesNewInclusiveWindow() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val requests = mutableListOf<HistoryRequest>()
            val controller = CardHistoryController(scope, loader = { request ->
                requests += request
                emptyList()
            }, clock = { 1L }, today = { today })
            controller.show(HistoryRequest.create("card", "connection", listOf("a"), HistoryRange.YEAR, today))
            controller.changeRange(HistoryRange.MONTH)
            assertEquals(2, requests.size)
            assertEquals(HistoryRange.MONTH, requests.last().range)
            assertEquals(LocalDate.parse("2026-01-02"), requests.last().startDate)
            assertEquals(today, requests.last().endDate)
        } finally {
            scope.cancel()
        }
    }

    @Test fun contextCancellationReturnsToIdleInsteadOfStayingLoading() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val controller = CardHistoryController(scope, loader = {
                throw kotlinx.coroutines.CancellationException("connection changed")
            }, clock = { 1L }, today = { today })
            controller.show(HistoryRequest.create("card", "connection", listOf("a"), HistoryRange.MONTH, today))
            assertTrue(controller.state.value is CardHistoryUiState.Idle)
        } finally {
            scope.cancel()
        }
    }

    @Test fun controllerExposesManualUnsupportedWithoutCallingLoader() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            var calls = 0
            val controller = CardHistoryController(scope, loader = { calls++; emptyList() })
            controller.unsupported("card", HistorySupport.MANUAL, TextRef.Resource(historySupportMessageRes(HistorySupport.MANUAL)))
            val state = controller.state.value
            assertNotNull(state)
            assertTrue(state is CardHistoryUiState.Unsupported)
            assertEquals(HistorySupport.MANUAL, (state as CardHistoryUiState.Unsupported).support)
            assertEquals(0, calls)
        } finally {
            scope.cancel()
        }
    }
}
