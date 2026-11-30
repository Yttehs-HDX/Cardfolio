package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.fx.FxRates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal

class CardBalanceAggregationTest {
    private fun part(
        id: String = "a",
        name: String = "Account",
        amount: Money? = Money.parse("10.00", "USD"),
        archived: Boolean = false,
        label: TextRef? = null,
        note: TextRef? = null,
        unavailable: TextRef? = null,
        loading: Boolean = false,
        identity: AccountIdentity? = null,
    ) = CardBalancePart(id, name, amount, archived, label, note, unavailable, loading, identity = identity)

    private val rates = FxRates(mapOf(
        "EUR" to BigDecimal.ONE,
        "USD" to "1.2".toBigDecimal(),
        "CNY" to "8.4".toBigDecimal(),
    ), fetchedAt = 1)

    @Test fun singlePartKeepsTextReferencesForPresentation() {
        val result = aggregateCardBalance(
            listOf(part(label = TextRef.Resource(CardfolioResources.string.remote_value_cash), note = TextRef.Raw("note"))),
            null,
            null,
        )!!
        assertEquals("Account", result.accountName)
        assertEquals(Money.parse("10.00", "USD"), result.amount)
        assertEquals(listOf(TextRef.Resource(CardfolioResources.string.remote_value_cash)), result.label)
        assertEquals(listOf(TextRef.Raw("note")), result.note)
        assertTrue(result.subtotals.isEmpty())
        assertFalse(result.converted)
    }

