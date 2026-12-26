package app.bbmplay.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import kotlinx.coroutines.*

/** The sound studio: what it does to the music shows in the curve at the top. */
@Composable
fun StudioView(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues()) {
    val app = LocalApp.current; val d by app.library.data.collectAsState(); val s = d.sound; val p = paint; val menu = LocalMenu.current
    fun set(f: (SoundSettings) -> SoundSettings) = app.library.sound(f)
    var tab by remember { mutableIntStateOf(0) }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = padding) {
        item {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T("Studio", Type.title.copy(fontSize = 28.sp)); T(app.player.format?.ifEmpty { null } ?: "Shape the sound of everything you play", Type.small, color = p.soft, lines = 2) }
                Box(Modifier.tap(CircleShape, label = if (s.on) "Turn the studio off" else "Turn the studio on") { set { it.copy(on = !it.on) } }.padding(6.dp)) { Switch(s.on) }
            }
            Curve(s, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp).height(120.dp))
            Segments(listOf("Sound", "Equaliser", "Remix", "Playback"), tab, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth()) { tab = it }
        }
        when (tab) {
            0 -> item {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    val h = s.headphones
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).tap(RoundedCornerShape(20.dp), sink = 0.98f) { menu(Menu.Headphones) }.clip(RoundedCornerShape(20.dp)).background(p.high).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) { Ic(Icons.Rounded.Headphones, 25.dp, p.onAccent) }; Spacer(Modifier.width(15.dp))
                        Column(Modifier.weight(1f)) { T(h?.name ?: "Tune to my headphones", Type.item.copy(fontSize = 16.sp)); T(if (h != null) "Corrected from measurements" else "Measured corrections for 8,800 models", Type.small, color = p.soft) }
                        if (h != null) RoundB(Icons.Rounded.Close, "Remove the correction", 40.dp, 20.dp, p.soft) { set { it.copy(headphones = null) } } else Ic(Icons.AutoMirrored.Rounded.KeyboardArrowRight, 24.dp, p.faint)
                    }
                    Grouped { Knob("Bass", "Deep and round, never muddy", s.bass) { v -> set { it.copy(bass = v) } }
                    Knob("Clarity", "Voices and strings step forward", s.clarity) { v -> set { it.copy(clarity = v) } }
                    Knob("Width", "How far apart left and right stand", s.width, -1f..1f, 0f) { v -> set { it.copy(width = v) } }
                    Knob("Speakers in the room", "Lets each ear hear a little of the other side. For headphones", s.crossfeed) { v -> set { it.copy(crossfeed = v) } }
                    Knob("Room", "From dry to a concert hall", s.room) { v -> set { it.copy(room = v) } }
                    Toggle("Same loudness for every song", "Quiet songs come up, loud ones go down, at -14 LUFS", s.even) { set { it.copy(even = !it.even) } }
                    Toggle("Leave lossless untouched", "FLAC goes to the output as it is, without studio or volume matching", s.pure) { set { it.copy(pure = !it.pure, exact = false) } }
                    if (app.platform.exact) Toggle("Exact sound to a USB DAC", "Lossless songs skip the phone's mixer and keep their own rate. The volume keys may do nothing then, so turn your DAC or amplifier down first", s.exact) { set { it.copy(exact = !it.exact, pure = it.pure || !it.exact) } } }
                }
            }
            1 -> item {
                val names = Presets.equaliser.keys.toList()
                Chips(names, names.indexOfFirst { Presets.equaliser[it] == s.sliders }, Modifier.padding(vertical = 6.dp), 24.dp) { i -> set { it.copy(sliders = Presets.equaliser.getValue(names[i])) } }
                Equaliser(s.sliders, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(230.dp)) { i, v -> set { it.copy(sliders = it.sliders.toMutableList().also { l -> l[i] = v }) } }
                Column(Modifier.padding(horizontal = 24.dp)) {
                    Heading("Parametric bands", pad = 0.dp)
                    s.parametric.forEachIndexed { i, b -> BandView(b, { n -> set { it.copy(parametric = it.parametric.toMutableList().also { l -> l[i] = n }) } }) { set { it.copy(parametric = it.parametric.filterIndexed { k, _ -> k != i }) } } }
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (s.parametric.size < 12) Pill("Add a band", Icons.Rounded.Add) { set { it.copy(parametric = it.parametric + EqBand(BandType.Peak, 1000f, 3f, 1f)) } }
                        if (LocalForm.current != Form.Tv) Pill("Load from a file", Icons.Rounded.FileOpen) { app.platform.pickText { t -> runCatching { AutoEq.parse(t, "My curve") }.onSuccess { c -> set { it.copy(headphones = c) } }.onFailure { app.say("No equaliser in this file") } } }
                    }
                }
            }
            2 -> item {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    Presets.remixes.chunked(2).forEach { row -> Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { r -> val on = r.change(s) == s
                        Column(Modifier.weight(1f).heightIn(min = 84.dp).tap(RoundedCornerShape(20.dp)) { set(r.change) }.clip(RoundedCornerShape(20.dp)).background(if (on) p.accent else p.panel.part(0.9f)).border(1.dp, p.line, RoundedCornerShape(20.dp)).padding(15.dp)) { T(r.name, Type.item.copy(fontSize = 16.sp), color = if (on) p.onAccent else p.text); T(r.about, Type.small, color = if (on) p.onAccent.copy(0.9f) else p.soft, lines = 2) } }; if (row.size == 1) Spacer(Modifier.weight(1f)) } }
                    Spacer(Modifier.height(10.dp))
                    Grouped { Knob("Speed", "%.2f x".format(s.speed), s.speed, 0.5f..2f, 1f, 0.05f) { v -> set { it.copy(speed = round2(v)) } }
                    val half = 12 * ln(s.pitch) / ln(2f)
                    Knob("Pitch", if (abs(half) < 0.05f) "As recorded" else "%+.1f semitones".format(half), half, -6f..6f, 0f, 0.5f) { v -> set { it.copy(pitch = 2f.pow((v * 2).roundToInt() / 24f)) } }
                    Toggle("Around your head", "The music circles slowly. For headphones", s.orbit) { set { it.copy(orbit = !it.orbit) } }
                    Toggle("Sing along", "Turns down voices in the middle of the mix. Works well on most studio songs", s.sing) { set { it.copy(sing = !it.sing) } } }
                }
            }
            else -> item {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    Grouped { Knob("Crossfade", if (s.crossfade == 0) "Off: albums play without gaps" else "${s.crossfade} seconds", s.crossfade.toFloat(), 0f..12f, step = 1f) { v -> set { it.copy(crossfade = v.roundToInt()) } }
                    Toggle("Skip silence", "Cuts long pauses inside songs", s.skipSilence) { set { it.copy(skipSilence = !it.skipSilence) } }
                    Toggle("Endless music", "When the queue ends, similar songs follow", d.settings.autoplay) { app.library.settings { it.copy(autoplay = !it.autoplay) } }
                    val q = d.settings
                    Choice("Streaming on Wi-Fi", Quality.entries.map { it.label }, q.quality.ordinal) { i -> app.library.settings { it.copy(quality = Quality.entries[i]) } }
                    if (LocalForm.current == Form.Phone) Choice("Streaming on mobile data", Quality.entries.map { it.label }, q.mobile.ordinal) { i -> app.library.settings { it.copy(mobile = Quality.entries[i]) } } }
                }
            }
        }
        item { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { Pill("Reset everything", Icons.Rounded.RestartAlt) { set { SoundSettings() } } } }
    }
}
private fun round2(v: Float) = (v * 20).roundToInt() / 20f

