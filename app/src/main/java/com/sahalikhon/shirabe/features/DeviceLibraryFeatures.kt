package com.sahalikhon.shirabe.features

import android.annotation.SuppressLint

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.sahalikhon.shirabe.data.DeviceMusic
import com.sahalikhon.shirabe.data.Song
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Feature group A (device library): duplicate finder, folder browse,
 * local metadata editing and collection export/transfer.
 *
 * Honesty rules: the duplicate finder only reports (it never deletes),
 * metadata editing writes the MediaStore row only (no ID3/tag writing
 * library is available) and says so, and collection export reports
 * copied/skipped/failed counts instead of pretending.
 */

// ---------------------------------------------------------------------
// 4. Duplicate finder (review only, no delete)
// ---------------------------------------------------------------------

enum class DuplicateConfidence(val label: String) {
    /** Same normalized title/artist, same duration, same file size. */
    EXACT("Exact copy"),

    /** Same normalized title/artist, duration within tolerance. */
    LIKELY("Likely duplicate"),

    /** Same title, but artist/duration evidence is weak. */
    POSSIBLE("Possible duplicate"),
}

data class DuplicateGroup(
    val confidence: DuplicateConfidence,
    val songs: List<DeviceSongInfo>,
    /** Bytes freed if every copy except the largest were removed. */
    val wastedBytes: Long,
    /** The copy suggested to keep (largest, then earliest added). */
    val suggestedKeepId: String,
) {
    val title: String get() = songs.firstOrNull()?.song?.title.orEmpty()
    val artist: String get() = songs.firstOrNull()?.song?.artist.orEmpty()
}

object DuplicateFinder {

    /**
     * Group device songs that look like the same recording.
     * Matching ignores case, punctuation, bracketed suffixes like
     * "(Official Audio)", "feat. ..." tails and leading track
     * numbers. Nothing is deleted or modified; the UI shows the
     * groups for manual review.
     */
    fun find(
        infos: List<DeviceSongInfo>,
        durationToleranceSec: Int = 2,
    ): List<DuplicateGroup> {
        val byTitle = infos.groupBy { normalizeForMatch(it.song.title) }
            .filterKeys { it.isNotEmpty() }
        val groups = mutableListOf<DuplicateGroup>()
        byTitle.values.forEach { sameTitle ->
            if (sameTitle.size < 2) return@forEach
            // Greedy clustering inside one title: a song joins a
            // cluster when artist is compatible (equal after
            // normalization, or unknown on one side) and duration
            // is within tolerance (or unknown on one side).
            val clusters = mutableListOf<MutableList<DeviceSongInfo>>()
            sameTitle.sortedBy { it.song.durationSec }.forEach { candidate ->
                val cluster = clusters.firstOrNull { existing ->
                    existing.all { other ->
                        artistsCompatible(candidate, other) &&
                            durationsCompatible(
                                candidate.song.durationSec,
                                other.song.durationSec,
                                durationToleranceSec,
                            )
                    }
                }
                if (cluster != null) {
                    cluster += candidate
                } else {
                    clusters += mutableListOf(candidate)
                }
            }
            clusters.filter { it.size >= 2 }.forEach { cluster ->
                groups += buildGroup(cluster, durationToleranceSec)
            }
        }
        return groups.sortedWith(
            compareBy<DuplicateGroup> { it.confidence.ordinal }
                .thenByDescending { it.wastedBytes },
        )
    }

