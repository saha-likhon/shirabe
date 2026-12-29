package com.sahalikhon.shirabe.data

import android.content.Context
import com.sahalikhon.shirabe.data.db.LyricsEntity
import com.sahalikhon.shirabe.data.db.ShirabeDao
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * One lyrics source in the fetch chain. The user can reorder these
 * (see LyricsProviderPrioritySection in features/LyricsProviders.kt);
 * the order is persisted in SharedPreferences
 * ("lyrics_providers" / "priority_csv") and read here when a
 * [Context] was supplied, or passed explicitly to [LyricsRepo.lyrics].
 *
 * All endpoints are free and key-less. Verified live 2026-12-28
 * with Adele "Hello" (duration 295):
 * - LRCLIB: 200, synced + plain JSON.
 * - BetterLyrics (api.betterlyrics.org and the older
 *   lyrics-api.boidu.dev host): 200, Apple-style TTML in {"ttml":...};
 *   its /kugou/getLyrics variant returns LRC text in {"lyrics":...}.
 *   Key-less only for already-cached songs: an uncached probe
 *   answered 401 "Uncached queries require a valid API key", which
 *   simply falls through to the next provider. Album is sent
 *   because it is part of the cache key (Kugou without it 401s
 *   where with it the same song answers 200).
 * - LyricsPlus: lyricsplus.binimum.org 200 (word-timed JSON);
 *   lyricsplus.prjktla.my.id answered 530 the same day, so it is
 *   only a mirror fallback. Unofficial aggregator, may vanish.
 * - Paxsenix: lyrics.paxsenix.org/apple-music/lyrics?id=<Apple id>
 *   &v=2 is key-less; a probe track answered 200 with
 *   {ttmlContent, lrc, elrc, lyrics[], plain, syncType} (others
 *   answered 404 "Track not found" / 503 "service busy", treated
 *   as misses).
 * - Lyrics.ovh: 200, plain text only.
 */
enum class LyricsProviderId(
    val displayName: String,
    val description: String,
    val syncedCapable: Boolean,
) {
    LRCLIB("LRCLIB", "Open lyrics database, line-synced karaoke", true),
    BETTER_LYRICS("BetterLyrics", "Word-synced TTML lyrics", true),
    LYRICS_PLUS("LyricsPlus", "Word-synced lyrics aggregator", true),
    PAXSENIX("Paxsenix", "Apple Music lyrics via Paxsenix", true),
    LYRICS_OVH("Lyrics.ovh", "Plain text only, last resort", false),
    ;

    companion object {
        /** Default chain: synced sources first, plain text last. */
        val DEFAULT_ORDER: List<LyricsProviderId> = entries.toList()

        /** Parse a persisted "LRCLIB,BETTER_LYRICS,..." list. Unknown
         *  or missing entries are repaired: known ids keep their
         *  saved order, any provider not named is appended in
         *  default order, so a new provider never disappears. */
        fun parseOrder(csv: String?): List<LyricsProviderId> {
            val saved = csv.orEmpty().split(',')
                .mapNotNull { name -> entries.firstOrNull { it.name == name.trim() } }
                .distinct()
            return saved + DEFAULT_ORDER.filter { it !in saved }
        }

        fun encodeOrder(order: List<LyricsProviderId>): String =
            order.distinct().joinToString(",") { it.name }
    }
}

/**
 * Lyrics, cached in Room so a song's lyrics keep working offline
 * after the first fetch. Providers are tried in the user's priority
 * order ([LyricsProviderId.DEFAULT_ORDER] unless reordered): the
 * first synced result wins immediately; a plain-only result is kept
 * as a fallback while later providers are still asked for synced
 * lyrics, so reordering plain sources up cannot lose karaoke.
 *
 * Title/artist are cleaned first ("(Official Video)", "feat. X",
 * "- Topic" channel suffixes) because the databases index the clean
 * names. Only non-empty results are cached, so a miss today can
 * still succeed on a later play. The cache does not record which
 * provider answered, so after a reorder the cached copy is still
 * served until [lyrics] is called with forceRefresh = true. Never
 * throws, except coroutine cancellation which rethrows.
 *
 * [context] is optional so existing construction `LyricsRepo(dao)`
 * keeps working; pass the application context to honour the
 * persisted provider priority without threading it through callers.
 */
