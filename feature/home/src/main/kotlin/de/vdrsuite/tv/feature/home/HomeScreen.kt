package de.vdrsuite.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.ContinueWatchingItem
import de.vdrsuite.tv.core.domain.model.DeviceAuthStatus
import de.vdrsuite.tv.core.domain.model.EpgNowNextResult
import de.vdrsuite.tv.core.domain.model.RecordingArtworkUrls
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.ui.components.ChannelLogoBadge
import de.vdrsuite.tv.core.ui.components.LocalVdrSuiteMediaConfig
import de.vdrsuite.tv.core.ui.components.RecordingDisplayFormatter
import de.vdrsuite.tv.core.ui.components.TvActionButton
import de.vdrsuite.tv.core.ui.components.TvFocusCard
import de.vdrsuite.tv.core.ui.components.VdrSuiteArtworkImage
import de.vdrsuite.tv.core.ui.components.VdrSuiteChannelLogoResolver
import de.vdrsuite.tv.core.ui.navigation.TvDestination
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface HomeFocusedTarget {
    data class Channel(val channel: ChannelIdentity) : HomeFocusedTarget
    data class Recording(val recording: RecordingItem) : HomeFocusedTarget
    data class Continue(val item: ContinueWatchingItem) : HomeFocusedTarget
    data object None : HomeFocusedTarget
}

/**
 * Rich Google-TV / Channels-DVR Immersive Home Screen:
 * - Top immersive area dynamically displays live EPG (Now/Next + progress + synopsis) for focused channels
 *   and formatted date, duration, and full synopsis for focused recordings.
 * - Real 1-click playable rails with broadcaster logo badges.
 */
