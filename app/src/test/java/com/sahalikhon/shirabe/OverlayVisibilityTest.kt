package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.data.AppForeground
import com.sahalikhon.shirabe.data.OverlayVisibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayVisibilityTest {
    @Test fun showsOverOtherApps() {
        assertTrue(OverlayVisibility.shouldShow(true, false, true, true))
    }
    @Test fun neverDuplicatesInApp() {
        assertFalse(OverlayVisibility.shouldShow(true, true, true, true))
    }
    @Test fun hiddenWhenDisabledEmptyOrNoPermission() {
        assertFalse(OverlayVisibility.shouldShow(false, false, true, true))
        assertFalse(OverlayVisibility.shouldShow(true, false, false, true))
        assertFalse(OverlayVisibility.shouldShow(true, false, true, false))
    }
    @Test fun hiddenWhileLockScreenPlayerShows() {
        // Lock screen has its own visualizer strip: no duplicate.
        assertFalse(
            OverlayVisibility.shouldShow(
                true, false, true, true, lockScreenVisible = true,
            ),
        )
        assertTrue(
            OverlayVisibility.shouldShow(
                true, false, true, true, lockScreenVisible = false,
            ),
        )
    }
    @Test fun foregroundFlowTracksFlag() {
        AppForeground.isForeground = true
        assertEquals(true, AppForeground.flow.value)
        AppForeground.isForeground = false
        assertEquals(false, AppForeground.flow.value)
    }
}
