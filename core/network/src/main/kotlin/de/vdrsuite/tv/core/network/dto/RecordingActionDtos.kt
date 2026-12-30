package de.vdrsuite.tv.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class PublicRecordingActionRequestDto(
    val backendId: String,
    val recordingId: String,
    val action: String,
    val newName: String? = null,
    val targetFolder: String? = null,
    val dryRun: Boolean = false,
    val confirmDelete: Boolean? = null,
)
