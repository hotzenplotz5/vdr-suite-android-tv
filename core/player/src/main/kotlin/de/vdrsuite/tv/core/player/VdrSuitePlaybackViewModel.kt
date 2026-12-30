package de.vdrsuite.tv.core.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import de.vdrsuite.tv.core.domain.model.ActiveMediaSession
import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.AppBuildInfo
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.EpgNowNextResult
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.SessionTracksInventory
import de.vdrsuite.tv.core.domain.model.SubtitleSelectionResult
import de.vdrsuite.tv.core.domain.repository.EpgRepository
import de.vdrsuite.tv.core.domain.repository.PlaybackSessionRepository
import de.vdrsuite.tv.core.domain.repository.RecordingsRepository
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
import de.vdrsuite.tv.core.security.ServerBaseUrlValidator
import de.vdrsuite.tv.core.security.UrlValidationResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

data class PlaybackUiState(
    val isOverlayVisible: Boolean = false,
    val isPreparing: Boolean = false,
    val activeSession: ActiveMediaSession? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null,
    val tracks: SessionTracksInventory? = null,
    val activeSubtitleTrackId: String = "off",
    val activeSubtitleText: String? = null,
    val trickplayJpeg: ByteArray? = null,
    val trickplayBucketSeconds: Int? = null,
    // Live decoded media quality badges (e.g. "1080p · H.264 · 50 fps", "AC3 5.1")
    val videoQualityBadge: String? = null,
    val audioQualityBadge: String? = null,
    val recordingMarksMs: List<Long> = emptyList(),
    val seekFeedbackText: String? = null,
    // Live-TV zapping & Mini-EPG OSD
    val liveCurrentChannel: ChannelIdentity? = null,
    val liveChannels: List<ChannelIdentity> = emptyList(),
    val liveNowNext: EpgNowNextResult? = null,
    val isZappingPending: Boolean = false,
    val hudWakeNonce: Long = 0L,
)

