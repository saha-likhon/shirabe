package com.sahalikhon.shirabe.features

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Item 26: animated equalizer-bars indicator for the currently
 * playing song in lists. Three olive-lime (theme primary) bars bounce
 * at different rates while playing; when the current song is paused
 * the bars sit still at low height in a muted tint, so "this is the
 * current song" stays visible without pretending it is playing.
 *
 * The infinite transition only exists in the playing branch, so a
 * paused indicator costs no frames. Pure Compose, API 24 safe.
 */
@Composable
fun PlayingIndicator(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val barColor = if (isPlaying) color else color.copy(alpha = 0.55f)
    Row(
        modifier
            .height(16.dp)
            .semantics {
                contentDescription = if (isPlaying) "Now playing" else "Paused"
            },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (isPlaying) {
            AnimatedBars(barColor)
        } else {
            // Still bars: current song, but not playing right now.
            listOf(0.35f, 0.55f, 0.4f).forEach { fraction ->
                IndicatorBar(fraction, barColor)
            }
        }
    }
}

@Composable
private fun AnimatedBars(color: Color) {
    val transition = rememberInfiniteTransition(label = "playing-indicator")
    val first by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 480
                0.3f at 0
                1f at 160
                0.45f at 320
                0.3f at 480
            },
            repeatMode = RepeatMode.Restart,
        ),
        label = "bar-1",
    )
    val second by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 640
                0.55f at 0
                0.3f at 200
                1f at 420
                0.55f at 640
            },
            repeatMode = RepeatMode.Restart,
        ),
        label = "bar-2",
    )
    val third by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 560
                0.4f at 0
                0.85f at 180
                0.35f at 380
                0.4f at 560
            },
            repeatMode = RepeatMode.Restart,
        ),
        label = "bar-3",
    )
    IndicatorBar(first, color)
    IndicatorBar(second, color)
    IndicatorBar(third, color)
}

@Composable
private fun IndicatorBar(heightFraction: Float, color: Color) {
    Box(
        Modifier
            .width(3.dp)
            .height((16f * heightFraction.coerceIn(0.15f, 1f)).dp)
            .clip(RoundedCornerShape(2.dp))
            .background(color),
    )
}
