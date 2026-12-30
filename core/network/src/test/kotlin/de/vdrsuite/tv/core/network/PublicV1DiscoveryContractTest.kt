package de.vdrsuite.tv.core.network

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.network.di.NetworkProvideModule
import de.vdrsuite.tv.core.network.repository.PublicV1DiscoveryRepositoryImpl
import de.vdrsuite.tv.core.security.DeviceCredential
import de.vdrsuite.tv.core.security.DeviceVault
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class PublicV1DiscoveryContractTest {

    private lateinit var server: MockWebServer

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `anonymous discovery hits reverse-proxy prefix without Authorization header`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "apiVersion": "v1",
                      "serverVersion": "2026.12-test",
                      "supportedApiMajors": ["v1"],
                      "compatibilityPolicy": {
                        "version": 1,
                        "responseEvolution": "additive",
                        "breakingChanges": "new-major",
                        "unknownRequestFields": "reject",
                        "legacyUnversioned": "transition"
                      },
                      "authentication": { "authenticated": false },
                      "links": {
                        "self": "/vdr-suite/api/v1",
                        "capabilities": "/vdr-suite/api/v1/capabilities",
                        "backends": "/vdr-suite/api/v1/backends",
                        "accounts": "/vdr-suite/api/v1/accounts",
                        "devicePairings": "/vdr-suite/api/v1/device-pairings"
                      }
                    }
                    """.trimIndent(),
                ),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "apiVersion": "v1",
                      "capabilities": [
                        { "id": "channels", "version": 1, "availability": "available" },
                        { "id": "media.live", "version": 1, "availability": "unavailable" }
                      ],
                      "compatibility": {
                        "policyVersion": 1,
                        "supportedApiMajors": ["v1"],
                        "responseEvolution": "additive",
                        "breakingChanges": "new-major",
                        "unknownRequestFields": "reject",
                        "legacyUnversioned": "transition"
                      },
                      "links": {
                        "self": "/vdr-suite/api/v1/capabilities",
                        "root": "/vdr-suite/api/v1"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val repo = createRepo(InMemoryTestVault())
        val baseUrl = ServerBaseUrl(
            normalizedUrl = server.url("/vdr-suite").toString().trimEnd('/'),
            isCleartextLan = true,
        )

        val result = repo.discoverAnonymous(baseUrl)
        assertTrue(result is ApiResult.Success)
        val summary = (result as ApiResult.Success).value
        assertEquals("v1", summary.apiVersion)
        assertEquals("2026.12-test", summary.serverVersion)
        assertEquals(2, summary.capabilities.size)
        assertEquals(1, summary.availableCapabilityCount)

        val req1 = server.takeRequest()
        assertEquals("/vdr-suite/api/v1", req1.path)
        assertNull(req1.getHeader("Authorization"))

        val req2 = server.takeRequest()
        assertEquals("/vdr-suite/api/v1/capabilities", req2.path)
        assertNull(req2.getHeader("Authorization"))
    }

    @Test
    fun `device verification sends exact VDR-Suite-Device header and never follows redirects`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "https://evil.example/steal"),
        )

        val vault = InMemoryTestVault(
            stored = DeviceCredential(
                serverBaseUrl = server.url("/vdr-suite").toString().trimEnd('/'),
                actorId = "actor-1",
                deviceId = "dev-1",
                credentialId = "cred-1",
                credentialSecret = "SecretValue_1234567890abcdef",
            ),
        )
        val repo = createRepo(vault)
        val baseUrl = ServerBaseUrl(server.url("/vdr-suite").toString().trimEnd('/'), isCleartextLan = true)

        val result = repo.verifyStoredDeviceAuth(baseUrl)
        assertTrue(result is ApiResult.Failure)
        val err = (result as ApiResult.Failure).error
        assertTrue(err is ApiError.Http && err.httpStatus == 302)

        val req = server.takeRequest()
        assertEquals("VDR-Suite-Device cred-1.SecretValue_1234567890abcdef", req.getHeader("Authorization"))
    }

    private fun createRepo(vault: DeviceVault): PublicV1DiscoveryRepositoryImpl {
        val json = NetworkProvideModule.provideJson()
        val client = NetworkProvideModule.provideControlPlaneOkHttpClient()
        val api = NetworkProvideModule.providePublicV1Api(client, json)
        return PublicV1DiscoveryRepositoryImpl(api, vault)
    }
}

internal class InMemoryTestVault(
    var stored: DeviceCredential? = null,
    var failPreflight: Boolean = false,
    var failStore: Boolean = false,
) : DeviceVault {
    override suspend fun preflightReadback(): Result<Unit> =
        if (failPreflight) Result.failure(IllegalStateException("keystore unavailable")) else Result.success(Unit)

    override suspend fun storeWithReadback(credential: DeviceCredential): Result<Unit> {
        if (failStore) return Result.failure(IllegalStateException("disk write failed"))
        stored = credential
        return Result.success(Unit)
    }

    override suspend fun read(): Result<DeviceCredential?> = Result.success(stored)

    override suspend fun clear(): Result<Unit> {
        stored = null
        return Result.success(Unit)
    }
}
