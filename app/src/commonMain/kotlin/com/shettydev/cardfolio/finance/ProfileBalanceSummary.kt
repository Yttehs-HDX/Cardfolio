package com.shettydev.cardfolio.finance

/**
 * Groups bound accounts by currency without adding different currencies.
 *
 * Accounts are deduplicated by [FinancialAccount.id], so several wallet entries bound to the same
 * account contribute once. Archived accounts are excluded.
 */
object ProfileBalanceSummary {
    fun compute(
        accounts: List<FinancialAccount>,
        balanceOf: (FinancialAccount) -> Money
    ): Map<String, Money> {
        val totals = mutableMapOf<String, Money>()
        accounts
            .distinctBy { it.id }
            .filterNot { it.archived }
            .forEach { account ->
                val balance = balanceOf(account)
                if (balance.currencyCode != account.currencyCode) {
                    throw CurrencyMismatchException(account.currencyCode, balance.currencyCode)
                }
                val current = totals[account.currencyCode]
                totals[account.currencyCode] = current?.plus(balance) ?: balance
            }
        return totals.toMap()
    }
}
