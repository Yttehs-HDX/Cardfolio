package com.shettydev.cardfolio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.ArchivedAccountException
import com.shettydev.cardfolio.finance.BalanceManagementPolicy
import com.shettydev.cardfolio.finance.DuplicateBindingException
import com.shettydev.cardfolio.finance.ManualBalanceProvider
import com.shettydev.cardfolio.finance.ReadOnlyBalanceAccountException
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.MoneyParseException
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.finance.data.RoomAccountBindingRepository
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import com.shettydev.cardfolio.wealthfolio.RemoteBindingEntity
import com.shettydev.cardfolio.wealthfolio.RemoteConnectionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.minus
import kotlinx.datetime.plus

@RunWith(AndroidJUnit4::class)
class BalanceManagementLedgerTest {
    private lateinit var context: Context
    private lateinit var db: WalletDatabase
    private lateinit var accounts: RoomFinancialAccountRepository
    private lateinit var events: RoomBalanceEventRepository
    private lateinit var bindings: RoomAccountBindingRepository
    private val now: Instant = Clock.System.now()

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).build()
        accounts = RoomFinancialAccountRepository(db, db.financeDao())
        events = RoomBalanceEventRepository(db, db.financeDao())
        bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
    }

    @After fun cleanup() {
        db.close()
    }

    @Test fun snapshotThenIncomeAndExpenseFollowTimeBoundary() = runBlocking {
        createProfile("p")
        createEntry("p", "card")
        val account = accounts.createAccount("p", "Checking", com.shettydev.cardfolio.finance.AccountCategory.BANK, com.shettydev.cardfolio.finance.AccountKind.ASSET, "USD")
        bindings.bind("p", "card", account.id)
        val snapshotAt = now.minus(3600, DateTimeUnit.SECOND)
        events.addSnapshot("p", account.id, snapshotAt, Money.parse("100.00", "USD"))
        events.addTransaction("p", account.id, snapshotAt.plus(1, DateTimeUnit.MILLISECOND), Money.parse("25.00", "USD"), TransactionKind.INCOME)
        events.addTransaction(
            "p",
            account.id,
            snapshotAt.plus(1800, DateTimeUnit.SECOND),
            BalanceManagementPolicy.transactionAmount("10.00", "USD", TransactionKind.EXPENSE),
            TransactionKind.EXPENSE,
        )
        events.addTransaction("p", account.id, snapshotAt, Money.parse("9.00", "USD"), TransactionKind.INCOME)
        // Same instant as the snapshot must not be counted twice.
        assertEquals(Money.parse("115.00", "USD"), events.balance("p", account.id, now))
    }

    @Test fun multiCurrencyAccountsKeepOriginalCurrenciesAndFractionRules() = runBlocking {
        createProfile("p")
        createEntry("p", "card")
        val cny = accounts.createAccount("p", "人民币账户", com.shettydev.cardfolio.finance.AccountCategory.BANK, com.shettydev.cardfolio.finance.AccountKind.ASSET, "CNY")
        val usd = accounts.createAccount("p", "Dollar", com.shettydev.cardfolio.finance.AccountCategory.BANK, com.shettydev.cardfolio.finance.AccountKind.ASSET, "USD")
        bindings.setBindings("p", "card", setOf(cny.id, usd.id), null)
        events.addSnapshot("p", cny.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("1000.00", "CNY"))
        events.addSnapshot("p", usd.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("100.00", "USD"))
        events.addTransaction("p", cny.id, now.minus(30, DateTimeUnit.SECOND), Money.parse("12.34", "CNY"), TransactionKind.INCOME)
        events.addTransaction(
            "p",
            usd.id,
            now.minus(30, DateTimeUnit.SECOND),
            BalanceManagementPolicy.transactionAmount("5.67", "USD", TransactionKind.EXPENSE),
            TransactionKind.EXPENSE,
        )

        assertEquals(
            mapOf("CNY" to Money.parse("1012.34", "CNY"), "USD" to Money.parse("94.33", "USD")),
            bindings.summary("p", now),
        )
        assertEquals(Money.parse("1012.34", "CNY"), events.balance("p", cny.id, now))
        assertEquals(Money.parse("94.33", "USD"), events.balance("p", usd.id, now))

        assertThrows<MoneyParseException> { Money.parse("1.005", "USD") }
        assertThrows<MoneyParseException> { Money.parse("100.5", "JPY") }
        assertEquals(0, Money.parse("100", "JPY").scale)
    }

    @Test fun duplicateBindingSharesOneLedgerWithoutCopyingIt() = runBlocking {
        createProfile("p")
        createEntry("p", "card-1")
        createEntry("p", "card-2")
        val account = accounts.createAccount("p", "Shared", com.shettydev.cardfolio.finance.AccountCategory.BANK, com.shettydev.cardfolio.finance.AccountKind.ASSET, "USD")
        bindings.bind("p", "card-1", account.id)
        val conflict = assertThrows<DuplicateBindingException> { bindings.bind("p", "card-2", account.id) }
        bindings.bind("p", "card-2", account.id, conflict.conflicts.map { it.identity }.toSet())

        events.addSnapshot("p", account.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("50.00", "USD"))
        val shared = ManualBalanceProvider(accounts, events).observe("p").first()[account.id]
        assertEquals(Money.parse("50.00", "USD"), shared?.amount)
        assertEquals(2, bindings.bindings("p", account.id).size)
        assertEquals(mapOf("USD" to Money.parse("50.00", "USD")), bindings.summary("p", now))
    }

    @Test fun creatingAndBindingAnAccountUpdatesTheSharedBalance() = runBlocking {
        createProfile("p")
        createEntry("p", "card")
        val account = accounts.createAccount("p", "New manual", com.shettydev.cardfolio.finance.AccountCategory.BANK, com.shettydev.cardfolio.finance.AccountKind.ASSET, "EUR")
        bindings.setBindings("p", "card", setOf(account.id), null)
        events.addSnapshot("p", account.id, now.minus(30, DateTimeUnit.SECOND), Money.parse("75.50", "EUR"))

        val emitted = ManualBalanceProvider(accounts, events).observe("p")
            .first { it[account.id]?.amount != null }
        assertEquals(Money.parse("75.50", "EUR"), emitted[account.id]?.amount)
        assertEquals(listOf("card"), bindings.bindings("p", account.id).map { it.entryId })
    }

    @Test fun wealthfolioProfileAllowsLocalLedgerUntilTheCardIsRemotelyBound() = runBlocking {
        db.walletDao().insertProfile(Profile("remote", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        createEntry("remote", "card")
        val account = accounts.createAccountAndBind(
            "remote",
            "card",
            "Local cash",
            com.shettydev.cardfolio.finance.AccountCategory.BANK,
            com.shettydev.cardfolio.finance.AccountKind.ASSET,
            "USD",
        )
        events.addSnapshot("remote", account.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("20.00", "USD"))
        assertEquals(Money.parse("20.00", "USD"), events.balance("remote", account.id, now))

        db.remoteDao().insertConnection(
            RemoteConnectionEntity(
                id = "connection",
                profileId = "remote",
                url = "https://example.invalid",
                remoteProfileId = "profile",
                skipTls = false,
                syncedAt = null,
                truncated = false,
            )
        )
        db.remoteDao().putBinding(RemoteBindingEntity("remote", "card", "connection", "remote-account"))

        assertThrows<ReadOnlyBalanceAccountException> {
            events.addSnapshot("remote", account.id, now, Money.parse("30.00", "USD"))
        }
        assertThrows<ReadOnlyBalanceAccountException> {
            events.addTransaction(
                "remote",
                account.id,
                now,
                Money.parse("1.00", "USD"),
                TransactionKind.INCOME,
            )
        }
        assertThrows<ReadOnlyBalanceAccountException> {
            accounts.createAccountAndBind(
                "remote",
                "card",
                "Blocked",
                com.shettydev.cardfolio.finance.AccountCategory.BANK,
                com.shettydev.cardfolio.finance.AccountKind.ASSET,
                "USD",
            )
        }
        // The remote binding wins, but the local history is still readable.
        assertEquals(Money.parse("20.00", "USD"), events.balance("remote", account.id, now))
    }

    @Test fun archivedAccountKeepsHistoryButRejectsNewEntries() = runBlocking {
        createProfile("p")
        createEntry("p", "card")
        val account = accounts.createAccount("p", "Archived", com.shettydev.cardfolio.finance.AccountCategory.BANK, com.shettydev.cardfolio.finance.AccountKind.ASSET, "USD")
        bindings.bind("p", "card", account.id)
        events.addSnapshot("p", account.id, now.minus(60, DateTimeUnit.SECOND), Money.parse("10.00", "USD"))
        accounts.archiveAccount("p", account.id)

        assertThrows<ArchivedAccountException> {
            events.addSnapshot("p", account.id, now, Money.parse("20.00", "USD"))
        }
        assertThrows<ArchivedAccountException> {
            events.addTransaction(
                "p",
                account.id,
                now,
                Money.parse("1.00", "USD"),
                TransactionKind.EXPENSE,
            )
        }
        assertEquals(Money.parse("10.00", "USD"), events.balance("p", account.id, now))
        assertTrue(bindings.binding("p", "card") != null)
    }

    private suspend fun createProfile(profileId: String) {
        db.walletDao().insertProfile(Profile(profileId, "Wallet").toEntity())
    }

    private suspend fun createEntry(profileId: String, entryId: String) {
        val faceId = "face-$entryId"
        db.walletDao().save(
            FaceEntity(faceId, "", "Crop", 1.586f, 20),
            EntryEntity(
                id = entryId,
                faceId = faceId,
                name = "Card $entryId",
                description = "",
                category = "",
                provider = "Test",
            ),
            isNew = true,
            profileId = profileId,
        )
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName}, got ${e::class.simpleName}", e)
        }
        throw AssertionError("Expected ${T::class.simpleName}, nothing was thrown")
    }
}
