package com.sahalikhon.shirabe.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// Corruption handler: a damaged home cache resets to empty instead of
// failing every cold start.
private val Context.homeDataStore by preferencesDataStore(
    name = "shirabe_home",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Last home shelves on disk (DataStore JSON). Home used to take ~14s of
 * blank/'Nothing here yet' on every cold start; now the cached shelves
 * render instantly and the network refresh replaces them in background.
 */
class HomeCache(private val context: Context) {

    private val key = stringPreferencesKey("home_shelves_v2_json")
    private val savedAtKey = longPreferencesKey("home_shelves_v2_saved_at")
    private val regionKey = stringPreferencesKey("home_shelves_v2_region")

    /** When the cached shelves were saved (0 = never / legacy cache). */
    suspend fun savedAtMs(): Long = runCatching {
        context.homeDataStore.data.first()[savedAtKey] ?: 0L
    }.getOrDefault(0L)

    /** Drop the cache (sign-out: shelves may be account-personalised). */
    suspend fun clear() {
        runCatching { context.homeDataStore.edit { it.clear() } }
    }

    suspend fun load(
        region: String = Region.current(),
    ): List<Shelf> = runCatching {
        val prefs = context.homeDataStore.data.first()
        // Shelves are region-curated: a cache saved for another
        // region (or a legacy untagged cache) must not render.
        if (prefs[regionKey] != region) return emptyList()
        val text = prefs[key] ?: return emptyList()
        val root = Json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        root.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            Shelf(
                title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                songs = (obj["songs"] as? JsonArray).orEmpty().mapNotNull { parseSong(it) },
                albums = (obj["albums"] as? JsonArray).orEmpty().mapNotNull { parseAlbum(it) },
                artists = (obj["artists"] as? JsonArray).orEmpty().mapNotNull { parseArtist(it) },
            )
        }.filter { it.songs.isNotEmpty() || it.albums.isNotEmpty() || it.artists.isNotEmpty() }
    }.getOrElse { error ->
        if (error is CancellationException) throw error
        emptyList()
    }

    suspend fun save(
        shelves: List<Shelf>,
        region: String = Region.current(),
    ) {
        if (shelves.isEmpty()) return
        runCatching {
            val json = buildJsonArray {
                shelves.forEach { shelf ->
                    add(
                        buildJsonObject {
                            put("title", shelf.title)
                            put("songs", buildJsonArray {
                                shelf.songs.forEach { song ->
                                    add(
                                        buildJsonObject {
                                            put("id", song.id)
                                            put("title", song.title)
                                            put("artist", song.artist)
                                            song.artistId?.let { put("artistId", it) }
                                            song.album?.let { put("album", it) }
                                            song.albumId?.let { put("albumId", it) }
                                            put("durationSec", song.durationSec)
                                            song.artworkUrl?.let { put("artworkUrl", it) }
                                        },
                                    )
                                }
                            })
                            put("albums", buildJsonArray {
                                shelf.albums.forEach { album ->
                                    add(
                                        buildJsonObject {
                                            put("id", album.id)
                                            put("title", album.title)
                                            put("artist", album.artist)
                                            album.year?.let { put("year", it) }
                                            album.artworkUrl?.let { put("artworkUrl", it) }
                                            // Chart/playlist browse token:
                                            // without it a cached chart
                                            // card opens with no tracks.
                                            album.params?.let { put("params", it) }
                                        },
                                    )
                                }
                            })
                            put("artists", buildJsonArray {
                                shelf.artists.forEach { artist ->
                                    add(
                                        buildJsonObject {
                                            put("id", artist.id)
                                            put("name", artist.name)
                                            artist.artworkUrl?.let { put("artworkUrl", it) }
                                        },
                                    )
                                }
                            })
                        },
                    )
                }
            }.toString()
            context.homeDataStore.edit {
                it[key] = json
                it[savedAtKey] = System.currentTimeMillis()
                it[regionKey] = region
            }
        }
    }

    private fun parseSong(el: kotlinx.serialization.json.JsonElement): Song? {
        val obj = el as? JsonObject ?: return null
        return Song(
            id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null,
            title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return null,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "",
            artistId = obj["artistId"]?.jsonPrimitive?.contentOrNull,
            album = obj["album"]?.jsonPrimitive?.contentOrNull,
            albumId = obj["albumId"]?.jsonPrimitive?.contentOrNull,
            durationSec = obj["durationSec"]?.jsonPrimitive?.intOrNull ?: 0,
            artworkUrl = httpsOnlyUrl(obj["artworkUrl"]?.jsonPrimitive?.contentOrNull),
        )
    }

    private fun parseAlbum(el: kotlinx.serialization.json.JsonElement): AlbumItem? {
        val obj = el as? JsonObject ?: return null
        return AlbumItem(
            id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null,
            title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return null,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "",
            year = obj["year"]?.jsonPrimitive?.contentOrNull,
            artworkUrl = httpsOnlyUrl(obj["artworkUrl"]?.jsonPrimitive?.contentOrNull),
            params = obj["params"]?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun parseArtist(el: kotlinx.serialization.json.JsonElement): ArtistItem? {
        val obj = el as? JsonObject ?: return null
        return ArtistItem(
            id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null,
            name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return null,
            artworkUrl = httpsOnlyUrl(obj["artworkUrl"]?.jsonPrimitive?.contentOrNull),
        )
    }
}
