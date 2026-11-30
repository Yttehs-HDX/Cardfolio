package com.shettydev.cardfolio.finance

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.RoundingMode
import com.ionspin.kotlin.bignum.decimal.DecimalMode
import com.shettydev.cardfolio.Platform

/**
 * An exact amount in minor units of one ISO 4217 currency.
 *
 * Fraction digits come from [Platform], so USD has scale 2 and JPY has scale 0.
 * Arithmetic never rounds and throws [MoneyOverflowException] when a Long result does not fit.
 */
data class Money(val minorUnits: Long, val currencyCode: String) {
    init { currency(currencyCode) }

    val scale: Int get() = currency(currencyCode).defaultFractionDigits

    operator fun plus(other: Money): Money {
        requireSameCurrency(other)
        if ((other.minorUnits > 0 && minorUnits > Long.MAX_VALUE - other.minorUnits) ||
            (other.minorUnits < 0 && minorUnits < Long.MIN_VALUE - other.minorUnits)
        ) {
            throw MoneyOverflowException("addition")
        }
        return fromMinorUnits(minorUnits + other.minorUnits, currencyCode)
    }

    operator fun minus(other: Money): Money {
        requireSameCurrency(other)
        if ((other.minorUnits < 0 && minorUnits > Long.MAX_VALUE + other.minorUnits) ||
            (other.minorUnits > 0 && minorUnits < Long.MIN_VALUE + other.minorUnits)
        ) {
            throw MoneyOverflowException("subtraction")
        }
        return fromMinorUnits(minorUnits - other.minorUnits, currencyCode)
    }

    fun negate(): Money {
        if (minorUnits == Long.MIN_VALUE) throw MoneyOverflowException("negation")
        return fromMinorUnits(-minorUnits, currencyCode)
    }

    fun format(locale: String = Platform.currentLocale()): String =
        Platform.formatMoney(minorUnits, currencyCode, scale, locale, grouping = true)

    /**
     * Editable text without grouping, using the locale's decimal and minus signs.
     * The value keeps the currency's exact number of fraction digits.
     */
    fun formatInput(locale: String = Platform.currentLocale()): String {
        val value = decimalText(minorUnits, scale)
        return Platform.formatNumber(value, locale, scale, scale, grouping = false)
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
            val negative = text.startsWith('-')
            val unsigned = if (negative) text.substring(1) else text
            val parts = unsigned.split('.')
            val fraction = parts.getOrNull(1).orEmpty()
            if (fraction.length > currency.defaultFractionDigits) {
                throw MoneyParseException(text, "excess fraction digits for ${currency.currencyCode}")
            }
            val digits = (parts[0] + fraction.padEnd(currency.defaultFractionDigits, '0'))
                .trimStart('0')
                .ifEmpty { "0" }
            // Digits beyond Long range are an overflow, not a malformed amount.
            val minorUnits = (if (negative) "-$digits" else digits).toLongOrNull()
                ?: throw MoneyOverflowException("parse")
            return Money(minorUnits, currency.currencyCode)
        }

        /**
         * Parses user input using [locale]'s decimal and grouping separators.
         *
         * Grouping is validated against the locale's own pattern, so "1,23" is rejected in
         * English instead of being silently read as 123. Fewer fraction digits than the currency
         * scale are accepted; more are rejected. The result is always exact minor units.
         */
        fun parseLocalized(text: String, currencyCode: String, locale: String = Platform.currentLocale()): Money {
            val currency = currency(currencyCode)
            val symbols = Platform.decimalSymbols(locale)
            val decimal = symbols.decimal
            val grouping = symbols.grouping
            var raw = text.trim()
            if (raw.isEmpty()) throw MoneyParseException(text, "empty amount")
            if (grouping == '\u00A0' || grouping == '\u202F' || grouping == '\u2009') {
                raw = raw.replace('\u00A0', ' ').replace('\u202F', ' ').replace('\u2009', ' ')
            }
            val minus = symbols.minus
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
                val formatted = Platform.formatNumber(integerDigits, locale, 0, 0, grouping = true)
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

private data class CurrencyInfo(val currencyCode: String, val defaultFractionDigits: Int)

/** Display fallback before the user picks a primary currency. */
internal fun defaultCurrencyCode(): String = localeCurrencyCode(Platform.deviceLocale()) ?: "CNY"
private fun localeCurrencyCode(locale: String): String? = locale
    .replace('_', '-')
    .split('-')
    .drop(1)
    .firstOrNull { part -> (part.length == 2 && part.all(Char::isLetter)) || (part.length == 3 && part.all(Char::isDigit)) }
    ?.uppercase()
    ?.takeIf(::isCurrencyCode)

internal fun isCurrencyCode(code: String): Boolean =
    code in SUPPORTED_CURRENCY_CODES && Platform.currencyFractionDigits(code) != null

private fun currency(code: String): CurrencyInfo {
    if (code !in SUPPORTED_CURRENCY_CODES) throw InvalidCurrencyException(code)
    val digits = Platform.currencyFractionDigits(code) ?: throw InvalidCurrencyException(code)
    return CurrencyInfo(code, digits)
}

/**
 * Minor units rendered as an exact major-unit decimal string.
 *
 * Placing the point in the digit string avoids any rounding mode: 100 at scale 2 is "1.00".
 */
internal fun decimalText(minorUnits: Long, scale: Int): String {
    if (scale <= 0) return minorUnits.toString()
    val negative = minorUnits < 0
    // Digits of |minorUnits| without going through a possibly overflowing negation.
    val digits = minorUnits.toString().removePrefix("-").padStart(scale + 1, '0')
    val whole = digits.dropLast(scale)
    val fraction = digits.takeLast(scale)
    return (if (negative) "-" else "") + whole + "." + fraction
}
