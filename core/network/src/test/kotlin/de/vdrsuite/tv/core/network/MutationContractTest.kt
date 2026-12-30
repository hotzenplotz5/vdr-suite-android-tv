package de.vdrsuite.tv.core.network

import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.domain.model.NativeTimerCreateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerCreateRequest
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.network.di.NetworkProvideModule
import de.vdrsuite.tv.core.network.repository.RecordingsRepositoryImpl
import de.vdrsuite.tv.core.network.repository.TimersRepositoryImpl
import de.vdrsuite.tv.core.security.DeviceCredential
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class MutationContractTest {
    private lateinit var server: MockWebServer
    private val recordingId = "rec_0123456789abcdef0123456789abcdef"
    private val operationId = "op_0123456789abcdef"
    private val event = EpgEventItem("default", "ch-1", "12", "Film", "", "", 100L, 200L, 100)
    private val baseUrl get() = ServerBaseUrl(server.url("/prefix").toString(), true)
    private val vault get() = InMemoryTestVault(stored = DeviceCredential(
        serverBaseUrl = baseUrl.normalizedUrl, actorId = "actor-1", deviceId = "dev-1",
        credentialId = "cred-1", credentialSecret = "SecretValue_1234567890abcdef",
    ))
    private fun api() = NetworkProvideModule.providePublicV1Api(
        NetworkProvideModule.provideControlPlaneOkHttpClient(), NetworkProvideModule.provideJson(),
    )
    private fun timers() = TimersRepositoryImpl(api(), vault)
    private fun recordings() = RecordingsRepositoryImpl(api(), vault)

    @BeforeEach fun setup() { server = MockWebServer(); server.start() }
    @AfterEach fun cleanup() { server.shutdown() }

    private fun json(code: Int, body: String, etag: String? = null) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
            .also { if (etag != null) it.setHeader("ETag", etag) }

    private fun detail() = json(200, """{"backendId":"default","channelId":"ch-1","eventId":"12"}""", "\"event-v1\"")
    private fun operation(code: Int, state: String) = json(code,
        """{"operationId":"$operationId","backendId":"default","state":"$state","links":{"self":"/api/v1/operations/$operationId"}}""")
    private fun preview(etag: String? = "\"rec-v1\"") = json(200,
        """{"valid":true,"backendId":"default","recordingId":"$recordingId"}""", etag)

    @Test fun `EPG failure never dispatches direct create`() = runTest {
        server.enqueue(detail())
        server.enqueue(json(503, """{"code":"unavailable"}"""))
        assertTrue(timers().createTimerFromEpg(baseUrl, "default", "ch-1", event) is ApiResult.Failure)
        assertEquals(2, server.requestCount)
        assertTrue(server.takeRequest().path!!.startsWith("/prefix/api/v1/epg/event"))
        val post = server.takeRequest()
        assertEquals("/prefix/api/v1/epg/timer-intents", post.path)
        assertEquals("\"event-v1\"", post.getHeader("If-Match"))
        assertNotNull(post.getHeader("Idempotency-Key"))
    }

    @Test fun `EPG lost response never dispatches another mutation`() = runTest {
        server.enqueue(detail())
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertTrue(timers().createTimerFromEpg(baseUrl, "default", "ch-1", event) is ApiResult.Failure)
        assertEquals(2, server.requestCount)
    }

    @Test fun `EPG accepted is not native success`() = runTest {
        server.enqueue(detail())
        server.enqueue(operation(202, "accepted").setHeader("Location", "https://elsewhere.invalid/secret"))
        server.enqueue(operation(200, "queued"))
        val result = timers().createTimerFromEpg(baseUrl, "default", "ch-1", event)
        assertTrue(result is ApiResult.Success)
        val outcome = (result as ApiResult.Success).value
        assertEquals("queued", outcome.state)
        assertTrue(outcome.message("fertig").contains("noch nicht bestätigt"))
        server.takeRequest(); server.takeRequest()
        val read = server.takeRequest()
        assertEquals("GET", read.method)
        assertEquals("/prefix/api/v1/operations/$operationId", read.path)
        assertNotNull(read.getHeader("Authorization"))
        assertEquals(3, server.requestCount)
    }

    @Test fun `SearchTimer confirmed only by succeeded operation`() = runTest {
        server.enqueue(operation(202, "accepted"))
        server.enqueue(operation(200, "succeeded"))
        val result = timers().createSearchTimer(baseUrl, SearchTimerCreateRequest("default", "Film", "Film"))
        assertTrue(result is ApiResult.Success)
        assertEquals("fertig", (result as ApiResult.Success).value.message("fertig"))
        assertEquals(2, server.requestCount)
    }

    @Test fun `operation read failure remains unknown`() = runTest {
        server.enqueue(operation(202, "accepted"))
        server.enqueue(json(503, "{}"))
        val result = timers().createSearchTimer(baseUrl, SearchTimerCreateRequest("default", "Film", "Film"))
        assertTrue(result is ApiResult.Success)
        assertEquals("outcome_unknown", (result as ApiResult.Success).value.state)
        assertEquals(2, server.requestCount)
    }

    @Test fun `native timer HTTP 200 success false is failure`() = runTest {
        server.enqueue(json(200, """{"success":false}"""))
        val req = NativeTimerCreateRequest("default", "ch-1", "Film", "2026-12-30", startHhmm = 2000, stopHhmm = 2100)
        assertTrue(timers().createNativeTimer(baseUrl, req) is ApiResult.Failure)
        assertEquals(1, server.requestCount)
    }

    @Test fun `recording rename requires validated identical body and strong ETag`() = runTest {
        server.enqueue(preview())
        server.enqueue(json(200,
            """{"success":true,"executed":true,"readbackVerified":true,"action":"RENAME","backendId":"default","recordingId":"$recordingId"}"""))
        assertTrue(recordings().renameRecording(baseUrl, "default", recordingId, "Titel") is ApiResult.Success)
        val validate = server.takeRequest()
        val execute = server.takeRequest()
        assertEquals("/prefix/api/v1/recordings/actions/validate", validate.path)
        assertEquals("/prefix/api/v1/recordings/actions/execute", execute.path)
        assertEquals(validate.body.readUtf8(), execute.body.readUtf8())
        assertEquals("\"rec-v1\"", execute.getHeader("If-Match"))
        assertEquals(2, server.requestCount)
    }

    @Test fun `missing or weak recording ETag never executes`() = runTest {
        for (etag in listOf(null, "W/\"weak\"")) {
            server.enqueue(preview(etag))
            assertTrue(recordings().deleteRecording(baseUrl, "default", recordingId) is ApiResult.Failure)
        }
        assertEquals(2, server.requestCount)
        repeat(2) { assertTrue(server.takeRequest().path!!.endsWith("/validate")) }
    }

    @Test fun `recording execute conflict is not retried`() = runTest {
        server.enqueue(preview())
        server.enqueue(json(409, """{"code":"outcome_unknown"}"""))
        assertTrue(recordings().deleteRecording(baseUrl, "default", recordingId) is ApiResult.Failure)
        assertEquals(2, server.requestCount)
    }

    @Test fun `recording 200 without readback is not success`() = runTest {
        server.enqueue(preview())
        server.enqueue(json(200,
            """{"success":true,"executed":true,"readbackVerified":false,"action":"DELETE","backendId":"default","recordingId":"$recordingId"}"""))
        assertTrue(recordings().deleteRecording(baseUrl, "default", recordingId) is ApiResult.Failure)
        assertEquals(2, server.requestCount)
    }
}
