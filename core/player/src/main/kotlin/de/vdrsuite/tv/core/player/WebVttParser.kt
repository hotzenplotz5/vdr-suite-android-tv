package de.vdrsuite.tv.core.player

/**
 * Lightweight, allocation-conscious WebVTT parser for VDR-Suite's bounded (<= 1 MiB)
 * `POST /api/v1/recording-playback-sessions/{id}/subtitles` `text/vtt` responses.
 */
data class WebVttCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

object WebVttParser {
    private val timestampRegex = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})""")
    private val htmlTagRegex = Regex("""<[^>]+>""")

    fun parse(vtt: String): List<WebVttCue> {
        val cues = mutableListOf<WebVttCue>()
        val lines = vtt.replace("\r\n", "\n").split("\n")
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.contains("-->")) {
                val parts = line.split("-->")
                val startMs = parseTimestampMs(parts.getOrNull(0)?.trim().orEmpty())
                val endMs = parseTimestampMs(parts.getOrNull(1)?.trim()?.substringBefore(' ').orEmpty())
                i++
                val textLines = mutableListOf<String>()
                while (i < lines.size && lines[i].isNotBlank()) {
                    val cleaned = htmlTagRegex.replace(lines[i].trim(), "")
                    if (cleaned.isNotEmpty()) textLines += cleaned
                    i++
                }
                if (startMs != null && endMs != null && endMs > startMs && textLines.isNotEmpty()) {
                    cues += WebVttCue(startMs = startMs, endMs = endMs, text = textLines.joinToString("\n"))
                }
            } else {
                i++
            }
        }
        return cues
    }

    fun activeTextAt(cues: List<WebVttCue>, positionMs: Long): String? =
        cues.firstOrNull { positionMs in it.startMs..it.endMs }?.text

    private fun parseTimestampMs(raw: String): Long? {
        val m = timestampRegex.matchEntire(raw) ?: return null
        val hours = m.groupValues[1].toLongOrNull() ?: 0L
        val minutes = m.groupValues[2].toLongOrNull() ?: return null
        val seconds = m.groupValues[3].toLongOrNull() ?: return null
        val millis = m.groupValues[4].toLongOrNull() ?: return null
        return ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
    }
}
