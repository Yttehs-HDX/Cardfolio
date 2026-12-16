package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.BalanceCalculator
import com.shettydev.cardfolio.finance.BalanceSnapshot
import com.shettydev.cardfolio.finance.CurrencyMismatchException
import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.decimalText
import com.shettydev.cardfolio.finance.Transaction
import com.shettydev.cardfolio.fx.FxRates
import com.shettydev.cardfolio.wealthfolio.RemoteAccountHistory
import com.shettydev.cardfolio.wealthfolio.RemoteValueStatus
import com.shettydev.cardfolio.wealthfolio.WealthfolioException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.DecimalMode
import com.ionspin.kotlin.bignum.decimal.RoundingMode
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/**
 * Windows are inclusive calendar-day counts. [DAY] requests yesterday and today so the back can
 * show a one-day change from a real baseline, while the chip keeps the shorter "1天" label.
 */
enum class HistoryRange(val windowDays: Long, val labelRes: ResourceId) {
    DAY(2, CardfolioResources.string.history_range_day),
    WEEK(7, CardfolioResources.string.history_range_week),
    MONTH(30, CardfolioResources.string.history_range_month),
    QUARTER(90, CardfolioResources.string.history_range_quarter),
    YEAR(365, CardfolioResources.string.history_range_year),
}

/** Where a series' daily totals come from. A card can hold both kinds at once. */
enum class HistorySource { LOCAL, REMOTE }

/**
 * One card's history request. [connectionId] is set only when remote accounts take part, and
 * [remoteAccountIds] stays empty without it, so a request never mixes a missing connection with
 * remote ids. [localAccountIds] are manual-ledger accounts; both lists can be non-empty.
 */
data class HistoryRequest(
    val entryId: String,
    val connectionId: String?,
    val remoteAccountIds: List<String>,
    val localAccountIds: List<String>,
    val range: HistoryRange,
    val startDate: LocalDate,
    val endDate: LocalDate,
) {
    val cacheKey: String
        get() = listOf(
            entryId,
            connectionId.orEmpty(),
            remoteAccountIds.joinToString(","),
            localAccountIds.joinToString(","),
            startDate.toString(),
            endDate.toString(),
        ).joinToString("|")

    companion object {
        fun create(
            entryId: String,
            connectionId: String?,
            remoteAccountIds: Collection<String>,
            localAccountIds: Collection<String>,
            range: HistoryRange,
            today: LocalDate = Clock.System.now().toLocalDateTime(currentTimeZone()).date,
        ): HistoryRequest {
            val remote = remoteAccountIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
            val local = localAccountIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
            require(remote.isEmpty() || connectionId != null) { "Remote accounts require a connection" }
            require(remote.isNotEmpty() || local.isNotEmpty()) { "No account bound" }
            return HistoryRequest(
                entryId,
                connectionId,
                remote,
                local,
                range,
                today.plus(-(range.windowDays - 1).toInt(), DateTimeUnit.DAY),
                today,
            )
        }
    }
}

data class HistoryPoint(val date: LocalDate, val total: BigDecimal)

/**
 * One currency's daily totals.
 *
 * [id] identifies the series for chips and selection. It is never a currency code, because the
 * converted total can share a currency with a native series on the same card. Native ids are
 * `remote:<currency>` and `local:<currency>`, a cross-account sum is `merged:<currency>`, and the
 * converted total is [TOTAL_SERIES_ID].
 *
 * [sources] names the ledger kinds behind the series so the card back can attribute the data.
 */
data class HistorySeries(
    val id: String,
    val currency: String,
    val accountCount: Int,
    val points: List<HistoryPoint>,
    val skippedDates: Int,
    val aggregated: Boolean,
    val calculatedAt: String?,
    val sources: Set<HistorySource> = emptySet(),
) {
    companion object {
        const val TOTAL_SERIES_ID = "total"
    }
}

data class CardHistory(
    val request: HistoryRequest,
    val series: List<HistorySeries>,
    val fetchedAt: Long,
    /** Every series added up in the card's own currency at the current rate snapshot. */
    val total: HistorySeries? = null,
) {
    /** The real ledger kinds behind every visible series. */
    val sources: Set<HistorySource>
        get() = (series + listOfNotNull(total)).flatMap { it.sources }.toSet()
}

/** Account metadata needed to decide whether upstream has a usable valuation history. */
data class HistoryAccount(val id: String, val currency: String, val type: String)

