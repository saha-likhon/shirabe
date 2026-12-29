package com.sahalikhon.shirabe.features

import android.content.Context
import com.sahalikhon.shirabe.data.Song
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small on-device stores for the player extras pack: position
 * bookmarks (per song) and queue history (recently played queues).
 * JSON in SharedPreferences, same pattern as [ResumePositions]:
 * cheap, synchronous, corrupt data simply reads as empty.
 */
object Bookmarks {

    data class Bookmark(
        val songId: String,
        val title: String,
        val artist: String,
        val artworkUrl: String?,
        val localUri: String?,
        val durationSec: Int,
        val positionMs: Long,
        val createdAtMs: Long,
    ) {
        fun toSong(): Song = Song(
            id = songId,
            title = title,
            artist = artist,
            durationSec = durationSec,
            artworkUrl = artworkUrl,
            localUri = localUri,
        )
    }

    private const val PREFS_NAME = "shirabe_bookmarks"
    private const val KEY = "bookmarks_json"
    private const val MAX_ENTRIES = 200
    private val lock = Any()

    /** All bookmarks, newest first. */
    fun all(context: Context): List<Bookmark> = synchronized(lock) {
        load(context).sortedByDescending { it.createdAtMs }
    }

    fun forSong(context: Context, songId: String): List<Bookmark> =
        all(context).filter { it.songId == songId }
            .sortedBy { it.positionMs }

    /** Save [positionMs] in [song]; a near-duplicate (within 2s) is skipped. */
    fun add(context: Context, song: Song, positionMs: Long): Bookmark? {
        if (song.id.isBlank() || positionMs < 0L) return null
        synchronized(lock) {
            val entries = load(context).toMutableList()
            val duplicate = entries.any {
                it.songId == song.id &&
                    kotlin.math.abs(it.positionMs - positionMs) < 2_000L
            }
            if (duplicate) return null
            val bookmark = Bookmark(
                songId = song.id,
                title = song.title,
                artist = song.artist,
                artworkUrl = song.artworkUrl,
                localUri = song.localUri,
                durationSec = song.durationSec,
                positionMs = positionMs,
                createdAtMs = System.currentTimeMillis(),
            )
            entries.add(bookmark)
            while (entries.size > MAX_ENTRIES) {
                entries.remove(entries.minByOrNull { it.createdAtMs } ?: break)
            }
            store(context, entries)
            return bookmark
        }
    }

    fun remove(context: Context, bookmark: Bookmark) {
        synchronized(lock) {
            val entries = load(context).filterNot {
                it.songId == bookmark.songId &&
                    it.positionMs == bookmark.positionMs &&
                    it.createdAtMs == bookmark.createdAtMs
            }
            store(context, entries)
        }
    }

    private fun load(context: Context): List<Bookmark> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        val out = mutableListOf<Bookmark>()
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                out.add(
                    Bookmark(
                        songId = id,
                        title = o.optString("title", "Unknown"),
                        artist = o.optString("artist"),
                        artworkUrl = o.optString("art").takeIf { it.isNotBlank() },
                        localUri = o.optString("local").takeIf { it.isNotBlank() },
                        durationSec = o.optInt("dur", 0),
                        positionMs = o.optLong("pos", 0L),
                        createdAtMs = o.optLong("at", 0L),
                    ),
                )
            }
        }
        return out
    }

    private fun store(context: Context, entries: List<Bookmark>) {
        val array = JSONArray()
        for (b in entries) {
            array.put(
                JSONObject()
                    .put("id", b.songId)
                    .put("title", b.title)
                    .put("artist", b.artist)
                    .put("art", b.artworkUrl ?: "")
                    .put("local", b.localUri ?: "")
                    .put("dur", b.durationSec)
                    .put("pos", b.positionMs)
                    .put("at", b.createdAtMs),
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }
}

/**
 * Recently played queues: every multi-song queue the user starts is
 * snapshotted (capped, newest first, identical repeats collapsed) so
 * it can be replayed from Now Playing > Queue history.
 */
object QueueHistory {

    data class Entry(
        val songs: List<Song>,
        val startIndex: Int,
        val playedAtMs: Long,
    ) {
        val headline: Song? get() = songs.getOrNull(startIndex) ?: songs.firstOrNull()
    }

    private const val PREFS_NAME = "shirabe_queue_history"
    private const val KEY = "queues_json"
    private const val MAX_ENTRIES = 12
    private const val MAX_SONGS_PER_QUEUE = 100
    private val lock = Any()

    fun all(context: Context): List<Entry> = synchronized(lock) { load(context) }

    /** Record a started queue; single songs are not a queue, skip them. */
    fun record(context: Context, songs: List<Song>, startIndex: Int) {
        if (songs.size < 2) return
        val snapshot = songs.take(MAX_SONGS_PER_QUEUE)
        synchronized(lock) {
            val entries = load(context).toMutableList()
            val signature = snapshot.joinToString(",") { it.id }
            entries.removeAll {
                it.songs.joinToString(",") { s -> s.id } == signature
            }
            entries.add(
                0,
                Entry(
                    songs = snapshot,
                    startIndex = startIndex.coerceIn(0, snapshot.lastIndex),
                    playedAtMs = System.currentTimeMillis(),
                ),
            )
            while (entries.size > MAX_ENTRIES) {
                entries.removeAt(entries.lastIndex)
            }
            store(context, entries)
        }
    }

    fun clear(context: Context) {
        synchronized(lock) { store(context, emptyList()) }
    }

    private fun load(context: Context): List<Entry> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        val out = mutableListOf<Entry>()
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val songsArray = o.optJSONArray("songs") ?: continue
                val songs = mutableListOf<Song>()
                for (j in 0 until songsArray.length()) {
                    val so = songsArray.optJSONObject(j) ?: continue
                    val id = so.optString("id")
                    if (id.isBlank()) continue
                    songs.add(
                        Song(
                            id = id,
                            title = so.optString("title", "Unknown"),
                            artist = so.optString("artist"),
                            durationSec = so.optInt("dur", 0),
                            artworkUrl = so.optString("art")
                                .takeIf { it.isNotBlank() },
                            localUri = so.optString("local")
                                .takeIf { it.isNotBlank() },
                        ),
                    )
                }
                if (songs.size >= 2) {
                    out.add(
                        Entry(
                            songs = songs,
                            startIndex = o.optInt("start", 0)
                                .coerceIn(0, songs.lastIndex),
                            playedAtMs = o.optLong("at", 0L),
                        ),
                    )
                }
            }
        }
        return out
    }

    private fun store(context: Context, entries: List<Entry>) {
        val array = JSONArray()
        for (entry in entries) {
            val songsArray = JSONArray()
            for (song in entry.songs) {
                songsArray.put(
                    JSONObject()
                        .put("id", song.id)
                        .put("title", song.title)
                        .put("artist", song.artist)
                        .put("dur", song.durationSec)
                        .put(
                            "art",
                            // Subsonic cover URLs carry a token.
                            song.artworkUrl?.takeUnless {
                                song.id.startsWith(
                                    com.sahalikhon.shirabe.data.Song
                                        .SUBSONIC_ID_PREFIX,
                                )
                            } ?: "",
                        )
                        .put("local", song.localUri ?: ""),
                )
            }
            array.put(
                JSONObject()
                    .put("songs", songsArray)
                    .put("start", entry.startIndex)
                    .put("at", entry.playedAtMs),
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }
}
