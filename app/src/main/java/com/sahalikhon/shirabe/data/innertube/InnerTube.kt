package com.sahalikhon.shirabe.data.innertube

import com.sahalikhon.shirabe.data.DohDns

import com.sahalikhon.shirabe.data.AlbumItem
import com.sahalikhon.shirabe.data.AlbumPage
import com.sahalikhon.shirabe.data.ArtistItem
import com.sahalikhon.shirabe.data.ArtistPage
import com.sahalikhon.shirabe.data.SearchResults
import com.sahalikhon.shirabe.data.Shelf
import com.sahalikhon.shirabe.data.Song
import android.content.Context
import android.util.Log
import com.sahalikhon.shirabe.data.StreamInfo
import com.sahalikhon.shirabe.data.httpsOnlyUrl
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Shirabe's own InnerTube client for YouTube Music, written from scratch.
 *
 * Talks to the same public InnerTube endpoints the YouTube Music web/app
 * clients use (search, browse, next, player). Parsing is defensive tree
 * walking over JsonElement, so unexpected renderer shapes degrade to empty
 * results instead of crashes. Works signed-out; when the user signs in,
 * their cookies (kept only on-device) are attached so likes can sync.
 *
 * Player chain ported from Hibiki (github.com/paradox1905006/Hibiki,
 * GPL-3.0, credited in README; protocol/client values adapted, not copied
 * wholesale): VISIONOS first (guest, fresh visitorData from
 * music.youtube.com, no signatureTimestamp, no login), then ANDROID,
 * then WEB_REMIX with a real signatureTimestamp as last resort. Each
 * client sends its own User-Agent on the player request AND on the
 * stream request (see StreamInfo.userAgent). Every attempt's failure
 * reason is kept and surfaced, never a bare "could not resolve".
 */
/** Why stream resolution failed, so the UI can say something useful. */
enum class StreamError { NETWORK, UNPLAYABLE, CIPHERED_ONLY, NO_FORMAT }

/** Transport/HTTP failure, distinct from a successful-but-empty
 *  response: the UI must say "you're offline", not "no results". */
class OfflineException(message: String = "Network unavailable") :
    Exception(message)

/** Safe string read: any non-primitive shape yields null, never throws. */
private fun JsonElement?.str(): String? =
    (this as? JsonPrimitive)?.contentOrNull

/** Typed stream-resolution result (success carries the playable stream). */
sealed interface StreamResult {
    data class Success(val info: StreamInfo) : StreamResult
    /** [detail] = per-client reasons, e.g. "VISIONOS: LOGIN_REQUIRED; ANDROID: HTTP 400". */
    data class Failure(val error: StreamError, val detail: String = "") : StreamResult
}

