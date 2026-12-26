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

/** Something that can be pressed: by finger, mouse, keyboard or a TV's remote. It gives way, and shows where the remote is. */
fun Modifier.tap(shape: Shape = RoundedCornerShape(14.dp), sink: Float = 0.96f, grow: Float = 1f, ring: Boolean = true, hold: (() -> Unit)? = null, label: String? = null, role: Role? = Role.Button, enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val i = remember { MutableInteractionSource() }; val down by i.collectIsPressedAsState(); val focused by i.collectIsFocusedAsState(); val over by i.collectIsHoveredAsState()
    val keys = LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard || LocalForm.current == Form.Tv
    val lit = focused && keys; val p = paint
    val z = animateFloatAsState(if (down) sink else if (lit) grow else 1f, spring(dampingRatio = 0.7f, stiffness = 700f), label = "tap")
    val glow = animateFloatAsState(if (lit) 1f else if (over) 0.35f else 0f, tween(140), label = "over")
    this.graphicsLayer { scaleX = z.value; scaleY = z.value }
        .drawWithContent { drawContent(); val g = glow.value; if (g > 0f) { val o = shape.createOutline(size, layoutDirection, this)
            if (!lit || !ring) drawOutline(o, p.text.copy(alpha = 0.10f * g)); if (lit && ring) drawOutline(o, p.text.copy(alpha = g), style = Stroke(2.5.dp.toPx())) } }
        .combinedClickable(i, null, enabled, label, role, onLongClick = hold, onClick = onClick)
        .let { m -> if (hold != null) m.pointerInput(hold) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; hold() } } } } else m }
}

val LocalHaze = staticCompositionLocalOf<HazeState?> { null }
/** Frosted glass with a rim that catches the light. On a TV, and when glass is off, it is a plain dark pane. */
fun Modifier.glass(shape: Shape, strong: Boolean = false): Modifier = composed {
    val p = paint; val h = LocalHaze.current; val on = h != null && LocalApp.current.platform.blurs && LocalForm.current != Form.Tv && LocalApp.current.library.data.collectAsState().value.settings.glass
    val tint = if (p.dark) lerp(lerp(p.ground, Color.White, 0.09f), p.glow, 0.07f) else lerp(Color.White, p.glow, 0.04f)
    val m = if (on) clip(shape).hazeEffect(h) { blurRadius = 30.dp; noiseFactor = 0f; backgroundColor = p.ground; tints = listOf(HazeTint(tint.copy(alpha = if (strong) 0.82f else 0.66f))) } else clip(shape).background(tint.copy(alpha = 0.97f))
    m.drawWithCache { val b = Brush.verticalGradient(listOf(Color.White.copy(if (p.dark) 0.07f else 0.5f), Color.Transparent), endY = size.height * 0.6f); onDrawWithContent { drawRect(b); drawContent() } }
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(if (p.dark) 0.30f else 0.9f), Color.White.copy(if (p.dark) 0.05f else 0.3f), p.glow.copy(0.30f)), Offset.Zero, Offset.Infinite), shape)
}

@Composable fun T(text: String, style: TextStyle = Type.body, modifier: Modifier = Modifier, color: Color = paint.text, lines: Int = 1, weight: FontWeight? = null, align: androidx.compose.ui.text.style.TextAlign? = null) =
    Text(text, modifier, color = color, style = LocalTextStyle.current.merge(style), maxLines = lines, overflow = TextOverflow.Ellipsis, fontWeight = weight ?: style.fontWeight, textAlign = align)
@Composable fun Ic(i: ImageVector, size: Dp = 24.dp, color: Color = paint.text, modifier: Modifier = Modifier, label: String? = null) = Icon(i, label, modifier.size(size), tint = color)

@Composable
fun RoundB(i: ImageVector, label: String, size: Dp = 44.dp, icon: Dp = size * 0.52f, color: Color = paint.text, fill: Color = Color.Transparent, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.size(size).tap(CircleShape, sink = 0.86f, onClick = onClick).semantics { contentDescription = label }.clip(CircleShape).background(fill), contentAlignment = Alignment.Center) { Ic(i, icon, color) }

