package app.bbmplay

import android.os.Looper
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import app.bbmplay.audio.*
import app.bbmplay.data.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAudioTrack
import java.io.File
import java.nio.*
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
class DroidTest {
    private val c = ApplicationProvider.getApplicationContext<BbmApplication>()
    private val said = ArrayList<String>()
    private fun wave(name: String, from: Int, n: Int, amp: Double = 0.5): File { val f = File(c.cacheDir, name); val b = ByteBuffer.allocate(44 + n * 4).order(ByteOrder.LITTLE_ENDIAN); b.put("RIFF".toByteArray()).putInt(36 + n * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(48000).putInt(192000).putShort(4).putShort(16).put("data".toByteArray()).putInt(n * 4); for (i in from until from + n) { val x = (amp * 32767 * sin(2 * PI * 440 * i / 48000)).roundToInt().toShort(); b.putShort(x).putShort(x) }; f.writeBytes(b.array()); return f }
    private fun song(f: File, s: Int) = Playable(Track(f.path, f.name, seconds = s, source = Source.File), Stream(f.path, "WAV"))
    private fun engine() = ExoEngine(c, SongCache(File(c.cacheDir, "s"), CoroutineScope(Dispatchers.IO), { 1L shl 28 }), { it.id }, false).apply { listener = object : Engine.Listener { override fun advanced() { said += "advanced" }; override fun ended() { said += "ended" }; override fun failed(track: Track, message: String) { said += "failed $message" }; override fun changed() {}; override fun measured(track: Track, lufs: Double) {} } }
    private fun until(sec: Int, f: () -> Boolean): Boolean { val t = System.nanoTime(); while (System.nanoTime() - t < sec * 1_000_000_000L) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)); if (f()) return true; Thread.sleep(3) }; return false }
    private fun hear(): ArrayList<Float> { val l = ArrayList<Float>(); ShadowAudioTrack.addAudioDataListener { _, d, f -> val b = ByteBuffer.wrap(d).order(ByteOrder.nativeOrder()); val fl = f.encoding == android.media.AudioFormat.ENCODING_PCM_FLOAT; synchronized(l) { while (b.remaining() >= if (fl) 8 else 4) { if (fl) { l += b.float; b.float } else { l += b.short / 32768f; b.short } } } }; return l }

    @Test fun twoSongsWithoutAGap() {
        val l = hear(); val e = engine(); e.load(song(wave("a.wav", 0, 100_003), 2), 0, false); e.next(song(wave("b.wav", 100_003, 90_001), 2))
        until(1) { false }; e.play() // the clock runs fast here: both songs are loaded before it starts
        assertTrue("$said", until(25) { "ended" in said }); assertEquals(listOf("advanced", "ended"), said); println("${l.size} samples, ${e.format}")
        val x = synchronized(l) { l.toFloatArray() }; assertEquals(190_004.0, x.size.toDouble(), 4.0); val s = (-3..3).minBy { k -> (20_000 until 20_200).sumOf { abs(x[it + k] - 0.5 * sin(2 * PI * 440 * it / 48000)) } }
        println("shift $s, around: ${(100_000..100_010).map { x[it + s] }}, zeros at ${x.indices.filter { it > 20 && x[it] == 0f }.take(12)}")
        var run = 0; for (i in 2 until x.size) { if (x[i] == 0f && x[i-1] == 0f) run++ else { if (run > 2) println("silence of $run before $i samples"); run = 0 } }
        for (i in 13_000 until 189_990) assertEquals("at $i, ${org.robolectric.shadows.ShadowLog.getLogs().filter { it.tag.startsWith("DefaultAudio") || "Audio" in it.tag }.map { it.msg }}", 0.5 * sin(2 * PI * 440 * i / 48000), x[i + s].toDouble(), 1e-3); e.release()
    }
    @Test fun fadesIntoTheNext() { val e = engine(); e.sound(SoundSettings(crossfade = 1)); e.load(song(wave("c.wav", 0, 240_000), 5), 0, true); e.next(song(wave("d.wav", 0, 240_000), 5)); assertTrue("$said", until(25) { "ended" in said }); assertEquals(listOf("advanced", "ended"), said); e.release() }
    @Test fun fasterAndHigher() { val l = hear(); val e = engine(); e.sound(SoundSettings(speed = 1.25f, pitch = 1.25f, bass = 0.4f)); e.load(song(wave("e.wav", 0, 240_000), 5), 1000, true); assertTrue("$said", until(25) { "ended" in said }); println("${l.size / 48000.0} s"); assertEquals(4 / 1.25, l.size / 48000.0, 0.1); e.release() }
    @Test fun saysWhatIsWrong() { val f = File(c.cacheDir, "bad.wav").apply { writeText("not music at all") }; val e = engine(); e.load(song(f, 5), 0, true); assertTrue(until(20) { said.any { it.startsWith("failed") } }); println(said); e.release() }
}
