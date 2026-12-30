package de.vdrsuite.tv.core.security

import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import java.net.URI

sealed interface UrlValidationResult {
    data class Valid(val baseUrl: ServerBaseUrl) : UrlValidationResult
    data class Invalid(val reason: String) : UrlValidationResult
}

/**
 * Validates and normalizes the VDR-Suite server base URL (origin + optional reverse-proxy prefix).
 *
 * Security rules (VDR-Suite Public API v1):
 * - Production builds strictly require HTTPS.
 * - Dev builds may additionally accept HTTP ONLY for private LAN hosts (RFC1918, loopback,
 *   link-local, IPv6 ULA, `.local`/`.lan`/`.home.arpa`, or single-label local hostnames).
 * - Embedded credentials (`user:pass@`), query strings, fragments, and trailing `/api/v1` are rejected.
 */
object ServerBaseUrlValidator {

    private val ipv4Regex = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun validate(rawInput: String, allowLanHttp: Boolean): UrlValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult.Invalid("Bitte eine Server-Adresse eingeben.")
        }
        if (trimmed.any { it.isWhitespace() }) {
            return UrlValidationResult.Invalid("Die Server-Adresse darf keine Leerzeichen enthalten.")
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return UrlValidationResult.Invalid("Ungültiges URL-Format.")
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            return UrlValidationResult.Invalid(
                if (allowLanHttp) {
                    "Nur https:// (oder im Dev-Modus http:// im lokalen LAN) wird unterstützt."
                } else {
                    "Nur https:// wird unterstützt."
                },
            )
        }

        if (!uri.rawUserInfo.isNullOrEmpty()) {
            return UrlValidationResult.Invalid("Zugangsdaten in der URL sind nicht erlaubt.")
        }
        if (!uri.rawQuery.isNullOrEmpty() || !uri.rawFragment.isNullOrEmpty()) {
            return UrlValidationResult.Invalid("Query-Parameter oder Fragmente (#) sind in der Basisadresse nicht erlaubt.")
        }

        val host = uri.host?.lowercase()
        if (host.isNullOrBlank()) {
            return UrlValidationResult.Invalid("Kein gültiger Hostname oder IP-Adresse angegeben.")
        }

        if (uri.port != -1 && (uri.port !in 1..65535)) {
            return UrlValidationResult.Invalid("Ungültiger Port in der Server-Adresse.")
        }

        val isCleartextLan = if (scheme == "http") {
            if (!allowLanHttp) {
                return UrlValidationResult.Invalid(
                    "Unverschlüsseltes HTTP ist im Produktions-Build gesperrt. Bitte https:// verwenden.",
                )
            }
            if (!isPrivateLanHost(host)) {
                return UrlValidationResult.Invalid(
                    "HTTP ist im Dev-Modus nur für lokale LAN-Adressen (z. B. 192.168.x.x, 10.x.x.x, *.local) erlaubt.",
                )
            }
            true
        } else {
            false
        }

        val rawPath = (uri.rawPath ?: "").trimEnd('/')
        if (rawPath.contains("..") || rawPath.contains("\\")) {
            return UrlValidationResult.Invalid("Ungültiger Pfad in der Server-Adresse.")
        }
        if (rawPath.equals("/api/v1", ignoreCase = true) || rawPath.lowercase().endsWith("/api/v1")) {
            return UrlValidationResult.Invalid(
                "Bitte die Basisadresse ohne /api/v1 angeben (z. B. https://vdr.local/vdr-suite).",
            )
        }

        val hostFormatted = if (host.contains(":") && !host.startsWith("[")) "[$host]" else host
        val portSuffix = if (uri.port != -1) ":${uri.port}" else ""
        val normalized = "$scheme://$hostFormatted$portSuffix$rawPath"

        return UrlValidationResult.Valid(
            ServerBaseUrl(
                normalizedUrl = normalized,
                isCleartextLan = isCleartextLan,
            ),
        )
    }

    internal fun isPrivateLanHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (host == "localhost" || host == "::1") return true
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa") || host.endsWith(".fritz.box")) {
            return true
        }
        // Single-label hostname (e.g. "yavdr", "vdr-server") in local DNS
        if (!host.contains('.') && !host.contains(':') && host.all { it.isLetterOrDigit() || it == '-' }) {
            return true
        }
        // IPv6 ULA (fc00::/7) or link-local (fe80::/10)
        if (host.contains(':')) {
            return host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe8") ||
                host.startsWith("fe9") || host.startsWith("fea") || host.startsWith("feb")
        }
        val match = ipv4Regex.matchEntire(host) ?: return false
        val octets = match.groupValues.drop(1).mapNotNull { it.toIntOrNull() }
        if (octets.size != 4 || octets.any { it !in 0..255 }) return false
        val (a, b, _, _) = octets
        return when {
            a == 10 -> true // 10.0.0.0/8
            a == 172 && b in 16..31 -> true // 172.16.0.0/12
            a == 192 && b == 168 -> true // 192.168.0.0/16
            a == 127 -> true // 127.0.0.0/8
            a == 169 && b == 254 -> true // 169.254.0.0/16
            else -> false
        }
    }
}
