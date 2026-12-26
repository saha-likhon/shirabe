package app.bbmplay.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import app.bbmplay.*
import kotlinx.coroutines.*
import java.time.LocalTime
import kotlin.math.*

/** The part of the day by the device's own clock, which needs no network. It changes by itself while the page is open. */
enum class Daytime(val words: String) { Morning("Good morning"), Afternoon("Good afternoon"), Evening("Good evening"), Night("Good night");
    companion object { fun at(hour: Int) = when (hour) { in 5..11 -> Morning; in 12..16 -> Afternoon; in 17..20 -> Evening; else -> Night } } }
@Composable fun daytime(): Daytime { if (LocalStill.current) return Daytime.Evening; val t = remember { mutableStateOf(Daytime.at(LocalTime.now().hour)) }; LaunchedEffect(Unit) { while (true) { t.value = Daytime.at(LocalTime.now().hour); delay(15_000) } }; return t.value }

/** Where the face looks, and what it does. All of it moves on springs. */
private class Mien(open: Float = 0f) { val yaw = Animatable(0f); val pitch = Animatable(0f); val roll = Animatable(0f); val open = Animatable(open); val tongue = Animatable(0f); val joy = Animatable(0f); val lid = Animatable(0f); val wink = Animatable(0f); val wide = Animatable(1f) }

/** A round little face. It blinks and looks about now and then, follows a finger or the mouse, and laughs with its tongue out when touched. */
@Composable fun Smiley(size: Dp, modifier: Modifier = Modifier, sleepy: Boolean = false, pose: Float? = null) { val app = LocalApp.current; val still = LocalStill.current; val tv = LocalForm.current == Form.Tv; val m = remember { Mien() }; val sc = rememberCoroutineScope(); var turn by remember { mutableIntStateOf(0) }; var act by remember { mutableStateOf<Job?>(null) }
    // On a television the page's first button gets the remote, not the face; from there it is one step up.
    val spot = LocalSpot.current
    suspend fun look(x: Float, y: Float) = coroutineScope { launch { m.yaw.animateTo(x, spring(0.55f, 130f)) }; launch { m.pitch.animateTo(y, spring(0.55f, 130f)) } }
    fun laugh() { app.platform.tick(); val n = turn++; act?.cancel(); act = sc.launch { val side = if (n % 2 == 0) 1f else -1f
        launch { m.wide.snapTo(0.9f); m.wide.animateTo(1f, spring(0.28f, 420f)) }; launch { m.joy.animateTo(1f, spring(0.7f, 500f)) }; launch { m.open.animateTo(1f, spring(0.5f, 420f)) }; launch { m.roll.animateTo(9f * side, spring(0.4f, 160f)) }; launch { look(0.20f * side, -0.05f) }
        if (n % 3 == 1) launch { m.wink.animateTo(1f, spring(0.7f, 500f)) }
        delay(90); launch { m.tongue.animateTo(1f, spring(0.42f, 260f)) }; delay(420); repeat(2) { m.roll.animateTo(-6f * side, spring(0.5f, 220f)); m.roll.animateTo(6f * side, spring(0.5f, 220f)) }; delay(500)
        launch { m.tongue.animateTo(0f, spring(1f, 300f)) }; launch { m.wink.animateTo(0f, tween(180)) }; delay(120); launch { m.roll.animateTo(0f, spring(0.5f, 120f)) }; launch { look(0f, 0f) }; launch { m.joy.animateTo(0f, tween(260)) }; m.open.animateTo(0f, spring(0.8f, 160f)) } }
    if (pose != null) LaunchedEffect(pose) { m.open.snapTo(pose); m.tongue.snapTo(pose); m.joy.snapTo(pose); m.roll.snapTo(8f * pose); m.yaw.snapTo(0.18f * pose) }
    if (!still) { LaunchedEffect(sleepy) { m.lid.animateTo(if (sleepy) 0.42f else 0f, tween(600)) }
        // A greeting when the page opens, then a blink every few seconds.
        LaunchedEffect(Unit) { delay(700); if (act?.isActive != true) { m.joy.animateTo(1f, tween(160)); delay(600); m.joy.animateTo(0f, tween(260)) }
            while (true) { delay((3200L..7200L).random()); if (act?.isActive == true) continue; val rest = if (sleepy) 0.42f else 0f; m.lid.animateTo(1f, tween(70)); m.lid.animateTo(rest, tween(130)); if ((0..2).random() == 0) { look((-22..22).random() / 100f, (-10..12).random() / 100f); delay(900); if (act?.isActive != true) look(0f, 0f) } } } }
    val watch = if (tv || still) Modifier else Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); val c = e.changes.firstOrNull() ?: continue; val away = e.type == PointerEventType.Exit || e.type == PointerEventType.Release; val x = if (away) 0f else ((c.position.x / this.size.width - 0.5f) * 0.7f).coerceIn(-0.4f, 0.4f); val y = if (away) 0f else ((c.position.y / this.size.height - 0.5f) * 0.6f).coerceIn(-0.35f, 0.35f); if (act?.isActive != true) sc.launch { look(x, y) } } } }
    Canvas(modifier.size(size).then(if (tv) Modifier.focusProperties { canFocus = spot?.value != null } else Modifier).then(watch).tap(CircleShape, sink = 0.92f, grow = 1.08f, label = "Laugh") { laugh() }.semantics { contentDescription = "Smile" }) { face(m) } }

