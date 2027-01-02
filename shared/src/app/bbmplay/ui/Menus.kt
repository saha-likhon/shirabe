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

sealed interface Menu { data class ForSong(val t: Track, val playing: Boolean = false, val list: String? = null) : Menu; data class ForCard(val c: Card) : Menu; data class Add(val t: List<Track>) : Menu; data object Sleep : Menu; data object Controls : Menu; data object StudioMenu : Menu; data object Loads : Menu; data object Where : Menu; data class Name(val p: Playlist?, val t: List<Track> = emptyList()) : Menu; data class Ask(val title: String, val text: String, val yes: String, val run: () -> Unit) : Menu; /** What a longer press on a button offers. */ data class Quick(val title: String, val sub: String = "", val art: String? = null, val acts: List<QuickAct>) : Menu; data object Headphones : Menu; data object Update : Menu; data object ServerMenu : Menu; data class BackupPass(val title: String, val text: String, val yes: String, val run: (String) -> Unit) : Menu; data class Poster(val t: Track, val lines: List<String>, val style: String) : Menu; data class Pick(val title: String, val options: List<String>, val chosen: Int, val run: (Int) -> Unit) : Menu }
class QuickAct(val icon: ImageVector, val name: String, val sub: String? = null, val on: Boolean = false, val stays: Boolean = false, val go: () -> Unit)
val LocalMenu = staticCompositionLocalOf<(Menu?) -> Unit> { {} }

/** Menus rise from the foot of a phone and stand in the middle of everything larger. */
@Composable fun MenuHost(menu: Menu?, back: () -> Unit, all: () -> Unit) { var last by remember { mutableStateOf<Menu?>(null) }; if (menu != null) last = menu; val vis = remember { MutableTransitionState(false) }; vis.targetState = menu != null; if (!vis.currentState && !vis.targetState && vis.isIdle) return; val wide = LocalWide.current || LocalForm.current == Form.Tv; val m = last ?: return; val f = remember { FocusRequester() }
    // A choice made in a sheet of its own leads back to where the question came from; every other sheet closes all.
    val app = LocalApp.current
    // Leaving the update sheet any way at all (Later, Back, outside, drag) puts it aside.
    val rawClose = if (m is Menu.Pick || m is Menu.Where || m is Menu.Headphones) back else all
    val close = { if (m is Menu.Update) app.updates.dismiss(); rawClose() }
    val big = m is Menu.StudioMenu || m is Menu.Loads || m is Menu.Where || m is Menu.Headphones || m is Menu.Update
    if (LocalForm.current == Form.Tv && menu != null) { val fm = LocalFocusManager.current; LaunchedEffect(menu) { repeat(12) { delay(60); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } } }
    Box(Modifier.fillMaxSize().stay().onPreviewKeyEvent { if ((it.key == Key.Escape || it.key == Key.Back) && it.type == KeyEventType.KeyDown) { if (m is Menu.Update) app.updates.dismiss(); back(); true } else false }) { AnimatedVisibility(vis, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) { Box(Modifier.fillMaxSize().background(Color.Black.copy(if (paint.dark) 0.45f else 0.22f)).pointerInput(Unit) { detectTapGestures { close() } }) }
        AnimatedVisibility(vis, Modifier.align(if (wide) Alignment.Center else Alignment.BottomCenter).windowInsetsPadding(WindowInsets.statusBars), enter = if (wide) scaleIn(spring(0.8f, 500f), 0.92f) + fadeIn() else slideInVertically(spring(0.86f, 420f)) { it }, exit = if (wide) scaleOut(targetScale = 0.95f) + fadeOut() else slideOutVertically(tween(200)) { it }) { val sh = if (wide) RoundedCornerShape(30.dp) else RoundedCornerShape(32.dp); val p = paint
            LaunchedEffect(Unit) { delay(60); runCatching { f.requestFocus() } }
            Box(Modifier.then(if (wide) Modifier.padding(24.dp).width(if (m is Menu.StudioMenu) 1060.dp else if (big) 640.dp else 440.dp) else Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(horizontal = 10.dp).padding(bottom = 10.dp).widthIn(max = 560.dp).fillMaxWidth()).heightIn(max = if (big) 900.dp else 640.dp).shadow(40.dp, sh).glass(sh, strong = true).pointerInput(Unit) { detectTapGestures { } }) {
                Column(Modifier.focusRequester(f).focusGroup()) { if (!wide) Box(Modifier.fillMaxWidth().height(26.dp).pointerInput(Unit) { var y = 0f; detectVerticalDragGestures({ y = 0f }, { if (y > 40) close() }) { _, d -> y += d } }, contentAlignment = Alignment.Center) { Box(Modifier.size(38.dp, 5.dp).clip(CircleShape).background(p.text.copy(0.25f))) } else Spacer(Modifier.height(16.dp)); MenuBody(m, close) }
                // Every sheet can be closed by hand; Esc, Back and a touch outside do the same.
                if (m !is Menu.StudioMenu && LocalForm.current != Form.Tv) RoundB(Icons.Rounded.Close, "Close", 36.dp, 18.dp, p.soft, p.text.copy(0.10f), Modifier.align(Alignment.TopEnd).padding(top = if (wide) 12.dp else 10.dp, end = 12.dp), onClick = close) } } } }

