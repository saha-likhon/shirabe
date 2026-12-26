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
import kotlinx.coroutines.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

sealed interface Menu { data class ForSong(val t: Track, val playing: Boolean = false, val list: String? = null) : Menu; data class ForCard(val c: Card) : Menu; data class Add(val t: List<Track>) : Menu; data object Sleep : Menu; data object StudioMenu : Menu; data class Name(val p: Playlist?, val t: List<Track> = emptyList()) : Menu; data class Ask(val title: String, val text: String, val yes: String, val run: () -> Unit) : Menu; data object Headphones : Menu; data object Update : Menu; data object ServerMenu : Menu; data class Pick(val title: String, val options: List<String>, val chosen: Int, val run: (Int) -> Unit) : Menu }
val LocalMenu = staticCompositionLocalOf<(Menu?) -> Unit> { {} }

/** Menus rise from the foot of a phone and stand in the middle of everything larger. */
@Composable fun MenuHost(menu: Menu?, close: () -> Unit) { var last by remember { mutableStateOf<Menu?>(null) }; if (menu != null) last = menu; val vis = remember { MutableTransitionState(false) }; vis.targetState = menu != null; if (!vis.currentState && !vis.targetState && vis.isIdle) return; val wide = LocalWide.current || LocalForm.current == Form.Tv; val m = last ?: return; val f = remember { FocusRequester() }
    val big = m is Menu.StudioMenu || m is Menu.Headphones || m is Menu.Update
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { if ((it.key == Key.Escape || it.key == Key.Back) && it.type == KeyEventType.KeyDown) { close(); true } else false }) { AnimatedVisibility(vis, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) { Box(Modifier.fillMaxSize().background(Color.Black.copy(0.55f)).pointerInput(Unit) { detectTapGestures { close() } }) }
        AnimatedVisibility(vis, Modifier.align(if (wide) Alignment.Center else Alignment.BottomCenter), enter = if (wide) scaleIn(spring(0.8f, 500f), 0.92f) + fadeIn() else slideInVertically(spring(0.86f, 420f)) { it }, exit = if (wide) scaleOut(targetScale = 0.95f) + fadeOut() else slideOutVertically(tween(200)) { it }) { val sh = if (wide) RoundedCornerShape(30.dp) else RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp); val p = paint
            LaunchedEffect(Unit) { delay(60); runCatching { f.requestFocus() } }
            Box(Modifier.then(if (wide) Modifier.padding(24.dp).width(if (big) 640.dp else 440.dp) else Modifier.fillMaxWidth()).heightIn(max = if (big) 900.dp else 640.dp).shadow(40.dp, sh).clip(sh).background(p.panel).background(Brush.verticalGradient(listOf(p.glow.copy(0.10f), Color.Transparent))).border(1.dp, p.line, sh).pointerInput(Unit) { detectTapGestures { } }) {
                Column(Modifier.focusRequester(f).focusGroup().then(if (wide) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)))) { if (!wide) Box(Modifier.fillMaxWidth().height(26.dp).pointerInput(Unit) { var y = 0f; detectVerticalDragGestures({ y = 0f }, { if (y > 40) close() }) { _, d -> y += d } }, contentAlignment = Alignment.Center) { Box(Modifier.size(38.dp, 5.dp).clip(CircleShape).background(p.text.copy(0.25f))) } else Spacer(Modifier.height(16.dp)); MenuBody(m, close) } } } } }

@Composable private fun Act(i: ImageVector, text: String, color: Color = paint.text, sub: String? = null, end: (@Composable () -> Unit)? = null, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).tap(RoundedCornerShape(16.dp), sink = 0.98f, onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Ic(i, 23.dp, color); Spacer(Modifier.width(18.dp)); Column(Modifier.weight(1f)) { T(text, Type.item.copy(fontSize = 15.5.sp), color = color); if (sub != null) T(sub, Type.small, color = paint.soft, lines = 2) }; end?.invoke() }
@Composable private fun Top(art: String?, title: String, sub: String, round: Boolean = false) = Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Art(art, Modifier.size(62.dp), if (round) CircleShape else RoundedCornerShape(14.dp), 240); Spacer(Modifier.width(15.dp)); Column { T(title, Type.head.copy(fontSize = 18.sp), lines = 2); T(sub, Type.small, color = paint.soft) } }

