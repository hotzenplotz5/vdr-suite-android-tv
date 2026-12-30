package de.vdrsuite.tv.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/**
 * Clean Android TV / Google TV 10-foot dark color palette.
 * High contrast, OLED-friendly deep charcoal base, crisp white/ice-blue focus rings,
 * and minimal resting borders so content takes center stage.
 */
object VdrSuiteColors {
    val BackdropDeep = Color(0xFF070A10)
    val BackdropBase = Color(0xFF0B0F17)
    val BackdropMid = Color(0xFF101622)
    val BackdropGlow = Color(0xFF162236)

    val SurfaceRail = Color(0xFF0D121C)
    val SurfaceCard = Color(0xFF141B29)
    val SurfaceCardElevated = Color(0xFF1B2436)
    val SurfaceCardFocused = Color(0xFF22304A)
    val SurfaceActionBar = Color(0xFF141B29)
    val SurfaceButtonSecondary = Color(0xFF1E2738)

    val BorderSubtle = Color(0x26FFFFFF)
    val BorderMuted = Color(0x18FFFFFF)
    val BorderHero = Color(0x4460A5FA)
    val BorderError = Color(0xFFCF6679)

    val FocusGlow = Color(0xFFF8FAFC)
    val FocusAccent = Color(0xFF60A5FA)
    val PrimaryStart = Color(0xFF2563EB)
    val PrimaryEnd = Color(0xFF1D4ED8)
    val PrimaryBorder = Color(0xFF60A5FA)
    val EyebrowBlue = Color(0xFF60A5FA)
    val KickerBlue = Color(0xFF93C5FD)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFCBD5E1)
    val TextMuted = Color(0xFF94A3B8)
    val TextHint = Color(0xFF64748B)

    val StatusOffline = Color(0xFF64748B)
    val StatusVerified = Color(0xFF22C55E)
    val StatusWarning = Color(0xFFF59E0B)
    val StatusError = Color(0xFFEF4444)

    val AppBackdropBrush = Brush.verticalGradient(
        colors = listOf(BackdropMid, BackdropBase, BackdropDeep),
    )

    val PrimaryButtonBrush = Brush.linearGradient(
        colors = listOf(PrimaryStart, PrimaryEnd),
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
private val VdrSuiteDarkColorScheme = darkColorScheme(
    primary = VdrSuiteColors.PrimaryStart,
    onPrimary = Color.White,
    secondary = VdrSuiteColors.FocusAccent,
    onSecondary = VdrSuiteColors.BackdropBase,
    background = VdrSuiteColors.BackdropBase,
    onBackground = VdrSuiteColors.TextPrimary,
    surface = VdrSuiteColors.SurfaceCard,
    onSurface = VdrSuiteColors.TextPrimary,
    surfaceVariant = VdrSuiteColors.SurfaceCardElevated,
    onSurfaceVariant = VdrSuiteColors.TextSecondary,
    error = VdrSuiteColors.StatusError,
    onError = Color.White,
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun VdrSuiteTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VdrSuiteDarkColorScheme,
        content = content,
    )
}
