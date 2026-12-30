package com.sahalikhon.shirabe.data

import android.annotation.SuppressLint

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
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

    /**
     * All offline songs for the chosen source (title-sorted).
     * FOLDER choice scans the picked SAF tree recursively and needs
     * no runtime permission; otherwise the MediaStore library is used
     * (caller checks the audio permission first).
     */
    suspend fun scan(context: Context, prefs: Settings.Prefs): List<Song> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (prefs.musicSourceChoice == MusicSourceChoice.FOLDER &&
                    prefs.onboardingFolderUri.isNotBlank()
                ) {
                    // Every chosen folder, not just the onboarding one.
                    val trees = (listOf(prefs.onboardingFolderUri) +
                        prefs.libraryFolders.lines())
                        .map { it.trim() }.filter { it.isNotBlank() }.distinct()
                    trees.flatMap { tree ->
                        runCatching {
                            scanFolder(context.applicationContext, tree)
                        }.getOrDefault(emptyList())
                    }.distinctBy { it.localUri }
                } else {
                    query(context.applicationContext, prefs)
                }
            }.getOrDefault(emptyList())
        }

    private val audioExtensions = setOf(
        "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav",
        "wma", "aiff", "aif", "amr", "mid", "midi", "mp4",
    )

    /**
     * Recursive SAF tree walk via DocumentsContract (no extra
     * dependency). Songs keep their document content URIs, so the
     * existing local playback path plays them unchanged. Metadata
     * beyond the file name is not read here (basic): title from the
     * file name, artist left as unknown.
     */
    private fun scanFolder(context: Context, treeUriString: String): List<Song> {
        val treeUri = Uri.parse(treeUriString)
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val songs = mutableListOf<Song>()
        val stack = ArrayDeque<Pair<String, String>>() // documentId to folder name
        stack.addLast(rootId to "")
        var guard = 0
        while (stack.isNotEmpty() && guard < 5000) {
            guard++
            val (parentId, folderName) = stack.removeLast()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri, parentId,
            )
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            context.contentResolver.query(childrenUri, columns, null, null, null)
                ?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    )
                    val nameCol = cursor.getColumnIndexOrThrow(
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    )
                    val mimeCol = cursor.getColumnIndexOrThrow(
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                    )
                    val modifiedCol = cursor.getColumnIndex(
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    )
                    val sizeCol = cursor.getColumnIndex(
                        DocumentsContract.Document.COLUMN_SIZE,
                    )
                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(idCol) ?: continue
                        val name = cursor.getString(nameCol).orEmpty()
                        val mime = cursor.getString(mimeCol).orEmpty()
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            stack.addLast(docId to name)
                            continue
                        }
                        val ext = name.substringAfterLast('.', "").lowercase()
                        // .mp4 is usually video: only with an audio MIME.
                        if (ext == "mp4" && !mime.startsWith("audio/")) continue
                        if (!mime.startsWith("audio/") && ext !in audioExtensions) {
                            continue
                        }
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(
                            treeUri, docId,
                        )
                        val probedSec = probeDurationSec(context, docUri)
                        if (probedSec in 1..59) continue
                        songs += Song(
                            id = Song.LOCAL_ID_PREFIX + "folder:" +
                                java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(docUri.toString().toByteArray())
                                    .take(8).joinToString("") { "%02x".format(it) },
                            title = name.substringBeforeLast('.')
                                .ifBlank { "Unknown" },
                            artist = "Unknown artist",
                            album = folderName.ifBlank { null },
                            durationSec = probedSec,
                            artworkUrl = null,
                            localUri = docUri.toString(),
                            format = LocalAudioInfo.codecForMime(mime, name),
                            fileName = name,
                            dateAddedSec = if (modifiedCol >= 0) {
                                cursor.getLong(modifiedCol) / 1000
                            } else {
                                0
                            },
                            sizeBytes = if (sizeCol >= 0) {
                                cursor.getLong(sizeCol)
                            } else {
                                0
                            },
                        )
                    }
                }
        }
        return songs.sortedBy { it.title.lowercase() }
    }

    // Callers gate on hasPermission() (READ_MEDIA_AUDIO /
    // READ_EXTERNAL_STORAGE); lint cannot see through the helper.
    @SuppressLint("MissingPermission")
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
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.SIZE,
        )
        if (Build.VERSION.SDK_INT >= 31) {
            columns += MediaStore.Audio.Media.BITRATE
        }
        if (Build.VERSION.SDK_INT >= 29) {
            columns += MediaStore.Audio.Media.RELATIVE_PATH
            columns += MediaStore.Audio.Media.VOLUME_NAME
        } else {
            @Suppress("DEPRECATION")
            columns += MediaStore.Audio.Media.DATA
        }
        val folderPaths = folderPaths(prefs)
        // Selected-folders-only (or Folders source) with no folder
        // actually chosen/decodable must show NOTHING (plus the UI
        // prompt), never silently fall back to the whole library.
        val folderFilterActive = prefs.selectedFoldersOnly ||
            prefs.librarySource == LibrarySource.FOLDERS
        if (folderFilterActive && folderPaths.isEmpty()) return emptyList()
        val songs = mutableListOf<Song>()
        context.contentResolver.query(
            audio,
            columns.toTypedArray(),
            // Not IS_MUSIC-only: many real songs (downloads, some
            // rips) are not flagged as music and were hidden. Keep
            // all audio except ringtones/alarms/notifications.
            "${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND " +
                "${MediaStore.Audio.Media.IS_ALARM} = 0 AND " +
                "${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 AND " +
                // Under 1 minute is not a song (voice recordings
                // were flooding the library; Saha, 2026-12-30).
                "${MediaStore.Audio.Media.DURATION} >= 60000",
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
            val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val dateAddedCol =
                cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
            val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
            val bitrateCol = if (Build.VERSION.SDK_INT >= 31) {
                cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else {
                -1
            }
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
                    format = LocalAudioInfo.codecForMime(
                        if (mimeCol >= 0) cursor.getString(mimeCol) else null,
                        cursor.getString(nameCol),
                    ),
                    fileName = cursor.getString(nameCol),
                    dateAddedSec = if (dateAddedCol >= 0) {
                        cursor.getLong(dateAddedCol)
                    } else {
                        0
                    },
                    sizeBytes = if (sizeCol >= 0) {
                        cursor.getLong(sizeCol)
                    } else {
                        0
                    },
                    bitrateKbps = if (bitrateCol >= 0) {
                        cursor.getInt(bitrateCol) / 1000
                    } else {
                        0
                    },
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
                    volume == "external_primary" /* MediaStore.VOLUME_EXTERNAL_PRIMARY, API 29 field */
                } else {
                    dataPath.startsWith("/storage/emulated/")
                }
            LibrarySource.SD_CARD ->
                if (volume.isNotEmpty()) {
                    volume != "external_primary" /* MediaStore.VOLUME_EXTERNAL_PRIMARY, API 29 field */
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

    /**
     * "/storage/emulated/0/Music/x.mp3" -> "Music/" (not "0/Music/").
     * SD: "/storage/1234-ABCD/Music/x.mp3" -> "Music/".
     */
    private fun relativeFromDataPath(dataPath: String): String {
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

    /** Duration in seconds via metadata, 0 when unknown. */
    private fun probeDurationSec(context: Context, uri: Uri): Int =
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                (retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                )?.toLongOrNull() ?: 0L) / 1000
            } finally {
                retriever.release()
            }
        }.getOrDefault(0L).toInt()
}
