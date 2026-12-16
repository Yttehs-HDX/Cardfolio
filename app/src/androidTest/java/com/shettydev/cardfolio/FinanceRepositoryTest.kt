package com.shettydev.cardfolio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.AccountNotFoundException
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.DuplicateBindingException
import com.shettydev.cardfolio.finance.CurrencyMismatchException
import com.shettydev.cardfolio.finance.InvalidCurrencyException
import com.shettydev.cardfolio.finance.ManualBalanceProvider
import com.shettydev.cardfolio.finance.ReadOnlyBalanceAccountException
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileBalances
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.finance.data.RoomAccountBindingRepository
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import com.shettydev.cardfolio.wealthfolio.RemoteBindingEntity
import com.shettydev.cardfolio.wealthfolio.RemoteConnectionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.plus

@RunWith(AndroidJUnit4::class)
class FinanceRepositoryTest {
    private lateinit var context: Context
    private lateinit var db: WalletDatabase
    private lateinit var clock: MutableClock
    private lateinit var accounts: RoomFinancialAccountRepository
    private lateinit var events: RoomBalanceEventRepository
    private lateinit var bindings: RoomAccountBindingRepository

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(NAME)
        db = openDatabase()
        clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        accounts = RoomFinancialAccountRepository(db, db.financeDao(), clock)
        events = RoomBalanceEventRepository(db, db.financeDao(), clock)
        bindings = RoomAccountBindingRepository(db, db.financeDao(), events, clock)
    }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(NAME)
    }

    @Test fun accountAndEventsSurviveReopenAndBalancesMatch() = runBlocking {
        createProfile("p")
        val account = createAccount("p", "Checking")
        events.addSnapshot("p", account.id, day(10), Money.parse("100.00", "USD"))
        postTransaction("p", account.id, day(15), Money.parse("-25.50", "USD"))
        postTransaction("p", account.id, day(20), Money.parse("10.00", "USD"))

        suspend fun assertBalances() {
            assertEquals(Money.parse("84.50", "USD"), events.balance("p", account.id, day(31)))
            assertEquals(Money.parse("100.00", "USD"), events.balance("p", account.id, day(12)))
            assertEquals(Money.parse("0.00", "USD"), events.balance("p", account.id, day(5)))
        }
        assertBalances()

        db.close()
        db = openDatabase()
        accounts = RoomFinancialAccountRepository(db, db.financeDao(), clock)
        events = RoomBalanceEventRepository(db, db.financeDao(), clock)

        val restored = accounts.account("p", account.id)
        assertNotNull(restored)
        assertEquals("Checking", restored!!.name)
        assertEquals(AccountCategory.CASH, restored.category)
        assertEquals("USD", restored.currencyCode)
        assertEquals(2, events.observeTransactions("p", account.id).first().size)
        assertBalances()
    }

    @Test fun historicalBalanceUsesSnapshotBoundary() = runBlocking {
        createProfile("p")
        val account = createAccount("p", "Checking")
        events.addSnapshot("p", account.id, day(10), Money.parse("100.00", "USD"))
        postTransaction("p", account.id, day(9), Money.parse("7.00", "USD"))
        postTransaction("p", account.id, day(10), Money.parse("3.00", "USD"))
        postTransaction("p", account.id, day(11), Money.parse("-4.00", "USD"))
        assertEquals(Money.parse("96.00", "USD"), events.balance("p", account.id, day(20)))
        assertEquals(Money.parse("100.00", "USD"), events.balance("p", account.id, day(10)))
        assertEquals(Money.parse("7.00", "USD"), events.balance("p", account.id, day(9)))
    }

    @Test fun setBindingsStoresSeveralAccountsAndDisplayCurrency() = runBlocking {
        createProfile("p")
        createEntry("p", "e")
        val first = createAccount("p", "first", "CNY")
        val second = createAccount("p", "second", "USD")
        val result = bindings.setBindings("p", "e", setOf(first.id, second.id), "CNY")
        assertEquals(setOf(first.id, second.id), result.map { it.accountId }.toSet())
        assertEquals(setOf(first.id, second.id), bindings.bindingsForEntry("p", "e").map { it.accountId }.toSet())
        assertEquals(setOf(first.id, second.id), bindings.observeBindings("p", "e").first().map { it.accountId }.toSet())
        assertEquals("CNY", db.walletDao().displayCurrency("p", "e"))

        bindings.setBindings("p", "e", setOf(second.id), null)
        assertEquals(listOf(second.id), bindings.bindingsForEntry("p", "e").map { it.accountId })
        assertNull(db.walletDao().displayCurrency("p", "e"))
    }

    @Test fun crossProfileBindingIsRejected() = runBlocking {
        createProfile("a")
        createProfile("b")
        createEntry("a", "entry-a")
        createEntry("b", "entry-b")
        val accountA = createAccount("a", "A")

        assertThrows<AccountNotFoundException> {
            bindings.bind("b", "entry-b", accountA.id)
        }
        assertNull(bindings.binding("b", "entry-b"))
    }

    @Test fun sameAccountCanBindMultipleEntriesOnlyAfterConfirmationAndSummaryCountsItOnce() = runBlocking {
        createProfile("p")
        createEntry("p", "entry-1")
        createEntry("p", "entry-2")
        val account = createAccount("p", "Checking")
        postTransaction("p", account.id, day(1), Money.parse("100.00", "USD"))

        bindings.bind("p", "entry-1", account.id)
        val conflict = assertThrows<DuplicateBindingException> { bindings.bind("p", "entry-2", account.id) }
        assertEquals(
            AccountIdentity(AccountSource.MANUAL, "p", null, account.id),
            conflict.conflicts.single().identity,
        )
        assertEquals(listOf("entry-1"), conflict.conflicts.single().cardNames)
        assertNull(bindings.binding("p", "entry-2"))
        assertEquals(listOf("entry-1"), bindings.bindings("p", account.id).map { it.entryId })

        bindings.bind("p", "entry-2", account.id, conflict.conflicts.map { it.identity }.toSet())

        assertEquals(listOf(account.id), bindings.boundAccounts("p").map { it.id })
        assertEquals(2, bindings.bindings("p", account.id).size)
        assertEquals(
            mapOf("USD" to Money.parse("100.00", "USD")),
            bindings.summary("p", day(31))
        )
        val identity = AccountIdentity(AccountSource.MANUAL, "p", null, account.id)
        db.walletDao().setAccountIncluded(identity, false)
        assertEquals(listOf(account.id), bindings.boundAccounts("p").map { it.id })
        assertEquals(emptyMap<String, Money>(), bindings.summary("p", day(31)))
        db.walletDao().setAccountIncluded(identity, true)
        assertEquals(
            mapOf("USD" to Money.parse("100.00", "USD")),
            bindings.summary("p", day(31))
        )
    }

    @Test fun editingAnExistingDuplicateDoesNotWarnAgain() = runBlocking {
        createProfile("p")
        createEntry("p", "entry-1")
        createEntry("p", "entry-2")
        val account = createAccount("p", "Checking")

        bindings.bind("p", "entry-1", account.id)
        val conflict = assertThrows<DuplicateBindingException> { bindings.bind("p", "entry-2", account.id) }
        bindings.bind("p", "entry-2", account.id, conflict.conflicts.map { it.identity }.toSet())

        bindings.setBindings("p", "entry-1", setOf(account.id), null)
        assertEquals(setOf("entry-1", "entry-2"), bindings.bindings("p", account.id).map { it.entryId }.toSet())
    }

    @Test fun rebindingEntryReplacesPreviousAccount() = runBlocking {
        createProfile("p")
        createEntry("p", "entry")
        val first = createAccount("p", "First")
        val second = createAccount("p", "Second")
        postTransaction("p", first.id, day(1), Money.parse("10.00", "USD"))
        postTransaction("p", second.id, day(1), Money.parse("20.00", "USD"))

        bindings.bind("p", "entry", first.id)
        bindings.bind("p", "entry", second.id)

        assertEquals(second.id, bindings.binding("p", "entry")!!.accountId)
        assertEquals(listOf(second.id), bindings.boundAccounts("p").map { it.id })
        assertEquals(
            mapOf("USD" to Money.parse("20.00", "USD")),
            bindings.summary("p", day(31))
        )
    }

    @Test fun deletingWalletEntryRemovesOnlyItsBinding() = runBlocking {
        createProfile("p")
        createEntry("p", "entry")
        val account = createAccount("p", "Checking")
        events.addSnapshot("p", account.id, day(1), Money.parse("50.00", "USD"))
        postTransaction("p", account.id, day(2), Money.parse("5.00", "USD"))
        bindings.bind("p", "entry", account.id)

        db.walletDao().removeFromProfile("p", "entry")

        assertNull(bindings.binding("p", "entry"))
        assertNotNull(accounts.account("p", account.id))
        assertEquals(1, events.observeTransactions("p", account.id).first().size)
        assertEquals(1, events.observeSnapshots("p", account.id).first().size)
        assertEquals(Money.parse("55.00", "USD"), events.balance("p", account.id, day(31)))
        assertEquals(emptyMap<String, Money>(), bindings.summary("p", day(31)))
    }

    @Test fun deletingAccountCascadesBindingsAndLedger() = runBlocking {
        createProfile("p")
        createEntry("p", "entry-1")
        createEntry("p", "entry-2")
        val account = createAccount("p", "Checking")
        events.addSnapshot("p", account.id, day(1), Money.parse("50.00", "USD"))
        postTransaction("p", account.id, day(2), Money.parse("5.00", "USD"))
        bindings.bind("p", "entry-1", account.id)
        bindings.bind(
            "p", "entry-2", account.id,
            setOf(AccountIdentity(AccountSource.MANUAL, "p", null, account.id)),
        )

        accounts.deleteAccountAndLedger("p", account.id)

        assertNull(accounts.account("p", account.id))
        assertNull(bindings.binding("p", "entry-1"))
        assertNull(bindings.binding("p", "entry-2"))
        assertTrue(db.financeDao().transactions(account.id).isEmpty())
        assertTrue(db.financeDao().snapshots(account.id).isEmpty())
    }

    @Test fun removingSharedCardOnlyRemovesCurrentMembershipAndBinding() = runBlocking {
        createProfile("a")
        createProfile("b")
        createEntry("a", "shared")
        db.walletDao().addToProfile("b", "shared")
        db.walletDao().addToProfile("b", "shared")
        assertEquals(1, db.walletDao().cards("b").first().size)
        val a = createAccount("a", "A")
        val b = createAccount("b", "B")
        events.addSnapshot("a", a.id, day(1), Money.parse("10.00", "USD"))
        events.addSnapshot("b", b.id, day(1), Money.parse("20.00", "USD"))
        val excluded = AccountIdentity(AccountSource.MANUAL, "a", null, a.id)
        bindings.bind("a", "shared", a.id)
        bindings.bind("b", "shared", b.id)
        db.walletDao().setAccountIncluded(excluded, false)
        db.walletDao().removeFromProfile("a", "shared")
        assertTrue(db.walletDao().cards("a").first().isEmpty())
        assertEquals("shared", db.walletDao().cards("b").first().single().entry.id)
        assertEquals(setOf(excluded), db.walletDao().observeExcludedAccounts("a").first())
        assertTrue(db.walletDao().observeExcludedAccounts("b").first().isEmpty())
        assertNull(bindings.binding("a", "shared"))
        assertEquals(b.id, bindings.binding("b", "shared")!!.accountId)
        assertEquals(Money.parse("10.00", "USD"), events.balance("a", a.id, day(2)))
        assertEquals(Money.parse("20.00", "USD"), events.balance("b", b.id, day(2)))
        db.walletDao().permanentlyRemove("shared")
        assertNull(bindings.binding("b", "shared"))
        assertEquals(Money.parse("20.00", "USD"), events.balance("b", b.id, day(2)))
    }

    @Test fun failedCardInsertRollsBackNewAccount() = runBlocking {
        createProfile("p")
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_card BEFORE INSERT ON entries BEGIN SELECT RAISE(ABORT, 'card rejected'); END"
        )
        assertThrows<android.database.sqlite.SQLiteConstraintException> {
            createAccountWithCard(db, accounts, Platform, "p", AccountDraft(name = "Checking"), "USD")
        }
        assertTrue(accounts.accounts("p").isEmpty())
        assertTrue(db.walletDao().cards("p").first().isEmpty())
    }

    @Test fun accountCardBindsExistingAccountAndRemovalKeepsLedger() = runBlocking {
        createProfile("p")
        val account = createAccount("p", "Cash")
        events.addSnapshot("p", account.id, day(1), Money.parse("10.00", "USD"))
        val id = AccountCardCreator(db, Platform).create("p", account.id, account.name)
        val path = db.walletDao().cards("p").first().single().face.imagePath
        try {
            assertEquals(account.id, bindings.binding("p", id)!!.accountId)
            assertEquals(1, accounts.accounts("p").size)
            db.walletDao().removeFromProfile("p", id)
            assertNotNull(accounts.account("p", account.id))
            assertEquals(Money.parse("10.00", "USD"), events.balance("p", account.id, day(2)))
        } finally {
            db.walletDao().permanentlyRemove(id)
            java.io.File(path).delete()
        }
    }

    @Test fun profileDeletionKeepsSharedCardAndOtherProfileLedger() = runBlocking {
        createProfile("default")
        createProfile("a")
        createProfile("b")
        createEntry("a", "shared")
        createEntry("a", "other")
        db.walletDao().addToProfile("b", "shared")
        db.walletDao().addToProfile("b", "other")
        db.walletDao().reorder("a", listOf("other", "shared"))
        assertEquals(listOf("other", "shared"), db.walletDao().orderedIds("a"))
        assertEquals(listOf("shared", "other"), db.walletDao().orderedIds("b"))
        val a = createAccount("a", "A")
        val b = createAccount("b", "B")
        val excluded = AccountIdentity(AccountSource.MANUAL, "a", null, a.id)
        bindings.bind("a", "shared", a.id)
        bindings.bind("b", "shared", b.id)
        events.addSnapshot("a", a.id, day(1), Money.parse("10.00", "USD"))
        events.addSnapshot("b", b.id, day(1), Money.parse("20.00", "USD"))
        db.walletDao().setAccountIncluded(excluded, false)
        assertTrue(db.walletDao().observeExcludedAccounts("b").first().isEmpty())
        assertEquals(1, db.walletDao().deleteProfile("default"))
        assertEquals(1, db.walletDao().deleteProfile("a"))
        assertTrue(db.walletDao().observeExcludedAccounts("a").first().isEmpty())
        assertEquals("shared", db.walletDao().cards("b").first().first().entry.id)
        assertEquals(b.id, bindings.binding("b", "shared")!!.accountId)
        assertEquals(Money.parse("20.00", "USD"), events.balance("b", b.id, day(2)))
        assertTrue(db.financeDao().snapshots(a.id).isEmpty())
        assertEquals(2, db.walletDao().library().first().size)
    }

    @Test fun deletingTransactionSoftDeletesAndRecomputes() = runBlocking {
        createProfile("p")
        val account = createAccount("p", "Checking")
        postTransaction("p", account.id, day(1), Money.parse("100.00", "USD"))
        val removed = postTransaction("p", account.id, day(2), Money.parse("50.00", "USD"))
        assertEquals(Money.parse("150.00", "USD"), events.balance("p", account.id, day(31)))

        events.deleteTransaction("p", account.id, removed.id)

        assertEquals(Money.parse("100.00", "USD"), events.balance("p", account.id, day(31)))
        assertTrue(events.observeTransactions("p", account.id).first().any { it.deletedAt != null })
    }

    @Test fun editingTransactionRecomputesBalance() = runBlocking {
        createProfile("p")
        val account = createAccount("p", "Checking")
        val transaction = postTransaction("p", account.id, day(5), Money.parse("10.00", "USD"))
        assertEquals(Money.parse("10.00", "USD"), events.balance("p", account.id, day(31)))
        clock.value = clock.value.plus(60, DateTimeUnit.SECOND)

        val updated = events.updateTransaction(
            profileId = "p",
            accountId = account.id,
            transactionId = transaction.id,
            occurredAt = day(5),
            amount = Money.parse("30.00", "USD"),
            kind = TransactionKind.ADJUSTMENT,
            category = "edited",
            description = "",
            externalId = null,
            transferGroupId = null
        )

        assertEquals(Money.parse("30.00", "USD"), events.balance("p", account.id, day(31)))
        assertTrue(updated.recordedAt > transaction.recordedAt)
        assertTrue(updated.updatedAt > transaction.updatedAt)
        assertEquals("edited", updated.category)
    }

    @Test fun accountAndEventWritesValidateCurrency() = runBlocking {
        createProfile("p")
        assertThrows<InvalidCurrencyException> {
            accounts.createAccount("p", "Bad", AccountCategory.CASH, AccountKind.ASSET, "ZZZ")
        }
        val account = createAccount("p", "Checking")
        assertThrows<CurrencyMismatchException> {
            postTransaction("p", account.id, day(1), Money.parse("1", "JPY"))
        }
        assertThrows<CurrencyMismatchException> {
            events.addSnapshot("p", account.id, day(1), Money.parse("1", "JPY"))
        }
        val transaction = postTransaction("p", account.id, day(1), Money.parse("1.00", "USD"))
        assertThrows<CurrencyMismatchException> {
            events.updateTransaction(
                profileId = "p",
                accountId = account.id,
                transactionId = transaction.id,
                occurredAt = day(2),
                amount = Money.parse("1", "JPY"),
                kind = TransactionKind.ADJUSTMENT,
                category = "",
                description = "",
                externalId = null,
                transferGroupId = null
            )
        }
        Unit
    }

    @Test fun archivedAccountLeavesLedgerIntactButLeavesSummary() = runBlocking {
        createProfile("p")
        createEntry("p", "entry")
        val account = createAccount("p", "Checking")
        postTransaction("p", account.id, day(1), Money.parse("100.00", "USD"))
        bindings.bind("p", "entry", account.id)
        assertEquals(mapOf("USD" to Money.parse("100.00", "USD")), bindings.summary("p", day(31)))

        accounts.archiveAccount("p", account.id)

        assertTrue(accounts.account("p", account.id)!!.archived)
        assertEquals(Money.parse("100.00", "USD"), events.balance("p", account.id, day(31)))
        assertNotNull(bindings.binding("p", "entry"))
        assertEquals(emptyMap<String, Money>(), bindings.summary("p", day(31)))
    }

    @Test fun wealthfolioProfileLocalLedgerPausesWhenTheCardGetsARemoteBinding() = runBlocking {
        createProfile("p")
        createEntry("p", "entry")
        val account = createAccount("p", "Checking")
        postTransaction("p", account.id, day(1), Money.parse("100.00", "USD"))
        bindings.bind("p", "entry", account.id)
        setProfileSource("p", ProfileSource.WEALTHFOLIO)

        // The card has no remote binding, so its local ledger stays readable and writable.
        assertEquals(Money.parse("100.00", "USD"), events.balance("p", account.id, day(31)))
        assertEquals(account.id, accounts.account("p", account.id)?.id)
        assertEquals(1, accounts.observeAccounts("p").first().size)
        assertEquals(1, events.observeTransactions("p", account.id).first().size)
        assertNotNull(bindings.binding("p", "entry"))
        assertNotNull(bindings.boundAccounts("p").firstOrNull())
        postTransaction("p", account.id, day(2), Money.parse("1.00", "USD"))
        val extra = accounts.createAccount("p", "Unbound local", AccountCategory.BANK, AccountKind.ASSET, "USD")
        assertEquals(2, accounts.accounts("p").size)

        db.remoteDao().insertConnection(
            RemoteConnectionEntity(
                id = "connection",
                profileId = "p",
                url = "https://example.invalid",
                remoteProfileId = "profile",
                skipTls = false,
                syncedAt = null,
                truncated = false,
            )
        )
        db.remoteDao().putBinding(RemoteBindingEntity("p", "entry", "connection", "remote-account"))

        assertThrows<ReadOnlyBalanceAccountException> {
            postTransaction("p", account.id, day(3), Money.parse("1.00", "USD"))
        }
        assertThrows<ReadOnlyBalanceAccountException> {
            events.addSnapshot("p", account.id, day(3), Money.parse("1.00", "USD"))
        }
        assertThrows<ReadOnlyBalanceAccountException> { bindings.bind("p", "entry", account.id) }
        assertThrows<ReadOnlyBalanceAccountException> {
            accounts.createAccountAndBind("p", "entry", "Blocked", AccountCategory.BANK, AccountKind.ASSET, "USD")
        }
        // Remote binding only pauses writes; the local history remains readable.
        assertEquals(Money.parse("101.00", "USD"), events.balance("p", account.id, day(31)))
        assertEquals(extra.id, accounts.account("p", extra.id)?.id)
    }

    @Test fun profileIsolationKeepsAccountsBindingsAndSummaryScoped() = runBlocking {
        createProfile("a")
        createProfile("b")
        createEntry("a", "entry-a")
        createEntry("b", "entry-b")
        val accountA = createAccount("a", "A", "USD")
        val accountB = createAccount("b", "B", "JPY")
        postTransaction("a", accountA.id, day(1), Money.parse("10.00", "USD"))
        postTransaction("b", accountB.id, day(1), Money.parse("200", "JPY"))
        bindings.bind("a", "entry-a", accountA.id)
        bindings.bind("b", "entry-b", accountB.id)

        assertEquals(listOf(accountA.id), accounts.accounts("a").map { it.id })
        assertEquals(listOf(accountB.id), accounts.accounts("b").map { it.id })
        assertEquals(mapOf("USD" to Money.parse("10.00", "USD")), bindings.summary("a", day(31)))
        assertEquals(mapOf("JPY" to Money.parse("200", "JPY")), bindings.summary("b", day(31)))
        assertThrows<AccountNotFoundException> { bindings.bind("b", "entry-b", accountA.id) }
        assertFalse(bindings.boundAccounts("a").any { it.id == accountB.id })
    }

    @Test fun snapshotChangesAndDeletionRecalculateHistory() = runBlocking {
        createProfile("p"); createProfile("other")
        val account = createAccount("p", "Savings")
        val older = events.addSnapshot("p", account.id, day(2), Money.parse("50.00", "USD"))
        val latest = events.addSnapshot("p", account.id, day(4), Money.parse("100.00", "USD"))
        postTransaction("p", account.id, day(5), Money.parse("5.00", "USD"))
        events.updateSnapshot("p", account.id, latest.id, day(4), Money.parse("200.00", "USD"), "updated", "")
        assertEquals(Money.parse("205.00", "USD"), events.balance("p", account.id, day(6)))
        assertThrows<AccountNotFoundException> { events.deleteSnapshot("other", account.id, latest.id) }
        events.deleteSnapshot("p", account.id, latest.id)
        assertEquals(Money.parse("55.00", "USD"), events.balance("p", account.id, day(6)))
        assertEquals(Money.parse("50.00", "USD"), events.balance("p", account.id, day(3)))
        assertEquals(older.id, events.observeSnapshots("p", account.id).first().first().id)
    }

    @Test fun archivedAccountRejectsNewEventsAndBindingUntilRestored() = runBlocking {
        createProfile("p"); createEntry("p", "entry")
        val account = createAccount("p", "Wallet")
        postTransaction("p", account.id, day(1), Money.parse("4.00", "USD"))
        accounts.archiveAccount("p", account.id)
        assertThrows<com.shettydev.cardfolio.finance.ArchivedAccountException> { events.addSnapshot("p", account.id, day(2), Money.zero("USD")) }
        assertThrows<com.shettydev.cardfolio.finance.ArchivedAccountException> { postTransaction("p", account.id, day(2), Money.zero("USD")) }
        assertThrows<com.shettydev.cardfolio.finance.ArchivedAccountException> { bindings.bind("p", "entry", account.id) }
        assertEquals(Money.parse("4.00", "USD"), events.balance("p", account.id, day(3)))
        accounts.restoreAccount("p", account.id)
        bindings.bind("p", "entry", account.id)
        postTransaction("p", account.id, day(2), Money.parse("1.00", "USD"))
        assertEquals(Money.parse("5.00", "USD"), events.balance("p", account.id, day(3)))
    }

    @Test fun archivedAccountRejectsEditingAndRevokingHistory() = runBlocking {
        createProfile("p")
        val account = createAccount("p", "Wallet")
        val snapshot = events.addSnapshot("p", account.id, day(1), Money.parse("10.00", "USD"))
        val tx = events.addTransaction("p", account.id, day(2), Money.parse("1.00", "USD"), TransactionKind.INCOME)
        accounts.archiveAccount("p", account.id)
        assertThrows<com.shettydev.cardfolio.finance.ArchivedAccountException> { events.updateSnapshot("p", account.id, snapshot.id, day(1), Money.zero("USD"), "", "") }
        assertThrows<com.shettydev.cardfolio.finance.ArchivedAccountException> { events.deleteSnapshot("p", account.id, snapshot.id) }
        assertThrows<com.shettydev.cardfolio.finance.ArchivedAccountException> { events.updateTransaction("p", account.id, tx.id, day(2), Money.zero("USD"), TransactionKind.ADJUSTMENT, "", "", null, null) }
        assertThrows<com.shettydev.cardfolio.finance.ArchivedAccountException> { events.deleteTransaction("p", account.id, tx.id) }
        assertEquals(Money.parse("11.00", "USD"), events.balance("p", account.id, day(3)))
    }

    @Test fun currencyCannotChangeAfterEvenDeletedEventsAndExternalIdsAreUnique() = runBlocking {
        createProfile("p")
        val account = createAccount("p", "Wallet")
        val tx = events.addTransaction("p", account.id, day(1), Money.zero("USD"), TransactionKind.ADJUSTMENT, externalId = "import-1")
        assertThrows<com.shettydev.cardfolio.finance.DuplicateExternalIdException> {
            events.addTransaction("p", account.id, day(1), Money.zero("USD"), TransactionKind.ADJUSTMENT, externalId = "import-1")
        }
        events.deleteTransaction("p", account.id, tx.id)
        assertThrows<com.shettydev.cardfolio.finance.AccountCurrencyLockedException> {
            accounts.updateAccount("p", account.id, "Renamed", AccountCategory.BANK, AccountKind.ASSET, "EUR", "note")
        }
        val updated = accounts.updateAccount("p", account.id, "Renamed", AccountCategory.BANK, AccountKind.ASSET, "USD", "note")
        assertEquals("Renamed", updated.name); assertEquals(AccountCategory.BANK, updated.category); assertEquals("note", updated.note)
    }

    @Test fun overflowInLedgerAndSummaryThrows() = runBlocking {
        createProfile("p"); createEntry("p", "e1"); createEntry("p", "e2")
        val first = createAccount("p", "first"); val second = createAccount("p", "second")
        events.addSnapshot("p", first.id, day(1), Money.fromMinorUnits(Long.MAX_VALUE, "USD"))
        events.addSnapshot("p", second.id, day(1), Money.fromMinorUnits(1, "USD"))
        bindings.bind("p", "e1", first.id); bindings.bind("p", "e2", second.id)
        assertThrows<com.shettydev.cardfolio.finance.MoneyOverflowException> { bindings.summary("p", day(3)) }
        postTransaction("p", first.id, day(2), Money.fromMinorUnits(1, "USD"))
        assertThrows<com.shettydev.cardfolio.finance.MoneyOverflowException> { events.balance("p", first.id, day(3)) }
        Unit
    }

    @Test fun profileDeletionCascadesLedgerAndBindings() = runBlocking {
        createProfile("p"); createEntry("p", "e")
        val account = createAccount("p", "first")
        events.addSnapshot("p", account.id, day(1), Money.zero("USD")); bindings.bind("p", "e", account.id)
        db.openHelper.writableDatabase.execSQL("DELETE FROM profiles WHERE id = 'p'")
        assertNull(db.financeDao().account("p", account.id))
        assertTrue(db.financeDao().snapshots(account.id).isEmpty())
        assertTrue(db.financeDao().bindings("p", account.id).isEmpty())
    }

    @Test fun deletingObservedAccountDoesNotFailTheBalanceFlow() = runBlocking {
        createProfile("p")
        val account = createAccount("p", "A")
        events.addSnapshot("p", account.id, day(1), Money.parse("10.00", "USD"))
        val provider = ManualBalanceProvider(accounts, events)
        val values = java.util.concurrent.CopyOnWriteArrayList<ProfileBalances>()
        val job = launch(Dispatchers.Default) { provider.observe("p").collect { values += it } }
        try {
            withTimeout(5_000) { while (values.none { it[account.id]?.amount != null }) delay(10) }
            accounts.deleteAccountAndLedger("p", account.id)
            withTimeout(5_000) {
                while (values.none { it[account.id]?.unavailable == TextRef.Resource(CardfolioResources.string.state_balance_unavailable) || it[account.id] == null }) delay(10)
            }
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun concurrentWritesStayProfileScoped() = runBlocking {
        createProfile("a"); createProfile("b")
        val accountA = createAccount("a", "A")
        val accountB = createAccount("b", "B")
        coroutineScope {
            repeat(25) { index ->
                launch(Dispatchers.IO) {
                    events.addTransaction("a", accountA.id, day(index.toLong()), Money.parse("1.00", "USD"), TransactionKind.ADJUSTMENT)
                    events.addTransaction("b", accountB.id, day(index.toLong()), Money.parse("2.00", "USD"), TransactionKind.ADJUSTMENT)
                }
            }
        }
        assertEquals(Money.parse("25.00", "USD"), events.balance("a", accountA.id, day(100)))
        assertEquals(Money.parse("50.00", "USD"), events.balance("b", accountB.id, day(100)))
        assertEquals(25, events.observeTransactions("a", accountA.id).first().size)
        assertEquals(25, events.observeTransactions("b", accountB.id).first().size)
    }

    private fun openDatabase(): WalletDatabase =
        Room.databaseBuilder(context, WalletDatabase::class.java, NAME)
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .build()

    private suspend fun createProfile(id: String, source: ProfileSource = ProfileSource.MANUAL) {
        db.walletDao().insertProfile(Profile(id, id, "Stack", source).toEntity())
    }

    private suspend fun createEntry(profileId: String, id: String) {
        val face = CardFace(id, "/missing")
        db.walletDao().save(face.toEntity(), WalletEntry(id, face.id, id, "", "").toEntity(), true, profileId)
    }

    private suspend fun createAccount(profileId: String, name: String, currency: String = "USD") =
        accounts.createAccount(profileId, name, AccountCategory.CASH, AccountKind.ASSET, currency)

    private suspend fun postTransaction(
        profileId: String,
        accountId: String,
        occurredAt: Instant,
        amount: Money,
        kind: TransactionKind = TransactionKind.ADJUSTMENT
    ) = events.addTransaction(profileId, accountId, occurredAt, amount, kind)

    private fun setProfileSource(profileId: String, source: ProfileSource) {
        db.openHelper.writableDatabase.execSQL(
            "UPDATE profiles SET sourceType = ? WHERE id = ?",
            arrayOf(source.name, profileId)
        )
    }

    private fun day(number: Long): Instant =
        Instant.parse("2026-01-01T00:00:00Z").plus(number * 86_400L, DateTimeUnit.SECOND)

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName}, got ${e::class.simpleName}", e)
        }
        throw AssertionError("Expected ${T::class.simpleName}, nothing was thrown")
    }

    private class MutableClock(var value: Instant) : Clock {
        override fun now(): Instant = value
    }

    private companion object {
        const val NAME = "finance-repository-test.db"
    }
}
