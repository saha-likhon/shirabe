package app.bbmplay.data

import app.bbmplay.audio.Player
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** Listen Together: a small party (max 5) hearing the same song at the same moment.
 * The song itself never travels through the server; each phone streams its own copy.
 * The server only holds "which song, at what position, anchored at what server time",
 * so a late frame still lands at the right place. Design follows the same anchor idea
 * as BitChord/ReChord's Listen Together (GPL-3.0), written for Shirabe's own server. */

data class PartyMember(val id: String, val name: String, val host: Boolean, val connected: Boolean)
enum class PartyStatus { Idle, Connecting, In, Failed }
data class PartyUi(
    val status: PartyStatus = PartyStatus.Idle,
    val code: String = "",
    val members: List<PartyMember> = emptyList(),
    val hostId: String = "",
    val you: String = "",
    val hostOnly: Boolean = false,
    val error: String? = null,
) {
    val inParty get() = status == PartyStatus.In || status == PartyStatus.Connecting
    val isHost get() = you.isNotEmpty() && you == hostId
    val canControl get() = !hostOnly || isHost
}

/** Where the song should be at server time [serverNow], given an anchored state. */
internal fun partyPosition(positionMs: Long, anchorMs: Long, playing: Boolean, serverNow: Long, seconds: Int): Long {
    val at = if (playing && serverNow > anchorMs) positionMs + (serverNow - anchorMs) else positionMs
    val end = if (seconds > 0) seconds * 1000L else Long.MAX_VALUE
    return at.coerceIn(0, end)
}
internal fun partyDrift(expected: Long, local: Long): Long = expected - local
internal const val PARTY_DRIFT_LIMIT_MS = 1200L
internal const val PARTY_FRESH_LIMIT_MS = 350L
internal const val PARTY_LEAD_MS = 350L

private fun Track.shareable() = source == Source.YouTube || source == Source.Archive
private fun Track.partyJson() = buildJsonObject {
    put("id", id); put("title", title); put("artist", artist); art?.let { put("art", it) }
    put("seconds", seconds); put("source", source.name)
}
private fun JsonElement?.partyTrack(): Track? {
    val o = this as? JsonObject ?: return null
    val id = o["id"].str?.takeIf { it.isNotBlank() } ?: return null
    val src = runCatching { Source.valueOf(o["source"].str ?: "YouTube") }.getOrDefault(Source.YouTube)
    if (src != Source.YouTube && src != Source.Archive) return null
    val artist = o["artist"].str.orEmpty()
    return Track(id, o["title"].str.orEmpty().ifBlank { "Unknown song" },
        if (artist.isBlank()) emptyList() else listOf(Ref(artist)),
        art = o["art"].str, seconds = (o["seconds"].long ?: 0).toInt(), source = src)
}

class Party(private val player: Player, private val library: Library, private val scope: CoroutineScope, private val say: (String) -> Unit) {
    private val _ui = MutableStateFlow(PartyUi()); val ui: StateFlow<PartyUi> = _ui
    private var ws: WebSocket? = null
    private var token = ""
    private var leaving = false
    private var retries = 0
    @Volatile private var clockOffset = 0L // serverNow - localNow
    @Volatile private var bestRtt = Long.MAX_VALUE
    private var lastSeq = -1L
    private var remote: JsonObject? = null // last state object from the server
    private var suppressUntil = 0L
    private var watcher: Job? = null
    private var pinger: Job? = null
    private var leadJob: Job? = null
    private var alignJob: Job? = null
    private var driftStrikes = 0
    private var lastSentTrack = ""
    private var lastSentQueue = ""
    private var lastSentPlaying: Boolean? = null
    private var expectedPos = 0L
    private var expectedAt = 0L

    private fun serverNow() = System.currentTimeMillis() + clockOffset
    private val http by lazy { Net.client.newBuilder().cache(null).pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build() }

    fun create(name: String) = joinParty(null, name)
    fun join(code: String, name: String) = joinParty(code.trim().uppercase(), name)

