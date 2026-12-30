package de.vdrsuite.tv.core.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DeviceCredentialAndRedactorTest {

    @Test
    fun `device credential formats exact VDR-Suite-Device header and masks secret in toString`() {
        val secret = "SuperSecretToken_1234567890abcdef"
        val cred = DeviceCredential(
            serverBaseUrl = "https://vdr.local/vdr-suite",
            actorId = "actor-device-1",
            deviceId = "device-tv-1",
            credentialId = "cred-1",
            credentialSecret = secret,
        )

        assertTrue(cred.isWellFormed())
        assertEquals("VDR-Suite-Device cred-1.$secret", cred.toAuthorizationHeaderValue())
        assertFalse(cred.toAuthorizationHeaderValue().startsWith("Bearer "))
        assertFalse(cred.toString().contains(secret))
    }

    @Test
    fun `secret redactor strips all VDR-Suite auth, pairing, and media secrets`() {
        val sample = """
            Authorization: VDR-Suite-Device cred-1.verySecretValue123456
            X-VDR-Suite-Pairing-Token: pair_tok_987654321
            Cookie: vdr_suite_media=mg_0123456789abcdef0123456789abcdef.secret99; Path=/
            X-VDR-Suite-Media-Authorization: Bearer mg_secret_header_value
            {"credentialSecret":"json_secret_1234567890"}
        """.trimIndent()

        val redacted = SecretRedactor.redact(sample)
        assertFalse(redacted.contains("verySecretValue123456"))
        assertFalse(redacted.contains("pair_tok_987654321"))
        assertFalse(redacted.contains("secret99"))
        assertFalse(redacted.contains("mg_secret_header_value"))
        assertFalse(redacted.contains("json_secret_1234567890"))
        assertTrue(redacted.contains("[REDACTED]"))
    }
}
