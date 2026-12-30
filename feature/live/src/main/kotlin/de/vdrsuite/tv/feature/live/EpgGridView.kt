package de.vdrsuite.tv.feature.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.ui.components.ChannelLogoBadge
import de.vdrsuite.tv.core.ui.components.LocalVdrSuiteMediaConfig
import de.vdrsuite.tv.core.ui.components.TvActionButton
import de.vdrsuite.tv.core.ui.components.VdrSuiteArtworkImage
import de.vdrsuite.tv.core.ui.components.VdrSuiteChannelLogoResolver
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kodi / TiviMate-inspired Multi-Channel EPG Grid View:
 * - Top detail banner dynamically shows the focused programme's full title, time & synopsis.
 * - Multi-channel rows: left channel logo/number/name + right horizontally scrollable programme blocks.
 * - Pressing OK on any channel or programme immediately launches full-screen Live-TV.
 */
@Composable
fun EpgGridView(
    channels: List<ChannelIdentity>,
    epgByChannel: Map<String, List<EpgEventItem>>,
    isLoading: Boolean,
    onPlayChannel: (ChannelIdentity) -> Unit,
    onCreateTimer: (ChannelIdentity, EpgEventItem) -> Unit = { _, _ -> },
    onCreateSearchTimer: (ChannelIdentity, EpgEventItem) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    var focusedChannel by remember(channels) { mutableStateOf(channels.firstOrNull()) }
    var focusedEvent by remember { mutableStateOf<EpgEventItem?>(null) }
    var actionDialogPair by remember { mutableStateOf<Pair<ChannelIdentity, EpgEventItem>?>(null) }
    val nowSec = remember { System.currentTimeMillis() / 1000L }

    BackHandler(enabled = actionDialogPair != null) {
        actionDialogPair = null
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
        // Dynamic Top Synopsis Bar for focused EPG cell (with EPG artwork thumbnail)
        val baseUrl = LocalVdrSuiteMediaConfig.current.serverBaseUrl
        val focusedArtUrl = focusedChannel?.let { ch ->
            VdrSuiteChannelLogoResolver.epgArtworkUrl(baseUrl, ch.backendId, ch.channelId, focusedEvent?.eventId)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(VdrSuiteColors.SurfaceCard)
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    focusedChannel?.let { ch ->
                        ChannelLogoBadge(channelName = ch.name, size = 34.dp)
                        Text(
                            text = "${ch.channelNumber}  ${ch.name}",
                            color = VdrSuiteColors.FocusAccent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    focusedEvent?.let { ev ->
                        Text(
                            text = formatGridTimeRange(ev.startEpochSeconds, ev.endEpochSeconds),
                            color = VdrSuiteColors.TextMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = focusedEvent?.title ?: focusedChannel?.name ?: "EPG-Programmübersicht",
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val synopsis = focusedEvent?.description?.takeIf { it.isNotBlank() }
                    ?: focusedEvent?.subtitle?.takeIf { it.isNotBlank() }
                if (synopsis != null) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = synopsis,
                        color = VdrSuiteColors.TextSecondary,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (focusedArtUrl != null) {
                VdrSuiteArtworkImage(
                    url = focusedArtUrl,
                    contentDescription = focusedEvent?.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(176.dp)
                        .height(100.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Multi-Channel EPG Grid Rows
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            items(channels, key = { "grid:${it.backendId}:${it.channelId}" }) { channel ->
                val events = epgByChannel[channel.channelId].orEmpty()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // Left Channel Column
                    val chInteraction = remember { MutableInteractionSource() }
                    val chFocused by chInteraction.collectIsFocusedAsState()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .width(220.dp)
                            .height(66.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (chFocused) VdrSuiteColors.FocusGlow else VdrSuiteColors.SurfaceCard)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    focusedChannel = channel
                                    focusedEvent = events.firstOrNull()
                                }
                            }
                            .clickable(interactionSource = chInteraction, indication = null) {
                                onPlayChannel(channel)
                            }
                            .focusable(interactionSource = chInteraction)
                            .padding(horizontal = 10.dp),
                    ) {
                        ChannelLogoBadge(channelName = channel.name, size = 34.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${channel.channelNumber}",
                                color = if (chFocused) VdrSuiteColors.PrimaryStart else VdrSuiteColors.TextMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = channel.name,
                                color = if (chFocused) VdrSuiteColors.BackdropBase else VdrSuiteColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Right Horizontal Programme Timeline
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (events.isEmpty()) {
                            item(key = "empty:${channel.channelId}") {
                                Box(
                                    contentAlignment = Alignment.CenterStart,
                                    modifier = Modifier
                                        .width(260.dp)
                                        .height(66.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(VdrSuiteColors.SurfaceCard.copy(alpha = 0.6f))
                                        .padding(horizontal = 14.dp),
                                ) {
                                    Text(
                                        text = if (isLoading) "Lade EPG …" else "Kein EPG verfügbar",
                                        color = VdrSuiteColors.TextHint,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        } else {
                            items(
                                items = events,
                                key = { it.eventId ?: "${it.channelId}:${it.startEpochSeconds}" },
                            ) { event ->
                                val isLiveNow = nowSec in event.startEpochSeconds..event.endEpochSeconds
                                val durationMin = ((event.endEpochSeconds - event.startEpochSeconds) / 60L)
                                    .coerceIn(25L, 120L)
                                val cellWidth = (durationMin * 3.4f).dp.coerceIn(155.dp, 360.dp)

                                val interaction = remember { MutableInteractionSource() }
                                val focused by interaction.collectIsFocusedAsState()
                                val shape = RoundedCornerShape(10.dp)

                                Column(
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .width(cellWidth)
                                        .height(66.dp)
                                        .clip(shape)
                                        .background(
                                            when {
                                                focused -> VdrSuiteColors.FocusGlow
                                                isLiveNow -> Color(0xFF172D4F)
                                                else -> VdrSuiteColors.SurfaceCard
                                            },
                                        )
                                        .then(
                                            if (isLiveNow && !focused) {
                                                Modifier.border(1.dp, VdrSuiteColors.FocusAccent.copy(alpha = 0.55f), shape)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                focusedChannel = channel
                                                focusedEvent = event
                                            }
                                        }
                                        .clickable(interactionSource = interaction, indication = null) {
                                            actionDialogPair = channel to event
                                        }
                                        .focusable(interactionSource = interaction)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text(
                                        text = formatGridTimeRange(event.startEpochSeconds, event.endEpochSeconds),
                                        color = when {
                                            focused -> VdrSuiteColors.PrimaryStart
                                            isLiveNow -> VdrSuiteColors.FocusAccent
                                            else -> VdrSuiteColors.TextHint
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = event.title,
                                        color = if (focused) VdrSuiteColors.BackdropBase else VdrSuiteColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (focused || isLiveNow) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // EPG Event Action Dialog (Create Timer / SearchTimer / Play Channel)
    actionDialogPair?.let { (ch, ev) ->
        EpgEventActionDialog(
            channel = ch,
            event = ev,
            onCreateTimer = {
                actionDialogPair = null
                onCreateTimer(ch, ev)
            },
            onCreateSearchTimer = {
                actionDialogPair = null
                onCreateSearchTimer(ch, ev)
            },
            onPlayChannel = {
                actionDialogPair = null
                onPlayChannel(ch)
            },
        )
    }
    }
}

@Composable
private fun EpgEventActionDialog(
    channel: ChannelIdentity,
    event: EpgEventItem,
    onCreateTimer: () -> Unit,
    onCreateSearchTimer: () -> Unit,
    onPlayChannel: () -> Unit,
) {
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(event.eventId, event.startEpochSeconds) {
        runCatching { primaryFocus.requestFocus() }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC000000)),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(VdrSuiteColors.SurfaceCardElevated)
                .border(1.dp, VdrSuiteColors.BorderSubtle, RoundedCornerShape(20.dp))
                .padding(26.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ChannelLogoBadge(channelName = channel.name, size = 32.dp)
                Text(
                    text = "${channel.name}  ·  ${formatGridTimeRange(event.startEpochSeconds, event.endEpochSeconds)}",
                    color = VdrSuiteColors.FocusAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = event.title,
                color = VdrSuiteColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val desc = event.description.takeIf { it.isNotBlank() } ?: event.subtitle.takeIf { it.isNotBlank() }
            if (desc != null) {
                Text(
                    text = desc,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvActionButton(
                    label = "● Timer anlegen",
                    primary = true,
                    onClick = onCreateTimer,
                    modifier = Modifier.focusRequester(primaryFocus),
                )
                TvActionButton(
                    label = "Suchtimer",
                    onClick = onCreateSearchTimer,
                )
                TvActionButton(
                    label = "▸ Sender",
                    onClick = onPlayChannel,
                )
            }
        }
    }
}

private fun formatGridTimeRange(startEpochSeconds: Long, endEpochSeconds: Long): String {
    if (startEpochSeconds <= 0L) return "--:--"
    val fmt = SimpleDateFormat("HH:mm", Locale.GERMANY)
    val start = fmt.format(Date(startEpochSeconds * 1000L))
    val end = if (endEpochSeconds > 0L) fmt.format(Date(endEpochSeconds * 1000L)) else "--:--"
    return "$start – $end"
}
