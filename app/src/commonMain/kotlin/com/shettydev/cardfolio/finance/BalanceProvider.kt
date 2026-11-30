package com.shettydev.cardfolio.finance

import com.shettydev.cardfolio.TextRef
import kotlinx.coroutines.flow.Flow

/**
 * One account's balance as shown on a card. [amount] is null when the source cannot produce a
 * usable value; [unavailable] then explains why without inventing a zero.
 */
data class AccountBalance(
    val accountId: String,
    val accountName: String,
    val amount: Money?,
    val archived: Boolean = false,
    val label: TextRef? = null,
    val note: TextRef? = null,
    val unavailable: TextRef? = null,
    val syncedAt: Long? = null,
    val dataTime: String? = null,
)

data class ProfileBalances(val accounts: Map<String, AccountBalance>) {
    operator fun get(accountId: String): AccountBalance? = accounts[accountId]
}

/**
 * Supplies account balances for one profile. Implementations own source-specific caching and
 * error semantics; callers only combine the result with card bindings and display settings.
 */
interface BalanceProvider {
    fun observe(profileId: String): Flow<ProfileBalances>
    suspend fun refresh(profileId: String): Result<ProfileBalances>
}
