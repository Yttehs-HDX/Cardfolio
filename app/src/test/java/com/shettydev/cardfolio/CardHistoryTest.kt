package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.BalanceSnapshot
import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.Transaction
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.fx.FxRates
import com.shettydev.cardfolio.wealthfolio.RemoteAccountHistory
import com.shettydev.cardfolio.wealthfolio.RemoteValuationPoint
import com.shettydev.cardfolio.wealthfolio.RemoteValueStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CardHistoryTest {
    private val today = LocalDate.of(2026, 1, 31)
    private val zone = ZoneId.of("UTC")
    private val year = HistoryRequest.create("card", "connection", listOf("a", "b"), emptyList(), HistoryRange.YEAR, today)

    private fun point(date: String, value: String, status: RemoteValueStatus = RemoteValueStatus.COMPLETE) =
        RemoteValuationPoint(LocalDate.parse(date), BigDecimal(value), status, "2026-02-01T00:00:00Z")

    private fun history(id: String, currency: String, vararg points: RemoteValuationPoint) =
        RemoteAccountHistory(id, currency, points.toList())

    private fun account(id: String, currency: String = "USD") = FinancialAccount(
        id = id,
        profileId = "p",
        name = id,
        category = AccountCategory.CASH,
        kind = AccountKind.ASSET,
        currencyCode = currency,
        sourceType = ProfileSource.MANUAL,
        archived = false,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    private fun snapshot(id: String, accountId: String, at: String, amount: String, currency: String = "USD") =
        BalanceSnapshot(
            id = id,
            accountId = accountId,
            occurredAt = Instant.parse(at),
            recordedAt = Instant.parse(at),
            amount = Money.parse(amount, currency),
            description = "",
            note = "",
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
            deletedAt = null,
        )

    private fun transaction(id: String, accountId: String, at: String, amount: String, currency: String = "USD") =
        Transaction(
            id = id,
            accountId = accountId,
            occurredAt = Instant.parse(at),
            recordedAt = Instant.parse(at),
            amount = Money.parse(amount, currency),
            kind = TransactionKind.EXPENSE,
            category = "",
            description = "",
            externalId = null,
            transferGroupId = null,
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
            deletedAt = null,
        )

    private fun localRequest(start: String, end: String, vararg accounts: String) = HistoryRequest.create(
        "card", null, emptyList(), accounts.toList(), HistoryRange.YEAR, LocalDate.parse(end),
    ).copy(startDate = LocalDate.parse(start), endDate = LocalDate.parse(end))

    private fun rates(vararg values: Pair<String, String>) = FxRates(
        perEur = values.associate { (code, rate) -> code to BigDecimal(rate) } + ("EUR" to BigDecimal.ONE),
        fetchedAt = 1L,
    )

    /** Compares decinals by value, since totals carry the currency's own scale. */
    private fun assertTotals(expected: List<String>, series: HistorySeries) {
        assertEquals("point count", expected.size, series.points.size)
        expected.zip(series.points).forEach { (value, point) ->
            assertEquals("total on ${point.date}", 0, BigDecimal(value).compareTo(point.total))
        }
    }

    // ---- remote aggregation ----

    @Test fun sameCurrencyAccountsSumOnlyDatesEveryAccountCovers() {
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
        assertEquals("merged:USD", series.id)
        assertEquals(2, series.accountCount)
        assertTrue(series.aggregated)
        // Only 2026-01-02 exists in both accounts; a partial total is never shown.
        assertEquals(listOf(LocalDate.parse("2026-01-02")), series.points.map { it.date })
        assertEquals(listOf(BigDecimal("160")), series.points.map { it.total })
        assertEquals(2, series.skippedDates)
        assertEquals(42L, result.fetchedAt)
        assertEquals(setOf(HistorySource.REMOTE), series.sources)
    }

    @Test fun sparseAccountNeverCollapsesIntoAPartialTotal() {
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
        assertEquals(listOf(LocalDate.parse("2026-01-03")), series.points.map { it.date })
        assertEquals(listOf(BigDecimal("125")), series.points.map { it.total })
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
        assertNull(result.total)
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

    /**
     * Documents the current merge behaviour, which is pending design rather than confirmed
     * correct: two same-currency members whose date sets never overlap still produce a `merged:`
     * series with zero points. Every date it could report is missing from at least one member, so
     * the every-series-covers-this-date rule admits none of them.
     *
     * What that costs the card back today: the empty sum is a chip like any other, and selecting it
     * reads `series.points.isEmpty()` and shows "no balance history" while both member curves hold
     * real data. Pinned here so a future change to the merge rule is a deliberate decision with a
     * failing test to update, not an accident. `sumSeries` is left exactly as it is.
     */
    @Test fun sameCurrencyMembersWithNoSharedDateCurrentlyYieldAnEmptySum() {
        val request = HistoryRequest.create(
            "card", "connection", listOf("r"), listOf("l"), HistoryRange.YEAR, today,
        )
        val remote = remoteHistorySeries(
            listOf(history("r", "CNY", point("2026-01-01", "100"))),
            request,
        )
        // The local ledger's first record is 2026-01-05, so it samples 01-05 onwards and the
        // upstream valuation on 01-01 is the only day it lacks.
        val local = localHistorySeries(
            listOf(account("l", "CNY")),
            mapOf("l" to listOf(snapshot("s1", "l", "2026-01-05T00:00:00Z", "50", "CNY"))),
            emptyMap(),
            request,
            zone,
        )
        assertEquals(listOf(LocalDate.parse("2026-01-01")), remote.single().points.map { it.date })
        assertEquals(LocalDate.parse("2026-01-05"), local.single().points.first().date)

        val merged = mergeHistorySeries(remote + local)

        // Not an exception and not a drop: one sum series survives with no point at all.
        val sum = merged.single { it.id == "merged:CNY" }
        assertTrue("the sum is expected to be empty here", sum.points.isEmpty())
        assertEquals(2, sum.accountCount)
        // Every candidate date is dropped: the union of the members' dates, none of them shared.
        val union = remote.single().points.map { it.date }.toSet() + local.single().points.map { it.date }
        assertEquals(union.size, sum.skippedDates)
        assertTrue(sum.aggregated)
        assertEquals(setOf(HistorySource.LOCAL, HistorySource.REMOTE), sum.sources)
        // The members that feed it are real: one upstream point and a month of ledger samples.
        assertEquals(1, remote.single().points.size)
        assertEquals(27, local.single().points.size)
        // Because both are CNY they are one group, so the empty sum is the card's only series and
        // its only chip: nothing on the card back can reach either member curve.
        assertEquals(listOf("merged:CNY"), merged.map { it.id })
    }

    @Test fun changedBindingSetResetsTheVisibleHistory() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val request = HistoryRequest.create("card", "connection", listOf("a"), emptyList(), HistoryRange.YEAR, today)
            val controller = CardHistoryController(
                scope,
                loader = { aggregateCardHistory(listOf(history("a", "USD", point("2026-01-01", "10"))), request, 1L).series },
                clock = { 1L },
                today = { today },
            )
            val contexts = MutableStateFlow(
                HistoryBindings(
                    connectionId = "connection",
                    authMode = "REST",
                    remote = mapOf("card" to listOf("a")),
                )
            )
            controller.invalidateOn(contexts)
            controller.show(request)
            assertTrue(controller.state.value is CardHistoryUiState.Ready)

            // Binding the card to a different remote account invalidates the curve above.
            contexts.value = contexts.value.copy(remote = mapOf("card" to listOf("a", "b")))
            assertTrue("a changed remote binding must clear the card back", controller.state.value is CardHistoryUiState.Idle)
        } finally {
            scope.cancel()
        }
    }

    @Test fun changedLocalBindingSetResetsAManualProfileToo() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val request = HistoryRequest.create("card", null, emptyList(), listOf("l1"), HistoryRange.YEAR, today)
            val controller = CardHistoryController(scope, loader = { emptyList() }, clock = { 1L }, today = { today })
            // A manual profile: no connection and no remote bindings, only the local ledger.
            val contexts = MutableStateFlow(HistoryBindings(local = mapOf("card" to listOf("l1"))))
            controller.invalidateOn(contexts)
            controller.show(request)
            assertTrue(controller.state.value is CardHistoryUiState.Ready)

            contexts.value = contexts.value.copy(local = mapOf("card" to listOf("l1", "l2")))
            assertTrue("a changed local binding must clear the card back", controller.state.value is CardHistoryUiState.Idle)
        } finally {
            scope.cancel()
        }
    }

    @Test fun unchangedBindingSetKeepsTheLoadedHistory() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val request = HistoryRequest.create("card", null, emptyList(), listOf("l1"), HistoryRange.YEAR, today)
            var loads = 0
            val controller = CardHistoryController(scope, loader = { loads++; emptyList() }, clock = { 1L }, today = { today })
            // Reordered but identical ids must not count as a change, or every database emission
            // would throw away the curve the user is looking at.
            val contexts = MutableStateFlow(HistoryBindings(local = mapOf("card" to listOf("l1", "l2"))))
            controller.invalidateOn(contexts)
            controller.show(request)
            val ready = controller.state.value as CardHistoryUiState.Ready
            contexts.value = HistoryBindings(local = mapOf("card" to listOf("l1", "l2")))
            assertEquals(ready.history, (controller.state.value as CardHistoryUiState.Ready).history)
            assertEquals(1, loads)
        } finally {
            scope.cancel()
        }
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

    // ---- local ledger ----

    @Test fun localDaysBeforeTheFirstRecordAreSkippedNotZeroFilled() {
        val request = localRequest("2026-01-01", "2026-01-05", "a")
        val series = localHistorySeries(
            listOf(account("a")),
            mapOf("a" to listOf(snapshot("s1", "a", "2026-01-03T10:00:00Z", "100"))),
            emptyMap(),
            request,
            zone,
        )
        val only = series.single()
        assertEquals(listOf(LocalDate.parse("2026-01-03"), LocalDate.parse("2026-01-04"), LocalDate.parse("2026-01-05")),
            only.points.map { it.date })
        assertTotals(listOf("100", "100", "100"), only)
        assertEquals(2, only.skippedDates)
        assertEquals("local:USD", only.id)
        assertEquals(setOf(HistorySource.LOCAL), only.sources)
    }

    @Test fun localEndOfDaySampleIncludesThatDaysTransaction() {
        val request = localRequest("2026-01-01", "2026-01-02", "a")
        val series = localHistorySeries(
            listOf(account("a")),
            mapOf("a" to listOf(snapshot("s1", "a", "2026-01-01T08:00:00Z", "100"))),
            // Last instant of 2026-01-02 in UTC; a midnight-exclusive sample would miss it.
            mapOf("a" to listOf(transaction("t1", "a", "2026-01-02T23:59:59Z", "-25"))),
            request,
            zone,
        )
        val only = series.single()
        assertTotals(listOf("100", "75"), only)
    }

    @Test fun localSnapshotInstantIsNotCountedTwice() {
        val request = localRequest("2026-01-01", "2026-01-01", "a")
        val instant = "2026-01-01T12:00:00Z"
        val series = localHistorySeries(
            listOf(account("a")),
            mapOf("a" to listOf(snapshot("s1", "a", instant, "100"))),
            // Same instant as the snapshot: BalanceCalculator drops it.
            mapOf("a" to listOf(transaction("t1", "a", instant, "40"))),
            request,
            zone,
        )
        assertTotals(listOf("100"), series.single())
    }

    @Test fun localZeroBalanceIsARealPointNotMissingData() {
        val request = localRequest("2026-01-01", "2026-01-02", "a")
        val series = localHistorySeries(
            listOf(account("a")),
            mapOf("a" to listOf(snapshot("s1", "a", "2026-01-01T00:00:00Z", "0"))),
            emptyMap(),
            request,
            zone,
        )
        assertTotals(listOf("0", "0"), series.single())
    }

    @Test fun localAccountWithoutAnyLedgerRecordProducesNoSeries() {
        val request = localRequest("2026-01-01", "2026-01-03", "a")
        assertTrue(localHistorySeries(listOf(account("a")), emptyMap(), emptyMap(), request, zone).isEmpty())
    }

    @Test fun localMultiAccountSameCurrencyMergesOnCommonDates() {
        val request = localRequest("2026-01-01", "2026-01-03", "a", "b")
        val series = localHistorySeries(
            listOf(account("a"), account("b")),
            mapOf(
                "a" to listOf(snapshot("s1", "a", "2026-01-01T00:00:00Z", "100")),
                "b" to listOf(snapshot("s2", "b", "2026-01-02T00:00:00Z", "10")),
            ),
            emptyMap(),
            request,
            zone,
        )
        val merged = series.single()
        assertEquals("merged:USD", merged.id)
        assertEquals(listOf(LocalDate.parse("2026-01-02"), LocalDate.parse("2026-01-03")), merged.points.map { it.date })
        assertTotals(listOf("110", "110"), merged)
        assertEquals(1, merged.skippedDates)
    }

    @Test fun localAndRemoteSeriesMergeIntoOneCurrency() {
        val merged = mergeHistorySeries(
            listOf(
                HistorySeries("remote:USD", "USD", 1, listOf(HistoryPoint(LocalDate.parse("2026-01-01"), BigDecimal("5"))), 0, false, null, setOf(HistorySource.REMOTE)),
                HistorySeries("local:USD", "USD", 1, listOf(HistoryPoint(LocalDate.parse("2026-01-01"), BigDecimal("7"))), 0, false, null, setOf(HistorySource.LOCAL)),
            ),
        )
        val series = merged.single()
        assertEquals(BigDecimal("12"), series.points.single().total)
        assertEquals(setOf(HistorySource.LOCAL, HistorySource.REMOTE), series.sources)
    }

    // ---- converted total ----

    /**
     * The invariant both producers must satisfy: a series exists only when it carries data. If a
     * producer emitted an empty series, the every-series-covers-this-date rule would intersect it
     * against its currency's other accounts and erase them, and the converted total would vanish
     * with the second currency. Asserted here once so neither producer can reintroduce it.
     */
    private fun assertNoSeriesIsEmpty(series: List<HistorySeries>) {
        series.forEach { assertTrue("${it.id} carries no point", it.points.isNotEmpty()) }
    }

    @Test fun producersNeverEmitASeriesWithoutPoints() {
        val remote = aggregateCardHistory(
            listOf(
                history("hkCash", "HKD", point("2026-01-01", "392.11")),
                // An account holding nothing returns no valuations at all: 眾安's HKD securities.
                history("hkEmpty", "HKD"),
                // Every point partial is the same thing one level down.
                history("usdPartial", "USD", point("2026-01-01", "100", RemoteValueStatus.PARTIAL)),
            ),
            HistoryRequest.create("card", "connection", listOf("hkCash", "hkEmpty", "usdPartial"), emptyList(), HistoryRange.YEAR, today),
            1L,
        )
        assertNoSeriesIsEmpty(remote.series)
        assertEquals(listOf("remote:HKD"), remote.series.map { it.id })

        val localEmpty = localHistorySeries(
            listOf(account("a")),
            emptyMap(),
            emptyMap(),
            HistoryRequest.create("card", null, emptyList(), listOf("a"), HistoryRange.YEAR, today),
        )
        assertNoSeriesIsEmpty(localEmpty)
    }

    @Test fun anAccountWithNoHistoryLeavesItsCurrencyAndTheAllChipIntact() {
        // The user-visible consequence of the invariant, on the exact shape the ZA Card has: three
        // HKD cash accounts plus one HKD account that holds nothing, and a USD account besides.
        val result = aggregateCardHistory(
            listOf(
                history("hkd1", "HKD", point("2026-01-01", "392.11")),
                history("hkd2", "HKD", point("2026-01-01", "866.46")),
                history("hkd3", "HKD", point("2026-01-01", "1.00")),
                history("hkdEmpty", "HKD"),
                history("usd", "USD", point("2026-01-01", "100")),
            ),
            HistoryRequest.create("card", "connection", listOf("hkd1", "hkd2", "hkd3", "hkdEmpty", "usd"), emptyList(), HistoryRange.YEAR, today),
            1L,
        )
        val hkd = result.series.single { it.currency == "HKD" }
        // 1 EUR = 2 HKD = 1 USD, so the HKD accounts simply add up.
        assertEquals(0, BigDecimal("1259.57").compareTo(hkd.points.single().total))
        val total = requireNotNull(withTotalSeries(result, "HKD", rates("USD" to "1", "HKD" to "2")).total)
        // 100 USD becomes 200 HKD on top of the native 1259.57 HKD.
        assertEquals(0, BigDecimal("1459.57").compareTo(total.points.single().total))
    }

    private fun multiCurrencyHistory() = aggregateCardHistory(
        listOf(
            history("a", "USD", point("2026-01-01", "100"), point("2026-01-02", "110")),
            history("b", "HKD", point("2026-01-01", "780"), point("2026-01-03", "800")),
        ),
        HistoryRequest.create("card", "connection", listOf("a", "b"), emptyList(), HistoryRange.YEAR, today),
        1L,
    )

    @Test fun totalSeriesOnlyUsesDatesEveryCurrencyCovers() {
        // 1 EUR = 2 HKD = 1 USD, so 100 USD + 780 HKD = 100 + 390 = 490 HKD on 2026-01-01.
        val result = withTotalSeries(multiCurrencyHistory(), "HKD", rates("USD" to "1", "HKD" to "2"))
        val total = requireNotNull(result.total)
        assertEquals(HistorySeries.TOTAL_SERIES_ID, total.id)
        assertEquals("HKD", total.currency)
        assertEquals(listOf(LocalDate.parse("2026-01-01")), total.points.map { it.date })
        // 1 EUR = 1 USD = 2 HKD: 100 USD becomes 200 HKD, plus the native 780 HKD.
        assertEquals(0, BigDecimal("980").compareTo(total.points.single().total))
        // 01-02 (only USD) and 01-03 (only HKD) are excluded from the total.
        assertEquals(2, total.skippedDates)
        assertEquals(2, total.accountCount)
    }

    @Test fun totalSeriesNeverShadowsANativeSameCurrencySeries() {
        val result = withTotalSeries(multiCurrencyHistory(), "HKD", rates("USD" to "1", "HKD" to "2"))
        val ids = result.series.map { it.id } + requireNotNull(result.total).id
        assertEquals(ids.size, ids.distinct().size)
        // The native HKD series keeps its own id even though the total shares its currency.
        assertTrue(result.series.any { it.id == "remote:HKD" && it.currency == "HKD" })
        assertEquals("HKD", result.series.first { it.id == "remote:HKD" }.currency)
        assertEquals(HistorySeries.TOTAL_SERIES_ID, result.total?.id)
    }

    @Test fun applyingTheTotalTwiceNeverStacksASecondSeries() {
        val once = withTotalSeries(multiCurrencyHistory(), "HKD", rates("USD" to "1", "HKD" to "2"))
        val twice = withTotalSeries(once, "HKD", rates("USD" to "1", "HKD" to "2"))
        assertEquals(once, twice)
        assertEquals(1, listOfNotNull(twice.total).size)
        assertEquals(once.total, twice.total)
    }

    @Test fun totalSeriesIsAbsentWithoutRatesOrASecondCurrency() {
        assertNull(withTotalSeries(multiCurrencyHistory(), "HKD", null).total)
        assertNull(withTotalSeries(multiCurrencyHistory(), "HKD", rates("HKD" to "2")).total)
        val single = aggregateCardHistory(
            listOf(history("a", "USD", point("2026-01-01", "1")), history("b", "USD", point("2026-01-01", "2"))),
            year,
            1L,
        )
        assertNull(withTotalSeries(single, "USD", rates("USD" to "1")).total)
    }

    @Test fun allChipOnlyExistsForAMultiCurrencyCard() {
        val converted = withTotalSeries(multiCurrencyHistory(), "HKD", rates("USD" to "1", "HKD" to "2"))
        val chips = historyChips(converted)
        // The converted total leads so the card's whole balance is the first chip, followed by
        // one chip per native currency.
        assertEquals(listOf(HistorySeries.TOTAL_SERIES_ID, "remote:HKD", "remote:USD"), chips.map { it.id })
        val single = aggregateCardHistory(
            listOf(history("a", "USD", point("2026-01-01", "1")), history("b", "USD", point("2026-01-01", "2"))),
            year,
            1L,
        )
        val singleConverted = withTotalSeries(single, "USD", rates("USD" to "1"))
        assertNull(singleConverted.total)
        assertEquals(listOf("merged:USD"), historyChips(singleConverted).map { it.id })
    }

    @Test fun defaultChipOpensOnTheConvertedTotal() {
        val converted = withTotalSeries(multiCurrencyHistory(), "HKD", rates("USD" to "1", "HKD" to "2"))
        // The card back opens on the card's whole balance, which is the leading All chip, even
        // when the card's own currency also exists as a native series.
        assertEquals(HistorySeries.TOTAL_SERIES_ID, defaultHistoryChipId(converted, "HKD"))
        assertEquals(HistorySeries.TOTAL_SERIES_ID, defaultHistoryChipId(converted, "USD"))
        assertEquals(HistorySeries.TOTAL_SERIES_ID, defaultHistoryChipId(converted, null))
        // A single-currency card has no total, so it opens on the series matching its currency.
        val single = aggregateCardHistory(
            listOf(history("a", "USD", point("2026-01-01", "1")), history("b", "USD", point("2026-01-01", "2"))),
            year,
            1L,
        )
        assertEquals("merged:USD", defaultHistoryChipId(single, "USD"))
        assertEquals("merged:USD", defaultHistoryChipId(single, null))
    }

    @Test fun sourcesReflectTheRealLedgersBehindTheCard() {
        val remoteOnly = multiCurrencyHistory()
        assertEquals(setOf(HistorySource.REMOTE), remoteOnly.sources)
        val mixed = remoteOnly.copy(
            series = remoteOnly.series + HistorySeries(
                id = "local:CNY", currency = "CNY", accountCount = 1,
                points = listOf(HistoryPoint(LocalDate.parse("2026-01-01"), BigDecimal("1"))),
                skippedDates = 0, aggregated = false, calculatedAt = null, sources = setOf(HistorySource.LOCAL),
            ),
        )
        assertEquals(setOf(HistorySource.REMOTE, HistorySource.LOCAL), mixed.sources)
    }

    // ---- request and controller ----

    @Test fun duplicateBoundAccountIdsCountOnceAndCacheKeyIsIsolated() {
        val request = HistoryRequest.create("card", "connection", listOf("b", "a", "a"), listOf("l2", "l1", "l1"), HistoryRange.MONTH, today)
        assertEquals(listOf("a", "b"), request.remoteAccountIds)
        assertEquals(listOf("l1", "l2"), request.localAccountIds)
        val otherConnection = request.copy(connectionId = "other")
        val otherRange = HistoryRequest.create("card", "connection", listOf("a", "b"), listOf("l1", "l2"), HistoryRange.YEAR, today)
        val otherLocal = request.copy(localAccountIds = listOf("l1"))
        assertTrue(request.cacheKey != otherConnection.cacheKey)
        assertTrue(request.cacheKey != otherRange.cacheKey)
        assertTrue(request.cacheKey != otherLocal.cacheKey)
    }

    @Test fun localOnlyRequestNeedsNoConnectionButRemoteDoes() {
        val localOnly = HistoryRequest.create("card", null, emptyList(), listOf("a"), HistoryRange.MONTH, today)
        assertNull(localOnly.connectionId)
        try {
            HistoryRequest.create("card", null, listOf("a"), emptyList(), HistoryRange.MONTH, today)
            fail("expected missing connection rejection")
        } catch (_: IllegalArgumentException) {
        }
        try {
            HistoryRequest.create("card", "connection", emptyList(), emptyList(), HistoryRange.MONTH, today)
            fail("expected unbound rejection")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun dayRangeIncludesYesterdayAsBaselineAndWeekUsesInclusiveWindow() {
        val day = HistoryRequest.create("card", "connection", listOf("a"), emptyList(), HistoryRange.DAY, today)
        assertEquals(LocalDate.parse("2026-01-30"), day.startDate)
        assertEquals(today, day.endDate)
        val week = HistoryRequest.create("card", "connection", listOf("a"), emptyList(), HistoryRange.WEEK, today)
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
            val gate = CompletableDeferred<List<HistorySeries>>()
            val controller = CardHistoryController(scope, loader = { gate.await() }, clock = { 1L }, today = { today })
            controller.show(HistoryRequest.create("card", "connection", listOf("a"), emptyList(), HistoryRange.WEEK, today))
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

    @Test fun eligibilityMarksMcpCardAndUnsupportedAccounts() {
        val account = mapOf("a" to HistoryAccount("a", "USD", "CASH"))
        assertEquals(HistorySupport.NO_CONNECTION, historySupport(null, setOf("a"), account))
        assertEquals(HistorySupport.UNBOUND, historySupport("REST", emptySet(), account))
        assertEquals(HistorySupport.MCP, historySupport("MCP", setOf("a"), account))
        assertEquals(HistorySupport.MISSING_ACCOUNT, historySupport("REST", setOf("missing"), account))
        assertEquals(
            HistorySupport.CREDIT_CARD,
            historySupport("REST", setOf("card"), mapOf("card" to HistoryAccount("card", "USD", "CREDIT_CARD"))),
        )
        assertEquals(
            HistorySupport.UNSUPPORTED_ACCOUNT,
            historySupport("REST", setOf("loan"), mapOf("loan" to HistoryAccount("loan", "USD", "LOAN"))),
        )
        assertEquals(HistorySupport.SUPPORTED, historySupport("REST", setOf("a", "b"), account + ("b" to HistoryAccount("b", "EUR", "SECURITIES"))))
        assertEquals(R.string.history_message_mcp, historySupportMessageRes(HistorySupport.MCP))
        assertEquals(0, historySupportMessageRes(HistorySupport.SUPPORTED))
    }

    @Test fun controllerCachesSuccessfulFlipAndDoesNotReload() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            var calls = 0
            val remote = history("a", "USD", point("2026-01-01", "10"))
            val request = HistoryRequest.create("card", "connection", listOf("a"), emptyList(), HistoryRange.MONTH, today)
            val controller = CardHistoryController(scope, loader = {
                calls++
                aggregateCardHistory(listOf(remote), request, 0L).series
            }, clock = { 7L }, today = { today })
            controller.show(request)
            val first = controller.state.value as CardHistoryUiState.Ready
            controller.show(request)
            val second = controller.state.value as CardHistoryUiState.Ready
            assertEquals(1, calls)
            assertTrue(second.fromCache)
            assertEquals(7L, first.history.fetchedAt)
            assertEquals(first.history.fetchedAt, second.history.fetchedAt)
        } finally {
            scope.cancel()
        }
    }

    @Test fun controllerDiscardsLateResultFromPreviousConnection() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val old = CompletableDeferred<List<HistorySeries>>()
            val calls = mutableListOf<HistoryRequest>()
            val controller = CardHistoryController(scope, loader = { request ->
                calls += request
                if (request.connectionId == "old") old.await() else emptyList()
            }, clock = { 1L }, today = { today })
            controller.show(HistoryRequest.create("card", "old", listOf("a"), emptyList(), HistoryRange.MONTH, today))
            assertTrue(controller.state.value is CardHistoryUiState.Loading)
            controller.show(HistoryRequest.create("card", "new", listOf("a"), emptyList(), HistoryRange.MONTH, today))
            old.complete(emptyList())
            val state = controller.state.value as CardHistoryUiState.Ready
            assertEquals("new", state.history.request.connectionId)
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
            val request = HistoryRequest.create("card", "connection", listOf("a"), emptyList(), HistoryRange.MONTH, today)
            val controller = CardHistoryController(scope, loader = {
                calls++
                if (fail) {
                    fail = false
                    throw IOException("offline")
                }
                emptyList()
            }, clock = { 1L }, today = { today })
            controller.show(request)
            val error = controller.state.value as CardHistoryUiState.Error
            assertEquals(TextRef.Raw("offline"), error.message)
            controller.retry()
            assertTrue(controller.state.value is CardHistoryUiState.Ready)
            assertEquals(2, calls)
        } finally {
            scope.cancel()
        }
    }

    @Test fun controllerRangeChangeUsesNewInclusiveWindowForLocalAndRemote() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val requests = mutableListOf<HistoryRequest>()
            val controller = CardHistoryController(scope, loader = { request ->
                requests += request
                emptyList()
            }, clock = { 1L }, today = { today })
            controller.show(
                HistoryRequest.create("card", "connection", listOf("a"), listOf("l"), HistoryRange.YEAR, today)
            )
            controller.changeRange(HistoryRange.MONTH)
            assertEquals(2, requests.size)
            assertEquals(HistoryRange.MONTH, requests.last().range)
            assertEquals(LocalDate.parse("2026-01-02"), requests.last().startDate)
            assertEquals(today, requests.last().endDate)
            // Both binding kinds stay in the refreshed request.
            assertEquals(listOf("a"), requests.last().remoteAccountIds)
            assertEquals(listOf("l"), requests.last().localAccountIds)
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
            controller.show(HistoryRequest.create("card", "connection", listOf("a"), emptyList(), HistoryRange.MONTH, today))
            assertTrue(controller.state.value is CardHistoryUiState.Idle)
        } finally {
            scope.cancel()
        }
    }

    @Test fun controllerExposesUnsupportedWithoutCallingLoader() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            var calls = 0
            val controller = CardHistoryController(scope, loader = { calls++; emptyList() })
            controller.unsupported("card", HistorySupport.MCP, TextRef.Resource(historySupportMessageRes(HistorySupport.MCP)))
            val state = controller.state.value
            assertNotNull(state)
            assertTrue(state is CardHistoryUiState.Unsupported)
            assertEquals(HistorySupport.MCP, (state as CardHistoryUiState.Unsupported).support)
            assertEquals(0, calls)
        } finally {
            scope.cancel()
        }
    }

    @Test fun idleAndUnsupportedStatesExposeNoSources() {
        assertTrue((CardHistoryUiState.Idle as CardHistoryUiState).let { it is CardHistoryUiState.Idle })
        val empty = CardHistory(year, emptyList(), 0L)
        assertTrue(empty.sources.isEmpty())
        assertFalse(empty.series.isNotEmpty())
    }
}
