package app.bbmplay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import app.bbmplay.Bbm
import app.bbmplay.Form
import app.bbmplay.data.LibraryData
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private enum class Reaction { Like, Unlike, Hide }

// Restores and imports replace several collections at once. Only respond to a
// single change to the current collection, never the initial library snapshot.
private fun LibraryData.reactionAfter(old: LibraryData): Reaction? {
    if (!settings.kiss || !settings.motion || playlists !== old.playlists || saved !== old.saved) return null
    return when {
        liked === old.liked && hidden.size == old.hidden.size + 1 -> Reaction.Hide
        hidden !== old.hidden -> null
        liked.size == old.liked.size + 1 -> Reaction.Like
        liked.size == old.liked.size - 1 -> Reaction.Unlike
        else -> null
    }
}

/** One short reaction at a time, drawn in a small layer above the player.
 *  No touch target or focus node, so a second press goes straight through. */
@Composable
fun ReactionOverlay(app: Bbm, modifier: Modifier = Modifier) {
    if (LocalStill.current || !LocalAwake.current || app.light) return
    val tv = LocalForm.current == Form.Tv
    var face by remember(app) { mutableStateOf<Reaction?>(null) }
    val phase = remember(app) { Animatable(0f) }
    LaunchedEffect(app, tv) {
        var old = app.library.data.value
        var flight: Job? = null
        app.library.data.collect { current ->
            val reaction = current.reactionAfter(old)
            old = current
            if (!current.settings.kiss || !current.settings.motion) {
                flight?.cancel()
                face = null
            } else if (reaction != null) {
                flight?.cancel()
                flight = launch {
                    phase.snapTo(0f)
                    face = reaction
                    phase.animateTo(1f, tween(if (tv) 650 else 960, easing = LinearEasing))
                    face = null
                }
            }
        }
    }
    val mood = face ?: return
    val happy = mood == Reaction.Like
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(if (tv) 90.dp else 110.dp).graphicsLayer {
            val t = phase.value
            val rise = (t / 0.24f).coerceIn(0f, 1f)
            val leave = ((t - 0.70f) / 0.30f).coerceIn(0f, 1f)
            val arc = sin(PI.toFloat() * t)
            alpha = (rise * 2f).coerceAtMost(1f) * (1f - leave * leave)
            val zoom = 1f - (1f - rise) * (1f - rise) + 0.10f * sin(PI.toFloat() * rise) - leave * 0.25f
            scaleX = zoom
            scaleY = zoom
            rotationZ = (if (happy) 1f else -1f) * (9f * arc - 14f * (1f - rise))
            translationX = (if (happy) 12.dp else (-12).dp).toPx() * arc
            translationY = (if (tv) 24.dp else 68.dp).toPx() * (0.40f - rise - leave * leave)
        }.drawWithCache {
            // Gloss, warm reflected light and a darker lower edge model the sphere.
            val sphere = Brush.radialGradient(
                0f to Color(0xFFFFFAD2), 0.38f to Color(0xFFFFDF64),
                0.75f to Color(0xFFFFB629), 0.94f to Color(0xFFDB7315), 1f to Color(0xFFFFB442),
                center = Offset(42f, 32f), radius = 57f
            )
            val blush = Brush.radialGradient(listOf(Color(0xFFFF6E49), Color.Transparent), Offset.Zero, 10f)
            val ink = Color(0xFF441F20)
            val heart = Path().apply {
                moveTo(0f, 7f)
                cubicTo(-17f, -4f, -6f, -12f, 0f, -6f)
                cubicTo(6f, -12f, 17f, -4f, 0f, 7f)
                close()
            }
            val ruby = Brush.verticalGradient(listOf(Color(0xFFFF668B), Color(0xFFE40744)), -8f, 6f)
            val smile = Path().apply {
                moveTo(38f, 59f)
                cubicTo(44f, 62f, 56f, 62f, 62f, 59f)
                cubicTo(58f, 74f, 42f, 74f, 38f, 59f)
                close()
            }
            val sides = floatArrayOf(-1f, 1f)
            val unit = size.minDimension / 100f
            onDrawBehind {
                withTransform({ scale(unit, unit, Offset.Zero) }) {
                    drawCircle(Color.Black.copy(0.13f), 36.5f, Offset(50f, 53f))
                    drawCircle(sphere, 36f, Offset(50f, 50f))
                    drawCircle(Color.White.copy(0.4f), 35.5f, Offset(50f, 50f), style = Stroke(1f))
                    drawArc(Color.White.copy(0.6f), 211f, 50f, false, Offset(19f, 19f), Size(62f, 62f), style = Stroke(3f, cap = StrokeCap.Round))
                    for (side in sides) {
                        withTransform({ translate(50f + side * 21f, 56f) }) {
                            drawCircle(blush, 10f, Offset.Zero, alpha = if (happy) 0.75f else 0.42f)
                        }
                        withTransform({ translate(50f + side * 13f, 45f) }) {
                            if (happy) {
                                drawPath(heart, ruby)
                                drawCircle(Color.White.copy(0.77f), 1.5f, Offset(-5f, -4f))
                            } else {
                                drawLine(ink, Offset(-side * 4f, -9f), Offset(side * 4f, -5f), 2.6f, StrokeCap.Round)
                                drawOval(ink, Offset(-3.5f, -3f), Size(7f, 10f))
                                drawCircle(Color.White, 1.45f, Offset(-1f, 0f))
                            }
                        }
                    }
                    if (happy) {
                        drawPath(smile, ink)
                        drawArc(Color(0xFFFF7390), 213f, 114f, false, Offset(44f, 66f), Size(12f, 7f), style = Stroke(2.6f, cap = StrokeCap.Round))
                    } else {
                        drawArc(ink, 205f, 130f, false, Offset(41f, 61f), Size(18f, 15f), style = Stroke(3.2f, cap = StrokeCap.Round))
                        if (mood == Reaction.Hide) {
                            val y = 51f + phase.value * 12f
                            drawOval(Color(0xFF58BBFF), Offset(62f, y), Size(6f, 9f))
                            drawCircle(Color.White, 1f, Offset(64f, y + 3f))
                        }
                    }
                }
            }
        })
    }
}
