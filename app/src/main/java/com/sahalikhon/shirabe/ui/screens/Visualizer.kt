package com.sahalikhon.shirabe.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.VisualizerColorMode
import com.sahalikhon.shirabe.data.VisualizerStyle
import com.sahalikhon.shirabe.player.VisualizerBus
import kotlin.math.pow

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
fun BottomVisualizer(prefs: Settings.Prefs, modifier: Modifier = Modifier) {
    if (!prefs.visualizerEnabled) return
    val magnitudes by VisualizerBus.levels.collectAsState()
    DisposableEffect(Unit) {
        VisualizerBus.acquireSurface()
        onDispose { VisualizerBus.releaseSurface() }
    }
    val heightDp = (VISUALIZER_BASE_DP * prefs.visualizerSizePct / 100).coerceIn(24, 220)
    VisualizerCanvas(
        magnitudes = magnitudes,
        style = prefs.visualizerStyle,
        colorMode = prefs.visualizerColorMode,
        speedPct = prefs.visualizerSpeedPct,
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp),
    )
}

/** Shared canvas for in-app / preview waves. */
@Composable
fun VisualizerCanvas(
    magnitudes: FloatArray,
    style: VisualizerStyle,
    colorMode: VisualizerColorMode,
    speedPct: Int,
    modifier: Modifier = Modifier,
) {
    val baseColor = MaterialTheme.colorScheme.primary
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
    Canvas(modifier) {
        val values = if (magnitudes.isEmpty()) FloatArray(VisualizerBus.BAR_COUNT) { 0.04f }
        else magnitudes
        // Speed shapes response: faster = punchier peaks.
        val exponent = 1.4f - (speedPct.coerceIn(50, 200) - 50) / 150f * 0.8f
        val slot = size.width / values.size
        values.forEachIndexed { index, raw ->
            val level = raw.coerceIn(0f, 1f).pow(exponent).coerceAtLeast(0.03f)
            val color = if (colorMode == VisualizerColorMode.AUTO_RGB) {
                Color.hsv((hueShift + index * 360f / values.size) % 360f, 0.65f, 0.9f)
            } else {
                baseColor
            }
            when (style) {
                VisualizerStyle.BEAM -> {
                    val barWidth = slot * 0.55f
                    val barHeight = (level * size.height).coerceAtLeast(3f)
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

/**
 * Companion-theme background: Shirabe's own mascot art behind the app at
 * the chosen opacity (original character only — never Hibiki art).
 */
@Composable
fun CompanionBackground(prefs: Settings.Prefs, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        if (prefs.companionThemeUi) {
            Image(
                painter = painterResource(R.drawable.shirabe_icon),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = prefs.companionBgOpacity.coerceIn(0f, 1f),
                modifier = Modifier.fillMaxSize(),
            )
        }
        content()
    }
}
