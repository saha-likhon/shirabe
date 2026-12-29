package com.sahalikhon.shirabe.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.sahalikhon.shirabe.data.Settings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One parametric filter band (RBJ Audio EQ Cookbook shapes). */
data class PeqBand(
    val type: String, // PK, LSC, HSC
    val freqHz: Float,
    val gainDb: Float,
    val q: Float,
) {
    fun serialize(): String = "$type,${freqHz.toInt()},${trim(gainDb)},${trim(q)}"

    companion object {
        private fun trim(v: Float): String =
            if (v % 1f == 0f) v.toInt().toString()
            else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

        fun parse(raw: String): List<PeqBand> = raw.split(';').mapNotNull { entry ->
            val parts = entry.split(',')
            if (parts.size != 4) return@mapNotNull null
            val freq = parts[1].toFloatOrNull()
                ?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val gain = parts[2].toFloatOrNull()
                ?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val q = parts[3].toFloatOrNull()
                ?.takeIf { it.isFinite() } ?: return@mapNotNull null
            PeqBand(
                type = parts[0].trim().uppercase().takeIf { it in setOf("PK", "LSC", "HSC") } ?: "PK",
                freqHz = freq.coerceIn(20f, 20000f),
                gainDb = gain.coerceIn(-15f, 15f),
                q = q.coerceIn(0.3f, 10f),
            )
        }

        fun serializeAll(bands: List<PeqBand>): String =
            bands.joinToString(";") { it.serialize() }

        val DEFAULTS: List<PeqBand> = listOf(
            PeqBand("LSC", 105f, 0f, 0.70f),
            PeqBand("PK", 250f, 0f, 1.0f),
            PeqBand("PK", 1000f, 0f, 1.0f),
            PeqBand("PK", 4000f, 0f, 1.0f),
            PeqBand("HSC", 10000f, 0f, 0.70f),
        )
    }
}

/** Parse an AutoEq profile string "preamp|TYPE:fc:gain:Q;...". */
fun parseAutoEqProfile(raw: String): Pair<Float, List<PeqBand>> {
    val preamp = raw.substringBefore('|').toFloatOrNull()
        ?.takeIf { it.isFinite() }?.coerceIn(-15f, 0f) ?: 0f
    val filters = raw.substringAfter('|', "").split(';').mapNotNull { entry ->
        val p = entry.split(':')
        if (p.size != 4) return@mapNotNull null
        val freq = p[1].toFloatOrNull()
            ?.takeIf { it.isFinite() } ?: return@mapNotNull null
        val gain = p[2].toFloatOrNull()
            ?.takeIf { it.isFinite() } ?: return@mapNotNull null
        val q = p[3].toFloatOrNull()
            ?.takeIf { it.isFinite() } ?: return@mapNotNull null
        PeqBand(p[0].uppercase(), freq.coerceIn(20f, 20000f), gain.coerceIn(-15f, 15f), q.coerceIn(0.3f, 10f))
    }
    return preamp to filters
}

/**
 * Live sound-lab state shared with [SoundAudioProcessor]. Written from
 * prefs (service collector / UI), read on the audio thread. All fields
 * are volatile snapshots; the filter list is replaced atomically.
 */
object SoundEngine {
    @Volatile var bypass: Boolean = false
        private set
    @Volatile var filters: List<PeqBand> = emptyList()
        private set
    @Volatile var preampLinear: Float = 1f
        private set
    @Volatile var widthPct: Int = 100
        private set
    @Volatile var roomPct: Int = 0
        private set
    @Volatile var mode: String = "NONE"
        private set

    /** True when any processing is actually audible. */
    val active: Boolean
        get() = !bypass && (filters.isNotEmpty() || preampLinear != 1f ||
            widthPct != 100 || roomPct > 0 || mode != "NONE")

