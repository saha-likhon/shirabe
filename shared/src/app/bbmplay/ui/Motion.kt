package app.bbmplay.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.bbmplay.*
import app.bbmplay.data.*
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import dev.chrisbanes.haze.*
import kotlin.math.*
import app.bbmplay.audio.*
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.foundation.lazy.grid.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextAlign

// How things move here: one small set of springs, so that everything feels cut from the same cloth.
object Springs {
    /** A highlight on its way: the edge in front arrives first, the one behind catches up, and in between it stretches. */
    val lead = spring<Float>(0.80f, 720f); val trail = spring<Float>(0.82f, 260f)
    /** Letting go: one small overshoot. */
    val settle = spring<Float>(0.72f, 300f)
    /** Large panes. */
    val soft = spring<Float>(0.86f, 260f)
    val pop = spring<Float>(0.42f, 520f)
}

/** The two edges of a highlight that slides from place to place. */
class Stretch(private val a: State<Float>, private val b: State<Float>) { val from get() = min(a.value, b.value); val to get() = max(a.value, b.value) }
@Composable fun rememberStretch(at: Float): Stretch {
    val a = remember { Animatable(at) }; val b = remember { Animatable(at) }; val still = LocalStill.current
    LaunchedEffect(at) { if (still) { a.snapTo(at); b.snapTo(at) } else { val up = at > b.value; launch { a.animateTo(at, if (up) Springs.trail else Springs.lead) }; launch { b.animateTo(at, if (up) Springs.lead else Springs.trail) } } }
    return remember { Stretch(a.asState(), b.asState()) }
}

/** One of a few, side by side in a tray; a knob slides to the chosen one. */
@Composable fun Segments(items: List<String>, chosen: Int, modifier: Modifier = Modifier, height: Dp = 40.dp, onPick: (Int) -> Unit) { val p = paint; val s = rememberStretch(chosen.coerceAtLeast(0).toFloat()); val sh = RoundedCornerShape(height * 0.36f); val knob = if (p.dark) lerp(p.high.copy(1f), Color.White, 0.13f) else Color.White
    Row(modifier.height(height).clip(sh).background(p.text.copy(if (p.dark) 0.08f else 0.07f)).padding(3.dp).drawBehind { if (chosen < 0) return@drawBehind; val w = size.width / items.size; val r = CornerRadius(height.toPx() * 0.36f - 3.dp.toPx()); val x = s.from * w; val l = (s.to - s.from + 1) * w
            if (!p.dark) drawRoundRect(Color.Black.copy(0.08f), Offset(x, 1.dp.toPx()), Size(l, size.height), r); drawRoundRect(knob, Offset(x, 0f), Size(l, size.height), r) }.focusGroup()) {
        items.forEachIndexed { i, t -> val on = i == chosen; val c by animateColorAsState(if (on) p.text else p.soft, tween(180), label = "segment")
            Box(Modifier.weight(1f).fillMaxHeight().tap(RoundedCornerShape(height * 0.30f), sink = 0.95f, role = Role.Tab) { onPick(i) }.semantics { selected = on }.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) { T(t, Type.item.copy(fontSize = 13.5.sp), color = c) } } } }

/** Text whose digits roll over, like those of a counter. Nothing else in it moves. */
@Composable fun Rolling(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) { val still = LocalStill.current; val st = style.copy(fontFeatureSettings = "tnum")
    Row(modifier.clearAndSetSemantics { contentDescription = text }) { text.forEachIndexed { i, c -> key(text.length - i) { if (still || !c.isDigit()) T(c.toString(), st, color = color) else AnimatedContent(c, Modifier.clipToBounds(), transitionSpec = { (slideInVertically(spring(0.9f, 420f)) { it * 2 / 3 } + fadeIn(tween(150))) togetherWith (slideOutVertically(tween(150)) { -it * 2 / 3 } + fadeOut(tween(110))) using null }, label = "digit") { T(it.toString(), st, color = color) } } } } }

