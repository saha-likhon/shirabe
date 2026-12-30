package com.sahalikhon.shirabe.features

import android.annotation.SuppressLint

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.sahalikhon.shirabe.data.AccentChoice
import com.sahalikhon.shirabe.data.DeviceMusic
import com.sahalikhon.shirabe.data.PlayerDesign
import com.sahalikhon.shirabe.data.StatsSender
import com.sahalikhon.shirabe.data.DownloadManager
import com.sahalikhon.shirabe.data.LibrarySource
import com.sahalikhon.shirabe.data.MusicSourceChoice
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.ThemeMode
import com.sahalikhon.shirabe.data.VisualizerColorMode
import com.sahalikhon.shirabe.data.VisualizerStyle
import com.sahalikhon.shirabe.data.db.FollowedArtistEntity
import com.sahalikhon.shirabe.data.db.PlaylistEntity
import com.sahalikhon.shirabe.data.db.PlaylistSongEntity
import com.sahalikhon.shirabe.data.db.SavedAlbumEntity
import com.sahalikhon.shirabe.data.db.ShirabeDb
import com.sahalikhon.shirabe.data.db.SongEntity
import com.sahalikhon.shirabe.data.innertube.InnerTube
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Feature group A (library): backup/restore, smart playlists, M3U8
 * import/export and paste-a-link parsing + download queue.
 *
 * Self-contained: nothing here edits existing files; wiring is the
 * caller's job (Settings/Library screens). Companion file
 * DeviceLibraryFeatures.kt holds duplicates, folders, metadata
 * editing and collection export; LibraryFeaturesUi.kt the composables.
 *
 * Honesty rules followed throughout: no silent drops (counts and
 * messages say what was skipped and why), no secrets in backups,
 * and merge-on-import (importing never deletes existing data).
 */

// ---------------------------------------------------------------------
// Shared device-song detail (DeviceMusic.scan drops size/path/date,
// which duplicates, folders, smart playlists and M3U8 matching need)
// ---------------------------------------------------------------------

data class DeviceSongInfo(
    val song: Song,
    val displayName: String,
    val sizeBytes: Long,
    /** e.g. "Music/Rock/" on API 29+; derived from DATA below that. */
    val relativePath: String,
    val dateAddedSec: Long,
    val mimeType: String?,
)

/**
 * Every song row MediaStore knows, with size/path/date. Ignores the
 * library-source/folder settings on purpose: duplicate finding and
 * folder browsing should see the whole device. Same >= 60s rule as
 * DeviceMusic.scan: voice recordings/meme clips under a minute are
 * not songs, so they stay out of duplicates, folders, smart
 * playlists and playlist import matching too. Caller checks
 * [DeviceMusic.hasPermission] first; returns empty without it.
 * SAF-folder songs are not included (MediaStore may not know them).
 */
