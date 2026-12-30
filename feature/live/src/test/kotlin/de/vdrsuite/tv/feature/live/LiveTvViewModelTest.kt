package de.vdrsuite.tv.feature.live

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.AppBuildInfo
import de.vdrsuite.tv.core.domain.model.BackendIdentity
import de.vdrsuite.tv.core.domain.model.BackendPageResult
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.ChannelPageResult
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.domain.repository.BackendsRepository
import de.vdrsuite.tv.core.domain.repository.ChannelCacheRepository
import de.vdrsuite.tv.core.domain.repository.ChannelsRepository
import de.vdrsuite.tv.core.domain.repository.EpgRepository
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTvViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private val serverConfig = mockk<ServerConfigRepository>()
    private val channelCache = mockk<ChannelCacheRepository>(relaxed = true)
    private val backendsRepo = mockk<BackendsRepository>()
    private val channelsRepo = mockk<ChannelsRepository>()
    private val epgRepo = mockk<EpgRepository>()
    private val buildInfo = AppBuildInfo(
        versionName = "0.3.0",
        buildPhase = "A3",
        fingerprint = "btest",
        allowLanHttp = true,
        deviceDisplayName = "Test TV",
    )

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `empty backends list yields explicit MissingGrant instead of misleading empty channel list`() = runTest {
        coEvery { serverConfig.getServerBaseUrl() } returns "https://vdr.local/vdr-suite"
        coEvery { backendsRepo.listBackends(any(), any(), any()) } returns ApiResult.Success(
            BackendPageResult(items = emptyList(), hasMore = false, nextCursor = null),
        )

        coEvery { channelCache.read() } returns null
        val vm = LiveTvViewModel(serverConfig, channelCache, backendsRepo, channelsRepo, epgRepo, buildInfo)
        vm.loadBackendsAndChannels()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.channelsState is TvViewState.MissingGrant)
    }

    @Test
    fun `channel list stays intact when epg view returns 403 missing grant`() = runTest {
        val channel = ChannelIdentity(
            backendId = "default",
            channelId = "ch-1",
            channelNumber = 1,
            name = "Das Erste HD",
            provider = "ARD",
            groupName = "HD",
            radio = false,
            encrypted = false,
            enabled = true,
        )
        coEvery { serverConfig.getServerBaseUrl() } returns "https://vdr.local/vdr-suite"
        coEvery { backendsRepo.listBackends(any(), any(), any()) } returns ApiResult.Success(
            BackendPageResult(
                items = listOf(BackendIdentity("default", "yaVDR", enabled = true, online = true)),
                hasMore = false,
                nextCursor = null,
            ),
        )
        coEvery { channelsRepo.listChannels(any(), "default", any(), null) } returns ApiResult.Success(
            ChannelPageResult(items = listOf(channel), hasMore = false, nextCursor = null, isPartial = false),
        )
        every { epgRepo.peekNowNext(any(), any()) } returns null
        coEvery { epgRepo.getNowNext(any(), "default", "ch-1", any()) } returns ApiResult.Failure(
            ApiError.Http(httpStatus = 403, errorCode = "forbidden", userMessage = "Missing epg.view"),
        )
        coEvery { epgRepo.getChannelWindow(any(), "default", "ch-1", any(), any(), any(), any()) } returns ApiResult.Failure(
            ApiError.Http(httpStatus = 403, errorCode = "forbidden", userMessage = "Missing epg.view"),
        )

        coEvery { channelCache.read() } returns null
        val vm = LiveTvViewModel(serverConfig, channelCache, backendsRepo, channelsRepo, epgRepo, buildInfo)
        vm.loadBackendsAndChannels()
        advanceUntilIdle()

        val channels = (vm.uiState.value.channelsState as TvViewState.Content).data
        assertEquals(1, channels.size)

        vm.selectChannel(channel)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.channelsState is TvViewState.Content)
        assertTrue(vm.uiState.value.epgState is TvViewState.MissingGrant)
    }
}