@Composable
fun Knob(name: String, about: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, middle: Float? = null, step: Float = (range.endInclusive - range.start) / 20, change: (Float) -> Unit) {
    var hold by remember { mutableStateOf<Float?>(null) }; val v = hold ?: value
    Column(Modifier.padding(vertical = 10.dp, horizontal = inset())) {
        Row(verticalAlignment = Alignment.CenterVertically) { T(name, Type.item, Modifier.weight(1f)); if (range.endInclusive == 1f) T("${(v * 100).roundToInt()} %", Type.small, color = if (v == (middle ?: range.start)) paint.faint else paint.accent) }
        T(about, Type.small, color = paint.soft, lines = 2)
        // Near its middle or start a slider snaps there, so that "off" is easy to find.
        Slide(v, range, name, step = step, middle = middle, onDone = { hold?.let(change); hold = null }) { x -> val rest = middle ?: range.start; val n = if (abs(x - rest) < (range.endInclusive - range.start) * 0.025f) rest else x; hold = n }
    }
}
@Composable
fun Toggle(name: String, about: String, on: Boolean, change: () -> Unit) = Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(16.dp), sink = 0.985f, role = Role.Switch, onClick = change).semantics { toggleableState = if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }.padding(vertical = 13.dp, horizontal = inset()), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { T(name, Type.item, lines = 2); if (about.isNotEmpty()) T(about, Type.small, color = paint.soft, lines = 3) }; Spacer(Modifier.width(16.dp)); Switch(on)
}
@Composable
fun Choice(name: String, options: List<String>, chosen: Int, about: String? = null, pick: (Int) -> Unit) {
    val menu = LocalMenu.current
    Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(16.dp), sink = 0.985f) { menu(Menu.Pick(name, options, chosen, pick)) }.padding(vertical = 14.dp, horizontal = inset()), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(name, Type.item, lines = 2); if (about != null) T(about, Type.small, color = paint.soft, lines = 3) }; Spacer(Modifier.width(12.dp)); T(options.getOrElse(chosen) { "" }, Type.item, color = paint.accent); Ic(Icons.Rounded.UnfoldMore, 20.dp, paint.faint)
    }
}

