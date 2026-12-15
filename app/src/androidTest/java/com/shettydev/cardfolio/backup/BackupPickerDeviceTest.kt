package com.shettydev.cardfolio.backup

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.testAppScope
import okio.Path.Companion.toPath
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupPickerDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun systemPickerCreatesAndVerifiesANewPortableDocument() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        check(context.packageName == "com.shettydev.cardfolio.safetycheck")
        val tag = UUID.randomUUID().toString()
        val root = File(context.cacheDir, "picker-test-$tag")
        check(root.mkdir())
        val archive = File(root, "source.cardfolio")
        val sections = mapOf(
            "cards" to "{\"entries\":[],\"faces\":[]}",
            "profiles" to "{\"profiles\":[{\"id\":\"default\",\"name\":\"Test\",\"layout\":\"Stack\",\"sourceType\":\"MANUAL\"}],\"memberships\":[]}",
            "accounts" to "{\"accounts\":[]}",
            "ledger" to "{\"snapshots\":[],\"transactions\":[]}",
            "bindings" to "{\"bindings\":[]}",
            "remote" to "{\"connections\":[],\"accounts\":[],\"selection\":[],\"bindings\":[]}",
            "preferences" to "{\"currentProfile\":\"default\",\"hideBalances\":false}"
        )
        val counts = listOf("entries", "faces", "profiles", "profile_entries", "financial_accounts", "account_bindings", "balance_snapshots", "transactions", "remote_connections", "remote_accounts", "remote_selection", "remote_bindings", "images").associateWith { if (it == "profiles") 1 else 0 }
        val sources = sections.map { (name, content) ->
            val bytes = content.toByteArray()
            PortableContainer.EntrySource("cardfolio-backup/data/$name.json") { output -> output.write(bytes) }
        }
        val settings = PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") }
        val db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).build()
        val appScope = testAppScope(context, db, settings)
        val name = "Cardfolio-picker-${tag.take(8)}.cardfolio"
        val completed = CompletableDeferred<Uri>()
        val opened = CompletableDeferred<Uri>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            PortableContainer.write(appScope.platform, archive.absolutePath.toPath(), "picker-test", 1234, 10, counts, sources)
            PortableRestorePrototype.preview(appScope, archive.absolutePath.toPath())
            compose.setContent {
                MaterialTheme {
                    BackupScreen(BackupScreenState(readyToExport = true, suggestedFileName = name), {}, { uri ->
                        val document = Uri.parse(uri)
                        scope.launch {
                            try { PortableArchiveTransfer.publish(appScope, uri, archive.absolutePath.toPath()); completed.complete(document) }
                            catch (failure: Throwable) { completed.completeExceptionally(failure) }
                        }
                    }, { uri -> opened.complete(Uri.parse(uri)) }, restore = {}, close = {})
                }
            }
            compose.onNodeWithText("选择保存位置").performClick()
            val uri = withTimeout(120_000) { completed.await() }
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null).use { cursor ->
                assertNotNull(cursor)
                assertTrue(cursor!!.moveToFirst())
                assertTrue("Document must keep the .cardfolio extension", cursor.getString(0).endsWith(".cardfolio"))
            }
            val staged = PortableArchiveTransfer.stageImport(appScope, uri.toString())
            assertEquals(1, staged.preview.counts["profiles"])
            assertEquals(0, staged.preview.counts["entries"])
            compose.onNodeWithText("选择备份并预览").performClick()
            val openedUri = withTimeout(120_000) { opened.await() }
            assertEquals(uri.authority, openedUri.authority)
            assertEquals(DocumentsContract.getDocumentId(uri), DocumentsContract.getDocumentId(openedUri))
            context.contentResolver.query(openedUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null).use { cursor ->
                assertNotNull(cursor)
                assertTrue(cursor!!.moveToFirst())
                assertEquals(name, cursor.getString(0))
            }
            val reopened = PortableArchiveTransfer.stageImport(appScope, openedUri.toString())
            assertEquals(staged.preview, reopened.preview)
            println("Synthetic SAF document name: $name")
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
