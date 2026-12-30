package de.vdrsuite.tv.core.domain.model

/**
 * Result of anonymous or authenticated GET /api/v1 + GET /api/v1/capabilities.
 * Note: advertised capabilities describe server availability, NEVER actor permissions/grants.
 */
data class DiscoverySummary(
    val apiVersion: String,
    val serverVersion: String,
    val supportedApiMajors: List<String>,
    val authenticated: Boolean,
    val capabilities: List<ServerCapability>,
) {
    val availableCapabilityCount: Int
        get() = capabilities.count { it.available }
}

data class ServerCapability(
    val id: String,
    val version: Int,
    val available: Boolean,
)

/**
 * Secret-free metadata of a stored Device Credential for UI display & diagnostics.
 */
data class StoredDeviceSummary(
    val serverBaseUrl: String,
    val actorId: String,
    val deviceId: String,
    val credentialId: String,
)

/**
 * Active short-lived pairing session held strictly in memory (never persisted or logged).
 */
data class PairingSession(
    val serverBaseUrl: String,
    val pairingRequestId: String,
    val userCode: String,
    val pairingToken: String,
    val status: PairingStatus,
    val expiresAt: String,
    val pollIntervalSeconds: Int,
) {
    override fun toString(): String =
        "PairingSession(pairingRequestId=$pairingRequestId, status=$status, expiresAt=$expiresAt, pairingToken=***)"
}

enum class PairingStatus {
    PENDING,
    APPROVED,
    REJECTED,
}

data class PairingStatusUpdate(
    val pairingRequestId: String,
    val status: PairingStatus,
    val expiresAt: String,
    val pollIntervalSeconds: Int,
)

/**
 * Distinguished device authentication status (mirrors Samsung S3.2/S7.3 diagnostic separation:
 * never conflates a vault read error, network failure, missing credential, and HTTP 401 revocation).
 */
sealed interface DeviceAuthStatus {
    data object NotPaired : DeviceAuthStatus

    data class StoredUnverified(
        val summary: StoredDeviceSummary,
    ) : DeviceAuthStatus

    data class Verified(
        val summary: StoredDeviceSummary,
        val serverVersion: String,
    ) : DeviceAuthStatus

    data class RejectedByServer(
        val summary: StoredDeviceSummary?,
        val httpStatus: Int,
        val detail: String,
    ) : DeviceAuthStatus

    data class VaultError(
        val detail: String,
    ) : DeviceAuthStatus

    data class NetworkError(
        val summary: StoredDeviceSummary?,
        val detail: String,
    ) : DeviceAuthStatus
}

/**
 * Typed Public API v1 error classification distinguishing network/TLS/HTTP/ProblemDetails/contract errors.
 */
sealed interface ApiError {
    val userMessage: String
    val errorCode: String?
    val httpStatus: Int?

    data class Network(
        override val userMessage: String,
        val isTlsFailure: Boolean = false,
    ) : ApiError {
        override val errorCode: String = if (isTlsFailure) "tls_error" else "network_error"
        override val httpStatus: Int? = null
    }

    data class Timeout(
        override val userMessage: String = "Zeitüberschreitung bei der Verbindung zum VDR-Suite-Server.",
    ) : ApiError {
        override val errorCode: String = "timeout"
        override val httpStatus: Int? = null
    }

    data class Http(
        override val httpStatus: Int,
        override val errorCode: String?,
        override val userMessage: String,
        val requestId: String? = null,
    ) : ApiError

    data class ContractViolation(
        override val userMessage: String,
    ) : ApiError {
        override val errorCode: String = "contract_violation"
        override val httpStatus: Int? = null
    }
}

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>
    data class Failure(val error: ApiError) : ApiResult<Nothing>
}
