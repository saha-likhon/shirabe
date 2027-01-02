package app.bbmplay.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.bbmplay.*
import app.bbmplay.audio.*
import kotlinx.coroutines.*
import kotlin.math.*

/**
 * Studio (Optional): the simple equaliser for people who do not want the
 * whole studio. Five sliders, bass boost and surround, in Shirabe's own
 * glass and wave colours. It is off until its switch is turned on; while
 * it is on it is the only curve heard (see SoundSettings.bands), and the
 * full Studio waits untouched underneath.
 */
@Composable
fun StudioOptionalView(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues()) {
    val app = LocalApp.current; val d by app.library.data.collectAsState(); val p = paint; val tv = LocalForm.current == Form.Tv
    var live by remember { mutableStateOf<SoundSettings?>(null) }; val s = live ?: d.sound
    LaunchedEffect(Unit) { snapshotFlow { live }.collect { x -> if (x != null) { app.library.sound { x }; delay(45) } } }
    fun set(f: (SoundSettings) -> SoundSettings) { live = null; app.library.sound(f) }
    fun slide(f: (SoundSettings) -> SoundSettings) { if (s.simpleOn) live = f(live ?: app.library.data.value.sound) }
    fun done() { live?.let { x -> app.library.sound { x } }; live = null }
    val side = if (LocalWide.current) 32.dp else 20.dp
    Column(modifier.fillMaxWidth().roll().padding(padding)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!tv && !LocalWide.current) { RoundB(Icons.AutoMirrored.Rounded.ArrowBack, "Back", 44.dp, 23.dp, fill = p.high.part(0.8f)) { app.nav.back() }; Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) {
                T("Studio (Optional)", Type.title.copy(fontSize = 28.sp), Modifier.semantics { heading() })
                T(if (s.simpleOn) "Simple equaliser is on" else "Simple equaliser is off", Type.small, color = p.soft)
            }
            Box(Modifier.tap(CircleShape, role = Role.Switch, label = if (s.simpleOn) "Turn the simple equaliser off" else "Turn the simple equaliser on") { set { it.copy(simpleOn = !it.simpleOn, on = if (!it.simpleOn) true else it.on) } }.padding(6.dp)) { Switch(s.simpleOn) }
        }
        Column(Modifier.padding(horizontal = side, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().pane(RoundedCornerShape(28.dp)).padding(vertical = 8.dp)) {
                CompositionLocalProvider(LocalInset provides 20.dp) {
                    Toggle("Equalizer", if (s.simpleOn) "On: these sliders shape the sound" else "Off: turn it on, then the sliders work", s.simpleOn) { set { it.copy(simpleOn = !it.simpleOn, on = if (!it.simpleOn) true else it.on) } }
                    val names = SoundSettings.SIMPLE_PRESETS.keys.toList()
                    Choice("Preset", names, names.indexOf(s.simplePreset).coerceAtLeast(0)) { i ->
                        val name = names[i]
                        set { if (name == "User") it.copy(simplePreset = name) else it.copy(simplePreset = name, simpleBands = SoundSettings.SIMPLE_PRESETS.getValue(name)) }
                    }
                }
                SimpleFaders(s, { i, v -> slide { x -> x.copy(simplePreset = "User", simpleBands = SoundSettings.SIMPLE_HZ.indices.map { k -> if (k == i) v else x.simpleBands.getOrNull(k) ?: 0f }) } }, ::done)
            }
            Column(Modifier.fillMaxWidth().pane(RoundedCornerShape(28.dp)).padding(vertical = 4.dp).alpha(if (s.simpleOn) 1f else 0.45f)) {
                CompositionLocalProvider(LocalInset provides 20.dp) {
                    Knob("Bass boost", "Deep and round, never muddy", s.simpleBass, 0f..1f, 0f) { v -> if (s.simpleOn) set { it.copy(simpleBass = v) } }
                    Knob("Surround sound", "How far apart left and right stand", s.simpleSurround, 0f..1f, 0f) { v -> if (s.simpleOn) set { it.copy(simpleSurround = v) } }
                }
            }
            T("While this is on, it is the only equaliser heard. The full Studio keeps its own settings and comes back when you turn this off.", Type.small, Modifier.padding(horizontal = 4.dp), p.soft, 3)
        }
    }
}

