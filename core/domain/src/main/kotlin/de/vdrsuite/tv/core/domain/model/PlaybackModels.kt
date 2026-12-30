package de.vdrsuite.tv.core.domain.model

import java.net.URI

/**
 * Hardware-probed media capabilities reported to VDR-Suite MediaSession CREATE.
 * Mirrors `DeviceRecordingCapabilities` in openapi.json.
 */
data class ClientMediaCapabilities(
    val protocols: List<String>,
    val containers: List<String>,
    val videoCodecs: List<String>,
    val audioCodecs: List<String>,
    val supportsByteRanges: Boolean,
    val maxVideoWidth: Int,
    val maxVideoHeight: Int,
    val maxAudioChannels: Int,
)

data class PlayerProfileKey(
    val appVersion: String,
    val firmwareVersion: String,
    val playerVersion: String,
    val engine: String = "native",
)

enum class PresentationProfile(val wireId: String) {
    HLS_TS("hls-ts"),
    HLS_FMP4("hls-fmp4"),
    PROGRESSIVE_DIRECT("progressive-direct"),
    PROGRESSIVE_FMP4("progressive-fmp4"),
    LIVE_PROGRESSIVE_FMP4("live-progressive-fmp4"),
    ;

    val isHls: Boolean get() = this == HLS_TS || this == HLS_FMP4

    companion object {
        fun fromWireId(raw: String?): PresentationProfile? = entries.firstOrNull { it.wireId == raw }
    }
}

sealed interface ActiveMediaSession {
    val sessionId: String
    val backendId: String
    val mediaUrl: String
    val profile: PresentationProfile
    val title: String
    val subtitle: String

    data class Recording(
        override val sessionId: String,
        override val backendId: String,
        val recordingId: String,
        override val mediaUrl: String,
        override val profile: PresentationProfile,
        override val title: String,
        override val subtitle: String,
        val durationSeconds: Int?,
        val resumeSupported: Boolean,
        val initialPositionSeconds: Int = 0,
        val initialProgressRevision: Long = 0L,
    ) : ActiveMediaSession

    data class Live(
        override val sessionId: String,
        override val backendId: String,
        val channelId: String,
        val channelNumber: Int,
        override val mediaUrl: String,
        override val profile: PresentationProfile,
        override val title: String,
        override val subtitle: String,
    ) : ActiveMediaSession
}

data class PlaybackProgress(
    val backendId: String,
    val recordingId: String,
    val hasProgress: Boolean,
    val positionSeconds: Int,
    val revision: Long,
    val durationSeconds: Int? = null,
    val resumeSupport: String? = null,
)

data class MediaTrackInfo(
    val id: String,
    val language: String?,
    val label: String?,
    val codec: String,
    val channels: Int?,
    val layout: String?,
    val format: String,
    val selectable: Boolean,
    val selected: Boolean,
    val isDefault: Boolean,
    val forced: Boolean,
    val supportsBitmapPng: Boolean = false,
) {
    val displayLabel: String
        get() = buildString {
            append(label?.takeIf { it.isNotBlank() } ?: language?.uppercase() ?: id)
            if (codec.isNotBlank()) append(" · ${codec.uppercase()}")
            if (channels != null && channels > 0) append(" ${channels}ch")
            if (supportsBitmapPng) append(" (Bitmap)")
        }
}

data class SessionTracksInventory(
    val sessionId: String,
    val audioTracks: List<MediaTrackInfo>,
    val subtitleTracks: List<MediaTrackInfo>,
    val subtitleOffSupported: Boolean,
    val bitmapSubtitleSupported: Boolean,
)

sealed interface SubtitleSelectionResult {
    data object Off : SubtitleSelectionResult
    data class WebVtt(val vttContent: String) : SubtitleSelectionResult
    data class BitmapManifest(val trackId: String, val basePath: String) : SubtitleSelectionResult
}

/**
 * Validates that a MediaSession `mediaPath` stays strictly on the configured VDR-Suite origin &
 * reverse-proxy prefix, targets `/api/v1/media/sessions/{sessionId}/...`, and carries no query,
 * fragment, traversal, or credentials (mirrors Samsung S5.2 security contract).
 */
object MediaPathSecurityValidator {
    private val sessionIdRegex = Regex("""^ms_[0-9a-f]{32}$""")
    private val recordingArtifactRegex = Regex("""/(?:hls/master\.m3u8|recording/stream\.(?:ts|mp4))$""")
    private val liveArtifactRegex = Regex("""/live/stream\.mp4$""")

    fun resolveValidatedMediaUrl(
        baseUrl: ServerBaseUrl,
        sessionId: String,
        mediaPath: String,
        isLive: Boolean,
    ): String? {
        if (!sessionIdRegex.matches(sessionId)) return null
        if (!mediaPath.startsWith("/") || mediaPath.contains("?") || mediaPath.contains("#") ||
            mediaPath.contains("..") || mediaPath.contains("\\")
        ) {
            return null
        }

        val uri = runCatching { URI(baseUrl.normalizedUrl) }.getOrNull() ?: return null
        val scheme = uri.scheme ?: return null
        val host = uri.host ?: return null
        val portSuffix = if (uri.port != -1) ":${uri.port}" else ""
        val origin = "$scheme://$host$portSuffix"
        val configuredPrefix = (uri.rawPath ?: "").trimEnd('/')

        val apiMarker = "/api/v1/media/sessions/$sessionId/"
        val relativeApiPath = when {
            mediaPath.startsWith("$configuredPrefix$apiMarker") ->
                mediaPath.removePrefix(configuredPrefix)

            mediaPath.startsWith(apiMarker) ->
                mediaPath

            // VDR-Suite LiveMediaSessionController emits "/vdr-suite/api/v1/media/sessions/..."
            // even when reached directly on LAN port :18080 without a reverse-proxy prefix.
            configuredPrefix.isEmpty() && mediaPath.startsWith("/vdr-suite$apiMarker") ->
                mediaPath.removePrefix("/vdr-suite")

            else -> return null
        }

        val validArtifact = if (isLive) {
            liveArtifactRegex.containsMatchIn(relativeApiPath)
        } else {
            recordingArtifactRegex.containsMatchIn(relativeApiPath)
        }
        if (!validArtifact) return null

        return "$origin$configuredPrefix$relativeApiPath"
    }
}
