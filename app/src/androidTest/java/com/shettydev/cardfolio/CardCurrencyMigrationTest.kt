package com.shettydev.cardfolio

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardCurrencyMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WalletDatabase::class.java)

    @Test fun versionTwentyTwoAddsSpendCurrencyAutoWithoutTouchingExistingCurrencies() {
        val name = "card-currency-migration"
        helper.createDatabase(name, 21).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES('p','Wallet','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES('f','','Crop',1.586,20)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('e','f','Card','','')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance,includeInTotal,displayCurrency,supportedCurrencies) VALUES('p','e',0,1,1,1,'CNY','CNY,USD')")
            close()
        }
        helper.runMigrationsAndValidate(name, 22, true, WalletDatabase.MIGRATION_21_22).use { db ->
            db.query("SELECT displayCurrency, supportedCurrencies, spendCurrencyAuto FROM profile_entries WHERE profileId='p' AND entryId='e'").use {
                check(it.moveToFirst())
                assertEquals("CNY", it.getString(0))
                assertEquals("CNY,USD", it.getString(1))
                assertFalse(it.getInt(2) != 0)
            }
        }
    }
}
