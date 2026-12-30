package de.vdrsuite.tv.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import java.net.URLEncoder
import java.util.Locale

data class VdrSuiteMediaConfig(
    val serverBaseUrl: String = "",
)

val LocalVdrSuiteMediaConfig = compositionLocalOf { VdrSuiteMediaConfig() }

/**
 * Mirrors `web/frontend/channel-logos.js` from `hotzenplotz5/vdr-suite` to resolve
 * VDR channel logo URLs at `{serverBaseUrl}/channel-logos/{name}.png` (with German aliases).
 */
object VdrSuiteChannelLogoResolver {

    private val aliasMap: Map<String, List<String>> = mapOf(
        "zdfneo hd" to listOf("zdf_neo hd", "zdf neo hd", "zdfneo", "zdf_neo", "zdf neo"),
        "zdfneo" to listOf("zdf_neo", "zdf neo"),
        "zdfinfo hd" to listOf("zdfinfo", "zdf.info", "zdf info hd", "zdf info"),
        "zdfinfo" to listOf("zdf.info", "zdf info"),
        "tagesschau24 hd" to listOf("tagesschau24", "tagesschau 24 hd", "tagesschau 24"),
        "tagesschau24" to listOf("tagesschau 24"),
        "one hd" to listOf("one"),
        "phoenix hd" to listOf("phoenix"),
        "arte hd" to listOf("arte"),
        "3sat hd" to listOf("3sat"),
        "das erste hd" to listOf("das erste"),
        "ndr fs hh hd" to listOf("ndr fs hh", "ndr fernsehen hd", "ndr fernsehen"),
        "ndr fs mv hd" to listOf("ndr fs mv", "ndr fernsehen hd", "ndr fernsehen"),
        "ndr fs nds hd" to listOf("ndr fs nds", "ndr fernsehen hd", "ndr fernsehen"),
        "ndr fs sh hd" to listOf("ndr fs sh", "ndr fernsehen hd", "ndr fernsehen"),
        "ntv" to listOf("n-tv", "n tv"),
        "welt hd" to listOf("welt"),
        "pro sieben hd" to listOf("pro sieben", "prosieben hd", "prosieben", "pro7 hd", "pro7"),
        "pro sieben" to listOf("prosieben", "pro7"),
        "sat.1 hd" to listOf("sat.1", "sat1 hd", "sat1"),
        "sat.1" to listOf("sat1"),
        "rtlup hd" to listOf("rtlup", "rtl up hd", "rtl up"),
        "rtlup" to listOf("rtl up"),
        "kabel eins hd" to listOf("kabel eins", "kabeleins hd", "kabeleins"),
        "kabel eins" to listOf("kabeleins"),
        "sixx hd" to listOf("sixx"),
        "dmax hd" to listOf("dmax"),
        "tele 5 hd" to listOf("tele 5", "tele5 hd", "tele5"),
        "sport1 hd" to listOf("sport1"),
        "servustv hd deutschland" to listOf("servustv deutschland", "servus tv hd deutschland", "servus tv deutschland"),
        "servustv deutschland" to listOf("servus tv deutschland"),
    )

    fun candidates(serverBaseUrl: String, channelName: String): List<String> {
        val base = serverBaseUrl.trim().trimEnd('/')
        if (base.isBlank() || channelName.isBlank()) return emptyList()

        val names = LinkedHashSet<String>()
        fun addName(v: String) {
            val n = v.trim().replace(Regex("\\s+"), " ").lowercase(Locale.GERMANY)
            if (n.isNotEmpty()) names.add(n)
        }

        val norm = channelName.trim().replace(Regex("\\s+"), " ").lowercase(Locale.GERMANY)
        val withoutQuality = norm.replace(Regex("\\s+(hd|uhd|sd)$", RegexOption.IGNORE_CASE), "")

        addName(norm)
        addName(norm.replace(Regex("\\s*;.*$"), ""))
        addName(norm.replace(Regex("\\s*\\(.*\\)\\s*$"), ""))
        addName(withoutQuality)
        addName(norm.replace(" ", "_"))
        addName(norm.replace(" ", "-"))
        addName(norm.replace(" ", ""))
        addName(norm.replace("/", "~"))
        addName(withoutQuality.replace(" ", "_"))
        addName(withoutQuality.replace(" ", "-"))
        addName(withoutQuality.replace(" ", ""))
        addName(withoutQuality.replace("/", "~"))

        aliasMap[norm]?.forEach(::addName)
        aliasMap[withoutQuality]?.forEach(::addName)

        return buildList {
            for (name in names.take(8)) {
                val encoded = name.split("/")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
                if (encoded.isNotEmpty()) {
                    this.add("$base/channel-logos/$encoded.png")
                }
            }
        }
    }

    fun epgArtworkUrl(
        serverBaseUrl: String,
        backendId: String,
        channelId: String,
        eventId: String?,
    ): String? {
        val base = serverBaseUrl.trim().trimEnd('/')
        val cleanEventId = eventId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (base.isBlank() || backendId.isBlank() || channelId.isBlank()) return null
        val b = URLEncoder.encode(backendId, "UTF-8")
        val c = URLEncoder.encode(channelId, "UTF-8")
        val e = URLEncoder.encode(cleanEventId, "UTF-8")
        return "$base/api/v1/epg/preferred-artwork?backendId=$b&channelId=$c&eventId=$e"
    }

    fun resolveServerRelativeUrl(serverBaseUrl: String, relativeOrAbsolute: String?): String? {
        val raw = relativeOrAbsolute?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        val base = serverBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) return null
        return if (raw.startsWith("/")) "$base$raw" else "$base/$raw"
    }

    fun recordingPreferredArtworkUrl(
        serverBaseUrl: String,
        backendId: String,
        recordingId: String,
        artworkId: String?,
    ): String? {
        val base = serverBaseUrl.trim().trimEnd('/')
        val cleanArtId = artworkId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (base.isBlank() || backendId.isBlank() || recordingId.isBlank()) return null
        val recSeg = URLEncoder.encode(recordingId, "UTF-8").replace("+", "%20")
        val artSeg = URLEncoder.encode(cleanArtId, "UTF-8").replace("+", "%20")
        val backendParam = URLEncoder.encode(backendId, "UTF-8")
        return "$base/api/v1/recordings/$recSeg/artwork/$artSeg?backendId=$backendParam"
    }
}

@Composable
fun VdrSuiteArtworkImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    if (url.isNullOrBlank()) return
    Box(modifier = modifier) {
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