/** Rows that belong together on one card, with a hairline between each two. */
@Composable fun Grouped(modifier: Modifier = Modifier, inset: Dp = 18.dp, radius: Dp = 24.dp, content: @Composable () -> Unit) { val p = paint; val seams = remember { mutableStateOf(emptyList<Int>()) }; val sh = RoundedCornerShape(radius)
    Layout({ CompositionLocalProvider(LocalInset provides inset, content) }, modifier.fillMaxWidth().clip(sh).background(p.panel.part(if (p.dark) 0.72f else 0.92f)).border(1.dp, p.line.part(0.7f), sh).drawBehind { seams.value.forEach { y -> drawRect(p.line, Offset(inset.toPx(), y - 0.5f), Size(size.width - inset.toPx() * 2, 1f)) } }) { rows, room ->
        val l = rows.map { it.measure(room.copy(minHeight = 0, maxHeight = Constraints.Infinity)) }; val ends = l.runningFold(0) { y, x -> y + x.height }; val s = ends.drop(1).dropLast(1); if (s != seams.value) seams.value = s
        layout(room.maxWidth, ends.last()) { l.forEachIndexed { i, x -> x.place(0, ends[i]) } } } }

/** A line of water at the foot of a pane. [level] is its height, 0 to 1. It rests with the music. */
@Composable fun Tide(level: Float, modifier: Modifier = Modifier, color: Color = paint.glow, strength: Float = 1f) { val h = animateFloatAsState(level.coerceIn(0f, 1f), spring(0.6f, 60f), label = "tide"); val t = if (LocalStill.current) remember { mutableFloatStateOf(0.9f) } else drift(7000, 2 * PI.toFloat(), 30); val path = remember { Path() }
    Canvas(modifier.fillMaxSize()) { for (k in 0..1) { val y0 = size.height * (1 - h.value) + k * 5.dp.toPx(); val a = 4.dp.toPx(); path.reset(); path.moveTo(0f, size.height); var x = 0f; while (x <= size.width + 8) { val u = x / size.width * 2 * PI.toFloat(); path.lineTo(x, y0 + a * sin(u * 0.9f + t.value + k * 2f) + a * 0.5f * sin(u * 1.7f - t.value * 2 + k)); x += 8 }; path.lineTo(size.width, size.height); path.close()
        drawPath(path, Brush.verticalGradient(listOf(color.copy((if (k == 0) 0.22f else 0.30f) * strength), color.copy((if (k == 0) 0.40f else 0.55f) * strength)), y0 - a, size.height)) } } }

/** A button that turns into its own progress: a circle, then a capsule that fills with the share written on it, then a tick. */
@Composable fun Filling(share: Float, label: String, modifier: Modifier = Modifier, height: Dp = 48.dp) { val p = paint; val f = animateFloatAsState(share.coerceIn(0f, 1f), spring(1f, 90f), label = "filling"); val sweep = if (LocalStill.current) remember { mutableFloatStateOf(0.4f) } else rememberInfiniteTransition(label = "sweep").animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "sweep")
    val words = @Composable { c: Color -> Row(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterVertically) { if (label.isNotEmpty()) { T(label, Type.item, color = c); Spacer(Modifier.width(8.dp)) }; Rolling("${(share * 100).toInt().coerceIn(0, 100)}%", Type.item, c.copy(if (label.isEmpty()) 1f else 0.85f)) } }
    Box(modifier.height(height).clip(CircleShape).background(p.text.copy(0.12f)).semantics(true) { contentDescription = "$label ${(share * 100).toInt()} percent"; progressBarRangeInfo = ProgressBarRangeInfo(share.coerceIn(0f, 1f), 0f..1f) }) {
        words(p.text)
        // The words change colour exactly where the colour has reached them.
        Box(Modifier.fillMaxSize().drawWithContent { val x = size.width * f.value; clipRect(right = x) { drawRect(p.accent); val w = size.width * 0.3f; val s = sweep.value * size.width; drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(0.28f), Color.Transparent), s - w, s + w)); this@drawWithContent.drawContent() } }) { words(p.onAccent) } } }