@Composable private fun ColumnScope.MenuBody(m: Menu, close: () -> Unit) { val app = LocalApp.current; val open = LocalMenu.current; val d by app.library.data.collectAsState(); val p = paint; val sc = Modifier.verticalScroll(rememberScrollState()); val tv = LocalForm.current == Form.Tv
    when (m) {
        is Menu.ForSong -> { val t = m.t; Column(sc.padding(bottom = 14.dp)) { Top(t.art, t.title, listOf(t.artist, t.album?.name.orEmpty()).filter { it.isNotEmpty() }.joinToString(" • ")); Spacer(Modifier.height(4.dp)); fun go(f: () -> Unit) { close(); f() }
            val liked = d.liked.any { it.id == t.id }; Act(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Remove from liked songs" else "Like", if (liked) Color(0xFFFF4D6D) else p.text) { go { app.library.like(t) } }
            if (!m.playing) { Act(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next") { go { app.player.playNext(listOf(t)); app.say("Plays next") } }; Act(Icons.AutoMirrored.Rounded.QueueMusic, "Add to the queue") { go { app.player.add(listOf(t)); app.say("Added to the queue") } } }
            if (t.live) Act(Icons.Rounded.Radio, if (d.stations.any { it.id == t.id }) "Remove from your stations" else "Keep this station") { go { app.library.station(t) } } else Act(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to a playlist") { open(Menu.Add(listOf(t))) }
            if (m.list != null) Act(Icons.Rounded.RemoveCircleOutline, "Remove from this playlist") { go { app.library.playlist(m.list) { x -> x.copy(tracks = x.tracks.filter { it.id != t.id }) } } }
            if (t.source == Source.YouTube) Act(Icons.Rounded.Sensors, "Start a station", sub = "Endless songs like this one") { go { app.player.playRadio(t, "Station: ${t.title}") } }
            if (!t.live && t.source != Source.File) { val has = d.downloads.containsKey(t.id); Act(if (has) Icons.Rounded.DeleteOutline else Icons.Rounded.Download, if (has) "Remove the download" else "Download") { go { if (has) app.downloads.delete(t.id) else app.downloads.add(listOf(t)) } } }
            t.album?.takeIf { it.id != null }?.let { a -> Act(Icons.Rounded.Album, "Go to the album", sub = a.name) { go { app.nav.go(Page.Opened(Card(if (t.source == Source.Archive) Kind.Concert else Kind.Album, if (t.source == Source.Server) "server:${a.id}" else a.id!!, a.name, art = t.art))) } } }
            t.artists.filter { it.id != null }.take(3).forEach { a -> Act(Icons.Rounded.Person, "Go to ${a.name}") { go { app.nav.go(Page.ArtistPage(a.id!!, a.name)) } } }
            if (!tv && t.source == Source.YouTube) Act(Icons.Rounded.IosShare, "Share") { go { app.platform.share(t.title, "${t.title} by ${t.artist}\nhttps://music.youtube.com/watch?v=${t.id}") } }
            if (t.source == Source.YouTube) Act(Icons.Rounded.VisibilityOff, if (t.id in d.hidden) "Show it in stations again" else "Never in my stations") { go { app.library.hide(t.id); app.say("Done") } } } }
        is Menu.ForCard -> { val c = m.c; val sco = rememberCoroutineScope(); Column(sc.padding(bottom = 14.dp)) { Top(c.art, c.title, c.subtitle, c.kind == Kind.Artist); fun with(f: (List<Track>) -> Unit) { close(); app.scope.launch { runCatching { if (c.kind == Kind.Artist) YtMusic.artist(c.id).top else openCard(app, c).tracks }.onSuccess(f).onFailure { app.say("That didn't load") } } }
            Act(Icons.Rounded.PlayArrow, "Play") { with { app.player.play(it, 0, c.title) } }; Act(Icons.Rounded.Shuffle, "Shuffle") { with { app.player.play(it, 0, c.title, shuffle = true) } }; Act(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next") { with { app.player.playNext(it) } }; Act(Icons.AutoMirrored.Rounded.QueueMusic, "Add to the queue") { with { app.player.add(it); app.say("Added to the queue") } }
            val s = d.saved.any { it.id == c.id }; Act(if (s) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd, if (s) "Remove from your library" else if (c.kind == Kind.Artist) "Follow" else "Keep in your library") { close(); app.library.keep(c) }; if (c.kind != Kind.Artist) Act(Icons.Rounded.Download, "Download all") { with { app.downloads.add(it) } } } }
        is Menu.Add -> Column(sc.padding(bottom = 14.dp)) { T("Add to a playlist", Type.head, Modifier.padding(horizontal = 24.dp, vertical = 8.dp)); Act(Icons.Rounded.Add, "New playlist", p.accent) { open(Menu.Name(null, m.t)) }; d.playlists.forEach { pl -> Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).tap(RoundedCornerShape(16.dp)) { app.library.addTo(pl.id, m.t); app.say("Added to ${pl.name}"); close() }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Cover(pl, 48.dp); Spacer(Modifier.width(15.dp)); Column { T(pl.name, Type.item); T("${pl.tracks.size} songs", Type.small, color = p.soft) } } } }
        is Menu.Name -> Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) { var n by remember { mutableStateOf(m.p?.name.orEmpty()) }; val fr = remember { FocusRequester() }; LaunchedEffect(Unit) { delay(250); runCatching { fr.requestFocus() } }; fun ok() { if (n.isBlank()) return; if (m.p == null) { val x = app.library.create(n, m.t); if (m.t.isEmpty()) app.nav.go(Page.OwnList(x.id)) else app.say("Added to ${x.name}") } else app.library.playlist(m.p.id) { it.copy(name = n.trim()) }; close() }
            T(if (m.p == null) "New playlist" else "Rename", Type.head, Modifier.padding(vertical = 10.dp)); Field(n, "Name", icon = null, focus = fr, action = ImeAction.Done, onDone = ::ok) { n = it }; Spacer(Modifier.height(18.dp)); Pill(if (m.p == null) "Create" else "Save", filled = true, big = true, modifier = Modifier.fillMaxWidth(), onClick = ::ok) }
        is Menu.Ask -> Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp, top = 8.dp)) { T(m.title, Type.head, lines = 3); Spacer(Modifier.height(8.dp)); T(m.text, Type.body, color = p.soft, lines = 12); Spacer(Modifier.height(22.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pill("Cancel", big = true, modifier = Modifier.weight(1f), onClick = close); Pill(m.yes, filled = true, big = true, modifier = Modifier.weight(1f)) { close(); m.run() } } }
        is Menu.Pick -> Column(sc.padding(bottom = 14.dp)) { T(m.title, Type.head, Modifier.padding(horizontal = 24.dp, vertical = 8.dp)); m.options.forEachIndexed { i, o -> Act(if (i == m.chosen) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked, o, if (i == m.chosen) p.accent else p.text) { close(); m.run(i) } } }
        Menu.Sleep -> { val s by app.player.state.collectAsState(); Column(sc.padding(bottom = 14.dp)) { T("Sleep timer", Type.head, Modifier.padding(horizontal = 24.dp, vertical = 8.dp)); s.sleepAt?.let { T("Stops in ${((it - System.currentTimeMillis()) / 60_000 + 1)} minutes. The music fades out gently.", Type.body, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), p.accent, 2) }
            for (n in listOf(10, 20, 30, 45, 60, 90)) Act(Icons.Rounded.Bedtime, "$n minutes") { app.player.sleep(n); close() }; Act(Icons.Rounded.LastPage, "When this song ends") { app.player.sleepAfterSong(); close() }; if (s.sleepAt != null || s.sleepAfterSong) Act(Icons.Rounded.Close, "Turn off", p.accent) { app.player.sleep(null); close() } } }
        Menu.StudioMenu -> StudioView(Modifier.weight(1f, false), PaddingValues(bottom = 24.dp))
        Menu.Headphones -> HeadphonePicker(close)
        Menu.Update -> { val u = app.updates; val r = u.found; Column(Modifier.padding(24.dp).padding(top = 0.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Logo(58.dp); Spacer(Modifier.width(16.dp)); Column { T("BBM-play ${r?.version.orEmpty()}", Type.title.copy(fontSize = 26.sp)); T("A new version is ready", Type.small, color = p.soft) } }; Spacer(Modifier.height(16.dp)); Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) { r?.notes.orEmpty().lines().filter { it.startsWith("- ") }.take(14).forEach { l -> Row(Modifier.padding(vertical = 6.dp)) { Box(Modifier.padding(top = 7.dp).size(7.dp).clip(CircleShape).background(p.warm)); Spacer(Modifier.width(12.dp)); T(l.removePrefix("- ").replace("**", ""), Type.body, lines = 5) } } }; u.note?.let { T(it, Type.small, color = p.accent, lines = 3) }; Spacer(Modifier.height(16.dp)); val pr = u.progress; if (pr != null) { Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(p.high)) { Box(Modifier.fillMaxHeight().fillMaxWidth(pr.coerceIn(0f, 1f)).background(p.warm, CircleShape)) }; T("${(pr * 100).toInt()} %", Type.small, Modifier.padding(top = 8.dp), p.soft) } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pill("Later", big = true, modifier = Modifier.weight(1f), onClick = close); Pill("Update now", Icons.Rounded.SystemUpdateAlt, true, true, Modifier.weight(1.4f)) { u.fetch() } } } }
        Menu.ServerMenu -> { var h by remember { mutableStateOf(d.settings.serverHost) }; var u by remember { mutableStateOf(d.settings.serverUser) }; var pw by remember { mutableStateOf("") }; var say by remember { mutableStateOf<String?>(null) }; val s2 = rememberCoroutineScope(); Column(sc.padding(horizontal = 24.dp).padding(bottom = 24.dp)) { T("Your music server", Type.head, Modifier.padding(vertical = 8.dp)); T("Navidrome, Gonic, Ampache and others that speak Subsonic. Files play as they are, lossless included. The password stays on this device.", Type.body, color = p.soft, lines = 5); Spacer(Modifier.height(14.dp)); Field(h, "Address, such as https://music.example.com", icon = Icons.Rounded.Dns, action = ImeAction.Next) { h = it }; Spacer(Modifier.height(10.dp)); Field(u, "User", icon = Icons.Rounded.Person, action = ImeAction.Next) { u = it }; Spacer(Modifier.height(10.dp)); Field(pw, "Password", icon = Icons.Rounded.Key, secret = true, action = ImeAction.Done) { pw = it }; say?.let { T(it, Type.small, Modifier.padding(top = 10.dp), p.accent, 3) }; Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { if (d.settings.serverHost.isNotEmpty()) Pill("Forget", big = true, modifier = Modifier.weight(1f)) { app.library.settings { it.copy(serverHost = "", serverUser = "") }; app.platform.secret("server", null); forgetPages(); close() }; Pill("Connect", filled = true, big = true, modifier = Modifier.weight(1f)) { val host = h.trim().let { if ("://" in it) it else "https://$it" }; say = "Connecting…"; s2.launch { try { Server(host, u.trim(), pw).ping(); app.platform.secret("server", pw); app.library.settings { it.copy(serverHost = host, serverUser = u.trim()) }; forgetPages(); app.say("Connected"); close() } catch (e: CancellationException) { throw e } catch (e: Exception) { say = plain(e) } } } } } }
    } }