@Composable private fun Act(i: ImageVector, text: String, color: Color = paint.text, sub: String? = null, end: (@Composable () -> Unit)? = null, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).tap(RoundedCornerShape(16.dp), sink = 0.98f, onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Ic(i, 23.dp, color); Spacer(Modifier.width(18.dp)); Column(Modifier.weight(1f)) { T(text, Type.item.copy(fontSize = 15.5.sp), color = color); if (sub != null) T(sub, Type.small, color = paint.soft, lines = 2) }; end?.invoke() }
@Composable private fun Top(art: String?, title: String, sub: String, round: Boolean = false) = Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Art(art, Modifier.size(62.dp), if (round) CircleShape else RoundedCornerShape(14.dp), 240); Spacer(Modifier.width(15.dp)); Column(Modifier.padding(end = 34.dp)) { T(title, Type.head.copy(fontSize = 18.sp), lines = 2); T(sub, Type.small, color = paint.soft) } }

@Composable private fun ColumnScope.MenuBody(m: Menu, close: () -> Unit) { val app = LocalApp.current; val open = LocalMenu.current; val d by app.library.data.collectAsState(); val p = paint; val sc = Modifier.roll(); val tv = LocalForm.current == Form.Tv
    when (m) {
        Menu.Loads -> LoadsPanel(Modifier.weight(1f, false), close); Menu.Where -> WhereView(sc, close)
        is Menu.Quick -> Column(sc.padding(bottom = 14.dp)) { if (m.art != null || m.sub.isNotEmpty()) Top(m.art, m.title, m.sub) else T(m.title, Type.head, Modifier.padding(horizontal = 24.dp, vertical = 8.dp)); m.acts.forEach { a -> Act(a.icon, a.name, if (a.on) p.accent else p.text, a.sub, if (a.on) ({ Ic(Icons.Rounded.Check, 21.dp, p.accent) }) else null) { if (!a.stays) close(); a.go() } } }
        is Menu.ForSong -> { val t = m.t; Column(sc.padding(bottom = 14.dp)) { Top(t.art, t.title, listOf(t.artist, t.album?.name.orEmpty()).filter { it.isNotEmpty() }.joinToString(" • ")); Spacer(Modifier.height(4.dp)); fun go(f: () -> Unit) { close(); f() }
            val liked = d.liked.any { it.id == t.id }; Act(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Remove from liked songs" else "Like", if (liked) (if (p.dark) Color(0xFFFF4D6D) else Color(0xFFC81A40)) else p.text) { go { app.like(t) } }
            if (m.playing) { val s by app.player.state.collectAsState(); val left = s.sleepAt?.let { "${((it - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} min left" } ?: if (s.sleepAfterSong) "After this song" else null; Act(Icons.Rounded.Bedtime, "Sleep timer", if (left != null) p.accent else p.text, sub = left) { open(Menu.Sleep) }
                if (!tv && LocalForm.current == Form.Phone) { val party by app.party.ui.collectAsState(); Act(Icons.Rounded.Group, "Listen Together", if (party.inParty) p.accent else p.text, sub = if (party.inParty) "Party ${party.code} · ${party.members.size} listening" else "Hear this together with friends") { go { app.nav.go(Page.PartyPage) } } } }
            if (!m.playing) Act(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next") { go { app.player.playNext(listOf(t)); app.say("Plays next") } }
        Act(Icons.AutoMirrored.Rounded.QueueMusic, "Add to Queued songs") { go {
            if (m.playing) app.library.editQueued { it + t } else app.player.add(listOf(t))
            app.say("Added to Queued songs")
        } }
            if (t.live) Act(Icons.Rounded.Radio, if (d.stations.any { it.id == t.id }) "Remove from your stations" else "Keep this station") { go { app.library.station(t) } } else Act(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to a playlist") { open(Menu.Add(listOf(t))) }
            if (m.list != null) Act(Icons.Rounded.RemoveCircleOutline, "Remove from this playlist") { go { app.library.playlist(m.list) { x -> x.copy(tracks = x.tracks.filter { it.id != t.id }) } } }
            if (t.source == Source.YouTube) Act(Icons.Rounded.Sensors, "Start a station", sub = "Endless songs like this one") { go { app.player.playRadio(t, "Station: ${t.title}") } }
            if (!t.live && t.source != Source.File) { val has = d.downloads.containsKey(t.id); Act(if (has) Icons.Rounded.DeleteOutline else Icons.Rounded.Download, if (has) "Remove the download" else "Download") { go { if (has) app.downloads.delete(t.id) else app.downloads.add(listOf(t)) } } }
            t.album?.takeIf { it.id != null }?.let { a -> Act(Icons.Rounded.Album, "Go to the album", sub = a.name) { go { app.nav.go(Page.Opened(Card(if (t.source == Source.Archive) Kind.Concert else Kind.Album, if (t.source == Source.Server) "server:${a.id}" else a.id!!, a.name, art = t.art))) } } }
            t.artists.filter { it.id != null }.take(3).forEach { a -> Act(Icons.Rounded.Person, "Go to ${a.name}") { go { app.nav.go(Page.ArtistPage(a.id!!, a.name)) } } }
            if (!tv && t.source == Source.YouTube) Act(Icons.Rounded.IosShare, "Share") { go { app.platform.share(t.title, "${t.title} by ${t.artist}\nhttps://music.youtube.com/watch?v=${t.id}") } }
            if (!tv) Act(Icons.Rounded.Lyrics, "Lyrics share card", sub = "Poster picture") { open(Menu.Pick("Lyrics card style", ShareCardStyle.entries.map { it.label }, 0) { i -> app.scope.launch { val l = runCatching { LyricsFinder.find(t) }.getOrNull(); val lines = l?.lines?.map { it.text }?.filter { it.isNotBlank() }.orEmpty(); if (lines.isEmpty()) app.say("No lyrics for this song") else open(Menu.Poster(t, lines, ShareCardStyle.entries[i].name)) } }) }
            if (t.source == Source.YouTube) Act(Icons.Rounded.VisibilityOff, if (t.id in d.hidden) "Allow in recommendations" else "Dislike and hide from recommendations") { go { app.library.hide(t.id); app.say("Done") } } } }
        is Menu.ForCard -> { val c = m.c; val sco = rememberCoroutineScope(); Column(sc.padding(bottom = 14.dp)) { Top(c.art, c.title, c.subtitle, c.kind == Kind.Artist); fun with(f: (List<Track>) -> Unit) { close(); app.scope.launch { runCatching { if (c.kind == Kind.Artist) YtMusic.artist(c.id).top else openCard(app, c).tracks }.onSuccess(f).onFailure { app.say("That didn't load") } } }
            Act(Icons.Rounded.PlayArrow, "Play") { with { app.player.play(it, 0, c.title) } }; Act(Icons.Rounded.Shuffle, "Shuffle") { with { app.player.play(it, 0, c.title, shuffle = true) } }; Act(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next") { with { app.player.playNext(it) } }; Act(Icons.AutoMirrored.Rounded.QueueMusic, "Add to Queued songs") { with { app.player.add(it); app.say("Added to the queue") } }
            val s = d.saved.any { it.id == c.id }; Act(if (s) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd, if (s) "Remove from your library" else if (c.kind == Kind.Artist) "Follow" else "Keep in your library") { close(); app.library.keep(c) }; if (c.kind != Kind.Artist) Act(Icons.Rounded.Download, "Download all") { with { app.downloads.add(it) } } } }
        is Menu.Add -> Column(sc.padding(bottom = 14.dp)) { T("Add to a playlist", Type.head, Modifier.padding(horizontal = 24.dp, vertical = 8.dp)); Act(Icons.Rounded.Add, "New playlist", p.accent) { open(Menu.Name(null, m.t)) }; d.playlists.forEach { pl -> Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).tap(RoundedCornerShape(16.dp)) { app.library.addTo(pl.id, m.t); app.say("Added to ${pl.name}"); close() }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Cover(pl, 48.dp); Spacer(Modifier.width(15.dp)); Column { T(pl.name, Type.item); T("${pl.tracks.size} songs", Type.small, color = p.soft) } } } }
        is Menu.Name -> Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) { var n by remember { mutableStateOf(m.p?.name.orEmpty()) }; val fr = remember { FocusRequester() }; LaunchedEffect(Unit) { delay(250); runCatching { fr.requestFocus() } }; fun ok() { if (n.isBlank()) return; if (m.p == null) { val x = app.library.create(n, m.t); if (m.t.isEmpty()) app.nav.go(Page.OwnList(x.id)) else app.say("Added to ${x.name}") } else app.library.playlist(m.p.id) { it.copy(name = n.trim()) }; close() }
            T(if (m.p == null) "New playlist" else "Rename", Type.head, Modifier.padding(vertical = 10.dp)); Field(n, "Name", icon = null, focus = fr, action = ImeAction.Done, onDone = ::ok) { n = it }; Spacer(Modifier.height(18.dp)); Pill(if (m.p == null) "Create" else "Save", filled = true, big = true, modifier = Modifier.fillMaxWidth(), onClick = ::ok) }
        is Menu.Ask -> Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp, top = 8.dp)) { T(m.title, Type.head, lines = 3); Spacer(Modifier.height(8.dp)); T(m.text, Type.body, color = p.soft, lines = 12); Spacer(Modifier.height(22.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pill("Cancel", big = true, modifier = Modifier.weight(1f), onClick = close); Pill(m.yes, filled = true, big = true, modifier = Modifier.weight(1f)) { close(); m.run() } } }
        is Menu.Pick -> Column(sc.padding(bottom = 14.dp)) { T(m.title, Type.head, Modifier.padding(horizontal = 24.dp, vertical = 8.dp)); m.options.forEachIndexed { i, o -> Act(if (i == m.chosen) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked, o, if (i == m.chosen) p.accent else p.text) { close(); m.run(i) } } }
        is Menu.Poster -> { var chosen by remember(m.t.id, m.style) { mutableStateOf(m.lines.indices.take(8).toSet()) }
            // The preview mirrors the PNG the platform draws (Poster.kt:
            // 1080x1350, brand line, lyrics, footer band with the cover),
            // scaled to the sheet width, so what is seen is what is shared.
            // The PNG only fetches http(s) covers, so neither does this.
            val vermilion = m.style == "VermilionSerif"
            // CobaltSheet unless another style says otherwise.
            var bg = Color(0xFFEEF1F6); var fg = Color(0xFF141A2E); var dim = Color(0xFF5B6B82); var brand = Color(0xFF2447D6)
            var band: Color? = Color(0xFF2447D6); var footFg = Color.White; var footDim = Color(0xFFC7D8F5)
            when (m.style) {
                "VermilionSerif" -> { bg = Color(0xFFBE3A22); fg = Color(0xFFFFFBF5); dim = Color(0xFFFFD9C4); brand = Color(0xFFFFF3E0); band = null; footFg = fg; footDim = dim }
                "MarigoldTicket" -> { bg = Color(0xFFFFC02E); fg = Color(0xFF17130A); dim = Color(0xFF5C4A12); brand = Color(0xFF17130A); band = Color(0xFF17130A); footFg = Color.White; footDim = Color(0xFFE8E2D4) }
            }
            val serif = if (vermilion) androidx.compose.ui.text.font.FontFamily.Serif else null
            val italic = if (vermilion) androidx.compose.ui.text.font.FontStyle.Italic else null
            Column(sc.padding(bottom = 14.dp)) {
                T("Choose up to 8 lines", Type.head, Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                T("${chosen.size} of 8 selected", Type.body, Modifier.padding(horizontal = 24.dp), p.soft)
                Spacer(Modifier.height(8.dp))
                m.lines.forEachIndexed { i, line ->
                    val on = i in chosen
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp).tap(RoundedCornerShape(16.dp), sink = 0.98f, role = Role.Checkbox) { chosen = if (on) chosen - i else if (chosen.size < 8) chosen + i else chosen }
                        .semantics { selected = on }
                        .then(if (on) Modifier.pane(RoundedCornerShape(16.dp), 0.7f) else Modifier)
                        .padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).clip(CircleShape).background(if (on) p.accent else p.text.copy(0.10f)), contentAlignment = Alignment.Center) {
                            if (on) Ic(Icons.Rounded.Check, 16.dp, p.ground)
                        }
                        Spacer(Modifier.width(14.dp))
                        T(line, Type.item.copy(fontSize = 15.5.sp, fontFamily = bengaliFont(line), lineHeight = 21.sp), Modifier.weight(1f), color = if (on) p.text else p.soft, lines = 3)
                    }
                }
                T("Preview", Type.head, Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
                BoxWithConstraints(Modifier.padding(horizontal = 20.dp).fillMaxWidth().aspectRatio(1080f / 1350f).clip(RoundedCornerShape(24.dp)).background(bg)) {
                    val u = maxWidth.value / 1080f
                    fun px(v: Float) = (v * u).dp
                    fun fs(v: Float) = (v * u).sp
                    val cover = m.t.art?.takeIf { it.startsWith("http") }
                    T("Shirabe", Type.item.copy(fontSize = fs(44f), lineHeight = fs(52f), fontWeight = FontWeight.Bold, fontFamily = serif, fontStyle = italic),
                        Modifier.align(if (vermilion) Alignment.TopCenter else Alignment.TopStart).padding(start = if (vermilion) 0.dp else px(84f), top = px(84f)), color = brand)
                    // Lyrics sit in the room above the footer, shrunk when
                    // wrapping would push them into it, as the PNG does.
                    val picked = chosen.sorted().map { m.lines[it] }
                    val wrapped = picked.sumOf { maxOf(1, (it.length + 29) / 30) }.coerceAtLeast(1)
                    val lyricSize = 58f * minOf(1f, 12f / wrapped)
                    Box(Modifier.fillMaxSize().padding(start = px(84f), end = px(84f), top = px(234f), bottom = px(290f)),
                        contentAlignment = if (vermilion) Alignment.Center else Alignment.CenterStart) {
                        if (picked.isEmpty()) T("Choose at least one line", Type.body.copy(fontSize = fs(40f), lineHeight = fs(48f)), color = dim, lines = 2)
                        else T(picked.joinToString("\n"), Type.title.copy(fontSize = fs(lyricSize), lineHeight = fs(lyricSize * 1.18f),
                            fontWeight = if (vermilion) FontWeight.Normal else FontWeight.Bold, fontFamily = bengaliFont(picked.joinToString()) ?: serif, fontStyle = italic),
                            color = fg, lines = 24, align = if (vermilion) androidx.compose.ui.text.style.TextAlign.Center else null)
                    }
                    // Footer band with cover, title and artist.
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(px(250f)).then(if (band != null) Modifier.background(band) else Modifier)) {
                        if (vermilion) {
                            Column(Modifier.fillMaxWidth().padding(start = px(84f), end = px(84f), top = px(70f)), horizontalAlignment = Alignment.CenterHorizontally) {
                                T(m.t.title, Type.item.copy(fontSize = fs(50f), lineHeight = fs(59f), fontWeight = FontWeight.Bold, fontFamily = bengaliFont(m.t.title) ?: serif, fontStyle = italic), color = footFg, lines = 1, align = androidx.compose.ui.text.style.TextAlign.Center)
                                T(m.t.artist, Type.small.copy(fontSize = fs(42f), lineHeight = fs(50f), fontFamily = bengaliFont(m.t.artist) ?: serif, fontStyle = italic), Modifier.padding(top = px(16f)), color = footDim, lines = 1, align = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        } else {
                            Row(Modifier.fillMaxSize().padding(start = px(84f), end = px(84f)), verticalAlignment = Alignment.CenterVertically) {
                                if (cover != null) {
                                    AsyncImage(cover, null, Modifier.size(px(150f)).clip(RoundedCornerShape(px(28f))), contentScale = ContentScale.FillBounds)
                                    Spacer(Modifier.width(px(36f)))
                                }
                                Column(Modifier.weight(1f)) {
                                    T(m.t.title, Type.item.copy(fontSize = fs(50f), lineHeight = fs(59f), fontWeight = FontWeight.Bold, fontFamily = bengaliFont(m.t.title)), color = footFg, lines = 2)
                                    T(m.t.artist, Type.small.copy(fontSize = fs(42f), lineHeight = fs(50f), fontFamily = bengaliFont(m.t.artist)), color = footDim, lines = 1)
                                }
                            }
                        }
                    }
                    // Vermilion's cover is a disc straddling the footer's top edge.
                    if (vermilion && cover != null) AsyncImage(cover, null,
                        Modifier.align(Alignment.BottomCenter).padding(bottom = px(205f)).size(px(150f)).clip(CircleShape), contentScale = ContentScale.FillBounds)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.padding(horizontal = 20.dp)) {
                    Pill("Share poster", Icons.Rounded.IosShare, filled = true, big = true, modifier = Modifier.fillMaxWidth()) {
                        if (chosen.isNotEmpty()) { app.platform.sharePoster(m.t.title, m.t.artist, m.t.art, chosen.sorted().map { m.lines[it] }, m.style); close() }
                    }
                }
            } }
        Menu.Sleep -> { val s by app.player.state.collectAsState(); Column(sc.padding(bottom = 14.dp)) { T("Sleep timer", Type.head, Modifier.padding(horizontal = 24.dp, vertical = 8.dp)); s.sleepAt?.let { T("Stops in ${((it - System.currentTimeMillis()) / 60_000 + 1)} minutes. The music fades out gently.", Type.body, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), p.accent, 2) }
            for (n in listOf(15, 30, 45, 60)) Act(Icons.Rounded.Bedtime, "$n minutes") { app.player.sleep(n); close() }; Act(Icons.AutoMirrored.Rounded.LastPage, "When this song ends") { app.player.sleepAfterSong(); close() }; if (s.sleepAt != null || s.sleepAfterSong) Act(Icons.Rounded.Close, "Turn off", p.accent) { app.player.sleep(null); close() } } }
        Menu.Controls -> Controls(sc, close)
        Menu.StudioMenu -> StudioView(Modifier.weight(1f, false), PaddingValues(bottom = 24.dp), close)
        Menu.Headphones -> HeadphonePicker(close)
        Menu.Update -> UpdateView(close)
        is Menu.BackupPass -> Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) { var pw by remember { mutableStateOf("") }
            // Making a backup sets a new password, so it must be a strong one;
            // restoring accepts the password the backup was made with, even an
            // older, shorter one.
            val making = m.yes.contains("Save", true); val min = if (making) BACKUP_PASSWORD_MIN else 1
            fun submit() { if (pw.length >= min) { close(); m.run(pw) } else app.say("Use at least $min characters") }
            T(m.title, Type.head, Modifier.padding(vertical = 8.dp), lines = 3); T(m.text, Type.body, color = p.soft, lines = 6)
            Spacer(Modifier.height(8.dp))
            T(if (making) "Also included: settings, sound, queue and downloads. Songs travel inside the file up to 64 MB in total; the rest download again after restoring. Your server address, music folders and stats ID are locked with this password, never plain in the file. Anyone with the file can see your library and play the songs inside it."
              else "Settings and sound replace this device's, except its stats and earbuds choices. Songs inside the file are restored; other downloads fetch again. The server address returns only with its password.",
              Type.small, color = p.soft, lines = 8)
            Spacer(Modifier.height(14.dp)); Field(pw, if (making) "Backup password (at least $min characters)" else "Backup password", icon = Icons.Rounded.Key, secret = true, action = ImeAction.Done, onDone = ::submit) { pw = it }; Spacer(Modifier.height(18.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pill("Cancel", big = true, modifier = Modifier.weight(1f), onClick = close); Pill(m.yes, filled = true, big = true, modifier = Modifier.weight(1f), onClick = ::submit) } }
        Menu.ServerMenu -> { var h by remember { mutableStateOf(d.settings.serverHost) }; var u by remember { mutableStateOf(d.settings.serverUser) }; var pw by remember { mutableStateOf("") }; var say by remember { mutableStateOf<String?>(null) }; val s2 = rememberCoroutineScope(); Column(sc.padding(horizontal = 24.dp).padding(bottom = 24.dp)) { T("Your music server", Type.head, Modifier.padding(vertical = 8.dp)); T("Navidrome, Gonic, Ampache and others that speak Subsonic. Files play as they are, lossless included. The password stays on this device.", Type.body, color = p.soft, lines = 5); Spacer(Modifier.height(14.dp)); Field(h, "Address, such as https://music.example.com", icon = Icons.Rounded.Dns, action = ImeAction.Next) { h = it }; Spacer(Modifier.height(10.dp)); Field(u, "User", icon = Icons.Rounded.Person, action = ImeAction.Next) { u = it }; Spacer(Modifier.height(10.dp)); Field(pw, "Password", icon = Icons.Rounded.Key, secret = true, action = ImeAction.Done) { pw = it }; say?.let { T(it, Type.small, Modifier.padding(top = 10.dp), p.accent, 3) }; Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { if (d.settings.serverHost.isNotEmpty()) Pill("Forget", big = true, modifier = Modifier.weight(1f)) { app.library.settings { it.copy(serverHost = "", serverUser = "") }; app.platform.secret("server", null); forgetPages(); close() }; Pill("Connect", filled = true, big = true, modifier = Modifier.weight(1f)) { val host = h.trim().let { if ("://" in it) it else "https://$it" }; say = "Connecting…"; s2.launch { try { Server(host, u.trim(), pw).ping(); app.platform.secret("server", pw); app.library.settings { it.copy(serverHost = host, serverUser = u.trim()) }; forgetPages(); app.say("Connected"); close() } catch (e: CancellationException) { throw e } catch (e: Exception) { say = plain(e) } } } } } }
    } }
