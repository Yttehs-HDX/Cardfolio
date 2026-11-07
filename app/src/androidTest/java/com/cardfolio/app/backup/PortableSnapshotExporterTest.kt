package com.cardfolio.app.backup

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cardfolio.app.WalletDatabase
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class PortableSnapshotExporterTest {
    private lateinit var context: Context
    private lateinit var db: WalletDatabase
    private lateinit var dbName: String
    private lateinit var root: File
    private lateinit var image: File
    private val marker = "test-token-do-not-export-42"

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        check(context.packageName in setOf("com.cardfolio.app.sandbox", "com.cardfolio.app.safetycheck"))
        dbName = "export-test-${UUID.randomUUID()}.db"
        db = Room.databaseBuilder(context, WalletDatabase::class.java, dbName)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING).build()
        root = File(context.cacheDir, "snapshot-test-${UUID.randomUUID()}").apply { check(mkdirs()) }
        val imageDir = File(context.filesDir, "card-faces").apply { mkdirs() }
        image = File(imageDir, "export-test-${UUID.randomUUID()}")
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let { bitmap ->
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        context.getSharedPreferences("wealthfolio_secrets", Context.MODE_PRIVATE).edit().putString(marker, marker).commit()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES('p1','First','Grid','MANUAL'),('p2','Second','Stack','WEALTHFOLIO')")
        sql.execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES(?,?,?,?,?,?,?,?)", arrayOf("face", image.absolutePath, "Crop", 1.5, 8, 1.0, 0.0, 0.0))
        sql.execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('card1','face','Card One','',''),('card2','face','Card Two','','Account')")
        sql.execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('p1','card1',1,1,1),('p1','card2',0,1,1),('p2','card1',0,1,0)")
        sql.execSQL("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt,note) VALUES('a','p1','Bank','BANK','ASSET','USD','MANUAL',1,1,2,'note')")
        sql.execSQL("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES('p1','card1','a',1),('p1','card2','a',1)")
        sql.execSQL("INSERT INTO balance_snapshots(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,description,note,createdAt,updatedAt,deletedAt) VALUES('s','a',1,1,10000,'USD','','',1,1,NULL)")
        sql.execSQL("INSERT INTO transactions(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,kind,category,description,externalId,transferGroupId,createdAt,updatedAt,deletedAt) VALUES('t','a',2,2,-250,'USD','EXPENSE','','',NULL,NULL,2,2,NULL)")
        sql.execSQL("INSERT INTO remote_connections(id,profileId,url,remoteProfileId,skipTls,syncedAt,truncated,lastFailure,originalCount,authMode,displayName) VALUES('c','p2','https://example.test/mcp','remote',0,1,0,NULL,NULL,'MCP','Remote')")
        sql.execSQL("INSERT INTO remote_selection(profileId,connectionId,generation) VALUES('p2','c',1)")
        sql.execSQL("INSERT INTO remote_accounts(connectionId,accountId,name,currency,type,value,valueType,updatedAt,cachedAt,stale) VALUES('c','ra','Remote Account','USD','CASH','10',NULL,NULL,1,0)")
        sql.execSQL("INSERT INTO remote_bindings(profileId,entryId,connectionId,accountId) VALUES('p2','card1','c','ra')")
    }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(dbName)
        image.delete()
        root.deleteRecursively()
        context.getSharedPreferences("wealthfolio_secrets", Context.MODE_PRIVATE).edit().remove(marker).commit()
    }

    private fun archive() = File(root, "result.cardfolio")
    private suspend fun export(file: File) = PortableSnapshotExporter.export(context, db, file, "test", 1234, PortablePreferences("p2", true))
    private fun json(zip: ZipFile, name: String) = JsonParser.parseString(zip.getInputStream(zip.getEntry("cardfolio-backup/data/$name.json")).bufferedReader().readText()).asJsonObject

    @Test fun exportsCommittedRowsImagesOrderingBindingsAndNoSecrets() = runBlocking {
        val result = archive()
        val manifest = export(result)
        assertEquals(2, manifest.counts["entries"])
        assertEquals(2, manifest.counts["profiles"])
        assertEquals(2, manifest.counts["account_bindings"])
        assertEquals(1, manifest.counts["images"])
        ZipFile(result).use { zip ->
            val cards = json(zip, "cards")
            assertEquals(2, cards.getAsJsonArray("entries").size())
            val face = cards.getAsJsonArray("faces")[0].asJsonObject
            assertFalse(face.has("imagePath"))
            val imageEntry = zip.getEntry("cardfolio-backup/images/${face["image"].asString}")
            assertArrayEquals(image.readBytes(), zip.getInputStream(imageEntry).readBytes())
            assertEquals(3, json(zip, "profiles").getAsJsonArray("memberships").size())
            assertTrue(json(zip, "accounts").getAsJsonArray("accounts")[0].asJsonObject["archived"].asBoolean)
            assertEquals(-250, json(zip, "ledger").getAsJsonArray("transactions")[0].asJsonObject["signedAmountMinor"].asInt)
            assertEquals(2, json(zip, "bindings").getAsJsonArray("bindings").size())
            assertEquals(1, json(zip, "remote").getAsJsonArray("bindings").size())
            assertTrue(json(zip, "preferences")["hideBalances"].asBoolean)
            zip.entries().toList().filterNot { it.name.contains("/images/") }.forEach {
                assertFalse(zip.getInputStream(it).bufferedReader().readText().contains(marker))
            }
        }
        assertEquals(2, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM entries").use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun missingImageFailsWithoutArchiveOrDatabaseChanges() = runBlocking {
        assertTrue(image.delete())
        val result = archive()
        try { export(result); fail("missing image accepted") } catch (_: IllegalArgumentException) { }
        assertFalse(result.exists())
        assertEquals(2, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM entries").use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun credentialInConnectionUrlFailsClosed() = runBlocking {
        db.openHelper.writableDatabase.execSQL("UPDATE remote_connections SET url = ? WHERE id = 'c'", arrayOf("https://example.test/mcp?token=$marker"))
        val result = archive()
        try { export(result); fail("credential URL accepted") } catch (_: IllegalArgumentException) { }
        assertFalse(result.exists())
    }
}
