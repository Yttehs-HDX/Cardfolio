package com.shettydev.cardfolio.finance

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class MoneyTest {
    @Test fun usdUsesTwoFractionDigits() {
        val money = Money.parse("1234.56", "USD")
        assertEquals(123456L, money.minorUnits)
        assertEquals("USD", money.currencyCode)
        assertEquals(2, money.scale)
        assertEquals(money, Money.fromMinorUnits(123456L, "USD"))
    }

    @Test fun usdAcceptsFewerFractionDigits() {
        assertEquals(Money.fromMinorUnits(120050L, "USD"), Money.parse("1200.5", "USD"))
        assertEquals(Money.fromMinorUnits(-5L, "USD"), Money.parse("-0.05", "USD"))
    }

    @Test fun jpyUsesZeroFractionDigits() {
        val money = Money.parse("1235", "JPY")
        assertEquals(1235L, money.minorUnits)
        assertEquals(0, money.scale)
    }

    @Test fun rejectsUnknownCurrency() {
        assertThrows<InvalidCurrencyException> { Money.parse("1.00", "ZZZ") }
        assertThrows<InvalidCurrencyException> { Money.fromMinorUnits(1L, "US") }
        assertThrows<InvalidCurrencyException> { Money.zero("XXX") }
    }

    @Test fun rejectsMalformedInput() {
        listOf("", " ", "abc", "1.2.3", "1,000", "1e3", "+1.00", ".5", "1.").forEach { input ->
            assertThrows<MoneyParseException> { Money.parse(input, "USD") }
        }
    }

    @Test fun rejectsExcessFractionDigitsInsteadOfRounding() {
        assertThrows<MoneyParseException> { Money.parse("1.005", "USD") }
        assertThrows<MoneyParseException> { Money.parse("12.5", "JPY") }
    }

    @Test fun rejectsOverflowOnParseAndArithmetic() {
        assertThrows<MoneyOverflowException> { Money.parse("92233720368547758.08", "USD") }
        assertThrows<MoneyOverflowException> {
            Money.fromMinorUnits(Long.MAX_VALUE, "USD").plus(Money.fromMinorUnits(1L, "USD"))
        }
        assertThrows<MoneyOverflowException> {
            Money.fromMinorUnits(Long.MIN_VALUE, "USD").minus(Money.fromMinorUnits(1L, "USD"))
        }
        assertThrows<MoneyOverflowException> { Money.fromMinorUnits(Long.MIN_VALUE, "USD").negate() }
    }

    @Test fun sameCurrencyArithmeticIsExact() {
        val a = Money.fromMinorUnits(1000L, "USD")
        val b = Money.fromMinorUnits(250L, "USD")
        assertEquals(Money.fromMinorUnits(1250L, "USD"), a + b)
        assertEquals(Money.fromMinorUnits(750L, "USD"), a - b)
        assertEquals(Money.fromMinorUnits(-1000L, "USD"), a.negate())
        assertEquals(Money.fromMinorUnits(0L, "USD"), Money.zero("USD"))
    }

    @Test fun crossCurrencyArithmeticThrowsTypedMismatch() {
        val usd = Money.fromMinorUnits(100L, "USD")
        val jpy = Money.fromMinorUnits(100L, "JPY")
        assertThrows<CurrencyMismatchException> { usd + jpy }
        assertThrows<CurrencyMismatchException> { usd - jpy }
    }

    @Test fun formatsWithCurrencyFractionDigits() {
        assertEquals("$1,234.56", Money.parse("1234.56", "USD").format(Locale.US))
        assertEquals("¥1,235", Money.parse("1235", "JPY").format(Locale.US))
        assertEquals("$1,234.00", Money.parse("1234", "USD").format(Locale.US))
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return
            throw AssertionError("Expected ${T::class.simpleName}, got ${e::class.simpleName}", e)
        }
        throw AssertionError("Expected ${T::class.simpleName}, nothing was thrown")
    }
}
