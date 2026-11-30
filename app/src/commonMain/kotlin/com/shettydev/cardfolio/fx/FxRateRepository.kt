package com.shettydev.cardfolio.fx

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.wealthfolio.RemoteJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun interface FxSource {
    suspend fun fetch(now: Long): FxRates
}

/**
 * Loads and caches ECB reference rates. Cached rates are reused for a day, and a stale cache
 * remains usable (marked [FxRates.stale]) when the network is unavailable.
 */
class FxRateRepository internal constructor(
    private val settings: DataStore<Preferences>,
    private val source: FxSource = FxSource { now -> FrankfurterClient().fetch(now) },
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutableRates = MutableStateFlow<FxRates?>(null)
    val rates: StateFlow<FxRates?> = mutableRates.asStateFlow()
    private val mutex = Mutex()
    private var cacheLoaded = false

    /** Loads the persisted snapshot once. Local only; never touches the network. */
    suspend fun loadCached() {
        mutex.withLock { loadCacheLocked() }
    }

    /**
     * Refreshes rates when the cache is stale or missing and returns the snapshot in use, or null
     * when no rates are usable. Network and storage failures leave the previous snapshot in place
     * so callers can keep converting with stale data; cancellation still propagates.
     */
    suspend fun refreshIfNeeded(force: Boolean = false): FxRates? = mutex.withLock {
        loadCacheLocked()
        val current = mutableRates.value
        val now = clock()
        if (!force && current != null && !current.stale && now >= current.fetchedAt && now - current.fetchedAt < FRESH_MILLIS) {
            return@withLock current
        }
        val fresh = try {
            source.fetch(now)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (fresh != null) {
            mutableRates.value = fresh
            // A failed cache write must not discard rates that are already usable in memory.
            runCatching { saveCache(fresh) }
            return@withLock fresh
        }
        val stale = current?.let { snapshot ->
            // A failed refresh must not invalidate a snapshot that is still within its cache
            // window; keep using it and try again on the regular cadence.
            if (now - snapshot.fetchedAt >= FRESH_MILLIS) snapshot.copy(stale = true) else snapshot
        }
        if (stale != null) mutableRates.value = stale
        stale
    }

    private suspend fun loadCacheLocked() {
        if (cacheLoaded) return
        cacheLoaded = true
        val values = try {
            settings.data.first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        val raw = values[FX_RATES] ?: return
        val fetchedAt = values[FX_FETCHED_AT] ?: return
        val parsed = runCatching {
            val root = RemoteJson.parse(raw) as? JsonObject ?: throw IllegalArgumentException("Invalid FX cache")
            val perEur = linkedMapOf<String, BigDecimal>()
            root.forEach { (code, value) ->
                val rate = (value as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toBigDecimal()
                    ?: throw IllegalArgumentException("Invalid FX cache")
                require(code.matches(Regex("[A-Z]{3}")) && rate.signum() > 0)
                perEur[code] = rate
            }
            require(perEur.isNotEmpty())
            perEur["EUR"] = BigDecimal.ONE
            FxRates(perEur, fetchedAt)
        }.getOrNull() ?: return
        mutableRates.value = parsed
    }

    private suspend fun saveCache(rates: FxRates) {
        val json = buildJsonObject {
            rates.perEur.filterKeys { it != "EUR" }.entries.sortedBy { it.key }.forEach { (code, rate) ->
                put(code, rate.toPlainString())
            }
        }
        settings.edit {
            it[FX_RATES] = json.toString()
            it[FX_FETCHED_AT] = rates.fetchedAt
        }
    }

    private companion object {
        const val FRESH_MILLIS = 24L * 60 * 60 * 1000
        val FX_RATES = stringPreferencesKey("fx_rates_per_eur")
        val FX_FETCHED_AT = longPreferencesKey("fx_rates_fetched_at")
    }
}
