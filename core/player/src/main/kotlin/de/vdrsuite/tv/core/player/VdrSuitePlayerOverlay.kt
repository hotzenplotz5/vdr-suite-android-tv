package de.vdrsuite.tv.core.player

import android.graphics.BitmapFactory
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import de.vdrsuite.tv.core.domain.model.ActiveMediaSession
import de.vdrsuite.tv.core.domain.model.ChannelIdentity
import de.vdrsuite.tv.core.domain.model.EpgNowNextResult
import de.vdrsuite.tv.core.ui.components.ChannelLogoBadge
import de.vdrsuite.tv.core.ui.components.TvActionButton
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
fun VdrSuitePlayerOverlay(
    exoPlayer: ExoPlayer,
    uiState: PlaybackUiState,
    onTogglePlayPause: () -> Unit,
    onSeekBySeconds: (Int) -> Unit,
    onStepSeekProgressive: (Int) -> Unit = { dir -> onSeekBySeconds(dir * 30) },
    onJumpMark: (Int) -> Unit = { dir -> onSeekBySeconds(dir * 180) },
    onZapChannel: (Int) -> Unit,
    onZapGroup: (Int) -> Unit,
    onPickLiveChannel: (ChannelIdentity) -> Unit,
    onSelectSubtitle: (trackId: String, preferBitmapPng: Boolean) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var hudVisible by remember { mutableStateOf(false) }
    var quickChannelsVisible by remember { mutableStateOf(false) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val focusRequester = remember { FocusRequester() }
    val playPauseButtonFocus = remember { FocusRequester() }
    val isLiveMode = uiState.liveCurrentChannel != null || uiState.activeSession is ActiveMediaSession.Live

    BackHandler(enabled = true) {
        if (quickChannelsVisible) {
            quickChannelsVisible = false
            runCatching { focusRequester.requestFocus() }
        } else {
            onStop()
        }
    }

    // Move D-Pad focus cleanly into the recording HUD buttons when the HUD opens, and back to root when it hides
    LaunchedEffect(hudVisible, isLiveMode, uiState.activeSession?.sessionId) {
        if (!isLiveMode && uiState.activeSession != null) {
            if (hudVisible) {
                delay(50L)
                runCatching { playPauseButtonFocus.requestFocus() }
            } else {
                runCatching { focusRequester.requestFocus() }
            }
        }
    }

    LaunchedEffect(uiState.hudWakeNonce) {
        if (uiState.hudWakeNonce > 0L) {
            hudVisible = true
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(lastInteractionMs, uiState.isPlaying, uiState.errorMessage, uiState.isZappingPending) {
        if (uiState.errorMessage != null || uiState.isZappingPending) {
            hudVisible = true
        } else if (uiState.isPlaying) {
            delay(5_000L)
            hudVisible = false
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    fun wakeHud() {
        hudVisible = true
        lastInteractionMs = System.currentTimeMillis()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
                val keyCode = event.nativeKeyEvent.keyCode
                // For direct Left/Right progressive scrubbing in recordings when HUD is closed,
                // keep the HUD closed (top feedback pill shows jump step & time) so holding/repeating works smoothly.
                val keepHudClosed = !isLiveMode && !hudVisible && keyCode in setOf(
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_MEDIA_REWIND,
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                    KeyEvent.KEYCODE_CHANNEL_UP,
                    KeyEvent.KEYCODE_CHANNEL_DOWN,
                    KeyEvent.KEYCODE_PAGE_UP,
                    KeyEvent.KEYCODE_PAGE_DOWN,
                    KeyEvent.KEYCODE_MEDIA_NEXT,
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                )
                if (!keepHudClosed) {
                    wakeHud()
                }
                when (keyCode) {
                    KeyEvent.KEYCODE_CHANNEL_UP,
                    KeyEvent.KEYCODE_PAGE_UP,
                    KeyEvent.KEYCODE_MEDIA_NEXT,
                    -> {
                        if (isLiveMode) {
                            onZapChannel(+1)
                            true
                        } else {
                            onJumpMark(+1)
                            true
                        }
                    }

                    KeyEvent.KEYCODE_CHANNEL_DOWN,
                    KeyEvent.KEYCODE_PAGE_DOWN,
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                    -> {
                        if (isLiveMode) {
                            onZapChannel(-1)
                            true
                        } else {
                            onJumpMark(-1)
                            true
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (isLiveMode) {
                            onZapChannel(+1)
                            true
                        } else if (hudVisible) {
                            hudVisible = false
                            true
                        } else {
                            wakeHud()
                            true
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (isLiveMode) {
                            onZapChannel(-1)
                            true
                        } else {
                            wakeHud()
                            true
                        }
                    }

                    KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_TV_CONTENTS_MENU,
                    -> {
                        if (isLiveMode && uiState.liveChannels.isNotEmpty()) {
                            quickChannelsVisible = !quickChannelsVisible
                            if (!quickChannelsVisible) {
                                runCatching { focusRequester.requestFocus() }
                            }
                            true
                        } else {
                            wakeHud()
                            true
                        }
                    }

                    KeyEvent.KEYCODE_INFO,
                    KeyEvent.KEYCODE_GUIDE,
                    -> {
                        wakeHud()
                        true
                    }

                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (isLiveMode) {
                            wakeHud()
                        } else {
                            onTogglePlayPause()
                        }
                        true
                    }

                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    -> {
                        if (isLiveMode) {
                            // In Live-TV, OK wakes/shows the Mini-EPG OSD
                            wakeHud()
                            true
                        } else if (!hudVisible) {
                            // When recording HUD is hidden, OK opens the navigable HUD
                            wakeHud()
                            true
                        } else {
                            // When recording HUD is visible, let the focused HUD button handle OK
                            false
                        }
                    }

                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        if (!isLiveMode) {
                            onStepSeekProgressive(-1)
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        if (!isLiveMode) {
                            onStepSeekProgressive(+1)
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (isLiveMode && !quickChannelsVisible) {
                            onZapGroup(-1)
                            true
                        } else if (!isLiveMode && !hudVisible) {
                            // Direct progressive scrubbing when navigation bar is closed
                            onStepSeekProgressive(-1)
                            true
                        } else {
                            // Let D-Pad Left navigate between HUD buttons when recording HUD is visible
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (isLiveMode && quickChannelsVisible) {
                            quickChannelsVisible = false
                            true
                        } else if (isLiveMode) {
                            onZapGroup(+1)
                            true
                        } else if (!isLiveMode && !hudVisible) {
                            // Direct progressive scrubbing when navigation bar is closed
                            onStepSeekProgressive(+1)
                            true
                        } else {
                            // Let D-Pad Right navigate between HUD buttons when recording HUD is visible
                            false
                        }
                    }

                    KeyEvent.KEYCODE_MEDIA_STOP,
                    KeyEvent.KEYCODE_BACK,
                    -> {
                        onStop()
                        true
                    }

                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // WebVTT Subtitle Overlay
        uiState.activeSubtitleText?.takeIf { it.isNotBlank() }?.let { subText ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (hudVisible) 150.dp else 44.dp, start = 64.dp, end = 64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    text = subText,
                    color = Color.White,
                    fontSize = 22.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 28.sp,
                )
            }
        }

        // Non-blocking Loading Spinner (never steals focus or blocks automatic playback start)
        if (uiState.isPreparing && uiState.errorMessage == null && !isLiveMode) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xCC07101E))
                    .padding(horizontal = 32.dp, vertical = 22.dp),
            ) {
                CircularProgressIndicator(color = VdrSuiteColors.FocusAccent)
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Aufnahme wird gestartet …",
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Error Center Card (only on actual playback/session failure)
        if (uiState.errorMessage != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xEE071428))
                    .border(
                        width = 1.dp,
                        color = VdrSuiteColors.BorderError,
                        shape = RoundedCornerShape(18.dp),
                    )
                    .padding(28.dp),
            ) {
                Text(
                    text = "Wiedergabe fehlgeschlagen",
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = uiState.errorMessage,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(18.dp))
                TvActionButton(
                    label = "Beenden (Zurück)",
                    primary = true,
                    onClick = onStop,
                )
            }
        }

        // Quick Channel Drawer over Live Video (Menu key)
        if (isLiveMode && quickChannelsVisible && uiState.liveChannels.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(340.dp)
                    .fillMaxHeight()
                    .background(Color(0xE0080E18))
                    .padding(horizontal = 18.dp, vertical = 22.dp),
            ) {
                Text(
                    text = "Sender",
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(uiState.liveChannels, key = { "${it.backendId}:${it.channelId}" }) { ch ->
                        val interaction = remember { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        val isCurrent = ch.channelId == uiState.liveCurrentChannel?.channelId
                        val rowShape = RoundedCornerShape(10.dp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(
                                    when {
                                        focused -> VdrSuiteColors.FocusGlow
                                        isCurrent -> VdrSuiteColors.SurfaceCardElevated
                                        else -> Color.Transparent
                                    },
                                )
                                .clickable(interactionSource = interaction, indication = null) {
                                    quickChannelsVisible = false
                                    onPickLiveChannel(ch)
                                }
                                .focusable(interactionSource = interaction)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = ch.channelNumber.toString(),
                                color = if (focused) VdrSuiteColors.PrimaryStart else VdrSuiteColors.TextMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(40.dp),
                            )
                            Text(
                                text = ch.name,
                                color = if (focused) VdrSuiteColors.BackdropBase else VdrSuiteColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = if (focused || isCurrent) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Live-TV Zap & Mini-EPG Bottom Banner
        if (hudVisible && !quickChannelsVisible && isLiveMode && uiState.liveCurrentChannel != null) {
            LiveZapMiniEpgBanner(
                channel = uiState.liveCurrentChannel,
                nowNext = uiState.liveNowNext,
                isTuning = uiState.isPreparing || uiState.isZappingPending,
                videoQualityBadge = uiState.videoQualityBadge,
                audioQualityBadge = uiState.audioQualityBadge,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 36.dp, vertical = 28.dp),
            )
        }

        // Floating Seek Step / Jump Mark Feedback Pill (visible even when HUD is closed!)
        uiState.seekFeedbackText?.let { feedback ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xDD071224))
                    .border(1.5.dp, VdrSuiteColors.FocusAccent, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "$feedback   ·   ${formatDuration(uiState.positionMs / 1000L)} / ${formatDuration(uiState.durationMs / 1000L)}",
                    color = VdrSuiteColors.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Bottom HUD for Recordings (Title, Trickplay thumbnail, Seek bar with Marks, Navigable Controls)
        if (hudVisible && !isLiveMode && uiState.activeSession != null) {
            val session = uiState.activeSession
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE020814))),
                    )
                    .padding(horizontal = 40.dp, vertical = 24.dp),
            ) {
                // Optional Trickplay 10s JPEG preview
                uiState.trickplayJpeg?.let { jpegBytes ->
                    val bitmap = remember(jpegBytes) {
                        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                    }
                    if (bitmap != null) {
                        Box(
                            modifier = Modifier
                                .padding(bottom = 12.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(2.dp, VdrSuiteColors.FocusGlow, RoundedCornerShape(10.dp)),
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "Trickplay Vorschau",
                                modifier = Modifier
                                    .width(220.dp)
                                    .height(124.dp),
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.title,
                            color = VdrSuiteColors.TextPrimary,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (session.subtitle.isNotBlank()) {
                            Text(
                                text = session.subtitle,
                                color = VdrSuiteColors.TextSecondary,
                                fontSize = 14.sp,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.videoQualityBadge?.let { QualityPill(text = it) }
                        uiState.audioQualityBadge?.let { QualityPill(text = it) }
                    }
                }

                if (session is ActiveMediaSession.Recording) {
                    Spacer(modifier = Modifier.height(12.dp))
                    val progressFraction = if (uiState.durationMs > 0L) {
                        (uiState.positionMs.toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0x44FFFFFF)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progressFraction)
                                .height(6.dp)
                                .background(VdrSuiteColors.FocusGlow),
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = formatDuration(uiState.positionMs / 1000L),
                            color = VdrSuiteColors.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                        )
                        if (uiState.recordingMarksMs.isNotEmpty()) {
                            Text(
                                text = "${uiState.recordingMarksMs.size} Sprungmarken",
                                color = VdrSuiteColors.FocusAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Text(
                            text = formatDuration(uiState.durationMs / 1000L),
                            color = VdrSuiteColors.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (session is ActiveMediaSession.Recording) {
                        if (uiState.recordingMarksMs.isNotEmpty()) {
                            TvActionButton(label = "⏮ Marke", onClick = { onJumpMark(-1) })
                        }
                        TvActionButton(label = "-5m", onClick = { onSeekBySeconds(-300) })
                        TvActionButton(label = "-1m", onClick = { onSeekBySeconds(-60) })
                        TvActionButton(label = "-30s", onClick = { onSeekBySeconds(-30) })
                    }
                    TvActionButton(
                        label = if (uiState.isPlaying) "❚❚ Pause" else "▸ Play",
                        primary = true,
                        onClick = onTogglePlayPause,
                        modifier = Modifier.focusRequester(playPauseButtonFocus),
                    )
                    if (session is ActiveMediaSession.Recording) {
                        TvActionButton(label = "+30s", onClick = { onSeekBySeconds(30) })
                        TvActionButton(label = "+1m", onClick = { onSeekBySeconds(60) })
                        TvActionButton(label = "+5m", onClick = { onSeekBySeconds(300) })
                        if (uiState.recordingMarksMs.isNotEmpty()) {
                            TvActionButton(label = "Marke ⏭", onClick = { onJumpMark(+1) })
                        }

                        val subTracks = uiState.tracks?.subtitleTracks.orEmpty().filter { it.selectable }
                        if (subTracks.isNotEmpty()) {
                            TvActionButton(
                                label = if (uiState.activeSubtitleTrackId == "off") {
                                    "UT: Aus"
                                } else {
                                    "UT: ${uiState.activeSubtitleTrackId}"
                                },
                                onClick = {
                                    val nextTrack = if (uiState.activeSubtitleTrackId == "off") {
                                        subTracks.first()
                                    } else {
                                        val idx = subTracks.indexOfFirst { it.id == uiState.activeSubtitleTrackId }
                                        subTracks.getOrNull(idx + 1)
                                    }
                                    if (nextTrack == null) {
                                        onSelectSubtitle("off", false)
                                    } else {
                                        onSelectSubtitle(nextTrack.id, nextTrack.supportsBitmapPng)
                                    }
                                },
                            )
                        }
                    }
                    TvActionButton(label = "■ Stopp", onClick = onStop)
                }
            }
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0L)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

@Composable
private fun LiveZapMiniEpgBanner(
    channel: ChannelIdentity,
    nowNext: EpgNowNextResult?,
    isTuning: Boolean,
    videoQualityBadge: String?,
    audioQualityBadge: String?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    val nowItem = nowNext?.now
    val nextItem = nowNext?.next

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xE8061326))
            .border(1.5.dp, VdrSuiteColors.FocusGlow.copy(alpha = 0.7f), shape)
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            // Channel Logo Badge + Number
            ChannelLogoBadge(channelName = channel.name, size = 48.dp)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(VdrSuiteColors.PrimaryStart)
                    .padding(vertical = 8.dp),
            ) {
                Text(
                    text = channel.channelNumber.toString(),
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = channel.name,
                        color = VdrSuiteColors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (channel.groupName.isNotBlank()) {
                        Text(
                            text = channel.groupName,
                            color = VdrSuiteColors.TextMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                if (nowItem != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = formatClockRange(nowItem.startEpochSeconds, nowItem.endEpochSeconds),
                            color = VdrSuiteColors.FocusGlow,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = nowItem.title,
                            color = VdrSuiteColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                } else {
                    Text(
                        text = if (isTuning) "Sender wird gewechselt …" else "Keine EPG-Daten verfügbar",
                        color = VdrSuiteColors.TextSecondary,
                        fontSize = 15.sp,
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    videoQualityBadge?.let { QualityPill(text = it) }
                    audioQualityBadge?.let { QualityPill(text = it) }
                    Text(
                        text = if (isTuning) "TUNING …" else "LIVE",
                        color = if (isTuning) VdrSuiteColors.StatusWarning else VdrSuiteColors.StatusVerified,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                if (isTuning) VdrSuiteColors.StatusWarning else VdrSuiteColors.StatusVerified,
                                RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Current programme progress bar + Next show
        if (nowItem != null) {
            val nowSec = System.currentTimeMillis() / 1000L
            val dur = (nowItem.endEpochSeconds - nowItem.startEpochSeconds).coerceAtLeast(1L)
            val progress = ((nowSec - nowItem.startEpochSeconds).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0x33FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(5.dp)
                        .background(VdrSuiteColors.FocusGlow),
                )
            }
        }

        if (nextItem != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "DANACH",
                    color = VdrSuiteColors.TextHint,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )
                Text(
                    text = formatClockRange(nextItem.startEpochSeconds, nextItem.endEpochSeconds),
                    color = VdrSuiteColors.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
                Text(
                    text = nextItem.title,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun QualityPill(
    text: String,
    accent: Boolean = false,
) {
    val color = if (accent) VdrSuiteColors.FocusAccent else VdrSuiteColors.TextSecondary
    Text(
        text = text,
        color = color,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x550F172A))
            .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

private fun formatClockRange(startEpochSeconds: Long, endEpochSeconds: Long): String {
    if (startEpochSeconds <= 0L) return "--:--"
    val fmt = SimpleDateFormat("HH:mm", Locale.GERMANY)
    val start = fmt.format(Date(startEpochSeconds * 1000L))
    val end = if (endEpochSeconds > 0L) fmt.format(Date(endEpochSeconds * 1000L)) else "--:--"
    return "$start – $end"
}
