package de.vdrsuite.tv.core.domain.usecase

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.DeviceAuthStatus
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.repository.DevicePairingRepository
import de.vdrsuite.tv.core.domain.repository.PublicV1DiscoveryRepository
import javax.inject.Inject

/**
 * Verifies the locally stored Device credential against GET /api/v1 using
 * `Authorization: VDR-Suite-Device <credentialId>.<credentialSecret>` and
 * cleanly distinguishes missing credential, vault errors, HTTP 401/403 revocation,
 * and transient network/TLS failures.
 */
class VerifyDeviceAuthenticationUseCase @Inject constructor(
    private val pairingRepository: DevicePairingRepository,
    private val discoveryRepository: PublicV1DiscoveryRepository,
) {
    suspend operator fun invoke(baseUrl: ServerBaseUrl): DeviceAuthStatus {
        val summaryResult = pairingRepository.readStoredDeviceSummary()
        val summary = summaryResult.getOrElse { err ->
            return DeviceAuthStatus.VaultError(
                detail = err.message ?: "Android Keystore / Geräte-Vault konnte nicht gelesen werden.",
            )
        } ?: return DeviceAuthStatus.NotPaired

        return when (val result = discoveryRepository.verifyStoredDeviceAuth(baseUrl)) {
            is ApiResult.Success -> {
                if (result.value.authenticated) {
                    DeviceAuthStatus.Verified(
                        summary = summary,
                        serverVersion = result.value.serverVersion,
                    )
                } else {
                    DeviceAuthStatus.RejectedByServer(
                        summary = summary,
                        httpStatus = 401,
                        detail = "Server hat das gespeicherte Geräte-Credential nicht als authentifiziert bestätigt.",
                    )
                }
            }

            is ApiResult.Failure -> when (val error = result.error) {
                is ApiError.Http -> when (error.httpStatus) {
                    401, 403 -> DeviceAuthStatus.RejectedByServer(
                        summary = summary,
                        httpStatus = error.httpStatus,
                        detail = error.userMessage,
                    )

                    else -> DeviceAuthStatus.NetworkError(
                        summary = summary,
                        detail = error.userMessage,
                    )
                }

                is ApiError.Network, is ApiError.Timeout, is ApiError.ContractViolation ->
                    DeviceAuthStatus.NetworkError(
                        summary = summary,
                        detail = error.userMessage,
                    )
            }
        }
    }
}
