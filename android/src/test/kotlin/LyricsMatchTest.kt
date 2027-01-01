package app.bbmplay

import app.bbmplay.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** A Bangla song filed in Banglish must still be found; another singer must not. */
class LyricsMatchTest {
    @Test fun banglaTitleMatchesBanglishEntry() = runBlocking {
        val song = Track("id", "ভালোবাসা | অরিজিৎ সিং", listOf(Ref("অরিজিৎ সিং")), seconds = 240)
        val result = LyricsFinder.resolve(song, null, { url ->
            if ("search" in url && "Bhalobasha" in url) json.parseToJsonElement(
                """[{"trackName":"Valobasa","artistName":"Arijit Singh","syncedLyrics":"[00:01]fixture"}]""")
            else null
        }) { null }
        assertEquals(true, result?.synced)
        assertEquals("fixture", result?.lines?.single()?.text)
    }

    @Test fun syncedEntryWithoutDurationIsKept() = runBlocking {
        val song = Track("id", "Example", listOf(Ref("Artist")), seconds = 240)
        val result = LyricsFinder.resolve(song, null, { url ->
            if ("search" in url) json.parseToJsonElement(
                """[{"trackName":"Example","artistName":"Artist","syncedLyrics":"[00:01]fixture"}]""")
            else null
        }) { null }
        assertEquals(true, result?.synced)
    }

    @Test fun anotherSingerIsNotTaken() = runBlocking {
        val song = Track("id", "Example", listOf(Ref("Artist")), seconds = 240)
        var spare = false
        val result = LyricsFinder.resolve(song, null, { url ->
            if ("search" in url) json.parseToJsonElement(
                """[{"trackName":"Example","artistName":"Someone Else","plainLyrics":"wrong"}]""")
            else null
        }) { spare = true; null }
        assertNull(result)
        assertTrue(spare)
    }
}
