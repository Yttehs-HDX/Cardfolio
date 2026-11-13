package com.shettydev.cardfolio.wealthfolio

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.DataSafetyCoordinator
import com.shettydev.cardfolio.Profile
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.deleteProfileData
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.toEntity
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
class RemoteCredentialDeletionTest {
    private class Credentials : CredentialStore {
        private val values = ConcurrentHashMap<String, String>()
        var failDeletion = false
        override fun save(id: String, secret: String) { values[id] = secret }
        override fun load(id: String) = values[id]
        override fun delete(id: String) { check(!failDeletion) { "Synthetic failure" }; values.remove(id) }
    }
    private class Gate {
        val armed = AtomicBoolean(false)
        val committed = CountDownLatch(1)
        val release = CountDownLatch(1)
    }
    private class GateFactory(private val gate: Gate) : SupportSQLiteOpenHelper.Factory {
        override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
            val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
            fun wrap(db: SupportSQLiteDatabase): SupportSQLiteDatabase = object : SupportSQLiteDatabase by db {
                override fun endTransaction() {
                    db.endTransaction()
                    val gone = gate.armed.get() && !db.inTransaction() &&
                        db.query("SELECT COUNT(*) FROM remote_connections WHERE id = 'first'").use {
                            it.moveToFirst() && it.getLong(0) == 0L
                        }
                    if (gone && gate.armed.compareAndSet(true, false)) {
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
    private class Fixture {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gate = Gate()
        val db: WalletDatabase
        val credentials = Credentials()
        val repo: RemoteRepository
        init {
            check(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
            val file = context.getDatabasePath("credential-deletion-${UUID.randomUUID()}.db")
            check(file.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
            check(listOf("-wal", "-shm", "-journal").none { file.resolveSibling(file.name + it).exists() })
            check(file.createNewFile())
            db = Room.databaseBuilder(context, WalletDatabase::class.java, file.name).openHelperFactory(GateFactory(gate)).build()
            repo = RemoteRepository(context, db, secrets = credentials)
        }
        suspend fun seed() {
            db.walletDao().insertProfile(Profile("remote", "Synthetic", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            db.remoteDao().insertConnection(RemoteConnectionEntity("first", "remote", "https://one.invalid", "one", false, null, false))
            db.remoteDao().insertConnection(RemoteConnectionEntity("second", "remote", "https://two.invalid", "two", false, null, false))
            credentials.save("first", "synthetic-first")
            credentials.save("second", "synthetic-second")
        }
        fun count(sql: String): Int = db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
    }

    @Test fun profileDeletionRollbackKeepsBothCredentials() = runBlocking {
        val f = Fixture()
        try {
            f.seed()
            f.db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_profile BEFORE DELETE ON profiles BEGIN SELECT RAISE(ABORT, 'test failure'); END")
            try {
                DataSafetyCoordinator.locked { deleteProfileData(f.context, f.db, "remote", f.credentials) }
                fail("Profile deletion should fail")
            } catch (_: SQLiteException) { }
            assertEquals(1, f.count("SELECT COUNT(*) FROM profiles WHERE id = 'remote'"))
            assertEquals(2, f.count("SELECT COUNT(*) FROM remote_connections WHERE profileId = 'remote'"))
            assertEquals("synthetic-first", f.credentials.load("first"))
            assertEquals("synthetic-second", f.credentials.load("second"))
        } finally { f.db.close() }
    }

    @Test fun connectionDeletionRollbackKeepsCredential() = runBlocking {
        val f = Fixture()
        try {
            f.seed()
            f.db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_connection BEFORE DELETE ON remote_connections BEGIN SELECT RAISE(ABORT, 'test failure'); END")
            try { f.repo.deleteConnection("remote", "first"); fail("Connection deletion should fail") } catch (_: SQLiteException) { }
            assertEquals(2, f.count("SELECT COUNT(*) FROM remote_connections WHERE profileId = 'remote'"))
            assertEquals("synthetic-first", f.credentials.load("first"))
            assertEquals("synthetic-second", f.credentials.load("second"))
        } finally { f.db.close() }
    }

    @Test fun profileDeletionCancelledAfterCommitKeepsCredentials() = runBlocking {
        val f = Fixture()
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            f.seed()
            f.gate.armed.set(true)
            val job = CoroutineScope(dispatcher).launch { DataSafetyCoordinator.locked { deleteProfileData(f.context, f.db, "remote", f.credentials) } }
            assertTrue("Room did not commit profile deletion", f.gate.committed.await(20, TimeUnit.SECONDS))
            job.cancel()
            f.gate.release.countDown()
            withTimeout(20_000) { job.join() }
            assertTrue(job.isCancelled)
            assertEquals(0, f.count("SELECT COUNT(*) FROM profiles WHERE id = 'remote'"))
            assertEquals("synthetic-first", f.credentials.load("first"))
            assertEquals("synthetic-second", f.credentials.load("second"))
        } finally { f.gate.release.countDown(); dispatcher.close(); f.db.close() }
    }

    @Test fun connectionDeletionCancelledAfterCommitKeepsCredential() = runBlocking {
        val f = Fixture()
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            f.seed()
            f.gate.armed.set(true)
            val job = CoroutineScope(dispatcher).launch { f.repo.deleteConnection("remote", "first") }
            assertTrue("Room did not commit connection deletion", f.gate.committed.await(20, TimeUnit.SECONDS))
            job.cancel()
            f.gate.release.countDown()
            withTimeout(20_000) { job.join() }
            assertTrue(job.isCancelled)
            assertEquals(0, f.count("SELECT COUNT(*) FROM remote_connections WHERE id = 'first'"))
            assertEquals(1, f.count("SELECT COUNT(*) FROM remote_connections WHERE id = 'second'"))
            assertEquals("synthetic-first", f.credentials.load("first"))
            assertEquals("synthetic-second", f.credentials.load("second"))
        } finally { f.gate.release.countDown(); dispatcher.close(); f.db.close() }
    }

    @Test fun successfulDeletionRemovesOnlyUnreferencedCredentials() = runBlocking {
        val f = Fixture()
        try {
            f.seed()
            f.repo.deleteConnection("remote", "first")
            assertNull(f.credentials.load("first"))
            assertEquals("synthetic-second", f.credentials.load("second"))
            DataSafetyCoordinator.locked { deleteProfileData(f.context, f.db, "remote", f.credentials) }
            assertNull(f.credentials.load("second"))
            assertEquals(0, f.count("SELECT COUNT(*) FROM profiles WHERE id = 'remote'"))
        } finally { f.db.close() }
    }

    @Test fun failedCredentialCleanupReportsThatConnectionWasDeleted() = runBlocking {
        val f = Fixture()
        try {
            f.seed()
            f.credentials.failDeletion = true
            try { f.repo.deleteConnection("remote", "first"); fail("Cleanup should fail") }
            catch (failure: IllegalStateException) { assertEquals("连接已删除，但本地凭据清理失败", failure.message) }
            assertEquals(0, f.count("SELECT COUNT(*) FROM remote_connections WHERE id = 'first'"))
            assertEquals("synthetic-first", f.credentials.load("first"))
        } finally { f.db.close() }
    }
}
