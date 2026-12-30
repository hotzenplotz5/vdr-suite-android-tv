package de.vdrsuite.tv.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// --- Phase A4: Recordings & History DTOs ---

@Serializable
data class PublicRecordingItemDto(
    val kind: String? = null,
    val recordingId: String = "",
    val backendId: String = "",
    val title: String = "",
    val subtitle: String = "",
    val recordedAt: String = "",
    val durationSeconds: Int = 0,
    val durationKnown: Boolean = false,
    val edited: Boolean = false,
    val description: String = "",
    val sizeMb: Int = 0,
    val preferredArtworkId: String? = null,
    // Folder fields when kind == "folder"
    val folderId: String? = null,
    val name: String? = null,
    val recordingCount: Int = 0,
)

@Serializable
data class RecordingBreadcrumbDto(
    val folderId: String,
    val name: String,
)

@Serializable
data class RecordingFolderContextDto(
    val folderId: String = "",
    val parentFolderId: String = "",
    val folderCount: Int = 0,
    val recordingCount: Int = 0,
    val catalogTotalCount: Int = 0,
    val cacheState: String = "",
    val cacheReady: Boolean = true,
    val breadcrumbs: List<RecordingBreadcrumbDto> = emptyList(),
)

@Serializable
data class RecordingPageDto(
    val limit: Int = 100,
    val offset: Int = 0,
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
)

@Serializable
data class RecordingsBrowseResponseDto(
    val items: List<PublicRecordingItemDto> = emptyList(),
    val folderContext: RecordingFolderContextDto? = null,
    val page: RecordingPageDto = RecordingPageDto(),
    val meta: BackendCollectionMetaDto = BackendCollectionMetaDto(),
)

@Serializable
data class ContinueWatchingItemDto(
    val recordingId: String,
    val title: String = "",
    val subtitle: String = "",
    val positionSeconds: Int = 0,
    val durationSeconds: Int? = null,
    val resumeSupport: String = "unknown",
)

@Serializable
data class ContinueWatchingResponseDto(
    val backendId: String,
    val historyScope: String = "device",
    val limit: Int = 50,
    val items: List<ContinueWatchingItemDto> = emptyList(),
)

@Serializable
data class RecentlyWatchedItemDto(
    val recordingId: String,
    val title: String = "",
    val subtitle: String = "",
    val positionKnown: Boolean = false,
    val positionSeconds: Int? = null,
    val completionKnown: Boolean = false,
    val completed: Boolean = false,
    val lastActivityAt: String = "",
)

@Serializable
data class RecentlyWatchedResponseDto(
    val backendId: String,
    val historyScope: String = "device",
    val limit: Int = 100,
    val items: List<RecentlyWatchedItemDto> = emptyList(),
)

// --- Phase A5: MediaSession, Progress, Tracks, Subtitles & Live Playback DTOs ---

@Serializable
data class DeviceMediaCapabilitiesDto(
    val protocols: List<String>,
    val containers: List<String>,
    val videoCodecs: List<String>,
    val audioCodecs: List<String>,
    val supportsByteRanges: Boolean,
    val maxVideoWidth: Int,
    val maxVideoHeight: Int,
    val maxAudioChannels: Int,
)

@Serializable
data class DevicePlayerProfileKeyDto(
    val appVersion: String,
    val firmwareVersion: String,
    val playerVersion: String,
    val engine: String = "native",
)

@Serializable
data class DeviceRecordingSessionCreateDto(
    val backendId: String,
    val recordingId: String,
    val capabilities: DeviceMediaCapabilitiesDto,
    val startPositionSeconds: Int? = null,
    val capabilityProfile: DevicePlayerProfileKeyDto? = null,
    val nativeMediaAccess: Boolean? = null,
)

@Serializable
data class NativeMediaAccessDto(
    val transport: String = "",
    val cookie: String = "",
)

@Serializable
data class DevicePlaybackResumeStatusDto(
    val preparing: Boolean = false,
    val supported: Boolean = false,
)

@Serializable
data class DevicePlaybackTimelineStatusDto(
    val durationSeconds: Int? = null,
    val resume: DevicePlaybackResumeStatusDto = DevicePlaybackResumeStatusDto(),
)

