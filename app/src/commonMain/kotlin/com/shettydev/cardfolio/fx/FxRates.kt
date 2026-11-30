package com.shettydev.cardfolio.fx

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.DecimalMode
import com.ionspin.kotlin.bignum.decimal.RoundingMode
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.Platform
import com.shettydev.cardfolio.finance.Money

/** ECB reference rates expressed as units of each currency per one euro. */
data class FxRates(
    val perEur: Map<String, BigDecimal>,
    val fetchedAt: Long,
    val stale: Boolean = false,
) {
    fun rate(currency: String): BigDecimal? = perEur[currency]?.takeIf { it.signum() > 0 }
}

/** Converts an exact amount to [target] using cross rates, or returns null when no rate is usable. */
internal fun convertMoney(amount: Money, target: String, rates: FxRates): Money? {
    if (amount.currencyCode == target) return amount
    val sourceRate = rates.rate(amount.currencyCode) ?: return null
    val targetRate = rates.rate(target) ?: return null
    val targetScale = Platform.currencyFractionDigits(target)?.takeIf { it >= 0 } ?: return null
    return try {
        val units = amount.minorUnits.toBigDecimal().moveDecimalPoint(-amount.scale.toLong())
        val converted = units.multiply(targetRate).divide(
            sourceRate,
            DecimalMode(decimalPrecision = 34, roundingMode = RoundingMode.ROUND_HALF_TO_EVEN),
        )
        val minor = converted.roundToDigitPositionAfterDecimalPoint(
            targetScale.toLong(),
            RoundingMode.ROUND_HALF_TO_EVEN,
        ).moveDecimalPoint(targetScale.toLong()).longValue(true)
        Money.fromMinorUnits(minor, target)
    } catch (_: ArithmeticException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
