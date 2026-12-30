package com.sahalikhon.shirabe.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared visualizer levels (0f..1f per bar), fed by [FftAudioProcessor]
 * tapping the player's own PCM stream — no RECORD_AUDIO permission.
 * Approach adapted from Hibiki's FftVisualizer (GPL-3.0, credited in
 * README/About); Shirabe's implementation is its own.
 *
 * Surfaces that show the wave call [acquireSurface]/[releaseSurface];
 * analysis only runs while at least one surface is visible.
 */
/** Negative-preamp attenuation applied in the PCM chain (the
 *  LoudnessEnhancer cannot go below 0 mB). 1f = unity. */
object PreampGain {
    @Volatile var linear: Float = 1f
        private set

    fun setDb(db: Float, enabled: Boolean) {
        linear = if (!enabled || db >= 0f) {
            1f
        } else {
            Math.pow(10.0, db / 20.0).toFloat().coerceIn(0.05f, 1f)
        }
    }
}

/**
 * Symmetric eye-like band mapping (Saha, 2026-12-29): the raw FFT
 * bands run bass->treble (0..31, log-spaced 40 Hz..12 kHz), but the
 * DISPLAY order is mirrored around the centre so the wave reads
 * like an eye, not a random equaliser:
 *  - centre bars = mid/vocal band (~500-700 Hz): when the pitch /
 *    voice rises, the centre beams rise;
 *  - moving outward = higher instrumental tones (presence/treble);
 *  - far edges = bass/sub-bass: kick and bass hits pulse on both
 *    sides at once.
 * Left and right are exact mirrors: display i and display
 * (BAR_COUNT-1-i) always show the same source band.
 */
object VisualizerBandMap {
    /** Source band for each step outward from the centre (16 steps
     *  for 32 bars): vocal mids first, then rising tones, then
     *  low-mid, bass and sub-bass at the far edge. */
    val CENTER_OUT_BANDS = intArrayOf(
        15, 16, 17, 18, 19, 20, 21, 22,
        23, 24, 25, 26, 11, 8, 5, 2,
    )

    /** Steps from the centre for a display bar (0 = centre pair). */
    fun distanceFromCenter(displayIndex: Int, barCount: Int): Int {
        val mirrored = minOf(displayIndex, barCount - 1 - displayIndex)
        return (barCount / 2 - 1 - mirrored).coerceAtLeast(0)
    }

    fun sourceBandForDisplay(displayIndex: Int, barCount: Int): Int {
        val d = distanceFromCenter(displayIndex, barCount)
            .coerceAtMost(CENTER_OUT_BANDS.lastIndex)
        return CENTER_OUT_BANDS[d].coerceIn(0, barCount - 1)
    }

    fun isBassEdge(displayIndex: Int, barCount: Int): Boolean =
        distanceFromCenter(displayIndex, barCount) >= CENTER_OUT_BANDS.size - 2

    fun isVocalCenter(displayIndex: Int, barCount: Int): Boolean =
        distanceFromCenter(displayIndex, barCount) <= 1

    /** Map frequency-ordered [raw] levels into display order.
     *  Neighbouring bands are blended so the eye shape is smooth
     *  instead of jumping between isolated FFT bins. */
    fun mapLevels(raw: FloatArray, out: FloatArray) {
        val bars = minOf(raw.size, out.size)
        for (i in 0 until bars) {
            val band = sourceBandForDisplay(i, bars)
            val center = raw[band]
            val low = raw[(band - 1).coerceAtLeast(0)]
            val high = raw[(band + 1).coerceAtMost(raw.lastIndex)]
            out[i] = (center * 0.6f + low * 0.2f + high * 0.2f)
                .coerceIn(0f, 1f)
        }
    }
}

object VisualizerBus {
    const val BAR_COUNT = 32

    private val _levels = MutableStateFlow(FloatArray(BAR_COUNT))
    val levels: StateFlow<FloatArray> = _levels.asStateFlow()

    private val surfaceCount = AtomicInteger(0)

    /** Actual audible output scale 0..1 (system music volume x
     *  player volume), set by PlaybackService. PCM is tapped
     *  BEFORE system volume, so without this the bars dance at
     *  volume zero. 0 = muted: bars must flatten/stop. */
    @Volatile var outputScale: Float = 1f

    /** True while Android Visualizer (audio-session FFT) is the
     *  active source; the PCM processor then skips analysis so
     *  the two real sources never fight or double-publish. */
    @Volatile var androidVisualizerActive: Boolean = false

    fun acquireSurface() {
        surfaceCount.incrementAndGet()
        AndroidVisualizerEngine.onSurfaceChanged()
    }