class LyricsRepo(
    private val dao: ShirabeDao,
    context: Context? = null,
) {
    private val appContext: Context? = context?.applicationContext

    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Lyrics for [song]. [priority] overrides the persisted/default
     * provider order for this call; [forceRefresh] skips the Room
     * cache (use after the user reorders providers, or on an explicit
     * retry) and overwrites it with the fresh result.
     */
    suspend fun lyrics(
        song: Song,
        priority: List<LyricsProviderId>? = null,
        forceRefresh: Boolean = false,
    ): Lyrics {
        if (!forceRefresh) {
            dao.lyrics(song.id)?.let { cached ->
                val lines = decodeLines(cached.syncedJson)
                val plain = cached.plain?.takeIf { it.isNotBlank() }
                // An empty cached row (written by older builds) is a
                // miss, not an answer: fall through and refetch.
                if (lines.isNotEmpty() || plain != null) {
                    return Lyrics(
                        lines = lines,
                        plain = plain,
                        synced = lines.isNotEmpty(),
                    )
                }
            }
        }
        val order = priority?.takeIf { it.isNotEmpty() } ?: persistedOrder()
        val fetched = withContext(Dispatchers.IO) { fetch(song, order) }
            ?: return Lyrics()
        if (fetched.lines.isEmpty() && fetched.plain.isNullOrBlank()) return Lyrics()
        try {
            dao.cacheLyrics(
                LyricsEntity(
                    songId = song.id,
                    syncedJson = encodeLines(fetched.lines),
                    plain = fetched.plain,
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Caching is best-effort; the fetched lyrics still return.
        }
        return fetched
    }

    /** Persisted provider order, or the default when no context was
     *  supplied / nothing was saved yet. */
    fun persistedOrder(): List<LyricsProviderId> {
        val prefs = appContext?.getSharedPreferences(
            PROVIDER_PREFS,
            Context.MODE_PRIVATE,
        ) ?: return LyricsProviderId.DEFAULT_ORDER
        return LyricsProviderId.parseOrder(prefs.getString(PROVIDER_ORDER_KEY, null))
    }

    private fun fetch(song: Song, order: List<LyricsProviderId>): Lyrics? {
        val title = cleanTitle(song.title)
        val artist = cleanArtist(song.artist)
        if (title.isBlank()) return null
        var plainFallback: Lyrics? = null
        for (provider in order.distinct()) {
            val result = runCatching {
                when (provider) {
                    LyricsProviderId.LRCLIB ->
                        lrclibGet(song, title, artist)
                            ?: lrclibSearch(song, title, artist)
                    LyricsProviderId.BETTER_LYRICS ->
                        betterLyrics(song, title, artist)
                    LyricsProviderId.LYRICS_PLUS ->
                        lyricsPlus(song, title, artist)
                    LyricsProviderId.PAXSENIX ->
                        paxsenix(song, title, artist)
                    LyricsProviderId.LYRICS_OVH ->
                        lyricsOvh(title, artist)
                }
            }.getOrNull() ?: continue
            if (result.lines.isNotEmpty()) return result
            if (plainFallback == null && !result.plain.isNullOrBlank()) {
                plainFallback = result
            }
        }
        return plainFallback
    }

    // ---- LRCLIB exact get ----------------------------------------------

    private fun lrclibGet(song: Song, title: String, artist: String): Lyrics? =
        runCatching {
            val url = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                .addQueryParameter("artist_name", artist)
                .addQueryParameter("track_name", title)
                .apply {
                    if (song.durationSec > 0) {
                        addQueryParameter("duration", song.durationSec.toString())
                    }
                    song.album?.takeIf { it.isNotBlank() }
                        ?.let { addQueryParameter("album_name", it) }
                }
                .build()
            val obj = getJsonObject(url.toString()) ?: return@runCatching null
            lyricsFromLrclib(obj)
        }.getOrNull()

    // ---- LRCLIB search ---------------------------------------------------

    private fun lrclibSearch(song: Song, title: String, artist: String): Lyrics? =
        runCatching {
            val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", title)
                .apply {
                    if (artist.isNotBlank()) addQueryParameter("artist_name", artist)
                }
                .build()
            val body = getBody(url.toString()) ?: return@runCatching null
            val results = json.parseToJsonElement(body) as? JsonArray
                ?: return@runCatching null
            results.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val lyrics = lyricsFromLrclib(obj) ?: return@mapNotNull null
                val score = searchScore(obj, song, title, artist)
                    ?: return@mapNotNull null
                score to lyrics
            }.maxByOrNull { it.first }?.second
        }.getOrNull()

    /**
     * Rank a search candidate: synced beats plain, exact title/artist
     * beat loose matches, closer duration beats farther. Null rejects
     * a candidate whose title does not plausibly match at all (wrong
     * song's lyrics are worse than none).
     */
    private fun searchScore(
        obj: JsonObject,
        song: Song,
        title: String,
        artist: String,
    ): Int? {
        val wantedTitle = normalize(title)
        val foundTitle = normalize(cleanTitle(obj.str("trackName").orEmpty()))
        if (wantedTitle.isBlank() || foundTitle.isBlank()) return null
        var score = when {
            foundTitle == wantedTitle -> 40
            foundTitle.contains(wantedTitle) || wantedTitle.contains(foundTitle) -> 30
            else -> {
                val wanted = wantedTitle.split(' ').filter { it.isNotBlank() }.toSet()
                val found = foundTitle.split(' ').filter { it.isNotBlank() }.toSet()
                if (wanted.isEmpty() ||
                    wanted.intersect(found).size.toDouble() / wanted.size < 0.8
                ) {
                    return null
                }
                20
            }
        }
        val foundArtist = normalize(cleanArtist(obj.str("artistName").orEmpty()))
        val wantedArtist = normalize(artist)
        if (wantedArtist.isNotBlank() && foundArtist.isNotBlank()) {
            val overlap = wantedArtist.split(' ').filter { it.length >= 3 }.toSet()
                .intersect(foundArtist.split(' ').toSet())
            score += if (overlap.isNotEmpty()) 20 else -25
        }
        if (!obj.str("syncedLyrics").isNullOrBlank()) score += 50
        if (!obj.str("plainLyrics").isNullOrBlank()) score += 10
        val foundDuration = obj.str("duration")?.toDoubleOrNull()?.toInt() ?: 0
        if (song.durationSec > 0 && foundDuration > 0) {
            val diff = kotlin.math.abs(song.durationSec - foundDuration)
            // A far-off duration is a different version; its synced
            // timings would drift against this recording.
            if (diff > 30) return null
            score += (20 - diff).coerceAtLeast(0)
        }
        return score
    }

    private fun lyricsFromLrclib(obj: JsonObject): Lyrics? {
        val lines = parseLrc(obj.str("syncedLyrics"))
        val plain = obj.str("plainLyrics")?.trim()?.takeIf { it.isNotBlank() }
        if (lines.isEmpty() && plain == null) return null
        return Lyrics(lines = lines, plain = plain, synced = lines.isNotEmpty())
    }

    // ---- Lyrics.ovh plain fallback ---------------------------------------

    private fun lyricsOvh(title: String, artist: String): Lyrics? = runCatching {
        if (artist.isBlank()) return@runCatching null
        // Path segments, so slashes/spaces in names stay encoded.
        val url = "https://api.lyrics.ovh/v1".toHttpUrl().newBuilder()
            .addPathSegment(artist)
            .addPathSegment(title)
            .build()
        val obj = getJsonObject(url.toString()) ?: return@runCatching null
        val plain = obj.str("lyrics")?.trim()?.takeIf { it.isNotBlank() }
            ?: return@runCatching null
        Lyrics(lines = emptyList(), plain = plain, synced = false)
    }.getOrNull()

    // ---- BetterLyrics (TTML, then its Kugou LRC variant) -------------------

    private fun betterLyrics(song: Song, title: String, artist: String): Lyrics? {
        // Both hosts served the identical TTML payload when probed;
        // the second is the extension's original host, kept as a
        // mirror in case one is down or starts demanding a key.
        for (host in listOf("api.betterlyrics.org", "lyrics-api.boidu.dev")) {
            val url = "https://$host/getLyrics".toHttpUrl().newBuilder()
                .addQueryParameter("s", title)
                .addQueryParameter("a", artist)
                .apply {
                    song.album?.takeIf { it.isNotBlank() }
                        ?.let { addQueryParameter("al", it) }
                    if (song.durationSec > 0) {
                        addQueryParameter("d", song.durationSec.toString())
                    }
                }
                .build()
            val obj = runCatching { getJsonObject(url.toString()) }.getOrNull()
                ?: continue
            val lines = parseTtml(obj.str("ttml") ?: obj.str("lyrics"))
            if (lines.isNotEmpty()) {
                return Lyrics(
                    lines = lines,
                    plain = lines.joinToString("\n") { it.text },
                    synced = true,
                )
            }
        }
        // Line-synced LRC variant; broader coverage. Album included:
        // it is part of the cache key, and the same song answered
        // 401 without it but 200 with it when probed.
        val kugouUrl = "https://api.betterlyrics.org/kugou/getLyrics"
            .toHttpUrl().newBuilder()
            .addQueryParameter("s", title)
            .addQueryParameter("a", artist)
            .apply {
                song.album?.takeIf { it.isNotBlank() }
                    ?.let { addQueryParameter("al", it) }
                if (song.durationSec > 0) {
                    addQueryParameter("d", song.durationSec.toString())
                }
            }
            .build()
        val obj = runCatching { getJsonObject(kugouUrl.toString()) }.getOrNull()
            ?: return null
        val lines = parseLrc(obj.str("lyrics"))
        if (lines.isEmpty()) return null
        return Lyrics(
            lines = lines,
            plain = lines.joinToString("\n") { it.text },
            synced = true,
        )
    }

    /**
     * TTML `<p begin="6.087">` / `<p begin="1:06.140">` lines with
     * word `<span>`s inside. Spans are separated by literal spaces in
     * the payload, so stripping tags keeps the words apart; entities
     * are decoded and whitespace collapsed. Background-vocal spans
     * are kept inline (the line model has nowhere else to put them).
     */
    private fun parseTtml(ttml: String?): List<LyricLine> {
        if (ttml.isNullOrBlank() || !ttml.contains("<p")) return emptyList()
        val paragraph = Regex(
            """<p\b[^>]*\bbegin="([^"]+)"[^>]*>(.*?)</p>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        return paragraph.findAll(ttml).mapNotNull { match ->
            val timeMs = parseTtmlTime(match.groupValues[1]) ?: return@mapNotNull null
            val text = decodeXmlEntities(
                match.groupValues[2].replace(Regex("""<[^>]+>"""), ""),
            ).replace(Regex("""\s+"""), " ").trim()
            if (text.isEmpty()) null else LyricLine(timeMs, text)
        }.sortedBy { it.timeMs }.toList()
    }

    /** "6.087", "1:06.140" or "1:02:03.5" to milliseconds. */
    private fun parseTtmlTime(raw: String): Long? {
        val parts = raw.trim().split(':')
        if (parts.isEmpty() || parts.size > 3) return null
        var seconds = 0.0
        for (part in parts) {
            seconds = seconds * 60 + (part.toDoubleOrNull() ?: return null)
        }
        return (seconds * 1000).toLong()
    }

    private fun decodeXmlEntities(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&amp;", "&")

    // ---- LyricsPlus (word-timed JSON aggregator) ---------------------------

    private fun lyricsPlus(song: Song, title: String, artist: String): Lyrics? {
        // binimum answered 200 when probed; prjktla (the documented
        // canonical host) answered 530, so it is only the mirror.
        for (base in listOf(
            "https://lyricsplus.binimum.org",
            "https://lyricsplus.prjktla.my.id",
        )) {
            val url = "$base/v2/lyrics/get".toHttpUrl().newBuilder()
                .addQueryParameter("title", title)
                .addQueryParameter("artist", artist)
                .addQueryParameter(
                    "source",
                    "apple,lyricsplus,musixmatch-word,qq,deezer,musixmatch",
                )
                .apply {
                    song.album?.takeIf { it.isNotBlank() }
                        ?.let { addQueryParameter("album", it) }
                    if (song.durationSec > 0) {
                        addQueryParameter("duration", song.durationSec.toString())
                    }
                }
                .build()
            val obj = runCatching { getJsonObject(url.toString()) }.getOrNull()
                ?: continue
            // Wrong-song guard: the aggregator fuzzy-matches, so the
            // returned title must plausibly be the asked title.
            val metadata = obj["metadata"] as? JsonObject
            val foundTitle = metadata?.str("title") ?: obj.str("trackName")
            if (foundTitle != null && !titlesPlausiblyMatch(title, foundTitle)) {
                continue
            }
            val rows = obj["lyrics"] as? JsonArray ?: continue
            val raw = rows.mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                val text = row.str("text")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                val time = (row["time"] as? JsonPrimitive)?.longOrNull
                    ?: (row["time"] as? JsonPrimitive)?.doubleOrNull?.toLong()
                    ?: return@mapNotNull null
                time to text
            }
            if (raw.isEmpty()) continue
            // Verified mirror sends milliseconds; if every stamp fits
            // inside the song length as seconds, it sent seconds.
            val scale = if (
                song.durationSec > 0 &&
                raw.maxOf { it.first } in 1..song.durationSec.toLong()
            ) {
                1000L
            } else {
                1L
            }
            val lines = raw.map { (time, text) -> LyricLine(time * scale, text) }
                .sortedBy { it.timeMs }
            return Lyrics(
                lines = lines,
                plain = lines.joinToString("\n") { it.text },
                synced = true,
            )
        }
        return null
    }

    private fun titlesPlausiblyMatch(wanted: String, found: String): Boolean {
        val wantedNorm = normalize(cleanTitle(wanted))
        val foundNorm = normalize(cleanTitle(found))
        if (wantedNorm.isBlank() || foundNorm.isBlank()) return true
        if (foundNorm == wantedNorm ||
            foundNorm.contains(wantedNorm) ||
            wantedNorm.contains(foundNorm)
        ) {
            return true
        }
        val wantedWords = wantedNorm.split(' ').filter { it.isNotBlank() }.toSet()
        val foundWords = foundNorm.split(' ').filter { it.isNotBlank() }.toSet()
        return wantedWords.isNotEmpty() &&
            wantedWords.intersect(foundWords).size.toDouble() / wantedWords.size >= 0.8
    }

    // ---- Paxsenix (Apple Music lyrics by track id) -------------------------

    /**
     * Two hops: iTunes Search (free, key-less) resolves the Apple
     * track id, then lyrics.paxsenix.org serves that track's lyrics.
     * Verified 2026-12-28: success is 200 with {ttmlContent, lrc,
     * elrc, lyrics[], plain, syncType:"Syllable"}; unknown tracks
     * answer 404 and a busy service 503, both treated as misses.
     */
    private fun paxsenix(song: Song, title: String, artist: String): Lyrics? {
        val trackId = appleTrackId(song, title, artist) ?: return null
        val url = "https://lyrics.paxsenix.org/apple-music/lyrics"
            .toHttpUrl().newBuilder()
            .addQueryParameter("id", trackId.toString())
            .addQueryParameter("v", "2")
            .build()
        val body = getBody(url.toString()) ?: return null
        return parsePaxsenixBody(body)
    }

    private fun appleTrackId(song: Song, title: String, artist: String): Long? {
        val term = listOf(title, artist).filter { it.isNotBlank() }
            .joinToString(" ")
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "5")
            .build()
        val obj = runCatching { getJsonObject(url.toString()) }.getOrNull()
            ?: return null
        val results = obj["results"] as? JsonArray ?: return null
        return results.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val id = (row["trackId"] as? JsonPrimitive)?.longOrNull
                ?: return@mapNotNull null
            val foundTitle = row.str("trackName").orEmpty()
            if (!titlesPlausiblyMatch(title, foundTitle)) return@mapNotNull null
            var score = if (normalize(cleanTitle(foundTitle)) ==
                normalize(cleanTitle(title))
            ) {
                40
            } else {
                20
            }
            val foundArtist = normalize(cleanArtist(row.str("artistName").orEmpty()))
            val wantedArtist = normalize(artist)
            if (wantedArtist.isNotBlank() && foundArtist.isNotBlank()) {
                val overlap = wantedArtist.split(' ')
                    .filter { it.length >= 3 }.toSet()
                    .intersect(foundArtist.split(' ').toSet())
                score += if (overlap.isNotEmpty()) 20 else -25
            }
            val foundSec = ((row["trackTimeMillis"] as? JsonPrimitive)
                ?.longOrNull ?: 0L) / 1000
            if (song.durationSec > 0 && foundSec > 0) {
                val diff = kotlin.math.abs(song.durationSec - foundSec)
                if (diff > 15) return@mapNotNull null
                score += (15 - diff).toInt().coerceAtLeast(0)
            }
            score to id
        }.maxByOrNull { it.first }?.second
    }

    private fun parsePaxsenixBody(body: String): Lyrics? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
            as? JsonObject ?: return null
        // Verified success shape: ttmlContent (word-timed TTML),
        // lrc (line-timed), elrc (enhanced LRC with <mm:ss.mmm>
        // word tags, stripped by parseLrc), plain. Prefer TTML.
        val lines = parseTtml(root.str("ttmlContent"))
            .ifEmpty { parseLrc(root.str("lrc")) }
            .ifEmpty { parseLrc(root.str("elrc")) }
        if (lines.isNotEmpty()) {
            return Lyrics(
                lines = lines,
                plain = root.str("plain")
                    ?: lines.joinToString("\n") { it.text },
                synced = true,
            )
        }
        // lyrics[] rows carry word objects in "text" plus a
        // "timestamp" on the first word; rebuild lines from those
        // if the string formats ever disappear.
        val rows = root["lyrics"] as? JsonArray
        val rebuilt = rows?.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val words = row["text"] as? JsonArray ?: return@mapNotNull null
            val time = words.firstNotNullOfOrNull { word ->
                ((word as? JsonObject)?.get("timestamp") as? JsonPrimitive)
                    ?.longOrNull
            } ?: return@mapNotNull null
            val text = words.mapNotNull { word ->
                (word as? JsonObject)?.str("text")
            }.joinToString(" ").trim()
            if (text.isEmpty()) null else LyricLine(time, text)
        }?.sortedBy { it.timeMs }.orEmpty()
        if (rebuilt.isNotEmpty()) {
            return Lyrics(
                lines = rebuilt,
                plain = root.str("plain")
                    ?: rebuilt.joinToString("\n") { it.text },
                synced = true,
            )
        }
        val plain = root.str("plain") ?: return null
        return Lyrics(lines = emptyList(), plain = plain, synced = false)
    }

    // ---- HTTP helpers ------------------------------------------------------

    private fun getBody(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    private fun getJsonObject(url: String): JsonObject? =
        getBody(url)?.let { json.parseToJsonElement(it).jsonObject }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    // ---- Text cleaning / normalisation -------------------------------------

    /** Strip "(Official Video)", "[Lyrics]", "feat. X" promo noise. */
    private fun cleanTitle(raw: String): String {
        var text = raw
        text = text.replace(Regex("""[\[(][^\])]*[\])]""")) { match ->
            val inner = match.value.lowercase()
            val promo = listOf(
                "official", "video", "audio", "lyric", "visualizer",
                "full song", "hd", "4k", "8k", "mv", "m/v", "explicit",
                "clean version", "topic",
            ).any { inner.contains(it) }
            if (promo) " " else match.value
        }
        text = text.replace(Regex("""(?i)\b(feat\.?|ft\.?|featuring)\b.*$"""), "")
        text = text.replace(
            Regex("""(?i)\s*[-|]\s*(official|lyrics?|audio|video|visualizer).*$"""),
            "",
        )
        return text.replace(Regex("""\s+"""), " ").trim(' ', '-', '|')
            .ifBlank { raw.trim() }
    }

    private fun cleanArtist(raw: String): String {
        var text = raw
        text = text.replace(Regex("""(?i)\s*-\s*topic\s*$"""), "")
        text = text.replace(Regex("""(?i)vevo\s*$"""), "")
        text = text.replace(Regex("""(?i)\b(feat\.?|ft\.?|featuring)\b.*$"""), "")
        return text.replace(Regex("""\s+"""), " ").trim(' ', '-', '|', ',')
    }

    private fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""[\u0300-\u036f]+"""), "") // Latin accents only; Bengali signs stay
            .lowercase()
            .replace("&", " and ")
            .replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    /** Parse LRC "[mm:ss.xx] text" lines. */
    private fun parseLrc(text: String?): List<LyricLine> {
        if (text.isNullOrBlank()) return emptyList()
        val regex = Regex("""\[(\d+):(\d{2})(?:[.:](\d{1,3}))?]\s?(.*)""")
        return text.lineSequence().mapNotNull { line ->
            val match = regex.find(line) ?: return@mapNotNull null
            val (min, sec, frac, content) = match.destructured
            val fracMs = when (frac.length) {
                0 -> 0
                1 -> frac.toInt() * 100
                2 -> frac.toInt() * 10
                else -> frac.take(3).toInt()
            }
            LyricLine(
                timeMs = min.toLong() * 60_000 + sec.toLong() * 1_000 + fracMs,
                // Enhanced LRC carries <mm:ss.mmm> word tags inline
                // (Paxsenix elrc); the line model keeps plain text.
                text = content
                    .replace(Regex("""<\d+:\d{2}(?:[.:]\d{1,3})?>"""), "")
                    .replace(Regex("""\s+"""), " ")
                    .trim(),
            )
        }.filter { it.text.isNotEmpty() }.sortedBy { it.timeMs }.toList()
    }

    private fun encodeLines(lines: List<LyricLine>): String =
        buildJsonArray {
            lines.forEach { line ->
                add(
                    buildJsonObject {
                        put("t", line.timeMs)
                        put("x", line.text)
                    },
                )
            }
        }.toString()

    private fun decodeLines(text: String): List<LyricLine> = runCatching {
        (json.parseToJsonElement(text) as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val time = obj.str("t")?.toLongOrNull() ?: return@mapNotNull null
            val content = obj.str("x") ?: return@mapNotNull null
            LyricLine(time, content)
        }
    }.getOrDefault(emptyList())

    companion object {
        /** Shared with LyricsProviderPriorityStore (features): the
         *  reorder UI writes here, this repo reads here. */
        const val PROVIDER_PREFS = "lyrics_providers"
        const val PROVIDER_ORDER_KEY = "priority_csv"

        private val USER_AGENT =
            "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME} " +
                "(https://github.com/saha-likhon/shirabe)"
    }
}
