package com.cardfolio.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cardfolio.app.finance.*
import com.cardfolio.app.finance.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.FixMethodOrder
import org.junit.runners.MethodSorters
import java.time.Instant

@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ProcessPersistenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "process-acceptance.db"
    private fun database() = Room.databaseBuilder(context, WalletDatabase::class.java, name).addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10).build()
    @Test fun aPrepare() = runBlocking {
        context.deleteDatabase(name)
        val db = database()
        try {
            db.walletDao().insertProfile(Profile("process", "Process test").toEntity())
            db.walletDao().save(CardFace("face", "/private/test").toEntity(), WalletEntry("entry", "face", "Card", "", "").toEntity(), true, "process")
            val accounts = RoomFinancialAccountRepository(db, db.financeDao())
            val events = RoomBalanceEventRepository(db, db.financeDao())
            val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
            val account = accounts.createAccount("process", "Test", AccountCategory.BANK, AccountKind.ASSET, "USD")
            bindings.bind("process", "entry", account.id)
            events.addSnapshot("process", account.id, Instant.parse("2025-01-01T00:00:00Z"), Money.parse("100.00", "USD"))
            events.addTransaction("process", account.id, Instant.parse("2025-01-02T00:00:00Z"), Money.parse("-20.00", "USD"), TransactionKind.EXPENSE)
            assertEquals(Money.parse("80.00", "USD"), events.balance("process", account.id, Instant.parse("2025-01-03T00:00:00Z")))
        } finally { db.close() }
    }
    @Test fun bVerifyAfterRestart() = runBlocking {
        val db = database()
        try {
            val accounts = RoomFinancialAccountRepository(db, db.financeDao())
            val events = RoomBalanceEventRepository(db, db.financeDao())
            val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
            val account = accounts.accounts("process").single()
            assertEquals(account.id, bindings.binding("process", "entry")?.accountId)
            assertEquals("entry", db.walletDao().cards("process").first().single().entry.id)
            assertEquals(1, events.observeSnapshots("process", account.id).first().size)
            assertEquals(1, events.observeTransactions("process", account.id).first().size)
            assertEquals(Money.parse("80.00", "USD"), events.balance("process", account.id, Instant.parse("2025-01-03T00:00:00Z")))
        } finally { db.close(); context.deleteDatabase(name) }
    }
}