@Composable
private fun Curve(s: SoundSettings, modifier: Modifier) {
    val p = paint; val r = remember(s) { (if (s.on) s else SoundSettings()).response(120) }
    Canvas(modifier.clip(RoundedCornerShape(20.dp)).background(p.high.part(0.6f)).semantics { contentDescription = "The curve of the sound" }) {
        val mid = size.height / 2; val db = size.height / 2 / 15f
        for (g in -10..10 step 5) drawLine(p.text.copy(if (g == 0) 0.16f else 0.06f), Offset(0f, mid - g * db), Offset(size.width, mid - g * db))
        val path = Path(); r.forEachIndexed { i, v -> val x = size.width * i / (r.size - 1); val y = mid - v.coerceIn(-14f, 14f) * db; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        val fill = Path().apply { addPath(path); lineTo(size.width, mid); lineTo(0f, mid); close() }
        drawPath(fill, Brush.verticalGradient(listOf(p.glow.copy(0.45f), p.second.copy(0.12f)))); drawPath(path, p.warm, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun Equaliser(v: List<Float>, modifier: Modifier, change: (Int, Float) -> Unit) = Row(modifier.focusGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
    v.forEachIndexed { i, own -> val p = paint; var hold by remember { mutableStateOf<Float?>(null) }; val g = hold ?: own; var focus by remember { mutableStateOf(false) }; val hz = SoundSettings.HZ[i]; val name = if (hz >= 1000) "${(hz / 1000).toInt()}k" else "${hz.toInt()}"; val now by rememberUpdatedState(own)
        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            T(if (abs(g) < 0.05f) "0" else "%+.0f".format(g), Type.tag, color = if (abs(g) < 0.05f) p.faint else p.accent)
            Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp).onFocusChanged { focus = it.isFocused }.onPreviewKeyEvent { e -> val d = when (e.key) { Key.PageUp, Key.Equals, Key.ChannelUp -> 1f; Key.PageDown, Key.Minus, Key.ChannelDown -> -1f; Key.DirectionUp -> if (now < 12f) 1f else 0f; Key.DirectionDown -> if (now > -12f) -1f else 0f; else -> 0f }; if (d != 0f) { if (e.type == KeyEventType.KeyDown) change(i, (now + d).coerceIn(-12f, 12f)); true } else false }.focusable()
                .semantics { contentDescription = "$name hertz"; progressBarRangeInfo = ProgressBarRangeInfo(g, -12f..12f); setProgress { change(i, it); true } }
                .pointerInput(i) { fun at(y: Float) = (12f - 24f * y / size.height).coerceIn(-12f, 12f).let { if (abs(it) < 0.6f) 0f else it }
                    detectVerticalDragGestures({ hold = at(it.y) }, { hold?.let { change(i, it) }; hold = null }, { hold = null }) { c, _ -> c.consume(); hold = at(c.position.y) } }
                .pointerInput(i) { detectTapGestures { change(i, (12f - 24f * it.y / size.height).coerceIn(-12f, 12f)) } }) {
                val w = (if (focus || hold != null) 11 else 8).dp.toPx(); val x = size.width / 2; val y = size.height * (12 - g) / 24
                drawRoundRect(p.text.copy(0.12f), Offset(x - w / 2, 0f), Size(w, size.height), CornerRadius(w)); drawRoundRect(Brush.verticalGradient(listOf(p.glow, p.second), 0f, size.height), Offset(x - w / 2, min(y, size.height / 2)), Size(w, abs(y - size.height / 2)), CornerRadius(w))
                if (focus) drawCircle(p.text.copy(0.25f), w * 1.7f, Offset(x, y)); drawCircle(Color.White, w * 0.95f, Offset(x, y.coerceIn(w, size.height - w)))
            }
            T(name, Type.tag.copy(letterSpacing = 0.sp), color = p.soft)
        }
    }
}

@Composable
private fun BandView(b: EqBand, change: (EqBand) -> Unit, remove: () -> Unit) {
    val menu = LocalMenu.current; val names = listOf("Bell", "Low shelf", "High shelf", "Low pass", "High pass")
    Column(Modifier.padding(vertical = 6.dp).clip(RoundedCornerShape(20.dp)).background(paint.high.part(0.6f)).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Pill(names[b.type.ordinal], Icons.Rounded.UnfoldMore) { menu(Menu.Pick("Shape", names, b.type.ordinal) { change(b.copy(type = BandType.entries[it])) }) }; Spacer(Modifier.weight(1f)); RoundB(Icons.Rounded.Close, "Remove the band", 40.dp, 20.dp, paint.soft, onClick = remove) }
        Knob("Frequency", "${b.hz.roundToInt()} Hz", log10(b.hz), log10(20f)..log10(20_000f), step = 0.05f) { change(b.copy(hz = 10f.pow(it))) }
        if (b.type.ordinal < 3) Knob("Gain", "%+.1f dB".format(b.gain), b.gain, -15f..15f, 0f, 0.5f) { change(b.copy(gain = it)) }
        Knob("Q", "%.2f".format(b.q), b.q, 0.2f..8f, step = 0.1f) { change(b.copy(q = it)) }
    }
}