    suspend fun scan(
        context: Context,
        durationToleranceSec: Int = 2,
    ): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        // Grouping/normalizing a large library is CPU work: keep it
        // off the caller's (main) thread.
        find(queryDeviceSongInfo(context), durationToleranceSec)
    }

    private fun artistsCompatible(a: DeviceSongInfo, b: DeviceSongInfo): Boolean {
        val artistA = normalizeForMatch(a.song.artist)
        val artistB = normalizeForMatch(b.song.artist)
        if (artistA.isEmpty() || artistB.isEmpty()) return true
        if (artistA == "unknown artist" || artistB == "unknown artist") return true
        return artistA == artistB
    }

    private fun durationsCompatible(a: Int, b: Int, toleranceSec: Int): Boolean =
        a <= 0 || b <= 0 || kotlin.math.abs(a - b) <= toleranceSec

    private fun buildGroup(
        cluster: List<DeviceSongInfo>,
        durationToleranceSec: Int,
    ): DuplicateGroup {
        val durations = cluster.map { it.song.durationSec }
        val sizes = cluster.map { it.sizeBytes }
        val artists = cluster.map { normalizeForMatch(it.song.artist) }
            .filter { it.isNotEmpty() && it != "unknown artist" }
            .distinct()
        val confidence = when {
            sizes.all { it > 0 } && sizes.distinct().size == 1 &&
                durations.all { it > 0 } && durations.distinct().size == 1 &&
                artists.size <= 1 -> DuplicateConfidence.EXACT
            durations.all { it > 0 } &&
                (durations.max() - durations.min()) <= durationToleranceSec &&
                artists.size == 1 -> DuplicateConfidence.LIKELY
            else -> DuplicateConfidence.POSSIBLE
        }
        val keep = cluster.sortedWith(
            compareByDescending<DeviceSongInfo> { it.sizeBytes }
                .thenBy { it.dateAddedSec },
        ).first()
        return DuplicateGroup(
            confidence = confidence,
            songs = cluster.sortedByDescending { it.sizeBytes },
            wastedBytes = (sizes.sum() - (sizes.maxOrNull() ?: 0L))
                .coerceAtLeast(0L),
            suggestedKeepId = keep.song.id,
        )
    }
}

// ---------------------------------------------------------------------
// 8. Folder browse
// ---------------------------------------------------------------------

data class MusicFolder(
    /** Display path, e.g. "Music/Rock" or "Internal storage". */
    val path: String,
    val name: String,
    val songs: List<Song>,
    val totalDurationSec: Int,
)

object FolderBrowse {

    /**
     * Group device songs by their folder. [infos] gives real paths;
     * [extraSongs] (e.g. SAF-folder songs from DeviceMusic.scan,
     * whose album field carries the folder name) are grouped by that
     * folder name when they are not already in [infos].
     */
    fun group(
        infos: List<DeviceSongInfo>,
        extraSongs: List<Song> = emptyList(),
    ): List<MusicFolder> {
        val byPath = linkedMapOf<String, MutableList<Song>>()
        infos.forEach { info ->
            val path = info.relativePath.trim('/').ifBlank { "" }
            byPath.getOrPut(path) { mutableListOf() } += info.song
        }
        val knownIds = infos.map { it.song.id }.toSet()
        extraSongs.filter { it.id !in knownIds && it.isLocal }.forEach { song ->
            val path = song.album?.trim()?.takeIf { it.isNotEmpty() }
                ?: "Unknown folder"
            byPath.getOrPut(path) { mutableListOf() } += song
        }
        return byPath.map { (path, songs) ->
            val sorted = songs.sortedBy { it.title.lowercase() }
            MusicFolder(
                path = path.ifBlank { "Internal storage" },
                name = path.substringAfterLast('/').ifBlank { "Internal storage" },
                songs = sorted,
                totalDurationSec = sorted.sumOf { it.durationSec },
            )
        }.sortedBy { it.path.lowercase() }
    }

    suspend fun load(
        context: Context,
        extraSongs: List<Song> = emptyList(),
    ): List<MusicFolder> = group(queryDeviceSongInfo(context), extraSongs)
}

// ---------------------------------------------------------------------
// 5. Metadata edit for local files (MediaStore only, honest failure)
// ---------------------------------------------------------------------

data class LocalMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String? = null,
    val year: Int? = null,
    val track: Int? = null,
)

object LocalMetadataEditor {

    data class EditResult(
        val updated: Boolean,
        val message: String,
        /**
         * Set when Android needs the user's consent to modify a file
         * Shirabe did not create (API 29+ RecoverableSecurityException).
         * Launch it with an ActivityResultLauncher<IntentSenderRequest>,
         * then call [write] again on RESULT_OK.
         */
        val consentIntentSender: IntentSender? = null,
    )

    /** True when [song] is a MediaStore row this editor can attempt. */
    fun isEditable(song: Song): Boolean =
        song.id.startsWith(Song.LOCAL_ID_PREFIX) &&
            song.id.removePrefix(Song.LOCAL_ID_PREFIX).toLongOrNull() != null

