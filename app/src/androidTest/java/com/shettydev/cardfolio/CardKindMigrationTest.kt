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
class CardKindMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WalletDatabase::class.java)

    @Test fun versionThirteenDerivesAccountCardsAndPreservesExistingKinds() {
        val name = "card-kind-migration-thirteen"
        helper.createDatabase(name, 12).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES ('f1','/missing','Crop',1.5,16)")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES ('f2','/missing','Crop',1.5,16)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES ('account','f1','Account card','','Account')")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES ('payment','f2','Payment card','','Payment')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','account',0,1,1)")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','payment',1,1,1)")
            close()
        }
        helper.runMigrationsAndValidate(name, 13, true, WalletDatabase.MIGRATION_12_13).use { db ->
            db.query("SELECT id,cardKind,network FROM entries ORDER BY id").use {
                check(it.moveToFirst())
                assertEquals("account", it.getString(0))
                assertEquals("ACCOUNT", it.getString(1))
                assertNull(it.getString(2))
                check(it.moveToNext())
                assertEquals("payment", it.getString(0))
                assertEquals("PAYMENT", it.getString(1))
                assertNull(it.getString(2))
            }
        }
    }

    @Test fun versionNineteenAddsProviderAndNormalizesCardCategories() {
        val name = "card-provider-migration-nineteen"
        helper.createDatabase(name, 18).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES ('f1','/missing','Crop',1.5,16)")
            listOf(
                "a" to "银行储蓄",
                "b" to "信用卡",
                "c" to "钱包",
                "d" to "交通卡",
                "e" to "其他",
                "f" to "",
            ).forEach { (id, category) ->
                execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES ('$id','f1','Card $id','','$category')")
            }
            close()
        }
        helper.runMigrationsAndValidate(name, 19, true, WalletDatabase.MIGRATION_18_19).use { db ->
            db.query("SELECT category,provider FROM entries ORDER BY id").use {
                val expected = listOf("借记卡", "信用卡", "预付卡", "预付卡", "", "")
                expected.forEach { category ->
                    check(it.moveToNext())
                    assertEquals(category, it.getString(0))
                    assertEquals("", it.getString(1))
                }
            }
        }
    }

    @Test fun versionEighteenAddsPerNetworkTiersWithoutChangingLegacyTier() {
        val name = "card-tiers-migration-eighteen"
        helper.createDatabase(name, 17).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES ('f1','/missing','Crop',1.5,16)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category,cardKind,network,tier) VALUES ('card','f1','Card','','','PAYMENT','Mastercard','World')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','card',0,1,0)")
            close()
        }
        helper.runMigrationsAndValidate(name, 18, true, WalletDatabase.MIGRATION_17_18).use { db ->
            db.query("SELECT network,tier,tiers FROM entries WHERE id='card'").use {
                check(it.moveToFirst())
                assertEquals("Mastercard", it.getString(0))
                assertEquals("World", it.getString(1))
                assertNull(it.getString(2))
            }
        }
    }

    @Test fun versionSeventeenAddsNullableTierWithoutChangingMetadata() {
        val name = "card-tier-migration-seventeen"
        helper.createDatabase(name, 16).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES ('p','Wallet','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES ('f1','/missing','Crop',1.5,16)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category,cardKind,network) VALUES ('card','f1','Card','','','PAYMENT','Mastercard')")
            execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES ('p','card',0,1,0)")
            close()
        }
        helper.runMigrationsAndValidate(name, 17, true, WalletDatabase.MIGRATION_16_17).use { db ->
            db.query("SELECT cardKind,network,tier FROM entries WHERE id='card'").use {
                check(it.moveToFirst())
                assertEquals("PAYMENT", it.getString(0))
                assertEquals("Mastercard", it.getString(1))
                assertNull(it.getString(2))
            }
        }
    }
}