suspend fun openCard(app: Bbm, c: Card): app.bbmplay.data.Collection = when { c.id.startsWith("server:") -> (app.server() ?: error("Your music server isn't set up")).album(c); c.kind == Kind.Concert -> Concerts.open(c); else -> YtMusic.collection(c) }

/** Four covers make a playlist's picture. */
@Composable fun Cover(pl: Playlist, size: Dp, shape: Shape = RoundedCornerShape(size * 0.14f)) { val a = remember(pl.tracks) { pl.tracks.asSequence().mapNotNull { it.art }.distinct().take(4).toList() }; if (a.size < 4) Art(a.firstOrNull(), Modifier.size(size), shape, 544, Icons.AutoMirrored.Rounded.QueueMusic) else Column(Modifier.size(size).clip(shape)) { for (r in 0..1) Row(Modifier.weight(1f)) { for (c in 0..1) Art(a[r * 2 + c], Modifier.weight(1f).fillMaxHeight(), RectangleShape, 300) } } }

/** Pressed into the surface: shade under the upper edge, light caught by the lower one. */
fun Modifier.engraved(shape: Shape): Modifier = composed { val p = paint; background(if (p.dark) Color.Black.copy(0.34f) else Color(0xFF1B2430).copy(0.085f), shape)
    .innerShadow(shape, androidx.compose.ui.graphics.shadow.Shadow(7.dp, Color.Black, offset = DpOffset(0.dp, 3.dp), alpha = if (p.dark) 0.75f else 0.30f)).innerShadow(shape, androidx.compose.ui.graphics.shadow.Shadow(3.dp, Color.White, offset = DpOffset(0.dp, (-1.5).dp), alpha = if (p.dark) 0.13f else 0.85f))
    .border(1.dp, Brush.verticalGradient(listOf(Color.Black.copy(if (p.dark) 0.45f else 0.10f), Color.White.copy(if (p.dark) 0.22f else 0.95f))), shape) }