@SuppressLint("MissingPermission") // checked via DeviceMusic.hasPermission above the query
suspend fun queryDeviceSongInfo(context: Context): List<DeviceSongInfo> =
    withContext(Dispatchers.IO) {
        if (!DeviceMusic.hasPermission(context)) return@withContext emptyList()
        runCatching {
            val audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val columns = mutableListOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.MIME_TYPE,
            )
            if (Build.VERSION.SDK_INT >= 29) {
                columns += MediaStore.Audio.Media.RELATIVE_PATH
            } else {
                @Suppress("DEPRECATION")
                columns += MediaStore.Audio.Media.DATA
            }
            val out = mutableListOf<DeviceSongInfo>()
            context.contentResolver.query(
                audio,
                columns.toTypedArray(),
                "${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND " +
                    "${MediaStore.Audio.Media.IS_ALARM} = 0 AND " +
                    "${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 AND " +
                    "${MediaStore.Audio.Media.DURATION} >= 60000",
                null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
            )?.use { cursor ->
                fun col(name: String) = cursor.getColumnIndex(name)
                val idCol = col(MediaStore.Audio.Media._ID)
                val titleCol = col(MediaStore.Audio.Media.TITLE)
                val nameCol = col(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistCol = col(MediaStore.Audio.Media.ARTIST)
                val albumCol = col(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = col(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = col(MediaStore.Audio.Media.DURATION)
                val sizeCol = col(MediaStore.Audio.Media.SIZE)
                val dateCol = col(MediaStore.Audio.Media.DATE_ADDED)
                val mimeCol = col(MediaStore.Audio.Media.MIME_TYPE)
                val relCol = if (Build.VERSION.SDK_INT >= 29) {
                    col(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                @Suppress("DEPRECATION")
                val dataCol = if (Build.VERSION.SDK_INT < 29) {
                    col(MediaStore.Audio.Media.DATA)
                } else {
                    -1
                }
                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol) else 0L
                    val displayName = if (nameCol >= 0) {
                        cursor.getString(nameCol).orEmpty()
                    } else {
                        ""
                    }
                    val title = (if (titleCol >= 0) cursor.getString(titleCol) else null)
                        ?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.').ifBlank { "Unknown" }
                    val artist = (if (artistCol >= 0) cursor.getString(artistCol) else null)
                        ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: "Unknown artist"
                    val relativePath = when {
                        relCol >= 0 -> cursor.getString(relCol).orEmpty()
                        dataCol >= 0 -> relativePathFromData(
                            cursor.getString(dataCol).orEmpty(),
                        )
                        else -> ""
                    }
                    out += DeviceSongInfo(
                        song = Song(
                            id = Song.LOCAL_ID_PREFIX + mediaId,
                            title = title,
                            artist = artist,
                            album = (if (albumCol >= 0) cursor.getString(albumCol) else null)
                                ?.takeIf { it.isNotBlank() && it != "<unknown>" },
                            durationSec = if (durationCol >= 0) {
                                (cursor.getLong(durationCol) / 1000).toInt()
                            } else {
                                0
                            },
                            artworkUrl = if (albumId > 0) {
                                ContentUris.withAppendedId(
                                    Uri.parse("content://media/external/audio/albumart"),
                                    albumId,
                                ).toString()
                            } else {
                                null
                            },
                            localUri = ContentUris.withAppendedId(audio, mediaId).toString(),
                        ),
                        displayName = displayName,
                        sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
                        relativePath = relativePath,
                        dateAddedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L,
                        mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) else null,
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

/**
 * "/storage/emulated/0/Music/x.mp3" -> "Music/" (not "0/Music/").
 * SD cards: "/storage/1234-ABCD/Music/x.mp3" -> "Music/".
 * Root files and unknown shapes -> "" (Internal storage).
 */
internal fun relativePathFromData(dataPath: String): String {
    val parts = dataPath.split('/').filter { it.isNotEmpty() }
    val drop = when {
        parts.size >= 3 && parts[0] == "storage" &&
            parts[1] == "emulated" -> 3
        parts.size >= 2 && parts[0] == "storage" -> 2
        parts.size >= 2 && parts[0] == "sdcard" -> 1
        else -> return ""
    }
    val folders = parts.drop(drop).dropLast(1)
    return if (folders.isEmpty()) "" else folders.joinToString("/") + "/"
}

/** Lowercase, punctuation/bracket/feat. noise removed, for matching. */
internal fun normalizeForMatch(text: String): String {
    var value = text.lowercase()
    value = value.replace(Regex("""[\(\[][^\)\]]*[\)\]]"""), " ")
    value = value.replace(Regex("""\b(feat|ft|featuring)\b.*$"""), " ")
    value = value.replace(Regex("""^\s*\d{1,3}[\s.\-_]+"""), " ")
    value = value.replace(Regex("""[^\p{L}\p{N}]+"""), " ")
    return value.trim().replace(Regex("""\s+"""), " ")
}

internal fun sanitizeFileName(name: String, fallback: String = "Unknown"): String {
    val cleaned = name.replace(Regex("""[\\/:*?"<>|]"""), "_")
        .trim().trim('.').take(120).trim()
    return cleaned.ifBlank { fallback }
}

/** SongEntity -> Song, restoring a playable local URI when possible. */
internal fun SongEntity.toPlayableSong(): Song {
    val song = toSong()
    return if (song.isLocal) song.copy(localUri = song.localContentUri()) else song
}

// ---------------------------------------------------------------------
// 3. Backup / restore (JSON, version 2; imports version 1 too)
// ---------------------------------------------------------------------

/**
 * Full backup: settings, playlists, favorites, history, play counts,
 * saved albums and followed artists.
 *
 * Deliberately NOT exported: the YouTube cookie, visitor data,
 * Last.fm API key, anonymous-stats install ID, SAF folder URIs
 * (grants do not transfer to another phone) and download file paths.
 * Sign-in therefore never travels inside a backup file.
 *
 * Import merges: likes are OR-ed, play counts / timestamps keep the
 * larger value, playlists with an identical name + song set are
 * skipped instead of duplicated. Nothing is ever deleted.
 * [com.sahalikhon.shirabe.data.Repo.exportJson] (v1, no settings)
 * still works; this importer accepts its files as well.
 */
object ShirabeBackup {

    const val FORMAT_VERSION = 2
    const val SUGGESTED_FILE_NAME = "shirabe-backup.json"
    const val MIME_TYPE = "application/json"

    data class Summary(
        val songs: Int,
        val favorites: Int,
        val historyEntries: Int,
        val playlists: Int,
        val playlistsSkippedAsDuplicates: Int,
        val albums: Int,
        val artists: Int,
        val settingsApplied: Boolean,
        val warnings: List<String> = emptyList(),
    )

    suspend fun exportJson(context: Context): String {
        val dao = ShirabeDb.get(context).dao()
        val prefs = Settings(context).current()
        val liked = dao.liked().first()
        val history = dao.history().first()
        val mostPlayed = dao.mostPlayed().first().filter { it.playCount > 0 }
        val downloads = dao.downloads().first()
        val playlists = dao.playlists().first()
        val playlistSongs = playlists.associate { playlist ->
            playlist.id to dao.playlistSongs(playlist.id).first()
        }
        val allSongs = (
            liked + history + mostPlayed + downloads +
                playlistSongs.values.flatten()
            ).distinctBy { it.id }
        return buildJsonObject {
            put("app", "shirabe")
            put("version", FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("settings", settingsJson(prefs))
            put("songs", buildJsonArray { allSongs.forEach { add(songJson(it)) } })
            put(
                "playlists",
                buildJsonArray {
                    playlists.forEach { playlist ->
                        add(
                            buildJsonObject {
                                put("name", playlist.name)
                                put("description", playlist.description)
                                put("createdAt", playlist.createdAt)
                                put(
                                    "songs",
                                    buildJsonArray {
                                        playlistSongs[playlist.id].orEmpty()
                                            .forEach { add(songJson(it)) }
                                    },
                                )
                            },
                        )
                    }
                },
            )
            put(
                "albums",
                buildJsonArray {
                    dao.savedAlbums().first().forEach { album ->
                        add(
                            buildJsonObject {
                                put("id", album.id)
                                put("title", album.title)
                                put("artist", album.artist)
                                album.year?.let { put("year", it) }
                                album.artworkUrl?.let { put("artworkUrl", it) }
                                put("savedAt", album.savedAt)
                            },
                        )
                    }
                },
            )
            put(
                "artists",
                buildJsonArray {
                    dao.followedArtists().first().forEach { artist ->
                        add(
                            buildJsonObject {
                                put("id", artist.id)
                                put("name", artist.name)
                                artist.artworkUrl?.let { put("artworkUrl", it) }
                                put("followedAt", artist.followedAt)
                            },
                        )
                    }
                },
            )
        }.toString()
    }

    private fun songJson(entity: SongEntity) = buildJsonObject {
        put("id", entity.id)
        put("title", entity.title)
        put("artist", entity.artist)
        entity.artistId?.let { put("artistId", it) }
        entity.album?.let { put("album", it) }
        entity.albumId?.let { put("albumId", it) }
        put("durationSec", entity.durationSec)
        entity.artworkUrl?.let { put("artworkUrl", it) }
        put("liked", entity.liked)
        put("likedAt", entity.likedAt)
        put("lastPlayedAt", entity.lastPlayedAt)
        put("playCount", entity.playCount)
        // downloadPath intentionally omitted: device-specific path.
    }

    private fun settingsJson(p: Settings.Prefs) = buildJsonObject {
        put("themeMode", p.themeMode.name)
        put("dynamicColor", p.dynamicColor)
        put("wifiOnlyDownloads", p.wifiOnlyDownloads)
        put("visualizerEnabled", p.visualizerEnabled)
        put("visualizerStyle", p.visualizerStyle.name)
        put("visualizerColorMode", p.visualizerColorMode.name)
        put("visualizerSizePct", p.visualizerSizePct)
        put("visualizerSpeedPct", p.visualizerSpeedPct)
        put("visualizerOpacityPct", p.visualizerOpacityPct)
        put("floatingVisualizer", p.floatingVisualizer)
        put("visualizerInApp", p.visualizerInApp)
        put("visualizerWallpaper", p.visualizerWallpaper)
        put("visualizerLock", p.visualizerLock)
        put("lockScreenPlayer", p.lockScreenPlayer)
        put("liquidGlass", p.liquidGlass)
        put("frostedGlass", p.frostedGlass)
        put("coverColorTheme", p.coverColorTheme)
        put("fontChoice", p.fontChoice.name)
        put("autoUpdateCheck", p.autoUpdateCheck)
        put("librarySource", p.librarySource.name)
        put("selectedFoldersOnly", p.selectedFoldersOnly)
        put("pitchSemitones", p.pitchSemitones)
        put("preampDb", p.preampDb)
        put("loudness", p.loudness)
        put("eqCustomPresets", p.eqCustomPresets)
        put("eqEnabled", p.eqEnabled)
        put("eqPreset", p.eqPreset)
        put("eqBands", p.eqBands)
        put("eqPresetKey", p.eqPresetKey)
        put("bassBoost", p.bassBoost)
        put("virtualizer", p.virtualizer)
        put("playbackSpeed", p.playbackSpeed)
        put("sponsorBlockEnabled", p.sponsorBlockEnabled)
        put("jioSaavnFallback", p.jioSaavnFallback)
        put("crossfadeSec", p.crossfadeSec)
        put("anonymousStats", p.anonymousStats)
        put("musicSourceChoice", p.musicSourceChoice.name)
        put("signInCardDismissed", p.signInCardDismissed)
        put("volumeNormalization", p.volumeNormalization)
        put("normalizationTargetDb", p.normalizationTargetDb)
        put("sleepFadeOut", p.sleepFadeOut)
        put("pauseOnHeadphoneUnplug", p.pauseOnHeadphoneUnplug)
        put("resumeOnHeadphonePlug", p.resumeOnHeadphonePlug)
        put("personalizedAutoplay", p.personalizedAutoplay)
        put("musicHaptics", p.musicHaptics)
        put("musicHapticsIntensity", p.musicHapticsIntensity)
        put("resumeLongSongs", p.resumeLongSongs)
        put("accentChoice", p.accentChoice.name)
        put("playerDesign", p.playerDesign.name)
        put("floatingMiniPlayer", p.floatingMiniPlayer)
        // Toggle only: Last.fm key/secret/session never travel.
        put("lastFmScrobble", p.lastFmScrobble)
        // Sound Lab + Batch 3 (non-secret only).
        put("masterBypass", p.masterBypass)
        put("losslessMode", p.losslessMode)
        put("carAutoEq", p.carAutoEq)
        put("carManual", p.carManual)
        put("carEqCurve", p.carEqCurve)
        put("carEqPresetName", p.carEqPresetName)
        put("autoEqEnabled", p.autoEqEnabled)
        put("autoEqName", p.autoEqName)
        put("autoEqSource", p.autoEqSource)
        put("autoEqProfile", p.autoEqProfile)
        put("peqEnabled", p.peqEnabled)
        put("peqBands", p.peqBands)
        put("peqPresets", p.peqPresets)
        put("bassControl", p.bassControl)
        put("clarityControl", p.clarityControl)
        put("stereoWidth", p.stereoWidth)
        put("roomAmount", p.roomAmount)
        put("soundMode", p.soundMode)
        put("nightEnabled", p.nightEnabled)
        put("nightVolumePct", p.nightVolumePct)
        put("usbExactOutput", p.usbExactOutput)
        put("dohProvider", p.dohProvider.name)
        put("embedDownloadTags", p.embedDownloadTags)
        put("regionOverride", p.regionOverride)
        // Excluded on purpose: cookie, accountName, visitorData,
        // lastFmApiKey/Secret/SessionKey, bandsintownAppId,
        // statsInstallId, subsonicUrl/User/Password,
        // onboardingFolderUri, onboardingAccepted, timestamps.
    }

    /**
     * Merge-import a backup. Returns null when the text is not a
     * Shirabe backup at all; partial problems land in
     * [Summary.warnings] instead of failing the whole import.
     */
    suspend fun importJson(
        context: Context,
        text: String,
        importSettings: Boolean = true,
    ): Summary? {
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }
            .getOrNull() ?: return null
        if ((root["app"] as? JsonPrimitive)?.contentOrNull != "shirabe") return null
        val dao = ShirabeDb.get(context).dao()
        val warnings = mutableListOf<String>()

        fun parseSong(obj: JsonObject): SongEntity? {
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() } ?: return null
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull ?: return null
            val liked = (obj["liked"] as? JsonPrimitive)?.booleanOrNull
                ?: ((obj["liked"] as? JsonPrimitive)?.contentOrNull == "true")
            return SongEntity(
                id = id,
                title = title,
                artist = (obj["artist"] as? JsonPrimitive)?.contentOrNull ?: "",
                artistId = (obj["artistId"] as? JsonPrimitive)?.contentOrNull,
                album = (obj["album"] as? JsonPrimitive)?.contentOrNull,
                albumId = (obj["albumId"] as? JsonPrimitive)?.contentOrNull,
                durationSec = (obj["durationSec"] as? JsonPrimitive)?.intOrNull ?: 0,
                artworkUrl = (obj["artworkUrl"] as? JsonPrimitive)?.contentOrNull,
                liked = liked,
                likedAt = (obj["likedAt"] as? JsonPrimitive)?.longOrNull
                    ?: if (liked) System.currentTimeMillis() else 0L,
                lastPlayedAt = (obj["lastPlayedAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
                playCount = (obj["playCount"] as? JsonPrimitive)?.intOrNull ?: 0,
            )
        }

        suspend fun upsert(entity: SongEntity) {
            dao.insertSong(entity)
            dao.song(entity.id)?.let { existing ->
                dao.updateSong(
                    existing.copy(
                        title = existing.title.ifBlank { entity.title },
                        artist = existing.artist.ifBlank { entity.artist },
                        liked = existing.liked || entity.liked,
                        likedAt = maxOf(existing.likedAt, entity.likedAt),
                        lastPlayedAt = maxOf(existing.lastPlayedAt, entity.lastPlayedAt),
                        playCount = maxOf(existing.playCount, entity.playCount),
                    ),
                )
            }
        }

        var songCount = 0
        var favoriteCount = 0
        var historyCount = 0
        (root["songs"] as? JsonArray).orEmpty().forEach { element ->
            val entity = (element as? JsonObject)?.let { parseSong(it) }
                ?: return@forEach
            upsert(entity)
            songCount++
            if (entity.liked) favoriteCount++
            if (entity.lastPlayedAt > 0) historyCount++
        }

        // Existing playlists by name + exact song-id set, so restoring
        // the same backup twice does not duplicate every playlist.
        val existingPlaylists = dao.playlists().first()
        val existingSignatures = existingPlaylists.map { playlist ->
            playlist.name to dao.playlistSongs(playlist.id).first()
                .map { it.id }.toSet()
        }.toMutableList()

        var playlistCount = 0
        var playlistsSkipped = 0
        (root["playlists"] as? JsonArray).orEmpty().forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() } ?: return@forEach
            val songs = (obj["songs"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let { song -> parseSong(song) } }
            val signature = name to songs.map { it.id }.toSet()
            if (signature in existingSignatures) {
                playlistsSkipped++
                return@forEach
            }
            songs.forEach { upsert(it) }
            val playlistId = dao.insertPlaylist(
                PlaylistEntity(
                    name = name,
                    description = (obj["description"] as? JsonPrimitive)?.contentOrNull ?: "",
                    createdAt = (obj["createdAt"] as? JsonPrimitive)?.longOrNull
                        ?: System.currentTimeMillis(),
                ),
            )
            songs.forEachIndexed { index, entity ->
                dao.insertPlaylistSong(PlaylistSongEntity(playlistId, entity.id, index))
            }
            existingSignatures += signature
            playlistCount++
        }

        var albumCount = 0
        (root["albums"] as? JsonArray).orEmpty().forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
            dao.saveAlbum(
                SavedAlbumEntity(
                    id = id,
                    title = (obj["title"] as? JsonPrimitive)?.contentOrNull ?: "",
                    artist = (obj["artist"] as? JsonPrimitive)?.contentOrNull ?: "",
                    year = (obj["year"] as? JsonPrimitive)?.contentOrNull,
                    artworkUrl = (obj["artworkUrl"] as? JsonPrimitive)?.contentOrNull,
                    savedAt = (obj["savedAt"] as? JsonPrimitive)?.longOrNull
                        ?: System.currentTimeMillis(),
                ),
            )
            albumCount++
        }

        var artistCount = 0
        (root["artists"] as? JsonArray).orEmpty().forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
            dao.followArtist(
                FollowedArtistEntity(
                    id = id,
                    name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: "",
                    artworkUrl = (obj["artworkUrl"] as? JsonPrimitive)?.contentOrNull,
                    followedAt = (obj["followedAt"] as? JsonPrimitive)?.longOrNull
                        ?: System.currentTimeMillis(),
                ),
            )
            artistCount++
        }

        var settingsApplied = false
        val settingsObj = root["settings"] as? JsonObject
        if (importSettings && settingsObj != null) {
            settingsApplied = runCatching {
                applySettings(Settings(context), settingsObj)
                // Importing stats=off must behave like the Settings
                // toggle: purge unsent events so they can never
                // upload after the restore.
                val statsOff = (settingsObj["anonymousStats"]
                    as? JsonPrimitive)?.booleanOrNull == false
                if (statsOff) {
                    runCatching { StatsSender(context).purgeQueue() }
                }
                true
            }.getOrElse {
                warnings += "Settings could not be applied: ${it.message}"
                false
            }
        } else if (importSettings && settingsObj == null) {
            warnings += "This backup has no settings section (older format)."
        }

        return Summary(
            songs = songCount,
            favorites = favoriteCount,
            historyEntries = historyCount,
            playlists = playlistCount,
            playlistsSkippedAsDuplicates = playlistsSkipped,
            albums = albumCount,
            artists = artistCount,
            settingsApplied = settingsApplied,
            warnings = warnings,
        )
    }

    private suspend fun applySettings(settings: Settings, obj: JsonObject) {
        fun bool(key: String) = (obj[key] as? JsonPrimitive)?.booleanOrNull
        fun int(key: String) = (obj[key] as? JsonPrimitive)?.intOrNull
        fun float(key: String) = (obj[key] as? JsonPrimitive)?.floatOrNull
            ?.takeIf { it.isFinite() }
        fun string(key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull

        string("themeMode")?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
                ?.let { value -> settings.setThemeMode(value) }
        }
        bool("dynamicColor")?.let { settings.setDynamicColor(it) }
        bool("wifiOnlyDownloads")?.let { settings.setWifiOnly(it) }
        bool("visualizerEnabled")?.let { settings.setVisualizer(it) }
        string("visualizerStyle")?.let {
            runCatching { VisualizerStyle.valueOf(it) }.getOrNull()
                ?.let { value -> settings.setVisualizerStyle(value) }
        }
        string("visualizerColorMode")?.let {
            runCatching { VisualizerColorMode.valueOf(it) }.getOrNull()
                ?.let { value -> settings.setVisualizerColorMode(value) }
        }
        int("visualizerSizePct")?.let { settings.setVisualizerSizePct(it) }
        int("visualizerSpeedPct")?.let { settings.setVisualizerSpeedPct(it) }
        int("visualizerOpacityPct")?.let { settings.setVisualizerOpacityPct(it) }
        bool("floatingVisualizer")?.let { settings.setFloatingVisualizer(it) }
        bool("visualizerInApp")?.let { settings.setVisualizerInApp(it) }
        bool("visualizerWallpaper")?.let { settings.setVisualizerWallpaper(it) }
        bool("visualizerLock")?.let { settings.setVisualizerLock(it) }
        bool("lockScreenPlayer")?.let { settings.setLockScreenPlayer(it) }
        bool("liquidGlass")?.let { settings.setLiquidGlass(it) }
        bool("frostedGlass")?.let { settings.setFrostedGlass(it) }
        bool("coverColorTheme")?.let { settings.setCoverColorTheme(it) }
        string("fontChoice")?.let {
            runCatching {
                com.sahalikhon.shirabe.data.FontChoice.valueOf(it)
            }.getOrNull()?.let { value -> settings.setFontChoice(value) }
        }
        bool("autoUpdateCheck")?.let { settings.setAutoUpdateCheck(it) }
        // Folder URIs/grants are device-local and not in the
        // backup: importing FOLDERS/selected-folders-only onto a
        // device with no chosen folders showed an empty library.
        val hasLocalFolders = runCatching { settings.current() }
            .getOrNull()?.let {
                it.libraryFolders.lines().any { line -> line.isNotBlank() } ||
                    it.onboardingFolderUri.isNotBlank()
            } ?: false
        string("librarySource")?.let {
            runCatching { LibrarySource.valueOf(it) }.getOrNull()
                ?.let { value ->
                    settings.setLibrarySource(
                        if (value == LibrarySource.FOLDERS &&
                            !hasLocalFolders
                        ) {
                            LibrarySource.ALL
                        } else {
                            value
                        },
                    )
                }
        }
        bool("selectedFoldersOnly")?.let {
            settings.setSelectedFoldersOnly(it && hasLocalFolders)
        }
        int("pitchSemitones")?.let { settings.setPitchSemitones(it) }
        float("preampDb")?.let { settings.setPreampDb(it) }
        int("loudness")?.let { settings.setLoudness(it) }
        string("eqCustomPresets")?.let { settings.setEqCustomPresets(it) }
        bool("eqEnabled")?.let { settings.setEqEnabled(it) }
        int("eqPreset")?.let { settings.setEqPreset(it) }
        string("eqBands")?.let { settings.setEqBands(it) }
        string("eqPresetKey")?.let { settings.setEqPresetKey(it) }
        int("bassBoost")?.let { settings.setBassBoost(it) }
        int("virtualizer")?.let { settings.setVirtualizer(it) }
        float("playbackSpeed")?.let { settings.setSpeed(it) }
        bool("sponsorBlockEnabled")?.let { settings.setSponsorBlock(it) }
        bool("jioSaavnFallback")?.let { settings.setJioSaavnFallback(it) }
        int("crossfadeSec")?.let { settings.setCrossfadeSec(it) }
        bool("anonymousStats")?.let { settings.setAnonymousStats(it) }
        string("musicSourceChoice")?.let {
            runCatching { MusicSourceChoice.valueOf(it) }.getOrNull()
                // Folder choice without its SAF grant would show an
                // empty library; keep the current choice instead.
                ?.takeIf { value -> value != MusicSourceChoice.FOLDER }
                ?.let { value -> settings.setMusicSourceChoice(value) }
        }
        bool("signInCardDismissed")?.let { settings.setSignInCardDismissed(it) }
        bool("volumeNormalization")?.let {
            settings.setVolumeNormalization(it)
        }
        float("normalizationTargetDb")?.let {
            settings.setNormalizationTargetDb(it)
        }
        bool("sleepFadeOut")?.let { settings.setSleepFadeOut(it) }
        bool("pauseOnHeadphoneUnplug")?.let {
            settings.setPauseOnHeadphoneUnplug(it)
        }
        bool("resumeOnHeadphonePlug")?.let {
            settings.setResumeOnHeadphonePlug(it)
        }
        bool("personalizedAutoplay")?.let {
            settings.setPersonalizedAutoplay(it)
        }
        bool("musicHaptics")?.let { settings.setMusicHaptics(it) }
        int("musicHapticsIntensity")?.let {
            settings.setMusicHapticsIntensity(it)
        }
        bool("resumeLongSongs")?.let { settings.setResumeLongSongs(it) }
        string("accentChoice")?.let {
            runCatching { AccentChoice.valueOf(it) }.getOrNull()
                ?.let { value -> settings.setAccentChoice(value) }
        }
        string("playerDesign")?.let {
            runCatching { PlayerDesign.valueOf(it) }.getOrNull()
                ?.let { value -> settings.setPlayerDesign(value) }
        }
        bool("floatingMiniPlayer")?.let {
            settings.setFloatingMiniPlayer(it)
        }
        bool("lastFmScrobble")?.let { settings.setLastFmScrobble(it) }
        bool("masterBypass")?.let { settings.setMasterBypass(it) }
        bool("losslessMode")?.let { settings.setLosslessMode(it) }
        bool("carAutoEq")?.let { settings.setCarAutoEq(it) }
        bool("carManual")?.let { settings.setCarManual(it) }
        val carCurve = string("carEqCurve")
        if (carCurve != null) {
            settings.setCarEqCurve(
                carCurve,
                string("carEqPresetName") ?: "Road",
            )
        }
        // AutoEq identity travels as one unit (enabled+name+source+
        // profile), matching Settings.setAutoEq.
        val autoEqProfile = string("autoEqProfile")
        if (autoEqProfile != null) {
            settings.setAutoEq(
                enabled = bool("autoEqEnabled") ?: false,
                name = string("autoEqName").orEmpty(),
                source = string("autoEqSource").orEmpty(),
                profile = autoEqProfile,
            )
        } else {
            bool("autoEqEnabled")?.let { settings.setAutoEqEnabled(it) }
        }
        bool("peqEnabled")?.let { settings.setPeqEnabled(it) }
        string("peqBands")?.let { settings.setPeqBands(it) }
        string("peqPresets")?.let { settings.setPeqPresets(it) }
        int("bassControl")?.let { settings.setBassControl(it) }
        int("clarityControl")?.let { settings.setClarityControl(it) }
        int("stereoWidth")?.let { settings.setStereoWidth(it) }
        int("roomAmount")?.let { settings.setRoomAmount(it) }
        string("soundMode")
            ?.takeIf {
                it in setOf(
                    "NONE", "SLOWED", "SPED", "EIGHT_D", "SING_ALONG",
                )
            }
            ?.let { settings.setSoundMode(it) }
        bool("nightEnabled")?.let { settings.setNightEnabled(it) }
        int("nightVolumePct")?.let { settings.setNightVolumePct(it) }
        bool("usbExactOutput")?.let { settings.setUsbExactOutput(it) }
        string("dohProvider")?.let {
            runCatching {
                com.sahalikhon.shirabe.data.DohProvider.valueOf(it)
            }.getOrNull()?.let { value -> settings.setDohProvider(value) }
        }
        bool("embedDownloadTags")?.let {
            settings.setEmbedDownloadTags(it)
        }
        string("regionOverride")?.let { settings.setRegionOverride(it) }
    }

    /** Write the backup to a user-picked document (CreateDocument). */
    suspend fun exportToUri(context: Context, uri: Uri): Boolean =
        writeTextToUri(context, uri, exportJson(context))

    /** Read + merge-import a user-picked document (OpenDocument). */
    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        importSettings: Boolean = true,
    ): Summary? {
        val text = readTextFromUri(context, uri) ?: return null
        return importJson(context, text, importSettings)
    }
}

suspend fun writeTextToUri(context: Context, uri: Uri, text: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
            } != null
        }.getOrDefault(false)
    }

suspend fun readTextFromUri(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                // Backups/playlists are small; cap reads so a wrong
                // huge file cannot OOM the app.
                val bytes = stream.readNBytesCompat(16 * 1024 * 1024)
                String(bytes, Charsets.UTF_8)
            }
        }.getOrNull()
    }

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val buffer = java.io.ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    var total = 0
    while (true) {
        val read = read(chunk)
        if (read < 0) break
        total += read
        if (total > limit) throw IllegalStateException("File too large")
        buffer.write(chunk, 0, read)
    }
    return buffer.toByteArray()
}

