package com.cardfolio.app.backup

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cardfolio.app.WalletDatabase
import com.cardfolio.app.finance.BalanceCalculator
import com.cardfolio.app.finance.Money
import com.cardfolio.app.finance.data.toModel
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.time.Instant
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class PortableRestorePrototypeTest {
    private lateinit var context: Context
    private lateinit var source: WalletDatabase
    private lateinit var dbName: String
    private lateinit var root: File
    private lateinit var image: File
    private lateinit var remoteId: String
    private lateinit var isolatedContext: Context
    private lateinit var testSecrets: SharedPreferences

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        check(context.packageName in setOf("com.cardfolio.app.sandbox", "com.cardfolio.app.safetycheck"))
        remoteId = UUID.randomUUID().toString()
        val preferenceName = "restore-test-secrets-${UUID.randomUUID()}"
        val preferencesDir = File(context.applicationInfo.dataDir, "shared_prefs")
        check(preferencesDir.isDirectory || preferencesDir.mkdir())
        val preferencesFile = File(preferencesDir, "$preferenceName.xml")
        check(preferencesFile.createNewFile())
        preferencesFile.outputStream().use { it.write("<?xml version=\"1.0\" encoding=\"utf-8\"?><map />".toByteArray()) }
        testSecrets = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        check(testSecrets.edit().putString(remoteId, "synthetic-restore-test").commit())
        isolatedContext = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "wealthfolio_secrets") testSecrets else super.getSharedPreferences(name, mode)
        }
        dbName = "restore-source-${UUID.randomUUID()}.db"
        val databaseFile = context.getDatabasePath(dbName)
        check(databaseFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(databaseFile.createNewFile())
        source = Room.databaseBuilder(context, WalletDatabase::class.java, dbName).build()
        root = File(context.cacheDir, "restore-test-${UUID.randomUUID()}").apply { check(mkdir()) }
        val imageDir = File(context.filesDir, "card-faces")
        check(!Files.isSymbolicLink(imageDir.toPath()))
        check(imageDir.isDirectory || imageDir.mkdir())
        check(imageDir.canonicalFile.parentFile == context.filesDir.canonicalFile)
        image = File.createTempFile("restore-test-", ".image", imageDir)
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let { bitmap ->
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        val db = source.openHelper.writableDatabase
        db.execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES('p1','First','Grid','MANUAL'),('p2','Second','Stack','WEALTHFOLIO')")
        db.execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES(?,?,?,?,?,?,?,?)", arrayOf("face", image.absolutePath, "Crop", 1.5, 8, 1.0, 0.0, 0.0))
        db.execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('card1','face','Card One','',''),('card2','face','Card Two','','Account')")
        db.execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('p1','card1',1,1,1),('p1','card2',0,1,1),('p2','card1',0,1,0)")
        db.execSQL("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt,note) VALUES('a','p1','Bank','BANK','ASSET','USD','MANUAL',1,1,2,'note')")
        db.execSQL("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES('p1','card1','a',1),('p1','card2','a',1)")
        db.execSQL("INSERT INTO balance_snapshots(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,description,note,createdAt,updatedAt,deletedAt) VALUES('s','a',1,1,10000,'USD','','',1,1,NULL)")
        db.execSQL("INSERT INTO transactions(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,kind,category,description,externalId,transferGroupId,createdAt,updatedAt,deletedAt) VALUES('t','a',2,2,-250,'USD','EXPENSE','','',NULL,NULL,2,2,NULL)")
        db.execSQL("INSERT INTO remote_connections(id,profileId,url,remoteProfileId,skipTls,syncedAt,truncated,lastFailure,originalCount,authMode,displayName) VALUES(?,'p2','https://example.test/mcp','remote',0,1,0,NULL,NULL,'MCP','Remote')", arrayOf(remoteId))
        db.execSQL("INSERT INTO remote_selection(profileId,connectionId,generation) VALUES('p2',?,1)", arrayOf(remoteId))
        db.execSQL("INSERT INTO remote_accounts(connectionId,accountId,name,currency,type,value,valueType,updatedAt,cachedAt,stale) VALUES(?,'ra','Remote Account','USD','CASH','10',NULL,NULL,1,0)", arrayOf(remoteId))
        db.execSQL("INSERT INTO remote_bindings(profileId,entryId,connectionId,accountId) VALUES('p2','card1',?,'ra')", arrayOf(remoteId))
    }

    @After fun closeSource() {
        if (::source.isInitialized) source.close()
    }

    private suspend fun archive(): File = File(root, "source.cardfolio").also {
        PortableSnapshotExporter.export(context, source, it, "test", 1234, PortablePreferences("p2", true))
    }

    @Test fun restoresRowsAndImagesIntoSeparateDatabase() = runBlocking {
        val input = archive()
        val databasesBefore = context.databaseList().toSet()
        val imageDirectory = File(context.filesDir, "card-faces").canonicalFile
        val imagesBefore = requireNotNull(imageDirectory.listFiles()).map { it.canonicalPath }.toSet()
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedContext, input)
        assertTrue(result.databaseName.matches(Regex("portable-restore-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.db")))
        assertFalse(result.databaseName in databasesBefore)
        val restoredDatabaseFile = context.getDatabasePath(result.databaseName)
        assertFalse(Files.isSymbolicLink(restoredDatabaseFile.toPath()))
        assertEquals(requireNotNull(context.getDatabasePath(dbName).parentFile).canonicalFile, restoredDatabaseFile.canonicalFile.parentFile)
        assertTrue(restoredDatabaseFile.isFile)
        assertEquals(PortablePreferences("p2", true), result.preferences)
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            val sql = restored.openHelper.readableDatabase
            sql.query("SELECT imagePath FROM faces WHERE id='face'").use {
                assertTrue(it.moveToFirst())
                val restoredImage = File(it.getString(0))
                assertFalse(Files.isSymbolicLink(restoredImage.toPath()))
                assertEquals(imageDirectory, restoredImage.canonicalFile.parentFile)
                assertTrue(restoredImage.name.startsWith("restore-") && restoredImage.name.endsWith(".image"))
                assertFalse(restoredImage.canonicalPath in imagesBefore)
                assertNotEquals(image.canonicalPath, restoredImage.canonicalPath)
                assertArrayEquals(image.readBytes(), restoredImage.readBytes())
            }
            sql.query("SELECT entryId,position,showBalance FROM profile_entries WHERE profileId='p1' ORDER BY position").use {
                assertTrue(it.moveToFirst()); assertEquals("card2", it.getString(0)); assertEquals(0, it.getInt(1))
                assertTrue(it.moveToNext()); assertEquals("card1", it.getString(0)); assertEquals(1, it.getInt(1)); assertEquals(1, it.getInt(2))
            }
            sql.query("SELECT COUNT(*) FROM account_bindings WHERE accountId='a'").use { assertTrue(it.moveToFirst()); assertEquals(2, it.getInt(0)) }
            sql.query("SELECT signedAmountMinor FROM balance_snapshots WHERE id='s'").use { assertTrue(it.moveToFirst()); assertEquals(10000L, it.getLong(0)) }
            sql.query("SELECT signedAmountMinor FROM transactions WHERE id='t'").use { assertTrue(it.moveToFirst()); assertEquals(-250L, it.getLong(0)) }
            val finance = restored.financeDao()
            val balance = BalanceCalculator.calculate(requireNotNull(finance.account("p1", "a")).toModel(),
                finance.snapshots("a").map { it.toModel() }, finance.transactions("a").map { it.toModel() }, Instant.ofEpochMilli(3))
            assertEquals(Money.fromMinorUnits(9750, "USD"), balance)
            sql.query("SELECT COUNT(*) FROM remote_bindings WHERE profileId='p2' AND accountId='ra'").use { assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            sql.query("SELECT id FROM remote_connections WHERE profileId='p2'").use {
                assertTrue(it.moveToFirst())
                val restoredConnection = it.getString(0)
                assertNotEquals(remoteId, restoredConnection)
                assertEquals("synthetic-restore-test", testSecrets.getString(remoteId, null))
                assertFalse(testSecrets.contains(restoredConnection))
            }
            sql.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
        } finally { restored.close() }
    }

    @Test fun missingFaceReferenceIsRejectedBeforeDatabaseCreation() = runBlocking {
        val bad = rewrite(archive(), "bad-reference.cardfolio") { name, bytes ->
            if (name.endsWith("cards.json")) String(bytes).replace("\"faceId\":\"face\"", "\"faceId\":\"missing\"").toByteArray() else bytes
        }
        val before = context.databaseList().toSet()
        try { PortableRestorePrototype.restoreToNewTestSpace(isolatedContext, bad); fail("Broken reference accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
        assertTrue(image.isFile)
        source.openHelper.readableDatabase.query("SELECT COUNT(*) FROM entries").use { assertTrue(it.moveToFirst()); assertEquals(2, it.getInt(0)) }
    }

    @Test fun invalidImageIsRejectedBeforeDatabaseCreation() = runBlocking {
        val bad = rewrite(archive(), "bad-image.cardfolio") { name, bytes ->
            if (name.contains("/images/")) "not an image".toByteArray() else bytes
        }
        val before = context.databaseList().toSet()
        try { PortableRestorePrototype.restoreToNewTestSpace(isolatedContext, bad); fail("Invalid image accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
        assertTrue(image.isFile)
    }

    @Test fun duplicateIdsAreRejectedEvenIfManifestCountsMatch() = runBlocking {
        val sourceArchive = archive()
        val altered = File(root, "duplicate.cardfolio")
        val metadata = PortableContainer.validate(sourceArchive)
        ZipFile(sourceArchive).use { zip ->
            val entries = zip.entries().toList().filter { it.name != PortableContainer.MANIFEST }.map { entry ->
                val content = zip.getInputStream(entry).use { it.readBytes() }
                val bytes = if (entry.name.endsWith("cards.json")) {
                    val document = JsonParser.parseString(String(content)).asJsonObject
                    document.getAsJsonArray("entries").add(document.getAsJsonArray("entries")[0].deepCopy())
                    document.toString().toByteArray()
                } else content
                PortableContainer.EntrySource(entry.name) { ByteArrayInputStream(bytes) }
            }
            PortableContainer.write(altered, "test", 1234, 10, metadata.counts + ("entries" to 3), entries)
        }
        val before = context.databaseList().toSet()
        try { PortableRestorePrototype.restoreToNewTestSpace(isolatedContext, altered); fail("Duplicate ID accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
    }

    @Test fun incorrectManifestCountsAreRejected() = runBlocking {
        val original = archive()
        val altered = File(root, "bad-count.cardfolio")
        val metadata = PortableContainer.validate(original)
        ZipFile(original).use { zip ->
            val entries = zip.entries().toList().filter { it.name != PortableContainer.MANIFEST }.map { entry ->
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                PortableContainer.EntrySource(entry.name) { ByteArrayInputStream(bytes) }
            }
            PortableContainer.write(altered, "test", 1234, 10, metadata.counts + ("entries" to 3), entries)
        }
        val before = context.databaseList().toSet()
        try { PortableRestorePrototype.restoreToNewTestSpace(isolatedContext, altered); fail("Incorrect count accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
    }

    @Test fun restoresRemoteBindingWhenAccountIsMissingFromCache() = runBlocking {
        source.openHelper.writableDatabase.execSQL("DELETE FROM remote_accounts WHERE connectionId=? AND accountId='ra'", arrayOf(remoteId))
        val before = context.databaseList().toSet()
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedContext, archive())
        assertTrue(result.databaseName.matches(Regex("portable-restore-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.db")))
        assertFalse(result.databaseName in before)
        val restoredFile = context.getDatabasePath(result.databaseName)
        assertFalse(Files.isSymbolicLink(restoredFile.toPath()))
        assertEquals(requireNotNull(context.getDatabasePath(dbName).parentFile).canonicalFile, restoredFile.canonicalFile.parentFile)
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT accountId FROM remote_bindings WHERE profileId='p2'").use {
                assertTrue(it.moveToFirst()); assertEquals("ra", it.getString(0))
            }
            restored.openHelper.readableDatabase.query("SELECT COUNT(*) FROM remote_accounts").use {
                assertTrue(it.moveToFirst()); assertEquals(0, it.getInt(0))
            }
        } finally { restored.close() }
    }

    private fun rewrite(sourceArchive: File, name: String, transform: (String, ByteArray) -> ByteArray): File {
        val output = File(root, name)
        val metadata = PortableContainer.validate(sourceArchive)
        ZipFile(sourceArchive).use { zip ->
            val entries = zip.entries().toList().filter { it.name != PortableContainer.MANIFEST }.map { entry ->
                val bytes = transform(entry.name, zip.getInputStream(entry).use { it.readBytes() })
                PortableContainer.EntrySource(entry.name) { ByteArrayInputStream(bytes) }
            }
            PortableContainer.write(output, metadata.appVersion, metadata.createdAt, metadata.schemaVersion, metadata.counts, entries)
        }
        return output
    }
}
