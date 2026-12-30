package de.vdrsuite.tv.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class KeysetPageDto(
    val limit: Int,
    val nextCursor: String? = null,
    val hasMore: Boolean,
)

@Serializable
data class BackendIdentityDto(
    val backendId: String,
    val name: String,
    val enabled: Boolean,
    val online: Boolean,
)

@Serializable
data class BackendCollectionMetaDto(
    val partial: Boolean = false,
)

@Serializable
data class BackendCollectionDto(
    val items: List<BackendIdentityDto> = emptyList(),
    val page: KeysetPageDto,
    val meta: BackendCollectionMetaDto = BackendCollectionMetaDto(),
)

@Serializable
data class ChannelIdentityDto(
    val backendId: String,
    val channelId: String,
    val channelNumber: Int,
    val name: String,
    val provider: String = "",
    val groupName: String = "",
    val radio: Boolean = false,
    val encrypted: Boolean = false,
    val enabled: Boolean = true,
)

@Serializable
data class ChannelCollectionMetaDto(
    val partial: Boolean = false,
)

@Serializable
data class ChannelCollectionDto(
    val items: List<ChannelIdentityDto> = emptyList(),
    val page: KeysetPageDto,
    val meta: ChannelCollectionMetaDto = ChannelCollectionMetaDto(),
)

@Serializable
data class EpgArtworkAdvisoryDto(
    val available: Boolean = false,
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
data class PublicEpgItemDto(
    val channelId: String = "",
    val eventId: String? = null,
    val title: String = "",
    val subtitle: String = "",
    val description: String = "",
    val startTime: String = "0",
    val endTime: String = "0",
    val durationSeconds: Int = 0,
    val parentalRating: Int? = null,
    val artwork: EpgArtworkAdvisoryDto? = null,
)

@Serializable
data class EpgNowNextDto(
    val backendId: String,
    val channelId: String,
    val items: List<PublicEpgItemDto> = emptyList(),
)

@Serializable
data class EpgWindowDto(
    val items: List<PublicEpgItemDto> = emptyList(),
    val page: KeysetPageDto = KeysetPageDto(limit = 48, nextCursor = null, hasMore = false),
    val meta: BackendCollectionMetaDto = BackendCollectionMetaDto(),
)

@Serializable
data class EpgEventDetailDto(
    val backendId: String,
    val channelId: String,
    val eventId: String,
    val title: String = "",
    val subtitle: String = "",
    val description: String = "",
    val startTime: String = "0",
    val endTime: String = "0",
    val durationSeconds: Int = 0,
)
