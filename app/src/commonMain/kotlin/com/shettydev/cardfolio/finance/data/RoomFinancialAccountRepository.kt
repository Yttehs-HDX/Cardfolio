package com.shettydev.cardfolio.finance.data

import com.benasher44.uuid.uuid4
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.AccountNotFoundException
import com.shettydev.cardfolio.finance.AccountCurrencyLockedException
import com.shettydev.cardfolio.finance.EntryNotInProfileException
import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.finance.FinancialAccountRepository
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.ReadOnlyBalanceAccountException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import com.shettydev.cardfolio.withTransaction
import kotlinx.datetime.Instant

class RoomFinancialAccountRepository(
    private val db: WalletDatabase,
    private val dao: FinanceDao,
    private val clock: Clock = Clock.System
) : FinancialAccountRepository {
    override fun observeAccounts(profileId: String): Flow<List<FinancialAccount>> = flow {
        dao.requireLedgerProfile(profileId)
        emitAll(dao.observeAccounts(profileId).map { rows -> rows.map { it.toModel() } })
    }

    override suspend fun accounts(profileId: String): List<FinancialAccount> {
        dao.requireLedgerProfile(profileId)
        return dao.accounts(profileId).map { it.toModel() }
    }

    override suspend fun account(profileId: String, accountId: String): FinancialAccount? {
        dao.requireLedgerProfile(profileId)
        return dao.account(profileId, accountId)?.toModel()
    }

    override suspend fun createAccount(
        profileId: String,
        name: String,
        category: AccountCategory,
        kind: AccountKind,
        currencyCode: String,
        note: String
    ): FinancialAccount = db.withTransaction {
        dao.requireLedgerProfile(profileId)
        require(name.isNotBlank()) { "Account name must not be blank" }
        val currency = Money.zero(currencyCode).currencyCode
        val now = now()
        val account = FinancialAccount(
            id = uuid4().toString(),
            profileId = profileId,
            name = name,
            category = category,
            kind = kind,
            currencyCode = currency,
            sourceType = ProfileSource.MANUAL,
            archived = false,
            createdAt = now,
            updatedAt = now,
            note = note
        )
        dao.insertAccount(account.toEntity())
        account
    }

    /**
     * Creates a local account and binds it to [entryId] in one transaction.
     *
     * A Wealthfolio profile may own a local ledger only while the card has no remote binding;
     * the check runs inside the transaction so a remote binding cannot be introduced between the
     * account insert and the card binding.
     */
    suspend fun createAccountAndBind(
        profileId: String,
        entryId: String,
        name: String,
        category: AccountCategory,
        kind: AccountKind,
        currencyCode: String,
        note: String = "",
    ): FinancialAccount = db.withTransaction {
        val profileSource = dao.requireLedgerProfile(profileId)
        require(name.isNotBlank()) { "Account name must not be blank" }
        if (dao.entryMembership(profileId, entryId) == 0) {
            throw EntryNotInProfileException(profileId, entryId)
        }
        if (profileSource == ProfileSource.WEALTHFOLIO && dao.remoteBindingCount(profileId, entryId) > 0) {
            throw ReadOnlyBalanceAccountException(name)
        }
        val currency = Money.zero(currencyCode).currencyCode
        val now = now()
        val account = FinancialAccount(
            id = uuid4().toString(),
            profileId = profileId,
            name = name,
            category = category,
            kind = kind,
            currencyCode = currency,
            sourceType = ProfileSource.MANUAL,
            archived = false,
            createdAt = now,
            updatedAt = now,
            note = note
        )
        dao.insertAccount(account.toEntity())
        dao.putBinding(
            AccountBindingEntity(
                profileId = profileId,
                entryId = entryId,
                accountId = account.id,
                createdAt = now.toEpochMilliseconds(),
            )
        )
        account
    }

    override suspend fun updateAccount(profileId: String, accountId: String, name: String, category: AccountCategory, kind: AccountKind, currencyCode: String, note: String): FinancialAccount = db.withTransaction {
        val existing = dao.requireLocalLedgerAccount(profileId, accountId, write = true)
        require(name.isNotBlank()) { "Account name must not be blank" }
        Money.zero(currencyCode)
        if (currencyCode != existing.currencyCode && dao.eventCount(accountId) > 0) throw AccountCurrencyLockedException(accountId)
        val updated = existing.copy(name = name.trim(), category = category.name, kind = kind.name, currencyCode = currencyCode, note = note, updatedAt = now().toEpochMilliseconds())
        dao.updateAccount(updated)
        updated.toModel()
    }

    override suspend fun restoreAccount(profileId: String, accountId: String) {
        db.withTransaction {
            dao.requireLedgerProfile(profileId)
            if (dao.restoreAccount(profileId, accountId, now().toEpochMilliseconds()) == 0) throw AccountNotFoundException(profileId, accountId)
        }
    }

    override suspend fun archiveAccount(profileId: String, accountId: String) {
        db.withTransaction {
            dao.requireLedgerProfile(profileId)
            val archived = dao.archiveAccount(profileId, accountId, now().toEpochMilliseconds())
            if (archived == 0) throw AccountNotFoundException(profileId, accountId)
        }
    }

    override suspend fun deleteAccountAndLedger(profileId: String, accountId: String) {
        db.withTransaction {
            dao.requireLedgerProfile(profileId)
            val account = dao.account(profileId, accountId)
                ?: throw AccountNotFoundException(profileId, accountId)
            dao.deleteBindingsForAccount(profileId, account.id)
            dao.deleteSnapshotsForAccount(account.id)
            dao.deleteTransactionsForAccount(account.id)
            dao.deleteAccountRow(profileId, account.id)
        }
    }

    private fun now(): Instant = Instant.fromEpochMilliseconds(clock.now().toEpochMilliseconds())
}
