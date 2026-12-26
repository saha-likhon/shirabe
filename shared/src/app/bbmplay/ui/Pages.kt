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
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.*
import java.time.*

@Composable
fun PageView(page: Page, modifier: Modifier = Modifier) = Box(modifier.fillMaxSize()) {
    when (page) {
        Page.Home -> HomePage(); Page.Explore -> ExplorePage(); Page.Search -> SearchPage(); Page.Mine -> MinePage()
        is Page.Opened -> OpenedPage(page.card); is Page.ArtistPage -> ArtistView(page); is Page.Listing -> ListingPage(page.title, page.more); is Page.Mine2 -> MineList(page.what); is Page.OwnList -> OwnListPage(page.id)
        Page.RadioPage -> RadioView(); Page.ConcertsPage -> ConcertsView(); Page.Studio -> StudioView(Modifier.widthIn(max = 760.dp), PaddingValues(top = LocalHead.current + 14.dp, bottom = LocalFoot.current + 24.dp)); Page.Rotation -> LookBack(); Page.SettingsPage -> SettingsView(); is Page.ImportPage -> ImportView(page.link); Page.Licences -> LicencesView()
    }
}
@Composable fun pads() = PaddingValues(top = LocalHead.current + 12.dp, bottom = LocalFoot.current + 28.dp)

/** The name of the page; pages opened from others get a way back. */
@Composable
fun PageTop(title: String, back: Boolean = true, sub: String? = null, end: (@Composable RowScope.() -> Unit)? = null) {
    val app = LocalApp.current
    Row(Modifier.fillMaxWidth().padding(horizontal = side(), vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back && LocalForm.current != Form.Tv) { RoundB(Icons.AutoMirrored.Rounded.ArrowBack, "Back", 44.dp, 23.dp, fill = paint.high.part(0.8f)) { app.nav.back() }; Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) { T(title, Type.title, Modifier.semantics { heading() }); if (sub != null) T(sub, Type.small, color = paint.soft) }
        end?.invoke(this)
    }
}
@Composable
fun BigPlay(list: List<Track>, from: String, modifier: Modifier = Modifier, radio: Boolean = false) {
    val app = LocalApp.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill("Play", Icons.Rounded.PlayArrow, true, true) { app.player.play(list, 0, from) }
        Pill("Shuffle", Icons.Rounded.Shuffle, big = true) { app.player.play(list, 0, from, shuffle = true) }
    }
}
/** Starts reading the next part shortly before the end of the list is reached. */
@Composable
fun NearEnd(st: LazyListState, key: Any?, more: () -> Unit) {
    val near by remember(st) { derivedStateOf { val i = st.layoutInfo; i.totalItemsCount > 0 && (i.visibleItemsInfo.lastOrNull()?.index ?: 0) >= i.totalItemsCount - 5 } }
    LaunchedEffect(near, key) { if (near) more() }
}

// ---- home
@Composable
fun HomePage() {
    val app = LocalApp.current; val d by app.library.data.collectAsState(); val hist by app.library.history.collectAsState(); val form = LocalForm.current; val st = rememberLazyListState(); val sc = rememberCoroutineScope()
    var mood by remember { mutableStateOf<Mood?>(null) }
    val home = load("home:${mood?.params}:${YtMusic.region}") { YtMusic.home(mood?.params) }; val chips = remember { mutableStateListOf<Mood>() }
    val later = remember(home.state, home.state.value) { mutableStateListOf<Shelf>() }; var next by remember(home.state, home.state.value) { mutableStateOf((home.state.value as? Load.Done)?.v?.next) }; var busy by remember { mutableStateOf(false) }
    (home.state.value as? Load.Done)?.v?.chips?.let { c -> LaunchedEffect(c) { if (chips.isEmpty()) chips += c } }
    val repeat = remember(hist.size) { app.library.lookBack(System.currentTimeMillis() - 45L * 86_400_000).songs.filter { it.plays > 1 && it.id?.length == 11 }.take(12).map { x -> Track(x.id!!, x.name, listOf(Ref(x.sub)), art = x.art) } }
    val seed = remember(hist.size / 5) { hist.takeLast(40).filter { it.i.length == 11 }.groupBy { it.a }.maxByOrNull { it.value.size }?.value?.last() }
    LazyColumn(Modifier.fillMaxSize(), st, pads(), verticalArrangement = Arrangement.spacedBy(if (LocalLow.current) 18.dp else 26.dp)) {
        item { val day = daytime()
            val tall = form != Form.Tv && !LocalWide.current && !LocalLow.current; val hello = @Composable { m: Modifier -> Row(m, verticalAlignment = Alignment.CenterVertically) { AnimatedContent(day, Modifier.weight(1f, false), transitionSpec = { (fadeIn(tween(400)) + slideInVertically { it / 3 }) togetherWith fadeOut(tween(200)) }, label = "day") { T(it.words, if (LocalLow.current) Type.title.copy(fontSize = 24.sp) else Type.title) }; Spacer(Modifier.width(12.dp)); Smiley(if (LocalLow.current) 40.dp else 50.dp, sleepy = day == Daytime.Night) } }
            Column(Modifier.fillMaxWidth().padding(horizontal = side())) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { if (tall) { Crest(tall = 44.dp, name = false); Spacer(Modifier.weight(1f)) } else hello(Modifier.weight(1f))
                if (form == Form.Phone) { RoundB(Icons.Rounded.Insights, "My music in numbers", 44.dp, 23.dp) { app.nav.go(Page.Rotation) }; RoundB(Icons.Rounded.Settings, "Settings", 44.dp, 23.dp) { app.nav.go(Page.SettingsPage) } } }; if (tall) hello(Modifier.padding(top = 14.dp)) } }
        item { StationCard() }
        if (d.saved.isNotEmpty() || d.playlists.isNotEmpty() || d.liked.isNotEmpty()) item { QuickGrid(d) }
        if (chips.isNotEmpty()) item { Chips(chips.map { it.title }, chips.indexOf(mood)) { i -> mood = if (mood == chips[i]) null else chips[i] } }
        if (mood == null) {
            if (d.recent.isNotEmpty()) item { ShelfView(Shelf("Play it again", d.recent.take(24).map { Song(it) })) }
            if (repeat.size >= 6) item { ShelfView(Shelf("On repeat", repeat.map { Song(it) }, strap = "YOUR LAST WEEKS")) }
            if (seed != null) item { val r = load("because:${seed.i}", 24 * 60) { YtMusic.radio(seed.i).tracks.filter { it.id != seed.i && it.id !in d.hidden }.take(24) }.state.value; if (r is Load.Done && r.v.size > 5) ShelfView(Shelf("Because you played ${seed.a}", r.v.map { Song(it) }, strap = "MADE HERE, FOR YOU")) }
        }
        when (val s = home.state.value) {
            Load.Busy -> item { Ghosts() }; is Load.Failed -> item { Sorry(s.why) { home.again() } }
            is Load.Done -> { val l = s.v.shelves + later; items(l.size) { ShelfView(l[it]) }; if (next != null) item { Busy() } }
        }
    }
    NearEnd(st, next) { val n = next; if (n != null && !busy) { busy = true; sc.launch { try { val f = YtMusic.feedMore(n); later += f.shelves; next = f.next.takeIf { f.shelves.isNotEmpty() } } catch (e: CancellationException) { throw e } catch (_: Exception) { next = null } finally { busy = false } } } }
}

