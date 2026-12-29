package com.sahalikhon.shirabe.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// Corruption handler: a damaged queue file resets to empty instead of
// crashing queue restore (and therefore app entry) on every launch.
private val Context.queueDataStore by preferencesDataStore(
    name = "shirabe_queue",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Persisted playback queue, restored after process death. */
data class SavedQueue(
    val songs: List<Song>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int,
)

/**
 * Queue + index + position + shuffle/repeat in DataStore, written by
 * PlaybackService on every queue/track/mode change (and periodically for
 * position), read back on service start so notification, widget, tile and
 * Bluetooth play can resume where the user left off.
 */
class QueueStore(private val context: Context) {

    // Single writer: save/savePosition/clear from the service's many
    // callbacks are serialized, so an older snapshot can never land
    // after (and overwrite) a newer one.
    private val writeMutex = Mutex()

    private object Keys {
        val queueJson = stringPreferencesKey("queue_json")
        val index = intPreferencesKey("queue_index")
        val positionMs = longPreferencesKey("queue_position_ms")
        val shuffle = booleanPreferencesKey("queue_shuffle")
        val repeatMode = intPreferencesKey("queue_repeat_mode")
    }

    suspend fun save(queue: SavedQueue) = writeMutex.withLock { saveLocked(queue) }

    private suspend fun saveLocked(queue: SavedQueue) {
        val json = buildJsonArray {
            queue.songs.forEach { song ->
                add(
                    buildJsonObject {
                        put("id", song.id)
                        put("title", song.title)
                        put("artist", song.artist)
                        song.artistId?.let { put("artistId", it) }
                        song.album?.let { put("album", it) }
                        song.albumId?.let { put("albumId", it) }
                        put("durationSec", song.durationSec)
                        // Subsonic cover URLs carry an auth token.
                        song.artworkUrl?.takeUnless {
                            song.id.startsWith(Song.SUBSONIC_ID_PREFIX)
                        }?.let { put("artworkUrl", it) }
                        song.localUri?.let { put("localUri", it) }
                    },
                )
            }
        }.toString()
        runCatching {
            context.queueDataStore.edit { prefs ->
                prefs[Keys.queueJson] = json
                prefs[Keys.index] = queue.index
                prefs[Keys.positionMs] = queue.positionMs
                prefs[Keys.shuffle] = queue.shuffle
                prefs[Keys.repeatMode] = queue.repeatMode
            }
        }
    }

    /** Position-only update (cheap, called on pause / periodically). */
    suspend fun savePosition(index: Int, positionMs: Long) {
        writeMutex.withLock {
        runCatching {
            context.queueDataStore.edit { prefs ->
                prefs[Keys.index] = index
                prefs[Keys.positionMs] = positionMs
            }
        }
        }
    }

    suspend fun clear() {
        writeMutex.withLock {
            runCatching { context.queueDataStore.edit { it.clear() } }
        }
    }

    suspend fun load(): SavedQueue? {
        val prefs = try {
            context.queueDataStore.data.first()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return null
        }
        val text = prefs[Keys.queueJson] ?: return null
        val songs = runCatching {
            (Json.parseToJsonElement(text) as? JsonArray).orEmpty().mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() && it.length <= 200 }
                    ?: return@mapNotNull null
                Song(
                    id = id,
                    title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Unknown",
                    artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "",
                    artistId = obj["artistId"]?.jsonPrimitive?.contentOrNull,
                    album = obj["album"]?.jsonPrimitive?.contentOrNull,
                    albumId = obj["albumId"]?.jsonPrimitive?.contentOrNull,
                    durationSec = obj["durationSec"]?.jsonPrimitive?.intOrNull ?: 0,
                    artworkUrl = httpsOnlyUrl(
                        obj["artworkUrl"]?.jsonPrimitive?.contentOrNull,
                    ),
                    localUri = obj["localUri"]?.jsonPrimitive?.contentOrNull,
                )
            }
        }.getOrDefault(emptyList())
        if (songs.isEmpty()) return null
        val capped = songs.take(500)
        return SavedQueue(
            songs = capped,
            index = (prefs[Keys.index] ?: 0).coerceIn(0, capped.lastIndex),
            positionMs = (prefs[Keys.positionMs] ?: 0L).coerceAtLeast(0),
            shuffle = prefs[Keys.shuffle] ?: false,
            repeatMode = (prefs[Keys.repeatMode] ?: 0).coerceIn(0, 2),
        )
    }
}