    @Synchronized
    fun applyPrefs(prefs: Settings.Prefs) {
        bypass = prefs.masterBypass || prefs.losslessMode
        if (bypass) {
            filters = emptyList()
            preampLinear = 1f
            widthPct = 100
            roomPct = 0
            mode = "NONE"
            return
        }
        val list = mutableListOf<PeqBand>()
        var preampDb = 0f
        if (prefs.peqEnabled) {
            val bands = PeqBand.parse(prefs.peqBands)
                .ifEmpty { PeqBand.DEFAULTS }
            list += bands.filter { it.gainDb != 0f }
        }
        if (prefs.autoEqEnabled && prefs.autoEqProfile.isNotBlank()) {
            val (preamp, correction) = parseAutoEqProfile(prefs.autoEqProfile)
            preampDb += preamp
            list += correction
        }
        if (prefs.bassControl != 0) {
            list += PeqBand("LSC", 100f, prefs.bassControl / 100f * 12f, 0.70f)
        }
        if (prefs.clarityControl != 0) {
            list += PeqBand("PK", 3000f, prefs.clarityControl / 100f * 5f, 0.9f)
            list += PeqBand("HSC", 8000f, prefs.clarityControl / 100f * 10f, 0.70f)
        }
        filters = list
        preampLinear = 10.0.pow(preampDb / 20.0).toFloat()
        widthPct = prefs.stereoWidth
        mode = prefs.soundMode
        roomPct = if (mode == "SLOWED") maxOf(prefs.roomAmount, 35) else prefs.roomAmount
    }
}

/** RBJ biquad, transposed direct form II, one channel of state. */
private class Biquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var s1 = 0.0
    private var s2 = 0.0

    fun design(band: PeqBand, sampleRate: Int) {
        val freq = band.freqHz.toDouble().coerceIn(20.0, sampleRate * 0.49)
        val w0 = 2.0 * PI * freq / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * band.q.coerceIn(0.3f, 10f))
        val a = 10.0.pow(band.gainDb / 40.0)
        val sqrtA = sqrt(a)
        val (nb0, nb1, nb2, na0, na1, na2) = when (band.type) {
            "LSC" -> doubleArrayOf(
                a * ((a + 1) - (a - 1) * cosW + 2 * sqrtA * alpha),
                2 * a * ((a - 1) - (a + 1) * cosW),
                a * ((a + 1) - (a - 1) * cosW - 2 * sqrtA * alpha),
                (a + 1) + (a - 1) * cosW + 2 * sqrtA * alpha,
                -2 * ((a - 1) + (a + 1) * cosW),
                (a + 1) + (a - 1) * cosW - 2 * sqrtA * alpha,
            )
            "HSC" -> doubleArrayOf(
                a * ((a + 1) + (a - 1) * cosW + 2 * sqrtA * alpha),
                -2 * a * ((a - 1) + (a + 1) * cosW),
                a * ((a + 1) + (a - 1) * cosW - 2 * sqrtA * alpha),
                (a + 1) - (a - 1) * cosW + 2 * sqrtA * alpha,
                2 * ((a - 1) - (a + 1) * cosW),
                (a + 1) - (a - 1) * cosW - 2 * sqrtA * alpha,
            )
            else -> doubleArrayOf(
                1 + alpha * a, -2 * cosW, 1 - alpha * a,
                1 + alpha / a, -2 * cosW, 1 - alpha / a,
            )
        }
        b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0
        a1 = na1 / na0; a2 = na2 / na0
    }

    fun process(x: Double): Double {
        val y = b0 * x + s1
        s1 = b1 * x - a1 * y + s2
        s2 = b2 * x - a2 * y
        return y
    }

    fun reset() { s1 = 0.0; s2 = 0.0 }
}

private operator fun DoubleArray.component6(): Double = this[5]

/** Schroeder room reverb: 4 feedback combs + 2 allpasses per channel. */
private class RoomReverb {
    private var combs: Array<FloatArray> = emptyArray()
    private var combIndex: IntArray = IntArray(0)
    private var allpass: Array<FloatArray> = emptyArray()
    private var allpassIndex: IntArray = IntArray(0)
    private var sampleRate = 0

