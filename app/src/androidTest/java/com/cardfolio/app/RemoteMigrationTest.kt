package com.cardfolio.app

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WalletDatabase::class.java)

    @Test fun versionSixKeepsRemoteValueAndItsReadTime() {
        val name = "remote-migration-six"
        helper.createDatabase(name, 6).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Remote','Stack','WEALTHFOLIO')")
            execSQL("INSERT INTO remote_connections VALUES ('c','p','https://example.invalid','rp',0,123,0)")
            execSQL("INSERT INTO remote_accounts VALUES ('c','a','Cash','USD','CASH','12.34','现金余额',NULL)")
            close()
        }
        helper.runMigrationsAndValidate(name, 7, true, WalletDatabase.MIGRATION_6_7).use { db ->
            db.query("SELECT value,cachedAt FROM remote_accounts WHERE connectionId='c' AND accountId='a'").use {
                check(it.moveToFirst())
                assertEquals("12.34", it.getString(0))
                assertEquals(123L, it.getLong(1))
            }
        }
    }

    @Test fun versionSevenPreservesConnectionAndCache() {
        val name = "remote-migration-seven"
        helper.createDatabase(name, 7).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Remote','Stack','WEALTHFOLIO')")
            execSQL("INSERT INTO remote_connections VALUES ('c','p','https://example.invalid','rp',0,123,0)")
            execSQL("INSERT INTO remote_accounts VALUES ('c','a','Cash','USD','CASH','12.34','现金余额',NULL,123,0)")
            close()
        }
        helper.runMigrationsAndValidate(name, 8, true, WalletDatabase.MIGRATION_7_8).use { db ->
            db.query("SELECT value,cachedAt FROM remote_accounts WHERE accountId='a'").use {
                check(it.moveToFirst()); assertEquals("12.34", it.getString(0)); assertEquals(123L, it.getLong(1))
            }
            db.query("SELECT remoteProfileId,lastFailure FROM remote_connections WHERE id='c'").use {
                check(it.moveToFirst()); assertEquals("rp", it.getString(0)); check(it.isNull(1))
            }
        }
    }
}
