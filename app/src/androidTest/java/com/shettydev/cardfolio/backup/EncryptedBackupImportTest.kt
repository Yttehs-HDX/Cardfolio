package com.shettydev.cardfolio.backup

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.testAppScope
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EncryptedBackupImportTest {
    @Test fun encryptedArchiveRequiresThePasswordAndPreviews(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val plain = File.createTempFile("encrypted-import-", ".cardfolio", context.cacheDir)
        plain.delete()
        val encrypted = File.createTempFile("encrypted-import-", ".cardfolio", context.cacheDir)
        val sections = mapOf(
            "cards" to """{"entries":[],"faces":[]}""",
            "profiles" to """{"profiles":[{"id":"default","name":"Test","layout":"Stack","sourceType":"MANUAL"}],"memberships":[]}""",
            "accounts" to """{"accounts":[]}""",
            "ledger" to """{"snapshots":[],"transactions":[]}""",
            "bindings" to """{"bindings":[]}""",
            "remote" to """{"connections":[],"accounts":[],"selection":[],"bindings":[]}""",
            "preferences" to """{"currentProfile":"default","hideBalances":false}"""
        )
        val counts = listOf(
            "entries", "faces", "profiles", "profile_entries", "financial_accounts", "account_bindings",
            "balance_snapshots", "transactions", "remote_connections", "remote_accounts", "remote_selection",
            "remote_bindings", "images"
        ).associateWith { if (it == "profiles") 1 else 0 }
        val sources: List<PortableContainer.EntrySource> = sections.map { (name, content) ->
            PortableContainer.EntrySource("cardfolio-backup/data/$name.json") { output -> output.write(content.toByteArray()) }
        }
        val settings = PreferenceDataStoreFactory.create { File(context.cacheDir, "encrypted-import-${System.nanoTime()}.preferences_pb") }
        val db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).build()
        val scope = testAppScope(context, db, settings)
        try {
            PortableContainer.write(scope.platform, plain.absolutePath.toPath(), "test", 1234, 10, counts, sources)
            PortableEncryption.encrypt(scope.platform, plain.absolutePath.toPath(), encrypted.absolutePath.toPath(), "correct horse")

            try {
                PortableArchiveTransfer.openStaged(scope, encrypted.absolutePath.toPath(), null)
                fail("missing password must not preview")
            } catch (_: PortableEncryption.PasswordRequiredException) { }

            try {
                PortableArchiveTransfer.openStaged(scope, encrypted.absolutePath.toPath(), "wrong password")
                fail("wrong password must not preview")
            } catch (_: PortableEncryption.WrongPasswordException) { }

            val staged = PortableArchiveTransfer.openStaged(scope, encrypted.absolutePath.toPath(), "correct horse")
            assertNotNull(staged.preview)
            assertTrue(PortableFiles.fileSystem.exists(staged.file))
            PortableFiles.delete(staged.file)
        } finally {
            plain.delete()
            encrypted.delete()
            db.close()
        }
    }
}
