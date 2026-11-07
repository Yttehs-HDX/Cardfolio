package com.cardfolio.app.finance

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * An exact amount in minor units of one ISO 4217 currency.
 *
 * Fraction digits come from [Currency], so USD has scale 2 and JPY has scale 0.
 * Arithmetic never rounds and throws [MoneyOverflowException] when a Long result does not fit.
 */
data class Money(val minorUnits: Long, val currencyCode: String) {
    init { currency(currencyCode) }

    val scale: Int get() = currency(currencyCode).defaultFractionDigits

    operator fun plus(other: Money): Money {
        requireSameCurrency(other)
        val sum = try {
            Math.addExact(minorUnits, other.minorUnits)
        } catch (e: ArithmeticException) {
            throw MoneyOverflowException("addition")
        }
        return fromMinorUnits(sum, currencyCode)
    }

    operator fun minus(other: Money): Money {
        requireSameCurrency(other)
        val difference = try {
            Math.subtractExact(minorUnits, other.minorUnits)
        } catch (e: ArithmeticException) {
            throw MoneyOverflowException("subtraction")
        }
        return fromMinorUnits(difference, currencyCode)
    }

    fun negate(): Money = fromMinorUnits(
        try {
            Math.negateExact(minorUnits)
        } catch (e: ArithmeticException) {
            throw MoneyOverflowException("negation")
        },
        currencyCode
    )

    fun format(locale: Locale = Locale.getDefault()): String {
        val format = NumberFormat.getCurrencyInstance(locale)
        format.currency = currency(currencyCode)
        format.minimumFractionDigits = scale
        format.maximumFractionDigits = scale
        return format.format(BigDecimal.valueOf(minorUnits, scale))
    }

    private fun requireSameCurrency(other: Money) {
        if (currencyCode != other.currencyCode) {
            throw CurrencyMismatchException(currencyCode, other.currencyCode)
        }
    }

    companion object {
        private val DECIMAL = Regex("-?\\d+(?:\\.\\d+)?")

        fun fromMinorUnits(minorUnits: Long, currencyCode: String): Money =
            Money(minorUnits, currencyCode)

        fun zero(currencyCode: String): Money = fromMinorUnits(0, currencyCode)

        fun parse(text: String, currencyCode: String): Money {
            val currency = currency(currencyCode)
            if (!DECIMAL.matches(text)) throw MoneyParseException(text, "expected a plain decimal amount")
            val value = try {
                BigDecimal(text)
            } catch (e: NumberFormatException) {
                throw MoneyParseException(text, "not a number")
            }
            val scaled = try {
                value.setScale(currency.defaultFractionDigits, RoundingMode.UNNECESSARY)
            } catch (e: ArithmeticException) {
                throw MoneyParseException(text, "excess fraction digits for ${currency.currencyCode}")
            }
            val minorUnits = try {
                scaled.movePointRight(currency.defaultFractionDigits).longValueExact()
            } catch (e: ArithmeticException) {
                throw MoneyOverflowException("parse")
            }
            return Money(minorUnits, currency.currencyCode)
        }
    }
}

private val AVAILABLE_CURRENCY_CODES: Set<String> by lazy {
    Currency.getAvailableCurrencies().mapTo(mutableSetOf()) { it.currencyCode }
}

internal fun currency(code: String): Currency {
    val currency = try {
        Currency.getInstance(code)
    } catch (e: IllegalArgumentException) {
        throw InvalidCurrencyException(code)
    }
    if (code !in AVAILABLE_CURRENCY_CODES || currency.defaultFractionDigits < 0) {
        throw InvalidCurrencyException(code)
    }
    return currency
}
