package de.vdrsuite.tv.core.network.repository

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.DiscoverySummary
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.ServerCapability
import de.vdrsuite.tv.core.domain.repository.PublicV1DiscoveryRepository
import de.vdrsuite.tv.core.network.api.PublicV1Api
import de.vdrsuite.tv.core.network.dto.ContractRootDto
import de.vdrsuite.tv.core.network.dto.PublicV1ErrorMapper
import de.vdrsuite.tv.core.security.DeviceVault
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PublicV1DiscoveryRepositoryImpl @Inject constructor(
    private val api: PublicV1Api,
    private val deviceVault: DeviceVault,
) : PublicV1DiscoveryRepository {

    override suspend fun discoverAnonymous(baseUrl: ServerBaseUrl): ApiResult<DiscoverySummary> {
        val rootUrl = "${baseUrl.normalizedUrl}/api/v1"
        val capabilitiesUrl = "${baseUrl.normalizedUrl}/api/v1/capabilities"

        val rootResponse = try {
            api.getContractRoot(url = rootUrl, deviceAuthorization = null)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!rootResponse.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(
                    httpStatus = rootResponse.code(),
                    rawErrorBody = rootResponse.errorBody()?.string(),
                ),
            )
        }

        val root = rootResponse.body()
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Leere Antwort von GET /api/v1."),
            )
        validateContractRoot(root)?.let { return ApiResult.Failure(it) }

        val capResponse = try {
            api.getCapabilities(url = capabilitiesUrl)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!capResponse.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(
                    httpStatus = capResponse.code(),
                    rawErrorBody = capResponse.errorBody()?.string(),
                ),
            )
        }

        val capBody = capResponse.body()
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Leere Antwort von GET /api/v1/capabilities."),
            )
        if (capBody.apiVersion != "v1") {
            return ApiResult.Failure(
                ApiError.ContractViolation(
                    "Nicht unterstützte Capabilities-API-Version '${capBody.apiVersion}' (erwartet 'v1').",
                ),
            )
        }

        return ApiResult.Success(
            DiscoverySummary(
                apiVersion = root.apiVersion,
                serverVersion = root.serverVersion,
                supportedApiMajors = root.supportedApiMajors,
                authenticated = root.authentication.authenticated,
                capabilities = capBody.capabilities.map { item ->
                    ServerCapability(
                        id = item.id,
                        version = item.version,
                        available = item.availability == "available",
                    )
                },
            ),
        )
    }

    override suspend fun verifyStoredDeviceAuth(baseUrl: ServerBaseUrl): ApiResult<DiscoverySummary> {
        val credential = deviceVault.read().getOrElse { err ->
            return ApiResult.Failure(
                ApiError.ContractViolation(
                    err.message ?: "Device-Vault konnte nicht gelesen werden.",
                ),
            )
        } ?: return ApiResult.Failure(
            ApiError.Http(
                httpStatus = 401,
                errorCode = "missing_credential",
                userMessage = "Kein gespeichertes Geräte-Credential vorhanden.",
            ),
        )

        val rootUrl = "${baseUrl.normalizedUrl}/api/v1"
        val response = try {
            api.getContractRoot(
                url = rootUrl,
                deviceAuthorization = credential.toAuthorizationHeaderValue(),
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(
                    httpStatus = response.code(),
                    rawErrorBody = response.errorBody()?.string(),
                ),
            )
        }

        val root = response.body()
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Leere Antwort von authentifiziertem GET /api/v1."),
            )
        validateContractRoot(root)?.let { return ApiResult.Failure(it) }

        return ApiResult.Success(
            DiscoverySummary(
                apiVersion = root.apiVersion,
                serverVersion = root.serverVersion,
                supportedApiMajors = root.supportedApiMajors,
                authenticated = root.authentication.authenticated,
                capabilities = emptyList(),
            ),
        )
    }

    private fun validateContractRoot(root: ContractRootDto): ApiError.ContractViolation? {
        if (root.apiVersion != "v1" || !root.supportedApiMajors.contains("v1")) {
            return ApiError.ContractViolation(
                "Server meldet nicht Public API v1 (apiVersion='${root.apiVersion}').",
            )
        }
        return null
    }
}
