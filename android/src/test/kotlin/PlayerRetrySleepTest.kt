package app.bbmplay

import app.bbmplay.audio.*
import app.bbmplay.data.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Audit 11/12: manual Next resets the retry count; sleep-after-song set
 *  during a crossfade stops at the end of the fading-out song. */
class PlayerRetrySleepTest {
    private class Fake : Engine {
        override var listener: Engine.Listener? = null
        var at = 0L; var on = false; var fading = 0L
        val got = ArrayList<String>()
        override val playing get() = on
        override val waiting = false
        override val positionMs get() = at
        override val durationMs = 200_000L
        override val bufferedMs = 90_000L
        override val fadingMs get() = fading
        override val format: String? = null
        override fun load(p: Playable?, startMs: Long, play: Boolean) {
            if (p != null) got += p.track.id; at = startMs; on = play && p != null
        }
        override fun next(p: Playable?) {}
        override fun play() { on = true }
        override fun pause() { on = false }
        override fun seek(ms: Long) { at = ms }
        override fun volume(v: Float) {}
        override fun sound(s: SoundSettings) {}
        override fun level(track: Track, lufs: Double?) {}
        override fun release() {}
    }

    private val a = Track("a", "A", seconds = 200, source = Source.File)
    private val b = Track("b", "B", seconds = 200, source = Source.File)

    private fun with(f: suspend (Player, Fake) -> Unit) = runBlocking {
        val s = CoroutineScope(coroutineContext + Job())
        val dir = Files.createTempDirectory("player-retry").toFile()
        val e = Fake()
        val p = Player(e, s, Library(dir, CoroutineScope(Dispatchers.IO))) { t, _ ->
            Stream("/x/${t.id}", "FLAC")
        }
        try { f(p, e) } finally { s.cancel(); dir.deleteRecursively() }
        Unit
    }

    @Test fun manualNextResetsRetryCount() = with { p, e ->
        p.play(listOf(a, b)); delay(80)
        repeat(4) { p.failed(a, "boom"); delay(80) }
        assertNotNull("retries exhausted on a", p.state.value.error)
        p.next(); delay(80)
        assertEquals("b", p.queue.value.current?.id)
        p.failed(b, "boom"); delay(80)
        assertNull("b gets its own retries", p.state.value.error)
        assertEquals(listOf("a", "a", "a", "a", "b", "b"), e.got)
    }

    @Test fun sleepAfterSongDuringCrossfadeStopsAtFadeEnd() = with { p, e ->
        p.play(listOf(a, b)); delay(80)
        e.fading = 150
        p.sleepAfterSong()
        assertTrue(p.state.value.sleepAfterSong)
        assertTrue("still playing while the old song fades out", p.state.value.playing)
        delay(400)
        assertFalse(p.state.value.sleepAfterSong)
        assertFalse("paused at the end of the fading-out song", p.state.value.playing)
        assertFalse(e.on)
    }

    @Test fun turningSleepOffCancelsTheFadeStop() = with { p, e ->
        p.play(listOf(a, b)); delay(80)
        e.fading = 150
        p.sleepAfterSong(); p.sleep(null)
        delay(400)
        assertTrue(p.state.value.playing)
        assertTrue(e.on)
    }
}
