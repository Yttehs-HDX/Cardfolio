package com.shettydev.cardfolio.wealthfolio

import com.shettydev.cardfolio.CardfolioResources
import com.shettydev.cardfolio.TextRef
import com.shettydev.cardfolio.finance.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Guards the two false "accounts unavailable" reports: a REST security that does have a valuation
 * must not be flagged, and an account with no value must never be treated as zero.
 */
class WealthfolioBalanceProviderTest {
    private fun connection(authMode: String) =
        RemoteConnectionEntity("c", "profile", "https://example.test", "remote", false, null, false, authMode = authMode)

    private fun account(type: String, value: String?, currency: String = "CNY") =
        RemoteAccountEntity("c", "a", "Account", currency, type, value, null, null)

    @Test fun restSecuritiesWithAValuationIsNotFlaggedUnavailable() {
        val balance = account("SECURITIES", "1234.56").toAccountBalance(connection("REST"))
        assertEquals(Money.parse("1234.56", "CNY"), balance.amount)
        assertNull(balance.unavailable)
    }

    @Test fun restSecuritiesWithoutAValuationIsStillFlagged() {
        val balance = account("SECURITIES", null).toAccountBalance(connection("REST"))
        assertNull(balance.amount)
        assertEquals(TextRef.Resource(CardfolioResources.string.balance_valuation_unavailable), balance.unavailable)
    }

    @Test fun missingValueNeverBecomesZero() {
        val balance = account("CASH", null).toAccountBalance(connection("MCP"))
        assertNull(balance.amount)
    }

    @Test fun aLiveConnectionStillMapsEveryAccount() {
        val balances = profileBalances(connection("MCP"), listOf(account("CASH", "10.00")))
        assertEquals(Money.parse("10.00", "CNY"), balances["a"]?.amount)
    }
}
