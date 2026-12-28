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
fun ReactionOverlay(app: Bbm, modifier: Modifier = Modifier, compact: Boolean = false) {
    if (LocalStill.current || !LocalAwake.current) return
    val light = app.light
    if (light && app.platform.form != Form.Desk) return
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
                    phase.animateTo(1f, tween(if (light || tv || compact) 900 else 1240, easing = LinearEasing))
                    face = null
                }
            }
        }
    }
    val mood = face ?: return
    val happy = mood == Reaction.Like
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(if (compact) 76.dp else if (light || tv) 135.dp else 165.dp).graphicsLayer {
            val t = phase.value
            val rise = (t / 0.24f).coerceIn(0f, 1f)
            val leave = ((t - 0.70f) / 0.30f).coerceIn(0f, 1f)
            val arc = sin(PI.toFloat() * t)
            alpha = (rise * 2f).coerceAtMost(1f) * (1f - leave * leave)
            val zoom = 1f - (1f - rise) * (1f - rise) + 0.19f * sin(PI.toFloat() * rise) - leave * 0.25f
            scaleX = zoom
            scaleY = zoom
            rotationZ = (if (happy) 1f else -1f) * (9f * arc - 14f * (1f - rise))
            translationX = (if (happy) 12.dp else (-12).dp).toPx() * arc
            translationY = (if (compact) 5.dp else if (tv) 24.dp else 68.dp).toPx() * (0.40f - rise - leave * leave)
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
            val lip = Path().apply {
                moveTo(47f, 58f)
                cubicTo(55f, 58f, 56f, 62f, 50f, 63f)
                cubicTo(56f, 64f, 55f, 68f, 47f, 68f)
            }
            val wink = Path().apply {
                moveTo(-6f, 2f)
                cubicTo(-3f, -3f, 3f, -3f, 6f, 2f)
            }
            val tear = Path().apply {
                moveTo(0f, -7f)
                cubicTo(-2f, -3f, -5f, 0f, -5f, 3f)
                cubicTo(-5f, 9f, 5f, 9f, 5f, 3f)
                cubicTo(5f, 0f, 2f, -3f, 0f, -7f)
            }
            val water = Brush.verticalGradient(listOf(Color(0xFFB6EFFF), Color(0xFF2088E3)), -6f, 7f)
            val rounded = Stroke(3.2f, cap = StrokeCap.Round)
            val unit = size.minDimension / 150f
            onDrawBehind {
                val t = phase.value
                val kiss = ((t - 0.24f) * 12f).coerceIn(0f, 1f) *
                    ((0.72f - t) * 10f).coerceIn(0f, 1f)
                withTransform({ translate(25f * unit, 25f * unit); scale(unit, unit, Offset.Zero) }) {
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
                                val shut = if (side > 0f) kiss else 0f
                                if (shut < 1f) withTransform({ scale(1f, 1f - shut, Offset.Zero) }) {
                                    drawPath(heart, ruby)
                                    drawCircle(Color.White.copy(0.77f), 1.5f, Offset(-5f, -4f))
                                }
                                if (shut > 0f) drawPath(wink, ink, alpha = shut, style = rounded)
                            } else {
                                drawLine(ink, Offset(-side * 4f, -9f), Offset(side * 4f, -5f), 2.6f, StrokeCap.Round)
                                drawOval(ink, Offset(-3.5f, -3f), Size(7f, 10f))
                                drawCircle(Color.White, 1.45f, Offset(-1f, 0f))
                            }
                        }
                    }
                    if (happy) {
                        if (kiss < 1f) {
                            drawPath(smile, ink, alpha = 1f - kiss)
                            drawArc(Color(0xFFFF7390), 213f, 114f, false, Offset(44f, 66f), Size(12f, 7f), alpha = 1f - kiss, style = rounded)
                        }
                        if (kiss > 0f) drawPath(lip, ink, alpha = kiss, style = rounded)
                        // Release the heart from the lips, then drift up beyond the cheek.
                        val fly = ((t - 0.35f) / 0.58f).coerceIn(0f, 1f)
                        if (fly > 0f && fly < 1f) {
                            val bloom = sin(PI.toFloat() * fly)
                            val z = (fly * 7f).coerceAtMost(1f) * (1.1f + 0.65f * bloom)
                            val opacity = ((1f - fly) * 5f).coerceIn(0f, 1f)
                            withTransform({
                                translate(55f + 49f * fly + 8f * bloom, 63f - 58f * fly * fly)
                                rotate(-22f * bloom, Offset.Zero)
                                scale(z, z, Offset.Zero)
                            }) {
                                drawPath(heart, ruby, alpha = opacity)
                                drawCircle(Color.White, 1.5f, Offset(-5f, -4f), alpha = opacity * 0.76f)
                            }
                        }
                    } else {
                        drawArc(ink, 205f, 130f, false, Offset(41f, 61f), Size(18f, 15f), style = rounded)
                        if (mood == Reaction.Hide) {
                            // Stagger droplets without individual timers or new paths per frame.
                            for (side in sides) for (i in 0 until (if (tv) 1 else 2)) {
                                val fall = (t - 0.15f - i * 0.26f - side * 0.045f) / 0.48f
                                if (fall <= 0f || fall >= 1f) continue
                                val z = sin(PI.toFloat() * fall) * (if (i == 0) 1.15f else 0.78f)
                                withTransform({
                                    translate(50f + side * (14f + 24f * fall), 52f + 49f * fall * fall)
                                    rotate(-side * (30f - 20f * fall), Offset.Zero)
                                    scale(z, z, Offset.Zero)
                                }) {
                                    drawPath(tear, water)
                                    drawCircle(Color.White, 1.4f, Offset(-1.4f, 1f))
                                }
                            }
                        }
                    }
                }
            }
        })
    }
}
