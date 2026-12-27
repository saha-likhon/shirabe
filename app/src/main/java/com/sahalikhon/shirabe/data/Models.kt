package com.sahalikhon.shirabe.data

/** A playable track. [id] is the YouTube videoId. */
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationSec: Int = 0,
    val artworkUrl: String? = null,
)

data class AlbumItem(
    val id: String, // browseId
    val title: String,
    val artist: String,
    val year: String? = null,
    val artworkUrl: String? = null,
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

/** Resolved playable stream. */
data class StreamInfo(
    val url: String,
    val mimeType: String? = null,
    val bitrate: Int = 0,
    val isVideo: Boolean = false,
)

data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(
    val lines: List<LyricLine> = emptyList(),
    val plain: String? = null,
    val synced: Boolean = false,
)
