package com.sahalikhon.shirabe.data

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * SponsorBlock (sponsor.ajay.app) skip segments for a YouTube video:
 * sponsor reads, intros/outros, self-promo and off-topic music parts
 * that playback can jump over automatically.
 *
 * Best-effort only: any network/parse failure yields an empty list,
 * never an exception (except coroutine cancellation, which rethrows).
 */
object SponsorBlock {

    data class Segment(
        val startSec: Double,
        val endSec: Double,
        val category: String,
    )

    private val USER_AGENT =
        "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME} " +
            "(https://github.com/saha-likhon/shirabe)"
    private const val MAX_CACHED_VIDEOS = 100

    // Categories worth skipping in a music player. "music_offtopic" is
    // the non-music part of a music video; pure "interaction"/"preview"
    // etc. are deliberately left alone.
    private val CATEGORIES = setOf(
        "sponsor", "intro", "outro", "selfpromo", "music_offtopic",
    )
    private val CATEGORIES_JSON =
        """["sponsor","intro","outro","selfpromo","music_offtopic"]"""

    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    // Access-ordered LRU, capped so a long session cannot grow it
    // without bound. Guarded by synchronized(cache) on every touch
    // (access-order get() mutates the map, so reads need the lock too).
    private val cache = object : LinkedHashMap<String, List<Segment>>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, List<Segment>>,
        ): Boolean = size > MAX_CACHED_VIDEOS
    }

    /**
     * Skip segments for [videoId], sorted by start time. Empty when the
     * video has none (API 404), the id is blank/local, or anything fails.
     * Successful answers (including "no segments") are cached in memory;
     * failures are not, so a later play can retry.
     */
    suspend fun segments(videoId: String): List<Segment> {
        val id = videoId.trim()
        if (id.isEmpty() || id.startsWith(Song.LOCAL_ID_PREFIX)) return emptyList()
        synchronized(cache) { cache[id] }?.let { return it }
        val fetched = try {
            withContext(Dispatchers.IO) { fetch(id) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        synchronized(cache) { cache[id] = fetched }
        return fetched
    }

    /** Null on failure (not cached); empty list on 404 / no segments. */
    private fun fetch(videoId: String): List<Segment>? {
        val url = "https://sponsor.ajay.app/api/skipSegments".toHttpUrl().newBuilder()
            .addQueryParameter("videoID", videoId)
            .addQueryParameter("categories", CATEGORIES_JSON)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code == 404) return emptyList()
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val array = json.parseToJsonElement(body) as? JsonArray ?: return null
            return array.mapNotNull { element -> parseSegment(element as? JsonObject) }
                .sortedBy { it.startSec }
        }
    }

    private fun parseSegment(obj: JsonObject?): Segment? {
        if (obj == null) return null
        // Only hard skips; "mute"/"poi"/"chapter" style actions are not
        // segments playback should jump over.
        val actionType = (obj["actionType"] as? JsonPrimitive)?.contentOrNull
        if (actionType != "skip") return null
        val range = obj["segment"] as? JsonArray ?: return null
        if (range.size < 2) return null
        val start = (range[0] as? JsonPrimitive)?.doubleOrNull ?: return null
        val end = (range[1] as? JsonPrimitive)?.doubleOrNull ?: return null
        if (!start.isFinite() || !end.isFinite() || start < 0.0 || end <= start) return null
        // Whitelist on our side too: never skip a category we did
        // not ask for, whatever the API returns.
        val category = (obj["category"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it in CATEGORIES } ?: return null
        return Segment(startSec = start, endSec = end, category = category)
    }
}