/** The app's sign: the logo set into a capsule that is carved into the surface, with its name where there is room. */
@Composable fun Crest(modifier: Modifier = Modifier, tall: Dp = 46.dp, words: Boolean = true, name: Boolean = true, end: (@Composable () -> Unit)? = null) { val inner = tall * 0.70f
    Row(modifier.height(tall).then(if (words) Modifier else Modifier.width(tall)).engraved(CircleShape).padding(start = tall * 0.15f, end = if (words) tall * 0.24f else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(inner).drawBehind { val c = Offset(size.width / 2, size.height * 0.60f); drawCircle(Brush.radialGradient(0.6f to Color.Black.copy(0.30f), 1f to Color.Transparent, center = c, radius = size.width * 0.66f), size.width * 0.66f, c) }, contentAlignment = Alignment.Center) { Logo(inner) }
        if (words) { Spacer(Modifier.width(tall * 0.18f)); if (name) { Column(Modifier.weight(1f, end != null)) { T("Shirabe", Type.head.copy(fontSize = (tall.value * 0.35f).sp, lineHeight = (tall.value * 0.41f).sp)) } }; end?.invoke() } } }

/** The Shirabe logo, with rounded corners. */
@Composable fun Logo(size: Dp) { val app = LocalApp.current; val art = remember { app.platform.badge() }; Image(art, null, Modifier.size(size).clip(RoundedCornerShape(size * 0.237f))) }

