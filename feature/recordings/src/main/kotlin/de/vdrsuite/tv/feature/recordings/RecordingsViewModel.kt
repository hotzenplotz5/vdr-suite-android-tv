package de.vdrsuite.tv.feature.recordings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.AppBuildInfo
import de.vdrsuite.tv.core.domain.model.BackendIdentity
import de.vdrsuite.tv.core.domain.model.ContinueWatchingItem
import de.vdrsuite.tv.core.domain.model.RecordingArtworkUrls
import de.vdrsuite.tv.core.domain.model.RecordingBrowseEntry
import de.vdrsuite.tv.core.domain.model.RecordingBrowseMode
import de.vdrsuite.tv.core.domain.model.RecordingFolderBreadcrumb
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.domain.repository.BackendsRepository
import de.vdrsuite.tv.core.domain.repository.RecordingsRepository
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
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

enum class RecordingSortTab(val label: String) {
    NEWEST("Neueste"),
    OLDEST("Älteste"),
    ALPHA("A–Z"),
}

data class RecordingsUiState(
    val backends: List<BackendIdentity> = emptyList(),
    val selectedBackendIndex: Int = 0,
    val mode: RecordingBrowseMode = RecordingBrowseMode.FOLDERS,
    val sortTab: RecordingSortTab = RecordingSortTab.NEWEST,
    val currentFolderId: String = "",
    val parentFolderId: String = "",
    val breadcrumbs: List<RecordingFolderBreadcrumb> = emptyList(),
    val entriesState: TvViewState<List<RecordingBrowseEntry>> = TvViewState.Offline(
        title = "Aufnahmen noch nicht geladen",
        description = "Drücke 'Aufnahmen laden', um deine VDR-Ordner und Aufnahmen über Public API v1 abzurufen.",
    ),
    val hasMore: Boolean = false,
    val nextCursor: String? = null,
    val nextOffset: Int = 0,
    val isLoadingMore: Boolean = false,
    val selectedRecording: RecordingItem? = null,
    val artworkByRecordingId: Map<String, RecordingArtworkUrls> = emptyMap(),
    val continueWatching: List<ContinueWatchingItem> = emptyList(),
    val historyScope: String = "device",
    val isMutating: Boolean = false,
    val statusBanner: String? = null,
) {
    val activeBackend: BackendIdentity?
        get() = backends.getOrNull(selectedBackendIndex)

    /**
     * Always keeps VDR folders pinned at the top and sorts only the recordings below
     * according to the selected sort tab (`Neueste`, `Älteste`, `A–Z`).
     */
    val displayedEntries: List<RecordingBrowseEntry>
        get() {
            val raw = (entriesState as? TvViewState.Content)?.data.orEmpty()
            val folders = raw.filterIsInstance<RecordingBrowseEntry.Folder>()
            val recordings = raw.filterIsInstance<RecordingBrowseEntry.Recording>()
            val sortedRecordings = when (sortTab) {
                RecordingSortTab.NEWEST -> recordings.sortedByDescending { it.recording.recordedAt }
                RecordingSortTab.OLDEST -> recordings.sortedBy { it.recording.recordedAt }
                RecordingSortTab.ALPHA -> recordings.sortedBy { it.recording.title.lowercase() }
            }
            return folders + sortedRecordings
        }

    fun savedPositionFor(recordingId: String): Int? =
        continueWatching.firstOrNull { it.recordingId == recordingId }?.positionSeconds?.takeIf { it > 0 }
}

