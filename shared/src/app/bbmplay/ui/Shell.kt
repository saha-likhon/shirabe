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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.*

/** The whole app, in the shape that fits the screen. */
@Composable
fun BbmApp(app: Bbm, form: Form = app.platform.form, still: Boolean = false, start: Menu? = null) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = form == Form.Tv || maxWidth > 740.dp
    CompositionLocalProvider(LocalApp provides app) {
        val q by app.player.queue.collectAsState(); val playing = rememberTones(q.current?.art); val page = app.nav.current.page
        // An album's page takes the album's colours, everything else those of the song that plays.
        val here = when (page) { is Page.Opened -> rememberTones(page.card.art); is Page.ArtistPage -> rememberTones(page.art); else -> null }
        BbmTheme(app, form, wide, here ?: playing, still) {
            var menu by remember { mutableStateOf(start) }; val haze = remember { HazeState() }
            LaunchedEffect(app.updates.shown) { if (app.updates.shown) { menu = Menu.Update; app.updates.shown = false } }
            CompositionLocalProvider(LocalMenu provides { menu = it }, LocalHaze provides haze) {
                Box(Modifier.fillMaxSize().onPreviewKeyEvent { e -> if (menu != null) false else shortcut(app, form, e) }) {
                    when { form == Form.Tv -> TvShell(app); wide -> WideShell(app); else -> PhoneShell(app) }
                    AnimatedVisibility(app.nav.open && q.current != null, enter = slideInVertically(spring(0.9f, 320f)) { it } + fadeIn(tween(150)), exit = slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(260))) { NowPlaying(playing, Modifier.pointerInput(Unit) { detectTapGestures { } }) { app.nav.open = false } }
                    MenuHost(menu) { menu = null }
                    Toasts(app)
                }
            }
        }
    }
}

private fun shortcut(app: Bbm, form: Form, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    val cmd = e.isCtrlPressed || e.isMetaPressed
    when (e.key) {
        Key.MediaPlayPause -> app.player.toggle(); Key.MediaPlay -> app.player.resume(); Key.MediaPause -> app.player.pause(); Key.MediaNext -> app.player.next(); Key.MediaPrevious -> app.player.previous()
        Key.MediaFastForward -> app.player.seek(app.player.positionMs + 10_000); Key.MediaRewind -> app.player.seek((app.player.positionMs - 10_000).coerceAtLeast(0))
        Key.Escape, Key.Back -> return app.nav.back()
        Key.DirectionRight -> if (cmd) app.player.next() else return false
        Key.DirectionLeft -> if (cmd) app.player.previous() else if (e.isAltPressed) app.nav.back() else return false
        Key.DirectionUp -> if (cmd) app.player.volume((app.library.data.value.settings.volume + 0.05f).coerceAtMost(1f)) else return false
        Key.DirectionDown -> if (cmd) app.player.volume((app.library.data.value.settings.volume - 0.05f).coerceAtLeast(0f)) else return false
        Key.F, Key.K -> if (cmd) app.nav.go(Page.Search) else return false
        Key.L -> if (cmd) { app.nav.side = "lyrics"; app.nav.open = true } else return false
        Key.P -> if (cmd) app.player.toggle() else return false
        else -> return false
    }
    return true
}

