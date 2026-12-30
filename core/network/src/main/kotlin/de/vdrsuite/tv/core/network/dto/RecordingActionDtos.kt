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


@Serializable
data class RecordingActionValidationDto(val valid: Boolean, val backendId: String, val recordingId: String)

@Serializable
data class RecordingActionResultDto(
    val success: Boolean,
    val executed: Boolean,
    val readbackVerified: Boolean = false,
    val action: String? = null,
    val backendId: String? = null,
    val recordingId: String? = null,
)