// ---------------------------------------------------------------------
// 7. Smart playlists (computed, never stored)
// ---------------------------------------------------------------------

enum class SmartPlaylistKind(val title: String, val subtitle: String) {
    MOST_PLAYED("Most played", "Your most played songs"),
    RECENTLY_ADDED("Recently added", "Newest songs on this device"),
    RECENTLY_PLAYED("Recently played", "From your listening history"),
    FAVORITES("Favorites", "Songs you liked"),
}

data class SmartPlaylist(
    val kind: SmartPlaylistKind,
    val songs: List<Song>,
) {
    val title: String get() = kind.title
    val subtitle: String get() = kind.subtitle
}

object SmartPlaylists {

    /**
     * All four smart playlists. [deviceInfos] feeds Recently added;
     * when empty and the audio permission is granted it is queried
     * here, otherwise Recently added is simply empty (no crash, no
     * permission request from this layer).
     */
    suspend fun load(
        context: Context,
        deviceInfos: List<DeviceSongInfo> = emptyList(),
        limit: Int = 100,
    ): List<SmartPlaylist> {
        val dao = ShirabeDb.get(context).dao()
        val infos = deviceInfos.ifEmpty {
            if (DeviceMusic.hasPermission(context)) {
                queryDeviceSongInfo(context)
            } else {
                emptyList()
            }
        }
        val deviceById = infos.associateBy { it.song.id }
        fun playable(entity: SongEntity): Song {
            // Prefer the live device row: it carries the real
            // content URI and current metadata.
            deviceById[entity.id]?.let { return it.song }
            return entity.toPlayableSong()
        }
        val mostPlayed = dao.mostPlayed().first()
            .filter { it.playCount > 0 }
            .take(limit)
            .map { playable(it) }
        val recentlyPlayed = dao.history().first()
            .take(limit)
            .map { playable(it) }
        val favorites = dao.liked().first()
            .take(limit)
            .map { playable(it) }
        val recentlyAdded = infos
            .sortedByDescending { it.dateAddedSec }
            .take(limit)
            .map { it.song }
        return listOf(
            SmartPlaylist(SmartPlaylistKind.MOST_PLAYED, mostPlayed),
            SmartPlaylist(SmartPlaylistKind.RECENTLY_ADDED, recentlyAdded),
            SmartPlaylist(SmartPlaylistKind.RECENTLY_PLAYED, recentlyPlayed),
            SmartPlaylist(SmartPlaylistKind.FAVORITES, favorites),
        )
    }