/** The pages, each remembering where it was scrolled to. */
@Composable
private fun Pages(app: Bbm, modifier: Modifier = Modifier) {
    val keep = rememberSaveableStateHolder(); val now = app.nav.current; val still = LocalStill.current; val tv = LocalForm.current == Form.Tv
    AnimatedContent(now, modifier, transitionSpec = { if (still) EnterTransition.None togetherWith ExitTransition.None else { val d = if (app.nav.forward) 1 else -1; (fadeIn(tween(220, 40)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 14 * d }) togetherWith (fadeOut(tween(130))) } }, contentKey = { it.key }, label = "page") { e ->
        keep.SaveableStateProvider(e.key) {
            val f = remember { FocusRequester() }
            if (tv) LaunchedEffect(Unit) { repeat(12) { delay(120); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
            Box(if (tv) Modifier.focusRequester(f).focusRestorer().focusGroup() else Modifier) { PageView(e.page) }
        }
    }
}

private class Tab(val page: Page, val name: String, val icon: ImageVector)
private val tabs = listOf(Tab(Page.Home, "Home", Icons.Rounded.Home), Tab(Page.Explore, "Explore", Icons.Rounded.Explore), Tab(Page.Mine, "Library", Icons.Rounded.LibraryMusic), Tab(Page.Search, "Search", Icons.Rounded.Search))

@Composable
private fun PhoneShell(app: Bbm) {
    val haze = LocalHaze.current!!; val q by app.player.queue.collectAsState(); val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(); val head = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(); val p = paint
    val typing = WindowInsets.ime.asPaddingValues().calculateBottomPadding() > 100.dp
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(haze)) { Aurora(); CompositionLocalProvider(LocalHead provides head, LocalFoot provides foot + 74.dp + if (q.current != null) 72.dp else 0.dp) { Pages(app) }
            Box(Modifier.fillMaxWidth().height(head + 10.dp).background(Brush.verticalGradient(listOf(p.ground.copy(0.85f), Color.Transparent)))) }
        AnimatedVisibility(!typing, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, p.ground.copy(0.75f)))).padding(horizontal = 14.dp).padding(bottom = foot + 8.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                AnimatedVisibility(q.current != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) { MiniPlayer(app) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.weight(1f).height(62.dp).glass(CircleShape).padding(5.dp)) { tabs.take(3).forEach { TabB(app, it, Modifier.weight(1f)) } }
                    Box(Modifier.size(62.dp).tap(CircleShape, sink = 0.9f) { app.nav.go(Page.Search) }.semantics { contentDescription = "Search" }.glass(CircleShape), contentAlignment = Alignment.Center) { Ic(Icons.Rounded.Search, 27.dp, if (app.nav.tab == Page.Search) p.accent else p.text) }
                }
            }
        }
    }
}
@Composable
private fun TabB(app: Bbm, t: Tab, modifier: Modifier) {
    val on = app.nav.tab == t.page; val p = paint; val c by animateColorAsState(if (on) p.accent else p.soft, label = "tab"); val b by animateColorAsState(if (on) p.text.copy(0.11f) else Color.Transparent, label = "tab")
    Column(modifier.fillMaxHeight().tap(CircleShape, sink = 0.93f, role = Role.Tab) { app.nav.go(t.page) }.semantics { selected = on }.clip(CircleShape).background(b), Arrangement.Center, Alignment.CenterHorizontally) { Ic(t.icon, 24.dp, c); T(t.name, Type.tag.copy(letterSpacing = 0.sp), color = c) }
}

/** The song at the foot of the page. Sweep sideways for the next one, upwards for the player. */
@Composable
private fun MiniPlayer(app: Bbm) {
    val q by app.player.queue.collectAsState(); val s by app.player.state.collectAsState(); val t = q.current ?: return; val p = paint; val sc = rememberCoroutineScope(); val x = remember { Animatable(0f) }; val sh = RoundedCornerShape(23.dp); val pos by rememberPosition(500)
    Box(Modifier.fillMaxWidth().height(63.dp).tap(sh, sink = 0.98f, label = "Open the player") { app.nav.open = true }
        .pointerInput(Unit) { detectVerticalDragGestures { _, d -> if (d < -14) app.nav.open = true } }
        .pointerInput(Unit) { detectHorizontalDragGestures(onDragEnd = { sc.launch { val v = x.value; if (abs(v) > 80.dp.toPx()) { app.platform.tick(); if (v < 0) app.player.next() else app.player.previous() }; x.animateTo(0f, spring(0.8f, 500f)) } }, onDragCancel = { sc.launch { x.animateTo(0f) } }) { c, d -> c.consume(); sc.launch { x.snapTo(x.value + d * 0.8f) } } }.glass(sh)) {
        val dur = app.player.durationMs
        Canvas(Modifier.fillMaxSize()) { if (dur > 0) drawRect(Brush.horizontalGradient(listOf(p.glow.copy(0.10f), p.glow.copy(0.28f)), 0f, size.width * pos / dur), size = Size(size.width * (pos.toFloat() / dur).coerceIn(0f, 1f), size.height)) }
        Row(Modifier.fillMaxSize().padding(start = 9.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).graphicsLayer { translationX = x.value; alpha = 1f - (abs(x.value) / 500f).coerceIn(0f, 0.7f) }, verticalAlignment = Alignment.CenterVertically) { Art(t.art, Modifier.size(45.dp), RoundedCornerShape(14.dp), 200, if (t.live) Icons.Rounded.Radio else Icons.Rounded.MusicNote); Spacer(Modifier.width(12.dp)); Column { T(t.title, Type.item); T(s.error ?: t.artist, Type.small, color = if (s.error != null) p.accent else p.soft) } }
            Heart(t, 42.dp); PlayPause(42.dp, Color.Transparent, p.text); RoundB(Icons.Rounded.SkipNext, "Next", 42.dp, 27.dp) { app.player.next() }
        }
    }
}

