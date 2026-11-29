package com.shettydev.cardfolio.fx

import com.shettydev.cardfolio.finance.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Currency

/** ECB reference rates expressed as units of each currency per one euro. */
data class FxRates(
    val perEur: Map<String, BigDecimal>,
    val fetchedAt: Long,
    val stale: Boolean = false
) {
    fun rate(currency: String): BigDecimal? = perEur[currency]?.takeIf { it.signum() > 0 }
}

/** Converts an exact amount to [target] using cross rates, or returns null when no rate is usable. */
internal fun convertMoney(amount: Money, target: String, rates: FxRates): Money? {
    if (amount.currencyCode == target) return amount
    val sourceRate = rates.rate(amount.currencyCode) ?: return null
    val targetRate = rates.rate(target) ?: return null
    val targetScale = runCatching { Currency.getInstance(target).defaultFractionDigits }.getOrNull()
        ?.takeIf { it >= 0 } ?: return null
    return try {
        val units = BigDecimal.valueOf(amount.minorUnits).movePointLeft(amount.scale)
        val converted = units.multiply(targetRate).divide(sourceRate, MathContext.DECIMAL128)
        val minor = converted.setScale(targetScale, RoundingMode.HALF_EVEN).movePointRight(targetScale)
        Money.fromMinorUnits(minor.longValueExact(), target)
    } catch (_: ArithmeticException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