/** One press, and music that fits this listener never ends. A quiet pane; the only strong thing on it is the button. */
@Composable
private fun StationCard() {
    val app = LocalApp.current; val p = paint; val d by app.library.data.collectAsState(); val hist by app.library.history.collectAsState(); val low = LocalLow.current; val roomy = LocalWide.current && !low || LocalForm.current == Form.Tv; val sh = RoundedCornerShape(28.dp)
    val week = remember(hist.size) { app.library.lookBack(System.currentTimeMillis() - 7L * 86_400_000) }; val covers = remember(d.recent, d.liked) { (d.recent + d.liked).mapNotNull { it.art }.distinct().take(3) }
    val q by app.player.queue.collectAsState(); val s by app.player.state.collectAsState(); val mine = q.from == "My station" && s.playing
    Column(Modifier.fillMaxWidth().padding(horizontal = side()).tap(sh, sink = 0.985f, grow = 1.01f) { if (mine) app.player.pause() else if (q.from == "My station" && q.current != null) app.player.resume() else app.scope.launch { myStation(app) } }.semantics(true) { contentDescription = "My station" }.clip(sh).background(p.panel.part(if (p.dark) 0.72f else 0.92f)).border(1.dp, p.line, sh)) {
        Row(Modifier.fillMaxWidth().padding(if (low) 14.dp else if (roomy) 22.dp else 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T("My station", Type.title.copy(fontSize = if (roomy) 32.sp else 25.sp, lineHeight = if (roomy) 37.sp else 30.sp)); T(if (d.recent.isEmpty() && d.liked.isEmpty()) "Press play and like what you enjoy. It learns on this device." else "Endless, from what you love and what comes near it", Type.small, color = p.soft, lines = 2); Spacer(Modifier.height(if (low) 10.dp else 16.dp))
                Row(Modifier.height(44.dp).clip(CircleShape).background(p.text).padding(start = 14.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) { AnimatedContent(mine, transitionSpec = { (fadeIn() + scaleIn(Springs.pop, 0.6f)) togetherWith fadeOut() }, label = "mine") { Ic(if (it) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 24.dp, p.ground) }; Spacer(Modifier.width(7.dp)); T(if (mine) "Pause" else "Play", Type.item, color = p.ground) } }
            // The last covers, fanned like cards in a hand.
            if (covers.isNotEmpty()) { val z = if (roomy) 116.dp else 84.dp; Box(Modifier.padding(start = 12.dp, end = 10.dp).size(z * 1.35f, z * 1.12f), contentAlignment = Alignment.Center) { covers.reversed().forEachIndexed { k, a -> val n = k - (covers.size - 1) / 2f; Art(a, Modifier.size(z).graphicsLayer { rotationZ = n * 11f; translationX = n * z.toPx() * 0.24f; translationY = abs(n) * z.toPx() * 0.05f }.shadow(10.dp, RoundedCornerShape(z * 0.18f)).border(1.dp, Color.White.copy(0.16f), RoundedCornerShape(z * 0.18f)), RoundedCornerShape(z * 0.18f), 320) } } } }
        if (week.plays > 0 && !low) { Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(1.dp).background(p.line)); Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 13.dp)) { val l = listOf((week.seconds / 60).let { if (it < 600) "$it min" else "${it / 60} h" } to "This week", "${week.plays}" to "Songs", "${week.artists.size}" to "Artists"); l.forEachIndexed { i, (n, t) -> if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(p.line)); Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Rolling(n, Type.head.copy(fontSize = 18.sp), p.text); T(t, Type.small, color = p.faint) } } } }
    }
}
/** Mixes stations of several favourites with the favourites themselves. */
suspend fun myStation(app: Bbm) {
    val d = app.library.data.value; val top = app.library.lookBack(System.currentTimeMillis() - 90L * 86_400_000).songs.mapNotNull { it.id }.filter { it.length == 11 }.take(20)
    val seeds = (d.liked.filter { it.source == Source.YouTube }.map { it.id }.take(60).shuffled().take(3) + top.shuffled().take(2) + d.recent.filter { it.source == Source.YouTube }.map { it.id }.take(8).shuffled().take(1)).distinct().take(4)
    app.say("Tuning your station…")
    try {
        val lists = coroutineScope { if (seeds.isEmpty()) listOf(async { YtMusic.charts().shelves.flatMap { it.entries }.filterIsInstance<Song>().map { it.track }.ifEmpty { YtMusic.home().shelves.flatMap { it.entries }.filterIsInstance<Song>().map { it.track } } }) else seeds.map { async { runCatching { YtMusic.radio(it).tracks }.getOrDefault(emptyList()) } } }.awaitAll()
        val own = d.liked.shuffled().take(8); val mix = LinkedHashMap<String, Track>(); val longest = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) { lists.shuffled().forEach { l -> l.getOrNull(i)?.takeIf { it.id !in d.hidden && !(d.settings.hideExplicit && it.explicit) }?.let { mix.putIfAbsent(it.id, it) } }; if (i % 3 == 2) own.getOrNull(i / 3)?.let { mix.putIfAbsent(it.id, it) } }
        if (mix.isEmpty()) app.say("No connection. Your downloads still play") else app.player.play(mix.values.toList(), 0, "My station")
    } catch (e: CancellationException) { throw e } catch (e: Exception) { app.say(plain(e)) }
}
@Composable
private fun QuickGrid(d: LibraryData) {
    val app = LocalApp.current
    class Q(val title: String, val art: String?, val icon: ImageVector, val go: () -> Unit)
    val l = buildList { if (d.liked.isNotEmpty()) add(Q("Liked songs", null, Icons.Rounded.Favorite) { app.nav.go(Page.Mine2("liked")) }); if (d.downloads.isNotEmpty()) add(Q("Downloads", null, Icons.Rounded.DownloadDone) { app.nav.go(Page.Mine2("downloads")) }); d.playlists.take(3).forEach { p -> add(Q(p.name, p.tracks.firstOrNull()?.art, Icons.AutoMirrored.Rounded.QueueMusic) { app.nav.go(Page.OwnList(p.id)) }) }; d.saved.take(8).forEach { c -> add(Q(c.title, c.art, icon(c.kind)) { app.open(c) }) } }.take(8)
    BoxWithConstraints(Modifier.padding(horizontal = side())) { val n = if (maxWidth > 700.dp) 4 else if (maxWidth < 250.dp) 1 else 2
        Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(9.dp)) { l.take(if (l.size >= n) l.size / n * n else l.size).chunked(n).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) { r.forEach { q ->
            Row(Modifier.weight(1f).height(58.dp).tap(RoundedCornerShape(16.dp), onClick = q.go).clip(RoundedCornerShape(16.dp)).background(paint.panel.part(if (paint.dark) 0.72f else 0.92f)).border(1.dp, paint.line, RoundedCornerShape(16.dp)).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) { if (q.art == null) Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(paint.accent.copy(0.18f)), contentAlignment = Alignment.Center) { Ic(q.icon, 22.dp, paint.accent) } else Art(q.art, Modifier.size(42.dp), RoundedCornerShape(12.dp), 200, q.icon); T(q.title, Type.item.copy(fontSize = 13.5.sp, lineHeight = 17.sp), Modifier.padding(horizontal = 12.dp), lines = 2) } }
            repeat(n - r.size) { Spacer(Modifier.weight(1f)) } } } } }
}

// ---- explore
@Composable
fun ExplorePage() {
    val app = LocalApp.current; val ex = load("explore:${YtMusic.region}") { YtMusic.explore() }; val ch = load("charts:${YtMusic.region}") { YtMusic.charts() }; val moods = load("moods", 24 * 60) { YtMusic.moods() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pads(), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item { PageTop("Explore", false) }
        item { val l = listOf(Quad("New releases", "Albums and singles", Icons.Rounded.NewReleases, 0xFFFF7A45, 0xFFE0368C) to Page.Listing("New releases", More("FEmusic_new_releases_albums")), Quad("Lossless concerts", "FLAC, up to 24-bit", Icons.Rounded.Stadium, 0xFF6A5CFF, 0xFF1FA2C9) to Page.ConcertsPage, Quad("Radio", "50,000 stations", Icons.Rounded.Radio, 0xFF17A673, 0xFF0F6E8C) to Page.RadioPage, Quad("Studio", "Shape your sound", Icons.Rounded.Tune, 0xFFB44CF0, 0xFF5B2BD9) to Page.Studio)
            BoxWithConstraints(Modifier.padding(horizontal = side())) { val n = if (maxWidth > 760.dp) 4 else 2; Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) { l.chunked(n).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { r.forEach { (q, to) -> val sh = RoundedCornerShape(24.dp)
                Column(Modifier.weight(1f).height(if (LocalLow.current) 92.dp else 112.dp).tap(sh, grow = 1.03f) { app.nav.go(to) }.clip(sh).background(paint.panel.part(if (paint.dark) 0.72f else 0.92f)).border(1.dp, paint.line, sh).padding(15.dp)) { Mark(q.icon, q.a, q.b); Spacer(Modifier.weight(1f)); T(q.title, Type.item); T(q.sub, Type.small, color = paint.soft) } } } } } } }
        (ch.state.value as? Load.Done)?.v?.shelves?.forEach { s -> item { ShelfView(s.copy(strap = s.strap ?: "CHARTS")) } }
        when (val s = ex.state.value) { Load.Busy -> item { Ghosts() }; is Load.Failed -> item { Sorry(s.why) { ex.again() } }; is Load.Done -> items(s.v.shelves.size) { ShelfView(s.v.shelves[it]) } }
        (moods.state.value as? Load.Done)?.v?.moods?.forEach { (name, l) -> item { Heading(name); Spacer(Modifier.height(6.dp)); MoodGrid(l) } }
    }
}
/** A picture sign on its own colour, the same size everywhere. */
@Composable fun Mark(i: ImageVector, a: Long, b: Long, size: Dp = 36.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.31f)).background(Brush.linearGradient(listOf(Color(a), Color(b)))), contentAlignment = Alignment.Center) { Ic(i, size * 0.58f, Color.White) }
private class Quad(val title: String, val sub: String, val icon: ImageVector, val a: Long, val b: Long)
@Composable
private fun MoodGrid(l: List<Mood>) { val app = LocalApp.current
    BoxWithConstraints(Modifier.padding(horizontal = side())) { val n = (maxWidth / 172.dp).toInt().coerceIn(2, 7); Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) { l.chunked(n).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { r.forEach { m -> val c = Color(m.color).copy(alpha = 1f); val sh = RoundedCornerShape(16.dp)
        Row(Modifier.weight(1f).height(56.dp).tap(sh) { app.nav.go(Page.Listing(m.title, More(m.browse, m.params))) }.clip(sh).background(paint.panel.part(if (paint.dark) 0.72f else 0.92f)).border(1.dp, paint.line, sh).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).clip(CircleShape).background(c)); T(m.title, Type.item.copy(fontSize = 14.sp), Modifier.padding(horizontal = 13.dp), lines = 2) } }; repeat(n - r.size) { Spacer(Modifier.weight(1f)) } } } } }
}