/**
 * Single Playback Owner for VDR-Suite Android TV (Phase A5):
 * - Owns the single Media3 `ExoPlayer` instance and active VDR-Suite MediaSession.
 * - Uses an isolated `OkHttpDataSource` carrying ONLY the ephemeral `vdr_suite_media` session cookie
 *   (NEVER control-plane `Authorization: VDR-Suite-Device`).
 * - Commits measured decoder progress (`expectedRevision` + unique `operationId`) for recordings.
 * - Guarantees clean `POST .../stop` teardown on Back/Stop/Error/Session switch.
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class VdrSuitePlaybackViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val serverConfigRepository: ServerConfigRepository,
    private val playbackRepository: PlaybackSessionRepository,
    private val recordingsRepository: RecordingsRepository,
    private val epgRepository: EpgRepository,
    private val capabilityProbe: HardwareCapabilityProbe,
    private val buildInfo: AppBuildInfo,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    /**
     * Dedicated media OkHttpClient: never follows redirects, never attaches control-plane auth,
     * only injects the ephemeral session-scoped `vdr_suite_media` Cookie header.
     */
    private val mediaOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
            val cookie = playbackRepository.getActiveMediaCookieHeader()
            if (cookie != null) {
                builder.header("Cookie", cookie)
            }
            // VDR-Suite `/recording/stream.ts` (progressive-direct) strictly requires a single Range header.
            // Media3's OkHttpDataSource omits Range on initial byte-0 unbounded reads -> add `bytes=0-`.
            if (original.url.encodedPath.endsWith("/recording/stream.ts") && original.header("Range") == null) {
                builder.header("Range", "bytes=0-")
            }
            chain.proceed(builder.build())
        }
        .build()

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(
        context,
        DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF),
    )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        .build()

    private val sessionMutex = Mutex()
    private var activeBaseUrl: ServerBaseUrl? = null
    private var activeRecordingItem: RecordingItem? = null
    private var streamBasePositionMs: Long = 0L
    private var pendingSeekTargetMs: Long? = null
    private var progressRevision: Long = 0L
    private var lastCommittedSeconds: Int = -1
    private var webVttCues: List<WebVttCue> = emptyList()
    private var positionTickerJob: Job? = null
    private var trickplayJob: Job? = null
    private var sessionJob: Job? = null
    private var seekRestartJob: Job? = null
    private var zapDebounceJob: Job? = null
    private var liveEpgJob: Job? = null
    private var seekFeedbackJob: Job? = null
    private var liveChannelList: List<ChannelIdentity> = emptyList()
    private var liveChannelIndex: Int = -1
    private var knownRecordingDurationMs: Long = 0L
    private var lastSeekDirection: Int = 0
    private var lastSeekTimestampMs: Long = 0L
    private var consecutiveSeekCount: Int = 0
    @Volatile
    private var desiredTuneGeneration: Long = 0L

    init {
        exoPlayer.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _uiState.update { it.copy(isPlaying = isPlaying) }
                    if (!isPlaying) {
                        commitCurrentRecordingProgressIfNeeded()
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        val exoDur = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                        val effectiveDuration = maxOf(knownRecordingDurationMs, streamBasePositionMs + exoDur)
                        _uiState.update {
                            it.copy(
                                isPreparing = false,
                                durationMs = if (effectiveDuration > 0L) effectiveDuration else it.durationMs,
                            )
                        }
                    } else if (playbackState == Player.STATE_ENDED) {
                        commitCurrentRecordingProgressIfNeeded()
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    updateMediaQualityBadges(tracks)
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    updateMediaQualityBadges(exoPlayer.currentTracks, fallbackVideoSize = videoSize)
                }

                override fun onPlayerError(error: PlaybackException) {
                    // Never overwrite a real playback error with a late stop error
                    val codeName = error.errorCodeName
                    val httpCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                    val profile = _uiState.value.activeSession?.profile?.wireId
                    val detail = buildString {
                        append("Media3-Wiedergabefehler ($codeName")
                        if (httpCode != null) append(" · HTTP $httpCode")
                        if (profile != null) append(" · Profil $profile")
                        append(").")
                    }
                    _uiState.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = false,
                            errorMessage = detail,
                        )
                    }
                }
            },
        )
    }

    fun playRecording(recording: RecordingItem, resumeFromSaved: Boolean) {
        val generation = ++desiredTuneGeneration
        zapDebounceJob?.cancel()
        seekRestartJob?.cancel()
        sessionJob?.cancel()
        sessionJob = viewModelScope.launch {
            sessionMutex.withLock {
                stopCurrentSessionInternal(closeOverlay = false)
                if (generation != desiredTuneGeneration) return@withLock

                val baseUrl = resolveBaseUrl() ?: return@withLock
                activeBaseUrl = baseUrl
                activeRecordingItem = recording
                streamBasePositionMs = 0L
                pendingSeekTargetMs = null

                _uiState.update {
                    it.copy(
                        isOverlayVisible = true,
                        isPreparing = true,
                        errorMessage = null,
                        tracks = null,
                        activeSubtitleTrackId = "off",
                        activeSubtitleText = null,
                        trickplayJpeg = null,
                        trickplayBucketSeconds = null,
                    )
                }

                // Read existing progress revision before creating session
                var startPos: Int? = null
                progressRevision = 0L
                lastCommittedSeconds = -1
                val progressRes = playbackRepository.getProgress(baseUrl, recording.backendId, recording.recordingId)
                if (progressRes is ApiResult.Success) {
                    progressRevision = progressRes.value.revision
                    if (resumeFromSaved && progressRes.value.hasProgress && progressRes.value.positionSeconds > 0) {
                        startPos = progressRes.value.positionSeconds
                    }
                }

                var created = withContext(NonCancellable) {
                    playbackRepository.startRecordingSession(
                        baseUrl = baseUrl,
                        recording = recording,
                        capabilities = capabilityProbe.probeRecordingCapabilities(
                            preferFmp4ForSeek = startPos != null && startPos > 0,
                        ),
                        profileKey = capabilityProbe.buildProfileKey(),
                        startPositionSeconds = startPos,
                    )
                }

                // If server does not support server-side startPositionSeconds for this profile,
                // start cleanly from the beginning without stalling playback.
                if (created is ApiResult.Failure &&
                    startPos != null &&
                    startPos > 0 &&
                    generation == desiredTuneGeneration &&
                    (
                        created.error.errorCode?.contains("resume", ignoreCase = true) == true ||
                            created.error.httpStatus in setOf(409, 422)
                        )
                ) {
                    created = withContext(NonCancellable) {
                        playbackRepository.startRecordingSession(
                            baseUrl = baseUrl,
                            recording = recording,
                            capabilities = capabilityProbe.probeRecordingCapabilities(),
                            profileKey = capabilityProbe.buildProfileKey(),
                            startPositionSeconds = null,
                        )
                    }
                }

                when (val result = created) {
                    is ApiResult.Failure -> {
                        if (generation == desiredTuneGeneration) {
                            _uiState.update {
                                it.copy(
                                    isPreparing = false,
                                    errorMessage = result.error.userMessage,
                                )
                            }
                        }
                    }

                    is ApiResult.Success -> {
                        if (generation != desiredTuneGeneration) {
                            withContext(NonCancellable) {
                                playbackRepository.stopRecordingSession(
                                    baseUrl,
                                    result.value.backendId,
                                    result.value.sessionId,
                                )
                            }
                            return@withLock
                        }
                        val session = result.value.copy(initialProgressRevision = progressRevision)
                        val totalDurationSec = maxOf(
                            session.durationSeconds ?: 0,
                            recording.durationSeconds ?: 0,
                        )
                        knownRecordingDurationMs = totalDurationSec.toLong() * 1000L
                        streamBasePositionMs = session.initialPositionSeconds.toLong().coerceAtLeast(0L) * 1000L
                        pendingSeekTargetMs = null
                        _uiState.update {
                            it.copy(
                                activeSession = session,
                                positionMs = streamBasePositionMs,
                                durationMs = knownRecordingDurationMs,
                                recordingMarksMs = emptyList(),
                                seekFeedbackText = null,
                            )
                        }
                        prepareExoPlayer(session)
                        startPositionTicker()
                        loadTracksForSession(baseUrl, session.sessionId)
                        loadRecordingMarks(baseUrl, recording.backendId, recording.recordingId)
                    }
                }
            }
        }
    }

    fun playLiveChannel(
        channel: ChannelIdentity,
        channelList: List<ChannelIdentity> = emptyList(),
    ) {
        if (channelList.isNotEmpty()) {
            liveChannelList = channelList
            liveChannelIndex = channelList.indexOfFirst {
                it.backendId == channel.backendId && it.channelId == channel.channelId
            }
        }
        val generation = ++desiredTuneGeneration
        zapDebounceJob?.cancel()
        seekRestartJob?.cancel()
        tuneLiveChannelNow(channel, generation)
    }

    /**
     * Rapid CH+ / CH- zapping with 500ms debounce and generation-tracked tuner serialization:
     * immediately updates the bottom Mini-EPG OSD banner so the user can skip across
     * multiple channels smoothly without leaking VDR tuner sessions on the server.
     */
    fun zapChannel(delta: Int) {
        if (liveChannelList.size <= 1) return
        val currentIdx = if (liveChannelIndex in liveChannelList.indices) {
            liveChannelIndex
        } else {
            val cur = _uiState.value.liveCurrentChannel
            liveChannelList.indexOfFirst { it.channelId == cur?.channelId && it.backendId == cur.backendId }
                .coerceAtLeast(0)
        }
        val nextIdx = Math.floorMod(currentIdx + delta, liveChannelList.size)
        liveChannelIndex = nextIdx
        val targetChannel = liveChannelList[nextIdx]
        val generation = ++desiredTuneGeneration

        _uiState.update {
            it.copy(
                liveCurrentChannel = targetChannel,
                liveNowNext = null,
                isZappingPending = true,
                errorMessage = null,
                hudWakeNonce = it.hudWakeNonce + 1,
            )
        }

        // Load Mini-EPG immediately for the previewed channel
        activeBaseUrl?.let { base -> fetchLiveNowNext(base, targetChannel) }

        // Debounce actual VDR tuner STOP -> CREATE by 500ms
        zapDebounceJob?.cancel()
        zapDebounceJob = viewModelScope.launch {
            delay(500L)
            if (generation == desiredTuneGeneration) {
                tuneLiveChannelNow(targetChannel, generation)
            }
        }
    }

    /**
     * VDR-style Live-TV group jump (D-Pad Left/Right):
     * jumps directly to the first channel of the previous/next VDR channel group.
     */
    fun zapGroup(delta: Int) {
        val groups = liveChannelList
            .map { it.groupName.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (groups.size <= 1) {
            zapChannel(delta)
            return
        }
        val currentGroup = _uiState.value.liveCurrentChannel?.groupName?.trim().orEmpty()
        val curGroupIdx = groups.indexOfFirst { it.equals(currentGroup, ignoreCase = true) }.coerceAtLeast(0)
        val nextGroupIdx = Math.floorMod(curGroupIdx + delta, groups.size)
        val targetGroup = groups[nextGroupIdx]
        val targetIdx = liveChannelList.indexOfFirst { it.groupName.trim().equals(targetGroup, ignoreCase = true) }
        if (targetIdx !in liveChannelList.indices) return

        liveChannelIndex = targetIdx
        val targetChannel = liveChannelList[targetIdx]
        val generation = ++desiredTuneGeneration

        _uiState.update {
            it.copy(
                liveCurrentChannel = targetChannel,
                liveNowNext = null,
                isZappingPending = true,
                errorMessage = null,
                hudWakeNonce = it.hudWakeNonce + 1,
            )
        }

        activeBaseUrl?.let { base -> fetchLiveNowNext(base, targetChannel) }

        zapDebounceJob?.cancel()
        zapDebounceJob = viewModelScope.launch {
            delay(500L)
            if (generation == desiredTuneGeneration) {
                tuneLiveChannelNow(targetChannel, generation)
            }
        }
    }

    private fun tuneLiveChannelNow(channel: ChannelIdentity, generation: Long) {
        sessionJob?.cancel()
        sessionJob = viewModelScope.launch {
            sessionMutex.withLock {
                // Always stop the previous session non-cancellably so VDR frees the tuner immediately
                stopCurrentSessionInternal(closeOverlay = false, preserveLiveOsd = true)
                if (generation != desiredTuneGeneration) return@withLock

                val baseUrl = resolveBaseUrl() ?: return@withLock
                activeBaseUrl = baseUrl

                _uiState.update {
                    it.copy(
                        isOverlayVisible = true,
                        isPreparing = true,
                        isZappingPending = false,
                        liveCurrentChannel = channel,
                        liveChannels = liveChannelList,
                        errorMessage = null,
                        tracks = null,
                        activeSubtitleTrackId = "off",
                        activeSubtitleText = null,
                        trickplayJpeg = null,
                        trickplayBucketSeconds = null,
                        hudWakeNonce = it.hudWakeNonce + 1,
                    )
                }

                fetchLiveNowNext(baseUrl, channel)

                val caps = capabilityProbe.probeLiveCapabilities()
                var created = withContext(NonCancellable) {
                    playbackRepository.startLiveSession(
                        baseUrl = baseUrl,
                        channel = channel,
                        capabilities = caps,
                    )
                }

                // If VDR is still releasing the previous DVB tuner (HTTP 503/409), wait briefly and retry once
                val firstErrorStatus = (created as? ApiResult.Failure)?.error?.httpStatus
                if (firstErrorStatus in setOf(503, 409) && generation == desiredTuneGeneration) {
                    delay(450L)
                    if (generation == desiredTuneGeneration) {
                        created = withContext(NonCancellable) {
                            playbackRepository.startLiveSession(
                                baseUrl = baseUrl,
                                channel = channel,
                                capabilities = caps,
                            )
                        }
                    }
                }

                when (val result = created) {
                    is ApiResult.Failure -> {
                        if (generation == desiredTuneGeneration) {
                            _uiState.update {
                                it.copy(
                                    isPreparing = false,
                                    errorMessage = result.error.userMessage,
                                )
                            }
                        }
                    }

                    is ApiResult.Success -> {
                        // If the user already zapped further while VDR was tuning, stop this stale session!
                        if (generation != desiredTuneGeneration) {
                            withContext(NonCancellable) {
                                playbackRepository.stopLiveSession(
                                    baseUrl,
                                    result.value.backendId,
                                    result.value.sessionId,
                                )
                            }
                            return@withLock
                        }
                        val session = result.value
                        _uiState.update {
                            it.copy(
                                activeSession = session,
                                durationMs = 0L,
                                hudWakeNonce = it.hudWakeNonce + 1,
                            )
                        }
                        prepareExoPlayer(session)
                        startPositionTicker()
                    }
                }
            }
        }
    }

    private fun fetchLiveNowNext(baseUrl: ServerBaseUrl, channel: ChannelIdentity) {
        liveEpgJob?.cancel()
        liveEpgJob = viewModelScope.launch {
            val res = epgRepository.getNowNext(
                baseUrl = baseUrl,
                backendId = channel.backendId,
                channelId = channel.channelId,
                fromEpochSeconds = System.currentTimeMillis() / 1000L,
            )
            if (res is ApiResult.Success &&
                _uiState.value.liveCurrentChannel?.channelId == channel.channelId
            ) {
                _uiState.update { it.copy(liveNowNext = res.value) }
            }
        }
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
    }

    fun seekBySeconds(deltaSeconds: Int) {
        val session = _uiState.value.activeSession as? ActiveMediaSession.Recording ?: return
        val currentMs = currentRecordingPositionMs()
        val rawTarget = (currentMs + deltaSeconds * 1000L).coerceAtLeast(0L)
        seekToAbsoluteRecordingPositionMs(
            session = session,
            rawTargetMs = rawTarget,
            feedbackLabel = formatStepLabel(deltaSeconds),
        )
    }

    /**
     * Progressive TV scrubbing on repeated or held D-Pad Left/Right:
     * escalates smoothly through 30s -> 1m -> 3m -> 5m -> 10m steps.
     */
    fun stepSeekProgressive(direction: Int) {
        val dir = if (direction >= 0) 1 else -1
        val now = System.currentTimeMillis()
        if (dir == lastSeekDirection && (now - lastSeekTimestampMs) <= 1_200L) {
            consecutiveSeekCount++
        } else {
            consecutiveSeekCount = 1
        }
        lastSeekDirection = dir
        lastSeekTimestampMs = now

        val stepSeconds = when {
            consecutiveSeekCount <= 2 -> 30
            consecutiveSeekCount <= 4 -> 60
            consecutiveSeekCount <= 6 -> 180
            consecutiveSeekCount <= 8 -> 300
            else -> 600
        }
        seekBySeconds(dir * stepSeconds)
    }

    /**
     * Jumps to the next (+1) or previous (-1) VDR cut/chapter mark if available;
     * otherwise falls back to a +/- 3-minute jump.
     */
    fun jumpToAdjacentMark(direction: Int) {
        val session = _uiState.value.activeSession as? ActiveMediaSession.Recording ?: return
        val marks = _uiState.value.recordingMarksMs
        if (marks.isEmpty()) {
            seekBySeconds(if (direction >= 0) 180 else -180)
            return
        }
        val currentMs = currentRecordingPositionMs()
        val targetMs = if (direction >= 0) {
            marks.firstOrNull { it > currentMs + 2_000L }
        } else {
            marks.lastOrNull { it < currentMs - 3_000L }
        }
        if (targetMs == null) {
            showSeekFeedback(if (direction >= 0) "Keine weitere Marke" else "Keine vorherige Marke")
            return
        }
        val arrow = if (direction >= 0) "⏭" else "⏮"
        seekToAbsoluteRecordingPositionMs(
            session = session,
            rawTargetMs = targetMs,
            feedbackLabel = "$arrow Marke ${formatShortTime(targetMs / 1000L)}",
        )
    }

    private fun currentRecordingPositionMs(): Long =
        pendingSeekTargetMs ?: (streamBasePositionMs + exoPlayer.currentPosition.coerceAtLeast(0L))

    /**
     * Hybrid Recording Seek:
     * - For progressive streams or targets inside the already-remuxed HLS window, seeks instantly via ExoPlayer.
     * - For HLS targets outside the currently available EVENT playlist window (e.g. +5m / +10m / cut marks
     *   or backward before streamBasePositionMs), updates the UI & Trickplay preview immediately and
     *   restarts the VDR-Suite HLS session at `startPositionSeconds` after a short 600ms debounce.
     */
    private fun seekToAbsoluteRecordingPositionMs(
        session: ActiveMediaSession.Recording,
        rawTargetMs: Long,
        feedbackLabel: String,
    ) {
        val exoDur = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val maxDur = maxOf(knownRecordingDurationMs, streamBasePositionMs + exoDur)
        val safeMax = if (maxDur > 3_000L) maxDur - 2_000L else maxDur
        val targetMs = if (safeMax > 0L) rawTargetMs.coerceIn(0L, safeMax) else rawTargetMs.coerceAtLeast(0L)

        showSeekFeedback(feedbackLabel)
        _uiState.update { it.copy(positionMs = targetMs) }
        requestTrickplayPreview(session.sessionId, (targetMs / 1000L).toInt())

        if (!session.profile.isHls) {
            exoPlayer.seekTo(targetMs)
            return
        }

        val windowStartMs = streamBasePositionMs
        val windowEndMs = streamBasePositionMs + exoDur
        val withinLocalHlsWindow = pendingSeekTargetMs == null &&
            exoDur > 0L &&
            targetMs >= windowStartMs &&
            targetMs <= (windowEndMs - 2_000L)

        if (withinLocalHlsWindow) {
            exoPlayer.seekTo((targetMs - streamBasePositionMs).coerceAtLeast(0L))
            return
        }

        // Only attempt server-side HLS restart when the server explicitly advertised resume support;
        // otherwise never kill active playback with a doomed 409 recording_resume_sync_profile_unavailable.
        if (!session.resumeSupported) {
            val clampedLocalMs = if (exoDur > 0L) {
                (targetMs - streamBasePositionMs).coerceIn(0L, (exoDur - 1_000L).coerceAtLeast(0L))
            } else {
                0L
            }
            if (exoDur > 0L) {
                exoPlayer.seekTo(clampedLocalMs)
            }
            val actualPosMs = streamBasePositionMs + clampedLocalMs
            _uiState.update { it.copy(positionMs = actualPosMs) }
            showSeekFeedback("Pufferende ${formatShortTime(actualPosMs / 1000L)} (HLS ohne Server-Sprung)")
            return
        }

        pendingSeekTargetMs = targetMs
        val generation = ++desiredTuneGeneration
        seekRestartJob?.cancel()
        seekRestartJob = viewModelScope.launch {
            delay(600L)
            if (generation == desiredTuneGeneration) {
                restartRecordingSessionAt(targetMs = targetMs, generation = generation)
            }
        }
    }

    private fun restartRecordingSessionAt(targetMs: Long, generation: Long) {
        sessionJob?.cancel()
        sessionJob = viewModelScope.launch {
            sessionMutex.withLock {
                if (generation != desiredTuneGeneration) return@withLock
                val recording = activeRecordingItem ?: return@withLock
                val baseUrl = activeBaseUrl ?: resolveBaseUrl() ?: return@withLock
                val previous = _uiState.value.activeSession as? ActiveMediaSession.Recording
                val targetSeconds = (targetMs / 1000L).toInt().coerceAtLeast(0)

                positionTickerJob?.cancel()
                trickplayJob?.cancel()
                webVttCues = emptyList()
                exoPlayer.stop()
                exoPlayer.clearMediaItems()

                _uiState.update {
                    it.copy(
                        isPreparing = true,
                        isPlaying = false,
                        positionMs = targetMs,
                        errorMessage = null,
                    )
                }

                if (previous != null) {
                    withContext(NonCancellable) {
                        playbackRepository.stopRecordingSession(baseUrl, previous.backendId, previous.sessionId)
                    }
                }
                if (generation != desiredTuneGeneration) return@withLock

                val created = withContext(NonCancellable) {
                    playbackRepository.startRecordingSession(
                        baseUrl = baseUrl,
                        recording = recording,
                        capabilities = capabilityProbe.probeRecordingCapabilities(
                            preferFmp4ForSeek = targetSeconds > 0,
                        ),
                        profileKey = capabilityProbe.buildProfileKey(),
                        startPositionSeconds = targetSeconds.takeIf { it > 0 },
                    )
                }

                when (created) {
                    is ApiResult.Failure -> {
                        if (generation == desiredTuneGeneration) {
                            pendingSeekTargetMs = null
                            _uiState.update {
                                it.copy(
                                    isPreparing = false,
                                    errorMessage = "Sprung auf ${formatShortTime(targetSeconds.toLong())} fehlgeschlagen: ${created.error.userMessage}",
                                )
                            }
                        }
                    }

                    is ApiResult.Success -> {
                        if (generation != desiredTuneGeneration) {
                            withContext(NonCancellable) {
                                playbackRepository.stopRecordingSession(
                                    baseUrl,
                                    created.value.backendId,
                                    created.value.sessionId,
                                )
                            }
                            return@withLock
                        }
                        val session = created.value.copy(initialProgressRevision = progressRevision)
                        val totalDurationSec = maxOf(
                            session.durationSeconds ?: 0,
                            recording.durationSeconds ?: 0,
                        )
                        if (totalDurationSec > 0) {
                            knownRecordingDurationMs = totalDurationSec.toLong() * 1000L
                        }
                        streamBasePositionMs = session.initialPositionSeconds.toLong().coerceAtLeast(0L) * 1000L
                        pendingSeekTargetMs = null
                        _uiState.update {
                            it.copy(
                                activeSession = session,
                                positionMs = streamBasePositionMs,
                                durationMs = if (knownRecordingDurationMs > 0L) knownRecordingDurationMs else it.durationMs,
                            )
                        }
                        prepareExoPlayer(session)
                        startPositionTicker()
                        loadTracksForSession(baseUrl, session.sessionId)
                    }
                }
            }
        }
    }

    private fun loadRecordingMarks(baseUrl: ServerBaseUrl, backendId: String, recordingId: String) {
        viewModelScope.launch {
            val res = recordingsRepository.getRecordingMarksMs(baseUrl, backendId, recordingId)
            if (res is ApiResult.Success) {
                _uiState.update { it.copy(recordingMarksMs = res.value) }
            }
        }
    }

    private fun showSeekFeedback(text: String) {
        seekFeedbackJob?.cancel()
        _uiState.update { it.copy(seekFeedbackText = text) }
        seekFeedbackJob = viewModelScope.launch {
            delay(1_800L)
            _uiState.update { it.copy(seekFeedbackText = null) }
        }
    }

    private fun formatStepLabel(deltaSeconds: Int): String {
        val abs = kotlin.math.abs(deltaSeconds)
        val prefix = if (deltaSeconds >= 0) "⏩ +" else "⏪ -"
        return when {
            abs >= 60 -> "$prefix${abs / 60} Min."
            else -> "$prefix${abs}s"
        }
    }

    fun selectSubtitleTrack(trackId: String, preferBitmapPng: Boolean = false) {
        val session = _uiState.value.activeSession as? ActiveMediaSession.Recording ?: return
        val baseUrl = activeBaseUrl ?: return
        viewModelScope.launch {
            val res = playbackRepository.selectRecordingSubtitle(
                baseUrl = baseUrl,
                backendId = session.backendId,
                sessionId = session.sessionId,
                subtitleTrackId = trackId,
                streamBasePositionSeconds = (streamBasePositionMs / 1000L).toInt(),
                preferBitmapPng = preferBitmapPng,
            )
            if (res is ApiResult.Success) {
                when (val sel = res.value) {
                    SubtitleSelectionResult.Off -> {
                        webVttCues = emptyList()
                        _uiState.update { it.copy(activeSubtitleTrackId = "off", activeSubtitleText = null) }
                    }

                    is SubtitleSelectionResult.WebVtt -> {
                        webVttCues = WebVttParser.parse(sel.vttContent)
                        _uiState.update {
                            it.copy(
                                activeSubtitleTrackId = trackId,
                                activeSubtitleText = WebVttParser.activeTextAt(webVttCues, exoPlayer.currentPosition),
                            )
                        }
                    }

                    is SubtitleSelectionResult.BitmapManifest -> {
                        webVttCues = emptyList()
                        _uiState.update {
                            it.copy(
                                activeSubtitleTrackId = trackId,
                                activeSubtitleText = "[Bitmap-Untertitel aktiv: ${sel.trackId}]",
                            )
                        }
                    }
                }
            }
        }
    }

    fun stopPlayback() {
        ++desiredTuneGeneration
        zapDebounceJob?.cancel()
        seekRestartJob?.cancel()
        liveEpgJob?.cancel()
        sessionJob?.cancel()
        viewModelScope.launch {
            sessionMutex.withLock {
                stopCurrentSessionInternal(closeOverlay = true)
            }
        }
    }

    private fun prepareExoPlayer(session: ActiveMediaSession) {
        val dataSourceFactory = OkHttpDataSource.Factory(mediaOkHttpClient)
        val mediaItem = MediaItem.fromUri(Uri.parse(session.mediaUrl))
        val mediaSource = if (session.profile.isHls) {
            HlsMediaSource.Factory(dataSourceFactory)
                .setAllowChunklessPreparation(false)
                .createMediaSource(mediaItem)
        } else {
            ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
        }
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
    }

    private fun formatShortTime(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0L)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = viewModelScope.launch {
            var tickCount = 0
            while (isActive) {
                val relPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val pos = pendingSeekTargetMs ?: (streamBasePositionMs + relPos)
                val exoDur = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                val effectiveDuration = maxOf(knownRecordingDurationMs, streamBasePositionMs + exoDur)
                val subText = if (webVttCues.isNotEmpty()) {
                    WebVttParser.activeTextAt(webVttCues, relPos)
                } else {
                    _uiState.value.activeSubtitleText
                }
                _uiState.update {
                    it.copy(
                        positionMs = pos,
                        durationMs = if (effectiveDuration > 0L) effectiveDuration else it.durationMs,
                        activeSubtitleText = subText,
                    )
                }
                tickCount++
                if (tickCount % 20 == 0 && exoPlayer.isPlaying && pendingSeekTargetMs == null) {
                    commitCurrentRecordingProgressIfNeeded()
                }
                delay(1_000L)
            }
        }
    }

    private fun loadTracksForSession(baseUrl: ServerBaseUrl, sessionId: String) {
        viewModelScope.launch {
            val res = playbackRepository.getRecordingTracks(baseUrl, sessionId)
            if (res is ApiResult.Success) {
                _uiState.update { it.copy(tracks = res.value) }
            }
        }
    }

    /**
     * Strictly single-in-flight trickplay request (VDR-Suite rejects parallel trickplay calls).
     */
    private fun requestTrickplayPreview(sessionId: String, positionSeconds: Int) {
        val baseUrl = activeBaseUrl ?: return
        val bucket = (positionSeconds.coerceAtLeast(0) / 10) * 10
        trickplayJob?.cancel()
        trickplayJob = viewModelScope.launch {
            val res = playbackRepository.fetchTrickplayJpeg(baseUrl, sessionId, bucket)
            if (res is ApiResult.Success) {
                _uiState.update {
                    it.copy(trickplayJpeg = res.value, trickplayBucketSeconds = bucket)
                }
            }
        }
    }

    private fun commitCurrentRecordingProgressIfNeeded() {
        val session = _uiState.value.activeSession as? ActiveMediaSession.Recording ?: return
        val baseUrl = activeBaseUrl ?: return
        if (pendingSeekTargetMs != null) return
        val measuredSeconds = ((streamBasePositionMs + exoPlayer.currentPosition.coerceAtLeast(0L)) / 1000L).toInt()
        if (measuredSeconds <= 0 || measuredSeconds == lastCommittedSeconds) return
        lastCommittedSeconds = measuredSeconds

        viewModelScope.launch {
            val res = playbackRepository.commitProgress(
                baseUrl = baseUrl,
                backendId = session.backendId,
                recordingId = session.recordingId,
                sessionId = session.sessionId,
                positionSeconds = measuredSeconds,
                expectedRevision = progressRevision,
                operationId = "atv-${UUID.randomUUID()}",
            )
            if (res is ApiResult.Success) {
                progressRevision = res.value.revision
            }
        }
    }

    private suspend fun stopCurrentSessionInternal(
        closeOverlay: Boolean,
        preserveLiveOsd: Boolean = false,
    ) {
        positionTickerJob?.cancel()
        trickplayJob?.cancel()
        seekFeedbackJob?.cancel()
        seekRestartJob?.cancel()
        webVttCues = emptyList()
        knownRecordingDurationMs = 0L
        consecutiveSeekCount = 0

        val previous = _uiState.value.activeSession
        val baseUrl = activeBaseUrl

        if (previous is ActiveMediaSession.Recording && baseUrl != null) {
            val finalPos = (currentRecordingPositionMs() / 1000L).toInt()
            if (finalPos > 0 && finalPos != lastCommittedSeconds) {
                playbackRepository.commitProgress(
                    baseUrl = baseUrl,
                    backendId = previous.backendId,
                    recordingId = previous.recordingId,
                    sessionId = previous.sessionId,
                    positionSeconds = finalPos,
                    expectedRevision = progressRevision,
                    operationId = "atv-stop-${UUID.randomUUID()}",
                )
            }
        }

        streamBasePositionMs = 0L
        pendingSeekTargetMs = null
        activeRecordingItem = null

        exoPlayer.stop()
        exoPlayer.clearMediaItems()

        if (previous != null && baseUrl != null) {
            withContext(NonCancellable) {
                when (previous) {
                    is ActiveMediaSession.Recording ->
                        playbackRepository.stopRecordingSession(baseUrl, previous.backendId, previous.sessionId)

                    is ActiveMediaSession.Live ->
                        playbackRepository.stopLiveSession(baseUrl, previous.backendId, previous.sessionId)
                }
            }
        } else {
            playbackRepository.clearActiveMediaCookie()
        }

        _uiState.update {
            if (closeOverlay) {
                PlaybackUiState(isOverlayVisible = false)
            } else if (preserveLiveOsd) {
                it.copy(
                    activeSession = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    videoQualityBadge = null,
                    audioQualityBadge = null,
                )
            } else {
                it.copy(
                    activeSession = null,
                    liveCurrentChannel = null,
                    liveNowNext = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    videoQualityBadge = null,
                    audioQualityBadge = null,
                )
            }
        }
    }

    private fun updateMediaQualityBadges(
        tracks: Tracks,
        fallbackVideoSize: VideoSize? = null,
    ) {
        var videoFormat: Format? = null
        var audioFormat: Format? = null

        for (group in tracks.groups) {
            if (!group.isSelected) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSelected(i)) continue
                val fmt = group.getTrackFormat(i)
                when (group.type) {
                    C.TRACK_TYPE_VIDEO -> if (videoFormat == null) videoFormat = fmt
                    C.TRACK_TYPE_AUDIO -> if (audioFormat == null) audioFormat = fmt
                }
            }
        }

        val videoBadge = formatVideoQuality(videoFormat, fallbackVideoSize)
        val audioBadge = formatAudioQuality(audioFormat)
        _uiState.update {
            it.copy(
                videoQualityBadge = videoBadge ?: it.videoQualityBadge,
                audioQualityBadge = audioBadge ?: it.audioQualityBadge,
            )
        }
    }

    private fun formatVideoQuality(format: Format?, fallbackSize: VideoSize?): String? {
        val width = format?.width?.takeIf { it > 0 } ?: fallbackSize?.width?.takeIf { it > 0 } ?: 0
        val height = format?.height?.takeIf { it > 0 } ?: fallbackSize?.height?.takeIf { it > 0 } ?: 0
        val resolution = when {
            height >= 2100 || width >= 3800 -> "4K UHD"
            height >= 1000 -> "1080p"
            height >= 700 -> "720p"
            height >= 540 -> "576p SD"
            height > 0 -> "${height}p"
            else -> null
        }
        val codec = when (format?.sampleMimeType) {
            MimeTypes.VIDEO_H265 -> "HEVC"
            MimeTypes.VIDEO_H264 -> "H.264"
            MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
            MimeTypes.VIDEO_AV1 -> "AV1"
            MimeTypes.VIDEO_VP9 -> "VP9"
            else -> null
        }
        val fps = format?.frameRate?.takeIf { it > 1f }?.let { "${it.toInt()} fps" }
        val parts = listOfNotNull(resolution, codec, fps)
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun formatAudioQuality(format: Format?): String? {
        if (format == null) return null
        val codec = when (format.sampleMimeType) {
            MimeTypes.AUDIO_AC3 -> "AC3"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "EAC3"
            MimeTypes.AUDIO_AAC -> "AAC"
            MimeTypes.AUDIO_MPEG_L2 -> "MP2"
            MimeTypes.AUDIO_MPEG -> "MP3"
            MimeTypes.AUDIO_OPUS -> "Opus"
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
            else -> format.codecs?.uppercase()?.take(6)
        }
        val channels = when (format.channelCount) {
            1 -> "1.0"
            2 -> "2.0"
            6 -> "5.1"
            8 -> "7.1"
            in 3..16 -> "${format.channelCount}ch"
            else -> null
        }
        val parts = listOfNotNull(codec, channels)
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    private suspend fun resolveBaseUrl(): ServerBaseUrl? {
        val raw = serverConfigRepository.getServerBaseUrl() ?: run {
            _uiState.update {
                it.copy(
                    isOverlayVisible = true,
                    isPreparing = false,
                    errorMessage = "Kein VDR-Suite-Server konfiguriert.",
                )
            }
            return null
        }
        return when (val v = ServerBaseUrlValidator.validate(raw, buildInfo.allowLanHttp)) {
            is UrlValidationResult.Valid -> v.baseUrl
            is UrlValidationResult.Invalid -> {
                _uiState.update {
                    it.copy(isOverlayVisible = true, isPreparing = false, errorMessage = v.reason)
                }
                null
            }
        }
    }

    override fun onCleared() {
        positionTickerJob?.cancel()
        trickplayJob?.cancel()
        seekRestartJob?.cancel()
        exoPlayer.release()
        playbackRepository.clearActiveMediaCookie()
        super.onCleared()
    }
}
