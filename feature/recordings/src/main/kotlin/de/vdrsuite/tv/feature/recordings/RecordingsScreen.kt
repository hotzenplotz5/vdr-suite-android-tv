package de.vdrsuite.tv.feature.recordings

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.vdrsuite.tv.core.domain.model.RecordingArtworkUrls
import de.vdrsuite.tv.core.domain.model.RecordingBrowseEntry
import de.vdrsuite.tv.core.domain.model.RecordingBrowseMode
import de.vdrsuite.tv.core.domain.model.RecordingItem
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.ui.components.LocalVdrSuiteMediaConfig
import de.vdrsuite.tv.core.ui.components.RecordingDisplayFormatter
import de.vdrsuite.tv.core.ui.components.TvActionButton
import de.vdrsuite.tv.core.ui.components.TvStatusCard
import de.vdrsuite.tv.core.ui.components.VdrSuiteArtworkImage
import de.vdrsuite.tv.core.ui.components.VdrSuiteChannelLogoResolver
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors

/**
 * Clean 1-Click Android TV Recordings Library (Channels DVR / Jellyfin TV style):
 * - Moving D-Pad focus shows full recording details automatically on the right.
 * - Pressing OK on a folder enters it; Back steps up one folder level.
 * - Pressing OK on a recording immediately starts playback (or asks Resume / Start Over if in progress).
 */
