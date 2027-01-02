package app.bbmplay.data

import app.bbmplay.audio.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File

/** Finds the sound behind a song: what is on the device first, then YouTube, then the second reader. */
class Streams(private val library: Library, private val cache: SongCache, private val metered: () -> Boolean, private val second: (suspend (String) -> List<Stream>)?, private val server: () -> Server?) {
    private object Bridge : Downloader() {
        override fun execute(q: org.schabi.newpipe.extractor.downloader.Request): Response {
            val data = q.dataToSend(); val m = q.httpMethod()
            val b = okhttp3.Request.Builder().url(q.url()).method(m, data?.toRequestBody() ?: if (m == "POST") ByteArray(0).toRequestBody() else null).header("User-Agent", Net.BROWSER)
            for ((k, v) in q.headers()) { b.removeHeader(k); v.forEach { b.addHeader(k, it) } }
            Net.client.newCall(b.build()).execute().use { r -> if (r.code == 429) throw ReCaptchaException("Too many requests", q.url()); return Response(r.code, r.message, r.headers.toMultimap(), r.body.string(), r.request.url.toString()) }
        }
    }
    private val found = object : LinkedHashMap<String, Pair<Long, List<Stream>>>(32, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, List<Stream>>>?) = size > 60 }
    @Volatile private var ready = false
    /** Formats already handed to the player for each song (codec + bitrate),
     *  so a retry walks to a truly different stream. A fresh resolve gives
     *  the same format a new signed address, so comparing addresses alone
     *  chose the same Opus 162kbps again and again into the same HTTP 403. */
    private val triedFormats = HashMap<String, MutableSet<String>>()
    private fun formatOf(s: Stream) = s.codec + " " + s.kbps + "kbps"
    /** Cache key of the copy last handed out per song, or null when the last
     *  stream was remote/downloaded. A retry may only forget the copy that
     *  actually failed; forgetting every quality after a remote failure
     *  deleted a good offline copy and forced a re-download. */
    private val handedCache = HashMap<String, String?>()
    private fun handed(id: String, key: String?) { synchronized(handedCache) { if (handedCache.size > 500) handedCache.clear(); handedCache[id] = key } }

    /** Looks at the disk, so never on the screen's thread. */
    suspend fun of(t: Track, again: Boolean = false): Stream = withContext(Dispatchers.IO) { find(t, again) }
    private suspend fun find(t: Track, again: Boolean): Stream {
        // A file that would not play may have been deleted by another app: then the song comes from its source again.
        library.data.value.downloads[t.id]?.takeIf { !again || t.source == Source.File }?.let { d -> if (File(d.file).exists() || d.file.startsWith("content:")) { handed(t.id, null); return Stream(d.file, d.codec, d.kbps, size = d.size) } }
        when (t.source) {
            Source.File -> { handed(t.id, null); return Stream(t.id, t.quality ?: "File") }
            Source.Radio -> { handed(t.id, null); return Stream(t.id, t.quality ?: "Radio", hls = ".m3u8" in t.id) }
            Source.Archive -> {
                // Only the archive copy that just failed is dropped.
                if (again && synchronized(handedCache) { handedCache.remove(t.id) } == t.id) cache.forget(t.id)
                return cache.finished(t.id, holdMs(t))?.let { handed(t.id, t.id); Stream(it.path, t.quality.orEmpty()) } ?: Stream(t.id, t.quality.orEmpty()).also { handed(t.id, null) }
            }
            Source.Server -> { handed(t.id, null); return Stream((server() ?: throw java.io.IOException("Your music server isn't set up")).stream(t.id), t.quality.orEmpty()) }
            Source.YouTube -> Unit
        }
        // A song imported before it could be matched keeps its names; the
        // match is tried again here, when it is actually played.
        val realId = if (t.id.startsWith("wanted:")) {
            val m = YtMusic.match(t.title, t.artist, t.seconds)
                ?: throw java.io.IOException("This song can't be found yet. It stays in the playlist and will be tried again")
            AppLog.info("stream", "${t.title}: matched at play time")
            library.replaceTrack(t.id, m)
            m.id
        } else t.id
        val s = library.data.value.settings; val q = if (metered()) s.mobile else s.quality
        if (!again) Quality.entries.filter { it <= q }.forEach { k -> cache.finished("$realId:$k", holdMs(t))?.let { handed(realId, "$realId:$k"); return Stream(it.path, KEPT, size = it.length()) } }
        else {
            // Retry: drop only the cached copy that just failed, if any. A
            // remote failure keeps the offline copy — and plays it next,
            // ahead of another network attempt. Other qualities stay too.
            val bad = synchronized(handedCache) { handedCache.remove(realId) }
            if (bad != null) cache.forget(bad)
            Quality.entries.filter { "$realId:$it" != bad }.forEach { k -> cache.finished("$realId:$k", holdMs(t))?.let { handed(realId, "$realId:$k"); return Stream(it.path, KEPT, size = it.length()) } }
        }
        val list = options(realId, again)
        if (!again) return choose(list, q).also { handed(realId, null); synchronized(triedFormats) { triedFormats[realId] = mutableSetOf(formatOf(it)) } }
        // A retry must not walk back into the same broken format: pick a
        // different codec/bitrate from a fresh resolve, and if YouTube only
        // offers the tried ones, ask the second reader before giving the
        // same format another chance.
        val tried = synchronized(triedFormats) { triedFormats[realId]?.toSet().orEmpty() }
        var rest = list.filter { formatOf(it) !in tried }
        if (rest.isEmpty()) {
            AppLog.warn("stream", "${t.title} (${t.id}): only tried formats $tried offered, asking the second reader")
            rest = runCatching { second?.invoke(realId).orEmpty() }.getOrDefault(emptyList()).filter { formatOf(it) !in tried }
            if (rest.isNotEmpty()) AppLog.info("stream", "${t.title} (${t.id}): second reader offered ${rest.map { formatOf(it) }}")
        }
        val next = if (rest.isEmpty()) choose(list, q) else choose(rest, q)
        AppLog.info("stream", "${t.title} (${t.id}): retry with ${formatOf(next)}" + if (formatOf(next) in tried) " (no other format available)" else " (different format, tried $tried)")
        synchronized(triedFormats) { triedFormats.getOrPut(realId) { mutableSetOf() } += formatOf(next) }
        handed(realId, null)
        return next
    }

    /** Real YouTube id for a track, resolving an imported wanted: song. */
    suspend fun resolveId(t: Track): String = if (t.id.startsWith("wanted:")) (YtMusic.match(t.title, t.artist, t.seconds)?.id ?: throw java.io.IOException("This song can't be found yet. Play it once to match it, then download")) else t.id
    /** Every version of the sound that YouTube has. */
    internal fun forgetOptions(id: String) { synchronized(found) { found.remove(id) } }

    suspend fun options(id: String, again: Boolean = false): List<Stream> {
        if (!again) synchronized(found) { found[id] }?.let { (at, l) -> if (System.currentTimeMillis() - at < 3 * 3600_000L) return l }
        var first: Exception? = null
        // NewPipe -> InnerTube player chain -> yt-dlp. A bot check from one
        // reader must move to the next client/reader, never dead-end: the
        // chain rotates the visitor on LOGIN_REQUIRED and walks clients.
        val l = try { newPipe(id) } catch (e: CancellationException) { throw e } catch (e: Exception) { first = e; AppLog.warn("stream", "First reader (NewPipe) failed for $id: ${plain(e)}"); emptyList() }
            .ifEmpty { try { PlayerChain.streams(id).also { if (it.isNotEmpty()) AppLog.info("stream", "Player chain found ${it.size} streams for $id") } } catch (e: CancellationException) { throw e } catch (e: Exception) { AppLog.warn("stream", "Player chain failed for $id: ${e.javaClass.simpleName}"); emptyList() } }
            .ifEmpty { try { second?.invoke(id).orEmpty().also { if (it.isNotEmpty()) AppLog.info("stream", "Second reader found ${it.size} streams for $id: ${it.map { s -> s.codec + " " + s.kbps + "kbps" }}") else AppLog.warn("stream", "Second reader found nothing for $id") } } catch (e: CancellationException) { throw e } catch (e: Exception) { AppLog.error("stream", "All readers failed for $id: first=${plain(first)} second=${e.message?.take(120)}"); throw java.io.IOException(plain(first ?: e)) } }
        if (l.isEmpty()) { AppLog.error("stream", "No stream found for $id: ${plain(first)}"); throw java.io.IOException(plain(first)) }
        synchronized(found) { found[id] = System.currentTimeMillis() to l }
        return l
    }
    private suspend fun newPipe(id: String): List<Stream> = withContext(Dispatchers.IO) {
        if (!ready) { NewPipe.init(Bridge, org.schabi.newpipe.extractor.localization.Localization(YtMusic.language), org.schabi.newpipe.extractor.localization.ContentCountry(YtMusic.region)); ready = true }
        val info = runInterruptible { StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id") }
        val best = info.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.audioTrackType != org.schabi.newpipe.extractor.stream.AudioTrackType.DUBBED }
        best.map { a -> Stream(a.content, if (a.codec.orEmpty().contains("opus")) "Opus" else "AAC", (a.bitrate.takeIf { it > 0 }?.div(1000)) ?: a.averageBitrate.coerceAtLeast(0)) }
            .ifEmpty { info.hlsUrl?.takeIf { it.isNotEmpty() }?.let { listOf(Stream(it, "AAC", hls = true)) }.orEmpty() }
    }
    companion object {
        const val KEPT = "Kept on this device"
        fun choose(l: List<Stream>, q: Quality): Stream = when (q) {
            // Opus holds more of the music than AAC at the same rate.
            Quality.Best -> l.maxWith(compareBy<Stream> {
                it.codec.substringBefore(' ').lowercase() in setOf("flac", "alac", "pcm", "aiff")
            }.thenBy { it.kbps * if (it.codec == "Opus") 1.25 else 1.0 })
            Quality.Balanced -> l.filter { it.kbps in 90..140 }.maxByOrNull { it.kbps } ?: l.minBy { kotlin.math.abs(it.kbps - 128) }
            Quality.Saver -> l.minBy { it.kbps.takeIf { k -> k > 0 } ?: 999 }
        }
        fun plain(e: Throwable?): String { val m = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
            return when {
                "not a bot" in m || "LOGIN_REQUIRED" in m -> "YouTube wants to check this network for robots. Wait a little, or switch between Wi-Fi and mobile data"
                "country" in m || "region" in m -> "This song isn't released in your country"
                "age" in m.lowercase() && "restrict" in m.lowercase() -> "YouTube asks for an account for this one"
                "private" in m.lowercase() -> "This song is private"
                e is java.net.UnknownHostException || "Unable to resolve" in m || "timeout" in m.lowercase() -> "No connection. Downloads still play"
                "unavailable" in m.lowercase() -> "This song is no longer on YouTube"
                else -> "This song can't be played right now"
            } }
    }
    /** How long a finished file is held against clear/trim while it plays. */
    private fun holdMs(t: Track) = (t.seconds * 1000L + 600_000L).coerceIn(1_800_000L, 12 * 3_600_000L)
    fun key(t: Track): String = when (t.source) { Source.YouTube -> "${t.id}:${library.data.value.settings.let { if (metered()) it.mobile else it.quality }}"; Source.Server -> "server:${t.id}"; else -> t.id }
}

/** What yt-dlp says about a song's sound. */
fun parseReader(out: String): List<Stream> { val d = runCatching { json.parseToJsonElement(out.lineSequence().last { it.startsWith("{") }) }.getOrNull() ?: return emptyList()
    return d["formats"].list.filter { it["vcodec"].str == "none" && it["acodec"].str !in listOf(null, "none") && it["protocol"].str in listOf("https", "http") }.map { f -> Stream(f["url"].str!!, if (f["acodec"].str!!.contains("opus")) "Opus" else "AAC", f["abr"].str?.toDoubleOrNull()?.toInt() ?: 0, headers = (f["http_headers"] as? kotlinx.serialization.json.JsonObject)?.mapNotNull { (k, v) -> v.str?.let { k to it } }?.toMap().orEmpty()) } }
