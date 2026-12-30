package de.vdrsuite.tv.core.player

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import de.vdrsuite.tv.core.domain.model.AppBuildInfo
import de.vdrsuite.tv.core.domain.model.ClientMediaCapabilities
import de.vdrsuite.tv.core.domain.model.PlayerProfileKey
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Probes actual Android TV hardware/platform decoders via `MediaCodecList` rather than
 * hardcoding unverified codec claims (per VDR-Suite Public API v1 capability contract).
 */
@Singleton
class HardwareCapabilityProbe @Inject constructor(
    @ApplicationContext private val context: Context,
    private val buildInfo: AppBuildInfo,
) {
    fun probeRecordingCapabilities(preferFmp4ForSeek: Boolean = false): ClientMediaCapabilities {
        val supportedMimes = discoverDecoderMimes()

        val videoCodecs = buildList {
            if (MediaFormat.MIMETYPE_VIDEO_AVC in supportedMimes) add("h264")
            if (MediaFormat.MIMETYPE_VIDEO_HEVC in supportedMimes) {
                add("hevc")
                add("h265")
            }
            if (MediaFormat.MIMETYPE_VIDEO_MPEG2 in supportedMimes) add("mpeg2video")
        }.ifEmpty { listOf("h264") }

        // Do NOT advertise "mp2"/"mp3": Android's c2.android.mp3.decoder fails with
        // ERROR_CODE_DECODING_FAILED when DVB MP2 audio is remuxed as audio/mpeg inside hls-fmp4.
        // Advertising only aac/ac3/eac3 ensures VDR-Suite remuxes video natively and transcodes
        // legacy DVB MP2 tracks cleanly to AAC.
        val audioCodecs = buildList {
            if (MediaFormat.MIMETYPE_AUDIO_AAC in supportedMimes) add("aac")
            if (MediaFormat.MIMETYPE_AUDIO_AC3 in supportedMimes) add("ac3")
            if (MediaFormat.MIMETYPE_AUDIO_EAC3 in supportedMimes) add("eac3")
        }.ifEmpty { listOf("aac") }

        val metrics = context.resources.displayMetrics
        val maxW = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1920)
        val maxH = minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1080)

        return ClientMediaCapabilities(
            // Advertise "progressive" alongside "hls" so VDR-Suite can serve compatible HD recordings
            // via `progressive-direct` (HTTP byte-range seeking across the full duration, like Kodi),
            // while still falling back automatically to `hls-ts` / `hls-fmp4` when audio transcoding is needed.
            protocols = if (preferFmp4ForSeek) listOf("hls") else listOf("progressive", "hls"),
            containers = if (preferFmp4ForSeek) listOf("fmp4") else listOf("mpeg-ts", "fmp4"),
            videoCodecs = videoCodecs,
            audioCodecs = audioCodecs,
            supportsByteRanges = true,
            maxVideoWidth = maxW,
            maxVideoHeight = maxH,
            maxAudioChannels = if ("ac3" in audioCodecs || "eac3" in audioCodecs) 6 else 2,
        )
    }

    fun probeLiveCapabilities(): ClientMediaCapabilities =
        probeRecordingCapabilities().copy(
            protocols = listOf("progressive"),
            containers = listOf("fmp4", "mp4"),
        )

    fun buildProfileKey(): PlayerProfileKey {
        val release = Build.VERSION.RELEASE.orEmpty().replace(Regex("[^A-Za-z0-9._:-]"), "_").ifBlank { "unknown" }
        return PlayerProfileKey(
            appVersion = buildInfo.versionName,
            firmwareVersion = "Android-$release",
            playerVersion = "media3-1.5.1",
            engine = "native",
        )
    }

    private fun discoverDecoderMimes(): Set<String> = runCatching {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        buildSet {
            for (info in list.codecInfos) {
                if (!info.isEncoder) {
                    for (type in info.supportedTypes) {
                        add(type.lowercase())
                    }
                }
            }
        }
    }.getOrDefault(emptySet())
}
