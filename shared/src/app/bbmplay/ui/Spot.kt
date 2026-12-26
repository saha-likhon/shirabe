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
import kotlinx.coroutines.*
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import dev.chrisbanes.haze.*
import kotlin.math.*
import app.bbmplay.audio.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.text.style.TextAlign

/** One thing that Spotlight can do. */
private class Find(val section: String, val name: String, val sub: String, val icon: ImageVector, val art: String? = null, val round: Boolean = false, val go: () -> Unit)

/** Search that floats over whatever is on the page: type, press Enter, done. The arrows move the lit field, and the first answer finishes the word one is typing. */
@Composable
fun Spotlight(app: Bbm) { val nav = app.nav; val p = paint; val still = LocalStill.current; val form = LocalForm.current; val desk = form == Form.Desk; val tv = form == Form.Tv; val low = LocalLow.current; val haze = LocalHaze.current; val soft = form == Form.Phone && haze != null && app.platform.blurs && app.library.data.collectAsState().value.settings.glass
    // On a phone the whole page melts away behind the search.
    AnimatedVisibility(nav.spot, enter = fadeIn(tween(140)), exit = fadeOut(tween(160))) { Box(Modifier.fillMaxSize().then(if (soft) Modifier.hazeEffect(haze) { blurRadius = 30.dp; noiseFactor = 0f; backgroundColor = p.ground; tints = listOf(HazeTint(p.ground.copy(0.35f))) } else Modifier).background(Color.Black.copy(if (tv) 0.62f else if (form == Form.Phone && !soft) 0.46f else if (p.dark) 0.34f else 0.14f)).pointerInput(Unit) { detectTapGestures { nav.spot = false } }) }
    BoxWithConstraints(Modifier.fillMaxSize()) { val maxHeight = maxHeight; val ime = WindowInsets.ime.asPaddingValues().calculateBottomPadding(); val top = if (desk) maxHeight * 0.16f else if (tv) 34.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + if (low) 6.dp else 12.dp; val rim = if (form == Form.Phone) 12.dp else 20.dp
        AnimatedVisibility(nav.spot, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(top = top, start = rim, end = rim).then(if (tv && nav.spot) Modifier.stay() else Modifier), enter = fadeIn(tween(120)) + scaleIn(spring(0.74f, 480f), 0.93f), exit = fadeOut(tween(130)) + scaleOut(tween(150), 0.97f)) {
            var q by remember { mutableStateOf("") }; val focus = remember { FocusRequester() }; val fm = LocalFocusManager.current; val d by app.library.data.collectAsState(); var sug by remember { mutableStateOf<Suggestions?>(null) }; var at by remember { mutableIntStateOf(0) }; var lit by remember { mutableIntStateOf(-1) }; val clean = q.trim()
            LaunchedEffect(Unit) { repeat(12) { delay(20); if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
            LaunchedEffect(clean) { at = 0; if (clean.isEmpty()) { sug = null; return@LaunchedEffect }; delay(140); sug = runCatching { YtMusic.suggest(clean) }.getOrNull() }
            fun page(x: Page) { nav.spot = false; nav.go(x) }; fun all(t: String) { nav.spot = false; if (!app.link(t)) { nav.go(Page.Search); nav.ask = t } }
            val pages = listOf(Find("Go to", "Home", "Page", Icons.Rounded.Home) { page(Page.Home) }, Find("Go to", "Explore", "Page", Icons.Rounded.Explore) { page(Page.Explore) }, Find("Go to", "Library", "Page", Icons.Rounded.LibraryMusic) { page(Page.Mine) }, Find("Go to", "Liked songs", "Page", Icons.Rounded.Favorite) { page(Page.Mine2("liked")) }, Find("Go to", "Downloads", "Page", Icons.Rounded.Download) { page(Page.Mine2("downloads")) }, Find("Go to", "On this device", "Page", Icons.Rounded.Folder) { page(Page.Mine2("own")) }, Find("Go to", "Radio", "Page", Icons.Rounded.Radio) { page(Page.RadioPage) }, Find("Go to", "Studio", "Page", Icons.Rounded.Tune) { page(Page.Studio) }, Find("Go to", "Settings", "Page", Icons.Rounded.Settings) { page(Page.SettingsPage) })
            fun song(sec: String, t: Track) = Find(sec, t.title, t.artist, if (t.live) Icons.Rounded.Radio else Icons.Rounded.MusicNote, t.art) { nav.spot = false; if (t.source == Source.YouTube) app.player.playRadio(t, "Search") else app.player.play(listOf(t), 0, "Search") }
            val mine = remember(clean, d.liked, d.recent, d.playlists, d.downloads, app.own) { if (clean.isEmpty()) emptyList() else (d.recent + d.liked + d.downloads.values.map { it.track } + d.playlists.flatMap { it.tracks } + app.own.orEmpty()).asSequence().filter { it.title.startsWith(clean, true) || it.title.contains(" $clean", true) || it.artist.startsWith(clean, true) }.distinctBy { it.id }.take(4).toList() }
            val l = remember(clean, mine, sug, d.recent, d.searches) { buildList { if (clean.isEmpty()) { d.recent.take(4).forEach { add(song("Play it again", it)) }; d.searches.take(3).forEach { w -> add(Find("Lately", w, "", Icons.Rounded.History) { all(w) }) }; addAll(pages.take(4)) } else {
                pages.filter { it.name.startsWith(clean, true) }.forEach { add(it) }; mine.forEach { add(song("Yours", it)) }; d.playlists.filter { it.name.contains(clean, true) }.take(3).forEach { x -> add(Find("Yours", x.name, "${x.tracks.size} songs", Icons.AutoMirrored.Rounded.QueueMusic, x.tracks.firstOrNull()?.art) { page(Page.OwnList(x.id)) }) }
                sug?.hits?.take(4)?.forEach { e -> when (e) { is Song -> add(song("Top hits", e.track)); is Tile -> add(Find("Top hits", e.card.title, e.card.subtitle.ifEmpty { e.card.kind.name }, icon(e.card.kind), e.card.art, e.card.kind == Kind.Artist) { nav.spot = false; app.open(e.card) }) } }
                sug?.words?.filter { !it.equals(clean, true) }?.take(4)?.forEach { w -> add(Find("Suggestions", w, "", Icons.Rounded.Search) { all(w) }) }; add(Find("Everywhere", "Show all for “$clean”", "", Icons.Rounded.TravelExplore) { all(clean) }) } } }
            val pick = at.coerceIn(0, (l.size - 1).coerceAtLeast(0)); val rest = l.getOrNull(pick)?.name?.takeIf { clean.isNotEmpty() && it.startsWith(q, true) && it.length > q.length }?.drop(q.length).orEmpty(); val sh = RoundedCornerShape(30.dp); val st = rememberLazyListState()
            // Rows and headings, with the place of each choice.
            val rows = remember(l) { buildList<Any> { var sec = ""; l.forEachIndexed { i, f -> if (f.section != sec) { sec = f.section; add(sec) }; add(i) } } }
            LaunchedEffect(pick) { val r = rows.indexOf(pick); val v = st.layoutInfo.visibleItemsInfo; if (r >= 0 && v.isNotEmpty() && (r < v.first().index + 1 || r > v.last().index - 1)) st.animateScrollToItem((r - 2).coerceAtLeast(0)) }
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().shadow(if (p.dark) 50.dp else 34.dp, sh, spotColor = Color.Black.copy(0.5f), ambientColor = Color.Black.copy(0.35f)).glass(sh, strong = true).pointerInput(Unit) { detectTapGestures { } }.onPreviewKeyEvent { e -> if (tv || e.type != KeyEventType.KeyDown) false else when (e.key) { Key.DirectionDown -> { at = (pick + 1).coerceAtMost(l.lastIndex); true }; Key.DirectionUp -> { at = (pick - 1).coerceAtLeast(0); true }; Key.Enter, Key.NumPadEnter -> { l.getOrNull(pick)?.go?.invoke(); true }; Key.Tab, Key.DirectionRight -> if (rest.isNotEmpty()) { q += rest; true } else e.key == Key.Tab; Key.Escape -> { if (q.isEmpty()) nav.spot = false else q = ""; true }; else -> false } }
                .then(if (still) Modifier else Modifier.animateContentSize(spring(0.86f, 480f)))) {
                Row(Modifier.fillMaxWidth().height(if (low) 54.dp else 64.dp).padding(start = 22.dp, end = if (desk) 22.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) { Ic(Icons.Rounded.Search, 27.dp, p.soft); Spacer(Modifier.width(15.dp)); val big = Type.head.copy(fontSize = if (form == Form.Phone) 19.sp else 22.sp, fontWeight = FontWeight.Medium)
                    Box(Modifier.weight(1f)) { if (q.isEmpty()) T(if (form == Form.Phone) "Songs, artists, lyrics, links" else "Search your music and everything else", big, color = p.faint) else if (rest.isNotEmpty()) Row { T(q, big, color = Color.Transparent); T(rest, big, color = p.faint.copy(0.75f)) }
                        BasicTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e -> if (tv && e.key == Key.DirectionDown) { if (e.type == KeyEventType.KeyDown) fm.moveFocus(FocusDirection.Down); true } else false }.semantics { contentDescription = "Search" }, textStyle = big.copy(color = p.text), singleLine = true, cursorBrush = SolidColor(p.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { if (clean.isNotEmpty()) all(clean) }) }
                    l.getOrNull(pick)?.takeIf { clean.isNotEmpty() }?.art?.let { Art(it, Modifier.size(38.dp), RoundedCornerShape(11.dp), 160) }
                    if (!desk) { if (q.isNotEmpty()) RoundB(Icons.Rounded.Close, "Clear", 44.dp, 21.dp, p.soft) { q = ""; runCatching { focus.requestFocus() } } else if (app.platform.hasVoice) RoundB(Icons.Rounded.Mic, "Speak", 44.dp, 23.dp, p.accent) { app.platform.listen { all(it) } } } }
                Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(1.dp).background(p.line))
                LazyColumn(Modifier.heightIn(max = minOf(if (desk) 430.dp else 620.dp, maxHeight - top - ime - (if (desk) 110.dp else if (tv) 100.dp else 90.dp)).coerceAtLeast(100.dp)), st, PaddingValues(horizontal = 10.dp, vertical = 10.dp)) { items(rows.size) { i -> val r = rows[i]; if (r is String) T(r, Type.small.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(start = 12.dp, top = if (i == 0) 2.dp else 10.dp, bottom = 5.dp), p.faint) else { val n = r as Int; val f = l[n]; val on = if (tv) n == lit else n == pick && (desk || clean.isNotEmpty()); val c = if (on) p.onAccent else p.text
                    Row(Modifier.fillMaxWidth().height(if (desk) 48.dp else 56.dp).then(if (tv) Modifier.onFocusChanged { if (it.isFocused) lit = n else if (lit == n) lit = -1 } else Modifier).then(if (desk) Modifier else Modifier.tap(RoundedCornerShape(15.dp), sink = 0.985f, ring = false, label = f.name) { f.go() }).clip(RoundedCornerShape(15.dp)).background(if (on) p.accent else Color.Transparent).then(if (desk) Modifier.pointerInput(n) { awaitPointerEventScope { while (true) if (awaitPointerEvent().type == PointerEventType.Move) at = n } }.pointerInput(f) { detectTapGestures { f.go() } }.semantics(true) { contentDescription = f.name; selected = on; onClick { f.go(); true } } else Modifier.semantics { contentDescription = f.name; selected = on }).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) { val z = if (f.round) CircleShape else RoundedCornerShape(9.dp); if (f.art != null) Art(f.art, Modifier.size(if (desk) 34.dp else 40.dp), z, 120) else Box(Modifier.size(if (desk) 34.dp else 40.dp).clip(z).background(c.copy(0.10f)), contentAlignment = Alignment.Center) { Ic(f.icon, 19.dp, c) }
                        Spacer(Modifier.width(13.dp)); if (!desk) Column(Modifier.weight(1f)) { T(f.name, Type.item, color = c); if (f.sub.isNotEmpty() && f.sub != "Page") T(f.sub, Type.small, color = if (on) c.copy(0.85f) else p.soft) } else T(f.name, Type.item, Modifier.weight(1f, false), c); if (desk && f.sub.isNotEmpty()) { Spacer(Modifier.width(9.dp)); T(f.sub, Type.small, color = if (on) c.copy(0.85f) else p.soft) }; if (on && desk) { Spacer(Modifier.weight(0.001f)); Spacer(Modifier.width(8.dp)); Ic(Icons.AutoMirrored.Rounded.KeyboardReturn, 17.dp, c.copy(0.8f)) } } } } }
            } } } }
