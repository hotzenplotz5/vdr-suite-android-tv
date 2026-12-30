package de.vdrsuite.tv.core.domain.repository

import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.BackendPageResult
import de.vdrsuite.tv.core.domain.model.ChannelPageResult
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.domain.model.EpgNowNextResult
import de.vdrsuite.tv.core.domain.model.EpgWindowPageResult
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl

interface BackendsRepository {
    /**
     * Lists backends visible to the authenticated Device actor (`GET /api/v1/backends`).
     * An empty list is valid and indicates no positive backend grants are assigned yet.
     */
    suspend fun listBackends(
        baseUrl: ServerBaseUrl,
        limit: Int = 30,
        cursor: String? = null,
    ): ApiResult<BackendPageResult>
}

interface ChannelsRepository {
    /**
     * Lists channels for one authorized backend in native VDR `channels.conf` order
     * (`sort=backendId,channelNumber,channelId`, keyset pagination via opaque `cursor`).
     */
    suspend fun listChannels(
        baseUrl: ServerBaseUrl,
        backendId: String,
        limit: Int = 50,
        cursor: String? = null,
    ): ApiResult<ChannelPageResult>
}

interface EpgRepository {
    /**
     * Synchronous 0-ms RAM-cache peek for Now/Next EPG (never performs network I/O).
     */
    fun peekNowNext(
        backendId: String,
        channelId: String,
    ): EpgNowNextResult? = null

    /**
     * Reads up to 2 cached Now/Next EPG entries for one channel (`GET /api/v1/epg/now-next`).
     * Requires `epg.view@backendId`.
     */
    suspend fun getNowNext(
        baseUrl: ServerBaseUrl,
        backendId: String,
        channelId: String,
        fromEpochSeconds: Long? = null,
    ): ApiResult<EpgNowNextResult>

    /**
     * Pages the cached EPG window for one channel (`GET /api/v1/epg/window`).
     * Requires `epg.view@backendId` OR `media.live.play@backendId`.
     */
    suspend fun getChannelWindow(
        baseUrl: ServerBaseUrl,
        backendId: String,
        channelId: String,
        fromEpochSeconds: Long,
        untilEpochSeconds: Long,
        limit: Int = 48,
        cursor: String? = null,
    ): ApiResult<EpgWindowPageResult>

    /**
     * Reads a single EPG event detail (`GET /api/v1/epg/event`).
     * Requires `epg.view@backendId`.
     */
    suspend fun getEventDetail(
        baseUrl: ServerBaseUrl,
        backendId: String,
        channelId: String,
        eventId: String,
    ): ApiResult<EpgEventItem>
}