@Composable
fun HomeScreen(
    authStatus: DeviceAuthStatus,
    recentChannels: List<ChannelIdentity>,
    channels: List<ChannelIdentity>,
    continueWatching: List<ContinueWatchingItem>,
    recentRecordings: List<RecordingItem>,
    focusedChannelEpg: EpgNowNextResult?,
    hydratedRecordingDetail: RecordingItem?,
    recordingArtworkById: Map<String, RecordingArtworkUrls> = emptyMap(),
    activeBackendId: String?,
    autoFocusNonce: Int,
    onFocusChannel: (ChannelIdentity) -> Unit,
    onFocusRecording: (RecordingItem) -> Unit,
    onPlayChannel: (ChannelIdentity) -> Unit,
    onPlayRecording: (RecordingItem, Boolean) -> Unit,
    onResumeContinueWatching: (ContinueWatchingItem, String) -> Unit,
    onNavigate: (TvDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (authStatus is DeviceAuthStatus.NotPaired) {
        UnpairedWelcomeHome(
            onStartSetup = { onNavigate(TvDestination.SETTINGS) },
            modifier = modifier,
        )
        return
    }

    val firstCardFocus = remember { FocusRequester() }
    val hasFirstCard = recentChannels.isNotEmpty() || (continueWatching.isNotEmpty() && activeBackendId != null) || channels.isNotEmpty()

    LaunchedEffect(autoFocusNonce, hasFirstCard) {
        if (autoFocusNonce > 0 && hasFirstCard) {
            delay(80L)
            runCatching { firstCardFocus.requestFocus() }
        }
    }

    var focusedTarget by remember(recentChannels.firstOrNull()?.channelId, channels.firstOrNull()?.channelId, continueWatching.firstOrNull()?.recordingId) {
        mutableStateOf<HomeFocusedTarget>(
            when {
                recentChannels.isNotEmpty() -> HomeFocusedTarget.Channel(recentChannels.first())
                continueWatching.isNotEmpty() -> HomeFocusedTarget.Continue(continueWatching.first())
                channels.isNotEmpty() -> HomeFocusedTarget.Channel(channels.first())
                recentRecordings.isNotEmpty() -> HomeFocusedTarget.Recording(recentRecordings.first())
                else -> HomeFocusedTarget.None
            },
        )
    }

    LaunchedEffect(focusedTarget) {
        val target = focusedTarget
        if (target is HomeFocusedTarget.Channel) {
            onFocusChannel(target.channel)
        } else if (target is HomeFocusedTarget.Recording) {
            onFocusRecording(target.recording)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = 20.dp, bottom = 14.dp),
    ) {
        // Rich Dynamic Immersive Header (Live EPG for channels, Date/Duration/Synopsis for recordings)
        ImmersiveDetailHeader(
            target = focusedTarget,
            channelEpg = focusedChannelEpg,
            hydratedRecording = hydratedRecordingDetail,
            recordingArtworkById = recordingArtworkById,
            modifier = Modifier
                .fillMaxWidth()
                .height(205.dp)
                .padding(horizontal = 36.dp),
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Scrollable Horizontal Media Rails
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(24.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            // Row 1: Combined "Zuletzt genutzt" (Last 5 Live Channels + Continue Watching Recordings)
            if (recentChannels.isNotEmpty() || (continueWatching.isNotEmpty() && activeBackendId != null)) {
                item(key = "rail-recent-combo") {
                    MediaRailSection(title = "Zuletzt genutzt") {
                        items(recentChannels.take(5), key = { "recent-ch:${it.backendId}:${it.channelId}" }) { ch ->
                            val isVeryFirst = ch.channelId == recentChannels.firstOrNull()?.channelId
                            TvFocusCard(
                                onClick = { onPlayChannel(ch) },
                                onFocused = {
                                    focusedTarget = HomeFocusedTarget.Channel(ch)
                                    onFocusChannel(ch)
                                },
                                backgroundBrush = Brush.linearGradient(
                                    listOf(Color(0xFF1A2D4D), Color(0xFF101827)),
                                ),
                                modifier = Modifier
                                    .width(220.dp)
                                    .height(124.dp)
                                    .then(if (isVeryFirst) Modifier.focusRequester(firstCardFocus) else Modifier),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(14.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        ChannelLogoBadge(channelName = ch.name, size = 52.dp)
                                        Text(
                                            text = ch.channelNumber.toString(),
                                            color = VdrSuiteColors.KickerBlue,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = ch.name,
                                        color = VdrSuiteColors.TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        if (activeBackendId != null) {
                            items(continueWatching, key = { "cw:${it.recordingId}" }) { item ->
                                val frac = item.durationSeconds?.takeIf { it > 0 }?.let {
                                    (item.positionSeconds.toFloat() / it.toFloat()).coerceIn(0f, 1f)
                                }
                                TvFocusCard(
                                    onClick = { onResumeContinueWatching(item, activeBackendId) },
                                    onFocused = { focusedTarget = HomeFocusedTarget.Continue(item) },
                                    backgroundBrush = Brush.linearGradient(
                                        listOf(Color(0xFF1F304D), Color(0xFF121A2B)),
                                    ),
                                    modifier = Modifier
                                        .width(250.dp)
                                        .height(124.dp),
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(14.dp),
                                    ) {
                                        Text(
                                            text = "Weiterschauen · ${formatTime(item.positionSeconds)}",
                                            color = VdrSuiteColors.KickerBlue,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Column {
                                            Text(
                                                text = item.title.ifBlank { "Aufnahme" },
                                                color = VdrSuiteColors.TextPrimary,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (frac != null) {
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(4.dp)
                                                        .clip(RoundedCornerShape(2.dp))
                                                        .background(Color(0x33FFFFFF)),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth(frac)
                                                            .height(4.dp)
                                                            .background(VdrSuiteColors.FocusAccent),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (channels.isNotEmpty()) {
                item(key = "rail-live") {
                    MediaRailSection(title = "Live-TV") {
                        items(channels.take(24), key = { "ch:${it.backendId}:${it.channelId}" }) { ch ->
                            TvFocusCard(
                                onClick = { onPlayChannel(ch) },
                                onFocused = {
                                    focusedTarget = HomeFocusedTarget.Channel(ch)
                                    onFocusChannel(ch)
                                },
                                backgroundBrush = Brush.linearGradient(
                                    listOf(Color(0xFF172742), Color(0xFF101726)),
                                ),
                                modifier = Modifier
                                    .width(215.dp)
                                    .height(118.dp),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(14.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        ChannelLogoBadge(channelName = ch.name, size = 52.dp)
                                        Text(
                                            text = ch.channelNumber.toString(),
                                            color = VdrSuiteColors.KickerBlue,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = ch.name,
                                        color = VdrSuiteColors.TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (recentRecordings.isNotEmpty()) {
                item(key = "rail-recordings") {
                    MediaRailSection(title = "Aufnahmen") {
                        items(recentRecordings.take(24), key = { "rec:${it.recordingId}" }) { rec ->
                            val dateStr = RecordingDisplayFormatter.formatRecordedAt(rec.recordedAt)
                            val durStr = RecordingDisplayFormatter.formatDuration(rec.durationSeconds, rec.durationKnown)
                            TvFocusCard(
                                onClick = { onPlayRecording(rec, false) },
                                onFocused = {
                                    focusedTarget = HomeFocusedTarget.Recording(rec)
                                    onFocusRecording(rec)
                                },
                                backgroundBrush = Brush.linearGradient(
                                    listOf(Color(0xFF1E223A), Color(0xFF121625)),
                                ),
                                modifier = Modifier
                                    .width(245.dp)
                                    .height(124.dp),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(14.dp),
                                ) {
                                    Text(
                                        text = durStr.ifBlank { "Aufnahme" },
                                        color = VdrSuiteColors.KickerBlue,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Column {
                                        Text(
                                            text = rec.title,
                                            color = VdrSuiteColors.TextPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (dateStr.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = dateStr,
                                                color = VdrSuiteColors.TextMuted,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (channels.isEmpty() && recentRecordings.isEmpty()) {
                item(key = "quick-actions") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(horizontal = 36.dp),
                    ) {
                        TvActionButton(
                            label = "Live-TV öffnen",
                            primary = true,
                            onClick = { onNavigate(TvDestination.LIVE) },
                        )
                        TvActionButton(
                            label = "Aufnahmen öffnen",
                            onClick = { onNavigate(TvDestination.RECORDINGS) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImmersiveDetailHeader(
    target: HomeFocusedTarget,
    channelEpg: EpgNowNextResult?,
    hydratedRecording: RecordingItem?,
    recordingArtworkById: Map<String, RecordingArtworkUrls>,
    modifier: Modifier = Modifier,
) {
    val baseUrl = LocalVdrSuiteMediaConfig.current.serverBaseUrl
    val headerArtUrl = when (target) {
        is HomeFocusedTarget.Channel -> {
            val nowItem = channelEpg?.takeIf { it.channelId == target.channel.channelId }?.now
            if (nowItem != null) {
                VdrSuiteChannelLogoResolver.epgArtworkUrl(
                    serverBaseUrl = baseUrl,
                    backendId = target.channel.backendId,
                    channelId = target.channel.channelId,
                    eventId = nowItem.eventId,
                )
            } else {
                null
            }
        }
        is HomeFocusedTarget.Recording -> {
            val rec = hydratedRecording?.takeIf { it.recordingId == target.recording.recordingId } ?: target.recording
            val art = recordingArtworkById[rec.recordingId]
            VdrSuiteChannelLogoResolver.resolveServerRelativeUrl(baseUrl, art?.fanartUrl ?: art?.posterUrl)
                ?: VdrSuiteChannelLogoResolver.recordingPreferredArtworkUrl(
                    serverBaseUrl = baseUrl,
                    backendId = rec.backendId,
                    recordingId = rec.recordingId,
                    artworkId = rec.preferredArtworkId,
                )
        }
        else -> null
    }

    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(VdrSuiteColors.SurfaceCard, VdrSuiteColors.BackdropMid.copy(alpha = 0.6f)),
                ),
            )
            .padding(horizontal = 26.dp, vertical = 20.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.Top,
            modifier = Modifier.weight(1f),
        ) {
        when (target) {
            is HomeFocusedTarget.Channel -> {
                val ch = target.channel
                val matchingEpg = channelEpg?.takeIf { it.channelId == ch.channelId }
                val nowItem = matchingEpg?.now
                val nextItem = matchingEpg?.next

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ChannelLogoBadge(channelName = ch.name, size = 44.dp)
                    Text(
                        text = "${ch.channelNumber}  ${ch.name}",
                        color = VdrSuiteColors.KickerBlue,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (nowItem != null) {
                        Text(
                            text = "·  ${formatClockRange(nowItem.startEpochSeconds, nowItem.endEpochSeconds)}",
                            color = VdrSuiteColors.TextMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (nowItem != null) {
                    Text(
                        text = nowItem.title,
                        color = VdrSuiteColors.TextPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val desc = nowItem.subtitle.takeIf { it.isNotBlank() }
                        ?: nowItem.description.takeIf { it.isNotBlank() }
                    if (desc != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = desc,
                            color = VdrSuiteColors.TextSecondary,
                            fontSize = 15.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val nowSec = System.currentTimeMillis() / 1000L
                    val dur = (nowItem.endEpochSeconds - nowItem.startEpochSeconds).coerceAtLeast(1L)
                    val frac = ((nowSec - nowItem.startEpochSeconds).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(260.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0x33FFFFFF)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(frac)
                                    .height(4.dp)
                                    .background(VdrSuiteColors.FocusAccent),
                            )
                        }
                        if (nextItem != null) {
                            Text(
                                text = "Danach: ${formatClockRange(nextItem.startEpochSeconds, nextItem.endEpochSeconds)} · ${nextItem.title}",
                                color = VdrSuiteColors.TextMuted,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            is HomeFocusedTarget.Recording -> {
                val rec = hydratedRecording?.takeIf { it.recordingId == target.recording.recordingId }
                    ?: target.recording
                val dateStr = RecordingDisplayFormatter.formatRecordedAt(rec.recordedAt)
                val durStr = RecordingDisplayFormatter.formatDuration(rec.durationSeconds, rec.durationKnown)
                val meta = listOfNotNull(
                    "AUFNAHME",
                    dateStr.takeIf { it.isNotBlank() },
                    durStr.takeIf { it.isNotBlank() },
                ).joinToString("  ·  ")

                Text(
                    text = meta,
                    color = VdrSuiteColors.KickerBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = rec.title,
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val synopsis = rec.description.takeIf { it.isNotBlank() }
                    ?: rec.subtitle.takeIf { it.isNotBlank() }
                if (synopsis != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = synopsis,
                        color = VdrSuiteColors.TextSecondary,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            is HomeFocusedTarget.Continue -> {
                val cw = target.item
                val frac = cw.durationSeconds?.takeIf { it > 0 }?.let {
                    (cw.positionSeconds.toFloat() / it.toFloat()).coerceIn(0f, 1f)
                }
                Text(
                    text = "WEITERSCHAUEN  ·  AB ${formatTime(cw.positionSeconds)}",
                    color = VdrSuiteColors.KickerBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = cw.title.ifBlank { "Aufnahme fortsetzen" },
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (cw.subtitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = cw.subtitle,
                        color = VdrSuiteColors.TextSecondary,
                        fontSize = 15.sp,
                        maxLines = 2,
                    )
                }
                if (frac != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .width(300.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0x33FFFFFF)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(5.dp)
                                .background(VdrSuiteColors.FocusAccent),
                        )
                    }
                }
            }

            HomeFocusedTarget.None -> {
                Text(
                    text = "VDR-Suite",
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Deine Sender und Aufnahmen werden geladen …",
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 16.sp,
                )
            }
        }
        }
        if (headerArtUrl != null) {
            VdrSuiteArtworkImage(
                url = headerArtUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(265.dp)
                    .height(162.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )
        }
    }
}

@Composable
private fun MediaRailSection(
    title: String,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = VdrSuiteColors.TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 36.dp),
        )
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(horizontal = 36.dp),
            content = content,
        )
    }
}

@Composable
private fun UnpairedWelcomeHome(
    onStartSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 64.dp),
    ) {
        Text(
            text = "WILLKOMMEN BEI VDR-SUITE",
            color = VdrSuiteColors.KickerBlue,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.8.sp,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Dein Fernsehen.\nEinfach & direkt.",
            color = VdrSuiteColors.TextPrimary,
            fontSize = 44.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 52.sp,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Verbinde diesen Fernseher in zwei kurzen Schritten mit deinem VDR-Suite-Server.",
            color = VdrSuiteColors.TextSecondary,
            fontSize = 18.sp,
        )
        Spacer(modifier = Modifier.height(32.dp))
        TvActionButton(
            label = "Jetzt einrichten",
            primary = true,
            onClick = onStartSetup,
        )
    }
}

private fun formatTime(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

private fun formatClockRange(startEpochSeconds: Long, endEpochSeconds: Long): String {
    if (startEpochSeconds <= 0L) return "--:--"
    val fmt = SimpleDateFormat("HH:mm", Locale.GERMANY)
    val start = fmt.format(Date(startEpochSeconds * 1000L))
    val end = if (endEpochSeconds > 0L) fmt.format(Date(endEpochSeconds * 1000L)) else "--:--"
    return "$start – $end"
}
