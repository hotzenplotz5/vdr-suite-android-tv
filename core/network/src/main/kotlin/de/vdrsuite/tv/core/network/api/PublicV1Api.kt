package de.vdrsuite.tv.core.network.api

import de.vdrsuite.tv.core.network.dto.BackendCollectionDto
import de.vdrsuite.tv.core.network.dto.CapabilityDiscoveryDto
import de.vdrsuite.tv.core.network.dto.ChannelCollectionDto
import de.vdrsuite.tv.core.network.dto.ContinueWatchingResponseDto
import de.vdrsuite.tv.core.network.dto.ContractRootDto
import de.vdrsuite.tv.core.network.dto.DeviceCredentialIssuedDto
import de.vdrsuite.tv.core.network.dto.DeviceLiveSessionCreateDto
import de.vdrsuite.tv.core.network.dto.DeviceLiveSessionCreatedDto
import de.vdrsuite.tv.core.network.dto.DeviceLiveSessionStopDto
import de.vdrsuite.tv.core.network.dto.DevicePairingCreateInputDto
import de.vdrsuite.tv.core.network.dto.DevicePairingCreatedDto
import de.vdrsuite.tv.core.network.dto.DevicePairingStatusDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingSessionCreateDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingSessionCreatedDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingSessionStopDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingSessionTracksResponseDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingSubtitleSelectDto
import de.vdrsuite.tv.core.network.dto.EpgEventDetailDto
import de.vdrsuite.tv.core.network.dto.EpgNowNextDto
import de.vdrsuite.tv.core.network.dto.EpgTimerIntentCreateDto
import de.vdrsuite.tv.core.network.dto.EpgWindowDto
import de.vdrsuite.tv.core.network.dto.NativeTimerCreateDto
import de.vdrsuite.tv.core.network.dto.NativeTimerDirectDeleteDto
import de.vdrsuite.tv.core.network.dto.NativeTimerDirectUpdateDto
import de.vdrsuite.tv.core.network.dto.NativeTimersLiveListResponseDto
import de.vdrsuite.tv.core.network.dto.PlaybackProgressCommitDto
import de.vdrsuite.tv.core.network.dto.PlaybackProgressResponseDto
import de.vdrsuite.tv.core.network.dto.PublicRecordingActionRequestDto
import de.vdrsuite.tv.core.network.dto.PublicRecordingItemDto
import de.vdrsuite.tv.core.network.dto.RecentlyWatchedResponseDto
import de.vdrsuite.tv.core.network.dto.RecordingArtworkListResponseDto
import de.vdrsuite.tv.core.network.dto.RecordingsBrowseResponseDto
import de.vdrsuite.tv.core.network.dto.SearchTimerCreateDto
import de.vdrsuite.tv.core.network.dto.SearchTimerDto
import de.vdrsuite.tv.core.network.dto.SearchTimerMutationDto
import de.vdrsuite.tv.core.network.dto.SearchTimersListResponseDto
import de.vdrsuite.tv.core.network.dto.DurableOperationDto
import de.vdrsuite.tv.core.network.dto.NativeTimerActionResultDto
import de.vdrsuite.tv.core.network.dto.RecordingActionResultDto
import de.vdrsuite.tv.core.network.dto.RecordingActionValidationDto
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url

/**
 * Strictly typed Public API v1 HTTP surface for Phases A2 (Discovery + Device Pairing).
 * Uses `@Url` with validated `${baseUrl.normalizedUrl}/api/v1/...` so reverse-proxy prefixes
 * work reliably without trailing-slash ambiguity.
 */
interface PublicV1Api {

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getContractRoot(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String? = null,
    ): Response<ContractRootDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getCapabilities(
        @Url url: String,
    ): Response<CapabilityDiscoveryDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun createDevicePairing(
        @Url url: String,
        @Body body: DevicePairingCreateInputDto,
    ): Response<DevicePairingCreatedDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getDevicePairingStatus(
        @Url url: String,
        @Header("X-VDR-Suite-Pairing-Token") pairingToken: String,
    ): Response<DevicePairingStatusDto>

    /**
     * One-time credential issuance: MUST have NO request body, NO query params, NO If-Match,
     * NO Idempotency-Key, and MUST NEVER be blindly retried on uncertain network outcomes.
     */
    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun issueDeviceCredential(
        @Url url: String,
        @Header("X-VDR-Suite-Pairing-Token") pairingToken: String,
    ): Response<DeviceCredentialIssuedDto>

