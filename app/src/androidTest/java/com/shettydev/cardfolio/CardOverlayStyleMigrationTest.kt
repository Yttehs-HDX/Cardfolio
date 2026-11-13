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
class CardOverlayStyleMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WalletDatabase::class.java)

    @Test fun versionFourteenAddsOverlayStyleDefaults() {
        val name = "card-overlay-style-migration-fourteen"
        helper.createDatabase(name, 13).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES ('f','/missing','Crop',1.5,16)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES ('e','f','Card','','')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','e',0,1,1)")
            close()
        }
        helper.runMigrationsAndValidate(name, 14, true, WalletDatabase.MIGRATION_13_14).use { db ->
            db.query("SELECT overlayTextScale, overlayTextColor FROM faces WHERE id='f'").use {
                check(it.moveToFirst())
                assertEquals(1.0, it.getDouble(0), 0.0)
                assertNull(it.getString(1))
            }
        }
    }
}
