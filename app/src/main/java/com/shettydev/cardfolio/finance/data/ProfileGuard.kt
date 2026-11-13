package com.shettydev.cardfolio.finance.data

import com.shettydev.cardfolio.finance.AccountNotFoundException
import com.shettydev.cardfolio.finance.ArchivedAccountException
import com.shettydev.cardfolio.finance.ManualProfileRequiredException
import com.shettydev.cardfolio.finance.ProfileNotFoundException
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.ReadOnlyBalanceAccountException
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
