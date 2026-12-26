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
import java.time.*
import androidx.compose.ui.input.nestedscroll.*

/** The whole app, in the shape that fits the screen: a closed flip phone, a passport-shaped one, an open fold, a tablet, a window, a television. */
@Composable
fun BbmApp(app: Bbm, form: Form = app.platform.form, still: Boolean = false, start: Menu? = null) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val low = maxHeight < 560.dp && form != Form.Tv; val wide = form == Form.Tv || maxWidth >= 600.dp && maxHeight >= 330.dp
    CompositionLocalProvider(LocalApp provides app) {
        val q by app.player.queue.collectAsState(); val playing = rememberTones(q.current?.art); val page = app.nav.current.page
        // An album's page takes the album's colours, everything else those of the song that plays.
        val here = when (page) { is Page.Opened -> rememberTones(page.card.art); is Page.ArtistPage -> rememberTones(page.art); else -> null }
        BbmTheme(app, form, wide, here ?: playing, still, low) {
            var menu by remember { mutableStateOf(start) }; val haze = remember { HazeState() }; val tv = form == Form.Tv; val root = remember { FocusRequester() }
            LaunchedEffect(app.updates.shown) { if (app.updates.shown) { menu = Menu.Update; app.updates.shown = false } }
            // When a pane closes, the remote is back where it was before.
            SideEffect { if (app.nav.menu != (menu != null)) app.nav.menu = menu != null }
            val covered = menu != null || app.nav.open && q.current != null || app.nav.spot; var was by remember { mutableStateOf(false) }; if (tv) LaunchedEffect(covered) { if (!covered && was) repeat(30) { delay(60); if (app.nav.page?.invoke() == true || app.nav.page == null && runCatching { root.requestFocus() }.getOrDefault(false)) { was = false; return@LaunchedEffect } }; was = covered }
            CompositionLocalProvider(LocalMenu provides { menu = it }, LocalHaze provides haze) {
                Box(Modifier.fillMaxSize().onPreviewKeyEvent { e -> if (menu != null) false else shortcut(app, form, e) }) {
                    // The page steps back a little while the player lies over it.
                    val away by animateFloatAsState(if (app.nav.open && q.current != null) 1f else 0f, if (still) snap() else Springs.soft, label = "away")
                    Box(Modifier.fillMaxSize().then(if (tv) Modifier.focusRequester(root).focusRestorer().focusGroup() else Modifier.graphicsLayer { if (away > 0.001f) { val z = 1f - 0.05f * away; scaleX = z; scaleY = z; alpha = 1f - 0.5f * away } })) { when { tv -> TvShell(app); wide -> WideShell(app); else -> PhoneShell(app) } }
                    AnimatedVisibility(app.nav.open && q.current != null, enter = slideInVertically(spring(0.88f, 260f)) { it } + fadeIn(tween(120)), exit = slideOutVertically(spring(1f, 420f)) { it } + fadeOut(tween(300))) { NowPlaying(playing, (if (app.nav.open) Modifier.stay() else Modifier).pointerInput(Unit) { detectTapGestures { } }) { app.nav.open = false } }
                    Spotlight(app)
                    MenuHost(menu) { menu = null }
                    Island(app)
                }
            }
        }
    }
}
/** Arrow keys don't leave this pane. */
fun Modifier.stay(): Modifier = focusProperties { onExit = { cancelFocusChange() } }.focusGroup()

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
        Key.F, Key.K -> if (cmd) { app.nav.open = false; app.nav.spot = !app.nav.spot } else return false
        Key.L -> if (cmd) { app.nav.side = "lyrics"; app.nav.open = true } else return false
        Key.P -> if (cmd) app.player.toggle() else return false
        else -> return false
    }
    return true
}

/** The pages, each remembering where it was scrolled to and what the remote was on. */
@Composable
private fun Pages(app: Bbm, modifier: Modifier = Modifier) {
    val keep = rememberSaveableStateHolder(); val now = app.nav.current; val still = LocalStill.current; val tv = LocalForm.current == Form.Tv
    AnimatedContent(now, modifier, transitionSpec = { if (still) EnterTransition.None togetherWith ExitTransition.None else { val d = if (app.nav.forward) 1 else -1; (fadeIn(tween(200, 30)) + slideInHorizontally(spring(0.92f, 380f)) { it / 12 * d }) togetherWith (fadeOut(tween(110)) + slideOutHorizontally(tween(180)) { -it / 40 * d }) } }, contentKey = { it.key }, label = "page") { e ->
        keep.SaveableStateProvider(e.key) {
            val f = remember { FocusRequester() }
            val spot = remember { mutableStateOf<FocusRequester?>(null, neverEqualPolicy()) }
            if (tv) { val enter = remember { { val s = spot.value; s != null && runCatching { s.requestFocus() }.getOrDefault(false) || runCatching { f.requestFocus() }.getOrDefault(false) } }; DisposableEffect(e.key) { app.nav.page = enter; onDispose { if (app.nav.page === enter) app.nav.page = null } }; LaunchedEffect(Unit) { app.nav.waits = true; repeat(330) { delay(90); if (!app.nav.waits) return@LaunchedEffect; if (runCatching { f.requestFocus() }.getOrDefault(false)) { app.nav.waits = false; return@LaunchedEffect } } } }
            Box(if (tv) Modifier.focusRequester(f).focusRestorer().focusGroup() else Modifier) { CompositionLocalProvider(LocalSpot provides if (tv) spot else null) { PageView(e.page) } }
        }
    }
}

