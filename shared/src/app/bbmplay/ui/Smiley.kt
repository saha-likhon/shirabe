package app.bbmplay.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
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
private class Mien(open: Float = 0f) { val yaw = Animatable(0f); val pitch = Animatable(0f); val roll = Animatable(0f); val open = Animatable(open); val tongue = Animatable(0f); val joy = Animatable(0f); val lid = Animatable(0f); val wink = Animatable(0f); val wide = Animatable(1f); val beam = Animatable(0f); val wag = Animatable(0f); val hop = Animatable(0f); val kiss = Animatable(0f) }

/** A round little face. It blinks and looks about now and then, follows a finger or the mouse, and changes its mood with each touch. [pose]: 0 quiet, 1 tongue, 2 smile, and anything between for pictures. */
@Composable fun Smiley(size: Dp, modifier: Modifier = Modifier, sleepy: Boolean = false, pose: Float? = null) { val app = LocalApp.current; val still = LocalStill.current; val tv = LocalForm.current == Form.Tv; val m = remember { Mien() }; val sc = rememberCoroutineScope(); var turn by remember { mutableIntStateOf(0) }; var act by remember { mutableStateOf<Job?>(null) }
    // On a television the page's first button gets the remote, not the face; from there it is one step up.
    val spot = LocalSpot.current
    suspend fun look(x: Float, y: Float) = coroutineScope { launch { m.yaw.animateTo(x, spring(0.55f, 130f)) }; launch { m.pitch.animateTo(y, spring(0.55f, 130f)) } }
    // Three touches make a round: the tongue comes out and stays, then a beaming smile, then the face as it always is. A new touch takes over from wherever the last movement was.
    var mood by rememberSaveable { mutableIntStateOf(0) }; val names = listOf("Quiet face", "Tongue out", "Big smile")
    fun touch() { mood = (mood + 1) % 3; app.platform.tick(); val side = if (turn++ % 2 == 0) 1f else -1f; act?.cancel(); act = sc.launch { coroutineScope {
        // The ball gives under the finger and springs back.
        launch { m.wide.animateTo(if (mood == 1) 0.86f else 0.91f, tween(70)); m.wide.animateTo(1f, spring(0.26f, 380f)) }
        when (mood) {
            1 -> { launch { m.beam.animateTo(0f, tween(160)) }; launch { m.joy.animateTo(0.55f, spring(0.7f, 420f)) }; launch { m.open.animateTo(0.92f, spring(0.48f, 380f)) }; launch { look(0.22f * side, -0.06f) }; launch { m.wink.animateTo(1f, spring(0.7f, 420f)) }
                launch { delay(80); m.tongue.animateTo(1.12f, spring(0.40f, 240f)); m.tongue.animateTo(1f, spring(0.5f, 160f)) }; launch { delay(80); m.wag.animateTo(0.9f * side, spring(0.4f, 200f)); repeat(2) { m.wag.animateTo(-0.7f * side, spring(0.55f, 190f)); m.wag.animateTo(0.7f * side, spring(0.55f, 190f)) }; m.wag.animateTo(0.25f * side, spring(0.4f, 110f)) }
                m.roll.animateTo(12f * side, spring(0.35f, 170f)); m.roll.animateTo(7f * side, spring(0.5f, 90f)) }
            2 -> { launch { m.tongue.animateTo(0f, spring(1f, 420f)) }; launch { m.wag.animateTo(0f, tween(160)) }; launch { m.wink.animateTo(0f, tween(150)) }; launch { delay(70); m.beam.animateTo(1f, spring(0.42f, 260f)) }; launch { m.joy.animateTo(1f, spring(0.6f, 420f)) }; launch { delay(60); m.open.animateTo(0.60f, spring(0.45f, 300f)) }; launch { look(0f, -0.10f); look(0f, 0f) }
                launch { m.hop.animateTo(1f, tween(170, easing = FastOutSlowInEasing)); m.hop.animateTo(0f, spring(0.38f, 340f)) }; m.roll.animateTo(-5f * side, spring(0.5f, 200f)); m.roll.animateTo(0f, spring(0.35f, 130f)) }
            else -> { launch { m.tongue.animateTo(0f, spring(1f, 400f)) }; launch { m.wag.animateTo(0f, tween(160)) }; launch { m.wink.animateTo(0f, tween(180)) }; launch { m.beam.animateTo(0f, spring(1f, 260f)) }; launch { m.joy.animateTo(0f, tween(300)) }; launch { m.open.animateTo(0f, spring(0.85f, 200f)) }; launch { look(0f, 0f) }; launch { m.lid.animateTo(1f, tween(90)); m.lid.animateTo(if (sleepy) 0.42f else 0f, tween(200)) }; m.roll.animateTo(0f, spring(0.45f, 130f)) } } } } }
    // Back on this page, the face is as it was left.
    LaunchedEffect(Unit) { if (mood > 0 && pose == null) { m.open.snapTo(if (mood == 1) 0.92f else 0.60f); m.tongue.snapTo(if (mood == 1) 1f else 0f); m.wink.snapTo(if (mood == 1) 1f else 0f); m.joy.snapTo(if (mood == 1) 0.55f else 1f); m.beam.snapTo(if (mood == 2) 1f else 0f); m.roll.snapTo(if (mood == 1) 7f else 0f) } }
    if (pose != null) LaunchedEffect(pose) { val g = pose.coerceAtMost(1f); val s = (pose - 1f).coerceIn(0f, 1f); m.open.snapTo(0.92f * g - 0.32f * s); m.tongue.snapTo(g * (1 - s)); m.wink.snapTo(g * (1 - s)); m.joy.snapTo(0.55f * g + 0.45f * s); m.beam.snapTo(s); m.roll.snapTo(7f * g * (1 - s)); m.yaw.snapTo(0.2f * g * (1 - s)) }
    if (!still) { LaunchedEffect(sleepy) { m.lid.animateTo(if (sleepy) 0.42f else 0f, tween(600)) }
        // A greeting when the page opens, then a blink every few seconds.
        LaunchedEffect(Unit) { delay(700); if (mood == 0 && act?.isActive != true) { m.joy.animateTo(1f, tween(160)); delay(600); if (mood == 0) m.joy.animateTo(0f, tween(260)) }
            while (true) { delay((3200L..7200L).random()); if (act?.isActive == true) continue; val rest = if (sleepy) 0.42f else 0f; m.lid.animateTo(1f, tween(70)); m.lid.animateTo(rest, tween(130)); if ((0..2).random() == 0) { look((-22..22).random() / 100f, (-10..12).random() / 100f); delay(900); if (act?.isActive != true) look(0f, 0f) } } } }
    val watch = if (tv || still) Modifier else Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); val c = e.changes.firstOrNull() ?: continue; val away = e.type == PointerEventType.Exit || e.type == PointerEventType.Release; val x = if (away) 0f else ((c.position.x / this.size.width - 0.5f) * 0.7f).coerceIn(-0.4f, 0.4f); val y = if (away) 0f else ((c.position.y / this.size.height - 0.5f) * 0.6f).coerceIn(-0.35f, 0.35f); if (act?.isActive != true) sc.launch { look(x, y) } } } }
    Canvas(modifier.size(size).then(if (tv) Modifier.focusProperties { canFocus = spot?.value != null } else Modifier).then(watch).tap(CircleShape, sink = 0.92f, grow = 1.08f, label = "Change the face") { touch() }.semantics { contentDescription = "Smiley"; stateDescription = names[mood] }) { face(m) } }