    fun configure(rate: Int) {
        if (rate == sampleRate && combs.isNotEmpty()) return
        sampleRate = rate
        val scale = rate / 44100f
        combs = arrayOf(1116, 1188, 1277, 1356).map {
            FloatArray((it * scale).toInt().coerceAtLeast(1))
        }.toTypedArray()
        combIndex = IntArray(combs.size)
        allpass = arrayOf(556, 441).map {
            FloatArray((it * scale).toInt().coerceAtLeast(1))
        }.toTypedArray()
        allpassIndex = IntArray(allpass.size)
    }

    fun process(input: Float, feedback: Float): Float {
        if (combs.isEmpty()) return 0f
        var wet = 0f
        for (i in combs.indices) {
            val buffer = combs[i]
            val idx = combIndex[i]
            val delayed = buffer[idx]
            buffer[idx] = input + delayed * feedback
            combIndex[i] = if (idx + 1 >= buffer.size) 0 else idx + 1
            wet += delayed
        }
        wet *= 0.25f
        for (i in allpass.indices) {
            val buffer = allpass[i]
            val idx = allpassIndex[i]
            val delayed = buffer[idx]
            val out = -wet + delayed
            buffer[idx] = wet + delayed * 0.5f
            allpassIndex[i] = if (idx + 1 >= buffer.size) 0 else idx + 1
            wet = out
        }
        return wet
    }

    fun reset() {
        combs.forEach { it.fill(0f) }
        allpass.forEach { it.fill(0f) }
    }
}

/**
 * Sound-lab PCM processor: parametric EQ + AutoEq correction + bass /
 * clarity shelves (all RBJ biquads), stereo width (mid/side), room
 * reverb, 8D auto-pan and sing-along centre reduction. When the
 * master/lossless bypass is on (or nothing is enabled) samples are
 * copied through bit-identical.
 */
@UnstableApi
class SoundAudioProcessor : BaseAudioProcessor() {
    private var sampleRate = 44100
    private var channelCount = 2
    private var encoding = C.ENCODING_PCM_16BIT