    /**
     * Current values: MediaMetadataRetriever on the file first
     * (real tags), then the MediaStore row, then the Song fields.
     */
    suspend fun read(context: Context, song: Song): LocalMetadata =
        withContext(Dispatchers.IO) {
            var title: String? = null
            var artist: String? = null
            var album: String? = null
            var albumArtist: String? = null
            var year: Int? = null
            var track: Int? = null
            val uri = song.localContentUri()?.let { Uri.parse(it) }
            if (uri != null) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    title = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_TITLE,
                    )
                    artist = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_ARTIST,
                    )
                    album = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_ALBUM,
                    )
                    albumArtist = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
                    )
                    year = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_YEAR,
                    )?.toIntOrNull()
                    track = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER,
                    )?.substringBefore('/')?.toIntOrNull()
                } catch (_: Exception) {
                    // Unreadable file: fall through to row/Song values.
                } finally {
                    runCatching { retriever.release() }
                }
            }
            if (title.isNullOrBlank() && isEditable(song)) {
                readRow(context, song)?.let { row ->
                    title = title?.takeIf { it.isNotBlank() } ?: row.title
                    artist = artist?.takeIf { it.isNotBlank() } ?: row.artist
                    album = album?.takeIf { it.isNotBlank() } ?: row.album
                    albumArtist = albumArtist ?: row.albumArtist
                    year = year ?: row.year
                    track = track ?: row.track
                }
            }
            LocalMetadata(
                title = title?.takeIf { it.isNotBlank() } ?: song.title,
                artist = artist?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    ?: song.artist,
                album = album?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    ?: song.album.orEmpty(),
                albumArtist = albumArtist?.takeIf { it.isNotBlank() },
                year = year,
                track = track,
            )
        }

    @SuppressLint("MissingPermission") // device-library rows; caller gates on audio permission
    private fun readRow(context: Context, song: Song): LocalMetadata? {
        val uri = mediaUri(song) ?: return null
        val columns = mutableListOf(
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.TRACK,
        )
        if (Build.VERSION.SDK_INT >= 30) {
            columns += MediaStore.Audio.Media.ALBUM_ARTIST
        }
        return runCatching {
            context.contentResolver.query(
                uri,
                columns.toTypedArray(),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                fun text(name: String): String? =
                    cursor.getColumnIndex(name)
                        .takeIf { it >= 0 }
                        ?.let { cursor.getString(it) }
                fun number(name: String): Int? =
                    cursor.getColumnIndex(name)
                        .takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { cursor.getInt(it) }
                        ?.takeIf { it > 0 }
                LocalMetadata(
                    title = text(MediaStore.Audio.Media.TITLE).orEmpty(),
                    artist = text(MediaStore.Audio.Media.ARTIST).orEmpty(),
                    album = text(MediaStore.Audio.Media.ALBUM).orEmpty(),
                    albumArtist = if (Build.VERSION.SDK_INT >= 30) {
                        text(MediaStore.Audio.Media.ALBUM_ARTIST)
                    } else {
                        null
                    },
                    year = number(MediaStore.Audio.Media.YEAR),
                    track = number(MediaStore.Audio.Media.TRACK),
                )
            }
        }.getOrNull()
    }

    /**
     * Write edited values to the MediaStore row and verify by
     * reading the row back. This does NOT rewrite the file's ID3 /
     * Vorbis tags (no tag-writing library is bundled): Shirabe and
     * other MediaStore-based players see the new values, but a media
     * rescan or copying the file elsewhere may bring the old tags
     * back. The result message says exactly that.
     */
    @SuppressLint("MissingPermission") // MediaStore row edit; SecurityException handled below
    suspend fun write(
        context: Context,
        song: Song,
        metadata: LocalMetadata,
    ): EditResult = withContext(Dispatchers.IO) {
        if (!isEditable(song)) {
            return@withContext EditResult(
                updated = false,
                message = "Only songs from the device library can be " +
                    "edited. Folder-picked and online songs cannot.",
            )
        }
        if (metadata.title.isBlank()) {
            return@withContext EditResult(
                updated = false,
                message = "Title cannot be empty.",
            )
        }
        val uri = mediaUri(song) ?: return@withContext EditResult(
            updated = false,
            message = "This song has no MediaStore entry to edit.",
        )
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.TITLE, metadata.title.trim())
            put(
                MediaStore.Audio.Media.ARTIST,
                metadata.artist.trim().ifBlank { "<unknown>" },
            )
            put(
                MediaStore.Audio.Media.ALBUM,
                metadata.album.trim().ifBlank { "<unknown>" },
            )
            if (Build.VERSION.SDK_INT >= 30) {
                metadata.albumArtist?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    put(MediaStore.Audio.Media.ALBUM_ARTIST, it)
                }
            }
            metadata.year?.let { put(MediaStore.Audio.Media.YEAR, it) }
            metadata.track?.let { put(MediaStore.Audio.Media.TRACK, it) }
        }
        try {
            val rows = context.contentResolver.update(uri, values, null, null)
            if (rows <= 0) {
                return@withContext EditResult(
                    updated = false,
                    message = "Android did not allow editing this file. " +
                        "Files Shirabe did not create are often " +
                        "read-only for other apps.",
                )
            }
        } catch (error: SecurityException) {
            // API 29+ RecoverableSecurityException (accessed by
            // reflection: minSdk is 26, direct reference is unsafe).
            consentIntentSender(error)?.let { sender ->
                return@withContext EditResult(
                    updated = false,
                    message = "Android needs your permission to edit " +
                        "this file.",
                    consentIntentSender = sender,
                )
            }
            return@withContext EditResult(
                updated = false,
                message = "Android blocked editing this file " +
                    "(${error.message ?: "permission denied"}).",
            )
        } catch (error: Exception) {
            return@withContext EditResult(
                updated = false,
                message = "Edit failed: ${error.message ?: "unknown error"}",
            )
        }
        val verified = readRow(context, song)
        if (verified == null || verified.title != metadata.title.trim()) {
            return@withContext EditResult(
                updated = false,
                message = "The edit did not stick. Android kept the " +
                    "original values for this file.",
            )
        }
        EditResult(
            updated = true,
            message = "Saved in the device library. Note: the file's " +
                "embedded tags are unchanged, so a media rescan or " +
                "another device may show the old values again.",
        )
    }

    /** IntentSender from a RecoverableSecurityException, or null. */
    private fun consentIntentSender(error: SecurityException): IntentSender? {
        if (Build.VERSION.SDK_INT < 29) return null
        return runCatching {
            val userAction = error.javaClass
                .getMethod("getUserAction").invoke(error) ?: return null
            val actionIntent = userAction.javaClass
                .getMethod("getActionIntent").invoke(userAction)
                as? android.app.PendingIntent ?: return null
            actionIntent.intentSender
        }.getOrNull()
    }

    private fun mediaUri(song: Song): Uri? {
        val mediaId = song.id.removePrefix(Song.LOCAL_ID_PREFIX)
            .toLongOrNull() ?: return null
        if (!song.id.startsWith(Song.LOCAL_ID_PREFIX)) return null
        return ContentUris.withAppendedId(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            mediaId,
        )
    }
}

