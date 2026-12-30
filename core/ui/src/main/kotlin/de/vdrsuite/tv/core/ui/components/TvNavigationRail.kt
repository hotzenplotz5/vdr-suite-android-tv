package de.vdrsuite.tv.core.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.vdrsuite.tv.core.domain.model.DeviceAuthStatus
import de.vdrsuite.tv.core.ui.navigation.TvDestination
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors

/**
 * Native Android TV collapsible left Navigation Rail:
 * - Collapses to a 72dp icon rail when focus is in the content area, and expands to 204dp
 *   when focus enters the rail.
 * - Entering the rail from content (via D-Pad Left or Back) always focuses the currently active
 *   destination rather than a spatially arbitrary sibling item.
 * - Scrolling Up/Down inside the rail switches to the focused destination immediately for
 *   instant live preview without requiring an extra OK press.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvNavigationRail(
    brandIcon: Painter,
    activeDestination: TvDestination,
    authStatus: DeviceAuthStatus,
    onSelectDestination: (TvDestination) -> Unit,
    focusActiveItemNonce: Int = 0,
    onRailFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var railHasFocus by remember { mutableStateOf(false) }
    val itemFocusRequesters = remember {
        TvDestination.entries.associateWith { FocusRequester() }
    }
    val railWidth by animateDpAsState(
        targetValue = if (railHasFocus) 204.dp else 72.dp,
        label = "railWidth",
    )

    LaunchedEffect(focusActiveItemNonce) {
        if (focusActiveItemNonce > 0) {
            runCatching { itemFocusRequesters[activeDestination]?.requestFocus() }
        }
    }

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .width(railWidth)
            .fillMaxHeight()
            .background(VdrSuiteColors.SurfaceRail)
            .onFocusChanged { state ->
                val focused = state.hasFocus
                if (railHasFocus != focused) {
                    railHasFocus = focused
                    onRailFocusChanged(focused)
                }
            }
            .focusProperties {
                enter = { itemFocusRequesters[activeDestination] ?: FocusRequester.Default }
            }
            .focusGroup()
            .padding(vertical = 24.dp, horizontal = 12.dp),
    ) {
        // Brand Mark
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
        ) {
            Image(
                painter = brandIcon,
                contentDescription = "VDR-Suite",
                modifier = Modifier.size(34.dp),
            )
            if (railHasFocus) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "VDR-Suite",
                    color = VdrSuiteColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }

        // Primary Destinations
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            TvDestination.entries.forEach { destination ->
                RailDestinationItem(
                    icon = iconFor(destination),
                    label = destination.label,
                    active = destination == activeDestination,
                    expanded = railHasFocus,
                    focusRequester = itemFocusRequesters.getValue(destination),
                    onClick = { onSelectDestination(destination) },
                )
            }
        }

        // Subtle Connection Dot (no technical noise)
        val (dotColor, statusText) = when (authStatus) {
            is DeviceAuthStatus.Verified -> VdrSuiteColors.StatusVerified to "Verbunden"
            is DeviceAuthStatus.StoredUnverified -> VdrSuiteColors.StatusWarning to "Verbinde …"
            is DeviceAuthStatus.RejectedByServer -> VdrSuiteColors.StatusError to "Abgewiesen"
            is DeviceAuthStatus.VaultError -> VdrSuiteColors.StatusError to "Fehler"
            is DeviceAuthStatus.NetworkError -> VdrSuiteColors.StatusWarning to "Offline"
            DeviceAuthStatus.NotPaired -> VdrSuiteColors.StatusOffline to "Einrichten"
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            if (railHasFocus) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = statusText,
                    color = VdrSuiteColors.TextMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RailDestinationItem(
    icon: ImageVector,
    label: String,
    active: Boolean,
    expanded: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)

    val bgColor = when {
        focused -> VdrSuiteColors.FocusGlow
        active -> VdrSuiteColors.SurfaceCardElevated
        else -> Color.Transparent
    }
    val contentColor = when {
        focused -> VdrSuiteColors.BackdropBase
        active -> VdrSuiteColors.TextPrimary
        else -> VdrSuiteColors.TextMuted
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(bgColor)
            .then(
                if (active && !focused) {
                    Modifier.border(1.dp, VdrSuiteColors.FocusAccent.copy(alpha = 0.5f), shape)
                } else {
                    Modifier
                },
            )
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused && !active) onClick() }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(24.dp),
        )
        if (expanded) {
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label,
                color = contentColor,
                fontSize = 15.sp,
                fontWeight = if (active || focused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

private fun iconFor(destination: TvDestination): ImageVector = when (destination) {
    TvDestination.HOME -> Icons.Rounded.Home
    TvDestination.LIVE -> Icons.Rounded.LiveTv
    TvDestination.EPG -> Icons.Rounded.GridView
    TvDestination.RECORDINGS -> Icons.Rounded.VideoLibrary
    TvDestination.TIMERS -> Icons.Rounded.Schedule
    TvDestination.SETTINGS -> Icons.Rounded.Settings
}
