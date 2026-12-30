package de.vdrsuite.tv.core.network.dto

import kotlinx.serialization.Serializable

/**
 * Closed input contract for `POST /api/v1/device-pairings` (max 2048 bytes, no unknown fields).
 */
@Serializable
data class DevicePairingCreateInputDto(
    val displayName: String,
    val clientKind: String,
    val appVersion: String? = null,
)

@Serializable
data class DevicePairingClientMetadataDto(
    val displayName: String,
    val clientKind: String,
    val appVersion: String = "",
)

@Serializable
data class DevicePairingLinksDto(
    val self: String,
)

@Serializable
data class DevicePairingCreatedDto(
    val pairingRequestId: String,
    val userCode: String,
    val pairingToken: String,
    val status: String,
    val expiresAt: String,
    val pollIntervalSeconds: Int,
    val client: DevicePairingClientMetadataDto,
    val links: DevicePairingLinksDto,
)

@Serializable
data class DevicePairingStatusDto(
    val pairingRequestId: String,
    val status: String,
    val expiresAt: String,
    val pollIntervalSeconds: Int,
    val client: DevicePairingClientMetadataDto,
    val links: DevicePairingLinksDto,
)

/**
 * One-time issuance response from `POST /api/v1/device-pairings/{id}/credential`.
 * `toString()` masks `credentialSecret`.
 */
@Serializable
data class DeviceCredentialIssuedDto(
    val actorId: String,
    val deviceId: String,
    val credentialId: String,
    val credentialSecret: String,
) {
    override fun toString(): String =
        "DeviceCredentialIssuedDto(actorId=$actorId, deviceId=$deviceId, credentialId=$credentialId, credentialSecret=***)"
}