private class Tab(val page: Page, val name: String, val icon: ImageVector)
private val tabs = listOf(Tab(Page.Home, "Home", Icons.Rounded.Home), Tab(Page.Explore, "Explore", Icons.Rounded.Explore), Tab(Page.Mine, "Library", Icons.Rounded.LibraryMusic), Tab(Page.Search, "Search", Icons.Rounded.Search))

/** One hand, one pane of glass. While the page is read the bars draw together into a single line; on small screens they always are. */
@Composable
private fun PhoneShell(app: Bbm) {
    val haze = LocalHaze.current!!; val q by app.player.queue.collectAsState(); val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(); val head = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(); val p = paint; val low = LocalLow.current; val den = LocalDensity.current
    val typing = WindowInsets.ime.asPaddingValues().calculateBottomPadding() > 100.dp; val song = q.current != null; val still = LocalStill.current
    var small by remember { mutableStateOf(false) }; LaunchedEffect(app.nav.current.key) { small = false }
    val watch = remember { object : NestedScrollConnection { var sum = 0f; override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { val d = consumed.y; if (d != 0f) { if (d > 0 != sum > 0) sum = 0f; sum += d; if (sum < -with(den) { 36.dp.toPx() }) small = true else if (sum > with(den) { 20.dp.toPx() }) small = false }; if (available.y > 0) small = false; return Offset.Zero } } }
    val one = song && (small || low); val m = animateFloatAsState(if (one) 1f else 0f, if (still) snap() else spring(0.78f, 330f), label = "bars")
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(haze)) { Aurora(); CompositionLocalProvider(LocalHead provides head, LocalFoot provides foot + 74.dp + if (song && !low) 72.dp else 0.dp) { Pages(app, Modifier.nestedScroll(watch)) }
            Box(Modifier.fillMaxWidth().height(head + 10.dp).background(Brush.verticalGradient(listOf(p.ground.copy(0.9f), p.ground.copy(0f))))) }
        AnimatedVisibility(!typing, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to p.ground.copy(0f), 0.22f to p.ground.copy(0.86f), 0.5f to p.ground.copy(0.97f), 1f to p.ground)).padding(horizontal = 14.dp).padding(bottom = foot + 8.dp, top = 12.dp)) {
                val up = animateFloatAsState(if (song) 1f else 0f, if (still) snap() else Springs.soft, label = "song")
                Layout({ TabBar(app, m) { small = false }; Box(Modifier.size(60.dp).tap(CircleShape, sink = 0.9f) { app.nav.spot = true }.semantics { contentDescription = "Search"; selected = app.nav.tab == Page.Search }.glass(CircleShape), contentAlignment = Alignment.Center) { Ic(Icons.Rounded.Search, 26.dp, if (app.nav.tab == Page.Search) p.accent else p.text) }; Box(Modifier.graphicsLayer { alpha = up.value.coerceIn(0f, 1f) }) { if (song) MiniPlayer(app, one) } }, Modifier.widthIn(max = 620.dp).align(Alignment.BottomCenter)) { l, c ->
                    val w = c.maxWidth; val k = m.value.coerceIn(-0.05f, 1.05f); val b = 60.dp.roundToPx(); val gap = 9.dp.roundToPx(); fun mix(a: Int, z: Int) = (a + (z - a) * k).roundToInt()
                    val find = l[1].measure(Constraints.fixed(b, b)); val bar = l[0].measure(Constraints.fixed(mix(w - b - gap, b).coerceAtLeast(b), b)); val song2 = l[2].measure(Constraints.fixed(mix(w, w - 2 * (b + gap)).coerceAtLeast(b), b)); val rise = ((b + gap) * (1 - k) * up.value).roundToInt().coerceAtLeast(0)
                    layout(w, b + rise) { bar.place(0, rise); find.place(w - b, rise); song2.place(mix(0, b + gap), 0) } }
            }
        }
    }
}
/** The tabs; the lit field slides between them. Drawn together, only the present one is left, and a touch opens them again. */
@Composable
private fun TabBar(app: Bbm, m: State<Float>, open: () -> Unit) { val p = paint; val l = tabs.take(3); val at = l.indexOfFirst { it.page == app.nav.tab }; val s = rememberStretch(at.coerceAtLeast(0).toFloat()); val lit = animateFloatAsState(if (at >= 0) 1f else 0f, label = "lit"); val closed by remember { derivedStateOf { m.value > 0.5f } }; val low = LocalLow.current
    Box(Modifier.fillMaxSize().glass(CircleShape)) {
        if (!closed) Row(Modifier.fillMaxSize().graphicsLayer { alpha = (1 - m.value * 2f).coerceIn(0f, 1f) }.padding(5.dp).drawBehind { val w = size.width / l.size; drawRoundRect(p.text.copy(0.10f * lit.value), Offset(s.from * w, 0f), Size((s.to - s.from + 1) * w, size.height), CornerRadius(size.height / 2)) }) { l.forEach { TabB(app, it, Modifier.weight(1f)) } }
        else Box(Modifier.fillMaxSize().graphicsLayer { alpha = (m.value * 2f - 1f).coerceIn(0f, 1f) }.tap(CircleShape, sink = 0.9f, label = "Pages") { val i = l.indexOfFirst { it.page == app.nav.tab }; app.platform.tick(); if (i < 0) app.nav.go(l[0].page) else if (low) app.nav.go(l[(i + 1) % l.size].page); open() }, contentAlignment = Alignment.Center) { Ic((l.getOrNull(at) ?: l[0]).icon, 26.dp, p.accent) } } }