    suspend fun loadOne(
        context: Context,
        kind: SmartPlaylistKind,
        deviceInfos: List<DeviceSongInfo> = emptyList(),
        limit: Int = 100,
    ): SmartPlaylist = load(context, deviceInfos, limit).first { it.kind == kind }
}

// ---------------------------------------------------------------------
// 11. M3U8 import / export
// ---------------------------------------------------------------------

/**
 * Extended M3U (UTF-8). Online songs are written as YouTube Music
 * watch URLs, device songs as their content URI (or a caller-supplied
 * path, e.g. the relative Artist/Album/file path used by collection
 * export). A `#SHIRABE-ID:` comment line before each entry lets
 * Shirabe re-import its own files exactly; other players ignore it.
 */
object M3u8 {

    const val MIME_TYPE = "audio/x-mpegurl"

    data class Entry(
        val title: String,
        val artist: String,
        val durationSec: Int,
        val location: String,
        val shirabeId: String? = null,
    )

    data class ImportResult(
        val playlistId: Long?,
        val playlistName: String,
        val matched: Int,
        val unmatched: List<Entry>,
        val message: String,
    )

    fun export(
        songs: List<Song>,
        playlistName: String? = null,
        locationFor: (Song) -> String? = { null },
    ): String = buildString {
        appendLine("#EXTM3U")
        if (!playlistName.isNullOrBlank()) {
            appendLine("#PLAYLIST:${playlistName.replace(Regex("""[\r\n]"""), " ")}")
        }
        songs.forEach { song ->
            val location = locationFor(song)
                ?: song.localContentUri()
                ?: "https://music.youtube.com/watch?v=${song.id}"
            appendLine("#SHIRABE-ID:${song.id}")
            val label = if (song.artist.isBlank()) {
                song.title
            } else {
                "${song.artist} - ${song.title}"
            }.replace(Regex("""[\r\n]"""), " ")
            appendLine("#EXTINF:${song.durationSec},$label")
            appendLine(location)
        }
    }

    fun parse(text: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        var pendingTitle = ""
        var pendingArtist = ""
        var pendingDuration = 0
        var pendingId: String? = null
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim().removePrefix("\uFEFF")
            when {
                line.isEmpty() -> Unit
                line.startsWith("#SHIRABE-ID:") ->
                    pendingId = line.removePrefix("#SHIRABE-ID:").trim()
                        .takeIf { it.isNotEmpty() }
                line.startsWith("#EXTINF:") -> {
                    val rest = line.removePrefix("#EXTINF:")
                    pendingDuration = rest.substringBefore(',')
                        .trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
                    val label = rest.substringAfter(',', "").trim()
                    if (" - " in label) {
                        pendingArtist = label.substringBefore(" - ").trim()
                        pendingTitle = label.substringAfter(" - ").trim()
                    } else {
                        pendingArtist = ""
                        pendingTitle = label
                    }
                }
                line.startsWith("#") -> Unit // EXT M3U/PLAYLIST/GRP etc.
                else -> {
                    val fallbackTitle = line.substringAfterLast('/')
                        .substringBeforeLast('.')
                        .replace("%20", " ")
                    entries += Entry(
                        title = pendingTitle.ifBlank { fallbackTitle },
                        artist = pendingArtist,
                        durationSec = pendingDuration,
                        location = line,
                        shirabeId = pendingId,
                    )
                    pendingTitle = ""
                    pendingArtist = ""
                    pendingDuration = 0
                    pendingId = null
                }
            }
        }
        return entries
    }

    /**
     * Import as a new playlist. Matching order per entry: Shirabe ID,
     * YouTube video ID in the location, MediaStore content URI, then
     * normalized title+artist against device songs and the library,
     * then file-name against device display names. Unmatched entries
     * are returned, never silently dropped; no playlist is created
     * when nothing matched.
     */
    suspend fun importToPlaylist(
        context: Context,
        text: String,
        playlistName: String,
    ): ImportResult {
        val entries = parse(text)
        if (entries.isEmpty()) {
            return ImportResult(
                playlistId = null,
                playlistName = playlistName,
                matched = 0,
                unmatched = emptyList(),
                message = "No songs found in this playlist file.",
            )
        }
        val dao = ShirabeDb.get(context).dao()
        val deviceInfos = if (DeviceMusic.hasPermission(context)) {
            queryDeviceSongInfo(context)
        } else {
            emptyList()
        }
        val library = (
            dao.liked().first() + dao.history().first() +
                dao.mostPlayed().first()
            ).distinctBy { it.id }
        val deviceById = deviceInfos.associateBy { it.song.id }
        val deviceByTitleArtist = deviceInfos.groupBy {
            normalizeForMatch(it.song.title) to normalizeForMatch(it.song.artist)
        }
        val deviceByTitle = deviceInfos.groupBy { normalizeForMatch(it.song.title) }
        val deviceByFileName = deviceInfos.associateBy {
            it.displayName.lowercase()
        }
        val libraryByTitleArtist = library.groupBy {
            normalizeForMatch(it.title) to normalizeForMatch(it.artist)
        }

        val matchedSongs = mutableListOf<Song>()
        val unmatched = mutableListOf<Entry>()
        entries.forEach { entry ->
            val song = matchEntry(
                entry = entry,
                deviceById = deviceById,
                deviceByTitleArtist = deviceByTitleArtist,
                deviceByTitle = deviceByTitle,
                deviceByFileName = deviceByFileName,
                libraryByTitleArtist = libraryByTitleArtist,
            ) ?: entry.shirabeId?.let { id ->
                // Our own export of an online song not in the library
                // yet: the ID alone is enough to recreate it.
                if (!id.startsWith(Song.LOCAL_ID_PREFIX)) {
                    Song(
                        id = id,
                        title = entry.title.ifBlank { "Unknown" },
                        artist = entry.artist,
                        durationSec = entry.durationSec,
                    )
                } else {
                    null
                }
            } ?: YouTubeLinkParser.parse(entry.location)?.let { parsed ->
                (parsed as? ParsedLink.Video)?.let { video ->
                    Song(
                        id = video.videoId,
                        title = entry.title.ifBlank { "Unknown" },
                        artist = entry.artist,
                        durationSec = entry.durationSec,
                    )
                }
            }
            if (song != null) {
                if (matchedSongs.none { it.id == song.id }) matchedSongs += song
            } else {
                unmatched += entry
            }
        }

        if (matchedSongs.isEmpty()) {
            return ImportResult(
                playlistId = null,
                playlistName = playlistName,
                matched = 0,
                unmatched = unmatched,
                message = "None of the ${entries.size} songs could be " +
                    "matched to this device or your library.",
            )
        }
        matchedSongs.forEach { dao.insertSong(SongEntity.from(it)) }
        val name = playlistName.ifBlank { "Imported playlist" }
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = name))
        matchedSongs.forEachIndexed { index, song ->
            dao.insertPlaylistSong(PlaylistSongEntity(playlistId, song.id, index))
        }
        return ImportResult(
            playlistId = playlistId,
            playlistName = name,
            matched = matchedSongs.size,
            unmatched = unmatched,
            message = "Imported ${matchedSongs.size} of ${entries.size} songs" +
                if (unmatched.isEmpty()) "." else
                    "; ${unmatched.size} could not be matched.",
        )
    }

    private fun matchEntry(
        entry: Entry,
        deviceById: Map<String, DeviceSongInfo>,
        deviceByTitleArtist: Map<Pair<String, String>, List<DeviceSongInfo>>,
        deviceByTitle: Map<String, List<DeviceSongInfo>>,
        deviceByFileName: Map<String, DeviceSongInfo>,
        libraryByTitleArtist: Map<Pair<String, String>, List<SongEntity>>,
    ): Song? {
        entry.shirabeId?.let { id -> deviceById[id]?.let { return it.song } }
        // content://media/external/audio/media/<id> from our export.
        val mediaId = Regex("""content://media/[^/]+/audio/media/(\d+)""")
            .find(entry.location)?.groupValues?.getOrNull(1)
        if (mediaId != null) {
            deviceById[Song.LOCAL_ID_PREFIX + mediaId]?.let { return it.song }
        }
        val titleKey = normalizeForMatch(entry.title)
        val artistKey = normalizeForMatch(entry.artist)
        if (titleKey.isNotEmpty() && artistKey.isNotEmpty()) {
            deviceByTitleArtist[titleKey to artistKey]
                ?.firstOrNull()?.let { return it.song }
            libraryByTitleArtist[titleKey to artistKey]
                ?.firstOrNull()?.let { return it.toPlayableSong() }
        }
        // File-name match (playlists exported by other players).
        val fileName = entry.location.substringAfterLast('/')
            .substringAfterLast('\\').lowercase()
        if (fileName.isNotEmpty()) {
            deviceByFileName[fileName]?.let { return it.song }
            runCatching { Uri.decode(fileName) }.getOrNull()?.let { decoded ->
                deviceByFileName[decoded]?.let { return it.song }
            }
        }
        // Title-only match only when it is unambiguous on device.
        if (titleKey.isNotEmpty()) {
            val byTitle = deviceByTitle[titleKey].orEmpty()
            if (byTitle.size == 1) return byTitle.first().song
        }
        return null
    }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        songs: List<Song>,
        playlistName: String? = null,
    ): Boolean = writeTextToUri(context, uri, export(songs, playlistName))

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        playlistName: String,
    ): ImportResult {
        val text = readTextFromUri(context, uri)
            ?: return ImportResult(
                playlistId = null,
                playlistName = playlistName,
                matched = 0,
                unmatched = emptyList(),
                message = "Could not read that file.",
            )
        return importToPlaylist(context, text, playlistName)
    }
}

