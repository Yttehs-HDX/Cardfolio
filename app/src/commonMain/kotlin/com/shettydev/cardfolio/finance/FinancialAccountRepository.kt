package com.shettydev.cardfolio.finance

import kotlinx.coroutines.flow.Flow

interface FinancialAccountRepository {
    fun observeAccounts(profileId: String): Flow<List<FinancialAccount>>
    suspend fun accounts(profileId: String): List<FinancialAccount>
    suspend fun account(profileId: String, accountId: String): FinancialAccount?
    suspend fun createAccount(
        profileId: String,
        name: String,
        category: AccountCategory,
        kind: AccountKind,
        currencyCode: String,
        note: String = ""
    ): FinancialAccount

    suspend fun updateAccount(profileId: String, accountId: String, name: String, category: AccountCategory, kind: AccountKind, currencyCode: String, note: String): FinancialAccount
    suspend fun restoreAccount(profileId: String, accountId: String)

    /** Marks the account archived without deleting it, its bindings, or its ledger entries. */
    suspend fun archiveAccount(profileId: String, accountId: String)

    /** Hard-deletes the account, its bindings, and every balance event in one transaction. */
    suspend fun deleteAccountAndLedger(profileId: String, accountId: String)
}
