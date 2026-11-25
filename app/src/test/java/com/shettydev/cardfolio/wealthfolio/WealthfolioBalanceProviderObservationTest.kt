package com.shettydev.cardfolio.wealthfolio

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wallet combines this provider with the binding and local-ledger flows. `combine` waits for
 * every source to emit, so a provider that stays silent for a profile with no selected connection
 * leaves every card face and the top-bar total in Loading forever. That is the reported "balance
 * fetch anomaly": a Wealthfolio profile holding cards but no connection row shows 加载中… with no
 * error and no recovery.
 */
class WealthfolioBalanceProviderObservationTest {

    @Test fun aProfileWithoutASelectedConnectionStillEmits() = runBlocking {
        val emitted = withTimeoutOrNull(1_000) {
            remoteProfileBalances(flowOf(null)) { flowOf(emptyList()) }.first()
        }
        assertNotNull(
            "a silent remote flow makes combine wait forever; the wallet stays in Loading",
            emitted,
        )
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
}
