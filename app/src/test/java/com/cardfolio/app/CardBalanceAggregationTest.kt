package com.cardfolio.app

import com.cardfolio.app.finance.Money
import com.cardfolio.app.fx.FxRates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class CardBalanceAggregationTest {
    private fun part(
        id: String = "a",
        name: String = "Account",
        amount: Money? = Money.parse("10.00", "USD"),
        archived: Boolean = false,
        label: String? = null,
        note: String? = null,
        unavailable: String? = null,
        loading: Boolean = false,
    ) = CardBalancePart(id, name, amount, archived, label, note, unavailable, loading)

    private val rates = FxRates(mapOf(
        "EUR" to BigDecimal.ONE,
        "USD" to BigDecimal("1.2"),
        "CNY" to BigDecimal("8.4"),
    ), fetchedAt = 1)

    @Test fun singlePartMatchesTheHistoricalShape() {
        val result = aggregateCardBalance(listOf(part(label = "现金余额", note = "note")), null, null)!!
        assertEquals("Account", result.accountName)
        assertEquals(Money.parse("10.00", "USD"), result.amount)
        assertEquals("现金余额", result.label)
        assertEquals("note", result.note)
        assertTrue(result.subtotals.isEmpty())
        assertFalse(result.converted)
    }

    @Test fun sameCurrencyAddsExactly() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "CNY")),
                part(id = "b", amount = Money.parse("2.50", "CNY")),
            ),
            null,
            null,
        )!!
        assertEquals(Money.parse("12.50", "CNY"), result.amount)
        assertEquals("Account 等 2 个账户", result.accountName)
        assertEquals("2 个账户", result.label)
        assertTrue(result.subtotals.isEmpty())
    }

    @Test fun explicitCurrencyConvertsBeforeSumming() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "USD")),
                part(id = "b", amount = Money.parse("8.40", "CNY")),
            ),
            "CNY",
            rates,
        )!!
        assertEquals(Money.parse("78.40", "CNY"), result.amount)
        assertTrue(result.converted)
        assertEquals("已按汇率折算", result.note)
    }

    @Test fun mixedWithoutTargetShowsSubtotalsAndHint() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "USD")),
                part(id = "b", amount = Money.parse("8.40", "CNY")),
            ),
            null,
            rates,
        )!!
        assertNull(result.amount)
        assertEquals(listOf(Money.parse("8.40", "CNY"), Money.parse("10.00", "USD")), result.subtotals)
        assertEquals("请选择合计币种", result.note)
    }

    @Test fun missingRatesFallBackToSubtotals() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "USD")),
                part(id = "b", amount = Money.parse("8.40", "CNY")),
            ),
            "CNY",
            null,
        )!!
        assertNull(result.amount)
        assertEquals(2, result.subtotals.size)
        assertEquals("汇率不可用，按币种显示", result.note)
    }

    @Test fun missingAccountSuppressesTheTotal() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "CNY")),
                part(id = "b", name = "Gone", amount = null, unavailable = "账户不存在"),
            ),
            null,
            null,
        )!!
        assertNull(result.amount)
        assertEquals(listOf(Money.parse("10.00", "CNY")), result.subtotals)
        assertEquals("部分账户不可用：Gone", result.note)
    }

    @Test fun anyLoadingPartWaitsForEveryAccount() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "CNY")),
                part(id = "b", amount = null, loading = true),
            ),
            null,
            null,
        )!!
        assertTrue(result.loading)
        assertNull(result.amount)
        assertTrue(result.subtotals.isEmpty())
    }

    @Test fun archivedOnlyWhenEveryAccountIsArchived() {
        val one = aggregateCardBalance(
            listOf(part(id = "a", archived = true), part(id = "b", archived = false)),
            null,
            null,
        )!!
        assertFalse(one.archived)
        val all = aggregateCardBalance(
            listOf(part(id = "a", archived = true), part(id = "b", archived = true)),
            null,
            null,
        )!!
        assertTrue(all.archived)
    }

    private fun card(id: String, showBalance: Boolean = true) =
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, ""), showBalance = showBalance)

    @Test fun totalSumsOnlyVisibleSameCurrencyCards() {
        val cards = listOf(card("a"), card("b"), card("hidden", showBalance = false))
        val balances = mapOf(
            "a" to CardBalance("A", Money.parse("10.00", "CNY"), false),
            "b" to CardBalance("B", Money.parse("2.50", "CNY"), false),
            "hidden" to CardBalance("Hidden", Money.parse("99.00", "CNY"), false),
        )
        assertEquals(Money.parse("12.50", "CNY").format(), totalCardBalance(cards, balances, false))
    }

    @Test fun totalKeepsMixedCurrenciesExplicit() {
        val cards = listOf(card("a"), card("b"))
        val balances = mapOf(
            "a" to CardBalance("A", Money.parse("10.00", "CNY"), false),
            "b" to CardBalance("B", Money.parse("2.50", "USD"), false),
        )
        assertEquals("多币种", totalCardBalance(cards, balances, false))
    }

    @Test fun totalHonoursPrivacyAndArchivedAccounts() {
        val cards = listOf(card("a"), card("b"))
        val balances = mapOf(
            "a" to CardBalance("A", Money.parse("10.00", "CNY"), false),
            "b" to CardBalance("B", Money.parse("99.00", "CNY"), true),
        )
        assertEquals("余额已隐藏", totalCardBalance(cards, balances, true))
        assertEquals(Money.parse("10.00", "CNY").format(), totalCardBalance(cards, balances, false))
    }
}