// ---------------------------------------------------------------------
// 21. Collection export / transfer to a SAF tree folder
// ---------------------------------------------------------------------

object CollectionExport {

    data class Result(
        val copied: Int,
        val skipped: Int,
        val failed: Int,
        val playlistFileName: String?,
        val message: String,
    )

    /**
     * Copy [songs] into Artist/Album folders under the user-picked
     * SAF tree [treeUri], plus a relative-path M3U8 playlist at the
     * root, so the folder can be moved to another phone/computer as
     * a ready collection.
     *
     * Sources: device songs copy from their content URI; online
     * songs copy only when [downloadPathFor] returns an existing
     * downloaded file, otherwise they are counted as skipped (never
     * silently). The caller must hold write access to the tree
     * (OpenDocumentTree + takePersistableUriPermission).
     * [onProgress] is called from a background thread.
     */
    suspend fun exportToTree(
        context: Context,
        treeUri: Uri,
        songs: List<Song>,
        playlistName: String = "Shirabe Collection",
        downloadPathFor: (Song) -> String? = { null },
        onProgress: (done: Int, total: Int, currentTitle: String) -> Unit =
            { _, _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rootDocId = runCatching {
            DocumentsContract.getTreeDocumentId(treeUri)
        }.getOrNull() ?: return@withContext Result(
            copied = 0,
            skipped = 0,
            failed = songs.size,
            playlistFileName = null,
            message = "That folder could not be opened for writing.",
        )
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            rootDocId,
        )
        // Find-or-create directory cache: path -> document URI.
        val dirCache = mutableMapOf("" to rootUri)
        fun directoryFor(relativeDir: String): Uri? {
            dirCache[relativeDir]?.let { return it }
            val parentPath = relativeDir.substringBeforeLast('/', "")
            val name = relativeDir.substringAfterLast('/')
            val parentUri = directoryFor(parentPath) ?: return null
            val existing = findChild(context, treeUri, parentUri, name, directory = true)
            val created = existing ?: runCatching {
                DocumentsContract.createDocument(
                    resolver,
                    parentUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    name,
                )
            }.getOrNull()
            if (created != null) dirCache[relativeDir] = created
            return created
        }

        var copied = 0
        var skipped = 0
        var failed = 0
        val usedPaths = mutableSetOf<String>()
        val playlistEntries = mutableListOf<Pair<Song, String>>()

        songs.forEachIndexed { index, song ->
            onProgress(index, songs.size, song.title)
            val sourceUri = song.localContentUri()?.let { Uri.parse(it) }
            val downloadFile = if (sourceUri == null) {
                downloadedFileFor(context, downloadPathFor(song))
            } else {
                null
            }
            if (sourceUri == null && downloadFile == null) {
                skipped++
                return@forEachIndexed
            }
            val artistDir = sanitizeFileName(song.artist, "Unknown artist")
            val albumDir = sanitizeFileName(song.album.orEmpty(), "Unknown album")
            val relativeDir = "$artistDir/$albumDir"
            val extension = extensionFor(context, song, sourceUri, downloadFile)
            var fileName = sanitizeFileName(
                if (song.artist.isBlank()) {
                    song.title
                } else {
                    "${song.artist} - ${song.title}"
                },
                "Unknown",
            ) + extension
            var relativePath = "$relativeDir/$fileName"
            var counter = 2
            while (relativePath.lowercase() in usedPaths) {
                fileName = sanitizeFileName(
                    "${song.artist} - ${song.title}",
                    "Unknown",
                ) + " ($counter)" + extension
                relativePath = "$relativeDir/$fileName"
                counter++
            }
            val dirUri = directoryFor(relativeDir)
            if (dirUri == null) {
                failed++
                return@forEachIndexed
            }
            val mime = sourceUri?.let { resolver.getType(it) }
                ?.takeIf { it.isNotBlank() && it != "audio/*" }
                ?: mimeForExtension(extension)
            val targetUri = runCatching {
                DocumentsContract.createDocument(resolver, dirUri, mime, fileName)
            }.getOrNull()
            if (targetUri == null) {
                failed++
                return@forEachIndexed
            }
            val ok = runCatching {
                val input = if (sourceUri != null) {
                    resolver.openInputStream(sourceUri)
                } else {
                    downloadFile?.inputStream()
                } ?: return@runCatching false
                input.use { stream ->
                    resolver.openOutputStream(targetUri)?.use { output ->
                        stream.copyTo(output)
                    } ?: return@runCatching false
                }
                true
            }.getOrDefault(false)
            if (ok) {
                copied++
                // SAF may rename on collision ("name (1).mp3"):
                // the playlist must point at the file that was
                // actually created, not the name we asked for.
                val actualName = displayNameOf(context, targetUri)
                    ?: fileName
                val actualPath = "$relativeDir/$actualName"
                usedPaths += actualPath.lowercase()
                playlistEntries += song to actualPath
            } else {
                failed++
                runCatching { DocumentsContract.deleteDocument(resolver, targetUri) }
            }
        }
        onProgress(songs.size, songs.size, "")

        var playlistFileName: String? = null
        if (playlistEntries.isNotEmpty()) {
            val pathsById = playlistEntries.associate { it.first.id to it.second }
            val m3u8 = M3u8.export(
                songs = playlistEntries.map { it.first },
                playlistName = playlistName,
                locationFor = { song -> pathsById[song.id] },
            )
            val name = sanitizeFileName(playlistName, "Shirabe Collection") + ".m3u8"
            val playlistUri = runCatching {
                DocumentsContract.createDocument(
                    resolver,
                    rootUri,
                    M3u8.MIME_TYPE,
                    name,
                )
            }.getOrNull()
            if (playlistUri != null) {
                val written = runCatching {
                    resolver.openOutputStream(playlistUri)?.use { output ->
                        output.write(m3u8.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
                if (written) {
                    playlistFileName =
                        displayNameOf(context, playlistUri) ?: name
                }
            }
        }

        val message = buildString {
            append("Copied $copied of ${songs.size} songs")
            append(" into Artist/Album folders.")
            if (skipped > 0) {
                append(
                    " $skipped online songs skipped (not downloaded " +
                        "on this device).",
                )
            }
            if (failed > 0) append(" $failed failed to copy.")
            if (playlistFileName != null) {
                append(" Playlist file: $playlistFileName.")
            }
        }
        Result(
            copied = copied,
            skipped = skipped,
            failed = failed,
            playlistFileName = playlistFileName,
            message = message,
        )
    }

    private fun findChild(
        context: Context,
        treeUri: Uri,
        parentDocUri: Uri,
        name: String,
        directory: Boolean,
    ): Uri? {
        val parentId = runCatching {
            DocumentsContract.getDocumentId(parentDocUri)
        }.getOrNull() ?: return null
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            parentId,
        )
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        return runCatching {
            context.contentResolver.query(childrenUri, columns, null, null, null)
                ?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val childName = cursor.getString(1).orEmpty()
                        val mime = cursor.getString(2).orEmpty()
                        val isDir =
                            mime == DocumentsContract.Document.MIME_TYPE_DIR
                        if (childName.equals(name, ignoreCase = true) &&
                            isDir == directory
                        ) {
                            return@use DocumentsContract
                                .buildDocumentUriUsingTree(
                                    treeUri,
                                    cursor.getString(0),
                                )
                        }
                    }
                    null
                }
        }.getOrNull()
    }

