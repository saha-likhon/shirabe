package com.sahalikhon.shirabe.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.data.AppForeground
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.VisualizerColorMode
import com.sahalikhon.shirabe.data.VisualizerStyle
import com.sahalikhon.shirabe.player.VisualizerBandMap
import com.sahalikhon.shirabe.player.VisualizerBus
import kotlin.math.exp
import kotlin.math.pow

/** Shared idle levels; avoids allocating in the draw block. */
private val EMPTY_LEVELS_ZERO = FloatArray(VisualizerBus.BAR_COUNT)

/**
 * Max bar height (dp) of the full-screen in-app overlay at 100%
 * size. The Settings size slider scales this (50–200%); bars are
 * additionally capped at half the screen height while drawing.
 */
const val VISUALIZER_BASE_DP = 190
const val VISUALIZER_MAX_DP = 380

/** Lock-screen strip height (dp) at 100% size; that surface keeps
 *  its own reserved strip, unlike the in-app overlay. */
private const val LOCK_STRIP_BASE_DP = 96
private const val LOCK_STRIP_MAX_DP = 170

/**
 * Full-screen in-app visualizer overlay (Saha, 2026-12-29): bars
 * draw OVER the whole app screen, anchored to the bottom edge and
 * rising over the content — no bar strip, no card, and zero
 * reserved layout space (the old reserved strip left a blank gap
 * above the mini-player while paused). Guardrails:
 *  - pointer pass-through: the canvas installs no pointer input,
 *    so every touch reaches the controls underneath;
 *  - low alpha (0.22 static / 0.25 Auto RGB) so text and controls
 *    stay readable in light and dark themes;
 *  - pause fades the bars out (alpha + level decay), no layout
 *    shift ever;
 *  - mutually exclusive with the floating overlay: this only
 *    draws while the app is in the foreground, the floating
 *    service only while it is not — never two visualizers at once.
 * Style/colour/size/speed come from Settings; size is the max
 * bar height. Fed by [VisualizerBus] from the player's own PCM —
 * no microphone permission. Adapted in spirit from Hibiki's
 * visualizer (GPL-3.0, credited in README/About); Shirabe's
 * drawing code is its own.
 */
@Composable
fun FullScreenVisualizerOverlay(
    prefs: Settings.Prefs,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!prefs.visualizerEnabled) return
    val appForeground by AppForeground.flow.collectAsState()
    if (!appForeground) return
    val maxBarHeightDp =
        (VISUALIZER_BASE_DP * prefs.visualizerSizePct / 100)
            .coerceIn(60, VISUALIZER_MAX_DP)
    val vizAlpha by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(320),
        label = "vizOverlayAlpha",
    )
    // State object (not delegated value): levels are read inside the
    // Canvas draw block, so 60 fps publishes redraw only the wave
    // instead of recomposing this whole subtree every frame.
    val magnitudesState = VisualizerBus.levels.collectAsState()
    DisposableEffect(Unit) {
        VisualizerBus.acquireSurface()
        onDispose { VisualizerBus.releaseSurface() }
    }
    // No pointerInput / clickable anywhere here: touches pass
    // straight through to the app underneath.
    Box(
        modifier = modifier
            .fillMaxSize()
            // Bars end ABOVE the system navigation bar, never
            // under back/home/recents (Saha, 2026-12-30).
            .navigationBarsPadding()
            .clearAndSetSemantics { },
    ) {
        VisualizerCanvas(
            magnitudesState = magnitudesState,
            style = prefs.visualizerStyle,
            colorMode = prefs.visualizerColorMode,
            speedPct = prefs.visualizerSpeedPct,
            opacityPct = prefs.visualizerOpacityPct,
            isPlaying = isPlaying,
            maxBarHeightDp = maxBarHeightDp,
            modifier = Modifier
                .fillMaxSize()
                .alpha(vizAlpha),
        )
    }
}

/**
 * Lock-screen bottom wave strip. Only the lock screen keeps a
 * reserved strip; in-app surfaces use [FullScreenVisualizerOverlay].
 */
@Composable
fun BottomVisualizer(
    prefs: Settings.Prefs,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") overlay: Boolean = true,
    force: Boolean = false,
) {
    // Lock screen passes force=true: its own toggle is the gate,
    // the master visualizer switch (default off) must not kill it.
    if (!force && !prefs.visualizerEnabled) return
    val stripHeightDp =
        (LOCK_STRIP_BASE_DP * prefs.visualizerSizePct / 100)
            .coerceIn(24, LOCK_STRIP_MAX_DP)
    val vizAlpha by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(320),
        label = "vizStripAlpha",
    )
    val magnitudesState = VisualizerBus.levels.collectAsState()
    DisposableEffect(Unit) {
        VisualizerBus.acquireSurface()
        onDispose { VisualizerBus.releaseSurface() }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(stripHeightDp.dp)
            .clearAndSetSemantics { },
    ) {
        VisualizerCanvas(
            magnitudesState = magnitudesState,
            style = prefs.visualizerStyle,
            colorMode = prefs.visualizerColorMode,
            speedPct = prefs.visualizerSpeedPct,
            // Lock screen must actually be visible: floor opacity.
            opacityPct = maxOf(prefs.visualizerOpacityPct, 45),
            isPlaying = isPlaying,
            maxBarHeightDp = stripHeightDp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(stripHeightDp.dp)
                .alpha(vizAlpha),
        )
    }
}

