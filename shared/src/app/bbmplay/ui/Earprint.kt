package app.bbmplay.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.*
import app.bbmplay.*
import app.bbmplay.data.*
import kotlinx.coroutines.*

/** Earprint: name the song playing around you. The recording stays on the phone;
 *  only a fingerprint signature is sent to identify it. Phone only. */
@Composable
fun EarprintView() {
    val app = LocalApp.current
    val p = paint
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf("ready") } // ready, listening, thinking, found, none, denied, failed
    var level by remember { mutableFloatStateOf(0f) }
    var match by remember { mutableStateOf<EarprintMatch?>(null) }
    var track by remember { mutableStateOf<Track?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    // Why Play/Like/Download cannot act yet: null while the Shirabe copy is
    // still being looked up, otherwise the real reason it will never arrive.
    var finding by remember { mutableStateOf(false) }
    var lookupWhy by remember { mutableStateOf<String?>(null) }
    var failWhy by remember { mutableStateOf<String?>(null) }
    var oweResume by remember { mutableStateOf(false) }
    val gen = remember { intArrayOf(0) }
    val tv = LocalForm.current == Form.Tv

    fun listen() {
        job?.cancel()
        val mine = ++gen[0]
        match = null; track = null; level = 0f; phase = "listening"
        finding = false; lookupWhy = null; failWhy = null
        // Shirabe's own song would drown the one around you (and Earprint
        // would name itself): pause it for the twelve seconds, then put it
        // back exactly as it was once the microphone closes.
        val wasPlaying = app.player.state.value.playing || oweResume
        oweResume = wasPlaying
        if (app.player.state.value.playing) app.player.pause()
        job = scope.launch {
            var resumed = false
            fun resumeOwn() {
                if (resumed || gen[0] != mine) return
                resumed = true; oweResume = false
                if (wasPlaying && !app.player.state.value.playing) app.player.resume()
            }
            try {
                val pcm = app.platform.earprint { level = it }
                resumeOwn()
                if (pcm == null) { phase = "denied"; return@launch }
                phase = "thinking"
                val m = withTimeoutOrNull(30_000) {
                    withContext(Dispatchers.Default) { Earprint.recognize(pcm) }
                } ?: run {
                    failWhy = "Naming the song took too long. Check the connection and try again."
                    phase = "failed"; return@launch
                }
                match = m; phase = "found"
                val known = m.videoId?.let { Track(it, m.title, listOf(Ref(m.artist)), m.album?.let { a -> Ref(a) }, m.art) }
                if (known != null) { track = known; return@launch }
                finding = true
                try {
                    val r = withTimeoutOrNull(20_000) { YtMusic.search("${m.title} ${m.artist}", SearchKind.Songs) }
                    when {
                        r == null -> lookupWhy = "Finding this song in Shirabe took too long. Tap Again to retry."
                        else -> {
                            track = (listOfNotNull(r.top) + r.entries).filterIsInstance<Song>().firstOrNull()?.track
                            if (track == null) lookupWhy = "This song is not in Shirabe's catalogue, so it cannot be played, liked or downloaded here."
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lookupWhy = "Could not look this song up in Shirabe: ${plain(e)}"
                } finally {
                    finding = false
                }
            } catch (e: CancellationException) {
                resumeOwn()
                throw e
            } catch (_: EarprintNoMatch) {
                phase = "none"
            } catch (e: Exception) {
                failWhy = plain(e)
                phase = "failed"
            } finally {
                resumeOwn()
            }
        }
    }

    Rows(Modifier.fillMaxSize(), contentPadding = pads(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { PageTop("Earprint", sub = "Name the song playing around you") }
        if (tv || !app.platform.canEarprint) {
            item { Sorry("Earprint is on the phone for now", Icons.Rounded.Mic, null) }
        } else {
            item {
                Column(Modifier.padding(horizontal = side()).fillMaxWidth().pane(RoundedCornerShape(26.dp), 0.6f).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val w = (6 + level * 26).dp.toPx()
                            drawArc(p.accent.copy(alpha = 0.25f + level * 0.75f), -90f, 360f, false,
                                Offset(w / 2, w / 2), Size(size.width - w, size.height - w),
                                style = Stroke(w, cap = StrokeCap.Round))
                        }
                        Box(Modifier.size(104.dp).clip(CircleShape).background(p.accent.copy(0.16f))
                            .tap(CircleShape, sink = 0.94f) { if (phase == "listening") { job?.cancel(); phase = "ready"; level = 0f } else listen() },
                            contentAlignment = Alignment.Center) {
                            Ic(Icons.Rounded.Mic, 46.dp, p.accent, label = if (phase == "listening") "Stop listening" else "Listen")
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    T(when (phase) {
                        "listening" -> "Listening…"
                        "thinking" -> "Naming that song…"
                        "found" -> "Found it"
                        "none" -> "No match this time"
                        "denied" -> "Microphone is off for Shirabe"
                        "failed" -> "That did not work"
                        else -> "Tap, then hold the phone near the music"
                    }, Type.item, lines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    T(when (phase) {
                        "listening" -> "Twelve seconds. Tap again to stop."
                        "none" -> "Try a clearer part of the song, a little closer."
                        "denied" -> "Allow the microphone for Shirabe in Android's settings, then try again."
                        "failed" -> failWhy ?: "Check the connection and try again."
                        else -> "The recording stays on your phone. Only a fingerprint of the sound is sent to name the song; nothing is saved."
                    }, Type.small, color = p.soft, lines = 3, align = androidx.compose.ui.text.style.TextAlign.Center)
                    if (phase == "none" || phase == "failed" || phase == "denied") {
                        Spacer(Modifier.height(16.dp))
                        Pill("Try again", Icons.Rounded.Refresh, filled = true, big = true) { listen() }
                    }
                }
            }
            match?.let { m ->
                item {
                    Column(Modifier.padding(horizontal = side()).fillMaxWidth().pane(RoundedCornerShape(26.dp), 0.8f).padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Art(m.art, Modifier.size(72.dp), RoundedCornerShape(18.dp), 360)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                T(m.title, Type.item, lines = 2)
                                T(m.artist, Type.small, color = p.soft, lines = 1)
                                listOfNotNull(m.album, m.genre).joinToString(" • ")
                                    .takeIf { it.isNotEmpty() }?.let { T(it, Type.small, color = p.faint, lines = 1) }
                            }
                        }
                        if (finding) { Spacer(Modifier.height(12.dp)); T("Finding this song in Shirabe…", Type.small, color = p.soft, lines = 2) }
                        lookupWhy?.let { Spacer(Modifier.height(12.dp)); T(it, Type.small, color = p.soft, lines = 3) }
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("Play", Icons.Rounded.PlayArrow, filled = true) {
                                track?.let { app.player.playRadio(it, "Earprint") }
                                    ?: app.say(if (finding) "Still finding this song in Shirabe" else lookupWhy ?: "This song could not be found in Shirabe")
                            }
                            Pill("Like", Icons.Rounded.FavoriteBorder) {
                                track?.let { app.library.like(it); app.say("Liked") }
                                    ?: app.say(if (finding) "Still finding this song in Shirabe" else lookupWhy ?: "This song could not be found in Shirabe")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("Download", Icons.Rounded.Download) {
                                track?.let { app.downloads.add(listOf(it)) }
                                    ?: app.say(if (finding) "Still finding this song in Shirabe" else lookupWhy ?: "This song could not be found in Shirabe")
                            }
                            Pill("Share", Icons.Rounded.IosShare) {
                                app.platform.share("Earprint found a song",
                                    "${m.title} — ${m.artist}\n\nFound with Earprint in Shirabe: getshirabe.asf.run")
                            }
                            Pill("Again", Icons.Rounded.Refresh) { listen() }
                        }
                    }
                }
            }
        }
    }
}