@Composable
private fun TabB(app: Bbm, t: Tab, modifier: Modifier) {
    val on = app.nav.tab == t.page; val p = paint; val c by animateColorAsState(if (on) p.accent else p.soft, label = "tab"); val z = remember { Animatable(1f) }; LaunchedEffect(on) { if (on) { z.snapTo(0.82f); z.animateTo(1f, Springs.pop) } }
    Column(modifier.fillMaxHeight().tap(CircleShape, sink = 0.93f, role = Role.Tab) { app.platform.tick(); app.nav.go(t.page) }.semantics { selected = on }.clip(CircleShape), Arrangement.Center, Alignment.CenterHorizontally) { Ic(t.icon, 24.dp, c, Modifier.graphicsLayer { scaleX = z.value; scaleY = z.value }); T(t.name, Type.tag.copy(letterSpacing = 0.sp), color = c) }
}

/** The song at the foot of the page. Sweep sideways for the next one, upwards for the player. */
@Composable
private fun MiniPlayer(app: Bbm, small: Boolean) {
    val q by app.player.queue.collectAsState(); val s by app.player.state.collectAsState(); val t = q.current ?: return; val p = paint; val sc = rememberCoroutineScope(); val x = remember { Animatable(0f) }; val sh = CircleShape; val pos = rememberPosition(500)
    Box(Modifier.fillMaxSize().tap(sh, sink = 0.98f, label = "Open the player") { app.nav.open = true }
        .pointerInput(Unit) { detectVerticalDragGestures { _, d -> if (d < -14) app.nav.open = true } }
        .pointerInput(Unit) { detectHorizontalDragGestures(onDragEnd = { sc.launch { val v = x.value; if (abs(v) > 70.dp.toPx()) { app.platform.tick(); x.animateTo(if (v < 0) -size.width.toFloat() else size.width.toFloat(), tween(120)); if (v < 0) app.player.next() else app.player.previous(); x.snapTo(if (v < 0) size.width * 0.5f else -size.width * 0.5f) }; x.animateTo(0f, Springs.settle) } }, onDragCancel = { sc.launch { x.animateTo(0f) } }) { c, d -> c.consume(); sc.launch { x.snapTo(x.value + d * 0.8f) } } }.glass(sh)) {
        val dur = app.player.durationMs
        Row(Modifier.fillMaxSize().padding(start = 7.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).graphicsLayer { translationX = x.value; alpha = 1f - (abs(x.value) / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f) }, verticalAlignment = Alignment.CenterVertically) {
                // The song's way round its own picture.
                Box(Modifier.size(46.dp).drawBehind { val w = 2.5.dp.toPx(); val v = if (dur > 0) (pos.value.toFloat() / dur).coerceIn(0f, 1f) else 0f; val o = Offset(w / 2, w / 2); val z = Size(size.width - w, size.height - w); drawArc(p.text.copy(0.14f), 0f, 360f, false, o, z, style = Stroke(w)); drawArc(p.accent, -90f, 360f * v, false, o, z, style = Stroke(w, cap = StrokeCap.Round)) }, contentAlignment = Alignment.Center) { Art(t.art, Modifier.size(37.dp), CircleShape, 200, if (t.live) Icons.Rounded.Radio else Icons.Rounded.MusicNote) }
                Spacer(Modifier.width(11.dp)); Column { T(t.title, Type.item.copy(fontSize = if (small) 14.sp else 15.sp)); T(s.error ?: t.artist, Type.small, color = if (s.error != null) p.accent else p.soft) } }
            if (!small) Heart(t, 42.dp); PlayPause(42.dp, Color.Transparent, p.text); if (!small) RoundB(Icons.Rounded.SkipNext, "Next", 42.dp, 27.dp) { app.player.next() }
        }
    }
}

