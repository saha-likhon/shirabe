package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.data.Region
import org.junit.Assert.assertEquals
import org.junit.Test

class RegionTest {
    @Test fun overrideWins() {
        assertEquals("IN", Region.detect("IN", "BD", "Asia/Dhaka"))
    }
    @Test fun timezoneBeatsLocale() {
        // en_GB locale on a Bangladeshi phone must not report UK.
        assertEquals("BD", Region.detect("", "GB", "Asia/Dhaka"))
        assertEquals("BD", Region.detect("", "", "Asia/Dhaka"))
        assertEquals("BD", Region.detect("", null, "Asia/Dhaka"))
        assertEquals("US", Region.detect("", "BD", "America/New_York"))
    }
    @Test fun simAndNetworkBeatTimezone() {
        assertEquals(
            "BD",
            Region.detect("", "GB", "Europe/London", simCountry = "bd"),
        )
        assertEquals(
            "IN",
            Region.detect("", "GB", "Europe/London", networkCountry = "IN"),
        )
    }
    @Test fun unknownIsZZNotUKOrUS() {
        assertEquals("ZZ", Region.detect("", "", "Nowhere/Special"))
        assertEquals("ZZ", Region.detect("", null, null))
    }
}
