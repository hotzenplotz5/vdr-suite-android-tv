package de.vdrsuite.tv.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class NativeTimersLiveListResponseDto(
    val timers: List<NativeTimerDto> = emptyList(),
)

@Serializable
data class NativeTimerDto(
    val id: String = "",
    val timerId: String = "",
    val channelId: String = "",
    val channelName: String = "",
    val eventId: String = "",
    val title: String = "",
    val directory: String = "",
    val subtitle: String = "",
    val aux: String = "",
    val day: String = "",
    val weekdays: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val flags: Int = 0,
    val priority: Int = 50,
    val lifetime: Int = 99,
    val enabled: Boolean? = null,
    val active: Boolean? = null,
    val vps: Boolean = false,
    val recording: Boolean = false,
    val pending: Boolean = false,
)

@Serializable
data class NativeTimerCreateDto(
    val backendId: String,
    val channelId: String,
    val title: String,
    val day: String,
    val weekdays: String = "-------",
    val start: Int,
    val stop: Int,
    val priority: Int = 50,
    val lifetime: Int = 99,
    val active: Boolean = true,
    val vps: Boolean = false,
    val directory: String = "",
)

@Serializable
data class NativeTimerDirectUpdateDto(
    val backendId: String,
    val timerId: String,
    val title: String,
    val channelId: String,
    val day: String,
    val weekdays: String,
    val start: Int,
    val stop: Int,
    val priority: Int,
    val lifetime: Int,
    val active: Boolean,
    val vps: Boolean,
)

@Serializable
data class NativeTimerDirectDeleteDto(
    val backendId: String,
    val timerId: String,
)

@Serializable
data class EpgTimerIntentCreateDto(
    val backendId: String,
    val channelId: String,
    val eventId: String,
)

@Serializable
data class SearchTimersListResponseDto(
    val items: List<SearchTimerDto> = emptyList(),
)

@Serializable
data class SearchTimerDto(
    val searchTimerId: String = "",
    val backendId: String = "",
    val name: String = "",
    val query: String = "",
    val state: String = "unknown",
    val settings: JsonObject? = null,
)

@Serializable
data class SearchTimerCreateDto(
    val name: String,
    val query: String,
    val active: Boolean = true,
    val confirmed: Boolean = true,
    val mode: Int = 0,
    val compareTitle: Boolean = true,
    val compareSubtitle: Boolean = false,
    val compareSummary: Boolean = false,
    val directory: String? = null,
    val priority: Int = 50,
    val lifetime: Int = 99,
    val marginStartMinutes: Int = 5,
    val marginStopMinutes: Int = 10,
    val useVps: Boolean = false,
)

@Serializable
data class SearchTimerMutationDto(
    val action: String,
    val confirmed: Boolean = true,
    val query: String? = null,
    val directory: String? = null,
    val priority: Int? = null,
    val lifetime: Int? = null,
    val marginStartMinutes: Int? = null,
    val marginStopMinutes: Int? = null,
    val useVps: Boolean? = null,
    val compareTitle: Boolean? = null,
    val compareSubtitle: Boolean? = null,
    val compareSummary: Boolean? = null,
    val avoidRepeats: Boolean? = null,
)


@Serializable
data class NativeTimerActionResultDto(val success: Boolean)

@Serializable
data class DurableOperationDto(val operationId: String, val backendId: String, val state: String)
