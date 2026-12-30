package de.vdrsuite.tv.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

private val resolvedChannelLogoUrls = ConcurrentHashMap<String, String>()

/**
 * Loads real VDR-Suite channel logos from `{serverBaseUrl}/channel-logos/{name}.png`
 * (disk- and memory-cached via Coil) with automatic candidate fallback and a clean
 * styled broadcaster monogram fallback if no logo file exists on the server.
 */
@Composable
fun ChannelLogoBadge(
    channelName: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    val mediaConfig = LocalVdrSuiteMediaConfig.current
    val baseUrl = mediaConfig.serverBaseUrl
    val cacheKey = "$baseUrl|${channelName.trim().lowercase(Locale.GERMANY)}"

    val candidates = remember(cacheKey) {
        val known = resolvedChannelLogoUrls[cacheKey]
        if (known != null) {
            listOf(known)
        } else {
            VdrSuiteChannelLogoResolver.candidates(baseUrl, channelName)
        }
    }

    var candidateIndex by remember(cacheKey) { mutableIntStateOf(0) }
    var imageLoaded by remember(cacheKey) { mutableStateOf(resolvedChannelLogoUrls.containsKey(cacheKey)) }
    val currentUrl = candidates.getOrNull(candidateIndex)
    val style = resolveBroadcasterStyle(channelName)
    val shape = RoundedCornerShape(10.dp)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(width = size * 1.45f, height = size)
            .clip(shape)
            .background(
                if (imageLoaded) {
                    Brush.linearGradient(listOf(Color(0xFFF8FAFC), Color(0xFFE2E8F0)))
                } else {
                    Brush.linearGradient(listOf(style.bgStart, style.bgEnd))
                },
            )
            .padding(horizontal = 4.dp, vertical = 3.dp),
    ) {
        if (!imageLoaded) {
            Text(
                text = style.shortLabel,
                color = Color.White,
                fontSize = if (style.shortLabel.length <= 3) 13.sp else 11.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        if (currentUrl != null) {
            AsyncImage(
                model = currentUrl,
                contentDescription = channelName,
                contentScale = ContentScale.Fit,
                onSuccess = {
                    imageLoaded = true
                    resolvedChannelLogoUrls[cacheKey] = currentUrl
                },
                onError = {
                    if (candidateIndex + 1 < candidates.size) {
                        candidateIndex += 1
                    } else {
                        candidateIndex = candidates.size
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private data class BroadcasterStyle(
    val shortLabel: String,
    val bgStart: Color,
    val bgEnd: Color,
)

private fun resolveBroadcasterStyle(rawName: String): BroadcasterStyle {
    val upper = rawName.trim().uppercase(Locale.GERMANY)
    return when {
        upper.startsWith("DAS ERSTE") || upper.startsWith("ARD") ->
            BroadcasterStyle("ARD", Color(0xFF0B3D91), Color(0xFF062356))

        upper.startsWith("ZDFNEO") || upper.startsWith("ZDF_NEO") ->
            BroadcasterStyle("neo", Color(0xFF0F766E), Color(0xFF115E59))

        upper.startsWith("ZDFINFO") ->
            BroadcasterStyle("INFO", Color(0xFF0369A1), Color(0xFF075985))

        upper.startsWith("ZDF") ->
            BroadcasterStyle("ZDF", Color(0xFFEA580C), Color(0xFFC2410C))

        upper.startsWith("ARTE") ->
            BroadcasterStyle("arte", Color(0xFFE11D48), Color(0xFFBE123C))

        upper.startsWith("3SAT") ->
            BroadcasterStyle("3sat", Color(0xFFDC2626), Color(0xFF991B1B))

        upper.startsWith("SWR") ->
            BroadcasterStyle("SWR", Color(0xFF1D4ED8), Color(0xFF1E3A8A))

        upper.startsWith("WDR") ->
            BroadcasterStyle("WDR", Color(0xFF0284C7), Color(0xFF0369A1))

        upper.startsWith("NDR") ->
            BroadcasterStyle("NDR", Color(0xFF1E40AF), Color(0xFF172554))

        upper.startsWith("BR ") || upper == "BR" || upper.startsWith("BAYERN") ->
            BroadcasterStyle("BR", Color(0xFF0284C7), Color(0xFF075985))

        upper.startsWith("HR") ->
            BroadcasterStyle("hr", Color(0xFF2563EB), Color(0xFF1D4ED8))

        upper.startsWith("MDR") ->
            BroadcasterStyle("MDR", Color(0xFF0284C7), Color(0xFF0C4A6E))

        upper.startsWith("RBB") ->
            BroadcasterStyle("rbb", Color(0xFFB91C1C), Color(0xFF7F1D1D))

        upper.startsWith("PHOENIX") ->
            BroadcasterStyle("PHX", Color(0xFF0E7490), Color(0xFF155E75))

        upper.startsWith("KIKA") ->
            BroadcasterStyle("KiKA", Color(0xFF16A34A), Color(0xFF15803D))

        upper.startsWith("ONE") ->
            BroadcasterStyle("ONE", Color(0xFF4F46E5), Color(0xFF3730A3))

        upper.startsWith("RTL") ->
            BroadcasterStyle("RTL", Color(0xFF2563EB), Color(0xFFDC2626))

        upper.startsWith("SAT.1") || upper.startsWith("SAT1") ->
            BroadcasterStyle("SAT.1", Color(0xFFD97706), Color(0xFF9333EA))

        upper.startsWith("PROSIEBEN") || upper.startsWith("PRO7") ->
            BroadcasterStyle("PRO7", Color(0xFFDC2626), Color(0xFF991B1B))

        upper.startsWith("VOX") ->
            BroadcasterStyle("VOX", Color(0xFFBE123C), Color(0xFF881337))

        upper.startsWith("KABEL") ->
            BroadcasterStyle("K1", Color(0xFFEA580C), Color(0xFF9A3412))

        upper.startsWith("N-TV") || upper.startsWith("NTV") ->
            BroadcasterStyle("ntv", Color(0xFFB91C1C), Color(0xFF7F1D1D))

        upper.startsWith("WELT") ->
            BroadcasterStyle("WELT", Color(0xFF1E3A8A), Color(0xFF0F172A))

        upper.startsWith("EUROSPORT") ->
            BroadcasterStyle("EURO", Color(0xFF1D4ED8), Color(0xFF0F172A))

        upper.startsWith("ORF") ->
            BroadcasterStyle("ORF", Color(0xFFDC2626), Color(0xFF991B1B))

        upper.startsWith("SRF") ->
            BroadcasterStyle("SRF", Color(0xFFB91C1C), Color(0xFF7F1D1D))

        else -> {
            val cleaned = rawName
                .replace(Regex("""\b(HD|UHD|SD|4K|FHD)\b""", RegexOption.IGNORE_CASE), "")
                .trim()
            val words = cleaned.split(Regex("""\s+""")).filter { it.isNotBlank() }
            val abbr = when {
                words.size >= 2 -> "${words[0].take(2)}${words[1].take(1)}".uppercase(Locale.GERMANY)
                words.size == 1 -> words[0].take(4).uppercase(Locale.GERMANY)
                else -> "TV"
            }
            val palettes = listOf(
                Color(0xFF1E3A5F) to Color(0xFF10233D),
                Color(0xFF2B3A67) to Color(0xFF192240),
                Color(0xFF1E4D4F) to Color(0xFF102D2F),
                Color(0xFF4A2E5C) to Color(0xFF2C1938),
                Color(0xFF4A3728) to Color(0xFF2B1F16),
            )
            val pair = palettes[abs(upper.hashCode()) % palettes.size]
            BroadcasterStyle(abbr, pair.first, pair.second)
        }
    }
}

/**
 * Formats VDR-Suite `recordedAt` timestamps (Unix epoch seconds like `"1735413300"`, ISO-8601,
 * or `"YYYY-MM-DD HH:MM:SS"`) into clean German living-room dates (`28.12.2026 · 20:15`)
 * and formats durations (`1 Std. 30 Min.` / `45 Min.`).
 */
object RecordingDisplayFormatter {

    fun formatRecordedAt(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        // 1. Unix epoch seconds (e.g. "1735413300" — removes the "weird number"!)
        val epochSeconds = trimmed.toLongOrNull()
        if (epochSeconds != null && epochSeconds > 946_684_800L) {
            val ms = if (epochSeconds > 100_000_000_000L) epochSeconds else epochSeconds * 1000L
            return SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale.GERMANY).format(Date(ms))
        }

        // 2. ISO-8601 or "YYYY-MM-DD HH:MM:SS"
        val parsers = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd",
        )
        for (pattern in parsers) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(trimmed)
            }.getOrNull()
            if (parsed != null) {
                val outPattern = if (pattern == "yyyy-MM-dd") "dd.MM.yyyy" else "dd.MM.yyyy · HH:mm"
                return SimpleDateFormat(outPattern, Locale.GERMANY).format(parsed)
            }
        }
        return ""
    }

    fun formatDuration(durationSeconds: Int, durationKnown: Boolean = true): String {
        if (!durationKnown || durationSeconds <= 0) return ""
        val totalMinutes = (durationSeconds + 30) / 60
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "$hours Std. $mins Min."
            hours > 0 -> "$hours Std."
            else -> "$totalMinutes Min."
        }
    }
}
