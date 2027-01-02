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
/** Clock offset (server - local) from ping samples of (rtt, offset): the
 *  fastest sample carries the least one-way error, so it wins. */
internal fun partyClockOffset(samples: List<Pair<Long, Long>>): Long? =
    samples.filter { it.first in 0..2_000 }.minByOrNull { it.first }?.second
internal const val PARTY_DRIFT_LIMIT_MS = 450L
internal const val PARTY_FRESH_LIMIT_MS = 350L
internal const val PARTY_LEAD_MS = 350L

private val partyYouTubeId = Regex("[\\w-]{11}")
private const val PARTY_ARCHIVE_PREFIX = "https://archive.org/download/"
/** A party guest's phone fetches what the host names, so a track from the wire
 *  may only name a YouTube video or an Internet Archive download — never an
 *  arbitrary address this phone would then request. */
internal fun partyIdAllowed(source: Source, id: String): Boolean = when (source) {
    Source.YouTube -> partyYouTubeId.matches(id)
    Source.Archive -> id.length in (PARTY_ARCHIVE_PREFIX.length + 1)..2048 &&
        id.startsWith(PARTY_ARCHIVE_PREFIX) &&
        id.none { it.isWhitespace() || it.isISOControl() || it == '\\' } &&
        id.removePrefix(PARTY_ARCHIVE_PREFIX).split('/').none { it.isEmpty() || it == "." || it == ".." }
    else -> false
}
private fun Track.shareable() = partyIdAllowed(source, id)
private fun Track.partyJson() = buildJsonObject {
    put("id", id); put("title", title.take(500)); put("artist", artist.take(500))
    art?.takeIf { it.startsWith("https://") && it.length <= 2048 }?.let { put("art", it) }
    put("seconds", seconds.coerceIn(0, 604_800)); put("source", source.name)
}
internal fun JsonElement?.partyTrack(): Track? {
    val o = this as? JsonObject ?: return null
    val id = o["id"].str?.takeIf { it.isNotBlank() } ?: return null
    val src = runCatching { Source.valueOf(o["source"].str ?: "YouTube") }.getOrDefault(Source.YouTube)
    if (!partyIdAllowed(src, id)) return null
    val artist = o["artist"].str.orEmpty().take(500)
    return Track(id, o["title"].str.orEmpty().take(500).ifBlank { "Unknown song" },
        if (artist.isBlank()) emptyList() else listOf(Ref(artist)),
        art = o["art"].str?.takeIf { it.startsWith("https://") && it.length <= 2048 && it.none { c -> c.isWhitespace() || c.isISOControl() } },
        seconds = (o["seconds"].long ?: 0).coerceIn(0, 604_800).toInt(), source = src)
}

class Party(private val player: Player, private val library: Library, private val scope: CoroutineScope, private val say: (String) -> Unit) {
    private val _ui = MutableStateFlow(PartyUi()); val ui: StateFlow<PartyUi> = _ui
    private var ws: WebSocket? = null
    private var token = ""
    private var leaving = false
    private var retries = 0
    @Volatile private var clockOffset = 0L // serverNow - localNow
    private val clockSamples = mutableListOf<Pair<Long, Long>>() // (rtt, offset), newest last
    private var lastSeq = -1L
    private var remote: JsonObject? = null // last state object from the server
    private var suppressUntil = 0L
    private var watcher: Job? = null
    private var collectors: List<Job> = emptyList()
    private var pinger: Job? = null
    private var leadJob: Job? = null
    private var alignJob: Job? = null
    private var driftStrikes = 0
    private var lastSentTrack = ""
    private var lastSentQueue = ""
    private var lastSentPlaying: Boolean? = null
    private var partyName = "Listener"
    private var reconnectJob: Job? = null
    private var socketGen = 0
    private var suppressBypassAt = 0L
    private var pendingUntil = 0L // our own control is on its way; do not fight it
    private var lastTickPos = 0L
    private var lastTickAt = 0L
    private var lastTickTrack = ""
    private var pendingTrackId = ""
    private var pendingTrackPos = 0L
    private var pendingTrackPlaying = true

    private fun serverNow() = System.currentTimeMillis() + clockOffset
    private val http by lazy { Net.client.newBuilder().cache(null).pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build() }

    fun create(name: String) = joinParty(null, name)
    fun join(code: String, name: String) = joinParty(code.trim().uppercase(), name)