@Composable
private fun WideShell(app: Bbm) {
    val haze = LocalHaze.current!!; val q by app.player.queue.collectAsState(); val p = paint; val d by app.library.data.collectAsState(); val head = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(); val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize()) { val slim = maxWidth < 1000.dp; val side = app.nav.side; val room = maxWidth > 1180.dp && side != null && q.current != null
        Box(Modifier.fillMaxSize().hazeSource(haze)) { Aurora()
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(if (slim) 84.dp else 232.dp).fillMaxHeight().background(p.ground.copy(0.35f)).padding(horizontal = 12.dp).padding(top = head + 16.dp)) {
                    Row(Modifier.padding(start = if (slim) 8.dp else 8.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) { Logo(40.dp); if (!slim) { Spacer(Modifier.width(12.dp)); T("BBM-play", Type.head) } }
                    tabs.forEach { SideB(it.icon, it.name, app.nav.tab == it.page && app.nav.stack.size == 1, slim) { app.nav.go(it.page) } }
                    Spacer(Modifier.height(10.dp)); Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(1.dp).background(p.line)); Spacer(Modifier.height(10.dp))
                    SideB(Icons.Rounded.Tune, "Studio", app.nav.current.page == Page.Studio, slim) { app.nav.go(Page.Studio) }; SideB(Icons.Rounded.Radio, "Radio", app.nav.current.page == Page.RadioPage, slim) { app.nav.go(Page.RadioPage) }; SideB(Icons.Rounded.Favorite, "Liked songs", app.nav.current.page == Page.Mine2("liked"), slim) { app.nav.go(Page.Mine2("liked")) }
                    if (!slim) LazyColumn(Modifier.weight(1f).padding(top = 6.dp)) { items(d.playlists.size) { i -> val pl = d.playlists[i]; Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(12.dp)) { app.nav.go(Page.OwnList(pl.id)) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Cover(pl, 34.dp); Spacer(Modifier.width(12.dp)); T(pl.name, Type.small, color = p.soft) } } } else Spacer(Modifier.weight(1f))
                    SideB(Icons.Rounded.Settings, "Settings", app.nav.current.page == Page.SettingsPage, slim) { app.nav.go(Page.SettingsPage) }
                    Spacer(Modifier.height(foot + if (q.current != null) 108.dp else 14.dp))
                }
                CompositionLocalProvider(LocalHead provides head + 6.dp, LocalFoot provides foot + if (q.current != null) 104.dp else 0.dp) { Pages(app, Modifier.weight(1f).fillMaxHeight()) }
                if (room) Box(Modifier.width(380.dp).fillMaxHeight().background(p.ground.copy(0.35f)).padding(top = head + 14.dp, bottom = 104.dp)) { val t = q.current!!; if (side == "queue") QueueView() else if (p.dark) LyricsView(t, size = 24f) else Box(Modifier.padding(end = 12.dp).clip(RoundedCornerShape(26.dp))) { Fluid(rememberTones(t.art)); LyricsView(t, size = 24f) } }
            } }
        AnimatedVisibility(q.current != null, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) { PlayerBar(app, slim, room || maxWidth > 1180.dp, Modifier.padding(start = 12.dp, end = 12.dp, bottom = foot + 12.dp)) } }
}
@Composable
private fun SideB(i: ImageVector, name: String, on: Boolean, slim: Boolean, go: () -> Unit) { val p = paint; Row(Modifier.fillMaxWidth().height(46.dp).tap(RoundedCornerShape(15.dp), role = Role.Tab, onClick = go).semantics { selected = on; contentDescription = name }.clip(RoundedCornerShape(15.dp)).background(if (on) p.text.copy(0.10f) else Color.Transparent).padding(horizontal = 14.dp), if (slim) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) { Ic(i, 23.dp, if (on) p.accent else p.soft); if (!slim) { Spacer(Modifier.width(15.dp)); T(name, Type.item, color = if (on) p.text else p.soft) } } }

