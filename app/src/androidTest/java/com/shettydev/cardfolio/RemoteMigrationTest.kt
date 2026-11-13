package com.shettydev.cardfolio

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

    @Test fun versionEightPreservesRemoteSelectionCacheAndBinding() {
        val name = "remote-migration-eight"
        helper.createDatabase(name, 8).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Remote','Stack','WEALTHFOLIO')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES ('f','/missing','Crop',1.5,16)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES ('e','f','Card','','')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','e',0,1,1)")
            execSQL("INSERT INTO remote_connections(id,profileId,url,remoteProfileId,skipTls,syncedAt,truncated,lastFailure) VALUES ('c','p','https://example.invalid','rp',0,123,1,NULL)")
            execSQL("INSERT INTO remote_accounts(connectionId,accountId,name,currency,type,value,valueType,updatedAt,cachedAt,stale) VALUES ('c','a','Cash','USD','CASH','12.34','现金余额',NULL,123,1)")
            execSQL("INSERT INTO remote_bindings(profileId,entryId,connectionId,accountId) VALUES ('p','e','c','a')")
            close()
        }
        helper.runMigrationsAndValidate(name, 9, true, WalletDatabase.MIGRATION_8_9).use { db ->
            db.query("SELECT s.connectionId,s.generation,c.remoteProfileId,c.originalCount FROM remote_selection s JOIN remote_connections c ON c.id=s.connectionId WHERE s.profileId='p'").use {
                check(it.moveToFirst()); assertEquals("c", it.getString(0)); assertEquals(0L, it.getLong(1)); assertEquals("rp", it.getString(2)); check(it.isNull(3))
            }
            db.query("SELECT value,cachedAt,stale FROM remote_accounts WHERE connectionId='c' AND accountId='a'").use {
                check(it.moveToFirst()); assertEquals("12.34", it.getString(0)); assertEquals(123L, it.getLong(1)); assertEquals(1, it.getInt(2))
            }
            db.query("SELECT accountId FROM remote_bindings WHERE profileId='p' AND entryId='e' AND connectionId='c'").use {
                check(it.moveToFirst()); assertEquals("a", it.getString(0))
            }
            db.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) }
        }
    }

    @Test fun versionNineKeepsMcpConnectionSelectionBindingAndCache() {
        val name = "remote-migration-nine"
        helper.createDatabase(name, 9).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Remote','Stack','WEALTHFOLIO')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES ('f','/missing','Crop',1.5,16)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES ('e','f','Card','','')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','e',0,1,1)")
            execSQL("INSERT INTO remote_connections(id,profileId,url,remoteProfileId,skipTls,syncedAt,truncated,lastFailure,originalCount) VALUES ('c','p','https://example.invalid','rp',0,123,1,NULL,51)")
            execSQL("INSERT INTO remote_selection(profileId,connectionId,generation) VALUES ('p','c',2)")
            execSQL("INSERT INTO remote_accounts(connectionId,accountId,name,currency,type,value,valueType,updatedAt,cachedAt,stale) VALUES ('c','a','Cash','USD','CASH','12.34','现金余额',NULL,123,1)")
            execSQL("INSERT INTO remote_bindings(profileId,entryId,connectionId,accountId) VALUES ('p','e','c','a')")
            close()
        }
        helper.runMigrationsAndValidate(name, 10, true, WalletDatabase.MIGRATION_9_10).use { db ->
            db.query("SELECT c.authMode,c.displayName,c.remoteProfileId,c.originalCount,s.generation FROM remote_connections c JOIN remote_selection s ON s.connectionId=c.id WHERE s.profileId='p'").use {
                check(it.moveToFirst()); assertEquals("MCP", it.getString(0)); check(it.isNull(1)); assertEquals("rp", it.getString(2)); assertEquals(51, it.getInt(3)); assertEquals(2L, it.getLong(4))
            }
            db.query("SELECT a.value,a.cachedAt,b.accountId FROM remote_accounts a JOIN remote_bindings b ON b.connectionId=a.connectionId AND b.accountId=a.accountId WHERE b.profileId='p' AND b.entryId='e'").use {
                check(it.moveToFirst()); assertEquals("12.34", it.getString(0)); assertEquals(123L, it.getLong(1)); assertEquals("a", it.getString(2))
            }
            db.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) }
        }
    }
}
