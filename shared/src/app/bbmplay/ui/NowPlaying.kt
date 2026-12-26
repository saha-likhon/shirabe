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

/** Runs [f] on each frame while the song plays, and now and then while it doesn't. */
@Composable fun rememberPosition(every: Long = 0): State<Long> { val app = LocalApp.current; val s by app.player.state.collectAsState(); val q by app.player.queue.collectAsState(); val pos = remember { mutableLongStateOf(app.player.positionMs) }
    if (!LocalStill.current) LaunchedEffect(s.playing, q.current?.id, every) { while (true) { pos.longValue = app.player.positionMs; if (!s.playing) delay(300) else if (every > 0) delay(every) else withFrameMillis { } } }; return pos }

@Composable fun rememberLyrics(t: Track?): Load<Lyrics?> { if (t == null || t.live) return Load.Done(null); return load("lyrics:${t.id}", 600) { java.util.Optional.ofNullable(LyricsFinder.find(t)) }.state.value.let { when (it) { is Load.Done -> Load.Done(it.v.orElse(null)); is Load.Failed -> it; Load.Busy -> Load.Busy } } }

/** The cover as living colour: a tiny copy, spread wide and turning slowly, so that no edge remains. */
@Composable fun Fluid(tones: Tones?, modifier: Modifier = Modifier) { val p = paint; val still = LocalStill.current || LocalForm.current == Form.Tv || !LocalApp.current.library.data.collectAsState().value.settings.motion; val pic = tones?.tiny
    val t = if (still) remember { mutableFloatStateOf(40f) } else rememberInfiniteTransition(label = "fluid").animateFloat(0f, 360f, infiniteRepeatable(tween(70_000, easing = LinearEasing)), label = "fluid")
    Box(modifier.fillMaxSize().background(Color.Black)) {
        AnimatedContent(pic, transitionSpec = { fadeIn(tween(1200)) togetherWith fadeOut(tween(1200)) }, label = "fluid") { b -> if (b == null) Aurora() else Canvas(Modifier.fillMaxSize().blur(38.dp)) { val m = max(size.width, size.height); val a = t.value
            fun lay(scale: Float, turn: Float, dx: Float, dy: Float, alpha: Float) = withTransform({ translate(dx * size.width, dy * size.height); rotate(turn, Offset(size.width / 2, size.height / 2)) }) { val s = m * scale; drawImage(b, dstOffset = IntOffset(((size.width - s) / 2).toInt(), ((size.height - s) / 2).toInt()), dstSize = IntSize(s.toInt(), s.toInt()), alpha = alpha, filterQuality = FilterQuality.High) }
            lay(1.9f, a, 0f, 0f, 1f); lay(1.25f, -a * 1.4f, 0.3f, -0.25f, 0.65f); lay(1.2f, a * 1.8f + 90, -0.3f, 0.32f, 0.6f) } }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(0.20f), Color.Black.copy(0.28f), Color.Black.copy(0.56f))))) } }

/** On the player everything is white on the song's own colours, in every look. */
@Composable fun OnStage(content: @Composable () -> Unit) { val p = paint; val w = p.copy(dark = true, ground = Color(0xFF111013), text = Color.White, soft = Color.White.copy(0.78f), faint = Color.White.copy(0.58f), line = Color.White.copy(0.14f), high = Color.White.copy(0.14f), panel = Color(0xFF1A191D), accent = Color.White, onAccent = Color.Black)
    CompositionLocalProvider(LocalPaint provides w) { ProvideTextStyle(LocalTextStyle.current.copy(color = Color.White), content) } }