/** A tablet, an open fold, a window: a pane of glass on the left, the page, and the song along the foot. */
@Composable
private fun WideShell(app: Bbm) {
    val haze = LocalHaze.current!!; val q by app.player.queue.collectAsState(); val p = paint; val d by app.library.data.collectAsState(); val low = LocalLow.current; val desk = app.platform.form == Form.Desk
    val head = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(); val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dir = LocalLayoutDirection.current; val cut = WindowInsets.displayCutout.union(WindowInsets.navigationBars).asPaddingValues(); val l = cut.calculateLeftPadding(dir); val r = cut.calculateRightPadding(dir)
    BoxWithConstraints(Modifier.fillMaxSize()) { val slim = maxWidth < 1000.dp || d.settings.slim; val side = app.nav.side.takeIf { it != "cover" }; val room = maxWidth > 1180.dp && side != null && q.current != null; val still = LocalStill.current
        val w by animateDpAsState(if (slim) 68.dp else 226.dp, if (still) snap() else spring(0.82f, 340f), label = "pane"); val m = if (low) 8.dp else 12.dp; val bar = if (low) 60.dp else 80.dp; val lift = if (q.current != null) bar + m else 0.dp
        Box(Modifier.fillMaxSize().hazeSource(haze)) { Aurora()
            Row(Modifier.fillMaxSize().padding(start = l + m + w, end = r)) {
                CompositionLocalProvider(LocalHead provides head + if (low) 0.dp else 8.dp, LocalFoot provides foot + lift + m) { Pages(app, Modifier.weight(1f).fillMaxHeight()) }
                AnimatedVisibility(room, enter = expandHorizontally(spring(0.9f, 320f)) + fadeIn(), exit = shrinkHorizontally(spring(1f, 420f)) + fadeOut()) { val t = q.current; Box(Modifier.width(380.dp).fillMaxHeight().padding(top = head + m, bottom = foot + lift + m, end = m).clip(RoundedCornerShape(26.dp)).then(if (side == "lyrics") Modifier else Modifier.background(p.panel.part(0.7f)).border(1.dp, p.line, RoundedCornerShape(26.dp)))) { if (t != null) { if (side == "queue") QueueView(Modifier.padding(top = 10.dp)) else { Fluid(rememberTones(t.art)); OnStage { LyricsView(t, size = 24f) } } } } }
            } }
        if (q.current != null) Box(Modifier.align(Alignment.BottomCenter).padding(start = l + w).fillMaxWidth().height(foot + lift + m + 14.dp).background(Brush.verticalGradient(0f to p.ground.copy(0f), 0.3f to p.ground.copy(0.90f), 1f to p.ground)))
        SidePane(app, slim, desk, Modifier.padding(start = l + m, top = head + m, bottom = foot + m).width(w).fillMaxHeight())
        AnimatedVisibility(q.current != null, Modifier.align(Alignment.BottomEnd).padding(start = l + m + w, end = r), enter = fadeIn() + slideInVertically(spring(0.86f, 260f)) { it }, exit = fadeOut() + slideOutVertically { it }) { PlayerBar(app, this@BoxWithConstraints.maxWidth - w, bar, room || this@BoxWithConstraints.maxWidth > 1180.dp, Modifier.padding(start = m, end = m, bottom = foot + m)) } }
}
/** Pages, playlists, and at the foot a little sea that rises with today's listening. */
@Composable
private fun SidePane(app: Bbm, slim: Boolean, desk: Boolean, modifier: Modifier) { val p = paint; val d by app.library.data.collectAsState(); val hist by app.library.history.collectAsState(); val low = LocalLow.current
    val list = tabs.take(3) + listOf(Tab(Page.RadioPage, "Radio", Icons.Rounded.Radio), Tab(Page.Studio, "Studio", Icons.Rounded.Tune), Tab(Page.Mine2("liked"), "Liked songs", Icons.Rounded.Favorite), Tab(Page.SettingsPage, "Settings", Icons.Rounded.Settings))
    val at = list.indexOfFirst { it.page == app.nav.current.page }.let { if (it >= 0) it else list.indexOfFirst { t -> t.page == app.nav.tab } }; val row = if (low) 40.dp else 44.dp; val s = rememberStretch(at.coerceAtLeast(0).toFloat()); val split = 13.dp
    val today = remember(hist.size) { app.library.lookBack(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()).seconds / 60 }
    Column(modifier.shadow(if (p.dark) 24.dp else 14.dp, RoundedCornerShape(26.dp), spotColor = Color.Black.copy(0.35f), ambientColor = Color.Black.copy(0.2f)).glass(RoundedCornerShape(26.dp)).padding(top = if (low) 6.dp else 10.dp)) {
        if (!low) { val fold = { app.library.settings { it.copy(slim = !it.slim) } }; Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp), contentAlignment = Alignment.Center) { if (slim) Crest(Modifier.tap(CircleShape, label = "Open the side pane", onClick = fold), 46.dp, words = false) else Crest(Modifier.fillMaxWidth(), 50.dp) { RoundB(Icons.AutoMirrored.Rounded.MenuOpen, "Fold the side pane", 34.dp, 19.dp, p.faint, onClick = fold) } } }
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp).fillMaxWidth().height(40.dp).tap(RoundedCornerShape(13.dp), sink = 0.98f, label = "Search") { app.nav.spot = true }.clip(RoundedCornerShape(13.dp)).background(p.text.copy(0.07f)).padding(horizontal = 13.dp), if (slim) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) { Ic(Icons.Rounded.Search, 20.dp, p.soft); if (!slim) { Spacer(Modifier.width(12.dp)); T("Search", Type.item, Modifier.weight(1f), p.soft); if (desk) T("Ctrl K", Type.tag.copy(letterSpacing = 0.sp), color = p.faint) } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 10.dp).drawBehind { if (at < 0) return@drawBehind; val h = row.toPx(); fun y(v: Float): Float { return v * h + split.toPx() * (v - 2f).coerceIn(0f, 1f) }; val a = y(s.from); val b = y(s.to) + h; val c = CornerRadius(14.dp.toPx())
                if (!p.dark) drawRoundRect(Color.Black.copy(0.07f), Offset(0f, a + 1.5.dp.toPx()), Size(size.width, b - a), c); drawRoundRect(if (p.dark) p.text.copy(0.11f) else Color.White, Offset(0f, a), Size(size.width, b - a), c) }) {
                list.forEachIndexed { i, t -> if (i == 3) Box(Modifier.height(split).fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxWidth().height(1.dp).background(p.line)) }; SideB(t.icon, t.name, i == at, slim, row) { app.nav.go(t.page) } } }
            if (!slim && d.playlists.isNotEmpty()) { Box(Modifier.padding(horizontal = 22.dp, vertical = 8.dp).fillMaxWidth().height(1.dp).background(p.line)); d.playlists.forEach { pl -> Row(Modifier.padding(horizontal = 10.dp).fillMaxWidth().tap(RoundedCornerShape(12.dp)) { app.nav.go(Page.OwnList(pl.id)) }.padding(horizontal = 9.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Cover(pl, 32.dp); Spacer(Modifier.width(12.dp)); T(pl.name, Type.small, Modifier.weight(1f), p.soft); T("${pl.tracks.size}", Type.small, color = p.faint) } } }
            Spacer(Modifier.height(10.dp)) }
        if (!low) Box(Modifier.fillMaxWidth().height(76.dp).tap(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp), sink = 1f, label = "Today, $today minutes") { app.nav.go(Page.Rotation) }.clip(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))) { Tide(0.50f + 0.42f * (today / 120f).coerceIn(0f, 1f)); Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 11.dp), if (slim) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) { Ic(Icons.Rounded.Insights, 20.dp, p.text); if (!slim) { Spacer(Modifier.width(14.dp)); T("Today", Type.item, Modifier.weight(1f)); Rolling(if (today < 60) "$today min" else "${today / 60} h ${today % 60}", Type.item, p.text) } } } } }
