package com.shettydev.cardfolio.wealthfolio

import com.shettydev.cardfolio.finance.AccountBalance
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileBalances
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wallet builds its balances with `combine(remote, local, bindings)`, and `combine` waits for
 * every source before its first emission. A provider that stays silent for a profile with no
 * selected connection therefore leaves every card face and the top-bar total in Loading forever.
 * That is the reported "balance fetch anomaly": a Wealthfolio profile holding cards but no
 * connection row shows 加载中… with no error and no recovery.
 */
class WealthfolioBalanceProviderObservationTest {

    @Test fun combineEmitsWhenNoConnectionIsSelected() = runBlocking {
        val remote = flowOf(null)
        val local = ProfileBalances(mapOf("local" to cash("local", "7.00")))
        val bindings = flowOf(listOf("local", "remote"))

        // Mirrors WalletViewModel.rawBalances: the wallet's own shapes, no Room involved.
        val combined = withTimeoutOrNull(1_000) {
            combine(
                remoteProfileBalances(remote) { flowOf(emptyList()) },
                flowOf(local),
                bindings,
            ) { remoteBalances, localBalances, bound -> Triple(remoteBalances, localBalances, bound) }.first()
        }

        assertNotNull(
            "a silent remote flow makes combine wait forever; the wallet stays in Loading",
            combined,
        )
        val (remoteBalances, localBalances, bound) = combined!!
        assertTrue(remoteBalances.accounts.isEmpty())
        assertEquals(local.accounts.keys, localBalances.accounts.keys)
        assertEquals(listOf("local", "remote"), bound)
    }

    @Test fun aProfileWithoutASelectedConnectionEmitsAnEmptySnapshot() = runBlocking {
        val emitted = withTimeoutOrNull(1_000) {
            remoteProfileBalances(flowOf(null)) { flowOf(emptyList()) }.first()
        }
        assertNotNull(emitted)
        assertTrue(emitted!!.accounts.isEmpty())
    }

    @Test fun aSelectedConnectionStillMapsItsCachedAccounts() = runBlocking {
        val connection = RemoteConnectionEntity(
            "c", "profile", "https://example.test", "remote", false, null, false, authMode = "REST",
        )
        val account = RemoteAccountEntity("c", "a", "Account", "CNY", "CASH", "10.00", null, null)
        val emitted = withTimeoutOrNull(1_000) {
            remoteProfileBalances(flowOf(connection)) { flowOf(listOf(account)) }.first()
        }
        assertNotNull(emitted)
        assertTrue(emitted!!.accounts.containsKey("a"))
    }

    private fun cash(id: String, amount: String) =
        AccountBalance(id, id, Money.parse(amount, "CNY"))
}