/** Five glass faders, the same hand as the studio's ten, over +10 to -10 dB. */
@Composable
private fun SimpleFaders(s: SoundSettings, change: (Int, Float) -> Unit, done: () -> Unit) {
    val p = paint; val app = LocalApp.current; val n = SoundSettings.SIMPLE_HZ.size
    val set by rememberUpdatedState(change); val end by rememberUpdatedState(done)
    var hold by remember { mutableIntStateOf(-1) }
    val gains = SoundSettings.SIMPLE_HZ.indices.map { s.simpleBands.getOrNull(it)?.coerceIn(-10f, 10f) ?: 0f }
    val v = gains.map { animateFloatAsState(it, if (hold >= 0) spring(1f, 5000f) else spring(0.78f, 380f), label = "simple-fader") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp).alpha(if (s.simpleOn) 1f else 0.45f)) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            T("5-band EQ", Type.item.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), Modifier.weight(1f))
            T("+10 dB", Type.small.copy(fontSize = 12.sp), color = p.faint)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            gains.forEachIndexed { i, g -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { T(if (g == 0f) "0" else "%+.0f".format(g), Type.small.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"), color = if (i == hold) p.text else if (g == 0f) p.faint else p.accent) } }
        }
        Canvas(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(190.dp)
            .semantics { contentDescription = "Five faders" }
            .then(if (!s.simpleOn) Modifier else Modifier.pointerInput(Unit) {
                val pad = 13.dp.toPx()
                fun at(x: Float) = (x / size.width * n).toInt().coerceIn(0, n - 1)
                fun gain(y: Float) = ((size.height / 2f - y) / (size.height / 2f - pad).coerceAtLeast(1f) * 10f).coerceIn(-10f, 10f).let { if (abs(it) < 0.5f) 0f else (it * 2).roundToInt() / 2f }
                awaitEachGesture {
                    // Locked to the band first touched, like the 10-band EQ:
                    // drifting sideways must not rewrite the neighbours.
                    val f = awaitFirstDown(); f.consume(); val i = at(f.position.x); hold = i; app.platform.tick(); set(i, gain(f.position.y))
                    try { drag(f.id) { c -> c.consume(); set(i, gain(c.position.y)) } } finally { hold = -1; end() }
                }
            })) {
            val cell = size.width / n; val w = min(cell * 0.44f, 34.dp.toPx()); val pad = 13.dp.toPx(); val mid = size.height / 2; val r = CornerRadius(w / 2)
            for (g in listOf(-10f, 0f, 10f)) { val y = mid - g / 10f * (mid - pad); drawLine(p.text.copy(if (g == 0f) 0.20f else 0.08f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) }
            for (i in 0 until n) {
                val x = cell * (i + 0.5f); val big = i == hold; val y = mid - v[i].value.coerceIn(-10f, 10f) / 10f * (mid - pad)
                val c = lerp(p.glow, p.second, i / (n - 1f)); val o = Offset(x - w / 2, 0f)
                drawRoundRect(p.text.copy(if (big) 0.15f else 0.085f), o, Size(w, size.height), r)
                drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(if (p.dark) 0.20f else 0.8f), Color.Transparent, Color.White.copy(if (p.dark) 0.08f else 0.4f))), o, Size(w, size.height), r, style = Stroke(1.dp.toPx()))
                val span = abs(y - mid)
                if (span >= 0.5f) drawRoundRect(
                    Brush.verticalGradient(listOf(lerp(c, Color.White, if (p.dark) 0.25f else 0f).copy(0.95f), c.copy(0.55f)), min(y, mid), max(y, mid) + 1f),
                    Offset(o.x, min(y, mid)), Size(w, span), CornerRadius(min(w, span) / 2f)
                )
                val tw = w + (if (big) 10 else 6).dp.toPx(); val th = (if (big) 18 else 15).dp.toPx(); val q = Offset(x - tw / 2, y - th / 2)
                for (k in 3 downTo 1) drawRoundRect(Color.Black.copy(0.07f), q + Offset(0f, k * 1.1.dp.toPx()), Size(tw, th), CornerRadius(th / 2))
                drawRoundRect(Brush.verticalGradient(listOf(Color.White, Color(0xFFE6E8EF)), q.y, q.y + th), q, Size(tw, th), CornerRadius(th / 2))
                drawLine(Color(0xFF14161A).copy(0.35f), Offset(x - tw * 0.18f, y), Offset(x + tw * 0.18f, y), 1.6.dp.toPx(), StrokeCap.Round)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("60 Hz", "230 Hz", "910 Hz", "4 kHz", "14 kHz").forEach { h -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { T(h, Type.tag.copy(letterSpacing = 0.sp), color = p.soft) } }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            T("-10 dB", Type.small.copy(fontSize = 12.sp), Modifier.weight(1f), p.faint)
            T("0 dB", Type.small.copy(fontSize = 12.sp), color = p.faint)
        }
    }
}
