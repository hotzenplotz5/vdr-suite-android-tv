package de.vdrsuite.tv.core.network

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.network.di.NetworkProvideModule
import de.vdrsuite.tv.core.network.repository.BackendsRepositoryImpl
import de.vdrsuite.tv.core.network.repository.ChannelsRepositoryImpl
import de.vdrsuite.tv.core.network.repository.EpgRepositoryImpl
import de.vdrsuite.tv.core.security.DeviceCredential
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class LiveTvContractTest {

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
    fun `backends and channels use native channelNumber order, VDR-Suite-Device auth, and preserve partial flag`() =
        runTest {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "items": [
                            { "backendId": "default", "name": "yaVDR Wohnzimmer", "enabled": true, "online": true }
                          ],
                          "page": { "limit": 30, "nextCursor": null, "hasMore": false },
                          "meta": { "partial": false },
                          "links": { "self": "/api/v1/backends", "next": null }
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
                          "items": [
                            {
                              "backendId": "default",
                              "channelId": "S19.2E-1-1019-10301",
                              "channelNumber": 1,
                              "name": "Das Erste HD",
                              "provider": "ARD",
                              "groupName": "HD",
                              "radio": false,
                              "encrypted": false,
                              "enabled": true
                            }
                          ],
                          "page": { "limit": 50, "nextCursor": "ch1_next", "hasMore": true },
                          "meta": { "partial": true, "sources": [] },
                          "links": { "self": "/api/v1/channels", "next": null }
                        }
                        """.trimIndent(),
                    ),
            )

            val vault = testVault()
            val json = NetworkProvideModule.provideJson()
            val api = NetworkProvideModule.providePublicV1Api(
                NetworkProvideModule.provideControlPlaneOkHttpClient(),
                json,
            )
            val baseUrl = ServerBaseUrl(server.url("").toString().trimEnd('/'), isCleartextLan = true)

            val backendsRes = BackendsRepositoryImpl(api, vault).listBackends(baseUrl)
            assertTrue(backendsRes is ApiResult.Success)
            assertEquals("default", (backendsRes as ApiResult.Success).value.items.single().backendId)

            val channelsRes = ChannelsRepositoryImpl(api, vault).listChannels(baseUrl, backendId = "default")
            assertTrue(channelsRes is ApiResult.Success)
            val channelPage = (channelsRes as ApiResult.Success).value
            assertEquals(1, channelPage.items.single().channelNumber)
            assertEquals("Das Erste HD", channelPage.items.single().name)
            assertTrue(channelPage.hasMore)
            assertEquals("ch1_next", channelPage.nextCursor)
            assertTrue(channelPage.isPartial)

            val reqBackends = server.takeRequest()
            assertEquals("VDR-Suite-Device cred-1.SecretValue_1234567890abcdef", reqBackends.getHeader("Authorization"))

            val reqChannels = server.takeRequest()
            assertTrue(reqChannels.path!!.contains("backendId=default"))
            assertTrue(reqChannels.path!!.contains("sort=backendId,channelNumber,channelId"))
            assertTrue(reqChannels.path!!.contains("order=asc"))
        }

    @Test
    fun `epg now-next and window parse unix-seconds strings and handle 403 missing epg view grant`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "backendId": "default",
                      "channelId": "S19.2E-1-1019-10301",
                      "items": [
                        {
                          "channelId": "S19.2E-1-1019-10301",
                          "title": "Tagesschau",
                          "subtitle": "Nachrichten",
                          "startTime": "1735585200",
                          "endTime": "1735586100",
                          "durationSeconds": 900
                        }
                      ],
                      "page": { "limit": 2, "hasMore": false },
                      "meta": { "partial": false }
                    }
                    """.trimIndent(),
                ),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"type":"urn:vdr-suite:error:forbidden","title":"Forbidden","status":403,"code":"forbidden","requestId":"r1"}"""),
        )

        val vault = testVault()
        val api = NetworkProvideModule.providePublicV1Api(
            NetworkProvideModule.provideControlPlaneOkHttpClient(),
            NetworkProvideModule.provideJson(),
        )
        val epgRepo = EpgRepositoryImpl(api, vault)
        val baseUrl = ServerBaseUrl(server.url("").toString().trimEnd('/'), isCleartextLan = true)

        val nowNext = epgRepo.getNowNext(baseUrl, "default", "S19.2E-1-1019-10301")
        assertTrue(nowNext is ApiResult.Success)
        val nowItem = (nowNext as ApiResult.Success).value.now!!
        assertEquals("Tagesschau", nowItem.title)
        assertEquals(1735585200L, nowItem.startEpochSeconds)

        val forbidden = epgRepo.getChannelWindow(
            baseUrl = baseUrl,
            backendId = "default",
            channelId = "S19.2E-1-1019-10301",
            fromEpochSeconds = 1735585200L,
            untilEpochSeconds = 1735628400L,
        )
        assertTrue(forbidden is ApiResult.Failure)
        assertEquals(403, ((forbidden as ApiResult.Failure).error as ApiError.Http).httpStatus)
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
