package com.shettydev.cardfolio

import android.content.Context

import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageSafetyTest {
    private class CommitGate(val targetName: String = "Committed") {
        val armed = AtomicBoolean(false)
        val committed = CountDownLatch(1)
        val release = CountDownLatch(1)
    }

    private class GateFactory(private val gate: CommitGate) : SupportSQLiteOpenHelper.Factory {
        override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
            val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
            fun wrap(db: SupportSQLiteDatabase): SupportSQLiteDatabase = object : SupportSQLiteDatabase by db {
                override fun endTransaction() {
                    db.endTransaction()
                    val targetCommitted = gate.armed.get() && !db.inTransaction() &&
                        db.query("SELECT COUNT(*) FROM entries WHERE name = ?", arrayOf(gate.targetName)).use { cursor ->
                            cursor.moveToFirst() && cursor.getLong(0) > 0L
                        }
                    if (targetCommitted && gate.armed.compareAndSet(true, false)) {
                        gate.committed.countDown()
                        check(gate.release.await(20, TimeUnit.SECONDS)) { "Timed out waiting to release commit" }
                    }
                }
            }
            return object : SupportSQLiteOpenHelper by helper {
                override val writableDatabase: SupportSQLiteDatabase get() = wrap(helper.writableDatabase)
                override val readableDatabase: SupportSQLiteDatabase get() = wrap(helper.readableDatabase)
            }
        }
    }

    private class Fixture(gate: CommitGate = CommitGate()) {
        private val base = ApplicationProvider.getApplicationContext<Context>()
        private val root = File(base.cacheDir, "image-safety-${UUID.randomUUID()}").apply { check(mkdir()) }
        val platform = object : PlatformServices by Platform {
            override val filesDir: String = root.absolutePath
            override val cacheDir: String = root.absolutePath
        }
        private val dbName = "image-safety-${UUID.randomUUID()}.db"
        val db: WalletDatabase
        val repo: WalletRepository
        val oldFile = File(root, "old-image").apply { check(createNewFile()); writeText("old image") }
        val newFile = File(root, "new-image").apply { check(createNewFile()); writeText("new image") }
        val existing = DisplayCard(WalletEntry("entry", "face", "Old", "", ""), CardFace("face", oldFile.absolutePath))

        init {
            check(base.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
            val target = base.getDatabasePath(dbName)
            check(target.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
            check(target.createNewFile())
            db = Room.databaseBuilder(base, WalletDatabase::class.java, dbName)
                .openHelperFactory(GateFactory(gate)).build()
            repo = WalletRepository(platform, db.walletDao(), "p")
        }

        suspend fun seed() {
            db.walletDao().insertProfile(ProfileEntity("p", "Test", "Stack"))
            db.walletDao().save(existing.face.toEntity(), existing.entry.toEntity(), true, "p")
        }

        fun secondRepository(): Pair<WalletDatabase, WalletRepository> {
            val second = Room.databaseBuilder(base, WalletDatabase::class.java, dbName).build()
            return second to WalletRepository(platform, second.walletDao(), "p")
        }
    }

    @Test fun savingAStaleCardCannotReferenceADeletedImage() = runBlocking {
        val fixture = Fixture()
        try {
            fixture.seed()
            fixture.repo.save(fixture.existing, "First", "", "", "", Uri.fromFile(fixture.newFile).toString(), "Crop", 1.586f, 20, 2f, 0.1f, 0.2f)
            val afterFirst = fixture.db.walletDao().library().first().single()
            try {
                fixture.repo.save(fixture.existing, "Stale", "", "", "", null, "Crop", 1.586f, 20)
                fail("A stale card save must be rejected")
            } catch (_: IllegalArgumentException) { }
            val current = fixture.db.walletDao().library().first().single()
            assertTrue("The saved card's referenced image must exist", File(current.face.imagePath).isFile)
            assertNotEquals(fixture.oldFile.absolutePath, current.face.imagePath)
            assertEquals(afterFirst.entry, current.entry)
            assertEquals(afterFirst.face, current.face)
        } finally { fixture.db.close() }
    }

    @Test fun cancellationAfterCommitKeepsTheCommittedImage() = runBlocking {
        val gate = CommitGate()
        val fixture = Fixture(gate)
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            fixture.seed()
            gate.armed.set(true)
            val job = CoroutineScope(dispatcher).launch {
                runCatching {
                    fixture.repo.save(fixture.existing, "Committed", "", "", "", Uri.fromFile(fixture.newFile).toString(), "Crop", 1.586f, 20)
                }
            }
            assertTrue("Room did not reach the commit gate", gate.committed.await(20, TimeUnit.SECONDS))
            job.cancel()
            gate.release.countDown()
            withTimeout(20_000) { job.join() }
            assertTrue(job.isCancelled)
            val current = fixture.db.walletDao().library().first().single()
            assertEquals("Committed", current.entry.name)
            assertTrue("The committed card's referenced image must exist", File(current.face.imagePath).isFile)
        } finally {
            gate.release.countDown()
            dispatcher.close()
            fixture.db.close()
        }
    }

    @Test fun staleSaveAcrossDatabaseInstancesKeepsCurrentImage() = runBlocking {
        val fixture = Fixture()
        val (otherDb, otherRepo) = fixture.secondRepository()
        try {
            fixture.seed()
            otherRepo.save(fixture.existing, "First", "", "", "", Uri.fromFile(fixture.newFile).toString(), "Crop", 1.586f, 20, 2f, 0.1f, 0.2f)
            val afterFirst = fixture.db.walletDao().library().first().single()
            try {
                fixture.repo.save(fixture.existing, "Stale", "", "", "", null, "Crop", 1.586f, 20)
                fail("A stale card save must be rejected")
            } catch (_: IllegalArgumentException) { }
            val current = fixture.db.walletDao().library().first().single()
            assertNotEquals(fixture.oldFile.absolutePath, current.face.imagePath)
            assertTrue("The saved card's referenced image must exist", File(current.face.imagePath).isFile)
            assertEquals(afterFirst.entry, current.entry)
            assertEquals(afterFirst.face, current.face)
        } finally { otherDb.close(); fixture.db.close() }
    }

    @Test fun savingDeletedCardDoesNotRecreateIt() = runBlocking {
        val fixture = Fixture()
        try {
            fixture.seed()
            fixture.db.walletDao().permanentlyRemove("entry")
            try {
                fixture.repo.save(fixture.existing, "Deleted", "", "", "", null, "Crop", 1.586f, 20)
                fail("A deleted card must not be recreated")
            } catch (_: IllegalStateException) { }
            assertTrue(fixture.db.walletDao().library().first().isEmpty())
        } finally { fixture.db.close() }
    }

    @Test fun cancellationAfterAccountCardCommitKeepsItsImage() = runBlocking {
        val gate = CommitGate("Committed Account")
        val fixture = Fixture(gate)
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            fixture.seed()
            val accounts = RoomFinancialAccountRepository(fixture.db, fixture.db.financeDao())
            gate.armed.set(true)
            val job = CoroutineScope(dispatcher).launch {
                createAccountWithCard(fixture.db, accounts, fixture.platform, "p",
                    AccountDraft(name = "Committed Account", currency = "USD", addCard = true), "USD")
            }
            assertTrue("Room did not reach the account card commit gate", gate.committed.await(20, TimeUnit.SECONDS))
            job.cancel()
            gate.release.countDown()
            withTimeout(20_000) { job.join() }
            assertTrue(job.isCancelled)
            val card = fixture.db.walletDao().library().first().single { it.entry.name == "Committed Account" }
            assertTrue("The committed account card's referenced image must exist", File(card.face.imagePath).isFile)
            val account = accounts.accounts("p").single { it.name == "Committed Account" }
            assertEquals(account.id, fixture.db.financeDao().binding("p", card.entry.id)?.accountId)
        } finally {
            gate.release.countDown()
            dispatcher.close()
            fixture.db.close()
        }
    }

}
