package com.shettydev.cardfolio.finance.data

import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.finance.AccountBinding
import com.shettydev.cardfolio.finance.AccountBindingRepository
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.BindingConflict
import com.shettydev.cardfolio.finance.DuplicateBindingException
import com.shettydev.cardfolio.finance.EntryNotInProfileException
import com.shettydev.cardfolio.finance.AccountNotFoundException
import com.shettydev.cardfolio.finance.BalanceEventRepository
import com.shettydev.cardfolio.finance.FinancialAccount
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileBalanceSummary
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.ReadOnlyBalanceAccountException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlin.time.Clock
import com.shettydev.cardfolio.withTransaction
import kotlinx.datetime.Instant

class RoomAccountBindingRepository(
    private val db: WalletDatabase,
    private val dao: FinanceDao,
    private val balanceEvents: BalanceEventRepository,
    private val clock: Clock = Clock.System
) : AccountBindingRepository {
    override fun observeBinding(profileId: String, entryId: String): Flow<AccountBinding?> = flow {
        dao.requireLedgerProfile(profileId)
        emitAll(dao.observeBinding(profileId, entryId).map { it?.toModel() })
    }

    override suspend fun binding(profileId: String, entryId: String): AccountBinding? {
        dao.requireLedgerProfile(profileId)
        return dao.binding(profileId, entryId)?.toModel()
    }

    override fun observeBindings(profileId: String, entryId: String): Flow<List<AccountBinding>> = flow {
        dao.requireLedgerProfile(profileId)
        emitAll(dao.observeBindings(profileId, entryId).map { rows -> rows.map { it.toModel() } })
    }

    override suspend fun bindingsForEntry(profileId: String, entryId: String): List<AccountBinding> {
        dao.requireLedgerProfile(profileId)
        return dao.bindingsForEntry(profileId, entryId).map { it.toModel() }
    }

    override suspend fun setBindings(
        profileId: String,
        entryId: String,
        accountIds: Set<String>,
        displayCurrency: String?,
        confirmedConflicts: Set<AccountIdentity>,
    ): List<AccountBinding> = db.withTransaction {
        val profileSource = dao.requireLedgerProfile(profileId)
        if (dao.entryMembership(profileId, entryId) == 0) {
            throw EntryNotInProfileException(profileId, entryId)
        }
        if (profileSource == ProfileSource.WEALTHFOLIO && accountIds.isNotEmpty() &&
            dao.remoteBindingCount(profileId, entryId) > 0
        ) {
            throw ReadOnlyBalanceAccountException(entryId)
        }
        val existing = dao.bindingsForEntry(profileId, entryId).map { it.accountId }.toSet()
        val selected = accountIds.distinct().sorted().toSet()
        val accounts = dao.accounts(profileId).associateBy { it.id }
        selected.forEach { accountId ->
            val account = accounts[accountId] ?: throw AccountNotFoundException(profileId, accountId)
            if (accountId !in existing) account.requireActive()
        }
        // Only newly added accounts can introduce a duplicate. Existing duplicates stay intact
        // and an ordinary edit of an already-bound card does not warn again.
        val conflicts = conflicts(profileId, entryId, selected - existing)
        if (conflicts.isNotEmpty() && conflicts.map { it.identity }.toSet() != confirmedConflicts) {
            throw DuplicateBindingException(conflicts)
        }
        dao.deleteBinding(profileId, entryId)
        val createdAt = now()
        val bindings = selected.map { accountId ->
            AccountBinding(profileId = profileId, entryId = entryId, accountId = accountId, createdAt = createdAt)
        }
        if (bindings.isNotEmpty()) dao.putBindings(bindings.map { it.toEntity() })
        db.walletDao().setDisplayCurrency(profileId, entryId, displayCurrency)
        bindings
    }

    override suspend fun bind(
        profileId: String,
        entryId: String,
        accountId: String,
        confirmedConflicts: Set<AccountIdentity>,
    ): AccountBinding {
        val currency = db.walletDao().displayCurrency(profileId, entryId)
        return setBindings(profileId, entryId, setOf(accountId), currency, confirmedConflicts).single()
    }

    override suspend fun unbind(profileId: String, entryId: String) {
        val currency = db.walletDao().displayCurrency(profileId, entryId)
        setBindings(profileId, entryId, emptySet(), currency)
    }

    override suspend fun bindings(profileId: String, accountId: String): List<AccountBinding> {
        dao.requireLocalLedgerAccount(profileId, accountId, write = false)
        return dao.bindings(profileId, accountId).map { it.toModel() }
    }

    override suspend fun boundAccounts(profileId: String): List<FinancialAccount> {
        dao.requireLedgerProfile(profileId)
        return dao.boundAccounts(profileId).map { it.toModel() }
    }

    override suspend fun summary(profileId: String, at: Instant): Map<String, Money> = db.withTransaction {
        dao.requireLedgerProfile(profileId)
        val accounts = dao.boundAccounts(profileId, includedOnly = true).map { it.toModel() }
        val active = accounts.distinctBy { it.id }.filterNot { it.archived }
        val balances = active.associate { account ->
            account.id to balanceEvents.balance(profileId, account.id, at)
        }
        ProfileBalanceSummary.compute(accounts) { balances.getValue(it.id) }
    }

    private suspend fun conflicts(
        profileId: String,
        entryId: String,
        newAccountIds: Set<String>,
    ): List<BindingConflict> {
        if (newAccountIds.isEmpty()) return emptyList()
        return dao.conflictingBindings(profileId, entryId)
            .filter { it.accountId in newAccountIds }
            .groupBy { it.accountId }
            .map { (accountId, rows) ->
                BindingConflict(
                    identity = AccountIdentity(AccountSource.MANUAL, profileId, null, accountId),
                    accountName = rows.firstNotNullOfOrNull { it.accountName?.takeIf(String::isNotBlank) }.orEmpty(),
                    cardNames = rows.map { it.cardName }.filter { it.isNotBlank() }.distinct(),
                )
            }
            .sortedBy { it.identity.accountId }
    }

    private fun now(): Instant = Instant.fromEpochMilliseconds(clock.now().toEpochMilliseconds())
}
