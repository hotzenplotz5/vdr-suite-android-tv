package de.vdrsuite.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.vdrsuite.tv.R
import de.vdrsuite.tv.core.domain.model.DeviceAuthStatus
import de.vdrsuite.tv.core.domain.model.RecordingBrowseEntry
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.player.VdrSuitePlaybackViewModel
import de.vdrsuite.tv.core.player.VdrSuitePlayerOverlay
import de.vdrsuite.tv.core.ui.components.LocalVdrSuiteMediaConfig
import de.vdrsuite.tv.core.ui.components.TvNavigationRail
import de.vdrsuite.tv.core.ui.components.VdrSuiteMediaConfig
import de.vdrsuite.tv.core.ui.navigation.TvDestination
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors
import de.vdrsuite.tv.feature.home.HomeScreen
import de.vdrsuite.tv.feature.live.LiveTvScreen
import de.vdrsuite.tv.feature.live.LiveTvViewModel
import de.vdrsuite.tv.feature.recordings.RecordingsScreen
import de.vdrsuite.tv.feature.recordings.RecordingsViewModel
import de.vdrsuite.tv.feature.settings.SettingsScreen
import de.vdrsuite.tv.feature.settings.SettingsViewModel
import de.vdrsuite.tv.feature.timers.TimersScreen
import de.vdrsuite.tv.feature.timers.TimersViewModel

