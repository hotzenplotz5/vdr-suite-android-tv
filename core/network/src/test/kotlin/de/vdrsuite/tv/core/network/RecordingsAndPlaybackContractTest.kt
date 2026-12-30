package de.vdrsuite.tv.core.network

import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.ClientMediaCapabilities
import de.vdrsuite.tv.core.domain.model.PlayerProfileKey
import de.vdrsuite.tv.core.domain.model.PresentationProfile
import de.vdrsuite.tv.core.domain.model.RecordingBrowseEntry
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.SubtitleSelectionResult
import de.vdrsuite.tv.core.network.di.NetworkProvideModule
import de.vdrsuite.tv.core.network.media.MediaSessionCookieStore
import de.vdrsuite.tv.core.network.repository.PlaybackSessionRepositoryImpl
import de.vdrsuite.tv.core.network.repository.RecordingsRepositoryImpl
import de.vdrsuite.tv.core.security.DeviceCredential
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class RecordingsAndPlaybackContractTest {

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
    fun `browseFolders parses folders and recordings with opaque fld1 and rec IDs`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "items": [
                        { "kind": "folder", "folderId": "fld1_0123456789abcdef0123456789abcdef", "name": "Serien", "recordingCount": 12 },
                        {
                          "kind": "recording",
                          "recordingId": "rec_0123456789abcdef0123456789abcdef",
                          "backendId": "default",
                          "title": "Tatort",
                          "recordedAt": "2026-12-28 20:15:00",
                          "durationSeconds": 5400,
                          "durationKnown": true,
                          "edited": true,
                          "description": "Krimi",
                          "sizeMb": 4200
                        }
                      ],
                      "folderContext": {
                        "folderId": "",
                        "parentFolderId": "",
                        "folderCount": 1,
                        "recordingCount": 1,
                        "catalogTotalCount": 13,
                        "cacheState": "ready",
                        "cacheReady": true,
                        "breadcrumbs": []
                      },
                      "page": { "limit": 100, "offset": 0, "hasMore": false },
                      "meta": { "partial": false }
                    }
                    """.trimIndent(),
                ),
        )

        val api = NetworkProvideModule.providePublicV1Api(
            NetworkProvideModule.provideControlPlaneOkHttpClient(),
            NetworkProvideModule.provideJson(),
        )
        val repo = RecordingsRepositoryImpl(api, testVault())
        val baseUrl = ServerBaseUrl(server.url("").toString().trimEnd('/'), isCleartextLan = true)

        val res = repo.browseFolders(baseUrl, "default")
        assertTrue(res is ApiResult.Success)
        val data = (res as ApiResult.Success).value
        assertEquals(2, data.items.size)
        assertTrue(data.items[0] is RecordingBrowseEntry.Folder)
        assertTrue(data.items[1] is RecordingBrowseEntry.Recording)
    }

    @Test
    fun `recording and live playback sessions capture ephemeral cookie and clear it on stop`() = runTest {
        val sid = "ms_0123456789abcdef0123456789abcdef"
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(
                    """
                    {
                      "mediaSession": {
                        "id": "$sid",
                        "state": "ready",
                        "backendId": "default",
                        "recordingId": "rec_0123456789abcdef0123456789abcdef",
                        "presentationProfileId": "hls-fmp4",
                        "mediaPath": "/api/v1/media/sessions/$sid/hls/master.m3u8",
                        "expiresAt": "2026-12-30 15:00:00",
                        "playback": { "durationSeconds": 5400, "resume": { "preparing": false, "supported": true } }
                      },
                      "nativeMediaAccess": {
                        "transport": "http-cookie",
                        "cookie": "vdr_suite_media=mg_0123456789abcdef0123456789abcdef.secret1234"
                      }
                    }
                    """.trimIndent(),
                ),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/vtt")
                .setBody("WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nHallo Welt"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .addHeader("Set-Cookie", "vdr_suite_media=mg_fedcba9876543210fedcba9876543210.live5678; Path=/; HttpOnly; Secure; SameSite=Strict")
                .setBody(
                    """
                    {
                      "mediaSession": {
                        "id": "$sid",
                        "state": "ready",
                        "backendId": "default",
                        "channelId": "ch-1",
                        "profile": "live-progressive-fmp4",
                        "mediaPath": "/api/v1/media/sessions/$sid/live/stream.mp4"
                      }
                    }
                    """.trimIndent(),
                ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        val json = NetworkProvideModule.provideJson()
        val api = NetworkProvideModule.providePublicV1Api(
            NetworkProvideModule.provideControlPlaneOkHttpClient(),
            json,
        )
        val cookieStore = MediaSessionCookieStore()
        val repo = PlaybackSessionRepositoryImpl(api, testVault(), cookieStore, json)
        val baseUrl = ServerBaseUrl(server.url("").toString().trimEnd('/'), isCleartextLan = true)
        val caps = ClientMediaCapabilities(
            protocols = listOf("hls", "progressive"),
            containers = listOf("fmp4", "mpeg-ts"),
            videoCodecs = listOf("h264", "hevc"),
            audioCodecs = listOf("aac", "ac3"),
            supportsByteRanges = true,
            maxVideoWidth = 1920,
            maxVideoHeight = 1080,
            maxAudioChannels = 6,
        )
        val rec = RecordingItem(
            recordingId = "rec_0123456789abcdef0123456789abcdef",
            backendId = "default",
            title = "Tatort",
            recordedAt = "2026-12-28",
            durationSeconds = 5400,
            durationKnown = true,
        )

        val recSession = repo.startRecordingSession(
            baseUrl = baseUrl,
            recording = rec,
            capabilities = caps,
            profileKey = PlayerProfileKey("0.5.0", "Android-14", "media3-1.5.1"),
        )
        assertTrue(recSession is ApiResult.Success)
        assertEquals(PresentationProfile.HLS_FMP4, (recSession as ApiResult.Success).value.profile)
        assertEquals(
            "vdr_suite_media=mg_0123456789abcdef0123456789abcdef.secret1234",
            repo.getActiveMediaCookieHeader(),
        )

        val sub = repo.selectRecordingSubtitle(baseUrl, "default", sid, "subtitle-0", 0, preferBitmapPng = false)
        assertTrue(sub is ApiResult.Success && (sub as ApiResult.Success).value is SubtitleSelectionResult.WebVtt)

        repo.stopRecordingSession(baseUrl, "default", sid)
        assertNull(repo.getActiveMediaCookieHeader())

        val liveSession = repo.startLiveSession(
            baseUrl = baseUrl,
            channel = ChannelIdentity("default", "ch-1", 1, "Das Erste HD", "ARD", "HD", false, false, true),
            capabilities = caps,
        )
        assertTrue(liveSession is ApiResult.Success)
        assertEquals(
            "vdr_suite_media=mg_fedcba9876543210fedcba9876543210.live5678",
            repo.getActiveMediaCookieHeader(),
        )
        repo.stopLiveSession(baseUrl, "default", sid)
        assertNull(repo.getActiveMediaCookieHeader())

        // Verify required default const fields were serialized (encodeDefaults = true)
        server.takeRequest() // recording create
        server.takeRequest() // subtitle select
        val recStopBody = server.takeRequest().body.readUtf8()
        assertTrue(recStopBody.contains("\"operation\":\"stop\""))
        val liveCreateBody = server.takeRequest().body.readUtf8()
        assertTrue(liveCreateBody.contains("\"resourceKind\":\"live-channel\""))
        val liveStopBody = server.takeRequest().body.readUtf8()
        assertTrue(liveStopBody.contains("\"operation\":\"stop\""))
        assertTrue(liveStopBody.contains("\"resourceKind\":\"live-channel\""))
    }

    private fun testVault() = InMemoryTestVault(
        stored = DeviceCredential(
            serverBaseUrl = server.url("").toString().trimEnd('/'),
            actorId = "actor-1",
            deviceId = "dev-1",
            credentialId = "cred-1",
            credentialSecret = "SecretValue_1234567890abcdef",
        ),
    )
}