/** A ring that closes as far as something has come. */
@Composable fun Ring(share: Float, size: Dp, color: Color, modifier: Modifier = Modifier, thick: Dp = 3.dp, inside: @Composable () -> Unit = {}) { val f = animateFloatAsState(share.coerceIn(0f, 1f), spring(1f, 120f), label = "ring")
    Box(modifier.size(size).drawBehind { val w = thick.toPx(); val o = Offset(w / 2, w / 2); val s = Size(this.size.width - w, this.size.height - w); drawArc(color.copy(color.alpha * 0.22f), 0f, 360f, false, o, s, style = Stroke(w)); drawArc(color, -90f, 360f * f.value, false, o, s, style = Stroke(w, cap = StrokeCap.Round)) }, contentAlignment = Alignment.Center) { inside() } }
@Composable fun Tick(size: Dp, color: Color) { val a = remember { Animatable(0f) }; val still = LocalStill.current; LaunchedEffect(Unit) { if (still) a.snapTo(1f) else a.animateTo(1f, tween(380, 90, FastOutSlowInEasing)) }
    Canvas(Modifier.size(size)) { val s = this.size.width; val p1 = Offset(s * 0.2f, s * 0.53f); val p2 = Offset(s * 0.42f, s * 0.74f); val p3 = Offset(s * 0.81f, s * 0.29f); val v = a.value; val w = s * 0.13f; val one = (v / 0.35f).coerceAtMost(1f); drawLine(color, p1, p1 + (p2 - p1) * one, w, StrokeCap.Round); if (v > 0.35f) drawLine(color, p2, p2 + (p3 - p2) * ((v - 0.35f) / 0.65f), w, StrokeCap.Round) } }

/** Keeps songs on this device: a round button that shows how far it is, and that they are there. */
@Composable fun SaveButton(tracks: List<Track>) { val app = LocalApp.current; val d by app.library.data.collectAsState(); val p = paint; val jobs = app.downloads.jobs
    val ids = remember(tracks) { tracks.mapTo(HashSet()) { it.id } }; val have = remember(d.downloads, ids) { ids.count { it in d.downloads } }; val coming = jobs.filter { it.track.id in ids && it.failed == null }; val busy = coming.isNotEmpty(); val all = have == ids.size
    val share = if (ids.isEmpty()) 0f else { val n = have + coming.size; if (n == 0) 0f else (have + coming.sumOf { it.progress.toDouble() }.toFloat()) / n }
    val w by animateDpAsState(if (busy) 116.dp else 48.dp, spring(0.72f, 320f), label = "save")
    Box(Modifier.size(w, 48.dp).tap(CircleShape, sink = 0.92f, label = if (all) "On this device" else if (busy) "Downloading" else "Download") { if (busy) app.nav.go(Page.Mine2("downloads")) else app.downloads.add(tracks) }, contentAlignment = Alignment.Center) {
        AnimatedContent(if (busy) 1 else if (all) 2 else 0, transitionSpec = { (fadeIn(tween(200)) + scaleIn(Springs.settle, 0.7f)) togetherWith fadeOut(tween(120)) using null }, label = "save") { s -> when (s) { 1 -> Filling(share, "", Modifier.fillMaxWidth()); 2 -> Box(Modifier.size(48.dp).clip(CircleShape).background(p.accent.copy(0.18f)), contentAlignment = Alignment.Center) { Tick(26.dp, p.accent) }; else -> Box(Modifier.size(48.dp).clip(CircleShape).background(p.high), contentAlignment = Alignment.Center) { Ic(Icons.Rounded.Download, 23.dp) } } } } }

