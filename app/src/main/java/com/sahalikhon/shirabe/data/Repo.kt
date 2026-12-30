package com.sahalikhon.shirabe.data

import android.content.Context
import com.sahalikhon.shirabe.data.db.FollowedArtistEntity
import com.sahalikhon.shirabe.data.db.PlaylistEntity
import com.sahalikhon.shirabe.data.db.PlaylistSongEntity
import com.sahalikhon.shirabe.data.db.SavedAlbumEntity
import com.sahalikhon.shirabe.data.db.ShirabeDb
import com.sahalikhon.shirabe.data.db.SongEntity
import com.sahalikhon.shirabe.data.innertube.InnerTube
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Single entry point to Shirabe's data layer (MVVM repository). */
class Repo(context: Context) {

    private val appContext = context.applicationContext
    val dao = ShirabeDb.get(appContext).dao()
    val settings = Settings(appContext)
    val innerTube = InnerTube(
        cookieProvider = {
            runCatching { settings.current().cookie }.getOrDefault("")
        },
        context = appContext,
        visitorDataLoad = {
            runCatching { settings.current().visitorData }.getOrDefault("")
        },
        visitorDataSave = { vd ->
            runCatching { settings.setVisitorData(vd) }
        },
    )
    val lyricsRepo = LyricsRepo(dao, appContext)
    val homeCache = HomeCache(appContext)

    suspend fun recordPlay(song: Song) {
        dao.insertSong(SongEntity.from(song))
        dao.song(song.id)?.let { entity ->
            dao.updateSong(
                entity.copy(
                    title = song.title,
                    artist = song.artist,
                    artistId = song.artistId ?: entity.artistId,
                    album = song.album ?: entity.album,
                    albumId = song.albumId ?: entity.albumId,
                    durationSec = if (song.durationSec > 0) song.durationSec else entity.durationSec,
                    artworkUrl = song.artworkUrl ?: entity.artworkUrl,
                    lastPlayedAt = System.currentTimeMillis(),
                    playCount = entity.playCount + 1,
                ),
            )
        }
    }

    /** Toggle like locally; sync to the account when signed in. Returns new state. */
    suspend fun toggleLike(song: Song): Boolean {
        dao.insertSong(SongEntity.from(song))
        val entity = dao.song(song.id) ?: SongEntity.from(song)
        val likedNow = !entity.liked
        dao.updateSong(
            entity.copy(
                liked = likedNow,
                likedAt = if (likedNow) System.currentTimeMillis() else 0,
                favoriteScope = if (!likedNow) "" else if (
                    song.isLocal || entity.downloadPath != null
                ) "offline" else "online",
            ),
        )
        if (!song.isLocal) runCatching { innerTube.setLiked(song.id, likedNow) }
        return likedNow
    }

    suspend fun createPlaylist(name: String): Long =
        dao.insertPlaylist(PlaylistEntity(name = name))

    suspend fun addToPlaylist(playlistId: Long, song: Song) {
        dao.insertSong(SongEntity.from(song))
        val position = dao.playlistSize(playlistId)
        dao.insertPlaylistSong(PlaylistSongEntity(playlistId, song.id, position))
    }

    // ---------------------------------------------------------- backup JSON

    suspend fun exportJson(): String {
        val liked = dao.liked().first()
        val history = dao.history().first()
        val playlists = dao.playlists().first()
        val albums = dao.savedAlbums().first()
        val artists = dao.followedArtists().first()
        val playlistSongs = playlists.associate { playlist ->
            playlist.id to dao.playlistSongs(playlist.id).first()
        }
        fun songJson(entity: SongEntity) = buildJsonObject {
            put("id", entity.id)
            put("title", entity.title)
            put("artist", entity.artist)
            entity.artistId?.let { put("artistId", it) }
            entity.album?.let { put("album", it) }
            entity.albumId?.let { put("albumId", it) }
            put("durationSec", entity.durationSec)
            entity.artworkUrl?.let { put("artworkUrl", it) }
            put("liked", entity.liked)
            put("playCount", entity.playCount)
        }
        return buildJsonObject {
            put("app", "shirabe")
            put("version", 1)
            put("songs", buildJsonArray {
                (liked + history).distinctBy { it.id }.forEach { add(songJson(it)) }
            })
            put("playlists", buildJsonArray {
                playlists.forEach { playlist ->
                    add(
                        buildJsonObject {
                            put("name", playlist.name)
                            put("description", playlist.description)
                            put("songs", buildJsonArray {
                                playlistSongs[playlist.id].orEmpty().forEach { add(songJson(it)) }
                            })
                        },
                    )
                }
            })
            put("albums", buildJsonArray {
                albums.forEach { album ->
                    add(
                        buildJsonObject {
                            put("id", album.id)
                            put("title", album.title)
                            put("artist", album.artist)
                            album.year?.let { put("year", it) }
                            album.artworkUrl?.let { put("artworkUrl", it) }
                        },
                    )
                }
            })
            put("artists", buildJsonArray {
                artists.forEach { artist ->
                    add(
                        buildJsonObject {
                            put("id", artist.id)
                            put("name", artist.name)
                            artist.artworkUrl?.let { put("artworkUrl", it) }
                        },
                    )
                }
            })
        }.toString()
    }

