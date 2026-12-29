package com.sahalikhon.shirabe.data

import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * "More like this" track suggestions.
 *
 * With a Last.fm API key (user-supplied in Settings) this uses
 * track.getSimilar, the reliable route. Without a key it falls back
 * to a keyless chain: MusicBrainz recording search to find the
 * track's MBID, then ListenBrainz Labs similar-recordings. That
 * chain is best-effort (MusicBrainz rate-limits hard) and may
 * legitimately return empty.
 *
 * Results are title/artist pairs only; resolving them to playable
 * songs is the caller's job. Never throws, except coroutine
 * cancellation which rethrows.
 */
object Similar {

    data class SimilarTrack(val title: String, val artist: String)

    private const val MAX_RESULTS = 15
    private val USER_AGENT =
        "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME} " +
            "(sahalikhon.official@gmail.com)"

    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun similar(song: Song, lastFmApiKey: String): List<SimilarTrack> {
        val title = cleanTitle(song.title)
        val artist = cleanArtist(song.artist)
        if (title.isBlank() || artist.isBlank()) return emptyList()
        return try {
            withContext(Dispatchers.IO) {
                val fromLastFm = if (lastFmApiKey.isNotBlank()) {
                    lastFmSimilar(title, artist, lastFmApiKey.trim())
                } else {
                    emptyList()
                }
                // Keyless chain also covers a Last.fm key that errors
                // or simply has no similar tracks for this song.
                val tracks = fromLastFm.ifEmpty {
                    listenBrainzSimilar(title, artist, song.durationSec)
                }
                cleanResults(tracks, title, artist)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyList()
        }
    }

    // ---- Last.fm -------------------------------------------------------

    private fun lastFmSimilar(
        title: String,
        artist: String,
        apiKey: String,
    ): List<SimilarTrack> = runCatching {
        val url = "https://ws.audioscrobbler.com/2.0/".toHttpUrl().newBuilder()
            .addQueryParameter("method", "track.getSimilar")
            .addQueryParameter("artist", artist)
            .addQueryParameter("track", title)
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("format", "json")
            .addQueryParameter("limit", MAX_RESULTS.toString())
            .addQueryParameter("autocorrect", "1")
            .build()
        val root = getJson(url.toString()) as? JsonObject ?: return@runCatching emptyList()
        val similarTracks = root["similartracks"] as? JsonObject
            ?: return@runCatching emptyList()
        // Normally an array; a single result has been seen as a bare
        // object in other Last.fm methods, so accept both shapes.
        val items: List<JsonElement> = when (val track = similarTracks["track"]) {
            is JsonArray -> track
            is JsonObject -> listOf(track)
            else -> emptyList()
        }
        items.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.str("name") ?: return@mapNotNull null
            val artistName = when (val artistEl = obj["artist"]) {
                is JsonObject -> artistEl.str("name")
                is JsonPrimitive -> artistEl.contentOrNull
                else -> null
            } ?: return@mapNotNull null
            SimilarTrack(title = name.trim(), artist = artistName.trim())
        }
    }.getOrDefault(emptyList())

    // ---- MusicBrainz + ListenBrainz (keyless) --------------------------

    private fun listenBrainzSimilar(
        title: String,
        artist: String,
        durationSec: Int,
    ): List<SimilarTrack> {
        // Try several MBID candidates best-first: the top MusicBrainz
        // hit is often a live/remix recording with no ListenBrainz
        // neighbours, while the studio cut further down has plenty.
        for (mbid in musicBrainzRecordingIds(title, artist, durationSec).take(4)) {
            val tracks = runCatching { listenBrainzForMbid(mbid) }
                .getOrDefault(emptyList())
            if (tracks.isNotEmpty()) return tracks
        }
        return emptyList()
    }

