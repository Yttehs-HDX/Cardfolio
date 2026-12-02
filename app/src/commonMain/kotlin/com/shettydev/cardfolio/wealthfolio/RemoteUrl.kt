package com.shettydev.cardfolio.wealthfolio

import com.shettydev.cardfolio.CardfolioResources
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.appendPathSegments

internal fun validatedRemoteUrl(input: String, allowHttpForTests: Boolean): URLBuilder {
    val trimmed = input.trim()
    if (trimmed.isEmpty() || !Regex("^[A-Za-z][A-Za-z0-9+.-]*://").containsMatchIn(trimmed) || '#' in trimmed) {
        throw RemoteInputException(CardfolioResources.string.remote_error_server_url)
    }
    val parsed = try {
        URLBuilder(trimmed).apply { build() }
    } catch (_: Exception) {
        throw RemoteInputException(CardfolioResources.string.remote_error_server_url)
    }
    if (parsed.host.isBlank() || parsed.host.any { it.isWhitespace() || it.isISOControl() || it in "\\/@?#" } ||
        parsed.protocolOrNull == null || parsed.encodedUser != null || parsed.encodedPassword != null ||
        parsed.trailingQuery || !parsed.encodedParameters.isEmpty() || parsed.encodedFragment.isNotEmpty()
    ) {
        throw RemoteInputException(CardfolioResources.string.remote_error_https)
    }
    val secure = parsed.protocol == URLProtocol.HTTPS ||
        (allowHttpForTests && parsed.protocol == URLProtocol.HTTP && parsed.host.lowercase() in setOf("127.0.0.1", "localhost"))
    if (!secure) throw RemoteInputException(CardfolioResources.string.remote_error_https)
    return parsed
}

internal fun URLBuilder.restBaseUrl(): URLBuilder = apply {
    val lastPath = encodedPathSegments.indexOfLast { it.isNotEmpty() }
    if (lastPath >= 0 && pathSegments[lastPath] == "mcp") {
        encodedPathSegments = encodedPathSegments.take(lastPath).ifEmpty { listOf("") }
    }
}

internal fun URLBuilder.mcpEndpointUrl(): URLBuilder = apply {
    if (encodedPathSegments.lastOrNull { it.isNotEmpty() } != "mcp") appendPathSegments("mcp")
}
