package com.shettydev.cardfolio.fx

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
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

import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FxRateRepositoryTest {
    private class Source(var failure: Boolean = false) : FxSource {
        var calls = 0
        override suspend fun fetch(now: Long): FxRates {
            calls++
            if (failure) error("offline")
            return FxRates(mapOf("EUR" to BigDecimal.ONE, "CNY" to "7.5".toBigDecimal()), now)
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
            assertEquals("7.5".toBigDecimal(), first.rates.value?.perEur?.get("CNY"))
            assertFalse(first.rates.value!!.stale)
            first.refreshIfNeeded()
            assertEquals(1, source.calls)

            now += 25L * 60 * 60 * 1000
            source.failure = true
            val second = FxRateRepository(settings, source) { now }
            second.refreshIfNeeded()
            assertNotNull(second.rates.value)
            assertTrue(second.rates.value!!.stale)
            assertEquals("7.5".toBigDecimal(), second.rates.value?.perEur?.get("CNY"))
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
            assertEquals("7.5".toBigDecimal(), repository.rates.value?.perEur?.get("CNY"))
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
            assertNull(repository.refreshIfNeeded())
            assertNull(repository.rates.value)
        } finally {
            scope.cancel()
            file.delete()
        }
    }

    @Test fun loadCachedReadsTheSnapshotWithoutNetworkAndRefreshReportsStale() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "fx-${UUID.randomUUID()}.preferences_pb")
        val settings = PreferenceDataStoreFactory.create(scope = scope) { file }
        var now = 1_000L
        try {
            val writer = Source()
            FxRateRepository(settings, writer) { now }.refreshIfNeeded()
            assertEquals(1, writer.calls)

            now += 25L * 60 * 60 * 1000
            val offline = Source(failure = true)
            val reader = FxRateRepository(settings, offline) { now }
            reader.loadCached()
            assertEquals("7.5".toBigDecimal(), reader.rates.value?.perEur?.get("CNY"))
            assertEquals(0, offline.calls)

            val snapshot = reader.refreshIfNeeded()
            assertNotNull(snapshot)
            assertTrue(snapshot!!.stale)
            assertEquals(1, offline.calls)
            assertEquals("7.5".toBigDecimal(), reader.rates.value?.perEur?.get("CNY"))
        } finally {
            scope.cancel()
            file.delete()
        }
    }

    @Test fun freshCacheSkipsTheNetworkAndReturnsTheSnapshot() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "fx-${UUID.randomUUID()}.preferences_pb")
        val settings = PreferenceDataStoreFactory.create(scope = scope) { file }
        try {
            val writer = Source()
            FxRateRepository(settings, writer) { 1_000L }.refreshIfNeeded()
            assertEquals(1, writer.calls)

            val offline = Source(failure = true)
            val snapshot = FxRateRepository(settings, offline) { 2_000L }.refreshIfNeeded()
            assertNotNull(snapshot)
            assertFalse(snapshot!!.stale)
            assertEquals(0, offline.calls)
        } finally {
            scope.cancel()
            file.delete()
        }
    }

    @Test fun failedForcedRefreshKeepsAYoungCacheUsable() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "fx-${UUID.randomUUID()}.preferences_pb")
        val settings = PreferenceDataStoreFactory.create(scope = scope) { file }
        var now = 1_000L
        try {
            val writer = Source()
            FxRateRepository(settings, writer) { now }.refreshIfNeeded()
            assertEquals(1, writer.calls)

            now += 6L * 60 * 60 * 1000
            val offline = Source(failure = true)
            val repository = FxRateRepository(settings, offline) { now }
            val snapshot = repository.refreshIfNeeded(force = true)
            assertNotNull(snapshot)
            assertFalse(snapshot!!.stale)
            assertEquals("7.5".toBigDecimal(), repository.rates.value?.perEur?.get("CNY"))
            assertEquals(1, offline.calls)
        } finally {
            scope.cancel()
            file.delete()
        }
    }
}