@Composable
fun HeadphonePicker(close: () -> Unit) {
    val app = LocalApp.current; var q by remember { mutableStateOf("") }; val all = load("autoeq", 24 * 60) { AutoEq.all() }; val sc = rememberCoroutineScope(); var busy by remember { mutableStateOf<String?>(null) }; val p = paint
    Column(Modifier.fillMaxHeight()) {
        Column(Modifier.padding(horizontal = 24.dp)) { T("Your headphones", Type.head, Modifier.padding(vertical = 8.dp)); Field(q, "Brand or model", Modifier.fillMaxWidth()) { q = it }; Spacer(Modifier.height(10.dp)) }
        when (val s = all.state.value) {
            Load.Busy -> Busy(); is Load.Failed -> Sorry(s.why) { all.again() }
            is Load.Done -> { val words = q.lowercase().split(' ').filter { it.isNotEmpty() }; val hits = remember(q, s.v) { s.v.asSequence().filter { x -> val n = x.name.lowercase(); words.all { it in n } }.take(80).toList() }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) { items(hits.size) { i -> val h = hits[i]
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).tap(RoundedCornerShape(14.dp), sink = 0.98f) { busy = h.path; sc.launch { runCatching { AutoEq.load(h) }.onSuccess { c -> app.library.sound { it.copy(headphones = c, on = true) }; app.library.keepCurve(c); app.say("Tuned to ${h.name}"); close() }.onFailure { app.say("That didn't load"); busy = null } } }.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { T(h.name, Type.item); T("Measured by ${h.by}", Type.small, color = p.soft) }; if (busy == h.path) CircularProgressIndicator(Modifier.size(20.dp), p.accent, strokeWidth = 2.dp) } }
                    if (hits.isEmpty()) item { Sorry("Nobody has measured these yet", Icons.Rounded.HeadsetOff, null) } } }
        }
    }
}

/** Rows on a card keep their distance from its edge themselves, so that the lit field of the remote fills the whole row. */
val LocalInset = staticCompositionLocalOf { 2.dp }
@Composable private fun inset() = LocalInset.current
