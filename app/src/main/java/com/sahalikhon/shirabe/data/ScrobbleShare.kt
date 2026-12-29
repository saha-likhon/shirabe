package com.sahalikhon.shirabe.data

import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Last.fm scrobbling with the user's own API credentials (Settings >
 * Playback & downloads): API key + shared secret + session key.
 * Signed POSTs to ws.audioscrobbler.com (track.updateNowPlaying /
 * track.scrobble). Every failure is swallowed into a false result —
 * scrobbling must never disturb playback.
 */
object LastFmScrobbler {

    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun isConfigured(prefs: Settings.Prefs): Boolean =
        prefs.lastFmScrobble &&
            prefs.lastFmApiKey.isNotBlank() &&
            prefs.lastFmSecret.isNotBlank() &&
            prefs.lastFmSessionKey.isNotBlank()

    /** "Artist - Topic" channels scrobble under the plain artist name. */
    fun cleanArtist(artist: String): String =
        artist.removeSuffix(" - Topic").trim()

    fun cleanTitle(title: String): String = title.trim()

    suspend fun updateNowPlaying(prefs: Settings.Prefs, song: Song): Boolean =
        post(
            prefs,
            linkedMapOf(
                "method" to "track.updateNowPlaying",
                "artist" to cleanArtist(song.artist),
                "track" to cleanTitle(song.title),
            ) + durationParam(song),
        )

    /**
     * Scrobble one finished-enough play. [startedAtSec] is when the
     * track started (Last.fm wants the start time, not submit time).
     */
    suspend fun scrobble(
        prefs: Settings.Prefs,
        song: Song,
        startedAtSec: Long,
    ): Boolean = post(
        prefs,
        linkedMapOf(
            "method" to "track.scrobble",
            "artist" to cleanArtist(song.artist),
            "track" to cleanTitle(song.title),
            "timestamp" to startedAtSec.toString(),
        ) + durationParam(song) +
            (song.album?.takeIf { it.isNotBlank() }
                ?.let { mapOf("album" to it) } ?: emptyMap()),
    )

    private fun durationParam(song: Song): Map<String, String> =
        if (song.durationSec > 0) {
            mapOf("duration" to song.durationSec.toString())
        } else {
            emptyMap()
        }

    private suspend fun post(
        prefs: Settings.Prefs,
        params: Map<String, String>,
    ): Boolean {
        if (!isConfigured(prefs)) return false
        if (params["artist"].isNullOrBlank() ||
            params["track"].isNullOrBlank()
        ) {
            return false
        }
        return try {
            withContext(Dispatchers.IO) {
                val signed = params + mapOf(
                    "api_key" to prefs.lastFmApiKey.trim(),
                    "sk" to prefs.lastFmSessionKey.trim(),
                )
                val signature = sign(signed, prefs.lastFmSecret.trim())
                val body = FormBody.Builder().apply {
                    signed.forEach { (k, v) -> add(k, v) }
                    add("api_sig", signature)
                    add("format", "json")
                }.build()
                val request = Request.Builder()
                    .url("https://ws.audioscrobbler.com/2.0/")
                    .post(body)
                    .header(
                        "User-Agent",
                        "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME}",
                    )
                    .build()
                http.newCall(request).execute().use { response ->
                    // Last.fm reports auth/param errors in the JSON
                    // body, sometimes with HTTP 200: an "error" field
                    // means the scrobble did not land.
                    val text = response.body?.string().orEmpty()
                    response.isSuccessful && !text.contains("\"error\"")
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }
    }

    /** api_sig: MD5 of name+value pairs sorted by name, + secret. */
    internal fun sign(params: Map<String, String>, secret: String): String {
        val base = params.entries
            .sortedBy { it.key }
            .joinToString("") { it.key + it.value } + secret
        val digest = MessageDigest.getInstance("MD5")
            .digest(base.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/**
 * Shareable song link via Odesli / song.link: one page that opens in
 * Spotify, Apple Music, YouTube etc. Falls back to the plain
 * YouTube Music link when Odesli has no match or is unreachable,
 * and for device songs (no public link exists) returns null.
 */
object SongShare {

    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    fun youtubeLink(song: Song): String? =
        if (song.isLocal) null
        else "https://music.youtube.com/watch?v=${song.id}"

    /** Best share link for [song]; never throws. */
    suspend fun shareLink(song: Song): String? {
        val youtube = youtubeLink(song) ?: return null
        return try {
            withContext(Dispatchers.IO) {
                val encoded = URLEncoder.encode(youtube, "UTF-8")
                val request = Request.Builder()
                    .url(
                        "https://api.song.link/v1-alpha.1/links" +
                            "?url=$encoded&userCountry=US",
                    )
                    .header(
                        "User-Agent",
                        "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME}",
                    )
                    .build()
                val pageUrl = http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val text = response.body?.string() ?: return@use null
                    val root = runCatching {
                        json.parseToJsonElement(text) as? JsonObject
                    }.getOrNull() ?: return@use null
                    (root["pageUrl"] as? JsonPrimitive)?.contentOrNull
                }
                pageUrl?.takeIf { it.startsWith("https://") } ?: youtube
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            youtube
        }
    }
}
