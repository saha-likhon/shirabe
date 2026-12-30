package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.SongSort
import com.sahalikhon.shirabe.data.sortSongs
import org.junit.Assert.assertEquals
import org.junit.Test

class SongSortTest {
    private val songs = listOf(
        Song(
            id = "1", title = "Beta", artist = "Zed",
            fileName = "a-file.mp3", dateAddedSec = 100,
            format = "MP3", bitrateKbps = 128, durationSec = 200,
        ),
        Song(
            id = "2", title = "Alpha", artist = "Amy",
            fileName = "z-file.flac", dateAddedSec = 300,
            format = "FLAC", bitrateKbps = 900, durationSec = 200,
        ),
        Song(
            id = "3", title = "Gamma", artist = "Amy",
            fileName = "m-file.mp3", dateAddedSec = 200,
            format = "MP3", bitrateKbps = 320, durationSec = 200,
        ),
    )

    @Test fun artistSort() {
        assertEquals(
            listOf("2", "3", "1"),
            sortSongs(songs, SongSort.ARTIST).map { it.id },
        )
    }

    @Test fun songNameSort() {
        assertEquals(
            listOf("2", "1", "3"),
            sortSongs(songs, SongSort.SONG_NAME).map { it.id },
        )
    }

    @Test fun filenameSort() {
        assertEquals(
            listOf("1", "3", "2"),
            sortSongs(songs, SongSort.FILENAME).map { it.id },
        )
    }

    @Test fun timeSorts() {
        assertEquals(
            listOf("2", "3", "1"),
            sortSongs(songs, SongSort.TIME_NEWEST).map { it.id },
        )
        assertEquals(
            listOf("1", "3", "2"),
            sortSongs(songs, SongSort.TIME_OLDEST).map { it.id },
        )
    }

    @Test fun playCountSort() {
        assertEquals(
            listOf("3", "1", "2"),
            sortSongs(
                songs, SongSort.PLAY_COUNT,
                mapOf("1" to 5, "3" to 9),
            ).map { it.id },
        )
    }

    @Test fun qualitySortLosslessFirst() {
        assertEquals(
            listOf("2", "3", "1"),
            sortSongs(songs, SongSort.QUALITY).map { it.id },
        )
    }

    @Test fun defaultIsNewest() {
        assertEquals(SongSort.TIME_NEWEST, SongSort.fromName(null))
        assertEquals(SongSort.TIME_NEWEST, SongSort.fromName("junk"))
    }
}
