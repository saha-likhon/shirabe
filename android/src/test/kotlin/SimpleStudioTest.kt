package app.bbmplay

import app.bbmplay.audio.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

/** Studio (Optional): off means untouched, on means the only curve heard. */
class SimpleStudioTest {
    private fun heard(s: SoundSettings): FloatArray {
        val dsp = Dsp(48_000); dsp.set(s)
        val b = FloatArray(48_000 * 2)
        for (i in 0 until 48_000) {
            val v = (0.3 * sin(2 * PI * 60 * i / 48_000) + 0.2 * sin(2 * PI * 14_000 * i / 48_000)).toFloat()
            b[2 * i] = v; b[2 * i + 1] = v * 0.5f
        }
        val before = b.copyOf(); dsp.run(b, 48_000, meter = false)
        assertFalse("the sound must change", before.contentEquals(b))
        return b
    }

    @Test fun offByDefaultAndUntouched() {
        val s = SoundSettings()
        assertFalse(s.simpleOn)
        assertTrue(s.bands.isEmpty())
        assertEquals(0f, s.heardWidth)
        val dsp = Dsp(48_000); dsp.set(s.copy(simpleBands = listOf(10f, 10f, 10f, 10f, 10f), simpleBass = 1f, simpleSurround = 1f))
        val b = FloatArray(2_000) { 0.25f }; val before = b.copyOf()
        dsp.run(b, 1_000, meter = false)
        assertTrue("off: not one sample touched", before.contentEquals(b))
    }

    @Test fun onIsTheOnlyCurveAndEverySliderWorks() {
        val studio = SoundSettings(sliders = List(10) { 6f }, bass = 1f, clarity = 1f, width = -1f)
        val simple = studio.copy(simpleOn = true, simpleBands = listOf(8f, 0f, 0f, 0f, -8f), simpleBass = 0.5f, simpleSurround = 0.8f)
        // Five simple bands + the bass shelf; none of the studio curve on top.
        assertEquals(3, simple.bands.size)
        assertEquals(listOf(60f, 14_000f, 95f), simple.bands.map { it.hz })
        assertEquals(0.8f, simple.heardWidth)
        heard(simple)
        // Each control alone changes the samples through the real DSP path.
        heard(SoundSettings(simpleOn = true, simpleBands = listOf(10f, 0f, 0f, 0f, 0f)))
        heard(SoundSettings(simpleOn = true, simpleBass = 1f))
        heard(SoundSettings(simpleOn = true, simpleSurround = 1f))
    }
}
