package de.vdrsuite.tv.core.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerBaseUrlValidatorTest {

    @Test
    fun `accepts valid https base URL with reverse-proxy prefix and trims trailing slash`() {
        val result = ServerBaseUrlValidator.validate(
            rawInput = "https://suite.example/vdr-suite/",
            allowLanHttp = false,
        )
        assertTrue(result is UrlValidationResult.Valid)
        val valid = (result as UrlValidationResult.Valid).baseUrl
        assertEquals("https://suite.example/vdr-suite", valid.normalizedUrl)
        assertFalse(valid.isCleartextLan)
    }

    @Test
    fun `rejects cleartext http in production mode even for RFC1918 LAN IP`() {
        val result = ServerBaseUrlValidator.validate(
            rawInput = "http://192.168.178.10:18080",
            allowLanHttp = false,
        )
        assertTrue(result is UrlValidationResult.Invalid)
    }

    @Test
    fun `accepts RFC1918 and dot-local http in dev mode with cleartext flag`() {
        val ipResult = ServerBaseUrlValidator.validate(
            rawInput = "http://192.168.178.10:18080/vdr-suite/",
            allowLanHttp = true,
        )
        assertTrue(ipResult is UrlValidationResult.Valid)
        val ipBase = (ipResult as UrlValidationResult.Valid).baseUrl
        assertEquals("http://192.168.178.10:18080/vdr-suite", ipBase.normalizedUrl)
        assertTrue(ipBase.isCleartextLan)

        val mdnsResult = ServerBaseUrlValidator.validate(
            rawInput = "http://yavdr.local:18080",
            allowLanHttp = true,
        )
        assertTrue(mdnsResult is UrlValidationResult.Valid)
        assertTrue((mdnsResult as UrlValidationResult.Valid).baseUrl.isCleartextLan)
    }

    @Test
    fun `rejects public internet http even in dev mode`() {
        val result = ServerBaseUrlValidator.validate(
            rawInput = "http://suite.example.org/vdr-suite",
            allowLanHttp = true,
        )
        assertTrue(result is UrlValidationResult.Invalid)
    }

    @Test
    fun `rejects embedded api v1 suffix, userinfo, query, and fragment`() {
        assertTrue(ServerBaseUrlValidator.validate("https://vdr.local/vdr-suite/api/v1", true) is UrlValidationResult.Invalid)
        assertTrue(ServerBaseUrlValidator.validate("https://user:pass@vdr.local", true) is UrlValidationResult.Invalid)
        assertTrue(ServerBaseUrlValidator.validate("https://vdr.local?token=1", true) is UrlValidationResult.Invalid)
        assertTrue(ServerBaseUrlValidator.validate("https://vdr.local#frag", true) is UrlValidationResult.Invalid)
    }
}
