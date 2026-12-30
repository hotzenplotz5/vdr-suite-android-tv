package de.vdrsuite.tv.core.domain.repository

import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.DiscoverySummary
import de.vdrsuite.tv.core.domain.model.PairingSession
import de.vdrsuite.tv.core.domain.model.PairingStatusUpdate
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.StoredDeviceSummary
import kotlinx.coroutines.flow.Flow

/**
 * Stores non-secret client configuration (HTTPS/LAN server base URL, selected backendId).
 * NEVER stores credentials, secrets, or pairing tokens.
 */
interface ServerConfigRepository {
    val serverBaseUrl: Flow<String?>
    suspend fun getServerBaseUrl(): String?
    suspend fun saveServerBaseUrl(baseUrl: ServerBaseUrl)
    suspend fun clearServerBaseUrl()
}

/**
 * Public-v1 Discovery & Device Authentication verification.
 */
interface PublicV1DiscoveryRepository {
    /** Anonymous GET /api/v1 + GET /api/v1/capabilities. */
    suspend fun discoverAnonymous(baseUrl: ServerBaseUrl): ApiResult<DiscoverySummary>

    /** Authenticated GET /api/v1 using the currently stored Device credential. */
    suspend fun verifyStoredDeviceAuth(baseUrl: ServerBaseUrl): ApiResult<DiscoverySummary>
}

/**
 * Public-v1 Device Pairing lifecycle (device-pairing.md).
 */
interface DevicePairingRepository {
    /** Checks that the hardware-backed DeviceVault can encrypt, persist, and read back data. */
    suspend fun preflightVault(): Result<Unit>

    /** Reads secret-free metadata of the stored credential (or null if unpaired). */
    suspend fun readStoredDeviceSummary(): Result<StoredDeviceSummary?>

    /** Clears locally stored Device credential (does not revoke on server). */
    suspend fun clearLocalCredential(): Result<Unit>

    /** Step 1: Anonymous POST /api/v1/device-pairings. */
    suspend fun startPairing(
        baseUrl: ServerBaseUrl,
        displayName: String,
        clientKind: String,
        appVersion: String,
    ): ApiResult<PairingSession>

    /** Step 2: Token-scoped GET /api/v1/device-pairings/{id} via X-VDR-Suite-Pairing-Token. */
    suspend fun pollPairingStatus(
        baseUrl: ServerBaseUrl,
        pairingRequestId: String,
        pairingToken: String,
    ): ApiResult<PairingStatusUpdate>

    /**
     * Step 4: One-time POST /api/v1/device-pairings/{id}/credential (no body, no blind retry!),
     * immediately persisted into the hardware-backed DeviceVault with mandatory readback verification.
     */
    suspend fun issueAndStoreCredential(
        baseUrl: ServerBaseUrl,
        pairingRequestId: String,
        pairingToken: String,
    ): ApiResult<StoredDeviceSummary>

    /**
     * Retries persisting an already-issued in-memory credential from the current session
     * if the initial vault write failed (never re-issues the one-time POST).
     */
    suspend fun retryStorePendingCredential(): Result<StoredDeviceSummary>

    /** Whether an unpersisted one-time credential is waiting in RAM for vault retry. */
    fun hasPendingUnpersistedCredential(): Boolean
}
