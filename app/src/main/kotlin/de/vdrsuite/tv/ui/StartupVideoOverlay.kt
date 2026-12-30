package de.vdrsuite.tv.ui

import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import de.vdrsuite.tv.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Modern, silent, 60fps Jetpack Compose TV startup sequence (~1.9s total):
 * - Zero audio, zero MediaCodec/ExoPlayer boot latency.
 * - Features the modernized 16:9 VDR-Suite Android TV brand banner with OLED radial glow,
 *   smooth scale-in, subtle cyan light sweep, and clean fade-out.
 * - Instantly skippable via any remote key.
 */
@Composable
fun StartupVideoOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val logoAlpha = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.90f) }
    val glowAlpha = remember { Animatable(0f) }
    val sheenProgress = remember { Animatable(-0.4f) }
    val overlayAlpha = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }

        // Phase 1: Smooth OLED glow + logo reveal (0..650ms)
        launch {
            glowAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            )
        }
        launch {
            logoAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
            )
        }
        logoScale.animateTo(
            targetValue = 1.0f,
            animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        )

        // Phase 2: Subtle light sheen across logo (650..1350ms)
        sheenProgress.animateTo(
            targetValue = 1.4f,
            animationSpec = tween(durationMillis = 650, easing = LinearEasing),
        )

        delay(220L)

        // Phase 3: Clean fade-out into Home (1570..1920ms)
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
        )
        onFinished()
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .alpha(overlayAlpha.value)
            .background(Color(0xFF050810))
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    onFinished()
                    true
                } else {
                    false
                }
            },
    ) {
        // Subtle ambient OLED radial glow behind the logo
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .alpha(glowAlpha.value * 0.65f),
        ) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF1D4ED8).copy(alpha = 0.34f),
                        Color(0xFF38BDF8).copy(alpha = 0.12f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.minDimension * 0.62f,
                ),
            )
        }

        // Modern 16:9 VDR-Suite Android TV Banner with subtle diagonal light sheen
        Box(
            modifier = Modifier
                .width(460.dp)
                .height(259.dp)
                .scale(logoScale.value)
                .alpha(logoAlpha.value)
                .clip(RoundedCornerShape(24.dp)),
        ) {
            Image(
                painter = painterResource(id = R.drawable.vdr_suite_startup_banner),
                contentDescription = "VDR-Suite",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                val x = size.width * sheenProgress.value
                val bandWidth = size.width * 0.35f
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0x38E0F2FE),
                            Color.Transparent,
                        ),
                        start = Offset(x - bandWidth, 0f),
                        end = Offset(x + bandWidth, size.height),
                    ),
                )
            }
        }
    }
}