// ---------------------------------------------------------------------
// 22. Paste-a-link parsing + album/playlist download queue
// ---------------------------------------------------------------------

sealed interface ParsedLink {
    /** Single video/song; [playlistId] when the link carried one. */
    data class Video(val videoId: String, val playlistId: String? = null) : ParsedLink

    /** YouTube Music album page (browseId, usually MPREb...). */
    data class Album(val browseId: String) : ParsedLink

    /**
     * Playlist ID (PL..., OLAK5uy... album playlist, RD... radio).
     * InnerTube has no dedicated playlist endpoint; the download
     * helper tries the standard "VL"+id browse route and reports
     * honestly when that yields nothing.
     */
    data class Playlist(val playlistId: String) : ParsedLink

    /** Artist/channel page (UC... browseId). */
    data class Artist(val browseId: String) : ParsedLink
}

object YouTubeLinkParser {

    private val videoIdPattern = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val playlistIdPattern = Regex("""^[A-Za-z0-9_-]{10,}$""")
    private val bareVideoId = Regex("""^[A-Za-z0-9_-]{11}$""")

    /** Parse a pasted URL (or bare video ID). Null when unrecognized. */
    fun parse(input: String): ParsedLink? {
        // Shared text often wraps the URL: "Title https://youtu.be/.."
        val extracted = Regex("""https?://\S+""").find(input)?.value
            ?.trimEnd('.', ',', ')', ']', '"', '\'')
        val text = (extracted ?: input).trim()
        if (text.isEmpty()) return null
        if (bareVideoId.matches(text)) return ParsedLink.Video(text)
        val withScheme = if (text.contains("://")) text else "https://$text"
        val uri = runCatching { Uri.parse(withScheme) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
        val isYouTube = host == "youtube.com" || host == "music.youtube.com" ||
            host == "m.youtube.com" || host == "youtu.be" ||
            host.endsWith(".youtube.com")
        if (!isYouTube) return null
        val segments = uri.pathSegments.filter { it.isNotEmpty() }
        val listParam = uri.getQueryParameter("list")
            ?.takeIf { playlistIdPattern.matches(it) }

        if (host == "youtu.be") {
            val id = segments.firstOrNull()
            return if (id != null && videoIdPattern.matches(id)) {
                ParsedLink.Video(id, listParam)
            } else {
                null
            }
        }
        return when (segments.firstOrNull()) {
            "watch" -> {
                val id = uri.getQueryParameter("v")
                if (id != null && videoIdPattern.matches(id)) {
                    ParsedLink.Video(id, listParam)
                } else {
                    listParam?.let { ParsedLink.Playlist(it) }
                }
            }
            "playlist" -> listParam?.let { ParsedLink.Playlist(it) }
            "shorts", "live", "embed", "v" -> {
                val id = segments.getOrNull(1)
                if (id != null && videoIdPattern.matches(id)) {
                    ParsedLink.Video(id, listParam)
                } else {
                    null
                }
            }
            "browse" -> {
                val browseId = segments.getOrNull(1) ?: return null
                when {
                    browseId.startsWith("MPRE") -> ParsedLink.Album(browseId)
                    browseId.startsWith("UC") -> ParsedLink.Artist(browseId)
                    browseId.startsWith("VL") ->
                        ParsedLink.Playlist(browseId.removePrefix("VL"))
                    else -> null
                }
            }
            "channel" -> segments.getOrNull(1)
                ?.takeIf { it.startsWith("UC") }
                ?.let { ParsedLink.Artist(it) }
            else -> listParam?.let { ParsedLink.Playlist(it) }
        }
    }

    fun describe(link: ParsedLink): String = when (link) {
        is ParsedLink.Video -> "Song link"
        is ParsedLink.Album -> "Album link"
        is ParsedLink.Playlist -> "Playlist link"
        is ParsedLink.Artist -> "Artist link"
    }
}

/**
 * Download queue on top of the existing [DownloadManager]: songs are
 * downloaded one after another (DownloadManager itself de-dupes and
 * persists pending entries, so process death mid-queue is handled by
 * its resumePending on next launch).
 */
object LinkDownloads {

