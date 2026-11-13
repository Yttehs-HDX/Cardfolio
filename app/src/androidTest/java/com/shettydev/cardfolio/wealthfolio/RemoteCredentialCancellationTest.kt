package com.shettydev.cardfolio.wealthfolio

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.WalletDatabase
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteCredentialCancellationTest {
    private val testUrl = "https://synthetic.example.test/mcp"
    private class Credentials : CredentialStore {
        private val values = ConcurrentHashMap<String, String>()
        override fun save(id: String, secret: String) { values[id] = secret }
        override fun load(id: String): String? = values[id]
        override fun delete(id: String) { values.remove(id) }
        fun isEmpty(): Boolean = values.isEmpty()
    }
    private class Gate {
        val armed = AtomicBoolean(true)
        val committed = CountDownLatch(1)
        val release = CountDownLatch(1)
    }
    private class GateFactory(private val gate: Gate, private val url: String) : SupportSQLiteOpenHelper.Factory {
        override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
            val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
            fun wrap(db: SupportSQLiteDatabase): SupportSQLiteDatabase = object : SupportSQLiteDatabase by db {
                override fun endTransaction() {
                    db.endTransaction()
                    val committed = gate.armed.get() && !db.inTransaction() &&
                        db.query("SELECT COUNT(*) FROM remote_connections WHERE url = ?", arrayOf(url)).use {
                            it.moveToFirst() && it.getLong(0) == 1L
                        }
                    if (committed && gate.armed.compareAndSet(true, false)) {
                        gate.committed.countDown()
                        check(gate.release.await(20, TimeUnit.SECONDS))
                    }
                }
            }
            return object : SupportSQLiteOpenHelper by helper {
                override val writableDatabase get() = wrap(helper.writableDatabase)
                override val readableDatabase get() = wrap(helper.readableDatabase)
            }
        }
    }

    @Test fun committedMcpConnectionRetainsCredentialAfterCancellation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        check(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        val name = "credential-cancel-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        check(file.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(listOf("-wal", "-shm", "-journal").none { file.resolveSibling(file.name + it).exists() })
        check(file.createNewFile())
        val gate = Gate()
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, name)
            .openHelperFactory(GateFactory(gate, testUrl)).build()
        val credentials = Credentials()
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val repo = RemoteRepository(context, db, readAccounts = { _, _, _, _ -> McpAccounts(emptyList(), false, "test") }, secrets = credentials)
            val job = CoroutineScope(dispatcher).launch {
                repo.create("Synthetic profile", testUrl, "11111111-1111-4111-8111-111111111111", "synthetic-token", false)
            }
            assertTrue("Room did not commit the target connection", gate.committed.await(20, TimeUnit.SECONDS))
            job.cancel()
            gate.release.countDown()
            withTimeout(20_000) { job.join() }
            assertTrue(job.isCancelled)
            val ids = db.openHelper.readableDatabase.query("SELECT id FROM remote_connections WHERE url = ?", arrayOf(testUrl)).use {
                buildList { while (it.moveToNext()) add(it.getString(0)) }
            }
            assertEquals("Target connection must actually be committed", 1, ids.size)
            assertEquals("A committed connection must retain its credential", "synthetic-token", credentials.load(ids.single()))
        } finally {
            gate.release.countDown()
            dispatcher.close()
            db.close()
        }
    }

    @Test fun rolledBackMcpConnectionRemovesItsSyntheticCredential() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        check(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        val name = "credential-rollback-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        check(file.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        check(listOf("-wal", "-shm", "-journal").none { file.resolveSibling(file.name + it).exists() })
        check(file.createNewFile())
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, name).build()
        val credentials = Credentials()
        try {
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER synthetic_abort BEFORE INSERT ON remote_connections BEGIN SELECT RAISE(ABORT, 'synthetic rollback'); END")
            val repo = RemoteRepository(context, db, readAccounts = { _, _, _, _ -> McpAccounts(emptyList(), false, "test") }, secrets = credentials)
            try { repo.create("Synthetic profile", testUrl, "11111111-1111-4111-8111-111111111111", "synthetic-token", false); fail("Insert unexpectedly succeeded") }
            catch (_: android.database.SQLException) { }
            assertTrue(credentials.isEmpty())
            db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM remote_connections").use { assertTrue(it.moveToFirst()); assertEquals(0, it.getInt(0)) }
        } finally { db.close() }
    }
}
