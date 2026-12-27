package com.sahalikhon.shirabe.data.innertube

import com.sahalikhon.shirabe.data.AlbumItem
import com.sahalikhon.shirabe.data.AlbumPage
import com.sahalikhon.shirabe.data.ArtistItem
import com.sahalikhon.shirabe.data.ArtistPage
import com.sahalikhon.shirabe.data.SearchResults
import com.sahalikhon.shirabe.data.Shelf
import com.sahalikhon.shirabe.data.Song
import android.util.Log
import com.sahalikhon.shirabe.data.StreamInfo
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

/** Typed stream-resolution result (success carries the playable stream). */
sealed interface StreamResult {
    data class Success(val info: StreamInfo) : StreamResult
    /** [detail] = per-client reasons, e.g. "VISIONOS: LOGIN_REQUIRED; ANDROID: HTTP 400". */
    data class Failure(val error: StreamError, val detail: String = "") : StreamResult
}

class InnerTube(private val cookieProvider: suspend () -> String = { "" }) {

    private val http = OkHttpClient.Builder().build()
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
    suspend fun home(): List<Shelf> {
        if (cachedVisitorData.isBlank()) refreshVisitorData()
        val shelves = browseShelves("FEmusic_home").toMutableList()
        if (shelves.sumOf { it.songs.size } == 0) {
            val charts = browseShelves("FEmusic_charts")
            val known = shelves.map { it.title }.toSet()
            shelves.addAll(charts.filter { it.title !in known })
        }
        Log.i(
            TAG,
            "home: ${shelves.size} shelves, " +
                "${shelves.sumOf { it.songs.size }} songs, " +
                "${shelves.sumOf { it.albums.size }} cards",
        )
        return shelves
    }

    private suspend fun browseShelves(browseId: String): List<Shelf> {
        val root = post("browse", buildJsonObject { put("browseId", browseId) })
            ?: return emptyList()
        var shelves = parseShelves(root)
        if (shelves.isEmpty()) {
            // One continuation page, bounded (signed-out continuation is
            // often a dead end; never loop).
            val token = findFirst(root, "sectionListRenderer")
                ?.let { section ->
                    ((section["continuations"] as? JsonArray)
                        ?.firstOrNull() as? JsonObject)
                        ?.get("nextContinuationData")?.jsonObject
                        ?.get("continuation")?.jsonPrimitive?.contentOrNull
                }
            if (!token.isNullOrBlank()) {
                post("browse", buildJsonObject { put("continuation", token) })
                    ?.let { shelves = parseShelves(it) }
            }
        }
        return shelves
    }

    private fun parseShelves(root: JsonObject): List<Shelf> {
        val shelves = mutableListOf<Shelf>()
        walk(root) { obj ->
            val shelf = obj["musicCarouselShelfRenderer"]?.jsonObject
                ?: obj["musicImmersiveCarouselShelfRenderer"]?.jsonObject
                ?: obj["musicShelfRenderer"]?.jsonObject
                ?: obj["musicCardShelfRenderer"]?.jsonObject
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
        val (songs, albums, artists) = coroutineScope {
            val s = async { searchFiltered(query, PARAM_SONGS).first }
            val a = async { searchFiltered(query, PARAM_ALBUMS).second }
            val r = async { searchFiltered(query, PARAM_ARTISTS).third }
            Triple(s.await(), a.await(), r.await())
        }
        if (songs.isNotEmpty() && albums.isNotEmpty() && artists.isNotEmpty()) {
            return SearchResults(songs, albums, artists)
        }
        val all = searchFiltered(query, null)
        return SearchResults(
            songs = songs.ifEmpty { all.first },
            albums = albums.ifEmpty { all.second },
            artists = artists.ifEmpty { all.third },
        )
    }

    private suspend fun searchFiltered(
        query: String,
        params: String?,
    ): Triple<List<Song>, List<AlbumItem>, List<ArtistItem>> {
        val root = post(
            "search",
            buildJsonObject {
                put("query", query)
                if (params != null) put("params", params)
            },
        ) ?: return Triple(emptyList(), emptyList(), emptyList())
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
        )
    }

    suspend fun suggestions(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        val root = post(
            "music/get_search_suggestions",
            buildJsonObject { put("input", query) },
        ) ?: return emptyList()
        val out = mutableListOf<String>()
        walk(root) { obj ->
            val renderer = obj["searchSuggestionRenderer"]?.jsonObject ?: return@walk
            runsText(renderer["suggestion"])?.let { out.add(it) }
        }
        return out.distinct()
    }

