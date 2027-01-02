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
    val tv = LocalForm.current == Form.Tv

    fun listen() {
        job?.cancel()
        match = null; track = null; level = 0f; phase = "listening"
        job = scope.launch {
            try {
                val pcm = app.platform.earprint { level = it }
                if (pcm == null) { phase = "denied"; return@launch }
                phase = "thinking"
                val m = withContext(Dispatchers.Default) { Earprint.recognize(pcm) }
                match = m; phase = "found"
                track = m.videoId?.let { Track(it, m.title, listOf(Ref(m.artist)), m.album?.let { a -> Ref(a) }, m.art) }
                    ?: runCatching {
                        val r = YtMusic.search("${m.title} ${m.artist}", SearchKind.Songs)
                        (listOfNotNull(r.top) + r.entries).filterIsInstance<Song>().firstOrNull()?.track
                    }.getOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (_: EarprintNoMatch) {
                phase = "none"
            } catch (_: Exception) {
                phase = "failed"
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
                        "failed" -> "Check the connection and try again."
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
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("Play", Icons.Rounded.PlayArrow, filled = true) {
                                track?.let { app.player.play(listOf(it), 0, "Earprint") }
                                    ?: app.say("Still finding this song in Shirabe")
                            }
                            Pill("Like", Icons.Rounded.FavoriteBorder) {
                                track?.let { app.library.like(it); app.say("Liked") }
                                    ?: app.say("Still finding this song in Shirabe")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("Download", Icons.Rounded.Download) {
                                track?.let { app.downloads.add(listOf(it)) }
                                    ?: app.say("Still finding this song in Shirabe")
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