    private fun joinParty(code: String?, name: String) {
        if (_ui.value.inParty) return
        val who = name.trim().ifBlank { "Listener" }.take(24)
        library.settings { it.copy(partyName = who) }
        leaving = false; retries = 0; lastSeq = -1; remote = null; bestRtt = Long.MAX_VALUE; clockOffset = 0
        _ui.value = PartyUi(PartyStatus.Connecting)
        scope.launch {
            try {
                val url = if (code == null) "$BASE/party/create" else "$BASE/party/$code/join"
                val body = buildJsonObject { put("name", who) }.toString()
                val answer = withContext(Dispatchers.IO) {
                    http.newCall(Net.request(url, body = body)).execute().use { r ->
                        val text = r.body.string()
                        if (!r.isSuccessful) throw PartyError(when (r.code) {
                            404 -> "No party with that code"
                            409 -> "That party is full"
                            else -> "Could not reach the party server"
                        })
                        text
                    }
                }
                val o = json.parseToJsonElement(answer) as JsonObject
                token = o["token"].str.orEmpty()
                _ui.value = PartyUi(PartyStatus.Connecting, code = o["code"].str.orEmpty(), you = o["memberId"].str.orEmpty())
                connect()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                _ui.value = PartyUi(PartyStatus.Failed, error = (e as? PartyError)?.message ?: "Could not reach the party server")
            }
        }
    }
    private class PartyError(message: String) : Exception(message)