    // --- Phase A3: Backends, Channels & EPG ---

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun listBackends(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("limit") limit: Int,
        @Query("cursor") cursor: String? = null,
        @Query("sort") sort: String = "backendId",
        @Query("order") order: String = "asc",
    ): Response<BackendCollectionDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun listChannels(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
        @Query("limit") limit: Int,
        @Query("cursor") cursor: String? = null,
        @Query(value = "sort", encoded = true) sort: String = "backendId,channelNumber,channelId",
        @Query("order") order: String = "asc",
    ): Response<ChannelCollectionDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getEpgNowNext(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
        @Query("channelId") channelId: String,
        @Query("fromTime") fromTime: String? = null,
        @Query("limit") limit: Int = 2,
    ): Response<EpgNowNextDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getEpgWindow(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
        @Query("channelId") channelId: String,
        @Query("fromTime") fromTime: String,
        @Query("untilTime") untilTime: String,
        @Query("limit") limit: Int = 48,
        @Query("cursor") cursor: String? = null,
    ): Response<EpgWindowDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getEpgEvent(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
        @Query("channelId") channelId: String,
        @Query("eventId") eventId: String,
    ): Response<EpgEventDetailDto>

    // --- Phase A4: Recordings Browse, Detail & History ---

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun listRecordings(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
        @Query("view") view: String? = null,
        @Query("folderId") folderId: String? = null,
        @Query("limit") limit: Int = 100,
        @Query("cursor") cursor: String? = null,
        @Query("offset") offset: Int? = null,
        @Query("sort") sort: String? = null,
        @Query("order") order: String? = null,
    ): Response<RecordingsBrowseResponseDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getRecordingDetail(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
    ): Response<PublicRecordingItemDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getContinueWatching(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
    ): Response<ContinueWatchingResponseDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getRecentlyWatched(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
    ): Response<RecentlyWatchedResponseDto>

    // --- Phase A5: Device Recording & Live Playback Sessions ---

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun createRecordingPlaybackSession(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Body body: DeviceRecordingSessionCreateDto,
    ): Response<DeviceRecordingSessionCreatedDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun stopRecordingPlaybackSession(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Body body: DeviceRecordingSessionStopDto,
    ): Response<ResponseBody>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getRecordingTracks(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
    ): Response<DeviceRecordingSessionTracksResponseDto>

    @Headers("Cache-Control: no-store")
    @POST
    suspend fun selectRecordingSubtitle(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Body body: DeviceRecordingSubtitleSelectDto,
    ): Response<ResponseBody>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getRecordingProgress(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
        @Query("recordingId") recordingId: String,
    ): Response<PlaybackProgressResponseDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun commitRecordingProgress(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Body body: PlaybackProgressCommitDto,
    ): Response<PlaybackProgressResponseDto>

    @Headers("Accept: image/jpeg", "Cache-Control: no-store")
    @GET
    suspend fun getRecordingTrickplay(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("seconds") seconds: Int,
    ): Response<ResponseBody>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun createLivePlaybackSession(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Body body: DeviceLiveSessionCreateDto,
    ): Response<DeviceLiveSessionCreatedDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun stopLivePlaybackSession(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Body body: DeviceLiveSessionStopDto,
    ): Response<ResponseBody>

    // --- Phase A6: Native Timers, EPG Timer Intents & SearchTimers ---

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun listLiveNativeTimers(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
    ): Response<NativeTimersLiveListResponseDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun createNativeTimerDirect(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Body body: NativeTimerCreateDto,
    ): Response<NativeTimerActionResultDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun updateNativeTimerDirect(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
        @Body body: NativeTimerDirectUpdateDto,
    ): Response<NativeTimerActionResultDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun deleteNativeTimerDirect(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
        @Body body: NativeTimerDirectDeleteDto,
    ): Response<NativeTimerActionResultDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun createEpgTimerIntent(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Header("If-Match") ifMatch: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: EpgTimerIntentCreateDto,
    ): Response<DurableOperationDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun listSearchTimers(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backend") backend: String,
        @Query("limit") limit: Int = 100,
    ): Response<SearchTimersListResponseDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getSearchTimerDetail(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backend") backend: String,
    ): Response<SearchTimerDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun createSearchTimer(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backend") backend: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: SearchTimerCreateDto,
    ): Response<DurableOperationDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getRecordingArtworkList(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
    ): Response<RecordingArtworkListResponseDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getRecordingMarksRaw(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backendId") backendId: String,
    ): Response<ResponseBody>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun validateRecordingAction(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Body body: PublicRecordingActionRequestDto,
    ): Response<RecordingActionValidationDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun executeRecordingAction(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Header("If-Match") ifMatch: String,
        @Body body: PublicRecordingActionRequestDto,
    ): Response<RecordingActionResultDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @GET
    suspend fun getOperation(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
    ): Response<DurableOperationDto>

    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST
    suspend fun mutateSearchTimer(
        @Url url: String,
        @Header("Authorization") deviceAuthorization: String,
        @Query("backend") backend: String,
        @Header("If-Match") ifMatch: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: SearchTimerMutationDto,
    ): Response<DurableOperationDto>
}