@Composable
fun ListingPage(title: String, more: More) {
    val l = load("list:${more.browse}:${more.params}") { YtMusic.page(more) }
    when (val s = l.state.value) {
        is Load.Done -> { val one = s.v.shelves.singleOrNull(); if (one != null && one.entries.size > 8 && one.entries.all { it is Tile }) CardGrid(title, one.entries.map { (it as Tile).card }) else LazyColumn(contentPadding = pads(), verticalArrangement = Arrangement.spacedBy(22.dp)) { item { PageTop(title) }; items(s.v.shelves.size) { ShelfView(s.v.shelves[it]) }; if (s.v.shelves.isEmpty()) item { Sorry("Nothing here right now", Icons.Rounded.MusicOff, null) } } }
        else -> Column(Modifier.padding(pads())) { PageTop(title); if (s is Load.Failed) Sorry(s.why) { l.again() } else Ghosts() }
    }
}
@Composable
fun CardGrid(title: String, cards: List<Card>, head: (@Composable () -> Unit)? = null) = BoxWithConstraints { val sd = side(); val gap = 16.dp; val n = ((maxWidth - sd * 2 + gap) / (tile() + gap)).toInt().coerceAtLeast(2); val w = (maxWidth - sd * 2 - gap * (n - 1)) / n
    LazyColumn(contentPadding = pads(), verticalArrangement = Arrangement.spacedBy(20.dp)) { item { PageTop(title); head?.invoke() }; items((cards.size + n - 1) / n) { r -> Row(Modifier.padding(horizontal = sd), horizontalArrangement = Arrangement.spacedBy(gap)) { cards.drop(r * n).take(n).forEach { TileView(it, w) } } } } }

// ---- search
@Composable
fun SearchPage() {
    val app = LocalApp.current; val d by app.library.data.collectAsState(); val form = LocalForm.current; val p = paint; val focus = remember { FocusRequester() }; val fm = LocalFocusManager.current; val keys = LocalSoftwareKeyboardController.current; val sc = rememberCoroutineScope()
    var q by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }; var asked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }; var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }; val kinds = SearchKind.entries.map { it.label } + "Concerts" + "Radio" + if (app.server() != null) listOf("My server") else emptyList()
    var sug by remember { mutableStateOf<Suggestions?>(null) }
    fun ask(text: String) { val t = text.trim(); if (t.isEmpty()) return; q = t; if (app.link(t)) return; asked = t; kind = 0; app.library.searched(t); keys?.hide(); fm.clearFocus() }
    LaunchedEffect(q) { if (q.isBlank() || q == asked) { sug = null; return@LaunchedEffect }; delay(160); sug = runCatching { YtMusic.suggest(q) }.getOrNull() }
    LaunchedEffect(app.nav.ask) { app.nav.ask?.let { ask(it); app.nav.ask = null } }
    LaunchedEffect(Unit) { if (asked.isEmpty() && form == Form.Desk) { delay(200); runCatching { focus.requestFocus() } } }
    val st = rememberLazyListState(); val typing = q.isNotBlank() && q != asked
    val res = if (asked.isEmpty() || typing) null else load("search:$kind:$asked") { when { kind < SearchKind.entries.size -> YtMusic.search(asked, SearchKind.entries[kind]); kinds[kind] == "Concerts" -> Results(null, Concerts.search(asked)); kinds[kind] == "Radio" -> Results(null, Radio.search(asked).map { Song(it) }); else -> Results(null, app.server()?.search(asked).orEmpty().map { Song(it) }) } }
    val v = res?.state?.value; val later = remember(v) { mutableStateListOf<Entry>() }; var next by remember(v) { mutableStateOf((v as? Load.Done)?.v?.next) }; var busy by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), st, pads()) {
        item { PageTop("Search", false); Field(q, "Songs, artists, lyrics or a link", Modifier.fillMaxWidth().widthIn(max = 760.dp).padding(horizontal = side(), vertical = 6.dp), focus = focus, onDone = { ask(q) }, end = if (app.platform.hasVoice) ({ RoundB(Icons.Rounded.Mic, "Speak", 42.dp, 23.dp, p.accent) { app.platform.listen { ask(it) } } }) else null) { q = it; if (it.isEmpty()) asked = "" }; Spacer(Modifier.height(8.dp)) }
        if (typing) { val s = sug
            s?.words?.let { w -> items(w.size) { i -> Row(Modifier.fillMaxWidth().padding(horizontal = side() - 8.dp).tap(RoundedCornerShape(14.dp), sink = 0.98f) { ask(w[i]) }.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Ic(Icons.Rounded.Search, 20.dp, p.faint); Spacer(Modifier.width(16.dp)); T(w[i], Type.item.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), Modifier.weight(1f)); if (form == Form.Phone) RoundB(Icons.Rounded.NorthWest, "Put in the field", 34.dp, 18.dp, p.faint) { q = w[i] + " " } } } }
            s?.hits?.let { h -> items(h.size) { EntryRow(h[it], h) } }
        } else if (asked.isEmpty()) {
            if (d.searches.isNotEmpty()) { item { Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Heading("Lately") }; Pill("Clear", modifier = Modifier.padding(end = side())) { app.library.forgetSearch(null) } } }
                items(minOf(d.searches.size, 8)) { i -> val w = d.searches[i]; Row(Modifier.fillMaxWidth().padding(horizontal = side() - 8.dp).tap(RoundedCornerShape(14.dp), sink = 0.98f) { ask(w) }.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) { Ic(Icons.Rounded.History, 21.dp, p.faint); Spacer(Modifier.width(16.dp)); T(w, Type.item.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), Modifier.weight(1f)); if (form != Form.Tv) RoundB(Icons.Rounded.Close, "Forget", 36.dp, 18.dp, p.faint) { app.library.forgetSearch(w) } } } }
            item { val m = load("moods", 24 * 60) { YtMusic.moods() }.state.value; if (m is Load.Done) Column(Modifier.padding(top = 18.dp)) { m.v.moods.lastOrNull()?.let { (n, l) -> Heading(n); Spacer(Modifier.height(6.dp)); MoodGrid(l) } } }
        } else {
            item { Chips(kinds, kind, Modifier.padding(bottom = 12.dp)) { kind = it } }
            when (v) { null, Load.Busy -> item { Busy() }; is Load.Failed -> item { Sorry(v.why) { res.again() } }
                is Load.Done -> { val l = (v.v.entries + later).filter { it.key != v.v.top?.key }.distinctBy { it.key }; val songs = l.filterIsInstance<Song>().map { it.track }
                    v.v.top?.let { t -> item { TopHit(t) { if (t is Song) app.player.playRadio(t.track, "Search: $asked") else app.open((t as Tile).card) } } }
                    items(l.size) { EntryRow(l[it], l, "Search: $asked", radio = kind < SearchKind.entries.size, songs) }; if (next != null) item { Busy() }; if (l.isEmpty() && v.v.top == null) item { Sorry("Nothing found for “$asked”", Icons.Rounded.SearchOff, null) } } }
        }
    }
    NearEnd(st, next) { val n = next; if (n != null && !busy) { busy = true; sc.launch { try { val r = YtMusic.searchMore(n); later += r.entries; next = r.next.takeIf { r.entries.isNotEmpty() } } catch (e: CancellationException) { throw e } catch (_: Exception) { next = null } finally { busy = false } } } }
}
@Composable
fun EntryRow(e: Entry, all: List<Entry>, from: String = "Search", radio: Boolean = true, songs: List<Track> = all.filterIsInstance<Song>().map { it.track }) { val app = LocalApp.current
    when (e) { is Song -> SongRow(e.track) { if (radio) app.player.playRadio(e.track, from) else app.player.play(songs, songs.indexOf(e.track).coerceAtLeast(0), from) }; is Tile -> CardRow(e.card) } }
