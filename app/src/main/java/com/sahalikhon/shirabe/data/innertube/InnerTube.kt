package com.sahalikhon.shirabe.data.innertube

import com.sahalikhon.shirabe.data.AlbumItem
import com.sahalikhon.shirabe.data.AlbumPage
import com.sahalikhon.shirabe.data.ArtistItem
import com.sahalikhon.shirabe.data.ArtistPage
import com.sahalikhon.shirabe.data.SearchResults
import com.sahalikhon.shirabe.data.Shelf
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.StreamInfo
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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
 */
/** Why stream resolution failed, so the UI can say something useful. */
enum class StreamError { NETWORK, UNPLAYABLE, CIPHERED_ONLY, NO_FORMAT }

/** Typed stream-resolution result (success carries the playable stream). */
sealed interface StreamResult {
    data class Success(val info: StreamInfo) : StreamResult
    data class Failure(val error: StreamError) : StreamResult
}

class InnerTube(private val cookieProvider: suspend () -> String = { "" }) {

    private val http = OkHttpClient.Builder().build()
    private val json = Json { ignoreUnknownKeys = true }

    // ------------------------------------------------------------------ API

    suspend fun home(): List<Shelf> {
        val root = post("browse", buildJsonObject { put("browseId", "FEmusic_home") })
            ?: return emptyList()
        val shelves = mutableListOf<Shelf>()
        walk(root) { obj ->
            val shelf = obj["musicCarouselShelfRenderer"]?.jsonObject
                ?: obj["musicShelfRenderer"]?.jsonObject ?: return@walk
            val title = shelf["header"]?.let { runsText(findFirst(it, "title")) }
                ?: runsText(shelf["title"]) ?: return@walk
            val songs = mutableListOf<Song>()
            val albums = mutableListOf<AlbumItem>()
            val artists = mutableListOf<ArtistItem>()
            walk(shelf) { item ->
                parseListItem(item)?.let { songs.add(it) }
                parseTwoRow(item)?.let { (album, artist) ->
                    album?.let { albums.add(it) }
                    artist?.let { artists.add(it) }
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

    suspend fun search(query: String): SearchResults {
        if (query.isBlank()) return SearchResults()
        val songs = searchFiltered(query, PARAM_SONGS).first
        val albums = searchFiltered(query, PARAM_ALBUMS).second
        val artists = searchFiltered(query, PARAM_ARTISTS).third
        if (songs.isEmpty() && albums.isEmpty() && artists.isEmpty()) {
            val all = searchFiltered(query, null)
            return SearchResults(all.first, all.second, all.third)
        }
        return SearchResults(songs, albums, artists)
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
            parseTwoRow(item)?.let { (album, artist) ->
                album?.let { albums.add(it) }
                artist?.let { artists.add(it) }
            }
        }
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
     * memory. Tries Android Music, Android, then WEB_REMIX (with a real,
     * cached signatureTimestamp — a stale/hardcoded sts makes WEB_REMIX
     * return UNPLAYABLE with no formats; approach adapted from Hibiki's
     * OnlineSts, GPL-3.0, credited in README). Ciphered formats are
     * skipped — Shirabe does not descramble signatures.
     */
    suspend fun streamResult(videoId: String, video: Boolean = false): StreamResult {
        val key = "$videoId|${if (video) "v" else "a"}"
        val now = System.currentTimeMillis()
        streamCache[key]?.let { cached ->
            if (cached.expiresAtMs > now) return StreamResult.Success(cached.info)
            streamCache.remove(key)
        }
        failureCache[key]?.let { (error, until) ->
            if (until > now) return StreamResult.Failure(error)
            failureCache.remove(key)
        }
        // Single-flight: concurrent callers for the same song share one job.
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
                    failureCache[key] = result.error to (System.currentTimeMillis() + backoff)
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

    private suspend fun resolveStream(videoId: String, video: Boolean): StreamResult {
        var sawNetwork = false
        var sawUnplayable = false
        var sawCiphered = false
        for (client in listOf(CLIENT_ANDROID_MUSIC, CLIENT_ANDROID, CLIENT_WEB_REMIX)) {
            // One retry per client on transport failure.
            var attempt = 0
            while (attempt < 2) {
                attempt++
                when (val outcome = streamWithClient(videoId, video, client)) {
                    is ClientOutcome.Ok -> return StreamResult.Success(outcome.info)
                    ClientOutcome.Network -> {
                        sawNetwork = true
                        if (attempt < 2) kotlinx.coroutines.delay(400) else break
                    }
                    ClientOutcome.Unplayable -> { sawUnplayable = true; break }
                    ClientOutcome.CipheredOnly -> { sawCiphered = true; break }
                    ClientOutcome.NoFormat -> break
                }
            }
        }
        return StreamResult.Failure(
            when {
                sawCiphered -> StreamError.CIPHERED_ONLY
                sawUnplayable -> StreamError.UNPLAYABLE
                sawNetwork -> StreamError.NETWORK
                else -> StreamError.NO_FORMAT
            },
        )
    }

    private sealed interface ClientOutcome {
        data class Ok(val info: StreamInfo) : ClientOutcome
        data object Network : ClientOutcome
        data object Unplayable : ClientOutcome
        data object CipheredOnly : ClientOutcome
        data object NoFormat : ClientOutcome
    }

    private data class CachedStream(val info: StreamInfo, val expiresAtMs: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val streamCache = ConcurrentHashMap<String, CachedStream>()
    private val failureCache = ConcurrentHashMap<String, Pair<StreamError, Long>>()
    private val inFlight = mutableMapOf<String, Deferred<StreamResult>>()

    /** Stream URLs carry an `expire` epoch; refresh a bit before it. */
    private fun expiryMs(url: String): Long {
        val expireSec = Regex("[?&]expire=(\d+)").find(url)
            ?.groupValues?.get(1)?.toLongOrNull()
        if (expireSec != null) {
            val until = expireSec * 1000 - System.currentTimeMillis() - 60_000
            if (until > 0) return until.coerceAtMost(6 * 60 * 60 * 1000L)
        }
        return 4 * 60 * 60 * 1000L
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
        val sts = if (client == CLIENT_WEB_REMIX) signatureTimestamp() else FALLBACK_STS
        val (root, httpCode) = postDetailed(
            "player",
            buildJsonObject {
                put("videoId", videoId)
                put("playbackContext", buildJsonObject {
                    putJsonObject("contentPlaybackContext") {
                        put("signatureTimestamp", sts)
                    }
                })
            },
            client = client,
        )
        if (root == null) {
            return if (httpCode == 0 || httpCode >= 500 || httpCode == 429) {
                ClientOutcome.Network
            } else {
                ClientOutcome.NoFormat
            }
        }
        val status = root["playabilityStatus"]?.jsonObject
            ?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != null && status != "OK") return ClientOutcome.Unplayable
        val streaming = root["streamingData"]?.jsonObject ?: return ClientOutcome.NoFormat

        data class Format(
            val url: String, val mime: String, val bitrate: Int,
            val height: Int, val hasAudio: Boolean, val hasVideo: Boolean,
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
                )
            }

        val adaptive = formats("adaptiveFormats")
        val progressive = formats("formats")
        val chosen = if (video) {
            progressive.filter { it.hasVideo && it.hasAudio }
                .maxByOrNull { it.height }
                ?: adaptive.filter { it.hasVideo }.maxByOrNull { it.height }
        } else {
            adaptive.filter { it.hasAudio && !it.hasVideo }.maxByOrNull { it.bitrate }
                ?: progressive.firstOrNull()
        }
        if (chosen == null) {
            return if (sawCiphered) ClientOutcome.CipheredOnly else ClientOutcome.NoFormat
        }
        return ClientOutcome.Ok(
            StreamInfo(chosen.url, chosen.mime, chosen.bitrate, video && chosen.hasVideo),
        )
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
        val name: String,
        val version: String,
        val id: String,
        val userAgent: String,
        val androidSdk: Int? = null,
    )

    private suspend fun post(
        endpoint: String,
        body: JsonObject,
        client: Client = CLIENT_WEB_REMIX,
    ): JsonObject? = postDetailed(endpoint, body, client).first

    /** Like [post] but also returns the HTTP status (0 = transport failure). */
    private suspend fun postDetailed(
        endpoint: String,
        body: JsonObject,
        client: Client = CLIENT_WEB_REMIX,
    ): Pair<JsonObject?, Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cookie = runCatching { cookieProvider() }.getOrDefault("")
            val payload = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", client.name)
                        put("clientVersion", client.version)
                        put("hl", "en")
                        put("gl", "US")
                        client.androidSdk?.let { put("androidSdkVersion", it) }
                    }
                    putJsonObject("user") { }
                }
                body.forEach { (k, v) -> put(k, v) }
            }
            val request = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/$endpoint?key=$API_KEY&prettyPrint=false")
                .header("Content-Type", "application/json")
                .header("X-Goog-Api-Format-Version", "2")
                .header("X-YouTube-Client-Name", client.id)
                .header("X-YouTube-Client-Version", client.version)
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("User-Agent", client.userAgent)
                .apply {
                    if (cookie.isNotBlank()) {
                        header("Cookie", cookie)
                        sapisidHash(cookie)?.let { header("Authorization", it) }
                    }
                }
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null to response.code
                val text = response.body?.string()
                    ?: return@runCatching null to response.code
                json.parseToJsonElement(text).jsonObject to response.code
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

    /** musicTwoRowItemRenderer -> (album, artist), one of them non-null. */
    private fun parseTwoRow(obj: JsonObject): Pair<AlbumItem?, ArtistItem?>? {
        val renderer = obj["musicTwoRowItemRenderer"] as? JsonObject ?: return null
        val title = runsText(renderer["title"]) ?: return null
        val subtitle = runsText(renderer["subtitle"]) ?: ""
        val endpoint = (renderer["navigationEndpoint"] as? JsonObject)
            ?.get("browseEndpoint") as? JsonObject ?: return null
        val browseId = endpoint["browseId"]?.jsonPrimitive?.contentOrNull ?: return null
        val pageType = ((endpoint["browseEndpointContextSupportedConfigs"] as? JsonObject)
            ?.get("browseEndpointContextMusicConfig") as? JsonObject)
            ?.get("pageType")?.jsonPrimitive?.contentOrNull
        val artwork = thumbnailUrl(renderer)
        return when {
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId.startsWith("UC") ->
                null to ArtistItem(browseId, title, artwork)
            pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId.startsWith("MPRE") -> {
                val parts = subtitle.split("•").map { it.trim() }
                val year = parts.firstOrNull { it.matches(Regex("\\d{4}")) }
                val artist = parts.firstOrNull {
                    it != "Album" && it != "Single" && it != "EP" && !it.matches(Regex("\\d{4}"))
                } ?: ""
                AlbumItem(browseId, title, artist, year, artwork) to null
            }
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

        val CLIENT_WEB_REMIX = Client(
            name = "WEB_REMIX",
            version = "1.20241202.01.00",
            id = "67",
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        )
        val CLIENT_ANDROID_MUSIC = Client(
            name = "ANDROID_MUSIC",
            version = "7.27.52",
            id = "21",
            userAgent = "com.google.android.apps.youtube.music/7.27.52 (Linux; U; Android 14) gzip",
            androidSdk = 34,
        )
        const val MAX_CACHE_ENTRIES = 64
        // Last-known-good signatureTimestamp fallback (see signatureTimestamp()).
        const val FALLBACK_STS = 20802

        val CLIENT_ANDROID = Client(
            name = "ANDROID",
            version = "19.47.53",
            id = "3",
            userAgent = "com.google.android.youtube/19.47.53 (Linux; U; Android 14) gzip",
            androidSdk = 34,
        )
    }
}