/**
 * Shared canvas for overlay / lock-screen / Settings-preview waves.
 * Bars are anchored to the bottom of the canvas and rise up to
 * [maxBarHeightDp] (capped at half the canvas height). Animation
 * is frame-driven: [withFrameNanos] at display refresh, with
 * frame-time attack/release interpolation toward the latest FFT
 * levels — no polling delays, no snapping between publishes.
 */
@Composable
fun VisualizerCanvas(
    magnitudesState: State<FloatArray>,
    style: VisualizerStyle,
    colorMode: VisualizerColorMode,
    speedPct: Int,
    opacityPct: Int = 25,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    maxBarHeightDp: Int = VISUALIZER_BASE_DP,
) {
    val baseColor = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    val maxBarHeightPx = with(density) { maxBarHeightDp.dp.toPx() }
    // Exponent depends only on the speed setting: compute once, not
    // per frame. Faster = punchier peaks.
    val exponent = remember(speedPct) {
        1.4f - (speedPct.coerceIn(50, 200) - 50) / 150f * 0.8f
    }
    // Hue animation only exists in Auto RGB mode: in static mode
    // an infinite transition would keep invalidating frames (and
    // burning battery) for a value nothing reads.
    val hueShift: Float = if (
        colorMode == VisualizerColorMode.AUTO_RGB
    ) {
        val transition = rememberInfiniteTransition(label = "vizRgb")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = (12000 * 100 / speedPct.coerceIn(50, 200)).coerceAtLeast(2000),
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "vizHue",
        )
        animated
    } else {
        0f
    }
    // Per-frame interpolation toward the latest FFT levels so bars
    // glide instead of snapping between publishes.
    val displayed = remember { FloatArray(VisualizerBus.BAR_COUNT) }
    val playingNow by rememberUpdatedState(isPlaying)
    var frameTick by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        var lastNanos = 0L
        // Run while playing; after pause keep going only until the
        // bars have decayed to zero, then stop costing frames.
        while (true) {
            var anyVisible = false
            withFrameNanos { now ->
                val dtMs = if (lastNanos == 0L) {
                    16f
                } else {
                    ((now - lastNanos) / 1_000_000f).coerceIn(1f, 50f)
                }
                lastNanos = now
                // Paused: ignore the frozen last FFT frame and
                // decay every bar to zero, then alpha hides it.
                val target = if (playingNow) {
                    magnitudesState.value
                } else {
                    EMPTY_LEVELS_ZERO
                }
                // Fast attack (catch the beat), slower release.
                val attack = 1f - exp(-dtMs / 12f)
                val release = 1f - exp(-dtMs / 70f)
                for (i in displayed.indices) {
                    val t = if (i < target.size) target[i] else 0f
                    val rate = if (t > displayed[i]) attack else release
                    displayed[i] += (t - displayed[i]) * rate
                    if (displayed[i] > 0.002f) anyVisible = true
                }
                frameTick = (now % 1_000_000_000L).toFloat()
            }
            if (!playingNow && !anyVisible) break
        }
    }
    Canvas(modifier) {
        frameTick // redraw every frame while visible
        val values = displayed
        val slot = size.width / values.size
        // Size setting = max bar height; never more than half the
        // canvas, so bars stay a bottom wave over the content.
        val maxBarHeight = minOf(maxBarHeightPx, size.height * 0.5f)
        values.forEachIndexed { index, raw ->
            val level = raw.coerceIn(0f, 1f).pow(exponent)
            if (level < 0.02f) return@forEachIndexed
            // Low alpha in both themes: bars over content must
            // never hide text or controls.
            val color = if (colorMode == VisualizerColorMode.AUTO_RGB) {
                Color.hsv(
                    // Symmetric hue: mirrored bars share a colour.
                    (hueShift + VisualizerBandMap.distanceFromCenter(
                        index, values.size,
                    ) * 360f / values.size) % 360f,
                    0.65f, 0.9f,
                ).copy(alpha = opacityPct.coerceIn(5, 100) / 100f)
            } else {
                baseColor.copy(
                    alpha = opacityPct.coerceIn(5, 100) / 100f,
                )
            }
            // Both styles are smooth rounded bars (Box = wider).
            val barWidth = slot * when (style) {
                VisualizerStyle.BEAM -> 0.50f
                VisualizerStyle.BOX -> 0.72f
            }
            val barHeight = (level * maxBarHeight).coerceAtLeast(3f)
            // Bass glow: the bass bars live at both far edges in
            // the symmetric mapping, so the halo pulses on both
            // sides on kick/bass hits.
            if (VisualizerBandMap.isBassEdge(index, values.size) &&
                level > 0.35f
            ) {
                drawRoundRect(
                    color = color.copy(alpha = color.alpha * 0.45f * level),
                    topLeft = Offset(index * slot, size.height - barHeight),
                    size = Size(slot, barHeight),
                    cornerRadius = CornerRadius(slot / 2, slot / 2),
                )
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(
                    index * slot + (slot - barWidth) / 2,
                    size.height - barHeight,
                ),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2, barWidth / 2),
            )
        }
    }
}
