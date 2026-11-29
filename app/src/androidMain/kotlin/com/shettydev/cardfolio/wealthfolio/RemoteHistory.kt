package com.shettydev.cardfolio.wealthfolio

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Currency
import java.util.Locale

/** Upstream `DailyAccountValuation.valueStatus` collapsed to the states this client uses. */
enum class RemoteValueStatus { COMPLETE, PARTIAL, UNAVAILABLE }

/**
 * One day from `GET /api/v1/valuations/history`.
 *
 * [totalValue] is the stored valuation in [RemoteAccountHistory.currency] (the account currency),
 * not a transaction total and not a base-currency figure.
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

/**
 * Parses the array returned by `GET /api/v1/valuations/history` for one account.
 *
 * The endpoint has no envelope: top-level fields are `accountId`, `valuationDate`,
 * `accountCurrency`, `totalValue`, `valueStatus` and `calculatedAt`. Dates are inclusive and the
 * response is a daily series. Missing `valueStatus` defaults to `COMPLETE` upstream.
 */
internal object RemoteHistoryParser {
    fun parse(requestedAccountId: String, fallbackCurrency: String, rows: JsonArray): RemoteAccountHistory {
        require(requestedAccountId.isNotBlank()) { "Missing account id" }
        val fallback = currencyCode(fallbackCurrency)
        if (rows.size() == 0) return RemoteAccountHistory(requestedAccountId, fallback, emptyList())

        var currency: String? = null
        val byDate = LinkedHashMap<LocalDate, RemoteValuationPoint>()
        rows.forEach { element ->
            val row = element.asJsonObject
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
                status = status(row.get("valueStatus")),
                calculatedAt = row.get("calculatedAt")?.takeUnless { it.isJsonNull }?.asString,
            )) == null) { "Duplicate valuation date" }
        }
        return RemoteAccountHistory(
            accountId = requestedAccountId,
            currency = currency ?: fallback,
            points = byDate.values.sortedBy { it.date },
        )
    }

    private fun status(value: JsonElement?): RemoteValueStatus {
        if (value == null || value.isJsonNull) return RemoteValueStatus.COMPLETE
        return when (value.asString.trim().uppercase(Locale.ROOT)) {
            "COMPLETE" -> RemoteValueStatus.COMPLETE
            "PARTIAL_UNPRICED", "PARTIAL_MISSING_QUOTE", "PARTIAL_MISSING_VALUE" -> RemoteValueStatus.PARTIAL
            // Unknown statuses are not safe to treat as complete.
            else -> RemoteValueStatus.UNAVAILABLE
        }
    }

    private fun currencyCode(value: String): String {
        val code = value.trim().uppercase(Locale.ROOT)
        require(code.length == 3) { "Invalid account currency" }
        try {
            Currency.getInstance(code)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid account currency", e)
        }
        return code
    }

    private fun com.google.gson.JsonObject.string(key: String): String =
        get(key)?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing $key")

    private fun com.google.gson.JsonObject.decimal(key: String): BigDecimal {
        val element = get(key)?.takeUnless { it.isJsonNull } ?: throw IllegalArgumentException("Missing $key")
        require(element.isJsonPrimitive) { "Invalid $key" }
        return try {
            BigDecimal(element.asString)
        } catch (e: NumberFormatException) {
            throw IllegalArgumentException("Invalid $key", e)
        }
    }
}
