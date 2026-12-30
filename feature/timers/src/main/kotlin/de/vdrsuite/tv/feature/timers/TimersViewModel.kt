package de.vdrsuite.tv.feature.timers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.AppBuildInfo
import de.vdrsuite.tv.core.domain.model.BackendIdentity
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.domain.model.NativeTimerItem
import de.vdrsuite.tv.core.domain.model.NativeTimerUpdateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerCreateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerItem
import de.vdrsuite.tv.core.domain.model.SearchTimerUpdateRequest
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.domain.repository.BackendsRepository
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
import de.vdrsuite.tv.core.domain.repository.TimersRepository
import de.vdrsuite.tv.core.security.ServerBaseUrlValidator
import de.vdrsuite.tv.core.security.UrlValidationResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class TimersSectionTab(val label: String) {
    TIMERS("Timer"),
    SEARCH_TIMERS("Suchtimer"),
}

data class TimersUiState(
    val backends: List<BackendIdentity> = emptyList(),
    val selectedBackendIndex: Int = 0,
    val activeTab: TimersSectionTab = TimersSectionTab.TIMERS,
    val nativeTimersState: TvViewState<List<NativeTimerItem>> = TvViewState.Offline(
        title = "Timer werden geladen …",
        description = "",
    ),
    val searchTimersState: TvViewState<List<SearchTimerItem>> = TvViewState.Offline(
        title = "Suchtimer werden geladen …",
        description = "",
    ),
    val selectedTimer: NativeTimerItem? = null,
    val selectedSearchTimer: SearchTimerItem? = null,
    val isMutating: Boolean = false,
    val statusBanner: String? = null,
) {
    val activeBackend: BackendIdentity?
        get() = backends.getOrNull(selectedBackendIndex)
}

