package com.shettydev.cardfolio.finance

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.Instant

interface AccountBindingRepository {
    fun observeBinding(profileId: String, entryId: String): Flow<AccountBinding?>
    suspend fun binding(profileId: String, entryId: String): AccountBinding?

    /** All accounts bound to the entry, ordered by account id. */
    fun observeBindings(profileId: String, entryId: String): Flow<List<AccountBinding>>
    suspend fun bindingsForEntry(profileId: String, entryId: String): List<AccountBinding>

    /**
     * Replaces the entry's bindings with [accountIds] and stores the optional display currency.
     * Accounts that are new to the entry and already bound to another card raise
     * [DuplicateBindingException] unless [confirmedConflicts] is exactly the current conflict set.
     */
    suspend fun setBindings(
        profileId: String,
        entryId: String,
        accountIds: Set<String>,
        displayCurrency: String? = null,
        confirmedConflicts: Set<AccountIdentity> = emptySet(),
    ): List<AccountBinding>

    /** Binds the entry to the account, replacing any previous binding for that profile entry. */
    suspend fun bind(
        profileId: String,
        entryId: String,
        accountId: String,
        confirmedConflicts: Set<AccountIdentity> = emptySet(),
    ): AccountBinding

    suspend fun unbind(profileId: String, entryId: String)
    suspend fun bindings(profileId: String, accountId: String): List<AccountBinding>
    suspend fun boundAccounts(profileId: String): List<FinancialAccount>

    /** Totals at [at] by currency, counting each active, included bound account once. */
    suspend fun summary(profileId: String, at: Instant): Map<String, Money>
}
