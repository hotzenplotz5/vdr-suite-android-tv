package de.vdrsuite.tv.core.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.vdrsuite.tv.core.domain.model.TvViewState
import de.vdrsuite.tv.core.ui.theme.VdrSuiteColors

@Composable
fun TvFocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null,
    cornerRadius: Dp = 14.dp,
    backgroundBrush: Brush = Brush.linearGradient(
        listOf(VdrSuiteColors.SurfaceCardElevated, VdrSuiteColors.SurfaceCard),
    ),
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(targetValue = if (focused) 1.04f else 1f, label = "cardScale")
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(backgroundBrush)
            .then(
                if (focused) {
                    Modifier.border(BorderStroke(2.5.dp, VdrSuiteColors.FocusGlow), shape)
                } else {
                    Modifier.border(BorderStroke(1.dp, VdrSuiteColors.BorderMuted), shape)
                },
            )
            .onFocusChanged { state ->
                if (state.isFocused) onFocused?.invoke()
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .focusable(interactionSource = interactionSource),
    ) {
        content(focused)
    }
}

@Composable
fun TvActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(targetValue = if (focused && enabled) 1.04f else 1f, label = "btnScale")
    val shape = RoundedCornerShape(999.dp)

    val bgColor = when {
        !enabled -> Color(0xFF151C28)
        focused -> VdrSuiteColors.FocusGlow
        primary -> VdrSuiteColors.PrimaryStart
        else -> VdrSuiteColors.SurfaceButtonSecondary
    }
    val textColor = when {
        !enabled -> VdrSuiteColors.TextHint
        focused -> VdrSuiteColors.BackdropBase
        else -> VdrSuiteColors.TextPrimary
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .padding(horizontal = 22.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun TvStatusCard(
    viewState: TvViewState<*>,
    hint: String = "",
    modifier: Modifier = Modifier,
) {
    val (title, description, accentColor) = when (viewState) {
        is TvViewState.Offline -> Triple(
            viewState.title,
            viewState.description,
            VdrSuiteColors.StatusOffline,
        )

        is TvViewState.Loading -> Triple(
            viewState.message,
            "",
            VdrSuiteColors.FocusAccent,
        )

        is TvViewState.Empty -> Triple(
            viewState.title,
            viewState.description,
            VdrSuiteColors.TextMuted,
        )

        is TvViewState.MissingGrant -> Triple(
            "Zugriff im VDR-Suite-Admin freigeben",
            viewState.description,
            VdrSuiteColors.StatusWarning,
        )

        is TvViewState.Error -> Triple(
            viewState.title,
            viewState.description,
            VdrSuiteColors.StatusError,
        )

        is TvViewState.Content -> Triple(
            "Bereit",
            "",
            VdrSuiteColors.StatusVerified,
        )
    }

    val shape = RoundedCornerShape(16.dp)
    Column(
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(shape)
            .background(VdrSuiteColors.SurfaceCard)
            .padding(28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                color = VdrSuiteColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (description.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = description,
                color = VdrSuiteColors.TextSecondary,
                fontSize = 16.sp,
                lineHeight = 24.sp,
            )
        }
        if (hint.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = hint,
                color = VdrSuiteColors.TextHint,
                fontSize = 13.sp,
            )
        }
    }
}
