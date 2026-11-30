package com.livetranslate.mobile.domain.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CustomServerUrlValidatorTest {
    @Test
    fun `accepts public wss URL and appends default stream path`() {
        val result = CustomServerUrlValidator.validate("wss://my-gpu.ts.net", allowPrivateCleartext = false)
        assertTrue(result is UrlValidationResult.Valid)
        val valid = result as UrlValidationResult.Valid
        assertEquals("wss://my-gpu.ts.net/v1/stream", valid.streamWsUrl)
        assertEquals("https://my-gpu.ts.net/health", valid.healthHttpUrl)
        assertFalse(valid.isPrivateCleartext)
    }

    @Test
    fun `rejects public cleartext ws even when private cleartext toggle is true`() {
        val result = CustomServerUrlValidator.validate("ws://api.public-example.com/v1/stream", true)
        assertTrue(result is UrlValidationResult.Invalid)
        assertEquals("SELF_HOSTED_URL_INVALID", (result as UrlValidationResult.Invalid).errorCode)
    }

    @Test
    fun `allows private RFC1918 and Tailscale ws only when explicitly acknowledged`() {
        val denied = CustomServerUrlValidator.validate("ws://100.64.1.5:8001", allowPrivateCleartext = false)
        assertTrue(denied is UrlValidationResult.Invalid)

        for (host in listOf(
            "10.0.0.5:8001",
            "172.16.4.2:8001",
            "192.168.1.42:8001",
            "100.64.1.5:8001",
            "127.0.0.1:8001",
        )) {
            val allowed = CustomServerUrlValidator.validate("ws://$host", allowPrivateCleartext = true)
            assertTrue(allowed is UrlValidationResult.Valid, "Expected valid for $host")
            val valid = allowed as UrlValidationResult.Valid
            assertTrue(valid.isPrivateCleartext)
            assertEquals("http://$host/health", valid.healthHttpUrl)
        }
    }

    @Test
    fun `rejects empty or non-websocket schemes`() {
        assertTrue(CustomServerUrlValidator.validate("", true) is UrlValidationResult.Invalid)
        assertTrue(CustomServerUrlValidator.validate("https://example.com", true) is UrlValidationResult.Invalid)
        assertTrue(CustomServerUrlValidator.validate("not a url", true) is UrlValidationResult.Invalid)
    }
}
