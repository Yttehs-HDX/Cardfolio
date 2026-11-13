package com.shettydev.cardfolio.finance

import com.shettydev.cardfolio.AppLocale
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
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

    /**
     * Editable text without grouping, using the locale's decimal and minus signs.
     * The value keeps the currency's exact number of fraction digits.
     */
    fun formatInput(locale: Locale = Locale.getDefault()): String {
        val format = NumberFormat.getNumberInstance(locale).apply {
            isGroupingUsed = false
            minimumFractionDigits = scale
            maximumFractionDigits = scale
        }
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

        /**
         * Parses user input using [locale]'s decimal and grouping separators.
         *
         * Grouping is validated against the locale's own pattern, so "1,23" is rejected in
         * English instead of being silently read as 123. Fewer fraction digits than the currency
         * scale are accepted; more are rejected. The result is always exact minor units.
         */
        fun parseLocalized(text: String, currencyCode: String, locale: Locale = Locale.getDefault()): Money {
            val currency = currency(currencyCode)
            val symbols = DecimalFormatSymbols.getInstance(locale)
            val decimal = symbols.decimalSeparator
            val grouping = symbols.groupingSeparator
            var raw = text.trim()
            if (raw.isEmpty()) throw MoneyParseException(text, "empty amount")
            if (grouping == '\u00A0' || grouping == '\u202F' || grouping == '\u2009') {
                raw = raw.replace('\u00A0', ' ').replace('\u202F', ' ').replace('\u2009', ' ')
            }
            val minus = symbols.minusSign
            val negative = when {
                raw.startsWith(minus) -> { raw = raw.removePrefix(minus.toString()); true }
                raw.startsWith('-') -> { raw = raw.removePrefix("-"); true }
                else -> false
            }
            if (raw.isEmpty() || raw.startsWith("+")) throw MoneyParseException(text, "invalid sign")

            val decimalIndex = raw.indexOf(decimal)
            if (decimalIndex != raw.lastIndexOf(decimal)) throw MoneyParseException(text, "multiple decimal separators")
            val integerPart = if (decimalIndex >= 0) raw.substring(0, decimalIndex) else raw
            val fractionPart = if (decimalIndex >= 0) raw.substring(decimalIndex + 1) else null
            if (integerPart.isEmpty()) throw MoneyParseException(text, "missing integer digits")

            val groupingCharacter = grouping.takeIf { it != decimal }
            if (integerPart.any { it !in '0'..'9' && (groupingCharacter == null || it != groupingCharacter) }) {
                throw MoneyParseException(text, "unsupported character in amount")
            }
            val integerDigits = integerPart.filter { it in '0'..'9' }
            if (integerDigits.isEmpty()) throw MoneyParseException(text, "missing integer digits")
            if (groupingCharacter != null && groupingCharacter in integerPart) {
                val formatted = NumberFormat.getIntegerInstance(locale).format(BigInteger(integerDigits))
                val formattedNormalized = formatted.filter { it in '0'..'9' || it == groupingCharacter }
                val inputNormalized = integerPart.filter { it in '0'..'9' || it == groupingCharacter }
                if (formattedNormalized != inputNormalized) {
                    throw MoneyParseException(text, "invalid digit grouping")
                }
            }

            val fractionDigits = fractionPart?.let { part ->
                if (part.any { it !in '0'..'9' }) throw MoneyParseException(text, "unsupported character in fraction")
                if (part.length > currency.defaultFractionDigits) {
                    throw MoneyParseException(text, "excess fraction digits for ${currency.currencyCode}")
                }
                part
            }
            val canonical = buildString {
                if (negative) append('-')
                append(integerDigits)
                if (fractionDigits != null) append('.').append(fractionDigits)
            }
            return parse(canonical, currency.currencyCode)
        }
    }
}

private val AVAILABLE_CURRENCY_CODES: Set<String> by lazy {
    Currency.getAvailableCurrencies().mapTo(mutableSetOf()) { it.currencyCode }
}

/** Display fallback before the user picks a primary currency. */
internal fun defaultCurrencyCode(): String =
    runCatching { Currency.getInstance(AppLocale.deviceLocale()).currencyCode }
        .getOrNull()
        ?.takeIf { it in AVAILABLE_CURRENCY_CODES }
        ?: "CNY"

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
