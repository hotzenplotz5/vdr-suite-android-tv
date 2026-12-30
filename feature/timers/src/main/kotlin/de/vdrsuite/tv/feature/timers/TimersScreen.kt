package de.vdrsuite.tv.feature.timers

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.vdrsuite.tv.core.domain.model.NativeTimerItem
import de.vdrsuite.tv.core.domain.model.NativeTimerUpdateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerCreateRequest
import de.vdrsuite.tv.core.domain.model.SearchTimerItem
import de.vdrsuite.tv.core.domain.model.SearchTimerUpdateRequest
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.ui.components.ChannelLogoBadge
import de.vdrsuite.tv.core.ui.components.TvActionButton
import de.vdrsuite.tv.core.ui.components.TvStatusCard
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors

@Composable
fun TimersScreen(
    uiState: TimersUiState,
    onRefresh: () -> Unit,
    onSelectTab: (TimersSectionTab) -> Unit,
    onSwitchBackend: () -> Unit,
    onSelectNativeTimer: (NativeTimerItem) -> Unit,
    onToggleNativeTimerActive: (NativeTimerItem) -> Unit,
    onUpdateNativeTimer: (NativeTimerUpdateRequest) -> Unit,
    onDeleteNativeTimer: (NativeTimerItem) -> Unit,
    onSelectSearchTimer: (SearchTimerItem) -> Unit,
    onToggleSearchTimerActive: (SearchTimerItem) -> Unit,
    onCreateSearchTimer: (SearchTimerCreateRequest) -> Unit,
    onUpdateSearchTimer: (SearchTimerUpdateRequest) -> Unit,
    onDeleteSearchTimer: (SearchTimerItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editingTimer by remember { mutableStateOf<NativeTimerItem?>(null) }
    var editingSearchTimer by remember { mutableStateOf<SearchTimerItem?>(null) }
    var creatingSearchTimer by remember { mutableStateOf(false) }

    BackHandler(enabled = editingTimer != null || editingSearchTimer != null || creatingSearchTimer) {
        editingTimer = null
        editingSearchTimer = null
        creatingSearchTimer = false
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 22.dp),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Timer & Suchtimer",
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (uiState.activeTab == TimersSectionTab.SEARCH_TIMERS && uiState.activeBackend != null) {
                        TvActionButton(
                            label = "+ Neuer Suchtimer",
                            primary = true,
                            onClick = { creatingSearchTimer = true },
                        )
                    }
                    if (uiState.backends.size > 1) {
                        TvActionButton(
                            label = uiState.activeBackend?.name ?: "Backend",
                            onClick = onSwitchBackend,
                        )
                    }
                    TvActionButton(label = "Aktualisieren", onClick = onRefresh)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2-Pane Split: Left Tab Selector + List | Right Detail & Edit Actions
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
                    // Focus-switching Tab Selector directly above the list
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        TimersSectionTab.entries.forEach { tab ->
                            val countSuffix = when (tab) {
                                TimersSectionTab.TIMERS -> (uiState.nativeTimersState as? TvViewState.Content)?.data?.size
                                TimersSectionTab.SEARCH_TIMERS -> (uiState.searchTimersState as? TvViewState.Content)?.data?.size
                            }?.let { " ($it)" }.orEmpty()
                            TvActionButton(
                                label = "${tab.label}$countSuffix",
                                primary = uiState.activeTab == tab,
                                onClick = { onSelectTab(tab) },
                                modifier = Modifier.onFocusChanged {
                                    if (it.isFocused && uiState.activeTab != tab) onSelectTab(tab)
                                },
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (uiState.activeTab) {
                            TimersSectionTab.TIMERS -> {
                                when (val state = uiState.nativeTimersState) {
                                    is TvViewState.Content -> {
                                        LazyColumn(
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            contentPadding = PaddingValues(bottom = 24.dp),
                                            modifier = Modifier.fillMaxSize(),
                                        ) {
                                            items(state.data, key = { "tm:${it.backendId}:${it.timerId}" }) { timer ->
                                                NativeTimerRow(
                                                    timer = timer,
                                                    onFocused = { onSelectNativeTimer(timer) },
                                                    onClick = { editingTimer = timer },
                                                )
                                            }
                                        }
                                    }

                                    else -> TvStatusCard(viewState = state, modifier = Modifier.fillMaxSize())
                                }
                            }

                            TimersSectionTab.SEARCH_TIMERS -> {
                                when (val state = uiState.searchTimersState) {
                                    is TvViewState.Content -> {
                                        LazyColumn(
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            contentPadding = PaddingValues(bottom = 24.dp),
                                            modifier = Modifier.fillMaxSize(),
                                        ) {
                                            items(state.data, key = { "st:${it.backendId}:${it.searchTimerId}" }) { st ->
                                                SearchTimerRow(
                                                    searchTimer = st,
                                                    onFocused = { onSelectSearchTimer(st) },
                                                    onClick = { editingSearchTimer = st },
                                                )
                                            }
                                        }
                                    }

                                    else -> TvStatusCard(viewState = state, modifier = Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }

                // Right Pane: Detail & Quick Edit Actions
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    when (uiState.activeTab) {
                        TimersSectionTab.TIMERS -> {
                            val selected = uiState.selectedTimer
                            if (selected == null) {
                                TvStatusCard(
                                    viewState = TvViewState.Empty("Timer auswählen", ""),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                NativeTimerDetailPane(
                                    timer = selected,
                                    isMutating = uiState.isMutating,
                                    onToggleActive = { onToggleNativeTimerActive(selected) },
                                    onEdit = { editingTimer = selected },
                                    onDelete = { onDeleteNativeTimer(selected) },
                                )
                            }
                        }

                        TimersSectionTab.SEARCH_TIMERS -> {
                            val selected = uiState.selectedSearchTimer
                            if (selected == null) {
                                TvStatusCard(
                                    viewState = TvViewState.Empty("Suchtimer auswählen", ""),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                SearchTimerDetailPane(
                                    searchTimer = selected,
                                    isMutating = uiState.isMutating,
                                    onToggleActive = { onToggleSearchTimerActive(selected) },
                                    onEdit = { editingSearchTimer = selected },
                                    onDelete = { onDeleteSearchTimer(selected) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Native Timer Edit Modal
        editingTimer?.let { timer ->
            NativeTimerEditDialog(
                timer = timer,
                onDismiss = { editingTimer = null },
                onSave = { req ->
                    editingTimer = null
                    onUpdateNativeTimer(req)
                },
            )
        }

        // SearchTimer Edit Modal
        editingSearchTimer?.let { st ->
            SearchTimerEditDialog(
                searchTimer = st,
                onDismiss = { editingSearchTimer = null },
                onSave = { req ->
                    editingSearchTimer = null
                    onUpdateSearchTimer(req)
                },
            )
        }

        // Create New SearchTimer Modal
        val activeBackend = uiState.activeBackend
        if (creatingSearchTimer && activeBackend != null) {
            SearchTimerCreateDialog(
                backendId = activeBackend.backendId,
                onDismiss = { creatingSearchTimer = false },
                onCreate = { req ->
                    creatingSearchTimer = false
                    onCreateSearchTimer(req)
                },
            )
        }
    }
}

@Composable
private fun NativeTimerRow(
    timer: NativeTimerItem,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) VdrSuiteColors.FocusGlow else Color.Transparent)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        if (timer.channelName.isNotBlank()) {
            ChannelLogoBadge(channelName = timer.channelName, size = 34.dp)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = timer.title.ifBlank { "Timer" },
                color = if (focused) VdrSuiteColors.BackdropBase else VdrSuiteColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val schedule = listOfNotNull(
                timer.channelName.takeIf { it.isNotBlank() },
                timer.day.takeIf { it.isNotBlank() } ?: timer.weekdays.takeIf { it.isNotBlank() && it != "-------" },
                "${timer.startTime}–${timer.endTime}".takeIf { timer.startTime.isNotBlank() },
            ).joinToString(" · ")
            if (schedule.isNotBlank()) {
                Text(
                    text = schedule,
                    color = if (focused) Color(0xFF334155) else VdrSuiteColors.TextHint,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val (badge, badgeColor) = when {
            timer.recording -> "REC" to VdrSuiteColors.StatusError
            timer.active -> "AKTIV" to VdrSuiteColors.StatusVerified
            else -> "AUS" to VdrSuiteColors.TextHint
        }
        Text(
            text = badge,
            color = if (focused) VdrSuiteColors.PrimaryStart else badgeColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun SearchTimerRow(
    searchTimer: SearchTimerItem,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) VdrSuiteColors.FocusGlow else Color.Transparent)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = searchTimer.name.ifBlank { searchTimer.query },
                color = if (focused) VdrSuiteColors.BackdropBase else VdrSuiteColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                searchTimer.query.takeIf { it != searchTimer.name && it.isNotBlank() },
                searchTimer.directory.takeIf { it.isNotBlank() }?.let { "Ordner: $it" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = if (focused) Color(0xFF334155) else VdrSuiteColors.TextHint,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = if (searchTimer.active) "AKTIV" else "AUS",
            color = when {
                focused -> VdrSuiteColors.PrimaryStart
                searchTimer.active -> VdrSuiteColors.StatusVerified
                else -> VdrSuiteColors.TextHint
            },
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun NativeTimerDetailPane(
    timer: NativeTimerItem,
    isMutating: Boolean,
    onToggleActive: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember(timer.timerId) { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(VdrSuiteColors.SurfaceCard)
            .padding(24.dp),
    ) {
        Column {
            Text(
                text = when {
                    timer.recording -> "AUFNAHME LÄUFT"
                    timer.active -> "TIMER AKTIV"
                    else -> "TIMER DEAKTIVIERT"
                },
                color = when {
                    timer.recording -> VdrSuiteColors.StatusError
                    timer.active -> VdrSuiteColors.StatusVerified
                    else -> VdrSuiteColors.TextMuted
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = timer.title.ifBlank { "Timer" },
                color = VdrSuiteColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(12.dp))
            val lines = listOfNotNull(
                timer.channelName.takeIf { it.isNotBlank() }?.let { "Sender: $it" },
                timer.day.takeIf { it.isNotBlank() }?.let { "Datum: $it" },
                timer.weekdays.takeIf { it.isNotBlank() && it != "-------" }?.let { "Wochentage: $it" },
                "Zeit: ${timer.startTime} – ${timer.endTime}".takeIf { timer.startTime.isNotBlank() },
                timer.directory.takeIf { it.isNotBlank() }?.let { "Verzeichnis: $it" },
                "Priorität: ${timer.priority} · Lebensdauer: ${timer.lifetime} · VPS: ${if (timer.vps) "An" else "Aus"}",
            )
            lines.forEach { line ->
                Text(
                    text = line,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvActionButton(
                label = if (timer.active) "Deaktivieren" else "Aktivieren",
                primary = true,
                enabled = !isMutating,
                onClick = onToggleActive,
            )
            TvActionButton(
                label = "Bearbeiten",
                enabled = !isMutating,
                onClick = onEdit,
            )
            if (!confirmDelete) {
                TvActionButton(
                    label = "Löschen",
                    enabled = !isMutating,
                    onClick = { confirmDelete = true },
                )
            } else {
                TvActionButton(
                    label = "Wirklich löschen?",
                    enabled = !isMutating,
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchTimerDetailPane(
    searchTimer: SearchTimerItem,
    isMutating: Boolean,
    onToggleActive: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember(searchTimer.searchTimerId) { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(VdrSuiteColors.SurfaceCard)
            .padding(24.dp),
    ) {
        Column {
            Text(
                text = if (searchTimer.active) "SUCHTIMER AKTIV" else "SUCHTIMER DEAKTIVIERT",
                color = if (searchTimer.active) VdrSuiteColors.StatusVerified else VdrSuiteColors.TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = searchTimer.name.ifBlank { searchTimer.query },
                color = VdrSuiteColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(12.dp))
            val lines = listOfNotNull(
                "Suchbegriff: ${searchTimer.query}",
                searchTimer.directory.takeIf { it.isNotBlank() }?.let { "Verzeichnis: $it" },
                "Vorlauf: ${searchTimer.marginStartMinutes} Min. · Nachlauf: ${searchTimer.marginStopMinutes} Min.",
                "Priorität: ${searchTimer.priority} · Lebensdauer: ${searchTimer.lifetime} · VPS: ${if (searchTimer.useVps) "An" else "Aus"}",
                "Wiederholungen vermeiden: ${if (searchTimer.avoidRepeats) "Ja" else "Nein"}",
            )
            lines.forEach { line ->
                Text(
                    text = line,
                    color = VdrSuiteColors.TextSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvActionButton(
                label = if (searchTimer.active) "Deaktivieren" else "Aktivieren",
                primary = true,
                enabled = !isMutating,
                onClick = onToggleActive,
            )
            TvActionButton(
                label = "Bearbeiten",
                enabled = !isMutating,
                onClick = onEdit,
            )
            if (!confirmDelete) {
                TvActionButton(
                    label = "Löschen",
                    enabled = !isMutating,
                    onClick = { confirmDelete = true },
                )
            } else {
                TvActionButton(
                    label = "Wirklich löschen?",
                    enabled = !isMutating,
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun NativeTimerEditDialog(
    timer: NativeTimerItem,
    onDismiss: () -> Unit,
    onSave: (NativeTimerUpdateRequest) -> Unit,
) {
    var title by remember(timer.timerId) { mutableStateOf(timer.title) }
    var active by remember(timer.timerId) { mutableStateOf(timer.active) }
    var vps by remember(timer.timerId) { mutableStateOf(timer.vps) }
    var priority by remember(timer.timerId) { mutableIntStateOf(timer.priority) }
    var lifetime by remember(timer.timerId) { mutableIntStateOf(timer.lifetime) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC000000)),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(VdrSuiteColors.SurfaceCardElevated)
                .border(1.dp, VdrSuiteColors.BorderSubtle, RoundedCornerShape(20.dp))
                .padding(26.dp),
        ) {
            Text(
                text = "Timer bearbeiten",
                color = VdrSuiteColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Titel") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = VdrSuiteColors.TextPrimary,
                    unfocusedTextColor = VdrSuiteColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvActionButton(
                    label = if (active) "Aktiv: Ja" else "Aktiv: Nein",
                    primary = active,
                    onClick = { active = !active },
                )
                TvActionButton(
                    label = if (vps) "VPS: An" else "VPS: Aus",
                    primary = vps,
                    onClick = { vps = !vps },
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Priorität: $priority", color = VdrSuiteColors.TextSecondary, modifier = Modifier.width(120.dp))
                TvActionButton(label = "-10", onClick = { priority = (priority - 10).coerceAtLeast(0) })
                TvActionButton(label = "+10", onClick = { priority = (priority + 10).coerceAtMost(99) })
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Lebensdauer: $lifetime", color = VdrSuiteColors.TextSecondary, modifier = Modifier.width(120.dp))
                TvActionButton(label = "-10", onClick = { lifetime = (lifetime - 10).coerceAtLeast(0) })
                TvActionButton(label = "+10", onClick = { lifetime = (lifetime + 10).coerceAtMost(99) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvActionButton(
                    label = "Speichern",
                    primary = true,
                    onClick = {
                        onSave(
                            NativeTimerUpdateRequest(
                                backendId = timer.backendId,
                                timerId = timer.timerId,
                                title = title.trim().ifBlank { timer.title },
                                channelId = timer.channelId,
                                day = timer.day,
                                weekdays = timer.weekdays.ifBlank { "-------" },
                                startHhmm = TimersViewModel.parseHhmm(timer.startTime),
                                stopHhmm = TimersViewModel.parseHhmm(timer.endTime),
                                priority = priority,
                                lifetime = lifetime,
                                active = active,
                                vps = vps,
                            ),
                        )
                    },
                )
                TvActionButton(label = "Abbrechen", onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun SearchTimerEditDialog(
    searchTimer: SearchTimerItem,
    onDismiss: () -> Unit,
    onSave: (SearchTimerUpdateRequest) -> Unit,
) {
    var query by remember(searchTimer.searchTimerId) { mutableStateOf(searchTimer.query) }
    var directory by remember(searchTimer.searchTimerId) { mutableStateOf(searchTimer.directory) }
    var marginStart by remember(searchTimer.searchTimerId) { mutableIntStateOf(searchTimer.marginStartMinutes) }
    var marginStop by remember(searchTimer.searchTimerId) { mutableIntStateOf(searchTimer.marginStopMinutes) }
    var useVps by remember(searchTimer.searchTimerId) { mutableStateOf(searchTimer.useVps) }
    var avoidRepeats by remember(searchTimer.searchTimerId) { mutableStateOf(searchTimer.avoidRepeats) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC000000)),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .width(580.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(VdrSuiteColors.SurfaceCardElevated)
                .border(1.dp, VdrSuiteColors.BorderSubtle, RoundedCornerShape(20.dp))
                .padding(26.dp),
        ) {
            Text(
                text = "Suchtimer bearbeiten",
                color = VdrSuiteColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Suchbegriff") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = VdrSuiteColors.TextPrimary,
                    unfocusedTextColor = VdrSuiteColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = directory,
                onValueChange = { directory = it },
                label = { Text("Verzeichnis (optional)") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = VdrSuiteColors.TextPrimary,
                    unfocusedTextColor = VdrSuiteColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvActionButton(
                    label = "Vorlauf: ${marginStart}m",
                    onClick = { marginStart = (marginStart + 5) % 35 },
                )
                TvActionButton(
                    label = "Nachlauf: ${marginStop}m",
                    onClick = { marginStop = (marginStop + 5) % 45 },
                )
                TvActionButton(
                    label = if (useVps) "VPS: An" else "VPS: Aus",
                    primary = useVps,
                    onClick = { useVps = !useVps },
                )
                TvActionButton(
                    label = if (avoidRepeats) "Keine Wdh." else "Wdh. erlaubt",
                    primary = avoidRepeats,
                    onClick = { avoidRepeats = !avoidRepeats },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvActionButton(
                    label = "Speichern",
                    primary = true,
                    enabled = query.trim().length >= 2,
                    onClick = {
                        onSave(
                            SearchTimerUpdateRequest(
                                backendId = searchTimer.backendId,
                                searchTimerId = searchTimer.searchTimerId,
                                query = query.trim(),
                                directory = directory.trim(),
                                marginStartMinutes = marginStart,
                                marginStopMinutes = marginStop,
                                useVps = useVps,
                                avoidRepeats = avoidRepeats,
                            ),
                        )
                    },
                )
                TvActionButton(label = "Abbrechen", onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun SearchTimerCreateDialog(
    backendId: String,
    onDismiss: () -> Unit,
    onCreate: (SearchTimerCreateRequest) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var directory by remember { mutableStateOf("") }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC000000)),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(VdrSuiteColors.SurfaceCardElevated)
                .border(1.dp, VdrSuiteColors.BorderSubtle, RoundedCornerShape(20.dp))
                .padding(26.dp),
        ) {
            Text(
                text = "Neuer Suchtimer",
                color = VdrSuiteColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Suchbegriff (mind. 2 Zeichen)") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = VdrSuiteColors.TextPrimary,
                    unfocusedTextColor = VdrSuiteColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = directory,
                onValueChange = { directory = it },
                label = { Text("Verzeichnis (optional)") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = VdrSuiteColors.TextPrimary,
                    unfocusedTextColor = VdrSuiteColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvActionButton(
                    label = "Anlegen",
                    primary = true,
                    enabled = query.trim().length >= 2,
                    onClick = {
                        val clean = query.trim()
                        onCreate(
                            SearchTimerCreateRequest(
                                backendId = backendId,
                                name = clean,
                                query = clean,
                                directory = directory.trim(),
                            ),
                        )
                    },
                )
                TvActionButton(label = "Abbrechen", onClick = onDismiss)
            }
        }
    }
}