@Composable
private fun SideB(i: ImageVector, name: String, on: Boolean, slim: Boolean, h: Dp, go: () -> Unit) { val p = paint; Row(Modifier.fillMaxWidth().height(h).tap(RoundedCornerShape(14.dp), role = Role.Tab, onClick = go).semantics { selected = on; contentDescription = name }.padding(horizontal = 13.dp), if (slim) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) { Ic(i, 22.dp, if (on) p.accent else p.soft); if (!slim) { Spacer(Modifier.width(14.dp)); T(name, Type.item, color = if (on) p.text else p.soft) } } }

@Composable
private fun PlayerBar(app: Bbm, w: Dp, tall: Dp, panel: Boolean, modifier: Modifier) {
    val q by app.player.queue.collectAsState(); val t = q.current ?: return; val p = paint; val d by app.library.data.collectAsState(); val s by app.player.state.collectAsState(); val menu = LocalMenu.current; val nav = app.nav; val pos = rememberPosition(500); val low = tall < 70.dp; val slim = w < 760.dp || low; val desk = app.platform.form == Form.Desk
    fun side(x: String) { if (panel) nav.side = if (nav.side == x) null else x else { nav.side = x; nav.open = true } }
    val dur = app.player.durationMs
    Box(modifier.fillMaxWidth().height(tall).shadow(if (p.dark) 24.dp else 14.dp, RoundedCornerShape(tall * 0.34f), spotColor = Color.Black.copy(0.35f), ambientColor = Color.Black.copy(0.2f)).glass(RoundedCornerShape(tall * 0.34f))) {
    Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { val z = tall - 24.dp; Art(t.art, Modifier.size(z).tap(RoundedCornerShape(z * 0.27f), grow = 1.04f, label = "Open the player") { nav.open = true }, RoundedCornerShape(z * 0.27f), 240, if (t.live) Icons.Rounded.Radio else Icons.Rounded.MusicNote); Spacer(Modifier.width(13.dp)); Column(Modifier.weight(1f, false).tap(RoundedCornerShape(10.dp), sink = 0.99f, label = "Open the player") { nav.open = true }) { T(t.title, Type.item); T(s.error ?: t.artist, Type.small, color = if (s.error != null) p.accent else p.soft) }; Heart(t, 40.dp) }
        if (slim) Row(verticalAlignment = Alignment.CenterVertically) { RoundB(Icons.Rounded.SkipPrevious, "Previous", 42.dp, 27.dp) { app.player.previous() }; PlayPause(if (low) 42.dp else 48.dp, p.text, p.ground); RoundB(Icons.Rounded.SkipNext, "Next", 42.dp, 27.dp) { app.player.next() }; if (w > 560.dp) RoundB(Icons.AutoMirrored.Rounded.QueueMusic, "Up next", 40.dp, 22.dp, p.soft) { side("queue") } }
        else {
        Column(Modifier.weight(1.35f).widthIn(max = 640.dp), horizontalAlignment = Alignment.CenterHorizontally) { Transport(40.dp, spread = false); Row(verticalAlignment = Alignment.CenterVertically) { TimeText(pos, dur, live = t.live, style = Type.tag.copy(letterSpacing = 0.sp)); WaveBar(Modifier.weight(1f).padding(horizontal = 10.dp), slim = true, tall = 24.dp); if (!t.live) T(time(dur), Type.tag.copy(letterSpacing = 0.sp), color = p.faint) } }
        Row(Modifier.weight(1f), Arrangement.End, Alignment.CenterVertically) {
            if (t.lossless && w > 1000.dp) { Tag(if ("24" in t.quality.orEmpty()) "HI-RES" else "LOSSLESS"); Spacer(Modifier.width(6.dp)) }
            RoundB(Icons.Rounded.Lyrics, "Lyrics", 38.dp, 20.dp, if (nav.side == "lyrics" && panel) p.accent else p.soft) { side("lyrics") }; RoundB(Icons.AutoMirrored.Rounded.QueueMusic, "Up next", 38.dp, 21.dp, if (nav.side == "queue" && panel) p.accent else p.soft) { side("queue") }; RoundB(Icons.Rounded.Tune, "Controls", 38.dp, 20.dp, if (d.sound.flat) p.soft else p.accent) { menu(Menu.Controls) }
            if (app.platform.floats) RoundB(Icons.Rounded.PictureInPictureAlt, "Small player", 38.dp, 19.dp, p.soft) { app.platform.float() }
            if (desk) { val v = d.settings.volume; var was by remember { mutableFloatStateOf(1f) }; RoundB(if (v == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, "Mute", 38.dp, 20.dp, p.soft) { if (v > 0) { was = v; app.player.volume(0f) } else app.player.volume(was) }
                if (w > 900.dp) Slide(v, 0f..1f, "Volume", Modifier.width(96.dp).pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Scroll) { val y = e.changes.first().scrollDelta.y; app.player.volume((app.library.data.value.settings.volume - y * 0.04f).coerceIn(0f, 1f)) } } } }, step = 0.05f, thick = 5.dp) { app.player.volume(it) } }
        } }
    }
    // Where there is no room for the song's shape, a fine line says how far it is.
    if (slim && dur > 0) Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = tall * 0.34f).height(3.dp)) { drawRoundRect(p.text.copy(0.12f), cornerRadius = CornerRadius(size.height)); drawRoundRect(p.accent, size = Size(size.width * (pos.value.toFloat() / dur).coerceIn(0f, 1f), size.height), cornerRadius = CornerRadius(size.height)) } }
}