@Composable
fun Pill(text: String, icon: ImageVector? = null, filled: Boolean = false, big: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = paint; val sh = CircleShape
    Row(modifier.height(if (big) 48.dp else 38.dp).tap(sh, onClick = onClick).clip(sh).then(if (filled) Modifier.background(p.accent) else Modifier.background(p.high.part(0.86f)).border(1.dp, p.line, sh)).padding(horizontal = if (big) 22.dp else 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        val c = if (filled) p.onAccent else p.text
        if (icon != null) { Ic(icon, if (big) 22.dp else 18.dp, c); if (text.isNotEmpty()) Spacer(Modifier.width(8.dp)) }
        if (text.isNotEmpty()) T(text, Type.item.copy(fontSize = if (big) 15.sp else 13.5.sp), color = c, modifier = Modifier.weight(1f, false))
    }
}
/** A choice among several, side by side; the chosen one is lit. */
@Composable
fun Chips(items: List<String>, chosen: Int, modifier: Modifier = Modifier, pad: Dp = side(), onPick: (Int) -> Unit) = LazyRow(modifier.focusGroup(), contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    items(items.size) { i -> val on = i == chosen; val p = paint; val c by animateColorAsState(if (on) p.text else p.high.part(0.8f), label = "chip")
        Box(Modifier.height(36.dp).tap(CircleShape, role = Role.Tab) { onPick(i) }.semantics { selected = on }.clip(CircleShape).background(c).border(1.dp, if (on) Color.Transparent else p.line, CircleShape).padding(horizontal = 15.dp), contentAlignment = Alignment.Center) { T(items[i], Type.item.copy(fontSize = 13.5.sp), color = if (on) p.ground else p.text) } }
}
@Composable fun side(): Dp = if (LocalForm.current == Form.Tv) 40.dp else if (LocalWide.current) 32.dp else 20.dp

@Composable
fun Art(url: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp), px: Int = 544, icon: ImageVector = Icons.Rounded.MusicNote, at: Alignment = Alignment.Center) {
    val p = paint; val app = LocalApp.current
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(lerp(p.high, p.glow, 0.22f), p.high))), contentAlignment = Alignment.Center) {
        BoxWithConstraints(contentAlignment = Alignment.Center) { Ic(icon, (maxWidth * 0.34f).coerceAtMost(64.dp), p.text.copy(alpha = 0.32f)) }
        if (url != null) AsyncImage(resolveArt(app, url, px), null, Modifier.fillMaxSize(), alignment = at, contentScale = ContentScale.Crop)
    }
}

/** Three bars that dance on the song that plays. */
@Composable fun Dancing(size: Dp = 18.dp, color: Color = Color.White) { val still = LocalStill.current; val st by LocalApp.current.player.state.collectAsState()
    val t = if (still || !st.playing) remember { mutableFloatStateOf(0.6f) } else rememberInfiniteTransition(label = "dance").animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "dance")
    Canvas(Modifier.size(size)) { val w = this.size.width / 5; for (i in 0..2) { val h = this.size.height * (0.3f + 0.65f * abs(sin(t.value * (1.6f + i * 0.45f) + i * 1.7f))); drawRoundRect(color, Offset(i * 2 * w, this.size.height - h), Size(w, h), CornerRadius(w / 2)) } } }

@Composable fun Tag(text: String, color: Color = paint.accent) = Box(Modifier.clip(RoundedCornerShape(5.dp)).background(color.copy(0.16f)).padding(horizontal = 5.dp, vertical = 1.5.dp)) { T(text, Type.tag, color = color) }
@Composable fun Marks(t: Track) { if (t.explicit) { Box(Modifier.size(15.dp).clip(RoundedCornerShape(3.5.dp)).background(paint.faint.copy(0.55f)), contentAlignment = Alignment.Center) { T("E", Type.tag.copy(fontSize = 9.sp, letterSpacing = 0.sp), color = paint.ground) }; Spacer(Modifier.width(6.dp)) }
    if (t.lossless) { Tag(if ("24" in t.quality.orEmpty()) "HI-RES" else "LOSSLESS"); Spacer(Modifier.width(6.dp)) } }