@Serializable
data class DeviceRecordingSessionPayloadDto(
    val id: String,
    val state: String = "ready",
    val backendId: String,
    val recordingId: String,
    val presentationProfileId: String,
    val mediaPath: String,
    val expiresAt: String = "",
    val playback: DevicePlaybackTimelineStatusDto = DevicePlaybackTimelineStatusDto(),
)

@Serializable
data class DeviceRecordingSessionCreatedDto(
    val mediaSession: DeviceRecordingSessionPayloadDto,
    val nativeMediaAccess: NativeMediaAccessDto? = null,
)

@Serializable
data class DeviceRecordingSessionStopDto(
    val operation: String = "stop",
    val backendId: String,
    val sessionId: String,
)

@Serializable
data class DeviceLiveSessionCreateDto(
    val resourceKind: String = "live-channel",
    val backendId: String,
    val channelId: String,
    val capabilities: DeviceMediaCapabilitiesDto,
)

@Serializable
data class DeviceLiveSessionPayloadDto(
    val id: String,
    val state: String = "ready",
    val backendId: String = "",
    val channelId: String = "",
    val presentationProfileId: String = "live-progressive-fmp4",
    val profile: String? = null,
    val mediaPath: String = "",
    val expiresAt: String = "",
)

@Serializable
data class DeviceLiveSessionCreatedDto(
    val mediaSession: DeviceLiveSessionPayloadDto,
    val nativeMediaAccess: NativeMediaAccessDto? = null,
)

@Serializable
data class DeviceLiveSessionStopDto(
    val operation: String = "stop",
    val resourceKind: String = "live-channel",
    val backendId: String,
    val sessionId: String,
)

@Serializable
data class DeviceRecordingTrackItemDto(
    val id: String,
    val language: String? = null,
    val label: String? = null,
    val codec: String = "",
    val channels: Int? = null,
    val layout: String? = null,
    val format: String = "",
    val selectable: Boolean = true,
    val deliveryFormat: String? = null,
    val roles: List<String> = emptyList(),
    @SerialName("default")
    val isDefault: Boolean = false,
    val selected: Boolean = false,
    val forced: Boolean = false,
    val bitmapDeliveryFormat: String? = null,
)

@Serializable
data class DeviceRecordingTrackCategoryDto(
    val selectionSupported: Boolean = false,
    val offSupported: Boolean = false,
    val availableTracks: List<DeviceRecordingTrackItemDto> = emptyList(),
    val selectedTrackId: String? = null,
    val defaultTrackId: String? = null,
    val bitmapSelectionSupported: Boolean = false,
)

@Serializable
data class DeviceRecordingTracksInnerDto(
    val audio: DeviceRecordingTrackCategoryDto = DeviceRecordingTrackCategoryDto(),
    val subtitles: DeviceRecordingTrackCategoryDto = DeviceRecordingTrackCategoryDto(),
)

@Serializable
data class DeviceRecordingSessionTracksPayloadDto(
    val id: String,
    val state: String = "ready",
    val backendId: String = "",
    val tracks: DeviceRecordingTracksInnerDto = DeviceRecordingTracksInnerDto(),
)

@Serializable
data class DeviceRecordingSessionTracksResponseDto(
    val mediaSession: DeviceRecordingSessionTracksPayloadDto,
)

@Serializable
data class DeviceRecordingSubtitleSelectDto(
    val operation: String = "select-subtitle-track",
    val backendId: String,
    val sessionId: String,
    val subtitleTrackId: String,
    val streamBasePositionSeconds: Int,
    val deliveryFormat: String? = null,
)

@Serializable
data class DeviceRecordingBitmapManifestDto(
    val basePath: String? = null,
    val subtitleTrackId: String? = null,
    val deliveryFormat: String? = null,
)

@Serializable
data class PlaybackProgressResponseDto(
    val backendId: String,
    val recordingId: String,
    val hasProgress: Boolean,
    val positionSeconds: Int,
    val revision: Long,
    val durationSeconds: Int? = null,
    val resumeSupport: String? = null,
)

@Serializable
data class PlaybackProgressCommitDto(
    val backendId: String,
    val recordingId: String,
    val operationId: String,
    val sessionId: String,
    val positionSeconds: Int,
    val expectedRevision: Long,
)
