package com.shettydev.cardfolio.wealthfolio

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.Platform
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Upstream `DailyAccountValuation.valueStatus` collapsed to the states this client uses. */
enum class RemoteValueStatus { COMPLETE, PARTIAL, UNAVAILABLE }

/**
 * One day from `GET /api/v1/valuations/history`.
 *
 * [totalValue] is the stored valuation in [RemoteAccountHistory.currency], not a transaction total
 * or a base-currency figure.
 */
data class RemoteValuationPoint(
    val date: LocalDate,
    val totalValue: BigDecimal,
    val status: RemoteValueStatus,
    val calculatedAt: String?,
)

data class RemoteAccountHistory(
    val accountId: String,
    val currency: String,
    val points: List<RemoteValuationPoint>,
)

/** Parses the daily valuation array for one account, rejecting mixed or duplicate data. */
internal object RemoteHistoryParser {
    fun parse(
        requestedAccountId: String,
        fallbackCurrency: String,
        rows: JsonArray,
    ): RemoteAccountHistory {
        require(requestedAccountId.isNotBlank()) { "Missing account id" }
        val fallback = currencyCode(fallbackCurrency)
        if (rows.isEmpty()) return RemoteAccountHistory(requestedAccountId, fallback, emptyList())

        var currency: String? = null
        val byDate = LinkedHashMap<LocalDate, RemoteValuationPoint>()
        rows.forEach { element ->
            val row = element as? JsonObject ?: throw IllegalArgumentException("Invalid valuation")
            val accountId = row.string("accountId")
            require(accountId == requestedAccountId) { "Valuation belongs to another account" }
            val rowCurrency = currencyCode(row.string("accountCurrency"))
            require(currency == null || currency == rowCurrency) { "Mixed account currencies" }
            currency = rowCurrency
            val date = try {
                LocalDate.parse(row.string("valuationDate"))
            } catch (e: Exception) {
                throw IllegalArgumentException("Invalid valuation date", e)
            }
            require(byDate.put(date, RemoteValuationPoint(
                date = date,
                totalValue = row.decimal("totalValue"),
                status = status(row["valueStatus"]),
                calculatedAt = row.optionalString("calculatedAt"),
            )) == null) { "Duplicate valuation date" }
        }
        return RemoteAccountHistory(
            accountId = requestedAccountId,
            currency = currency ?: fallback,
            points = byDate.values.sortedBy { it.date },
        )
    }

    private fun status(value: JsonElement?): RemoteValueStatus {
        if (value == null || value === JsonNull) return RemoteValueStatus.COMPLETE
        val primitive = value as? JsonPrimitive ?: throw IllegalArgumentException("Invalid valueStatus")
        return when (primitive.content.trim().uppercase()) {
            "COMPLETE" -> RemoteValueStatus.COMPLETE
            "PARTIAL_UNPRICED", "PARTIAL_MISSING_QUOTE", "PARTIAL_MISSING_VALUE" -> RemoteValueStatus.PARTIAL
            // Unknown statuses are not safe to treat as complete.
            else -> RemoteValueStatus.UNAVAILABLE
        }
    }

    private fun currencyCode(value: String): String {
        val code = value.trim().uppercase()
        require(code.length == 3 && Platform.currencyFractionDigits(code) != null) { "Invalid account currency" }
        return code
    }

    private fun JsonObject.string(key: String): String = optionalString(key)?.takeIf { it.isNotBlank() }
        ?: throw IllegalArgumentException("Missing $key")

    private fun JsonObject.decimal(key: String): BigDecimal {
        val element = this[key] as? JsonPrimitive ?: throw IllegalArgumentException("Missing $key")
        return try {
            element.content.toBigDecimal()
        } catch (e: NumberFormatException) {
            throw IllegalArgumentException("Invalid $key", e)
        }
    }
}
