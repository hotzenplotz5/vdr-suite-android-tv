package de.vdrsuite.tv.feature.live

import android.view.KeyEvent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.EpgEventItem
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.ui.components.ChannelLogoBadge
import de.vdrsuite.tv.core.ui.components.LocalVdrSuiteMediaConfig
import de.vdrsuite.tv.core.ui.components.TvActionButton
import de.vdrsuite.tv.core.ui.components.TvStatusCard
import de.vdrsuite.tv.core.ui.components.VdrSuiteArtworkImage
import de.vdrsuite.tv.core.ui.components.VdrSuiteChannelLogoResolver
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * TiviMate & Kodi-inspired Live-TV Screen:
 * - Senderliste (1-Click OK = Play, Focus = automatic EPG) + EPG-Raster (multi-channel grid).
 * - VDR Channel Group jump pills + FastForward/Rewind quick group jumping.
 * - Broadcaster logo badges everywhere.
 */
@Composable
fun LiveTvScreen(
    uiState: LiveTvUiState,
    isEpgGridScreen: Boolean = false,
    onRefresh: () -> Unit,
    onSwitchBackend: () -> Unit,
    onSelectGroup: (String?) -> Unit,
    onJumpGroup: (Int) -> Unit,
    onLoadMoreChannels: () -> Unit,
    onFocusChannel: (ChannelIdentity) -> Unit,
    onPlayChannel: (ChannelIdentity) -> Unit,
    onToggleEventExpanded: (EpgEventItem) -> Unit,
    onCreateTimerFromEpg: (ChannelIdentity, EpgEventItem) -> Unit = { _, _ -> },
    onCreateSearchTimerFromEpg: (ChannelIdentity, EpgEventItem) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .onKeyEvent { event ->
                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                    KeyEvent.KEYCODE_PAGE_UP,
                    -> {
                        onJumpGroup(+1)
                        true
                    }

                    KeyEvent.KEYCODE_MEDIA_REWIND,
                    KeyEvent.KEYCODE_PAGE_DOWN,
                    -> {
                        onJumpGroup(-1)
                        true
                    }

                    else -> false
                }
            }
            .padding(horizontal = 32.dp, vertical = 20.dp),
    ) {
        // Minimal Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = if (isEpgGridScreen) "EPG" else "Live-TV",
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                uiState.lastErrorHint?.let { hint ->
                    Text(
                        text = hint,
                        color = VdrSuiteColors.StatusWarning,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (uiState.backends.size > 1) {
                    TvActionButton(
                        label = uiState.activeBackend?.name ?: "Backend",
                        onClick = onSwitchBackend,
                    )
                }
                if (uiState.channelsState !is TvViewState.Content) {
                    TvActionButton(label = "Aktualisieren", onClick = onRefresh)
                }
            }
        }

        // VDR Channel Group Bar (auto-selects on focus without needing OK)
        val groups = uiState.availableGroups
        if (groups.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                item(key = "grp:all") {
                    TvActionButton(
                        label = "Alle (${uiState.allChannels.size})",
                        primary = uiState.selectedGroupName == null,
                        onClick = { onSelectGroup(null) },
                        modifier = Modifier.onFocusChanged {
                            if (it.isFocused && uiState.selectedGroupName != null) onSelectGroup(null)
                        },
                    )
                }
                items(groups, key = { "grp:$it" }) { group ->
                    TvActionButton(
                        label = group,
                        primary = uiState.selectedGroupName == group,
                        onClick = { onSelectGroup(group) },
                        modifier = Modifier.onFocusChanged {
                            if (it.isFocused && uiState.selectedGroupName != group) onSelectGroup(group)
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (isEpgGridScreen && uiState.channelsState is TvViewState.Content) {
            EpgGridView(
                channels = uiState.filteredChannels,
                epgByChannel = uiState.gridEpgByChannel,
                isLoading = uiState.isLoadingGridEpg,
                onPlayChannel = onPlayChannel,
                onCreateTimer = onCreateTimerFromEpg,
                onCreateSearchTimer = onCreateSearchTimerFromEpg,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            return
        }

        // Clean 2-Pane Split: Left Channel List (1-click OK = Play) | Right EPG Preview
        Row(
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .weight(0.95f)
                    .fillMaxHeight(),
            ) {
                when (val state = uiState.channelsState) {
                    is TvViewState.Content -> {
                        val visibleChannels = uiState.filteredChannels
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(
                                items = visibleChannels,
                                key = { "${it.backendId}:${it.channelId}" },
                            ) { channel ->
                                CleanChannelRow(
                                    channel = channel,
                                    onFocused = { onFocusChannel(channel) },
                                    onClick = { onPlayChannel(channel) },
                                )
                            }
                            if (uiState.hasMoreChannels && uiState.selectedGroupName == null) {
                                item(key = "load-more-channels") {
                                    Box(modifier = Modifier.padding(top = 12.dp)) {
                                        TvActionButton(
                                            label = if (uiState.isLoadingMoreChannels) "Lädt …" else "Weitere Sender laden",
                                            enabled = !uiState.isLoadingMoreChannels,
                                            onClick = onLoadMoreChannels,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        TvStatusCard(
                            viewState = state,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // Right Pane: Calm EPG Preview for focused channel
            Box(
                modifier = Modifier
                    .weight(1.15f)
                    .fillMaxHeight(),
            ) {
                when (val epg = uiState.epgState) {
                    is TvViewState.Content -> {
                        CleanEpgPreviewPane(
                            channel = uiState.selectedChannel,
                            content = epg.data,
                            expandedEventId = uiState.expandedEventId,
                            onToggleEventExpanded = onToggleEventExpanded,
                            onCreateTimer = { ev ->
                                uiState.selectedChannel?.let { ch -> onCreateTimerFromEpg(ch, ev) }
                            },
                            onCreateSearchTimer = { ev ->
                                uiState.selectedChannel?.let { ch -> onCreateSearchTimerFromEpg(ch, ev) }
                            },
                        )
                    }

                    else -> {
                        TvStatusCard(
                            viewState = epg,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanChannelRow(
    channel: ChannelIdentity,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)

    val bg = if (focused) VdrSuiteColors.FocusGlow else Color.Transparent
    val titleColor = if (focused) VdrSuiteColors.BackdropBase else VdrSuiteColors.TextPrimary
    val numberColor = if (focused) VdrSuiteColors.PrimaryStart else VdrSuiteColors.TextMuted
    val subColor = if (focused) Color(0xFF334155) else VdrSuiteColors.TextHint

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = channel.channelNumber.toString(),
            color = numberColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(38.dp),
        )
        ChannelLogoBadge(channelName = channel.name, size = 34.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                color = titleColor,
                fontSize = 17.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (channel.groupName.isNotBlank()) {
                Text(
                    text = channel.groupName,
                    color = subColor,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CleanEpgPreviewPane(
    channel: ChannelIdentity?,
    content: ChannelEpgContent,
    expandedEventId: String?,
    onToggleEventExpanded: (EpgEventItem) -> Unit,
    onCreateTimer: (EpgEventItem) -> Unit,
    onCreateSearchTimer: (EpgEventItem) -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(VdrSuiteColors.SurfaceCard)
            .padding(24.dp),
    ) {
        content.nowNext?.now?.let { nowItem ->
            val baseUrl = LocalVdrSuiteMediaConfig.current.serverBaseUrl
            val artUrl = channel?.let { ch ->
                VdrSuiteChannelLogoResolver.epgArtworkUrl(baseUrl, ch.backendId, ch.channelId, nowItem.eventId)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "JETZT  ·  ${formatTimeRange(nowItem.startEpochSeconds, nowItem.endEpochSeconds)}",
                        color = VdrSuiteColors.FocusAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = nowItem.title,
                        color = VdrSuiteColors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (nowItem.subtitle.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = nowItem.subtitle,
                            color = VdrSuiteColors.FocusAccent.copy(alpha = 0.9f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (artUrl != null) {
                    VdrSuiteArtworkImage(
                        url = artUrl,
                        contentDescription = nowItem.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(148.dp)
                            .height(92.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                }
            }
            if (nowItem.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = nowItem.description,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val nowSec = System.currentTimeMillis() / 1000L
            val dur = (nowItem.endEpochSeconds - nowItem.startEpochSeconds).coerceAtLeast(1L)
            val progress = ((nowSec - nowItem.startEpochSeconds).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0x28FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(4.dp)
                        .background(VdrSuiteColors.FocusAccent),
                )
            }
        }

        content.nowNext?.next?.let { nextItem ->
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "DANACH",
                    color = VdrSuiteColors.TextHint,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = formatTimeRange(nextItem.startEpochSeconds, nextItem.endEpochSeconds),
                    color = VdrSuiteColors.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
                Text(
                    text = nextItem.title,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = "WEITERES PROGRAMM",
            color = VdrSuiteColors.TextHint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(
                items = content.windowEvents,
                key = { it.eventId ?: "${it.channelId}:${it.startEpochSeconds}" },
            ) { event ->
                val key = event.eventId ?: "${event.channelId}:${event.startEpochSeconds}"
                EpgScheduleRow(
                    event = event,
                    expanded = expandedEventId == key,
                    onClick = { onToggleEventExpanded(event) },
                    onCreateTimer = { onCreateTimer(event) },
                    onCreateSearchTimer = { onCreateSearchTimer(event) },
                )
            }
        }
    }
}

@Composable
private fun EpgScheduleRow(
    event: EpgEventItem,
    expanded: Boolean,
    onClick: () -> Unit,
    onCreateTimer: () -> Unit,
    onCreateSearchTimer: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) VdrSuiteColors.SurfaceCardFocused else Color.Transparent)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = formatTimeRange(event.startEpochSeconds, event.endEpochSeconds),
                color = if (focused) VdrSuiteColors.FocusAccent else VdrSuiteColors.TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                modifier = Modifier.width(106.dp),
            )
            Text(
                text = event.title,
                color = VdrSuiteColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (expanded) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (expanded) {
            if (event.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = event.description,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvActionButton(label = "● Timer", primary = true, onClick = onCreateTimer)
                TvActionButton(label = "Suchtimer", onClick = onCreateSearchTimer)
            }
        }
    }
}

private fun formatTimeRange(startEpochSeconds: Long, endEpochSeconds: Long): String {
    if (startEpochSeconds <= 0L) return "--:--"
    val fmt = SimpleDateFormat("HH:mm", Locale.GERMANY)
    val start = fmt.format(Date(startEpochSeconds * 1000L))
    val end = if (endEpochSeconds > 0L) fmt.format(Date(endEpochSeconds * 1000L)) else "--:--"
    return "$start – $end"
}
