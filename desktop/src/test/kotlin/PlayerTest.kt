package app.bbmplay

import app.bbmplay.audio.*
import app.bbmplay.data.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The queue while a song is still being fetched. */
class PlayerTest {
    private class Deaf : Engine { override var listener: Engine.Listener? = null; var at = 0L; var on = false; val got = ArrayList<Pair<String, Long>>()
        override val playing get() = on; override val waiting = false; override val positionMs get() = at; override val durationMs = 200_000L; override val bufferedMs = 90_000L; override val format: String? = null
        override fun load(p: Playable?, startMs: Long, play: Boolean) { if (p != null) got += p.track.id to startMs; at = startMs; on = play && p != null }
        override fun next(p: Playable?) {}; override fun play() { on = true }; override fun pause() { on = false }; override fun seek(ms: Long) { at = ms }; override fun volume(v: Float) {}; override fun sound(s: SoundSettings) {}; override fun level(track: Track, lufs: Double?) {}; override fun release() {} }
    private val a = Track("a", "A", seconds = 200, source = Source.File); private val b = Track("b", "B", seconds = 100, source = Source.File)
    private fun with(f: suspend (Player, Deaf, () -> Unit) -> Unit) = runBlocking { val s = CoroutineScope(coroutineContext + Job()); val dir = File(System.getProperty("java.io.tmpdir"), "player${System.nanoTime()}"); val e = Deaf(); var gate = CompletableDeferred<Unit>()
        val p = Player(e, s, Library(dir, CoroutineScope(Dispatchers.IO)), { t, _ -> gate.await(); Stream("/x/${t.id}", "FLAC") }); f(p, e) { gate.complete(Unit); gate = CompletableDeferred() }; s.cancel(); dir.deleteRecursively(); Unit }
    private suspend fun settle() = delay(60)

    @Test fun showsTheNewSongWhileItLoads() = with { p, e, open -> p.play(listOf(a, b)); settle(); open(); settle(); e.at = 150_000; p.next(); settle(); assertEquals(0L, p.positionMs); assertEquals(100_000L, p.durationMs); assertEquals(0L, p.bufferedMs); open(); settle(); assertEquals("b" to 0L, e.got.last()); assertEquals(200_000L, p.durationMs) }
    @Test fun atTheEndItCanBePlayedAgain() = with { p, e, open -> p.play(listOf(a.copy(source = Source.YouTube))); settle(); open(); settle(); e.on = false; p.ended(); settle(); assertFalse(p.state.value.playing); p.resume(); settle(); open(); settle(); assertEquals(2, e.got.size) }
    @Test fun pauseWhileLoadingKeepsThePlace() = with { p, e, open -> p.play(listOf(a)); settle(); p.seek(70_000); p.pause(); assertEquals(70_000L, p.positionMs); assertFalse(p.state.value.playing); p.resume(); settle(); assertEquals(70_000L, p.positionMs); open(); settle(); assertEquals("a" to 70_000L, e.got.last()); assertTrue(p.state.value.playing) }
    @Test fun aTapOnTheBarWhileLoadingCounts() = with { p, e, open -> p.play(listOf(a, b)); settle(); p.seek(42_000); open(); settle(); assertEquals("a" to 42_000L, e.got.single()) }
}
