package de.vdrsuite.tv.core.domain.model

/**
 * Validated VDR-Suite server base URL (origin + optional reverse-proxy prefix, without `/api/v1`).
 */
data class ServerBaseUrl(
    val normalizedUrl: String,
    val isCleartextLan: Boolean,
)

/**
 * Deterministic client build identity displayed in footer and Settings diagnostics
 * (mirrors Samsung S4.1 build fingerprint discipline).
 */
data class AppBuildInfo(
    val versionName: String,
    val buildPhase: String,
    val fingerprint: String,
    val allowLanHttp: Boolean,
    val clientKind: String = "android-tv",
    val deviceDisplayName: String,
) {
    val footerLabel: String
        get() = "Android TV v$versionName · $buildPhase · $fingerprint"
}

/**
 * Unified presentation state across all TV sections (Offline, Loading, Empty, MissingGrant, Error, Content).
 */
sealed interface TvViewState<out T> {
    data class Offline(
        val title: String = "Noch keine Serververbindung",
        val description: String = "Konfiguriere unter Einstellungen deinen VDR-Suite-Server und kopple dieses Gerät.",
    ) : TvViewState<Nothing>

    data class Loading(
        val message: String = "Daten werden geladen …",
    ) : TvViewState<Nothing>

    data class Empty(
        val title: String,
        val description: String,
    ) : TvViewState<Nothing>

    data class MissingGrant(
        val requiredGrant: String,
        val description: String,
    ) : TvViewState<Nothing>

    data class Error(
        val title: String,
        val description: String,
        val errorCode: String? = null,
        val httpStatus: Int? = null,
        val canRetry: Boolean = true,
    ) : TvViewState<Nothing>

    data class Content<T>(val data: T) : TvViewState<T>
}