    suspend fun album(browseId: String): AlbumPage {
        val root = post("browse", buildJsonObject { put("browseId", browseId) })
            ?: return AlbumPage(AlbumItem(browseId, "Album", ""), emptyList())
        val songs = mutableListOf<Song>()
        walk(root) { item -> parseListItem(item)?.let { songs.add(it) } }
        val header = findFirst(root, "musicDetailHeaderRenderer")
            ?: findFirst(root, "musicResponsiveHeaderRenderer")
        val title = header?.let { runsText(it["title"]) } ?: "Album"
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
            ?: return ArtistPage(ArtistItem(browseId, "Artist"), emptyList(), emptyList())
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
            val renderer = obj["playlistPanelVideoRenderer"]?.jsonObject ?: return@walk
            val id = renderer["videoId"]?.jsonPrimitive?.contentOrNull ?: return@walk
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
            val result = resolveStream(videoId, video, excludeClients)
            if (result is StreamResult.Success) {
                streamCache[key] = CachedStream(
                    result.info,
                    System.currentTimeMillis() + expiryMs(result.info.url),
                )
            }
            return result
        }
        val deferred = synchronized(inFlight) {
            inFlight[key] ?: scope.async { resolveStream(videoId, video) }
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
                        now + expiryMs(result.info.url),
                    )
                    failureCache.remove(key)
                }
                is StreamResult.Failure -> {
                    // Don't hammer YouTube for a song that just failed.
                    val backoff = if (result.error == StreamError.NETWORK) 15_000L else 60_000L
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

        suspend fun attempt(client: Client, label: String = client.label): StreamInfo? {
            if (client.label in excludeClients) {
                reasons.add("$label: skipped (already failed in player)")
                return null
            }
            var tries = 0
            while (tries < 2) {
                tries++
                when (val outcome = streamWithClient(videoId, video, client)) {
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

        // VISIONOS needs a real visitorData or it answers LOGIN_REQUIRED.
        if (cachedVisitorData.isBlank()) refreshVisitorData()
        attempt(CLIENT_VISIONOS)?.let { return StreamResult.Success(it) }
        if (reasons.any { it.contains("LOGIN_REQUIRED") }) {
            val fresh = refreshVisitorData(force = true)
            if (fresh.isNotBlank()) {
                attempt(CLIENT_VISIONOS, "VISIONOS(retry)")?.let {
                    return StreamResult.Success(it)
                }
            }
        }
        attempt(CLIENT_VISIONOS_104)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_VISIONOS_SAFARI)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_ANDROID_VR)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_IOS)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_ANDROID)?.let { return StreamResult.Success(it) }
        attempt(CLIENT_WEB_REMIX)?.let { return StreamResult.Success(it) }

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

    /** Stream URLs carry an `expire` epoch; refresh a bit before it. */
    private fun expiryMs(url: String): Long {
        val expireSec = Regex("[?&]expire=(\\d+)").find(url)
            ?.groupValues?.get(1)?.toLongOrNull()
        if (expireSec != null) {
            val until = expireSec * 1000 - System.currentTimeMillis() - 60_000
            if (until > 0) return until.coerceAtMost(30 * 60 * 1000L)
        }
        return 30 * 60 * 1000L
    }

    @Volatile private var cachedVisitorData: String = ""

    /**
     * Fresh visitorData from the music.youtube.com homepage (Hibiki:
     * VISIONOS answers LOGIN_REQUIRED "confirm you're not a bot" without
     * a real one). Cached in memory; also refreshed from every
     * responseContext. Never throws; "" on failure.
     */
    private suspend fun refreshVisitorData(force: Boolean = false): String {
        if (!force && cachedVisitorData.isNotBlank()) return cachedVisitorData
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                val html = http.newBuilder()
                    .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                    .newCall(
                        Request.Builder().url("https://music.youtube.com/")
                            .header("User-Agent", CLIENT_WEB_REMIX.userAgent).build(),
                    ).execute().use { response ->
                        if (!response.isSuccessful) null else response.body?.string()
                    } ?: return@runCatching ""
                Regex(""""visitorData":"([^"]+)"""").find(html)
                    ?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: ""
            }.getOrDefault("")
        }
        if (fresh.isNotBlank()) cachedVisitorData = fresh
        return cachedVisitorData
    }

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
    ): ClientOutcome {
        val sts = if (client.useSts) signatureTimestamp() else null
        val body = buildJsonObject {
            put("videoId", videoId)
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
        val playability = root["playabilityStatus"]?.jsonObject
        val status = playability?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != null && status != "OK") {
            val reason = playability?.get("reason")?.jsonPrimitive?.contentOrNull
            return ClientOutcome.Failed(
                StreamError.UNPLAYABLE,
                if (reason.isNullOrBlank()) status else "$status ($reason)",
            )
        }
        val streaming = root["streamingData"]?.jsonObject
            ?: return ClientOutcome.Failed(StreamError.NO_FORMAT, "no streamingData")

        data class Format(
            val url: String, val mime: String, val bitrate: Int,
            val height: Int, val hasAudio: Boolean, val hasVideo: Boolean,
            val itag: Int,
        )

        var sawCiphered = false
        fun formats(key: String): List<Format> =
            (streaming[key] as? JsonArray).orEmpty().mapNotNull { el ->
                val f = el.jsonObject
                val url = f["url"]?.jsonPrimitive?.contentOrNull
                if (url == null) {
                    if (f["signatureCipher"] != null || f["cipher"] != null) sawCiphered = true
                    return@mapNotNull null
                }
                val mime = f["mimeType"]?.jsonPrimitive?.contentOrNull ?: ""
                Format(
                    url = url,
                    mime = mime,
                    bitrate = f["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                    height = f["height"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                    hasAudio = mime.startsWith("audio") || f["audioQuality"] != null,
                    hasVideo = mime.startsWith("video"),
                    itag = f["itag"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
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
            return if (sawCiphered) {
                ClientOutcome.Failed(StreamError.CIPHERED_ONLY, "ciphered formats only")
            } else {
                ClientOutcome.Failed(StreamError.NO_FORMAT, "no direct audio format")
            }
        }
        var lastProbe = ""
        for (chosen in candidates.take(3)) {
            val probe = probeStream(chosen.url, client.userAgent)
            if (probe == null) {
                return ClientOutcome.Ok(
                    StreamInfo(
                        url = chosen.url,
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
        return ClientOutcome.Failed(
            StreamError.NO_FORMAT,
            "stream rejected ($lastProbe)",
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
                probeClient.newCall(request).execute().use { response ->
                    if (response.code == 200 || response.code == 206) {
                        null
                    } else {
                        "HTTP ${response.code}"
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
    ): Pair<JsonObject?, Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cookie = if (useCookie) {
                runCatching { cookieProvider() }.getOrDefault("")
            } else {
                ""
            }
            val visitorData = cachedVisitorData
            val payload = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", client.name)
                        put("clientVersion", client.version)
                        put("hl", "en")
                        put("gl", "US")
                        client.androidSdk?.let { put("androidSdkVersion", it) }
                        client.osName?.let { put("osName", it) }
                        client.osVersion?.let { put("osVersion", it) }
                        client.deviceMake?.let { put("deviceMake", it) }
                        client.deviceModel?.let { put("deviceModel", it) }
                        if (visitorData.isNotBlank()) put("visitorData", visitorData)
                    }
                    if (client.loginSupported) putJsonObject("user") { }
                }
                body.forEach { (k, v) -> put(k, v) }
            }
            val request = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/$endpoint?key=$API_KEY&prettyPrint=false")
                .header("Content-Type", "application/json")
                .header("X-Goog-Api-Format-Version", "2")
                // Hibiki sends the client NAME on player calls; browse/
                // search keep the numeric id that already works on phone.
                .header(
                    "X-YouTube-Client-Name",
                    if (playerHeaders) client.name else client.id,
                )
                .header("X-YouTube-Client-Version", client.version)
                .header("Origin", "https://music.youtube.com")
                .header("X-Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("User-Agent", client.userAgent)
                .apply {
                    if (visitorData.isNotBlank()) {
                        header("X-Goog-Visitor-Id", visitorData)
                    }
                    if (cookie.isNotBlank()) {
                        header("Cookie", cookie)
                        sapisidHash(cookie)?.let { header("Authorization", it) }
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
                val parsed = json.parseToJsonElement(text).jsonObject
                // Bootstrap/refresh the guest session from any response.
                (parsed["responseContext"] as? JsonObject)
                    ?.get("visitorData")?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?.let { cachedVisitorData = it }
                parsed to response.code
            }
        }.getOrElse { null to 0 }
    }

    private fun sapisidHash(cookie: String): String? {
        val sapisid = cookie.split(";").map { it.trim() }
            .firstOrNull { it.startsWith("SAPISID=") }?.substringAfter("=") ?: return null
        val timestamp = System.currentTimeMillis() / 1000
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$timestamp $sapisid https://music.youtube.com".toByteArray())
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
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return null
        val text = runs.joinToString("") {
            (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull ?: ""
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
            last["url"]?.jsonPrimitive?.contentOrNull?.let { url ->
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
        val browseId = endpoint["browseId"]?.jsonPrimitive?.contentOrNull ?: return null
        val pageType = ((endpoint["browseEndpointContextSupportedConfigs"] as? JsonObject)
            ?.get("browseEndpointContextMusicConfig") as? JsonObject)
            ?.get("pageType")?.jsonPrimitive?.contentOrNull
        return browseId to pageType
    }

    /** musicResponsiveListItemRenderer -> Song (only when it has a videoId). */
    private fun parseListItem(obj: JsonObject): Song? {
        val renderer = obj["musicResponsiveListItemRenderer"] as? JsonObject ?: return null
        val videoId = ((renderer["playlistItemData"] as? JsonObject)
            ?.get("videoId")?.jsonPrimitive?.contentOrNull)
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
                val text = run["text"]?.jsonPrimitive?.contentOrNull ?: return@forEach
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
                watch?.get("videoId")?.jsonPrimitive?.contentOrNull?.let { found = it }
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
            ?.get("videoId")?.jsonPrimitive?.contentOrNull) != null ||
            findVideoId(renderer) != null
        if (hasVideo) return null
        val endpoint = (renderer["navigationEndpoint"] as? JsonObject)
            ?.get("browseEndpoint") as? JsonObject ?: return null
        val browseId = endpoint["browseId"]?.jsonPrimitive?.contentOrNull ?: return null
        val pageType = ((endpoint["browseEndpointContextSupportedConfigs"] as? JsonObject)
            ?.get("browseEndpointContextMusicConfig") as? JsonObject)
            ?.get("pageType")?.jsonPrimitive?.contentOrNull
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
                browseId.startsWith("OLAK") -> {
                val year = parts.firstOrNull { it.matches(Regex("\\d{4}")) }
                val artist = parts.firstOrNull {
                    it != "Album" && it != "Single" && it != "EP" &&
                        !it.matches(Regex("\\d{4}"))
                } ?: ""
                AlbumItem(browseId, title, artist, year, artwork) to null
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
            ?.get("videoId")?.jsonPrimitive?.contentOrNull
            ?: (renderer["playlistItemData"] as? JsonObject)
                ?.get("videoId")?.jsonPrimitive?.contentOrNull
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
        val browseId = endpoint["browseId"]?.jsonPrimitive?.contentOrNull ?: return null
        val pageType = ((endpoint["browseEndpointContextSupportedConfigs"] as? JsonObject)
            ?.get("browseEndpointContextMusicConfig") as? JsonObject)
            ?.get("pageType")?.jsonPrimitive?.contentOrNull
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
                Triple(AlbumItem(browseId, title, artist, year, artwork), null, null)
            }
            // Playlist / mix / chart card.
            browseId.startsWith("VL") || browseId.startsWith("PL") ||
                browseId.startsWith("RD") || browseId.startsWith("OLAK") ->
                Triple(AlbumItem(browseId, title, subtitle, null, artwork), null, null)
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
        )
        val CLIENT_VISIONOS = Client(
            label = "VISIONOS",
            name = "VISIONOS",
            version = "1.02",
            id = "101",
            userAgent = "com.google.ios.youtube/1.02 (RealityDevice17,1; U; visionOS 2_3)",
            osName = "visionOS",
            osVersion = "2.3.21O5565d",
            deviceMake = "Apple",
            deviceModel = "RealityDevice17,1",
            loginSupported = false,
            useSts = false,
        )
        val CLIENT_VISIONOS_104 = CLIENT_VISIONOS.copy(
            label = "VISIONOS2",
            version = "1.04",
            userAgent = "com.google.visionos.youtube/1.04(RealityDevice17,1; U; " +
                "CPU visionOS 26_6_0 like Mac OS X; US)",
            osVersion = "26.6.0.23O770",
        )
        val CLIENT_VISIONOS_SAFARI = CLIENT_VISIONOS.copy(
            label = "VISIONOS-Safari",
            osVersion = "26.5.23O471",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) " +
                "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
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
