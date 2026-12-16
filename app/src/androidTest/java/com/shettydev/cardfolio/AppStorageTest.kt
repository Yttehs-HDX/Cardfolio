package com.shettydev.cardfolio

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.data.FinancialAccountEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AppStorageTest {
    @Test fun factoryMigratesAndReopensTheSamePrivateDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        check(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        val directory = requireNotNull(context.getDatabasePath("wallet.db").parentFile)
        check(directory.isDirectory || directory.mkdirs())
        val file = File.createTempFile("storage-factory-", ".db", directory)
        val old = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        old.use {
            it.execSQL("CREATE TABLE faces (id TEXT NOT NULL PRIMARY KEY, imagePath TEXT NOT NULL, fit TEXT NOT NULL, ratio REAL NOT NULL, corner INTEGER NOT NULL)")
            it.execSQL("CREATE TABLE entries (id TEXT NOT NULL PRIMARY KEY, faceId TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, category TEXT NOT NULL, FOREIGN KEY(faceId) REFERENCES faces(id) ON UPDATE NO ACTION ON DELETE RESTRICT)")
            it.execSQL("CREATE INDEX index_entries_faceId ON entries(faceId)")
            it.execSQL("CREATE TABLE profiles (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, layout TEXT NOT NULL)")
            it.execSQL("CREATE TABLE profile_entries (profileId TEXT NOT NULL, entryId TEXT NOT NULL, position INTEGER NOT NULL, visible INTEGER NOT NULL, PRIMARY KEY(profileId, entryId), FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(entryId) REFERENCES entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
            it.execSQL("CREATE INDEX index_profile_entries_entryId ON profile_entries(entryId)")
            it.execSQL("INSERT INTO faces VALUES ('face','/private/test-image','Crop',1.5,20)")
            it.execSQL("INSERT INTO entries VALUES ('card','face','Original card','','')")
            it.execSQL("INSERT INTO profiles VALUES ('default','Original profile','Stack')")
            it.execSQL("INSERT INTO profile_entries VALUES ('default','card',0,1)")
            it.version = 1
        }
        val isolated = DatabaseTestContext(context, file)
        val identity = AccountIdentity(AccountSource.MANUAL, "default", null, "account")
        val first = AppStorage.openDatabase(isolated)
        try {
            assertEquals(file.canonicalFile, File(requireNotNull(first.openHelper.databaseName)).canonicalFile)
            val row = first.walletDao().cards("default").first().single()
            assertEquals("Original card", row.entry.name)
            assertEquals(1f, row.face.zoom, 0f)
            assertEquals(true, row.face.showAccountName)
            assertEquals(true, row.face.showAmount)
            assertEquals(0f, row.face.accountNameX, 0f)
            // The legacy overlay migration moves these labels to their compatibility positions.
            assertEquals(0f, row.face.accountNameY, 0f)
            assertEquals(0f, row.face.amountX, 0f)
            assertEquals(1f, row.face.amountY, 0f)
            first.walletDao().setLayout("default", "Grid")
            first.financeDao().insertAccount(
                FinancialAccountEntity(
                    id = "account",
                    profileId = "default",
                    name = "Checking",
                    category = "CASH",
                    kind = "ASSET",
                    currencyCode = "USD",
                    sourceType = "MANUAL",
                    archived = false,
                    createdAt = 0,
                    updatedAt = 0,
                )
            )
            first.walletDao().setAccountIncluded(identity, false)
        } finally { first.close() }
        val second = AppStorage.openDatabase(isolated)
        try {
            assertNotSame(first, second)
            assertEquals("Grid", second.walletDao().profile("default").first()!!.layout)
            assertEquals(setOf(identity), second.walletDao().observeExcludedAccounts("default").first())
            assertEquals(WALLET_SCHEMA_VERSION, second.openHelper.readableDatabase.version)
        } finally { second.close() }
    }

    @Test fun settingsFactorySharesOneDataStorePerApplication() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        assertSame(AppStorage.settings(app), AppStorage.settings(app))
        assertSame(AppStorage.settings(app), app.settings)
    }

    @Test fun credentialFactoryUsesOnlyTheRequestedPrivatePreferences() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        check(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        val name = "storage-test-${UUID.randomUUID()}"
        val directory = File(context.applicationInfo.dataDir, "shared_prefs")
        check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, "$name.xml")
        check(file.createNewFile())
        file.outputStream().use { it.write("<?xml version=\"1.0\" encoding=\"utf-8\"?><map />".toByteArray()) }
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        check(prefs.edit().putString("remove", "fake").putString("keep", "fake").commit())
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(requested: String, mode: Int): SharedPreferences {
                assertEquals("wealthfolio_secrets", requested)
                assertEquals(Context.MODE_PRIVATE, mode)
                return prefs
            }
        }
        AppStorage.secrets(isolated).delete("remove")
        assertFalse(prefs.contains("remove"))
        assertEquals("fake", prefs.getString("keep", null))
    }

    private class DatabaseTestContext(base: Context, private val file: File) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getDatabasePath(name: String): File {
            require(name == "wallet.db" || name == file.absolutePath)
            return file
        }
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase {
            require(name == "wallet.db" || name == file.absolutePath)
            return baseContext.openOrCreateDatabase(file.name, mode, factory)
        }
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase {
            require(name == "wallet.db" || name == file.absolutePath)
            return baseContext.openOrCreateDatabase(file.name, mode, factory, errorHandler)
        }
    }
}