@Composable
fun SongRow(t: Track, modifier: Modifier = Modifier, number: Int? = null, art: Boolean = true, sub: String? = null, pad: Dp = side(), trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val app = LocalApp.current; val p = paint; val q by app.player.queue.collectAsState(); val now = q.current?.id == t.id; val menu = LocalMenu.current; val d by app.library.data.collectAsState()
    Row(modifier.fillMaxWidth().padding(horizontal = pad - 8.dp).tap(RoundedCornerShape(16.dp), sink = 0.985f, hold = { menu(Menu.ForSong(t)) }, onClick = onClick).clip(RoundedCornerShape(16.dp)).background(if (now) p.glow.copy(0.13f) else Color.Transparent).padding(start = 8.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (number != null) Box(Modifier.width(34.dp), contentAlignment = Alignment.Center) { if (now && !art) Dancing(16.dp, p.accent) else T("$number", Type.item, color = p.faint) }
        if (art) Box { Art(t.art, Modifier.size(52.dp), RoundedCornerShape(11.dp), 160, if (t.live) Icons.Rounded.Radio else Icons.Rounded.MusicNote); if (now) Box(Modifier.matchParentSize().clip(RoundedCornerShape(11.dp)).background(Color.Black.copy(0.5f)), contentAlignment = Alignment.Center) { Dancing() } }
        Spacer(Modifier.width(if (art || number == null) 13.dp else 6.dp))
        Column(Modifier.weight(1f)) { T(t.title, Type.item, color = if (now) p.accent else p.text)
            Row(verticalAlignment = Alignment.CenterVertically) { Marks(t); if (d.downloads.containsKey(t.id)) { Ic(Icons.Rounded.DownloadForOffline, 15.dp, p.accent); Spacer(Modifier.width(5.dp)) }; T(sub ?: listOf(t.artist, t.album?.name.orEmpty()).filter { it.isNotEmpty() }.joinToString(" • "), Type.small, color = p.soft) } }
        if (t.seconds > 0 && trailing == null && LocalWide.current) T(time(t.seconds * 1000L), Type.small, color = p.faint, modifier = Modifier.padding(horizontal = 10.dp))
        if (trailing != null) trailing() else if (LocalForm.current != Form.Tv) RoundB(Icons.Rounded.MoreHoriz, "More for ${t.title}", 42.dp, 21.dp, p.soft) { menu(Menu.ForSong(t)) }
    }
}
fun time(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

@Composable
fun TileView(c: Card, w: Dp, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) { val app = LocalApp.current; val menu = LocalMenu.current; val round = c.kind == Kind.Artist; val sh: Shape = if (round) CircleShape else RoundedCornerShape(20.dp)
    Column(modifier.width(w), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
        Box(Modifier.tap(sh, grow = 1.05f, hold = { menu(Menu.ForCard(c)) }) { onClick?.invoke() ?: app.open(c) }.semantics { contentDescription = c.title }) { Art(c.art, Modifier.size(w), sh, 544, icon(c.kind)); if (c.kind == Kind.Concert) Box(Modifier.padding(10.dp)) { Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(0.6f)).padding(horizontal = 6.dp, vertical = 3.dp)) { T("FLAC", Type.tag, color = Color.White) } } }
        Spacer(Modifier.height(9.dp)); T(c.title, Type.item.copy(fontSize = 14.sp), lines = if (round) 1 else 2); if (c.subtitle.isNotEmpty()) T(c.subtitle.removePrefix("Album • ").removePrefix("Playlist • "), Type.small.copy(fontSize = 12.5.sp), color = paint.soft)
    } }
fun icon(k: Kind) = when (k) { Kind.Album -> Icons.Rounded.Album; Kind.Artist -> Icons.Rounded.Person; Kind.Playlist -> Icons.AutoMirrored.Rounded.QueueMusic; Kind.Concert -> Icons.Rounded.Stadium; Kind.Podcast -> Icons.Rounded.Podcasts }

