package com.shettydev.cardfolio.backup

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.AppScope
import com.shettydev.cardfolio.CURRENT_PROFILE
import com.shettydev.cardfolio.HIDE_BALANCES
import com.shettydev.cardfolio.Platform
import com.shettydev.cardfolio.finance.BalanceCalculator
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.data.toModel
import com.shettydev.cardfolio.testAppScope
import com.shettydev.cardfolio.wealthfolio.SecretStore
import okio.Buffer
import okio.Path.Companion.toPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import kotlinx.datetime.Instant
import java.security.MessageDigest
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class PortableRestorePrototypeTest {
    private lateinit var context: Context
    private lateinit var source: WalletDatabase
    private lateinit var dbName: String
    private lateinit var root: File
    private lateinit var image: File
    private lateinit var remoteId: String
    private lateinit var isolatedScope: AppScope
    private lateinit var sourceScope: AppScope

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        check(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        RestoreJournal.clear(Platform)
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
        check(listOf("-wal", "-shm", "-journal").none { File(databaseFile.path + it).exists() })
        check(databaseFile.createNewFile())
        source = Room.databaseBuilder(context, WalletDatabase::class.java, dbName).build()
        root = File(context.cacheDir, "restore-test-${UUID.randomUUID()}").apply { check(mkdir()) }
        val imageDir = File(context.filesDir, "card-faces")
        check(!Files.isSymbolicLink(imageDir.toPath()))
        check(imageDir.isDirectory || imageDir.mkdir())
        check(imageDir.canonicalFile.parentFile == context.filesDir.canonicalFile)
        image = File.createTempFile("restore-test-", ".image", imageDir)
        val sourceSettings = PreferenceDataStoreFactory.create { File(root, "source-settings.preferences_pb") }
        val isolatedSettings = PreferenceDataStoreFactory.create { File(root, "isolated-settings.preferences_pb") }
        sourceScope = testAppScope(context, source, sourceSettings)
        isolatedScope = testAppScope(isolatedContext, source, isolatedSettings, SecretStore(isolatedContext))
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let { bitmap ->
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        val db = source.openHelper.writableDatabase
        db.execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES('p1','First','Grid','MANUAL'),('p2','Second','Stack','WEALTHFOLIO')")
        db.execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES(?,?,?,?,?,?,?,?)", arrayOf("face", image.absolutePath, "Crop", 1.5, 8, 1.0, 0.0, 0.0))
        db.execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('card1','face','Card One','',''),('card2','face','Card Two','','Account')")
        db.execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance,includeInTotal) VALUES('p1','card1',1,1,1,1),('p1','card2',0,1,1,0),('p2','card1',0,1,0,1)")
        db.execSQL("UPDATE profile_entries SET supportedCurrencies='CNY,USD', spendCurrencyAuto=1 WHERE profileId='p1' AND entryId='card1'")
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
        if (::context.isInitialized) RestoreJournal.clear(Platform)
    }

    private suspend fun archive(): File = File(root, "source.cardfolio").also {
        PortableSnapshotExporter.exportFixture(sourceScope, it.toPath(), 1234, PortablePreferences("p2", true))
    }

    @Test fun previewValidatesWithoutCreatingDatabaseOrCardImages() = runBlocking {
        val input = archive()
        val databasesBefore = context.databaseList().toSet()
        val imageDirectory = File(context.filesDir, "card-faces")
        val imagesBefore = requireNotNull(imageDirectory.list()).toSet()
        val preview = PortableRestorePrototype.preview(isolatedScope, input.toPath())
        assertEquals(1234L, preview.createdAt)
        assertEquals(2, preview.counts["entries"])
        assertEquals(2, preview.counts["profiles"])
        assertEquals(1, preview.counts["financial_accounts"])
        assertEquals(1, preview.counts["images"])
        assertEquals(databasesBefore, context.databaseList().toSet())
        assertEquals(imagesBefore, requireNotNull(imageDirectory.list()).toSet())
        assertTrue(image.isFile)
    }

    @Test fun localLedgerInsideAWealthfolioProfileIsAllowedWithoutARemoteBinding() = runBlocking {
        val db = source.openHelper.writableDatabase
        db.execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('p2','card2',1,1,0)")
        db.execSQL("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt,note) VALUES('local','p2','Local','BANK','ASSET','USD','MANUAL',0,1,2,'')")
        db.execSQL("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES('p2','card2','local',1)")
        db.execSQL("INSERT INTO balance_snapshots(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,description,note,createdAt,updatedAt,deletedAt) VALUES('local-s','local',1,1,5000,'USD','','',1,1,NULL)")

        val preview = PortableRestorePrototype.preview(isolatedScope, archive().toPath())
        assertEquals(2, preview.counts["financial_accounts"])
        assertEquals(2, preview.counts["balance_snapshots"])
    }

    @Test fun localLedgerCoexistsWithARemoteBindingInABackup() = runBlocking {
        val db = source.openHelper.writableDatabase
        db.execSQL("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt,note) VALUES('local','p2','Local','BANK','ASSET','USD','MANUAL',0,1,2,'')")
        db.execSQL("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES('p2','card1','local',1)")
        db.execSQL("INSERT INTO balance_snapshots(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,description,note,createdAt,updatedAt,deletedAt) VALUES('local-s','local',1,1,5000,'USD','','',1,1,NULL)")

        // The app keeps local history when a card gets a remote binding, so the backup must too.
        val preview = PortableRestorePrototype.preview(isolatedScope, archive().toPath())
        assertEquals(2, preview.counts["financial_accounts"])
        assertEquals(2, preview.counts["balance_snapshots"])
        assertEquals(1, preview.counts["remote_bindings"])
    }

    @Test fun wheelLayoutProfileRoundTripsThroughBackup() = runBlocking {
        // The Wheel layout was missing from the validator's allowed set, so a backup holding it
        // failed validation. Every stored layout must survive export and restore.
        source.openHelper.writableDatabase.execSQL("UPDATE profiles SET layout='Wheel' WHERE id='p1'")
        val input = archive()
        assertEquals(2, PortableRestorePrototype.preview(isolatedScope, input.toPath()).counts["profiles"])
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT layout FROM profiles WHERE id='p1'").use {
                assertTrue(it.moveToFirst())
                assertEquals("Wheel", it.getString(0))
            }
        } finally { restored.close() }
    }

    @Test fun cardWithoutImageExportsAnEmptyReferenceAndRestores() = runBlocking {
        source.openHelper.writableDatabase.execSQL(
            "INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES('preset-face','','Crop',1.586,20,1,0,0)")
        source.openHelper.writableDatabase.execSQL(
            "INSERT INTO entries(id,faceId,name,description,category) VALUES('preset-card','preset-face','Preset','','')")
        source.openHelper.writableDatabase.execSQL(
            "INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('p1','preset-card',2,1,0)")
        val input = archive()
        assertEquals(1, PortableRestorePrototype.preview(isolatedScope, input.toPath()).counts["images"])
        ZipFile(input).use { zip ->
            val cards = JsonParser.parseString(zip.getInputStream(zip.getEntry("cardfolio-backup/data/cards.json")).bufferedReader().readText()).asJsonObject
            val faces = cards.getAsJsonArray("faces").map { it.asJsonObject }
            assertEquals("", faces.single { it["id"].asString == "preset-face" }["image"].asString)
        }
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT imagePath FROM faces WHERE id='preset-face'").use {
                assertTrue(it.moveToFirst())
                assertEquals("", it.getString(0))
            }
        } finally { restored.close() }
    }

    @Test fun versionElevenOverlaySettingsRoundTrip() = runBlocking {
        source.openHelper.writableDatabase.execSQL(
            "UPDATE faces SET showAccountName=0,showAmount=1,accountNameX=0.25,accountNameY=0.5,amountX=0.75,amountY=0.9 WHERE id='face'")
        val input = archive()
        ZipFile(input).use { zip ->
            val cards = JsonParser.parseString(zip.getInputStream(zip.getEntry("cardfolio-backup/data/cards.json")).bufferedReader().readText()).asJsonObject
            val face = cards.getAsJsonArray("faces").map { it.asJsonObject }.single { it["id"].asString == "face" }
            assertFalse(face["showAccountName"].asBoolean)
            assertTrue(face["showAmount"].asBoolean)
            assertEquals(0.25, face["accountNameX"].asDouble, 0.0)
            assertEquals(0.5, face["accountNameY"].asDouble, 0.0)
            assertEquals(0.75, face["amountX"].asDouble, 0.0)
            assertEquals(0.9, face["amountY"].asDouble, 0.0)
        }
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query(
                "SELECT showAccountName,showAmount,accountNameX,accountNameY,amountX,amountY FROM faces WHERE id='face'"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
                assertEquals(1, it.getInt(1))
                assertEquals(0.25, it.getDouble(2), 0.0)
                assertEquals(0.5, it.getDouble(3), 0.0)
                assertEquals(0.75, it.getDouble(4), 0.0)
                assertEquals(0.9, it.getDouble(5), 0.0)
            }
        } finally { restored.close() }
    }

    @Test fun cardTierRoundTripsThroughBackup() = runBlocking {
        source.openHelper.writableDatabase.execSQL(
            "UPDATE entries SET cardKind='PAYMENT', network='Mastercard', tier='World' WHERE id='card1'")
        val input = archive()
        ZipFile(input).use { zip ->
            val cards = JsonParser.parseString(zip.getInputStream(zip.getEntry("cardfolio-backup/data/cards.json")).bufferedReader().readText()).asJsonObject
            val entry = cards.getAsJsonArray("entries").map { it.asJsonObject }.single { it["id"].asString == "card1" }
            assertEquals("Mastercard, Visa", entry["network"].asString)
            assertTrue(entry["tier"].isJsonNull)
            assertEquals("""{"Mastercard":"World","Visa":"Signature"}""", entry["tiers"].asString)
        }
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT network,tier,tiers FROM entries WHERE id='card1'").use {
                assertTrue(it.moveToFirst())
                assertEquals("Mastercard, Visa", it.getString(0))
                assertNull(it.getString(1))
                assertEquals("""{"Mastercard":"World","Visa":"Signature"}""", it.getString(2))
            }
        } finally { restored.close() }
    }

    @Test fun providerAndFixedCategoryRoundTripThroughBackup() = runBlocking {
        source.openHelper.writableDatabase.execSQL(
            "UPDATE entries SET provider='招商银行', category='信用卡' WHERE id='card1'")
        val input = archive()
        ZipFile(input).use { zip ->
            val cards = JsonParser.parseString(zip.getInputStream(zip.getEntry("cardfolio-backup/data/cards.json")).bufferedReader().readText()).asJsonObject
            val entry = cards.getAsJsonArray("entries").map { it.asJsonObject }.single { it["id"].asString == "card1" }
            assertEquals("招商银行", entry["provider"].asString)
            assertEquals("信用卡", entry["category"].asString)
        }
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT provider,category FROM entries WHERE id='card1'").use {
                assertTrue(it.moveToFirst())
                assertEquals("招商银行", it.getString(0))
                assertEquals("信用卡", it.getString(1))
            }
        } finally { restored.close() }
    }

    @Test fun versionEighteenArchiveGetsAnEmptyProvider() = runBlocking {
        val legacy = rewrite(archive(), "version-eighteen.cardfolio", schemaVersion = 18) { name, bytes ->
            when {
                name.endsWith("cards.json") -> {
                    val cards = JsonParser.parseString(String(bytes)).asJsonObject
                    cards.getAsJsonArray("entries").forEach { it.asJsonObject.remove("provider") }
                    cards.toString().toByteArray()
                }
                name.endsWith("profiles.json") -> {
                    val profiles = JsonParser.parseString(String(bytes)).asJsonObject
                    profiles.getAsJsonArray("memberships").forEach { it.asJsonObject.remove("supportedCurrencies"); it.asJsonObject.remove("includeInTotal"); it.asJsonObject.remove("spendCurrencyAuto") }
                    profiles.toString().toByteArray()
                }
                else -> bytes
            }
        }
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, legacy.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT COUNT(*), COUNT(NULLIF(provider,'')) FROM entries").use {
                assertTrue(it.moveToFirst())
                assertEquals(2, it.getInt(0))
                assertEquals(0, it.getInt(1))
            }
        } finally { restored.close() }
    }

    @Test fun versionSixteenArchiveRestoresWithoutATier() = runBlocking {
        val legacy = rewrite(archive(), "version-sixteen.cardfolio", schemaVersion = 16) { name, bytes ->
            when {
                name.endsWith("cards.json") -> {
                    val cards = JsonParser.parseString(String(bytes)).asJsonObject
                    cards.getAsJsonArray("entries").forEach { it.asJsonObject.remove("provider"); it.asJsonObject.remove("tier"); it.asJsonObject.remove("tiers") }
                    cards.toString().toByteArray()
                }
                name.endsWith("profiles.json") -> {
                    val profiles = JsonParser.parseString(String(bytes)).asJsonObject
                    profiles.getAsJsonArray("memberships").forEach { it.asJsonObject.remove("supportedCurrencies"); it.asJsonObject.remove("includeInTotal"); it.asJsonObject.remove("spendCurrencyAuto") }
                    profiles.toString().toByteArray()
                }
                else -> bytes
            }
        }
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, legacy.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT COUNT(*), COUNT(tier) FROM entries").use {
                assertTrue(it.moveToFirst())
                assertEquals(2, it.getInt(0))
                assertEquals(0, it.getInt(1))
            }
        } finally { restored.close() }
    }

    @Test fun versionTenArchiveRestoresWithOverlayDefaults() = runBlocking {
        val legacy = rewrite(archive(), "version-ten.cardfolio", schemaVersion = 10) { name, bytes ->
            when {
                name.endsWith("cards.json") -> {
                    val cards = JsonParser.parseString(String(bytes)).asJsonObject
                    cards.getAsJsonArray("faces").forEach { element ->
                        val face = element.asJsonObject
                        listOf("showAccountName", "showAmount", "accountNameX", "accountNameY", "amountX", "amountY",
                            "overlayTextScale", "overlayTextColor", "accountNameScale").forEach(face::remove)
                    }
                    cards.getAsJsonArray("entries").forEach { element ->
                        val entry = element.asJsonObject
                        listOf("provider", "cardKind", "network", "tier", "tiers").forEach(entry::remove)
                    }
                    cards.toString().toByteArray()
                }
                name.endsWith("profiles.json") -> {
                    val profiles = JsonParser.parseString(String(bytes)).asJsonObject
                    profiles.getAsJsonArray("memberships").forEach { it.asJsonObject.remove("displayCurrency"); it.asJsonObject.remove("supportedCurrencies"); it.asJsonObject.remove("includeInTotal"); it.asJsonObject.remove("spendCurrencyAuto") }
                    profiles.toString().toByteArray()
                }
                else -> bytes
            }
        }
        assertEquals(2, PortableRestorePrototype.preview(isolatedScope, legacy.toPath()).counts["entries"])
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, legacy.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query(
                "SELECT showAccountName,showAmount,accountNameX,accountNameY,amountX,amountY FROM faces WHERE id='face'"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals(1, it.getInt(0))
                assertEquals(1, it.getInt(1))
                assertEquals(0.0, it.getDouble(2), 0.0)
                assertEquals(1.0, it.getDouble(3), 0.0)
                assertEquals(1.0, it.getDouble(4), 0.0)
                assertEquals(1.0, it.getDouble(5), 0.0)
            }
        } finally { restored.close() }
    }

    @Test fun versionElevenArchiveGetsANullDisplayCurrency() = runBlocking {
        val legacy = rewrite(archive(), "version-eleven.cardfolio", schemaVersion = 11) { name, bytes ->
            when {
                name.endsWith("cards.json") -> {
                    val cards = JsonParser.parseString(String(bytes)).asJsonObject
                    cards.getAsJsonArray("faces").forEach { element ->
                        val face = element.asJsonObject
                        listOf("overlayTextScale", "overlayTextColor", "accountNameScale").forEach(face::remove)
                    }
                    cards.getAsJsonArray("entries").forEach { element ->
                        val entry = element.asJsonObject
                        listOf("provider", "cardKind", "network", "tier", "tiers").forEach(entry::remove)
                    }
                    cards.toString().toByteArray()
                }
                name.endsWith("profiles.json") -> {
                    val profiles = JsonParser.parseString(String(bytes)).asJsonObject
                    profiles.getAsJsonArray("memberships").forEach { it.asJsonObject.remove("displayCurrency"); it.asJsonObject.remove("supportedCurrencies"); it.asJsonObject.remove("includeInTotal"); it.asJsonObject.remove("spendCurrencyAuto") }
                    profiles.toString().toByteArray()
                }
                else -> bytes
            }
        }
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, legacy.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query(
                "SELECT displayCurrency FROM profile_entries WHERE profileId='p1' AND entryId='card1'"
            ).use { assertTrue(it.moveToFirst()); assertNull(it.getString(0)) }
            restored.openHelper.readableDatabase.query("SELECT COUNT(*) FROM account_bindings").use {
                assertTrue(it.moveToFirst()); assertEquals(2, it.getInt(0))
            }
        } finally { restored.close() }
    }

    @Test fun versionTwelveRoundTripsSeveralBindingsAndDisplayCurrency() = runBlocking {
        source.openHelper.writableDatabase.apply {
            execSQL("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt,note) VALUES('a2','p1','Second','BANK','ASSET','USD','MANUAL',0,1,2,'')")
            execSQL("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES('p1','card1','a2',3)")
            execSQL("UPDATE profile_entries SET displayCurrency='CNY' WHERE profileId='p1' AND entryId='card1'")
        }
        val input = archive()
        ZipFile(input).use { zip ->
            val profiles = JsonParser.parseString(zip.getInputStream(zip.getEntry("cardfolio-backup/data/profiles.json")).bufferedReader().readText()).asJsonObject
            val member = profiles.getAsJsonArray("memberships").map { it.asJsonObject }.single { it["profileId"].asString == "p1" && it["entryId"].asString == "card1" }
            assertEquals("CNY", member["displayCurrency"].asString)
            val bindings = JsonParser.parseString(zip.getInputStream(zip.getEntry("cardfolio-backup/data/bindings.json")).bufferedReader().readText()).asJsonObject
            assertEquals(2, bindings.getAsJsonArray("bindings").map { it.asJsonObject }.count {
                it["profileId"].asString == "p1" && it["entryId"].asString == "card1"
            })
        }
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query(
                "SELECT displayCurrency FROM profile_entries WHERE profileId='p1' AND entryId='card1'"
            ).use { assertTrue(it.moveToFirst()); assertEquals("CNY", it.getString(0)) }
            restored.openHelper.readableDatabase.query(
                "SELECT accountId FROM account_bindings WHERE profileId='p1' AND entryId='card1' ORDER BY accountId"
            ).use {
                assertTrue(it.moveToFirst()); assertEquals("a", it.getString(0))
                assertTrue(it.moveToNext()); assertEquals("a2", it.getString(0))
            }
        } finally { restored.close() }
    }

    @Test fun overlayStyleRoundTripsThroughBackup() = runBlocking {
        source.openHelper.writableDatabase.execSQL(
            "UPDATE faces SET overlayTextScale=1.3, overlayTextColor=4294954319 WHERE id='face'"
        )
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, archive().toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query(
                "SELECT overlayTextScale,overlayTextColor FROM faces WHERE id='face'"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals(1.3, it.getDouble(0), 0.0)
                assertEquals(4294954319L, it.getLong(1))
            }
        } finally { restored.close() }
    }

    @Test fun truncatedImageIsRejectedDuringPreviewWithoutWritingData() = runBlocking {
        val bad = rewrite(archive(), "truncated-image.cardfolio") { name, bytes ->
            if (name.contains("/images/")) bytes.copyOf(bytes.size / 2) else bytes
        }
        val databasesBefore = context.databaseList().toSet()
        val imageDirectory = File(context.filesDir, "card-faces")
        val imagesBefore = requireNotNull(imageDirectory.list()).toSet()
        try { PortableRestorePrototype.preview(isolatedScope, bad.toPath()); fail("Truncated image accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals(databasesBefore, context.databaseList().toSet())
        assertEquals(imagesBefore, requireNotNull(imageDirectory.list()).toSet())
        assertTrue(image.isFile)
    }

    @Test fun missingPngEndIsRejectedDuringPreview() = runBlocking {
        val bad = rewrite(archive(), "missing-png-end.cardfolio") { name, bytes ->
            if (name.contains("/images/")) bytes.copyOf(bytes.size - 12) else bytes
        }
        try { PortableRestorePrototype.preview(isolatedScope, bad.toPath()); fail("Truncated PNG accepted") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun missingJpegEndIsRejectedDuringPreview() = runBlocking {
        val jpeg = ByteArrayOutputStream()
        Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).let { bitmap ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, jpeg))
            bitmap.recycle()
        }
        val bytes = jpeg.toByteArray()
        check(bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte())
        val bad = rewrite(archive(), "missing-jpeg-end.cardfolio") { name, content ->
            if (name.contains("/images/")) bytes.copyOf(bytes.size - 2) else content
        }
        try { PortableRestorePrototype.preview(isolatedScope, bad.toPath()); fail("Truncated JPEG accepted") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun oversizedJsonStringIsRejectedBeforeCreatingData() = runBlocking {
        val bad = rewrite(archive(), "oversized-string.cardfolio") { name, bytes ->
            if (name.endsWith("cards.json")) String(bytes).replace("\"name\":\"Card One\"", "\"name\":\"${"x".repeat(1_100_000)}\"").toByteArray() else bytes
        }
        val before = context.databaseList().toSet()
        try { PortableRestorePrototype.preview(isolatedScope, bad.toPath()); fail("Oversized string accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
        assertTrue(image.isFile)
    }

    @Test fun invalidUtf8AndUnpairedSurrogateAreRejected() = runBlocking {
        val original = archive()
        val invalidUtf8 = rewrite(original, "invalid-utf8.cardfolio") { name, bytes ->
            if (name.endsWith("cards.json")) bytes.copyOf().also { data ->
                val position = String(data, Charsets.ISO_8859_1).indexOf("Card One")
                check(position >= 0)
                data[position] = 0xff.toByte()
            } else bytes
        }
        val invalidSurrogate = rewrite(original, "invalid-surrogate.cardfolio") { name, bytes ->
            if (name.endsWith("cards.json")) String(bytes, Charsets.UTF_8).replace("Card One", "\\ud800").toByteArray() else bytes
        }
        val before = context.databaseList().toSet()
        for (bad in listOf(invalidUtf8, invalidSurrogate)) {
            try { PortableRestorePrototype.preview(isolatedScope, bad.toPath()); fail("Malformed text accepted") } catch (_: Exception) { }
        }
        assertEquals(before, context.databaseList().toSet())
        assertTrue(image.isFile)
    }

    @Test fun validSupplementaryUnicodeSurvivesRestore() = runBlocking {
        val title = "Card \ud83c\udfb4"
        source.openHelper.writableDatabase.execSQL("UPDATE entries SET name=? WHERE id='card1'", arrayOf(title))
        val input = archive()
        val before = context.databaseList().toSet()
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        assertFalse(result.databaseName in before)
        assertTrue(result.databaseName.matches(Regex("portable-restore-[0-9a-f-]{36}\\.db")))
        val restoredFile = context.getDatabasePath(result.databaseName)
        assertFalse(Files.isSymbolicLink(restoredFile.toPath()))
        assertEquals(requireNotNull(context.getDatabasePath(dbName).parentFile).canonicalFile, restoredFile.canonicalFile.parentFile)
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT name FROM entries WHERE id='card1'").use {
                assertTrue(it.moveToFirst()); assertEquals(title, it.getString(0))
            }
        } finally { restored.close() }
    }

    @Test fun oneHundredDifferentImagesAndCardOrderSurviveRestore() = runBlocking {
        val expected = linkedMapOf<String, ByteArray>()
        val imageDirectory = File(context.filesDir, "card-faces").canonicalFile
        val sql = source.openHelper.writableDatabase
        sql.beginTransaction()
        try {
            repeat(100) { index ->
                val id = "bulk-$index"
                val faceId = "bulk-face-$index"
                val file = File.createTempFile("bulk-restore-test-", ".png", imageDirectory)
                Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).let { bitmap ->
                    bitmap.eraseColor((0xff000000L or (index.toLong() * 0x010307)).toInt())
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    bitmap.recycle()
                }
                expected[faceId] = file.readBytes()
                sql.execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES(?,?,?,?,?,?,?,?)", arrayOf(faceId, file.absolutePath, "Crop", 1.5, 8, 1.0, 0.0, 0.0))
                sql.execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES(?,?,?,?,?)", arrayOf(id, faceId, "Card $index", "", ""))
                sql.execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES(?,?,?,?,?)", arrayOf<Any>("p1", id, index + 2, 1, 0))
            }
            sql.setTransactionSuccessful()
        } finally { sql.endTransaction() }
        val input = archive()
        val beforeDatabases = context.databaseList().toSet()
        val beforeImages = requireNotNull(imageDirectory.listFiles()).map { it.canonicalPath }.toSet()
        val preview = PortableRestorePrototype.preview(isolatedScope, input.toPath())
        assertEquals(102, preview.counts["entries"])
        assertEquals(101, preview.counts["images"])
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        assertFalse(result.databaseName in beforeDatabases)
        assertTrue(result.databaseName.matches(Regex("portable-restore-[0-9a-f-]{36}\\.db")))
        val restoredFile = context.getDatabasePath(result.databaseName)
        assertFalse(Files.isSymbolicLink(restoredFile.toPath()))
        assertEquals(requireNotNull(context.getDatabasePath(dbName).parentFile).canonicalFile, restoredFile.canonicalFile.parentFile)
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            val paths = mutableSetOf<String>()
            restored.openHelper.readableDatabase.query("SELECT id,imagePath FROM faces WHERE id LIKE 'bulk-face-%'").use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val file = File(cursor.getString(1))
                    assertFalse(Files.isSymbolicLink(file.toPath()))
                    assertEquals(imageDirectory, file.canonicalFile.parentFile)
                    assertFalse(file.canonicalPath in beforeImages)
                    assertTrue(paths.add(file.canonicalPath))
                    assertArrayEquals(expected.getValue(id), file.readBytes())
                }
            }
            assertEquals(100, paths.size)
            restored.openHelper.readableDatabase.query("SELECT entryId FROM profile_entries WHERE profileId='p1' ORDER BY position").use { cursor ->
                assertTrue(cursor.moveToFirst()); assertEquals("card2", cursor.getString(0))
                assertTrue(cursor.moveToNext()); assertEquals("card1", cursor.getString(0))
                repeat(100) { index -> assertTrue(cursor.moveToNext()); assertEquals("bulk-$index", cursor.getString(0)) }
                assertFalse(cursor.moveToNext())
            }
        } finally { restored.close() }
    }

    @Test fun moreThanFiveThousandTransactionsSurviveRestore() = runBlocking {
        val sql = source.openHelper.writableDatabase
        sql.beginTransaction()
        try {
            repeat(6000) { index ->
                sql.execSQL("INSERT INTO transactions(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,kind,category,description,externalId,transferGroupId,createdAt,updatedAt,deletedAt) VALUES(?,?,?,?,?,'USD','EXPENSE','','',NULL,NULL,?,?,NULL)", arrayOf<Any>("bulk-t-$index", "a", index + 3, index + 3, -1, index + 3, index + 3))
            }
            sql.setTransactionSuccessful()
        } finally { sql.endTransaction() }
        val input = archive()
        assertEquals(6001, PortableRestorePrototype.preview(isolatedScope, input.toPath()).counts["transactions"])
        val before = context.databaseList().toSet()
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        assertFalse(result.databaseName in before)
        assertTrue(result.databaseName.matches(Regex("portable-restore-[0-9a-f-]{36}\\.db")))
        val restoredFile = context.getDatabasePath(result.databaseName)
        assertFalse(Files.isSymbolicLink(restoredFile.toPath()))
        assertEquals(requireNotNull(context.getDatabasePath(dbName).parentFile).canonicalFile, restoredFile.canonicalFile.parentFile)
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            val finance = restored.financeDao()
            val events = finance.transactions("a")
            assertEquals(6001, events.size)
            val balance = BalanceCalculator.calculate(requireNotNull(finance.account("p1", "a")).toModel(),
                finance.snapshots("a").map { it.toModel() }, events.map { it.toModel() }, Instant.fromEpochMilliseconds(7000))
            assertEquals(Money.fromMinorUnits(3750, "USD"), balance)
        } finally { restored.close() }
    }

    @Test fun largeImageIsStreamedAndRestoredUnchanged() = runBlocking {
        val directory = File(context.filesDir, "card-faces").canonicalFile
        val large = File.createTempFile("large-restore-test-", ".png", directory)
        val bitmap = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
        try {
            val row = IntArray(bitmap.width)
            val random = java.util.Random(0x12345678)
            repeat(bitmap.height) { y ->
                for (x in row.indices) {
                    row[x] = (random.nextInt() and 0x00ffffff) or 0xff000000.toInt()
                }
                bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
            }
            large.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { bitmap.recycle() }
        assertTrue("Test image must have a substantial encoded size", large.length() > 8L * 1024 * 1024)
        source.openHelper.writableDatabase.execSQL("UPDATE faces SET imagePath=? WHERE id='face'", arrayOf(large.absolutePath))
        val input = archive()
        assertEquals(1, PortableRestorePrototype.preview(isolatedScope, input.toPath()).counts["images"])
        val beforeDatabases = context.databaseList().toSet()
        val beforeImages = requireNotNull(directory.listFiles()).map { it.canonicalPath }.toSet()
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        assertFalse(result.databaseName in beforeDatabases)
        assertTrue(result.databaseName.matches(Regex("portable-restore-[0-9a-f-]{36}\\.db")))
        val resultFile = context.getDatabasePath(result.databaseName)
        assertFalse(Files.isSymbolicLink(resultFile.toPath()))
        assertEquals(requireNotNull(context.getDatabasePath(dbName).parentFile).canonicalFile, resultFile.canonicalFile.parentFile)
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT imagePath FROM faces WHERE id='face'").use {
                assertTrue(it.moveToFirst())
                val recovered = File(it.getString(0))
                assertFalse(Files.isSymbolicLink(recovered.toPath()))
                assertEquals(directory, recovered.canonicalFile.parentFile)
                assertFalse(recovered.canonicalPath in beforeImages)
                assertEquals(large.length(), recovered.length())
                fun digest(file: File): List<Byte> {
                    val hash = MessageDigest.getInstance("SHA-256")
                    file.inputStream().use { stream ->
                        val buffer = ByteArray(32768)
                        while (true) { val count = stream.read(buffer); if (count < 0) break; hash.update(buffer, 0, count) }
                    }
                    return hash.digest().toList()
                }
                assertEquals(digest(large), digest(recovered))
            }
        } finally { restored.close() }
    }

    @Test fun restoresRowsAndImagesIntoSeparateDatabase() = runBlocking {
        val input = archive()
        val databasesBefore = context.databaseList().toSet()
        val imageDirectory = File(context.filesDir, "card-faces").canonicalFile
        val imagesBefore = requireNotNull(imageDirectory.listFiles()).map { it.canonicalPath }.toSet()
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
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
            sql.query("SELECT entryId,position,showBalance,includeInTotal,spendCurrencyAuto FROM profile_entries WHERE profileId='p1' ORDER BY position").use {
                assertTrue(it.moveToFirst()); assertEquals("card2", it.getString(0)); assertEquals(0, it.getInt(1)); assertEquals(0, it.getInt(3)); assertEquals(1, it.getInt(4))
                assertTrue(it.moveToNext()); assertEquals("card1", it.getString(0)); assertEquals(1, it.getInt(1)); assertEquals(1, it.getInt(2)); assertEquals(1, it.getInt(3)); assertEquals(1, it.getInt(4))
            }
            sql.query("SELECT COUNT(*) FROM account_bindings WHERE accountId='a'").use { assertTrue(it.moveToFirst()); assertEquals(2, it.getInt(0)) }
            sql.query("SELECT signedAmountMinor FROM balance_snapshots WHERE id='s'").use { assertTrue(it.moveToFirst()); assertEquals(10000L, it.getLong(0)) }
            sql.query("SELECT signedAmountMinor FROM transactions WHERE id='t'").use { assertTrue(it.moveToFirst()); assertEquals(-250L, it.getLong(0)) }
            val finance = restored.financeDao()
            val balance = BalanceCalculator.calculate(requireNotNull(finance.account("p1", "a")).toModel(),
                finance.snapshots("a").map { it.toModel() }, finance.transactions("a").map { it.toModel() }, Instant.fromEpochMilliseconds(3))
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
        try { PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, bad.toPath()); fail("Broken reference accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
        assertTrue(image.isFile)
        source.openHelper.readableDatabase.query("SELECT COUNT(*) FROM entries").use { assertTrue(it.moveToFirst()); assertEquals(2, it.getInt(0)) }
    }

    @Test fun invalidImageIsRejectedBeforeDatabaseCreation() = runBlocking {
        val bad = rewrite(archive(), "bad-image.cardfolio") { name, bytes ->
            if (name.contains("/images/")) "not an image".toByteArray() else bytes
        }
        val before = context.databaseList().toSet()
        try { PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, bad.toPath()); fail("Invalid image accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
        assertTrue(image.isFile)
    }

    @Test fun duplicateIdsAreRejectedEvenIfManifestCountsMatch() = runBlocking {
        val sourceArchive = archive()
        val altered = File(root, "duplicate.cardfolio")
        val metadata = PortableContainer.validate(Platform, sourceArchive.toPath())
        ZipFile(sourceArchive).use { zip ->
            val entries = zip.entries().toList().filter { it.name != PortableContainer.MANIFEST }.map { entry ->
                val content = zip.getInputStream(entry).use { it.readBytes() }
                val bytes = if (entry.name.endsWith("cards.json")) {
                    val document = JsonParser.parseString(String(content)).asJsonObject
                    document.getAsJsonArray("entries").add(document.getAsJsonArray("entries")[0].deepCopy())
                    document.toString().toByteArray()
                } else content
                PortableContainer.EntrySource(entry.name) { output -> output.write(bytes) }
            }
            PortableContainer.write(Platform, altered.toPath(), "test", 1234, WALLET_SCHEMA_VERSION, metadata.counts + ("entries" to 3), entries)
        }
        val before = context.databaseList().toSet()
        try { PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, altered.toPath()); fail("Duplicate ID accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
    }

    @Test fun incorrectManifestCountsAreRejected() = runBlocking {
        val original = archive()
        val altered = File(root, "bad-count.cardfolio")
        val metadata = PortableContainer.validate(Platform, original.toPath())
        ZipFile(original).use { zip ->
            val entries = zip.entries().toList().filter { it.name != PortableContainer.MANIFEST }.map { entry ->
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                PortableContainer.EntrySource(entry.name) { output -> output.write(bytes) }
            }
            PortableContainer.write(Platform, altered.toPath(), "test", 1234, WALLET_SCHEMA_VERSION, metadata.counts + ("entries" to 3), entries)
        }
        val before = context.databaseList().toSet()
        try { PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, altered.toPath()); fail("Incorrect count accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(before, context.databaseList().toSet())
    }

    @Test fun restoresRemoteBindingWhenAccountIsMissingFromCache() = runBlocking {
        source.openHelper.writableDatabase.execSQL("DELETE FROM remote_accounts WHERE connectionId=? AND accountId='ra'", arrayOf(remoteId))
        val before = context.databaseList().toSet()
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, archive().toPath())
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

    @Test fun remoteCachePreservesNonIsoCurrency() = runBlocking {
        source.openHelper.writableDatabase.execSQL("UPDATE remote_accounts SET currency='USDT' WHERE connectionId=? AND accountId='ra'", arrayOf(remoteId))
        val input = archive()
        assertEquals(1, PortableRestorePrototype.preview(isolatedScope, input.toPath()).counts["remote_accounts"])
        val before = context.databaseList().toSet()
        val result = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, input.toPath())
        assertFalse(result.databaseName in before)
        assertTrue(result.databaseName.matches(Regex("portable-restore-[0-9a-f-]{36}\\.db")))
        val restoredFile = context.getDatabasePath(result.databaseName)
        assertFalse(Files.isSymbolicLink(restoredFile.toPath()))
        assertEquals(requireNotNull(context.getDatabasePath(dbName).parentFile).canonicalFile, restoredFile.canonicalFile.parentFile)
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, result.databaseName).build()
        try {
            restored.openHelper.readableDatabase.query("SELECT currency FROM remote_accounts WHERE accountId='ra'").use {
                assertTrue(it.moveToFirst()); assertEquals("USDT", it.getString(0))
            }
        } finally { restored.close() }
    }

    @Test fun restoreReplacesWorkspaceRowsImagesAndPreferences() = runBlocking {
        val targetName = "restore-target-${UUID.randomUUID()}.db"
        val targetFile = context.getDatabasePath(targetName)
        check(targetFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(!targetFile.exists())
        check(targetFile.createNewFile())
        val target = Room.databaseBuilder(context, WalletDatabase::class.java, targetName).build()
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = PreferenceDataStoreFactory.create(scope = storeScope) { File(root, "restore-settings.preferences_pb") }
        val directory = File(context.filesDir, "card-faces").canonicalFile
        val oldImage = File.createTempFile("old-restore-test-", ".image", directory)
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let { bitmap ->
            oldImage.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        try {
            target.openHelper.writableDatabase.apply {
                execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES('old','Old','Stack','MANUAL')")
                execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES('old-face',?,'Crop',1.586,20,1,0,0)", arrayOf(oldImage.absolutePath))
                execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('old-entry','old-face','Old card','','')")
                execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('old','old-entry',0,1,0)")
            }
            source.openHelper.writableDatabase.apply {
                execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES('preset-face','','Crop',1.586,20,1,0,0)")
                execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('preset-card','preset-face','Preset','','')")
                execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('p1','preset-card',2,1,0)")
            }
            settings.edit { it[CURRENT_PROFILE] = "old"; it[HIDE_BALANCES] = false }
            val result = PortableRestorePrototype.restoreIntoCurrentWorkspace(testAppScope(context, target, settings), archive().toPath())
            assertEquals(PortablePreferences("p2", true), result.preferences)
            assertNull(result.warning)
            val sql = target.openHelper.readableDatabase
            sql.query("SELECT COUNT(*) FROM profiles WHERE id='old'").use { assertTrue(it.moveToFirst()); assertEquals(0, it.getInt(0)) }
            sql.query("SELECT COUNT(*) FROM entries WHERE id='old-entry'").use { assertTrue(it.moveToFirst()); assertEquals(0, it.getInt(0)) }
            sql.query("SELECT COUNT(*) FROM entries").use { assertTrue(it.moveToFirst()); assertEquals(3, it.getInt(0)) }
            sql.query("SELECT imagePath FROM faces WHERE id='preset-face'").use { assertTrue(it.moveToFirst()); assertEquals("", it.getString(0)) }
            sql.query("SELECT COUNT(*) FROM financial_accounts").use { assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            sql.query("SELECT COUNT(*) FROM balance_snapshots").use { assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            sql.query("SELECT id FROM remote_connections WHERE profileId='p2'").use {
                assertTrue(it.moveToFirst())
                assertNotEquals(remoteId, it.getString(0))
            }
            sql.query("SELECT imagePath FROM faces WHERE id='face'").use {
                assertTrue(it.moveToFirst())
                val restored = File(it.getString(0)).canonicalFile
                assertTrue(restored.isFile)
                assertEquals(directory, restored.parentFile)
                assertArrayEquals(image.readBytes(), restored.readBytes())
            }
            assertFalse("The replaced workspace image must be deleted", oldImage.exists())
            val values = settings.data.first()
            assertEquals("p2", values[CURRENT_PROFILE])
            assertEquals(true, values[HIDE_BALANCES])
            assertFalse("A settled restore must not leave a journal", PortableFiles.fileSystem.exists(RestoreJournal.file(Platform)))
        } finally {
            storeScope.cancel()
            target.close()
            context.deleteDatabase(targetName)
        }
    }

    @Test fun preferenceFailureAbortsRestoreBeforeDataChanges() = runBlocking {
        val targetName = "restore-retry-${UUID.randomUUID()}.db"
        val targetFile = context.getDatabasePath(targetName)
        check(targetFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(!targetFile.exists())
        check(targetFile.createNewFile())
        val target = Room.databaseBuilder(context, WalletDatabase::class.java, targetName).build()
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = PreferenceDataStoreFactory.create(scope = storeScope) { File(root, "retry-settings.preferences_pb") }
        val failing = FailingSettings(settings)
        val directory = File(context.filesDir, "card-faces").canonicalFile
        val oldImage = File.createTempFile("old-retry-test-", ".image", directory)
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let { bitmap ->
            oldImage.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        try {
            target.openHelper.writableDatabase.apply {
                execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES('old','Old','Stack','MANUAL')")
                execSQL("INSERT INTO remote_connections(id,profileId,url,remoteProfileId,skipTls,syncedAt,truncated,lastFailure,originalCount,authMode,displayName) VALUES(?,'old','https://example.test/mcp','remote',0,1,0,NULL,NULL,'MCP','Old')", arrayOf(remoteId))
                execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES('old-face',?,'Crop',1.586,20,1,0,0)", arrayOf(oldImage.absolutePath))
                execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('old-entry','old-face','Old card','','')")
                execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('old','old-entry',0,1,0)")
            }
            settings.edit { it[CURRENT_PROFILE] = "old"; it[HIDE_BALANCES] = false }
            try {
                PortableRestorePrototype.restoreIntoCurrentWorkspace(testAppScope(isolatedContext, target, failing, SecretStore(isolatedContext)), archive().toPath())
                fail("A failed preference write must abort the restore")
            } catch (_: IllegalStateException) { }
            val sql = target.openHelper.readableDatabase
            sql.query("SELECT COUNT(*) FROM profiles WHERE id='old'").use { assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            sql.query("SELECT COUNT(*) FROM entries WHERE id='old-entry'").use { assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            assertTrue("The previous image must be kept", oldImage.isFile)
            assertEquals("The replaced credential must be kept", "synthetic-restore-test", testSecrets.getString(remoteId, null))
            assertFalse("The aborted restore must not leave a journal", PortableFiles.fileSystem.exists(RestoreJournal.file(Platform)))
            val values = settings.data.first()
            assertEquals("old", values[CURRENT_PROFILE])
            assertEquals(false, values[HIDE_BALANCES])
        } finally {
            storeScope.cancel()
            target.close()
            context.deleteDatabase(targetName)
        }
    }

    @Test fun transactionFailureRestoresPreviousPreferences() = runBlocking {
        val targetName = "restore-rollback-${UUID.randomUUID()}.db"
        val targetFile = context.getDatabasePath(targetName)
        check(targetFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(!targetFile.exists())
        check(targetFile.createNewFile())
        val target = Room.databaseBuilder(context, WalletDatabase::class.java, targetName).build()
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = PreferenceDataStoreFactory.create(scope = storeScope) { File(root, "rollback-settings.preferences_pb") }
        val directory = File(context.filesDir, "card-faces").canonicalFile
        val oldImage = File.createTempFile("old-rollback-test-", ".image", directory)
        oldImage.writeBytes(byteArrayOf(7))
        try {
            target.openHelper.writableDatabase.apply {
                execSQL("INSERT INTO profiles(id,name,layout,sourceType) VALUES('old','Old','Stack','MANUAL')")
                execSQL("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES('old-face',?,'Crop',1.586,20,1,0,0)", arrayOf(oldImage.absolutePath))
                execSQL("INSERT INTO entries(id,faceId,name,description,category) VALUES('old-entry','old-face','Old card','','')")
                execSQL("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('old','old-entry',0,1,0)")
                execSQL("CREATE TRIGGER synthetic_restore_failure BEFORE INSERT ON profiles BEGIN SELECT RAISE(ABORT, 'synthetic restore failure'); END")
            }
            settings.edit { it[CURRENT_PROFILE] = "old"; it[HIDE_BALANCES] = false }
            try {
                PortableRestorePrototype.restoreIntoCurrentWorkspace(testAppScope(isolatedContext, target, settings, SecretStore(isolatedContext)), archive().toPath())
                fail("The synthetic trigger must abort the transaction")
            } catch (_: Exception) { }
            val sql = target.openHelper.readableDatabase
            sql.query("SELECT COUNT(*) FROM profiles WHERE id='old'").use { assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            sql.query("SELECT COUNT(*) FROM entries WHERE id='old-entry'").use { assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            assertTrue("The previous image must be kept", oldImage.isFile)
            assertFalse("A rolled-back restore must clear its journal", PortableFiles.fileSystem.exists(RestoreJournal.file(Platform)))
            val values = settings.data.first()
            assertEquals("A failed transaction must restore the previous profile", "old", values[CURRENT_PROFILE])
            assertEquals(false, values[HIDE_BALANCES])
        } finally {
            storeScope.cancel()
            target.close()
            context.deleteDatabase(targetName)
        }
    }

    @Test fun pendingJournalWithoutCommitDeletesStagedImagesAndKeepsWorkspace() = runBlocking {
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = PreferenceDataStoreFactory.create(scope = storeScope) { File(root, "uncommitted-settings.preferences_pb") }
        val directory = File(context.filesDir, "card-faces").canonicalFile
        val staged = File.createTempFile("pending-restore-", ".image", directory)
        staged.writeBytes(byteArrayOf(1, 2, 3))
        try {
            settings.edit { it[CURRENT_PROFILE] = "p2"; it[HIDE_BALANCES] = true }
            RestoreJournal.write(Platform, PendingRestore(
                newImages = listOf(staged.absolutePath),
                oldImages = listOf(image.absolutePath),
                oldConnections = listOf(remoteId),
                preferences = PortablePreferences("p2", true),
                previousPreferences = PortablePreferences("p1", false),
                fingerprints = emptyMap()
            ))
            assertTrue(PortableRestorePrototype.recoverPendingRestore(testAppScope(isolatedContext, source, settings, SecretStore(isolatedContext))))
            assertFalse("An unreferenced staged image must be deleted", staged.exists())
            assertTrue("Referenced workspace images must be kept", image.isFile)
            assertEquals("Existing connection credentials must be kept", "synthetic-restore-test", testSecrets.getString(remoteId, null))
            val values = settings.data.first()
            assertEquals("An uncommitted crash must restore the previous profile", "p1", values[CURRENT_PROFILE])
            assertEquals(false, values[HIDE_BALANCES])
            assertFalse(PortableFiles.fileSystem.exists(RestoreJournal.file(Platform)))
        } finally { storeScope.cancel() }
    }

    @Test fun committedJournalRemovesReplacedImagesAndCredentialsAndAppliesPreferences() = runBlocking {
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = PreferenceDataStoreFactory.create(scope = storeScope) { File(root, "committed-settings.preferences_pb") }
        val restoredResult = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, archive().toPath())
        val restored = Room.databaseBuilder(context, WalletDatabase::class.java, restoredResult.databaseName).build()
        val restoredScope = testAppScope(isolatedContext, restored, settings, SecretStore(isolatedContext))
        val directory = File(context.filesDir, "card-faces").canonicalFile
        val oldImage = File.createTempFile("old-committed-test-", ".image", directory)
        oldImage.writeBytes(byteArrayOf(9))
        val oldId = UUID.randomUUID().toString()
        check(testSecrets.edit().putString(oldId, "synthetic-old-secret").commit())
        try {
            settings.edit { it[CURRENT_PROFILE] = "old"; it[HIDE_BALANCES] = false }
            val newImages = mutableListOf<String>()
            restored.openHelper.readableDatabase.query("SELECT imagePath FROM faces WHERE imagePath <> ''").use { cursor ->
                while (cursor.moveToNext()) newImages.add(cursor.getString(0))
            }
            assertTrue(newImages.isNotEmpty())
            RestoreJournal.write(Platform, PendingRestore(
                newImages = newImages,
                oldImages = listOf(oldImage.absolutePath),
                oldConnections = listOf(oldId),
                preferences = PortablePreferences("p1", true),
                previousPreferences = PortablePreferences("old", false),
                fingerprints = PortableRestorePrototype.databaseFingerprints(restoredScope)
            ))
            assertTrue(PortableRestorePrototype.recoverPendingRestore(restoredScope))
            assertFalse("Replaced images must be deleted", oldImage.exists())
            assertNull("Replaced credentials must be deleted", testSecrets.getString(oldId, null))
            assertTrue("Restored images must be kept", newImages.all { File(it).isFile })
            val values = settings.data.first()
            assertEquals("p1", values[CURRENT_PROFILE])
            assertEquals(true, values[HIDE_BALANCES])
            assertFalse(PortableFiles.fileSystem.exists(RestoreJournal.file(Platform)))
        } finally {
            storeScope.cancel()
            restored.close()
            context.deleteDatabase(restoredResult.databaseName)
            oldImage.delete()
        }
    }

    private class FailingSettings(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
        var failing = true
        override val data get() = delegate.data
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            if (failing) throw IOException("Synthetic preference failure")
            return delegate.updateData(transform)
        }
    }

    private suspend fun rewrite(sourceArchive: File, name: String, schemaVersion: Int? = null,
                        transform: (String, ByteArray) -> ByteArray): File {
        val output = File(root, name)
        val metadata = PortableContainer.validate(Platform, sourceArchive.toPath())
        ZipFile(sourceArchive).use { zip ->
            val entries = zip.entries().toList().filter { it.name != PortableContainer.MANIFEST }.map { entry ->
                val bytes = transform(entry.name, zip.getInputStream(entry).use { it.readBytes() })
                PortableContainer.EntrySource(entry.name) { output -> output.write(bytes) }
            }
            PortableContainer.write(Platform, output.toPath(), metadata.appVersion, metadata.createdAt,
                schemaVersion ?: metadata.schemaVersion, metadata.counts, entries)
        }
        return output
    }
}