enum class HistorySupport {
    SUPPORTED,
    NO_CONNECTION,
    UNBOUND,
    MCP,
    MISSING_ACCOUNT,
    CREDIT_CARD,
    UNSUPPORTED_ACCOUNT,
}

/**
 * Wealthfolio's history endpoint only stores holdings valuations for securities, cash and crypto
 * accounts. Credit-card liabilities and manual ledgers have no honest daily total here.
 */
fun historySupport(
    connectionAuthMode: String?,
    boundAccountIds: Set<String>,
    accounts: Map<String, HistoryAccount>,
): HistorySupport {
    if (connectionAuthMode == null) return HistorySupport.NO_CONNECTION
    if (boundAccountIds.isEmpty()) return HistorySupport.UNBOUND
    if (connectionAuthMode != "REST") return HistorySupport.MCP
    if (boundAccountIds.any { it !in accounts }) return HistorySupport.MISSING_ACCOUNT
    val bound = boundAccountIds.map { accounts.getValue(it) }
    val types = bound.map { it.type.trim().uppercase() }.toSet()
    if ("CREDIT_CARD" in types) return HistorySupport.CREDIT_CARD
    if (types.any { it !in setOf("CASH", "SECURITIES", "CRYPTOCURRENCY") }) return HistorySupport.UNSUPPORTED_ACCOUNT
    return HistorySupport.SUPPORTED
}

/** Null for [HistorySupport.SUPPORTED]: a supported card shows history, not a message. */
fun historySupportMessageRes(support: HistorySupport): ResourceId? = when (support) {
    HistorySupport.NO_CONNECTION -> CardfolioResources.string.history_message_no_connection
    HistorySupport.UNBOUND -> CardfolioResources.string.history_message_unbound
    HistorySupport.MCP -> CardfolioResources.string.history_message_mcp
    HistorySupport.MISSING_ACCOUNT -> CardfolioResources.string.history_message_missing_account
    HistorySupport.CREDIT_CARD -> CardfolioResources.string.history_message_credit_card
    HistorySupport.UNSUPPORTED_ACCOUNT -> CardfolioResources.string.history_message_unsupported_account
    HistorySupport.SUPPORTED -> null
}

/**
 * Groups daily series by currency. Different currencies are never added together.
 *
 * A currency total reports every date any member has a complete valuation: the dates are unioned
 * and a member with no value on one of them contributes zero. Wealthfolio itself treats an account
 * with no record on a day as holding nothing that day, and this mirrors that, so one sparse account
 * no longer truncates a card's whole curve down to the days both accounts share.
 *
 * The cost is that "no row" and "a row that is not COMPLETE" sum identically. Upstream marks a day
 * PARTIAL when it knows holdings exist but cannot price them; see [remoteSeries], which keeps only
 * complete valuations, so such a day now enters the total as a zero for that account rather than
 * as an absent day. Deleting a zero-balance account's rows and having unpriced holdings therefore
 * look the same in the curve. This is the behaviour the product decided on: an account with no
 * record counts as zero.
 *
 * A single series keeps every date it returned and is never touched.
 */
internal fun mergeHistorySeries(series: List<HistorySeries>): List<HistorySeries> =
    series.groupBy { it.currency.trim().uppercase() }
        .entries.sortedBy { it.key }.associate { it.key to it.value }
        .map { (currency, group) ->
            if (group.size == 1) group.single()
            else sumSeries(currency, group.sortedBy { it.id })
        }

/**
 * Adds same-currency series over the union of their dates, counting a member with no value on a
 * date as zero. Every date in the union becomes a point, so a summed series never skips one.
 */
private fun sumOverDateUnion(pointsBySeries: List<List<HistoryPoint>>): List<HistoryPoint> {
    val byDate = pointsBySeries.map { points -> points.associateBy { it.date } }
    val dates = byDate.flatMap { it.keys }.distinct().sorted().toSet()
    return dates.map { date ->
        HistoryPoint(date, byDate.fold(BigDecimal.ZERO) { sum, source -> sum + (source[date]?.total ?: BigDecimal.ZERO) })
    }
}

private fun sumSeries(currency: String, series: List<HistorySeries>): HistorySeries {
    val points = sumOverDateUnion(series.map { it.points })
    return HistorySeries(
        id = "merged:$currency",
        currency = currency,
        accountCount = series.sumOf { it.accountCount },
        points = points,
        // Nothing is dropped: a member without a value contributes zero instead.
        skippedDates = 0,
        aggregated = true,
        calculatedAt = series.mapNotNull { it.calculatedAt }.maxOrNull(),
        sources = series.flatMap { it.sources }.toSet(),
    )
}

