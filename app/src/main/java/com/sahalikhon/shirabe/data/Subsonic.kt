package com.sahalikhon.shirabe.data

import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/**
 * Navidrome / Subsonic client (feature 18), own implementation of
 * the public Subsonic REST API (subsonic.org/pages/api.jsp):
 * token+salt auth `t = md5(password + salt)`, `f=json`, endpoints
 * ping / search3 / getAlbumList2 / getAlbum / stream.view /
 * getCoverArt.view. The password itself is never sent and never
 * logged; stream/cover URLs carry only the salted token and are
 * kept in memory (see [Song.streamUrl]).
 *
 * Cleartext http servers are accepted only because many home
 * Navidrome setups are LAN-only http; the manifest disables
 * cleartext app-wide, so an http:// server will fail with a clear
 * message telling the user to use https (e.g. a reverse proxy).
 * Actually: to make LAN servers usable we do NOT flip the global
 * cleartext flag (that would weaken every other request); https is
 * required and the error says so.
 */
object Subsonic {

    data class Server(val baseUrl: String, val user: String, val password: String) {
        val isConfigured: Boolean
            get() = baseUrl.isNotBlank() && user.isNotBlank() &&
                password.isNotEmpty()
    }

    class SubsonicException(message: String) : Exception(message)

    data class Album(
        val id: String,
        val title: String,
        val artist: String,
        val year: String?,
        val coverArtId: String?,
        val songCount: Int,
    )

    data class SearchResult(
        val songs: List<Song> = emptyList(),
        val albums: List<Album> = emptyList(),
    )

    private val http = appHttpClient(connectTimeoutSec = 10, readTimeoutSec = 20)
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    fun serverFrom(prefs: Settings.Prefs): Server = Server(
        baseUrl = prefs.subsonicUrl.trim().trimEnd('/'),
        user = prefs.subsonicUser.trim(),
        password = prefs.subsonicPassword,
    )