private fun DrawScope.face(m: Mien) { val r = size.minDimension * 0.445f; val c = Offset(size.width / 2, size.height * 0.485f); val yaw = m.yaw.value; val pitch = m.pitch.value; val open = m.open.value.coerceIn(0f, 1.15f); val joy = m.joy.value.coerceIn(0f, 1f); val beam = m.beam.value.coerceIn(0f, 1.1f); val kiss = m.kiss.value.coerceIn(0f, 1.2f)
    // The shadow it throws.
    drawOval(Brush.radialGradient(listOf(Color.Black.copy(0.30f), Color.Transparent), Offset(c.x, c.y + r * 0.98f), r * 0.85f), Offset(c.x - r * 0.85f, c.y + r * 0.80f), Size(r * 1.7f, r * 0.36f))
    withTransform({ scale(2f - m.wide.value, m.wide.value, Offset(c.x, c.y + r)); rotate(m.roll.value, Offset(c.x, c.y + r * 0.5f)); translate(0f, -r * 0.13f * m.hop.value) }) {
        // The ball: light from above on the left, warm shade below, a glow along the lower rim.
        drawCircle(Brush.radialGradient(0f to Color(0xFFFFF6B8), 0.32f to Color(0xFFFFDF4F), 0.68f to Color(0xFFFFBF1F), 0.90f to Color(0xFFF08A0C), 1f to Color(0xFFCF6506), center = Offset(c.x - r * 0.30f, c.y - r * 0.42f), radius = r * 1.52f), r, c)
        drawCircle(Brush.radialGradient(0.80f to Color.Transparent, 1f to Color(0xFFFFE9A0).copy(0.65f), center = Offset(c.x - r * 0.10f, c.y - r * 0.16f), radius = r * 1.17f), r, c)
        // A place on the ball, turned with the head.
        fun at(u: Float, v: Float) = Offset(c.x + r * sin(u + yaw) * cos(v + pitch), c.y + r * sin(v + pitch))
        // Cheeks.
        clipPath(Path().apply { addOval(Rect(c, r)) }) { for (s in listOf(-1f, 1f)) { val o = at(s * 0.74f, 0.20f); val w = r * (0.24f + 0.05f * joy) * cos(s * 0.74f + yaw).coerceIn(0.35f, 1f) / 0.74f; drawCircle(Brush.radialGradient(listOf(Color(0xFFFF5A3C).copy(0.30f + 0.28f * joy), Color.Transparent), o, w), w, o) } }
        // Eyes: glossy, closing to a curve when it blinks, to a merry arch when it laughs.
        val ink = Color(0xFF3A1B08)
        for (s in listOf(-1f, 1f)) { val o = at(s * 0.37f, -0.20f - 0.03f * joy); val squeeze = cos(s * 0.37f + yaw) / 0.93f; val w = r * 0.125f * squeeze; val h = r * 0.205f; val merry = max(if (joy > 0.6f) (joy - 0.6f) * 2.5f else 0f, if (s > 0) m.wink.value else 0f); val shut = max(m.lid.value, merry).coerceIn(0f, 1f)
            if (shut < 0.80f) { val k = 1f - shut * 0.92f; drawOval(Brush.verticalGradient(listOf(Color(0xFF1C0B02), Color(0xFF6B3713)), o.y - h, o.y + h), Offset(o.x - w, o.y - h * k), Size(w * 2, h * 2 * k)); drawCircle(Color.White.copy(0.95f), w * 0.40f * k, Offset(o.x - w * 0.28f, o.y - h * 0.42f * k)); drawCircle(Color.White.copy(0.45f), w * 0.20f * k, Offset(o.x + w * 0.30f, o.y + h * 0.40f * k)) }
            else { val rise = if (merry >= m.lid.value) -h * 1.15f else h * 0.45f; drawPath(Path().apply { moveTo(o.x - w * 1.45f, o.y + (if (rise < 0) h * 0.30f else 0f)); quadraticTo(o.x, o.y + rise, o.x + w * 1.45f, o.y + (if (rise < 0) h * 0.30f else 0f)) }, ink, style = Stroke(r * 0.085f, cap = StrokeCap.Round)) } }
        // Lips drawn together for a kiss.
        if (kiss > 0.05f) { val o = at(0f, 0.40f); val z = r * (0.08f + 0.095f * kiss); val red = Brush.verticalGradient(listOf(Color(0xFFFF6B86), Color(0xFFD21F45)), o.y - z * 1.3f, o.y + z * 1.3f)
            drawOval(Color(0xFF7A2A00).copy(0.25f * kiss.coerceAtMost(1f)), Offset(o.x - z * 0.95f, o.y - z * 1.05f), Size(z * 2f, z * 2.6f))
            drawPath(Path().apply { moveTo(o.x - z * 0.55f, o.y); cubicTo(o.x - z * 0.9f, o.y - z * 1.35f, o.x - z * 0.05f, o.y - z * 1.45f, o.x + z * 0.05f, o.y - z * 0.85f); cubicTo(o.x + z * 0.35f, o.y - z * 1.40f, o.x + z * 1.15f, o.y - z * 1.05f, o.x + z * 0.62f, o.y); cubicTo(o.x + z * 1.05f, o.y + z * 1.05f, o.x + z * 0.35f, o.y + z * 1.35f, o.x, o.y + z * 1.25f); cubicTo(o.x - z * 0.7f, o.y + z * 1.25f, o.x - z * 0.95f, o.y + z * 0.75f, o.x - z * 0.55f, o.y); close() }, red)
            drawOval(Color(0xFF6E0E22), Offset(o.x - z * 0.30f, o.y - z * 0.20f), Size(z * 0.62f, z * 0.40f)); drawOval(Color.White.copy(0.55f), Offset(o.x - z * 0.42f, o.y - z * 0.92f), Size(z * 0.42f, z * 0.24f)) }
        // The mouth, from a quiet smile to a laugh.
        val a = at(-0.47f - 0.05f * open - 0.13f * beam, 0.17f - 0.05f * beam); val b = at(0.47f + 0.05f * open + 0.13f * beam, 0.17f - 0.05f * beam); val up = at(0f, 0.62f - 0.34f * open - 0.05f * beam); val low = at(0f, 0.62f + 0.72f * open + 0.08f * beam); val foot = (low.y - a.y) * 0.62f + a.y
        if (kiss < 0.5f) {
        val lips = Path().apply { moveTo(a.x, a.y); quadraticTo(up.x, up.y, b.x, b.y); if (open > 0.02f) { cubicTo(b.x - (b.x - low.x) * 0.10f, low.y * 0.80f + b.y * 0.20f, a.x + (low.x - a.x) * 0.10f, low.y * 0.80f + a.y * 0.20f, a.x, a.y); close() } }
        val mid = (up.y + (a.y + b.y) / 2) / 2
        if (open > 0.02f) { drawPath(lips, Brush.verticalGradient(listOf(Color(0xFF4A0A0A), Color(0xFF8E1B16)), a.y, foot)); clipPath(lips) { drawPath(Path().apply { moveTo(a.x, a.y); quadraticTo(up.x, up.y, b.x, b.y); lineTo(b.x, b.y + r * 0.10f); quadraticTo(up.x, up.y + r * 0.24f, a.x, a.y + r * 0.10f); close() }, Brush.verticalGradient(listOf(Color.White, Color(0xFFE9E4DC)), mid - r * 0.1f, mid + r * 0.14f)); drawOval(Color(0xFFF0607A), Offset(low.x - r * 0.27f, foot - r * 0.20f), Size(r * 0.54f, r * 0.42f)) } }
        drawPath(lips, ink, style = Stroke(r * (0.080f - 0.045f * open.coerceAtMost(1f)), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (beam > 0.02f) for (k in listOf(a to -1f, b to 1f)) { val o = k.first; val s = k.second; drawPath(Path().apply { moveTo(o.x - s * r * 0.02f, o.y - r * 0.085f); quadraticTo(o.x + s * r * 0.085f, o.y, o.x + s * r * 0.01f, o.y + r * 0.075f) }, ink.copy(0.75f * beam.coerceAtMost(1f)), style = Stroke(r * 0.042f, cap = StrokeCap.Round)) }
        }
        // The tongue rolls out over the lower lip.
        val t = m.tongue.value.coerceIn(0f, 1.2f); if (t > 0.03f && open > 0.3f) { val w = r * 0.235f; val top = foot - r * 0.20f; val end = foot + r * 0.42f * t; val z = low.x + r * (0.05f + 0.17f * m.wag.value) * t; val p = Path().apply { moveTo(low.x - w * 0.92f, top + r * 0.06f); quadraticTo(low.x, top - r * 0.08f, low.x + w * 0.92f, top + r * 0.06f); cubicTo(z + w * 1.10f, (top + end) / 2, z + w * 1.10f, end, z, end); cubicTo(z - w * 1.10f, end, z - w * 1.10f, (top + end) / 2, low.x - w * 0.92f, top + r * 0.06f); close() }
            translate(0f, r * 0.05f) { drawPath(p, Color(0xFF7A2A00).copy(0.28f)) }; drawPath(p, Brush.verticalGradient(listOf(Color(0xFFD63A56), Color(0xFFFF6F8B), Color(0xFFFF93A6)), top, end)); drawLine(Color(0xFFC2304C).copy(0.75f), Offset(low.x, top + r * 0.06f), Offset(z, end - r * 0.17f * t), r * 0.035f, StrokeCap.Round); drawOval(Color.White.copy(0.45f), Offset(z - w * 0.62f, end - r * 0.19f), Size(w * 0.42f, r * 0.09f)) }
        // The gloss on top.
        val g = Offset(c.x - r * (0.34f + 0.10f * yaw), c.y - r * (0.66f + 0.06f * pitch)); rotate(-24f, g) { drawOval(Brush.verticalGradient(listOf(Color.White.copy(0.88f), Color.White.copy(0.05f)), g.y - r * 0.16f, g.y + r * 0.17f), Offset(g.x - r * 0.33f, g.y - r * 0.15f), Size(r * 0.66f, r * 0.31f)) } } }

private fun heart(o: Offset, z: Float) = Path().apply { moveTo(o.x, o.y + z * 0.90f); cubicTo(o.x - z * 1.55f, o.y - z * 0.10f, o.x - z * 0.80f, o.y - z * 1.15f, o.x, o.y - z * 0.36f); cubicTo(o.x + z * 0.80f, o.y - z * 1.15f, o.x + z * 1.55f, o.y - z * 0.10f, o.x, o.y + z * 0.90f); close() }
/** After a like the little face leaps out of the heart that was pressed, grows, throws a kiss with a handful of hearts, and goes back in. It takes no touch away from the page. [frozen]: a moment of it for pictures. */
@Composable fun Kiss(app: Bbm, frozen: Boolean = false) { val n = app.kisses; val still = LocalStill.current; val m = remember { Mien() }; val out = remember { Animatable(0f) }; val fly = remember { Animatable(0f) }; val turn = remember { Animatable(0f) }; val near = remember { Animatable(1f) }; var on by remember { mutableStateOf(false) }; val seen = remember { intArrayOf(n) }
    LaunchedEffect(n, frozen) { if (frozen) { on = true; out.snapTo(1f); m.kiss.snapTo(1f); m.wink.snapTo(1f); m.joy.snapTo(0.5f); m.roll.snapTo(-8f); near.snapTo(1.16f); fly.snapTo(0.45f); return@LaunchedEffect }
        if (n == seen[0]) return@LaunchedEffect; seen[0] = n; if (still) return@LaunchedEffect; on = true
        try { fly.snapTo(0f); m.kiss.snapTo(0f); m.wink.snapTo(0f); m.joy.snapTo(0f); m.lid.snapTo(0f); near.snapTo(1f)
            coroutineScope { launch { turn.snapTo(-50f); turn.animateTo(0f, spring(0.45f, 150f)) }; launch { m.roll.snapTo(16f); m.roll.animateTo(0f, spring(0.4f, 160f)) }; launch { m.joy.animateTo(1f, tween(200)) }; launch { m.beam.animateTo(1f, tween(200)) }; out.animateTo(1f, spring(0.58f, 210f, 0.02f)) }
            coroutineScope { launch { m.beam.animateTo(0f, tween(110)) }; launch { m.joy.animateTo(0.5f, tween(140)) }; launch { m.wink.animateTo(1f, tween(140)) }; launch { m.roll.animateTo(-9f, spring(0.5f, 260f)) }; launch { m.kiss.animateTo(1.15f, spring(0.5f, 420f)); m.kiss.animateTo(1f, tween(90)) }; near.animateTo(0.92f, tween(150)) }
            app.platform.tick(); coroutineScope { launch { fly.animateTo(1f, tween(950, easing = LinearOutSlowInEasing)) }; launch { near.animateTo(1.24f, spring(0.42f, 420f)); near.animateTo(1f, spring(0.6f, 200f)) }
                launch { delay(430); launch { m.kiss.animateTo(0f, tween(150)) }; launch { m.wink.animateTo(0f, tween(160)) }; launch { m.beam.animateTo(0.8f, tween(200)) }; launch { m.joy.animateTo(1f, tween(200)) }; m.roll.animateTo(0f, spring(0.5f, 160f)) } }
            coroutineScope { launch { turn.animateTo(35f, tween(260, easing = FastOutLinearInEasing)) }; out.animateTo(0f, tween(270, easing = FastOutLinearInEasing)) }
        } finally { on = false } }
    if (on) Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) { val z = (size.minDimension * 0.44f).coerceIn(110.dp.toPx(), 230.dp.toPx()); val home = app.kissFrom ?: Offset(size.width / 2, size.height * 0.80f); val o = out.value; val k = o.coerceIn(0f, 1f)
        // It stands a little above the heart, and always whole on the screen.
        val goal = Offset((home.x * 0.45f + size.width * 0.275f).coerceIn(z * 0.7f, (size.width - z * 0.7f).coerceAtLeast(z * 0.7f)), (home.y - z * 1.15f).coerceIn(z * 0.8f, (size.height - z * 0.8f).coerceAtLeast(z * 0.8f))); val arc = sin(k * PI.toFloat()) * z * 0.35f
        val c = Offset(home.x + (goal.x - home.x) * o, home.y + (goal.y - home.y) * o - arc); val big = (0.12f + 0.88f * o) * near.value
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFF4D6D).copy(0.26f * k), Color.Transparent), c, z * 1.25f * big), z * 1.25f * big, c)
        // Turning about its own axis, as a ball does.
        withTransform({ translate(c.x - z / 2, c.y - z / 2); scale(big * cos(turn.value * PI.toFloat() / 180f).coerceAtLeast(0.2f), big, Offset(z / 2, z / 2)) }) { DrawFace(this, Size(z, z), m, k) }
        val f = fly.value; if (f > 0f && f < 1f || frozen) for (i in 0 until 9) { val late = i * 0.035f; val x = ((f - late) / (1f - late)).coerceIn(0f, 1f); if (x <= 0f) continue; val side = (i - 4) / 4f; val rise = z * (0.75f + 0.55f * ((i * 37) % 10) / 10f - 0.45f * abs(side))
            val h = Offset(c.x + (side * 1.05f + if (side < 0) -0.10f else 0.10f) * z * x.pow(0.8f) + sin(x * 7f + i) * z * 0.05f, c.y + z * 0.16f * big - rise * x); val s = z * (0.055f + 0.05f * ((i * 53) % 7) / 7f) * (1f + 0.9f * x); val a = (1f - (x - 0.55f).coerceAtLeast(0f) / 0.45f).coerceIn(0f, 1f)
            rotate(side * 28f, h) { drawPath(heart(Offset(h.x, h.y + s * 0.16f), s), Color.Black.copy(0.16f * a)); drawPath(heart(h, s), Brush.radialGradient(listOf(Color(0xFFFF9BB0), Color(0xFFFF3D63), Color(0xFFC9143C)), Offset(h.x - s * 0.4f, h.y - s * 0.5f), s * 2f), alpha = a); drawOval(Color.White.copy(0.7f * a), Offset(h.x - s * 0.68f, h.y - s * 0.55f), Size(s * 0.36f, s * 0.24f)) } } }
}
private fun DrawFace(d: DrawScope, z: Size, m: Mien, a: Float) { val old = d.drawContext.size; d.drawContext.size = z; try { with(d) { if (a > 0.02f) face(m) } } finally { d.drawContext.size = old } }