@Composable
private fun PlayerBar(app: Bbm, slim: Boolean, panel: Boolean, modifier: Modifier) {
    val q by app.player.queue.collectAsState(); val t = q.current ?: return; val p = paint; val d by app.library.data.collectAsState(); val s by app.player.state.collectAsState(); val menu = LocalMenu.current; val nav = app.nav; val pos by rememberPosition(500)
    fun side(w: String) { if (panel) nav.side = if (nav.side == w) null else w else { nav.side = w; nav.open = true } }
    Row(modifier.fillMaxWidth().height(84.dp).glass(RoundedCornerShape(28.dp)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Art(t.art, Modifier.size(58.dp).tap(RoundedCornerShape(16.dp), grow = 1.04f, label = "Open the player") { nav.open = true }, RoundedCornerShape(16.dp), 240, if (t.live) Icons.Rounded.Radio else Icons.Rounded.MusicNote); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f, false).tap(RoundedCornerShape(10.dp), sink = 0.99f, label = "Open the player") { nav.open = true }) { T(t.title, Type.item); T(s.error ?: t.artist, Type.small, color = if (s.error != null) p.accent else p.soft) }; Heart(t, 42.dp) }
        Column(Modifier.weight(1.3f).widthIn(max = 620.dp), horizontalAlignment = Alignment.CenterHorizontally) { Transport(44.dp, spread = false); Row(verticalAlignment = Alignment.CenterVertically) { T(time(pos), Type.tag, color = p.faint); WaveBar(Modifier.weight(1f).padding(horizontal = 10.dp), slim = true); T(if (t.live) "LIVE" else time(app.player.durationMs), Type.tag, color = p.faint) } }
        Row(Modifier.weight(1f), Arrangement.End, Alignment.CenterVertically) {
            if (t.lossless && !slim) { Tag(if ("24" in t.quality.orEmpty()) "HI-RES" else "LOSSLESS"); Spacer(Modifier.width(6.dp)) }
            RoundB(Icons.Rounded.Lyrics, "Lyrics", 40.dp, 21.dp, if (nav.side == "lyrics" && panel) p.accent else p.soft) { side("lyrics") }; RoundB(Icons.AutoMirrored.Rounded.QueueMusic, "Up next", 40.dp, 22.dp, if (nav.side == "queue" && panel) p.accent else p.soft) { side("queue") }; if (!slim) RoundB(Icons.Rounded.Tune, "Studio", 40.dp, 21.dp, if (d.sound.flat) p.soft else p.accent) { menu(Menu.StudioMenu) }
            if (app.platform.form == Form.Desk) { val v = d.settings.volume; var was by remember { mutableFloatStateOf(1f) }; RoundB(if (v == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, "Mute", 40.dp, 21.dp, p.soft) { if (v > 0) { was = v; app.player.volume(0f) } else app.player.volume(was) }
                Slide(v, 0f..1f, "Volume", Modifier.width(if (slim) 70.dp else 110.dp).pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Scroll) { val y = e.changes.first().scrollDelta.y; app.player.volume((app.library.data.value.settings.volume - y * 0.04f).coerceIn(0f, 1f)) } } } }, step = 0.05f, thick = 5.dp) { app.player.volume(it) } }
            RoundB(Icons.Rounded.OpenInFull, "Open the player", 40.dp, 18.dp, p.soft) { nav.open = true } }
    }
}

