package com.shettydev.cardfolio

import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.MoneyParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MoneyLocalizedTest {
    @Test fun englishGroupingAndDecimalAreAccepted() {
        assertEquals(123456L, Money.parseLocalized("1,234.56", "USD", "en-US").minorUnits)
        assertEquals(123456L, Money.parseLocalized("1234.56", "USD", "en-US").minorUnits)
        assertEquals(100L, Money.parseLocalized("1", "USD", "en-US").minorUnits)
    }

    @Test fun ambiguousEuropeanDecimalIsRejectedInEnglish() {
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("1,23", "USD", "en-US")
        }
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("12,34", "USD", "en-US")
        }
    }

    @Test fun germanSeparatorsAreParsedExactly() {
        assertEquals(123456L, Money.parseLocalized("1.234,56", "USD", "de-DE").minorUnits)
        assertEquals(123L, Money.parseLocalized("1,23", "USD", "de-DE").minorUnits)
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("1.23", "USD", "de-DE")
        }
    }

    @Test fun currencyScaleStillControlsFractionDigits() {
        assertEquals(1234L, Money.parseLocalized("1.234", "KWD", "en-US").minorUnits)
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("1.2345", "KWD", "en-US")
        }
        assertEquals(1234L, Money.parseLocalized("1234", "JPY", "en-US").minorUnits)
        assertThrows(MoneyParseException::class.java) {
            Money.parseLocalized("1234.5", "JPY", "en-US")
        }
    }

    @Test fun editableFormatUsesTheLocaleWithoutGrouping() {
        assertEquals("1234.56", Money.parse("1234.56", "USD").formatInput("en-US"))
        assertEquals("1234,56", Money.parse("1234.56", "USD").formatInput("de-DE"))
        assertEquals("1234", Money.parse("1234", "JPY").formatInput("en-US"))
    }

    @Test fun displayLocaleNeverRewritesStoredCurrencyOrMinorUnits() {
        val amount = Money.parse("12.34", "USD")
        assertEquals("$12.34", amount.format("en-US"))
        assertEquals("12,34 $", amount.format("de-DE"))
        assertEquals("USD", amount.currencyCode)
        assertEquals(1234L, amount.minorUnits)
    }

    @Test fun canonicalCodesIgnoreTurkishCaseRules() {
        assertEquals("借记卡", normalizeCardCategory("debit"))
        assertEquals("USD", Money.parseLocalized("1", "usd".uppercase(), "en-US").currencyCode)
    }
}
