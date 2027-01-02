package app.bbmplay

import app.bbmplay.data.PARTY_DRIFT_LIMIT_MS
import app.bbmplay.data.partyDrift
import app.bbmplay.data.partyPosition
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
    @Test fun driftSignAndLimit() {
        assertEquals(2_000L, partyDrift(62_000, 60_000))
        assertTrue(kotlin.math.abs(partyDrift(62_000, 60_000)) > PARTY_DRIFT_LIMIT_MS)
        assertTrue(kotlin.math.abs(partyDrift(60_500, 60_000)) <= PARTY_DRIFT_LIMIT_MS)
    }
}
