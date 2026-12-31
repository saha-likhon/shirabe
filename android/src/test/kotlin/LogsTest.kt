package app.bbmplay

import app.bbmplay.data.LogBook
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The log the user can send for help: capped, private, and clearable. */
class LogsTest {
    private fun book(): LogBook = LogBook(File(Files.createTempDirectory("logs").toFile(), "logs.txt"))

    @Test fun entriesAreKeptNewestLastAndCapped() {
        val b = book()
        repeat(LogBook.MAX_ENTRIES + 25) { b.add("error", "playback", "failure $it") }
        val all = b.entries()
        assertEquals(LogBook.MAX_ENTRIES, all.size)
        assertEquals("failure 25", all.first().message)
        assertEquals("failure ${LogBook.MAX_ENTRIES + 24}", all.last().message)
        assertTrue(b.text().contains("ERROR  playback  failure ${LogBook.MAX_ENTRIES + 24}"))
    }

    @Test fun privateThingsNeverLandInTheLog() {
        val b = book()
        b.add("error", "stream", "failed https://rr1.googlevideo.com/videoplayback?expire=1&sig=SECRET for user@example.com token=abc123 /storage/emulated/0/Music/song.mp3")
        val text = b.text()
        assertFalse(text.contains("googlevideo"))
        assertFalse(text.contains("SECRET"))
        assertFalse(text.contains("user@example.com"))
        assertFalse(text.contains("abc123"))
        assertFalse(text.contains("/storage"))
    }

    @Test fun clearForgetsEverything() {
        val b = book()
        b.add("info", "app", "started")
        assertEquals(1, b.entries().size)
        b.clear()
        assertTrue(b.entries().isEmpty())
        assertEquals("", b.text())
    }
}
