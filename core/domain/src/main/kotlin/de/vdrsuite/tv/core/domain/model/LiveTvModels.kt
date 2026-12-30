package de.vdrsuite.tv.core.domain.model

data class BackendIdentity(
    val backendId: String,
    val name: String,
    val enabled: Boolean,
    val online: Boolean,
)

data class BackendPageResult(
    val items: List<BackendIdentity>,
    val hasMore: Boolean,
    val nextCursor: String?,
)

data class ChannelIdentity(
    val backendId: String,
    val channelId: String,
    val channelNumber: Int,
    val name: String,
    val provider: String,
    val groupName: String,
    val radio: Boolean,
    val encrypted: Boolean,
    val enabled: Boolean,
)

data class ChannelPageResult(
    val items: List<ChannelIdentity>,
    val hasMore: Boolean,
    val nextCursor: String?,
    val isPartial: Boolean,
)

/**
 * EPG programme item (from `GET /api/v1/epg/now-next` or `GET /api/v1/epg/window`).
 * `startEpochSeconds` / `endEpochSeconds` are parsed from VDR-Suite's Unix-seconds text fields.
 */
data class EpgEventItem(
    val backendId: String,
    val channelId: String,
    val eventId: String?,
    val title: String,
    val subtitle: String,
    val description: String,
    val startEpochSeconds: Long,
    val endEpochSeconds: Long,
    val durationSeconds: Int,
    val parentalRating: Int? = null,
    val hasArtwork: Boolean = false,
)

data class EpgNowNextResult(
    val backendId: String,
    val channelId: String,
    val now: EpgEventItem?,
    val next: EpgEventItem?,
)

data class EpgWindowPageResult(
    val items: List<EpgEventItem>,
    val hasMore: Boolean,
    val nextCursor: String?,
    val isPartial: Boolean,
)
