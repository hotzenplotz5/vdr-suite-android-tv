package de.vdrsuite.tv.feature.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.AppBuildInfo
import de.vdrsuite.tv.core.domain.model.BackendIdentity
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.domain.model.EpgNowNextResult
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.domain.repository.BackendsRepository
import de.vdrsuite.tv.core.domain.repository.CachedChannelCatalog
import de.vdrsuite.tv.core.domain.repository.ChannelCacheRepository
import de.vdrsuite.tv.core.domain.repository.ChannelsRepository
import de.vdrsuite.tv.core.domain.repository.EpgRepository
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
import de.vdrsuite.tv.core.security.ServerBaseUrlValidator
import de.vdrsuite.tv.core.security.UrlValidationResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LiveTvUiState(
    val backends: List<BackendIdentity> = emptyList(),
    val selectedBackendIndex: Int = 0,
    val selectedGroupName: String? = null,
    val channelsState: TvViewState<List<ChannelIdentity>> = TvViewState.Offline(
        title = "Sender werden geladen …",
        description = "",
    ),
    val hasMoreChannels: Boolean = false,
    val nextChannelCursor: String? = null,
    val isLoadingMoreChannels: Boolean = false,
    val isPartialChannels: Boolean = false,
    val selectedChannel: ChannelIdentity? = null,
    val epgState: TvViewState<ChannelEpgContent> = TvViewState.Empty(
        title = "Programm",
        description = "Wähle links einen Sender aus.",
    ),
    val gridEpgByChannel: Map<String, List<EpgEventItem>> = emptyMap(),
    val isLoadingGridEpg: Boolean = false,
    val expandedEventId: String? = null,
    val lastErrorHint: String? = null,
    val recentChannelIds: List<String> = emptyList(),
) {
    val activeBackend: BackendIdentity?
        get() = backends.getOrNull(selectedBackendIndex)

    val allChannels: List<ChannelIdentity>
        get() = (channelsState as? TvViewState.Content)?.data.orEmpty()

    val recentChannels: List<ChannelIdentity>
        get() {
            if (allChannels.isEmpty()) return emptyList()
            val byId = allChannels.associateBy { it.channelId }
            val resolved = recentChannelIds.mapNotNull { byId[it] }
            return if (resolved.isNotEmpty()) resolved.take(5) else allChannels.take(5)
        }

    val availableGroups: List<String>
        get() = allChannels.mapNotNull { it.groupName.trim().takeIf { g -> g.isNotEmpty() } }.distinct()

    val filteredChannels: List<ChannelIdentity>
        get() {
            val group = selectedGroupName ?: return allChannels
            return allChannels.filter { it.groupName.trim().equals(group, ignoreCase = true) }
        }
}

data class ChannelEpgContent(
    val nowNext: EpgNowNextResult?,
    val windowEvents: List<EpgEventItem>,
    val hasMoreWindow: Boolean,
    val nextWindowCursor: String?,
)

