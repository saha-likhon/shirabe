package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.data.AlbumItem
import com.sahalikhon.shirabe.data.HomeCleanup
import com.sahalikhon.shirabe.data.Shelf
import com.sahalikhon.shirabe.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCleanupTest {

    private fun song(id: String, title: String, artist: String) =
        Song(id = id, title = title, artist = artist, durationSec = 200)

    @Test
    fun removedSectionsAndTheirSongsAreGone() {
        val shelves = listOf(
            Shelf("Trending now", songs = listOf(song("1", "A", "X"))),
            Shelf(
                "Trending community playlists",
                albums = listOf(AlbumItem("a1", "bangla best", "Y")),
            ),
            Shelf(
                "Because you listen to Anu Malik",
                songs = listOf(song("2", "B", "Anu Malik")),
            ),
            Shelf(
                "Because you listen to Sun TV",
                songs = listOf(song("3", "C", "Sun TV")),
            ),
            Shelf(
                "More like Chunnari Chunnari - Let's go",
                songs = listOf(song("4", "D", "Z")),
            ),
            Shelf(
                "Video charts",
                albums = listOf(
                    AlbumItem("a2", "Daily Top Music Videos", "Chart"),
                ),
            ),
        )
        assertTrue(HomeCleanup.clean(shelves).isEmpty())
    }

    @Test
    fun keptShelvesOrderedYearEndThenBangladeshi() {
        val shelves = listOf(
            Shelf("For you", songs = listOf(song("1", "A", "X"))),
            Shelf(
                "Bangladeshi Music",
                songs = listOf(song("2", "Anmone 2", "Aurthohin")),
            ),
            Shelf(
                "Year end bangers",
                albums = listOf(
                    AlbumItem("a1", "00s Bollywood Dance", "Sunidhi"),
                ),
            ),
        )
        assertEquals(
            listOf("Year end bangers", "Bangladeshi Music", "For you"),
            HomeCleanup.clean(shelves).map { it.title },
        )
    }

    @Test
    fun junkEpisodesAndPoliticalTitlesFiltered() {
        val shelf = Shelf(
            "Bangladeshi Music",
            songs = listOf(
                song("1", "Icche Ghuri", "Shironamhin"),
                song(
                    "2",
                    "বিএনপি সরকারকে বাঁচাতে জামায়াতের মা",
                    "Episode",
                ),
                song("3", "Why Anu Malik told Kishore da", "Episode"),
                Song(
                    id = "4", title = "Long talk", artist = "X",
                    durationSec = 3600,
                ),
            ),
        )
        val cleaned = HomeCleanup.clean(listOf(shelf))
        assertEquals(
            listOf("Icche Ghuri"),
            cleaned.single().songs.map { it.title },
        )
    }
}
