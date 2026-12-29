package com.sahalikhon.shirabe.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.VisualizerColorMode
import com.sahalikhon.shirabe.data.VisualizerStyle
import com.sahalikhon.shirabe.player.VisualizerBus
import kotlin.math.pow

/** Shared idle levels; avoids allocating in the draw block. */
private val EMPTY_LEVELS_ZERO = FloatArray(VisualizerBus.BAR_COUNT)

/** Height (dp) of the bottom wave at 100% size. */
const val VISUALIZER_BASE_DP = 88

/**
 * Bottom FFT wave (Beam = smooth bars, Box = LED-stacked cubes), fed by
 * [VisualizerBus] from the player's own PCM — no microphone permission.
 * Style/colour/size/speed come from Settings; the master
 * [Settings.Prefs.visualizerEnabled] switch gates every surface.
 * Adapted in spirit from Hibiki's visualizer (GPL-3.0, credited in
 * README/About); Shirabe's drawing code is its own.
 */
@Composable
fun BottomVisualizer(
    prefs: Settings.Prefs,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    overlay: Boolean = true,
) {
    if (!prefs.visualizerEnabled) return
    val reservedHeightDp =
        (VISUALIZER_BASE_DP * prefs.visualizerSizePct / 100).coerceIn(24, 220)
    // Transparent overlay, zero layout height: the wave draws upward
    // over the content above it and reserves no strip, so there is
    // no visible box/card and nothing jumps on pause or seek.
    // Paused = fully faded out (bars also decay to zero in the
    // canvas); a dim frozen wave read as a glitch on the phone.
    val vizAlpha by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(260),
        label = "vizAlpha",
    )
    // State object (not delegated value): levels are read inside the
    // Canvas draw block, so 60 fps publishes redraw only the wave
    // instead of recomposing this whole subtree every frame.
    val magnitudesState = VisualizerBus.levels.collectAsState()
    LaunchedEffect(isPlaying) {
        android.util.Log.i("ShirabeViz", "visualizer playing=$isPlaying overlay=$overlay")
    }
    DisposableEffect(Unit) {
        VisualizerBus.acquireSurface()
        onDispose { VisualizerBus.releaseSurface() }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(if (overlay) 0.dp else reservedHeightDp.dp),
    ) {
        VisualizerCanvas(
            magnitudesState = magnitudesState,
            style = prefs.visualizerStyle,
            colorMode = prefs.visualizerColorMode,
            speedPct = prefs.visualizerSpeedPct,
            isPlaying = isPlaying,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(0.dp)
                .wrapContentHeight(Alignment.Bottom, unbounded = true)
                .height(reservedHeightDp.dp)
                .alpha(vizAlpha),
        )
    }
}

/** Shared canvas for in-app / preview waves. */
@Composable
fun VisualizerCanvas(
    magnitudesState: androidx.compose.runtime.State<FloatArray>,
    style: VisualizerStyle,
    colorMode: VisualizerColorMode,
    speedPct: Int,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
) {
    val baseColor = MaterialTheme.colorScheme.primary
    // Exponent depends only on the speed setting: compute once, not
    // per frame. Faster = punchier peaks.
    val exponent = remember(speedPct) {
        1.4f - (speedPct.coerceIn(50, 200) - 50) / 150f * 0.8f
    }
    val transition = rememberInfiniteTransition(label = "vizRgb")
    val hueShift by transition.animateFloat(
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
    // Per-frame interpolation toward the latest FFT levels so bars
    // glide instead of snapping between publishes.
    val displayed = remember { FloatArray(VisualizerBus.BAR_COUNT) }
    val playingNow by rememberUpdatedState(isPlaying)
    var frameTick by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameMillis { now ->
                val dt = if (last == 0L) 16f else (now - last).coerceIn(1, 50).toFloat()
                last = now
                // Paused: ignore the frozen last FFT frame and
                // decay every bar to zero, then alpha hides it.
                val target = if (playingNow) magnitudesState.value else EMPTY_LEVELS_ZERO
                val attack = 1f - kotlin.math.exp(-dt / 32f)
                val decay = 1f - kotlin.math.exp(-dt / 115f)
                for (i in displayed.indices) {
                    val t = if (i < target.size) target[i] else 0f
                    val rate = if (t > displayed[i]) attack else decay
                    displayed[i] += (t - displayed[i]) * rate
                }
                frameTick = now.toFloat()
            }
        }
    }
    Canvas(modifier) {
        frameTick // redraw every frame while visible
        val values = displayed
        val slot = size.width / values.size
        values.forEachIndexed { index, raw ->
            val level = raw.coerceIn(0f, 1f).pow(exponent)
            if (level < 0.02f) return@forEachIndexed
            val color = if (colorMode == VisualizerColorMode.AUTO_RGB) {
                Color.hsv((hueShift + index * 360f / values.size) % 360f, 0.65f, 0.9f)
            } else {
                baseColor
            }
            when (style) {
                VisualizerStyle.BEAM -> {
                    val barWidth = slot * 0.55f
                    val barHeight = (level * size.height).coerceAtLeast(3f)
                    // Bass glow: low bars get a soft halo so kick/bass
                    // hits read as a pulse, not just taller bars.
                    if (index < 8 && level > 0.35f) {
                        drawRoundRect(
                            color = color.copy(alpha = 0.20f * level),
                            topLeft = Offset(index * slot, size.height - barHeight),
                            size = Size(slot, barHeight),
                            cornerRadius = CornerRadius(slot / 2, slot / 2),
                        )
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(index * slot + (slot - barWidth) / 2, size.height - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2, barWidth / 2),
                    )
                }
                VisualizerStyle.BOX -> {
                    val cell = slot * 0.62f
                    val gap = cell * 0.35f
                    val rows = ((level * size.height) / (cell + gap)).toInt().coerceAtLeast(1)
                    for (row in 0 until rows) {
                        val y = size.height - (row + 1) * (cell + gap) + gap
                        if (y < -cell) break
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(index * slot + (slot - cell) / 2, y),
                            size = Size(cell, cell),
                            cornerRadius = CornerRadius(cell * 0.25f, cell * 0.25f),
                        )
                    }
                }
            }
        }
    }
}
