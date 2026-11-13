package com.shettydev.cardfolio

import androidx.annotation.StringRes
import com.shettydev.cardfolio.wealthfolio.RemoteAccountHistory
import com.shettydev.cardfolio.wealthfolio.RemoteValueStatus
import com.shettydev.cardfolio.wealthfolio.WealthfolioException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

/**
 * Windows are inclusive calendar-day counts. [DAY] requests yesterday and today so the back can
 * show a one-day change from a real baseline, while the chip keeps the shorter "1天" label.
 */
enum class HistoryRange(val windowDays: Long, @StringRes val labelRes: Int) {
    DAY(2, R.string.history_range_day),
    WEEK(7, R.string.history_range_week),
    MONTH(30, R.string.history_range_month),
    QUARTER(90, R.string.history_range_quarter),
    YEAR(365, R.string.history_range_year),
}

data class HistoryRequest(
    val entryId: String,
    val connectionId: String,
    val accountIds: List<String>,
    val range: HistoryRange,
    val startDate: LocalDate,
    val endDate: LocalDate,
) {
    val cacheKey: String
        get() = listOf(entryId, connectionId, accountIds.joinToString(","), startDate.toString(), endDate.toString())
            .joinToString("|")

    companion object {
        fun create(
            entryId: String,
            connectionId: String,
            accountIds: Collection<String>,
            range: HistoryRange,
            today: LocalDate = LocalDate.now(),
        ): HistoryRequest {
            val ids = accountIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
            require(ids.isNotEmpty()) { "No remote account bound" }
            return HistoryRequest(
                entryId,
                connectionId,
                ids,
                range,
                today.minusDays(range.windowDays - 1),
                today,
            )
        }
    }
}

data class HistoryPoint(val date: LocalDate, val total: BigDecimal)

data class HistorySeries(
    val currency: String,
    val accountCount: Int,
    val points: List<HistoryPoint>,
    val skippedDates: Int,
    val aggregated: Boolean,
    val calculatedAt: String?,
)

data class CardHistory(
    val request: HistoryRequest,
    val series: List<HistorySeries>,
    val fetchedAt: Long,
)

/** Account metadata needed to decide whether upstream has a usable valuation history. */
data class HistoryAccount(val id: String, val currency: String, val type: String)

enum class HistorySupport {
    SUPPORTED,
    MANUAL,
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
    isRemote: Boolean,
    connectionAuthMode: String?,
    boundAccountIds: Set<String>,
    accounts: Map<String, HistoryAccount>,
): HistorySupport {
    if (!isRemote) return HistorySupport.MANUAL
    if (connectionAuthMode == null) return HistorySupport.NO_CONNECTION
    if (boundAccountIds.isEmpty()) return HistorySupport.UNBOUND
    if (connectionAuthMode != "REST") return HistorySupport.MCP
    if (boundAccountIds.any { it !in accounts }) return HistorySupport.MISSING_ACCOUNT
    val bound = boundAccountIds.map { accounts.getValue(it) }
    val types = bound.map { it.type.trim().uppercase(Locale.ROOT) }.toSet()
    if ("CREDIT_CARD" in types) return HistorySupport.CREDIT_CARD
    if (types.any { it !in setOf("CASH", "SECURITIES", "CRYPTOCURRENCY") }) return HistorySupport.UNSUPPORTED_ACCOUNT
    return HistorySupport.SUPPORTED
}

@StringRes
fun historySupportMessageRes(support: HistorySupport): Int = when (support) {
    HistorySupport.MANUAL -> R.string.history_message_manual
    HistorySupport.NO_CONNECTION -> R.string.history_message_no_connection
    HistorySupport.UNBOUND -> R.string.history_message_unbound
    HistorySupport.MCP -> R.string.history_message_mcp
    HistorySupport.MISSING_ACCOUNT -> R.string.history_message_missing_account
    HistorySupport.CREDIT_CARD -> R.string.history_message_credit_card
    HistorySupport.UNSUPPORTED_ACCOUNT -> R.string.history_message_unsupported_account
    HistorySupport.SUPPORTED -> 0
}

/**
 * Groups upstream account histories by currency. Different currencies are never added together.
 *
 * Multiple accounts in one currency are summed only on dates where every account has a complete
 * valuation. Missing or partial dates are skipped, never filled with zero or with a value from
 * another day. A single account keeps every complete date it returned.
 */
internal fun aggregateCardHistory(
    histories: List<RemoteAccountHistory>,
    request: HistoryRequest,
    fetchedAt: Long,
): CardHistory {
    val byId = LinkedHashMap<String, RemoteAccountHistory>()
    histories.forEach { history ->
        require(byId.put(history.accountId, history) == null) { "Duplicate account history" }
        require(history.accountId in request.accountIds) { "Unexpected account history" }
    }
    val series = byId.values
        .groupBy { it.currency.trim().uppercase(Locale.ROOT) }
        .toSortedMap()
        .map { (currency, accounts) ->
            if (accounts.size == 1) singleSeries(currency, accounts.single())
            else mergedSeries(currency, accounts.sortedBy { it.accountId })
        }
    return CardHistory(request, series, fetchedAt)
}

