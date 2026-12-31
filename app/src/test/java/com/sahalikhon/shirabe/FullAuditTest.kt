package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.features.activeLyricIndex
import com.sahalikhon.shirabe.features.mergeAllSongs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullAuditTest {
    @Test fun allSongsMergeDeviceDownloadedOnline() {
        val device = Song(id = "local:1", title = "Device", artist = "A")
        val downloaded = Song(id = "yt:2", title = "Down", artist = "B", downloadPath = "/music/down.m4a")
        val onlineCopy = Song(id = "yt:2", title = "Down", artist = "B")
        val online = Song(id = "yt:3", title = "Online", artist = "C")
        val liked = Song(id = "yt:4", title = "Liked", artist = "D")
        val all = mergeAllSongs(listOf(device), listOf(downloaded), listOf(onlineCopy, online), listOf(liked))
        assertEquals(listOf("yt:2", "local:1", "yt:4", "yt:3"), all.map { it.id })
        assertEquals("/music/down.m4a", all.first().downloadPath)
    }

    @Test fun lyricIndexIsExactAtBoundaries() {
        val starts = longArrayOf(0, 1000, 2500, 2500, 9000)
        assertEquals(-1, activeLyricIndex(starts, -1))
        assertEquals(0, activeLyricIndex(starts, 0))
        assertEquals(1, activeLyricIndex(starts, 2499))
        assertEquals(3, activeLyricIndex(starts, 2500))
        assertEquals(4, activeLyricIndex(starts, 99999))
        assertEquals(-1, activeLyricIndex(LongArray(0), 100))
    }

    @Test fun widgetAndSettingsAndLibraryAreWired() {
        fun read(path: String) = File(path).readText()
        val manifest = read("src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("ShirabeWidgetProvider"))
        assertTrue(manifest.contains("android.appwidget.action.APPWIDGET_UPDATE"))
        val info = read("src/main/res/xml/widget_info.xml")
        assertTrue(info.contains("@layout/widget_player"))
        val info31 = read("src/main/res/xml-v31/widget_info.xml")
        assertTrue(info31.contains("previewLayout"))
        val layout = read("src/main/res/layout/widget_player.xml")
        assertTrue(layout.contains("widget_title"))
        assertTrue(!layout.contains("progressDrawable"))
        val settings = read("src/main/java/com/sahalikhon/shirabe/ui/screens/SettingsSections.kt")
        assertTrue(settings.contains("Add widget"))
        assertTrue(settings.contains("requestPinAppWidget"))
        val app = read("src/main/java/com/sahalikhon/shirabe/ui/screens/App.kt")
        assertTrue(app.contains("All songs"))
        assertTrue(app.contains("mergeAllSongs"))
    }
}