@Composable
fun VdrSuiteAppShell(
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    liveTvViewModel: LiveTvViewModel = hiltViewModel(),
    recordingsViewModel: RecordingsViewModel = hiltViewModel(),
    timersViewModel: TimersViewModel = hiltViewModel(),
    playbackViewModel: VdrSuitePlaybackViewModel = hiltViewModel(),
) {
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val liveTvState by liveTvViewModel.uiState.collectAsStateWithLifecycle()
    val recordingsState by recordingsViewModel.uiState.collectAsStateWithLifecycle()
    val timersState by timersViewModel.uiState.collectAsStateWithLifecycle()
    val playbackState by playbackViewModel.uiState.collectAsStateWithLifecycle()

    var activeDestination by rememberSaveable { mutableStateOf(TvDestination.HOME) }
    var showStartupVideo by rememberSaveable { mutableStateOf(true) }
    var homeAutoFocusNonce by rememberSaveable { mutableStateOf(0) }
    var isRailFocused by remember { mutableStateOf(false) }
    var focusRailNonce by remember { mutableIntStateOf(0) }
    val brandIcon = painterResource(id = R.drawable.vdr_suite_icon)

    // Warm up channels, recordings & timers in background as soon as auth succeeds
    LaunchedEffect(settingsState.authStatus) {
        if (settingsState.authStatus is DeviceAuthStatus.Verified) {
            liveTvViewModel.ensureLoaded()
            recordingsViewModel.ensureLoaded()
            timersViewModel.ensureLoaded()
        }
    }

    // Auto-load Live-TV, EPG Grid, Recordings or Timers when entering those destinations (only when paired)
    LaunchedEffect(activeDestination, settingsState.authStatus) {
        if (settingsState.authStatus is DeviceAuthStatus.NotPaired) return@LaunchedEffect
        when (activeDestination) {
            TvDestination.LIVE -> liveTvViewModel.ensureLoaded()
            TvDestination.EPG -> {
                liveTvViewModel.ensureLoaded()
                liveTvViewModel.loadGridEpgForVisibleChannels()
            }
            TvDestination.RECORDINGS -> recordingsViewModel.ensureLoaded()
            TvDestination.TIMERS -> timersViewModel.ensureLoaded()
            else -> Unit
        }
    }

    // Track recently watched Live-TV channels (including zapped channels) for Home row 1
    LaunchedEffect(playbackState.activeSession?.sessionId) {
        val ch = playbackState.liveCurrentChannel
        if (ch != null && playbackState.activeSession != null) {
            liveTvViewModel.markChannelWatched(ch)
        }
    }

    // Back from content opens/focuses the Navigation Rail on the currently active section;
    // Back while already in the Navigation Rail returns to Home (and Back on Home in the rail exits the app).
    BackHandler(
        enabled = !showStartupVideo &&
            !playbackState.isOverlayVisible &&
            (!isRailFocused || activeDestination != TvDestination.HOME),
    ) {
        if (!isRailFocused) {
            focusRailNonce++
        } else {
            activeDestination = TvDestination.HOME
            focusRailNonce++
        }
    }

    val loadedChannels = (liveTvState.channelsState as? TvViewState.Content)?.data.orEmpty()
    val loadedRecordings = (recordingsState.entriesState as? TvViewState.Content)?.data
        .orEmpty()
        .filterIsInstance<RecordingBrowseEntry.Recording>()
        .map { it.recording }

    CompositionLocalProvider(
        LocalVdrSuiteMediaConfig provides VdrSuiteMediaConfig(
            serverBaseUrl = (settingsState.savedServerUrl ?: settingsState.serverUrlInput).trim().trimEnd('/'),
        ),
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VdrSuiteColors.AppBackdropBrush),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Native Android TV Collapsible Left Navigation Rail
            TvNavigationRail(
                brandIcon = brandIcon,
                activeDestination = activeDestination,
                authStatus = settingsState.authStatus,
                focusActiveItemNonce = focusRailNonce,
                onRailFocusChanged = { isRailFocused = it },
                onSelectDestination = { destination ->
                    if (destination == TvDestination.SETTINGS) {
                        settingsViewModel.refreshLocalState()
                    }
                    activeDestination = destination
                },
            )

            // Main Content Viewport (~94% width when rail is collapsed)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                when (activeDestination) {
                    TvDestination.HOME -> HomeScreen(
                        authStatus = settingsState.authStatus,
                        recentChannels = liveTvState.recentChannels,
                        channels = loadedChannels,
                        continueWatching = recordingsState.continueWatching,
                        recentRecordings = loadedRecordings,
                        focusedChannelEpg = (liveTvState.epgState as? TvViewState.Content)?.data?.nowNext,
                        hydratedRecordingDetail = recordingsState.selectedRecording,
                        recordingArtworkById = recordingsState.artworkByRecordingId,
                        activeBackendId = recordingsState.activeBackend?.backendId
                            ?: liveTvState.activeBackend?.backendId,
                        autoFocusNonce = homeAutoFocusNonce,
                        onFocusChannel = liveTvViewModel::onChannelFocused,
                        onFocusRecording = recordingsViewModel::selectRecording,
                        onPlayChannel = { ch ->
                            liveTvViewModel.markChannelWatched(ch)
                            playbackViewModel.playLiveChannel(channel = ch, channelList = loadedChannels)
                        },
                        onPlayRecording = playbackViewModel::playRecording,
                        onResumeContinueWatching = { cw, backendId ->
                            playbackViewModel.playRecording(
                                recording = RecordingItem(
                                    recordingId = cw.recordingId,
                                    backendId = backendId,
                                    title = cw.title.ifBlank { "Aufnahme" },
                                    subtitle = cw.subtitle,
                                    recordedAt = "",
                                    durationSeconds = cw.durationSeconds ?: 0,
                                    durationKnown = cw.durationSeconds != null,
                                ),
                                resumeFromSaved = true,
                            )
                        },
                        onNavigate = { target ->
                            if (target == TvDestination.SETTINGS) {
                                settingsViewModel.refreshLocalState()
                            }
                            activeDestination = target
                        },
                    )

                    TvDestination.LIVE -> LiveTvScreen(
                        uiState = liveTvState,
                        isEpgGridScreen = false,
                        onRefresh = { liveTvViewModel.loadBackendsAndChannels(silentIfCached = false) },
                        onSwitchBackend = liveTvViewModel::switchToNextBackend,
                        onSelectGroup = liveTvViewModel::selectGroup,
                        onJumpGroup = liveTvViewModel::jumpGroup,
                        onLoadMoreChannels = liveTvViewModel::loadMoreChannels,
                        onFocusChannel = liveTvViewModel::onChannelFocused,
                        onPlayChannel = { channel ->
                            liveTvViewModel.markChannelWatched(channel)
                            playbackViewModel.playLiveChannel(
                                channel = channel,
                                channelList = loadedChannels.ifEmpty { liveTvState.filteredChannels },
                            )
                        },
                        onToggleEventExpanded = liveTvViewModel::toggleEventExpanded,
                        onCreateTimerFromEpg = timersViewModel::createTimerFromEpg,
                        onCreateSearchTimerFromEpg = { ch, ev ->
                            timersViewModel.createSearchTimerFromEpg(ch, ev)
                        },
                    )

                    TvDestination.EPG -> LiveTvScreen(
                        uiState = liveTvState,
                        isEpgGridScreen = true,
                        onRefresh = { liveTvViewModel.loadBackendsAndChannels(silentIfCached = false) },
                        onSwitchBackend = liveTvViewModel::switchToNextBackend,
                        onSelectGroup = { grp ->
                            liveTvViewModel.selectGroup(grp)
                            liveTvViewModel.loadGridEpgForVisibleChannels()
                        },
                        onJumpGroup = { delta ->
                            liveTvViewModel.jumpGroup(delta)
                            liveTvViewModel.loadGridEpgForVisibleChannels()
                        },
                        onLoadMoreChannels = liveTvViewModel::loadMoreChannels,
                        onFocusChannel = liveTvViewModel::onChannelFocused,
                        onPlayChannel = { channel ->
                            liveTvViewModel.markChannelWatched(channel)
                            playbackViewModel.playLiveChannel(
                                channel = channel,
                                channelList = loadedChannels.ifEmpty { liveTvState.filteredChannels },
                            )
                        },
                        onToggleEventExpanded = liveTvViewModel::toggleEventExpanded,
                        onCreateTimerFromEpg = timersViewModel::createTimerFromEpg,
                        onCreateSearchTimerFromEpg = { ch, ev ->
                            timersViewModel.createSearchTimerFromEpg(ch, ev)
                        },
                    )

                    TvDestination.RECORDINGS -> RecordingsScreen(
                        uiState = recordingsState,
                        onRefresh = recordingsViewModel::loadInitial,
                        onSelectSortTab = recordingsViewModel::selectSortTab,
                        onSwitchBackend = recordingsViewModel::switchToNextBackend,
                        onOpenFolder = recordingsViewModel::openFolder,
                        onNavigateUpFolder = recordingsViewModel::navigateUpFolder,
                        onLoadMore = recordingsViewModel::loadMore,
                        onFocusRecording = recordingsViewModel::selectRecording,
                        onPlayRecording = playbackViewModel::playRecording,
                        onDeleteRecording = recordingsViewModel::deleteRecording,
                        onRenameRecording = recordingsViewModel::renameRecording,
                        onMoveRecording = recordingsViewModel::moveRecording,
                    )

                    TvDestination.TIMERS -> TimersScreen(
                        uiState = timersState,
                        onRefresh = timersViewModel::loadAll,
                        onSelectTab = timersViewModel::selectTab,
                        onSwitchBackend = timersViewModel::switchToNextBackend,
                        onSelectNativeTimer = timersViewModel::selectNativeTimer,
                        onToggleNativeTimerActive = timersViewModel::toggleNativeTimerActive,
                        onUpdateNativeTimer = timersViewModel::updateNativeTimer,
                        onDeleteNativeTimer = timersViewModel::deleteNativeTimer,
                        onSelectSearchTimer = timersViewModel::selectSearchTimer,
                        onToggleSearchTimerActive = timersViewModel::toggleSearchTimerActive,
                        onCreateSearchTimer = timersViewModel::createSearchTimer,
                        onUpdateSearchTimer = timersViewModel::updateSearchTimer,
                        onDeleteSearchTimer = timersViewModel::deleteSearchTimer,
                    )

                    TvDestination.SETTINGS -> SettingsScreen(
                        uiState = settingsState,
                        onServerUrlChanged = settingsViewModel::onServerUrlChanged,
                        onCheckConnection = settingsViewModel::checkServerConnection,
                        onStartPairing = settingsViewModel::startPairing,
                        onPollPairing = settingsViewModel::pollPairingStatus,
                        onActivateDevice = settingsViewModel::activateApprovedDevice,
                        onRetryPersist = settingsViewModel::retryPersistCredential,
                        onVerifyDeviceAuth = settingsViewModel::verifyStoredDeviceAuth,
                        onClearCredential = {
                            settingsViewModel.clearLocalCredential()
                            liveTvViewModel.resetForUnpaired()
                            recordingsViewModel.resetForUnpaired()
                            timersViewModel.resetForUnpaired()
                        },
                    )
                }
            }
        }

        if (playbackState.isOverlayVisible) {
            VdrSuitePlayerOverlay(
                exoPlayer = playbackViewModel.exoPlayer,
                uiState = playbackState,
                onTogglePlayPause = playbackViewModel::togglePlayPause,
                onSeekBySeconds = playbackViewModel::seekBySeconds,
                onStepSeekProgressive = playbackViewModel::stepSeekProgressive,
                onJumpMark = playbackViewModel::jumpToAdjacentMark,
                onZapChannel = playbackViewModel::zapChannel,
                onZapGroup = playbackViewModel::zapGroup,
                onPickLiveChannel = { ch ->
                    liveTvViewModel.markChannelWatched(ch)
                    playbackViewModel.playLiveChannel(channel = ch, channelList = loadedChannels)
                },
                onSelectSubtitle = playbackViewModel::selectSubtitleTrack,
                onStop = playbackViewModel::stopPlayback,
            )
        }

        // Global floating status toast for Timer / SearchTimer creation & edits
        timersState.statusBanner?.let { banner ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(32.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xEE0F1D36))
                    .border(1.dp, VdrSuiteColors.FocusAccent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    text = banner,
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (showStartupVideo) {
            StartupVideoOverlay(
                onFinished = {
                    showStartupVideo = false
                    homeAutoFocusNonce++
                },
            )
        }
    }
    }
}