@Composable
fun CardRow(c: Card, end: (@Composable () -> Unit)? = null) { val app = LocalApp.current; val menu = LocalMenu.current; val sh: Shape = if (c.kind == Kind.Artist) CircleShape else RoundedCornerShape(11.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = side() - 8.dp).tap(RoundedCornerShape(16.dp), sink = 0.985f, hold = { menu(Menu.ForCard(c)) }) { app.open(c) }.padding(start = 8.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) { Art(c.art, Modifier.size(56.dp), sh, 200, icon(c.kind)); Spacer(Modifier.width(13.dp)); Column(Modifier.weight(1f)) { T(c.title, Type.item); T(c.subtitle.ifEmpty { c.kind.name }, Type.small, color = paint.soft) }; end?.invoke() ?: Ic(Icons.AutoMirrored.Rounded.KeyboardArrowRight, 22.dp, paint.faint, Modifier.padding(end = 10.dp)) } }
@Composable
private fun TopHit(e: Entry, onClick: () -> Unit) { val sh = RoundedCornerShape(26.dp); val p = paint; val c = (e as? Tile)?.card; val t = (e as? Song)?.track
    Row(Modifier.fillMaxWidth().widthIn(max = 760.dp).padding(horizontal = side(), vertical = 6.dp).tap(sh, sink = 0.985f, onClick = onClick).clip(sh).background(p.panel.part(if (p.dark) 0.72f else 0.92f)).border(1.dp, p.line, sh).padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Art(c?.art ?: t?.art, Modifier.size(96.dp), if (c?.kind == Kind.Artist) CircleShape else RoundedCornerShape(18.dp), 400); Spacer(Modifier.width(18.dp)); Column(Modifier.weight(1f)) { T("TOP RESULT", Type.tag, color = p.accent); T(c?.title ?: t!!.title, Type.title.copy(fontSize = 25.sp, lineHeight = 29.sp), lines = 2); T(c?.subtitle?.ifEmpty { c.kind.name } ?: t!!.artist, Type.small, color = p.soft) }; if (t != null) Box(Modifier.size(50.dp).clip(CircleShape).background(p.text), contentAlignment = Alignment.Center) { Ic(Icons.Rounded.PlayArrow, 30.dp, p.ground) } } }

// ---- albums, playlists, concerts
@Composable
private fun CollectionPage(c: Card, tracks: List<Track>, facts: String, about: String? = null, by: Ref? = null, own: String? = null, shelves: List<Shelf> = emptyList(), numbers: Boolean, state: Load<*>, again: () -> Unit, st: LazyListState = rememberLazyListState(), more: Boolean = false, picture: (@Composable (Dp) -> Unit)? = null, extra: (@Composable () -> Unit)? = null) {
    val app = LocalApp.current; val d by app.library.data.collectAsState(); val p = paint; val menu = LocalMenu.current; val art = c.art ?: tracks.firstOrNull()?.art; var find by remember { mutableStateOf("") }; var finding by remember { mutableStateOf(false) }; var full by remember { mutableStateOf(false) }
    BoxWithConstraints { val wide = maxWidth > 700.dp; val shown = if (find.isBlank()) tracks else tracks.filter { it.title.contains(find, true) || it.artist.contains(find, true) }; val size = if (wide) 240.dp else (maxWidth * 0.58f).coerceAtMost(280.dp)
        LazyColumn(Modifier.fillMaxSize(), st, pads()) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = side(), vertical = 4.dp)) { if (LocalForm.current != Form.Tv) RoundB(Icons.AutoMirrored.Rounded.ArrowBack, "Back", 44.dp, 23.dp, fill = p.high.part(0.8f)) { app.nav.back() }; Spacer(Modifier.weight(1f)); if (tracks.size > 8 && LocalForm.current != Form.Tv) RoundB(Icons.Rounded.Search, "Find in this list", 44.dp, 22.dp, fill = p.high.part(0.8f)) { finding = !finding; find = "" } }
                val info = @Composable { al: Alignment.Horizontal -> Column(horizontalAlignment = al) { val ta = if (al == Alignment.CenterHorizontally) TextAlign.Center else TextAlign.Start
                    if (c.kind == Kind.Concert) { Tag("LOSSLESS CONCERT"); Spacer(Modifier.height(8.dp)) }
                    T(c.title, Type.title.copy(fontSize = if (wide) 40.sp else 27.sp, lineHeight = if (wide) 44.sp else 31.sp), lines = 3, align = ta); val who = by?.name ?: c.subtitle
                    if (who.isNotEmpty()) Box(if (by?.id?.startsWith("UC") == true) Modifier.tap(RoundedCornerShape(8.dp)) { app.nav.go(Page.ArtistPage(by.id, by.name)) }.padding(vertical = 3.dp) else Modifier.padding(vertical = 3.dp)) { T(who, Type.item.copy(fontSize = 16.sp), color = if (by?.id != null) p.accent else p.soft, lines = 2, align = ta) }
                    val total = tracks.sumOf { it.seconds }; T(facts.ifEmpty { listOfNotNull("${tracks.size} songs".takeIf { tracks.isNotEmpty() }, if (total > 0) "${total / 60} minutes" else null).joinToString(" • ") }, Type.small, color = p.faint, lines = 2, align = ta); Spacer(Modifier.height(16.dp))
                    Row(Modifier.focusGroup(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { if (tracks.isNotEmpty()) { Pill("Play", Icons.Rounded.PlayArrow, true, true) { app.player.play(tracks, 0, c.title) }; RoundB(Icons.Rounded.Shuffle, "Shuffle", 48.dp, 23.dp, fill = p.high) { app.player.play(tracks, 0, c.title, shuffle = true) }
                        SaveButton(tracks) }
                        if (own == null) { val k = d.saved.any { it.id == c.id }; RoundB(if (k) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (k) "Remove from your library" else "Keep in your library", 48.dp, 23.dp, if (k) p.accent else p.text, p.high) { app.library.keep(c.copy(art = art)) } } else RoundB(Icons.Rounded.MoreHoriz, "More", 48.dp, 23.dp, fill = p.high) { d.playlists.firstOrNull { it.id == own }?.let { pl -> menu(Menu.Pick(pl.name, listOf("Rename", "Copy as text", "Delete"), -1) { i -> when (i) { 0 -> app.scope.launch { delay(250); menu(Menu.Name(pl)) }; 1 -> { app.platform.copy(pl.tracks.joinToString("\n") { "${it.artist} - ${it.title}" }); app.say("Copied") }; else -> { app.library.delete(own); app.nav.back() } } }) } } } } }
                val pic = @Composable { picture?.invoke(size) ?: Art(art, Modifier.size(size).shadow(26.dp, RoundedCornerShape(26.dp), spotColor = Color.Black), RoundedCornerShape(26.dp), 900, icon(c.kind)) }
                if (wide) Row(Modifier.fillMaxWidth().padding(horizontal = side(), vertical = 14.dp), verticalAlignment = Alignment.Bottom) { pic(); Spacer(Modifier.width(30.dp)); Box(Modifier.weight(1f)) { info(Alignment.Start) } } else Column(Modifier.fillMaxWidth().padding(horizontal = side()), horizontalAlignment = Alignment.CenterHorizontally) { pic(); Spacer(Modifier.height(20.dp)); info(Alignment.CenterHorizontally) }
                if (finding) Field(find, "Find in this list", Modifier.fillMaxWidth().padding(horizontal = side(), vertical = 10.dp)) { find = it }
                if (!about.isNullOrBlank()) Box(Modifier.padding(horizontal = side(), vertical = 10.dp).tap(RoundedCornerShape(10.dp), sink = 0.99f) { full = !full }) { T(about, Type.body, color = p.soft, lines = if (full) 60 else 2) }
                extra?.invoke(); Spacer(Modifier.height(12.dp))
            }
            if (state is Load.Busy) item { Busy() }; if (state is Load.Failed) item { Sorry(state.why, again = again) }
            items(shown.size) { i -> val t = shown[i]; SongRow(t, number = if (numbers) i + 1 else null, art = !numbers, sub = t.artist.takeIf { numbers && it.isNotEmpty() }) { app.player.play(shown, i, c.title) } }
            if (state is Load.Done && tracks.isEmpty()) item { Sorry("Nothing in here yet", Icons.Rounded.MusicOff, null) }
            if (more) item { Busy() }
            items(shelves.size) { Box(Modifier.padding(top = 24.dp)) { ShelfView(shelves[it]) } }
        } }
}
@Composable
fun OpenedPage(card: Card) { val app = LocalApp.current; val sc = rememberCoroutineScope(); val l = load("open:${card.id}") { openCard(app, card) }; val s = l.state.value; val c = (s as? Load.Done)?.v; val later = remember(c) { mutableStateListOf<Track>() }; var next by remember(c) { mutableStateOf(c?.next) }; var busy by remember { mutableStateOf(false) }; val st = rememberLazyListState()
    CollectionPage(c?.card?.let { x -> x.copy(art = x.art ?: card.art) } ?: card, c?.tracks.orEmpty() + later, c?.facts.orEmpty(), c?.about, c?.by, shelves = c?.shelves.orEmpty(), numbers = card.kind == Kind.Album || card.kind == Kind.Concert, state = s, again = l.again, st = st, more = next != null)
    LaunchedEffect(c, next) { val n = next; if (n != null && !busy) { busy = true; try { val (t, m) = YtMusic.collectionMore(n); later += t; next = m.takeIf { t.isNotEmpty() && later.size < 5000 } } catch (e: CancellationException) { throw e } catch (_: Exception) { next = null } finally { busy = false } } } }