@HiltViewModel
class RecordingsViewModel @Inject constructor(
    private val serverConfigRepository: ServerConfigRepository,
    private val backendsRepository: BackendsRepository,
    private val recordingsRepository: RecordingsRepository,
    private val buildInfo: AppBuildInfo,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RecordingsUiState())
    val uiState: StateFlow<RecordingsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var bannerJob: Job? = null

    fun ensureLoaded() {
        val state = _uiState.value.entriesState
        val shouldLoad = state is TvViewState.Offline ||
            state is TvViewState.Error ||
            state is TvViewState.MissingGrant
        if (shouldLoad && loadJob?.isActive != true) {
            loadInitial()
        }
    }

    fun resetForUnpaired() {
        loadJob?.cancel()
        bannerJob?.cancel()
        _uiState.value = RecordingsUiState()
    }

    fun loadInitial() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update {
                it.copy(
                    entriesState = TvViewState.Loading("Backends & Aufnahmen werden geladen …"),
                    selectedRecording = null,
                )
            }

            when (val backendsRes = backendsRepository.listBackends(baseUrl, limit = 30)) {
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(entriesState = mapError(backendsRes.error, "recordings.view"))
                    }
                    return@launch
                }

                is ApiResult.Success -> {
                    val backends = backendsRes.value.items
                    if (backends.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                backends = emptyList(),
                                entriesState = TvViewState.MissingGrant(
                                    requiredGrant = "recordings.view@<backend>",
                                    description = "Für dieses gekoppelte Gerät sind keine Backends freigegeben. " +
                                        "Bitte im VDR-Suite-Admin 'recordings.view' erteilen.",
                                ),
                            )
                        }
                        return@launch
                    }
                    val idx = _uiState.value.selectedBackendIndex.coerceIn(0, backends.lastIndex)
                    _uiState.update { it.copy(backends = backends, selectedBackendIndex = idx) }
                    val backendId = backends[idx].backendId
                    loadContinueWatchingQuietly(baseUrl, backendId)
                    loadEntries(
                        baseUrl = baseUrl,
                        backendId = backendId,
                        mode = _uiState.value.mode,
                        folderId = "",
                        cursor = null,
                        offset = 0,
                        append = false,
                    )
                }
            }
        }
    }

    fun selectSortTab(tab: RecordingSortTab) {
        if (_uiState.value.sortTab == tab) return
        _uiState.update { it.copy(sortTab = tab) }
    }

    fun switchMode(mode: RecordingBrowseMode) {
        val backend = _uiState.value.activeBackend ?: run {
            _uiState.update { it.copy(mode = mode) }
            loadInitial()
            return
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update {
                it.copy(
                    mode = mode,
                    currentFolderId = "",
                    parentFolderId = "",
                    breadcrumbs = emptyList(),
                    selectedRecording = null,
                    entriesState = TvViewState.Loading("Aufnahmen werden geladen …"),
                )
            }
            loadEntries(
                baseUrl = baseUrl,
                backendId = backend.backendId,
                mode = mode,
                folderId = "",
                cursor = null,
                offset = 0,
                append = false,
            )
        }
    }

    fun openFolder(folderId: String) {
        val backend = _uiState.value.activeBackend ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update {
                it.copy(
                    mode = RecordingBrowseMode.FOLDERS,
                    selectedRecording = null,
                    entriesState = TvViewState.Loading("Ordner wird geöffnet …"),
                )
            }
            loadEntries(
                baseUrl = baseUrl,
                backendId = backend.backendId,
                mode = RecordingBrowseMode.FOLDERS,
                folderId = folderId,
                cursor = null,
                offset = 0,
                append = false,
            )
        }
    }

    fun navigateUpFolder() {
        val state = _uiState.value
        if (state.mode != RecordingBrowseMode.FOLDERS || state.currentFolderId.isBlank()) return
        openFolder(state.parentFolderId)
    }

    fun switchToNextBackend() {
        val backends = _uiState.value.backends
        if (backends.size <= 1) return
        val next = (_uiState.value.selectedBackendIndex + 1) % backends.size
        _uiState.update { it.copy(selectedBackendIndex = next, currentFolderId = "", breadcrumbs = emptyList()) }
        loadInitial()
    }

    fun loadMore() {
        val state = _uiState.value
        val backend = state.activeBackend ?: return
        if (!state.hasMore || state.isLoadingMore) return

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isLoadingMore = true) }
            loadEntries(
                baseUrl = baseUrl,
                backendId = backend.backendId,
                mode = state.mode,
                folderId = state.currentFolderId,
                cursor = state.nextCursor,
                offset = state.nextOffset,
                append = true,
            )
        }
    }

    fun selectRecording(recording: RecordingItem) {
        _uiState.update { it.copy(selectedRecording = recording) }
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            if (recording.description.isBlank()) {
                val detail = recordingsRepository.getDetail(baseUrl, recording.backendId, recording.recordingId)
                if (detail is ApiResult.Success && _uiState.value.selectedRecording?.recordingId == recording.recordingId) {
                    _uiState.update { it.copy(selectedRecording = detail.value) }
                }
            }
            if (!_uiState.value.artworkByRecordingId.containsKey(recording.recordingId)) {
                val art = recordingsRepository.getRecordingArtwork(baseUrl, recording.backendId, recording.recordingId)
                if (art is ApiResult.Success) {
                    _uiState.update { state ->
                        state.copy(
                            artworkByRecordingId = state.artworkByRecordingId + (recording.recordingId to art.value),
                        )
                    }
                }
            }
        }
    }

    fun deleteRecording(recording: RecordingItem) {
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = recordingsRepository.deleteRecording(baseUrl, recording.backendId, recording.recordingId)) {
                is ApiResult.Failure -> showBanner("Löschen fehlgeschlagen: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner("Aufnahme '${recording.title}' gelöscht")
                    reloadCurrentFolder(baseUrl, recording.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    fun renameRecording(recording: RecordingItem, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = recordingsRepository.renameRecording(baseUrl, recording.backendId, recording.recordingId, clean)) {
                is ApiResult.Failure -> showBanner("Umbenennen fehlgeschlagen: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner("Umbenannt in '$clean'")
                    reloadCurrentFolder(baseUrl, recording.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    fun moveRecording(recording: RecordingItem, targetFolder: String) {
        val clean = targetFolder.trim().ifBlank { "/" }
        viewModelScope.launch {
            val baseUrl = resolveBaseUrl() ?: return@launch
            _uiState.update { it.copy(isMutating = true) }
            when (val res = recordingsRepository.moveRecording(baseUrl, recording.backendId, recording.recordingId, clean)) {
                is ApiResult.Failure -> showBanner("Verschieben fehlgeschlagen: ${res.error.userMessage}")
                is ApiResult.Success -> {
                    showBanner("Verschoben nach '$clean'")
                    reloadCurrentFolder(baseUrl, recording.backendId)
                }
            }
            _uiState.update { it.copy(isMutating = false) }
        }
    }

    private suspend fun reloadCurrentFolder(baseUrl: ServerBaseUrl, backendId: String) {
        val state = _uiState.value
        loadEntries(
            baseUrl = baseUrl,
            backendId = backendId,
            mode = state.mode,
            folderId = state.currentFolderId,
            cursor = null,
            offset = 0,
            append = false,
        )
    }

    private fun showBanner(message: String) {
        bannerJob?.cancel()
        _uiState.update { it.copy(statusBanner = message) }
        bannerJob = viewModelScope.launch {
            delay(4_000L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    private suspend fun loadContinueWatchingQuietly(baseUrl: ServerBaseUrl, backendId: String) {
        val res = recordingsRepository.getContinueWatching(baseUrl, backendId)
        if (res is ApiResult.Success) {
            _uiState.update {
                it.copy(
                    continueWatching = res.value.items,
                    historyScope = res.value.historyScope,
                )
            }
        }
    }

    private suspend fun loadEntries(
        baseUrl: ServerBaseUrl,
        backendId: String,
        mode: RecordingBrowseMode,
        folderId: String,
        cursor: String?,
        offset: Int,
        append: Boolean,
    ) {
        if (mode == RecordingBrowseMode.FOLDERS) {
            when (
                val res = recordingsRepository.browseFolders(
                    baseUrl = baseUrl,
                    backendId = backendId,
                    folderId = folderId.takeIf { it.isNotBlank() },
                    limit = 100,
                    offset = offset,
                )
            ) {
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            entriesState = if (append) it.entriesState else mapError(res.error, "recordings.view@$backendId"),
                        )
                    }
                }

                is ApiResult.Success -> {
                    val page = res.value
                    val existing = if (append) {
                        (_uiState.value.entriesState as? TvViewState.Content)?.data.orEmpty()
                    } else {
                        emptyList()
                    }
                    val combined = existing + page.items
                    val nextState = if (combined.isEmpty()) {
                        TvViewState.Empty(
                            title = "Keine Aufnahmen in diesem Ordner",
                            description = "In diesem VDR-Verzeichnis befinden sich aktuell keine Einträge.",
                        )
                    } else {
                        TvViewState.Content(combined)
                    }
                    _uiState.update {
                        it.copy(
                            currentFolderId = page.folderId,
                            parentFolderId = page.parentFolderId,
                            breadcrumbs = page.breadcrumbs,
                            entriesState = nextState,
                            hasMore = page.hasMore,
                            nextCursor = null,
                            nextOffset = combined.size,
                            isLoadingMore = false,
                        )
                    }
                }
            }
        } else {
            when (
                val res = recordingsRepository.listFlat(
                    baseUrl = baseUrl,
                    backendId = backendId,
                    mode = mode,
                    limit = 100,
                    cursor = cursor,
                    offset = offset,
                )
            ) {
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            entriesState = if (append) it.entriesState else mapError(res.error, "recordings.view@$backendId"),
                        )
                    }
                }

                is ApiResult.Success -> {
                    val page = res.value
                    val existing = if (append) {
                        (_uiState.value.entriesState as? TvViewState.Content)?.data.orEmpty()
                    } else {
                        emptyList()
                    }
                    val combined = existing + page.items.map { RecordingBrowseEntry.Recording(it) }
                    val nextState = if (combined.isEmpty()) {
                        TvViewState.Empty(
                            title = "Keine Aufnahmen gefunden",
                            description = "Für diese Ansicht wurden auf Backend '$backendId' keine Aufnahmen gefunden.",
                        )
                    } else {
                        TvViewState.Content(combined)
                    }
                    _uiState.update {
                        it.copy(
                            entriesState = nextState,
                            hasMore = page.hasMore,
                            nextCursor = page.nextCursor,
                            nextOffset = combined.size,
                            isLoadingMore = false,
                        )
                    }
                }
            }
        }
    }

    private suspend fun resolveBaseUrl(): ServerBaseUrl? {
        val raw = serverConfigRepository.getServerBaseUrl() ?: run {
            _uiState.update {
                it.copy(
                    entriesState = TvViewState.Offline(
                        title = "Noch kein Server konfiguriert",
                        description = "Bitte zuerst unter Einstellungen die VDR-Suite-Serveradresse eintragen und koppeln.",
                    ),
                )
            }
            return null
        }
        return when (val v = ServerBaseUrlValidator.validate(raw, buildInfo.allowLanHttp)) {
            is UrlValidationResult.Valid -> v.baseUrl
            is UrlValidationResult.Invalid -> {
                _uiState.update {
                    it.copy(entriesState = TvViewState.Error("Ungültige Server-Adresse", v.reason))
                }
                null
            }
        }
    }

    private fun mapError(error: ApiError, requiredGrant: String): TvViewState<Nothing> =
        when (error) {
            is ApiError.Http -> when (error.httpStatus) {
                403 -> TvViewState.MissingGrant(
                    requiredGrant = requiredGrant,
                    description = "Fehlende Berechtigung '$requiredGrant'. Bitte separat im VDR-Suite-Admin erteilen.",
                )

                else -> TvViewState.Error(
                    title = "Aufnahmen konnten nicht geladen werden",
                    description = error.userMessage,
                    errorCode = error.errorCode,
                    httpStatus = error.httpStatus,
                )
            }

            else -> TvViewState.Error(
                title = "Verbindungsfehler",
                description = error.userMessage,
                errorCode = error.errorCode,
            )
        }
}
