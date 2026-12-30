package com.sahalikhon.shirabe.data

/** Library "Sort by" options (Saha's reference screenshot order). */
enum class SongSort(val label: String) {
    ARTIST("By artist name (A-Z)"),
    SONG_NAME("By song name (A-Z)"),
    FILENAME("By filename (A-Z)"),
    TIME_NEWEST("By time added (newest on top)"),
    TIME_OLDEST("By time added (oldest on top)"),
    PLAY_COUNT("By play count (most on top)"),
    QUALITY("By sound quality (highest on top)"),
    ;

    companion object {
        fun fromName(name: String?): SongSort =
            entries.firstOrNull { it.name == name } ?: TIME_NEWEST
    }
}

/** Higher = better quality: lossless first, then bitrate. */
fun Song.qualityScore(): Long {
    val estimatedKbps = when {
        bitrateKbps > 0 -> bitrateKbps.toLong()
        sizeBytes > 0 && durationSec > 0 ->
            sizeBytes * 8 / durationSec / 1000
        else -> 0L
    }
    val losslessBonus =
        if (LocalAudioInfo.isLosslessFormat(format)) 100_000L else 0L
    return losslessBonus + estimatedKbps
}

fun sortSongs(
    songs: List<Song>,
    sort: SongSort,
    playCounts: Map<String, Int> = emptyMap(),
): List<Song> = when (sort) {
    SongSort.ARTIST -> songs.sortedWith(
        compareBy<Song> { it.artist.lowercase() }
            .thenBy { it.title.lowercase() },
    )
    SongSort.SONG_NAME -> songs.sortedBy { it.title.lowercase() }
    SongSort.FILENAME -> songs.sortedBy {
        (it.fileName ?: it.title).lowercase()
    }
    SongSort.TIME_NEWEST -> songs.sortedByDescending { it.dateAddedSec }
    SongSort.TIME_OLDEST -> songs.sortedBy { it.dateAddedSec }
    SongSort.PLAY_COUNT -> songs.sortedByDescending {
        playCounts[it.id] ?: 0
    }
    SongSort.QUALITY -> songs.sortedByDescending { it.qualityScore() }
}
