package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.data.Region
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionTest {
    @Test fun overrideWins() {
        assertEquals("IN", Region.detect("IN", "BD", "Asia/Dhaka"))
    }
    @Test fun localeThenTimezone() {
        assertEquals("BD", Region.detect("", "BD", "America/New_York"))
        assertEquals("BD", Region.detect("", "", "Asia/Dhaka"))
        assertEquals("BD", Region.detect("", null, "Asia/Dhaka"))
        assertEquals("US", Region.detect("", "", "Nowhere/Special"))
    }
    @Test fun bdShelvesExact() {
        val titles = Region.curatedQueries("BD", 2026).map { it.first }
        assertEquals(
            listOf("Bangladeshi Band", "Hindi Hits", "Bengali Songs",
                "Bollywood", "English Trending"),
            titles,
        )
    }
    @Test fun otherRegionFallsBackLocalPlusEnglish() {
        val shelves = Region.curatedQueries("DE", 2026)
        assertTrue(shelves.any { it.first.contains("Germany") })
        assertTrue(shelves.any { it.first == "English Trending" })
    }
}
