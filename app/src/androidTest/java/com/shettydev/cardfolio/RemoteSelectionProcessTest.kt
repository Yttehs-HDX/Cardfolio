package com.shettydev.cardfolio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.wealthfolio.RemoteAccountEntity
import com.shettydev.cardfolio.wealthfolio.RemoteConnectionEntity
import com.shettydev.cardfolio.wealthfolio.RemoteRepository
import com.shettydev.cardfolio.wealthfolio.SecretStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class RemoteSelectionProcessTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "remote-selection-process-test.db"
    private fun open() = Room.databaseBuilder(context, WalletDatabase::class.java, name).build()

    @Test fun test01Prepare() = runBlocking {
        context.deleteDatabase(name)
        val db = open()
        try {
            db.walletDao().insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            db.walletDao().save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Card", "", "").toEntity(), true, "p")
            val a = RemoteConnectionEntity("a", "p", "https://example.invalid", "remote-a", false, null, false)
            val b = RemoteConnectionEntity("b", "p", "https://example.invalid", "remote-b", false, null, false)
            db.remoteDao().insertConnection(a); db.remoteDao().insertConnection(b)
            db.remoteDao().replaceCache(a, listOf(RemoteAccountEntity("a", "same", "First", "USD", "CASH", "10", "现金余额", null)), 100, false)
            RemoteRepository(db, SecretStore(context)).bind("p", "e", "same")
            db.remoteDao().selectConnection("p", "b")
            db.remoteDao().replaceCache(b, listOf(RemoteAccountEntity("b", "same", "Second", "USD", "CASH", "20", "现金余额", null)), 200, true, originalCount = 51)
            RemoteRepository(db, SecretStore(context)).bind("p", "e", "same")
            val rest = RemoteConnectionEntity("process-rest", "p", "https://example.invalid", "remote-rest", false, null, false, authMode = "REST", displayName = "REST test")
            db.remoteDao().insertConnection(rest)
            db.remoteDao().selectConnection("p", rest.id)
            db.remoteDao().replaceCache(rest, listOf(RemoteAccountEntity(rest.id, "same", "REST account", "USD", "CASH", "30", "现金余额", null)), 300, false)
            RemoteRepository(db, SecretStore(context)).bind("p", "e", "same")
            SecretStore(context).save(rest.id, "synthetic-rest-credential")
        } finally { db.close() }
    }

    @Test fun test02Restore() = runBlocking {
        val db = open()
        try {
            assertEquals("process-rest", db.remoteDao().connection("p")!!.id)
            assertEquals("REST", db.remoteDao().connection("p")!!.authMode)
            assertEquals("process-rest", db.remoteDao().observeBinding("p", "e").first()!!.connectionId)
            assertEquals("30", db.remoteDao().observeAccounts("process-rest").first().single().value)
            assertEquals("synthetic-rest-credential", SecretStore(context).load("process-rest"))
            db.remoteDao().selectConnection("p", "b")
            assertEquals(51, db.remoteDao().connection("p")!!.originalCount)
            assertEquals("b", db.remoteDao().observeBinding("p", "e").first()!!.connectionId)
            assertEquals("20", db.remoteDao().observeAccounts("b").first().single().value)
            db.remoteDao().selectConnection("p", "a")
            assertEquals("a", db.remoteDao().observeBinding("p", "e").first()!!.connectionId)
            assertEquals("10", db.remoteDao().observeAccounts("a").first().single().value)
        } finally { db.close(); context.deleteDatabase(name); SecretStore(context).delete("process-rest") }
    }
}
