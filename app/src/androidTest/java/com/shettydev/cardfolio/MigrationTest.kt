package com.shettydev.cardfolio

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Clock
import kotlinx.datetime.Instant

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @Test fun preservesVersionOneCardsAndOrderThroughVersionThree() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        val old = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        old.execSQL("CREATE TABLE faces (id TEXT NOT NULL PRIMARY KEY, imagePath TEXT NOT NULL, fit TEXT NOT NULL, ratio REAL NOT NULL, corner INTEGER NOT NULL)")
        old.execSQL("CREATE TABLE entries (id TEXT NOT NULL PRIMARY KEY, faceId TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, category TEXT NOT NULL, FOREIGN KEY(faceId) REFERENCES faces(id) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        old.execSQL("CREATE INDEX index_entries_faceId ON entries(faceId)")
        old.execSQL("CREATE TABLE profiles (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, layout TEXT NOT NULL)")
        old.execSQL("CREATE TABLE profile_entries (profileId TEXT NOT NULL, entryId TEXT NOT NULL, position INTEGER NOT NULL, visible INTEGER NOT NULL, PRIMARY KEY(profileId, entryId), FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(entryId) REFERENCES entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        old.execSQL("CREATE INDEX index_profile_entries_entryId ON profile_entries(entryId)")
        old.execSQL("INSERT INTO faces VALUES ('f1','/private/card-one','Crop',1.586,20)")
        old.execSQL("INSERT INTO faces VALUES ('f2','/private/card-two','Fit',1.0,12)")
        old.execSQL("INSERT INTO entries VALUES ('e1','f1','Card One','','')")
        old.execSQL("INSERT INTO entries VALUES ('e2','f2','Card Two','','')")
        old.execSQL("INSERT INTO profiles VALUES ('default','Wallet','Stack')")
        old.execSQL("INSERT INTO profile_entries VALUES ('default','e2',0,1)")
        old.execSQL("INSERT INTO profile_entries VALUES ('default','e1',1,1)")
        old.version = 1
        old.close()
        val db = openWallet(context, name)
        try {
            val cards = db.walletDao().cards("default").first()
            assertEquals(listOf("e2", "e1"), cards.map { it.entry.id })
            assertEquals(listOf("Card Two", "Card One"), cards.map { it.entry.name })
            assertTrue(db.walletDao().observeExcludedAccounts("default").first().isEmpty())
            cards.forEach {
                assertEquals(1f, it.face.zoom, 0f)
                assertEquals(0f, it.face.offsetX, 0f)
                assertEquals(0f, it.face.offsetY, 0f)
                assertEquals(CardKind.PAYMENT, CardKind.fromStorage(it.entry.cardKind))
                assertNull(it.entry.network)
            }
            assertEquals(ProfileSource.MANUAL.name, db.walletDao().profile("default").first()!!.sourceType)
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun versionTwoToVersionThreePreservesWalletDataAndCreatesFinanceSchema() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-two-three.db"
        context.deleteDatabase(name)
        val old = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        old.execSQL("CREATE TABLE faces (id TEXT NOT NULL PRIMARY KEY, imagePath TEXT NOT NULL, fit TEXT NOT NULL, ratio REAL NOT NULL, corner INTEGER NOT NULL, zoom REAL NOT NULL DEFAULT 1, offsetX REAL NOT NULL DEFAULT 0, offsetY REAL NOT NULL DEFAULT 0)")
        old.execSQL("CREATE TABLE entries (id TEXT NOT NULL PRIMARY KEY, faceId TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, category TEXT NOT NULL, FOREIGN KEY(faceId) REFERENCES faces(id) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        old.execSQL("CREATE INDEX index_entries_faceId ON entries(faceId)")
        old.execSQL("CREATE TABLE profiles (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, layout TEXT NOT NULL)")
        old.execSQL("CREATE TABLE profile_entries (profileId TEXT NOT NULL, entryId TEXT NOT NULL, position INTEGER NOT NULL, visible INTEGER NOT NULL, PRIMARY KEY(profileId, entryId), FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(entryId) REFERENCES entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        old.execSQL("CREATE INDEX index_profile_entries_entryId ON profile_entries(entryId)")
        old.execSQL("INSERT INTO faces VALUES ('f1','/private/card-one','Crop',1.586,20,2.0,0.3,-0.2)")
        old.execSQL("INSERT INTO faces VALUES ('f2','/private/card-two','Fit',1.0,12,1.0,0,0)")
        old.execSQL("INSERT INTO entries VALUES ('e1','f1','Card One','','')")
        old.execSQL("INSERT INTO entries VALUES ('e2','f2','Card Two','','')")
        old.execSQL("INSERT INTO profiles VALUES ('default','Wallet','Grid')")
        old.execSQL("INSERT INTO profile_entries VALUES ('default','e2',0,1)")
        old.execSQL("INSERT INTO profile_entries VALUES ('default','e1',1,1)")
        old.version = 2
        old.close()

        val db = openWallet(context, name)
        try {
            val cards = db.walletDao().cards("default").first()
            assertEquals(listOf("e2", "e1"), cards.map { it.entry.id })
            assertEquals(listOf("Card Two", "Card One"), cards.map { it.entry.name })
            assertEquals(2f, cards.first { it.entry.id == "e1" }.face.zoom, 0f)
            assertEquals(0.3f, cards.first { it.entry.id == "e1" }.face.offsetX, 0f)
            assertEquals(-0.2f, cards.first { it.entry.id == "e1" }.face.offsetY, 0f)
            val profile = db.walletDao().profile("default").first()!!
            assertEquals("Wallet", profile.name)
            assertEquals("Grid", profile.layout)
            assertEquals(ProfileSource.MANUAL.name, profile.sourceType)

            assertTrue(db.hasTable("financial_accounts"))
            assertTrue(db.hasTable("account_bindings"))
            assertTrue(db.hasTable("balance_snapshots"))
            assertTrue(db.hasTable("transactions"))
            assertTrue(db.hasIndex("index_financial_accounts_profileId_id"))
            assertTrue(db.hasIndex("index_account_bindings_profileId_accountId"))
            assertTrue(db.hasIndex("index_balance_snapshots_accountId_occurredAt_recordedAt"))
            assertTrue(db.hasIndex("index_transactions_accountId_externalId"))

            val fixedNow = Instant.parse("2026-02-01T00:00:00Z")
            val clock = object : Clock { override fun now(): Instant = fixedNow }
            val accounts = RoomFinancialAccountRepository(db, db.financeDao(), clock)
            val events = RoomBalanceEventRepository(db, db.financeDao(), clock)
            val account = accounts.createAccount(
                profileId = "default",
                name = "Cash",
                category = AccountCategory.CASH,
                kind = AccountKind.ASSET,
                currencyCode = "USD"
            )
            events.addTransaction(
                profileId = "default",
                accountId = account.id,
                occurredAt = Instant.parse("2026-02-02T00:00:00Z"),
                amount = Money.parse("123.45", "USD"),
                kind = TransactionKind.ADJUSTMENT
            )
            assertEquals(
                Money.parse("123.45", "USD"),
                events.balance("default", account.id, Instant.parse("2026-03-01T00:00:00Z"))
            )
        } finally { db.close(); context.deleteDatabase(name) }
    }

    private fun openWallet(context: Context, name: String): WalletDatabase =
        Room.databaseBuilder(context, WalletDatabase::class.java, name)
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .build()

    private fun RoomDatabase.hasTable(name: String): Boolean =
        query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name)).use { it.moveToFirst() }

    private fun RoomDatabase.hasIndex(name: String): Boolean =
        query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = ?", arrayOf(name)).use { it.moveToFirst() }
}
