package com.sahalikhon.shirabe.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Shared real-audio visualizer engine.
 *
 * Primary source (when the user grants RECORD_AUDIO): Android's
 * [Visualizer] attached to ExoPlayer's exact audio session, FFT
 * capture only. Fallback source (permission denied / Visualizer
 * unavailable on the device): [FftAudioProcessor] tapping the
 * player's own PCM. Both publish through [VisualizerBus], so the
 * in-app overlay, floating overlay, lock screen and live wallpaper
 * all draw the same levels and stay in sync. No random, sine or
 * timer animation exists anywhere in this chain: paused/silent
 * audio produces flat levels.
 *
 * Capture runs only while ALL of these hold: master visualizer on,
 * music playing, a surface visible, valid session, permission
 * granted. Otherwise the Visualizer is disabled and released.
 */
object AndroidVisualizerEngine {
    private var visualizer: Visualizer? = null
    private var attachedSession = 0
    private var appContext: Context? = null
    private var sessionId = 0
    private var playing = false
    private var enabled = false
    private val smoothed = FloatArray(VisualizerBus.BAR_COUNT)
    private val raw = FloatArray(VisualizerBus.BAR_COUNT)

    @Volatile var permissionGranted: Boolean = false
        private set

    @Volatile var usingAndroidVisualizer: Boolean = false
        private set

    /** Called by PlaybackService on play/pause/session/prefs change. */
    fun update(context: Context, session: Int, isPlaying: Boolean, masterEnabled: Boolean) {
        synchronized(this) {
            appContext = context.applicationContext
            sessionId = session
            playing = isPlaying
            enabled = masterEnabled
        }
        onSurfaceChanged()
    }

    /** Called by VisualizerBus when a surface appears/disappears. */
    fun onSurfaceChanged() {
        // Visualizer creation/listener callbacks belong on the
        // main thread regardless of which surface changed.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            synchronized(this) { refreshLocked() }
        } else {
            Handler(Looper.getMainLooper()).post {
                synchronized(this) { refreshLocked() }
            }
        }
    }

    @Synchronized
    fun release() {
        releaseLocked()
        playing = false
        enabled = false
        VisualizerBus.clear()
    }

    private fun refreshLocked() {
        val context = appContext
        permissionGranted = context != null &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        val shouldCapture = enabled && playing && sessionId != 0 &&
            permissionGranted && VisualizerBus.hasSurface()
        if (!shouldCapture) {
            releaseLocked()
            if (!playing || !enabled) VisualizerBus.clear()
            return
        }
        if (visualizer != null && attachedSession == sessionId) {
            runCatching { visualizer?.enabled = true }
                .onFailure { releaseLocked() }
            usingAndroidVisualizer = visualizer != null
            VisualizerBus.androidVisualizerActive = usingAndroidVisualizer
            return
        }
        releaseLocked()
        val created = runCatching {
            Visualizer(sessionId).apply {
                val range = Visualizer.getCaptureSizeRange()
                captureSize = 1024.coerceIn(range[0], range[1])
                scalingMode = Visualizer.SCALING_MODE_NORMALIZED
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            v: Visualizer?, waveform: ByteArray?, rate: Int,
                        ) = Unit

                        override fun onFftDataCapture(
                            v: Visualizer?, fft: ByteArray?, rate: Int,
                        ) {
                            if (fft != null) onFft(fft, rate)
                        }
                    },
                    Visualizer.getMaxCaptureRate(),
                    false,
                    true,
                )
                enabled = true
            }
        }.getOrNull()
        visualizer = created
        attachedSession = if (created != null) sessionId else 0
        usingAndroidVisualizer = created != null
        VisualizerBus.androidVisualizerActive = usingAndroidVisualizer
        if (created == null) {
            // Device refused Visualizer: PCM fallback keeps working.
            smoothed.fill(0f)
        }
    }

    private fun releaseLocked() {
        visualizer?.let { v ->
            runCatching { v.enabled = false }
            runCatching { v.setDataCaptureListener(null, 0, false, false) }
            runCatching { v.release() }
        }
        visualizer = null
        attachedSession = 0
        usingAndroidVisualizer = false
        VisualizerBus.androidVisualizerActive = false
        smoothed.fill(0f)
    }

    @Synchronized
    private fun onFft(fft: ByteArray, samplingRateMilliHz: Int) {
        if (!playing || !enabled || visualizer == null) return
        AndroidFftBands.compute(fft, samplingRateMilliHz, raw)
        val scale = VisualizerBus.outputScale.coerceIn(0f, 1f)
        for (i in raw.indices) {
            val level = (raw[i] * scale).coerceIn(0f, 1f)
            // Fast attack catches bass/beat hits; slower decay
            // keeps motion fluid instead of jittery.
            smoothed[i] = if (level >= smoothed[i]) {
                smoothed[i] + (level - smoothed[i]) * 0.85f
            } else {
                smoothed[i] + (level - smoothed[i]) * 0.35f
            }
        }
        val out = FloatArray(VisualizerBus.BAR_COUNT)
        VisualizerBandMap.mapLevels(smoothed, out)
        VisualizerBus.publish(out)
    }
}

/**
 * Pure FFT-byte -> log-band conversion, unit-testable.
 * Android FFT format: byte 0 = DC, byte 1 = Nyquist, then
 * (real, imaginary) pairs per bin. Magnitudes are dB-mapped
 * (-55..-5 dB, mild treble tilt) exactly like the PCM path, so
 * bass drives strong movement and dynamics are preserved.
 */
object AndroidFftBands {
    fun compute(fft: ByteArray, samplingRateMilliHz: Int, out: FloatArray) {
        out.fill(0f)
        if (fft.size < 8 || out.isEmpty()) return
        val captureSize = fft.size
        val sampleRate = (samplingRateMilliHz / 1000.0).coerceIn(8000.0, 192000.0)
        val bars = out.size
        val minFreq = 40.0
        val maxFreq = min(12000.0, sampleRate / 2.0)
        for (band in 0 until bars) {
            val f0 = minFreq * Math.pow(maxFreq / minFreq, band.toDouble() / bars)
            val f1 = minFreq * Math.pow(maxFreq / minFreq, (band + 1).toDouble() / bars)
            val bin0 = max(1, (f0 * captureSize / sampleRate).toInt())
            val bin1 = max(bin0, (f1 * captureSize / sampleRate).toInt())
            var peak = 0.0
            for (bin in bin0..bin1) {
                val index = bin * 2
                if (index + 1 >= fft.size) break
                val magnitude = hypot(
                    fft[index].toDouble(), fft[index + 1].toDouble(),
                ) / 128.0
                if (magnitude > peak) peak = magnitude
            }
            val freq = sqrt(f0 * f1)
            val tiltDb = (6.0 * Math.log(freq / 120.0) / Math.log(2.0))
                .coerceIn(-6.0, 18.0)
            val db = 20.0 * log10(peak + 1e-6) + tiltDb
            out[band] = ((db + 55.0) / 50.0).coerceIn(0.0, 1.0).toFloat()
        }
    }
}
