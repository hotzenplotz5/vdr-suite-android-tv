package de.vdrsuite.tv.core.network.media

import okhttp3.Headers
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ephemeral, RAM-only store for the active VDR-Suite MediaSession cookie (`vdr_suite_media=...`).
 *
 * Security invariants:
 * - Strictly session-scoped, never written to DataStore/SharedPreferences/disk.
 * - Never logged or exposed in UI/error messages.
 * - Used ONLY by Media3's `OkHttpDataSource` on `/api/v1/media/sessions/{sessionId}/...`.
 * - Control-plane `Authorization: VDR-Suite-Device` is NEVER sent on media routes.
 */
@Singleton
class MediaSessionCookieStore @Inject constructor() {

    private val cookiePattern = Regex("""^vdr_suite_media=[^\s;]{8,512}$""")

    @Volatile
    private var activeSessionId: String? = null

    @Volatile
    private var activeCookiePair: String? = null

    fun updateFromSessionResponse(
        sessionId: String,
        responseHeaders: Headers,
        nativeMediaCookie: String? = null,
    ) {
        val candidate = nativeMediaCookie?.trim()?.takeIf { cookiePattern.matches(it) }
            ?: extractFromSetCookieHeaders(responseHeaders)

        if (candidate != null) {
            activeSessionId = sessionId
            activeCookiePair = candidate
        }
    }

    fun getCookieHeaderForActiveSession(): String? = activeCookiePair

    fun getActiveSessionId(): String? = activeSessionId

    fun clear() {
        activeSessionId = null
        activeCookiePair = null
    }

    private fun extractFromSetCookieHeaders(headers: Headers): String? {
        for (raw in headers.values("Set-Cookie")) {
            val pair = raw.substringBefore(';').trim()
            if (cookiePattern.matches(pair)) {
                return pair
            }
        }
        return null
    }
}
