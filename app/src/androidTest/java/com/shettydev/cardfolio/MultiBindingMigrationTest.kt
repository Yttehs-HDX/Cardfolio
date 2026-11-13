package com.shettydev.cardfolio

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MultiBindingMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WalletDatabase::class.java)

    @Test fun versionElevenAllowsSeveralAccountsAndAddsDisplayCurrency() {
        val name = "multi-binding-migration"
        helper.createDatabase(name, 11).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY,showAccountName,showAmount,accountNameX,accountNameY,amountX,amountY) VALUES ('f','','Crop',1.586,20,1,0,0,1,1,0,1,1,1)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES ('e','f','Card','','')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','e',0,1,1)")
            execSQL("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt,note) VALUES ('a1','p','One','BANK','ASSET','CNY','MANUAL',0,1,1,''),('a2','p','Two','BANK','ASSET','USD','MANUAL',0,1,1,'')")
            execSQL("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES ('p','e','a1',1)")
            execSQL("INSERT INTO remote_connections(id,profileId,url,remoteProfileId,skipTls,syncedAt,truncated,lastFailure,originalCount,authMode,displayName) VALUES ('c','p','https://example.invalid','r',0,1,0,NULL,NULL,'REST','Remote')")
            execSQL("INSERT INTO remote_selection(profileId,connectionId,generation) VALUES ('p','c',0)")
            execSQL("INSERT INTO remote_accounts(connectionId,accountId,name,currency,type,value,valueType,updatedAt,cachedAt,stale) VALUES ('c','r1','R1','CNY','CASH','1','现金余额',NULL,1,0),('c','r2','R2','USD','CASH','2','现金余额',NULL,1,0)")
            execSQL("INSERT INTO remote_bindings(profileId,entryId,connectionId,accountId) VALUES ('p','e','c','r1')")
            close()
        }
        helper.runMigrationsAndValidate(name, 12, true, WalletDatabase.MIGRATION_11_12).use { db ->
            db.query("SELECT accountId FROM account_bindings WHERE profileId='p' AND entryId='e'").use {
                check(it.moveToFirst()); assertEquals("a1", it.getString(0)); check(!it.moveToNext())
            }
            db.query("SELECT accountId FROM remote_bindings WHERE profileId='p' AND entryId='e'").use {
                check(it.moveToFirst()); assertEquals("r1", it.getString(0)); check(!it.moveToNext())
            }
            db.query("SELECT displayCurrency FROM profile_entries WHERE profileId='p' AND entryId='e'").use {
                check(it.moveToFirst()); assertNull(it.getString(0))
            }
            db.execSQL("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES ('p','e','a2',2)")
            db.execSQL("INSERT INTO remote_bindings(profileId,entryId,connectionId,accountId) VALUES ('p','e','c','r2')")
            db.query("SELECT COUNT(*) FROM account_bindings WHERE profileId='p' AND entryId='e'").use {
                check(it.moveToFirst()); assertEquals(2, it.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM remote_bindings WHERE profileId='p' AND entryId='e'").use {
                check(it.moveToFirst()); assertEquals(2, it.getInt(0))
            }
            db.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) }
        }
    }
}