/** For the sofa: a rail on the left, large pages, and the song along the bottom. Left always leads to the rail and lands on the page one is on; Right leads back to the very thing one came from. */
@Composable
private fun TvShell(app: Bbm) {
    val q by app.player.queue.collectAsState(); val p = paint; var open by remember { mutableStateOf(false) }; val still = LocalStill.current; val w by animateDpAsState(if (open) 214.dp else 78.dp, if (still) snap() else spring(0.9f, 480f), label = "rail"); val nav = app.nav
    val list = tabs + listOf(Tab(Page.RadioPage, "Radio", Icons.Rounded.Radio), Tab(Page.Studio, "Studio", Icons.Rounded.Tune), Tab(Page.SettingsPage, "Settings", Icons.Rounded.Settings)); val keys = remember { list.map { FocusRequester() } }
    val at = list.indexOfFirst { it.page == nav.current.page }.let { if (it >= 0) it else list.indexOfFirst { t -> t.page == nav.tab } }; val now by rememberUpdatedState(at); val s = rememberStretch(at.toFloat()); val row = 50.dp; var chosen by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { nav.rail = { runCatching { keys[now].requestFocus() }.getOrDefault(false) }; onDispose { nav.rail = null; nav.inPage = false } }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.key in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)) nav.waits = false; false }) { Aurora(strength = 0.9f, disc = Offset(0.10f, 0.20f))
        Box(Modifier.fillMaxSize().padding(start = 78.dp).focusGroup()) { Column(Modifier.fillMaxSize()) { CompositionLocalProvider(LocalHead provides 14.dp, LocalFoot provides 10.dp, androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides Pivot) { Pages(app, Modifier.weight(1f).fillMaxWidth().onFocusChanged { nav.inPage = it.hasFocus }) }
                val t = q.current; if (t != null) { val pos = rememberPosition(1000); val dur = app.player.durationMs; Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 40.dp, bottom = 18.dp, top = 8.dp).height(68.dp).onFocusChanged { if (it.hasFocus) nav.inPage = true }.focusRestorer().focusGroup().clip(CircleShape).background(p.panel).border(1.dp, p.line, CircleShape).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).tap(CircleShape, sink = 0.99f, label = "Open the player") { nav.open = true }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(50.dp).drawBehind { val x = 3.dp.toPx(); val o = Offset(x / 2, x / 2); val z = Size(size.width - x, size.height - x); drawArc(p.text.copy(0.14f), 0f, 360f, false, o, z, style = Stroke(x)); if (dur > 0) drawArc(p.accent, -90f, 360f * (pos.value.toFloat() / dur).coerceIn(0f, 1f), false, o, z, style = Stroke(x, cap = StrokeCap.Round)) }, contentAlignment = Alignment.Center) { Art(t.art, Modifier.size(40.dp), CircleShape, 200) }; Spacer(Modifier.width(14.dp)); Column { T(t.title, Type.item); T(t.artist, Type.small, color = p.soft) } }
                    RoundB(Icons.Rounded.SkipPrevious, "Previous", 48.dp, 28.dp) { app.player.previous() }; PlayPause(50.dp, Color.Transparent, p.text); RoundB(Icons.Rounded.SkipNext, "Next", 48.dp, 28.dp) { app.player.next() } } } } }
        // The rail lies over the page, so that nothing behind it moves when it opens.
        if (open) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to p.ground, 0.17f to p.ground.copy(0.985f), 0.27f to p.ground.copy(0.86f), 0.66f to p.ground.copy(0.25f), 1f to Color.Transparent)))
        Column(Modifier.width(w).fillMaxHeight().onPreviewKeyEvent { if (it.key == Key.DirectionRight) { if (it.type == KeyEventType.KeyDown) nav.page?.invoke(); true } else false }.onFocusChanged { open = it.hasFocus; nav.railed = it.hasFocus; if (!it.hasFocus) chosen = false }.focusProperties { onEnter = { runCatching { keys[now].requestFocus() } } }.focusGroup().padding(horizontal = 12.dp, vertical = 24.dp), Arrangement.Top) { Crest(if (open) Modifier.fillMaxWidth() else Modifier, 52.dp, words = open); Spacer(Modifier.height(16.dp))
            Column(Modifier.drawBehind { val h = row.toPx(); drawRoundRect(p.text.copy(0.12f), Offset(0f, s.from * h), Size(size.width, (s.to - s.from + 1) * h), CornerRadius(17.dp.toPx())) }) {
                list.forEachIndexed { i, t -> Row(Modifier.fillMaxWidth().height(row).focusRequester(keys[i]).tap(RoundedCornerShape(17.dp), role = Role.Tab) { if (t.page == Page.Search) { nav.spot = true; return@tap }; nav.waits = true; if (i == at && nav.stack.size == 1) { nav.page?.invoke() } else nav.place(t.page) }.semantics { selected = i == at; contentDescription = t.name }.padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) { Ic(t.icon, 25.dp, if (i == at) p.accent else p.soft); if (open) { Spacer(Modifier.width(15.dp)); T(t.name, Type.item, color = if (i == at) p.text else p.soft) } } } } }
    }
}
/** What the remote is on stands at the same height, with its heading above and the next row in sight below. */
private val Pivot = object : androidx.compose.foundation.gestures.BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float { val want = (containerSize * 0.32f).coerceAtMost((containerSize - size).coerceAtLeast(0f) * 0.6f); return offset - want } }

