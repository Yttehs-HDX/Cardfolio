package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CurrencyCodesTest {
    @Test fun supportedCurrenciesRoundTripSortedAndDeduplicated() {
        assertEquals("CNY,USD", encodeCurrencyCodes(setOf("usd", "CNY", "USD")))
        assertEquals(setOf("CNY", "USD"), decodeCurrencyCodes("CNY,USD"))
    }

    @Test fun blankSupportMeansUnset() {
        assertNull(encodeCurrencyCodes(emptySet()))
        assertEquals(emptySet<String>(), decodeCurrencyCodes(null))
        assertEquals(emptySet<String>(), decodeCurrencyCodes(""))
    }
}
