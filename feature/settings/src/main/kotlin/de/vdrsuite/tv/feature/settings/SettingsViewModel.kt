package de.vdrsuite.tv.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.AppBuildInfo
import de.vdrsuite.tv.core.domain.model.DeviceAuthStatus
import de.vdrsuite.tv.core.domain.model.DiscoverySummary
import de.vdrsuite.tv.core.domain.model.PairingSession
import de.vdrsuite.tv.core.domain.model.PairingStatus
import de.vdrsuite.tv.core.domain.repository.ChannelCacheRepository
import de.vdrsuite.tv.core.domain.repository.DevicePairingRepository
import de.vdrsuite.tv.core.domain.repository.PublicV1DiscoveryRepository
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
import de.vdrsuite.tv.core.domain.usecase.VerifyDeviceAuthenticationUseCase
import de.vdrsuite.tv.core.security.ServerBaseUrlValidator
import de.vdrsuite.tv.core.security.UrlValidationResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val serverUrlInput: String = "",
    val savedServerUrl: String? = null,
    val isCleartextLanUrl: Boolean = false,
    val urlValidationError: String? = null,
    val isBusy: Boolean = false,
    val busyLabel: String? = null,
    val discoverySummary: DiscoverySummary? = null,
    val discoveryError: String? = null,
    val authStatus: DeviceAuthStatus = DeviceAuthStatus.NotPaired,
    val activePairing: PairingSession? = null,
    val pairingMessage: String? = null,
    val pairingError: String? = null,
    val hasPendingUnpersistedCredential: Boolean = false,
    val vaultPreflightPassed: Boolean? = null,
    val buildInfo: AppBuildInfo? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val serverConfigRepository: ServerConfigRepository,
    private val channelCacheRepository: ChannelCacheRepository,
    private val discoveryRepository: PublicV1DiscoveryRepository,
    private val pairingRepository: DevicePairingRepository,
    private val verifyDeviceAuthentication: VerifyDeviceAuthenticationUseCase,
    private val buildInfo: AppBuildInfo,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState(buildInfo = buildInfo))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        refreshLocalState(autoVerifyIfPaired = true)
    }

    /**
     * Reads local configuration and Android Keystore metadata.
     * When [autoVerifyIfPaired] is true (e.g. on app boot), silently verifies the stored
     * Device credential against VDR-Suite in the background so the user doesn't have to
     * manually re-verify on every launch (app startup remains non-blocking).
     */
    fun refreshLocalState(autoVerifyIfPaired: Boolean = false) {
        viewModelScope.launch {
            val savedUrl = serverConfigRepository.getServerBaseUrl()
            val storedResult = pairingRepository.readStoredDeviceSummary()
            val authStatus = storedResult.fold(
                onSuccess = { summary ->
                    if (summary != null) {
                        val current = _uiState.value.authStatus
                        if (current is DeviceAuthStatus.Verified && current.summary == summary) {
                            current
                        } else {
                            DeviceAuthStatus.StoredUnverified(summary)
                        }
                    } else {
                        DeviceAuthStatus.NotPaired
                    }
                },
                onFailure = { err ->
                    DeviceAuthStatus.VaultError(
                        err.message ?: "Android-Keystore-Vault konnte nicht gelesen werden.",
                    )
                },
            )
            val validatedBase = savedUrl?.let { url ->
                (ServerBaseUrlValidator.validate(url, buildInfo.allowLanHttp) as? UrlValidationResult.Valid)?.baseUrl
            }

            _uiState.update { state ->
                state.copy(
                    serverUrlInput = state.serverUrlInput.ifBlank { savedUrl.orEmpty() },
                    savedServerUrl = savedUrl,
                    isCleartextLanUrl = validatedBase?.isCleartextLan == true,
                    authStatus = authStatus,
                    hasPendingUnpersistedCredential = pairingRepository.hasPendingUnpersistedCredential(),
                )
            }

            if (autoVerifyIfPaired && validatedBase != null && authStatus is DeviceAuthStatus.StoredUnverified) {
                val verifiedStatus = verifyDeviceAuthentication(validatedBase)
                _uiState.update { it.copy(authStatus = verifiedStatus) }
            }
        }
    }

    fun onServerUrlChanged(raw: String) {
        _uiState.update {
            it.copy(
                serverUrlInput = raw,
                urlValidationError = null,
            )
        }
    }

    /**
     * Explicitly triggered by user pressing OK on "Verbindung prüfen":
     * validates URL, persists non-secret base URL, and calls anonymous GET /api/v1 + /capabilities.
     */
    fun checkServerConnection() {
        if (_uiState.value.isBusy) return
        val validation = ServerBaseUrlValidator.validate(
            rawInput = _uiState.value.serverUrlInput,
            allowLanHttp = buildInfo.allowLanHttp,
        )
        when (validation) {
            is UrlValidationResult.Invalid -> {
                _uiState.update {
                    it.copy(
                        urlValidationError = validation.reason,
                        discoveryError = null,
                    )
                }
                return
            }

            is UrlValidationResult.Valid -> {
                val baseUrl = validation.baseUrl
                viewModelScope.launch {
                    serverConfigRepository.saveServerBaseUrl(baseUrl)
                    _uiState.update {
                        it.copy(
                            serverUrlInput = baseUrl.normalizedUrl,
                            savedServerUrl = baseUrl.normalizedUrl,
                            isCleartextLanUrl = baseUrl.isCleartextLan,
                            urlValidationError = null,
                            isBusy = true,
                            busyLabel = "Public API v1 Discovery läuft …",
                            discoveryError = null,
                        )
                    }
                    when (val result = discoveryRepository.discoverAnonymous(baseUrl)) {
                        is ApiResult.Success -> {
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    busyLabel = null,
                                    discoverySummary = result.value,
                                    discoveryError = null,
                                )
                            }
                        }

                        is ApiResult.Failure -> {
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    busyLabel = null,
                                    discoverySummary = null,
                                    discoveryError = result.error.userMessage,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Explicitly starts pairing: validates URL, checks Public API v1 if needed,
     * runs Android Keystore Vault preflight readback, and calls POST /api/v1/device-pairings.
     */
    fun startPairing() {
        if (_uiState.value.isBusy) return
        if (_uiState.value.authStatus is DeviceAuthStatus.Verified) {
            _uiState.update {
                it.copy(
                    pairingError = "Dieses Gerät ist bereits verifiziert gekoppelt. " +
                        "Um ein zweites Server-Gerät zu vermeiden, zuerst lokale Kopplung bewusst entfernen.",
                )
            }
            return
        }

        val validation = ServerBaseUrlValidator.validate(
            rawInput = _uiState.value.serverUrlInput,
            allowLanHttp = buildInfo.allowLanHttp,
        )
        if (validation is UrlValidationResult.Invalid) {
            _uiState.update { it.copy(urlValidationError = validation.reason) }
            return
        }
        val baseUrl = (validation as UrlValidationResult.Valid).baseUrl

        viewModelScope.launch {
            serverConfigRepository.saveServerBaseUrl(baseUrl)
            _uiState.update {
                it.copy(
                    serverUrlInput = baseUrl.normalizedUrl,
                    savedServerUrl = baseUrl.normalizedUrl,
                    isCleartextLanUrl = baseUrl.isCleartextLan,
                    isBusy = true,
                    busyLabel = "Keystore-Preflight & Kopplung werden vorbereitet …",
                    pairingError = null,
                    pairingMessage = null,
                )
            }

            // 1. Verify Public API v1 reachability before creating a pairing request
            val discovery = discoveryRepository.discoverAnonymous(baseUrl)
            if (discovery is ApiResult.Failure) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyLabel = null,
                        discoveryError = discovery.error.userMessage,
                        pairingError = "Discovery fehlgeschlagen: ${discovery.error.userMessage}",
                    )
                }
                return@launch
            }
            val discoveryData = (discovery as ApiResult.Success).value

            // 2. Hardware-backed Vault preflight readback
            val preflight = pairingRepository.preflightVault()
            if (preflight.isFailure) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyLabel = null,
                        discoverySummary = discoveryData,
                        vaultPreflightPassed = false,
                        pairingError = "Android-Keystore-Preflight fehlgeschlagen: " +
                            (preflight.exceptionOrNull()?.message ?: "Speicher nicht bereit"),
                    )
                }
                return@launch
            }

            // 3. Anonymous pairing bootstrap
            when (
                val started = pairingRepository.startPairing(
                    baseUrl = baseUrl,
                    displayName = buildInfo.deviceDisplayName,
                    clientKind = buildInfo.clientKind,
                    appVersion = buildInfo.versionName,
                )
            ) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            discoverySummary = discoveryData,
                            vaultPreflightPassed = true,
                            activePairing = started.value,
                            pairingMessage = "Code im VDR-Suite-Admin freigeben, danach 'Status prüfen' wählen.",
                            pairingError = null,
                        )
                    }
                }

                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            discoverySummary = discoveryData,
                            vaultPreflightPassed = true,
                            pairingError = started.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    /**
     * Step 2: Token-scoped GET /api/v1/device-pairings/{id}.
     */
    fun pollPairingStatus() {
        if (_uiState.value.isBusy) return
        val session = _uiState.value.activePairing ?: return
        val baseUrl = (
            ServerBaseUrlValidator.validate(session.serverBaseUrl, buildInfo.allowLanHttp)
                as? UrlValidationResult.Valid
            )?.baseUrl ?: return

        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, busyLabel = "Kopplungsstatus wird abgefragt …", pairingError = null)
            }
            when (
                val res = pairingRepository.pollPairingStatus(
                    baseUrl = baseUrl,
                    pairingRequestId = session.pairingRequestId,
                    pairingToken = session.pairingToken,
                )
            ) {
                is ApiResult.Success -> {
                    val updated = session.copy(
                        status = res.value.status,
                        expiresAt = res.value.expiresAt,
                        pollIntervalSeconds = res.value.pollIntervalSeconds,
                    )
                    val msg = when (updated.status) {
                        PairingStatus.PENDING -> "Noch ausstehend — bitte im VDR-Suite-Admin freigeben."
                        PairingStatus.APPROVED -> "Vom Administrator freigegeben! Jetzt 'Gerät aktivieren' drücken."
                        PairingStatus.REJECTED -> "Kopplungsanfrage wurde abgelehnt."
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            activePairing = updated,
                            pairingMessage = msg,
                            pairingError = null,
                        )
                    }
                }

                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            pairingError = res.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    /**
     * Step 4: One-time POST /api/v1/device-pairings/{id}/credential + encrypted Vault readback.
     */
    fun activateApprovedDevice() {
        if (_uiState.value.isBusy) return
        val session = _uiState.value.activePairing ?: return
        if (session.status != PairingStatus.APPROVED) {
            _uiState.update {
                it.copy(pairingError = "Kopplung ist noch nicht freigegeben (aktuell: ${session.status}).")
            }
            return
        }
        val baseUrl = (
            ServerBaseUrlValidator.validate(session.serverBaseUrl, buildInfo.allowLanHttp)
                as? UrlValidationResult.Valid
            )?.baseUrl ?: return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyLabel = "Einmaliges Geräte-Credential wird abgerufen & gesichert …",
                    pairingError = null,
                )
            }
            when (
                val issued = pairingRepository.issueAndStoreCredential(
                    baseUrl = baseUrl,
                    pairingRequestId = session.pairingRequestId,
                    pairingToken = session.pairingToken,
                )
            ) {
                is ApiResult.Success -> {
                    val authStatus = verifyDeviceAuthentication(baseUrl)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            activePairing = null,
                            authStatus = authStatus,
                            hasPendingUnpersistedCredential = false,
                            pairingMessage = "Gerät aktiviert und im Android Keystore gesichert. " +
                                "Hinweis: Backend-Grants (z. B. channels.view, recordings.view) separat im Admin erteilen.",
                            pairingError = null,
                        )
                    }
                }

                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            hasPendingUnpersistedCredential = pairingRepository.hasPendingUnpersistedCredential(),
                            pairingError = issued.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    /**
     * Retries storing an already-issued in-memory credential without re-calling the one-time POST.
     */
    fun retryPersistCredential() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "Speichern im Keystore wird wiederholt …") }
            val result = pairingRepository.retryStorePendingCredential()
            result.fold(
                onSuccess = { summary ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            activePairing = null,
                            authStatus = DeviceAuthStatus.StoredUnverified(summary),
                            hasPendingUnpersistedCredential = false,
                            pairingMessage = "Credential erfolgreich im Android Keystore gesichert.",
                            pairingError = null,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            hasPendingUnpersistedCredential = pairingRepository.hasPendingUnpersistedCredential(),
                            pairingError = "Speichern erneut fehlgeschlagen: ${err.message ?: "Keystore-Fehler"}",
                        )
                    }
                },
            )
        }
    }

    /**
     * Step 5: Explicitly tests GET /api/v1 with `Authorization: VDR-Suite-Device <id>.<secret>`.
     */
    fun verifyStoredDeviceAuth() {
        if (_uiState.value.isBusy) return
        val rawUrl = _uiState.value.savedServerUrl ?: _uiState.value.serverUrlInput
        val validation = ServerBaseUrlValidator.validate(rawUrl, buildInfo.allowLanHttp)
        if (validation is UrlValidationResult.Invalid) {
            _uiState.update { it.copy(urlValidationError = validation.reason) }
            return
        }
        val baseUrl = (validation as UrlValidationResult.Valid).baseUrl

        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, busyLabel = "Geräteanmeldung wird gegen VDR-Suite geprüft …", pairingError = null)
            }
            val authStatus = verifyDeviceAuthentication(baseUrl)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = null,
                    authStatus = authStatus,
                    pairingMessage = when (authStatus) {
                        is DeviceAuthStatus.Verified ->
                            "Anmeldung bestätigt (Server ${authStatus.serverVersion})."

                        is DeviceAuthStatus.NotPaired ->
                            "Kein gespeichertes Geräte-Credential vorhanden."

                        is DeviceAuthStatus.RejectedByServer ->
                            "Geräte-Credential abgewiesen: ${authStatus.detail}"

                        is DeviceAuthStatus.VaultError ->
                            "Keystore-Fehler: ${authStatus.detail}"

                        is DeviceAuthStatus.NetworkError ->
                            "Netzwerkprüfung fehlgeschlagen: ${authStatus.detail}"

                        is DeviceAuthStatus.StoredUnverified -> null
                    },
                )
            }
        }
    }

    fun clearLocalCredential() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            pairingRepository.clearLocalCredential()
            channelCacheRepository.clear()
            _uiState.update {
                it.copy(
                    authStatus = DeviceAuthStatus.NotPaired,
                    activePairing = null,
                    hasPendingUnpersistedCredential = false,
                    pairingMessage = "Lokales Geräte-Credential entfernt. Hinweis: Auf dem Server muss das Gerät ggf. separat widerrufen werden.",
                    pairingError = null,
                )
            }
        }
    }
}
