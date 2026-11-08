package com.cardfolio.app.fx

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

/** Fetches ECB reference rates from Frankfurter; only the base currency code is sent. */
internal class FrankfurterClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .build(),
    private val endpoint: String = "https://api.frankfurter.dev/v1/latest?base=EUR"
) {
    suspend fun fetch(now: Long): FxRates = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(endpoint.toHttpUrl()).header("Accept", "application/json").get().build()
        http.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "汇率服务不可用" }
            val body = response.body ?: error("汇率响应为空")
            require(body.contentLength() <= MAX_BYTES) { "汇率响应过大" }
            val source = body.source()
            val buffer = Buffer()
            while (buffer.size <= MAX_BYTES && source.read(buffer, MAX_BYTES + 1 - buffer.size) != -1L) Unit
            require(buffer.size <= MAX_BYTES) { "汇率响应过大" }
            val root = JsonParser.parseString(buffer.readUtf8()).asJsonObject
            require(root.get("base")?.asString == "EUR") { "汇率基准不受支持" }
            val values = linkedMapOf<String, BigDecimal>()
            root.getAsJsonObject("rates").entrySet().forEach { (code, value) ->
                val rate = value.asBigDecimal
                require(code.matches(Regex("[A-Z]{3}")) && rate.signum() > 0) { "汇率数据无效" }
                values[code] = rate
            }
            require(values.isNotEmpty()) { "汇率数据为空" }
            values["EUR"] = BigDecimal.ONE
            FxRates(values, now)
        }
    }

    private companion object {
        const val MAX_BYTES = 1L * 1024 * 1024
    }
}
