package app.bbmplay

import app.bbmplay.data.PARTY_DRIFT_LIMIT_MS
import app.bbmplay.data.partyClockOffset
import app.bbmplay.data.partyDrift
import app.bbmplay.data.Source
import app.bbmplay.data.partyIdAllowed
import app.bbmplay.data.partyPosition
import app.bbmplay.data.partyTrack
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

/** Listen Together anchor maths: position at anchor time, lead, pause, end clamp, drift. */
class PartyTest {
    @Test fun playingAdvancesFromAnchor() {
        assertEquals(65_000L, partyPosition(60_000, 1_000_000, true, 1_005_000, 240))
    }
    @Test fun futureAnchorHoldsPosition() {
        // Play is anchored 350ms ahead so every phone starts together.
        assertEquals(0L, partyPosition(0, 1_000_350, true, 1_000_000, 240))
        assertEquals(5_000L, partyPosition(5_000, 1_000_350, true, 1_000_000, 240))
    }
    @Test fun pausedStaysPut() {
        assertEquals(42_000L, partyPosition(42_000, 1_000_000, false, 1_060_000, 240))
    }
    @Test fun clampsAtSongEnd() {
        assertEquals(240_000L, partyPosition(239_000, 1_000_000, true, 1_060_000, 240))
    }
    private fun track(json: String) = (Json.parseToJsonElement(json) as JsonObject).partyTrack()

    @Test fun partyTrackRejectsArbitraryAddresses() {
        // A host must not make a guest's phone fetch an arbitrary URL (SSRF).
        assertNull(track("{\"id\":\"https://evil.example.com/x.mp3\",\"source\":\"Archive\"}"))
        assertNull(track("{\"id\":\"http://archive.org/download/a/b.mp3\",\"source\":\"Archive\"}"))
        assertNull(track("{\"id\":\"https://archive.org.evil.example.com/download/a/b.mp3\",\"source\":\"Archive\"}"))
        assertNull(track("{\"id\":\"https://archive.org/download/../secret\",\"source\":\"Archive\"}"))
        assertNull(track("{\"id\":\"https://www.youtube.com/watch?v=abcde123456\",\"source\":\"YouTube\"}"))
        assertNull(track("{\"id\":\"short\",\"source\":\"YouTube\"}"))
        assertNull(track("{\"id\":\"abcde1234567\",\"source\":\"YouTube\"}"))
        assertNull(track("{\"id\":\"abcde12345!\",\"source\":\"YouTube\"}"))
        assertNull(track("{\"id\":\"abcde123456\",\"source\":\"Radio\"}"))
        assertFalse(partyIdAllowed(Source.Server, "abcde123456"))
    }
    @Test fun partyTrackAcceptsYouTubeAndArchive() {
        assertEquals("abcde1234-_", track("{\"id\":\"abcde1234-_\",\"source\":\"YouTube\"}")?.id)
        val a = track("{\"id\":\"https://archive.org/download/show/track%201.flac\",\"source\":\"Archive\"}")
        assertEquals(Source.Archive, a?.source)
    }
    @Test fun partyTrackCapsAndClamps() {
        val t = track("{\"id\":\"abcde123456\",\"title\":\"${"x".repeat(900)}\",\"artist\":\"${"y".repeat(900)}\",\"seconds\":999999999,\"art\":\"http://evil.example.com/a.jpg\"}")!!
        assertEquals(500, t.title.length)
        assertEquals(500, t.artist.length)
        assertEquals(604_800, t.seconds)
        assertNull(t.art)
        val neg = track("{\"id\":\"abcde123456\",\"seconds\":-50,\"art\":\"https://i.ytimg.com/vi/abcde123456/hq.jpg\"}")!!
        assertEquals(0, neg.seconds)
        assertEquals("https://i.ytimg.com/vi/abcde123456/hq.jpg", neg.art)
    }
    @Test fun clockOffsetTrustsFastestPong() {
        assertEquals(1_000L, partyClockOffset(listOf(800L to 1_300L, 40L to 1_000L, 120L to 1_040L)))
        assertNull(partyClockOffset(emptyList()))
        assertNull(partyClockOffset(listOf(5_000L to 1_000L)))
    }
    @Test fun driftSignAndLimit() {
        assertEquals(2_000L, partyDrift(62_000, 60_000))
        assertTrue(kotlin.math.abs(partyDrift(62_000, 60_000)) > PARTY_DRIFT_LIMIT_MS)
        assertTrue(kotlin.math.abs(partyDrift(60_400, 60_000)) <= PARTY_DRIFT_LIMIT_MS)
        assertTrue(kotlin.math.abs(partyDrift(60_500, 60_000)) > PARTY_DRIFT_LIMIT_MS)
    }
}
