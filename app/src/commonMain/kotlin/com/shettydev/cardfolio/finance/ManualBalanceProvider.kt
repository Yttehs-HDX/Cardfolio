package com.shettydev.cardfolio.finance

import com.shettydev.cardfolio.CardfolioResources
import com.shettydev.cardfolio.TextRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/** Balances derived from the local manual ledger for the selected profile. */
class ManualBalanceProvider(
    private val accounts: FinancialAccountRepository,
    private val events: BalanceEventRepository,
    private val clock: () -> Instant = { Clock.System.now() }
) : BalanceProvider {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observe(profileId: String): Flow<ProfileBalances> =
        accounts.observeAccounts(profileId).flatMapLatest { list ->
            if (list.isEmpty()) flowOf(ProfileBalances(emptyMap()))
            else combine(list.map { account ->
                combine(
                    events.observeSnapshots(profileId, account.id),
                    events.observeTransactions(profileId, account.id)
                ) { snapshots, transactions ->
                    account.id to balance(account, snapshots, transactions)
                }.catch {
                    // The account can be deleted between the account list and event collection.
                    emit(account.id to AccountBalance(account.id, account.name, null, account.archived, unavailable = TextRef.Resource(CardfolioResources.string.state_balance_unavailable)))
                }
            }) { values ->
                ProfileBalances(values.associate { (id, value) -> id to value })
            }
        }

    private suspend fun balance(
        account: FinancialAccount,
        snapshots: List<BalanceSnapshot>,
        transactions: List<Transaction>
    ): AccountBalance = withContext(Dispatchers.Default) {
        val amount = runCatching {
            BalanceCalculator.calculate(account, snapshots, transactions, clock())
        }.getOrNull()
        AccountBalance(account.id, account.name, amount, account.archived)
    }

    override suspend fun refresh(profileId: String): Result<ProfileBalances> = runCatching {
        val at = clock()
        val accounts = accounts.accounts(profileId)
        ProfileBalances(accounts.associate { account ->
            account.id to AccountBalance(
                accountId = account.id,
                accountName = account.name,
                amount = events.balance(profileId, account.id, at),
                archived = account.archived,
            )
        })
    }
}
