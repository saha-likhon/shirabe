package com.sahalikhon.shirabe.data

import com.sahalikhon.shirabe.data.db.LyricsEntity
import com.sahalikhon.shirabe.data.db.ShirabeDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Lyrics from LRCLIB (free, open lyrics database), cached in Room so a
 * song's lyrics keep working offline after the first fetch.
 */
class LyricsRepo(private val dao: ShirabeDao) {

    private val http = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun lyrics(song: Song): Lyrics {
        dao.lyrics(song.id)?.let { cached ->
            return Lyrics(
                lines = decodeLines(cached.syncedJson),
                plain = cached.plain,
                synced = cached.syncedJson.isNotBlank() && cached.syncedJson != "[]",
            )
        }
        val fetched = withContext(Dispatchers.IO) { fetch(song) } ?: return Lyrics()
        runCatching {
            dao.cacheLyrics(
                LyricsEntity(
                    songId = song.id,
                    syncedJson = encodeLines(fetched.lines),
                    plain = fetched.plain,
                ),
            )
        }
        return fetched
    }

    private fun fetch(song: Song): Lyrics? = runCatching {
        val url = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("artist_name", song.artist)
            .addQueryParameter("track_name", song.title)
            .apply {
                if (song.durationSec > 0) {
                    addQueryParameter("duration", song.durationSec.toString())
                }
                song.album?.let { addQueryParameter("album_name", it) }
            }
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Shirabe/1.0.0 (https://github.com/saha-likhon/shirabe)")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            val body = response.body?.string() ?: return@runCatching null
            val obj = json.parseToJsonElement(body).jsonObject
            val syncedText = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull
            val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull
            val lines = parseLrc(syncedText)
            Lyrics(lines = lines, plain = plain, synced = lines.isNotEmpty())
        }
    }.getOrNull()

    /** Parse LRC "[mm:ss.xx] text" lines. */
    private fun parseLrc(text: String?): List<LyricLine> {
        if (text.isNullOrBlank()) return emptyList()
        val regex = Regex("""\[(\d+):(\d{2})(?:[.:](\d{1,3}))?]\s?(.*)""")
        return text.lineSequence().mapNotNull { line ->
            val match = regex.find(line) ?: return@mapNotNull null
            val (min, sec, frac, content) = match.destructured
            val fracMs = when (frac.length) {
                0 -> 0
                1 -> frac.toInt() * 100
                2 -> frac.toInt() * 10
                else -> frac.take(3).toInt()
            }
            LyricLine(
                timeMs = min.toLong() * 60_000 + sec.toLong() * 1_000 + fracMs,
                text = content.trim(),
            )
        }.filter { it.text.isNotEmpty() }.sortedBy { it.timeMs }.toList()
    }

    private fun encodeLines(lines: List<LyricLine>): String =
        buildJsonArray {
            lines.forEach { line ->
                add(
                    buildJsonObject {
                        put("t", line.timeMs)
                        put("x", line.text)
                    },
                )
            }
        }.toString()

    private fun decodeLines(text: String): List<LyricLine> = runCatching {
        (json.parseToJsonElement(text) as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val time = obj["t"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val content = obj["x"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            LyricLine(time, content)
        }
    }.getOrDefault(emptyList())
}
