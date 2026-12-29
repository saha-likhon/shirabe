package com.sahalikhon.shirabe.data

import com.sahalikhon.shirabe.data.innertube.InnerTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import kotlin.coroutines.coroutineContext

/**
 * Playlist import (feature 16): paste a public playlist/album link
 * from Spotify, Apple Music, Deezer, Tidal or JioSaavn, or import a
 * CSV file. Track title/artist pairs are read with free/unofficial
 * public routes (no API keys, no account login), then matched
 * against Shirabe's own search and saved as a local playlist.
 *
 * Routes (own implementation, ideas from public docs):
 *  - Spotify: the public embed page (__NEXT_DATA__ JSON, up to
 *    ~100 tracks) + oEmbed for the playlist name.
 *  - Deezer: public api.deezer.com (no auth for catalogue reads).
 *  - Apple Music: server-rendered page JSON-LD / serialized data.
 *  - Tidal: public playlist page scrape; Tidal's API needs OAuth,
 *    so this is best-effort and errors say so.
 *  - JioSaavn: the web API playlist.getDetails (same unofficial
 *    route the fallback streamer already uses).
 * Private playlists cannot be read by any of these routes; the
 * error message tells the user to make it public or use CSV.
 */
object PlaylistImport {

    data class ImportTrack(
        val title: String,
        val artist: String,
        val album: String? = null,
        val durationSec: Int = 0,
    )

    data class ImportedPlaylist(
        val name: String,
        val source: String,
        val tracks: List<ImportTrack>,
    )

    class ImportException(message: String) : Exception(message)

    enum class Source { SPOTIFY, APPLE, DEEZER, TIDAL, JIOSAAVN, UNKNOWN }

    private val http = appHttpClient(connectTimeoutSec = 10, readTimeoutSec = 25)
    private val json = Json { ignoreUnknownKeys = true }

    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    /** Which service a pasted link belongs to (pure, unit-tested). */
    internal fun detectSource(link: String): Source {
        val text = link.trim().lowercase()
        return when {
            "open.spotify.com" in text || text.startsWith("spotify:") ->
                Source.SPOTIFY
            "music.apple.com" in text -> Source.APPLE
            "deezer.com" in text || "deezer.page.link" in text ->
                Source.DEEZER
            "tidal.com" in text -> Source.TIDAL
            "jiosaavn.com" in text -> Source.JIOSAAVN
            else -> Source.UNKNOWN
        }
    }

