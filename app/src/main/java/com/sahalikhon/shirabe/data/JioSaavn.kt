package com.sahalikhon.shirabe.data

import android.util.Base64
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * JioSaavn as a fallback stream source when the YouTube/InnerTube
 * resolver fails. Two routes, tried in order:
 *
 * 1. The public saavn.sumit.co search API (plain JSON, direct
 *    downloadUrl list per song).
 * 2. JioSaavn's own web API (search.getResults), whose
 *    encrypted_media_url is DES-encrypted; decrypted locally and
 *    upgraded to the 320 kbps file.
 *
 * A wrong-song stream is worse than no stream, so matching is strict:
 * the title must plausibly match, a known duration must agree within
 * [MAX_DURATION_DIFF_SEC] seconds, variant markers (remix, live,
 * cover, ...) must agree, and a clearly different artist rejects the
 * candidate. Anything failing returns null so the caller can move on.
 * Never throws, except coroutine cancellation which rethrows.
 */
object JioSaavn {

    private const val MAX_DURATION_DIFF_SEC = 6
    private const val MIN_MATCH_SCORE = 100

    // The direct jiosaavn.com API only answers browser-looking clients.
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    /** One search hit from either route, normalised for matching. */
    private data class Candidate(
        val title: String,
        val artist: String,
        val durationSec: Int, // 0 = unknown
        val streamUrl: String,
    )

    /**
     * Direct audio URL for [song] from JioSaavn, or null when no
     * plausible match exists on either route.
     */
    suspend fun streamUrl(song: Song): String? {
        val title = cleanTitle(song.title)
        if (title.isBlank()) return null
        val artist = cleanArtist(song.artist)
        return try {
            withContext(Dispatchers.IO) {
                // Probe candidates best-first: a URL that does not
                // answer with audio content is not a stream.
                val ranked = rankedMatches(
                    searchPrimary(title, artist), song, title, artist,
                ) + rankedMatches(
                    searchDirect(title, artist), song, title, artist,
                )
                ranked.firstOrNull { probeAudioUrl(it) }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    // ---- Route 1: saavn.sumit.co ------------------------------------

    private fun searchPrimary(title: String, artist: String): List<Candidate> = runCatching {
        val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        val url = "https://saavn.sumit.co/api/search/songs".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("limit", "10")
            .build()
        val root = getJson(url.toString(), BROWSER_USER_AGENT) ?: return@runCatching emptyList()
        val results = (root["data"] as? JsonObject)?.get("results") as? JsonArray
            ?: return@runCatching emptyList()
        results.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.str("name")?.let(::decodeEntities) ?: return@mapNotNull null
            val stream = pickDownloadUrl(obj["downloadUrl"] as? JsonArray)
                ?: return@mapNotNull null
            Candidate(
                title = name,
                artist = primaryArtistNames(obj)
                    .ifBlank { obj.str("subtitle")?.let(::decodeEntities).orEmpty() },
                durationSec = obj.intValue("duration"),
                streamUrl = stream,
            )
        }
    }.getOrDefault(emptyList())

    private fun primaryArtistNames(songObj: JsonObject): String {
        val primary = (songObj["artists"] as? JsonObject)?.get("primary") as? JsonArray
            ?: return ""
        return primary.mapNotNull { (it as? JsonObject)?.str("name") }
            .joinToString(", ") { decodeEntities(it) }
    }

    /** Prefer 320 kbps, then 160, then whatever is highest. */
    private fun pickDownloadUrl(downloads: JsonArray?): String? {
        if (downloads.isNullOrEmpty()) return null
        val options = downloads.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val url = obj.str("url")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val quality = obj.str("quality")
                ?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
            quality to url
        }
        if (options.isEmpty()) return null
        val picked = options.firstOrNull { it.first == 320 }
            ?: options.firstOrNull { it.first == 160 }
            ?: options.maxByOrNull { it.first }
        return picked?.second?.let(::httpsUrl)
    }

    // ---- Route 2: jiosaavn.com web API -------------------------------

    private fun searchDirect(title: String, artist: String): List<Candidate> = runCatching {
        val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        val url = "https://www.jiosaavn.com/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("__call", "search.getResults")
            .addQueryParameter("_format", "json")
            .addQueryParameter("_marker", "0")
            .addQueryParameter("api_version", "4")
            .addQueryParameter("ctx", "web6dot0")
            .addQueryParameter("q", query)
            .addQueryParameter("p", "1")
            .addQueryParameter("n", "10")
            .build()
        val root = getJson(url.toString(), BROWSER_USER_AGENT) ?: return@runCatching emptyList()
        val results = root["results"] as? JsonArray ?: return@runCatching emptyList()
        results.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.str("title")?.let(::decodeEntities) ?: return@mapNotNull null
            val moreInfo = obj["more_info"] as? JsonObject
            val encrypted = moreInfo?.str("encrypted_media_url")
                ?: return@mapNotNull null
            val stream = decryptMediaUrl(encrypted) ?: return@mapNotNull null
            Candidate(
                title = name,
                artist = directArtistNames(obj, moreInfo),
                durationSec = moreInfo.intValue("duration"),
                streamUrl = stream,
            )
        }
    }.getOrDefault(emptyList())