/**
 * Groups upstream account histories by currency, keeping only complete valuations.
 *
 * An account with no complete valuation at all is dropped here rather than carried as an empty
 * series. It contributes nothing to a sum under the zero-fill rule in [mergeHistorySeries], so
 * dropping it changes no number, and every series still implies at least one point. A card whose
 * only bound accounts are all in that state therefore has no series and reads as having no data,
 * which is the honest result: upstream has nothing to report for it.
 *
 * Note that a date where upstream returned PARTIAL or UNAVAILABLE is not the same fact as a date
 * with no row, but [mergeHistorySeries] cannot tell them apart: both enter a sum as zero. That is
 * the product decision recorded there.
 */
internal fun remoteHistorySeries(
    histories: List<RemoteAccountHistory>,
    request: HistoryRequest,
): List<HistorySeries> {
    val byId = LinkedHashMap<String, RemoteAccountHistory>()
    histories.forEach { history ->
        require(byId.put(history.accountId, history) == null) { "Duplicate account history" }
        require(history.accountId in request.remoteAccountIds) { "Unexpected account history" }
    }
    return mergeHistorySeries(byId.values.mapNotNull { remoteSeries(it) })
}

/** Upstream aggregation with no local accounts involved. */
internal fun aggregateCardHistory(
    histories: List<RemoteAccountHistory>,
    request: HistoryRequest,
    fetchedAt: Long,
): CardHistory = CardHistory(request, remoteHistorySeries(histories, request), fetchedAt)

private fun remoteSeries(history: RemoteAccountHistory): HistorySeries? {
    val complete = history.points.filter { it.status == RemoteValueStatus.COMPLETE }
    if (complete.isEmpty()) return null
    val currency = currencyOf(history)
    return HistorySeries(
        id = "remote:$currency",
        currency = currency,
        accountCount = 1,
        points = complete.sortedBy { it.date }.map { HistoryPoint(it.date, it.totalValue) },
        skippedDates = history.points.size - complete.size,
        aggregated = false,
        calculatedAt = history.points.mapNotNull { it.calculatedAt }.maxOrNull(),
        sources = setOf(HistorySource.REMOTE),
    )
}

private fun currencyOf(history: RemoteAccountHistory): String =
    history.currency.trim().uppercase()

/**
 * Daily balances for local manual accounts, using the [BalanceCalculator] rule: the latest
 * active snapshot at or before the day's end plus every active transaction after that snapshot,
 * or the sum of all active transactions while there is no snapshot.
 *
 * A day is skipped until the account has its first active record, and no day is ever filled with
 * zero before that point. From then on every day is sampled, including quiet days, because the
 * balance at that instant is known and may legitimately be zero. Accounts whose records disagree
 * with the account currency are ignored instead of producing a misleading total.
 */
internal fun localHistorySeries(
    accounts: List<FinancialAccount>,
    snapshotsByAccount: Map<String, List<BalanceSnapshot>>,
    transactionsByAccount: Map<String, List<Transaction>>,
    request: HistoryRequest,
    zone: TimeZone = currentTimeZone(),
): List<HistorySeries> {
    val rangeDays = request.endDate.toEpochDays() - request.startDate.toEpochDays() + 1
    val series = accounts.mapNotNull { account ->
        val snapshots = snapshotsByAccount[account.id].orEmpty()
        val transactions = transactionsByAccount[account.id].orEmpty()
        val points = dailyBalances(account, snapshots, transactions, request, zone)
        if (points.isEmpty()) return@mapNotNull null
        val currency = account.currencyCode.trim().uppercase()
        HistorySeries(
            id = "local:$currency",
            currency = currency,
            accountCount = 1,
            points = points,
            skippedDates = (rangeDays - points.size).toInt().coerceAtLeast(0),
            aggregated = false,
            calculatedAt = null,
            sources = setOf(HistorySource.LOCAL),
        )
    }
    return mergeHistorySeries(series)
}

/**
 * Samples [BalanceCalculator] at each day's last instant, so the daily series inherits its
 * snapshot and transaction semantics instead of re-deriving them. Days before the first active
 * record have no data and are skipped, never filled with zero.
 */
