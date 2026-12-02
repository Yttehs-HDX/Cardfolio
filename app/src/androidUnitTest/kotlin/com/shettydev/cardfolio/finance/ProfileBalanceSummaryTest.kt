package com.shettydev.cardfolio.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlinx.datetime.Instant

class ProfileBalanceSummaryTest {
    private val now = Instant.parse("2026-01-01T00:00:00Z")

    @Test fun deduplicatesAccountsById() {
        val account = account("a", "USD")
        var lookups = 0
        val summary = ProfileBalanceSummary.compute(listOf(account, account, account)) {
            lookups++
            Money.fromMinorUnits(1_000, "USD")
        }
        assertEquals(mapOf("USD" to Money.fromMinorUnits(1_000, "USD")), summary)
        assertEquals(1, lookups)
    }

    @Test fun groupsByCurrencyWithoutAddingDifferentCurrencies() {
        val accounts = listOf(
            account("a", "USD"),
            account("b", "USD"),
            account("c", "JPY")
        )
        val balances = mapOf(
            "a" to Money.fromMinorUnits(1_000, "USD"),
            "b" to Money.fromMinorUnits(2_500, "USD"),
            "c" to Money.fromMinorUnits(30_000, "JPY")
        )
        val summary = ProfileBalanceSummary.compute(accounts) { balances.getValue(it.id) }
        assertEquals(
            mapOf(
                "USD" to Money.fromMinorUnits(3_500, "USD"),
                "JPY" to Money.fromMinorUnits(30_000, "JPY")
            ),
            summary
        )
    }

    @Test fun excludesArchivedAccounts() {
        var archivedLookups = 0
        val accounts = listOf(
            account("active", "USD"),
            account("archived", "USD", archived = true)
        )
        val summary = ProfileBalanceSummary.compute(accounts) {
            if (it.id == "archived") archivedLookups++
            Money.fromMinorUnits(1_000, "USD")
        }
        assertEquals(mapOf("USD" to Money.fromMinorUnits(1_000, "USD")), summary)
        assertEquals(0, archivedLookups)
    }

    @Test fun emptyAccountsProduceEmptySummary() {
        assertEquals(emptyMap<String, Money>(), ProfileBalanceSummary.compute(emptyList()) { error("unused") })
    }

    @Test fun rejectsBalanceInAnotherCurrency() {
        val summary = runCatching {
            ProfileBalanceSummary.compute(listOf(account("a", "USD"))) {
                Money.fromMinorUnits(1, "JPY")
            }
        }
        assertFalse(summary.isSuccess)
        assertEquals(CurrencyMismatchException::class.java, summary.exceptionOrNull()!!::class.java)
    }

    private fun account(id: String, currency: String, archived: Boolean = false) = FinancialAccount(
        id = id,
        profileId = "profile",
        name = id,
        category = AccountCategory.CASH,
        kind = AccountKind.ASSET,
        currencyCode = currency,
        sourceType = ProfileSource.MANUAL,
        archived = archived,
        createdAt = now,
        updatedAt = now
    )
}