    /** Spotify playlist/album/track id from a link or URI. */
    internal fun spotifyId(link: String): Pair<String, String>? {
        val match = Regex(
            """(?:open\.spotify\.com/(?:intl-[a-z-]+/)?(?:embed/)?|spotify:)(playlist|album|track)[/:]([A-Za-z0-9]{10,})""",
        ).find(link.trim()) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    /** Deezer playlist/album/track numeric id from a link. */
    internal fun deezerId(link: String): Pair<String, String>? {
        val match = Regex(
            """deezer\.com/(?:[a-z]{2}/)?(playlist|album|track)/(\d+)""",
        ).find(link.trim().lowercase()) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    /** Tidal playlist/album/track id (UUID for playlists). */
    internal fun tidalId(link: String): Pair<String, String>? {
        val match = Regex(
            """tidal\.com/(?:browse/)?(playlist|album|track)/([A-Za-z0-9-]+)""",
        ).find(link.trim().lowercase()) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    /** JioSaavn list token: last path segment of a playlist link. */
    internal fun jioSaavnToken(link: String): String? {
        val clean = link.trim().substringBefore('?').trimEnd('/')
        if ("jiosaavn.com" !in clean.lowercase()) return null
        val token = clean.substringAfterLast('/', "")
        return token.takeIf { it.length >= 6 && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' } }
    }

    suspend fun fetchFromLink(link: String): ImportedPlaylist {
        val trimmed = link.trim()
        if (trimmed.isBlank()) {
            throw ImportException("Paste a playlist link first.")
        }
        return withContext(Dispatchers.IO) {
            when (detectSource(trimmed)) {
                Source.SPOTIFY -> fetchSpotify(trimmed)
                Source.DEEZER -> fetchDeezer(trimmed)
                Source.APPLE -> fetchApple(trimmed)
                Source.TIDAL -> fetchTidal(trimmed)
                Source.JIOSAAVN -> fetchJioSaavn(trimmed)
                Source.UNKNOWN -> throw ImportException(
                    "That link is not from Spotify, Apple Music, " +
                        "Deezer, Tidal or JioSaavn. Paste a public " +
                        "playlist link, or import a CSV file instead.",
                )
            }
        }
    }

    // ---- Spotify: embed page __NEXT_DATA__ -------------------------

    private fun fetchSpotify(link: String): ImportedPlaylist {
        val (kind, id) = spotifyId(link) ?: throw ImportException(
            "Could not read a Spotify playlist/album id from that link.",
        )
        val html = getText("https://open.spotify.com/embed/$kind/$id")
            ?: throw ImportException(
                "Spotify did not answer. The playlist may be " +
                    "private — make it public and try again.",
            )
        val tracks = parseSpotifyEmbed(html)
        if (tracks.isEmpty()) {
            throw ImportException(
                "No tracks found in that Spotify link. Make sure " +
                    "the playlist is public, then try again.",
            )
        }
        val name = spotifyOEmbedTitle(link) ?: "Imported from Spotify"
        return ImportedPlaylist(name, "Spotify", tracks)
    }

    /**
     * Extract track title/artist pairs from the embed page JSON.
     * The shape changes over time, so this walks the whole JSON
     * tree collecting objects that look like tracks (title/name +
     * subtitle/artists) instead of depending on one exact path.
     */
    internal fun parseSpotifyEmbed(html: String): List<ImportTrack> {
        val jsonText = extractScriptJson(html, "__NEXT_DATA__")
            ?: return emptyList()
        val root = runCatching { json.parseToJsonElement(jsonText) }
            .getOrNull() ?: return emptyList()
        val found = LinkedHashMap<String, ImportTrack>()
        fun walk(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    val uri = element.str("uri")
                    val title = element.str("title") ?: element.str("name")
                    val subtitle = element.str("subtitle")
                    val artists = (element["artists"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonObject)?.str("name") }
                        ?.joinToString(", ")
                    val isTrack = uri?.startsWith("spotify:track:") == true ||
                        (subtitle != null && element["duration"] != null)
                    if (isTrack && !title.isNullOrBlank()) {
                        val artist = artists?.takeIf { it.isNotBlank() }
                            ?: subtitle.orEmpty()
                        val durationMs = element["duration"]
                            ?.jsonPrimitive?.intOrNull ?: 0
                        val key = uri ?: "$title|$artist"
                        found.putIfAbsent(
                            key,
                            ImportTrack(
                                title = decodeEntities(title),
                                artist = decodeEntities(artist),
                                durationSec = durationMs / 1000,
                            ),
                        )
                    }
                    element.values.forEach(::walk)
                }
                is JsonArray -> element.forEach(::walk)
                else -> Unit
            }
        }
        walk(root)
        return found.values.toList()
    }

    private fun spotifyOEmbedTitle(link: String): String? {
        val url = "https://open.spotify.com/oembed".toHttpUrlOrNull()
            ?.newBuilder()?.addQueryParameter("url", link)?.build()
            ?.toString() ?: return null
        val root = getJson(url) ?: return null
        return root.str("title")?.let(::decodeEntities)
    }

    // ---- Deezer: public API ----------------------------------------

    private fun fetchDeezer(link: String): ImportedPlaylist {
        val (kind, id) = deezerId(link) ?: throw ImportException(
            "Could not read a Deezer playlist/album id from that " +
                "link. Open the playlist in a browser and copy the " +
                "deezer.com link (short links cannot be read).",
        )
        val meta = getJson("https://api.deezer.com/$kind/$id")
            ?: throw ImportException(
                "Deezer did not answer. The playlist may be " +
                    "private — make it public and try again.",
            )
        if (meta["error"] != null) {
            throw ImportException(
                "Deezer could not find that $kind. It may be " +
                    "private or removed.",
            )
        }
        val name = meta.str("title") ?: "Imported from Deezer"
        val tracks = mutableListOf<ImportTrack>()
        var next: String? =
            "https://api.deezer.com/$kind/$id/tracks?limit=100"
        var pages = 0
        while (next != null && pages < 10) {
            pages++
            val page = getJson(next) ?: break
            val data = page["data"] as? JsonArray ?: break
            data.forEach { element ->
                val obj = element as? JsonObject ?: return@forEach
                val title = obj.str("title") ?: return@forEach
                tracks += ImportTrack(
                    title = decodeEntities(title),
                    artist = (obj["artist"] as? JsonObject)
                        ?.str("name")?.let(::decodeEntities).orEmpty(),
                    album = (obj["album"] as? JsonObject)?.str("title"),
                    durationSec = obj["duration"]?.jsonPrimitive
                        ?.intOrNull ?: 0,
                )
            }
            next = page.str("next")
        }
        if (tracks.isEmpty() && kind == "track") {
            meta.str("title")?.let { title ->
                tracks += ImportTrack(
                    title = decodeEntities(title),
                    artist = (meta["artist"] as? JsonObject)
                        ?.str("name").orEmpty(),
                    durationSec = meta["duration"]?.jsonPrimitive
                        ?.intOrNull ?: 0,
                )
            }
        }
        if (tracks.isEmpty()) {
            throw ImportException(
                "No tracks found in that Deezer link. Make sure " +
                    "the playlist is public.",
            )
        }
        return ImportedPlaylist(name, "Deezer", tracks)
    }

    // ---- Apple Music: page JSON-LD / serialized data ---------------

    private fun fetchApple(link: String): ImportedPlaylist {
        val html = getText(link.substringBefore('?'))
            ?: throw ImportException(
                "Apple Music did not answer. Check the link and " +
                    "that the playlist is public.",
            )
        val tracks = parseApplePage(html)
        if (tracks.isEmpty()) {
            throw ImportException(
                "No tracks found in that Apple Music link. Make " +
                    "sure it is a public playlist or album link.",
            )
        }
        val name = Regex("""<title>([^<]+)</title>""").find(html)
            ?.groupValues?.get(1)
            ?.substringBefore(" - Playlist")
            ?.substringBefore(" - Album")
            ?.substringBefore(" on Apple Music")
            ?.let(::decodeEntities)?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Imported from Apple Music"
        return ImportedPlaylist(name, "Apple Music", tracks)
    }

    internal fun parseApplePage(html: String): List<ImportTrack> {
        // JSON-LD MusicPlaylist/MusicAlbum track lists first.
        val ldTracks = mutableListOf<ImportTrack>()
        Regex(
            """<script[^>]*type="application/ld\+json"[^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        ).findAll(html).forEach { match ->
            val root = runCatching {
                json.parseToJsonElement(match.groupValues[1].trim())
            }.getOrNull() ?: return@forEach
            collectAppleTracks(root, ldTracks)
        }
        if (ldTracks.isNotEmpty()) {
            return ldTracks.distinctBy { it.title + "|" + it.artist }
        }
        // Fallback: serialized-server-data trackLockup objects.
        val serialized = extractScriptJson(html, "serialized-server-data")
            ?: return emptyList()
        val root = runCatching { json.parseToJsonElement(serialized) }
            .getOrNull() ?: return emptyList()
        val found = LinkedHashMap<String, ImportTrack>()
        fun walk(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    val title = element.str("title")
                    val artist = element.str("artistName")
                        ?: element.str("subtitle")
                    if (!title.isNullOrBlank() && !artist.isNullOrBlank() &&
                        (element["trackId"] != null ||
                            element["id"]?.jsonPrimitive?.contentOrNull
                                ?.all { it.isDigit() } == true)
                    ) {
                        found.putIfAbsent(
                            "$title|$artist",
                            ImportTrack(
                                decodeEntities(title),
                                decodeEntities(artist),
                            ),
                        )
                    }
                    element.values.forEach(::walk)
                }
                is JsonArray -> element.forEach(::walk)
                else -> Unit
            }
        }
        walk(root)
        return found.values.toList()
    }

    private fun collectAppleTracks(
        element: JsonElement,
        out: MutableList<ImportTrack>,
    ) {
        when (element) {
            is JsonObject -> {
                val type = element.str("@type")
                if (type == "MusicRecording") {
                    val title = element.str("name")
                    val artist = when (val by = element["byArtist"]) {
                        is JsonObject -> by.str("name")
                        is JsonArray -> by.mapNotNull {
                            (it as? JsonObject)?.str("name")
                        }.joinToString(", ")
                        else -> null
                    }
                    if (!title.isNullOrBlank()) {
                        out += ImportTrack(
                            decodeEntities(title),
                            decodeEntities(artist.orEmpty()),
                        )
                    }
                }
                element.values.forEach { collectAppleTracks(it, out) }
            }
            is JsonArray -> element.forEach { collectAppleTracks(it, out) }
            else -> Unit
        }
    }

    // ---- Tidal: public page scrape (best effort) -------------------

    private fun fetchTidal(link: String): ImportedPlaylist {
        val (kind, id) = tidalId(link) ?: throw ImportException(
            "Could not read a Tidal playlist/album id from that link.",
        )
        val html = getText("https://tidal.com/browse/$kind/$id")
            ?: getText(link)
            ?: throw ImportException(
                "Tidal did not answer. Tidal only exposes public " +
                    "playlists on the web — make it public, or " +
                    "export a CSV from Tidal and import that.",
            )
        val tracks = parseTidalPage(html)
        if (tracks.isEmpty()) {
            throw ImportException(
                "No tracks could be read from that Tidal link " +
                    "(Tidal's API needs a login, so public-page " +
                    "reading is best-effort). Export the playlist " +
                    "as CSV and import the file instead.",
            )
        }
        val name = Regex("""<title>([^<]+)</title>""").find(html)
            ?.groupValues?.get(1)?.substringBefore(" - TIDAL")
            ?.let(::decodeEntities)?.trim()
            ?.takeIf { it.isNotBlank() } ?: "Imported from Tidal"
        return ImportedPlaylist(name, "Tidal", tracks)
    }

    internal fun parseTidalPage(html: String): List<ImportTrack> {
        val found = LinkedHashMap<String, ImportTrack>()
        // __NEXT_DATA__ / embedded JSON with track objects.
        val jsonText = extractScriptJson(html, "__NEXT_DATA__")
        if (jsonText != null) {
            val root = runCatching { json.parseToJsonElement(jsonText) }
                .getOrNull()
            if (root != null) {
                fun walk(element: JsonElement) {
                    when (element) {
                        is JsonObject -> {
                            val title = element.str("title")
                            val artist = (element["artist"] as? JsonObject)
                                ?.str("name")
                                ?: (element["artists"] as? JsonArray)
                                    ?.mapNotNull {
                                        (it as? JsonObject)?.str("name")
                                    }?.joinToString(", ")
                            val looksTrack = element["duration"] != null &&
                                (element["album"] != null ||
                                    element["trackNumber"] != null)
                            if (looksTrack && !title.isNullOrBlank() &&
                                !artist.isNullOrBlank()
                            ) {
                                found.putIfAbsent(
                                    "$title|$artist",
                                    ImportTrack(
                                        decodeEntities(title),
                                        decodeEntities(artist),
                                        durationSec = element["duration"]
                                            ?.jsonPrimitive?.intOrNull ?: 0,
                                    ),
                                )
                            }
                            element.values.forEach(::walk)
                        }
                        is JsonArray -> element.forEach(::walk)
                        else -> Unit
                    }
                }
                walk(root)
            }
        }
        if (found.isNotEmpty()) return found.values.toList()
        // JSON-LD fallback.
        val ld = mutableListOf<ImportTrack>()
        Regex(
            """<script[^>]*type="application/ld\+json"[^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        ).findAll(html).forEach { match ->
            val root = runCatching {
                json.parseToJsonElement(match.groupValues[1].trim())
            }.getOrNull() ?: return@forEach
            collectAppleTracks(root, ld)
        }
        return ld.distinctBy { it.title + "|" + it.artist }
    }

    // ---- JioSaavn: web API playlist.getDetails ---------------------

    private fun fetchJioSaavn(link: String): ImportedPlaylist {
        val token = jioSaavnToken(link) ?: throw ImportException(
            "Could not read a JioSaavn playlist id from that link.",
        )
        // The token in a share link is not the numeric listid; the
        // page itself carries it. Resolve via the page first, then
        // call playlist.getDetails. If that fails, scrape titles.
        val listId = resolveJioSaavnListId(link, token)
        if (listId != null) {
            val url = "https://www.jiosaavn.com/api.php".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("__call", "playlist.getDetails")
                ?.addQueryParameter("_format", "json")
                ?.addQueryParameter("_marker", "0")
                ?.addQueryParameter("api_version", "4")
                ?.addQueryParameter("ctx", "web6dot0")
                ?.addQueryParameter("listid", listId)
                ?.build()?.toString()
            val root = url?.let { getJson(it) }
            val songs = (root?.get("songs") as? JsonArray).orEmpty()
            val tracks = songs.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val title = obj.str("title") ?: obj.str("song")
                    ?: return@mapNotNull null
                val more = obj["more_info"] as? JsonObject
                val artist = more?.str("primary_artists")
                    ?: obj.str("primary_artists")
                    ?: obj.str("subtitle").orEmpty()
                ImportTrack(
                    title = decodeEntities(title),
                    artist = decodeEntities(artist),
                    album = more?.str("album")?.let(::decodeEntities),
                    durationSec = (more?.str("duration")
                        ?: obj.str("duration"))?.toIntOrNull() ?: 0,
                )
            }
            if (tracks.isNotEmpty()) {
                val name = root?.str("listname")?.let(::decodeEntities)
                    ?: "Imported from JioSaavn"
                return ImportedPlaylist(name, "JioSaavn", tracks)
            }
        }
        throw ImportException(
            "No tracks could be read from that JioSaavn link. " +
                "Make sure it is a public playlist link.",
        )
    }

    private fun resolveJioSaavnListId(link: String, token: String): String? {
        if (token.all { it.isDigit() }) return token
        val html = getText(link.substringBefore('?')) ?: return null
        // listid appears in the page's embedded JSON.
        return Regex(""""listid"\s*:\s*"?(\d{4,})""").find(html)
            ?.groupValues?.get(1)
            ?: Regex("""playlist\.getDetails[^"]*listid=(\d+)""")
                .find(html)?.groupValues?.get(1)
    }

    // ---- CSV ---------------------------------------------------------

    /**
     * Parse CSV text into tracks. Flexible: header row with
     * title/track/name + artist columns in any order (extra columns
     * ignored, album/duration used when present), or headerless
     * "title,artist" rows. Quoted fields with commas are handled.
     * Also accepts "Artist - Title" single-column rows.
     */
    internal fun parseCsv(text: String): List<ImportTrack> {
        val rows = parseCsvRows(text.removePrefix("\uFEFF"))
            .filter { row -> row.any { it.isNotBlank() } }
        if (rows.isEmpty()) return emptyList()
        val header = rows.first().map { it.trim().lowercase() }
        val titleIdx = header.indexOfFirst {
            it in setOf("title", "track", "track title", "track name", "name", "song", "song title")
        }
        val artistIdx = header.indexOfFirst {
            it in setOf("artist", "artists", "artist name", "performer", "singer")
        }
        val albumIdx = header.indexOfFirst { it in setOf("album", "album name") }
        val durationIdx = header.indexOfFirst {
            it in setOf("duration", "duration (s)", "length", "time")
        }
        val hasHeader = titleIdx >= 0 || artistIdx >= 0
        val dataRows = if (hasHeader) rows.drop(1) else rows
        val tracks = mutableListOf<ImportTrack>()
        for (row in dataRows) {
            val title: String
            val artist: String
            if (hasHeader) {
                title = row.getOrNull(if (titleIdx >= 0) titleIdx else 0)
                    ?.trim().orEmpty()
                artist = if (artistIdx >= 0) {
                    row.getOrNull(artistIdx)?.trim().orEmpty()
                } else {
                    ""
                }
            } else if (row.size >= 2) {
                title = row[0].trim()
                artist = row[1].trim()
            } else {
                // Single column: "Artist - Title" or just a title.
                val single = row.firstOrNull()?.trim().orEmpty()
                val dash = single.indexOf(" - ")
                if (dash > 0) {
                    artist = single.substring(0, dash).trim()
                    title = single.substring(dash + 3).trim()
                } else {
                    title = single
                    artist = ""
                }
            }
            if (title.isBlank()) continue
            if (title.equals("title", true) &&
                artist.equals("artist", true)
            ) {
                continue
            }
            tracks += ImportTrack(
                title = title,
                artist = artist,
                album = if (albumIdx >= 0) {
                    row.getOrNull(albumIdx)?.trim()?.takeIf { it.isNotBlank() }
                } else {
                    null
                },
                durationSec = if (durationIdx >= 0) {
                    parseDuration(row.getOrNull(durationIdx))
                } else {
                    0
                },
            )
        }
        return tracks
    }

    internal fun parseDuration(raw: String?): Int {
        val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return 0
        value.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        value.toDoubleOrNull()?.let { return it.toInt().coerceAtLeast(0) }
        val parts = value.split(':').map { it.trim().toIntOrNull() ?: return 0 }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    /** Minimal RFC-4180 row parser (quotes, escaped quotes, CRLF). */
    internal fun parseCsvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        fun endField() {
            row += field.toString()
            field.clear()
        }
        fun endRow() {
            endField()
            rows += row
            row = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes -> when {
                    c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                        field.append('"'); i++
                    }
                    c == '"' -> inQuotes = false
                    else -> field.append(c)
                }
                c == '"' && field.isEmpty() -> inQuotes = true
                c == ',' -> endField()
                c == '\r' -> Unit
                c == '\n' -> endRow()
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    // ---- Matching into Shirabe -------------------------------------

    data class MatchResult(
        val matched: List<Song>,
        val unmatched: List<ImportTrack>,
    )

    /**
     * Match imported tracks via InnerTube search, best candidate by
     * title/artist similarity. Sequential with progress so a long
     * playlist shows honest progress and can be cancelled.
     */
    suspend fun matchTracks(
        innerTube: InnerTube,
        tracks: List<ImportTrack>,
        onProgress: (done: Int, total: Int, title: String) -> Unit,
    ): MatchResult {
        val matched = mutableListOf<Song>()
        val unmatched = mutableListOf<ImportTrack>()
        tracks.forEachIndexed { index, track ->
            coroutineContext.ensureActive()
            onProgress(index, tracks.size, track.title)
            val query = listOf(track.title, track.artist)
                .filter { it.isNotBlank() }.joinToString(" ")
            val results = runCatching { innerTube.search(query) }
                .getOrNull()?.songs.orEmpty()
            val best = results.maxByOrNull { candidate ->
                matchScore(track, candidate)
            }
            if (best != null && matchScore(track, best) >= 40) {
                matched += best
            } else {
                unmatched += track
            }
        }
        onProgress(tracks.size, tracks.size, "")
        return MatchResult(matched, unmatched)
    }

    internal fun matchScore(track: ImportTrack, candidate: Song): Int {
        val wantTitle = normalize(track.title)
        val gotTitle = normalize(candidate.title)
        var score = when {
            wantTitle.isBlank() -> 0
            wantTitle == gotTitle -> 60
            gotTitle.contains(wantTitle) || wantTitle.contains(gotTitle) -> 45
            else -> {
                val wantWords = wantTitle.split(' ').filter { it.length > 2 }
                if (wantWords.isEmpty()) {
                    0
                } else {
                    val hits = wantWords.count { it in gotTitle }
                    (hits * 40) / wantWords.size
                }
            }
        }
        val wantArtist = normalize(track.artist)
        val gotArtist = normalize(candidate.artist)
        if (wantArtist.isNotBlank() && gotArtist.isNotBlank()) {
            val firstArtist = wantArtist.split(',').first().trim()
            if (gotArtist.contains(firstArtist) ||
                firstArtist.contains(gotArtist)
            ) {
                score += 30
            }
        }
        if (track.durationSec > 0 && candidate.durationSec > 0) {
            val diff = kotlin.math.abs(track.durationSec - candidate.durationSec)
            if (diff <= 5) score += 10 else if (diff > 30) score -= 15
        }
        return score
    }

    internal fun normalize(text: String): String =
        decodeEntities(text).lowercase()
            .replace(Regex("""\(.*?\)|\[.*?]"""), " ")
            .replace(Regex("""[^a-z0-9\u0980-\u09FF ]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    // ---- HTTP helpers ------------------------------------------------

    private fun getText(url: String): String? = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null
            else response.body?.string()
        }
    } catch (_: Exception) {
        null
    }

    private fun getJson(url: String): JsonObject? {
        val text = getText(url) ?: return null
        return runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrNull()
    }

    internal fun extractScriptJson(html: String, id: String): String? {
        val pattern = Regex(
            """<script[^>]*id="$id"[^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        return pattern.find(html)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    internal fun decodeEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .trim()

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}