@Composable
fun RecordingsScreen(
    uiState: RecordingsUiState,
    onRefresh: () -> Unit,
    onSelectSortTab: (RecordingSortTab) -> Unit,
    onSwitchBackend: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onNavigateUpFolder: () -> Unit,
    onLoadMore: () -> Unit,
    onFocusRecording: (RecordingItem) -> Unit,
    onPlayRecording: (recording: RecordingItem, resumeFromSaved: Boolean) -> Unit,
    onDeleteRecording: (RecordingItem) -> Unit = {},
    onRenameRecording: (RecordingItem, String) -> Unit = { _, _ -> },
    onMoveRecording: (RecordingItem, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    var contextMenuRecording by remember { mutableStateOf<RecordingItem?>(null) }
    var confirmDeleteRecording by remember { mutableStateOf<RecordingItem?>(null) }
    var renameRecording by remember { mutableStateOf<RecordingItem?>(null) }
    var moveRecording by remember { mutableStateOf<RecordingItem?>(null) }

    val hasAnyModal = contextMenuRecording != null || confirmDeleteRecording != null || renameRecording != null || moveRecording != null
    BackHandler(enabled = hasAnyModal) {
        contextMenuRecording = null
        confirmDeleteRecording = null
        renameRecording = null
        moveRecording = null
    }
    BackHandler(enabled = !hasAnyModal && uiState.mode == RecordingBrowseMode.FOLDERS && uiState.currentFolderId.isNotBlank()) {
        onNavigateUpFolder()
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 22.dp),
        ) {
            // Clean Header (only title + back button when inside a folder)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (uiState.mode == RecordingBrowseMode.FOLDERS && uiState.breadcrumbs.isNotEmpty()) {
                        uiState.breadcrumbs.last().name
                    } else {
                        "Aufnahmen"
                    },
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (uiState.mode == RecordingBrowseMode.FOLDERS && uiState.currentFolderId.isNotBlank()) {
                    TvActionButton(label = "← Zurück", onClick = onNavigateUpFolder)
                }
                if (uiState.backends.size > 1) {
                    TvActionButton(
                        label = uiState.activeBackend?.name ?: "Backend",
                        onClick = onSwitchBackend,
                    )
                }
                if (uiState.entriesState !is TvViewState.Content) {
                    TvActionButton(label = "Aktualisieren", onClick = onRefresh)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2-Pane Split: Left Simple Filter Bar + List | Right Automatic Detail Preview
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    // Simple view/sort selector directly above the list (switches on focus, no OK needed)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        RecordingSortTab.entries.forEach { tab ->
                            TvActionButton(
                                label = tab.label,
                                primary = uiState.sortTab == tab,
                                onClick = { onSelectSortTab(tab) },
                                modifier = Modifier.onFocusChanged {
                                    if (it.isFocused && uiState.sortTab != tab) onSelectSortTab(tab)
                                },
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (val state = uiState.entriesState) {
                            is TvViewState.Content -> {
                                val displayed = uiState.displayedEntries
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    contentPadding = PaddingValues(bottom = 24.dp),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    items(
                                        items = displayed,
                                        key = { entry ->
                                            when (entry) {
                                                is RecordingBrowseEntry.Folder -> "fld:${entry.folder.folderId}"
                                                is RecordingBrowseEntry.Recording -> "rec:${entry.recording.recordingId}"
                                            }
                                        },
                                    ) { entry ->
                                        when (entry) {
                                            is RecordingBrowseEntry.Folder -> CleanFolderRow(
                                                name = entry.folder.name,
                                                count = entry.folder.recordingCount,
                                                onClick = { onOpenFolder(entry.folder.folderId) },
                                            )

                                            is RecordingBrowseEntry.Recording -> {
                                                val rec = entry.recording
                                                val savedPos = uiState.savedPositionFor(rec.recordingId)
                                                CleanRecordingRow(
                                                    recording = rec,
                                                    savedPositionSeconds = savedPos,
                                                    onFocused = { onFocusRecording(rec) },
                                                    onClick = { onPlayRecording(rec, false) },
                                                    onLongClick = { contextMenuRecording = rec },
                                                )
                                            }
                                        }
                                    }
                                    if (uiState.hasMore) {
                                        item(key = "load-more-recordings") {
                                            Box(modifier = Modifier.padding(top = 12.dp)) {
                                                TvActionButton(
                                                    label = if (uiState.isLoadingMore) "Lädt …" else "Weitere Aufnahmen laden",
                                                    enabled = !uiState.isLoadingMore,
                                                    onClick = onLoadMore,
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            else -> {
                                TvStatusCard(viewState = state, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }

                // Right Pane: Clean Automatic Preview (no extra click needed to read details)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    val selected = uiState.selectedRecording
                    if (selected == null) {
                        TvStatusCard(
                            viewState = TvViewState.Empty(
                                title = "Aufnahme auswählen",
                                description = "Wähle links eine Aufnahme für Details.",
                            ),
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        CleanRecordingPreviewPane(
                            recording = selected,
                            artwork = uiState.artworkByRecordingId[selected.recordingId],
                            savedPositionSeconds = uiState.savedPositionFor(selected.recordingId),
                        )
                    }
                }
            }
        }

        // Long-Press OK Context Menu for Recordings
        contextMenuRecording?.let { rec ->
            val firstFocus = remember { FocusRequester() }
            LaunchedEffect(rec.recordingId) { runCatching { firstFocus.requestFocus() } }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000)),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .width(460.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(VdrSuiteColors.SurfaceCardElevated)
                        .border(1.dp, VdrSuiteColors.BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(26.dp),
                ) {
                    Text(
                        text = rec.title,
                        color = VdrSuiteColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    TvActionButton(
                        label = "▸  Abspielen",
                        primary = true,
                        onClick = {
                            contextMenuRecording = null
                            onPlayRecording(rec, false)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(firstFocus),
                    )
                    TvActionButton(
                        label = "Umbenennen",
                        onClick = {
                            contextMenuRecording = null
                            renameRecording = rec
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TvActionButton(
                        label = "In Ordner verschieben",
                        onClick = {
                            contextMenuRecording = null
                            moveRecording = rec
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TvActionButton(
                        label = "🗑  Löschen",
                        onClick = {
                            contextMenuRecording = null
                            confirmDeleteRecording = rec
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TvActionButton(
                        label = "Abbrechen",
                        onClick = { contextMenuRecording = null },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // Destructive Action Confirmation Dialog (Delete)
        confirmDeleteRecording?.let { rec ->
            val cancelFocus = remember { FocusRequester() }
            LaunchedEffect(rec.recordingId) { runCatching { cancelFocus.requestFocus() } }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xDD000000)),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .width(500.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(VdrSuiteColors.SurfaceCardElevated)
                        .border(1.5.dp, VdrSuiteColors.BorderError, RoundedCornerShape(20.dp))
                        .padding(28.dp),
                ) {
                    Text(
                        text = "Aufnahme endgültig löschen?",
                        color = VdrSuiteColors.StatusError,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = rec.title,
                        color = VdrSuiteColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Diese Aktion kann nicht rückgängig gemacht werden.",
                        color = VdrSuiteColors.TextSecondary,
                        fontSize = 14.sp,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvActionButton(
                            label = "Abbrechen",
                            primary = true,
                            onClick = { confirmDeleteRecording = null },
                            modifier = Modifier.focusRequester(cancelFocus),
                        )
                        TvActionButton(
                            label = "Ja, endgültig löschen",
                            enabled = !uiState.isMutating,
                            onClick = {
                                confirmDeleteRecording = null
                                onDeleteRecording(rec)
                            },
                        )
                    }
                }
            }
        }

        // Rename Dialog
        renameRecording?.let { rec ->
            var text by remember(rec.recordingId) { mutableStateOf(rec.title) }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000)),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .width(520.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(VdrSuiteColors.SurfaceCardElevated)
                        .border(1.dp, VdrSuiteColors.BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(26.dp),
                ) {
                    Text("Aufnahme umbenennen", color = VdrSuiteColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Neuer Name") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = VdrSuiteColors.TextPrimary,
                            unfocusedTextColor = VdrSuiteColors.TextPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvActionButton(
                            label = "Speichern",
                            primary = true,
                            enabled = text.trim().isNotEmpty() && !uiState.isMutating,
                            onClick = {
                                renameRecording = null
                                onRenameRecording(rec, text.trim())
                            },
                        )
                        TvActionButton(label = "Abbrechen", onClick = { renameRecording = null })
                    }
                }
            }
        }

        // Move to Folder Dialog
        moveRecording?.let { rec ->
            var folder by remember(rec.recordingId) { mutableStateOf("") }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000)),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .width(520.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(VdrSuiteColors.SurfaceCardElevated)
                        .border(1.dp, VdrSuiteColors.BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(26.dp),
                ) {
                    Text("In Ordner verschieben", color = VdrSuiteColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = folder,
                        onValueChange = { folder = it },
                        label = { Text("Zielordner (z. B. Filme oder / für Hauptordner)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = VdrSuiteColors.TextPrimary,
                            unfocusedTextColor = VdrSuiteColors.TextPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvActionButton(
                            label = "Verschieben",
                            primary = true,
                            enabled = !uiState.isMutating,
                            onClick = {
                                moveRecording = null
                                onMoveRecording(rec, folder.trim().ifBlank { "/" })
                            },
                        )
                        TvActionButton(label = "Abbrechen", onClick = { moveRecording = null })
                    }
                }
            }
        }

        // Floating Status Banner
        uiState.statusBanner?.let { banner ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(28.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xEE0F1D36))
                    .border(1.dp, VdrSuiteColors.FocusAccent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(text = banner, color = VdrSuiteColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun CleanFolderRow(
    name: String,
    count: Int,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) VdrSuiteColors.FocusGlow else Color.Transparent)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(text = "📁", fontSize = 18.sp)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = name,
            color = if (focused) VdrSuiteColors.BackdropBase else VdrSuiteColors.TextPrimary,
            fontSize = 17.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "$count",
            color = if (focused) VdrSuiteColors.PrimaryStart else VdrSuiteColors.TextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CleanRecordingRow(
    recording: RecordingItem,
    savedPositionSeconds: Int?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) VdrSuiteColors.FocusGlow else Color.Transparent)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .onKeyEvent { ev ->
                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    ev.nativeKeyEvent.keyCode in setOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO)
                ) {
                    onLongClick()
                    true
                } else {
                    false
                }
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = recording.title,
                color = if (focused) VdrSuiteColors.BackdropBase else VdrSuiteColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val formattedDate = RecordingDisplayFormatter.formatRecordedAt(recording.recordedAt)
            val formattedDuration = RecordingDisplayFormatter.formatDuration(
                recording.durationSeconds,
                recording.durationKnown,
            )
            val meta = listOfNotNull(
                formattedDate.takeIf { it.isNotBlank() },
                formattedDuration.takeIf { it.isNotBlank() },
                savedPositionSeconds?.let { "bei ${formatMinutes(it)}" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = when {
                        focused -> Color(0xFF334155)
                        savedPositionSeconds != null -> VdrSuiteColors.FocusAccent
                        else -> VdrSuiteColors.TextHint
                    },
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CleanRecordingPreviewPane(
    recording: RecordingItem,
    artwork: RecordingArtworkUrls?,
    savedPositionSeconds: Int?,
) {
    val baseUrl = LocalVdrSuiteMediaConfig.current.serverBaseUrl
    val fallbackPoster = VdrSuiteChannelLogoResolver.recordingPreferredArtworkUrl(
        serverBaseUrl = baseUrl,
        backendId = recording.backendId,
        recordingId = recording.recordingId,
        artworkId = recording.preferredArtworkId,
    )
    val posterUrl = VdrSuiteChannelLogoResolver.resolveServerRelativeUrl(baseUrl, artwork?.posterUrl) ?: fallbackPoster
    val fanartUrl = VdrSuiteChannelLogoResolver.resolveServerRelativeUrl(baseUrl, artwork?.fanartUrl)
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(VdrSuiteColors.SurfaceCard),
    ) {
        // Subtle cinematic fanart backdrop (like VDR-Suite Web Recording detail)
        if (fanartUrl != null) {
            VdrSuiteArtworkImage(
                url = fanartUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.24f),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                VdrSuiteColors.SurfaceCard.copy(alpha = 0.55f),
                                VdrSuiteColors.SurfaceCard.copy(alpha = 0.92f),
                            ),
                        ),
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (posterUrl != null) {
                    VdrSuiteArtworkImage(
                        url = posterUrl,
                        contentDescription = recording.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(122.dp)
                            .height(180.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = recording.title,
                        color = VdrSuiteColors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (recording.subtitle.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = recording.subtitle,
                            color = VdrSuiteColors.FocusAccent,
                            fontSize = 15.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    val formattedDate = RecordingDisplayFormatter.formatRecordedAt(recording.recordedAt)
                    val formattedDuration = RecordingDisplayFormatter.formatDuration(
                        recording.durationSeconds,
                        recording.durationKnown,
                    )
                    val meta = listOfNotNull(
                        formattedDate.takeIf { it.isNotBlank() },
                        formattedDuration.takeIf { it.isNotBlank() },
                        if (recording.edited) "Geschnitten" else null,
                        savedPositionSeconds?.let { "Fortsetzen ab ${formatMinutes(it)}" },
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(text = meta, color = VdrSuiteColors.TextMuted, fontSize = 13.sp)
                    }
                }
            }
            if (recording.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = recording.description,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    maxLines = 10,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatMinutes(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