@Composable
fun Heading(text: String, strap: String? = null, modifier: Modifier = Modifier, pad: Dp = side(), more: (() -> Unit)? = null) = Row(modifier.fillMaxWidth().padding(horizontal = pad - 8.dp).then(if (more != null) Modifier.tap(RoundedCornerShape(12.dp), sink = 0.98f, onClick = more) else Modifier).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f, false)) { if (strap != null) T(strap.uppercase(), Type.tag, color = paint.accent, modifier = Modifier.padding(bottom = 3.dp)); T(text, Type.head, modifier = Modifier.semantics { heading() }) }
    if (more != null) Ic(Icons.AutoMirrored.Rounded.KeyboardArrowRight, 24.dp, paint.faint, Modifier.padding(start = 3.dp))
}

/** A shelf: songs stand in stacks of four, everything else in one row. */
@Composable
fun ShelfView(s: Shelf, tile: Dp = tile(), more: (() -> Unit)? = null) { val app = LocalApp.current; val form = LocalForm.current
    val songs = s.entries.filterIsInstance<Song>().map { it.track }
    Column(Modifier.fillMaxWidth()) {
        Heading(s.title, s.strap, more = more ?: s.more?.let { m -> { app.nav.go(if (m.browse.startsWith("UC")) Page.ArtistPage(m.browse, s.title) else if (m.browse.startsWith("VL")) Page.Opened(Card(Kind.Playlist, m.browse, s.title, params = m.params)) else Page.Listing(s.title, m)) } }.takeIf { form != Form.Tv || s.more != null })
        Spacer(Modifier.height(8.dp))
        if (songs.size > s.entries.size / 2 && songs.size > 5 && songs.none { it.video && it.art.orEmpty().contains("ytimg") && songs.size < 24 }) {
            val st = rememberLazyListState(); val rows = 4
            BoxWithConstraints { val cw = if (maxWidth > 700.dp) 380.dp else maxWidth * 0.88f
                LazyRow(Modifier.focusGroup(), st, PaddingValues(horizontal = side() - 8.dp), flingBehavior = rememberSnapFlingBehavior(st)) { items(songs.chunked(rows).size) { c -> Column(Modifier.width(cw)) { songs.chunked(rows)[c].forEachIndexed { r, t -> val i = c * rows + r; SongRow(t, pad = 8.dp, number = (s.entries.getOrNull(i) as? Song)?.rank) { app.player.play(songs, i, s.title) } } } } } }
        } else LazyRow(Modifier.focusGroup(), contentPadding = PaddingValues(horizontal = side()), horizontalArrangement = Arrangement.spacedBy(if (form == Form.Tv) 20.dp else 15.dp)) {
            items(s.entries.size) { i -> when (val e = s.entries[i]) { is Tile -> TileView(e.card, tile); is Song -> VideoTile(e.track, tile * 1.35f) { app.player.playRadio(e.track, s.title) } } } }
    }
}
@Composable fun tile(): Dp = when { LocalForm.current == Form.Tv -> 158.dp; LocalWide.current -> 176.dp; else -> 154.dp }
@Composable fun VideoTile(t: Track, w: Dp, onClick: () -> Unit) { val menu = LocalMenu.current; val sq = !t.video; Column(Modifier.width(if (sq) w / 1.35f else w)) { Art(t.art, Modifier.tap(RoundedCornerShape(18.dp), grow = 1.05f, hold = { menu(Menu.ForSong(t)) }, onClick = onClick).fillMaxWidth().aspectRatio(if (sq) 1f else 16 / 9f), RoundedCornerShape(18.dp)); Spacer(Modifier.height(9.dp)); T(t.title, Type.item.copy(fontSize = 14.sp), lines = 2); T(t.artist, Type.small.copy(fontSize = 12.5.sp), color = paint.soft) } }

