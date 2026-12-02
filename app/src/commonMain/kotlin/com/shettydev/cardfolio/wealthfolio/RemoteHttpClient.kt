package com.shettydev.cardfolio.wealthfolio

import io.ktor.client.HttpClient

expect fun platformHttpClient(skipCertificateVerification: Boolean, allowHttpForTests: Boolean): HttpClient
