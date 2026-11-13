package com.shettydev.cardfolio

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal val CURRENT_PROFILE = stringPreferencesKey("current_profile")
internal val HIDE_BALANCES = booleanPreferencesKey("hide_balances")
internal val PRIMARY_CURRENCY = stringPreferencesKey("primary_currency")

/** Lock before any Room transaction that also modifies preferences or card image files. */
internal object DataSafetyCoordinator {
    private val mutex = Mutex()

    suspend fun <T> locked(block: suspend () -> T): T = mutex.withLock { block() }
}