/** News from the app in one small pill at the top. It changes its shape to fit what it says: a message, a song on its way, a tick. */
@Composable fun BoxScope.Island(app: Bbm) { val words = app.toasts.lastOrNull(); val job = app.downloads.jobs.firstOrNull { it.failed == null }; val count = app.downloads.jobs.count { it.failed == null }; val done = app.downloads.done
    var large by remember { mutableStateOf(true) }; LaunchedEffect(job?.track?.id) { large = true; delay(3500); large = false }
    val kind = when { words != null -> "say:${words.first}"; done != null -> "done:${done.id}"; job != null && !app.nav.open && large -> "load:${job.track.id}"; job != null && !app.nav.open -> "ring"; else -> "" }
    val dark = Color(if (paint.dark) 0xFF2A2B31 else 0xFF15161A); val g = paint.glow.let { readable(it, dark, 4f) }
    AnimatedVisibility(kind.isNotEmpty(), Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 10.dp, start = 20.dp, end = 20.dp), enter = fadeIn(tween(120)) + scaleIn(spring(0.7f, 420f), 0.6f, TransformOrigin(0.5f, 0f)) + slideInVertically(spring(0.75f, 420f)) { -it }, exit = fadeOut(tween(180)) + scaleOut(tween(200), 0.7f, TransformOrigin(0.5f, 0f)) + slideOutVertically(tween(220)) { -it }) {
        var last by remember { mutableStateOf(kind) }; if (kind.isNotEmpty()) last = kind; val said = remember { mutableStateOf("") }; words?.let { said.value = it.second }
        Box(Modifier.shadow(18.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(dark).border(1.dp, Color.White.copy(0.10f), RoundedCornerShape(26.dp)).then(if (last.startsWith("load") || last == "ring") Modifier.tap(RoundedCornerShape(26.dp), label = "Downloads") { app.nav.go(Page.Mine2("downloads")) } else Modifier)) {
            AnimatedContent(last, contentAlignment = Alignment.Center, transitionSpec = { (fadeIn(tween(260, 70)) + scaleIn(spring(0.8f, 380f), 0.9f)) togetherWith fadeOut(tween(110)) using SizeTransform(false) { _, _ -> spring(0.74f, 330f) } }, label = "island") { k -> when {
                k.startsWith("say") -> Box(Modifier.widthIn(max = 420.dp).padding(horizontal = 20.dp, vertical = 13.dp)) { T(said.value, Type.item.copy(fontSize = 14.sp), color = Color.White, lines = 3) }
                k == "ring" -> Row(Modifier.padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) { Ring(job?.progress ?: 1f, 26.dp, g) { Ic(Icons.Rounded.ArrowDownward, 14.dp, Color.White) }; Spacer(Modifier.width(9.dp)); Rolling("${((job?.progress ?: 1f) * 100).toInt()}%", Type.item.copy(fontSize = 13.5.sp), Color.White) }
                else -> { val fin = k.startsWith("done"); val t = remember { if (fin) done else job?.track }; Row(Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) { Art(t?.art, Modifier.size(44.dp), RoundedCornerShape(16.dp), 160); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { T(t?.title.orEmpty(), Type.item, color = Color.White); T(if (fin) "On this device" else if (count > 1) "Downloading • ${count - 1} more" else "Downloading", Type.small, color = Color.White.copy(0.7f)) }; Spacer(Modifier.width(12.dp))
                    if (fin) Box(Modifier.size(34.dp).clip(CircleShape).background(g), contentAlignment = Alignment.Center) { Tick(22.dp, dark) } else { Rolling("${((job?.progress ?: 1f) * 100).toInt()}%", Type.item, g); Spacer(Modifier.width(10.dp)); Ring(job?.progress ?: 1f, 30.dp, g) }; Spacer(Modifier.width(4.dp)) } } } } } } }