    private fun listenBrainzForMbid(mbid: String): List<SimilarTrack> =
        runCatching {
            val url = "https://labs.api.listenbrainz.org/similar-recordings/json"
                .toHttpUrl().newBuilder()
                .addQueryParameter("recording_mbids", mbid)
                .addQueryParameter(
                    "algorithm",
                    "session_based_days_7500_session_300_contribution_5_" +
                        "threshold_15_limit_50_skip_30_top_n_listeners_1000",
                )
                .build()
            val root = getJson(url.toString()) ?: return@runCatching emptyList()
            similarItems(root).mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                // Field naming has varied between Labs responses
                // (recording_name vs track_name, artist_name vs
                // artist_credit_name); accept every variant.
                val name = obj.str("recording_name")
                    ?: obj.str("track_name")
                    ?: obj.str("title")
                    ?: obj.str("name")
                    ?: (obj["recording"] as? JsonObject)?.str("name")
                    ?: return@mapNotNull null
                val artistName = obj.str("artist_name")
                    ?: obj.str("artist_credit_name")
                    ?: obj.str("artist")
                    ?: (obj["artist"] as? JsonObject)?.str("name")
                    ?: return@mapNotNull null
                SimilarTrack(title = name.trim(), artist = artistName.trim())
            }
        }.getOrDefault(emptyList())

    /** The Labs endpoint returns a bare array; tolerate wrapped shapes. */
    private fun similarItems(root: JsonElement): List<JsonElement> = when (root) {
        is JsonArray -> root
        is JsonObject -> listOf("payload", "similar_recordings", "recordings", "data")
            .firstNotNullOfOrNull { key -> root[key] as? JsonArray }
            ?: emptyList()
        else -> emptyList()
    }

    /**
     * Best MusicBrainz recording MBID for this title/artist, or null.
     * MusicBrainz asks for a descriptive User-Agent and ~1 req/sec;
     * a 503 (busy/rate-limited) simply yields null here.
     */
    private fun musicBrainzRecordingIds(
        title: String,
        artist: String,
        durationSec: Int,
    ): List<String> = runCatching {
        val query = "recording:\"${escapeLucene(title)}\" AND artist:\"${escapeLucene(artist)}\""
        val url = "https://musicbrainz.org/ws/2/recording/".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("fmt", "json")
            .addQueryParameter("limit", "10")
            .build()
        val root = getJson(url.toString()) as? JsonObject
            ?: return@runCatching emptyList()
        val recordings = root["recordings"] as? JsonArray
            ?: return@runCatching emptyList()
        val wantedTitle = normalize(title)
        val wantedArtist = normalize(artist)
        recordings.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val foundTitle = normalize(obj.str("title").orEmpty())
            if (foundTitle.isBlank()) return@mapNotNull null
            val titleScore = when {
                foundTitle == wantedTitle -> 100
                foundTitle.contains(wantedTitle) || wantedTitle.contains(foundTitle) -> 80
                else -> return@mapNotNull null // not this song; don't guess
            }
            val credit = (obj["artist-credit"] as? JsonArray)
                ?.mapNotNull { creditEl ->
                    val creditObj = creditEl as? JsonObject ?: return@mapNotNull null
                    creditObj.str("name")
                        ?: (creditObj["artist"] as? JsonObject)?.str("name")
                }
                ?.joinToString(" ")
                .orEmpty()
            val artistScore = when {
                credit.isBlank() -> 0
                normalize(credit).split(' ')
                    .intersect(wantedArtist.split(' ').toSet())
                    .any { it.length >= 3 } -> 30
                else -> -30
            }
            val searchScore = obj.str("score")?.toIntOrNull() ?: 0
            // Prefer the studio recording: penalise live/remix/etc.
            // disambiguation, reward a length close to the song's.
            val disambiguation = normalize(obj.str("disambiguation").orEmpty())
            val variantPenalty = if (
                listOf(
                    "live", "remix", "cover", "karaoke", "instrumental",
                    "acoustic", "demo", "rehearsal",
                ).any { it in disambiguation.split(' ') }
            ) {
                -40
            } else {
                0
            }
            val lengthMs = obj.str("length")?.toLongOrNull() ?: 0L
            val lengthScore = if (durationSec > 0 && lengthMs > 0) {
                val diffSec = kotlin.math.abs(lengthMs / 1000 - durationSec)
                when {
                    diffSec <= 3 -> 25
                    diffSec <= 10 -> 10
                    diffSec > 30 -> -25
                    else -> 0
                }
            } else {
                0
            }
            (titleScore + artistScore + searchScore / 10 +
                variantPenalty + lengthScore) to id
        }.sortedByDescending { it.first }.map { it.second }.distinct()
    }.getOrDefault(emptyList())

    private fun escapeLucene(text: String): String =
        text.replace("\\", " ").replace("\"", " ").trim()

    // ---- Result cleaning ------------------------------------------------

    private fun cleanResults(
        tracks: List<SimilarTrack>,
        title: String,
        artist: String,
    ): List<SimilarTrack> {
        val selfKey = normalize(title) + "|" + normalize(artist)
        val seen = mutableSetOf<String>()
        return tracks.filter { track ->
            if (track.title.isBlank() || track.artist.isBlank()) return@filter false
            val key = normalize(track.title) + "|" + normalize(track.artist)
            key != selfKey && seen.add(key)
        }.take(MAX_RESULTS)
    }

    // ---- Text cleaning / normalisation ----------------------------------

    private fun cleanTitle(raw: String): String {
        var text = raw
        text = text.replace(Regex("""[\[(][^\])]*[\])]""")) { match ->
            val inner = match.value.lowercase()
            val promo = listOf(
                "official", "video", "audio", "lyric", "visualizer",
                "full song", "hd", "4k", "8k", "mv", "m/v", "explicit",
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

    // ---- HTTP / JSON helpers ----------------------------------------------

    private fun getJson(url: String): JsonElement? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            return json.parseToJsonElement(body)
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}
