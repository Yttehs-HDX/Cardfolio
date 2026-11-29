package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.MoneyParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Locale

class MoneyLocalizedTest {
    @Test fun englishGroupingAndDecimalAreAccepted() {
        assertEquals(123456L, Money.parseLocalized("1,234.56", "USD", Locale.US).minorUnits)
        assertEquals(123456L, Money.parseLocalized("1234.56", "USD", Locale.US).minorUnits)
        assertEquals(100L, Money.parseLocalized("1", "USD", Locale.US).minorUnits)
    }

    @Test fun ambiguousEuropeanDecimalIsRejectedInEnglish() {
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("1,23", "USD", Locale.US)
        }
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("12,34", "USD", Locale.US)
        }
    }

    @Test fun germanSeparatorsAreParsedExactly() {
        assertEquals(123456L, Money.parseLocalized("1.234,56", "USD", Locale.GERMANY).minorUnits)
        assertEquals(123L, Money.parseLocalized("1,23", "USD", Locale.GERMANY).minorUnits)
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("1.23", "USD", Locale.GERMANY)
        }
    }

    @Test fun currencyScaleStillControlsFractionDigits() {
        assertEquals(1234L, Money.parseLocalized("1.234", "KWD", Locale.US).minorUnits)
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("1.2345", "KWD", Locale.US)
        }
        assertEquals(1234L, Money.parseLocalized("1234", "JPY", Locale.US).minorUnits)
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("1234.5", "JPY", Locale.US)
        }
    }

    @Test fun editableFormatUsesTheLocaleWithoutGrouping() {
        assertEquals("1234.56", Money.parse("1234.56", "USD").formatInput(Locale.US))
        assertEquals("1234,56", Money.parse("1234.56", "USD").formatInput(Locale.GERMANY))
        assertEquals("1234", Money.parse("1234", "JPY").formatInput(Locale.US))
    }

    @Test fun displayLocaleNeverRewritesStoredCurrencyOrMinorUnits() {
        val previous = Locale.getDefault()
        try {
            val amount = Money.parse("12.34", "USD")
            Locale.setDefault(Locale.GERMANY)
            assertEquals("USD", amount.currencyCode)
            assertEquals(1234L, amount.minorUnits)
            Locale.setDefault(Locale.JAPAN)
            assertEquals("USD", amount.currencyCode)
            assertEquals(1234L, amount.minorUnits)
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test fun canonicalCodesIgnoreTurkishCaseRules() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("借记卡", normalizeCardCategory("debit"))
            assertEquals("USD", Money.parseLocalized("1", "usd".uppercase(Locale.ROOT), Locale.US).currencyCode)
        } finally {
            Locale.setDefault(previous)
        }
    }
}
