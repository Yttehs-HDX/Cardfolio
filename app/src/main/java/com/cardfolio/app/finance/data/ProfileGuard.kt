package com.cardfolio.app.finance.data

import com.cardfolio.app.finance.AccountNotFoundException
import com.cardfolio.app.finance.ArchivedAccountException
import com.cardfolio.app.finance.ManualProfileRequiredException
import com.cardfolio.app.finance.ProfileNotFoundException
import com.cardfolio.app.finance.ProfileSource
import com.cardfolio.app.finance.ReadOnlyBalanceAccountException
import java.util.Locale

/**
 * Manual accounts are the only local ledger source. They may live in a manual profile, or in a
 * Wealthfolio profile for a card that has no remote account bound. A remote binding wins over the
 * local ledger: the local records stay visible but become read-only until the binding is removed.
 */
internal suspend fun FinanceDao.requireLedgerProfile(profileId: String): ProfileSource {
    val source = profileSourceType(profileId) ?: throw ProfileNotFoundException(profileId)
    return runCatching { ProfileSource.valueOf(source.uppercase(Locale.ROOT)) }
        .getOrElse { throw ManualProfileRequiredException(profileId, source) }
}

internal suspend fun FinanceDao.requireLocalLedgerAccount(
    profileId: String,
    accountId: String,
    write: Boolean,
): FinancialAccountEntity {
    val profileSource = requireLedgerProfile(profileId)
    val account = account(profileId, accountId) ?: throw AccountNotFoundException(profileId, accountId)
    if (account.sourceType != ProfileSource.MANUAL.name) {
        throw ReadOnlyBalanceAccountException(account.name)
    }
    if (write && profileSource == ProfileSource.WEALTHFOLIO &&
        remoteBindingsForLocalAccount(profileId, accountId) > 0
    ) {
        throw ReadOnlyBalanceAccountException(account.name)
    }
    return account
}

internal fun FinancialAccountEntity.requireActive() {
    if (archived) throw ArchivedAccountException(id)
}
