package de.vdrsuite.tv.core.network

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.PairingStatus
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.network.di.NetworkProvideModule
import de.vdrsuite.tv.core.network.repository.DevicePairingRepositoryImpl
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class DevicePairingContractTest {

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
    fun `pairing start, poll, and one-time credential issuance follow exact Public-v1 headers and empty POST body`() =
        runTest {
            server.enqueue(
                MockResponse()
                    .setResponseCode(201)
                    .setBody(
                        """
                        {
                          "pairingRequestId": "pr_001",
                          "userCode": "ABCD-1234",
                          "pairingToken": "tok_short_lived_12345",
                          "status": "pending",
                          "expiresAt": "2026-12-30T13:00:00Z",
                          "pollIntervalSeconds": 5,
                          "client": { "displayName": "Shield TV", "clientKind": "android-tv", "appVersion": "0.2.0" },
                          "links": { "self": "/api/v1/device-pairings/pr_001" }
                        }
                        """.trimIndent(),
                    ),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "pairingRequestId": "pr_001",
                          "status": "approved",
                          "expiresAt": "2026-12-30T13:00:00Z",
                          "pollIntervalSeconds": 5,
                          "client": { "displayName": "Shield TV", "clientKind": "android-tv", "appVersion": "0.2.0" },
                          "links": { "self": "/api/v1/device-pairings/pr_001" }
                        }
                        """.trimIndent(),
                    ),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(201)
                    .setBody(
                        """
                        {
                          "actorId": "actor-tv-1",
                          "deviceId": "device-tv-1",
                          "credentialId": "cred-tv-1",
                          "credentialSecret": "OneTimeSecret_0123456789abcdef"
                        }
                        """.trimIndent(),
                    ),
            )

            val vault = InMemoryTestVault()
            val repo = createRepo(vault)
            val baseUrl = ServerBaseUrl(server.url("").toString().trimEnd('/'), isCleartextLan = true)

            val started = repo.startPairing(baseUrl, "Shield TV", "android-tv", "0.2.0")
            assertTrue(started is ApiResult.Success)
            val session = (started as ApiResult.Success).value
            assertEquals("ABCD-1234", session.userCode)
            assertEquals(PairingStatus.PENDING, session.status)

            val poll = repo.pollPairingStatus(baseUrl, session.pairingRequestId, session.pairingToken)
            assertTrue(poll is ApiResult.Success)
            assertEquals(PairingStatus.APPROVED, (poll as ApiResult.Success).value.status)

            val issued = repo.issueAndStoreCredential(baseUrl, session.pairingRequestId, session.pairingToken)
            assertTrue(issued is ApiResult.Success)
            assertEquals("device-tv-1", (issued as ApiResult.Success).value.deviceId)
            assertEquals("cred-tv-1", vault.stored?.credentialId)

            val reqStart = server.takeRequest()
            assertEquals("POST", reqStart.method)
            assertEquals("/api/v1/device-pairings", reqStart.path)
            assertNull(reqStart.getHeader("Authorization"))

            val reqPoll = server.takeRequest()
            assertEquals("GET", reqPoll.method)
            assertEquals("/api/v1/device-pairings/pr_001", reqPoll.path)
            assertEquals("tok_short_lived_12345", reqPoll.getHeader("X-VDR-Suite-Pairing-Token"))
            assertNull(reqPoll.getHeader("Authorization"))

            val reqIssue = server.takeRequest()
            assertEquals("POST", reqIssue.method)
            assertEquals("/api/v1/device-pairings/pr_001/credential", reqIssue.path)
            assertEquals("tok_short_lived_12345", reqIssue.getHeader("X-VDR-Suite-Pairing-Token"))
            assertEquals(0L, reqIssue.bodySize)
        }

    @Test
    fun `aborts credential issuance BEFORE HTTP POST if vault preflight fails`() = runTest {
        val vault = InMemoryTestVault(failPreflight = true)
        val repo = createRepo(vault)
        val baseUrl = ServerBaseUrl(server.url("").toString().trimEnd('/'), isCleartextLan = true)

        val result = repo.issueAndStoreCredential(baseUrl, "pr_001", "tok_123")
        assertTrue(result is ApiResult.Failure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `retains issued credential in RAM for safe retry without re-issuing POST if vault write fails`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(
                    """
                    {
                      "actorId": "actor-tv-2",
                      "deviceId": "device-tv-2",
                      "credentialId": "cred-tv-2",
                      "credentialSecret": "OneTimeSecret_Retry_1234567890"
                    }
                    """.trimIndent(),
                ),
        )

        val vault = InMemoryTestVault(failPreflight = false, failStore = true)
        val repo = createRepo(vault)
        val baseUrl = ServerBaseUrl(server.url("").toString().trimEnd('/'), isCleartextLan = true)

        val firstAttempt = repo.issueAndStoreCredential(baseUrl, "pr_002", "tok_abc")
        assertTrue(firstAttempt is ApiResult.Failure)
        assertTrue(repo.hasPendingUnpersistedCredential())
        assertEquals(1, server.requestCount)

        // Vault recovers -> retry persists without ANY second HTTP request!
        vault.failStore = false
        val retry = repo.retryStorePendingCredential()
        assertTrue(retry.isSuccess)
        assertEquals("device-tv-2", retry.getOrNull()?.deviceId)
        assertFalse(repo.hasPendingUnpersistedCredential())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `maps 409 pairing_state_conflict ProblemDetails cleanly`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(409)
                .addHeader("Content-Type", "application/problem+json")
                .setBody(
                    """
                    {
                      "type": "urn:vdr-suite:error:pairing-state-conflict",
                      "title": "Pairing state conflict",
                      "status": 409,
                      "code": "pairing_state_conflict",
                      "requestId": "req-409"
                    }
                    """.trimIndent(),
                ),
        )

        val repo = createRepo(InMemoryTestVault())
        val baseUrl = ServerBaseUrl(server.url("").toString().trimEnd('/'), isCleartextLan = true)

        val res = repo.issueAndStoreCredential(baseUrl, "pr_409", "tok_409")
        assertTrue(res is ApiResult.Failure)
        val err = (res as ApiResult.Failure).error as ApiError.Http
        assertEquals(409, err.httpStatus)
        assertEquals("pairing_state_conflict", err.errorCode)
        assertEquals("req-409", err.requestId)
    }

    private fun createRepo(vault: InMemoryTestVault): DevicePairingRepositoryImpl {
        val json = NetworkProvideModule.provideJson()
        val client = NetworkProvideModule.provideControlPlaneOkHttpClient()
        val api = NetworkProvideModule.providePublicV1Api(client, json)
        return DevicePairingRepositoryImpl(api, vault)
    }
}