@Composable
fun OwnListPage(id: String) { val app = LocalApp.current; val d by app.library.data.collectAsState(); val pl = d.playlists.firstOrNull { it.id == id } ?: return Column(Modifier.padding(pads())) { PageTop("Playlist"); Sorry("This playlist is gone", Icons.Rounded.MusicOff, null) }
    CollectionPage(Card(Kind.Playlist, id, pl.name, "Your playlist", pl.tracks.firstOrNull()?.art), pl.tracks, "", pl.about, own = id, numbers = false, state = Load.Done(Unit), again = {}, picture = { Cover(pl, it, RoundedCornerShape(26.dp)) }) }

// ---- artist
@Composable
fun ArtistView(page: Page.ArtistPage) { val app = LocalApp.current; val d by app.library.data.collectAsState(); val p = paint; val l = load("artist:${page.id}") { YtMusic.artist(page.id) }; val s = l.state.value; val a = (s as? Load.Done)?.v; val name = a?.card?.title ?: page.name; val art = a?.card?.art ?: page.art; var full by remember { mutableStateOf(false) }; var all by remember { mutableStateOf(false) }; val st = rememberLazyListState()
    BoxWithConstraints { val h = if (maxWidth > 700.dp) 400.dp else (maxWidth * 1.02f).coerceAtMost(460.dp)
        LazyColumn(Modifier.fillMaxSize(), st, PaddingValues(bottom = LocalFoot.current + 28.dp)) {
            item { Box(Modifier.fillMaxWidth().height(h)) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = if (st.firstVisibleItemIndex == 0) st.firstVisibleItemScrollOffset * 0.4f else 0f; compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to Color.Black, 0.45f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn) }) { Art(art, Modifier.fillMaxSize(), RectangleShape, 1200, Icons.Rounded.Person, BiasAlignment(0f, -0.55f)) }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(0.35f), 0.25f to Color.Transparent, 0.45f to Color.Transparent, 0.85f to p.ground.copy(0.55f), 1f to Color.Transparent)))
                if (LocalForm.current != Form.Tv) RoundB(Icons.AutoMirrored.Rounded.ArrowBack, "Back", 44.dp, 23.dp, Color.White, Color.Black.copy(0.4f), Modifier.padding(top = LocalHead.current + 14.dp, start = side())) { app.nav.back() }
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = side(), vertical = 10.dp)) { T(name, Type.hero, lines = 2); a?.listeners?.let { T(it, Type.item, color = p.soft) }; Spacer(Modifier.height(14.dp))
                    if (a != null) Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(9.dp)) { Pill("Shuffle", Icons.Rounded.Shuffle, true, true) { app.scope.launch { val t = runCatching { YtMusic.radio(null, a.shuffle ?: a.radio).tracks }.getOrNull()?.ifEmpty { null } ?: a.top; app.player.play(t, 0, name, station = a.radio) } }
                        if (a.radio != null) Pill(if (LocalWide.current) "Station" else "", Icons.Rounded.Sensors, big = true, modifier = Modifier.semantics { contentDescription = "Station" }) { app.scope.launch { runCatching { YtMusic.radio(null, a.radio) }.onSuccess { r -> app.player.play(r.tracks, 0, "Station: $name", station = a.radio) }.onFailure { app.say("That didn't load") } } }
                        val f = d.saved.any { it.id == page.id }; Pill(if (f) "Following" else "Follow", if (f) Icons.Rounded.Check else Icons.Rounded.Add, big = true) { app.library.keep(a.card.copy(id = page.id, kind = Kind.Artist, art = art, subtitle = "Artist")) } } } } }
            when (s) { Load.Busy -> item { Busy() }; is Load.Failed -> item { Sorry(s.why) { l.again() } }; is Load.Done -> { val top = a!!.top
                if (top.isNotEmpty()) { item { Heading("Popular", more = a.allSongs?.let { m -> { app.nav.go(Page.Opened(Card(Kind.Playlist, m.browse, "$name: all songs", art = art, params = m.params))) } }) }; items(minOf(top.size, if (all) 20 else 5)) { i -> SongRow(top[i], number = i + 1) { app.player.play(top, i, name) } } }
                items(a.shelves.size) { Box(Modifier.padding(top = 22.dp)) { ShelfView(a.shelves[it]) } }
                if (!a.about.isNullOrBlank()) item { Column(Modifier.padding(top = 26.dp)) { Heading("About"); Box(Modifier.padding(horizontal = side(), vertical = 6.dp).tap(RoundedCornerShape(12.dp), sink = 0.99f) { full = !full }) { T(a.about, Type.body.copy(lineHeight = 22.sp), color = p.soft, lines = if (full) 100 else 5) } } } } }
        } } }

// ---- radio and concerts
private val Genres = listOf("bollywood", "pop", "rock", "jazz", "classical", "electronic", "chillout", "lofi", "hiphop", "news", "metal", "ambient", "country", "blues", "reggae", "oldies")
@Composable
fun RadioView() { val app = LocalApp.current; val d by app.library.data.collectAsState(); var pick by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(if (d.stations.isNotEmpty()) 0 else 1) }; val c = d.settings.region ?: app.platform.country; val names = listOf("Mine", "Near you", "Lossless", "World") + Genres.map { it.replaceFirstChar(Char::uppercase) }; var q by remember { mutableStateOf("") }; var ask by remember { mutableStateOf("") }; LaunchedEffect(q) { delay(400); ask = q.trim() }
    val l = load("radio:$pick:$ask:$c", 30) { if (ask.length > 1) Radio.search(ask) else when (pick) { 0 -> emptyList(); 1 -> Radio.near(c); 2 -> Radio.lossless(); 3 -> Radio.top(); else -> Radio.genre(Genres[pick - 4]) } }
    LazyColumn(contentPadding = pads()) { item { PageTop("Radio", sub = "Live from everywhere"); Field(q, "Name of a station", Modifier.fillMaxWidth().widthIn(max = 760.dp).padding(horizontal = side(), vertical = 6.dp)) { q = it }; Spacer(Modifier.height(6.dp)); Chips(names, if (ask.length > 1) -1 else pick) { q = ""; ask = ""; pick = it }; Spacer(Modifier.height(10.dp)) }
        if (pick == 0 && ask.length < 2) { val s = d.stations; items(s.size) { i -> SongRow(s[i], sub = s[i].quality) { app.player.play(listOf(s[i]), 0, "Radio") } }; if (s.isEmpty()) item { Sorry("Stations you keep appear here. Hold a station to keep it", Icons.Rounded.Radio, null) } }
        else when (val s = l.state.value) { Load.Busy -> item { Busy() }; is Load.Failed -> item { Sorry(s.why) { l.again() } }; is Load.Done -> { items(s.v.size) { i -> val t = s.v[i]; SongRow(t, sub = listOfNotNull(t.quality?.takeIf { !t.lossless }, t.artist.ifEmpty { null }).joinToString(" • "), trailing = if (LocalForm.current == Form.Tv) null else ({ val on = d.stations.any { it.id == t.id }; RoundB(if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (on) "Remove from your stations" else "Keep this station", 42.dp, 21.dp, if (on) Color(0xFFFF4D6D) else paint.soft) { app.library.station(t) } })) { app.player.play(listOf(t), 0, "Radio") } }; if (s.v.isEmpty()) item { Sorry("No stations found", Icons.Rounded.Radio, null) } } } } }
