package com.sahalikhon.shirabe.data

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
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * FLAC live concerts from the Internet Archive (feature 19), own
 * implementation over the public Archive APIs:
 *  - Search: https://archive.org/advancedsearch.php (Solr JSON),
 *    scoped to the Live Music Archive (`collection:etree`,
 *    mediatype:etree) so results are concert recordings.
 *  - Files: https://archive.org/metadata/<identifier> lists files;
 *    FLAC files become playable songs.
 *  - Stream/download: https://archive.org/download/<id>/<file>
 *    (redirects to the storage host; ExoPlayer/OkHttp follow it).
 *
 * Only recordings the Archive hosts are listed; Shirabe adds no
 * content of its own. Downloads reuse DownloadManager via the
 * song's direct stream URL.
 */
object ArchiveConcerts {

    data class Concert(
        val identifier: String,
        val title: String,
        val creator: String,
        val date: String?,
        val downloads: Int,
    ) {
        val artworkUrl: String
            get() = "https://archive.org/services/img/" +
                Subsonic.encodeId(identifier)
    }

    class ArchiveException(message: String) : Exception(message)

    private val http = appHttpClient(connectTimeoutSec = 10, readTimeoutSec = 25)
    private val json = Json { ignoreUnknownKeys = true }

    /** App song id: archive:<enc identifier>::<enc file name>. */
    fun appSongId(identifier: String, fileName: String): String =
        Song.ARCHIVE_ID_PREFIX + Subsonic.encodeId(identifier) +
            "::" + Subsonic.encodeId(fileName)

    /** Rebuild the public download URL from an app song id. */
    fun streamUrlForAppId(appSongId: String): String? {
        if (!appSongId.startsWith(Song.ARCHIVE_ID_PREFIX)) return null
        val rest = appSongId.removePrefix(Song.ARCHIVE_ID_PREFIX)
        val parts = rest.split("::", limit = 2)
        if (parts.size != 2) return null
        val identifier = Subsonic.decodeId(parts[0])
        val fileName = Subsonic.decodeId(parts[1])
        if (identifier.isBlank() || fileName.isBlank()) return null
        return downloadUrl(identifier, fileName)
    }

    fun downloadUrl(identifier: String, fileName: String): String =
        "https://archive.org/download/" +
            Subsonic.encodeId(identifier) + "/" +
            fileName.split('/').joinToString("/") { Subsonic.encodeId(it) }

    /**
     * Search live concerts. Empty [query] browses the most
     * downloaded recordings. Query text is Solr-escaped so user
     * input cannot break out of the collection scope.
     */
    suspend fun search(query: String, rows: Int = 30): List<Concert> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            val solr = if (trimmed.isBlank()) {
                "collection:etree AND mediatype:etree"
            } else {
                "collection:etree AND mediatype:etree AND (" +
                    "title:(${escapeSolr(trimmed)}) OR " +
                    "creator:(${escapeSolr(trimmed)}))"
            }
            val url = "https://archive.org/advancedsearch.php".toHttpUrl()
                .newBuilder()
                .addQueryParameter("q", solr)
                .addQueryParameter("fl[]", "identifier")
                .addQueryParameter("fl[]", "title")
                .addQueryParameter("fl[]", "creator")
                .addQueryParameter("fl[]", "date")
                .addQueryParameter("fl[]", "downloads")
                .addQueryParameter("sort[]", "downloads desc")
                .addQueryParameter("rows", rows.coerceIn(1, 50).toString())
                .addQueryParameter("page", "1")
                .addQueryParameter("output", "json")
                .build()
            val root = getJson(url.toString())
                ?: throw ArchiveException(
                    "Internet Archive search failed. Check your " +
                        "connection and try again.",
                )
            val docs = (root["response"] as? JsonObject)
                ?.get("docs") as? JsonArray ?: return@withContext emptyList()
            docs.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val identifier = obj.str("identifier")
                    ?: return@mapNotNull null
                Concert(
                    identifier = identifier,
                    title = obj.str("title") ?: identifier,
                    creator = obj.strOrFirst("creator") ?: "Unknown artist",
                    date = obj.str("date")?.take(10),
                    downloads = obj["downloads"]?.jsonPrimitive?.intOrNull ?: 0,
                )
            }
        }

    /**
     * FLAC tracks of one concert. Falls back to other lossless/
     * high-quality audio (SHN/WAV/OGG/MP3) only when the item has
     * no FLAC, and says so via [Song.format].
     */
    suspend fun tracks(concert: Concert): List<Song> =
        withContext(Dispatchers.IO) {
            val url = "https://archive.org/metadata/" +
                Subsonic.encodeId(concert.identifier)
            val root = getJson(url)
                ?: throw ArchiveException(
                    "Could not load this concert's files from the " +
                        "Internet Archive. Try again in a moment.",
                )
            val files = root["files"] as? JsonArray ?: emptyList()
            val audio = files.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val name = obj.str("name") ?: return@mapNotNull null
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in AUDIO_EXTENSIONS) return@mapNotNull null
                // Skip derived/preview duplicates the Archive adds.
                if (name.contains("_vbr", ignoreCase = true)) {
                    return@mapNotNull null
                }
                Triple(obj, name, ext)
            }
            val flac = audio.filter { it.third == "flac" }
            val chosen = flac.ifEmpty { audio }
            chosen.map { (obj, name, ext) ->
                Song(
                    id = appSongId(concert.identifier, name),
                    title = obj.str("title")
                        ?: name.substringAfterLast('/')
                            .substringBeforeLast('.')
                            .replace('_', ' '),
                    artist = obj.str("creator") ?: concert.creator,
                    album = concert.title,
                    durationSec = parseLengthSec(obj.str("length")),
                    artworkUrl = concert.artworkUrl,
                    format = ext.uppercase(),
                    streamUrl = downloadUrl(concert.identifier, name),
                )
            }.sortedBy { it.title.lowercase() }
        }

    private val AUDIO_EXTENSIONS =
        setOf("flac", "shn", "wav", "ogg", "mp3", "m4a")

    /** Archive "length" is seconds ("123.45") or "mm:ss"/"hh:mm:ss". */
    internal fun parseLengthSec(raw: String?): Int {
        val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return 0
        value.toDoubleOrNull()?.let { return it.toInt().coerceAtLeast(0) }
        val parts = value.split(':').map { it.toIntOrNull() ?: return 0 }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    internal fun escapeSolr(text: String): String =
        text.replace(Regex("""([+\-&|!(){}\[\]^"~*?:\\/])"""), """\\$1""")

    private fun getJson(url: String): JsonObject? = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Shirabe (Android)")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            runCatching { json.parseToJsonElement(body).jsonObject }
                .getOrNull()
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.strOrFirst(key: String): String? =
        str(key) ?: (this[key] as? JsonArray)?.firstOrNull()
            ?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}
