package com.shettydev.cardfolio

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardOverlayMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WalletDatabase::class.java)

    @Test fun versionTenAddsOverlayDefaultsAndKeepsFaceState() {
        val name = "card-overlay-migration-ten"
        helper.createDatabase(name, 10).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES ('f','/missing','Crop',1.5,16,2.0,0.25,-0.5)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES ('e','f','Card','','')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','e',0,1,1)")
            close()
        }
        helper.runMigrationsAndValidate(name, 11, true, WalletDatabase.MIGRATION_10_11).use { db ->
            db.query(
                "SELECT imagePath,fit,ratio,corner,zoom,offsetX,offsetY," +
                    "showAccountName,showAmount,accountNameX,accountNameY,amountX,amountY FROM faces WHERE id='f'"
            ).use {
                check(it.moveToFirst())
                assertEquals("/missing", it.getString(0))
                assertEquals("Crop", it.getString(1))
                assertEquals(1.5, it.getDouble(2), 0.0)
                assertEquals(16, it.getInt(3))
                assertEquals(2.0, it.getDouble(4), 0.0)
                assertEquals(0.25, it.getDouble(5), 0.0)
                assertEquals(-0.5, it.getDouble(6), 0.0)
                assertEquals(1, it.getInt(7))
                assertEquals(1, it.getInt(8))
                assertEquals(0.0, it.getDouble(9), 0.0)
                assertEquals(1.0, it.getDouble(10), 0.0)
                assertEquals(1.0, it.getDouble(11), 0.0)
                assertEquals(1.0, it.getDouble(12), 0.0)
            }
            db.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) }
        }
    }
}
