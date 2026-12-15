package com.shettydev.cardfolio.backup

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shettydev.cardfolio.CURRENT_PROFILE
import com.shettydev.cardfolio.HIDE_BALANCES
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.testAppScope
import com.shettydev.cardfolio.wealthfolio.SecretStore
import okio.Path.Companion.toPath
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupTransferDeviceTest {
    @Test fun syntheticBackupSurvivesExternalDocumentTransferAndIsolatedRestore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        check(context.packageName == "com.shettydev.cardfolio.safetycheck")
        val tag = UUID.randomUUID().toString()
        val dbName = "transfer-source-$tag.db"
        val database = context.getDatabasePath(dbName)
        check(database.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(listOf("-wal", "-shm", "-journal").none { File(database.path + it).exists() })
        check(database.createNewFile())
        val imageDir = File(context.filesDir, "card-faces")
        check(!Files.isSymbolicLink(imageDir.toPath()))
        check(imageDir.isDirectory || imageDir.mkdir())
        check(imageDir.canonicalFile.parentFile == context.filesDir.canonicalFile)
        val image = File.createTempFile("transfer-test-", ".png", imageDir)
        Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).let { bitmap ->
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        val prefsName = "transfer-test-secrets-$tag"
        val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        check(prefsDir.isDirectory || prefsDir.mkdir())
        val prefsFile = File(prefsDir, "$prefsName.xml")
        check(!File(prefsFile.path + ".bak").exists())
        check(prefsFile.createNewFile())
        prefsFile.writeText("<?xml version=\"1.0\" encoding=\"utf-8\"?><map />")
        val secrets = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "wealthfolio_secrets") secrets else super.getSharedPreferences(name, mode)
        }
        val root = File(context.cacheDir, "transfer-test-$tag")
        check(root.mkdir())
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = PreferenceDataStoreFactory.create(scope = storeScope) { File(root, "test.preferences_pb") }
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, dbName).build()
        val appScope = testAppScope(context, db, settings)
        val isolatedScope = testAppScope(isolated, db, settings, SecretStore(isolated))
        try {
            settings.edit { it[CURRENT_PROFILE] = "p"; it[HIDE_BALANCES] = true }
            db.execute("INSERT INTO profiles(id,name,layout,sourceType) VALUES('p','Test profile','Grid','MANUAL')")
            db.execute("INSERT INTO faces(id,imagePath,fit,ratio,corner,zoom,offsetX,offsetY) VALUES(?,?,?,?,?,?,?,?)", "f", image.absolutePath, "Crop", 1.5, 8, 1.0, 0.0, 0.0)
            db.execute("INSERT INTO entries(id,faceId,name,description,category) VALUES('c','f','Test card','','')")
            db.execute("INSERT INTO profile_entries(profileId,entryId,position,visible,showBalance) VALUES('p','c',0,1,1)")
            db.execute("INSERT INTO financial_accounts(id,profileId,name,category,kind,currencyCode,sourceType,archived,createdAt,updatedAt,note) VALUES('a','p','Test account','BANK','ASSET','USD','MANUAL',0,1,1,'')")
            db.execute("INSERT INTO account_bindings(profileId,entryId,accountId,createdAt) VALUES('p','c','a',1)")
            db.execute("INSERT INTO balance_snapshots(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,description,note,createdAt,updatedAt,deletedAt) VALUES('s','a',1,1,10000,'USD','','',1,1,NULL)")
            db.execute("INSERT INTO transactions(id,accountId,occurredAt,recordedAt,signedAmountMinor,currencyCode,kind,category,description,externalId,transferGroupId,createdAt,updatedAt,deletedAt) VALUES('t','a',2,2,-250,'USD','EXPENSE','','',NULL,NULL,2,2,NULL)")
            val backupVm = BackupViewModel(appScope)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { backupVm.prepareExport() }
            val prepared = withTimeout(30_000) { backupVm.state.first { it.readyToExport || (!it.busy && it.message != null) } }
            assertNotNull(prepared.exportCreatedAt)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { backupVm.closeScreen() }
            assertFalse(backupVm.state.value.readyToExport)
            assertNull(backupVm.state.value.exportCreatedAt)
            val archive = File(root, "test.cardfolio")
            PortableSnapshotExporter.export(appScope, archive.absolutePath.toPath(), 1234)
            val name = "Cardfolio-test-$tag.cardfolio"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val document = requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
            requireNotNull(context.contentResolver.openOutputStream(document, "w")).use { }
            PortableArchiveTransfer.publish(appScope, document.toString(), archive.absolutePath.toPath())
            val publishedBytes = requireNotNull(context.contentResolver.openInputStream(document)).use { it.readBytes() }
            try { PortableArchiveTransfer.publish(appScope, document.toString(), archive.absolutePath.toPath()); fail("Existing document accepted") }
            catch (_: IllegalArgumentException) { }
            assertArrayEquals(publishedBytes, requireNotNull(context.contentResolver.openInputStream(document)).use { it.readBytes() })
            check(context.contentResolver.update(document, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) == 1)
            val staged = PortableArchiveTransfer.stageImport(isolatedScope, document.toString())
            assertEquals(1, staged.preview.counts["entries"])
            assertEquals(1, staged.preview.counts["transactions"])
            val beforeDatabases = context.databaseList().toSet()
            val beforeImages = requireNotNull(imageDir.listFiles()).map { it.canonicalPath }.toSet()
            val restored = PortableRestorePrototype.restoreToNewTestSpace(isolatedScope, staged.file)
            assertEquals(PortablePreferences("p", true), restored.preferences)
            assertTrue(restored.databaseName.matches(Regex("portable-restore-[0-9a-f-]{36}\\.db")))
            assertFalse(restored.databaseName in beforeDatabases)
            val resultFile = context.getDatabasePath(restored.databaseName)
            assertFalse(Files.isSymbolicLink(resultFile.toPath()))
            assertEquals(requireNotNull(database.parentFile).canonicalFile, resultFile.canonicalFile.parentFile)
            val resultDb = Room.databaseBuilder(context, WalletDatabase::class.java, restored.databaseName).build()
            try {
                assertEquals("Test card", resultDb.queryString("SELECT name FROM entries WHERE id='c'"))
                val restoredImage = File(resultDb.queryString("SELECT imagePath FROM faces WHERE id='f'"))
                assertFalse(Files.isSymbolicLink(restoredImage.toPath()))
                assertEquals(imageDir.canonicalFile, restoredImage.canonicalFile.parentFile)
                assertTrue(restoredImage.name.startsWith("restore-") && restoredImage.name.endsWith(".image"))
                assertFalse(restoredImage.canonicalPath in beforeImages)
                assertArrayEquals(image.readBytes(), restoredImage.readBytes())
                assertEquals(-250L, resultDb.queryLong("SELECT signedAmountMinor FROM transactions WHERE id='t'"))
                assertEquals(10000L, resultDb.queryLong("SELECT signedAmountMinor FROM balance_snapshots WHERE id='s'"))
                assertEquals("a", resultDb.queryString("SELECT accountId FROM account_bindings WHERE profileId='p' AND entryId='c'"))
            } finally { resultDb.close() }
            println("Synthetic backup retained in Downloads: $name")
        } finally { db.close(); storeScope.cancel() }
    }
}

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

private suspend fun WalletDatabase.queryString(sql: String): String =
    useReaderConnection { connection ->
        connection.usePrepared(sql) { statement ->
            check(statement.step()) { "No row for $sql" }
            statement.getText(0)
        }
    }

private suspend fun WalletDatabase.queryLong(sql: String): Long =
    useReaderConnection { connection ->
        connection.usePrepared(sql) { statement ->
            check(statement.step()) { "No row for $sql" }
            statement.getLong(0)
        }
    }