    fun releaseSurface() {
        surfaceCount.updateAndGet { (it - 1).coerceAtLeast(0) }
        if (surfaceCount.get() == 0) clear()
        AndroidVisualizerEngine.onSurfaceChanged()
    }

    fun hasSurface(): Boolean = surfaceCount.get() > 0

    fun publish(values: FloatArray) {
        _levels.value = values
    }

    fun clear() {
        _levels.value = FloatArray(BAR_COUNT)
    }
}

/**
 * Pass-through Media3 audio processor: forwards PCM unchanged and, while
 * a visualizer surface is visible, analyses the latest samples with
 * Goertzel filters at log-spaced frequencies and publishes bar levels.
 */
@UnstableApi
class FftAudioProcessor : BaseAudioProcessor() {

    private var sampleRate = 44100
    private var channelCount = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var lastPublishMs = 0L
    private val smoothed = FloatArray(VisualizerBus.BAR_COUNT)
    // Analysis runs on a worker thread, never the audio thread:
    // queueInput only copies mono samples into a reused snapshot.
    private val worker = java.util.concurrent.Executors
        .newSingleThreadExecutor { runnable ->
            Thread(runnable, "shirabe-fft").apply { isDaemon = true }
        }
    private val delayExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "shirabe-fft-delay").apply { isDaemon = true } }
    private val analysisBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val snapshot = FloatArray(MAX_FRAMES)
    @Volatile private var snapshotFrames = 0
    @Volatile private var snapshotSampleRate = 44100
    // Double-buffered publish arrays: reused, no per-frame allocation,
    // and the StateFlow reference still changes every publish.
    private val publishBuffers = arrayOf(
        FloatArray(VisualizerBus.BAR_COUNT),
        FloatArray(VisualizerBus.BAR_COUNT),
    )
    private var publishIndex = 0
    // Preallocated analysis buffers: no per-frame allocation on the
    // audio thread (allocation churn there showed up as laggy bars).
    private val samples = FloatArray(MAX_FRAMES)
    private var window = FloatArray(0)
    private var windowFrames = 0
    // Ring of the latest mono samples across buffers, so bass bands
    // always get a full 2048-frame window even when each PCM buffer
    // is short (512 frames cannot resolve 40-120 Hz bass).
    private val ring = FloatArray(MAX_FRAMES)
    private var ringWrite = 0
    private var ringFilled = 0
    private val rawLevels = FloatArray(VisualizerBus.BAR_COUNT)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleRate = inputAudioFormat.sampleRate.coerceIn(8000, 192000)
        channelCount = inputAudioFormat.channelCount.coerceIn(1, 8)
        encoding = inputAudioFormat.encoding
        return if (encoding == C.ENCODING_PCM_16BIT || encoding == C.ENCODING_PCM_FLOAT) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        if (VisualizerBus.hasSurface() &&
            !VisualizerBus.androidVisualizerActive) {
            // Visualizer analysis must never break the audio path.
            runCatching {
                extractSnapshot(
                    inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN),
                )
            }
        }
        val output = replaceOutputBuffer(remaining)
        output.put(inputBuffer)
        output.flip()
        // Real negative-preamp attenuation in the PCM chain.
        val gain = PreampGain.linear
        if (gain < 1f) {
            runCatching { applyGain(output, gain) }
            output.rewind()
        }
    }

    private fun applyGain(buffer: ByteBuffer, gain: Float) {
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        if (encoding == C.ENCODING_PCM_FLOAT) {
            var i = 0
            while (i + 4 <= buffer.limit()) {
                buffer.putFloat(i, buffer.getFloat(i) * gain)
                i += 4
            }
        } else {
            var i = 0
            while (i + 2 <= buffer.limit()) {
                val value = (buffer.getShort(i) * gain).toInt()
                    .coerceIn(-32768, 32767)
                buffer.putShort(i, value.toShort())
                i += 2
            }
        }
    }

    override fun onQueueEndOfStream() {
        smoothed.fill(0f)
        VisualizerBus.clear()
    }

    override fun onFlush() {
        // Seek flush: do NOT clear. Zeroing here made bars vanish and
        // snap back after every seek (visible glitch). Decay gently;
        // fresh PCM after the seek drives them again.
        for (i in smoothed.indices) smoothed[i] *= 0.72f
    }

    override fun onReset() {
        smoothed.fill(0f)
        VisualizerBus.clear()
    }

    private fun extractSnapshot(buffer: ByteBuffer) {
        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val bytesPerFrame = channelCount * bytesPerSample
        val availableFrames = buffer.remaining() / bytesPerFrame
        if (availableFrames < 32) return
        // Accumulate every buffer into the ring (mono mixdown).
        for (i in 0 until availableFrames) {
            var sum = 0f
            for (ch in 0 until channelCount) {
                if (buffer.remaining() >= bytesPerSample) {
                    sum += if (encoding == C.ENCODING_PCM_FLOAT) {
                        buffer.float
                    } else {
                        buffer.short.toFloat() / 32768f
                    }
                }
            }
            ring[ringWrite] = sum / channelCount
            ringWrite = (ringWrite + 1) % MAX_FRAMES
            if (ringFilled < MAX_FRAMES) ringFilled++
        }
        val now = System.currentTimeMillis()
        if (now - lastPublishMs < 16) return // ~60 fps cap
        if (ringFilled < 512) return
        if (!analysisBusy.compareAndSet(false, true)) return
        lastPublishMs = now
        val frames = ringFilled
        if (windowFrames != frames) {
            window = FloatArray(frames) { i ->
                0.5f - 0.5f * cos(2.0 * PI * i / max(1, frames - 1)).toFloat()
            }
            windowFrames = frames
        }
        val start = (ringWrite - frames + MAX_FRAMES) % MAX_FRAMES
        for (i in 0 until frames) {
            snapshot[i] = ring[(start + i) % MAX_FRAMES] * window[i]
        }
        snapshotFrames = frames
        snapshotSampleRate = sampleRate
        worker.execute {
            try {
                computeBars()
            } catch (_: Exception) {
                // Analysis is best-effort.
            } finally {
                analysisBusy.set(false)
            }
        }
    }

    private fun computeBars() {
        val frames = snapshotFrames
        if (frames < 512) return
        val rate = snapshotSampleRate
        val bars = VisualizerBus.BAR_COUNT
        val minFreq = 40.0
        val maxFreq = min(12000.0, rate / 2.0)
        publishIndex = 1 - publishIndex
        val result = publishBuffers[publishIndex]
        for (band in 0 until bars) {
            val f0 = minFreq * Math.pow(maxFreq / minFreq, band.toDouble() / bars)
            val f1 = minFreq * Math.pow(maxFreq / minFreq, (band + 1).toDouble() / bars)
            val freq = sqrt(f0 * f1)
            val omega = 2.0 * PI * freq / rate
            val coeff = 2.0 * cos(omega)
            var s1 = 0.0
            var s2 = 0.0
            for (i in 0 until frames) {
                val s0 = snapshot[i] + coeff * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
            // Hann-window Goertzel: sine amplitude A gives
            // sqrt(power) ~= A*frames/4, so amp ~= 4*sqrt/frames.
            // Old exp(-38*m) saturated near 1 for normal music:
            // every bar pinned full, rhythm invisible. dB mapping
            // (-55..-5 dB) preserves beat dynamics.
            val amp = 4.0 * sqrt(max(0.0, power)) / frames
            val tiltDb = (6.0 * Math.log(freq / 120.0) / Math.log(2.0))
                .coerceIn(-6.0, 18.0)
            val db = 20.0 * Math.log10(amp + 1e-6) + tiltDb
            val level = (db + 55.0) / 50.0
            rawLevels[band] = level.coerceIn(0.0, 1.0)
                .toFloat().takeIf { it.isFinite() } ?: 0f
        }
        // No synthetic beat boost, no AGC: bars are real PCM
        // magnitudes scaled by actual audible output. Volume
        // zero/muted => scale 0 => bars flatten and stop.
        for (band in 0 until bars) {
            val level = rawLevels[band].coerceIn(0f, 1f)
            // Instant attack (catch the beat exactly), decay
            // only; canvas adds frame interpolation.
            if (level >= smoothed[band]) {
                smoothed[band] = level
            } else {
                smoothed[band] += (level - smoothed[band]) * 0.55f
            }
        }
        // Publish in symmetric display order (vocal centre, bass
        // edges); every surface — in-app overlay, floating wave,
        // lock screen — gets the same eye-like mapping.
        // PCM tap sits ahead of the AudioTrack buffer, so bars
        // led the audible beat. Delay publish ~160 ms to line
        // up with what is heard; scale by CURRENT output volume
        // at publish time so volume-zero still flattens.
        val snapshotLevels = smoothed.copyOf()
        delayExecutor.schedule({
            val scale = VisualizerBus.outputScale.coerceIn(0f, 1f)
            val scaled = FloatArray(bars) {
                (snapshotLevels[it] * scale).coerceIn(0f, 1f)
            }
            val out = FloatArray(bars)
            VisualizerBandMap.mapLevels(scaled, out)
            VisualizerBus.publish(out)
        }, 160, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private companion object {
        const val MAX_FRAMES = 2048
    }
}
