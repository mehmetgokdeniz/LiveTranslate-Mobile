package com.livetranslate.mobile.domain.policy

import java.net.URI

sealed interface UrlValidationResult {
    data class Valid(
        val streamWsUrl: String,
        val healthHttpUrl: String,
        val isPrivateCleartext: Boolean,
    ) : UrlValidationResult

    data class Invalid(val errorCode: String, val reason: String) : UrlValidationResult
}

/**
 * Validates Self-Hosted server URLs (docs/01_PRD.md Sec. 4 Mod. 1 & docs/ERROR_CATALOG.md).
 */
object CustomServerUrlValidator {
    private const val ERROR_CODE: String = "SELF_HOSTED_URL_INVALID"
    private const val MAX_PORT: Int = 65_535

    fun validate(
        rawInput: String,
        allowPrivateCleartext: Boolean,
    ): UrlValidationResult {
        val trimmed = rawInput.trim()
        val uri = if (trimmed.isEmpty()) null else runCatching { URI(trimmed) }.getOrNull()
        return if (uri == null) {
            UrlValidationResult.Invalid(ERROR_CODE, "Enter a valid wss:// or private LAN ws:// URL.")
        } else {
            validateParsedUri(uri, allowPrivateCleartext)
        }
    }

    private fun validateParsedUri(
        uri: URI,
        allowPrivateCleartext: Boolean,
    ): UrlValidationResult {
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val isWsScheme = scheme == "wss" || scheme == "ws"
        val isValidPort = uri.port in -1..MAX_PORT
        val cleartextAllowed = scheme != "ws" || (allowPrivateCleartext && isPrivateOrTailscaleHost(host))

        return when {
            host.isEmpty() || !isWsScheme ->
                UrlValidationResult.Invalid(ERROR_CODE, "Use wss:// (or local LAN ws://) with a valid host.")

            !isValidPort ->
                UrlValidationResult.Invalid(ERROR_CODE, "Port out of valid range.")

            !cleartextAllowed ->
                UrlValidationResult.Invalid(
                    ERROR_CODE,
                    "Cleartext ws:// is permitted only for private LAN/Tailscale hosts when enabled.",
                )

            else -> buildValidResult(scheme, host, uri.port, uri.path)
        }
    }

    private fun buildValidResult(
        scheme: String,
        host: String,
        port: Int,
        rawPath: String?,
    ): UrlValidationResult.Valid {
        val authority = if (port > 0) "$host:$port" else host
        val path = rawPath?.takeIf { it.isNotBlank() && it != "/" } ?: "/v1/stream"
        val httpScheme = if (scheme == "wss") "https" else "http"
        return UrlValidationResult.Valid(
            streamWsUrl = "$scheme://$authority$path",
            healthHttpUrl = "$httpScheme://$authority/health",
            isPrivateCleartext = scheme == "ws",
        )
    }

    internal fun isPrivateOrTailscaleHost(host: String): Boolean {
        val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1"
        val octets = host.split(".").mapNotNull { it.toIntOrNull() }
        val isValidIpv4 = octets.size == 4 && octets.all { it in 0..255 }
        return isLoopback || (isValidIpv4 && isPrivateIpv4(octets[0], octets[1]))
    }

    private fun isPrivateIpv4(
        a: Int,
        b: Int,
    ): Boolean =
        a == 10 ||
            a == 127 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 100 && b in 64..127)
}
