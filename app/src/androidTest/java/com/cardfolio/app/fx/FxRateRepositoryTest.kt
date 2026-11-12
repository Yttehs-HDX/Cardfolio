package com.cardfolio.app.fx

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.math.BigDecimal
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FxRateRepositoryTest {
    private class Source(var failure: Boolean = false) : FxSource {
        var calls = 0
        override suspend fun fetch(now: Long): FxRates {
            calls++
            if (failure) error("offline")
            return FxRates(mapOf("EUR" to BigDecimal.ONE, "CNY" to BigDecimal("7.5")), now)
        }
    }

    @Test fun cachesRatesAndUsesStaleDataWhenOffline() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "fx-${UUID.randomUUID()}.preferences_pb")
        val settings = PreferenceDataStoreFactory.create(scope = scope) { file }
        var now = 1_000L
        try {
            val source = Source()
            val first = FxRateRepository(settings, source) { now }
            first.refreshIfNeeded()
            assertEquals(BigDecimal("7.5"), first.rates.value?.perEur?.get("CNY"))
            assertFalse(first.rates.value!!.stale)
            first.refreshIfNeeded()
            assertEquals(1, source.calls)

            now += 25L * 60 * 60 * 1000
            source.failure = true
            val second = FxRateRepository(settings, source) { now }
            second.refreshIfNeeded()
            assertNotNull(second.rates.value)
            assertTrue(second.rates.value!!.stale)
            assertEquals(BigDecimal("7.5"), second.rates.value?.perEur?.get("CNY"))
        } finally {
            scope.cancel()
            file.delete()
        }
    }

    @Test fun retriesAfterFailureAndLoadsFreshRates() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "fx-${UUID.randomUUID()}.preferences_pb")
        val settings = PreferenceDataStoreFactory.create(scope = scope) { file }
        try {
            val source = Source(failure = true)
            val repository = FxRateRepository(settings, source) { 1_000L }
            repository.refreshIfNeeded()
            assertNull(repository.rates.value)

            source.failure = false
            repository.refreshIfNeeded()
            assertNotNull(repository.rates.value)
            assertFalse(repository.rates.value!!.stale)
            assertEquals(BigDecimal("7.5"), repository.rates.value?.perEur?.get("CNY"))
            assertEquals(2, source.calls)
        } finally {
            scope.cancel()
            file.delete()
        }
    }

    @Test fun noCacheAndNoNetworkLeavesRatesUnavailable() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "fx-${UUID.randomUUID()}.preferences_pb")
        val settings = PreferenceDataStoreFactory.create(scope = scope) { file }
        try {
            val repository = FxRateRepository(settings, Source(failure = true)) { 1 }
            repository.refreshIfNeeded()
            assertNull(repository.rates.value)
        } finally {
            scope.cancel()
            file.delete()
        }
    }
}
