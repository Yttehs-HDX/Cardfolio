package com.cardfolio.app.wealthfolio

import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

class WealthfolioClientTest {
    private lateinit var server: MockWebServer
    private lateinit var url: String
    private var badPassword = false
    private var incomplete = false
    private val seen = mutableListOf<String>()

    @Before fun setup() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(exchange: RecordedRequest): MockResponse {
                val path = exchange.path
                seen += "${exchange.method} $path"
                val auth = exchange.getHeader("Cookie")?.contains("wf_session=secret") == true
                val scope = exchange.getHeader("x-wf-profile-scope") == "scope-id"
                val request = exchange.body.readUtf8()
                var status = 200
                val response = when (path) {
                    "/api/v1/auth/status" -> """{"requiresPassword":true,"oidcEnabled":false}"""
                    "/api/v1/auth/login" -> if (badPassword) { status = 401; "{}" } else {
                        assertTrue(request.contains("password")); """{"authenticated":true,"expiresIn":3600}"""
                    }
                    "/api/v1/profiles/get_profile_state" -> if (!auth) { status = 401; "{}" } else """{"profiles":[{"id":"p1","name":"Personal","lockEnabled":true}],"session":null}"""
                    "/api/v1/profiles/unlock_profile" -> if (!auth || !request.contains("p1")) { status = 401; "{}" } else """{"profileId":"p1","scopeId":"scope-id"}"""
                    "/api/v1/accounts" -> if (!auth || !scope) { status = 401; "[]" } else """[{"id":"cash","name":"Cash","currency":"USD","accountType":"CASH"},{"id":"inv","name":"Shares","currency":"EUR","accountType":"SECURITIES"},{"id":"card","name":"Card","currency":"USD","accountType":"CREDIT_CARD"}]"""
                    "/api/v1/valuations/latest" -> if (!auth || !scope) { status = 401; "[]" } else """[{"accountId":"cash","accountCurrency":"USD","cashBalance":123456789012345.678901,"totalValue":123456789012345.678901,"valueStatus":"COMPLETE","calculatedAt":"2026-11-01T12:00:00Z"},{"accountId":"inv","accountCurrency":"EUR","cashBalance":10.20,"totalValue":49.99,"valueStatus":"${if (incomplete) "PARTIAL_UNPRICED" else "COMPLETE"}","calculatedAt":"2026-11-01T12:00:00Z"}]"""
                    else -> { status = 404; "{}" }
                }
                return MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json")
                    .also { if (path == "/api/v1/auth/login" && status == 200) it.addHeader("Set-Cookie", "wf_session=secret; Path=/api; HttpOnly") }
                    .setBody(response)
            }
        }
        server.start(); url = server.url("/").toString()
    }
    @After fun stop() { server.shutdown() }
    private fun client() = WealthfolioClient.create(url, allowHttpForTests = true)
    @Test fun profilesAndAccountValuesUseAuthenticatedProfileScope() = runBlocking {
        assertEquals(listOf(RemoteProfile("p1", "Personal", true)), client().profiles("password"))
        val accounts = client().accounts("password", "p1", "profile-password")
        assertEquals(BigDecimal("123456789012345.678901"), accounts[0].value)
        assertEquals("现金余额", accounts[0].valueType)
        assertEquals(BigDecimal("49.99"), accounts[1].value)
        assertEquals("账户总值", accounts[1].valueType)
        assertNull(accounts[2].value)
        assertTrue(seen.contains("GET /api/v1/valuations/latest"))
        assertFalse(seen.any { it.contains("activities") })
    }
    @Test fun authenticationFailureIsNotEmptyPortfolio() = runBlocking {
        badPassword = true
        val error = try { client().profiles("wrong"); fail("expected failure"); null } catch (e: WealthfolioException) { e }
        assertEquals(WealthfolioException.Reason.AUTH, error!!.reason)
    }
    @Test fun incompleteValuationIsUnavailableRatherThanZero() = runBlocking {
        incomplete = true
        val account = client().accounts("password", "p1", null).single { it.id == "inv" }
        assertNull(account.value)
        assertEquals("PARTIAL_UNPRICED", account.status)
    }
    @Test fun rejectsCleartextAndCredentialsInUrl() {
        for (invalid in listOf("http://example.com", "https://user:secret@example.com")) {
            try { WealthfolioClient.create(invalid); fail("accepted $invalid") } catch (_: IllegalArgumentException) { }
        }
    }
}
