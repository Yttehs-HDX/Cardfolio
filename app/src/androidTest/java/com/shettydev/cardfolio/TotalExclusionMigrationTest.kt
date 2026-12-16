package com.shettydev.cardfolio

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TotalExclusionMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WalletDatabase::class.java)

    @Test fun versionTwentyThreeMigratesAllExcludedBoundAccountsToAccountExclusions() {
        val name = "total-exclusion-migration"
        helper.createDatabase(name, 22).apply {
            execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES('p','Wallet','Stack','MANUAL'),('q','Other','Stack','MANUAL')")
            execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner) VALUES('f1','','Crop',1.586,20),('f2','','Crop',1.586,20),('f3','','Crop',1.586,20),('f4','','Crop',1.586,20)")
            execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('e1','f1','One','',''),('e2','f2','Two','',''),('e3','f3','Three','',''),('e4','f4','Four','','')")
            execSQL(
                "INSERT INTO profile_entries(profileId,entryId,position,visible,includeInTotal) VALUES" +
                    "('p','e1',0,1,0),('p','e2',1,1,0),('p','e3',2,1,1),('q','e4',0,1,0)"
            )
            execSQL(
                "INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,createdAt,updatedAt) VALUES" +
                    "('all-excluded','p','A','CASH','ASSET','USD','MANUAL',0,0)," +
                    "('mixed','p','B','CASH','ASSET','USD','MANUAL',0,0)," +
                    "('included','p','C','CASH','ASSET','USD','MANUAL',0,0)," +
                    "('unbound','p','D','CASH','ASSET','USD','MANUAL',0,0)," +
                    "('q-excluded','q','E','CASH','ASSET','USD','MANUAL',0,0)"
            )
            execSQL(
                "INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES" +
                    "('p','e1','all-excluded',0),('p','e2','all-excluded',0)," +
                    "('p','e1','mixed',0),('p','e3','mixed',0)," +
                    "('p','e3','included',0)," +
                    "('q','e4','q-excluded',0)"
            )
            execSQL(
                "INSERT INTO remote_connections(id,profileId,url,remoteProfileId,skipTls,truncated) VALUES" +
                    "('c','p','https://example.invalid','remote',0,0)"
            )
            execSQL(
                "INSERT INTO remote_bindings(profileId,entryId,connectionId,accountId) VALUES" +
                    "('p','e1','c','remote-all-excluded'),('p','e2','c','remote-all-excluded')," +
                    "('p','e1','c','remote-mixed'),('p','e3','c','remote-mixed')," +
                    "('p','e2','c','remote-single-excluded')"
            )
            close()
        }
        helper.runMigrationsAndValidate(name, 23, true, WalletDatabase.MIGRATION_22_23).use { db ->
            db.query("SELECT profileId, accountId FROM account_total_exclusions ORDER BY profileId, accountId").use { cursor ->
                val rows = mutableListOf<Pair<String, String>>()
                while (cursor.moveToNext()) rows += cursor.getString(0) to cursor.getString(1)
                assertEquals(listOf("p" to "all-excluded", "q" to "q-excluded"), rows)
            }
            db.query("SELECT profileId, connectionId, accountId FROM remote_total_exclusions ORDER BY profileId, connectionId, accountId").use { cursor ->
                val rows = mutableListOf<Triple<String, String, String>>()
                while (cursor.moveToNext()) rows += Triple(cursor.getString(0), cursor.getString(1), cursor.getString(2))
                assertEquals(
                    listOf(
                        Triple("p", "c", "remote-all-excluded"),
                        Triple("p", "c", "remote-single-excluded"),
                    ),
                    rows,
                )
            }
            db.query("SELECT includeInTotal FROM profile_entries ORDER BY profileId, entryId").use { cursor ->
                val rows = mutableListOf<Int>()
                while (cursor.moveToNext()) rows += cursor.getInt(0)
                assertEquals(listOf(0, 0, 1, 0), rows)
            }
        }
    }
}
