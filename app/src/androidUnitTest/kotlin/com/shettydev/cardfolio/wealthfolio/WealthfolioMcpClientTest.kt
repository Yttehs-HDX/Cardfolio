package com.shettydev.cardfolio.wealthfolio

import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test


class WealthfolioMcpClientTest {
    private lateinit var server: MockWebServer
    private val called = mutableListOf<String>()
    var failAuth = false
    var failTool = false
    var creditAmount = "-200"
    var investmentCash = true
    var contradictoryCount = false
    @Before fun setup() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (failAuth) return MockResponse().setResponseCode(401)
                assertEquals("Bearer test-token", request.getHeader("Authorization"))
                assertEquals("profile-1", request.getHeader("X-WF-Profile-Id"))
                if (request.method == "DELETE") { called += "close"; return MockResponse().setResponseCode(200) }
                val json = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                val method = json.getValue("method").jsonPrimitive.content
                val result = if (method == "initialize") {
                    called += "initialize"
                    """{"serverInfo":{"name":"wealthfolio","version":"3.12.0"}}"""
                } else {
                    assertEquals("session-1", request.getHeader("mcp-session-id"))
                    val name = json.getValue("params").jsonObject.getValue("name").jsonPrimitive.content; called += name
                    if (failTool) """{"content":[{"type":"text","text":"backend unavailable"}],"isError":true}""" else when (name) {
                        "get_accounts" -> """{"structuredContent":{"accounts":[{"id":"a","name":"Cash","currency":"USD","accountType":"CASH"},{"id":"b","name":"Broker","currency":"EUR","accountType":"SECURITIES"},{"id":"c","name":"Card","currency":"USD","accountType":"CREDIT_CARD"}],"truncated":${!contradictoryCount},"originalCount":51},"isError":false}"""
                        "get_cash_balances" -> """{"structuredContent":{"accounts":[{"accountId":"a","balances":[{"currency":"USD","amount":123456789012345.678901},{"currency":"EUR","amount":99}]},{"accountId":"b","balances":${if (investmentCash) """[{"currency":"EUR","amount":3.50}]""" else "[]"}},{"accountId":"c","balances":[{"currency":"USD","amount":$creditAmount}]}]},"isError":false}"""
                        else -> error("Unexpected tool")
                    }
                }
                val response = """{"jsonrpc":"2.0","id":${json.getValue("id")},"result":$result}"""
                return MockResponse().setHeader("Content-Type", "text/event-stream").setHeader("Mcp-Session-Id", "session-1").setBody("event: message\ndata: $response\n\n")
            }
        }
        server.start()
    }
    @After fun stop() = server.shutdown()
    @Test fun scopeSessionAndNativeCurrencyCashArePreserved() = runBlocking {
        val result = WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true).accounts()
        assertEquals("3.12.0", result.serverVersion)
        assertTrue(result.truncated)
        assertEquals(51, result.originalCount)
        assertEquals("123456789012345.678901".toBigDecimal(), result.accounts[0].value)
        assertEquals("原币现金余额", result.accounts[0].valueType)
        assertEquals("3.50".toBigDecimal(), result.accounts[1].value)
        assertEquals("原币现金余额", result.accounts[1].valueType)
        assertNull(result.accounts[2].value)
        assertEquals("当前欠款", result.accounts[2].valueType)
        assertEquals(listOf("initialize", "get_accounts", "get_cash_balances", "close"), called)
    }
    @Test fun rejectedTokenDoesNotReturnEmptyAccounts() = runBlocking {
        failAuth = true
        try { WealthfolioMcpClient(server.url("/").toString(), "profile-1", "bad", allowHttpForTests = true).accounts(); fail() }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.AUTH, e.reason) }
    }
    @Test fun inconsistentAccountCountCannotBeTreatedAsComplete() = runBlocking {
        contradictoryCount = true
        try { WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true).accounts(); fail() }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.PARSE, e.reason) }
    }
    @Test fun investmentWithoutCashDoesNotInventMarketValue() = runBlocking {
        investmentCash = false
        val account = WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true).accounts().accounts[1]
        assertNull(account.value)
        assertEquals("资产市值", account.valueType)
    }
    @Test fun creditAmountsAreNotInterpretedWithoutSignContract() = runBlocking {
        for (value in listOf("-200", "200", "0", "-0.01")) {
            creditAmount = value
            val account = WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true).accounts().accounts[2]
            assertNull(account.value)
            assertEquals("当前欠款", account.valueType)
        }
    }
    @Test fun wrongProfileIsNotRetriedWithoutProfileHeader() = runBlocking {
        val headers = mutableListOf<String?>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                headers += request.getHeader("X-WF-Profile-Id")
                return MockResponse().setResponseCode(403)
            }
        }
        try { WealthfolioMcpClient(server.url("/").toString(), "wrong-profile", "test-token", allowHttpForTests = true).accounts(); fail() }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.AUTH, e.reason) }
        assertEquals(listOf("wrong-profile"), headers)
    }
    @Test fun timeoutIsReportedAsTimeout() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
        }
        try {
            WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true, readTimeoutMillis = 100).accounts()
            fail("expected timeout")
        } catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.TIMEOUT, e.reason) }
    }
    @Test fun cancellingRefreshStopsAnUnresponsiveMcpRequest() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "DELETE") return MockResponse().setResponseCode(200)
                val json = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                if (json.getValue("method").jsonPrimitive.content == "initialize") return MockResponse().setHeader("Mcp-Session-Id", "session")
                    .setBody("""{"jsonrpc":"2.0","id":${json.getValue("id")},"result":{"serverInfo":{"version":"3.12.0"}}}""")
                return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
            }
        }
        val job = launch(Dispatchers.IO) {
            WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true).accounts()
        }
        assertNotNull(server.takeRequest(3, java.util.concurrent.TimeUnit.SECONDS))
        assertNotNull(server.takeRequest(3, java.util.concurrent.TimeUnit.SECONDS))
        job.cancel()
        withTimeout(3000) { job.join() }
        assertTrue(job.isCancelled)
    }
    @Test fun toolFailureIsNotReportedAsAuthenticationFailure() = runBlocking {
        failTool = true
        try { WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true).accounts(); fail() }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.REMOTE, e.reason) }
    }
    @Test fun profileHeaderKeepsIdenticalAccountIdsSeparate() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val profile = request.getHeader("X-WF-Profile-Id")
                assertTrue(profile == "profile-1" || profile == "profile-2")
                if (request.method == "DELETE") return MockResponse().setResponseCode(200)
                val json = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                val result = if (json.getValue("method").jsonPrimitive.content == "initialize") {
                    """{"serverInfo":{"version":"3.12.0"}}"""
                } else when (json.getValue("params").jsonObject.getValue("name").jsonPrimitive.content) {
                    "get_accounts" -> """{"structuredContent":{"accounts":[{"id":"same","name":"Cash","currency":"USD","accountType":"CASH"}]}}"""
                    "get_cash_balances" -> """{"structuredContent":{"accounts":[{"accountId":"same","balances":[{"currency":"USD","amount":${if (profile == "profile-1") 10 else 20}}]}]}}"""
                    else -> error("Unexpected tool")
                }
                return MockResponse().setHeader("Mcp-Session-Id", "session").setBody("""{"jsonrpc":"2.0","id":${json.getValue("id")},"result":$result}""")
            }
        }
        val one = WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true).accounts()
        val two = WealthfolioMcpClient(server.url("/").toString(), "profile-2", "test-token", allowHttpForTests = true).accounts()
        assertEquals("10".toBigDecimal(), one.accounts.single().value)
        assertEquals("20".toBigDecimal(), two.accounts.single().value)
    }
}
