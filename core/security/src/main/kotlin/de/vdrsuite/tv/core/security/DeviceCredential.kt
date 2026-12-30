package de.vdrsuite.tv.core.security

import de.vdrsuite.tv.core.domain.model.StoredDeviceSummary
import kotlinx.serialization.Serializable

/**
 * Persisted Device identity & secret inside the encrypted Android Keystore vault.
 * `toString()` intentionally masks `credentialSecret` so secrets can never accidentally enter logs.
 */
@Serializable
data class DeviceCredential(
    val serverBaseUrl: String,
    val actorId: String,
    val deviceId: String,
    val credentialId: String,
    val credentialSecret: String,
) {
    fun toAuthorizationHeaderValue(): String = "VDR-Suite-Device $credentialId.$credentialSecret"

    fun toSecretFreeSummary(): StoredDeviceSummary = StoredDeviceSummary(
        serverBaseUrl = serverBaseUrl,
        actorId = actorId,
        deviceId = deviceId,
        credentialId = credentialId,
    )

    fun isWellFormed(): Boolean =
        serverBaseUrl.isNotBlank() &&
            actorId.isNotBlank() &&
            deviceId.isNotBlank() &&
            CREDENTIAL_ID_REGEX.matches(credentialId) &&
            CREDENTIAL_SECRET_REGEX.matches(credentialSecret)

    override fun toString(): String =
        "DeviceCredential(serverBaseUrl=$serverBaseUrl, actorId=$actorId, deviceId=$deviceId, credentialId=$credentialId, credentialSecret=***)"

    companion object {
        private val CREDENTIAL_ID_REGEX = Regex("""^[A-Za-z0-9._-]{1,128}$""")
        private val CREDENTIAL_SECRET_REGEX = Regex("""^[A-Za-z0-9._~-]{16,512}$""")
    }
}