@Composable
fun ConcertsView() { var q by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }; var ask by remember { mutableStateOf(q) }; LaunchedEffect(q) { delay(500); ask = q.trim() }
    if (ask.length > 2) { val l = load("concerts:$ask") { Concerts.search(ask) }; val s = l.state.value; if (s is Load.Done && s.v.isNotEmpty()) { CardGrid("Lossless concerts", s.v.map { (it as Tile).card }) { ConcertField(q) { q = it } }; return }; Column(Modifier.padding(pads())) { PageTop("Lossless concerts"); ConcertField(q) { q = it }; when (s) { is Load.Failed -> Sorry(s.why) { l.again() }; is Load.Done -> Sorry("No concerts found. Bands decide themselves whether their shows may be shared", Icons.Rounded.Stadium, null); else -> Busy() } }; return }
    val all = Concerts.Pick.entries.map { p -> load("concerts:${p.name}") { Concerts.shelf(p) } }
    LazyColumn(contentPadding = pads(), verticalArrangement = Arrangement.spacedBy(22.dp)) { item { PageTop("Lossless concerts"); T("Whole shows in FLAC, many in 24-bit, shared with the bands' blessing. Every detail of the recording arrives.", Type.body, Modifier.padding(horizontal = side(), vertical = 4.dp).widthIn(max = 700.dp), paint.soft, 4); ConcertField(q) { q = it } }; items(all.size) { i -> when (val s = all[i].state.value) { is Load.Done -> ShelfView(s.v); is Load.Failed -> if (i == 0) Sorry(s.why) { all.forEach { it.again() } }; else -> if (i == 0) Ghosts() } } } }
@Composable private fun ConcertField(q: String, f: (String) -> Unit) = Field(q, "Band, place or year", Modifier.fillMaxWidth().widthIn(max = 760.dp).padding(horizontal = side(), vertical = 8.dp), onChange = f)

// ---- library
@Composable
fun MinePage() { val app = LocalApp.current; val d by app.library.data.collectAsState(); val menu = LocalMenu.current; val p = paint; val form = LocalForm.current; var f by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }; val kinds = listOf("Playlists", "Albums", "Artists")
    LazyColumn(contentPadding = pads()) {
        item { PageTop("Library", false) { if (form != Form.Tv) { RoundB(Icons.Rounded.FileDownload, "Bring playlists from elsewhere", 44.dp, 23.dp) { app.nav.go(Page.ImportPage()) }; RoundB(Icons.Rounded.Add, "New playlist", 44.dp, 26.dp) { menu(Menu.Name(null)) } } }
            class B(val t: String, val n: String, val i: ImageVector, val a: Long, val b: Long, val to: Page); val jobs = app.downloads.jobs.size
            val l = listOf(B("Liked", "${d.liked.size} songs", Icons.Rounded.Favorite, 0xFFFF5C7A, 0xFFB3247A, Page.Mine2("liked")), B("Downloads", if (jobs > 0) "$jobs on their way" else "${d.downloads.size} songs", Icons.Rounded.DownloadDone, 0xFF17A673, 0xFF0F6E8C, Page.Mine2("downloads")), B("On this device", "Your own files", Icons.Rounded.Folder, 0xFF6A5CFF, 0xFF3B37B8, Page.Mine2("own")), B("In numbers", "Your listening", Icons.Rounded.Insights, 0xFFFF9A3D, 0xFFE0523D, Page.Rotation))
            BoxWithConstraints(Modifier.padding(horizontal = side(), vertical = 8.dp)) { val n = if (maxWidth > 760.dp) 4 else 2; Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) { l.chunked(n).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { r.forEach { b -> val sh = RoundedCornerShape(22.dp); Column(Modifier.weight(1f).height(104.dp).tap(sh, grow = 1.03f) { app.nav.go(b.to) }.clip(sh).background(p.panel.part(if (p.dark) 0.72f else 0.92f)).border(1.dp, p.line, sh).padding(15.dp)) { Mark(b.i, b.a, b.b); Spacer(Modifier.weight(1f)); T(b.t, Type.item); T(b.n, Type.small, color = p.soft) } } } } } }
            Spacer(Modifier.height(10.dp)); Segments(kinds, f, Modifier.padding(horizontal = side()).widthIn(max = 460.dp).fillMaxWidth()) { f = it }; Spacer(Modifier.height(10.dp)) }
        if (f == 0) { items(d.playlists.size) { i -> val pl = d.playlists[i]; Row(Modifier.fillMaxWidth().padding(horizontal = side() - 8.dp).tap(RoundedCornerShape(16.dp), sink = 0.985f) { app.nav.go(Page.OwnList(pl.id)) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Cover(pl, 58.dp); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { T(pl.name, Type.item); T("${pl.tracks.size} songs", Type.small, color = p.soft) }; Ic(Icons.AutoMirrored.Rounded.KeyboardArrowRight, 22.dp, p.faint) } } }
        val s = d.saved.filter { when (f) { 0 -> it.kind == Kind.Playlist || it.kind == Kind.Podcast; 1 -> it.kind == Kind.Album || it.kind == Kind.Concert; else -> it.kind == Kind.Artist } }; items(s.size) { CardRow(s[it]) }
        if (f == 1 && app.server() != null) item { val a = load("server:new", 10) { app.server()!!.albums("newest") }.state.value; if (a is Load.Done) Box(Modifier.padding(top = 16.dp)) { ShelfView(Shelf("On your server", a.v, strap = "YOUR OWN MUSIC")) } }
        if (s.isEmpty() && (f != 0 || d.playlists.isEmpty())) item { Sorry(when (f) { 0 -> "Make your first playlist, or bring yours from another service"; 1 -> "Albums you keep appear here"; else -> "Artists you follow appear here" }, icon(when (f) { 0 -> Kind.Playlist; 1 -> Kind.Album; else -> Kind.Artist }), if (f == 0 && form != Form.Tv) "Bring my playlists" else null) { app.nav.go(Page.ImportPage()) } }
    } }
@Composable
fun MineList(what: String) { val app = LocalApp.current; val d by app.library.data.collectAsState(); val p = paint; if (what == "own" && app.own == null) LaunchedEffect(Unit) { app.readOwn() }
    val (title, l) = when (what) { "liked" -> "Liked songs" to d.liked; "downloads" -> "Downloads" to d.downloads.values.sortedByDescending { it.at }.map { it.track }; else -> "On this device" to app.own.orEmpty() }; var sort by remember { mutableIntStateOf(0) }; var q by remember { mutableStateOf("") }
    val shown = remember(l, sort, q) { l.filter { q.isBlank() || it.title.contains(q, true) || it.artist.contains(q, true) || it.album?.name.orEmpty().contains(q, true) }.let { x -> when (sort) { 1 -> x.sortedBy { it.title.lowercase() }; 2 -> x.sortedBy { it.artist.lowercase() }; 3 -> x.sortedBy { it.album?.name.orEmpty().lowercase() }; else -> x } } }
    LazyColumn(contentPadding = pads()) { item { val sz = d.downloads.values.sumOf { it.size }; PageTop(title, sub = "${l.size} songs" + if (what == "downloads" && sz > 0) " • ${sz shr 20} MB" else "") { if (what == "own") { if (LocalForm.current != Form.Tv) RoundB(Icons.Rounded.CreateNewFolder, "Add a folder", 44.dp, 23.dp) { app.platform.pickFolder { f -> app.library.settings { it.copy(musicFolders = (it.musicFolders + f).distinct()) }; app.readOwn() } }; RoundB(Icons.Rounded.Refresh, "Look again", 44.dp, 23.dp) { app.readOwn() } } }
            if (l.isNotEmpty()) { BigPlay(shown, title, Modifier.padding(horizontal = side(), vertical = 10.dp)); if (l.size > 12 && LocalForm.current != Form.Tv) Field(q, "Find", Modifier.fillMaxWidth().widthIn(max = 760.dp).padding(horizontal = side(), vertical = 6.dp)) { q = it }; Segments(listOf("Newest", "Title", "Artist", "Album"), sort, Modifier.padding(horizontal = side(), vertical = 8.dp).widthIn(max = 460.dp).fillMaxWidth()) { sort = it } } }
        if (what == "downloads") { val j = app.downloads.jobs; items(j.size) { i -> val x = j[i]; SongRow(x.track, sub = x.failed ?: if (i == 0) "On its way" else "Waiting", trailing = { if (x.failed == null && i == 0) { Filling(x.progress, "", Modifier.width(92.dp), 32.dp); Spacer(Modifier.width(6.dp)) }; if (x.failed != null) RoundB(Icons.Rounded.Refresh, "Try again", 40.dp, 21.dp, p.accent) { app.downloads.retry() }; RoundB(Icons.Rounded.Close, "Stop", 40.dp, 20.dp, p.soft) { app.downloads.cancel(x.track.id) } }) { } } }
        if (what == "own" && app.own == null) item { Busy() } else if (l.isEmpty() && app.downloads.jobs.isEmpty()) item { Sorry(when (what) { "liked" -> "Touch the heart on a song you love"; "downloads" -> "Songs you download play without a network"; else -> "No music files found on this device" }, Icons.Rounded.MusicOff, null) }
        items(shown.size) { i -> SongRow(shown[i]) { app.player.play(shown, i, title) } } } }