/** Where the song is: a line that waves as far as it has been heard. */
@Composable fun WaveBar(modifier: Modifier = Modifier, slim: Boolean = false) { val app = LocalApp.current; val p = paint; val pos by rememberPosition(if (LocalForm.current == Form.Tv) 500 else 0); val s by app.player.state.collectAsState(); val q by app.player.queue.collectAsState(); var drag by remember { mutableStateOf<Float?>(null) }; var focus by remember { mutableStateOf(false) }; val dur = app.player.durationMs; val live = q.current?.live == true
    val amp = animateFloatAsState(if (s.playing && drag == null) 1f else 0f, tween(500), label = "amp"); val fat = animateFloatAsState(if (drag != null || focus) 1f else 0f, label = "fat"); val still = LocalStill.current
    val phase = if (still || !s.playing) remember { mutableFloatStateOf(0f) } else rememberInfiniteTransition(label = "wave").animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1900, easing = LinearEasing)), label = "wave")
    val frac = drag ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val path = remember { Path() }
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(if (slim) 26.dp else 34.dp).onFocusChanged { focus = it.isFocused }.onPreviewKeyEvent { e -> val d = when (e.key) { Key.DirectionLeft -> -10_000L; Key.DirectionRight -> 10_000L; else -> 0L }; if (d != 0L && !live) { if (e.type == KeyEventType.KeyDown) app.player.seek((app.player.positionMs + d).coerceIn(0, dur)); true } else false }.focusable()
            .semantics { contentDescription = "Position"; stateDescription = "${time(pos)} of ${time(dur)}"; progressBarRangeInfo = ProgressBarRangeInfo(frac, 0f..1f); setProgress { app.player.seek((it * dur).toLong()); true } }
            .pointerInput(dur) { if (dur > 0) detectTapGestures { app.player.seek((it.x / size.width * dur).toLong()) } }.pointerInput(dur) { if (dur > 0) detectHorizontalDragGestures({ drag = (it.x / size.width).coerceIn(0f, 1f) }, { drag?.let { d -> app.player.seek((d * dur).toLong()) }; drag = null }, { drag = null }) { c, _ -> c.consume(); drag = (c.position.x / size.width).coerceIn(0f, 1f) } }) {
            val y = size.height / 2; val w = 4.dp.toPx(); val x = if (live) size.width else size.width * frac; val cap = StrokeCap.Round
            if (!live) { drawLine(p.text.copy(0.24f), Offset(min(x + 9.dp.toPx(), size.width), y), Offset(size.width, y), w, cap)
                val b = if (dur > 0) (app.player.bufferedMs.toFloat() / dur).coerceIn(0f, 1f) * size.width else 0f; if (b > x) drawLine(p.text.copy(0.16f), Offset(min(x + 9.dp.toPx(), size.width), y), Offset(b, y), w, cap) }
            path.reset(); val h = (if (slim) 2.6f else 4f).dp.toPx() * amp.value; val len = 30.dp.toPx(); var i = 0f; path.moveTo(0f, y + h * sin(-phase.value)); while (i < x) { i = min(i + 3f, x); val ease = min(1f, min(i / len, (x - i) / (len * 0.6f))).coerceAtLeast(0f); path.lineTo(i, y + h * ease * sin(i / len * 2 * PI.toFloat() - phase.value)) }
            if (x > 0) drawPath(path, p.text, style = Stroke(w, cap = cap, join = StrokeJoin.Round)); if (!live) { val r = (5f + 4f * fat.value).dp.toPx(); drawRoundRect(p.text, Offset(x.coerceIn(r / 2, size.width - r / 2) - r / 2 , y - r * 1.5f), Size(r, r * 3), CornerRadius(r)) } }
        if (!slim) Row(Modifier.fillMaxWidth()) { T(if (live) "LIVE" else time(drag?.let { (it * dur).toLong() } ?: pos), Type.small, color = p.faint); Spacer(Modifier.weight(1f)); if (!live && dur > 0) T("-" + time((dur - (drag?.let { (it * dur).toLong() } ?: pos)).coerceAtLeast(0)), Type.small, color = p.faint) } } }

@Composable fun PlayPause(size: Dp, fill: Color = paint.text, color: Color = paint.ground, focus: FocusRequester? = null) { val app = LocalApp.current; val s by app.player.state.collectAsState(); val r by animateFloatAsState(if (s.playing) 0.36f else 0.5f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "shape")
    Box((if (focus != null) Modifier.focusRequester(focus) else Modifier).size(size).tap(RoundedCornerShape(size * r), sink = 0.88f, grow = 1.08f) { app.platform.tick(); app.player.toggle() }.semantics { contentDescription = if (s.playing) "Pause" else "Play" }.clip(RoundedCornerShape(size * r)).background(fill), contentAlignment = Alignment.Center) {
        if (s.waiting && s.playing) CircularProgressIndicator(Modifier.size(size * 0.5f), color, strokeWidth = 3.dp) else AnimatedContent(s.playing, transitionSpec = { (scaleIn(initialScale = 0.5f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.5f) + fadeOut()) }, label = "pp") { Ic(if (it) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, size * 0.56f, color) } } }