    private fun extensionFor(
        context: Context,
        song: Song,
        sourceUri: Uri?,
        downloadFile: File?,
    ): String {
        val mime = sourceUri?.let { context.contentResolver.getType(it) }
        return when {
            mime != null -> "." + when (mime.lowercase()) {
                "audio/mpeg" -> "mp3"
                "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
                "audio/flac", "audio/x-flac" -> "flac"
                "audio/ogg" -> "ogg"
                "audio/opus" -> "opus"
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/aac" -> "aac"
                else -> mime.substringAfter('/').substringBefore(';')
                    .replace(Regex("""[^A-Za-z0-9]"""), "")
                    .ifBlank { "audio" }
            }
            downloadFile != null -> sniffedExtension(downloadFile)
            else -> ".mp3"
        }
    }

    /** Actual display name of a created SAF document, or null. */
    private fun displayNameOf(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        }.getOrNull()

    /**
     * Extension from the downloaded file's actual format (magic
     * bytes), not an assumed .m4a: downloads are stored as generic
     * ".audio" and may be MP3/WebM/Opus depending on the source.
     */
    private fun sniffedExtension(file: File): String {
        val head = runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(64)
                val read = input.read(buffer)
                if (read <= 0) ByteArray(0) else buffer.copyOf(read)
            }
        }.getOrDefault(ByteArray(0))
        fun ascii(from: Int, text: String): Boolean =
            head.size >= from + text.length &&
                String(head, from, text.length, Charsets.US_ASCII) == text
        return when {
            ascii(0, "fLaC") -> ".flac"
            ascii(0, "ID3") -> ".mp3"
            ascii(0, "OggS") ->
                if (ascii(28, "OpusHead")) ".opus" else ".ogg"
            ascii(0, "RIFF") && ascii(8, "WAVE") -> ".wav"
            ascii(4, "ftyp") -> ".m4a"
            head.size >= 4 &&
                head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
                head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte() ->
                ".webm"
            head.size >= 2 &&
                head[0] == 0xFF.toByte() &&
                (head[1].toInt() and 0xF6) == 0xF0 -> ".aac"
            head.size >= 2 &&
                head[0] == 0xFF.toByte() &&
                (head[1].toInt() and 0xE0) == 0xE0 -> ".mp3"
            else -> ".audio"
        }
    }

    private fun mimeForExtension(extension: String): String =
        when (extension.lowercase()) {
            ".mp3" -> "audio/mpeg"
            ".m4a" -> "audio/mp4"
            ".flac" -> "audio/flac"
            ".ogg" -> "audio/ogg"
            ".opus" -> "audio/opus"
            ".wav" -> "audio/wav"
            ".aac" -> "audio/aac"
            ".webm" -> "audio/webm"
            else -> "application/octet-stream"
        }
}

/** Human-readable byte size for duplicate/collection UI. */
fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
}

/** True when the audio permission needed by device features is held. */
fun hasDeviceMusicPermission(context: Context): Boolean =
    DeviceMusic.hasPermission(context)
