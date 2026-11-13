package com.shettydev.cardfolio

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OverlayDefaultMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WalletDatabase::class.java)

    @Test fun versionFifteenMovesOnlyUntouchedDefaultsToTheLeft() {
        val name = "overlay-default-migration-fifteen"
        helper.createDatabase(name, 14).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
            execSQL(
                "INSERT INTO faces(id,imagePath,fit,ratio,corner,accountNameX,accountNameY,amountX,amountY) " +
                    "VALUES ('default','/missing','Crop',1.5,16,0,1,1,1)"
            )
            execSQL(
                "INSERT INTO faces(id,imagePath,fit,ratio,corner,accountNameX,accountNameY,amountX,amountY) " +
                    "VALUES ('custom','/missing','Crop',1.5,16,0.2,0.3,0.8,0.7)"
            )
            close()
        }
        helper.runMigrationsAndValidate(name, 15, true, WalletDatabase.MIGRATION_14_15).use { db ->
            db.query("SELECT accountNameY, amountX FROM faces WHERE id='default'").use {
                check(it.moveToFirst())
                assertEquals(0.0, it.getDouble(0), 0.0)
                assertEquals(0.0, it.getDouble(1), 0.0)
            }
            db.query("SELECT accountNameY, amountX FROM faces WHERE id='custom'").use {
                check(it.moveToFirst())
                assertEquals(0.3, it.getDouble(0), 0.0)
                assertEquals(0.8, it.getDouble(1), 0.0)
            }
        }
    }
}
