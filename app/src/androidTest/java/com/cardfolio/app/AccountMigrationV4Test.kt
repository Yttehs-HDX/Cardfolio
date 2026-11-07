package com.cardfolio.app

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountMigrationV4Test {
    @Test fun migrationFromV3PreservesAccountBindingLedgerAndCard() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "account-migration-v4.db"
        context.deleteDatabase(name)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE faces (id TEXT NOT NULL PRIMARY KEY, imagePath TEXT NOT NULL, fit TEXT NOT NULL, ratio REAL NOT NULL, corner INTEGER NOT NULL, zoom REAL NOT NULL DEFAULT 1, offsetX REAL NOT NULL DEFAULT 0, offsetY REAL NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE TABLE entries (id TEXT NOT NULL PRIMARY KEY, faceId TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, category TEXT NOT NULL, FOREIGN KEY(faceId) REFERENCES faces(id) ON UPDATE NO ACTION ON DELETE RESTRICT)")
                        db.execSQL("CREATE INDEX index_entries_faceId ON entries(faceId)")
                        db.execSQL("CREATE TABLE profiles (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, layout TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE profile_entries (profileId TEXT NOT NULL, entryId TEXT NOT NULL, position INTEGER NOT NULL, visible INTEGER NOT NULL, PRIMARY KEY(profileId, entryId), FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(entryId) REFERENCES entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX index_profile_entries_entryId ON profile_entries(entryId)")
                        WalletDatabase.MIGRATION_2_3.migrate(db)
                        db.execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
                        db.execSQL("INSERT INTO faces VALUES ('f','/private/card','Crop',1.586,20,2.0,0.2,-0.1)")
                        db.execSQL("INSERT INTO entries VALUES ('e','f','Card','','')")
                        db.execSQL("INSERT INTO profile_entries VALUES ('p','e',0,1)")
                        db.execSQL("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt) VALUES ('a','p','Savings','BANK','ASSET','USD','MANUAL',0,1000,1000)")
                        db.execSQL("INSERT INTO account_bindings VALUES ('p','e','a',1000)")
                        db.execSQL("INSERT INTO balance_snapshots(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,description,note,createdAt,updatedAt,deletedAt) VALUES ('s','a',1000,1000,12345,'USD','','',1000,1000,NULL)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("unexpected upgrade")
                }).build()
        )
        helper.writableDatabase
        helper.close()
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, name)
            .addMigrations(WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10).build()
        try {
            val cards = db.walletDao().cards("p").first()
            assertEquals(listOf("e"), cards.map { it.entry.id })
            assertEquals(false, cards.single().showBalance)
            assertEquals(2f, cards.single().face.zoom, 0f)
            assertEquals(0.2f, cards.single().face.offsetX, 0f)
            val account = db.financeDao().account("p", "a")!!
            assertEquals("Savings", account.name)
            assertEquals("", account.note)
            assertEquals("a", db.financeDao().binding("p", "e")!!.accountId)
            assertEquals(12345L, db.financeDao().snapshots("a").single().signedAmountMinor)
            db.query("PRAGMA foreign_key_check", emptyArray()).use { assertTrue(!it.moveToFirst()) }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