/** The player that floats above other windows: a cover, the song and three buttons, nothing else. It grows from a pill to a card to a large picture. */
@Composable
fun SmallPlayer(app: Bbm, size: Int = 1, resize: () -> Unit = {}, large: () -> Unit) = CompositionLocalProvider(LocalApp provides app) { val q by app.player.queue.collectAsState(); val t = q.current; val tones = rememberTones(t?.art)
    BbmTheme(app, Form.Phone, false, tones) { FloatView(t, tones, size, resize, large) } }
@Composable
private fun FloatView(t: Track?, tones: Tones?, size: Int, resize: () -> Unit, large: () -> Unit) { val app = LocalApp.current; var over by remember { mutableStateOf(false) }; val pos = rememberPosition(500); val dur = app.player.durationMs; val sh = RoundedCornerShape(if (size == 0) 34.dp else 28.dp)
    Box(Modifier.fillMaxSize().padding(6.dp).shadow(8.dp, sh).clip(sh).onPointerMove { over = it }) { Fluid(tones); OnStage {
        val keys = @Composable { s: Dp -> Row(verticalAlignment = Alignment.CenterVertically) { RoundB(Icons.Rounded.SkipPrevious, "Previous", s, s * 0.66f) { app.player.previous() }; PlayPause(s * 1.12f); RoundB(Icons.Rounded.SkipNext, "Next", s, s * 0.66f) { app.player.next() } } }
        when (size) {
            0 -> Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) { Ring(if (dur > 0) pos.value.toFloat() / dur else 0f, 50.dp, Color.White, Modifier.tap(CircleShape, label = "Open the large window", onClick = large)) { Art(t?.art, Modifier.size(41.dp), CircleShape, 200) }; Spacer(Modifier.width(11.dp)); Column(Modifier.weight(1f)) { T(t?.title ?: "1-wave", Type.item); T(t?.artist.orEmpty(), Type.small, color = paint.soft) }; keys(34.dp) }
            1 -> Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Art(t?.art, Modifier.fillMaxHeight().aspectRatio(1f).tap(RoundedCornerShape(18.dp), label = "Open the large window", onClick = large), RoundedCornerShape(18.dp), 400); Spacer(Modifier.width(16.dp)); Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.SpaceBetween) { Column(Modifier.padding(end = 26.dp)) { T(t?.title ?: "1-wave", Type.item); T(t?.artist.orEmpty(), Type.small, color = paint.soft) }; WaveBar(slim = true, tall = 26.dp); Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { keys(36.dp) } } }
            else -> { Art(t?.art, Modifier.fillMaxSize(), RectangleShape, 800); val a by animateFloatAsState(if (over || t == null) 1f else 0f, tween(180), label = "over"); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(0.35f * a), 0.45f to Color.Black.copy(0.12f * a), 1f to Color.Black.copy(0.40f + 0.42f * a))))
                Column(Modifier.align(Alignment.BottomCenter).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) { if (a > 0.01f) Box(Modifier.graphicsLayer { alpha = a }) { keys(48.dp) }; Spacer(Modifier.height(10.dp)); T(t?.title ?: "1-wave", Type.head); T(t?.artist.orEmpty(), Type.small, color = Color.White.copy(0.85f)); Spacer(Modifier.height(8.dp)); WaveBar(slim = true, tall = 24.dp) } } }
        if (size > 0) Row(Modifier.align(Alignment.TopEnd).padding(6.dp).graphicsLayer { alpha = if (over || size == 1) 0.9f else 0f }) { RoundB(Icons.Rounded.AspectRatio, "Another size", 28.dp, 15.dp, Color.White, onClick = resize); RoundB(Icons.Rounded.OpenInFull, "Large window", 28.dp, 13.dp, Color.White, onClick = large) } } } }
