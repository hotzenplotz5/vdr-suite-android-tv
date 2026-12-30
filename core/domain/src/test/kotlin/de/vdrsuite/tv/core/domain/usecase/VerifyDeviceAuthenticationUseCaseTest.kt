package de.vdrsuite.tv.core.domain.usecase

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.DeviceAuthStatus
import de.vdrsuite.tv.core.domain.model.DiscoverySummary
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.StoredDeviceSummary
import de.vdrsuite.tv.core.domain.repository.DevicePairingRepository
import de.vdrsuite.tv.core.domain.repository.PublicV1DiscoveryRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VerifyDeviceAuthenticationUseCaseTest {

    private val baseUrl = ServerBaseUrl("https://vdr.local/vdr-suite", isCleartextLan = false)
    private val storedSummary = StoredDeviceSummary(
        serverBaseUrl = baseUrl.normalizedUrl,
        actorId = "actor-1",
        deviceId = "dev-1",
        credentialId = "cred-1",
    )

    @Test
    fun `returns NotPaired when vault has no credential`() = runTest {
        val pairingRepo = mockk<DevicePairingRepository>()
        val discoveryRepo = mockk<PublicV1DiscoveryRepository>()
        coEvery { pairingRepo.readStoredDeviceSummary() } returns Result.success(null)

        val status = VerifyDeviceAuthenticationUseCase(pairingRepo, discoveryRepo)(baseUrl)
        assertEquals(DeviceAuthStatus.NotPaired, status)
    }

    @Test
    fun `returns VaultError instead of NotPaired when Keystore fails`() = runTest {
        val pairingRepo = mockk<DevicePairingRepository>()
        val discoveryRepo = mockk<PublicV1DiscoveryRepository>()
        coEvery { pairingRepo.readStoredDeviceSummary() } returns Result.failure(IllegalStateException("keystore locked"))

        val status = VerifyDeviceAuthenticationUseCase(pairingRepo, discoveryRepo)(baseUrl)
        assertTrue(status is DeviceAuthStatus.VaultError)
    }

    @Test
    fun `returns RejectedByServer on HTTP 401 while keeping device summary visible`() = runTest {
        val pairingRepo = mockk<DevicePairingRepository>()
        val discoveryRepo = mockk<PublicV1DiscoveryRepository>()
        coEvery { pairingRepo.readStoredDeviceSummary() } returns Result.success(storedSummary)
        coEvery { discoveryRepo.verifyStoredDeviceAuth(baseUrl) } returns ApiResult.Failure(
            ApiError.Http(httpStatus = 401, errorCode = "unauthorized", userMessage = "Revoked"),
        )

        val status = VerifyDeviceAuthenticationUseCase(pairingRepo, discoveryRepo)(baseUrl)
        assertTrue(status is DeviceAuthStatus.RejectedByServer)
        val rejected = status as DeviceAuthStatus.RejectedByServer
        assertEquals(401, rejected.httpStatus)
        assertEquals("dev-1", rejected.summary?.deviceId)
    }

    @Test
    fun `returns NetworkError on transient network failure without falsely claiming revocation`() = runTest {
        val pairingRepo = mockk<DevicePairingRepository>()
        val discoveryRepo = mockk<PublicV1DiscoveryRepository>()
        coEvery { pairingRepo.readStoredDeviceSummary() } returns Result.success(storedSummary)
        coEvery { discoveryRepo.verifyStoredDeviceAuth(baseUrl) } returns ApiResult.Failure(
            ApiError.Network("Offline"),
        )

        val status = VerifyDeviceAuthenticationUseCase(pairingRepo, discoveryRepo)(baseUrl)
        assertTrue(status is DeviceAuthStatus.NetworkError)
    }

    @Test
    fun `returns Verified when server confirms authenticated true`() = runTest {
        val pairingRepo = mockk<DevicePairingRepository>()
        val discoveryRepo = mockk<PublicV1DiscoveryRepository>()
        coEvery { pairingRepo.readStoredDeviceSummary() } returns Result.success(storedSummary)
        coEvery { discoveryRepo.verifyStoredDeviceAuth(baseUrl) } returns ApiResult.Success(
            DiscoverySummary(
                apiVersion = "v1",
                serverVersion = "2026.12",
                supportedApiMajors = listOf("v1"),
                authenticated = true,
                capabilities = emptyList(),
            ),
        )

        val status = VerifyDeviceAuthenticationUseCase(pairingRepo, discoveryRepo)(baseUrl)
        assertTrue(status is DeviceAuthStatus.Verified)
        assertEquals("2026.12", (status as DeviceAuthStatus.Verified).serverVersion)
    }
}