/** For the sofa: a rail on the left, large pages, and the song along the bottom. */
@Composable
private fun TvShell(app: Bbm) {
    val q by app.player.queue.collectAsState(); val p = paint; var open by remember { mutableStateOf(false) }; val w by animateDpAsState(if (open) 210.dp else 82.dp, tween(200), label = "rail")
    val list = tabs + listOf(Tab(Page.RadioPage, "Radio", Icons.Rounded.Radio), Tab(Page.Studio, "Studio", Icons.Rounded.Tune), Tab(Page.SettingsPage, "Settings", Icons.Rounded.Settings))
    Box(Modifier.fillMaxSize()) { Aurora(strength = 1.3f)
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(w).fillMaxHeight().onFocusChanged { open = it.hasFocus }.focusRestorer().focusGroup().padding(horizontal = 14.dp, vertical = 26.dp), Arrangement.spacedBy(5.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.padding(start = 5.dp)) { Logo(42.dp) }; if (open) { Spacer(Modifier.width(12.dp)); T("BBM-play", Type.head.copy(fontSize = 18.sp)) } }; Spacer(Modifier.height(14.dp))
                list.forEach { t -> val on = if (t.page in Tabs) app.nav.tab == t.page && app.nav.stack.size == 1 else app.nav.current.page == t.page; Row(Modifier.fillMaxWidth().height(48.dp).tap(RoundedCornerShape(16.dp), role = Role.Tab) { app.nav.go(t.page) }.semantics { selected = on; contentDescription = t.name }.clip(RoundedCornerShape(16.dp)).background(if (on) p.text.copy(0.13f) else Color.Transparent).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Ic(t.icon, 25.dp, if (on) p.accent else p.soft); if (open) { Spacer(Modifier.width(15.dp)); T(t.name, Type.item, color = if (on) p.text else p.soft) } } } }
            Column(Modifier.weight(1f).fillMaxHeight()) { CompositionLocalProvider(LocalHead provides 14.dp, LocalFoot provides 10.dp) { Pages(app, Modifier.weight(1f).fillMaxWidth()) }
                val t = q.current; if (t != null) { val pos by rememberPosition(1000); val dur = app.player.durationMs; Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 40.dp, bottom = 20.dp, top = 8.dp).height(70.dp).focusGroup().clip(RoundedCornerShape(24.dp)).background(p.high).drawBehind { if (dur > 0) drawRect(p.glow.copy(0.22f), size = Size(size.width * (pos.toFloat() / dur).coerceIn(0f, 1f), size.height)) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).tap(RoundedCornerShape(17.dp), sink = 0.99f, label = "Open the player") { app.nav.open = true }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) { Art(t.art, Modifier.size(46.dp), RoundedCornerShape(12.dp), 200); Spacer(Modifier.width(14.dp)); Column { T(t.title, Type.item); T(t.artist, Type.small, color = p.soft) } }
                    RoundB(Icons.Rounded.SkipPrevious, "Previous", 46.dp, 28.dp) { app.player.previous() }; PlayPause(48.dp, Color.Transparent, p.text); RoundB(Icons.Rounded.SkipNext, "Next", 46.dp, 28.dp) { app.player.next() } } } }
        } }
}

@Composable
private fun BoxScope.Toasts(app: Bbm) = Column(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { app.toasts.takeLast(2).forEach { (k, t) -> key(k) { val v = remember { MutableTransitionState(false) }.apply { targetState = true }; AnimatedVisibility(v, enter = fadeIn() + slideInVertically { -it } + scaleIn(initialScale = 0.9f)) { Box(Modifier.widthIn(max = 420.dp).padding(horizontal = 24.dp).shadow(16.dp, CircleShape).clip(CircleShape).background(paint.text).padding(horizontal = 20.dp, vertical = 12.dp)) { T(t, Type.item.copy(fontSize = 14.sp), color = paint.ground, lines = 2) } } } } }

/** The player as a small card that stays on top of other windows. */
@Composable
fun SmallPlayer(app: Bbm, large: () -> Unit) = CompositionLocalProvider(LocalApp provides app) { val q by app.player.queue.collectAsState(); val t = q.current; val tones = rememberTones(t?.art)
    BbmTheme(app, Form.Desk, false, tones) { Box(Modifier.fillMaxSize().padding(4.dp).clip(RoundedCornerShape(24.dp))) { Fluid(tones); OnStage { Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Art(t?.art, Modifier.size(98.dp).tap(RoundedCornerShape(17.dp), label = "Open the large window", onClick = large), RoundedCornerShape(17.dp), 300); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { T(t?.title ?: "BBM-play", Type.item); T(t?.artist.orEmpty(), Type.small, color = paint.soft); WaveBar(slim = true); Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) { RoundB(Icons.Rounded.SkipPrevious, "Previous", 34.dp, 24.dp) { app.player.previous() }; PlayPause(36.dp); RoundB(Icons.Rounded.SkipNext, "Next", 34.dp, 24.dp) { app.player.next() }; RoundB(Icons.Rounded.OpenInFull, "Large window", 34.dp, 16.dp, onClick = large) } } } } } } }
