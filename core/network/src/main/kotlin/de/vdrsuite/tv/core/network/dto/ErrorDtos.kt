package de.vdrsuite.tv.core.network.dto

import de.vdrsuite.tv.core.domain.model.ApiError
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException

@Serializable
data class PublicProblemDetailsDto(
    val type: String? = null,
    val title: String? = null,
    val status: Int? = null,
    val detail: String? = null,
    val instance: String? = null,
    val code: String? = null,
    val requestId: String? = null,
    val correlationId: String? = null,
)

@Serializable
data class DevicePlaybackErrorEnvelopeDto(
    val error: DevicePlaybackErrorInnerDto? = null,
)

@Serializable
data class DevicePlaybackErrorInnerDto(
    val code: String? = null,
)

/**
 * Parses both Public API v1 error shapes (`application/problem+json` PublicProblemDetails
 * and `{"error":{"code":"..."}}` DevicePlaybackError) without ever leaking secrets or raw bodies.
 */
object PublicV1ErrorMapper {
    private val lenientJson = Json { ignoreUnknownKeys = true }

    fun mapHttpError(httpStatus: Int, rawErrorBody: String?): ApiError.Http {
        val parsedProblem = rawErrorBody?.let { body ->
            runCatching { lenientJson.decodeFromString<PublicProblemDetailsDto>(body) }.getOrNull()
        }
        val parsedEnvelope = if (parsedProblem?.code == null) {
            rawErrorBody?.let { body ->
                runCatching { lenientJson.decodeFromString<DevicePlaybackErrorEnvelopeDto>(body) }.getOrNull()
            }
        } else {
            null
        }

        val code = parsedProblem?.code ?: parsedEnvelope?.error?.code
        val requestId = parsedProblem?.requestId
        val baseMessage = userMessageFor(httpStatus = httpStatus, code = code)
        val message = if (!code.isNullOrBlank()) "$baseMessage [$code]" else baseMessage

        return ApiError.Http(
            httpStatus = httpStatus,
            errorCode = code,
            userMessage = message,
            requestId = requestId,
        )
    }

    fun mapThrowable(throwable: Throwable): ApiError = when (throwable) {
        is SocketTimeoutException -> ApiError.Timeout()
        is SSLException -> ApiError.Network(
            userMessage = "TLS-/Zertifikatsprüfung fehlgeschlagen. Bei lokaler Homelab-CA bitte Root-Zertifikat auf dem TV installieren.",
            isTlsFailure = true,
        )

        is IOException -> ApiError.Network(
            userMessage = "VDR-Suite-Server nicht erreichbar. Bitte Netzwerkverbindung und Serveradresse prüfen.",
            isTlsFailure = false,
        )

        else -> ApiError.ContractViolation(
            userMessage = "Unerwartetes Antwortformat vom VDR-Suite-Server.",
        )
    }

    private fun userMessageFor(httpStatus: Int, code: String?): String = when {
        code == "pairing_state_conflict" ->
            "Kopplung ist noch nicht freigegeben oder das Credential wurde bereits einmalig abgerufen."

        code == "pairing_expired" ->
            "Der Kopplungscode ist abgelaufen. Bitte eine neue Kopplung starten."

        code == "pairing_consumed" ->
            "Diese Kopplungsanfrage wurde bereits abgeschlossen."

        code == "cursor_expired" ->
            "Die Seitenmarkierung (Cursor) ist abgelaufen. Bitte Liste neu laden."

        httpStatus in 300..399 ->
            "Unerwartete Weiterleitung (HTTP $httpStatus). Bitte exakte HTTPS-Basisadresse inkl. Proxy-Prefix prüfen."

        httpStatus == 400 ->
            "Ungültige Anfrage an die VDR-Suite Public API v1 (HTTP 400)."

        httpStatus == 401 ->
            "Authentifizierung abgewiesen (HTTP 401): Geräte-Credential oder Pairing-Token ungültig bzw. widerrufen."

        httpStatus == 403 ->
            "Zugriff verweigert (HTTP 403): Benötigter Device-Grant fehlt im VDR-Suite-Admin."

        httpStatus == 404 ->
            "Ressource nicht gefunden (HTTP 404): Bitte Server-Prefix und Public-v1-Verfügbarkeit prüfen."

        httpStatus == 409 ->
            "Zustandskonflikt (HTTP 409): Die Aktion kann im aktuellen Zustand nicht ausgeführt werden."

        httpStatus == 410 ->
            "Anfrage abgelaufen oder bereits verbraucht (HTTP 410)."

        httpStatus == 412 ->
            "Revisionskonflikt (HTTP 412): Daten wurden zwischenzeitlich geändert."

        httpStatus == 415 || httpStatus == 422 ->
            "Anfrage entspricht nicht dem API-v1-Vertrag (HTTP $httpStatus)."

        httpStatus == 503 ->
            "VDR-Suite-Dienst ist aktuell nicht verfügbar (HTTP 503)."

        else ->
            "HTTP-Fehler $httpStatus vom VDR-Suite-Server."
    }
}