private fun singleSeries(currency: String, history: RemoteAccountHistory): HistorySeries {
    val complete = history.points.filter { it.status == RemoteValueStatus.COMPLETE }
    return HistorySeries(
        currency = currency,
        accountCount = 1,
        points = complete.sortedBy { it.date }.map { HistoryPoint(it.date, it.totalValue) },
        skippedDates = history.points.size - complete.size,
        aggregated = false,
        calculatedAt = history.points.mapNotNull { it.calculatedAt }.maxOrNull(),
    )
}

private fun mergedSeries(currency: String, histories: List<RemoteAccountHistory>): HistorySeries {
    val allDates = histories.flatMap { history -> history.points.map { it.date } }.toSet()
    val completeByAccount = histories.map { history ->
        history.points.filter { it.status == RemoteValueStatus.COMPLETE }.associateBy { it.date }
    }
    var common = completeByAccount.first().keys
    completeByAccount.drop(1).forEach { common = common intersect it.keys }
    val points = common.sorted().map { date ->
        val total = completeByAccount.fold(BigDecimal.ZERO) { sum, values -> sum + values.getValue(date).totalValue }
        HistoryPoint(date, total)
    }
    return HistorySeries(
        currency = currency,
        accountCount = histories.size,
        points = points,
        skippedDates = allDates.size - common.size,
        aggregated = true,
        calculatedAt = histories.flatMap { it.points }.mapNotNull { it.calculatedAt }.maxOrNull(),
    )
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
        val fromCache: Boolean,
    ) : CardHistoryUiState {
        override val range: HistoryRange get() = history.request.range
    }

    data class Error(
        override val entryId: String,
        val message: TextRef,
        override val range: HistoryRange? = null,
    ) : CardHistoryUiState
}

/**
 * Owns one card's history request. Every new request increments a generation, so a late response
 * from a previous card, connection, binding set or range can never replace the current state.
 * Successful responses are cached for this ViewModel's lifetime; flipping the card again does not
 * touch the network and the UI can show the original read time.
 */
internal class CardHistoryController(
    private val scope: CoroutineScope,
    private val loader: suspend (HistoryRequest) -> List<RemoteAccountHistory>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val today: () -> LocalDate = { LocalDate.now() },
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

    fun show(request: HistoryRequest) {
        val cached = cache[request.cacheKey]
        if (cached != null) {
            active = request
            generation++
            job?.cancel()
            _state.value = CardHistoryUiState.Ready(request.entryId, cached, fromCache = true)
            return
        }
        load(request, force = false)
    }

    fun retry() {
        active?.let { load(it, force = true) }
    }

    fun changeRange(range: HistoryRange) {
        val request = active ?: return
        if (request.range == range) return
        val date = today()
        show(request.copy(range = range, startDate = date.minusDays(range.windowDays - 1), endDate = date))
    }

    /** Drops the visible state after the connection or bindings change. Cached history is kept. */
    fun reset() {
        generation++
        job?.cancel()
        active = null
        _state.value = CardHistoryUiState.Idle
    }

    private fun load(request: HistoryRequest, force: Boolean) {
        if (force) cache.remove(request.cacheKey)
        else if (active?.cacheKey == request.cacheKey &&
            (_state.value is CardHistoryUiState.Loading || _state.value is CardHistoryUiState.Ready)
        ) return
        job?.cancel()
        val current = ++generation
        active = request
        _state.value = CardHistoryUiState.Loading(request.entryId, request.range)
        job = scope.launch {
            try {
                val histories = loader(request)
                if (current != generation || active?.cacheKey != request.cacheKey) return@launch
                val history = aggregateCardHistory(histories, request, clock())
                cache[request.cacheKey] = history
                _state.value = CardHistoryUiState.Ready(request.entryId, history, fromCache = false)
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
    else (to - from).divide(from.abs(), 6, java.math.RoundingMode.HALF_EVEN)

internal fun historyErrorMessage(error: Throwable): TextRef = when (error) {
    is WealthfolioException -> when (error.reason) {
        WealthfolioException.Reason.AUTH -> TextRef.Resource(R.string.history_error_auth)
        WealthfolioException.Reason.INCOMPATIBLE -> TextRef.Resource(R.string.history_error_incompatible)
        WealthfolioException.Reason.NETWORK -> TextRef.Resource(R.string.history_error_network)
        WealthfolioException.Reason.TIMEOUT -> TextRef.Resource(R.string.history_error_timeout)
        WealthfolioException.Reason.TLS -> TextRef.Resource(R.string.history_error_tls)
        else -> TextRef.Resource(R.string.history_error_generic)
    }
    else -> error.message?.takeIf { it.isNotBlank() }?.let(TextRef::Raw)
        ?: TextRef.Resource(R.string.history_error_generic)
}