/** The sound as water: four soft waves, from the bass far behind to the bright tones in front. They rise with the music itself and lie down when it stops. */
@Composable fun Swell(tones: Tones?, modifier: Modifier = Modifier) { val app = LocalApp.current; val p = paint; val s by app.player.state.collectAsState(); val still = LocalStill.current; val tv = LocalForm.current == Form.Tv; val layers = if (tv) 3 else 4
    val bars = remember { FloatArray(64) }; val soft = remember { FloatArray(64) { if (still) 0.45f + 0.25f * sin(it * 0.5f) else 0f } }; val energy = remember { FloatArray(4) { if (still) 0.6f - it * 0.08f else 0f } }; val phase = remember { FloatArray(4) { it * 1.7f } }; val tick = remember { mutableIntStateOf(0) }; val paths = remember { List(4) { Path() } }
    val glow by animateColorAsState(tones?.glow ?: p.glow, tween(1200), label = "swell"); val second by animateColorAsState(tones?.second ?: p.glow, tween(1200), label = "swell2")
    if (!still) { DisposableEffect(Unit) { Meter.watchers.incrementAndGet(); onDispose { Meter.watchers.decrementAndGet() } }
        LaunchedEffect(s.playing) { var last = withFrameMillis { it }; while (true) { if (tv) kotlinx.coroutines.delay(24); withFrameMillis { now -> val dt = (now - last).coerceIn(1, 60) / 1000f; last = now; if (s.playing) Meter.bars(bars) else bars.fill(0f)
            // Up at once, down like breath: independent of how many pictures a second the screen shows.
            for (i in soft.indices) soft[i] += (bars[i] - soft[i]) * (1 - exp(-dt * if (bars[i] > soft[i]) 16f else 4.2f))
            for (k in 0..3) { var e = 0f; for (i in k * 14 until k * 14 + 18) e += soft[i]; e /= 18; energy[k] += (e - energy[k]) * (1 - exp(-dt * 9f)); phase[k] = (phase[k] + dt * (0.55f + 0.28f * k + energy[k] * 1.5f) * if (k % 2 == 0) 1 else -1) % (2 * PI.toFloat() * 20) }; tick.intValue++ }
            if (!s.playing && energy.max() < 0.004f) break } } }
    Canvas(modifier) { tick.intValue; val w = size.width; val h = size.height; val n = if (w > 2400) 72 else 48
        for (k in 0 until layers) { val path = paths[k]; path.reset(); val e = energy[k]; val f = 0.8f + 0.42f * k; val base = h * (0.99f - 0.02f * k); var px = 0f; var py = 0f
            for (i in 0..n) { val u = i.toFloat() / n; val arch = 0.35f + 0.65f * sin(u * PI.toFloat()); val a = 0.5f + 0.5f * sin(u * f * 2 * PI.toFloat() + phase[k]); val b = 0.5f + 0.5f * sin(u * f * 3.7f * PI.toFloat() - phase[k] * 0.7f + k); val band = (abs(u - 0.5f) * 2 * 15 + k * 14).coerceAtMost(62f); val j = band.toInt(); val own = soft[j] + (soft[j + 1] - soft[j]) * (band - j)
                val y = base - h * (0.03f + (0.50f * e * (0.55f * a + 0.45f * b) + 0.34f * own * own) * arch * (1.12f - 0.10f * k)); val x = u * w
                if (i == 0) path.moveTo(x, y) else { val mx = (px + x) / 2; path.quadraticTo(px, py, mx, (py + y) / 2) }; px = x; py = y }
            path.lineTo(w, py); val c = lerp(glow, second, k / 3f); drawPath(path, lerp(c, Color.White, 0.45f).copy((0.55f * (e * 6f).coerceAtMost(1f) * (0.3f + e)).coerceAtMost(0.5f)), style = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round)); path.lineTo(w, h); path.lineTo(0f, h); path.close()
            drawPath(path, Brush.verticalGradient(0f to c.copy((e * 5f).coerceAtMost(1f) * (0.10f + 0.34f * e)), 1f to c.copy(0.02f * (e * 5f).coerceAtMost(1f)), startY = h * 0.15f, endY = h)) } } }