private fun Modifier.onPointerMove(f: (Boolean) -> Unit) = pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Enter || e.type == PointerEventType.Move) f(true) else if (e.type == PointerEventType.Exit) f(false) } } }
/** In Android's floating window: the picture, and the words where they fit. The buttons are Android's own. */
@Composable
fun FloatingPicture(app: Bbm) = CompositionLocalProvider(LocalApp provides app) { val q by app.player.queue.collectAsState(); val t = q.current; val tones = rememberTones(t?.art); BbmTheme(app, Form.Phone, false, tones) { val pos = rememberPosition(500); val dur = app.player.durationMs; BoxWithConstraints(Modifier.fillMaxSize()) { val maxHeight = maxHeight; if (maxWidth > maxHeight * 1.4f) { Fluid(tones); OnStage { Row(Modifier.fillMaxSize().padding(maxHeight * 0.12f), verticalAlignment = Alignment.CenterVertically) { Art(t?.art, Modifier.fillMaxHeight().aspectRatio(1f), RoundedCornerShape(maxHeight * 0.12f), 500); Spacer(Modifier.width(maxHeight * 0.12f)); Column { T(t?.title ?: "1-wave", Type.item.copy(fontSize = (maxHeight.value * 0.14f).coerceAtLeast(9f).sp, lineHeight = (maxHeight.value * 0.17f).coerceAtLeast(11f).sp), lines = 2); T(t?.artist.orEmpty(), Type.small.copy(fontSize = (maxHeight.value * 0.11f).coerceAtLeast(8f).sp), color = paint.soft) } } } }
        else { Art(t?.art, Modifier.fillMaxSize(), RectangleShape, 800); if (maxHeight > 110.dp) OnStage { Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(0.62f), Color.Black.copy(0.86f)))).padding(start = 12.dp, end = 12.dp, top = 34.dp, bottom = 14.dp)) { T(t?.title ?: "1-wave", Type.item.copy(fontSize = 13.sp, lineHeight = 16.sp)); T(t?.artist.orEmpty(), Type.small.copy(fontSize = 11.sp, lineHeight = 14.sp), color = paint.soft) } } }
        Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)) { drawRect(Color.White.copy(0.25f)); if (dur > 0) drawRect(Color.White, size = Size(size.width * (pos.value.toFloat() / dur).coerceIn(0f, 1f), size.height)) } } } }
