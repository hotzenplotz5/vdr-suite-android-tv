package de.vdrsuite.tv.core.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WebVttParserTest {

    @Test
    fun `parses cues, strips html tags, and resolves active text by timestamp`() {
        val sample = """
            WEBVTT

            00:00:01.000 --> 00:00:03.500
            <i>Erste Zeile</i>
            Zweite Zeile

            01:02:03.000 --> 01:02:05.000
            Späterer Untertitel
        """.trimIndent()

        val cues = WebVttParser.parse(sample)
        assertEquals(2, cues.size)
        assertEquals("Erste Zeile\nZweite Zeile", WebVttParser.activeTextAt(cues, 2_000L))
        assertNull(WebVttParser.activeTextAt(cues, 5_000L))
        assertEquals("Späterer Untertitel", WebVttParser.activeTextAt(cues, 3_724_000L))
    }
}
