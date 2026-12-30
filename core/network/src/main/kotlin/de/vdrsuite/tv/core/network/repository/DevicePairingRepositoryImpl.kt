package de.vdrsuite.tv.core.network.repository

import de.vdrsuite.tv.core.domain.model.ApiError
import de.vdrsuite.tv.core.domain.model.ApiResult
import de.vdrsuite.tv.core.domain.model.PairingSession
import de.vdrsuite.tv.core.domain.model.PairingStatus
import de.vdrsuite.tv.core.domain.model.PairingStatusUpdate
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.model.StoredDeviceSummary
import de.vdrsuite.tv.core.domain.repository.DevicePairingRepository
import de.vdrsuite.tv.core.network.api.PublicV1Api
import de.vdrsuite.tv.core.network.dto.DevicePairingCreateInputDto
import de.vdrsuite.tv.core.network.dto.PublicV1ErrorMapper
import de.vdrsuite.tv.core.security.DeviceCredential
import de.vdrsuite.tv.core.security.DeviceVault
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DevicePairingRepositoryImpl @Inject constructor(
    private val api: PublicV1Api,
    private val deviceVault: DeviceVault,
) : DevicePairingRepository {

    /**
     * Held strictly in RAM ONLY when a one-time `POST .../credential` succeeded (201)
     * but the local Android Keystore vault write failed — allows the user to retry saving
     * without ever re-issuing the one-time POST (mirrors Samsung S3.2 safety contract).
     */
    @Volatile
    private var pendingUnpersistedCredential: DeviceCredential? = null

    override suspend fun preflightVault(): Result<Unit> = deviceVault.preflightReadback()

    override suspend fun readStoredDeviceSummary(): Result<StoredDeviceSummary?> =
        deviceVault.read().map { it?.toSecretFreeSummary() }

    override suspend fun clearLocalCredential(): Result<Unit> {
        pendingUnpersistedCredential = null
        return deviceVault.clear()
    }

    override suspend fun startPairing(
        baseUrl: ServerBaseUrl,
        displayName: String,
        clientKind: String,
        appVersion: String,
    ): ApiResult<PairingSession> {
        val cleanName = displayName.trim().ifEmpty { "Android TV" }
        val cleanKind = clientKind.trim().ifEmpty { "android-tv" }
        val url = "${baseUrl.normalizedUrl}/api/v1/device-pairings"

        val response = try {
            api.createDevicePairing(
                url = url,
                body = DevicePairingCreateInputDto(
                    displayName = cleanName,
                    clientKind = cleanKind,
                    appVersion = appVersion.trim().ifEmpty { null },
                ),
            )
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (response.code() != 201) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(
                    httpStatus = response.code(),
                    rawErrorBody = response.errorBody()?.string(),
                ),
            )
        }

        val dto = response.body()
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Leere 201-Antwort bei POST /api/v1/device-pairings."),
            )

        if (dto.pairingRequestId.isBlank() || dto.userCode.isBlank() || dto.pairingToken.isBlank()) {
            return ApiResult.Failure(
                ApiError.ContractViolation("Serverantwort enthält unvollständige Pairing-Bootstrap-Felder."),
            )
        }

        val status = parseStatus(dto.status)
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Unbekannter Pairing-Status '${dto.status}'."),
            )

        return ApiResult.Success(
            PairingSession(
                serverBaseUrl = baseUrl.normalizedUrl,
                pairingRequestId = dto.pairingRequestId,
                userCode = dto.userCode,
                pairingToken = dto.pairingToken,
                status = status,
                expiresAt = dto.expiresAt,
                pollIntervalSeconds = dto.pollIntervalSeconds.coerceAtLeast(1),
            ),
        )
    }

    override suspend fun pollPairingStatus(
        baseUrl: ServerBaseUrl,
        pairingRequestId: String,
        pairingToken: String,
    ): ApiResult<PairingStatusUpdate> {
        if (!SAFE_ID_REGEX.matches(pairingRequestId) || pairingToken.isBlank()) {
            return ApiResult.Failure(
                ApiError.ContractViolation("Ungültige Pairing-Request-ID oder fehlender Pairing-Token."),
            )
        }

        val url = "${baseUrl.normalizedUrl}/api/v1/device-pairings/$pairingRequestId"
        val response = try {
            api.getDevicePairingStatus(url = url, pairingToken = pairingToken)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (response.code() != 200) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(
                    httpStatus = response.code(),
                    rawErrorBody = response.errorBody()?.string(),
                ),
            )
        }

        val dto = response.body()
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Leere Antwort beim Abfragen des Pairing-Status."),
            )
        val status = parseStatus(dto.status)
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Unbekannter Pairing-Status '${dto.status}'."),
            )

        return ApiResult.Success(
            PairingStatusUpdate(
                pairingRequestId = dto.pairingRequestId,
                status = status,
                expiresAt = dto.expiresAt,
                pollIntervalSeconds = dto.pollIntervalSeconds.coerceAtLeast(1),
            ),
        )
    }

    override suspend fun issueAndStoreCredential(
        baseUrl: ServerBaseUrl,
        pairingRequestId: String,
        pairingToken: String,
    ): ApiResult<StoredDeviceSummary> {
        if (!SAFE_ID_REGEX.matches(pairingRequestId) || pairingToken.isBlank()) {
            return ApiResult.Failure(
                ApiError.ContractViolation("Ungültige Pairing-Request-ID oder fehlender Pairing-Token."),
            )
        }

        // Preflight check BEFORE issuing the one-time unrecoverable secret!
        deviceVault.preflightReadback().onFailure { err ->
            return ApiResult.Failure(
                ApiError.ContractViolation(
                    "Android-Keystore-Preflight fehlgeschlagen (${err.message ?: "unbekannt"}). " +
                        "Das einmalige Credential wurde NICHT abgerufen.",
                ),
            )
        }

        val url = "${baseUrl.normalizedUrl}/api/v1/device-pairings/$pairingRequestId/credential"
        val response = try {
            api.issueDeviceCredential(url = url, pairingToken = pairingToken)
        } catch (t: Throwable) {
            return ApiResult.Failure(PublicV1ErrorMapper.mapThrowable(t))
        }

        if (response.code() != 201) {
            return ApiResult.Failure(
                PublicV1ErrorMapper.mapHttpError(
                    httpStatus = response.code(),
                    rawErrorBody = response.errorBody()?.string(),
                ),
            )
        }

        val issued = response.body()
            ?: return ApiResult.Failure(
                ApiError.ContractViolation("Leere 201-Antwort bei Credential-Ausgabe."),
            )

        val credential = DeviceCredential(
            serverBaseUrl = baseUrl.normalizedUrl,
            actorId = issued.actorId,
            deviceId = issued.deviceId,
            credentialId = issued.credentialId,
            credentialSecret = issued.credentialSecret,
        )
        if (!credential.isWellFormed()) {
            return ApiResult.Failure(
                ApiError.ContractViolation("Ausgestelltes Device-Credential entspricht nicht dem erwarteten Format."),
            )
        }

        // Hold in RAM until verified readback succeeds
        pendingUnpersistedCredential = credential
        val storeResult = deviceVault.storeWithReadback(credential)
        return storeResult.fold(
            onSuccess = {
                pendingUnpersistedCredential = null
                ApiResult.Success(credential.toSecretFreeSummary())
            },
            onFailure = { err ->
                ApiResult.Failure(
                    ApiError.ContractViolation(
                        "Credential wurde vom Server ausgestellt, konnte aber nicht im Keystore gespeichert werden " +
                            "(${err.message ?: "Fehler"}). App NICHT schließen und 'Speichern wiederholen' drücken!",
                    ),
                )
            },
        )
    }

    override suspend fun retryStorePendingCredential(): Result<StoredDeviceSummary> {
        val pending = pendingUnpersistedCredential
            ?: return Result.failure(IllegalStateException("Kein ungespeichertes Credential im Arbeitsspeicher vorhanden."))
        return deviceVault.storeWithReadback(pending).map {
            pendingUnpersistedCredential = null
            pending.toSecretFreeSummary()
        }
    }

    override fun hasPendingUnpersistedCredential(): Boolean = pendingUnpersistedCredential != null

    private fun parseStatus(raw: String): PairingStatus? = when (raw.lowercase()) {
        "pending" -> PairingStatus.PENDING
        "approved" -> PairingStatus.APPROVED
        "rejected" -> PairingStatus.REJECTED
        else -> null
    }

    private companion object {
        val SAFE_ID_REGEX = Regex("""^[A-Za-z0-9._-]{1,128}$""")
    }
}