/** What one reaches for while listening, on one pane: tiles that light up, and two fat sliders. */
@Composable private fun Controls(modifier: Modifier, close: () -> Unit) { val app = LocalApp.current; val open = LocalMenu.current; val d by app.library.data.collectAsState(); val s by app.player.state.collectAsState(); val q by app.player.queue.collectAsState(); val p = paint; val form = LocalForm.current; val t = q.current; val tv = form == Form.Tv
    @Composable fun Tile(i: ImageVector, name: String, now: String, on: Boolean, m: Modifier, f: () -> Unit) { val sh = RoundedCornerShape(24.dp); val c by animateColorAsState(if (on) p.text else p.text.copy(0.08f), tween(220), label = "tile"); val ic by animateColorAsState(if (on) p.ground else p.text, tween(220), label = "tile"); Row(m.heightIn(min = 76.dp).raisedCard(sh).tap(sh, sink = 0.95f, label = name, onClick = f).semantics { stateDescription = now }.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(36.dp).clip(CircleShape).background(c), contentAlignment = Alignment.Center) { Ic(i, 22.dp, ic) }; Spacer(Modifier.width(11.dp)); Column { T(name, Type.item.copy(fontSize = 14.sp), lines = 2); T(now, Type.small.copy(fontSize = 12.sp), color = p.soft, lines = 2) } } }
    @Composable fun Fat(i: ImageVector, name: String, v: Float, range: ClosedFloatingPointRange<Float>, words: String, set: (Float) -> Unit) { val sh = RoundedCornerShape(22.dp); val u = ((v - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f); val st = (range.endInclusive - range.start) / 20; val now by rememberUpdatedState(v); var focus by remember { mutableStateOf(false) }; fun at(x: Float, w: Int) = range.start + (x / w).coerceIn(0f, 1f) * (range.endInclusive - range.start)
        Row(Modifier.fillMaxWidth().height(56.dp).onFocusChanged { focus = it.isFocused }.onPreviewKeyEvent { e -> val k = when (e.key) { Key.DirectionLeft -> -st; Key.DirectionRight -> st; else -> 0f }; if (k != 0f) { if (e.type == KeyEventType.KeyDown) set((now + k).coerceIn(range)); true } else false }.focusable().border(if (focus) 2.5.dp else 0.dp, if (focus) p.accent else Color.Transparent, sh).semantics { contentDescription = name; stateDescription = words; progressBarRangeInfo = ProgressBarRangeInfo(v, range); setProgress { set(it.coerceIn(range)); true } }
            .pointerInput(Unit) { detectTapGestures { set(at(it.x, size.width)) } }.pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> c.consume(); set(at(c.position.x, size.width)) } }.clip(sh).background(p.text.copy(0.09f)).drawBehind { drawRect(if (p.dark) Color.White else p.accent, size = Size(size.width * u, size.height)) }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) { val c = if (u > 0.12f) if (p.dark) Color.Black else p.onAccent else p.text; Ic(i, 23.dp, c); Spacer(Modifier.weight(1f)); T(words, Type.item, color = if (u > 0.9f) (if (p.dark) Color.Black else p.onAccent) else p.text) } }
    Column(modifier.padding(horizontal = 18.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        T("Controls", Type.head, Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        if (form != Form.Desk) AppVolume(Modifier.raisedCard(RoundedCornerShape(24.dp)).padding(vertical = 12.dp))
        val left = s.sleepAt?.let { "${((it - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} min left" } ?: if (s.sleepAfterSong) "After this song" else "Off"
        val l = buildList<@Composable (Modifier) -> Unit> {
            add { m -> Tile(Icons.Rounded.Bedtime, "Sleep timer", left, left != "Off", m) { open(Menu.Sleep) } }
            add { m -> Tile(Icons.Rounded.AllInclusive, "Endless", if (d.settings.autoplay) "On" else "Off", d.settings.autoplay, m) { app.library.settings { it.copy(autoplay = !it.autoplay) } } }
            add { m -> Tile(Icons.Rounded.Tune, "Studio", if (d.sound.flat) "As recorded" else "Your sound", !d.sound.flat, m) { open(Menu.StudioMenu) } }
            add { m -> val n = listOf("Cover", "Record", "Orbit"); Tile(Icons.Rounded.Album, "View", n[d.settings.stage.ordinal], false, m) { app.library.settings { it.copy(stage = Stage.entries[(it.stage.ordinal + 1) % Stage.entries.size]) } } }
            if (t?.source == Source.YouTube) add { m -> Tile(Icons.Rounded.Sensors, "Station", "Like this song", false, m) { close(); app.player.playRadio(t, "Station: ${t.title}") } }
            if (app.platform.floats) add { m -> Tile(Icons.Rounded.PictureInPictureAlt, "Small player", "Above other apps", false, m) { close(); app.platform.float() } }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val count = if (maxWidth < 276.dp || LocalDensity.current.fontScale > 1.3f && maxWidth < 380.dp) 1 else if (maxWidth >= 640.dp) 3 else 2
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                l.chunked(count).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { group.forEach { it(Modifier.weight(1f)) } }
                }
            }
        }
        if (form == Form.Desk) Fat(Icons.AutoMirrored.Rounded.VolumeUp, "Volume", d.settings.volume, 0f..1f, "${(d.settings.volume * 100).roundToInt()} %") { app.player.volume(it) }
        val sp = d.sound.speed; Fat(Icons.Rounded.Speed, "Speed", sp, 0.5f..2f, "%.2f×".format(sp)) { v -> val x = (v * 20).roundToInt() / 20f; if (x != app.library.data.value.sound.speed) app.library.sound { it.copy(speed = x) } }
    } }

