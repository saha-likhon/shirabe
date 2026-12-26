package app.bbmplay.data

import kotlinx.serialization.Serializable

@Serializable data class Ref(val name: String, val id: String? = null)

/** Where a song's sound comes from. */
@Serializable enum class Source { YouTube, File, Archive, Radio, Server }

@Serializable
data class Track(
    /** A YouTube video id, or an address (file path, http link) for the other sources. */
    val id: String,
    val title: String,
    val artists: List<Ref> = emptyList(),
    val album: Ref? = null,
    val art: String? = null,
    val seconds: Int = 0,
    val explicit: Boolean = false,
    val source: Source = Source.YouTube,
    /** "FLAC 24-bit", "MP3 320 kbps": known before playing for files, concerts and radio. */
    val quality: String? = null,
    val video: Boolean = false,
    val year: String? = null,
) {
    val artist: String get() = artists.joinToString(", ") { it.name }
    val lossless: Boolean get() = quality?.let { q -> LOSSLESS.any { q.contains(it, true) } } == true
    val live: Boolean get() = source == Source.Radio
    companion object { val LOSSLESS = listOf("FLAC", "ALAC", "WAV", "AIFF", "Lossless", "APE", "TTA", "TAK", "SHORTEN", "TRUEHD", "MLP", "DTS-HD MA", "DSD") }
}

@Serializable enum class Kind { Album, Artist, Playlist, Concert, Podcast }

@Serializable
data class Card(val kind: Kind, val id: String, val title: String, val subtitle: String = "", val art: String? = null, val params: String? = null)

sealed interface Entry { val key: String }
data class Song(val track: Track, val rank: Int? = null) : Entry { override val key get() = "s:${track.id}" }
data class Tile(val card: Card) : Entry { override val key get() = "c:${card.id}" }

data class More(val browse: String, val params: String? = null)
data class Shelf(val title: String, val entries: List<Entry>, val more: More? = null, val strap: String? = null)
data class Mood(val title: String, val color: Long, val browse: String, val params: String?)

data class Feed(val shelves: List<Shelf>, val next: String? = null, val chips: List<Mood> = emptyList(), val moods: List<Pair<String, List<Mood>>> = emptyList())

/** An album, a playlist or a concert, opened. */
data class Collection(
    val card: Card, val tracks: List<Track>, val about: String? = null, val facts: String = "", val next: String? = null,
    val shelves: List<Shelf> = emptyList(), val by: Ref? = null,
)

data class Artist(
    val card: Card, val listeners: String? = null, val about: String? = null, val top: List<Track> = emptyList(), val allSongs: More? = null,
    val shelves: List<Shelf> = emptyList(), val radio: String? = null, val shuffle: String? = null,
)

enum class SearchKind(val label: String, val params: String?) {
    All("All", null), Songs("Songs", "EgWKAQIIAWoKEAkQBRAKEAMQBA=="), Albums("Albums", "EgWKAQIYAWoKEAkQChAFEAMQBA=="),
    Artists("Artists", "EgWKAQIgAWoKEAkQChAFEAMQBA=="), Playlists("Playlists", "Eg-KAQwIABAAGAAgACgBMABqChAEEAMQCRAFEAo="), Videos("Videos", "EgWKAQIQAWoKEAkQChAFEAMQBA=="),
}
data class Suggestions(val words: List<String>, val hits: List<Entry>)
data class Results(val top: Entry?, val entries: List<Entry>, val next: String? = null)

@Serializable data class Word(val start: Long, val end: Long, val text: String)
@Serializable data class Line(val start: Long, val end: Long, val text: String, val words: List<Word> = emptyList())
@Serializable data class Lyrics(val lines: List<Line>, val synced: Boolean, val byWord: Boolean, val source: String)
