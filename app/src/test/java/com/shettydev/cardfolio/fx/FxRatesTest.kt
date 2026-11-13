package com.shettydev.cardfolio.fx

import com.shettydev.cardfolio.finance.Money
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class FxRatesTest {
    private val rates = FxRates(mapOf(
        "EUR" to BigDecimal.ONE,
        "USD" to BigDecimal("1.2"),
        "CNY" to BigDecimal("8.4"),
        "JPY" to BigDecimal("160"),
    ), fetchedAt = 1)

    @Test fun sameCurrencyIsUnchanged() {
        val amount = Money.parse("12.34", "CNY")
        assertEquals(amount, convertMoney(amount, "CNY", rates))
    }

    @Test fun crossRateUsesEurAsThePivot() {
        assertEquals(Money.parse("70.00", "CNY"), convertMoney(Money.parse("10.00", "USD"), "CNY", rates))
        assertEquals(Money.parse("10.00", "USD"), convertMoney(Money.parse("70.00", "CNY"), "USD", rates))
    }

    @Test fun targetFractionDigitsAreRespected() {
        assertEquals(Money.parse("840", "JPY"), convertMoney(Money.parse("6.30", "USD"), "JPY", rates))
    }

    @Test fun missingCurrencyFailsClosed() {
        assertNull(convertMoney(Money.parse("10.00", "USD"), "GBP", rates))
        assertNull(convertMoney(Money.parse("10.00", "GBP"), "USD", rates))
    }

    @Test fun clientParsesEurBasedRates() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"amount":1.0,"base":"EUR","date":"2026-11-06","rates":{"CNY":7.4485,"USD":1.1165}}"""))
            val client = FrankfurterClient(OkHttpClient(), server.url("/v1/latest?base=EUR").toString())
            val fetched = kotlinx.coroutines.runBlocking { client.fetch(42) }
            assertEquals(42, fetched.fetchedAt)
            assertEquals(BigDecimal.ONE, fetched.perEur["EUR"])
            assertEquals(BigDecimal("7.4485"), fetched.perEur["CNY"])
        }
    }

    @Test fun clientRejectsMalformedOrUnsupportedResponses() {
        for (body in listOf(
            """{"amount":1.0,"base":"USD","rates":{"CNY":7.4}}""",
            """{"amount":1.0,"base":"EUR","rates":{"CNY":0}}""",
            """{"amount":1.0,"base":"EUR","rates":{}}""",
        )) {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody(body))
                val client = FrankfurterClient(OkHttpClient(), server.url("/v1/latest?base=EUR").toString())
                var failed = false
                try {
                    kotlinx.coroutines.runBlocking { client.fetch(1) }
                } catch (_: Exception) {
                    failed = true
                }
                assertEquals(body, true, failed)
            }
        }
    }
}