    private fun joinParty(code: String?, name: String) {
        if (_ui.value.inParty) return
        val who = name.trim().ifBlank { "Listener" }.take(24)
        library.settings { it.copy(partyName = who) }
        leaving = false; retries = 0; lastSeq = -1; remote = null; clockSamples.clear(); clockOffset = 0; partyName = who
        _ui.value = PartyUi(PartyStatus.Connecting)
        scope.launch {
            try {
                val o = requestSeat(code, who)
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

    /** Create (code == null) or join a party over HTTP; returns the seat. */
    private suspend fun requestSeat(code: String?, who: String): JsonObject {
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
        return json.parseToJsonElement(answer) as JsonObject
    }

    private fun connect() {
        val u = _ui.value
        if (u.code.isEmpty() || u.you.isEmpty()) return
        // One socket at a time: a stale socket's callbacks must not drop or
        // double-deliver state for the socket that replaced it.
        val gen = ++socketGen
        runCatching { ws?.close(1000, "replaced") }
        val req = Request.Builder().url("$WS/party/${u.code}/ws?member=${u.you}&token=$token")
            .header("User-Agent", Net.APP).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen != socketGen) return
                scope.launch { if (gen == socketGen) runCatching { handle(json.parseToJsonElement(text) as JsonObject) } }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen == socketGen) dropped(response?.code)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (gen == socketGen && !leaving) dropped(null)
            }
        })
    }

    private fun dropped(httpCode: Int?) {
        if (leaving || !_ui.value.inParty) return
        if (reconnectJob?.isActive == true) return // failure + close both fire; reconnect once
        if (retries >= 8) {
            _ui.value = PartyUi(PartyStatus.Failed, error = "Lost the party connection")
            stopJobs(); return
        }
        retries++
        _ui.update { it.copy(status = PartyStatus.Connecting) }
        // 401/404: our seat expired past the server grace period. Re-joining
        // the same code gets a fresh seat; retrying the dead token never will.
        val reseat = httpCode == 401 || httpCode == 404
        reconnectJob = scope.launch {
            delay(minOf(2000L * retries, 8000L))
            reconnectJob = null
            if (leaving || !_ui.value.inParty) return@launch
            if (!reseat) { connect(); return@launch }
            try {
                val o = requestSeat(_ui.value.code, partyName)
                token = o["token"].str.orEmpty()
                _ui.update { it.copy(code = o["code"].str ?: it.code, you = o["memberId"].str ?: it.you) }
                connect()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                _ui.value = PartyUi(PartyStatus.Failed, error = (e as? PartyError)?.message ?: "Lost the party connection")
                stopJobs()
            }
        }
    }

    fun leave() {
        leaving = true; socketGen++; reconnectJob?.cancel(); reconnectJob = null
        runCatching { ws?.send(buildJsonObject { put("type", "leave") }.toString()) }
        ws?.close(1000, "leave"); ws = null; token = ""; remote = null; lastSeq = -1
        stopJobs()
        _ui.value = PartyUi()
    }
    private fun stopJobs() { watcher?.cancel(); collectors.forEach { it.cancel() }; collectors = emptyList(); pinger?.cancel(); leadJob?.cancel(); alignJob?.cancel(); watcher = null; pinger = null }

    fun setHostOnly(on: Boolean) { if (_ui.value.isHost) sendControl("hostOnly") { put("hostOnly", on) } }

    private fun sendControl(action: String, extra: JsonObjectBuilder.() -> Unit = {}): Boolean {
        if (action != "queue" && action != "hostOnly") pendingUntil = System.currentTimeMillis() + 1500
        val sent = ws?.send(buildJsonObject { put("type", "control"); put("action", action); extra() }.toString()) == true
        // A dead socket must not leave the change marked sent: the caller
        // rolls its last-sent marks back so the next tick tries again.
        if (!sent) pendingUntil = 0
        return sent
    }

    /** Before the first pong, the server's own timestamp beats a skewed phone clock. */
    private fun seedClock(o: JsonObject) {
        if (clockSamples.isNotEmpty()) return
        o["serverNow"].long?.let { clockOffset = it - System.currentTimeMillis() }
    }

    private fun handle(o: JsonObject) {
        when (o["type"].str) {
            "pong" -> {
                val t0 = o["t0"].long ?: return; val server = o["serverNow"].long ?: return
                val now = System.currentTimeMillis(); val rtt = now - t0
                if (rtt in 0..2_000) {
                    clockSamples += rtt to (server - (t0 + now) / 2)
                    while (clockSamples.size > 12) clockSamples.removeAt(0)
                    partyClockOffset(clockSamples)?.let { clockOffset = it }
                }
            }
            "welcome" -> {
                seedClock(o)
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
            "members" -> { seedClock(o); _ui.update { it.copy(members = membersOf(o), hostId = o["hostId"].str ?: it.hostId,
                hostOnly = (o["hostOnly"] as? JsonPrimitive)?.booleanOrNull ?: it.hostOnly) } }
            "state" -> { seedClock(o); (o["state"] as? JsonObject)?.let { applyState(it, force = false, action = o["action"].str) } }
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
                // Quick burst first so the clock offset settles before the first
                // song, then every 5s. The sample window slides on its own, so
                // the offset can move without ever trusting one slow pong.
                delay(if (n < 5) 400 else 5_000)
            }
        }
        if (watcher?.isActive != true) watcher = scope.launch {
            var tick = 0
            while (isActive) { delay(120); watchLocal(); if (++tick % 6 == 0) driftCheck() }
        }
        // A tap must reach the party at once, not at the next 120ms poll:
        // the queue and play state announce themselves the moment they change.
        // The poll stays for seeks (position is in neither flow) and drift.
        // drop(1): the first emission is where this phone already was when it
        // joined, not a tap; sending it would hijack the party's song before
        // the welcome state is applied.
        if (collectors.none { it.isActive }) collectors = listOf(
            scope.launch { player.queue.drop(1).collect { watchLocal() } },
            scope.launch { player.state.drop(1).collect { watchLocal() } },
        )
    }

    /** The host's current song becomes the party's song when a party starts. */
    private fun pushLocalSong() {
        val q = player.queue.value; val t = q.current ?: return
        if (!t.shareable()) { say("This song can't be shared with the party"); return }
        lastSentTrack = t.id; lastSentQueue = queueKey(q.upNext); lastSentPlaying = player.state.value.playing
        pendingTrackId = t.id; pendingTrackPos = player.positionMs; pendingTrackPlaying = player.state.value.playing
        if (!sendControl("track") { put("track", t.partyJson()); put("queue", queueJson(q.upNext))
            put("positionMs", pendingTrackPos); put("playing", pendingTrackPlaying) }) { lastSentTrack = ""; pendingTrackId = "" }
    }
    private fun queueKey(up: List<Track>) = up.filter { it.shareable() }.take(25).joinToString(",") { it.id }
    private fun queueJson(up: List<Track>) = buildJsonArray { up.filter { it.shareable() }.take(25).forEach { add(it.partyJson()) } }

    /** Local changes (song, play/pause, seek, queue) go to the party, unless they came from it. */
    private fun watchLocal() {
        if (_ui.value.status != PartyStatus.In) return
        val q = player.queue.value; val t = q.current ?: return
        val playing = player.state.value.playing
        val nowMs = System.currentTimeMillis()
        if (nowMs < suppressUntil) {
            // Echoes of the state we just applied match the party, so they stay
            // suppressed; a real tap in the same window differs from it and
            // must still go out, or the phones silently part ways.
            val r = remote
            val diverged = r != null && (t.id != r["track"].partyTrack()?.id ||
                (playing != ((r["playing"] as? JsonPrimitive)?.booleanOrNull ?: playing) &&
                    (r["anchorMs"].long ?: 0) <= serverNow() && leadJob?.isActive != true && alignJob?.isActive != true))
            // Tick only: marking a diverged tap as sent here swallowed it for
            // good (the host changed song, the party never heard). A seek in
            // the window keeps its evidence too, so the poll can still send it.
            if (!diverged || nowMs < suppressBypassAt) { if (!seekJump(t.id, playing)) rememberTick(); return }
            lastSentTrack = r?.get("track")?.partyTrack()?.id ?: ""
            lastSentPlaying = (r?.get("playing") as? JsonPrimitive)?.booleanOrNull
            lastTickTrack = ""
        }
        if (!_ui.value.canControl) {
            // A guest in a host-only party follows; undo a local change by re-applying the party state.
            val partyTrack = remote?.get("track")?.partyTrack()
            if (partyTrack != null && (t.id != partyTrack.id || playing != ((remote?.get("playing") as? JsonPrimitive)?.booleanOrNull ?: playing))) {
                remote?.let { applyState(it, force = true) }; say("Only the host controls this party")
            }
            rememberTick(); return
        }
        when {
            t.id != lastSentTrack && t.shareable() -> {
                lastSentTrack = t.id; lastSentQueue = queueKey(q.upNext); lastSentPlaying = playing
                // Position and playing ride along: the song may already be
                // seconds in, or paused, and guests must land exactly there
                // instead of starting at 0 and being corrected afterwards.
                pendingTrackId = t.id; pendingTrackPos = player.positionMs; pendingTrackPlaying = playing
                if (!sendControl("track") { put("track", t.partyJson()); put("queue", queueJson(q.upNext))
                    put("positionMs", pendingTrackPos); put("playing", playing) }) { lastSentTrack = ""; pendingTrackId = "" }
            }
            t.id != lastSentTrack -> { lastSentTrack = t.id; say("This song can't be shared with the party") }
            lastSentPlaying != null && playing != lastSentPlaying -> {
                val before = lastSentPlaying; lastSentPlaying = playing
                val sent = if (playing) sendControl("play") { put("positionMs", player.positionMs) }
                    else sendControl("pause") { put("positionMs", player.positionMs) }
                if (!sent) lastSentPlaying = before
            }
            queueKey(q.upNext) != lastSentQueue -> {
                val before = lastSentQueue; lastSentQueue = queueKey(q.upNext)
                if (!sendControl("queue") { put("queue", queueJson(q.upNext)) }) lastSentQueue = before
            }
            seekJump(t.id, playing) -> if (!sendControl("seek") { put("positionMs", player.positionMs) }) return
        }
        rememberLocal()
    }
    private fun rememberLocal() {
        val q = player.queue.value
        if (q.current != null) { lastSentTrack = q.current!!.id; lastSentQueue = queueKey(q.upNext) }
        lastSentPlaying = player.state.value.playing
        rememberTick()
    }
    /** Position evidence for seek detection, without claiming anything was sent. */
    private fun rememberTick() {
        lastTickPos = player.positionMs; lastTickAt = System.currentTimeMillis(); lastTickTrack = player.queue.value.current?.id ?: ""
    }

    /** A seek is a jump between two watcher ticks, playing or paused. A
     *  buffering stall freezes the position a tick at a time, so it never
     *  looks like one big jump and never drags the party backwards. */
    private fun seekJump(trackId: String, playing: Boolean): Boolean {
        if (lastTickTrack != trackId || lastTickAt == 0L || player.state.value.waiting) return false
        val dt = System.currentTimeMillis() - lastTickAt
        val expected = lastTickPos + if (playing) dt else 0
        return kotlin.math.abs(player.positionMs - expected) > 900
    }

    /** Every ~700ms, compare with the party anchor; correct only after two strikes. */
    private fun driftCheck() {
        val state = remote ?: return
        if (_ui.value.status != PartyStatus.In) return
        if (System.currentTimeMillis() < suppressUntil) return
        val track = state["track"].partyTrack() ?: return
        if (player.queue.value.current?.id != track.id) return
        val playing = (state["playing"] as? JsonPrimitive)?.booleanOrNull ?: false
        if (!playing) {
            // The party paused and this phone did not (missed frame, local
            // resume): stop at the party position instead of playing on alone.
            driftStrikes = 0
            if (player.state.value.playing && System.currentTimeMillis() > pendingUntil) {
                val at = state["positionMs"].long ?: 0
                suppressUntil = System.currentTimeMillis() + 900; suppressBypassAt = suppressUntil - 550
                if (kotlin.math.abs(partyDrift(at, player.positionMs)) > 120) player.seek(at)
                player.pause(); rememberLocal()
            }
            return
        }
        if (!player.state.value.playing || player.state.value.waiting) {
            driftStrikes = 0
            // The party is playing and this phone is not (missed frame, load
            // finished paused): start at the live anchor now instead of
            // waiting for a heartbeat that only corrected drift. A control of
            // ours still on its way (pendingUntil) is never fought.
            if (!player.state.value.playing && !player.state.value.waiting && player.state.value.error == null &&
                System.currentTimeMillis() > pendingUntil && alignJob?.isActive != true && leadJob?.isActive != true) {
                val anchor = state["anchorMs"].long ?: serverNow()
                if (anchor > serverNow()) alignToParty(track)
                else {
                    val live = partyPosition(state["positionMs"].long ?: 0, anchor, true, serverNow(), track.seconds)
                    suppressUntil = System.currentTimeMillis() + 900; suppressBypassAt = suppressUntil - 550
                    if (kotlin.math.abs(partyDrift(live, player.positionMs)) > PARTY_FRESH_LIMIT_MS) player.seek(live)
                    player.resume(); rememberLocal()
                }
            }
            return
        }
        val target = partyPosition(state["positionMs"].long ?: 0, state["anchorMs"].long ?: serverNow(), true, serverNow(), track.seconds)
        if (kotlin.math.abs(partyDrift(target, player.positionMs)) > PARTY_DRIFT_LIMIT_MS) {
            if (++driftStrikes >= 2) { driftStrikes = 0; suppressUntil = System.currentTimeMillis() + 900; suppressBypassAt = suppressUntil - 550; player.seek(target); rememberLocal() }
        } else driftStrikes = 0
    }

    /** Start this phone at the party anchor and keep landing on the live
     *  anchor until it is really playing in step. Used for a new song on a
     *  listener and for the sender's own echo alike, so nobody plays through
     *  the lead and nobody waits for a heartbeat. A song still loading is
     *  never paused: pause cancels the load, and resuming would fetch the
     *  stream all over again, seconds late. It loads at once, and the moment
     *  it can sound it is held to the anchor (paused at the position if the
     *  anchor is still ahead, seeked to the live position if it has passed). */
    private fun alignToParty(track: Track) {
        alignJob?.cancel()
        alignJob = scope.launch {
            var aligned = 0
            var waited = 0L
            while (waited < 90_000) {
                val st = remote ?: return@launch
                if (st["track"].partyTrack()?.id != track.id) return@launch
                if (!((st["playing"] as? JsonPrimitive)?.booleanOrNull ?: false)) return@launch
                if (player.queue.value.current?.id != track.id) return@launch
                if (player.state.value.error != null) return@launch
                val anchor = st["anchorMs"].long ?: serverNow()
                val position = st["positionMs"].long ?: 0
                val now = serverNow()
                when {
                    anchor > now && !player.state.value.waiting && player.state.value.playing -> {
                        // Loaded before the anchor: hold at the position and
                        // start with everyone else, sender included.
                        suppressUntil = System.currentTimeMillis() + 900; suppressBypassAt = suppressUntil - 550
                        if (kotlin.math.abs(partyDrift(position, player.positionMs)) > 120) player.seek(position)
                        player.pause()
                        val wait = (anchor - now).coerceAtLeast(0); delay(wait); waited += wait
                        val again = remote ?: return@launch
                        if (again["track"].partyTrack()?.id != track.id ||
                            !((again["playing"] as? JsonPrimitive)?.booleanOrNull ?: false)) return@launch
                        suppressUntil = System.currentTimeMillis() + 900; suppressBypassAt = suppressUntil - 550
                        player.resume(); rememberLocal()
                    }
                    anchor > now -> { delay(75); waited += 75 } // still loading: let it load
                    player.state.value.waiting -> { aligned = 0; delay(150); waited += 150 }
                    !player.state.value.playing -> {
                        if (System.currentTimeMillis() <= pendingUntil) { delay(150); waited += 150; continue }
                        val live = partyPosition(position, anchor, true, serverNow(), track.seconds)
                        suppressUntil = System.currentTimeMillis() + 900; suppressBypassAt = suppressUntil - 550
                        if (kotlin.math.abs(partyDrift(live, player.positionMs)) > PARTY_FRESH_LIMIT_MS) player.seek(live)
                        player.resume(); rememberLocal(); delay(250); waited += 250
                    }
                    else -> {
                        val live = partyPosition(position, anchor, true, serverNow(), track.seconds)
                        if (kotlin.math.abs(partyDrift(live, player.positionMs)) > PARTY_FRESH_LIMIT_MS) {
                            aligned = 0
                            suppressUntil = System.currentTimeMillis() + 900; suppressBypassAt = suppressUntil - 550
                            player.seek(live); rememberLocal()
                        } else if (++aligned >= 2) return@launch
                        delay(250); waited += 250
                    }
                }
            }
        }
    }

    private fun applyState(state: JsonObject, force: Boolean, action: String? = null) {
        val seq = state["seq"].long ?: 0
        if (!force && seq < lastSeq) return // stale frame; heartbeats repeat the current seq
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
        val nowMs = System.currentTimeMillis()
        if (fresh || local?.id != track.id) { suppressUntil = nowMs + 900; suppressBypassAt = nowMs + 350 }
        // A server that predates position/playing on track echoes 0/playing;
        // correct it once instead of dragging this phone back to the start.
        if (fresh && pendingTrackId == track.id) {
            val sentPos = pendingTrackPos; val sentPlaying = pendingTrackPlaying; pendingTrackId = ""
            if (playing != sentPlaying || kotlin.math.abs(position - sentPos) > 900) {
                if (!sentPlaying) sendControl("pause") { put("positionMs", player.positionMs) }
                else sendControl("seek") { put("positionMs", player.positionMs) }
                rememberLocal(); return
            }
        }
        // A heartbeat must not cancel a pending lead-in start or alignment;
        // only a fresh control replaces them.
        if (fresh) leadJob?.cancel()
        lastSentTrack = track.id; lastSentQueue = queue.joinToString(",") { it.id }; lastSentPlaying = playing
        if (local?.id != track.id) {
            alignJob?.cancel()
            player.play(listOf(track) + queue, 0, "Listen Together")
            // Land on the party position at once (the seek rides the loading
            // song), and stay silent if the party is paused there.
            player.seek(target)
            if (!playing) { player.pause(); rememberLocal() }
            else { alignToParty(track); rememberLocal() }
            return
        }
        // Same song: a queue-only change swaps what is up next in place.
        // Restarting the current song for it was audible on every phone.
        if (queueKey(player.queue.value.upNext) != queue.joinToString(",") { it.id }) player.replaceUpNext(queue)
        if (action == "queue" || action == "hostOnly") { rememberLocal(); return }
        if (fresh) {
            if (!playing) alignJob?.cancel()
            val drift = partyDrift(target, player.positionMs)
            when {
                !playing -> {
                    // Pause at exactly the party position on every phone, sender too.
                    if (kotlin.math.abs(drift) > 120) player.seek(target)
                    player.pause()
                }
                anchor > now && player.state.value.waiting -> {
                    // Still loading (the sender who just tapped this song, or a
                    // listener whose stream is on its way): pausing would cancel
                    // the load. Align at the anchor the moment it can sound.
                    player.seek(position); alignToParty(track)
                }
                anchor > now -> {
                    // Everyone starts at the same future moment, sender
                    // included, even if this phone was already close: playing
                    // through the lead would leave it a lead ahead for good.
                    player.seek(position); player.pause()
                    val wait = anchor - now
                    leadJob = scope.launch { delay(wait); suppressUntil = System.currentTimeMillis() + 900; suppressBypassAt = suppressUntil - 550; player.resume(); rememberLocal() }
                }
                player.state.value.waiting -> alignToParty(track)
                else -> {
                    if (kotlin.math.abs(drift) > PARTY_FRESH_LIMIT_MS) player.seek(target)
                    if (!player.state.value.playing) player.resume()
                }
            }
            rememberLocal()
        } else {
            // Heartbeat: correct real drift and a missed pause, never fight
            // the listener or a control of ours still on its way.
            when {
                !playing && player.state.value.playing && nowMs > pendingUntil -> {
                    suppressUntil = nowMs + 900; suppressBypassAt = nowMs + 350
                    if (kotlin.math.abs(partyDrift(target, player.positionMs)) > 120) player.seek(target)
                    player.pause(); rememberLocal()
                }
                playing && player.state.value.playing && kotlin.math.abs(partyDrift(target, player.positionMs)) > PARTY_DRIFT_LIMIT_MS && !player.state.value.waiting -> {
                    suppressUntil = nowMs + 900; suppressBypassAt = nowMs + 350
                    player.seek(target); rememberLocal()
                }
                // A missed play frame: the heartbeat itself starts this phone
                // at the anchor, instead of leaving it paused for good.
                playing && !player.state.value.playing && !player.state.value.waiting &&
                    player.state.value.error == null && nowMs > pendingUntil &&
                    alignJob?.isActive != true && leadJob?.isActive != true -> {
                    if (anchor > now) alignToParty(track)
                    else {
                        suppressUntil = nowMs + 900; suppressBypassAt = nowMs + 350
                        if (kotlin.math.abs(partyDrift(target, player.positionMs)) > PARTY_FRESH_LIMIT_MS) player.seek(target)
                        player.resume(); rememberLocal()
                    }
                }
            }
        }
    }

    companion object {
        const val BASE = "https://shirabe-party.sahalikhon-official.workers.dev"
        const val WS = "wss://shirabe-party.sahalikhon-official.workers.dev"
    }
}