private fun DrawScope.face(m: Mien) { val r = size.minDimension * 0.445f; val c = Offset(size.width / 2, size.height * 0.485f); val yaw = m.yaw.value; val pitch = m.pitch.value; val open = m.open.value.coerceIn(0f, 1.15f); val joy = m.joy.value.coerceIn(0f, 1f)
    // The shadow it throws.
    drawOval(Brush.radialGradient(listOf(Color.Black.copy(0.30f), Color.Transparent), Offset(c.x, c.y + r * 0.98f), r * 0.85f), Offset(c.x - r * 0.85f, c.y + r * 0.80f), Size(r * 1.7f, r * 0.36f))
    withTransform({ scale(2f - m.wide.value, m.wide.value, Offset(c.x, c.y + r)); rotate(m.roll.value, Offset(c.x, c.y + r * 0.5f)) }) {
        // The ball: light from above on the left, warm shade below, a glow along the lower rim.
        drawCircle(Brush.radialGradient(0f to Color(0xFFFFF6B8), 0.32f to Color(0xFFFFDF4F), 0.68f to Color(0xFFFFBF1F), 0.90f to Color(0xFFF08A0C), 1f to Color(0xFFCF6506), center = Offset(c.x - r * 0.30f, c.y - r * 0.42f), radius = r * 1.52f), r, c)
        drawCircle(Brush.radialGradient(0.80f to Color.Transparent, 1f to Color(0xFFFFE9A0).copy(0.65f), center = Offset(c.x - r * 0.10f, c.y - r * 0.16f), radius = r * 1.17f), r, c)
        // A place on the ball, turned with the head.
        fun at(u: Float, v: Float) = Offset(c.x + r * sin(u + yaw) * cos(v + pitch), c.y + r * sin(v + pitch))
        // Cheeks.
        clipPath(Path().apply { addOval(Rect(c, r)) }) { for (s in listOf(-1f, 1f)) { val o = at(s * 0.74f, 0.20f); val w = r * (0.24f + 0.05f * joy) * cos(s * 0.74f + yaw).coerceIn(0.35f, 1f) / 0.74f; drawCircle(Brush.radialGradient(listOf(Color(0xFFFF5A3C).copy(0.30f + 0.28f * joy), Color.Transparent), o, w), w, o) } }
        // Eyes: glossy, closing to a curve when it blinks, to a merry arch when it laughs.
        val ink = Color(0xFF3A1B08)
        for (s in listOf(-1f, 1f)) { val o = at(s * 0.37f, -0.20f - 0.03f * joy); val squeeze = cos(s * 0.37f + yaw) / 0.93f; val w = r * 0.125f * squeeze; val h = r * 0.205f; val merry = max(joy, if (s > 0) m.wink.value else 0f); val shut = max(m.lid.value, merry).coerceIn(0f, 1f)
            if (shut < 0.80f) { val k = 1f - shut * 0.92f; drawOval(Brush.verticalGradient(listOf(Color(0xFF1C0B02), Color(0xFF6B3713)), o.y - h, o.y + h), Offset(o.x - w, o.y - h * k), Size(w * 2, h * 2 * k)); drawCircle(Color.White.copy(0.95f), w * 0.40f * k, Offset(o.x - w * 0.28f, o.y - h * 0.42f * k)); drawCircle(Color.White.copy(0.45f), w * 0.20f * k, Offset(o.x + w * 0.30f, o.y + h * 0.40f * k)) }
            else { val rise = if (merry >= m.lid.value) -h * 1.15f else h * 0.45f; drawPath(Path().apply { moveTo(o.x - w * 1.45f, o.y + (if (rise < 0) h * 0.30f else 0f)); quadraticTo(o.x, o.y + rise, o.x + w * 1.45f, o.y + (if (rise < 0) h * 0.30f else 0f)) }, ink, style = Stroke(r * 0.085f, cap = StrokeCap.Round)) } }
        // The mouth, from a quiet smile to a laugh.
        val a = at(-0.47f - 0.05f * open, 0.17f); val b = at(0.47f + 0.05f * open, 0.17f); val up = at(0f, 0.62f - 0.34f * open); val low = at(0f, 0.62f + 0.72f * open)
        val lips = Path().apply { moveTo(a.x, a.y); quadraticTo(up.x, up.y, b.x, b.y); if (open > 0.02f) { cubicTo(b.x - (b.x - low.x) * 0.10f, low.y * 0.80f + b.y * 0.20f, a.x + (low.x - a.x) * 0.10f, low.y * 0.80f + a.y * 0.20f, a.x, a.y); close() } }
        val mid = (up.y + (a.y + b.y) / 2) / 2; val foot = (low.y - a.y) * 0.62f + a.y
        if (open > 0.02f) { drawPath(lips, Brush.verticalGradient(listOf(Color(0xFF4A0A0A), Color(0xFF8E1B16)), a.y, foot)); clipPath(lips) { drawPath(Path().apply { moveTo(a.x, a.y); quadraticTo(up.x, up.y, b.x, b.y); lineTo(b.x, b.y + r * 0.10f); quadraticTo(up.x, up.y + r * 0.24f, a.x, a.y + r * 0.10f); close() }, Brush.verticalGradient(listOf(Color.White, Color(0xFFE9E4DC)), mid - r * 0.1f, mid + r * 0.14f)); drawOval(Color(0xFFF0607A), Offset(low.x - r * 0.27f, foot - r * 0.20f), Size(r * 0.54f, r * 0.42f)) } }
        drawPath(lips, ink, style = Stroke(r * (0.080f - 0.045f * open.coerceAtMost(1f)), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // The tongue rolls out over the lower lip.
        val t = m.tongue.value.coerceIn(0f, 1.2f); if (t > 0.03f && open > 0.3f) { val w = r * 0.235f; val top = foot - r * 0.20f; val end = foot + r * 0.42f * t; val z = low.x + r * 0.05f * t; val p = Path().apply { moveTo(low.x - w * 0.92f, top + r * 0.06f); quadraticTo(low.x, top - r * 0.08f, low.x + w * 0.92f, top + r * 0.06f); cubicTo(z + w * 1.10f, (top + end) / 2, z + w * 1.10f, end, z, end); cubicTo(z - w * 1.10f, end, z - w * 1.10f, (top + end) / 2, low.x - w * 0.92f, top + r * 0.06f); close() }
            translate(0f, r * 0.05f) { drawPath(p, Color(0xFF7A2A00).copy(0.28f)) }; drawPath(p, Brush.verticalGradient(listOf(Color(0xFFD63A56), Color(0xFFFF6F8B), Color(0xFFFF93A6)), top, end)); drawLine(Color(0xFFC2304C).copy(0.75f), Offset(low.x, top + r * 0.06f), Offset(z, end - r * 0.17f * t), r * 0.035f, StrokeCap.Round); drawOval(Color.White.copy(0.45f), Offset(z - w * 0.62f, end - r * 0.19f), Size(w * 0.42f, r * 0.09f)) }
        // The gloss on top.
        val g = Offset(c.x - r * (0.34f + 0.10f * yaw), c.y - r * (0.66f + 0.06f * pitch)); rotate(-24f, g) { drawOval(Brush.verticalGradient(listOf(Color.White.copy(0.88f), Color.White.copy(0.05f)), g.y - r * 0.16f, g.y + r * 0.17f), Offset(g.x - r * 0.33f, g.y - r * 0.15f), Size(r * 0.66f, r * 0.31f)) } } }
