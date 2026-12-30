package de.vdrsuite.tv.core.domain.repository

import de.vdrsuite.tv.core.domain.model.ActiveMediaSession
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.ClientMediaCapabilities
import de.vdrsuite.tv.core.domain.model.ContinueWatchingResult
import de.vdrsuite.tv.core.domain.model.PlaybackProgress
import de.vdrsuite.tv.core.domain.model.PlayerProfileKey
import de.vdrsuite.tv.core.domain.model.RecentlyWatchedResult
import de.vdrsuite.tv.core.domain.model.RecordingArtworkUrls
import de.vdrsuite.tv.core.domain.model.RecordingBrowseMode
import de.vdrsuite.tv.core.domain.model.RecordingFlatPageResult
import de.vdrsuite.tv.core.domain.model.RecordingFolderBrowseResult
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.SessionTracksInventory
import de.vdrsuite.tv.core.domain.model.SubtitleSelectionResult

interface RecordingsRepository {
    suspend fun browseFolders(
        baseUrl: ServerBaseUrl,
        backendId: String,
        folderId: String? = null,
        limit: Int = 100,
        offset: Int = 0,
    ): ApiResult<RecordingFolderBrowseResult>

    suspend fun listFlat(
        baseUrl: ServerBaseUrl,
        backendId: String,
        mode: RecordingBrowseMode = RecordingBrowseMode.ALL,
        limit: Int = 100,
        cursor: String? = null,
        offset: Int = 0,
    ): ApiResult<RecordingFlatPageResult>

    suspend fun getDetail(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<RecordingItem>

    suspend fun getContinueWatching(
        baseUrl: ServerBaseUrl,
        backendId: String,
    ): ApiResult<ContinueWatchingResult>

    suspend fun getRecentlyWatched(
        baseUrl: ServerBaseUrl,
        backendId: String,
    ): ApiResult<RecentlyWatchedResult>

    suspend fun getRecordingArtwork(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<RecordingArtworkUrls> = ApiResult.Success(RecordingArtworkUrls())

    suspend fun getRecordingMarksMs(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<List<Long>> = ApiResult.Success(emptyList())

    suspend fun deleteRecording(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<Unit> = ApiResult.Success(Unit)

    suspend fun renameRecording(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
        newName: String,
    ): ApiResult<Unit> = ApiResult.Success(Unit)

    suspend fun moveRecording(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
        targetFolder: String,
    ): ApiResult<Unit> = ApiResult.Success(Unit)
}

interface PlaybackSessionRepository {
    suspend fun startRecordingSession(
        baseUrl: ServerBaseUrl,
        recording: RecordingItem,
        capabilities: ClientMediaCapabilities,
        profileKey: PlayerProfileKey,
        startPositionSeconds: Int? = null,
    ): ApiResult<ActiveMediaSession.Recording>

    suspend fun stopRecordingSession(
        baseUrl: ServerBaseUrl,
        backendId: String,
        sessionId: String,
    ): ApiResult<Unit>

    suspend fun getRecordingTracks(
        baseUrl: ServerBaseUrl,
        sessionId: String,
    ): ApiResult<SessionTracksInventory>

    suspend fun selectRecordingSubtitle(
        baseUrl: ServerBaseUrl,
        backendId: String,
        sessionId: String,
        subtitleTrackId: String,
        streamBasePositionSeconds: Int,
        preferBitmapPng: Boolean,
    ): ApiResult<SubtitleSelectionResult>

    suspend fun getProgress(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<PlaybackProgress>

    suspend fun commitProgress(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
        sessionId: String,
        positionSeconds: Int,
        expectedRevision: Long,
        operationId: String,
    ): ApiResult<PlaybackProgress>

    suspend fun fetchTrickplayJpeg(
        baseUrl: ServerBaseUrl,
        sessionId: String,
        bucketSeconds: Int,
    ): ApiResult<ByteArray>

    suspend fun startLiveSession(
        baseUrl: ServerBaseUrl,
        channel: ChannelIdentity,
        capabilities: ClientMediaCapabilities,
    ): ApiResult<ActiveMediaSession.Live>

    suspend fun stopLiveSession(
        baseUrl: ServerBaseUrl,
        backendId: String,
        sessionId: String,
    ): ApiResult<Unit>

    /** Returns the ephemeral session-scoped Cookie header value (RAM-only) for Media3 OkHttpDataSource. */
    fun getActiveMediaCookieHeader(): String?

    /** Clears all ephemeral in-memory media cookies immediately. */
    fun clearActiveMediaCookie()
}
