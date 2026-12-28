package app.bbmplay

import app.bbmplay.data.Import
import app.bbmplay.data.json
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ImportReadTest {
    @Test fun structuredCreditsKeepPublicSongsInOrder() {
        val html = """<script type="application/ld+json">{"@type":"MusicPlaylist","name":"Demo","track":{"itemListElement":[{"item":{"@type":"MusicRecording","name":"First","duration":"PT2M5S","byArtist":{"name":"Artist"}}},{"item":{"@type":"MusicRecording","name":"Second"}}]}}</script>"""
        val result = Import.publicCredits(html, "Gaana")
        assertEquals(listOf("First", "Second"), result.wanted.map { it.title })
        assertEquals("Artist", result.wanted.first().artist)
        assertEquals(125, result.wanted.first().seconds)
        assertNull(Import.service("https://gaana.com.example.org/song/track"))
        assertTrue(runCatching { Import.publicCredits("<html></html>", "Gaana") }.isFailure)
    }

    @Test fun validateHostsBeforeReadingMetadata() {
        assertNull(Import.service("https://open.spotify.com.attacker.example/playlist/foo"))
        assertNull(Import.service("https://open.spotify.com@localhost/playlist/foo"))
        assertNull(Import.service("https://open.spotify.com:8888/playlist/foo"))
        assertNull(Import.youtubeList("https://example.org/?list=PL1"))
        assertNull(Import.youtubeVideo("https://example.org/watch?v=01234567890"))
        assertEquals("https://open.spotify.com/playlist/foo", Import.service("Listen (https://OPEN.SPOTIFY.COM/playlist/foo)"))
    }

    @Test fun watchUrlWithListKeepsPlaylist() = runBlocking {
        val found = Import.read("https://music.youtube.com/watch?v=01234567890&list=PL123")
        assertEquals("VLPL123", found.card?.id)
    }

    @Test fun playlistMetadataPreservesOrderAndRepeatedEntries() {
        val data = Import.script("""<script type='application/json' id='__NEXT_DATA__'>{"name":"Mix","trackList":[{"title":"B","duration":42000},{"title":"A"},{"title":"B"}]}</script>""", "__NEXT_DATA__")
        val result = Import.spotifyEntries(data, false)
        assertEquals(listOf("B", "A", "B"), result.wanted.map { it.title })
        assertEquals(42, result.wanted.first().seconds)
        assertNotNull(result.notice)
    }

    @Test fun shorterDeezerPagesAdvanceByActualRows() = runBlocking {
        val offsets = mutableListOf<Int>()
        val result = Import.deezerEntries(null) { index ->
            offsets.add(index)
            json.parseToJsonElement(if (index == 0)
                """{"total":3,"next":"https://example.org","data":[{"title":"B"},{"title":"A"}]}"""
                else """{"total":3,"data":[{"title":"B"}]}""")
        }
        assertEquals(listOf(0, 2), offsets)
        assertEquals(listOf("B", "A", "B"), result.map { it.title })
    }
}
