package de.vdrsuite.tv.core.domain.model

/**
 * Native VDR Timer (`GET /api/v1/native-timers/live/list`).
 */
data class NativeTimerItem(
    val backendId: String,
    val timerId: String,
    val channelId: String,
    val channelName: String,
    val eventId: String,
    val title: String,
    val directory: String,
    val subtitle: String,
    val day: String,
    val weekdays: String,
    val startTime: String,
    val endTime: String,
    val priority: Int,
    val lifetime: Int,
    val active: Boolean,
    val vps: Boolean,
    val recording: Boolean,
    val pending: Boolean,
)

data class NativeTimerCreateRequest(
    val backendId: String,
    val channelId: String,
    val title: String,
    val day: String,
    val weekdays: String = "-------",
    val startHhmm: Int,
    val stopHhmm: Int,
    val priority: Int = 50,
    val lifetime: Int = 99,
    val active: Boolean = true,
    val vps: Boolean = false,
    val directory: String = "",
)

data class NativeTimerUpdateRequest(
    val backendId: String,
    val timerId: String,
    val title: String,
    val channelId: String,
    val day: String,
    val weekdays: String,
    val startHhmm: Int,
    val stopHhmm: Int,
    val priority: Int,
    val lifetime: Int,
    val active: Boolean,
    val vps: Boolean,
)

/**
 * VDR epgsearch SearchTimer (`GET /api/v1/search-timers?backend=...`).
 */
data class SearchTimerItem(
    val backendId: String,
    val searchTimerId: String,
    val name: String,
    val query: String,
    val active: Boolean,
    val state: String,
    val directory: String = "",
    val priority: Int = 50,
    val lifetime: Int = 99,
    val marginStartMinutes: Int = 5,
    val marginStopMinutes: Int = 10,
    val useVps: Boolean = false,
    val compareTitle: Boolean = true,
    val compareSubtitle: Boolean = false,
    val compareSummary: Boolean = false,
    val avoidRepeats: Boolean = false,
)

data class SearchTimerCreateRequest(
    val backendId: String,
    val name: String,
    val query: String,
    val active: Boolean = true,
    val directory: String = "",
    val priority: Int = 50,
    val lifetime: Int = 99,
    val marginStartMinutes: Int = 5,
    val marginStopMinutes: Int = 10,
    val useVps: Boolean = false,
    val compareTitle: Boolean = true,
    val compareSubtitle: Boolean = false,
    val compareSummary: Boolean = false,
)

data class SearchTimerUpdateRequest(
    val backendId: String,
    val searchTimerId: String,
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


/** Server outcome of an admitted durable timer operation. */
data class TimerOperationOutcome(val operationId: String, val state: String) {
    fun message(confirmedMessage: String): String = when (state) {
        "succeeded" -> confirmedMessage
        "accepted", "queued", "dispatching", "executed_unverified" ->
            "Auftrag angenommen – Ausführung noch nicht bestätigt ($operationId)."
        "rejected", "conflict", "failed_before_dispatch", "failed_verified", "cancelled" ->
            "Auftrag nicht erfolgreich: $state ($operationId)."
        else -> "Auftragsergebnis unklar ($operationId). Bitte Status prüfen, nicht erneut auslösen."
    }
}