@Composable fun Heart(t: Track, size: Dp = 44.dp, color: Color = paint.text) { val app = LocalApp.current; val d by app.library.data.collectAsState(); val on = remember(d.liked, t.id) { d.liked.any { it.id == t.id } }; val z = remember { Animatable(1f) }; val sc = rememberCoroutineScope()
    RoundB(if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (on) "Remove from liked songs" else "Like", size, size * 0.56f, if (on) Color(0xFFFF4D6D) else color, modifier = Modifier.graphicsLayer { scaleX = z.value; scaleY = z.value }) { app.library.like(t); app.platform.tick(); if (!on) sc.launch { z.animateTo(1.35f, tween(110)); z.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 400f)) } } }

@Composable fun Transport(big: Dp = 76.dp, focus: FocusRequester? = null, spread: Boolean = true) { val app = LocalApp.current; val q by app.player.queue.collectAsState(); val p = paint
    Row(Modifier.fillMaxWidth().focusGroup(), Arrangement.SpaceBetween.takeIf { spread } ?: Arrangement.Center, Alignment.CenterVertically) {
        val gap = if (spread) 0.dp else 10.dp
        RoundB(Icons.Rounded.Shuffle, if (q.shuffled) "Shuffle is on" else "Shuffle", big * 0.6f, big * 0.31f, if (q.shuffled) p.text else p.faint, if (q.shuffled) p.text.copy(0.16f) else Color.Transparent) { app.player.toggleShuffle() }; Spacer(Modifier.width(gap))
        RoundB(Icons.Rounded.SkipPrevious, "Previous", big * 0.84f, big * 0.6f) { app.player.previous() }; Spacer(Modifier.width(gap))
        PlayPause(big, focus = focus); Spacer(Modifier.width(gap))
        RoundB(Icons.Rounded.SkipNext, "Next", big * 0.84f, big * 0.6f) { app.player.next() }; Spacer(Modifier.width(gap))
        RoundB(if (q.repeat == Repeat.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat: ${q.repeat.name.lowercase()}", big * 0.6f, big * 0.31f, if (q.repeat != Repeat.Off) p.text else p.faint, if (q.repeat != Repeat.Off) p.text.copy(0.16f) else Color.Transparent) { app.player.cycleRepeat() } } }

/** The song's picture, in the way the listener likes it. */
@Composable fun StageView(t: Track, side: Dp, modifier: Modifier = Modifier) { val app = LocalApp.current; val s by app.player.state.collectAsState(); val d by app.library.data.collectAsState(); val still = LocalStill.current
    val z = animateFloatAsState(if (s.playing) 1f else 0.9f, spring(dampingRatio = 0.75f, stiffness = 260f), label = "stage")
    val turn = remember { mutableFloatStateOf(0f) }; val spins = d.settings.stage != Stage.Cover; if (spins && !still && s.playing) LaunchedEffect(Unit) { var last = withFrameMillis { it }; while (true) withFrameMillis { turn.floatValue = (turn.floatValue + (it - last) * 0.036f) % 360; last = it } }
    Box(modifier.size(side), contentAlignment = Alignment.Center) { when (d.settings.stage) {
        Stage.Cover -> Box(Modifier.fillMaxSize().graphicsLayer { scaleX = z.value; scaleY = z.value }.shadow(34.dp, RoundedCornerShape(28.dp), spotColor = Color.Black, ambientColor = Color.Black)) { AnimatedContent(t, contentKey = { it.id }, transitionSpec = { (fadeIn(tween(420)) + scaleIn(tween(420), 0.94f)) togetherWith fadeOut(tween(300)) }, label = "cover") { Art(it.art, Modifier.fillMaxSize().border(1.dp, Color.White.copy(0.12f), RoundedCornerShape(28.dp)), RoundedCornerShape(28.dp), 1200) } }
        Stage.Vinyl -> { Box(Modifier.fillMaxSize().shadow(30.dp, CircleShape, spotColor = Color.Black).graphicsLayer { rotationZ = turn.floatValue }.clip(CircleShape).drawBehind { drawCircle(Color(0xFF0C0C0E)); val r = size.minDimension / 2; for (i in 0..26) drawCircle(Color.White.copy(if (i % 4 == 0) 0.075f else 0.035f), r * (0.46f + i * 0.0195f), style = Stroke(1f)); drawCircle(Brush.sweepGradient(0f to Color.Transparent, 0.12f to Color.White.copy(0.15f), 0.24f to Color.Transparent, 0.5f to Color.Transparent, 0.62f to Color.White.copy(0.15f), 0.74f to Color.Transparent, 1f to Color.Transparent, center = center)) }, contentAlignment = Alignment.Center) { Art(t.art, Modifier.fillMaxSize(0.42f), CircleShape, 800); Box(Modifier.size(side * 0.028f).clip(CircleShape).background(Color(0xFF17171A))) }
            val arm = animateFloatAsState(if (s.playing) 22f else 0f, tween(700), label = "arm"); Canvas(Modifier.fillMaxSize()) { val o = Offset(size.width * 0.93f, size.height * 0.06f); rotate(arm.value, o) { val e = Offset(size.width * 0.90f, size.height * 0.60f); drawLine(Color(0xFFDADADF), o, e, 5.dp.toPx(), StrokeCap.Round); drawRoundRect(Color(0xFFF4F4F6), Offset(e.x - 8.dp.toPx(), e.y - 4.dp.toPx()), Size(16.dp.toPx(), 30.dp.toPx()), CornerRadius(4.dp.toPx())) }; drawCircle(Color(0xFFE8E8EC), 15.dp.toPx(), o); drawCircle(Color(0xFF8D8D96), 6.dp.toPx(), o) } }
        Stage.Orbit -> { val bars = remember { FloatArray(64) }; val smooth = remember { FloatArray(64) }; val tick = remember { mutableIntStateOf(0) }; val p = paint
            if (!still) { DisposableEffect(Unit) { Meter.watched = true; onDispose { Meter.watched = false } }; LaunchedEffect(Unit) { while (true) withFrameMillis { Meter.bars(bars); for (i in bars.indices) smooth[i] += (bars[i] - smooth[i]) * if (bars[i] > smooth[i]) 0.5f else 0.12f; tick.intValue++ } } } else for (i in smooth.indices) smooth[i] = 0.35f + 0.3f * sin(i * 0.7f)
            Canvas(Modifier.fillMaxSize()) { tick.intValue; val r = size.minDimension * 0.355f; val n = 128; for (i in 0 until n) { val v = smooth[if (i < 64) i else 127 - i]; val a = (i * 360f / n - 90) * PI.toFloat() / 180; val l = r * (0.03f + 0.34f * v); drawLine(lerp(p.glow, Color.White, 0.25f + v * 0.6f), Offset(center.x + (r + 6) * cos(a), center.y + (r + 6) * sin(a)), Offset(center.x + (r + 6 + l) * cos(a), center.y + (r + 6 + l) * sin(a)), 3.dp.toPx(), StrokeCap.Round) } }
            Art(t.art, Modifier.fillMaxSize(0.68f).graphicsLayer { rotationZ = turn.floatValue }, CircleShape, 900) } } } }

@Composable fun TitleBlock(t: Track, big: Boolean, modifier: Modifier = Modifier) { val app = LocalApp.current; Column(modifier) { T(t.title, if (big) Type.title.copy(fontSize = 30.sp, lineHeight = 34.sp) else Type.title.copy(fontSize = 24.sp, lineHeight = 29.sp), modifier = Modifier.basicMarquee(iterations = if (LocalStill.current) 0 else 2)); val a = t.artists.firstOrNull(); Box(if (a?.id != null) Modifier.tap(RoundedCornerShape(8.dp), sink = 0.98f) { app.nav.go(Page.ArtistPage(a.id, a.name)) } else Modifier) { T(t.artist, Type.head.copy(fontSize = if (big) 20.sp else 17.sp, fontWeight = FontWeight.Medium), color = paint.soft) } } }

/** "OPUS 48 kHz", or a badge when the sound is lossless. Touch it for the studio. */
@Composable fun SoundLine(t: Track) { val app = LocalApp.current; val s by app.player.state.collectAsState(); val d by app.library.data.collectAsState(); val menu = LocalMenu.current; val why = s.error
    if (why != null) Row(Modifier.tap(RoundedCornerShape(12.dp)) { app.player.resume() }.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(0.4f)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Ic(Icons.Rounded.Refresh, 18.dp, Color.White); Spacer(Modifier.width(8.dp)); T(why, Type.small, color = Color.White, lines = 3) }
    else { val st = s.stream; val text = listOfNotNull(st?.let { x -> if (t.lossless) t.quality else if (x.codec == Streams.KEPT) "Plays offline" else listOf(x.codec, if (x.kbps > 0) "${x.kbps} kbps" else "").filter { it.isNotEmpty() }.joinToString(" ") }, if (d.sound.flat) null else "Studio on").joinToString(" • ")
        Row(Modifier.height(30.dp).tap(CircleShape) { menu(Menu.StudioMenu) }.clip(CircleShape).background(Color.White.copy(0.10f)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Ic(if (t.lossless) Icons.Rounded.HighQuality else Icons.Rounded.GraphicEq, 16.dp, Color.White.copy(0.85f)); Spacer(Modifier.width(7.dp)); T(text.ifEmpty { "Sound" }, Type.small.copy(fontSize = 12.sp), color = Color.White.copy(0.85f)) } } }

/** Lyrics that move with the singer. Touch a line to hear it. */
@Composable fun LyricsView(t: Track, modifier: Modifier = Modifier, size: Float = 30f, pad: Dp = 24.dp) { val app = LocalApp.current; val l = rememberLyrics(t); val d by app.library.data.collectAsState(); val p = paint
    when (l) { Load.Busy -> Busy(modifier.padding(top = 80.dp)); is Load.Failed -> Sorry(l.why, action = null, modifier = modifier.padding(top = 60.dp)); is Load.Done -> { val ly = l.v
        if (ly == null) Sorry("No lyrics for this one yet. You can add them for everyone at lrclib.net", Icons.Rounded.MusicOff, null, modifier.padding(top = 60.dp)) else {
            val pos = rememberPosition(); val off = d.settings.lyricsOffset; val st = rememberLazyListState(); val at by remember(ly) { derivedStateOf { if (!ly.synced) -1 else ly.lines.indexOfLast { it.start <= pos.value + off + 120 } } }; var hands by remember { mutableLongStateOf(0L) }
            LaunchedEffect(st) { snapshotFlow { st.isScrollInProgress }.collect { } }
            BoxWithConstraints(modifier.nestedScroll(remember { object : NestedScrollConnection { override fun onPreScroll(available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset { if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) hands = System.currentTimeMillis(); return Offset.Zero } } })) {
                val top = maxHeight * 0.26f; val topPx = with(LocalDensity.current) { top.roundToPx() }
                LaunchedEffect(at, ly) { if (at >= 0 && System.currentTimeMillis() - hands > 3500) { val v = st.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }; if (v != null) st.animateScrollBy(v.offset.toFloat(), spring(dampingRatio = 0.92f, stiffness = 90f)) else st.scrollToItem(at) } }
                val zoom = size * d.settings.lyricsSize
                LazyColumn(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.10f to Color.Black, 0.80f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn) }, st, PaddingValues(top = if (ly.synced) top else 40.dp, bottom = maxHeight * 0.6f)) {
                    items(ly.lines.size) { i -> val line = ly.lines[i]; val far = if (at < 0) 0 else abs(i - at); val on = i == at || !ly.synced
                        val a = animateFloatAsState(if (!ly.synced) 0.95f else if (on) 1f else (0.46f - far * 0.045f).coerceAtLeast(0.16f), tween(380), label = "a"); val z = animateFloatAsState(if (on) 1f else 0.95f, spring(dampingRatio = 0.75f, stiffness = 200f), label = "z")
                        Box(Modifier.fillMaxWidth().padding(horizontal = pad - 10.dp).then(if (ly.synced) Modifier.tap(RoundedCornerShape(16.dp), sink = 0.97f) { hands = 0; app.player.seek((line.start - off).coerceAtLeast(0)); app.player.resume() } else Modifier).padding(horizontal = 10.dp, vertical = if (ly.synced) (zoom * 0.30f).dp else 3.dp).graphicsLayer { alpha = a.value; scaleX = z.value; scaleY = z.value; transformOrigin = TransformOrigin(0f, 0.5f) }) {
                            if (line.text.isEmpty()) { if (ly.synced) T(if (on) "•  •  •" else "", Type.title.copy(fontSize = (zoom * 0.7f).sp)) } else LineView(line, on && ly.synced, pos, off, if (ly.synced) zoom else zoom * 0.66f) } }
                    item { T("Lyrics from ${ly.source}", Type.small, color = p.faint, modifier = Modifier.padding(start = pad, top = 30.dp)) } } } } } } }

/** One line; the light runs through it at the pace of the voice. */
@Composable private fun LineView(line: Line, on: Boolean, pos: State<Long>, off: Int, size: Float) { val style = LocalTextStyle.current.merge(Type.title.copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp, letterSpacing = (-size * 0.018f).sp)); var lay by remember(line, size) { mutableStateOf<TextLayoutResult?>(null) }
    val ends = remember(line) { if (line.words.isEmpty()) null else { var n = 0; val s = line.words.joinToString("") { it.text }; val lead = s.length - s.trimStart().length; line.words.map { n += it.text.length; (n - lead).coerceIn(0, line.text.length) } } }
    Text(line.text, style = style, color = if (on) Color.White.copy(0.42f) else Color.White, onTextLayout = { lay = it }, modifier = if (!on) Modifier else Modifier.drawWithContent { drawContent(); val l = lay ?: return@drawWithContent; val t = pos.value + off
        // How many letters have been sung, with parts of one.
        val c: Float = if (ends == null) { val d = (line.end - line.start).coerceIn(600, 7000) * 0.88f; ((t - line.start) / d).coerceIn(0f, 1f) * line.text.length } else { val i = line.words.indexOfLast { it.start <= t }; if (i < 0) 0f else { val w = line.words[i]; val from = if (i == 0) 0 else ends[i - 1]; from + (ends[i] - from) * ((t - w.start).toFloat() / (w.end - w.start).coerceAtLeast(60)).coerceIn(0f, 1f) } }
        for (r in 0 until l.lineCount) { val a = l.getLineStart(r); val b = l.getLineEnd(r, true); if (c <= a) break; val left = l.getLineLeft(r); val x = if (c >= b) l.getLineRight(r) + 20 else { val k = c.toInt().coerceIn(a, b); val x0 = l.getHorizontalPosition(k, true); val x1 = if (k + 1 >= b) l.getLineRight(r) else l.getHorizontalPosition(k + 1, true); x0 + (x1 - x0) * (c - k) }
            clipRect(left - 4, l.getLineTop(r), x + 0.01f, l.getLineBottom(r)) { drawText(l, Color.White) }
            if (c < b) { val soft = size * 0.5f * density; clipRect(x, l.getLineTop(r), x + soft, l.getLineBottom(r)) { drawText(l, Brush.horizontalGradient(listOf(Color.White, Color.White.copy(0f)), x, x + soft)) } } } }) }

/** What plays next. Drag the handle to change the order. */
@Composable fun QueueView(modifier: Modifier = Modifier, pad: Dp = 20.dp) { val app = LocalApp.current; val q by app.player.queue.collectAsState(); val st = rememberLazyListState(); val p = paint; val d by app.library.data.collectAsState()
    var held by remember { mutableIntStateOf(-1) }; var shift by remember { mutableFloatStateOf(0f) }; LaunchedEffect(q.current?.id) { if (held < 0 && q.index >= 0) st.animateScrollToItem((q.index).coerceAtLeast(0)) }
    Column(modifier) { Row(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { T("Up next", Type.head); if (q.from.isNotEmpty()) T("From ${q.from}", Type.small, color = p.soft) }
            if (LocalForm.current != Form.Tv) { Pill(if (d.settings.autoplay) "Endless on" else "Endless off", Icons.Rounded.AllInclusive) { app.library.settings { it.copy(autoplay = !it.autoplay) } }; Spacer(Modifier.width(8.dp)); RoundB(Icons.AutoMirrored.Rounded.PlaylistAdd, "Save as playlist", 40.dp) { app.library.create(q.from.ifEmpty { "Queue" }, q.tracks); app.say("Saved as a playlist") } } }
        LazyColumn(Modifier.fillMaxSize().focusGroup(), st, PaddingValues(bottom = 40.dp)) { items(q.tracks.size, key = { "$it-${q.tracks[it].id}" }) { i -> val t = q.tracks[i]; val lift = held == i
            Box(Modifier.zIndex(if (lift) 1f else 0f).graphicsLayer { translationY = if (lift) shift else 0f; alpha = if (i < q.index) 0.5f else 1f }) { SongRow(t, if (lift) Modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(0.5f)) else Modifier, pad = pad, trailing = if (LocalForm.current == Form.Tv) ({}) else ({ if (i != q.index) RoundB(Icons.Rounded.Close, "Remove from the queue", 38.dp, 18.dp, p.faint) { app.player.remove(i) }
                Box(Modifier.size(44.dp).semantics { contentDescription = "Drag to move" }.pointerInput(i, q.tracks.size) { detectDragGestures({ held = i; shift = 0f }, { val h = st.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1; val to = (i + (shift / h).roundToInt()).coerceIn(q.tracks.indices); held = -1; shift = 0f; if (to != i) app.player.move(i, to) }, { held = -1; shift = 0f }) { c, a -> c.consume(); shift += a.y } }, contentAlignment = Alignment.Center) { Ic(Icons.Rounded.DragHandle, 22.dp, p.faint) } })) { app.player.jump(i) } } } } } }

