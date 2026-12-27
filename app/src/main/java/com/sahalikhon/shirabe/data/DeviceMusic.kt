package com.sahalikhon.shirabe.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Offline music already on the phone, via MediaStore. Songs come back as
 * [Song]s with `local:<id>` ids and content:// [Song.localUri]s, so the
 * existing player/queue/likes/history paths work unchanged and the
 * InnerTube resolver is never invoked for them.
 *
 * Library-folder settings are honoured on a best-effort basis: SAF tree
 * URIs are decoded to a relative path ("Music/…") and matched against
 * MediaStore RELATIVE_PATH (API 29+) or the DATA path (older). SD-card
 * volume identity is not in RELATIVE_PATH, so folder matching across
 * volumes is by path only (basic). Internal/SD-card source uses
 * VOLUME_NAME (API 29+) or the DATA path prefix (older).
 */
object DeviceMusic {

    /** Runtime permission for audio on this Android version. */
    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED

    /** All device songs (title-sorted), filtered by library settings. */
    suspend fun scan(context: Context, prefs: Settings.Prefs): List<Song> =
        withContext(Dispatchers.IO) {
            runCatching { query(context.applicationContext, prefs) }
                .getOrDefault(emptyList())
        }

    private fun query(context: Context, prefs: Settings.Prefs): List<Song> {
        val audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
        )
        if (Build.VERSION.SDK_INT >= 29) {
            columns += MediaStore.Audio.Media.RELATIVE_PATH
            columns += MediaStore.Audio.Media.VOLUME_NAME
        } else {
            @Suppress("DEPRECATION")
            columns += MediaStore.Audio.Media.DATA
        }
        val folderPaths = folderPaths(prefs)
        val songs = mutableListOf<Song>()
        context.contentResolver.query(
            audio,
            columns.toTypedArray(),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val relCol = if (Build.VERSION.SDK_INT >= 29) {
                cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                -1
            }
            val volumeCol = if (Build.VERSION.SDK_INT >= 29) {
                cursor.getColumnIndex(MediaStore.Audio.Media.VOLUME_NAME)
            } else {
                -1
            }
            @Suppress("DEPRECATION")
            val dataCol = if (Build.VERSION.SDK_INT < 29) {
                cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            } else {
                -1
            }
            while (cursor.moveToNext()) {
                val relativePath = when {
                    relCol >= 0 -> cursor.getString(relCol).orEmpty()
                    dataCol >= 0 -> relativeFromDataPath(cursor.getString(dataCol).orEmpty())
                    else -> ""
                }
                val volume = if (volumeCol >= 0) cursor.getString(volumeCol).orEmpty() else ""
                val dataPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                if (!matchesSource(prefs.librarySource, volume, dataPath)) continue
                if (folderPaths.isNotEmpty() &&
                    folderPaths.none { relativePath.startsWith(it, ignoreCase = true) }
                ) {
                    continue
                }
                val mediaId = cursor.getLong(idCol)
                val albumId = cursor.getLong(albumIdCol)
                val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                    ?: cursor.getString(nameCol)?.substringBeforeLast('.')
                    ?: "Unknown"
                val artist = cursor.getString(artistCol)
                    ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    ?: "Unknown artist"
                songs += Song(
                    id = Song.LOCAL_ID_PREFIX + mediaId,
                    title = title,
                    artist = artist,
                    album = cursor.getString(albumCol)
                        ?.takeIf { it.isNotBlank() && it != "<unknown>" },
                    durationSec = (cursor.getLong(durationCol) / 1000).toInt(),
                    artworkUrl = if (albumId > 0) {
                        ContentUris.withAppendedId(
                            Uri.parse("content://media/external/audio/albumart"),
                            albumId,
                        ).toString()
                    } else {
                        null
                    },
                    localUri = ContentUris.withAppendedId(audio, mediaId).toString(),
                )
            }
        }
        return songs
    }

    private fun matchesSource(source: LibrarySource, volume: String, dataPath: String): Boolean =
        when (source) {
            LibrarySource.ALL, LibrarySource.FOLDERS -> true
            LibrarySource.INTERNAL ->
                if (volume.isNotEmpty()) {
                    volume == MediaStore.VOLUME_EXTERNAL_PRIMARY
                } else {
                    dataPath.startsWith("/storage/emulated/")
                }
            LibrarySource.SD_CARD ->
                if (volume.isNotEmpty()) {
                    volume != MediaStore.VOLUME_EXTERNAL_PRIMARY
                } else {
                    dataPath.startsWith("/storage/") &&
                        !dataPath.startsWith("/storage/emulated/")
                }
        }

    /**
     * Relative folder paths to keep, or empty for "no folder filter".
     * Active when selected-folders-only is on or the source is Folders,
     * and at least one chosen SAF tree decodes to a path.
     */
    private fun folderPaths(prefs: Settings.Prefs): List<String> {
        if (!prefs.selectedFoldersOnly && prefs.librarySource != LibrarySource.FOLDERS) {
            return emptyList()
        }
        return prefs.libraryFolders.lines()
            .mapNotNull { treeUriToRelativePath(it.trim()) }
            .filter { it.isNotEmpty() }
            .map { if (it.endsWith("/")) it else "$it/" }
            .distinct()
    }

    /** "content://…/tree/primary%3AMusic%2FRock" -> "Music/Rock". */
    private fun treeUriToRelativePath(treeUri: String): String? {
        if (treeUri.isBlank()) return null
        val decoded = runCatching { Uri.decode(treeUri) }.getOrNull() ?: return null
        val docId = decoded.substringAfter("/tree/", "").substringBefore("/document/")
        if (docId.isBlank()) return null
        // docId is "<volume>:<relative path>"; volume root -> "" (no filter).
        return docId.substringAfter(":", "").trim('/')
    }

    /** "/storage/emulated/0/Music/x.mp3" -> "Music/". */
    private fun relativeFromDataPath(dataPath: String): String {
        val parts = dataPath.split('/')
        // ["", "storage", "<volume>", ...folders, file]
        if (parts.size < 5) return ""
        return parts.drop(3).dropLast(1).joinToString("/") + "/"
    }
}
