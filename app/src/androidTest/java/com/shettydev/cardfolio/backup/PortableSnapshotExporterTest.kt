package com.shettydev.cardfolio.backup

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.AppScope
import com.shettydev.cardfolio.CURRENT_PROFILE
import com.shettydev.cardfolio.DataSafetyCoordinator
import com.shettydev.cardfolio.HIDE_BALANCES
import com.shettydev.cardfolio.Platform
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.WalletRepository
import com.shettydev.cardfolio.testAppScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class PortableSnapshotExporterTest {
    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: WalletDatabase
    private lateinit var scope: AppScope
    private lateinit var root: File
    private lateinit var image: File
    private val marker = "test-token-do-not-export-42"
    private val testSecrets = "export-test-secrets-${UUID.randomUUID()}"

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        check(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        dbName = "export-test-${UUID.randomUUID()}.db"
        val databaseFile = context.getDatabasePath(dbName)
        check(databaseFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(listOf("-wal", "-shm", "-journal").none { File(databaseFile.path + it).exists() })
        check(databaseFile.createNewFile())
        db = Room.databaseBuilder(context, WalletDatabase::class.java, dbName)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING).build()
        root = File(context.cacheDir, "snapshot-test-${UUID.randomUUID()}").apply { check(mkdir()) }
        val settings = PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") }
        scope = testAppScope(context, db, settings)
        val imageDir = File(context.filesDir, "card-faces")
        check(!Files.isSymbolicLink(imageDir.toPath()))
        check(imageDir.isDirectory || imageDir.mkdir())
        check(imageDir.canonicalFile.parentFile == context.filesDir.canonicalFile)
        image = File.createTempFile("export-test-", ".image", imageDir)
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let { bitmap ->
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        val preferencesDir = File(context.applicationInfo.dataDir, "shared_prefs")
        check(preferencesDir.isDirectory || preferencesDir.mkdir())
        val secretFile = File(preferencesDir, "$testSecrets.xml")
        check(!File(secretFile.path + ".bak").exists())
        check(secretFile.createNewFile())
        secretFile.outputStream().use { it.write("<?xml version=\"1.0\" encoding=\"utf-8\"?><map />".toByteArray()) }
        check(context.getSharedPreferences(testSecrets, Context.MODE_PRIVATE).edit().putString(marker, marker).commit())
        db.execute("INSERT INTO profiles(id,name,layout,sourceType) VALUES('p1','First','Grid','MANUAL'),('p2','Second','Stack','WEALTHFOLIO')")
        db.execute("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES(?,?,?,?,?,?,?,?)", "face", image.absolutePath, "Crop", 1.5, 8, 1.0, 0.0, 0.0)
        db.execute("INSERT INTO entries(id,faceId,name,description,category) VALUES('card1','face','Card One','',''),('card2','face','Card Two','','Account')")
        db.execute("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('p1','card1',1,1,1),('p1','card2',0,1,1),('p2','card1',0,1,0)")
        db.execute("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt,note) VALUES('a','p1','Bank','BANK','ASSET','USD','MANUAL',1,1,2,'note')")
        db.execute("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES('p1','card1','a',1),('p1','card2','a',1)")
        db.execute("INSERT INTO balance_snapshots(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,description,note,createdAt,updatedAt,deletedAt) VALUES('s','a',1,1,10000,'USD','','',1,1,NULL)")
        db.execute("INSERT INTO transactions(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,kind,category,description,externalId,transferGroupId,createdAt,updatedAt,deletedAt) VALUES('t','a',2,2,-250,'USD','EXPENSE','','',NULL,NULL,2,2,NULL)")
        db.execute("INSERT INTO remote_connections(id,profileId,url,remoteProfileId,skipTls,syncedAt,truncated,lastFailure,originalCount,authMode,displayName) VALUES('c','p2','https://example.test/mcp','remote',0,1,0,NULL,NULL,'MCP','Remote')")
        db.execute("INSERT INTO remote_selection(profileId,connectionId,generation) VALUES('p2','c',1)")
        db.execute("INSERT INTO remote_accounts(connectionId,accountId,name,currency,type,value,valueType,updatedAt,cachedAt,stale) VALUES('c','ra','Remote Account','USD','CASH','10',NULL,NULL,1,0)")
        db.execute("INSERT INTO remote_bindings(profileId,entryId,connectionId,accountId) VALUES('p2','card1','c','ra')")
    }

    @After fun cleanup() {
        db.close()
    }

    private fun archive() = File(root, "result.cardfolio")
    private suspend fun export(file: File) = PortableSnapshotExporter.exportFixture(scope, file.absolutePath.toPath(), 1234, PortablePreferences("p2", true))
    private fun json(zip: ZipFile, name: String): JsonObject =
        Json.parseToJsonElement(zip.getInputStream(zip.getEntry("cardfolio-backup/data/$name.json")).bufferedReader().readText()).jsonObject

    @Test fun exportsCommittedRowsImagesOrderingBindingsAndNoSecrets() = runBlocking {
        val result = archive()
        val manifest = export(result)
        assertEquals(2, manifest.counts["entries"])
        assertEquals(2, manifest.counts["profiles"])
        assertEquals(2, manifest.counts["account_bindings"])
        assertEquals(1, manifest.counts["images"])
        ZipFile(result).use { zip ->
            val cards = json(zip, "cards")
            assertEquals(2, cards.array("entries").size)
            val face = cards.array("faces")[0].jsonObject
            assertFalse("imagePath" in face)
            assertTrue(face.bool("showAccountName"))
            assertTrue(face.bool("showAmount"))
            assertEquals(0.0, face.number("accountNameX"), 0.0)
            assertEquals(1.0, face.number("accountNameY"), 0.0)
            assertEquals(1.0, face.number("amountX"), 0.0)
            assertEquals(1.0, face.number("amountY"), 0.0)
            val imageEntry = zip.getEntry("cardfolio-backup/images/${face.string("image")}")
            assertArrayEquals(image.readBytes(), zip.getInputStream(imageEntry).readBytes())
            val memberships = json(zip, "profiles").array("memberships")
            assertEquals(3, memberships.size)
            assertTrue(memberships.all { "displayCurrency" in it.jsonObject && it.jsonObject["displayCurrency"] == JsonNull })
            assertTrue(memberships.all { "supportedCurrencies" in it.jsonObject && it.jsonObject["supportedCurrencies"] == JsonNull })
            assertTrue(memberships.all { "spendCurrencyAuto" in it.jsonObject && !it.jsonObject.bool("spendCurrencyAuto") })
            assertTrue(json(zip, "accounts").array("accounts")[0].jsonObject.bool("archived"))
            assertEquals(-250, json(zip, "ledger").array("transactions")[0].jsonObject.integer("signedAmountMinor"))
            assertEquals(2, json(zip, "bindings").array("bindings").size)
            assertEquals(1, json(zip, "remote").array("bindings").size)
            assertTrue(json(zip, "preferences").bool("hideBalances"))
            assertTrue(json(zip, "preferences")["primaryCurrency"] == JsonNull)
            zip.entries().toList().filterNot { it.name.contains("/images/") }.forEach {
                assertFalse(zip.getInputStream(it).bufferedReader().readText().contains(marker))
            }
        }
        assertEquals(2L, db.queryLong("SELECT COUNT(*) FROM entries"))
    }

    @Test fun concurrentImageAndPreferenceChangesWaitForSnapshot() = runBlocking { withTimeout(30_000) {
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = PreferenceDataStoreFactory.create(scope = storeScope) { File(root, "isolated.preferences_pb") }
        val proceed = CompletableDeferred<Unit>()
        try {
            settings.edit { it[CURRENT_PROFILE] = "p2"; it[HIDE_BALANCES] = true }
            val entered = CompletableDeferred<Unit>()
            val blockedSettings = object : DataStore<Preferences> {
                override val data = flow {
                    entered.complete(Unit)
                    proceed.await()
                    emitAll(settings.data)
                }
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    settings.updateData(transform)
            }
            val oldBytes = image.readBytes()
            val replacement = File(root, "replacement.png")
            Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888).let { bitmap ->
                replacement.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                bitmap.recycle()
            }
            val repo = WalletRepository(Platform, db.walletDao(), "p1")
            val oldCard = repo.cards.first().first { it.entry.id == "card1" }
            val result = archive()
            val exporting = async(Dispatchers.IO) {
                PortableSnapshotExporter.export(testAppScope(context, db, blockedSettings), result.absolutePath.toPath(), 1234)
            }
            entered.await()
            val saving = async(start = CoroutineStart.UNDISPATCHED) {
                repo.save(oldCard, "Updated", "", "", "", Uri.fromFile(replacement).toString(), "Crop", 1.5f, 8)
            }
            val preferencesChange = async(start = CoroutineStart.UNDISPATCHED) {
                DataSafetyCoordinator.locked { settings.edit { it[CURRENT_PROFILE] = "p1"; it[HIDE_BALANCES] = false } }
            }
            assertFalse(saving.isCompleted)
            assertFalse(preferencesChange.isCompleted)
            assertTrue(image.isFile)
            proceed.complete(Unit)
            exporting.await()
            saving.await()
            preferencesChange.await()
            ZipFile(result).use { zip ->
                val cards = json(zip, "cards")
                val name = cards.array("entries").map { it.jsonObject }.first { it.string("id") == "card1" }.string("name")
                assertEquals("Card One", name)
                val face = cards.array("faces")[0].jsonObject
                assertArrayEquals(oldBytes, zip.getInputStream(zip.getEntry("cardfolio-backup/images/${face.string("image")}")).readBytes())
                assertEquals("p2", json(zip, "preferences").string("currentProfile"))
                assertTrue(json(zip, "preferences").bool("hideBalances"))
            }
            val currentCard = repo.cards.first().first { it.entry.id == "card1" }
            assertEquals("Updated", currentCard.entry.name)
            val storedImage = File(currentCard.face.imagePath)
            assertNotEquals(image.absolutePath, storedImage.absolutePath)
            assertTrue(storedImage.name.endsWith(".webp"))
            val decoded = requireNotNull(Platform.decodeImage(storedImage.absolutePath, 256))
            assertEquals(9, decoded.width)
            assertEquals(9, decoded.height)
            assertEquals("p1", settings.data.first()[CURRENT_PROFILE])
            assertFalse(settings.data.first()[HIDE_BALANCES]!!)
        } finally {
            proceed.complete(Unit)
            storeScope.cancel()
        }
    } }

    @Test fun cancelledExportReleasesCoordinatorAndLeavesSourceUnchanged() = runBlocking { withTimeout(20_000) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = PreferenceDataStoreFactory.create(scope = scope) { File(root, "cancel.preferences_pb") }
        val entered = CompletableDeferred<Unit>()
        val blockedSettings = object : DataStore<Preferences> {
            override val data = flow<Preferences> { entered.complete(Unit); CompletableDeferred<Unit>().await() }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = settings.updateData(transform)
        }
        val original = image.readBytes()
        val target = File(root, "cancelled.cardfolio")
        try {
            val job = async(Dispatchers.IO) { PortableSnapshotExporter.export(testAppScope(context, db, blockedSettings), target.absolutePath.toPath(), 1234) }
            entered.await()
            job.cancelAndJoin()
            assertFalse(target.exists())
            assertArrayEquals(original, image.readBytes())
            DataSafetyCoordinator.locked { settings.edit { it[CURRENT_PROFILE] = "p1" } }
            assertEquals("p1", settings.data.first()[CURRENT_PROFILE])
            assertEquals(2L, db.queryLong("SELECT COUNT(*) FROM entries"))
        } finally { scope.cancel() }
    } }

    @Test fun missingImageFailsWithoutArchiveOrDatabaseChanges() = runBlocking {
        assertTrue(image.delete())
        val result = archive()
        try { export(result); fail("missing image accepted") } catch (_: IllegalArgumentException) { }
        assertFalse(result.exists())
        assertEquals(2L, db.queryLong("SELECT COUNT(*) FROM entries"))
    }

    @Test fun credentialInConnectionUrlFailsClosed() = runBlocking {
        db.execute("UPDATE remote_connections SET url = ? WHERE id = 'c'", "https://example.test/mcp?token=$marker")
        val result = archive()
        try { export(result); fail("credential URL accepted") } catch (_: IllegalArgumentException) { }
        assertFalse(result.exists())
    }
}