@HiltViewModel
class LiveTvViewModel @Inject constructor(
    private val serverConfigRepository: ServerConfigRepository,
    private val channelCacheRepository: ChannelCacheRepository,
    private val backendsRepository: BackendsRepository,
    private val channelsRepository: ChannelsRepository,
    private val epgRepository: EpgRepository,
    private val buildInfo: AppBuildInfo,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LiveTvUiState())
    val uiState: StateFlow<LiveTvUiState> = _uiState.asStateFlow()

    private var channelsJob: Job? = null
    private var epgJob: Job? = null
    private var gridEpgJob: Job? = null
    private var prewarmJob: Job? = null
    private var hasFreshServerSync: Boolean = false

    init {
        viewModelScope.launch {
            val recentIds = runCatching { channelCacheRepository.readRecentChannelIds() }.getOrDefault(emptyList())
            if (recentIds.isNotEmpty()) {
                _uiState.update { it.copy(recentChannelIds = recentIds) }
            }
            restoreFromCacheIfMatching()
            val cached = _uiState.value.allChannels
            if (cached.isNotEmpty()) {
                prewarmHomeNowNext(cached)
            }
        }
    }

    fun markChannelWatched(channel: ChannelIdentity) {
        _uiState.update { state ->
            val updated = (listOf(channel.channelId) + state.recentChannelIds.filterNot { it == channel.channelId }).take(5)
            state.copy(recentChannelIds = updated)
        }
        viewModelScope.launch {
            runCatching { channelCacheRepository.recordRecentChannel(channel.channelId, maxItems = 5) }
        }
    }

    private fun prewarmHomeNowNext(channels: List<ChannelIdentity>) {
        val targets = channels.take(24)
        if (targets.isEmpty()) return
        prewarmJob?.cancel()
        prewarmJob = viewModelScope.launch {
            val baseUrl = resolveConfiguredBaseUrl() ?: return@launch
            val nowSec = System.currentTimeMillis() / 1000L
            // Warm in small batches of 6 so Home scrolling has instant 0ms EPG cache hits
            targets.chunked(6).forEach { batch ->
                coroutineScope {
                    batch.map { ch ->
                        async {
                            if (epgRepository.peekNowNext(ch.backendId, ch.channelId) == null) {
                                epgRepository.getNowNext(
                                    baseUrl = baseUrl,
                                    backendId = ch.backendId,
                                    channelId = ch.channelId,
                                    fromEpochSeconds = nowSec,
                                )
                            }
                        }
                    }.awaitAll()
                }
            }
        }
    }

    fun selectGroup(groupName: String?) {
        _uiState.update { it.copy(selectedGroupName = groupName) }
    }

    fun resetForUnpaired() {
        channelsJob?.cancel()
        epgJob?.cancel()
        gridEpgJob?.cancel()
        prewarmJob?.cancel()
        hasFreshServerSync = false
        _uiState.value = LiveTvUiState()
    }

    /**
     * VDR-style quick group jump (cycles through "Alle" + all VDR channel groups).
     */
    fun jumpGroup(delta: Int) {
        val options: List<String?> = listOf(null) + _uiState.value.availableGroups
        if (options.size <= 1) return
        val curIdx = options.indexOf(_uiState.value.selectedGroupName).coerceAtLeast(0)
        val nextIdx = Math.floorMod(curIdx + delta, options.size)
        selectGroup(options[nextIdx])
    }

    fun loadGridEpgForVisibleChannels() {
        val channels = _uiState.value.filteredChannels.take(18)
        if (channels.isEmpty()) return
        gridEpgJob?.cancel()
        gridEpgJob = viewModelScope.launch {
            val baseUrl = resolveConfiguredBaseUrl() ?: return@launch
            _uiState.update { it.copy(isLoadingGridEpg = true) }
            val nowSec = System.currentTimeMillis() / 1000L
            val untilSec = nowSec + 6 * 3600L

            val loaded = coroutineScope {
                channels.map { ch ->
                    async {
                        val res = epgRepository.getChannelWindow(
                            baseUrl = baseUrl,
                            backendId = ch.backendId,
                            channelId = ch.channelId,
                            fromEpochSeconds = nowSec - 1800L,
                            untilEpochSeconds = untilSec,
                            limit = 16,
                        )
                        ch.channelId to (res as? ApiResult.Success)?.value?.items.orEmpty()
                    }
                }.awaitAll()
            }

            _uiState.update { state ->
                state.copy(
                    gridEpgByChannel = state.gridEpgByChannel + loaded.toMap(),
                    isLoadingGridEpg = false,
                )
            }
        }
    }

    /**
     * Automatically loads backends & channels once per session (Stale-While-Revalidate):
     * shows locally cached channels immediately (0 ms) and refreshes silently from VDR-Suite.
     */
    fun ensureLoaded() {
        if (hasFreshServerSync || channelsJob?.isActive == true) return
        loadBackendsAndChannels(silentIfCached = true)
    }

    /**
     * Loads authorized backends (`GET /api/v1/backends`) and the first page of channels
     * (`GET /api/v1/channels?sort=backendId,channelNumber,channelId`) for the active backend.
     */
    fun loadBackendsAndChannels(silentIfCached: Boolean = false) {
        channelsJob?.cancel()
        if (!silentIfCached) epgJob?.cancel()
        channelsJob = viewModelScope.launch {
            val baseUrl = resolveConfiguredBaseUrl() ?: return@launch
            val hadCachedContent = _uiState.value.channelsState is TvViewState.Content
            if (!silentIfCached || !hadCachedContent) {
                _uiState.update {
                    it.copy(
                        channelsState = TvViewState.Loading("Backends & Sender werden geladen …"),
                        lastErrorHint = null,
                        selectedChannel = null,
                    )
                }
            }

            when (val backendsRes = backendsRepository.listBackends(baseUrl = baseUrl, limit = 30)) {
                is ApiResult.Failure -> {
                    _uiState.update { state ->
                        if (silentIfCached && state.channelsState is TvViewState.Content) {
                            state.copy(lastErrorHint = "Lokaler Cache aktiv (Aktualisierung fehlgeschlagen: ${backendsRes.error.userMessage})")
                        } else {
                            state.copy(channelsState = mapApiErrorToViewState(backendsRes.error, "channels.view"))
                        }
                    }
                    return@launch
                }

                is ApiResult.Success -> {
                    val backends = backendsRes.value.items
                    if (backends.isEmpty()) {
                        channelCacheRepository.clear()
                        _uiState.update {
                            it.copy(
                                backends = emptyList(),
                                selectedBackendIndex = 0,
                                channelsState = TvViewState.MissingGrant(
                                    requiredGrant = "channels.view@<backend>",
                                    description = "Für dieses gekoppelte Gerät sind noch keine Backends freigegeben. " +
                                        "Bitte im VDR-Suite-Admin mindestens 'channels.view' für ein Backend erteilen.",
                                ),
                            )
                        }
                        return@launch
                    }

                    val targetIndex = _uiState.value.selectedBackendIndex.coerceIn(0, backends.lastIndex)
                    _uiState.update {
                        it.copy(
                            backends = backends,
                            selectedBackendIndex = targetIndex,
                        )
                    }
                    loadChannelsPage(
                        baseUrl = baseUrl,
                        backendId = backends[targetIndex].backendId,
                        cursor = null,
                        append = false,
                        silentIfCached = silentIfCached,
                    )
                }
            }
        }
    }

    private suspend fun restoreFromCacheIfMatching() {
        val savedUrl = serverConfigRepository.getServerBaseUrl() ?: return
        val cached = channelCacheRepository.read() ?: return
        if (cached.serverBaseUrl != savedUrl || cached.channels.isEmpty()) return

        val idx = cached.backends.indexOfFirst { it.backendId == cached.selectedBackendId }.coerceAtLeast(0)
        _uiState.update {
            it.copy(
                backends = cached.backends,
                selectedBackendIndex = idx,
                channelsState = TvViewState.Content(cached.channels),
                hasMoreChannels = cached.hasMore,
                nextChannelCursor = cached.nextCursor,
                lastErrorHint = null,
            )
        }
    }

    /**
     * Switches to the next visible backend and reloads its channel list from page 1.
     */
    fun switchToNextBackend() {
        val backends = _uiState.value.backends
        if (backends.size <= 1) return
        val nextIndex = (_uiState.value.selectedBackendIndex + 1) % backends.size
        channelsJob?.cancel()
        epgJob?.cancel()
        channelsJob = viewModelScope.launch {
            val baseUrl = resolveConfiguredBaseUrl() ?: return@launch
            _uiState.update {
                it.copy(
                    selectedBackendIndex = nextIndex,
                    channelsState = TvViewState.Loading("Sender für ${backends[nextIndex].name} werden geladen …"),
                    selectedChannel = null,
                    hasMoreChannels = false,
                    nextChannelCursor = null,
                    epgState = TvViewState.Empty(
                        title = "Kein Sender ausgewählt",
                        description = "Wähle links einen Sender aus, um das EPG zu laden.",
                    ),
                )
            }
            loadChannelsPage(
                baseUrl = baseUrl,
                backendId = backends[nextIndex].backendId,
                cursor = null,
                append = false,
            )
        }
    }

    /**
     * Loads the next keyset page of channels for the currently selected backend.
     */
    fun loadMoreChannels() {
        val state = _uiState.value
        val backend = state.activeBackend ?: return
        val cursor = state.nextChannelCursor ?: return
        if (!state.hasMoreChannels || state.isLoadingMoreChannels) return

        channelsJob?.cancel()
        channelsJob = viewModelScope.launch {
            val baseUrl = resolveConfiguredBaseUrl() ?: return@launch
            _uiState.update { it.copy(isLoadingMoreChannels = true, lastErrorHint = null) }
            loadChannelsPage(
                baseUrl = baseUrl,
                backendId = backend.backendId,
                cursor = cursor,
                append = true,
            )
        }
    }

    /**
     * Fast focus preview: shows RAM-cached Now/Next EPG immediately (0 ms, no debounce),
     * and only uses a tiny 60ms debounce when a network fetch is actually needed.
     */
    fun onChannelFocused(channel: ChannelIdentity) {
        if (_uiState.value.selectedChannel?.channelId == channel.channelId &&
            _uiState.value.selectedChannel?.backendId == channel.backendId &&
            _uiState.value.epgState is TvViewState.Content
        ) {
            return
        }
        selectChannel(channel, debounceMs = 60L)
    }

    /**
     * Selects a channel and fetches its Now/Next EPG plus 12-hour programme window.
     * Emits RAM-cached or freshly-fetched Now/Next immediately without blocking on the 12h window.
     */
    fun selectChannel(channel: ChannelIdentity, debounceMs: Long = 0L) {
        epgJob?.cancel()
        val cachedNowNext = epgRepository.peekNowNext(channel.backendId, channel.channelId)
        _uiState.update { state ->
            state.copy(
                selectedChannel = channel,
                expandedEventId = null,
                epgState = if (cachedNowNext != null) {
                    TvViewState.Content(
                        ChannelEpgContent(
                            nowNext = cachedNowNext,
                            windowEvents = emptyList(),
                            hasMoreWindow = false,
                            nextWindowCursor = null,
                        ),
                    )
                } else {
                    state.epgState
                },
            )
        }

        epgJob = viewModelScope.launch {
            if (cachedNowNext == null && debounceMs > 0L) delay(debounceMs)
            val baseUrl = resolveConfiguredBaseUrl() ?: return@launch

            val nowSeconds = System.currentTimeMillis() / 1000L
            val untilSeconds = nowSeconds + 12 * 3600L

            val nowNext = if (cachedNowNext != null) {
                cachedNowNext
            } else {
                val nowNextRes = epgRepository.getNowNext(
                    baseUrl = baseUrl,
                    backendId = channel.backendId,
                    channelId = channel.channelId,
                    fromEpochSeconds = nowSeconds,
                )
                (nowNextRes as? ApiResult.Success)?.value?.also { fetched ->
                    _uiState.update {
                        it.copy(
                            epgState = TvViewState.Content(
                                ChannelEpgContent(
                                    nowNext = fetched,
                                    windowEvents = emptyList(),
                                    hasMoreWindow = false,
                                    nextWindowCursor = null,
                                ),
                            ),
                        )
                    }
                }
            }

            val windowRes = epgRepository.getChannelWindow(
                baseUrl = baseUrl,
                backendId = channel.backendId,
                channelId = channel.channelId,
                fromEpochSeconds = nowSeconds,
                untilEpochSeconds = untilSeconds,
                limit = 32,
            )

            val window = (windowRes as? ApiResult.Success)?.value

            if (nowNext == null && window == null) {
                val primaryError = (windowRes as? ApiResult.Failure)?.error
                if (primaryError != null) {
                    _uiState.update {
                        it.copy(
                            epgState = mapApiErrorToViewState(primaryError, "epg.view@${channel.backendId}"),
                        )
                    }
                }
                return@launch
            }

            val events = window?.items.orEmpty()
            if (nowNext?.now == null && nowNext?.next == null && events.isEmpty()) {
                _uiState.update {
                    it.copy(
                        epgState = TvViewState.Empty(
                            title = "Keine EPG-Daten verfügbar",
                            description = "Für '${channel.name}' liegen im aktuellen 12-Stunden-Fenster keine gecachten EPG-Einträge vor.",
                        ),
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    epgState = TvViewState.Content(
                        ChannelEpgContent(
                            nowNext = nowNext,
                            windowEvents = events,
                            hasMoreWindow = window?.hasMore == true,
                            nextWindowCursor = window?.nextCursor,
                        ),
                    ),
                )
            }
        }
    }

    fun toggleEventExpanded(event: EpgEventItem) {
        val key = event.eventId ?: "${event.channelId}:${event.startEpochSeconds}"
        val currentlyExpanded = _uiState.value.expandedEventId
        if (currentlyExpanded == key) {
            _uiState.update { it.copy(expandedEventId = null) }
            return
        }
        _uiState.update { it.copy(expandedEventId = key) }

        // If description is empty and we have an eventId, hydrate full detail via GET /api/v1/epg/event
        if (event.description.isBlank() && !event.eventId.isNullOrBlank()) {
            viewModelScope.launch {
                val baseUrl = resolveConfiguredBaseUrl() ?: return@launch
                val detailRes = epgRepository.getEventDetail(
                    baseUrl = baseUrl,
                    backendId = event.backendId,
                    channelId = event.channelId,
                    eventId = event.eventId!!,
                )
                if (detailRes is ApiResult.Success) {
                    val hydrated = detailRes.value
                    _uiState.update { state ->
                        val content = (state.epgState as? TvViewState.Content)?.data ?: return@update state
                        val updatedEvents = content.windowEvents.map { item ->
                            if (item.eventId == hydrated.eventId) hydrated else item
                        }
                        state.copy(
                            epgState = TvViewState.Content(content.copy(windowEvents = updatedEvents)),
                        )
                    }
                }
            }
        }
    }

    private suspend fun loadChannelsPage(
        baseUrl: ServerBaseUrl,
        backendId: String,
        cursor: String?,
        append: Boolean,
        silentIfCached: Boolean = false,
    ) {
        when (
            val result = channelsRepository.listChannels(
                baseUrl = baseUrl,
                backendId = backendId,
                limit = 50,
                cursor = cursor,
            )
        ) {
            is ApiResult.Failure -> {
                val error = result.error
                if (append) {
                    val hint = if (error is ApiError.Http && error.errorCode == "cursor_expired") {
                        "Seiten-Cursor abgelaufen — bitte 'Sender laden' zum Neustart drücken."
                    } else {
                        error.userMessage
                    }
                    _uiState.update {
                        it.copy(
                            isLoadingMoreChannels = false,
                            lastErrorHint = hint,
                        )
                    }
                } else {
                    _uiState.update { state ->
                        if (silentIfCached && state.channelsState is TvViewState.Content) {
                            state.copy(
                                isLoadingMoreChannels = false,
                                lastErrorHint = "Lokaler Cache aktiv (Aktualisierung fehlgeschlagen: ${error.userMessage})",
                            )
                        } else {
                            state.copy(
                                isLoadingMoreChannels = false,
                                channelsState = mapApiErrorToViewState(error, "channels.view@$backendId"),
                            )
                        }
                    }
                }
            }

            is ApiResult.Success -> {
                val page = result.value
                val existing = if (append) {
                    (_uiState.value.channelsState as? TvViewState.Content)?.data.orEmpty()
                } else {
                    emptyList()
                }
                val combined = existing + page.items
                hasFreshServerSync = true

                if (combined.isNotEmpty()) {
                    channelCacheRepository.save(
                        CachedChannelCatalog(
                            serverBaseUrl = baseUrl.normalizedUrl,
                            backends = _uiState.value.backends,
                            selectedBackendId = backendId,
                            channels = combined,
                            hasMore = page.hasMore,
                            nextCursor = page.nextCursor,
                            cachedAtEpochMs = System.currentTimeMillis(),
                        ),
                    )
                }

                val nextState = if (combined.isEmpty() && !page.isPartial) {
                    TvViewState.Empty(
                        title = "Keine Sender gefunden",
                        description = "Backend '$backendId' hat aktuell keine Sender gemeldet.",
                    )
                } else {
                    TvViewState.Content(combined)
                }

                _uiState.update {
                    it.copy(
                        channelsState = nextState,
                        hasMoreChannels = page.hasMore,
                        nextChannelCursor = page.nextCursor,
                        isLoadingMoreChannels = false,
                        isPartialChannels = page.isPartial,
                        lastErrorHint = null,
                    )
                }
            }
        }
    }

    private suspend fun resolveConfiguredBaseUrl(): ServerBaseUrl? {
        val raw = serverConfigRepository.getServerBaseUrl()
        if (raw.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    channelsState = TvViewState.Offline(
                        title = "Noch kein Server konfiguriert",
                        description = "Bitte zuerst unter Einstellungen die VDR-Suite-Serveradresse eintragen und das Gerät koppeln.",
                    ),
                )
            }
            return null
        }
        return when (val validated = ServerBaseUrlValidator.validate(raw, buildInfo.allowLanHttp)) {
            is UrlValidationResult.Valid -> validated.baseUrl
            is UrlValidationResult.Invalid -> {
                _uiState.update {
                    it.copy(
                        channelsState = TvViewState.Error(
                            title = "Ungültige Server-Adresse",
                            description = validated.reason,
                        ),
                    )
                }
                null
            }
        }
    }

    private fun mapApiErrorToViewState(error: ApiError, requiredGrant: String): TvViewState<Nothing> =
        when (error) {
            is ApiError.Http -> when (error.httpStatus) {
                403 -> TvViewState.MissingGrant(
                    requiredGrant = requiredGrant,
                    description = "Dieses Gerät hat keine Freigabe für '$requiredGrant'. Bitte im VDR-Suite-Admin erteilen.",
                )

                401 -> TvViewState.Error(
                    title = "Geräteanmeldung abgewiesen",
                    description = error.userMessage,
                    errorCode = error.errorCode,
                    httpStatus = 401,
                )

                else -> TvViewState.Error(
                    title = "VDR-Suite-Fehler",
                    description = error.userMessage,
                    errorCode = error.errorCode,
                    httpStatus = error.httpStatus,
                )
            }

            is ApiError.Network, is ApiError.Timeout, is ApiError.ContractViolation ->
                TvViewState.Error(
                    title = "Verbindungs- oder Vertragsfehler",
                    description = error.userMessage,
                    errorCode = error.errorCode,
                )
        }
}