/** The player over the whole screen. */
@Composable fun NowPlaying(tones: Tones?, modifier: Modifier = Modifier, close: () -> Unit) { val app = LocalApp.current; val q by app.player.queue.collectAsState(); val t = q.current ?: return; val nav = app.nav; val form = LocalForm.current; val menu = LocalMenu.current; val s by app.player.state.collectAsState()
    val ly = rememberLyrics(t); val has = (ly as? Load.Done)?.v?.synced == true
    Box(modifier.fillMaxSize()) { Fluid(tones); OnStage { BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { val w = maxWidth; val h = maxHeight; val wide = w > 720.dp && w > h * 1.05f; val f = remember { FocusRequester() }
        if (form == Form.Tv) LaunchedEffect(Unit) { delay(120); runCatching { f.requestFocus() } }
        val top = @Composable { m: Modifier -> Row(m.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { RoundB(Icons.Rounded.KeyboardArrowDown, "Close the player", 46.dp, 30.dp, onClick = close); Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { T("PLAYING FROM", Type.tag, color = paint.faint); T(q.from.ifEmpty { "Your music" }, Type.small.copy(fontWeight = FontWeight.SemiBold)) }; RoundB(Icons.Rounded.MoreHoriz, "More", 46.dp, 26.dp) { menu(Menu.ForSong(t, playing = true)) } } }
        val tools = @Composable { Row(Modifier.fillMaxWidth().focusGroup(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            @Composable fun B(i: ImageVector, l: String, on: Boolean, f: () -> Unit) = RoundB(i, l, 48.dp, 24.dp, if (on) Color.Black else Color.White.copy(0.86f), if (on) Color.White else Color.Transparent, onClick = f)
            B(Icons.Rounded.Lyrics, "Lyrics", nav.side == "lyrics") { nav.side = if (nav.side == "lyrics") null else "lyrics" }
            B(Icons.Rounded.Tune, "Studio", false) { menu(Menu.StudioMenu) }
            B(Icons.Rounded.Bedtime, "Sleep timer", s.sleepAt != null || s.sleepAfterSong) { menu(Menu.Sleep) }
            if (form != Form.Tv) B(if (app.downloads.has(t.id)) Icons.Rounded.DownloadDone else Icons.Rounded.Download, "Download", false) { app.downloads.add(listOf(t)) }
            B(Icons.AutoMirrored.Rounded.QueueMusic, "Up next", nav.side == "queue") { nav.side = if (nav.side == "queue") null else "queue" } } }
        if (wide) Column { top(Modifier); Row(Modifier.weight(1f).padding(horizontal = if (form == Form.Tv) 48.dp else 36.dp)) {
            val showing = nav.side != null || has; val side = min((h - 400.dp).value, (w * 0.40f).value).coerceIn(150f, 520f).dp
            Column(Modifier.weight(if (showing) 0.9f else 1f).fillMaxHeight(), Arrangement.Center, Alignment.CenterHorizontally) { StageView(t, side); Spacer(Modifier.height(24.dp)); Column(Modifier.width(max(side.value, 380f).dp)) { Row(verticalAlignment = Alignment.CenterVertically) { TitleBlock(t, false, Modifier.weight(1f)); Heart(t, 48.dp) }; Spacer(Modifier.height(10.dp)); WaveBar(); Spacer(Modifier.height(6.dp)); Transport(66.dp, f); Spacer(Modifier.height(8.dp)); tools(); Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { SoundLine(t) } } }
            if (showing) { Spacer(Modifier.width(48.dp)); Box(Modifier.weight(1.1f).fillMaxHeight()) { if (nav.side == "queue") QueueView(Modifier.padding(top = 10.dp)) else LyricsView(t, size = if (h > 900.dp) 40f else 34f) } } } }
        else { val view = nav.side; Column(Modifier.pointerInput(Unit) { var y = 0f; detectVerticalDragGestures({ y = 0f }, { if (y > 90.dp.toPx()) close() else if (y < -90.dp.toPx()) nav.side = "queue" }) { _, d -> y += d } }) { top(Modifier)
            AnimatedContent(view, Modifier.weight(1f), transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(200)) }, label = "view") { v -> when (v) { "queue" -> Column { Small(t); QueueView(Modifier.weight(1f)) }; "lyrics" -> Column { Small(t); LyricsView(t, Modifier.weight(1f)) }
                else -> Column(Modifier.fillMaxSize().padding(horizontal = 26.dp), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) { val side = min((w - 52.dp).value, (h - 420.dp).value).coerceIn(140f, 560f).dp; StageView(t, side, Modifier.tap(RoundedCornerShape(28.dp), sink = 0.98f, ring = false, label = "Show lyrics") { nav.side = "lyrics" })
                    Column { Row(verticalAlignment = Alignment.CenterVertically) { TitleBlock(t, w > 500.dp, Modifier.weight(1f)); Heart(t, 50.dp) }; if (has) { val pos = rememberPosition(200); val l = (ly as Load.Done).v!!; val now by remember(l) { derivedStateOf { l.lines.lastOrNull { it.start <= pos.value + 150 }?.text.orEmpty() } }; Spacer(Modifier.height(12.dp)); Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(10.dp), sink = 0.98f) { nav.side = "lyrics" }, verticalAlignment = Alignment.CenterVertically) { AnimatedContent(now, Modifier.weight(1f, false), transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) }, label = "line") { T(it.ifEmpty { "♪" }, Type.item.copy(fontSize = 16.sp)) }; Ic(Icons.AutoMirrored.Rounded.KeyboardArrowRight, 20.dp, paint.faint) } } } } } }
            Column(Modifier.padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) { WaveBar(); Spacer(Modifier.height(8.dp)); Transport(if (h > 700.dp) 78.dp else 64.dp, f); Spacer(Modifier.height(10.dp)); SoundLine(t); Spacer(Modifier.height(8.dp)); tools(); Spacer(Modifier.height(10.dp)) } } } } } } }
@Composable private fun Small(t: Track) = Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Art(t.art, Modifier.size(58.dp), RoundedCornerShape(12.dp), 240); Spacer(Modifier.width(14.dp)); TitleBlock(t, false, Modifier.weight(1f)); Heart(t, 46.dp) }
