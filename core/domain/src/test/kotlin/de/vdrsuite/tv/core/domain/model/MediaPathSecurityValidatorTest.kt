package de.vdrsuite.tv.core.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MediaPathSecurityValidatorTest {

    private val base = ServerBaseUrl("https://suite.example/vdr-suite", isCleartextLan = false)
    private val sid = "ms_0123456789abcdef0123456789abcdef"

    @Test
    fun `accepts valid same-origin recording and live media paths under proxy prefix`() {
        assertEquals(
            "https://suite.example/vdr-suite/api/v1/media/sessions/$sid/hls/master.m3u8",
            MediaPathSecurityValidator.resolveValidatedMediaUrl(
                base,
                sid,
                "/vdr-suite/api/v1/media/sessions/$sid/hls/master.m3u8",
                isLive = false,
            ),
        )
        assertEquals(
            "https://suite.example/vdr-suite/api/v1/media/sessions/$sid/recording/stream.ts",
            MediaPathSecurityValidator.resolveValidatedMediaUrl(
                base,
                sid,
                "/vdr-suite/api/v1/media/sessions/$sid/recording/stream.ts",
                isLive = false,
            ),
        )
        assertEquals(
            "https://suite.example/vdr-suite/api/v1/media/sessions/$sid/live/stream.mp4",
            MediaPathSecurityValidator.resolveValidatedMediaUrl(
                base,
                sid,
                "/vdr-suite/api/v1/media/sessions/$sid/live/stream.mp4",
                isLive = true,
            ),
        )
        // Direct LAN daemon without /vdr-suite proxy prefix still resolves hardcoded /vdr-suite live path cleanly
        val directLanBase = ServerBaseUrl("http://192.168.0.10:18080", isCleartextLan = true)
        assertEquals(
            "http://192.168.0.10:18080/api/v1/media/sessions/$sid/live/stream.mp4",
            MediaPathSecurityValidator.resolveValidatedMediaUrl(
                directLanBase,
                sid,
                "/vdr-suite/api/v1/media/sessions/$sid/live/stream.mp4",
                isLive = true,
            ),
        )
    }

    @Test
    fun `rejects query tokens, traversal, wrong prefix, or mismatched session IDs`() {
        assertNull(
            MediaPathSecurityValidator.resolveValidatedMediaUrl(
                base,
                sid,
                "/vdr-suite/api/v1/media/sessions/$sid/hls/master.m3u8?token=secret",
                isLive = false,
            ),
        )
        assertNull(
            MediaPathSecurityValidator.resolveValidatedMediaUrl(
                base,
                sid,
                "/vdr-suite/api/v1/media/sessions/$sid/../other/hls/master.m3u8",
                isLive = false,
            ),
        )
        assertNull(
            MediaPathSecurityValidator.resolveValidatedMediaUrl(
                base,
                sid,
                "/other-prefix/api/v1/media/sessions/$sid/hls/master.m3u8",
                isLive = false,
            ),
        )
        assertNull(
            MediaPathSecurityValidator.resolveValidatedMediaUrl(
                base,
                sid,
                "/vdr-suite/api/v1/media/sessions/$sid/recording/stream.mp4", // live expects /live/stream.mp4
                isLive = true,
            ),
        )
    }
}