private fun JsonObject.array(name: String) = getValue(name).jsonArray
private fun JsonObject.bool(name: String) = getValue(name).jsonPrimitive.boolean
private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.double
private fun JsonObject.integer(name: String) = getValue(name).jsonPrimitive.int
private fun JsonObject.string(name: String) = getValue(name).jsonPrimitive.content

private suspend fun WalletDatabase.execute(sql: String, vararg args: Any?) {
    useWriterConnection { connection ->
        connection.usePrepared(sql) { statement ->
            args.forEachIndexed { index, value ->
                when (value) {
                    null -> statement.bindNull(index + 1)
                    is String -> statement.bindText(index + 1, value)
                    is Int -> statement.bindLong(index + 1, value.toLong())
                    is Long -> statement.bindLong(index + 1, value)
                    is Double -> statement.bindDouble(index + 1, value)
                    is Boolean -> statement.bindBoolean(index + 1, value)
                    else -> error("Unsupported SQL argument: ${value::class}")
                }
            }
            statement.step()
        }
    }
}

private suspend fun WalletDatabase.queryLong(sql: String): Long =
    useReaderConnection { connection ->
        connection.usePrepared(sql) { statement ->
            check(statement.step()) { "No row for $sql" }
            statement.getLong(0)
        }
    }