// ---- looking back
@Composable
fun LookBack() { val app = LocalApp.current; val h by app.library.history.collectAsState(); val p = paint; var span by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(1) }; val days = listOf(7, 30, 365, 36500)
    val l = remember(h.size, span) { app.library.lookBack(System.currentTimeMillis() - days[span] * 86_400_000L) }
    LazyColumn(contentPadding = pads(), verticalArrangement = Arrangement.spacedBy(14.dp)) { item { PageTop("In numbers", sub = "Counted on this device, seen by nobody else"); Spacer(Modifier.height(8.dp)); Segments(listOf("Week", "Month", "Year", "All time"), span, Modifier.padding(horizontal = side()).widthIn(max = 460.dp).fillMaxWidth()) { span = it } }
        if (l.plays == 0) item { Sorry("Play some music, and your story begins here", Icons.Rounded.Insights, null) } else {
            item { val sh = RoundedCornerShape(28.dp); Column(Modifier.fillMaxWidth().padding(horizontal = side()).clip(sh).background(p.panel.part(if (p.dark) 0.72f else 0.92f)).border(1.dp, p.line, sh)) { Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) { Tide(0.42f); Column(horizontalAlignment = Alignment.CenterHorizontally) { val m = l.seconds / 60; Rolling(if (m >= 120) "${m / 60} h ${m % 60} min" else "$m min", Type.hero, p.text); T("of music", Type.item, color = p.soft) } }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 15.dp)) { listOf("${l.plays}" to "Songs", "${l.artists.size}" to "Artists", "${l.fresh}" to "New to you", "${l.streak}" to if (l.streak == 1) "Day" else "Days in a row").forEachIndexed { i, (n, t) -> if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(p.line)); Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Rolling(n, Type.head.copy(fontSize = 19.sp), p.text); T(t, Type.small, color = p.faint) } } } } }
            item { Heading("When you listen"); val top = (l.hours.maxOrNull() ?: 1).coerceAtLeast(1); Row(Modifier.fillMaxWidth().padding(horizontal = side(), vertical = 8.dp).height(110.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) { l.hours.forEachIndexed { i, s -> Column(Modifier.weight(1f).semantics(true) { contentDescription = "$i o'clock: ${s / 60} minutes" }, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.fillMaxWidth().height((4 + 82f * s / top).dp).clip(RoundedCornerShape(5.dp)).background(if (s == top) p.accent else p.accent.copy(0.38f))); T(if (i % 6 == 0) "$i" else "", Type.tag, color = p.faint) } } } }
            item { ShelfView(Shelf("Your artists", l.artists.take(15).map { Tile(Card(Kind.Artist, it.id.orEmpty(), it.name, "${it.seconds / 60} min", it.art)) })) }
            item { Heading("Your songs") }; val songs = l.songs.take(50).map { x -> Track(x.id!!, x.name, listOf(Ref(x.sub)), art = x.art, source = if (x.id.length == 11) Source.YouTube else if ("archive.org" in x.id) Source.Archive else Source.File) }; items(songs.size) { i -> SongRow(songs[i], number = i + 1, sub = "${songs[i].artist} • ${l.songs[i].plays} times") { app.player.play(songs, i, "Your songs") } } } } }

