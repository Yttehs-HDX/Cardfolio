package com.cardfolio.app.wealthfolio

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

class WealthfolioMcpClientTest {
    private lateinit var server: MockWebServer
    private val called = mutableListOf<String>()
    var failAuth = false
    var failTool = false
    @Before fun setup() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (failAuth) return MockResponse().setResponseCode(401)
                assertEquals("Bearer test-token", request.getHeader("Authorization"))
                assertEquals("profile-1", request.getHeader("X-WF-Profile-Id"))
                if (request.method == "DELETE") { called += "close"; return MockResponse().setResponseCode(200) }
                val json = JsonParser.parseString(request.body.readUtf8()).asJsonObject
                val method = json.get("method").asString
                val result = if (method == "initialize") {
                    called += "initialize"
                    """{"serverInfo":{"name":"wealthfolio","version":"3.12.0"}}"""
                } else {
                    assertEquals("session-1", request.getHeader("mcp-session-id"))
                    val name = json.getAsJsonObject("params").get("name").asString; called += name
                    if (failTool) """{"content":[{"type":"text","text":"backend unavailable"}],"isError":true}""" else when (name) {
                        "get_accounts" -> """{"structuredContent":{"accounts":[{"id":"a","name":"Cash","currency":"USD","accountType":"CASH"},{"id":"b","name":"Broker","currency":"EUR","accountType":"SECURITIES"}],"truncated":true},"isError":false}"""
                        "get_cash_balances" -> """{"structuredContent":{"accounts":[{"accountId":"a","balances":[{"currency":"USD","amount":123456789012345.678901},{"currency":"EUR","amount":99}]},{"accountId":"b","balances":[]}]},"isError":false}"""
                        else -> error("Unexpected tool")
                    }
                }
                val response = """{"jsonrpc":"2.0","id":${json.get("id")},"result":$result}"""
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
        assertEquals(BigDecimal("123456789012345.678901"), result.accounts[0].value)
        assertEquals("现金余额", result.accounts[0].valueType)
        assertNull(result.accounts[1].value)
        assertEquals(listOf("initialize", "get_accounts", "get_cash_balances", "close"), called)
    }
    @Test fun rejectedTokenDoesNotReturnEmptyAccounts() = runBlocking {
        failAuth = true
        try { WealthfolioMcpClient(server.url("/").toString(), "profile-1", "bad", allowHttpForTests = true).accounts(); fail() }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.AUTH, e.reason) }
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
    @Test fun toolFailureIsNotReportedAsAuthenticationFailure() = runBlocking {
        failTool = true
        try { WealthfolioMcpClient(server.url("/").toString(), "profile-1", "test-token", allowHttpForTests = true).accounts(); fail() }
        catch (e: WealthfolioException) { assertEquals(WealthfolioException.Reason.REMOTE, e.reason) }
    }
}
