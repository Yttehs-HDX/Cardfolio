package com.shettydev.cardfolio.wealthfolio

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

actual fun platformHttpClient(skipCertificateVerification: Boolean, allowHttpForTests: Boolean): HttpClient =
    HttpClient(OkHttp) {
        engine {
            if (skipCertificateVerification) {
                val trust = object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                }
                val sslContext = SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf<TrustManager>(trust), SecureRandom())
                }
                config { sslSocketFactory(sslContext.socketFactory, trust) }
            }
        }
    }.apply {
        plugin(HttpSend).intercept { request ->
            val url = request.url.build()
            if (url.protocol == URLProtocol.HTTP && (!allowHttpForTests || !isLoopback(url))) {
                throw IllegalArgumentException("Remote HTTP is only allowed for loopback tests")
            }
            execute(request)
        }
    }

private fun isLoopback(url: Url): Boolean =
    url.host.equals("localhost", ignoreCase = true) || url.host == "127.0.0.1" || url.host == "::1"
