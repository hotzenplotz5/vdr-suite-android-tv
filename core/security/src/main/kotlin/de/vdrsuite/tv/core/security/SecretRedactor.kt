package de.vdrsuite.tv.core.security

/**
 * Redacts all VDR-Suite credentials, pairing tokens, and media-session cookies before logging or diagnostics.
 */
object SecretRedactor {
    private val patterns = listOf(
        Regex("""(VDR-Suite-Device\s+)[^\s,;"]+""", RegexOption.IGNORE_CASE) to "$1[REDACTED]",
        Regex("""(X-VDR-Suite-Pairing-Token\s*[:=]\s*)[^\s,;"]+""", RegexOption.IGNORE_CASE) to "$1[REDACTED]",
        Regex("""(X-VDR-Suite-Media-Authorization\s*[:=]\s*(?:Bearer\s+)?)[^\s,;"]+""", RegexOption.IGNORE_CASE) to "$1[REDACTED]",
        Regex("""(vdr_suite_media=)[^;\s"]+""", RegexOption.IGNORE_CASE) to "$1[REDACTED]",
        Regex("""("credentialSecret"\s*:\s*")[^"]+(")""", RegexOption.IGNORE_CASE) to "$1[REDACTED]$2",
        Regex("""("pairingToken"\s*:\s*")[^"]+(")""", RegexOption.IGNORE_CASE) to "$1[REDACTED]$2",
    )

    fun redact(input: String): String {
        var result = input
        for ((regex, replacement) in patterns) {
            result = regex.replace(result, replacement)
        }
        return result
    }
}