    suspend fun importJson(text: String): Boolean = runCatching {
        val root = Json.parseToJsonElement(text).jsonObject
        if (root["app"]?.jsonPrimitive?.contentOrNull != "shirabe") return false

        fun parseSong(obj: JsonObject): SongEntity? {
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return null
            return SongEntity(
                id = id,
                title = title,
                artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "",
                artistId = obj["artistId"]?.jsonPrimitive?.contentOrNull,
                album = obj["album"]?.jsonPrimitive?.contentOrNull,
                albumId = obj["albumId"]?.jsonPrimitive?.contentOrNull,
                durationSec = obj["durationSec"]?.jsonPrimitive?.intOrNull ?: 0,
                artworkUrl = obj["artworkUrl"]?.jsonPrimitive?.contentOrNull,
                liked = obj["liked"]?.jsonPrimitive?.contentOrNull == "true",
                likedAt = if (obj["liked"]?.jsonPrimitive?.contentOrNull == "true") {
                    System.currentTimeMillis()
                } else {
                    0
                },
                playCount = obj["playCount"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }

        suspend fun upsert(entity: SongEntity) {
            dao.insertSong(entity)
            dao.song(entity.id)?.let { existing ->
                dao.updateSong(
                    existing.copy(
                        liked = existing.liked || entity.liked,
                        likedAt = maxOf(existing.likedAt, entity.likedAt),
                        playCount = maxOf(existing.playCount, entity.playCount),
                    ),
                )
            }
        }

        (root["songs"] as? JsonArray).orEmpty().forEach { el ->
            (el as? JsonObject)?.let { parseSong(it) }?.let { upsert(it) }
        }
        (root["playlists"] as? JsonArray).orEmpty().forEach { el ->
            val obj = el as? JsonObject ?: return@forEach
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val playlistId = dao.insertPlaylist(
                PlaylistEntity(
                    name = name,
                    description = obj["description"]?.jsonPrimitive?.contentOrNull ?: "",
                    createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull
                        ?: System.currentTimeMillis(),
                ),
            )
            (obj["songs"] as? JsonArray).orEmpty().forEachIndexed { index, songEl ->
                val entity = (songEl as? JsonObject)?.let { parseSong(it) } ?: return@forEachIndexed
                upsert(entity)
                dao.insertPlaylistSong(PlaylistSongEntity(playlistId, entity.id, index))
            }
        }
        (root["albums"] as? JsonArray).orEmpty().forEach { el ->
            val obj = el as? JsonObject ?: return@forEach
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            dao.saveAlbum(
                SavedAlbumEntity(
                    id = id,
                    title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "",
                    artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "",
                    year = obj["year"]?.jsonPrimitive?.contentOrNull,
                    artworkUrl = obj["artworkUrl"]?.jsonPrimitive?.contentOrNull,
                ),
            )
        }
        (root["artists"] as? JsonArray).orEmpty().forEach { el ->
            val obj = el as? JsonObject ?: return@forEach
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            dao.followArtist(
                FollowedArtistEntity(
                    id = id,
                    name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "",
                    artworkUrl = obj["artworkUrl"]?.jsonPrimitive?.contentOrNull,
                ),
            )
        }
        true
    }.getOrDefault(false)
}