private fun dailyBalances(
    account: FinancialAccount,
    snapshots: List<BalanceSnapshot>,
    transactions: List<Transaction>,
    request: HistoryRequest,
    zone: TimeZone,
): List<HistoryPoint> {
    val activeSnapshots = snapshots.filter { it.deletedAt == null }
    val activeTransactions = transactions.filter { it.deletedAt == null }
    if (activeSnapshots.isEmpty() && activeTransactions.isEmpty()) return emptyList()
    val currency = account.currencyCode
    if (activeSnapshots.any { it.amount.currencyCode != currency }) return emptyList()
    if (activeTransactions.any { it.amount.currencyCode != currency }) return emptyList()
    val firstRecord = (activeSnapshots.map { it.occurredAt } + activeTransactions.map { it.occurredAt }).min()
    val points = ArrayList<HistoryPoint>()
    var day = request.startDate
    while (day <= request.endDate) {
        // The day's end is the exclusive start of the next day, so a record in that day counts.
        val dayEnd = day.plusDays(1).atTime(LocalTime(0, 0)).toInstant(zone)
        if (dayEnd <= firstRecord) {
            day = day.plusDays(1)
            continue
        }
        val amount = try {
            BalanceCalculator.calculate(account, activeSnapshots, activeTransactions, dayEnd.minus(1, DateTimeUnit.NANOSECOND))
        } catch (_: CurrencyMismatchException) {
            return emptyList()
        }
        points += HistoryPoint(day, amountInMajorUnits(amount))
        day = day.plusDays(1)
    }
    return points
}

private fun amountInMajorUnits(money: Money): BigDecimal =
    BigDecimal.parseString(decimalText(money.minorUnits, money.scale))

/**
 * Adds one total over every currency, converted to [targetCurrency] with the current rate
 * snapshot. Dates are unioned exactly as [mergeHistorySeries] does, so a currency with no
 * valuation on a day contributes zero rather than shortening the total: the two chip kinds must
 * agree, because they are two views of the same card. A missing rate still removes the total
 * instead of guessing one. The result is flagged by [HistorySeries.TOTAL_SERIES_ID] so the card
 * back can label it as converted at current rates.
 */
internal fun withTotalSeries(history: CardHistory, targetCurrency: String?, rates: FxRates?): CardHistory {
    // Idempotent: a history that already carries a total is returned untouched, so re-applying it
    // after a cache hit or a recomposition can never stack a second total series.
    if (history.total != null) return history
    // Every series carries at least one point by construction (see remoteHistorySeries and
    // localHistorySeries), so a currency that exists is a currency with data.
    val series = history.series
    if (series.size < 2 || rates == null) return history
    if (series.map { it.currency }.distinct().size < 2) return history
    val target = targetCurrency?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return history
    val targetRate = rates.rate(target) ?: return history
    val targetScale = (Platform.currencyFractionDigits(target) ?: 2).coerceAtLeast(0)
    val converted = ArrayList<List<HistoryPoint>>(series.size)
    for (source in series) {
        val sourceRate = rates.rate(source.currency) ?: return history
        converted += source.points.map { point ->
            val value = point.total.multiply(targetRate)
                .divide(sourceRate, DecimalMode(128, RoundingMode.ROUND_HALF_TO_EVEN))
                .roundToDigitPositionAfterDecimalPoint(targetScale.toLong(), RoundingMode.ROUND_HALF_TO_EVEN)
            HistoryPoint(point.date, value)
        }
    }
    val points = sumOverDateUnion(converted)
    if (points.isEmpty()) return history
    val total = HistorySeries(
        id = HistorySeries.TOTAL_SERIES_ID,
        currency = target,
        accountCount = series.sumOf { it.accountCount },
        points = points,
        // Nothing is dropped: a currency without a value on a date contributes zero instead.
        skippedDates = 0,
        aggregated = true,
        calculatedAt = series.mapNotNull { it.calculatedAt }.maxOrNull(),
        sources = series.flatMap { it.sources }.toSet(),
    )
    return history.copy(total = total)
}

/**
 * The series a card back shows as chips, in display order. The converted total leads, because it
 * is the card's whole balance and the number most users want first; the native per-currency series
 * follow. Kept out of the composable so the chip order can be asserted in tests.
 */
internal fun historyChips(history: CardHistory): List<HistorySeries> =
    listOfNotNull(history.total) + history.series

/**
 * Chip id to select for a card. The card back opens on the converted total when one exists,
 * because that is the card's whole balance and the chip sits first in the row. Without a total the
 * card opens on the series matching its own currency, then on whatever series it holds.
 */
