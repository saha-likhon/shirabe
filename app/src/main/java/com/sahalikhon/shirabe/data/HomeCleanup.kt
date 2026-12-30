package com.sahalikhon.shirabe.data

import java.util.Locale

/**
 * Home cleanup (Saha, 2026-12-30): a clean, beautifully arranged
 * Home. Removed sections: "Trending now", "Trending community
 * playlists", every "Because you listen to X", every "More like X"
 * and "Video charts" — including the song rows under them. Junk /
 * non-music (episodes, podcasts, political/news titles) never
 * reaches Home suggestions. Kept, in this order: "Year end
 * bangers", "Bangladeshi Music", then clean normal song shelves.
 * Applied to fresh AND cached shelves, so an old cache cannot
 * resurrect a removed section. Search results are untouched.
 */
object HomeCleanup {

    private val bannedShelfParts = listOf(
        "trending",
        "because you listen",
        "more like",
        "video chart",
        "community playlist",
        "top 100 videos",
        "top music videos",
        "charts",
    )

    private val junkParts = listOf(
        // Non-music formats.
        "episode", "podcast", "lyric video", "lyrics video",
        "whatsapp status", "ringtone", "karaoke", "8d audio",
        "slowed + reverb", "slowed and reverb", "nightcore",
        "status video", "full screen status", "lyrical video",
        // Political / news junk (English + Bengali).
        "বিএনপি", "জামায়াত", "জামায়াত", "সরকারকে", "নির্বাচন",
        "রাজনীতি", "সংসদ", "মন্ত্রী", "bnp ", "jamaat",
        "election", "political", "parliament", "prime minister",
        "breaking news", "news update",
    )

    fun isBannedShelf(title: String): Boolean {
        val t = title.lowercase(Locale.US).trim()
        if (t.contains("year end") || t.contains("bangers")) return false
        if (t == "bangladeshi music") return false
        return bannedShelfParts.any { it in t }
    }

    fun isJunkSong(song: Song): Boolean {
        val artist = song.artist.lowercase(Locale.US).trim()
        if (artist == "episode" || artist == "podcast") return true
        val haystack = (song.title + " " + song.artist)
            .lowercase(Locale.US)
        if (junkParts.any { it in haystack }) return true
        // Episodes/talks run far longer than a song.
        if (song.durationSec > 15 * 60) return true
        return false
    }

    fun isJunkAlbum(album: AlbumItem): Boolean {
        val haystack = (album.title + " " + album.artist)
            .lowercase(Locale.US)
        return junkParts.any { it in haystack } ||
            "top 100" in haystack || "chart" in haystack
    }

    /** Clean, deduped, capped and ordered shelves; no empty or
     *  orphan-header shelves survive. */
    fun clean(shelves: List<Shelf>): List<Shelf> {
        val seenSongs = mutableSetOf<String>()
        val seenAlbums = mutableSetOf<String>()
        val cleaned = shelves.mapNotNull { shelf ->
            if (isBannedShelf(shelf.title)) return@mapNotNull null
            val songs = shelf.songs
                .filterNot { isJunkSong(it) }
                .filter { seenSongs.add(it.id) }
                .take(8)
            val albums = shelf.albums
                .filterNot { isJunkAlbum(it) }
                .filter { seenAlbums.add(it.id) }
                .take(10)
            val artists = shelf.artists
                .filterNot {
                    val n = it.name.lowercase(Locale.US)
                    n == "episode" || n == "podcast"
                }
                .take(8)
            if (songs.isEmpty() && albums.isEmpty() &&
                artists.isEmpty()
            ) {
                null
            } else {
                shelf.copy(
                    songs = songs, albums = albums, artists = artists,
                )
            }
        }
        // Beautiful order: Year end bangers, Bangladeshi Music,
        // then the remaining clean shelves in server order.
        fun rank(shelf: Shelf): Int {
            val t = shelf.title.lowercase(Locale.US)
            return when {
                t.contains("year end") || t.contains("bangers") -> 0
                t == "bangladeshi music" -> 1
                else -> 2
            }
        }
        return cleaned.sortedBy { rank(it) }
    }
}
