package de.vdrsuite.tv.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class RecordingArtworkListResponseDto(
    val recordingId: String = "",
    val backendId: String = "",
    val items: List<RecordingArtworkItemDto> = emptyList(),
)

@Serializable
data class RecordingArtworkItemDto(
    val artworkId: String = "",
    val kind: String = "",
    val url: String = "",
    val width: Int? = null,
    val height: Int? = null,
)
