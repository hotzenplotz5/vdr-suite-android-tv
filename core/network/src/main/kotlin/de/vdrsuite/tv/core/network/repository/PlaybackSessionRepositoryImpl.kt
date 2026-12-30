package de.vdrsuite.tv.core.network.repository

import de.vdrsuite.tv.core.domain.model.ActiveMediaSession
import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.ClientMediaCapabilities
import de.vdrsuite.tv.core.domain.model.MediaPathSecurityValidator
import de.vdrsuite.tv.core.domain.model.MediaTrackInfo
import de.vdrsuite.tv.core.domain.model.PlaybackProgress
import de.vdrsuite.tv.core.domain.model.PlayerProfileKey
import de.vdrsuite.tv.core.domain.model.PresentationProfile
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.SessionTracksInventory
import de.vdrsuite.tv.core.domain.model.SubtitleSelectionResult
import de.vdrsuite.tv.core.domain.repository.PlaybackSessionRepository
import de.vdrsuite.tv.core.network.api.PublicV1Api
import de.vdrsuite.tv.core.network.dto.DeviceLiveSessionCreateDto
import de.vdrsuite.tv.core.network.dto.DeviceLiveSessionStopDto
import de.vdrsuite.tv.core.network.dto.DeviceMediaCapabilitiesDto
import de.vdrsuite.tv.core.network.dto.DevicePlayerProfileKeyDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingBitmapManifestDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingSessionCreateDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingSessionStopDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingSubtitleSelectDto
import de.vdrsuite.tv.core.network.dto.DeviceRecordingTrackItemDto
import de.vdrsuite.tv.core.network.dto.PlaybackProgressCommitDto
import de.vdrsuite.tv.core.network.dto.PublicV1ErrorMapper
import de.vdrsuite.tv.core.network.media.MediaSessionCookieStore
import de.vdrsuite.tv.core.security.DeviceVault
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaybackSessionRepositoryImpl @Inject constructor(
    private val api: PublicV1Api,
    private val deviceVault: DeviceVault,
    private val cookieStore: MediaSessionCookieStore,
    private val json: Json,
) : PlaybackSessionRepository {

    override suspend fun startRecordingSession(
        baseUrl: ServerBaseUrl,
        recording: RecordingItem,
        capabilities: ClientMediaCapabilities,
        profileKey: PlayerProfileKey,
        startPositionSeconds: Int?,
    ): ApiResult<ActiveMediaSession.Recording> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        cookieStore.clear()

        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions"
        val response = try {
            api.createRecordingPlaybackSession(
                url = url,
                deviceAuthorization = auth,
                body = DeviceRecordingSessionCreateDto(
                    backendId = recording.backendId,
                    recordingId = recording.recordingId,
                    capabilities = capabilities.toDto(),
                    startPositionSeconds = startPositionSeconds?.takeIf { it > 0 },
                    // Omit optional capabilityProfile unless server-verified (avoids 409 device_media_profile_unverified)
                    capabilityProfile = null,
                    nativeMediaAccess = true,
                ),
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (response.code() != 201) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }

        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere 201-Antwort bei Recording-MediaSession."))
        val session = body.mediaSession
        val profile = PresentationProfile.fromWireId(session.presentationProfileId)
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Unbekanntes Presentation-Profil '${session.presentationProfileId}'."),
            )

        val validatedMediaUrl = MediaPathSecurityValidator.resolveValidatedMediaUrl(
            baseUrl = baseUrl,
            sessionId = session.id,
            mediaPath = session.mediaPath,
            isLive = false,
        ) ?: run {
            stopRecordingSession(baseUrl, recording.backendId, session.id)
            return ApiResult.Failure(
                ApiError.ContractViolation("Medienpfad widerspricht dem VDR-Suite-Sicherheitsvertrag."),
            )
        }

        cookieStore.updateFromSessionResponse(
            sessionId = session.id,
            responseHeaders = response.headers(),
            nativeMediaCookie = body.nativeMediaAccess?.cookie,
        )

        return ApiResult.Success(
            ActiveMediaSession.Recording(
                sessionId = session.id,
                backendId = session.backendId,
                recordingId = session.recordingId,
                mediaUrl = validatedMediaUrl,
                profile = profile,
                title = recording.title,
                subtitle = recording.subtitle,
                durationSeconds = session.playback.durationSeconds ?: recording.durationSeconds.takeIf { recording.durationKnown },
                resumeSupported = session.playback.resume.supported,
                initialPositionSeconds = startPositionSeconds ?: 0,
            ),
        )
    }

    override suspend fun stopRecordingSession(
        baseUrl: ServerBaseUrl,
        backendId: String,
        sessionId: String,
    ): ApiResult<Unit> {
        cookieStore.clear()
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions/$sessionId/stop"
        val response = try {
            api.stopRecordingPlaybackSession(
                url = url,
                deviceAuthorization = auth,
                body = DeviceRecordingSessionStopDto(
                    operation = "stop",
                    backendId = backendId,
                    sessionId = sessionId,
                ),
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        return if (response.isSuccessful) {
            ApiResult.Success(Unit)
        } else {
            ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
    }

    override suspend fun getRecordingTracks(
        baseUrl: ServerBaseUrl,
        sessionId: String,
    ): ApiResult<SessionTracksInventory> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions/$sessionId/tracks"
        val response = try {
            api.getRecordingTracks(url = url, deviceAuthorization = auth)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
        val tracks = response.body()?.mediaSession?.tracks
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Track-Antwort."))

        return ApiResult.Success(
            SessionTracksInventory(
                sessionId = sessionId,
                audioTracks = tracks.audio.availableTracks.map { it.toDomain() },
                subtitleTracks = tracks.subtitles.availableTracks.map { it.toDomain() },
                subtitleOffSupported = tracks.subtitles.offSupported,
                bitmapSubtitleSupported = tracks.subtitles.bitmapSelectionSupported,
            ),
        )
    }

    override suspend fun selectRecordingSubtitle(
        baseUrl: ServerBaseUrl,
        backendId: String,
        sessionId: String,
        subtitleTrackId: String,
        streamBasePositionSeconds: Int,
        preferBitmapPng: Boolean,
    ): ApiResult<SubtitleSelectionResult> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions/$sessionId/subtitles"
        val response = try {
            api.selectRecordingSubtitle(
                url = url,
                deviceAuthorization = auth,
                body = DeviceRecordingSubtitleSelectDto(
                    operation = "select-subtitle-track",
                    backendId = backendId,
                    sessionId = sessionId,
                    subtitleTrackId = subtitleTrackId,
                    streamBasePositionSeconds = streamBasePositionSeconds.coerceAtLeast(0),
                    deliveryFormat = when {
                        subtitleTrackId == "off" -> null
                        preferBitmapPng -> "bitmap-png"
                        else -> "webvtt"
                    },
                ),
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (!response.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
        if (subtitleTrackId == "off") {
            return ApiResult.Success(SubtitleSelectionResult.Off)
        }

        val contentType = response.headers()["Content-Type"].orEmpty().lowercase()
        val rawBody = response.body()?.string().orEmpty()
        return when {
            contentType.contains("text/vtt") -> ApiResult.Success(SubtitleSelectionResult.WebVtt(rawBody))
            else -> {
                val manifest = runCatching {
                    json.decodeFromString<DeviceRecordingBitmapManifestDto>(rawBody)
                }.getOrNull()
                if (manifest?.basePath != null) {
                    ApiResult.Success(
                        SubtitleSelectionResult.BitmapManifest(
                            trackId = manifest.subtitleTrackId ?: subtitleTrackId,
                            basePath = manifest.basePath,
                        ),
                    )
                } else {
                    ApiResult.Success(SubtitleSelectionResult.Off)
                }
            }
        }
    }

    override suspend fun getProgress(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
    ): ApiResult<PlaybackProgress> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions/progress"
        val response = try {
            api.getRecordingProgress(url = url, deviceAuthorization = auth, backendId = backendId, recordingId = recordingId)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Progress-Antwort."))
        return ApiResult.Success(
            PlaybackProgress(
                backendId = body.backendId,
                recordingId = body.recordingId,
                hasProgress = body.hasProgress,
                positionSeconds = body.positionSeconds,
                revision = body.revision,
                durationSeconds = body.durationSeconds,
                resumeSupport = body.resumeSupport,
            ),
        )
    }

    override suspend fun commitProgress(
        baseUrl: ServerBaseUrl,
        backendId: String,
        recordingId: String,
        sessionId: String,
        positionSeconds: Int,
        expectedRevision: Long,
        operationId: String,
    ): ApiResult<PlaybackProgress> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions/progress"
        val response = try {
            api.commitRecordingProgress(
                url = url,
                deviceAuthorization = auth,
                body = PlaybackProgressCommitDto(
                    backendId = backendId,
                    recordingId = recordingId,
                    operationId = operationId,
                    sessionId = sessionId,
                    positionSeconds = positionSeconds.coerceAtLeast(0),
                    expectedRevision = expectedRevision,
                ),
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Progress-Commit-Antwort."))
        return ApiResult.Success(
            PlaybackProgress(
                backendId = body.backendId,
                recordingId = body.recordingId,
                hasProgress = body.hasProgress,
                positionSeconds = body.positionSeconds,
                revision = body.revision,
                durationSeconds = body.durationSeconds,
                resumeSupport = body.resumeSupport,
            ),
        )
    }

    override suspend fun fetchTrickplayJpeg(
        baseUrl: ServerBaseUrl,
        sessionId: String,
        bucketSeconds: Int,
    ): ApiResult<ByteArray> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val quantized = (bucketSeconds.coerceAtLeast(0) / 10) * 10
        val url = "${baseUrl.normalizedUrl}/api/v1/recording-playback-sessions/$sessionId/trickplay"
        val response = try {
            api.getRecordingTrickplay(url = url, deviceAuthorization = auth, seconds = quantized)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        if (!response.isSuccessful) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
        val bytes = response.body()?.bytes()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere Trickplay-JPEG-Antwort."))
        return ApiResult.Success(bytes)
    }

    override suspend fun startLiveSession(
        baseUrl: ServerBaseUrl,
        channel: ChannelIdentity,
        capabilities: ClientMediaCapabilities,
    ): ApiResult<ActiveMediaSession.Live> {
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        cookieStore.clear()

        val url = "${baseUrl.normalizedUrl}/api/v1/live-playback-sessions"
        val response = try {
            api.createLivePlaybackSession(
                url = url,
                deviceAuthorization = auth,
                body = DeviceLiveSessionCreateDto(
                    resourceKind = "live-channel",
                    backendId = channel.backendId,
                    channelId = channel.channelId,
                    capabilities = capabilities.toDto(),
                ),
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (response.code() != 201) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()),
            )
        }

        val body = response.body()
            ?: return ApiResult.Failure(ApiError.ContractViolation("Leere 201-Antwort bei Live-MediaSession."))
        val session = body.mediaSession
        val profile = PresentationProfile.fromWireId(session.profile ?: session.presentationProfileId)
            ?: PresentationProfile.LIVE_PROGRESSIVE_FMP4

        val validatedMediaUrl = MediaPathSecurityValidator.resolveValidatedMediaUrl(
            baseUrl = baseUrl,
            sessionId = session.id,
            mediaPath = session.mediaPath,
            isLive = true,
        ) ?: run {
            stopLiveSession(baseUrl, channel.backendId, session.id)
            return ApiResult.Failure(
                ApiError.ContractViolation("Live-Medienpfad widerspricht dem VDR-Suite-Sicherheitsvertrag."),
            )
        }

        cookieStore.updateFromSessionResponse(
            sessionId = session.id,
            responseHeaders = response.headers(),
            nativeMediaCookie = body.nativeMediaAccess?.cookie,
        )

        return ApiResult.Success(
            ActiveMediaSession.Live(
                sessionId = session.id,
                backendId = session.backendId.ifBlank { channel.backendId },
                channelId = session.channelId.ifBlank { channel.channelId },
                channelNumber = channel.channelNumber,
                mediaUrl = validatedMediaUrl,
                profile = profile,
                title = "${channel.channelNumber} · ${channel.name}",
                subtitle = channel.groupName,
            ),
        )
    }

    override suspend fun stopLiveSession(
        baseUrl: ServerBaseUrl,
        backendId: String,
        sessionId: String,
    ): ApiResult<Unit> {
        cookieStore.clear()
        val auth = readAuthHeader() ?: return missingCredentialFailure()
        val url = "${baseUrl.normalizedUrl}/api/v1/live-playback-sessions/$sessionId/stop"
        val response = try {
            api.stopLivePlaybackSession(
                url = url,
                deviceAuthorization = auth,
                body = DeviceLiveSessionStopDto(
                    operation = "stop",
                    resourceKind = "live-channel",
                    backendId = backendId,
                    sessionId = sessionId,
                ),
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }
        return if (response.isSuccessful) {
            ApiResult.Success(Unit)
        } else {
            ApiResult.Failure(PublicV1ErrorMapper.mapHttpError(response.code(), response.errorBody()?.string()))
        }
    }

    override fun getActiveMediaCookieHeader(): String? = cookieStore.getCookieHeaderForActiveSession()

    override fun clearActiveMediaCookie() = cookieStore.clear()

    private suspend fun readAuthHeader(): String? =
        deviceVault.read().getOrNull()?.toAuthorizationHeaderValue()

    private fun missingCredentialFailure(): ApiResult.Failure = ApiResult.Failure(
        ApiError.Http(
            httpStatus = 401,
            errorCode = "missing_credential",
            userMessage = "Kein gespeichertes Geräte-Credential vorhanden.",
        ),
    )

    private fun ClientMediaCapabilities.toDto() = DeviceMediaCapabilitiesDto(
        protocols = protocols,
        containers = containers,
        videoCodecs = videoCodecs,
        audioCodecs = audioCodecs,
        supportsByteRanges = supportsByteRanges,
        maxVideoWidth = maxVideoWidth,
        maxVideoHeight = maxVideoHeight,
        maxAudioChannels = maxAudioChannels,
    )

    private fun DeviceRecordingTrackItemDto.toDomain() = MediaTrackInfo(
        id = id,
        language = language,
        label = label,
        codec = codec,
        channels = channels,
        layout = layout,
        format = format,
        selectable = selectable,
        selected = selected,
        isDefault = isDefault,
        forced = forced,
        supportsBitmapPng = bitmapDeliveryFormat == "bitmap-png" || deliveryFormat == "bitmap-png",
    )
}
