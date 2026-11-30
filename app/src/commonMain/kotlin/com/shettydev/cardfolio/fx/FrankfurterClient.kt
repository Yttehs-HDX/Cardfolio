package com.shettydev.cardfolio.fx

import kotlinx.coroutines.cancel
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import com.shettydev.cardfolio.wealthfolio.RemoteJson
import com.shettydev.cardfolio.wealthfolio.configuredRemoteHttpClient
import com.shettydev.cardfolio.wealthfolio.limitedText
import com.shettydev.cardfolio.wealthfolio.requiredString
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Fetches ECB reference rates from Frankfurter; only the base currency code is sent. */
internal class FrankfurterClient(
    private val http: HttpClient? = null,
    private val endpoint: String = "https://api.frankfurter.dev/v1/latest?base=EUR",
) {
    suspend fun fetch(now: Long): FxRates = withContext(Dispatchers.Default) {
        val ownsClient = http == null
        val client = http ?: configuredRemoteHttpClient(false, false, 10_000, callTimeoutMillis = 15_000)
        try {
            val response = client.get(endpoint) { header(HttpHeaders.Accept, "application/json") }
            try {
                check(response.status.value in 200..299) { "Exchange-rate service unavailable" }
                val root = RemoteJson.parse(response.limitedText(MAX_BYTES)) as? JsonObject
                    ?: throw IllegalArgumentException("Invalid exchange-rate response")
                require(root.requiredString("base") == "EUR") { "Unsupported exchange-rate base" }
                val rateObject = root["rates"] as? JsonObject ?: throw IllegalArgumentException("Missing rates")
                val values = linkedMapOf<String, BigDecimal>()
                rateObject.forEach { (code, value) ->
                    val rate = (value as? JsonPrimitive)?.content?.toBigDecimal()
                        ?: throw IllegalArgumentException("Invalid exchange-rate data")
                    require(code.matches(Regex("[A-Z]{3}")) && rate.signum() > 0) { "Invalid exchange-rate data" }
                    values[code] = rate
                }
                require(values.isNotEmpty()) { "Exchange-rate data was empty" }
                values["EUR"] = BigDecimal.ONE
                FxRates(values, now)
            } finally {
                response.call.cancel()
            }
        } finally {
            if (ownsClient) client.close()
        }
    }

    private companion object {
        const val MAX_BYTES = 1024 * 1024
    }
}