class InnerTube(
    private val cookieProvider: suspend () -> String = { "" },
    private val context: Context? = null,
    private val visitorDataLoad: suspend () -> String = { "" },
    private val visitorDataSave: suspend (String) -> Unit = {},
) {

    private val http = OkHttpClient.Builder().dns(DohDns).build()
    private val solver: JsChallengeSolver? by lazy {
        context?.let { JsChallengeSolver(it.applicationContext, http) }
    }
    private val json = Json { ignoreUnknownKeys = true }

    // ------------------------------------------------------------------ API

    /**
     * Home shelves. Signed-out root cause (Hibiki, live-probed): the
     * first FEmusic_home page is mostly playlist/album/mix CARDS
     * (musicTwoRowItemRenderer with a browseEndpoint, no watchEndpoint)
     * plus two-row songs — a parser that only keeps list-item songs and
     * album/artist cards parses a healthy HTTP 200 to zero shelves.
     * So: keep every card kind, follow one section continuation when
     * empty, and if still no songs, append the Top songs feed
     * (FEmusic_charts returns tracks signed-out). visitorData is
     * bootstrapped from responseContext / homepage (see postDetailed).
     */
    /** Region for InnerTube: the device country (BD for Saha's
     *  phone), so trending/charts are local, not US. Language
     *  stays English (the app UI is English-only). */
    private fun regionGl(): String =
        com.sahalikhon.shirabe.data.Region.current()

    /**
     * Home shelves: the server feed (its "Year end bangers" shelf
     * is kept first-class), then personalised shelves from the
     * user's recent/liked artists, then curated popular shelves
     * (Bangladeshi Band, Hindi Hits, Bengali Songs, Bollywood,
     * English Trending) built from InnerTube search so every
     * shelf has real songs + albums/playlists. Deduped across
     * shelves by videoId and title+artist, obvious lyric-video /
     * status / ringtone junk filtered, items rotated with a
     * date seed so Home feels fresh each day. Offline: server
     * failure still throws so the cached shelves stay on screen;
     * curated shelves are best-effort and never fail Home.
     */
    suspend fun home(
        seedArtists: List<String> = emptyList(),
        seedSongs: List<String> = emptyList(),
    ): List<Shelf> {
        if (cachedVisitorData.isBlank()) refreshVisitorData()
        val (homeShelves, homeFailed) = browseShelves("FEmusic_home")
        val shelves = homeShelves.toMutableList()
        if (shelves.sumOf { it.songs.size } == 0) {
            val (charts, chartsFailed) = browseShelves("FEmusic_charts")
            if (homeFailed && chartsFailed) throw OfflineException()
            val known = shelves.map { it.title }.toSet()
            shelves.addAll(charts.filter { it.title !in known })
        }
        val extra = runCatching {
            curatedShelves(seedArtists, seedSongs)
        }.getOrDefault(emptyList())
        if (extra.isNotEmpty()) {
            // Keep "Year end bangers" where the server put it and
            // insert personalised + curated shelves right after
            // it; without it, after the first shelf.
            val yearEnd = shelves.indexOfFirst {
                it.title.contains("year end", ignoreCase = true) ||
                    it.title.contains("bangers", ignoreCase = true)
            }
            val insertAt = when {
                yearEnd >= 0 -> yearEnd + 1
                shelves.isNotEmpty() -> 1
                else -> 0
            }
            shelves.addAll(insertAt, extra)
        }
        val cleaned = dedupeShelves(shelves)
        Log.i(
            TAG,
            "home: ${cleaned.size} shelves, " +
                "${cleaned.sumOf { it.songs.size }} songs, " +
                "${cleaned.sumOf { it.albums.size }} cards",
        )
        return cleaned
    }

    /** Personalised + curated shelves via parallel search. */
    private suspend fun curatedShelves(
        seedArtists: List<String>,
        seedSongs: List<String>,
    ): List<Shelf> = coroutineScope {
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val queries = mutableListOf<Pair<String, String>>()
        // (b) Based on recent/liked listening.
        seedArtists.filter { it.isNotBlank() }.distinct()
            .take(2).forEach { artist ->
                queries.add("Because you listen to $artist" to "$artist songs")
            }
        seedSongs.filter { it.isNotBlank() }.distinct()
            .take(1).forEach { song ->
                queries.add("More like $song" to "$song similar songs")
            }
        // (c) Curated popular mixes for the detected region
        // (BD: Bangladeshi Band/Hindi/Bengali/Bollywood/English;
        // other regions: local popular + English trending).
        // Unfiltered search returns songs + albums + playlists
        // in one request per shelf.
        queries.addAll(
            com.sahalikhon.shirabe.data.Region
                .curatedQueries(regionGl(), year),
        )
        val daySeed = Calendar.getInstance().let {
            it.get(Calendar.YEAR) * 1000L + it.get(Calendar.DAY_OF_YEAR)
        }
        queries.map { (title, query) ->
            async {
                val (results, failed) = searchFiltered(query, null)
                if (failed) return@async null
                val (songs, albums, artists) = results
                val cleanSongs = songs.filterNot { isJunkTrack(it) }
                    .ifEmpty { songs }
                if (cleanSongs.isEmpty() && albums.isEmpty()) {
                    return@async null
                }
                // Fresh rotation: same shelf, different order
                // each day (date-seeded, stable within the day).
                val random = Random(daySeed + title.hashCode())
                Shelf(
                    title = title,
                    songs = cleanSongs.shuffled(random).take(12),
                    albums = albums.shuffled(random).take(10),
                    artists = artists.take(8),
                )
            }
        }.mapNotNull { it.await() }
    }

    /** Lyric-video / status / ringtone style junk, not real tracks. */
    private fun isJunkTrack(song: Song): Boolean {
        val title = song.title.lowercase(Locale.US)
        return listOf(
            "lyric video", "lyrics video", "whatsapp status",
            "ringtone", "karaoke", "8d audio", "slowed + reverb",
            "slowed and reverb", "nightcore", "status video",
            "full screen status", "lyrical video",
        ).any { it in title }
    }

    /** Cross-shelf dedupe by videoId and normalised title+artist;
     *  a song already shown above never repeats below. */
    private fun dedupeShelves(shelves: List<Shelf>): List<Shelf> {
        val seenIds = mutableSetOf<String>()
        val seenKeys = mutableSetOf<String>()
        val seenAlbums = mutableSetOf<String>()
        return shelves.mapNotNull { shelf ->
            val songs = shelf.songs.filter { song ->
                val key = (song.title.lowercase(Locale.US).trim() +
                    "|" + song.artist.lowercase(Locale.US).trim())
                if (song.id in seenIds || key in seenKeys) {
                    false
                } else {
                    seenIds.add(song.id); seenKeys.add(key); true
                }
            }
            val albums = shelf.albums.filter { seenAlbums.add(it.id) }
            if (songs.isEmpty() && albums.isEmpty() &&
                shelf.artists.isEmpty()
            ) {
                null
            } else {
                shelf.copy(songs = songs, albums = albums)
            }
        }
    }

    /** Shelves + whether the request itself failed (offline/HTTP). */
    private suspend fun browseShelves(
        browseId: String,
    ): Pair<List<Shelf>, Boolean> {
        val root = post("browse", buildJsonObject { put("browseId", browseId) })
            ?: return emptyList<Shelf>() to true
        var shelves = parseShelves(root)
        if (shelves.isEmpty()) {
            // One continuation page, bounded (signed-out continuation is
            // often a dead end; never loop).
            val section = findFirst(root, "sectionListRenderer")
            val continuations = section?.get("continuations") as? JsonArray
            val firstContinuation = continuations?.firstOrNull() as? JsonObject
            val nextData = firstContinuation?.get("nextContinuationData") as? JsonObject
            val token = nextData?.get("continuation").str()
            if (!token.isNullOrBlank()) {
                post("browse", buildJsonObject { put("continuation", token) })
                    ?.let { shelves = parseShelves(it) }
            }
        }
        return shelves to false
    }

    private fun parseShelves(root: JsonObject): List<Shelf> {
        val shelves = mutableListOf<Shelf>()
        walk(root) { obj ->
            val shelf = obj["musicCarouselShelfRenderer"] as? JsonObject
                ?: obj["musicImmersiveCarouselShelfRenderer"] as? JsonObject
                ?: obj["musicShelfRenderer"] as? JsonObject
                ?: obj["musicCardShelfRenderer"] as? JsonObject
                ?: return@walk
            val title = shelf["header"]?.let { runsText(findFirst(it, "title")) }
                ?: runsText(shelf["title"])
                ?: "For you"
            val songs = mutableListOf<Song>()
            val albums = mutableListOf<AlbumItem>()
            val artists = mutableListOf<ArtistItem>()
            walk(shelf) { item ->
                parseListItem(item)?.let { songs.add(it) }
                parseTwoRow(item)?.let { (album, artist, song) ->
                    album?.let { albums.add(it) }
                    artist?.let { artists.add(it) }
                    song?.let { songs.add(it) }
                }
            }
            if (songs.isNotEmpty() || albums.isNotEmpty() || artists.isNotEmpty()) {
                shelves.add(
                    Shelf(
                        title = title,
                        songs = songs.distinctBy { it.id },
                        albums = albums.distinctBy { it.id },
                        artists = artists.distinctBy { it.id },
                    ),
                )
            }
        }
        return shelves.distinctBy { it.title }
    }

    /**
     * Filtered search per tab, in parallel. Root cause of empty
     * Albums/Artists tabs: filtered album/artist results come back as
     * musicResponsiveListItemRenderer rows WITHOUT a videoId (browse
     * endpoint on the renderer), and the old parser only kept list
     * items that were songs — every album/artist row was dropped.
     * [parseListItemCard] now reads those rows. Params match Hibiki's
     * live-verified song filter; album/artist filters are the same
     * family. If a filtered tab still comes back empty, the unfiltered
     * search fills it.
     */
    suspend fun search(query: String): SearchResults {
        if (query.isBlank()) return SearchResults()
        val filtered = coroutineScope {
            val s = async { searchFiltered(query, PARAM_SONGS) }
            val a = async { searchFiltered(query, PARAM_ALBUMS) }
            val r = async { searchFiltered(query, PARAM_ARTISTS) }
            listOf(s.await(), a.await(), r.await())
        }
        val songs = filtered[0].first.first
        val albums = filtered[1].first.second
        val artists = filtered[2].first.third
        if (songs.isNotEmpty() && albums.isNotEmpty() && artists.isNotEmpty()) {
            return SearchResults(songs, albums, artists)
        }
        val (all, allFailed) = searchFiltered(query, null)
        // Every request failed: offline, not "no results".
        if (allFailed && filtered.all { it.second }) throw OfflineException()
        return SearchResults(
            songs = songs.ifEmpty { all.first },
            albums = albums.ifEmpty { all.second },
            artists = artists.ifEmpty { all.third },
        )
    }

    private suspend fun searchFiltered(
        query: String,
        params: String?,
    ): Pair<Triple<List<Song>, List<AlbumItem>, List<ArtistItem>>, Boolean> {
        val root = post(
            "search",
            buildJsonObject {
                put("query", query)
                if (params != null) put("params", params)
            },
        ) ?: return Triple(
            emptyList<Song>(), emptyList<AlbumItem>(), emptyList<ArtistItem>(),
        ) to true
        val songs = mutableListOf<Song>()
        val albums = mutableListOf<AlbumItem>()
        val artists = mutableListOf<ArtistItem>()
        walk(root) { item ->
            parseListItem(item)?.let { songs.add(it) }
            parseListItemCard(item)?.let { (album, artist) ->
                album?.let { albums.add(it) }
                artist?.let { artists.add(it) }
            }
            parseTwoRow(item)?.let { (album, artist, song) ->
                album?.let { albums.add(it) }
                artist?.let { artists.add(it) }
                song?.let { songs.add(it) }
            }
        }
        Log.i(
            TAG,
            "search params=${params?.take(12)}: ${songs.size} songs, " +
                "${albums.size} albums, ${artists.size} artists",
        )
        return Triple(
            songs.distinctBy { it.id },
            albums.distinctBy { it.id },
            artists.distinctBy { it.id },
        ) to false
    }

    suspend fun suggestions(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        val root = post(
            "music/get_search_suggestions",
            buildJsonObject { put("input", query) },
        ) ?: return emptyList()
        val out = mutableListOf<String>()
        walk(root) { obj ->
            val renderer = obj["searchSuggestionRenderer"] as? JsonObject ?: return@walk
            runsText(renderer["suggestion"])?.let { out.add(it) }
        }
        return out.distinct()
    }

    /**
     * Album / playlist / chart page. Chart cards such as "Daily
     * Top Music Videos" carry a browse [params] token: without it
     * the browse returns a header with no tracks ("No songs found
     * for this album"). So: send params when the card had them,
     * parse every track shape (list rows, two-row video cards,
     * playlist panel rows), follow one continuation, and if still
     * empty retry via the "next" playlist endpoint with the VL
     * prefix stripped.
     */
    suspend fun album(
        browseId: String,
        params: String? = null,
        fallbackTitle: String = "",
    ): AlbumPage {
        val root = post(
            "browse",
            buildJsonObject {
                put("browseId", browseId)
                if (!params.isNullOrBlank()) put("params", params)
            },
        ) ?: throw OfflineException()
        val songs = mutableListOf<Song>()
        fun collect(from: JsonObject) {
            walk(from) { item ->
                parseListItem(item)?.let { songs.add(it) }
                parseTwoRow(item)?.third?.let { songs.add(it) }
                parsePlaylistPanel(item)?.let { songs.add(it) }
            }
        }
        collect(root)
        if (songs.isEmpty()) {
            // One continuation page (chart shelves paginate).
            val token = findFirst(root, "nextContinuationData")
                ?.get("continuation").str()
            if (!token.isNullOrBlank()) {
                post(
                    "browse",
                    buildJsonObject { put("continuation", token) },
                )?.let { collect(it) }
            }
        }
        if (songs.isEmpty() &&
            (browseId.startsWith("VL") || browseId.startsWith("PL") ||
                browseId.startsWith("RD"))
        ) {
            // Playlist fallback: "next" with the bare playlist id
            // returns playlistPanelVideoRenderer tracks.
            val playlistId = browseId.removePrefix("VL")
            post(
                "next",
                buildJsonObject {
                    put("playlistId", playlistId)
                    put("isAudioOnly", true)
                },
            )?.let { collect(it) }
        }
        val header = findFirst(root, "musicDetailHeaderRenderer")
            ?: findFirst(root, "musicResponsiveHeaderRenderer")
            ?: findFirst(root, "musicPlaylistHeaderRenderer")
            ?: findFirst(root, "musicImmersiveHeaderRenderer")
        // Blank/generic header title: fall back to the tapped
        // card's playlist/chart name, else "Untitled" — never a
        // bare generic "Album" for a named chart/playlist.
        val headerTitle = header?.let { runsText(it["title"]) }
            ?.trim().orEmpty()
        val title = when {
            headerTitle.isNotBlank() && headerTitle != "Album" ->
                headerTitle
            fallbackTitle.isNotBlank() -> fallbackTitle.trim()
            headerTitle.isNotBlank() -> headerTitle
            else -> "Untitled"
        }
        val subtitle = header?.let { runsText(it["subtitle"]) } ?: ""
        val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
        val artist = parts.firstOrNull { !it.matches(Regex("\\d{4}")) && it != "Album" } ?: ""
        val year = parts.firstOrNull { it.matches(Regex("\\d{4}")) }
        val artwork = header?.let { thumbnailUrl(it) } ?: songs.firstOrNull()?.artworkUrl
        return AlbumPage(
            album = AlbumItem(browseId, title, artist, year, artwork),
            songs = songs.distinctBy { it.id }.map {
                it.copy(album = it.album ?: title, albumId = browseId, artworkUrl = it.artworkUrl ?: artwork)
            },
        )
    }

    suspend fun artist(browseId: String): ArtistPage {
        val root = post("browse", buildJsonObject { put("browseId", browseId) })
            ?: throw OfflineException()
        val header = findFirst(root, "musicImmersiveHeaderRenderer")
            ?: findFirst(root, "musicVisualHeaderRenderer")
            ?: findFirst(root, "musicDetailHeaderRenderer")
        val name = header?.let { runsText(it["title"]) } ?: "Artist"
        val artwork = header?.let { thumbnailUrl(it) }
        val songs = mutableListOf<Song>()
        val albums = mutableListOf<AlbumItem>()
        walk(root) { item ->
            parseListItem(item)?.let { songs.add(it) }
            parseTwoRow(item)?.first?.let { albums.add(it) }
        }
        return ArtistPage(
            artist = ArtistItem(browseId, name, artwork),
            topSongs = songs.distinctBy { it.id },
            albums = albums.distinctBy { it.id },
        )
    }

    /** playlistPanelVideoRenderer -> Song (chart/playlist pages). */
    private fun parsePlaylistPanel(obj: JsonObject): Song? {
        val renderer = obj["playlistPanelVideoRenderer"] as? JsonObject
            ?: return null
        val id = renderer["videoId"].str() ?: return null
        val title = runsText(renderer["title"]) ?: return null
        val byline = runsText(renderer["longBylineText"]) ?: ""
        return Song(
            id = id,
            title = title,
            artist = byline.split("•").firstOrNull()?.trim() ?: "",
            durationSec = parseDuration(runsText(renderer["lengthText"])),
            artworkUrl = thumbnailUrl(renderer),
        )
    }

    /** Related/autoplay queue for a song (InnerTube "next" endpoint). */
    suspend fun related(videoId: String): List<Song> {
        val root = post(
            "next",
            buildJsonObject {
                put("videoId", videoId)
                put("playlistId", "RDAMVM$videoId")
                put("isAudioOnly", true)
            },
        ) ?: return emptyList()
        val songs = mutableListOf<Song>()
        walk(root) { obj ->
            val renderer = obj["playlistPanelVideoRenderer"] as? JsonObject ?: return@walk
            val id = renderer["videoId"].str() ?: return@walk
            val title = runsText(renderer["title"]) ?: return@walk
            val byline = runsText(renderer["longBylineText"]) ?: ""
            songs.add(
                Song(
                    id = id,
                    title = title,
                    artist = byline.split("•").firstOrNull()?.trim() ?: "",
                    durationSec = parseDuration(runsText(renderer["lengthText"])),
                    artworkUrl = thumbnailUrl(renderer),
                ),
            )
        }
        return songs.distinctBy { it.id }
    }

    /**
     * Resolve a playable stream with cache, single-flight and failure
     * memory. Tries VISIONOS, ANDROID, then WEB_REMIX (with a real,
     * cached signatureTimestamp — a stale/hardcoded sts makes WEB_REMIX
     * return UNPLAYABLE with no formats; approach adapted from Hibiki's
     * OnlineSts, GPL-3.0, credited in README). Ciphered formats are
     * skipped — Shirabe does not descramble signatures.
     */
    suspend fun streamResult(
        videoId: String,
        video: Boolean = false,
        excludeClients: Set<String> = emptySet(),
        forceFresh: Boolean = false,
    ): StreamResult {
        val key = "$videoId|${if (video) "v" else "a"}"
        val now = System.currentTimeMillis()
        if (forceFresh) {
            streamCache.remove(key)
            failureCache.remove(key)
        }
        streamCache[key]?.let { cached ->
            if (cached.expiresAtMs > now &&
                cached.info.clientName !in excludeClients
            ) {
                return StreamResult.Success(cached.info)
            }
            streamCache.remove(key)
        }
        if (excludeClients.isEmpty()) {
            failureCache[key]?.let { (failure, until) ->
                if (until > now) return failure
                failureCache.remove(key)
            }
        }
        // Single-flight only for plain resolves; exclusion retries (after a
        // player source error) must not join a job that may use the client
        // that just failed.
        if (excludeClients.isNotEmpty()) {
            val result = withTimeoutOrNull(60_000) {
                resolveStream(videoId, video, excludeClients)
            } ?: StreamResult.Failure(StreamError.NETWORK, "resolve timed out")
            if (result is StreamResult.Success) {
                streamCache[key] = CachedStream(
                    result.info,
                    System.currentTimeMillis() + expiryMs(result.info),
                )
            }
            return result
        }
        val deferred = synchronized(inFlight) {
            inFlight[key] ?: scope.async {
                withTimeoutOrNull(60_000) { resolveStream(videoId, video) }
                    ?: StreamResult.Failure(StreamError.NETWORK, "resolve timed out")
            }
                .also { inFlight[key] = it }
        }
        return try {
            val result = deferred.await()
            when (result) {
                is StreamResult.Success -> {
                    if (streamCache.size >= MAX_CACHE_ENTRIES) {
                        streamCache.keys.firstOrNull()?.let { streamCache.remove(it) }
                    }
                    streamCache[key] = CachedStream(
                        result.info,
                        now + expiryMs(result.info),
                    )
                    failureCache.remove(key)
                }
                is StreamResult.Failure -> {
                    // Don't hammer YouTube for a song that just failed.
                    val backoff = if (result.error == StreamError.NETWORK) 15_000L else 60_000L
                    if (failureCache.size >= MAX_CACHE_ENTRIES) {
                        failureCache.keys.firstOrNull()?.let { failureCache.remove(it) }
                    }
                    failureCache[key] = result to (System.currentTimeMillis() + backoff)
                }
            }
            result
        } finally {
            synchronized(inFlight) { if (inFlight[key] === deferred) inFlight.remove(key) }
        }
    }

    /** Back-compat wrapper: playable stream or null. */
    suspend fun stream(videoId: String, video: Boolean = false): StreamInfo? =
        (streamResult(videoId, video) as? StreamResult.Success)?.info

    /** Forget a cached stream (e.g. player got 403 on an expired URL). */
    fun invalidateStream(videoId: String) {
        streamCache.remove("$videoId|a")
        streamCache.remove("$videoId|v")
        failureCache.remove("$videoId|a")
        failureCache.remove("$videoId|v")
    }

    /**
     * Hibiki player chain, sequential: VISIONOS 1.02 -> 1.04 -> Safari UA
     * -> ANDROID -> WEB_REMIX (+sts, signed-in cookie). VISIONOS/ANDROID
     * ask as guest (those clients reject a signed-in cookie); a VISIONOS
     * LOGIN_REQUIRED means stale/missing visitorData, so refresh it from
     * the homepage and retry 1.02 once. Reasons accumulate for the UI.
     */
    private suspend fun resolveStream(
        videoId: String,
        video: Boolean,
        excludeClients: Set<String> = emptySet(),
    ): StreamResult {
        val reasons = mutableListOf<String>()
        var sawNetwork = false
        var sawUnplayable = false
        var sawCiphered = false

        suspend fun attempt(
            client: Client,
            label: String = client.label,
            visitorOverride: String? = null,
        ): StreamInfo? {
            if (client.label in excludeClients) {
                reasons.add("$label: skipped (already failed in player)")
                return null
            }
            var tries = 0
            while (tries < 2) {
                tries++
                // Per-client isolation: a parse/shape crash in one
                // client must fail that client, not the whole chain.
                val outcome = try {
                    streamWithClient(videoId, video, client, visitorOverride)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    ClientOutcome.Failed(
                        StreamError.NO_FORMAT,
                        "client error: ${error.javaClass.simpleName}",
                    )
                }
                when (outcome) {
                    is ClientOutcome.Ok -> {
                        Log.i(TAG, "stream $videoId via $label")
                        return outcome.info
                    }
                    is ClientOutcome.Failed -> {
                        reasons.add("$label: ${outcome.reason}")
                        Log.w(TAG, "stream $videoId $label failed: ${outcome.reason}")
                        when (outcome.error) {
                            StreamError.NETWORK -> sawNetwork = true
                            StreamError.UNPLAYABLE -> sawUnplayable = true
                            StreamError.CIPHERED_ONLY -> sawCiphered = true
                            StreamError.NO_FORMAT -> Unit
                        }
                        // One retry only on transport failure.
                        if (outcome.error == StreamError.NETWORK && tries < 2) {
                            kotlinx.coroutines.delay(400)
                        } else {
                            return null
                        }
                    }
                }
            }
            return null
        }

        // A real, persisted visitorData is mandatory: without it the
        // guest clients answer LOGIN_REQUIRED ("confirm you're not a
        // bot") after a few requests. Bootstrap from storage, else the
        // visitor_id endpoint (see refreshVisitorData).
        if (cachedVisitorData.isBlank()) refreshVisitorData()
        // Signed in: cookie clients first — they are exempt from the
        // guest bot check that blocks VISIONOS etc. on some networks.
        val signedIn = runCatching { cookieProvider() }.getOrDefault("")
            .contains("SAPISID")
        if (signedIn) {
            attempt(CLIENT_WEB_REMIX)?.let { return StreamResult.Success(it) }
            attempt(CLIENT_TV_SAMSUNG)?.let { return StreamResult.Success(it) }
        }
        // Metrolist/InnerTubeX's primary signed-out profile.
        attempt(CLIENT_VISIONOS_01)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_VISIONOS)?.let { return StreamResult.Success(it) }
        // Rotate the visitor ONLY on a bot-check refusal. Other
        // failures (unplayable, ciphered, network) say nothing about
        // the visitor, and rotating then just burns a good one.
        if (reasons.any { it.contains("LOGIN_REQUIRED") }) {
            // Visitor-cohort refusal: about one visitor in four is
            // refused by a tokenless client. Rotate through fresh
            // sw.js_data visitors (up to 3); keep an accepted one.
            for (candidate in freshVisitorCandidates()) {
                val info = attempt(
                    CLIENT_VISIONOS_01,
                    "VISIONOS_0_1(new visitor)",
                    visitorOverride = candidate,
                )
                if (info != null) {
                    cachedVisitorData = candidate
                    runCatching { visitorDataSave(candidate) }
                    return StreamResult.Success(info)
                }
            }
            val fresh = refreshVisitorData(force = true, persist = false)
            if (fresh.isNotBlank() && fresh != cachedVisitorData) {
                attempt(
                    CLIENT_VISIONOS, "VISIONOS(retry)", visitorOverride = fresh,
                )?.let {
                    // Only an accepted visitor replaces the stored one.
                    cachedVisitorData = fresh
                    runCatching { visitorDataSave(fresh) }
                    return StreamResult.Success(it)
                }
            }
        }
        attempt(CLIENT_IOS_PRODUCER)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_VISIONOS_104)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_VISIONOS_OLD_UA)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_ANDROID_VR)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_IOS)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_ANDROID)?.let { return StreamResult.Success(it) }
        // WEB (Safari UA) returns an HLS manifest ExoPlayer can play
        // even when adaptive formats are SABR-only.
        attempt(CLIENT_WEB_SAFARI)?.let { return StreamResult.Success(it) }
        // Ciphered-format clients last: decipher via the EJS solver,
        // then probe (a deciphered URL can still 403 without PO token).
        if (!signedIn) {
            attempt(CLIENT_TV_SAMSUNG)?.let { return StreamResult.Success(it) }
            attempt(CLIENT_WEB_REMIX)?.let { return StreamResult.Success(it) }
        }
        // Last resort: progressive itag 18 muxed (low quality, but
        // tokenless and direct when everything else is refused).
        attempt(CLIENT_IOS_PRODUCER_010)?.let { return StreamResult.Success(it) }

        return StreamResult.Failure(
            when {
                sawCiphered -> StreamError.CIPHERED_ONLY
                sawUnplayable -> StreamError.UNPLAYABLE
                sawNetwork -> StreamError.NETWORK
                else -> StreamError.NO_FORMAT
            },
            reasons.joinToString("; "),
        )
    }

    private sealed interface ClientOutcome {
        data class Ok(val info: StreamInfo) : ClientOutcome
        data class Failed(val error: StreamError, val reason: String) : ClientOutcome
    }

    private data class CachedStream(val info: StreamInfo, val expiresAtMs: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val streamCache = ConcurrentHashMap<String, CachedStream>()
    private val failureCache = ConcurrentHashMap<String, Pair<StreamResult.Failure, Long>>()
    private val inFlight = mutableMapOf<String, Deferred<StreamResult>>()

    /**
     * How long a resolved stream may be cached. HLS manifests carry
     * short-lived segment URLs, so they get a short TTL whatever the
     * manifest URL claims. Direct URLs carry an `expire` epoch (query
     * or path); an already-expired URL is never cached (0), and the
     * safety margin keeps a cached URL from dying mid-song.
     */
    private fun expiryMs(info: StreamInfo): Long {
        val url = info.url
        if (url.contains(".m3u8") || url.contains("manifest/hls") ||
            info.mimeType?.contains("mpegURL") == true
        ) {
            return 5 * 60 * 1000L
        }
        val expireSec = Regex("[?&]expire=(\\d+)").find(url)
            ?.groupValues?.get(1)?.toLongOrNull()
            ?: Regex("/expire/(\\d+)").find(url)
                ?.groupValues?.get(1)?.toLongOrNull()
        if (expireSec != null) {
            val until = expireSec * 1000 - System.currentTimeMillis() - 120_000
            return if (until > 0) until.coerceAtMost(30 * 60 * 1000L) else 0L
        }
        return 15 * 60 * 1000L
    }

    @Volatile private var cachedVisitorData: String = ""

    /**
     * Fresh visitorData from the music.youtube.com homepage (Hibiki:
     * VISIONOS answers LOGIN_REQUIRED "confirm you're not a bot" without
     * a real one). Cached in memory; also refreshed from every
     * responseContext. Never throws; "" on failure.
     */
    /**
     * Fresh anonymous visitor candidates from sw.js_data (the
     * InnerTubeX tokenless-visitor source). Each call mints a new
     * visitor; collect up to 3 distinct ones.
     */
    private suspend fun freshVisitorCandidates(): List<String> =
        withContext(Dispatchers.IO) {
            val out = mutableListOf<String>()
            repeat(3) {
                runCatching {
                    val client = http.newBuilder()
                        .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                        .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                        .build()
                    val text = client.newCall(
                        Request.Builder()
                            .url("https://www.youtube.com/sw.js_data")
                            .header(
                                "User-Agent",
                                "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) " +
                                    "Gecko/20100101 Firefox/140.0",
                            )
                            .header("Accept", "application/json,text/plain,*/*")
                            .header("Connection", "close")
                            .build(),
                    ).execute().use { response ->
                        if (!response.isSuccessful) null else response.body?.string()
                    } ?: return@runCatching
                    val jsonText = text.substringAfter("\n", text)
                    val root = json.parseToJsonElement(jsonText) as? JsonArray
                    val vd = (((((root?.getOrNull(0) as? JsonArray)
                        ?.getOrNull(2) as? JsonArray)
                        ?.getOrNull(0) as? JsonArray)
                        ?.getOrNull(0) as? JsonArray)
                        ?.getOrNull(13)?.str())
                    if (!vd.isNullOrBlank() && vd !in out && vd != cachedVisitorData) {
                        out.add(java.net.URLDecoder.decode(vd, "UTF-8"))
                    }
                }
            }
            out
        }

    private suspend fun refreshVisitorData(
        force: Boolean = false,
        persist: Boolean = true,
    ): String {
        if (!force && cachedVisitorData.isNotBlank()) return cachedVisitorData
        if (!force) {
            // Reuse one persisted visitorData across launches; rotating
            // fresh IDs is counterproductive (bot check / 403s).
            val stored = runCatching { visitorDataLoad() }.getOrDefault("")
            if (stored.isNotBlank()) {
                cachedVisitorData = stored
                return stored
            }
        }
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                val client = http.newBuilder()
                    .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                // Preferred: the visitor_id endpoint (server-issued ID,
                // no HTML scraping). Fall back to the homepage scrape.
                val body = buildJsonObject {
                    putJsonObject("context") {
                        putJsonObject("client") {
                            put("clientName", "WEB")
                            put("clientVersion", CLIENT_WEB_SAFARI.version)
                            put("hl", "en")
                            put("gl", regionGl())
                        }
                    }
                }
                val fromEndpoint = client.newCall(
                    Request.Builder()
                        .url("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
                        .header("Content-Type", "application/json")
                        .header("User-Agent", CLIENT_WEB_SAFARI.userAgent)
                        .post(body.toString().toRequestBody(JSON_MEDIA))
                        .build(),
                ).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                }?.let { text ->
                    ((json.parseToJsonElement(text) as? JsonObject)
                        ?.get("responseContext") as? JsonObject)
                        ?.get("visitorData").str()
                }
                val vd = fromEndpoint?.takeIf { it.isNotBlank() } ?: run {
                    val html = client.newCall(
                        Request.Builder().url("https://music.youtube.com/")
                            .header("User-Agent", CLIENT_WEB_REMIX.userAgent).build(),
                    ).execute().use { response ->
                        if (!response.isSuccessful) null else response.body?.string()
                    } ?: return@runCatching ""
                    Regex(""""visitorData":"([^"]+)"""").find(html)
                        ?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: ""
                }
                java.net.URLDecoder.decode(vd, "UTF-8")
            }.getOrDefault("")
        }
        if (fresh.isNotBlank() && persist) {
            cachedVisitorData = fresh
            runCatching { visitorDataSave(fresh) }
        }
        return if (persist) cachedVisitorData else fresh
    }

    @Volatile private var cachedPlayerJsUrl: String = ""
    @Volatile private var cachedSts: Int = 0
    @Volatile private var cachedStsAtMs: Long = 0

    /**
     * Current player signatureTimestamp, fetched from the music.youtube.com
     * home page's base.js and cached 24 h (adapted from Hibiki OnlineSts).
     */
    private suspend fun signatureTimestamp(): Int {
        val now = System.currentTimeMillis()
        if (cachedSts > 0 && now - cachedStsAtMs < 24 * 60 * 60 * 1000L) return cachedSts
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val home = http.newCall(
                    Request.Builder().url("https://music.youtube.com/")
                        .header("User-Agent", CLIENT_WEB_REMIX.userAgent).build(),
                ).execute().use { it.body?.string() } ?: return@runCatching 0
                val jsPath = Regex("""/s/player/[A-Za-z0-9_-]+/[^"']*base\.js""")
                    .find(home)?.value ?: return@runCatching 0
                cachedPlayerJsUrl = "https://music.youtube.com$jsPath"
                val js = http.newCall(
                    Request.Builder().url("https://music.youtube.com$jsPath")
                        .header("User-Agent", CLIENT_WEB_REMIX.userAgent).build(),
                ).execute().use { it.body?.string() } ?: return@runCatching 0
                Regex("""signatureTimestamp:(\d+)""").find(js)
                    ?.groupValues?.get(1)?.toIntOrNull() ?: 0
            }.getOrDefault(0)
        }
        if (fetched > 0) {
            cachedSts = fetched
            cachedStsAtMs = now
            return fetched
        }
        return if (cachedSts > 0) cachedSts else FALLBACK_STS
    }

    private suspend fun streamWithClient(
        videoId: String,
        video: Boolean,
        client: Client,
        visitorOverride: String? = null,
    ): ClientOutcome {
        val sts = if (client.useSts) signatureTimestamp() else null
        val body = buildJsonObject {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") {
                    put("vis", 0)
                    put("splay", false)
                    // VISIONOS uses no signatureTimestamp (Hibiki);
                    // ANDROID and WEB_REMIX get the real one from base.js.
                    sts?.let { put("signatureTimestamp", it) }
                }
            }
        }
        val (root, httpCode) = postDetailed(
            "player",
            body,
            client = client,
            // Guest for VISIONOS/ANDROID; account only for WEB_REMIX.
            useCookie = client.loginSupported,
            playerHeaders = true,
            visitorOverride = visitorOverride,
        )
        if (root == null) {
            return if (httpCode == 0 || httpCode >= 500 || httpCode == 429) {
                ClientOutcome.Failed(
                    StreamError.NETWORK,
                    if (httpCode == 0) "network error" else "HTTP $httpCode",
                )
            } else {
                ClientOutcome.Failed(StreamError.NO_FORMAT, "HTTP $httpCode")
            }
        }
        val playability = root["playabilityStatus"] as? JsonObject
        val status = playability?.get("status").str()
        if (status != null && status != "OK") {
            val reason = playability?.get("reason").str()
            return ClientOutcome.Failed(
                StreamError.UNPLAYABLE,
                if (reason.isNullOrBlank()) status else "$status ($reason)",
            )
        }
        val streaming = root["streamingData"] as? JsonObject
            ?: return ClientOutcome.Failed(StreamError.NO_FORMAT, "no streamingData")

        data class Format(
            val url: String, val mime: String, val bitrate: Int,
            val height: Int, val hasAudio: Boolean, val hasVideo: Boolean,
            val itag: Int, val cipher: String? = null,
        )

        var sawCiphered = false
        fun formats(key: String): List<Format> =
            (streaming[key] as? JsonArray).orEmpty().mapNotNull { el ->
                val f = el as? JsonObject ?: return@mapNotNull null
                val cipher = f["signatureCipher"].str()
                    ?: f["cipher"].str()
                val url = httpsOnlyUrl(f["url"].str())
                if (url == null && cipher == null) return@mapNotNull null
                if (cipher != null) sawCiphered = true
                val mime = f["mimeType"].str() ?: ""
                Format(
                    url = url ?: "",
                    cipher = cipher,
                    mime = mime,
                    bitrate = f["bitrate"].str()?.toIntOrNull() ?: 0,
                    height = f["height"].str()?.toIntOrNull() ?: 0,
                    hasAudio = mime.startsWith("audio") || f["audioQuality"] != null,
                    hasVideo = mime.startsWith("video"),
                    itag = f["itag"].str()?.toIntOrNull() ?: 0,
                )
            }

        val adaptive = formats("adaptiveFormats")
        val progressive = formats("formats")
        // Ordered candidates, best first. Audio prefers itag 140
        // (AAC/m4a, decodable on every device) over 251 (Opus/WebM,
        // which some devices reject as a source error), then the rest
        // by bitrate. Each candidate is probed before it is handed to
        // the player: a URL YouTube will 403 must fail here so the
        // chain moves to the next format/client instead of surfacing
        // as a bare "Source error" in the UI.
        val candidates: List<Format> = if (video) {
            (progressive.filter { it.hasVideo && it.hasAudio }
                .sortedByDescending { it.height } +
                adaptive.filter { it.hasVideo }
                    .sortedByDescending { it.height })
                .distinctBy { it.itag }
        } else {
            val audio = adaptive.filter { it.hasAudio && !it.hasVideo }
            (listOfNotNull(
                audio.firstOrNull { it.itag == 140 },
                audio.firstOrNull { it.itag == 251 },
            ) + audio.sortedByDescending { it.bitrate } +
                progressive.filter { it.hasAudio })
                .distinctBy { it.itag }
        }
        if (candidates.isEmpty()) {
            // SABR-only adaptive formats can still come with an HLS
            // manifest (WEB Safari) that ExoPlayer plays directly.
            val hls = httpsOnlyUrl(streaming["hlsManifestUrl"].str())
            if (!hls.isNullOrBlank() && probeStream(hls, client.userAgent) == null) {
                return ClientOutcome.Ok(
                    StreamInfo(
                        url = hls,
                        mimeType = "application/x-mpegURL",
                        bitrate = 0,
                        isVideo = video,
                        userAgent = client.userAgent,
                        clientName = client.label,
                    ),
                )
            }
            return if (sawCiphered) {
                ClientOutcome.Failed(StreamError.CIPHERED_ONLY, "ciphered formats only")
            } else {
                ClientOutcome.Failed(StreamError.NO_FORMAT, "no direct audio format")
            }
        }
        var lastProbe = ""
        for (chosen in candidates.take(3)) {
            val playableUrl = if (chosen.cipher != null) {
                decipher(chosen.cipher) ?: run {
                    lastProbe = "itag ${chosen.itag} decipher failed"
                    continue
                }
            } else {
                chosen.url
            }
            val probe = probeStream(playableUrl, client.userAgent)
            if (probe == null) {
                return ClientOutcome.Ok(
                    StreamInfo(
                        url = playableUrl,
                        mimeType = chosen.mime,
                        bitrate = chosen.bitrate,
                        isVideo = video && chosen.hasVideo,
                        userAgent = client.userAgent,
                        clientName = client.label,
                    ),
                )
            }
            lastProbe = "itag ${chosen.itag} probe $probe"
            Log.w(TAG, "stream $videoId ${client.label} $lastProbe")
        }
        // Candidates existed but every probe was rejected; the same
        // response may still carry a playable HLS manifest.
        val hls = httpsOnlyUrl(streaming["hlsManifestUrl"].str())
        if (!hls.isNullOrBlank() && probeStream(hls, client.userAgent) == null) {
            return ClientOutcome.Ok(
                StreamInfo(
                    url = hls,
                    mimeType = "application/x-mpegURL",
                    bitrate = 0,
                    isVideo = video,
                    userAgent = client.userAgent,
                    clientName = client.label,
                ),
            )
        }
        return ClientOutcome.Failed(
            StreamError.NO_FORMAT,
            "stream rejected ($lastProbe)",
        )
    }

    /**
     * Turn a signatureCipher format into a playable URL: solve the
     * "n" and "sig" challenges with the EJS solver (WebView), then
     * splice them into the URL. Null when solving is unavailable or
     * fails; the caller still probes the result (PO-token 403s are
     * possible even after a correct decipher).
     */
    private suspend fun decipher(cipher: String): String? {
        val solver = solver ?: return null
        val params = cipher.split("&").mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else {
                part.substring(0, i) to java.net.URLDecoder.decode(
                    part.substring(i + 1), "UTF-8",
                )
            }
        }.toMap()
        val baseUrl = params["url"] ?: return null
        val sigChallenge = params["s"] ?: return null
        val sigParam = params["sp"] ?: "sig"
        val nChallenge = Regex("[?&]n=([^&]+)").find(baseUrl)?.groupValues?.get(1)
        if (cachedPlayerJsUrl.isBlank()) signatureTimestamp()
        val playerUrl = cachedPlayerJsUrl.ifBlank { return null }
        val solutions = solver.solve(
            playerUrl,
            n = setOfNotNull(nChallenge),
            signatures = setOf(sigChallenge),
        ) ?: return null
        var url = baseUrl
        if (nChallenge != null) {
            val solvedN = solutions.n[nChallenge] ?: return null
            url = url.replace("n=$nChallenge", "n=$solvedN")
        }
        val solvedSig = solutions.signatures[sigChallenge] ?: return null
        val sep = if (url.contains("?")) "&" else "?"
        return httpsOnlyUrl(
            url + sep + sigParam + "=" +
                java.net.URLEncoder.encode(solvedSig, "UTF-8"),
        )
    }

    /**
     * Ranged GET of the first bytes with exactly the User-Agent the
     * player will send. Returns null when the stream answers 200/206
     * (playable), else a short reason ("HTTP 403", "network error").
     * Short timeouts; runs on IO via the caller's context.
     */
    private suspend fun probeStream(url: String, userAgent: String): String? =
        withContext(Dispatchers.IO) {
            if (!url.startsWith("https://")) return@withContext "non-https URL"
            runCatching {
                val probeClient = http.newBuilder()
                    .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Range", "bytes=0-1023")
                    .build()
                val first = probeClient.newCall(request).execute().use { response ->
                    if (response.code == 200 || response.code == 206) {
                        null
                    } else {
                        "HTTP ${response.code}"
                    }
                }
                if (first != null) return@runCatching first
                // Some tokenless URLs serve the first chunk then 403
                // later (ANDROID_VR pattern). Probe past ~1.2 MB;
                // 416 just means the file is shorter than that.
                val deep = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Range", "bytes=1200000-1201023")
                    .build()
                probeClient.newCall(deep).execute().use { response ->
                    if (response.code == 200 || response.code == 206 ||
                        response.code == 416
                    ) {
                        null
                    } else {
                        "HTTP ${response.code} at 1.2MB"
                    }
                }
            }.getOrElse { "network error" }
        }

    /** Sync a like to the signed-in account. No-op when signed out. */
    suspend fun setLiked(videoId: String, liked: Boolean) {
        val cookie = runCatching { cookieProvider() }.getOrDefault("")
        if (!cookie.contains("SAPISID")) return
        post(
            if (liked) "like/like" else "like/removelike",
            buildJsonObject {
                putJsonObject("target") { put("videoId", videoId) }
            },
        )
    }

    // ------------------------------------------------------------- transport

    private data class Client(
        val label: String,
        val name: String,
        val version: String,
        val id: String,
        val userAgent: String,
        val androidSdk: Int? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        /** False = guest only, no cookie/user block (VISIONOS). */
        val loginSupported: Boolean = true,
        val useSts: Boolean = true,
        /** Player/browse host; guest clients work better on www. */
        val host: String = "www.youtube.com",
        val embed: Boolean = false,
        val platform: String? = null,
    )

    private suspend fun post(
        endpoint: String,
        body: JsonObject,
        client: Client = CLIENT_WEB_REMIX,
    ): JsonObject? = postDetailed(endpoint, body, client).first

    /**
     * Like [post] but also returns the HTTP status (0 = transport failure).
     * Player calls pass [playerHeaders] (Hibiki header set + short
     * timeouts so a hung client fails fast) and guest cookie handling.
     */
    private suspend fun postDetailed(
        endpoint: String,
        body: JsonObject,
        client: Client = CLIENT_WEB_REMIX,
        useCookie: Boolean = true,
        playerHeaders: Boolean = false,
        visitorOverride: String? = null,
    ): Pair<JsonObject?, Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cookie = if (useCookie) {
                runCatching { cookieProvider() }.getOrDefault("")
            } else {
                ""
            }
            val visitorData = visitorOverride ?: cachedVisitorData
            val payload = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", client.name)
                        put("clientVersion", client.version)
                        put("hl", "en")
                        put("gl", regionGl())
                        client.androidSdk?.let { put("androidSdkVersion", it) }
                        client.osName?.let { put("osName", it) }
                        client.osVersion?.let { put("osVersion", it) }
                        client.deviceMake?.let { put("deviceMake", it) }
                        client.deviceModel?.let { put("deviceModel", it) }
                        client.platform?.let { put("platform", it) }
                        if (visitorData.isNotBlank()) put("visitorData", visitorData)
                    }
                    if (client.loginSupported) putJsonObject("user") { }
                    if (client.embed) {
                        putJsonObject("thirdParty") {
                            put("embedUrl", "https://www.youtube.com/")
                        }
                    }
                }
                body.forEach { (k, v) -> put(k, v) }
            }
            val request = Request.Builder()
                .url("https://${client.host}/youtubei/v1/$endpoint?key=$API_KEY&prettyPrint=false")
                .header("Content-Type", "application/json")
                .header("X-Goog-Api-Format-Version", "2")
                // Numeric client id, as yt-dlp/Metrolist send it.
                .header("X-YouTube-Client-Name", client.id)
                .header("X-YouTube-Client-Version", client.version)
                .header("Origin", "https://${client.host}")
                .header("X-Origin", "https://${client.host}")
                .header("Referer", "https://${client.host}/")
                .header("User-Agent", client.userAgent)
                .apply {
                    // Anonymous tokenless attempts must not reuse a
                    // connection YouTube has decided to refuse
                    // (InnerTubeX connection-refusal handling).
                    if (playerHeaders && !client.loginSupported) {
                        header("Connection", "close")
                    }
                    if (visitorData.isNotBlank()) {
                        header("X-Goog-Visitor-Id", visitorData)
                    }
                    if (cookie.isNotBlank()) {
                        header("Cookie", cookie)
                        sapisidHash(cookie, client.host)?.let {
                            header("Authorization", it)
                        }
                    }
                }
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            val callClient = if (playerHeaders) {
                http.newBuilder()
                    .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
            } else {
                http
            }
            callClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null to response.code
                val text = response.body?.string()
                    ?: return@runCatching null to response.code
                val parsed = json.parseToJsonElement(text) as? JsonObject
                    ?: return@runCatching null to response.code
                // Bootstrap the guest session only when we have none:
                // a responseContext visitor must never overwrite a
                // stored visitor that already works.
                if (cachedVisitorData.isBlank()) {
                    (parsed["responseContext"] as? JsonObject)
                        ?.get("visitorData").str()
                        ?.takeIf { it.isNotBlank() }
                        ?.let {
                            val decoded = java.net.URLDecoder.decode(it, "UTF-8")
                            cachedVisitorData = decoded
                            scope.launch { runCatching { visitorDataSave(decoded) } }
                        }
                }
                parsed to response.code
            }
        }.getOrElse {
            if (it is CancellationException) throw it
            null to 0
        }
    }

    private fun sapisidHash(cookie: String, host: String): String? {
        val sapisid = cookie.split(";").map { it.trim() }
            .firstOrNull { it.startsWith("SAPISID=") }?.substringAfter("=") ?: return null
        val timestamp = System.currentTimeMillis() / 1000
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$timestamp $sapisid https://$host".toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${timestamp}_$hex"
    }

    // --------------------------------------------------------------- parsing

    private fun walk(element: JsonElement, visit: (JsonObject) -> Unit) {
        when (element) {
            is JsonObject -> {
                visit(element)
                element.values.forEach { walk(it, visit) }
            }
            is JsonArray -> element.forEach { walk(it, visit) }
            else -> Unit
        }
    }

    private fun findFirst(element: JsonElement, key: String): JsonObject? {
        var found: JsonObject? = null
        walk(element) { obj ->
            if (found == null) {
                (obj[key] as? JsonObject)?.let { found = it }
            }
        }
        return found
    }

    /** Text from a {"runs":[{"text":...}]} or {"simpleText":...} node. */
    private fun runsText(element: JsonElement?): String? {
        val obj = element as? JsonObject ?: return null
        obj["simpleText"].str()?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return null
        val text = runs.joinToString("") {
            (it as? JsonObject)?.get("text").str() ?: ""
        }
        return text.ifBlank { null }
    }

    private fun runs(element: JsonElement?): List<JsonObject> {
        val obj = element as? JsonObject ?: return emptyList()
        return (obj["runs"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    }

    private fun thumbnailUrl(element: JsonElement): String? {
        var best: String? = null
        walk(element) { obj ->
            val thumbs = obj["thumbnails"] as? JsonArray ?: return@walk
            val last = thumbs.lastOrNull() as? JsonObject ?: return@walk
            httpsOnlyUrl(last["url"].str())?.let { url ->
                if (best == null) best = upscale(url)
            }
        }
        return best
    }

    private fun upscale(url: String): String =
        url.replace(Regex("=w\\d+-h\\d+.*$"), "=w544-h544-l90-rj")

    private fun parseDuration(text: String?): Int {
        if (text.isNullOrBlank()) return 0
        val parts = text.trim().split(":").map { it.toIntOrNull() ?: return 0 }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    private fun browseIdOf(run: JsonObject): Pair<String, String?>? {
        val endpoint = (run["navigationEndpoint"] as? JsonObject)
            ?.get("browseEndpoint") as? JsonObject ?: return null
        val browseId = endpoint["browseId"].str() ?: return null
        val pageType = ((endpoint["browseEndpointContextSupportedConfigs"] as? JsonObject)
            ?.get("browseEndpointContextMusicConfig") as? JsonObject)
            ?.get("pageType").str()
        return browseId to pageType
    }

    /** musicResponsiveListItemRenderer -> Song (only when it has a videoId). */
    private fun parseListItem(obj: JsonObject): Song? {
        val renderer = obj["musicResponsiveListItemRenderer"] as? JsonObject ?: return null
        val videoId = ((renderer["playlistItemData"] as? JsonObject)
            ?.get("videoId").str())
            ?: findVideoId(renderer) ?: return null
        val columns = (renderer["flexColumns"] as? JsonArray).orEmpty()
            .mapNotNull { col ->
                ((col as? JsonObject)?.get("musicResponsiveListItemFlexColumnRenderer")
                    as? JsonObject)?.get("text")
            }
        val title = columns.firstOrNull()?.let { runsText(it) } ?: return null
        var artist = ""
        var artistId: String? = null
        var album: String? = null
        var albumId: String? = null
        var duration = 0
        columns.drop(1).forEach { column ->
            runs(column).forEach { run ->
                val text = run["text"].str() ?: return@forEach
                if (text == " • " || text == "•") return@forEach
                val browse = browseIdOf(run)
                when {
                    parseDuration(text) > 0 && text.contains(":") -> duration = parseDuration(text)
                    browse?.second == "MUSIC_PAGE_TYPE_ARTIST" -> {
                        artist = text; artistId = browse.first
                    }
                    browse?.second == "MUSIC_PAGE_TYPE_ALBUM" -> {
                        album = text; albumId = browse.first
                    }
                    artist.isEmpty() && text != "Song" && text != "Video" -> artist = text
                }
            }
        }
        val fixed = (renderer["fixedColumns"] as? JsonArray).orEmpty()
        fixed.forEach { col ->
            val textEl = ((col as? JsonObject)
                ?.get("musicResponsiveListItemFixedColumnRenderer") as? JsonObject)?.get("text")
            val d = parseDuration(runsText(textEl))
            if (d > 0) duration = d
        }
        return Song(
            id = videoId,
            title = title,
            artist = artist,
            artistId = artistId,
            album = album,
            albumId = albumId,
            durationSec = duration,
            artworkUrl = thumbnailUrl(renderer),
        )
    }

    private fun findVideoId(element: JsonElement): String? {
        var found: String? = null
        walk(element) { obj ->
            if (found == null) {
                val watch = obj["watchEndpoint"] as? JsonObject
                watch?.get("videoId").str()?.let { found = it }
            }
        }
        return found
    }

    /**
     * musicResponsiveListItemRenderer WITHOUT a videoId -> album/artist.
     * Filtered album/artist search (and unfiltered shelves) use list
     * rows whose navigationEndpoint is a browseEndpoint; title is the
     * first flex column, subtitle runs carry type/artist/year.
     */
    private fun parseListItemCard(obj: JsonObject): Pair<AlbumItem?, ArtistItem?>? {
        val renderer = obj["musicResponsiveListItemRenderer"] as? JsonObject ?: return null
        // Song rows are parseListItem's job.
        val hasVideo = ((renderer["playlistItemData"] as? JsonObject)
            ?.get("videoId").str()) != null ||
            findVideoId(renderer) != null
        if (hasVideo) return null
        val endpoint = (renderer["navigationEndpoint"] as? JsonObject)
            ?.get("browseEndpoint") as? JsonObject ?: return null
        val browseId = endpoint["browseId"].str() ?: return null
        val pageType = ((endpoint["browseEndpointContextSupportedConfigs"] as? JsonObject)
            ?.get("browseEndpointContextMusicConfig") as? JsonObject)
            ?.get("pageType").str()
        val columns = (renderer["flexColumns"] as? JsonArray).orEmpty()
            .mapNotNull { col ->
                ((col as? JsonObject)?.get("musicResponsiveListItemFlexColumnRenderer")
                    as? JsonObject)?.get("text")
            }
        val title = columns.firstOrNull()?.let { runsText(it) } ?: return null
        val subtitle = columns.drop(1).mapNotNull { runsText(it) }.joinToString(" • ")
        val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
        val artwork = thumbnailUrl(renderer)
        return when {
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId.startsWith("UC") ->
                null to ArtistItem(browseId, title, artwork)
            pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId.startsWith("MPRE") ||
                browseId.startsWith("OLAK") || browseId.startsWith("VL") ||
                browseId.startsWith("PL") || browseId.startsWith("RD") -> {
                val year = parts.firstOrNull { it.matches(Regex("\\d{4}")) }
                val artist = parts.firstOrNull {
                    it != "Album" && it != "Single" && it != "EP" &&
                        !it.matches(Regex("\\d{4}"))
                } ?: ""
                AlbumItem(
                    browseId, title, artist, year, artwork,
                    params = endpoint["params"].str(),
                ) to null
            }
            else -> null
        }
    }

    /**
     * musicTwoRowItemRenderer -> (album/playlist card, artist, song).
     * Signed-out home is mostly these cards: playlist/mix browseIds
     * (VL/PL/RD…) become tappable cards (opened via album browse, which
     * parses their tracks), watchEndpoint cards become songs. Dropping
     * them was the empty-home bug.
     */
    private fun parseTwoRow(
        obj: JsonObject,
    ): Triple<AlbumItem?, ArtistItem?, Song?>? {
        val renderer = obj["musicTwoRowItemRenderer"] as? JsonObject ?: return null
        val title = runsText(renderer["title"]) ?: return null
        val subtitle = runsText(renderer["subtitle"]) ?: ""
        val artwork = thumbnailUrl(renderer)
        val navigation = renderer["navigationEndpoint"] as? JsonObject
        val watchId = (navigation?.get("watchEndpoint") as? JsonObject)
            ?.get("videoId").str()
            ?: (renderer["playlistItemData"] as? JsonObject)
                ?.get("videoId").str()
        if (!watchId.isNullOrBlank()) {
            val artist = subtitle.split("•").map { it.trim() }
                .firstOrNull { it != "Song" && it != "Video" } ?: ""
            return Triple(
                null,
                null,
                Song(id = watchId, title = title, artist = artist, artworkUrl = artwork),
            )
        }
        val endpoint = navigation?.get("browseEndpoint") as? JsonObject ?: return null
        val browseId = endpoint["browseId"].str() ?: return null
        val pageType = ((endpoint["browseEndpointContextSupportedConfigs"] as? JsonObject)
            ?.get("browseEndpointContextMusicConfig") as? JsonObject)
            ?.get("pageType").str()
        return when {
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId.startsWith("UC") ->
                Triple(null, ArtistItem(browseId, title, artwork), null)
            pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId.startsWith("MPRE") -> {
                val parts = subtitle.split("•").map { it.trim() }
                val year = parts.firstOrNull { it.matches(Regex("\\d{4}")) }
                val artist = parts.firstOrNull {
                    it != "Album" && it != "Single" && it != "EP" &&
                        !it.matches(Regex("\\d{4}"))
                } ?: ""
                Triple(
                    AlbumItem(
                        browseId, title, artist, year, artwork,
                        params = endpoint["params"].str(),
                    ),
                    null, null,
                )
            }
            // Playlist / mix / chart card.
            browseId.startsWith("VL") || browseId.startsWith("PL") ||
                browseId.startsWith("RD") || browseId.startsWith("OLAK") ->
                Triple(
                    AlbumItem(
                        browseId, title, subtitle, null, artwork,
                        params = endpoint["params"].str(),
                    ),
                    null, null,
                )
            else -> null
        }
    }

    private companion object {
        val JSON_MEDIA = "application/json".toMediaType()
        // Public InnerTube API key used by the YouTube Music web client.
        const val API_KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
        const val PARAM_SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
        const val PARAM_ALBUMS = "EgWKAQIYAWoKEAkQBRAKEAMQBA=="
        const val PARAM_ARTISTS = "EgWKAQIgAWoKEAkQBRAKEAMQBA=="

        // Client values live-probed by Hibiki (GPL-3.0, see class doc).
        val CLIENT_WEB_REMIX = Client(
            label = "WEB_REMIX",
            name = "WEB_REMIX",
            version = "1.20260120.01.00",
            id = "67",
            userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
            host = "music.youtube.com",
        )
        val CLIENT_VISIONOS = Client(
            label = "VISIONOS",
            name = "VISIONOS",
            version = "1.02",
            id = "101",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) " +
                "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
            osName = "visionOS",
            osVersion = "26.5.23O471",
            deviceMake = "Apple",
            deviceModel = "RealityDevice17,1",
            loginSupported = false,
            useSts = false,
            host = "music.youtube.com",
        )
        // VISIONOS 0.1: Metrolist/InnerTubeX primary signed-out
        // tokenless profile (music endpoint, visitor-backed).
        val CLIENT_VISIONOS_01 = Client(
            label = "VISIONOS_0_1",
            name = "VISIONOS",
            version = "0.1",
            id = "101",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) " +
                "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15",
            osName = "VISION_OS",
            osVersion = "1.3",
            deviceMake = "Apple",
            deviceModel = "RealityDevice14,1",
            loginSupported = false,
            useSts = false,
            host = "music.youtube.com",
            platform = "MOBILE",
        )
        val CLIENT_VISIONOS_104 = CLIENT_VISIONOS.copy(
            label = "VISIONOS2",
            version = "1.04",
            userAgent = "com.google.visionos.youtube/1.04(RealityDevice17,1; U; " +
                "CPU visionOS 26_6_0 like Mac OS X; US)",
            osVersion = "26.6.0.23O770",
        )
        val CLIENT_VISIONOS_OLD_UA = CLIENT_VISIONOS.copy(
            label = "VISIONOS-appUA",
            osVersion = "2.3.21O5565d",
            userAgent = "com.google.ios.youtube/1.02 (RealityDevice17,1; U; visionOS 2_3)",
        )
        // IOS_PRODUCER: plain AAC URLs, no PO token (yt-dlp, Nov 2026).
        val CLIENT_IOS_PRODUCER = Client(
            label = "IOS_PRODUCER",
            name = "IOS_PRODUCER",
            version = "0.147.945",
            id = "92",
            userAgent = "com.google.ios.youtubeproducer/0.147.945 " +
                "(iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            osName = "iPhone",
            osVersion = "18.3.2.22D82",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            loginSupported = false,
            useSts = false,
        )
        // IOS_PRODUCER 0.10: progressive itag 18 only, last resort.
        val CLIENT_IOS_PRODUCER_010 = Client(
            label = "IOS_PRODUCER_0_10",
            name = "IOS_PRODUCER",
            version = "0.10",
            id = "92",
            userAgent = "com.google.ios.youtubeproducer/0.10 " +
                "(iPhone16,2; U; CPU iOS 18_6_2 like Mac OS X;)",
            osName = "iPhone",
            osVersion = "18.6.2.22G100",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            loginSupported = false,
            useSts = false,
        )
        // TVHTML5 (Samsung): ciphered formats, deciphered via EJS
        // solver; supports signed-in cookies.
        val CLIENT_TV_SAMSUNG = Client(
            label = "TVHTML5",
            name = "TVHTML5",
            version = "5.20260707",
            id = "7",
            userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) " +
                "AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1",
            osName = "Tizen",
            osVersion = "2.4.0",
            deviceMake = "Samsung",
            deviceModel = "UKS9800",
        )
        // WEB with Safari UA: HLS manifest fallback.
        val CLIENT_WEB_SAFARI = Client(
            label = "WEB_SAFARI",
            name = "WEB",
            version = "2.20260708.00.00",
            id = "1",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
                "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.5 " +
                "Safari/605.1.15,gzip(gfe)",
        )
        val CLIENT_ANDROID = Client(
            label = "ANDROID",
            name = "ANDROID",
            version = "20.10.38",
            id = "3",
            userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; Pixel 8)",
            androidSdk = 34,
            osName = "Android",
            osVersion = "14",
            deviceMake = "Google",
            deviceModel = "Pixel 8",
        )
        // ANDROID_VR / IOS: guest clients whose direct stream URLs are
        // not PO-token bound the way VISIONOS/WEB ones can be; the
        // probe above decides per song which client actually serves.
        val CLIENT_ANDROID_VR = Client(
            label = "ANDROID_VR",
            name = "ANDROID_VR",
            version = "1.65.10",
            id = "28",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 " +
                "(Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            androidSdk = 32,
            osName = "Android",
            osVersion = "12L",
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            loginSupported = false,
            useSts = false,
            host = "music.youtube.com",
        )
        val CLIENT_IOS = Client(
            label = "IOS",
            name = "IOS",
            version = "20.10.4",
            id = "5",
            userAgent = "com.google.ios.youtube/20.10.4 " +
                "(iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            osName = "iOS",
            osVersion = "18.3.2",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            loginSupported = false,
            useSts = false,
        )
        const val MAX_CACHE_ENTRIES = 64
        // Last-known-good signatureTimestamp fallback (see signatureTimestamp()).
        const val FALLBACK_STS = 20802
        const val TAG = "ShirabeInnerTube"
    }
}