    /** Random salt, at least 6 chars per the API spec (we use 16 hex). */
    internal fun newSalt(): String {
        val bytes = ByteArray(8)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** t = md5(password + salt), lowercase hex, UTF-8 (API spec). */
    internal fun authToken(password: String, salt: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest((password + salt).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Authenticated REST URL. [salt] is injectable for tests; real
     * calls use a fresh random salt per request.
     */
    internal fun buildUrl(
        server: Server,
        method: String,
        params: Map<String, String> = emptyMap(),
        salt: String = newSalt(),
    ): String {
        val base = server.baseUrl.trimEnd('/')
        val url = "$base/rest/$method.view".toHttpUrlOrNull()
            ?: throw SubsonicException(
                "Server address is not a valid URL. Example: " +
                    "https://music.example.com",
            )
        val builder = url.newBuilder()
            .addQueryParameter("u", server.user)
            .addQueryParameter("t", authToken(server.password, salt))
            .addQueryParameter("s", salt)
            .addQueryParameter("v", "1.16.1")
            .addQueryParameter("c", "Shirabe")
            .addQueryParameter("f", "json")
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build().toString()
    }

    /** Playable stream URL for a server song id (in-memory only). */
    fun streamUrl(server: Server, serverSongId: String): String =
        buildUrl(server, "stream", mapOf("id" to serverSongId))

    fun coverUrl(server: Server, coverArtId: String?): String? =
        coverArtId?.takeIf { it.isNotBlank() }?.let {
            buildUrl(server, "getCoverArt", mapOf("id" to it, "size" to "512"))
        }

    /** Song id inside the app: prefix + URL-encoded server id. */
    fun appSongId(serverSongId: String): String =
        Song.SUBSONIC_ID_PREFIX + encodeId(serverSongId)

    fun serverSongId(appSongId: String): String? =
        appSongId.removePrefix(Song.SUBSONIC_ID_PREFIX)
            .takeIf { appSongId.startsWith(Song.SUBSONIC_ID_PREFIX) && it.isNotBlank() }
            ?.let { decodeId(it) }

    internal fun encodeId(raw: String): String =
        java.net.URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    internal fun decodeId(encoded: String): String =
        runCatching { java.net.URLDecoder.decode(encoded, "UTF-8") }
            .getOrDefault(encoded)

    private fun requireConfigured(server: Server) {
        if (!server.isConfigured) {
            throw SubsonicException(
                "Add your Navidrome/Subsonic server, username and " +
                    "password first (below), then tap Test connection.",
            )
        }
        if (server.baseUrl.startsWith("http://")) {
            throw SubsonicException(
                "Shirabe needs an https:// server address (Android " +
                    "blocks plain http). Put Navidrome behind an " +
                    "HTTPS reverse proxy or tunnel and use that address.",
            )
        }
        if (!server.baseUrl.startsWith("https://")) {
            throw SubsonicException(
                "Server address must start with https:// — " +
                    "example: https://music.example.com",
            )
        }
    }

    /** One REST call; throws [SubsonicException] with a clear message. */
    private suspend fun call(
        server: Server,
        method: String,
        params: Map<String, String> = emptyMap(),
    ): JsonObject = withContext(Dispatchers.IO) {
        requireConfigured(server)
        val request = Request.Builder()
            .url(buildUrl(server, method, params))
            .header("User-Agent", "Shirabe")
            .build()
        val body = try {
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful && text.isBlank()) {
                    throw SubsonicException(
                        "Server answered ${response.code}. Check the " +
                            "server address and that Navidrome is running.",
                    )
                }
                text
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: SubsonicException) {
            throw error
        } catch (error: Exception) {
            throw SubsonicException(
                "Could not reach the server (${error.message ?: "network error"}). " +
                    "Check the address and your connection.",
            )
        }
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrNull()
            ?: throw SubsonicException(
                "The server did not answer like a Subsonic server. " +
                    "Check the address (no /app or /rest suffix needed).",
            )
        val response = root["subsonic-response"] as? JsonObject ?: root
        val status = response["status"]?.jsonPrimitive?.contentOrNull
        if (status == "failed") {
            val error = response["error"] as? JsonObject
            val code = error?.get("code")?.jsonPrimitive?.intOrNull
            val message = error?.get("message")?.jsonPrimitive?.contentOrNull
            throw SubsonicException(
                when (code) {
                    40 -> "Wrong username or password for this server."
                    41 -> "This server does not accept token login. " +
                        "Enable legacy/Subsonic authentication in " +
                        "Navidrome, or use an app password."
                    50 -> "This account is not allowed to do that on the server."
                    else -> message?.takeIf { it.isNotBlank() }
                        ?: "Server error (code ${code ?: "?"})."
                },
            )
        }
        response
    }

    /** Test connection; returns a friendly success line. */
    suspend fun ping(server: Server): String {
        val response = call(server, "ping")
        val type = response["type"]?.jsonPrimitive?.contentOrNull
        val version = response["serverVersion"]?.jsonPrimitive?.contentOrNull
        return buildString {
            append("Connected")
            if (!type.isNullOrBlank()) append(" to $type")
            if (!version.isNullOrBlank()) append(" $version")
            append(". Search or browse albums below.")
        }
    }

    suspend fun search(server: Server, query: String): SearchResult {
        val response = call(
            server, "search3",
            mapOf(
                "query" to query,
                "songCount" to "50",
                "albumCount" to "20",
                "artistCount" to "0",
            ),
        )
        val result = response["searchResult3"] as? JsonObject
            ?: return SearchResult()
        return SearchResult(
            songs = (result["song"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let { o -> songFrom(server, o) } },
            albums = (result["album"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let { o -> albumFrom(o) } },
        )
    }

    /** Browse: newest albums (getAlbumList2 type=newest). */
    suspend fun newestAlbums(server: Server, size: Int = 30): List<Album> {
        val response = call(
            server, "getAlbumList2",
            mapOf("type" to "newest", "size" to size.toString()),
        )
        val list = response["albumList2"] as? JsonObject ?: return emptyList()
        return (list["album"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let { o -> albumFrom(o) } }
    }

    suspend fun albumSongs(server: Server, albumId: String): List<Song> {
        val response = call(server, "getAlbum", mapOf("id" to albumId))
        val album = response["album"] as? JsonObject ?: return emptyList()
        return (album["song"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let { o -> songFrom(server, o) } }
    }

    private fun albumFrom(obj: JsonObject): Album? {
        val id = obj.str("id") ?: return null
        return Album(
            id = id,
            title = obj.str("name") ?: obj.str("title") ?: "Unknown album",
            artist = obj.str("artist") ?: "",
            year = obj["year"]?.jsonPrimitive?.intOrNull?.toString()
                ?: obj.str("year"),
            coverArtId = obj.str("coverArt"),
            songCount = obj["songCount"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }

    private fun songFrom(server: Server, obj: JsonObject): Song? {
        val serverId = obj.str("id") ?: return null
        return Song(
            id = appSongId(serverId),
            title = obj.str("title") ?: "Unknown",
            artist = obj.str("artist") ?: "",
            album = obj.str("album"),
            durationSec = obj["duration"]?.jsonPrimitive?.intOrNull ?: 0,
            artworkUrl = coverUrl(server, obj.str("coverArt")),
            format = obj.str("suffix")?.uppercase(),
            streamUrl = streamUrl(server, serverId),
        )
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}

/**
 * Rebuilds direct stream URLs after process death / queue restore,
 * where [Song.streamUrl] was deliberately not persisted.
 */
object DirectStreams {

    suspend fun streamUrl(song: Song, settings: Settings): String? {
        song.streamUrl?.takeIf { it.isNotBlank() }?.let { return it }
        if (song.id.startsWith(Song.ARCHIVE_ID_PREFIX)) {
            return ArchiveConcerts.streamUrlForAppId(song.id)
        }
        if (song.id.startsWith(Song.SUBSONIC_ID_PREFIX)) {
            val serverId = Subsonic.serverSongId(song.id) ?: return null
            val prefs = runCatching { settings.current() }.getOrNull()
                ?: return null
            val server = Subsonic.serverFrom(prefs)
            if (!server.isConfigured) return null
            return runCatching { Subsonic.streamUrl(server, serverId) }
                .getOrNull()
        }
        return null
    }
}
