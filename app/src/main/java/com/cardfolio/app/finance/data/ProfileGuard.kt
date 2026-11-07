package com.cardfolio.app.finance.data

import com.cardfolio.app.finance.AccountNotFoundException
import com.cardfolio.app.finance.ManualProfileRequiredException
import com.cardfolio.app.finance.ProfileNotFoundException
import com.cardfolio.app.finance.ProfileSource

internal suspend fun FinanceDao.requireManualProfile(profileId: String) {
    val source = profileSourceType(profileId) ?: throw ProfileNotFoundException(profileId)
    if (source != ProfileSource.MANUAL.name) {
        throw ManualProfileRequiredException(profileId, source)
    }
}

internal suspend fun FinanceDao.requireManualAccount(
    profileId: String,
    accountId: String
): FinancialAccountEntity {
    requireManualProfile(profileId)
    return account(profileId, accountId) ?: throw AccountNotFoundException(profileId, accountId)
}

internal fun FinancialAccountEntity.requireActive() {
    if (archived) throw com.cardfolio.app.finance.ArchivedAccountException(id)
}
