package com.sahalikhon.shirabe.data

/**
 * A playable track. Online: [id] is the YouTube videoId. Device/offline:
 * [id] is `local:<MediaStore id>` and [localUri] is the content:// URI —
 * such songs must never go through the InnerTube stream resolver.
 */
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationSec: Int = 0,
    val artworkUrl: String? = null,
    val localUri: String? = null,
    /** Container/codec label for local files ("FLAC", "MP3", ...). */
    val format: String? = null,
    /**
     * Direct playable HTTP(S) stream for sources that are not
     * YouTube/device files (Navidrome/Subsonic, Internet Archive
     * concerts). In-memory only: a Subsonic stream URL carries an
     * auth token, so it must never be persisted — queue restore
     * rebuilds it from the id prefix + saved server settings
     * (see DirectStreams). Null for normal songs.
     */
    val streamUrl: String? = null,
    /** Original file name for local/downloaded songs (sorting). */
    val fileName: String? = null,
    /** Epoch seconds the song was added (device/download/like). */
    val dateAddedSec: Long = 0,
    /** File size in bytes when known (quality estimate). */
    val sizeBytes: Long = 0,
    /** Bitrate in kbps when known (quality sorting). */
    val bitrateKbps: Int = 0,
) {
    val isLocal: Boolean get() = localUri != null || id.startsWith(LOCAL_ID_PREFIX)

    /** True for Subsonic/Archive songs played from a direct URL. */
    val isDirectStream: Boolean
        get() = streamUrl != null ||
            id.startsWith(SUBSONIC_ID_PREFIX) ||
            id.startsWith(ARCHIVE_ID_PREFIX)

    /** content:// URI for device songs, rebuilt from the id if needed
     *  (Room/queue round-trips may drop [localUri]). Null when online. */
    fun localContentUri(): String? {
        if (localUri != null) return localUri
        val mediaId = id.removePrefix(LOCAL_ID_PREFIX).toLongOrNull() ?: return null
        if (!id.startsWith(LOCAL_ID_PREFIX)) return null
        return "content://media/external/audio/media/$mediaId"
    }

    companion object {
        const val LOCAL_ID_PREFIX = "local:"
        const val SUBSONIC_ID_PREFIX = "subsonic:"
        const val ARCHIVE_ID_PREFIX = "archive:"
    }
}

data class AlbumItem(
    val id: String, // browseId
    val title: String,
    val artist: String,
    val year: String? = null,
    val artworkUrl: String? = null,
    /** InnerTube browse params token from the card's endpoint.
     *  Chart/playlist cards (e.g. Daily Top Music Videos) return
     *  no tracks without it. Persisted only in the home-shelves
     *  cache so cached chart cards still load their tracks. */
    val params: String? = null,
)

data class ArtistItem(
    val id: String, // channel/browseId
    val name: String,
    val artworkUrl: String? = null,
)

data class Shelf(
    val title: String,
    val songs: List<Song> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val artists: List<ArtistItem> = emptyList(),
)

data class SearchResults(
    val songs: List<Song> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val artists: List<ArtistItem> = emptyList(),
)

data class AlbumPage(
    val album: AlbumItem,
    val songs: List<Song>,
)

data class ArtistPage(
    val artist: ArtistItem,
    val topSongs: List<Song>,
    val albums: List<AlbumItem>,
)

/**
 * Resolved playable stream. [userAgent] is the resolving InnerTube
 * client's UA: YouTube binds stream URLs to the client that asked, so
 * the player/download must send the same UA (Hibiki player-chain lesson).
 */
data class StreamInfo(
    val url: String,
    val mimeType: String? = null,
    val bitrate: Int = 0,
    val isVideo: Boolean = false,
    val userAgent: String = "",
    val clientName: String = "",
) {
    /**
     * URI for ExoPlayer: the UA rides in a fragment (never sent to the
     * server); PlaybackService's UA data source strips it and sends it
     * as the User-Agent header for this item only.
     */
    fun playbackUri(): String =
        if (userAgent.isBlank()) url
        else url + "#shirabeua=" +
            java.net.URLEncoder.encode(userAgent, "UTF-8").replace("+", "%20")
}

data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(
    val lines: List<LyricLine> = emptyList(),
    val plain: String? = null,
    val synced: Boolean = false,
)

/**
 * HTTPS-only guard for stream/artwork URLs coming from any remote
 * source: plain http is upgraded, anything else that is not https
 * (or a local content/file URI for artwork) is rejected. Cleartext
 * traffic is disabled in the manifest; this keeps a poisoned or
 * downgraded URL from ever reaching the player or image loader.
 */
fun httpsOnlyUrl(url: String?): String? {
    val value = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        value.startsWith("https://") -> value
        value.startsWith("http://") -> "https://" + value.removePrefix("http://")
        value.startsWith("content://") || value.startsWith("file://") -> value
        else -> null
    }
}
