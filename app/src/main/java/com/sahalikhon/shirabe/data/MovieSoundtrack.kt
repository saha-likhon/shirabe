package com.sahalikhon.shirabe.data

import com.sahalikhon.shirabe.data.innertube.InnerTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * Movie soundtrack finder (feature 17): search a movie name, get
 * its soundtrack songs. Two free routes, merged:
 *  1. iTunes Search API (no key): finds the soundtrack album, then
 *     its track list via lookup — clean title/artist pairs that are
 *     matched into Shirabe like a playlist import.
 *  2. YouTube Music search for "<movie> soundtrack" via InnerTube —
 *     directly playable songs, also the fallback when iTunes has
 *     no soundtrack album (many regional films).
 * No TMDB key is bundled, so no TMDB call is made.
 */
object MovieSoundtrack {

    data class Result(
        val movie: String,
        val albumTitle: String?,
        val songs: List<Song>,
        val unmatchedTitles: List<String>,
    )

    private val http = appHttpClient(connectTimeoutSec = 10, readTimeoutSec = 20)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun search(
        innerTube: InnerTube,
        movie: String,
        onProgress: (String) -> Unit = {},
    ): Result {
        val query = movie.trim()
        require(query.isNotBlank()) { "Type a movie name first." }
        onProgress("Looking for the $query soundtrack...")
        val album = withContext(Dispatchers.IO) { itunesSoundtrack(query) }
        val matched = mutableListOf<Song>()
        val unmatched = mutableListOf<String>()
        if (album != null && album.second.isNotEmpty()) {
            onProgress(
                "Found \"${album.first}\" — matching " +
                    "${album.second.size} songs...",
            )
            val result = PlaylistImport.matchTracks(
                innerTube, album.second,
            ) { done, total, title ->
                if (title.isNotBlank()) {
                    onProgress("Matching $done of $total: $title")
                }
            }
            matched += result.matched
            unmatched += result.unmatched.map {
                if (it.artist.isBlank()) it.title
                else "${it.title} — ${it.artist}"
            }
        }
        if (matched.isEmpty()) {
            // Fallback / supplement: YouTube Music soundtrack search.
            onProgress("Searching YouTube Music for the soundtrack...")
            val yt = runCatching {
                innerTube.search("$query soundtrack").songs
            }.getOrDefault(emptyList())
            val ytAlbums = runCatching {
                innerTube.search("$query original motion picture soundtrack")
                    .songs
            }.getOrDefault(emptyList())
            matched += (yt + ytAlbums).distinctBy { it.id }.take(30)
        }
        return Result(
            movie = query,
            albumTitle = album?.first,
            songs = matched.distinctBy { it.id },
            unmatchedTitles = unmatched,
        )
    }

    /** iTunes: soundtrack album title + its tracks, or null. */
    private fun itunesSoundtrack(
        movie: String,
    ): Pair<String, List<PlaylistImport.ImportTrack>>? {
        val searchUrl = "https://itunes.apple.com/search".toHttpUrl()
            .newBuilder()
            .addQueryParameter("term", "$movie soundtrack")
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "album")
            .addQueryParameter("limit", "10")
            .build().toString()
        val root = getJson(searchUrl) ?: return null
        val results = root["results"] as? JsonArray ?: return null
        val albums = results.mapNotNull { it as? JsonObject }
        val movieNorm = PlaylistImport.normalize(movie)
        val best = albums.maxByOrNull { album ->
            val name = PlaylistImport.normalize(
                album.str("collectionName").orEmpty(),
            )
            var score = 0
            if (movieNorm.isNotBlank() && name.contains(movieNorm)) score += 50
            if ("soundtrack" in name || "motion picture" in name) score += 30
            if ("score" in name) score += 10
            score
        } ?: return null
        val collectionId = best["collectionId"]?.jsonPrimitive
            ?.contentOrNull ?: return null
        val albumTitle = best.str("collectionName") ?: "$movie soundtrack"
        val lookupUrl = "https://itunes.apple.com/lookup".toHttpUrl()
            .newBuilder()
            .addQueryParameter("id", collectionId)
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "200")
            .build().toString()
        val lookup = getJson(lookupUrl) ?: return albumTitle to emptyList()
        val tracks = (lookup["results"] as? JsonArray).orEmpty()
            .mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                if (obj.str("wrapperType") != "track") return@mapNotNull null
                val title = obj.str("trackName") ?: return@mapNotNull null
                PlaylistImport.ImportTrack(
                    title = PlaylistImport.decodeEntities(title),
                    artist = PlaylistImport.decodeEntities(
                        obj.str("artistName").orEmpty(),
                    ),
                    album = albumTitle,
                    durationSec = ((obj["trackTimeMillis"]
                        ?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        ?: 0L) / 1000L).toInt(),
                )
            }
        return albumTitle to tracks
    }

    private fun getJson(url: String): JsonObject? = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Shirabe (Android)")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null
            else response.body?.string()?.let { body ->
                runCatching { json.parseToJsonElement(body).jsonObject }
                    .getOrNull()
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}