@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, icon: ImageVector? = Icons.Rounded.Search, lines: Int = 1, secret: Boolean = false, focus: FocusRequester? = null, action: ImeAction = ImeAction.Search, end: (@Composable () -> Unit)? = null, onDone: () -> Unit = {}, onChange: (String) -> Unit) { val p = paint; var on by remember { mutableStateOf(false) }
    Row(modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(p.high.part(0.9f)).border(1.5.dp, if (on) p.accent else p.line, RoundedCornerShape(26.dp)).padding(start = 17.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Ic(icon, 22.dp, p.soft); Spacer(Modifier.width(12.dp)) }
        BasicTextField(value, onChange, Modifier.weight(1f).padding(vertical = 14.dp).then(if (focus != null) Modifier.focusRequester(focus) else Modifier).onFocusChanged { on = it.isFocused }.semantics { contentDescription = hint }.onPreviewKeyEvent { if (it.key == Key.Enter && lines == 1) { if (it.type == KeyEventType.KeyDown) onDone(); true } else false }, singleLine = lines == 1, maxLines = lines, textStyle = LocalTextStyle.current.merge(Type.item.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium)).copy(color = p.text), cursorBrush = SolidColor(p.accent),
            visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None, keyboardOptions = KeyboardOptions(imeAction = if (lines == 1) action else ImeAction.Default), keyboardActions = KeyboardActions { onDone() }, decorationBox = { f -> Box { if (value.isEmpty()) T(hint, Type.item.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = p.faint); f() } })
        if (value.isNotEmpty() && lines == 1) RoundB(Icons.Rounded.Close, "Clear", 40.dp, 20.dp, p.soft) { onChange("") }
        end?.invoke()
    } }

/** A slider that answers fingers, the mouse and the arrow keys. */
@Composable
fun Slide(value: Float, range: ClosedFloatingPointRange<Float>, label: String, modifier: Modifier = Modifier, step: Float = (range.endInclusive - range.start) / 20, middle: Float? = null, thick: Dp = 6.dp, onDone: () -> Unit = {}, onChange: (Float) -> Unit) { val p = paint; val now by rememberUpdatedState(value); val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone); var focus by remember { mutableStateOf(false) }; var hold by remember { mutableStateOf(false) }
    val fat = animateFloatAsState(if (hold || focus) 1.7f else 1f, spring(stiffness = 600f), label = "fat")
    Canvas(modifier.fillMaxWidth().height(36.dp).onFocusChanged { focus = it.isFocused }.onPreviewKeyEvent { e -> val d = when (e.key) { Key.DirectionLeft -> -step; Key.DirectionRight -> step; else -> 0f }; if (d != 0f) { if (e.type == KeyEventType.KeyDown) change((now + d).coerceIn(range)) else done(); true } else false }.focusable()
        .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, range); setProgress { change(it.coerceIn(range)); true } }
        .pointerInput(range) { detectTapGestures { o -> change((range.start + (o.x / size.width) * (range.endInclusive - range.start)).coerceIn(range)); done() } }
        .pointerInput(range) { detectHorizontalDragGestures({ hold = true }, { hold = false; done() }, { hold = false }) { c, _ -> c.consume(); change((range.start + (c.position.x / size.width).coerceIn(0f, 1f) * (range.endInclusive - range.start))) } }) {
        val h = thick.toPx() * fat.value; val y = size.height / 2; fun x(v: Float) = size.width * ((v - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        drawRoundRect(p.text.copy(0.16f), Offset(0f, y - h / 2), Size(size.width, h), CornerRadius(h)); val a = x(middle ?: range.start); val b = x(value)
        drawRoundRect(Brush.horizontalGradient(listOf(p.second, p.glow), 0f, size.width), Offset(min(a, b), y - h / 2), Size(abs(b - a), h), CornerRadius(h)); drawCircle(Color.White, h * 0.95f + 2.dp.toPx(), Offset(b.coerceIn(h, size.width - h), y))
    } }
@Composable fun Switch(on: Boolean) { val p = paint; val x by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 700f), label = "switch"); Canvas(Modifier.size(48.dp, 28.dp)) { drawRoundRect(lerp(p.text.copy(0.2f), p.accent, x.coerceIn(0f, 1f)), cornerRadius = CornerRadius(size.height)); drawCircle(lerp(Color.White, p.onAccent, x.coerceIn(0f, 1f)), size.height / 2 - 4.dp.toPx(), Offset(size.height / 2 + (size.width - size.height) * x, size.height / 2)) } }