    private var designedFor: List<PeqBand> = emptyList()
    private var designedRate = 0
    private var leftFilters: Array<Biquad> = emptyArray()
    private var rightFilters: Array<Biquad> = emptyArray()
    private val roomLeft = RoomReverb()
    private val roomRight = RoomReverb()
    private var panPhase = 0.0
    private var bassMidState = 0f

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        sampleRate = inputAudioFormat.sampleRate.coerceIn(8000, 192000)
        channelCount = inputAudioFormat.channelCount.coerceIn(1, 8)
        encoding = inputAudioFormat.encoding
        return if (encoding == C.ENCODING_PCM_16BIT ||
            encoding == C.ENCODING_PCM_FLOAT
        ) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val output = replaceOutputBuffer(remaining)
        if (!SoundEngine.active || channelCount > 2) {
            // Untouched path: bit-identical copy.
            output.put(inputBuffer)
            output.flip()
            return
        }
        runCatching { process(inputBuffer, output) }
            .onFailure {
                output.clear()
                inputBuffer.rewind()
                output.put(inputBuffer)
            }
        output.flip()
    }

    private fun ensureFilters() {
        val wanted = SoundEngine.filters
        if (wanted == designedFor && designedRate == sampleRate) return
        designedFor = wanted
        designedRate = sampleRate
        leftFilters = Array(wanted.size) { Biquad().apply { design(wanted[it], sampleRate) } }
        rightFilters = Array(wanted.size) { Biquad().apply { design(wanted[it], sampleRate) } }
    }

    private fun process(input: ByteBuffer, output: ByteBuffer) {
        ensureFilters()
        roomLeft.configure(sampleRate)
        roomRight.configure(sampleRate)
        val isFloat = encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val frameBytes = channelCount * bytesPerSample
        val frames = input.remaining() / frameBytes
        val preamp = SoundEngine.preampLinear
        val width = SoundEngine.widthPct / 100f
        val room = SoundEngine.roomPct / 100f
        val mode = SoundEngine.mode
        val feedback = 0.72f + room * 0.20f
        val wetGain = room * 0.45f
        // One-pole lowpass coefficient for sing-along bass preserve (~150 Hz).
        val bassCoeff = (1.0 - kotlin.math.exp(-2.0 * PI * 150.0 / sampleRate)).toFloat()
        input.order(ByteOrder.LITTLE_ENDIAN)
        output.order(ByteOrder.LITTLE_ENDIAN)
        for (frame in 0 until frames) {
            var left = readSample(input, isFloat) * preamp
            var right = if (channelCount == 2) {
                readSample(input, isFloat) * preamp
            } else {
                left
            }
            for (filter in leftFilters) left = filter.process(left.toDouble()).toFloat()
            if (channelCount == 2) {
                for (filter in rightFilters) {
                    right = filter.process(right.toDouble()).toFloat()
                }
            } else {
                right = left
            }
            if (channelCount == 2) {
                when (mode) {
                    "SING_ALONG" -> {
                        val mid = (left + right) * 0.5f
                        val side = (left - right) * 0.5f
                        bassMidState += bassCoeff * (mid - bassMidState)
                        left = (side + bassMidState) * 1.35f
                        right = (-side + bassMidState) * 1.35f
                    }
                    "EIGHT_D" -> {
                        panPhase += 2.0 * PI / (sampleRate * 8.0)
                        val pan = sin(panPhase).toFloat()
                        val mono = (left + right) * 0.5f
                        left = mono * sqrt((1f - pan) * 0.5f) * 1.414f
                        right = mono * sqrt((1f + pan) * 0.5f) * 1.414f
                    }
                }
                if (width != 1f && mode != "EIGHT_D" && mode != "SING_ALONG") {
                    val mid = (left + right) * 0.5f
                    val side = (left - right) * 0.5f * width
                    val norm = if (width > 1f) 1f / (0.5f + width * 0.5f) else 1f
                    left = (mid + side) * norm
                    right = (mid - side) * norm
                }
            }
            if (room > 0f) {
                val wetL = roomLeft.process(left, feedback)
                val wetR = roomRight.process(right, feedback)
                left += wetL * wetGain
                right += wetR * wetGain
            }
            writeSample(output, softClip(left), isFloat)
            if (channelCount == 2) writeSample(output, softClip(right), isFloat)
        }
        // Trailing partial frame (should not happen): copy as-is.
        while (input.hasRemaining()) output.put(input.get())
    }

    private fun readSample(buffer: ByteBuffer, isFloat: Boolean): Float =
        if (isFloat) buffer.float else buffer.short.toFloat() / 32768f

    private fun writeSample(buffer: ByteBuffer, value: Float, isFloat: Boolean) {
        if (isFloat) {
            buffer.putFloat(value.coerceIn(-1f, 1f))
        } else {
            buffer.putShort(
                (value * 32767f).toInt().coerceIn(-32768, 32767).toShort(),
            )
        }
    }

    /** Gentle limiter so boosted EQ does not hard-clip. */
    private fun softClip(x: Float): Float {
        val ax = kotlin.math.abs(x)
        if (ax <= 0.9f) return x
        val shaped = 0.9f + 0.1f * kotlin.math.tanh((ax - 0.9f) / 0.1f)
        return if (x < 0f) -shaped else shaped
    }

    override fun onFlush() {
        leftFilters.forEach { it.reset() }
        rightFilters.forEach { it.reset() }
        roomLeft.reset()
        roomRight.reset()
        bassMidState = 0f
    }

    override fun onReset() {
        onFlush()
        panPhase = 0.0
        designedFor = emptyList()
        designedRate = 0
    }
}