    private fun connect() {
        val u = _ui.value
        if (u.code.isEmpty() || u.you.isEmpty()) return
        val req = Request.Builder().url("$WS/party/${u.code}/ws?member=${u.you}&token=$token")
            .header("User-Agent", Net.APP).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch { runCatching { handle(json.parseToJsonElement(text) as JsonObject) } }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { dropped() }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { if (!leaving) dropped() }
        })
    }

    private fun dropped() {
        if (leaving || !_ui.value.inParty) return
        if (retries >= 8) {
            _ui.value = PartyUi(PartyStatus.Failed, error = "Lost the party connection")
            stopJobs(); return
        }
        retries++
        _ui.update { it.copy(status = PartyStatus.Connecting) }
        scope.launch { delay(minOf(2000L * retries, 8000L)); if (!leaving && _ui.value.inParty) connect() }
    }

    fun leave() {
        leaving = true
        runCatching { ws?.send(buildJsonObject { put("type", "leave") }.toString()) }
        ws?.close(1000, "leave"); ws = null; token = ""; remote = null; lastSeq = -1
        stopJobs()
        _ui.value = PartyUi()
    }
    private fun stopJobs() { watcher?.cancel(); pinger?.cancel(); leadJob?.cancel(); alignJob?.cancel(); watcher = null; pinger = null }

    fun setHostOnly(on: Boolean) { if (_ui.value.isHost) sendControl("hostOnly") { put("hostOnly", on) } }

    private fun sendControl(action: String, extra: JsonObjectBuilder.() -> Unit = {}) {
        ws?.send(buildJsonObject { put("type", "control"); put("action", action); extra() }.toString())
    }

    private fun handle(o: JsonObject) {
        when (o["type"].str) {
            "pong" -> {
                val t0 = o["t0"].long ?: return; val server = o["serverNow"].long ?: return
                val now = System.currentTimeMillis(); val rtt = now - t0
                if (rtt in 0 until bestRtt) { bestRtt = rtt; clockOffset = server - (t0 + now) / 2 }
            }
            "welcome" -> {
                retries = 0
                val members = membersOf(o)
                _ui.update { it.copy(status = PartyStatus.In, members = members,
                    hostId = o["hostId"].str.orEmpty(), hostOnly = o["hostOnly"].let { (it as? JsonPrimitive)?.booleanOrNull } ?: false,
                    you = o["memberId"].str ?: it.you, error = null) }
                startJobs()
                val state = o["state"] as? JsonObject
                val hasSong = state?.get("track")?.partyTrack() != null
                if (hasSong) applyState(state!!, force = true)
                else if (_ui.value.isHost) pushLocalSong()
            }
            "members" -> _ui.update { it.copy(members = membersOf(o), hostId = o["hostId"].str ?: it.hostId,
                hostOnly = (o["hostOnly"] as? JsonPrimitive)?.booleanOrNull ?: it.hostOnly) }
            "state" -> (o["state"] as? JsonObject)?.let { applyState(it, force = false) }
            "ended" -> { say("The party ended"); leave() }
            "error" -> say(o["error"].str ?: "Party error")
        }
    }

    private fun membersOf(o: JsonObject): List<PartyMember> = o["members"].list.mapNotNull { e ->
        val m = e as? JsonObject ?: return@mapNotNull null
        PartyMember(m["id"].str.orEmpty(), m["name"].str.orEmpty().ifBlank { "Listener" },
            (m["host"] as? JsonPrimitive)?.booleanOrNull ?: false,
            (m["connected"] as? JsonPrimitive)?.booleanOrNull ?: true)
    }.filter { it.id.isNotEmpty() }

    private fun startJobs() {
        if (pinger?.isActive != true) pinger = scope.launch {
            var n = 0
            while (isActive) {
                ws?.send(buildJsonObject { put("type", "ping"); put("t0", System.currentTimeMillis()) }.toString())
                n++
                // Quick burst first so the clock offset settles before the first song,
                // then every 5s; forget the best RTT now and then so the offset can move.
                if (n % 12 == 0) bestRtt = Long.MAX_VALUE
                delay(if (n < 5) 400 else 5_000)
            }
        }
        if (watcher?.isActive != true) watcher = scope.launch {
            var tick = 0
            while (isActive) { delay(120); watchLocal(); if (++tick % 6 == 0) driftCheck() }
        }
    }

    /** The host's current song becomes the party's song when a party starts. */
    private fun pushLocalSong() {
        val q = player.queue.value; val t = q.current ?: return
        if (!t.shareable()) { say("This song can't be shared with the party"); return }
        lastSentTrack = t.id; lastSentQueue = queueKey(q.upNext); lastSentPlaying = player.state.value.playing
        sendControl("track") { put("track", t.partyJson()); put("queue", queueJson(q.upNext)) }
        if (!player.state.value.playing) scope.launch { delay(450); sendControl("pause") { put("positionMs", player.positionMs) } }
        else if (player.positionMs > 2000) scope.launch { delay(450); sendControl("seek") { put("positionMs", player.positionMs) } }
    }
    private fun queueKey(up: List<Track>) = up.filter { it.shareable() }.take(25).joinToString(",") { it.id }
    private fun queueJson(up: List<Track>) = buildJsonArray { up.filter { it.shareable() }.take(25).forEach { add(it.partyJson()) } }

    /** Local changes (song, play/pause, seek, queue) go to the party, unless they came from it. */
    private fun watchLocal() {
        if (_ui.value.status != PartyStatus.In) return
        if (System.currentTimeMillis() < suppressUntil) { rememberLocal(); return }
        val q = player.queue.value; val t = q.current ?: return
        val playing = player.state.value.playing
        if (!_ui.value.canControl) {
            // A guest in a host-only party follows; undo a local change by re-applying the party state.
            if (t.id != remote?.get("track")?.partyTrack()?.id || playing != ((remote?.get("playing") as? JsonPrimitive)?.booleanOrNull ?: playing)) {
                remote?.let { applyState(it, force = true) }; say("Only the host controls this party")
            }
            rememberLocal(); return
        }
        when {
            t.id != lastSentTrack && t.shareable() -> {
                lastSentTrack = t.id; lastSentQueue = queueKey(q.upNext); lastSentPlaying = playing
                sendControl("track") { put("track", t.partyJson()); put("queue", queueJson(q.upNext)) }
                // Anchor the real position too: the song may already be seconds in
                // by the time this is noticed, and guests must land there, not at 0.
                scope.launch { delay(600); if (_ui.value.inParty) {
                    if (player.state.value.playing) sendControl("seek") { put("positionMs", player.positionMs) }
                    else sendControl("pause") { put("positionMs", player.positionMs) } } }
            }
            t.id != lastSentTrack -> { lastSentTrack = t.id; say("This song can't be shared with the party") }
            lastSentPlaying != null && playing != lastSentPlaying -> {
                lastSentPlaying = playing
                if (playing) sendControl("play") { put("positionMs", player.positionMs) }
                else sendControl("pause") { put("positionMs", player.positionMs) }
            }
            queueKey(q.upNext) != lastSentQueue -> {
                lastSentQueue = queueKey(q.upNext)
                sendControl("queue") { put("queue", queueJson(q.upNext)) }
            }
            playing && expectedAt > 0 -> {
                val expected = expectedPos + (System.currentTimeMillis() - expectedAt)
                if (kotlin.math.abs(player.positionMs - expected) > 3000 && !player.state.value.waiting)
                    sendControl("seek") { put("positionMs", player.positionMs) }
            }
        }
        rememberLocal()
    }
    private fun rememberLocal() {
        val q = player.queue.value
        if (q.current != null) { lastSentTrack = q.current!!.id; lastSentQueue = queueKey(q.upNext) }
        lastSentPlaying = player.state.value.playing
        expectedPos = player.positionMs; expectedAt = System.currentTimeMillis()
    }

    /** Every ~700ms, compare with the party anchor; correct only after two strikes. */
    private fun driftCheck() {
        val state = remote ?: return
        if (_ui.value.status != PartyStatus.In) return
        if (System.currentTimeMillis() < suppressUntil) return
        val track = state["track"].partyTrack() ?: return
        if (player.queue.value.current?.id != track.id) return
        val playing = (state["playing"] as? JsonPrimitive)?.booleanOrNull ?: false
        if (!playing || !player.state.value.playing || player.state.value.waiting) { driftStrikes = 0; return }
        val target = partyPosition(state["positionMs"].long ?: 0, state["anchorMs"].long ?: serverNow(), true, serverNow(), track.seconds)
        if (kotlin.math.abs(partyDrift(target, player.positionMs)) > PARTY_DRIFT_LIMIT_MS) {
            if (++driftStrikes >= 2) { driftStrikes = 0; suppressUntil = System.currentTimeMillis() + 2000; player.seek(target); rememberLocal() }
        } else driftStrikes = 0
    }

    private fun applyState(state: JsonObject, force: Boolean) {
        val seq = state["seq"].long ?: 0
        if (!force && seq < lastSeq) return
        val fresh = force || seq != lastSeq
        lastSeq = seq; remote = state
        val track = state["track"].partyTrack() ?: return
        val queue = state["queue"].list.mapNotNull { it.partyTrack() }
        val playing = (state["playing"] as? JsonPrimitive)?.booleanOrNull ?: false
        val position = state["positionMs"].long ?: 0
        val anchor = state["anchorMs"].long ?: serverNow()
        val now = serverNow()
        val target = partyPosition(position, anchor, playing, now, track.seconds)
        val local = player.queue.value.current
        suppressUntil = System.currentTimeMillis() + 3000
        leadJob?.cancel()
        if (local?.id != track.id || queueKey(player.queue.value.upNext) != queue.joinToString(",") { it.id }) {
            player.play(listOf(track) + queue, 0, "Listen Together")
            if (!playing) scope.launch { delay(600); player.seek(target); player.pause(); rememberLocal() }
            else {
                // Buffering takes a different time on every phone, so keep landing
                // on the live anchor until this phone is really playing in step.
                alignJob?.cancel()
                alignJob = scope.launch {
                    repeat(20) {
                        delay(700)
                        val st = remote ?: return@launch
                        if (st["track"].partyTrack()?.id != track.id) return@launch
                        if (!((st["playing"] as? JsonPrimitive)?.booleanOrNull ?: false)) return@launch
                        if (player.queue.value.current?.id != track.id) return@launch
                        if (player.state.value.waiting || !player.state.value.playing) return@repeat
                        val live = partyPosition(st["positionMs"].long ?: 0, st["anchorMs"].long ?: serverNow(), true, serverNow(), track.seconds)
                        if (kotlin.math.abs(partyDrift(live, player.positionMs)) > 400) {
                            suppressUntil = System.currentTimeMillis() + 2000
                            player.seek(live); rememberLocal()
                        }
                    }
                }
            }
        } else if (fresh) {
            val drift = partyDrift(target, player.positionMs)
            when {
                !playing -> {
                    // Pause at exactly the party position on every phone, sender too.
                    if (kotlin.math.abs(drift) > 120) player.seek(target)
                    player.pause()
                }
                anchor > now && (kotlin.math.abs(drift) > PARTY_FRESH_LIMIT_MS || !player.state.value.playing) -> {
                    // Everyone starts at the same future moment (sender included).
                    player.seek(position); player.pause()
                    val wait = anchor - now
                    leadJob = scope.launch { delay(wait); suppressUntil = System.currentTimeMillis() + 1500; player.resume(); rememberLocal() }
                }
                else -> {
                    if (kotlin.math.abs(drift) > PARTY_FRESH_LIMIT_MS) player.seek(target)
                    if (!player.state.value.playing) player.resume()
                }
            }
            rememberLocal()
        } else {
            // Heartbeat: only correct real drift, never fight the listener.
            if (playing && player.state.value.playing && kotlin.math.abs(partyDrift(target, player.positionMs)) > PARTY_DRIFT_LIMIT_MS && !player.state.value.waiting) {
                player.seek(target); rememberLocal()
            }
        }
    }

    companion object {
        const val BASE = "https://shirabe-party.sahalikhon-official.workers.dev"
        const val WS = "wss://shirabe-party.sahalikhon-official.workers.dev"
    }
}
