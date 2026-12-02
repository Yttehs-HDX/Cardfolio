package com.shettydev.cardfolio.wealthfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential

actual fun platformHttpClient(skipCertificateVerification: Boolean, allowHttpForTests: Boolean): HttpClient =
    HttpClient(Darwin) {
        engine {
            if (skipCertificateVerification) {
                handleChallenge { _, _, challenge, completion ->
                    if (challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust) {
                        val trust = challenge.protectionSpace.serverTrust
                        if (trust != null) {
                            completion(
                                NSURLSessionAuthChallengeUseCredential,
                                NSURLCredential.credentialForTrust(trust),
                            )
                        } else {
                            completion(NSURLSessionAuthChallengePerformDefaultHandling, null)
                        }
                    } else {
                        completion(NSURLSessionAuthChallengePerformDefaultHandling, null)
                    }
                }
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
