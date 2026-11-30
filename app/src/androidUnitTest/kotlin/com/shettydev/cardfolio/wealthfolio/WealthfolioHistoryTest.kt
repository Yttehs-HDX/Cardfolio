package com.shettydev.cardfolio.wealthfolio

import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test


class WealthfolioHistoryTest {
    private lateinit var server: MockWebServer
    private val historyRequests = java.util.Collections.synchronizedList(mutableListOf<RecordedRequest>())
    private var accountResponse: (String) -> String = { id -> defaultRows(id) }
    private var historyStatus = 200

    @Before fun setup() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val auth = request.getHeader("Cookie")?.contains("wf_session=secret") == true
                val scope = request.getHeader("x-wf-profile-scope") == "scope-id"
                val body = when (path.substringBefore('?')) {
                    "/api/v1/auth/status" -> """{"requiresPassword":true,"oidcEnabled":false}"""
                    "/api/v1/auth/login" -> """{"authenticated":true}"""
                    "/api/v1/profiles/unlock_profile" -> """{"profileId":"p1","scopeId":"scope-id"}"""
                    "/api/v1/valuations/history" -> {
                        historyRequests += request
                        if (!auth || !scope) return MockResponse().setResponseCode(401).setBody("[]")
                        val id = request.requestUrl?.queryParameter("accountId") ?: ""
                        accountResponse(id)
                    }
                    else -> return MockResponse().setResponseCode(404).setBody("{}")
                }
                return MockResponse().setResponseCode(if (path.startsWith("/api/v1/valuations/history")) historyStatus else 200)
                    .setHeader("Content-Type", "application/json")
                    .also { if (path == "/api/v1/auth/login") it.addHeader("Set-Cookie", "wf_session=secret; Path=/api; HttpOnly") }
                    .setBody(body)
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun client() = WealthfolioClient.create(server.url("/").toString(), allowHttpForTests = true)

    private fun defaultRows(id: String): String = when (id) {
        "a" -> """[
            {"accountId":"a","valuationDate":"2026-01-02","accountCurrency":"USD","totalValue":200.20,"valueStatus":"PARTIAL_UNPRICED","calculatedAt":"2026-01-03T00:00:00Z"},
            {"accountId":"a","valuationDate":"2026-01-01","accountCurrency":"USD","totalValue":100.10,"calculatedAt":"2026-01-02T00:00:00Z"}
        ]"""
        "b" -> """[{"accountId":"b","valuationDate":"2026-01-02","accountCurrency":"USD","totalValue":50.00,"valueStatus":"COMPLETE"}]"""
        "c" -> "[]"
        else -> "[]"
    }

    private fun load(ids: Map<String, String> = mapOf("a" to "USD", "b" to "USD", "c" to "EUR")) = runBlocking {
        client().openSession(
            password = "password",
            profileId = "p1",
            profilePassword = null,
        ).history(
            accountCurrencies = ids,
            startDate = LocalDate(2025, 12, 1),
            endDate = LocalDate(2026, 1, 2),
        )
    }

    @Test fun historyUsesInclusiveDatesScopeAndAccountCurrency() {
        val result = load()
        assertEquals(listOf("a", "b", "c"), result.map { it.accountId })
        assertEquals(listOf("USD", "USD", "EUR"), result.map { it.currency })
        val a = result.first { it.accountId == "a" }
        assertEquals(listOf(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02")), a.points.map { it.date })
        assertEquals("100.10".toBigDecimal(), a.points.first().totalValue)
        assertEquals(RemoteValueStatus.COMPLETE, a.points.first().status)
        assertEquals(RemoteValueStatus.PARTIAL, a.points.last().status)
        assertEquals(3, historyRequests.size)
        historyRequests.forEach { request ->
            assertEquals("GET", request.method)
            assertEquals("2025-12-01", request.requestUrl?.queryParameter("startDate"))
            assertEquals("2026-01-02", request.requestUrl?.queryParameter("endDate"))
            assertTrue(request.getHeader("x-wf-profile-scope") == "scope-id")
            assertTrue(request.getHeader("Cookie")?.contains("wf_session=secret") == true)
        }
        assertEquals(setOf("a", "b", "c"), historyRequests.map { it.requestUrl?.queryParameter("accountId") }.toSet())
    }

    @Test fun emptyHistoryUsesCachedAccountCurrency() {
        val result = load(mapOf("c" to "JPY"))
        assertEquals("JPY", result.single().currency)
        assertTrue(result.single().points.isEmpty())
    }

    @Test fun responseForAnotherAccountIsRejected() {
        accountResponse = { """[{"accountId":"b","valuationDate":"2026-01-01","accountCurrency":"USD","totalValue":1}]""" }
        expectParseFailure()
    }

    @Test fun duplicateDatesAreRejected() {
        accountResponse = {
            """[
                {"accountId":"a","valuationDate":"2026-01-01","accountCurrency":"USD","totalValue":1},
                {"accountId":"a","valuationDate":"2026-01-01","accountCurrency":"USD","totalValue":2}
            ]"""
        }
        expectParseFailure()
    }

    @Test fun mixedCurrenciesInOneAccountAreRejected() {
        accountResponse = {
            """[
                {"accountId":"a","valuationDate":"2026-01-01","accountCurrency":"USD","totalValue":1},
                {"accountId":"a","valuationDate":"2026-01-02","accountCurrency":"EUR","totalValue":2}
            ]"""
        }
        expectParseFailure()
    }

    @Test fun unknownStatusIsNotTreatedAsComplete() {
        accountResponse = {
            """[{"accountId":"a","valuationDate":"2026-01-01","accountCurrency":"USD","totalValue":1,"valueStatus":"FUTURE_STATUS"}]"""
        }
        val point = load(mapOf("a" to "USD")).single().points.single()
        assertEquals(RemoteValueStatus.UNAVAILABLE, point.status)
    }

    @Test fun malformedAmountIsRejected() {
        accountResponse = { """[{"accountId":"a","valuationDate":"2026-01-01","accountCurrency":"USD","totalValue":"not-a-number"}]""" }
        expectParseFailure()
    }

    @Test fun serverErrorIsNotAnEmptyHistory() {
        historyStatus = 500
        try {
            load()
            fail("expected failure")
        } catch (e: WealthfolioException) {
            assertEquals(WealthfolioException.Reason.NETWORK, e.reason)
        }
    }

    private fun expectParseFailure() {
        try {
            load()
            fail("expected parse failure")
        } catch (e: WealthfolioException) {
            assertEquals(WealthfolioException.Reason.PARSE, e.reason)
        }
    }
}
