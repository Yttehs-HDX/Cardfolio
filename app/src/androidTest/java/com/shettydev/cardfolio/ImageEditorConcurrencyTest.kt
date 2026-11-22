package com.shettydev.cardfolio

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageEditorConcurrencyTest {
    @get:Rule val compose = createComposeRule()

    @Test fun concurrentChangeDoesNotOverwriteNewCard() = exerciseConflict(restoreAfterChange = false)

    @Test fun restoredConflictKeepsDraftVisibleAndDisablesSaving() = exerciseConflict(restoreAfterChange = true)

    @Test fun delayedSaveDoesNotCloseNextEditor() = exerciseConflict(restoreAfterChange = false, delayedSave = true)

    private fun exerciseConflict(restoreAfterChange: Boolean, delayedSave: Boolean = false) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        val tag = UUID.randomUUID().toString()
        val dbName = "editor-concurrency-$tag.db"
        val dbFile = app.getDatabasePath(dbName)
        check(dbFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(dbFile.createNewFile())
        val imageDir = File(app.filesDir, "card-faces")
        check(!Files.isSymbolicLink(imageDir.toPath()))
        check(imageDir.isDirectory || imageDir.mkdir())
        check(imageDir.canonicalFile.parentFile == app.filesDir.canonicalFile)
        val image = File.createTempFile("editor-concurrency-", ".png", imageDir)
        val settingsFile = File.createTempFile("editor-settings-", ".preferences_pb", app.cacheDir)
        val testSettings = PreferenceDataStoreFactory.create(produceFile = { settingsFile })
        val preferenceName = "editor-test-secrets-${UUID.randomUUID()}"
        val preferencesDir = File(app.applicationInfo.dataDir, "shared_prefs")
        check(preferencesDir.isDirectory || preferencesDir.mkdir())
        val preferencesFile = File(preferencesDir, "$preferenceName.xml")
        check(preferencesFile.createNewFile())
        preferencesFile.outputStream().use { it.write("<?xml version=\"1.0\" encoding=\"utf-8\"?><map />".toByteArray()) }
        val testSecrets = app.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val isolatedRemoteContext = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "wealthfolio_secrets") testSecrets else super.getSharedPreferences(name, mode)
        }
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let { bitmap ->
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        val db = Room.databaseBuilder(app, WalletDatabase::class.java, dbName).enableMultiInstanceInvalidation().build()
        val other = Room.databaseBuilder(app, WalletDatabase::class.java, dbName).enableMultiInstanceInvalidation().build()
        val profileId = "p-$tag"
        val originalName = "Original $tag"
        val entry = EntryEntity("entry-$tag", "face-$tag", originalName, "", "")
        val face = FaceEntity("face-$tag", image.absolutePath, "Crop", 1.586f, 20)
        runBlocking {
            db.walletDao().insertProfile(ProfileEntity(profileId, "Test", "Grid"))
            db.walletDao().save(face, entry, true, profileId)
        }
        val store = ViewModelStore()
        val provider = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = WalletViewModel(app, profileId, false, db, testSettings, isolatedRemoteContext) as T
        })
        val vm = provider[WalletViewModel::class.java]
        val restored = StateRestorationTester(compose)
        try {
            restored.setContent { MaterialTheme { WalletScreen(vm, {}) } }
            compose.waitUntil(30000) { compose.onAllNodesWithContentDescription(originalName, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(originalName, substring = true).performClick()
            compose.waitUntil(30000) { compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("更多操作").performClick()
            compose.onNodeWithTag("detail-menu-edit").performClick()
            compose.onNodeWithText("名称").performTextReplacement("My draft $tag")
            if (delayedSave) {
                val locked = CountDownLatch(1)
                val release = CountDownLatch(1)
                val locker = Thread {
                    val sql = other.openHelper.writableDatabase
                    sql.beginTransaction()
                    try { locked.countDown(); check(release.await(20, TimeUnit.SECONDS)); sql.setTransactionSuccessful() }
                    finally { sql.endTransaction() }
                }
                locker.start()
                try {
                    check(locked.await(10, TimeUnit.SECONDS))
                    compose.onNodeWithText("保存").performClick()
                    compose.onNodeWithContentDescription("返回").assertIsNotEnabled()
                    release.countDown()
                    compose.waitUntil(30000) { runBlocking { other.walletDao().entryById(entry.id)?.name == "My draft $tag" } }
                } finally {
                    release.countDown()
                    locker.join(10000)
                    check(!locker.isAlive)
                }
                return
            }
            restored.emulateSavedInstanceStateRestore()
            compose.onAllNodesWithText("My draft $tag").onFirst().assertIsDisplayed()
            val updatedEntry = entry.copy(name = "Remote $tag")
            val updatedFace = face.copy(zoom = 2f, offsetX = 0.1f, offsetY = 0.2f)
            runBlocking { other.walletDao().save(updatedFace, updatedEntry, false, profileId) }
            compose.waitUntil(30000) { vm.cards.value.singleOrNull()?.entry?.name == updatedEntry.name }
            if (restoreAfterChange) {
                restored.emulateSavedInstanceStateRestore()
                compose.onAllNodesWithText("My draft $tag").onFirst().assertIsDisplayed()
                compose.onNodeWithText("保存").assertIsNotEnabled()
            } else {
                compose.onNodeWithText("保存").performClick()
                compose.waitUntil(30000) {
                    vm.error.value != null || runBlocking { other.walletDao().entryById(entry.id)?.name == "My draft $tag" }
                }
                assertNotNull(vm.error.value)
            }
            val current = runBlocking { other.walletDao().library().first().single { it.entry.id == entry.id } }
            assertEquals(updatedEntry, current.entry)
            assertEquals(updatedFace, current.face)
            assertTrue(File(current.face.imagePath).isFile)
            if (restoreAfterChange) {
                compose.onNodeWithContentDescription("返回").performClick()
                compose.onNodeWithText("放弃更改").performClick()
                compose.waitUntil(30000) { compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription("更多操作").performClick()
                compose.onNodeWithTag("detail-menu-edit").performClick()
                compose.onAllNodesWithText(updatedEntry.name).onFirst().assertIsDisplayed()
                compose.onAllNodesWithText("My draft $tag").assertCountEquals(0)
            }
        } finally {
            store.clear()
            other.close()
        }
    }
}
