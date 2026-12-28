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
import kotlin.math.ln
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
object VisualizerBus {
    const val BAR_COUNT = 32

    private val _levels = MutableStateFlow(FloatArray(BAR_COUNT))
    val levels: StateFlow<FloatArray> = _levels.asStateFlow()

    private val surfaceCount = AtomicInteger(0)

    fun acquireSurface() {
        surfaceCount.incrementAndGet()
    }

    fun releaseSurface() {
        surfaceCount.updateAndGet { (it - 1).coerceAtLeast(0) }
        if (surfaceCount.get() == 0) clear()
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
    // Preallocated analysis buffers: no per-frame allocation on the
    // audio thread (allocation churn there showed up as laggy bars).
    private val samples = FloatArray(MAX_FRAMES)
    private var window = FloatArray(0)
    private var windowFrames = 0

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
        if (VisualizerBus.hasSurface()) {
            // Visualizer analysis must never break the audio path.
            runCatching {
                analyse(inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN))
            }
        }
        val output = replaceOutputBuffer(remaining)
        output.put(inputBuffer)
        output.flip()
    }

    override fun onQueueEndOfStream() {
        smoothed.fill(0f)
        VisualizerBus.clear()
    }

    override fun onFlush() {
        smoothed.fill(0f)
        VisualizerBus.clear()
    }

    override fun onReset() {
        smoothed.fill(0f)
        VisualizerBus.clear()
    }

    private fun analyse(buffer: ByteBuffer) {
        val now = System.currentTimeMillis()
        if (now - lastPublishMs < 16) return // ~60 fps cap
        lastPublishMs = now

        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val bytesPerFrame = channelCount * bytesPerSample
        val availableFrames = buffer.remaining() / bytesPerFrame
        if (availableFrames < 128) return
        // 512 frames (~12 ms at 44.1 kHz): shorter window = bars
        // track transients instead of smearing them (laggy feel).
        val frames = min(MAX_FRAMES, availableFrames)
        val startFrame = max(0, availableFrames - frames)
        buffer.position(buffer.position() + startFrame * bytesPerFrame)

        if (windowFrames != frames) {
            // Hann window against spectral leakage, cached per size.
            window = FloatArray(frames) { i ->
                0.5f - 0.5f * cos(2.0 * PI * i / max(1, frames - 1)).toFloat()
            }
            windowFrames = frames
        }
        for (i in 0 until frames) {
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
            samples[i] = (sum / channelCount) * window[i]
        }

        val bars = VisualizerBus.BAR_COUNT
        val minFreq = 40.0
        val maxFreq = min(12000.0, sampleRate / 2.0)
        val result = FloatArray(bars)
        for (band in 0 until bars) {
            val f0 = minFreq * Math.pow(maxFreq / minFreq, band.toDouble() / bars)
            val f1 = minFreq * Math.pow(maxFreq / minFreq, (band + 1).toDouble() / bars)
            val freq = sqrt(f0 * f1)
            // Goertzel recurrence: DFT-bin magnitude without per-sample trig.
            val omega = 2.0 * PI * freq / sampleRate
            val coeff = 2.0 * cos(omega)
            var s1 = 0.0
            var s2 = 0.0
            for (i in 0 until frames) {
                val s0 = samples[i] + coeff * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
            var magnitude = sqrt(max(0.0, power)) / frames
            // Treble is naturally quieter; tilt compensation lifts it.
            magnitude *= min(6.0, Math.pow(freq / 120.0, 0.45))
            val logged = ln(1.0 + magnitude * 900.0) / ln(901.0)
            val level = Math.pow(logged.coerceIn(0.0, 1.0), 0.62)
                .toFloat().takeIf { it.isFinite() } ?: 0f
            // Fast attack, slower release.
            smoothed[band] = if (level > smoothed[band]) {
                level // instant attack: peaks land on the beat
            } else {
                smoothed[band] + (level - smoothed[band]) * 0.55f
            }
            result[band] = smoothed[band].coerceIn(0f, 1f)
        }
        VisualizerBus.publish(result)
    }

    private companion object {
        const val MAX_FRAMES = 512
    }
}
