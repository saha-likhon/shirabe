package com.sahalikhon.shirabe.data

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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Lyrics, cached in Room so a song's lyrics keep working offline
 * after the first fetch. Fetch chain, in order:
 *
 * 1. LRCLIB exact get (synced karaoke lyrics when available).
 * 2. LRCLIB search, best candidate by synced-first + title/artist
 *    match + duration closeness.
 * 3. Lyrics.ovh plain-text fallback.
 *
 * Title/artist are cleaned first ("(Official Video)", "feat. X",
 * "- Topic" channel suffixes) because the databases index the clean
 * names. Only non-empty results are cached, so a miss today can
 * still succeed on a later play. Never throws, except coroutine
 * cancellation which rethrows.
 */
class LyricsRepo(private val dao: ShirabeDao) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun lyrics(song: Song): Lyrics {
        dao.lyrics(song.id)?.let { cached ->
            val lines = decodeLines(cached.syncedJson)
            val plain = cached.plain?.takeIf { it.isNotBlank() }
            // An empty cached row (written by older builds) is a
            // miss, not an answer: fall through and refetch.
            if (lines.isNotEmpty() || plain != null) {
                return Lyrics(lines = lines, plain = plain, synced = lines.isNotEmpty())
            }
        }
        val fetched = withContext(Dispatchers.IO) { fetch(song) }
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

    private fun fetch(song: Song): Lyrics? {
        val title = cleanTitle(song.title)
        val artist = cleanArtist(song.artist)
        if (title.isBlank()) return null
        return lrclibGet(song, title, artist)
            ?: lrclibSearch(song, title, artist)
            ?: lyricsOvh(title, artist)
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
                text = content.trim(),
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

    private companion object {
        val USER_AGENT =
            "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME} " +
                "(https://github.com/saha-likhon/shirabe)"
    }
}
