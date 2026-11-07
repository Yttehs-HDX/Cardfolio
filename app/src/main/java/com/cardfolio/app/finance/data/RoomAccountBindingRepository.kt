package com.cardfolio.app.finance.data

import androidx.room.withTransaction
import com.cardfolio.app.WalletDatabase
import com.cardfolio.app.finance.AccountBinding
import com.cardfolio.app.finance.AccountBindingRepository
import com.cardfolio.app.finance.AccountNotFoundException
import com.cardfolio.app.finance.BalanceEventRepository
import com.cardfolio.app.finance.EntryNotInProfileException
import com.cardfolio.app.finance.FinancialAccount
import com.cardfolio.app.finance.Money
import com.cardfolio.app.finance.ProfileBalanceSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit

class RoomAccountBindingRepository(
    private val db: WalletDatabase,
    private val dao: FinanceDao,
    private val balanceEvents: BalanceEventRepository,
    private val clock: Clock = Clock.systemUTC()
) : AccountBindingRepository {
    override fun observeBinding(profileId: String, entryId: String): Flow<AccountBinding?> = flow {
        dao.requireManualProfile(profileId)
        emitAll(dao.observeBinding(profileId, entryId).map { it?.toModel() })
    }

    override suspend fun binding(profileId: String, entryId: String): AccountBinding? {
        dao.requireManualProfile(profileId)
        return dao.binding(profileId, entryId)?.toModel()
    }

    override suspend fun bind(
        profileId: String,
        entryId: String,
        accountId: String
    ): AccountBinding = db.withTransaction {
        dao.requireManualProfile(profileId)
        if (dao.entryMembership(profileId, entryId) == 0) {
            throw EntryNotInProfileException(profileId, entryId)
        }
        val account = dao.account(profileId, accountId)
            ?: throw AccountNotFoundException(profileId, accountId)
        account.requireActive()
        val binding = AccountBinding(
            profileId = profileId,
            entryId = entryId,
            accountId = account.id,
            createdAt = now()
        )
        dao.putBinding(binding.toEntity())
        binding
    }

    override suspend fun unbind(profileId: String, entryId: String) {
        db.withTransaction {
            dao.requireManualProfile(profileId)
            dao.deleteBinding(profileId, entryId)
        }
    }

    override suspend fun bindings(profileId: String, accountId: String): List<AccountBinding> {
        dao.requireManualAccount(profileId, accountId)
        return dao.bindings(profileId, accountId).map { it.toModel() }
    }

    override suspend fun boundAccounts(profileId: String): List<FinancialAccount> {
        dao.requireManualProfile(profileId)
        return dao.boundAccounts(profileId).map { it.toModel() }
    }

    override suspend fun summary(profileId: String, at: Instant): Map<String, Money> = db.withTransaction {
        dao.requireManualProfile(profileId)
        val accounts = dao.boundAccounts(profileId).map { it.toModel() }
        val active = accounts.distinctBy { it.id }.filterNot { it.archived }
        val balances = active.associate { account ->
            account.id to balanceEvents.balance(profileId, account.id, at)
        }
        ProfileBalanceSummary.compute(accounts) { balances.getValue(it.id) }
    }

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)
}