internal fun defaultHistoryChipId(history: CardHistory, preferredCurrency: String?): String? {
    val chips = historyChips(history)
    return chips.firstOrNull { it.id == HistorySeries.TOTAL_SERIES_ID }?.id
        ?: chips.firstOrNull { it.currency == preferredCurrency }?.id
        ?: chips.firstOrNull()?.id
}

sealed interface CardHistoryUiState {
    val entryId: String?

    /** The range currently shown or being loaded, so the selector does not blink on refresh. */
    val range: HistoryRange?

    data object Idle : CardHistoryUiState {
        override val entryId: String? = null
        override val range: HistoryRange? = null
    }

    data class Loading(
        override val entryId: String,
        override val range: HistoryRange,
    ) : CardHistoryUiState

    data class Unsupported(
        override val entryId: String,
        val support: HistorySupport,
        val message: TextRef,
    ) : CardHistoryUiState {
        override val range: HistoryRange? = null
    }

    data class Ready(
        override val entryId: String,
        val history: CardHistory,
        val status: HistoryReadStatus,
    ) : CardHistoryUiState {
        override val range: HistoryRange get() = history.request.range
        val fromCache get() = status != HistoryReadStatus.FRESH
        val refreshing get() = status == HistoryReadStatus.REFRESHING
        val offline get() = status == HistoryReadStatus.OFFLINE
    }

    data class Error(
        override val entryId: String,
        val message: TextRef,
        override val range: HistoryRange? = null,
    ) : CardHistoryUiState
}

/**
 * Everything an already-loaded history depends on: the connection and both binding kinds per card.
 * A change to any of them invalidates what the card back is showing, because the request itself
 * would differ. Bindings are sorted per card so an unchanged set never looks like a change.
 */
data class HistoryBindings(
    val connectionId: String? = null,
    val authMode: String? = null,
    val remote: Map<String, List<String>> = emptyMap(),
    val local: Map<String, List<String>> = emptyMap(),
    val url: String? = null,
)

enum class HistoryReadStatus { FRESH, MEMORY, REFRESHING, OFFLINE }

internal class HistoryRefresh(val force: Boolean, val preview: suspend (List<HistorySeries>, Long) -> Unit)

internal data class HistoryLoad(val series: List<HistorySeries>, val cachedAt: Long? = null)

/**
 * Owns one card's history request. Every new request increments a generation, so a late response
 * from a previous card, connection, binding set or range can never replace the current state.
 * A recent memory hit avoids a second network request on a quick flip.
 */
