package app.bbmplay

import org.junit.Assert.*
import org.junit.Test

/** Earbuds after closing: off by default, so a touch on the earbuds cannot wake a closed app. */
class EarbudsTest {
    @Test fun closedAndSettingOffCannotStart() {
        assertFalse(earbudsCanStart(closed = true, allowedAfterClose = false))
    }

    @Test fun closedAndSettingOnCanStart() {
        assertTrue(earbudsCanStart(closed = true, allowedAfterClose = true))
    }

    @Test fun aliveAppCanAlwaysResume() {
        // Pause-then-earbuds-resume while the app session is alive keeps working either way.
        assertTrue(earbudsCanStart(closed = false, allowedAfterClose = false))
        assertTrue(earbudsCanStart(closed = false, allowedAfterClose = true))
    }
}
