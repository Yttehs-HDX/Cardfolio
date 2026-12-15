package com.shettydev.cardfolio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.DuplicateBindingException
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.wealthfolio.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteDataTest {
    private lateinit var db: WalletDatabase
    private lateinit var context: Context
    @Before fun setup() { context = ApplicationProvider.getApplicationContext(); db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).build() }
    @After fun close() { db.close() }
    @Test fun remoteMappingsAreScopedAndCacheSurvivesUnbind() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("a", "A", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.insertProfile(Profile("b", "B", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Shared", "", "").toEntity(), true, "a")
        wallet.addToProfile("b", "e")
        val a = RemoteConnectionEntity("ca", "a", "https://a.example", "ra", false, null, false)
        val b = RemoteConnectionEntity("cb", "b", "https://b.example", "rb", false, null, false)
        remote.insertConnection(a); remote.insertConnection(b)
        remote.replaceCache(a, listOf(RemoteAccountEntity("ca", "acc-a", "A", "USD", "CASH", "12.34", "现金余额", null)), 100, false)
        remote.replaceCache(b, listOf(RemoteAccountEntity("cb", "acc-b", "B", "TWD", "CASH", "56", "现金余额", null)), 200, false)
        val repository = RemoteRepository(db, SecretStore(context))
        repository.bind("a", "e", "acc-a"); repository.bind("b", "e", "acc-b")
        try { repository.bind("a", "e", "acc-b"); fail("cross-profile binding accepted") } catch (_: IllegalArgumentException) { }
        assertEquals("acc-a", remote.observeBinding("a", "e").first()!!.accountId)
        assertEquals("acc-b", remote.observeBinding("b", "e").first()!!.accountId)
        repository.bind("a", "e", null)
        assertNull(remote.observeBinding("a", "e").first())
        assertEquals("12.34", remote.observeAccounts("ca").first().single().value)
        wallet.removeFromProfile("a", "e")
        assertNotNull(remote.observeBinding("b", "e").first())
        wallet.deleteProfile("a")
        assertNull(remote.connection("a"))
        assertEquals("56", remote.observeAccounts("cb").first().single().value)
    }
    @Test fun setBindingsStoresSeveralRemoteAccountsForOneCard() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("p", "P", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Card", "", "").toEntity(), true, "p")
        val connection = RemoteConnectionEntity("c", "p", "https://example.test", "remote", false, null, false)
        remote.insertConnection(connection)
        remote.replaceCache(connection, listOf(
            RemoteAccountEntity("c", "a1", "One", "CNY", "CASH", "10", "现金余额", null),
            RemoteAccountEntity("c", "a2", "Two", "USD", "CASH", "20", "现金余额", null),
        ), 100, false)
        val repository = RemoteRepository(db, SecretStore(context))
        repository.setBindings("p", "e", setOf("a1", "a2"), "CNY", "c")
        assertEquals(setOf("a1", "a2"), remote.observeBindingsForEntry("p", "e").first().map { it.accountId }.toSet())
        assertEquals(setOf("a1", "a2"), remote.bindingsForEntry("p", "e").map { it.accountId }.toSet())
        assertEquals("CNY", wallet.displayCurrency("p", "e"))

        repository.setBindings("p", "e", setOf("a2"), null, "c")
        assertEquals(listOf("a2"), remote.bindingsForEntry("p", "e").map { it.accountId })
        assertNull(wallet.displayCurrency("p", "e"))
    }

    @Test fun duplicateRemoteBindingIsConfirmedAndScopedToTheConnection() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("p", "P", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.save(CardFace("f1", "/missing").toEntity(), WalletEntry("e1", "f1", "Card one", "", "").toEntity(), true, "p")
        wallet.save(CardFace("f2", "/missing").toEntity(), WalletEntry("e2", "f2", "Card two", "", "").toEntity(), true, "p")
        val first = RemoteConnectionEntity("c1", "p", "https://one.example", "remote", false, null, false)
        val second = RemoteConnectionEntity("c2", "p", "https://two.example", "remote", false, null, false)
        remote.insertConnection(first)
        remote.replaceCache(first, listOf(RemoteAccountEntity("c1", "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
        remote.insertConnection(second)
        remote.selectConnection("p", "c2")
        remote.replaceCache(second, listOf(RemoteAccountEntity("c2", "same", "Cash", "USD", "CASH", "20", "现金余额", null)), 200, false)
        remote.selectConnection("p", "c1")
        val repository = RemoteRepository(db, SecretStore(context))

        repository.bind("p", "e1", "same", "c1")
        val conflict = try {
            repository.bind("p", "e2", "same", "c1")
            throw AssertionError("duplicate remote binding accepted")
        } catch (e: DuplicateBindingException) {
            e
        }
        assertEquals(
            AccountIdentity(AccountSource.REMOTE, "p", "c1", "same"),
            conflict.conflicts.single().identity,
        )
        assertNull(remote.observeBinding("p", "e2").first())

        repository.bind("p", "e2", "same", "c1", conflict.conflicts.map { it.identity }.toSet())
        assertEquals("same", remote.observeBinding("p", "e2").first()!!.accountId)

        // The same remote account id under another connection is a different account.
        remote.selectConnection("p", "c2")
        repository.bind("p", "e2", "same", "c2")
        assertEquals("same", remote.observeBinding("p", "e2").first()!!.accountId)
    }

    @Test fun credentialsUseKeystoreAndCanBeRemoved() {
        val id = "test-${System.nanoTime()}"; val store = SecretStore(context)
        try {
            store.save(id, "example-test-token")
            assertEquals("example-test-token", store.load(id))
            assertFalse(context.getSharedPreferences("wealthfolio_secrets", Context.MODE_PRIVATE).getString(id, "")!!.contains("example-test-token"))
            store.delete(id); assertNull(store.load(id))
        } finally { store.delete(id) }
    }
    @Test fun failedRefreshKeepsLastSuccessfulCache() = runBlocking {
        val id = "test-${System.nanoTime()}"
        val store = SecretStore(context)
        try {
            db.walletDao().insertProfile(Profile("remote", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            val connection = RemoteConnectionEntity(id, "remote", "https://unreachable.invalid", "profile", false, null, false)
            db.remoteDao().insertConnection(connection)
            val cached = RemoteAccountEntity(id, "a", "Cash", "USD", "CASH", "12.34", "现金余额", null)
            db.remoteDao().replaceCache(connection, listOf(cached), 123, false)
            store.save(id, "test-token")
            try { RemoteRepository(db, store).refresh("remote"); fail("expected connection failure") } catch (_: WealthfolioException) { }
            assertEquals(cached.copy(cachedAt = 123), db.remoteDao().observeAccounts(id).first().single())
            assertEquals(123L, db.remoteDao().connection("remote")!!.syncedAt)
            assertEquals("NETWORK", db.remoteDao().connection("remote")!!.lastFailure)
        } finally { store.delete(id) }
    }

    @Test fun lateOldConnectionResultCannotOverwriteNewProfileCache() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        val old = RemoteConnectionEntity("old", "p", "https://old.invalid", "remote-a", false, null, false)
        val current = RemoteConnectionEntity("new", "p", "https://new.invalid", "remote-b", false, null, false)
        remote.insertConnection(old)
        remote.deleteConnection(old.id)
        remote.insertConnection(current)
        val value = RemoteAccountEntity("new", "same", "Current", "USD", "CASH", "20", "原币现金余额", null)
        remote.replaceCache(current, listOf(value), 200, false)
        assertFalse(remote.replaceCache(old, listOf(value.copy(connectionId = "old", value = "10")), 300, false))
        assertEquals("new", remote.connection("p")!!.id)
        assertEquals("20", remote.observeAccounts("new").first().single().value)
        assertEquals(200L, remote.connection("p")!!.syncedAt)
    }

    @Test fun lateFailureCannotReplaceNewerSuccessfulRefreshStatus() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        val connection = RemoteConnectionEntity("c", "p", "https://example.invalid", "remote", false, null, false)
        remote.insertConnection(connection)
        remote.replaceCache(connection, emptyList(), 100, false)
        remote.recordFailure("c", "AUTH", 100)
        assertEquals("AUTH", remote.connection("p")!!.lastFailure)
        remote.replaceCache(connection, emptyList(), 200, false)
        remote.recordFailure("c", "NETWORK", 100)
        assertNull(remote.connection("p")!!.lastFailure)
        assertEquals(200L, remote.connection("p")!!.syncedAt)
    }

    @Test fun changingRemoteProfileIsolatesBindingsAndRejectsLateResultsAfterSwitchBack() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Card", "", "").toEntity(), true, "p")
        val a = RemoteConnectionEntity("a", "p", "https://example.invalid", "remote-a", false, null, false)
        val b = RemoteConnectionEntity("b", "p", "https://example.invalid", "remote-b", false, null, false)
        remote.insertConnection(a); remote.insertConnection(b)
        val repo = RemoteRepository(db, SecretStore(context))
        val aValue = RemoteAccountEntity("a", "same", "Account A", "USD", "CASH", "10", "现金余额", null)
        val bValue = RemoteAccountEntity("b", "same", "Account B", "USD", "CASH", "20", "现金余额", null)
        remote.replaceCache(a, listOf(aValue), 100, false)
        repo.bind("p", "e", "same", "a")
        val oldGeneration = remote.selected("p")!!.generation
        assertTrue(remote.selectConnection("p", "b"))
        assertNull(remote.observeBinding("p", "e").first())
        remote.replaceCache(b, listOf(bValue), 200, false)
        try { repo.bind("p", "e", "same", "a"); fail("accepted stale selection") } catch (_: IllegalArgumentException) { }
        repo.bind("p", "e", "same", "b")
        assertEquals("b", remote.observeBinding("p", "e").first()!!.connectionId)
        assertTrue(remote.selectConnection("p", "a"))
        assertEquals("a", remote.observeBinding("p", "e").first()!!.connectionId)
        assertFalse(remote.replaceCache(a, listOf(aValue.copy(value = "999")), 300, false, oldGeneration))
        remote.recordFailure("a", "AUTH", 100, oldGeneration)
        assertEquals("10", remote.observeAccounts("a").first().single().value)
        assertEquals("20", remote.observeAccounts("b").first().single().value)
        assertNull(remote.connection("p")!!.lastFailure)
        assertTrue(remote.selected("p")!!.generation > oldGeneration)
    }

    @Test fun deletingOneConnectionRemovesOnlyItsCredentialCacheAndBinding() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val firstId = "delete-a-${System.nanoTime()}"; val secondId = "delete-b-${System.nanoTime()}"
        try {
            wallet.insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            wallet.save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Card", "", "").toEntity(), true, "p")
            val a = RemoteConnectionEntity(firstId, "p", "https://one.invalid", "a", false, null, false)
            val b = RemoteConnectionEntity(secondId, "p", "https://two.invalid", "b", false, null, false)
            remote.insertConnection(a); remote.insertConnection(b)
            store.save(firstId, "synthetic-a"); store.save(secondId, "synthetic-b")
            remote.replaceCache(a, listOf(RemoteAccountEntity(firstId, "same", "A", "USD", "CASH", "1", "现金余额", null)), 1, false)
            val repo = RemoteRepository(db, store)
            repo.bind("p", "e", "same")
            remote.selectConnection("p", secondId)
            remote.replaceCache(b, listOf(RemoteAccountEntity(secondId, "same", "B", "USD", "CASH", "2", "现金余额", null)), 2, false)
            repo.bind("p", "e", "same")
            repo.deleteConnection("p", secondId)
            assertEquals(firstId, remote.connection("p")!!.id)
            assertEquals(firstId, remote.observeBinding("p", "e").first()!!.connectionId)
            assertEquals("1", remote.observeAccounts(firstId).first().single().value)
            assertNull(store.load(secondId))
            assertEquals("synthetic-a", store.load(firstId))
            assertTrue(remote.observeAccounts(secondId).first().isEmpty())
        } finally { store.delete(firstId); store.delete(secondId) }
    }

    @Test fun addingRemoteProfileSelectsItWithoutRebindingExistingCard() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val originalId = "original-${System.nanoTime()}"
        try {
            wallet.insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            wallet.save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Card", "", "").toEntity(), true, "p")
            val first = RemoteConnectionEntity(originalId, "p", "https://one.invalid", "first", false, null, false)
            remote.insertConnection(first); store.save(originalId, "synthetic-first")
            remote.replaceCache(first, listOf(RemoteAccountEntity(originalId, "same", "First", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val remoteId = "11111111-1111-4111-8111-111111111111"
            val repo = RemoteRepository(db, store, readAccounts = { url, profile, token, skip ->
                assertEquals("https://two.invalid", url); assertEquals(remoteId, profile); assertEquals("synthetic-second", token); assertFalse(skip)
                McpAccounts(listOf(RemoteAccount("same", "Second", "USD", "CASH", "20".toBigDecimal(), "现金余额", null, null)), true, "3.12.0", 51)
            })
            repo.bind("p", "e", "same")
            repo.addRemoteProfile("p", "https://two.invalid", remoteId, "synthetic-second", false)
            val selected = remote.connection("p")!!
            assertEquals(remoteId, selected.remoteProfileId)
            assertEquals(51, selected.originalCount)
            assertTrue(selected.truncated)
            assertNull(remote.observeBinding("p", "e").first())
            assertEquals("20", remote.observeAccounts(selected.id).first().single().value)
            assertEquals("synthetic-second", store.load(selected.id))
            repo.select("p", originalId)
            assertEquals(originalId, remote.observeBinding("p", "e").first()!!.connectionId)
            assertEquals("10", remote.observeAccounts(originalId).first().single().value)
        } finally { remote.listConnectionIds("p").forEach(store::delete) }
    }

    @Test fun slowRefreshIsDiscardedAfterSwitchingAwayAndBack() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val firstId = "slow-a-${System.nanoTime()}"; val secondId = "slow-b-${System.nanoTime()}"
        try {
            wallet.insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            val a = RemoteConnectionEntity(firstId, "p", "https://one.invalid", "a", false, null, false)
            val b = RemoteConnectionEntity(secondId, "p", "https://two.invalid", "b", false, null, false)
            remote.insertConnection(a); remote.insertConnection(b); store.save(firstId, "synthetic")
            remote.replaceCache(a, listOf(RemoteAccountEntity(firstId, "same", "A", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val started = CompletableDeferred<Unit>(); val response = CompletableDeferred<McpAccounts>()
            val repo = RemoteRepository(db, store, readAccounts = { _, _, _, _ -> started.complete(Unit); response.await() })
            val oldRequest = async { try { repo.refresh("p"); false } catch (_: CancellationException) { true } }
            started.await()
            repo.select("p", secondId); repo.select("p", firstId)
            response.complete(McpAccounts(listOf(RemoteAccount("same", "A", "USD", "CASH", "999".toBigDecimal(), "现金余额", null, null)), false, "3.12.0"))
            assertTrue(oldRequest.await())
            assertEquals("10", remote.observeAccounts(firstId).first().single().value)
            assertEquals(100L, remote.connection("p")!!.syncedAt)
        } finally { store.delete(firstId); store.delete(secondId) }
    }

    @Test fun restProfileKeepsAllAccountsEncryptedCredentialsAndCacheOnAuthFailure() = runBlocking {
        val remote = db.remoteDao(); val wallet = db.walletDao(); val store = SecretStore(context)
        val remoteId = "11111111-1111-4111-8111-111111111111"
        var rejectAuth = false
        val restAccounts: suspend (String, String, String, String?, Boolean) -> List<RemoteAccount> = { url, profile, password, proof, skipTls ->
            assertEquals("https://example.invalid", url); assertEquals(remoteId, profile)
            assertEquals("synthetic-password", password); assertEquals("synthetic-proof", proof); assertFalse(skipTls)
            if (rejectAuth) throw WealthfolioException(WealthfolioException.Reason.AUTH)
            (1..120).map { RemoteAccount("account-$it", "Account $it", "USD", "CASH", "12.34".toBigDecimal(), "现金余额", "2026-01-01T00:00:00Z", "complete") }
        }
        val repo = RemoteRepository(
            db, store,
            readRestAccounts = restAccounts,
            readRestAccountsSession = { _, url, profile, password, proof, skipTls ->
                restAccounts(url, profile, password, proof, skipTls)
            },
        )
        var localId: String? = null
        try {
            localId = repo.createRest("REST test", "https://example.invalid", RemoteProfile(remoteId, "Remote", true), "synthetic-password", "synthetic-proof", false)
            val connection = remote.connection(localId)!!
            assertEquals("REST", connection.authMode); assertEquals(remoteId, connection.remoteProfileId)
            assertEquals(120, remote.observeAccounts(connection.id).first().size)
            assertFalse(connection.truncated)
            repo.refresh(localId)
            assertEquals(120, remote.observeAccounts(connection.id).first().size)
            val ciphertext = context.getSharedPreferences("wealthfolio_secrets", Context.MODE_PRIVATE).getString(connection.id, "")!!
            assertFalse(ciphertext.contains("synthetic-password")); assertFalse(ciphertext.contains("synthetic-proof"))
            wallet.save(CardFace("rest-face", "/missing").toEntity(), WalletEntry("rest-entry", "rest-face", "Card", "", "").toEntity(), true, localId)
            repo.bind(localId, "rest-entry", "account-120")
            rejectAuth = true
            try { repo.refresh(localId); fail("expected auth failure") } catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.AUTH, e.reason) }
            assertEquals(120, remote.observeAccounts(connection.id).first().size)
            assertEquals("account-120", remote.observeBinding(localId, "rest-entry").first()!!.accountId)
            assertEquals("AUTH", remote.connection(localId)!!.lastFailure)
        } finally {
            localId?.let { id -> remote.listConnectionIds(id).forEach(store::delete); wallet.deleteProfile(id); wallet.deleteEntry("rest-entry"); wallet.deleteUnusedFace("rest-face") }
        }
    }

    @Test fun addingRestConnectionPreservesExistingMcpMapping() = runBlocking {
        val remote = db.remoteDao(); val wallet = db.walletDao(); val store = SecretStore(context)
        val mcpId = "mcp-${System.nanoTime()}"; val profileId = "11111111-1111-4111-8111-111111111111"
        try {
            wallet.insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            wallet.save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Card", "", "").toEntity(), true, "p")
            val mcp = RemoteConnectionEntity(mcpId, "p", "https://example.invalid", profileId, false, null, false)
            remote.insertConnection(mcp); store.save(mcpId, "synthetic-token")
            remote.replaceCache(mcp, listOf(RemoteAccountEntity(mcpId, "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val repo = RemoteRepository(db, SecretStore(context), readRestAccounts = { _, _, _, _, _ ->
                listOf(RemoteAccount("same", "Cash", "USD", "CASH", "20".toBigDecimal(), "现金余额", null, "complete"))
            })
            repo.bind("p", "e", "same")
            val restId = repo.addRestProfile("p", "https://example.invalid", RemoteProfile(profileId, "Remote", false), "synthetic-password", null, false)
            assertEquals("REST", remote.connection("p")!!.authMode)
            assertNull(remote.observeBinding("p", "e").first())
            repo.bind("p", "e", "same")
            assertEquals("20", remote.observeAccounts(restId).first().single().value)
            repo.select("p", mcpId)
            assertEquals(mcpId, remote.observeBinding("p", "e").first()!!.connectionId)
            assertEquals("10", remote.observeAccounts(mcpId).first().single().value)
        } finally { remote.listConnectionIds("p").forEach(store::delete) }
    }

    @Test fun truncatedRefreshRetainsMissingAccountsBindingsAndTheirOriginalReadTime() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.save(CardFace("face", "/missing").toEntity(), WalletEntry("entry", "face", "Card", "", "").toEntity(), true, "p")
        val connection = RemoteConnectionEntity("connection", "p", "https://example.invalid", "profile", false, null, false)
        remote.insertConnection(connection)
        val original = (1..51).map { RemoteAccountEntity(connection.id, "$it", "Account $it", "USD", "CASH", "$it", "现金余额", null) }
        remote.replaceCache(connection, original, 100, false)
        RemoteRepository(db, SecretStore(context)).bind("p", "entry", "51")
        remote.replaceCache(connection, original.take(50).map { it.copy(value = "999") }, 200, true)
        val accounts = remote.observeAccounts(connection.id).first().associateBy { it.accountId }
        assertEquals(51, accounts.size)
        assertEquals("51", accounts["51"]!!.value)
        assertEquals(100L, accounts["51"]!!.cachedAt)
        assertTrue(accounts["51"]!!.stale)
        assertEquals(200L, accounts["1"]!!.cachedAt)
        assertFalse(accounts["1"]!!.stale)
        assertEquals("51", remote.observeBinding("p", "entry").first()!!.accountId)
        assertTrue(remote.connection("p")!!.truncated)
        remote.replaceCache(connection, original.drop(1).take(49), 200, true)
        val repeatedTime = remote.observeAccounts(connection.id).first().associateBy { it.accountId }
        assertTrue(repeatedTime["1"]!!.stale)
        assertFalse(repeatedTime["2"]!!.stale)
        remote.replaceCache(connection, original.take(50), 300, false)
        assertEquals(50, remote.observeAccounts(connection.id).first().size)
        assertEquals("51", remote.observeBinding("p", "entry").first()!!.accountId)
    }

    @Test fun identicalAccountIdsStayIsolatedAcrossRemoteProfiles() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao()
        wallet.insertProfile(Profile("p1", "One", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.insertProfile(Profile("p2", "Two", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
        wallet.save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Shared", "", "").toEntity(), true, "p1")
        wallet.addToProfile("p2", "e")
        val a = RemoteConnectionEntity("c1", "p1", "https://one.invalid", "remote-1", false, null, false)
        val b = RemoteConnectionEntity("c2", "p2", "https://two.invalid", "remote-2", false, null, false)
        remote.insertConnection(a); remote.insertConnection(b)
        remote.replaceCache(a, listOf(RemoteAccountEntity("c1", "same", "One", "USD", "CASH", "10", "现金余额", null)), 1, false)
        remote.replaceCache(b, listOf(RemoteAccountEntity("c2", "same", "Two", "EUR", "CASH", "20", "现金余额", null)), 2, false)
        val repo = RemoteRepository(db, SecretStore(context))
        repo.bind("p1", "e", "same"); repo.bind("p2", "e", "same")
        assertEquals("c1", remote.observeBinding("p1", "e").first()!!.connectionId)
        assertEquals("c2", remote.observeBinding("p2", "e").first()!!.connectionId)
        assertEquals("10", remote.observeAccounts("c1").first().single().value)
        assertEquals("20", remote.observeAccounts("c2").first().single().value)
    }

    @Test fun editingRestConnectionAcceptsNewCredentialAfterRestore() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val id = "edit-restore-${System.nanoTime()}"; val profile = "p-$id"
        try {
            wallet.insertProfile(Profile(profile, "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            wallet.save(CardFace("f-$id", "/missing").toEntity(), WalletEntry("e-$id", "f-$id", "Card", "", "").toEntity(), true, profile)
            val connection = RemoteConnectionEntity(id, profile, "https://old.invalid", "11111111-1111-4111-8111-111111111111", false, null, false, authMode = "REST", displayName = "Remote")
            remote.insertConnection(connection)
            remote.replaceCache(connection, listOf(RemoteAccountEntity(id, "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val repo = RemoteRepository(db, SecretStore(context), readRestAccounts = { url, profileId, password, proof, skipTls ->
                assertEquals("https://new.invalid", url)
                assertEquals("11111111-1111-4111-8111-111111111111", profileId)
                assertEquals("new-password", password)
                assertEquals("new-proof", proof)
                assertTrue(skipTls)
                listOf(RemoteAccount("same", "Cash", "USD", "CASH", "20".toBigDecimal(), "现金余额", null, "complete"))
            })
            repo.bind(profile, "e-$id", "same")
            assertNull(store.load(id))
            repo.updateConnection(profile, id, "https://new.invalid", true, "new-password", "new-proof")
            val updated = remote.connection(profile)!!
            assertEquals("https://new.invalid", updated.url)
            assertTrue(updated.skipTls)
            assertTrue(updated.syncedAt!! > 100)
            assertEquals("20", remote.observeAccounts(id).first().single().value)
            assertEquals("same", remote.observeBinding(profile, "e-$id").first()!!.accountId)
            assertEquals("""{"password":"new-password","proof":"new-proof"}""", store.load(id))
        } finally { store.delete(id) }
    }

    @Test fun editingRestConnectionWithoutStoredCredentialRequiresPassword() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val id = "edit-nosecret-${System.nanoTime()}"; val profile = "p-$id"
        var reads = 0
        try {
            wallet.insertProfile(Profile(profile, "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            val connection = RemoteConnectionEntity(id, profile, "https://old.invalid", "11111111-1111-4111-8111-111111111111", false, null, false, authMode = "REST")
            remote.insertConnection(connection)
            remote.replaceCache(connection, listOf(RemoteAccountEntity(id, "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val repo = RemoteRepository(db, store, readRestAccounts = { _, _, _, _, _ ->
                reads++
                listOf(RemoteAccount("same", "Cash", "USD", "CASH", "20".toBigDecimal(), "现金余额", null, "complete"))
            })
            val failure = try {
                repo.updateConnection(profile, id, "https://new.invalid", true, null, null)
                throw AssertionError("missing password accepted")
            } catch (e: RemoteInputException) { e }
            assertEquals(CardfolioResources.string.remote_error_password_required, failure.messageRes)
            assertEquals("https://old.invalid", remote.connection(profile)!!.url)
            assertEquals(0, reads)
            assertNull(store.load(id))
        } finally { store.delete(id) }
    }

    @Test fun editingRestAddressReusesStoredCredentialAndKeepsBindings() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val id = "edit-${System.nanoTime()}"; val profile = "p-$id"
        val stored = """{"password":"synthetic-password","proof":"synthetic-proof"}"""
        try {
            wallet.insertProfile(Profile(profile, "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            wallet.save(CardFace("f-$id", "/missing").toEntity(), WalletEntry("e-$id", "f-$id", "Card", "", "").toEntity(), true, profile)
            val connection = RemoteConnectionEntity(id, profile, "https://old.invalid", "11111111-1111-4111-8111-111111111111", false, null, false, authMode = "REST", displayName = "Remote")
            remote.insertConnection(connection)
            store.save(id, stored)
            remote.replaceCache(connection, listOf(RemoteAccountEntity(id, "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val repo = RemoteRepository(db, SecretStore(context), readRestAccounts = { url, profileId, password, proof, skipTls ->
                assertEquals("https://new.invalid", url)
                assertEquals("11111111-1111-4111-8111-111111111111", profileId)
                assertEquals("synthetic-password", password)
                assertEquals("synthetic-proof", proof)
                assertTrue(skipTls)
                listOf(RemoteAccount("same", "Cash", "USD", "CASH", "20".toBigDecimal(), "现金余额", null, "complete"))
            })
            repo.bind(profile, "e-$id", "same")
            repo.updateConnection(profile, id, " https://new.invalid ", true, null, null)
            val updated = remote.connection(profile)!!
            assertEquals("https://new.invalid", updated.url)
            assertTrue(updated.skipTls)
            assertTrue(updated.syncedAt!! > 100)
            assertEquals("20", remote.observeAccounts(id).first().single().value)
            assertEquals("same", remote.observeBinding(profile, "e-$id").first()!!.accountId)
            assertEquals(stored, store.load(id))
        } finally { store.delete(id) }
    }

    @Test fun failedConnectionEditKeepsAddressCacheSecretAndBinding() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val id = "edit-fail-${System.nanoTime()}"; val profile = "p-$id"
        val stored = """{"password":"synthetic-password","proof":"synthetic-proof"}"""
        try {
            wallet.insertProfile(Profile(profile, "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            wallet.save(CardFace("f-$id", "/missing").toEntity(), WalletEntry("e-$id", "f-$id", "Card", "", "").toEntity(), true, profile)
            val connection = RemoteConnectionEntity(id, profile, "https://old.invalid", "11111111-1111-4111-8111-111111111111", false, null, false, authMode = "REST")
            remote.insertConnection(connection)
            store.save(id, stored)
            remote.replaceCache(connection, listOf(RemoteAccountEntity(id, "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val repo = RemoteRepository(db, SecretStore(context), readRestAccounts = { _, _, _, _, _ -> throw WealthfolioException(WealthfolioException.Reason.NETWORK) })
            repo.bind(profile, "e-$id", "same")
            try {
                repo.updateConnection(profile, id, "https://new.invalid", true, "rotated-password", null)
                fail("expected network failure")
            } catch (e: WealthfolioException) {
                assertEquals(WealthfolioException.Reason.NETWORK, e.reason)
            }
            val unchanged = remote.connection(profile)!!
            assertEquals("https://old.invalid", unchanged.url)
            assertFalse(unchanged.skipTls)
            assertEquals(100L, unchanged.syncedAt)
            assertEquals("10", remote.observeAccounts(id).first().single().value)
            assertEquals("same", remote.observeBinding(profile, "e-$id").first()!!.accountId)
            assertEquals(stored, store.load(id))
        } finally { store.delete(id) }
    }

    @Test fun editingConnectionRotatesTheStoredCredential() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val id = "edit-rotate-${System.nanoTime()}"; val profile = "p-$id"
        try {
            wallet.insertProfile(Profile(profile, "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            val connection = RemoteConnectionEntity(id, profile, "https://old.invalid", "11111111-1111-4111-8111-111111111111", false, null, false, authMode = "REST")
            remote.insertConnection(connection)
            store.save(id, """{"password":"old-password","proof":"old-proof"}""")
            remote.replaceCache(connection, listOf(RemoteAccountEntity(id, "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val repo = RemoteRepository(db, SecretStore(context), readRestAccounts = { url, profileId, password, proof, skipTls ->
                assertEquals("https://new.invalid", url)
                assertEquals("11111111-1111-4111-8111-111111111111", profileId)
                assertEquals("new-password", password)
                assertEquals("new-proof", proof)
                assertFalse(skipTls)
                listOf(RemoteAccount("same", "Cash", "USD", "CASH", "20".toBigDecimal(), "现金余额", null, "complete"))
            })
            repo.updateConnection(profile, id, "https://new.invalid", false, "new-password", "new-proof")
            assertEquals("""{"password":"new-password","proof":"new-proof"}""", store.load(id))
            assertEquals("https://new.invalid", remote.connection(profile)!!.url)
            assertEquals("20", remote.observeAccounts(id).first().single().value)
        } finally { store.delete(id) }
    }

    @Test fun duplicateConnectionLocationIsRejected() = runBlocking {
        val wallet = db.walletDao(); val remote = db.remoteDao(); val store = SecretStore(context)
        val id = "edit-dup-${System.nanoTime()}"; val otherId = "edit-dup-other-${System.nanoTime()}"
        val profile = "p-$id"; val remoteId = "11111111-1111-4111-8111-111111111111"
        val stored = """{"password":"synthetic-password","proof":"synthetic-proof"}"""
        try {
            wallet.insertProfile(Profile(profile, "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            val current = RemoteConnectionEntity(id, profile, "https://current.invalid", remoteId, false, null, false, authMode = "REST")
            val other = RemoteConnectionEntity(otherId, profile, "https://taken.invalid", remoteId, false, null, false, authMode = "REST")
            remote.insertConnection(current); remote.insertConnection(other)
            store.save(id, stored)
            remote.replaceCache(current, listOf(RemoteAccountEntity(id, "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val repo = RemoteRepository(db, store, readRestAccounts = { _, _, _, _, _ ->
                listOf(RemoteAccount("same", "Cash", "USD", "CASH", "20".toBigDecimal(), "现金余额", null, "complete"))
            })
            val failure = try {
                repo.updateConnection(profile, id, "https://taken.invalid", false, null, null)
                throw AssertionError("duplicate location accepted")
            } catch (e: IllegalArgumentException) { e }
            assertEquals(AppLocale.text(context, CardfolioResources.string.remote_error_rest_profile_exists), failure.message)
            assertEquals("https://current.invalid", remote.connection(profile)!!.url)
            assertEquals("10", remote.observeAccounts(id).first().single().value)
            assertEquals(stored, store.load(id))
        } finally { store.delete(id); store.delete(otherId) }
    }

    @Test fun refreshStartedBeforeAddressEditIsDiscarded() = runBlocking {
        val remote = db.remoteDao(); val store = SecretStore(context)
        val id = "edit-race-${System.nanoTime()}"; val profile = "p-$id"
        try {
            db.walletDao().insertProfile(Profile(profile, "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            remote.insertConnection(RemoteConnectionEntity(id, profile, "https://old.invalid", "remote", false, null, false))
            store.save(id, "old-token")
            remote.replaceCache(remote.connection(profile)!!, listOf(RemoteAccountEntity(id, "same", "Cash", "USD", "CASH", "10", "现金余额", null)), 100, false)
            val started = CompletableDeferred<Unit>(); val response = CompletableDeferred<McpAccounts>()
            val repo = RemoteRepository(db, SecretStore(context), readAccounts = { url, _, _, _ ->
                if (url == "https://old.invalid") { started.complete(Unit); response.await() }
                else McpAccounts(listOf(RemoteAccount("same", "Cash", "USD", "CASH", "20".toBigDecimal(), "现金余额", null, null)), false, "test")
            })
            val stale = async { try { repo.refresh(profile); false } catch (_: CancellationException) { true } }
            started.await()
            repo.updateConnection(profile, id, "https://new.invalid", false, null, null)
            response.complete(McpAccounts(listOf(RemoteAccount("same", "Cash", "USD", "CASH", "999".toBigDecimal(), "现金余额", null, null)), false, "test"))
            assertTrue(stale.await())
            assertEquals("https://new.invalid", remote.connection(profile)!!.url)
            assertEquals("20", remote.observeAccounts(id).first().single().value)
        } finally { store.delete(id) }
    }

    @Test fun reopenedDatabaseRetainsStaleCacheAndBinding() = runBlocking {
        val name = "remote-reopen-${System.nanoTime()}.db"
        fun open() = Room.databaseBuilder(context, WalletDatabase::class.java, name).build()
        var disk = open()
        try {
            disk.walletDao().insertProfile(Profile("p", "Remote", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
            disk.walletDao().save(CardFace("f", "/missing").toEntity(), WalletEntry("e", "f", "Card", "", "").toEntity(), true, "p")
            val connection = RemoteConnectionEntity("c", "p", "https://example.invalid", "remote", false, null, false)
            disk.remoteDao().insertConnection(connection)
            disk.remoteDao().replaceCache(connection, listOf(RemoteAccountEntity("c", "a", "Cash", "USD", "CASH", "12.34", "现金余额", null)), 100, false)
            RemoteRepository(disk, SecretStore(context)).bind("p", "e", "a")
            disk.remoteDao().replaceCache(connection, emptyList(), 200, true)
            val other = RemoteConnectionEntity("c2", "p", "https://example.invalid", "remote-two", false, null, false)
            disk.remoteDao().insertConnection(other)
            assertTrue(disk.remoteDao().selectConnection("p", "c2"))
            disk.remoteDao().replaceCache(other, listOf(RemoteAccountEntity("c2", "a", "Other", "USD", "CASH", "56", "现金余额", null)), 300, false)
            RemoteRepository(disk, SecretStore(context)).bind("p", "e", "a")
            disk.close()
            disk = open()
            assertEquals("c2", disk.remoteDao().connection("p")!!.id)
            assertEquals("c2", disk.remoteDao().observeBinding("p", "e").first()!!.connectionId)
            assertTrue(disk.remoteDao().selectConnection("p", "c"))
            val cached = disk.remoteDao().observeAccounts("c").first().single()
            assertEquals("12.34", cached.value)
            assertEquals(100L, cached.cachedAt)
            assertTrue(cached.stale)
            assertEquals("a", disk.remoteDao().observeBinding("p", "e").first()!!.accountId)
        } finally {
            disk.close()
            context.deleteDatabase(name)
        }
    }
}