/** News from the maker: which version, what is new in it, and how far it has come. */
@Composable private fun ColumnScope.UpdateView(close: () -> Unit) { val app = LocalApp.current; val u = app.updates; val r = u.found; val p = paint; val density = LocalDensity.current.density; val tv = LocalForm.current == Form.Tv; val sh = RoundedCornerShape(26.dp); val low = LocalLow.current
    // The remote stands on the next step at once; Up reads what is new, Back leaves.
    val first = remember { FocusRequester() }; if (tv) LaunchedEffect(u.progress != null, u.ready != null, u.installing) { delay(420); repeat(8) { if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(80) } }
    val read = rememberScrollState(); val sc = rememberCoroutineScope()
    Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 18.dp, top = 2.dp)) {
        Box(Modifier.fillMaxWidth().padding(top = if (tv) 0.dp else if (LocalWide.current) 40.dp else 28.dp).clip(sh).background(Brush.linearGradient(listOf(Color(0xFF2A1046), Color(0xFF14102E), Color(0xFF07070B)))).drawBehind { drawCircle(Brush.radialGradient(listOf(Color(0xFFB145FB).copy(0.62f), Color.Transparent), Offset(size.width * 0.16f, 0f), size.width * 0.55f), size.width * 0.55f, Offset(size.width * 0.16f, 0f)); drawCircle(Brush.radialGradient(listOf(Color(0xFF4F6BFF).copy(0.45f), Color.Transparent), Offset(size.width, size.height), size.width * 0.5f), size.width * 0.5f, Offset(size.width, size.height)) }.border(1.dp, Brush.linearGradient(listOf(Color.White.copy(0.45f), Color.White.copy(0.06f), Color.White.copy(0.22f))), sh).padding(if (low) 14.dp else 20.dp)) { OnStage { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.shadow(20.dp, RoundedCornerShape(18.dp), spotColor = Color(0xFFB145FB))) { Logo(if (low) 56.dp else 76.dp) }; Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.CenterVertically) { T("Shirabe", Type.title.copy(fontSize = 25.sp, lineHeight = 29.sp)) }; Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) { Stamp(app.platform.version, false); Ic(Icons.AutoMirrored.Rounded.KeyboardArrowRight, 16.dp, Color.White.copy(0.7f)); Stamp(r?.version.orEmpty(), true) } } } } }
        // Whose work it is.
        Row(Modifier.padding(top = 12.dp).fillMaxWidth().then(if (tv) Modifier else Modifier.tap(CircleShape, sink = 0.98f, label = "$MAKER on GitHub") { app.platform.open("https://github.com/$HANDLE") }).pane(CircleShape).padding(start = 7.dp, end = 16.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(40.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFB145FB), Color(0xFF5A4BE8)))), contentAlignment = Alignment.Center) { T(MAKER.split(' ').joinToString("") { it.take(1) }, Type.item, color = Color.White) }; Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Raised(MAKER, Type.item.copy(fontSize = 15.5.sp), p.text); T("Made this version for you", Type.small, color = p.soft) }; if (!tv) T("@$HANDLE", Type.small.copy(fontWeight = FontWeight.SemiBold), color = p.accent) }
        Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) { T("What's new", Type.head, Modifier.weight(1f)); if (r != null) T(Downloads.mb(r.size), Type.small, color = p.soft) }
        val news = remember(r) { r?.notes.orEmpty().lines().map { it.trim() }.filter { it.startsWith("- ") || it.startsWith("* ") || it.startsWith("#") && !it.contains("checksum", true) }.map { l -> (if (l.startsWith("#")) "#" + l.trimStart('#', ' ') else l.drop(2)).replace("**", "").replace("`", "") }.let { l -> l.filterIndexed { i, x -> !x.startsWith("#") || l.getOrNull(i + 1)?.startsWith("#") == false } }.take(40) }
        Box(Modifier.weight(1f, false)) { var here by remember { mutableStateOf(false) }; Column(Modifier.then(if (tv) Modifier.onFocusChanged { here = it.isFocused }.onKeyEvent { e -> val d = if (e.key == Key.DirectionDown && read.canScrollForward) 1 else if (e.key == Key.DirectionUp && read.canScrollBackward) -1 else 0; if (d != 0 && e.type == KeyEventType.KeyDown) sc.launch { read.animateScrollBy(d * 130.dp.value * density) }; d != 0 }.focusable().border(2.dp, if (here) p.text.copy(0.75f) else Color.Transparent, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).verticalScroll(read) else Modifier.roll()).padding(horizontal = 6.dp, vertical = 4.dp)) { if (news.isEmpty()) T("Better sound, better looks and repairs.", Type.body, color = p.soft); news.forEach { l -> if (l.startsWith("#")) T(l.drop(1), Type.item, Modifier.padding(top = 10.dp, bottom = 2.dp), p.accent, 2) else Row(Modifier.padding(vertical = 5.dp)) { Box(Modifier.padding(top = 3.dp).size(17.dp).clip(CircleShape).background(p.accent.copy(0.18f)), contentAlignment = Alignment.Center) { Tick(11.dp, p.accent) }; Spacer(Modifier.width(11.dp)); T(l, Type.body, lines = 8) } } } }
        u.note?.let { T(it, Type.small, Modifier.padding(horizontal = 6.dp, vertical = 6.dp), p.accent, 3) }; Spacer(Modifier.height(12.dp)); val pr = u.progress
        if (pr != null) { Row(verticalAlignment = Alignment.CenterVertically) { Filling(pr, if (pr >= 1f) "Checking" else "Downloading", Modifier.weight(1f), 52.dp); Spacer(Modifier.width(10.dp)); RoundB(Icons.Rounded.Pause, "Pause", 52.dp, 23.dp, fill = p.text.copy(0.10f), modifier = Modifier.focusRequester(first)) { u.stop() } }
            T(listOfNotNull("${Downloads.mb(u.got, false)} of ${Downloads.mb(r?.size ?: 0)}", if (u.speed > 0) "${Downloads.mb(u.speed)}/s" else null, u.left?.let { if (it < 60) "$it s left" else "${it / 60 + 1} min left" }, "goes on when you close this").joinToString(" • "), Type.small.copy(fontFeatureSettings = "tnum"), Modifier.padding(start = 6.dp, top = 9.dp), p.soft, 2) }
        else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pill("Later", big = true, modifier = Modifier.weight(1f)) { u.dismiss(); close() }; NextStep(Modifier.weight(1.5f).focusRequester(first), true) } } }
@Composable private fun Stamp(v: String, new: Boolean) = Box(Modifier.clip(CircleShape).background(if (new) Color.White else Color.White.copy(0.16f)).padding(horizontal = 11.dp, vertical = 4.dp)) { T(v, Type.item.copy(fontSize = 13.sp, lineHeight = 16.sp), color = if (new) Color(0xFF1A0E2B) else Color.White.copy(0.85f)) }