    // Own scope: leaving Tools/Search must not cancel a queued
    // album/playlist download sequence.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class Result(
        val total: Int,
        val downloaded: Int,
        /** Accepted but waiting (e.g. Wi-Fi-only setting). */
        val queued: Int,
        val failedTitles: List<String>,
        val message: String,
    )

    /**
     * Resolve a pasted link to songs without downloading: album pages
     * via InnerTube.album, playlists via the VL browse route, a single
     * video via InnerTube.related exact-ID match (real metadata, no
     * fake stub titles). Empty + message when resolution is not
     * possible with the current InnerTube surface.
     */
    suspend fun resolveSongs(
        innerTube: InnerTube,
        link: ParsedLink,
    ): Pair<List<Song>, String> = try {
        when (link) {
            is ParsedLink.Album -> {
                val page = innerTube.album(link.browseId)
                page.songs to "Album: ${page.album.title}"
            }
            is ParsedLink.Playlist -> {
                val page = runCatching { innerTube.album("VL" + link.playlistId) }
                    .getOrNull()
                if (page != null && page.songs.isNotEmpty()) {
                    page.songs to "Playlist: ${page.album.title}"
                } else {
                    emptyList<Song>() to
                        "Shirabe could not open this playlist. " +
                        "Album links and song links work; some playlists " +
                        "(private, radio/mix) cannot be opened."
                }
            }
            is ParsedLink.Video -> {
                // Exact-ID match from related, then search; last
                // resort a bare-ID song so a valid link always
                // downloads instead of dead-ending.
                val match = runCatching { innerTube.related(link.videoId) }
                    .getOrDefault(emptyList())
                    .firstOrNull { it.id == link.videoId }
                    ?: runCatching { innerTube.search(link.videoId).songs }
                        .getOrDefault(emptyList())
                        .firstOrNull { it.id == link.videoId }
                    ?: Song(id = link.videoId, title = "Downloaded song", artist = "")
                listOf(match) to if (link.playlistId != null) {
                    // Honest: a watch+list link downloads only the
                    // song; the playlist part is not fetched.
                    "Song: ${match.title} (only this song — the " +
                        "playlist in that link is not downloaded; " +
                        "paste the playlist link itself for that)"
                } else {
                    "Song: ${match.title}"
                }
            }
            is ParsedLink.Artist ->
                emptyList<Song>() to
                    "That is an artist page link. Open the artist and " +
                    "download an album or song from there."
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        emptyList<Song>() to
            "Could not open that link (${error.message ?: "network error"})."
    }

    /** Download [songs] sequentially; progress is (done, total, title). */
    suspend fun downloadSongs(
        context: Context,
        songs: List<Song>,
        innerTube: InnerTube,
        settings: Settings,
        onProgress: (done: Int, total: Int, currentTitle: String) -> Unit = { _, _, _ -> },
    ): Result = scope.async {
        downloadSongsInternal(context, songs, innerTube, settings, onProgress)
    }.await()

    private suspend fun downloadSongsInternal(
        context: Context,
        songs: List<Song>,
        innerTube: InnerTube,
        settings: Settings,
        onProgress: (done: Int, total: Int, currentTitle: String) -> Unit = { _, _, _ -> },
    ): Result {
        val online = songs.filter { !it.isLocal }.distinctBy { it.id }
        // Fresh Download action: earlier pause/cancel marks for
        // these songs no longer apply. Pause/cancel DURING this
        // queue stays authoritative (retry pass does not clear).
        DownloadManager.prepareQueue(online)
        // Persist the WHOLE queue before the first transfer: album
        // downloads used to lose every track after the first when
        // the page/process went away mid-queue.
        DownloadManager.enqueuePending(context, online)
        var downloaded = 0
        var queued = 0
        var pausedOrCancelled = 0
        val failed = mutableListOf<String>()
        val failedSongs = mutableListOf<Song>()
        online.forEachIndexed { index, song ->
            onProgress(index, online.size, song.title)
            if (DownloadManager.isPausedOrCancelled(song.id)) {
                pausedOrCancelled++
                return@forEachIndexed
            }
            val ok = try {
                DownloadManager.download(context, song, innerTube, settings)
            } catch (error: CancellationException) {
                // Cancelling one song must not abort the queue;
                // only this queue job's own cancellation does.
                if (kotlinx.coroutines.currentCoroutineContext()
                        [kotlinx.coroutines.Job]?.isActive == true
                ) {
                    false
                } else {
                    throw error
                }
            } catch (_: Exception) {
                false
            }
            when {
                ok -> downloaded++
                DownloadManager.isPausedOrCancelled(song.id) ->
                    pausedOrCancelled++
                DownloadManager.progress.value[song.id]?.state
                    ?.contains("Wi-Fi") == true -> queued++
                else -> { failed += song.title; failedSongs += song }
            }
        }
        // One full retry pass for failed tracks (fresh stream URLs),
        // so a single stall never drops a track from the album.
        if (failedSongs.isNotEmpty()) {
            val retry = failedSongs.toList()
            failed.clear(); failedSongs.clear()
            retry.forEach { song ->
                // Retry never resurrects a paused/cancelled song.
                if (DownloadManager.isPausedOrCancelled(song.id)) {
                    pausedOrCancelled++
                    return@forEach
                }
                onProgress(online.size - retry.size, online.size, song.title)
                val ok = try {
                    DownloadManager.download(context, song, innerTube, settings)
                } catch (error: CancellationException) {
                    if (kotlinx.coroutines.currentCoroutineContext()
                            [kotlinx.coroutines.Job]?.isActive == true
                    ) {
                        false
                    } else {
                        throw error
                    }
                } catch (_: Exception) { false }
                when {
                    ok -> downloaded++
                    DownloadManager.isPausedOrCancelled(song.id) ->
                        pausedOrCancelled++
                    else -> failed += song.title
                }
            }
        }
        onProgress(online.size, online.size, "")
        val skippedLocal = songs.filter { it.isLocal }
            .distinctBy { it.id }.size
        val message = buildString {
            append("Downloaded $downloaded of ${online.size} songs.")
            if (queued > 0) append(" $queued waiting for Wi-Fi.")
            if (pausedOrCancelled > 0) {
                append(" $pausedOrCancelled paused or cancelled.")
            }
            if (failed.isNotEmpty()) append(" ${failed.size} failed.")
            if (skippedLocal > 0) {
                append(" $skippedLocal already on this device, skipped.")
            }
        }
        return Result(
            total = online.size,
            downloaded = downloaded,
            queued = queued,
            failedTitles = failed,
            message = message,
        )
    }

    /** Paste-link end to end: parse, resolve, queue downloads. */
    suspend fun downloadFromLink(
        context: Context,
        input: String,
        innerTube: InnerTube,
        settings: Settings,
        onProgress: (done: Int, total: Int, currentTitle: String) -> Unit = { _, _, _ -> },
    ): Result {
        val link = YouTubeLinkParser.parse(input)
            ?: return Result(
                total = 0,
                downloaded = 0,
                queued = 0,
                failedTitles = emptyList(),
                message = "That does not look like a YouTube or " +
                    "YouTube Music link.",
            )
        val (songs, resolveMessage) = resolveSongs(innerTube, link)
        if (songs.isEmpty()) {
            return Result(
                total = 0,
                downloaded = 0,
                queued = 0,
                failedTitles = emptyList(),
                message = resolveMessage,
            )
        }
        val result = downloadSongs(context, songs, innerTube, settings, onProgress)
        return result.copy(message = "$resolveMessage. ${result.message}")
    }

    /**
     * Album download queue (album page button). Uses the songs the
     * album page already loaded instead of rebuilding a browse link
     * and resolving it again: that round trip failed whenever the
     * browseId was not an MPRE album id the link parser accepts,
     * and leaving the page could cancel the resolve. downloadSongs
     * runs in this object's own scope, so the queue keeps going.
     */
    suspend fun downloadAlbum(
        context: Context,
        songs: List<Song>,
        innerTube: InnerTube,
        settings: Settings,
        onProgress: (done: Int, total: Int, currentTitle: String) -> Unit = { _, _, _ -> },
    ): Result = downloadSongs(context, songs, innerTube, settings, onProgress)
}

/** True when a downloaded file for [song] exists (collection export). */
internal fun downloadedFileFor(context: Context, downloadPath: String?): File? =
    downloadPath?.takeIf { it.isNotBlank() }
        ?.let { File(it) }
        ?.takeIf { it.exists() && it.length() > 0 }
