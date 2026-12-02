package com.shettydev.cardfolio.wealthfolio

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockWebServer
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test


class WealthfolioClientTest {
    private lateinit var server: MockWebServer
    private lateinit var url: String
    private var badPassword = false
    private var incomplete = false
    private var wrongProfile = false
    private var locked = false
    private var wrongCurrency = false
    private var manyAccounts = false
    private var omitSecuritiesValuation = false
    private var missingLock = false
    private var duplicateAccounts = false
    private var passwordEnabled = true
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
                    "/api/v1/auth/status" -> """{"requiresPassword":$passwordEnabled,"oidcEnabled":${!passwordEnabled}}"""
                    "/api/v1/auth/login" -> if (badPassword) { status = 401; "{}" } else {
                        assertTrue(request.contains("password")); """{"authenticated":true,"expiresIn":3600}"""
                    }
                    "/api/v1/profiles/get_profile_state" -> if (!auth) { status = 401; "{}" } else if (missingLock) """{"profiles":[{"id":"p1","name":"Personal"}],"session":null}""" else """{"profiles":[{"id":"p1","name":"Personal","lockEnabled":true}],"session":null}"""
                    "/api/v1/profiles/unlock_profile" -> when {
                        !auth || !request.contains("p1") -> { status = 401; "{}" }
                        locked -> { status = 423; "{}" }
                        wrongProfile -> """{"profileId":"p2","scopeId":"scope-id"}"""
                        else -> """{"profileId":"p1","scopeId":"scope-id"}"""
                    }
                    "/api/v1/accounts" -> if (!auth || !scope) { status = 401; "[]" } else if (manyAccounts) {
                        (1..120).joinToString(prefix = "[", postfix = "]") { """{"id":"a$it","name":"Account $it","currency":"USD","accountType":"CASH"}""" }
                    } else if (duplicateAccounts) """[{"id":"same","name":"One","currency":"USD","accountType":"CASH"},{"id":"same","name":"Two","currency":"EUR","accountType":"CASH"}]""" else """[{"id":"cash","name":"Cash","currency":"USD","accountType":"CASH"},{"id":"inv","name":"Shares","currency":"EUR","accountType":"SECURITIES"},{"id":"card","name":"Card","currency":"USD","accountType":"CREDIT_CARD"}]"""
                    "/api/v1/valuations/latest" -> if (!auth || !scope) { status = 401; "[]" } else if (omitSecuritiesValuation) """[{"accountId":"cash","accountCurrency":"USD","cashBalance":123456789012345.678901,"investmentMarketValue":0,"totalValue":123456789012345.678901,"valueStatus":"complete","calculatedAt":"2026-11-01T12:00:00Z"}]""" else """[{"accountId":"cash","accountCurrency":"USD","cashBalance":123456789012345.678901,"investmentMarketValue":0,"totalValue":123456789012345.678901,"valueStatus":"complete","calculatedAt":"2026-11-01T12:00:00Z"},{"accountId":"inv","accountCurrency":"${if (wrongCurrency) "USD" else "EUR"}","cashBalance":10.20,"investmentMarketValue":39.79,"totalValue":49.99,"valueStatus":"${if (incomplete) "partialUnpriced" else "complete"}","calculatedAt":"2026-11-01T12:00:00Z"}]"""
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
        assertEquals("123456789012345.678901".toBigDecimal(), accounts[0].value)
        assertEquals("现金余额", accounts[0].valueType)
        assertEquals("49.99".toBigDecimal(), accounts[1].value)
        assertEquals("资产总值（含现金）", accounts[1].valueType)
        // A credit card has no valuation row and is not zero, so it stays unknown.
        assertNull(accounts[2].value)
        assertEquals(listOf(
            "GET /api/v1/auth/status", "POST /api/v1/auth/login", "POST /api/v1/profiles/get_profile_state",
            "GET /api/v1/auth/status", "POST /api/v1/auth/login", "POST /api/v1/profiles/unlock_profile",
            "GET /api/v1/accounts", "GET /api/v1/valuations/latest"
        ), seen)
    }
    @Test fun authenticationFailureIsNotEmptyPortfolio() = runBlocking {
        badPassword = true
        val error = try { client().profiles("wrong"); fail("expected failure"); null } catch (e: WealthfolioException) { e }
        assertEquals(WealthfolioException.Reason.AUTH, error!!.reason)
    }
    @Test fun oidcOnlyServerIsReportedWithoutDisablingAuthentication() = runBlocking {
        passwordEnabled = false
        try { client().profiles("password"); fail("expected failure") }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.PASSWORD_AUTH_UNAVAILABLE, e.reason) }
        assertFalse(seen.contains("POST /api/v1/auth/login"))
    }
    @Test fun duplicateAccountIdsAreRejected() = runBlocking {
        duplicateAccounts = true
        try { client().accounts("password", "p1", null); fail("expected failure") }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.PARSE, e.reason) }
    }
    @Test fun profileLockStateMustBePresent() = runBlocking {
        missingLock = true
        try { client().profiles("password"); fail("expected failure") }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.PARSE, e.reason) }
    }
    @Test fun incompleteValuationIsUnavailableRatherThanZero() = runBlocking {
        incomplete = true
        val account = client().accounts("password", "p1", null).single { it.id == "inv" }
        assertNull(account.value)
        assertEquals("partialUnpriced", account.status)
    }
    @Test fun mismatchedProfileDoesNotReadDefaultAccounts() = runBlocking {
        wrongProfile = true
        try { client().accounts("password", "p1", null); fail("expected failure") }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.PROFILE_MISMATCH, e.reason) }
        assertFalse(seen.any { it == "GET /api/v1/accounts" })
    }
    @Test fun lockedProfileIsDistinctFromAnEmptyPortfolio() = runBlocking {
        locked = true
        try { client().accounts("password", "p1", "wrong-proof"); fail("expected failure") }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.PROFILE_LOCKED, e.reason) }
        assertFalse(seen.any { it == "GET /api/v1/accounts" })
    }
    @Test fun foreignCurrencyValuationIsUnavailable() = runBlocking {
        wrongCurrency = true
        val account = client().accounts("password", "p1", null).single { it.id == "inv" }
        assertNull(account.value)
        assertEquals("资产总值（含现金）", account.valueType)
    }
    @Test fun securitiesWithoutAnyValuationRowIsZeroButACreditCardIsNot() = runBlocking {
        omitSecuritiesValuation = true
        val accounts = client().accounts("password", "p1", null)
        // Upstream omits the row entirely when a securities account holds nothing: there is no
        // position to price, so the account really is worth zero (HSBC's HKD account).
        assertEquals(BigDecimal.ZERO, accounts.single { it.id == "inv" }.value)
        // A credit card is a liability, not a security, and no row means no data rather than zero.
        assertNull(accounts.single { it.id == "card" }.value)
    }

    @Test fun accountEnumerationDoesNotTruncateAtFifty() = runBlocking {
        manyAccounts = true
        assertEquals(120, client().accounts("password", "p1", null).size)
    }
    @Test fun concurrentProfilesKeepCookiesAndScopesIsolated() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path
                val cookie = request.getHeader("Cookie").orEmpty()
                val scope = request.getHeader("x-wf-profile-scope").orEmpty()
                val body = request.body.readUtf8()
                var responseCode = 200
                var setCookie: String? = null
                val result = when (path) {
                    "/api/v1/auth/status" -> """{"requiresPassword":true,"oidcEnabled":false}"""
                    "/api/v1/auth/login" -> {
                        val password = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject.getValue("password").jsonPrimitive.content
                        setCookie = "wf_session=$password; Path=/api; HttpOnly"
                        """{"authenticated":true,"expiresIn":3600}"""
                    }
                    "/api/v1/profiles/unlock_profile" -> {
                        val profile = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject.getValue("profileId").jsonPrimitive.content
                        if (!cookie.contains("wf_session=$profile")) { responseCode = 403; "{}" }
                        else """{"profileId":"$profile","scopeId":"scope-$profile"}"""
                    }
                    "/api/v1/accounts" -> when {
                        cookie.contains("wf_session=pA") && scope == "scope-pA" -> """[{"id":"same","name":"A","currency":"USD","accountType":"CASH"}]"""
                        cookie.contains("wf_session=pB") && scope == "scope-pB" -> """[{"id":"same","name":"B","currency":"USD","accountType":"CASH"}]"""
                        else -> { responseCode = 403; "[]" }
                    }
                    "/api/v1/valuations/latest" -> when {
                        cookie.contains("wf_session=pA") && scope == "scope-pA" -> """[{"accountId":"same","accountCurrency":"USD","cashBalance":1.10,"valueStatus":"complete","calculatedAt":"2026-11-01T12:00:00Z"}]"""
                        cookie.contains("wf_session=pB") && scope == "scope-pB" -> """[{"accountId":"same","accountCurrency":"USD","cashBalance":2.20,"valueStatus":"complete","calculatedAt":"2026-11-01T12:00:00Z"}]"""
                        else -> { responseCode = 403; "[]" }
                    }
                    else -> { responseCode = 404; "{}" }
                }
                return MockResponse().setResponseCode(responseCode).setHeader("Content-Type", "application/json")
                    .also { cookieValue -> setCookie?.let { cookieValue.addHeader("Set-Cookie", it) } }.setBody(result)
            }
        }
        val a = async(Dispatchers.IO) { client().accounts("pA", "pA", null).single() }
        val b = async(Dispatchers.IO) { client().accounts("pB", "pB", null).single() }
        assertEquals("1.10".toBigDecimal(), a.await().value)
        assertEquals("2.20".toBigDecimal(), b.await().value)
    }
    @Test fun mcpEndpointUrlsPreserveServerPathPrefix() = runBlocking {
        val paths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                paths += path
                val endpoint = path.removePrefix("/proxy")
                val body = when (endpoint) {
                    "/api/v1/auth/status" -> """{"requiresPassword":true,"oidcEnabled":false}"""
                    "/api/v1/auth/login" -> """{"authenticated":true}"""
                    "/api/v1/profiles/get_profile_state" -> """{"profiles":[{"id":"p","name":"Test","lockEnabled":false}]}"""
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setResponseCode(200).addHeader("Set-Cookie", "wf_session=synthetic; Path=/; HttpOnly").setBody(body)
            }
        }
        for ((input, prefix) in listOf("/proxy/mcp" to "/proxy", "/proxy/mcp/" to "/proxy", "/mcp" to "", "/mcp/" to "")) {
            paths.clear()
            val result = WealthfolioClient.create(server.url(input).toString(), allowHttpForTests = true).profiles("password")
            assertEquals("p", result.single().id)
            assertEquals(listOf("$prefix/api/v1/auth/status", "$prefix/api/v1/auth/login", "$prefix/api/v1/profiles/get_profile_state"), paths)
        }
    }
    @Test fun cancellationStopsAnUnresponsiveRestRequest() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = if (request.path == "/api/v1/auth/status") {
                MockResponse().setBody("""{"requiresPassword":true,"oidcEnabled":false}""")
            } else MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
        }
        val job = launch(Dispatchers.IO) { client().profiles("password") }
        assertNotNull(server.takeRequest(3, java.util.concurrent.TimeUnit.SECONDS))
        assertNotNull(server.takeRequest(3, java.util.concurrent.TimeUnit.SECONDS))
        job.cancel()
        withTimeout(3000) { job.join() }
        assertTrue(job.isCancelled)
    }
    @Test fun unresponsiveRestRequestIsReportedAsTimeout() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
        }
        try {
            WealthfolioClient.create(url, allowHttpForTests = true, readTimeoutMillis = 100).profiles("password")
            fail("expected timeout")
        } catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.TIMEOUT, e.reason) }
    }
    @Test fun responseLargerThanLimitIsRejected() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("x".repeat(2_000_001))
        }
        try { client().profiles("password"); fail("expected failure") }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.PARSE, e.reason) }
    }
    @Test fun rejectsCleartextAndCredentialsInUrl() {
        for (invalid in listOf("http://example.com", "https://user:secret@example.com")) {
            try { WealthfolioClient.create(invalid); fail("accepted $invalid") } catch (_: IllegalArgumentException) { }
        }
    }
}