    /**
     * The web API has moved the artist around over the years; check
     * every field it has used, in rough order of reliability.
     */
    private fun directArtistNames(result: JsonObject, moreInfo: JsonObject?): String {
        moreInfo?.str("primary_artists")?.takeIf { it.isNotBlank() }
            ?.let { return decodeEntities(it) }
        val artistMap = moreInfo?.get("artistMap") as? JsonObject
        val primary = artistMap?.get("primary_artists") as? JsonArray
        if (!primary.isNullOrEmpty()) {
            val names = primary.mapNotNull { (it as? JsonObject)?.str("name") }
            if (names.isNotEmpty()) return names.joinToString(", ") { decodeEntities(it) }
        }
        moreInfo?.str("singers")?.takeIf { it.isNotBlank() }
            ?.let { return decodeEntities(it) }
        // Subtitle is usually "Artist - Album"; the artist half is
        // enough for an overlap check.
        return result.str("subtitle")?.let(::decodeEntities)
            ?.substringBefore(" - ")?.trim().orEmpty()
    }

    /**
     * encrypted_media_url is DES/ECB/PKCS5Padding with the long-known
     * web-player key. The decrypted URL points at the 96 kbps file;
     * the same path with _320 is the full-quality file.
     */
    private fun decryptMediaUrl(encrypted: String): String? = runCatching {
        val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES"),
        )
        val decrypted = String(
            cipher.doFinal(Base64.decode(encrypted, Base64.DEFAULT)),
            Charsets.UTF_8,
        ).trim()
        if (!decrypted.startsWith("http")) return@runCatching null
        httpsUrl(decrypted.replace(Regex("""_\d+\.mp4(?=\?|${'$'})"""), "_320.mp4"))
    }.getOrNull()

    // ---- Matching -----------------------------------------------------

    private fun rankedMatches(
        candidates: List<Candidate>,
        song: Song,
        cleanTitle: String,
        cleanArtist: String,
    ): List<String> = candidates
        .mapNotNull { candidate ->
            matchScore(candidate, song, cleanTitle, cleanArtist)
                ?.let { score -> score to candidate }
        }
        .filter { it.first >= MIN_MATCH_SCORE }
        .sortedByDescending { it.first }
        .map { it.second.streamUrl }
        .distinct()

    /** Ranged GET: must answer 200/206 with an audio content type. */
    private fun probeAudioUrl(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Range", "bytes=0-1023")
                .build()
            http.newCall(request).execute().use { response ->
                if (response.code != 200 && response.code != 206) {
                    return@use false
                }
                val type = response.header("Content-Type")
                    ?.substringBefore(';')?.trim()?.lowercase()
                    .orEmpty()
                type.startsWith("audio/") || type == "application/octet-stream" ||
                    type == "video/mp4" || type == "application/mp4"
            }
        }.getOrDefault(false)
    }

    /** Null = reject outright; otherwise higher is a better match. */
    private fun matchScore(
        candidate: Candidate,
        song: Song,
        cleanTitle: String,
        cleanArtist: String,
    ): Int? {
        val wantedTitle = normalize(cleanTitle)
        val foundTitle = normalize(cleanTitle(candidate.title))
        if (wantedTitle.isBlank() || foundTitle.isBlank()) return null

        // A remix/live/cover is a different recording: the variant
        // markers on both sides must agree.
        if (variantMarkers(wantedTitle) != variantMarkers(foundTitle)) return null

        val titleScore = when {
            wantedTitle == foundTitle -> 100
            foundTitle.contains(wantedTitle) || wantedTitle.contains(foundTitle) -> 85
            else -> {
                val wanted = wantedTitle.split(' ').filter { it.isNotBlank() }.toSet()
                val found = foundTitle.split(' ').filter { it.isNotBlank() }.toSet()
                if (wanted.isEmpty() || found.isEmpty()) return null
                val shared = wanted.intersect(found).size
                val containment = shared.toDouble() / wanted.size
                val jaccard = shared.toDouble() / wanted.union(found).size
                // Title similarity is mandatory: nearly every wanted
                // word must be present, and the titles must broadly
                // be the same set of words.
                if (containment < 0.8 || jaccard < 0.6) return null
                (60 + 30 * jaccard).toInt()
            }
        }

        var score = titleScore

        // Strict: when the wanted duration is known, the candidate
        // must report a duration and agree closely. An unknown or
        // disagreeing duration is a different cut until proven else.
        if (song.durationSec > 0) {
            if (candidate.durationSec <= 0) return null
            val diff = kotlin.math.abs(song.durationSec - candidate.durationSec)
            if (diff > MAX_DURATION_DIFF_SEC) return null
            score += (MAX_DURATION_DIFF_SEC - diff).coerceAtLeast(0)
        }

        // Strict artist: both known and no overlap = someone else's
        // song with the same title. Reject outright, never score down.
        val wantedArtist = artistTokens(cleanArtist)
        val foundArtist = artistTokens(cleanArtist(candidate.artist))
        val artistOverlaps = wantedArtist.isNotEmpty() &&
            foundArtist.isNotEmpty() &&
            wantedArtist.intersect(foundArtist).isNotEmpty()
        if (wantedArtist.isNotEmpty() && foundArtist.isNotEmpty() &&
            !artistOverlaps
        ) {
            return null
        }
        if (artistOverlaps) score += 30

        // A non-exact title needs both confirmations (artist overlap
        // and a verified duration) before it can be trusted.
        if (wantedTitle != foundTitle &&
            !(artistOverlaps && song.durationSec > 0)
        ) {
            return null
        }

        return score
    }

    private val VARIANT_MARKERS = setOf(
        "remix", "live", "cover", "karaoke", "instrumental", "acoustic",
        "unplugged", "slowed", "reverb", "sped", "nightcore", "lofi",
        "mashup", "reprise",
    )

    private fun variantMarkers(normalizedTitle: String): Set<String> =
        normalizedTitle.split(' ').filter { it in VARIANT_MARKERS }.toSet()

    private fun artistTokens(artist: String): Set<String> {
        val normalized = normalize(artist)
        if (normalized.isBlank() || normalized in setOf("unknown", "unknown artist", "various artists")) {
            return emptySet()
        }
        // Short tokens ("a", "dj" is kept at 2) carry little signal;
        // keep names of 3+ letters so one shared name confirms.
        return normalized.split(' ').filter { it.length >= 3 }.toSet()
    }

    // ---- Text cleaning / normalisation --------------------------------

    /** Strip "(Official Video)", "[Lyrics]", "feat. X", "- Topic" noise. */
    private fun cleanTitle(raw: String): String {
        var text = decodeEntities(raw)
        // Bracketed promo tags only; "(Remix)"/"(Live)" stay, they
        // identify the recording.
        text = text.replace(Regex("""[\[(][^\])]*[\])]""")) { match ->
            val inner = match.value.lowercase()
            val promo = listOf(
                "official", "video", "audio", "lyric", "visualizer",
                "full song", "hd", "4k", "8k", "mv", "m/v", "explicit",
                "clean version", "topic",
            ).any { inner.contains(it) }
            if (promo) " " else match.value
        }
        text = text.replace(
            Regex("""(?i)\b(feat\.?|ft\.?|featuring)\b.*$"""),
            "",
        )
        text = text.replace(
            Regex("""(?i)\s*[-|]\s*(official|lyrics?|audio|video|visualizer).*$"""),
            "",
        )
        return text.replace(Regex("""\s+"""), " ").trim(' ', '-', '|')
            .ifBlank { decodeEntities(raw).trim() }
    }

    private fun cleanArtist(raw: String): String {
        var text = decodeEntities(raw)
        text = text.replace(Regex("""(?i)\s*-\s*topic\s*$"""), "")
        text = text.replace(Regex("""(?i)vevo\s*$"""), "")
        text = text.replace(Regex("""(?i)\b(feat\.?|ft\.?|featuring)\b.*$"""), "")
        return text.replace(Regex("""\s+"""), " ").trim(' ', '-', '|', ',')
    }

    /** Lowercase, accent-free, punctuation-free form for comparison. */
    private fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(decodeEntities(raw), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""[\u0300-\u036f]+"""), "") // Latin accents only; Bengali signs stay
            .lowercase()
            .replace("&", " and ")
            .replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun decodeEntities(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    private fun httpsUrl(url: String): String =
        if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

    // ---- HTTP / JSON helpers ------------------------------------------

    private fun getJson(url: String, userAgent: String): JsonObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            return json.parseToJsonElement(body) as? JsonObject
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /**
     * Duration fields arrive as numbers on one route, strings on the
     * other, both in seconds; a millisecond value (should a route
     * ever switch) is folded back to seconds instead of rejecting
     * every candidate on duration.
     */
    private fun JsonObject?.intValue(key: String): Int {
        val value = this?.str(key)?.toDoubleOrNull()?.toInt()?.coerceAtLeast(0) ?: 0
        return if (value > 10_000) value / 1_000 else value
    }
}