@Composable fun Busy(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { val p = paint; val still = LocalStill.current; val t = if (still) remember { mutableFloatStateOf(1f) } else rememberInfiniteTransition(label = "busy").animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "busy")
    Canvas(Modifier.size(46.dp, 30.dp).semantics { contentDescription = "Loading" }) { val w = size.width / 9; for (i in 0..4) { val h = size.height * (0.28f + 0.72f * ((sin(t.value + i * 0.8f) + 1) / 2)); drawRoundRect(p.warm, Offset(i * 2 * w, (size.height - h) / 2), Size(w, h), CornerRadius(w / 2)) } } }
/** Grey shapes where the shelves will be. */
@Composable fun Ghosts() { val p = paint; val still = LocalStill.current; val a = if (still) remember { mutableFloatStateOf(0.7f) } else rememberInfiniteTransition(label = "ghost").animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "ghost"); val w = tile(); val s = side()
    Column(Modifier.graphicsLayer { alpha = a.value }.semantics { contentDescription = "Loading" }) { repeat(3) { Box(Modifier.padding(start = s, top = 26.dp, bottom = 14.dp).size(170.dp, 20.dp).clip(CircleShape).background(p.high)); Row(Modifier.wrapContentWidth(Alignment.Start, true).padding(start = s), horizontalArrangement = Arrangement.spacedBy(15.dp)) { repeat(10) { Box(Modifier.size(w).clip(RoundedCornerShape(20.dp)).background(p.high)) } } } } }
@Composable fun Sorry(why: String, icon: ImageVector = Icons.Rounded.CloudOff, action: String? = "Try again", modifier: Modifier = Modifier, again: () -> Unit = {}) = Column(modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(84.dp).clip(CircleShape).background(paint.high), contentAlignment = Alignment.Center) { Ic(icon, 38.dp, paint.accent) }; Spacer(Modifier.height(18.dp)); T(why, Type.item, lines = 4, align = androidx.compose.ui.text.style.TextAlign.Center, color = paint.soft, modifier = Modifier.widthIn(max = 420.dp)); if (action != null) { Spacer(Modifier.height(18.dp)); Pill(action, onClick = again) } }

/** The colours of the song behind the page, drifting slowly. */
/** A slow clock for backgrounds. It stands still with the music, and a few steps a second are enough for what moves this slowly. */
@Composable fun drift(ms: Int, to: Float, steps: Int): State<Float> { val s by LocalApp.current.player.state.collectAsState(); val v = remember { mutableFloatStateOf(0f) }
    if (s.playing) LaunchedEffect(Unit) { var last = withFrameMillis { it }; while (true) { kotlinx.coroutines.delay(1000L / steps); withFrameMillis { now -> v.floatValue = (v.floatValue + to * (now - last).coerceAtMost(200) / ms) % to; last = now } } }
    return v }

@Composable fun Aurora(modifier: Modifier = Modifier, strength: Float = 1f, moving: Boolean = true) { val p = paint; val go = moving && !LocalStill.current && LocalForm.current != Form.Tv; val t = if (go) drift(48_000, 2 * PI.toFloat(), 15) else remember { mutableFloatStateOf(0.8f) }
    Canvas(modifier.fillMaxSize()) { drawRect(p.ground); val a = (if (p.dark) 0.30f else 0.20f) * strength; val m = max(size.width, size.height * 0.7f)
        fun spot(c: Color, x: Float, y: Float, r: Float, al: Float) = drawRect(Brush.radialGradient(listOf(c.copy(alpha = al), c.copy(alpha = al * 0.45f), c.copy(alpha = 0f)), Offset(x * size.width, y * size.height), r * m))
        val v = t.value; spot(p.glow, 0.12f + 0.08f * sin(v), -0.02f + 0.04f * cos(v), 0.62f, a); spot(p.second, 0.95f + 0.06f * cos(v * 2), 0.10f + 0.06f * sin(v), 0.55f, a * 0.85f); spot(p.second, 0.25f + 0.1f * sin(v + 2), 1.02f, 0.5f, a * 0.4f) } }