    @Test fun sameCurrencyAddsExactlyAndUsesAnAccountCount() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "CNY")),
                part(id = "b", amount = Money.parse("2.50", "CNY")),
            ),
            null,
            null,
        )!!
        assertEquals(Money.parse("12.50", "CNY"), result.amount)
        assertEquals(listOf(TextRef.Quantity(CardfolioResources.plurals.accounts_count, 2)), result.label)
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
        assertEquals(listOf(TextRef.Resource(CardfolioResources.string.balance_converted)), result.note)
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
        assertEquals(listOf(TextRef.Resource(CardfolioResources.string.balance_per_currency)), result.note)
        assertFalse(result.missingRate)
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
        assertEquals(listOf(TextRef.Resource(CardfolioResources.string.balance_missing_rate_per_currency)), result.note)
        assertTrue(result.missingRate)
    }

    @Test fun pendingRatesShowALoadingNoteInsteadOfAnError() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "USD")),
                part(id = "b", amount = Money.parse("8.40", "CNY")),
            ),
            "CNY",
            null,
            ratesPending = true,
        )!!
        assertEquals(listOf(TextRef.Resource(CardfolioResources.string.balance_rate_loading)), result.note)
        assertEquals(2, result.subtotals.size)
    }

    @Test fun pendingRatesKeepTheOriginalAmountOnASingleCurrencyCard() {
        val result = aggregateCardBalance(
            listOf(part(amount = Money.parse("10.00", "USD"))),
            "CNY",
            null,
            ratesPending = true,
        )!!
        assertEquals(Money.parse("10.00", "USD"), result.amount)
        assertEquals(listOf(TextRef.Resource(CardfolioResources.string.balance_rate_loading)), result.note)
        assertTrue(result.missingRate)
    }

    @Test fun pendingRatesDoNotChangeCardsThatNeedNoConversion() {
        val result = aggregateCardBalance(
            listOf(part(amount = Money.parse("10.00", "CNY"))),
            "CNY",
            null,
            ratesPending = true,
        )!!
        assertEquals(Money.parse("10.00", "CNY"), result.amount)
        assertTrue(result.note.isEmpty())
        assertFalse(result.missingRate)
    }

    @Test fun singlePartConvertsToPrimaryCurrency() {
        val result = aggregateCardBalance(listOf(part(amount = Money.parse("10.00", "USD"))), "CNY", rates)!!
        assertEquals(Money.parse("70.00", "CNY"), result.amount)
        assertTrue(result.converted)
        assertEquals(listOf(Money.parse("10.00", "USD")), result.perCurrency)
    }

    @Test fun perCurrencyKeepsTheOriginalAmountsAfterConversion() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "USD")),
                part(id = "b", amount = Money.parse("8.40", "CNY")),
            ),
            "CNY",
            rates,
        )!!
        assertEquals(listOf(Money.parse("8.40", "CNY"), Money.parse("10.00", "USD")), result.perCurrency)
        assertEquals(Money.parse("78.40", "CNY"), result.amount)
    }

    @Test fun missingAccountKeepsTheConvertedTotalAndNamesTheAccount() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "CNY")),
                part(id = "b", name = "Gone", amount = null),
            ),
            null,
            null,
        )!!
        assertEquals(Money.parse("10.00", "CNY"), result.amount)
        assertEquals(listOf(MissingBalanceAccount("Gone")), result.missingAccounts)
        assertEquals(
            listOf(TextRef.Resource(CardfolioResources.string.balance_partial_unavailable, listOf("Gone"))),
            result.note,
        )
        assertTrue(result.subtotals.isEmpty())
    }

    @Test fun missingAccountStillConvertsTheUsableAccountsToTheTargetCurrency() {
        val result = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "USD")),
                part(id = "b", name = "Gone", amount = null),
            ),
            "CNY",
            rates,
        )!!
        assertEquals(Money.parse("70.00", "CNY"), result.amount)
        assertEquals(listOf(MissingBalanceAccount("Gone")), result.missingAccounts)
        // Never a second line of currencies on a card that has a display currency.
        assertTrue(result.subtotals.isEmpty())
    }

    @Test fun incompleteAmountIsMarkedOnTheFaceButACompleteOneIsNot() {
        val incomplete = aggregateCardBalance(
            listOf(
                part(id = "a", amount = Money.parse("10.00", "CNY")),
                part(id = "b", name = "Gone", amount = null),
            ),
            null,
            null,
        )!!
        val complete = aggregateCardBalance(listOf(part(id = "a", amount = Money.parse("10.00", "CNY"))), null, null)!!
        // The card face branches on these; asserting only the data fields would not catch a field
        // that no renderer reads.
        assertTrue(incomplete.isPartial)
        assertFalse(complete.isPartial)
        assertEquals(Money.parse("10.00", "CNY"), complete.amount)
    }

    @Test fun faceStopsListingCurrenciesBeforeItOverflowsTheCard() {
        val one = listOf(Money.parse("10.00", "CNY"))
        val two = one + Money.parse("20.00", "USD")
        val three = two + Money.parse("30.00", "HKD")
        // Two currencies still fit one line on an ID-1 face; three overflow it and painted over
        // the card artwork on a real device, so the face must switch to a count.
        assertTrue(faceShowsCurrencyList(one))
        assertTrue(faceShowsCurrencyList(two))
        assertFalse(faceShowsCurrencyList(three))
    }

    @Test fun everyAccountMissingNeverInventsAZero() {
        val result = aggregateCardBalance(
            listOf(part(id = "a", name = "Gone", amount = null), part(id = "b", name = "Also gone", amount = null)),
            "CNY",
            rates,
        )!!
        assertNull(result.amount)
        assertEquals(listOf(MissingBalanceAccount("Gone"), MissingBalanceAccount("Also gone")), result.missingAccounts)
        assertEquals(
            listOf(TextRef.Resource(CardfolioResources.string.balance_partial_unavailable, listOf("Gone, Also gone"))),
            result.note,
        )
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

    private fun card(id: String, showBalance: Boolean = true, includeInTotal: Boolean = true, displayCurrency: String? = null) =
        DisplayCard(
            WalletEntry(id, id, id, "", ""),
            CardFace(id, ""),
            showBalance = showBalance,
            includeInTotal = includeInTotal,
            displayCurrency = displayCurrency,
        )

    private fun manual(accountId: String, profileId: String = "p") =
        AccountIdentity(AccountSource.MANUAL, profileId, null, accountId)

    private fun remote(accountId: String, connectionId: String, profileId: String = "p") =
        AccountIdentity(AccountSource.REMOTE, profileId, connectionId, accountId)

    @Test fun totalSumsOnlyVisibleSameCurrencyCards() {
        val cards = listOf(card("a"), card("b"), card("hidden", showBalance = false))
        val parts = mapOf(
            "a" to listOf(part(id = "a", identity = manual("a"), amount = Money.parse("10.00", "CNY"))),
            "b" to listOf(part(id = "b", identity = manual("b"), amount = Money.parse("2.50", "CNY"))),
            "hidden" to listOf(part(id = "hidden", identity = manual("hidden"), amount = Money.parse("99.00", "CNY"))),
        )
        assertEquals(TextRef.Amount(Money.parse("12.50", "CNY")), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalKeepsMixedCurrenciesExplicit() {
        val cards = listOf(card("a"), card("b"))
        val parts = mapOf(
            "a" to listOf(part(id = "a", identity = manual("a"), amount = Money.parse("10.00", "CNY"))),
            "b" to listOf(part(id = "b", identity = manual("b"), amount = Money.parse("2.50", "USD"))),
        )
        assertEquals(TextRef.Resource(CardfolioResources.string.balance_multi_currency), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalConvertsEveryCurrencyTotalToPrimary() {
        val cards = listOf(card("a"), card("b"))
        val parts = mapOf(
            "a" to listOf(part(id = "a", identity = manual("a"), amount = Money.parse("10.00", "CNY"))),
            "b" to listOf(part(id = "b", identity = manual("b"), amount = Money.parse("10.00", "USD"))),
        )
        assertEquals(
            TextRef.Amount(Money.parse("80.00", "CNY")),
            totalAccountBalance(cards, parts, false, "CNY", rates),
        )
    }

    @Test fun totalKeepsTheOldFallbackWhenRatesAreMissing() {
        val cards = listOf(card("a"), card("b"))
        val parts = mapOf(
            "a" to listOf(part(id = "a", identity = manual("a"), amount = Money.parse("10.00", "CNY"))),
            "b" to listOf(part(id = "b", identity = manual("b"), amount = Money.parse("2.50", "USD"))),
        )
        assertEquals(
            TextRef.Resource(CardfolioResources.string.balance_multi_currency_missing_rate),
            totalAccountBalance(cards, parts, false, "CNY", null),
        )
        assertEquals(
            TextRef.Resource(CardfolioResources.string.balance_multi_currency),
            totalAccountBalance(cards, parts, false, null, rates),
        )
    }

    @Test fun totalHonoursPrivacyAndArchivedAccounts() {
        val cards = listOf(card("a"), card("b"))
        val parts = mapOf(
            "a" to listOf(part(id = "a", identity = manual("a"), amount = Money.parse("10.00", "CNY"))),
            "b" to listOf(part(id = "b", identity = manual("b"), amount = Money.parse("99.00", "CNY"), archived = true)),
        )
        assertEquals(TextRef.Resource(CardfolioResources.string.state_balance_hidden), totalAccountBalance(cards, parts, true))
        assertEquals(TextRef.Amount(Money.parse("10.00", "CNY")), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalCountsAnAccountBoundToSeveralVisibleCardsOnce() {
        val cards = listOf(card("first"), card("second"))
        val parts = mapOf(
            "first" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("100.00", "USD"))),
            "second" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("100.00", "USD"))),
        )
        assertEquals(TextRef.Amount(Money.parse("100.00", "USD")), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalAddsEachUniqueAccountOnce() {
        val cards = listOf(card("first"), card("second"), card("third"))
        val parts = mapOf(
            "first" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("100.00", "USD"))),
            "second" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("100.00", "USD"))),
            "third" to listOf(part(id = "savings", identity = manual("savings"), amount = Money.parse("20.00", "USD"))),
        )
        assertEquals(TextRef.Amount(Money.parse("120.00", "USD")), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalKeepsSameAccountIdInDifferentRemoteConnectionsSeparate() {
        val cards = listOf(card("first"), card("second"))
        val parts = mapOf(
            "first" to listOf(part(id = "same", identity = remote("same", "connection-a"), amount = Money.parse("10.00", "USD"))),
            "second" to listOf(part(id = "same", identity = remote("same", "connection-b"), amount = Money.parse("20.00", "USD"))),
        )
        assertEquals(TextRef.Amount(Money.parse("30.00", "USD")), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalKeepsManualAndRemoteAccountsWithTheSameIdSeparate() {
        val cards = listOf(card("first"), card("second"))
        val parts = mapOf(
            "first" to listOf(part(id = "same", identity = manual("same"), amount = Money.parse("10.00", "USD"))),
            "second" to listOf(part(id = "same", identity = remote("same", "connection-a"), amount = Money.parse("20.00", "USD"))),
        )
        assertEquals(TextRef.Amount(Money.parse("30.00", "USD")), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalKeepsTheSameAccountIdInDifferentProfilesSeparate() {
        val cards = listOf(card("first"), card("second"))
        val parts = mapOf(
            "first" to listOf(part(id = "same", identity = manual("same", "profile-a"), amount = Money.parse("10.00", "USD"))),
            "second" to listOf(part(id = "same", identity = manual("same", "profile-b"), amount = Money.parse("20.00", "USD"))),
        )
        assertEquals(TextRef.Amount(Money.parse("30.00", "USD")), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalIgnoresPerCardDisplayCurrency() {
        val cards = listOf(card("first", displayCurrency = "USD"), card("second", displayCurrency = "CNY"))
        val parts = mapOf(
            "first" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("100.00", "CNY"))),
            "second" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("100.00", "CNY"))),
        )
        assertEquals(
            TextRef.Amount(Money.parse("100.00", "CNY")),
            totalAccountBalance(cards, parts, false, "CNY", rates),
        )
    }

    @Test fun totalSkipsCardsOptedOutOfTheTotal() {
        val cards = listOf(card("included"), card("excluded", includeInTotal = false))
        val parts = mapOf(
            "included" to listOf(part(id = "a", identity = manual("a"), amount = Money.parse("10.00", "CNY"))),
            "excluded" to listOf(part(id = "b", identity = manual("b"), amount = Money.parse("99.00", "CNY"))),
        )
        assertEquals(TextRef.Amount(Money.parse("10.00", "CNY")), totalAccountBalance(cards, parts, false))
    }

    @Test fun excludedCardDoesNotRemoveAnAccountCountedByAnIncludedCard() {
        val cards = listOf(card("included"), card("excluded", includeInTotal = false))
        val parts = mapOf(
            "included" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("10.00", "CNY"))),
            "excluded" to listOf(
                part(id = "cash", identity = manual("cash"), amount = Money.parse("10.00", "CNY")),
                part(id = "other", identity = manual("other"), amount = Money.parse("99.00", "CNY")),
            ),
        )
        assertEquals(TextRef.Amount(Money.parse("10.00", "CNY")), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalIsEmptyWhenEveryCardOptsOut() {
        val cards = listOf(card("a", includeInTotal = false), card("b"))
        val parts = mapOf(
            "a" to listOf(part(id = "a", identity = manual("a"), amount = Money.parse("10.00", "CNY"))),
            "b" to listOf(part(id = "b", identity = manual("b"), amount = null, archived = true)),
        )
        assertEquals(TextRef.Resource(CardfolioResources.string.balance_no_balance), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalMarksUnavailableAccountsInsteadOfShowingAPartialSum() {
        val cards = listOf(card("first"), card("second"))
        val parts = mapOf(
            "first" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("10.00", "CNY"))),
            "second" to listOf(part(id = "gone", identity = manual("gone"), name = "Gone", amount = null)),
        )
        assertEquals(TextRef.Resource(CardfolioResources.string.balance_partial_unavailable_total), totalAccountBalance(cards, parts, false))
    }

    @Test fun totalMarksMissingRateWhenTheOnlyCurrencyNeedsConversion() {
        val cards = listOf(card("first"))
        val parts = mapOf(
            "first" to listOf(part(id = "usd", identity = manual("usd"), amount = Money.parse("10.00", "USD"))),
        )
        assertEquals(TextRef.Resource(CardfolioResources.string.balance_missing_rate), totalAccountBalance(cards, parts, false, "CNY", null))
    }

    @Test fun totalShowsLoadingWhileTheFirstRateSnapshotIsPending() {
        val cards = listOf(card("first"))
        val parts = mapOf(
            "first" to listOf(part(id = "usd", identity = manual("usd"), amount = Money.parse("10.00", "USD"))),
        )
        assertEquals(
            TextRef.Resource(CardfolioResources.string.balance_rate_loading),
            totalAccountBalance(cards, parts, false, "CNY", null, ratesPending = true),
        )
    }

    @Test fun totalShowsLoadingForMixedCurrenciesWhileRatesArePending() {
        val cards = listOf(card("first"))
        val parts = mapOf(
            "first" to listOf(
                part(id = "usd", identity = manual("usd"), amount = Money.parse("10.00", "USD")),
                part(id = "hkd", identity = manual("hkd"), amount = Money.parse("20.00", "HKD")),
            ),
        )
        assertEquals(
            TextRef.Resource(CardfolioResources.string.balance_rate_loading),
            totalAccountBalance(cards, parts, false, "CNY", null, ratesPending = true),
        )
    }

    @Test fun totalIsEmptyWhenEveryAccountIsArchivedOrNoCardShowsBalance() {
        val cards = listOf(card("first"), card("hidden", showBalance = false))
        val parts = mapOf(
            "first" to listOf(part(id = "cash", identity = manual("cash"), amount = Money.parse("10.00", "CNY"), archived = true)),
            "hidden" to listOf(part(id = "hidden", identity = manual("hidden"), amount = Money.parse("99.00", "CNY"))),
        )
        assertEquals(TextRef.Resource(CardfolioResources.string.balance_no_balance), totalAccountBalance(cards, parts, false))
    }

    @Test fun dominantCurrencyComparesMajorUnitsAcrossScales() {
        val jpy = part(id = "jpy", amount = Money.parse("9500", "JPY"))
        val cny = part(id = "cny", amount = Money.parse("100.00", "CNY"))
        assertEquals("JPY", dominantCurrency(listOf(jpy, cny)))
        assertEquals(
            "CNY",
            dominantCurrency(
                listOf(
                    part(id = "a", amount = Money.parse("100.00", "CNY")),
                    part(id = "b", amount = Money.parse("99.00", "CNY")),
                    part(id = "jpy", amount = Money.parse("150", "JPY")),
                )
            ),
        )
    }

    @Test fun dominantCurrencyBreaksTiesAlphabeticallyAndIgnoresMissingAmounts() {
        assertEquals(
            "EUR",
            dominantCurrency(
                listOf(
                    part(id = "usd", amount = Money.parse("1.00", "USD")),
                    part(id = "eur", amount = Money.parse("1.00", "EUR")),
                    part(id = "missing", amount = null),
                )
            ),
        )
        assertNull(dominantCurrency(listOf(part(id = "missing", amount = null))))
    }

    @Test fun cardCurrencyUsesExplicitCurrencyThenDominantThenCallerFallback() {
        val card = card("c")
        val parts = listOf(part(amount = Money.parse("10.00", "EUR")))
        assertEquals("EUR", cardCurrency(card, parts, "JPY"))
        assertEquals("JPY", cardCurrency(card, emptyList(), "JPY"))
        assertEquals("USD", cardCurrency(card.copy(displayCurrency = "USD"), parts, "JPY"))
    }
}