internal class CardHistoryController(
    private val scope: CoroutineScope,
    private val loader: suspend HistoryRefresh.(HistoryRequest) -> HistoryLoad,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val today: () -> LocalDate = { Clock.System.now().toLocalDateTime(currentTimeZone()).date },
) {
    private val _state = MutableStateFlow<CardHistoryUiState>(CardHistoryUiState.Idle)
    val state: StateFlow<CardHistoryUiState> = _state.asStateFlow()

    private var generation = 0
    private var active: HistoryRequest? = null
    private var job: Job? = null
    private val cache = mutableMapOf<String, CardHistory>()

    fun unsupported(entryId: String, support: HistorySupport, message: TextRef) {
        generation++
        job?.cancel()
        active = null
        _state.value = CardHistoryUiState.Unsupported(entryId, support, message)
    }

    fun show(request: HistoryRequest) = load(request, force = false)

    fun retry() {
        active?.let { load(it, force = true) }
    }

    fun changeRange(range: HistoryRange) {
        val request = active ?: return
        if (request.range == range) return
        val date = today()
        show(request.copy(range = range, startDate = date.plus(-(range.windowDays - 1).toInt(), DateTimeUnit.DAY), endDate = date))
    }

    /** Drops the visible state after the connection or bindings change. Cached history is kept. */
    fun reset() {
        generation++
        job?.cancel()
        active = null
        _state.value = CardHistoryUiState.Idle
    }

    /**
     * Clears the visible history whenever the context it was read from changes: the connection, its
     * auth mode, or either binding kind for any card. The first emission only records the baseline,
     * because nothing has been loaded yet; without that guard every card back would be dropped the
     * moment the database produced its initial read.
     *
     * Comparing here rather than at the call site keeps one definition of "the bindings changed" for
     * remote cards, mixed cards and manual-only cards alike. [onInvalidate] runs first, so a
     * binding lookup still in flight cannot re-show the card with the old context.
     */
    fun invalidateOn(context: Flow<HistoryBindings>, onInvalidate: () -> Unit = {}): Job = scope.launch {
        var previous: HistoryBindings? = null
        context.catch { }.collect { current ->
            if (previous != null && previous != current) {
                cache.clear()
                onInvalidate()
                reset()
            }
            previous = current
        }
    }

    private fun load(request: HistoryRequest, force: Boolean) {
        if (!force && active?.cacheKey == request.cacheKey && job?.isActive == true) return
        job?.cancel()
        val current = ++generation
        active = request
        val memory = cache[request.cacheKey]
        if (!force && memory != null && (request.remoteAccountIds.isEmpty() || clock() - memory.fetchedAt in 0L until 300_000L)) {
            _state.value = CardHistoryUiState.Ready(request.entryId, memory, HistoryReadStatus.MEMORY)
            return
        }
        val previous = (_state.value as? CardHistoryUiState.Ready)?.history?.takeIf { it.request == request } ?: memory
        _state.value = if (previous != null) CardHistoryUiState.Ready(request.entryId, previous, HistoryReadStatus.REFRESHING)
            else CardHistoryUiState.Loading(request.entryId, request.range)
        job = scope.launch {
            try {
                val refresh = HistoryRefresh(force) { series, at ->
                    withContext(scope.coroutineContext.minusKey(Job)) {
                        if (current == generation && previous == null) {
                            _state.value = CardHistoryUiState.Ready(request.entryId, CardHistory(request, series, at), HistoryReadStatus.REFRESHING)
                        }
                    }
                }
                val loaded = loader(refresh, request)
                if (current != generation || active?.cacheKey != request.cacheKey) return@launch
                val history = CardHistory(request, loaded.series, loaded.cachedAt ?: clock())
                val status = if (loaded.cachedAt == null) {
                    cache[request.cacheKey] = history
                    HistoryReadStatus.FRESH
                } else {
                    cache.remove(request.cacheKey)
                    HistoryReadStatus.OFFLINE
                }
                _state.value = CardHistoryUiState.Ready(request.entryId, history, status)
            } catch (e: CancellationException) {
                // The repository cancels when the connection or bindings changed. The context
                // observer normally clears state first; if it has not emitted yet, reset here so
                // the visible back asks for the new context instead of staying on Loading.
                if (current == generation && active?.cacheKey == request.cacheKey) {
                    active = null
                    _state.value = CardHistoryUiState.Idle
                }
                throw e
            } catch (e: Exception) {
                if (current != generation || active?.cacheKey != request.cacheKey) return@launch
                cache.remove(request.cacheKey)
                if (previous != null && e is WealthfolioException &&
                    (e.reason == WealthfolioException.Reason.NETWORK || e.reason == WealthfolioException.Reason.TIMEOUT)) {
                    _state.value = CardHistoryUiState.Ready(request.entryId, previous, HistoryReadStatus.OFFLINE)
                    return@launch
                }
                _state.value = CardHistoryUiState.Error(request.entryId, historyErrorMessage(e), request.range)
            }
        }
    }
}

/**
 * Fractional change from [from] to [to], used for the range-start comparison on the card back.
 * Returns null when there is no meaningful denominator; the caller hides the indicator.
 */
internal fun historyChangeFraction(from: BigDecimal, to: BigDecimal): BigDecimal? =
    if (from.signum() == 0) null
    else (to - from).divide(from.abs(), DecimalMode(128, RoundingMode.ROUND_HALF_TO_EVEN))
        .roundToDigitPositionAfterDecimalPoint(6, RoundingMode.ROUND_HALF_TO_EVEN)

internal fun historyErrorMessage(error: Throwable): TextRef = when (error) {
    is WealthfolioException -> when (error.reason) {
        WealthfolioException.Reason.AUTH -> TextRef.Resource(CardfolioResources.string.history_error_auth)
        WealthfolioException.Reason.INCOMPATIBLE -> TextRef.Resource(CardfolioResources.string.history_error_incompatible)
        WealthfolioException.Reason.NETWORK -> TextRef.Resource(CardfolioResources.string.history_error_network)
        WealthfolioException.Reason.TIMEOUT -> TextRef.Resource(CardfolioResources.string.history_error_timeout)
        WealthfolioException.Reason.TLS -> TextRef.Resource(CardfolioResources.string.history_error_tls)
        else -> TextRef.Resource(CardfolioResources.string.history_error_generic)
    }
    else -> error.message?.takeIf { it.isNotBlank() }?.let(TextRef::Raw)
        ?: TextRef.Resource(CardfolioResources.string.history_error_generic)
}