suspend fun openCard(app: Bbm, c: Card): app.bbmplay.data.Collection = when { c.id.startsWith("server:") -> (app.server() ?: error("Your music server isn't set up")).album(c); c.kind == Kind.Concert -> Concerts.open(c); else -> YtMusic.collection(c) }

/** Four covers make a playlist's picture. */
@Composable fun Cover(pl: Playlist, size: Dp, shape: Shape = RoundedCornerShape(size * 0.14f)) { val a = pl.tracks.mapNotNull { it.art }.distinct().take(4); if (a.size < 4) Art(a.firstOrNull(), Modifier.size(size), shape, 544, Icons.AutoMirrored.Rounded.QueueMusic) else Column(Modifier.size(size).clip(shape)) { for (r in 0..1) Row(Modifier.weight(1f)) { for (c in 0..1) Art(a[r * 2 + c], Modifier.weight(1f).fillMaxHeight(), RectangleShape, 300) } } }

/** The mark: a play sign made of sound. */
@Composable fun Logo(size: Dp) = Canvas(Modifier.size(size)) { logo() }
fun DrawScope.logo(round: Float = 0.27f) { val s = size.minDimension; drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFB457), Color(0xFFFF6A4D), Color(0xFFE0368C), Color(0xFF7A3CF0)), Offset(0f, 0f), Offset(s, s)), cornerRadius = CornerRadius(s * round)); drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(0.28f), Color.Transparent), endY = s * 0.55f), cornerRadius = CornerRadius(s * round))
    // Five bars, each shorter than the last: sound on the left, a play sign from afar.
    val h = floatArrayOf(0.60f, 0.475f, 0.35f, 0.225f, 0.10f); val w = s * 0.078f; val gap = s * 0.115f; val x0 = s * 0.268f; for (i in h.indices) { val x = x0 + i * gap; drawRoundRect(Color.White, Offset(x, s * (0.5f - h[i] / 2)), Size(w, s * h[i]), CornerRadius(w / 2)) } }