@HiltViewModel
class TimersViewModel @Inject constructor(
    private val serverConfigRepository: ServerConfigRepository,
    private val backendsRepository: BackendsRepository,
    private val timersRepository: TimersRepository,
    private val buildInfo: AppBuildInfo,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TimersUiState())
    val uiState: StateFlow<TimersUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var bannerJob: Job? = null

    fun ensureLoaded() {
        val nativeState = _uiState.value.nativeTimersState
        val searchState = _uiState.value.searchTimersState
        val shouldLoad = nativeState is TvViewState.Offline ||
            nativeState is TvViewState.Error ||
            nativeState is TvViewState.MissingGrant ||
            searchState is TvViewState.Offline ||
            searchState is TvViewState.Error ||
            searchState is TvViewState.MissingGrant
        if (shouldLoad && loadJob?.isActive != true) {
            loadAll()
        }
    }

    fun resetForUnpaired() {
        loadJob?.cancel()
        bannerJob?.cancel()
        _uiState.value = TimersUiState()
    }

    fun selectTab(tab: TimersSectionTab) {
        if (_uiState.value.activeTab == tab) return
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectNativeTimer(timer: NativeTimerItem) {
        _uiState.update { it.copy(selectedTimer = timer) }
    }

    fun selectSearchTimer(searchTimer: SearchTimerItem) {
        _uiState.update { it.copy(selectedSearchTimer = searchTimer) }
    }

    fun switchToNextBackend() {
        val list = _uiState.value.backends
        if (list.size <= 1) return
        val next = (_uiState.value.selectedBackendIndex + 1) % list.size
        _uiState.update { it.copy(selectedBackendIndex = next) }
        loadAll()
    }

    fun loadAll() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update {
                it.copy(
                    nativeTimersState = TvViewState.Loading("Timer werden geladen …"),
                    searchTimersState = TvViewState.Loading("Suchtimer werden geladen …"),
                )
            }

            val backends = _uiState.value.backends.ifEmpty {
                when (val res = backendsRepository.listBackends(baseUrl, limit = 30)) {
                    is ApiResult.Failure -> {
                        val err = mapError(res.error, "timers.view")
                        _uiState.update {
                            it.copy(nativeTimersState = err, searchTimersState = err)
                        }
                        return@launch
                    }

                    is ApiResult.Success -> res.value.items
                }
            }

            if (backends.isEmpty()) {
                val emptyState = TvViewState.MissingGrant(
                    requiredGrant = "timers.view@<backend>",
                    description = "Für dieses gekoppelte Gerät sind keine Backends freigegeben.",
                )
                _uiState.update {
                    it.copy(
                        backends = emptyList(),
                        nativeTimersState = emptyState,
                        searchTimersState = emptyState,
                    )
                }
                return@launch
            }

            val idx = _uiState.value.selectedBackendIndex.coerceIn(0, backends.lastIndex)
            val backendId = backends[idx].backendId
            _uiState.update { it.copy(backends = backends, selectedBackendIndex = idx) }

            refreshListsForBackend(baseUrl, backendId)
        }
    }

    fun toggleNativeTimerActive(timer: NativeTimerItem) {
        updateNativeTimer(
            NativeTimerUpdateRequest(
                backendId = timer.backendId,
                timerId = timer.timerId,
                title = timer.title,
                channelId = timer.channelId,
                day = timer.day,
                weekdays = timer.weekdays.ifBlank { "-------" },
                startHhmm = parseHhmm(timer.startTime),
                stopHhmm = parseHhmm(timer.endTime),
                priority = timer.priority,
                lifetime = timer.lifetime,
                active = !timer.active,
                vps = timer.vps,
            ),
            successMessage = if (!timer.active) "Timer aktiviert" else "Timer deaktiviert",
        )
    }

    fun updateNativeTimer(
        request: NativeTimerUpdateRequest,
        successMessage: String = "Timer gespeichert",
    ) {
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = timersRepository.updateNativeTimer(baseUrl, request)) {
                is ApiResult.Failure -> showBanner("Fehler: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner(successMessage)
                    refreshListsForBackend(baseUrl, request.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    fun deleteNativeTimer(timer: NativeTimerItem) {
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = timersRepository.deleteNativeTimer(baseUrl, timer.backendId, timer.timerId)) {
                is ApiResult.Failure -> showBanner("Löschen fehlgeschlagen: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner("Timer gelöscht")
                    refreshListsForBackend(baseUrl, timer.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    fun toggleSearchTimerActive(searchTimer: SearchTimerItem) {
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            val nextActive = !searchTimer.active
            when (val res = timersRepository.setSearchTimerActive(baseUrl, searchTimer.backendId, searchTimer.searchTimerId, nextActive)) {
                is ApiResult.Failure -> showBanner("Fehler: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner(if (nextActive) "Suchtimer aktiviert" else "Suchtimer deaktiviert")
                    delay(350L)
                    refreshListsForBackend(baseUrl, searchTimer.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    fun updateSearchTimer(request: SearchTimerUpdateRequest) {
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = timersRepository.updateSearchTimer(baseUrl, request)) {
                is ApiResult.Failure -> showBanner("Fehler: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner("Suchtimer aktualisiert")
                    delay(350L)
                    refreshListsForBackend(baseUrl, request.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    fun createSearchTimer(request: SearchTimerCreateRequest) {
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = timersRepository.createSearchTimer(baseUrl, request)) {
                is ApiResult.Failure -> showBanner("Suchtimer-Fehler: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner("Suchtimer '${request.query}' angelegt")
                    delay(400L)
                    refreshListsForBackend(baseUrl, request.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    fun deleteSearchTimer(searchTimer: SearchTimerItem) {
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = timersRepository.deleteSearchTimer(baseUrl, searchTimer.backendId, searchTimer.searchTimerId)) {
                is ApiResult.Failure -> showBanner("Löschen fehlgeschlagen: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner("Suchtimer gelöscht")
                    delay(350L)
                    refreshListsForBackend(baseUrl, searchTimer.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    /**
     * Creates a single VDR timer directly from an EPG event (called from Live-TV or EPG Grid).
     */
    fun createTimerFromEpg(
        channel: ChannelIdentity,
        event: EpgEventItem,
    ) {
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = timersRepository.createTimerFromEpg(baseUrl, channel.backendId, channel.channelId, event)) {
                is ApiResult.Failure -> showBanner("Timer-Fehler: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner("Timer angelegt: ${event.title}")
                    refreshListsForBackend(baseUrl, channel.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    /**
     * Creates a VDR SearchTimer directly from an EPG event title.
     */
    fun createSearchTimerFromEpg(
        channel: ChannelIdentity,
        event: EpgEventItem,
        query: String = event.title,
        directory: String = "",
    ) {
        val cleanQuery = query.trim().ifBlank { event.title.trim() }
        if (cleanQuery.length < 2) {
            showBanner("Suchbegriff muss mindestens 2 Zeichen lang sein")
            return
        }
        createSearchTimer(
            SearchTimerCreateRequest(
                backendId = channel.backendId,
                name = cleanQuery,
                query = cleanQuery,
                active = true,
                directory = directory.trim(),
            ),
        )
    }

    private suspend fun refreshListsForBackend(baseUrl: ServerBaseUrl, backendId: String) {
        val nativeRes = timersRepository.listNativeTimers(baseUrl, backendId)
        val searchRes = timersRepository.listSearchTimers(baseUrl, backendId)

        val nativeState = when (nativeRes) {
            is ApiResult.Failure -> mapError(nativeRes.error, "timers.view@$backendId")
            is ApiResult.Success -> {
                if (nativeRes.value.isEmpty()) {
                    TvViewState.Empty(
                        title = "Keine Timer vorhanden",
                        description = "Lege im EPG oder Live-TV direkt einen neuen Timer an.",
                    )
                } else {
                    TvViewState.Content(nativeRes.value)
                }
            }
        }

        val searchState = when (searchRes) {
            is ApiResult.Failure -> mapError(searchRes.error, "search_timers.view@$backendId")
            is ApiResult.Success -> {
                if (searchRes.value.isEmpty()) {
                    TvViewState.Empty(
                        title = "Keine Suchtimer vorhanden",
                        description = "Lege im EPG oder hier einen neuen Suchtimer an.",
                    )
                } else {
                    TvViewState.Content(searchRes.value)
                }
            }
        }

        val prevTimerId = _uiState.value.selectedTimer?.timerId
        val nextSelectedTimer = (nativeRes as? ApiResult.Success)?.value?.let { list ->
            list.firstOrNull { it.timerId == prevTimerId } ?: list.firstOrNull()
        }

        val prevStId = _uiState.value.selectedSearchTimer?.searchTimerId
        val nextSelectedSt = (searchRes as? ApiResult.Success)?.value?.let { list ->
            list.firstOrNull { it.searchTimerId == prevStId } ?: list.firstOrNull()
        }

        _uiState.update {
            it.copy(
                nativeTimersState = nativeState,
                searchTimersState = searchState,
                selectedTimer = nextSelectedTimer,
                selectedSearchTimer = nextSelectedSt,
            )
        }
    }

    private fun showBanner(message: String) {
        bannerJob?.cancel()
        _uiState.update { it.copy(statusBanner = message) }
        bannerJob = viewModelScope.launch {
            delay(4_000L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    private suspend fun resolveBaseUrl(): ServerBaseUrl? {
        val raw = serverConfigRepository.getServerBaseUrl() ?: return null
        return when (val v = ServerBaseUrlValidator.validate(raw, buildInfo.allowLanHttp)) {
            is UrlValidationResult.Valid -> v.baseUrl
            is UrlValidationResult.Invalid -> null
        }
    }

    private fun mapError(error: ApiError, grant: String): TvViewState<Nothing> = when (error) {
        is ApiError.Http -> when (error.httpStatus) {
            403 -> TvViewState.MissingGrant(grant, error.userMessage)
            else -> TvViewState.Error("Fehler (HTTP ${error.httpStatus})", error.userMessage)
        }

        is ApiError.Network,
        is ApiError.Timeout,
        -> TvViewState.Offline("Server nicht erreichbar", error.userMessage)

        is ApiError.ContractViolation -> TvViewState.Error("API-Vertragsfehler", error.userMessage)
    }

    companion object {
        fun parseHhmm(raw: String): Int {
            val digits = raw.filter { it.isDigit() }
            return digits.take(4).toIntOrNull() ?: 2000
        }
    }
}
