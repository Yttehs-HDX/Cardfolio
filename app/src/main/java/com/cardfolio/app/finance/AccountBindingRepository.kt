package com.cardfolio.app.finance

import kotlinx.coroutines.flow.Flow
import java.time.Instant

interface AccountBindingRepository {
    fun observeBinding(profileId: String, entryId: String): Flow<AccountBinding?>
    suspend fun binding(profileId: String, entryId: String): AccountBinding?

    /** Binds the entry to the account, replacing any previous binding for that profile entry. */
    suspend fun bind(profileId: String, entryId: String, accountId: String): AccountBinding

    suspend fun unbind(profileId: String, entryId: String)
    suspend fun bindings(profileId: String, accountId: String): List<AccountBinding>
    suspend fun boundAccounts(profileId: String): List<FinancialAccount>

    /** Totals per currency for the distinct, non-archived bound accounts at [at]. */
    suspend fun summary(profileId: String, at: Instant): Map<String, Money>
}