// ---- bringing playlists
@Composable
fun ImportView(link: String) { val app = LocalApp.current; val p = paint; var text by remember { mutableStateOf(link) }; val sc = rememberCoroutineScope(); var note by remember { mutableStateOf<String?>(null) }; var done by remember { mutableFloatStateOf(-1f) }; var missed by remember { mutableStateOf<List<Import.Wanted>>(emptyList()) }
    fun go() { sc.launch { note = "Reading…"; missed = emptyList(); try { val f = Import.read(text.trim()); if (f.card != null) { val c = YtMusic.collection(f.card); val all = c.tracks.toMutableList(); var n = c.next; while (n != null && all.size < 5000) { note = "${all.size} songs…"; val (t, m) = YtMusic.collectionMore(n); all += t; n = m.takeIf { t.isNotEmpty() } }; val pl = app.library.create(c.card.title, all); note = null; app.nav.back(); app.nav.go(Page.OwnList(pl.id)) } else {
            val got = arrayOfNulls<Track>(f.wanted.size); var k = 0; done = 0f; f.wanted.indices.chunked(4).forEach { c -> coroutineScope { c.map { i -> launch { got[i] = runCatching { f.wanted[i].let { YtMusic.match(it.title, it.artist, it.seconds) } }.getOrNull() } } }; k += c.size; done = k.toFloat() / f.wanted.size; note = "“${f.name}”: found ${got.count { it != null }} of ${f.wanted.size}" }
            val pl = app.library.create(f.name, got.filterNotNull()); missed = f.wanted.filterIndexed { i, _ -> got[i] == null }; done = -1f; note = "“${pl.name}” is in your library: ${pl.tracks.size} of ${f.wanted.size} songs"; if (missed.isEmpty()) { app.nav.back(); app.nav.go(Page.OwnList(pl.id)) } } } catch (e: CancellationException) { throw e } catch (e: Exception) { done = -1f; note = plain(e) } } }
    LaunchedEffect(Unit) { if (link.isNotEmpty()) go() }
    LazyColumn(contentPadding = pads()) { item { PageTop("Bring your music"); Column(Modifier.padding(horizontal = side()).widthIn(max = 760.dp)) { T("Paste the link of a public playlist or album from Spotify, Apple Music, Deezer, Tidal, JioSaavn or YouTube. A list of songs works as well, one “Artist - Song” on each line, or the CSV that other tools export.", Type.body, color = p.soft, lines = 8); Spacer(Modifier.height(16.dp)); Field(text, "Link or list", Modifier.fillMaxWidth(), Icons.Rounded.Link, lines = 6) { text = it }; Spacer(Modifier.height(14.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Pill("Bring it here", Icons.Rounded.FileDownload, true, true) { if (done < 0) go() }; Pill("From a file", Icons.Rounded.FileOpen, big = true) { app.platform.pickText { text = it; go() } } }; note?.let { Spacer(Modifier.height(18.dp)); T(it, Type.item, lines = 3) }; if (done >= 0) { Spacer(Modifier.height(12.dp)); Filling(done, "Looking for your songs", Modifier.fillMaxWidth()) }; if (missed.isNotEmpty()) { Spacer(Modifier.height(16.dp)); T("Not found:", Type.item); missed.take(50).forEach { T("${it.artist} - ${it.title}", Type.small, color = p.soft) } } } } } }

// ---- settings
val Accents = listOf(null, 0xFFFF7A45, 0xFFFF4D6D, 0xFFE0368C, 0xFFA855F7, 0xFF5B6CFF, 0xFF1FA2FF, 0xFF14B8A6, 0xFF22B455, 0xFFE5B100)
private val Regions = listOf("IN" to "India", "US" to "United States", "GB" to "United Kingdom", "CA" to "Canada", "AU" to "Australia", "AE" to "United Arab Emirates", "PK" to "Pakistan", "BD" to "Bangladesh", "NP" to "Nepal", "DE" to "Germany", "FR" to "France", "ES" to "Spain", "IT" to "Italy", "NL" to "Netherlands", "SE" to "Sweden", "BR" to "Brazil", "MX" to "Mexico", "JP" to "Japan", "KR" to "South Korea", "ID" to "Indonesia", "TR" to "Turkey", "ZA" to "South Africa", "NG" to "Nigeria", "EG" to "Egypt", "SA" to "Saudi Arabia", "SG" to "Singapore", "PH" to "Philippines", "PL" to "Poland", "PT" to "Portugal")
@Composable
fun SettingsView() { val app = LocalApp.current; val d by app.library.data.collectAsState(); val s = d.settings; val p = paint; val menu = LocalMenu.current; val form = LocalForm.current; fun set(f: (Settings) -> Settings) = app.library.settings(f)
    val sc = rememberCoroutineScope()
    @Composable fun Group(title: String, body: @Composable () -> Unit) { Column(Modifier.fillMaxWidth().widthIn(max = 760.dp).padding(horizontal = side(), vertical = 8.dp)) { T(title, Type.small.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(start = 18.dp, bottom = 7.dp), p.soft); Grouped { body() } } }
    @Composable fun Go(name: String, about: String?, i: ImageVector, f: () -> Unit) = Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(16.dp), sink = 0.985f, onClick = f).padding(vertical = 14.dp, horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) { Ic(i, 23.dp, p.accent); Spacer(Modifier.width(16.dp)); Column(Modifier.weight(1f)) { T(name, Type.item); if (about != null) T(about, Type.small, color = p.soft, lines = 3) }; Ic(Icons.AutoMirrored.Rounded.KeyboardArrowRight, 22.dp, p.faint) }
    LazyColumn(contentPadding = pads()) { item { PageTop("Settings") }
        item { Group("Look") { Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) { T("Theme", Type.item); Spacer(Modifier.height(10.dp)); Segments(listOf("System", "Dark", "Black", "Light"), s.look.ordinal, Modifier.fillMaxWidth()) { i -> set { it.copy(look = Look.entries[i]) } } }
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) { T("Colour", Type.item); T("The first one follows the cover of the song", Type.small, color = p.soft); LazyRow(Modifier.padding(top = 12.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(Accents.size) { i -> val c = Accents[i]; val on = s.accent == c; Box(Modifier.size(42.dp).tap(CircleShape, label = if (c == null) "From the cover" else "Colour $i") { set { it.copy(accent = c) } }.clip(CircleShape).background(if (c == null) Brush.sweepGradient(listOf(Color(0xFFFF7A45), Color(0xFFE0368C), Color(0xFF5B6CFF), Color(0xFF14B8A6), Color(0xFFFF7A45))) else SolidColor(Color(c))), contentAlignment = Alignment.Center) { if (on) Tick(24.dp, Color.White) } } } }
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) { T("Player", Type.item); T("What stands in the middle while a song plays", Type.small, color = p.soft); Spacer(Modifier.height(10.dp)); Segments(listOf("Cover", "Record", "Orbit"), s.stage.ordinal, Modifier.fillMaxWidth()) { i -> set { it.copy(stage = Stage.entries[i]) } } }
            Toggle("3D touch", if (form == Form.Tv) "What the remote is on lifts and catches the light" else "Buttons, cards and covers tilt under your touch and catch the light", s.touch3d) { set { it.copy(touch3d = !it.touch3d) } }
            if (form != Form.Tv) { Toggle("Frosted glass", "Bars let the page shine through", s.glass) { set { it.copy(glass = !it.glass) } }; Toggle("Living background", "The cover's colours and a wave of sound move behind the player", s.motion) { set { it.copy(motion = !it.motion) } } }
            if (form == Form.Phone && app.platform.floats) Toggle("Small player when you leave", "A floating window appears while music plays", s.autoFloat) { set { it.copy(autoFloat = !it.autoFloat) } }
            Toggle("Find missing covers", "Looks up the title of your own file when it has no picture or no singer", s.findCovers) { set { it.copy(findCovers = !it.findCovers) } }
            Knob("Size of everything", "${(s.scale * 100).roundToInt()} %", s.scale, 0.8f..1.3f, step = 0.05f) { v -> set { it.copy(scale = round20(v)) } } } }
        item { Group("Sound") { Go("Studio", "Equaliser, headphones, remixes, crossfade", Icons.Rounded.Tune) { app.nav.go(Page.Studio) }; Choice(if (form == Form.Phone) "Streaming on Wi-Fi" else "Streaming", Quality.entries.map { it.label }, s.quality.ordinal, "Best takes the richest sound that YouTube Music has for a song") { i -> set { it.copy(quality = Quality.entries[i]) } }; if (form == Form.Phone) Choice("Streaming on mobile data", Quality.entries.map { it.label }, s.mobile.ordinal) { i -> set { it.copy(mobile = Quality.entries[i]) } } } }
        item { Group("Lyrics") { if (form != Form.Tv) Toggle("Words outside the app", "The line being sung, on the lock screen and in the media controls", s.lockLyrics) { set { it.copy(lockLyrics = !it.lockLyrics) } }; Knob("Size", "${(s.lyricsSize * 100).roundToInt()} %", s.lyricsSize, 0.7f..1.5f, step = 0.05f) { v -> set { it.copy(lyricsSize = round20(v)) } }; Knob("Timing", if (s.lyricsOffset == 0) "As written" else "${if (s.lyricsOffset > 0) "Earlier" else "Later"} by ${abs(s.lyricsOffset)} ms", s.lyricsOffset.toFloat(), -1500f..1500f, 0f, 50f) { v -> set { it.copy(lyricsOffset = (v / 50).roundToInt() * 50) } } } }
        item { Group("Music") { val r = s.region ?: app.platform.country; Choice("Country", Regions.map { it.second }, Regions.indexOfFirst { it.first == r }, "For charts, new releases and radio") { i -> set { it.copy(region = Regions[i].first) }; YtMusic.region = Regions[i].first; forgetPages() }; Toggle("Leave out explicit songs", "In stations and endless music", s.hideExplicit) { set { it.copy(hideExplicit = !it.hideExplicit) } }; Go("Your music server", if (s.serverHost.isEmpty()) "Navidrome and other Subsonic servers, lossless" else s.serverHost.substringAfter("://"), Icons.Rounded.Dns) { menu(Menu.ServerMenu) }; if (form != Form.Tv) Go("Bring playlists", "From Spotify, Apple Music, Deezer, Tidal, JioSaavn or a file", Icons.Rounded.FileDownload) { app.nav.go(Page.ImportPage()) } } }
        item { Group("Downloads and storage") { Choice("Quality of downloads", Quality.entries.map { it.label }, s.downloads.ordinal) { i -> set { it.copy(downloads = Quality.entries[i]) } }; if (form == Form.Phone) Toggle("Only on Wi-Fi", "", s.downloadWifi) { set { it.copy(downloadWifi = !it.downloadWifi) } }; val sizes = listOf(256, 512, 1024, 2048, 5120, 10240); Choice("Remember songs", sizes.map { if (it < 1024) "$it MB" else "${it / 1024} GB" }, sizes.indexOf(s.cacheMb), "Songs you heard play again without the network") { i -> set { it.copy(cacheMb = sizes[i]) } }; var used by remember { mutableStateOf<Long?>(null) }; LaunchedEffect(Unit) { used = withContext(Dispatchers.IO) { app.songs.size } }; Go("Empty the memory", used?.let { "${it shr 20} MB in use" }, Icons.Rounded.CleaningServices) { app.songs.clear(); used = 0; app.say("Emptied") } } }
        item { Group("Your data") { if (form != Form.Tv) { Go("Save a backup", "Likes, playlists, listening and settings in one file", Icons.Rounded.Save) { app.platform.saveText("BBM-play backup.json", app.library.export()) { ok -> app.say(if (ok) "Backup saved" else "The backup wasn't saved") } }; Go("Bring a backup back", "Adds to what is here and removes nothing", Icons.Rounded.SettingsBackupRestore) { app.platform.pickText { t -> runCatching { app.library.import(t) }.onSuccess { app.say("Done: $it added") }.onFailure { app.say("This isn't a BBM-play backup") } } } }; Go("Clear my listening history", null, Icons.Rounded.DeleteSweep) { menu(Menu.Ask("Clear your listening history?", "Your numbers start again at nothing. Likes and playlists stay.", "Clear") { app.library.clearHistory() }) } } }
        item { Group("BBM-play") { val u = app.updates; Toggle("Look for new versions", "At the start of the app", s.updates) { set { it.copy(updates = !it.updates) } }; Go("Check now", u.note ?: "Version ${app.platform.version}", Icons.Rounded.SystemUpdateAlt) { sc.launch { u.look(false) } }; Go("Open-source licences", "The texts that must travel with the app's building blocks", Icons.Rounded.Description) { app.nav.go(Page.Licences) } } }
        item { Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) { Crest(tall = 76.dp); Spacer(Modifier.height(14.dp)); T("No ads. No account. Nothing about you leaves this device.", Type.small, color = p.soft, lines = 2, align = TextAlign.Center) } }
    } }
private fun round20(v: Float) = (v * 20).roundToInt() / 20f
@Composable fun LicencesView() { val app = LocalApp.current; val t = remember { app.platform.licences().split("\n\n") }; LazyColumn(contentPadding = pads()) { item { PageTop("Open-source licences") }; items(t.size) { Box(Modifier.focusable()) { T(t[it], Type.small, Modifier.padding(horizontal = side(), vertical = 6.dp), paint.soft, 1000) } } } }
