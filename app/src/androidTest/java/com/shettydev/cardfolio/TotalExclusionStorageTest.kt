package com.shettydev.cardfolio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.data.FinancialAccountEntity
import com.shettydev.cardfolio.wealthfolio.RemoteConnectionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TotalExclusionStorageTest {
    private lateinit var context: Context
    private lateinit var db: WalletDatabase

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(NAME)
        db = Room.databaseBuilder(context, WalletDatabase::class.java, NAME)
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .build()
    }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(NAME)
    }

    @Test fun togglingAccountExclusionUpdatesObservedSetPerProfile() = runBlocking {
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        dao.insertProfile(Profile("q", "Other").toEntity())
        db.financeDao().insertAccount(account("p", "manual"))
        db.financeDao().insertAccount(account("q", "other"))
        db.remoteDao().insertConnection(connection("p", "connection"))
        val manual = AccountIdentity(AccountSource.MANUAL, "p", null, "manual")
        val remote = AccountIdentity(AccountSource.REMOTE, "p", "connection", "remote-account")

        assertTrue(dao.observeExcludedAccounts("p").first().isEmpty())
        dao.setAccountIncluded(manual, false)
        dao.setAccountIncluded(remote, false)
        dao.setAccountIncluded(manual, false)
        assertEquals(setOf(manual, remote), dao.observeExcludedAccounts("p").first())
        assertTrue(dao.observeExcludedAccounts("q").first().isEmpty())

        dao.setAccountIncluded(manual, true)
        assertEquals(setOf(remote), dao.observeExcludedAccounts("p").first())
        dao.setAccountIncluded(remote, true)
        assertTrue(dao.observeExcludedAccounts("p").first().isEmpty())
    }

    @Test fun deletingAccountOrConnectionCascadesExclusions() = runBlocking {
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        db.financeDao().insertAccount(account("p", "manual"))
        db.remoteDao().insertConnection(connection("p", "connection"))
        val manual = AccountIdentity(AccountSource.MANUAL, "p", null, "manual")
        val remote = AccountIdentity(AccountSource.REMOTE, "p", "connection", "remote-account")
        dao.setAccountIncluded(manual, false)
        dao.setAccountIncluded(remote, false)

        db.financeDao().deleteAccountRow("p", "manual")
        assertEquals(setOf(remote), dao.observeExcludedAccounts("p").first())

        db.remoteDao().deleteConnection("connection")
        assertTrue(dao.observeExcludedAccounts("p").first().isEmpty())
    }

    private fun account(profileId: String, id: String) = FinancialAccountEntity(
        id = id,
        profileId = profileId,
        name = id,
        category = "CASH",
        kind = "ASSET",
        currencyCode = "USD",
        sourceType = "MANUAL",
        archived = false,
        createdAt = 0,
        updatedAt = 0,
    )

    private fun connection(profileId: String, id: String) = RemoteConnectionEntity(
        id = id,
        profileId = profileId,
        url = "https://example.invalid",
        remoteProfileId = "remote",
        skipTls = false,
        syncedAt = null,
        truncated = false,
    )

    private companion object {
        const val NAME = "total-exclusion-storage-test.db"
    }
}
