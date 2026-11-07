package com.cardfolio.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cardfolio.app.finance.ProfileSource
import com.cardfolio.app.wealthfolio.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteDataTest {
    private lateinit var db: WalletDatabase
    private lateinit var context: Context
    @Before fun setup() { context = ApplicationProvider.getApplicationContext(); db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).build() }
    @After fun close() { db.close() }
    @Test fun remoteMappingsAreScopedAndCacheSurvivesUnbind() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("a", "A", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.insertProfile(Profile("b", "B", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Shared", "", "").toEntity(), true, "a")
        wallet.addToProfile("b", "e")
        val a = RemoteConnectionEntity("ca", "a", "https://a.example", "ra", false, null, false)
        val b = RemoteConnectionEntity("cb", "b", "https://b.example", "rb", false, null, false)
        remote.insertConnection(a); remote.insertConnection(b)
        remote.replaceCache(a, listOf(RemoteAccountEntity("ca", "acc-a", "A", "USD", "CASH", "12.34", "现金余额", null)), 100, false)
        remote.replaceCache(b, listOf(RemoteAccountEntity("cb", "acc-b", "B", "TWD", "CASH", "56", "现金余额", null)), 200, false)
        val repository = RemoteRepository(context, db)
        repository.bind("a", "e", "acc-a"); repository.bind("b", "e", "acc-b")
        try { repository.bind("a", "e", "acc-b"); fail("cross-profile binding accepted") } catch (_: IllegalArgumentException) { }
        assertEquals("acc-a", remote.observeBinding("a", "e").first()!!.accountId)
        assertEquals("acc-b", remote.observeBinding("b", "e").first()!!.accountId)
        repository.bind("a", "e", null)
        assertNull(remote.observeBinding("a", "e").first())
        assertEquals("12.34", remote.observeAccounts("ca").first().single().value)
        wallet.removeFromProfile("a", "e")
        assertNotNull(remote.observeBinding("b", "e").first())
        wallet.deleteProfile("a")
        assertNull(remote.connection("a"))
        assertEquals("56", remote.observeAccounts("cb").first().single().value)
    }
    @Test fun credentialsUseKeystoreAndCanBeRemoved() {
        val id = "test-${System.nanoTime()}"; val store = SecretStore(context)
        try {
            store.save(id, "example-test-token")
            assertEquals("example-test-token", store.load(id))
            assertFalse(context.getSharedPreferences("wealthfolio_secrets", Context.MODE_PRIVATE).getString(id, "")!!.contains("example-test-token"))
            store.delete(id); assertNull(store.load(id))
        } finally { store.delete(id) }
    }
    @Test fun failedRefreshKeepsLastSuccessfulCache() = runBlocking {
        val id = "test-${System.nanoTime()}"
        val store = SecretStore(context)
        try {
            db.walletDao().insertProfile(Profile("remote", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            val connection = RemoteConnectionEntity(id, "remote", "https://unreachable.invalid", "profile", false, null, false)
            db.remoteDao().insertConnection(connection)
            val cached = RemoteAccountEntity(id, "a", "Cash", "USD", "CASH", "12.34", "现金余额", null)
            db.remoteDao().replaceCache(connection, listOf(cached), 123, false)
            store.save(id, "test-token")
            try { RemoteRepository(context, db).refresh("remote"); fail("expected connection failure") } catch (_: WealthfolioException) { }
            assertEquals(cached, db.remoteDao().observeAccounts(id).first().single())
            assertEquals(123L, db.remoteDao().connection("remote")!!.syncedAt)
        } finally { store.delete(id) }
    }
}
