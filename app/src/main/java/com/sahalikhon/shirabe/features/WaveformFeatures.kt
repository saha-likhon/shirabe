package com.sahalikhon.shirabe.features

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.data.Song
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Item 24: waveform seek bar.
 *
 * Peaks are extracted only for audio that is already on the phone
 * (device songs via their content:// URI, downloads via the file in
 * filesDir/downloads). Online streams have no local file, so they get
 * no peaks and [WaveformSeekBar] falls back to the plain Material
 * slider — no network fetch is ever done just to draw a waveform.
 *
 * Extraction is bounded: one decode at a time (mutex), a wall-clock
 * deadline, a cap on processed PCM frames (strided sampling), and a
 * fixed bar count. Results are cached in filesDir/waveforms keyed by
 * song id + source size + duration, so a replaced file (different
 * size) re-extracts instead of showing a stale waveform. All APIs
 * used exist on API 24 (minSdk); MediaFormat.KEY_PCM_ENCODING is
 * API 24 and is still read defensively because some decoders omit it.
 */
object WaveformPeaks {

    /** Fixed bar count drawn by the seek bar. */
    const val BAR_COUNT = 120

    /** Hard wall-clock cap for one decode; past it we fall back. */
    private const val DECODE_DEADLINE_MS = 25_000L

    /** Cap on PCM frames actually inspected (strided beyond this). */
    private const val MAX_PROCESSED_FRAMES = 240_000L

    /** Keep the on-disk peak cache from growing without bound. */
    private const val MAX_CACHED_FILES = 300

    // One waveform decode at a time: it is CPU-heavy and purely
    // decorative, so it must never compete with playback decoding.
    private val decodeMutex = Mutex()

    private class Source(
        val uri: Uri?,
        val file: File?,
        val sizeBytes: Long,
    )

    /**
     * Peaks in 0f..1f (length [BAR_COUNT]) for [song], or null when
     * the song is online-only, undecodable, or extraction timed out.
     * Safe to call from any dispatcher; work happens on IO.
     */
    suspend fun peaksFor(context: Context, song: Song): FloatArray? =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val source = sourceFor(app, song) ?: return@withContext null
            val cacheFile = cacheFileFor(app, song, source.sizeBytes)
            readCache(cacheFile)?.let { return@withContext it }
            decodeMutex.withLock {
                // Another caller may have filled the cache while we
                // waited for the mutex.
                readCache(cacheFile)?.let { return@withLock it }
                val peaks = try {
                    extract(app, song, source)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (peaks != null) {
                    runCatching { writeCache(cacheFile, peaks) }
                    pruneCache(cacheFile.parentFile)
                }
                peaks
            }
        }

    /** Local source for a song, or null for online-only songs. */
    private fun sourceFor(context: Context, song: Song): Source? {
        song.localContentUri()?.let { uriString ->
            val uri = Uri.parse(uriString)
            return Source(uri = uri, file = null, sizeBytes = contentSize(context, uri))
        }
        // Downloads live at a deterministic path (see DownloadManager
        // fileFor). A .meta sidecar means the transfer is still
        // partial, so its waveform would be wrong: skip it.
        val dir = File(context.filesDir, "downloads")
        val file = File(dir, sanitize(song.id) + ".audio")
        val partial = File(dir, file.name + ".meta")
        if (file.isFile && file.length() > 0L && !partial.exists()) {
            return Source(uri = null, file = file, sizeBytes = file.length())
        }
        return null
    }

    private fun sanitize(id: String): String =
        id.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun contentSize(context: Context, uri: Uri): Long {
        runCatching {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.SIZE), null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (index >= 0 && !cursor.isNull(index)) {
                        val size = cursor.getLong(index)
                        if (size > 0L) return size
                    }
                }
            }
        }
        runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length > 0L) return afd.length
            }
        }
        // Unknown size: 0 still keys the cache by id + duration.
        return 0L
    }

    private fun cacheFileFor(context: Context, song: Song, sizeBytes: Long): File {
        val dir = File(context.filesDir, "waveforms").apply { mkdirs() }
        val name = "${sanitize(song.id)}_${sizeBytes}_${song.durationSec}.bin"
        return File(dir, name)
    }

    private fun readCache(file: File): FloatArray? {
        if (!file.isFile || file.length() != BAR_COUNT.toLong()) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.size != BAR_COUNT) return null
        return FloatArray(BAR_COUNT) { (bytes[it].toInt() and 0xFF) / 255f }
    }

    private fun writeCache(file: File, peaks: FloatArray) {
        val bytes = ByteArray(BAR_COUNT) {
            (peaks[it].coerceIn(0f, 1f) * 255f).toInt().toByte()
        }
        // Write-then-rename so a process death mid-write can never
        // leave a truncated cache file that reads as valid peaks.
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            file.writeBytes(bytes)
        }
    }

    private fun pruneCache(dir: File?) {
        val files = dir?.listFiles { f -> f.name.endsWith(".bin") } ?: return
        if (files.size <= MAX_CACHED_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHED_FILES)
            .forEach { runCatching { it.delete() } }
    }

    /**
     * Decode the audio track with MediaExtractor + MediaCodec and
     * bucket peak amplitudes. Returns null on any format/codec
     * problem or when the deadline passes (caller falls back to the
     * plain slider; nothing is cached, so a later open may retry).
     */
    private suspend fun extract(
        context: Context,
        song: Song,
        source: Source,
    ): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            if (source.file != null) {
                extractor.setDataSource(source.file.absolutePath)
            } else if (source.uri != null) {
                extractor.setDataSource(context, source.uri, null)
            } else {
                return null
            }
            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    trackFormat = format
                    break
                }
            }
            val format = trackFormat ?: return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(trackIndex)

            // No MediaFormat.containsKey: that is API 29, minSdk 24.
            // The getters throw when a key is absent, hence runCatching.
            val durationUs = runCatching {
                format.getLong(MediaFormat.KEY_DURATION)
            }.getOrDefault(0L).takeIf { it > 0L }
                ?: if (song.durationSec > 0) song.durationSec * 1_000_000L
                else 0L
            if (durationUs <= 0L) return null

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val peaks = FloatArray(BAR_COUNT)
            val touched = BooleanArray(BAR_COUNT)
            var channels = 2
            var sampleRate = 44_100
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            // Stride so very long files inspect a bounded number of
            // frames spread across the whole track.
            val approxFrames = durationUs * 48_000L / 1_000_000L
            val stride = max(1L, approxFrames / MAX_PROCESSED_FRAMES).toInt()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var iterations = 0L
            val deadlineNs = System.nanoTime() + DECODE_DEADLINE_MS * 1_000_000L

            while (!outputDone) {
                if (++iterations % 64L == 0L) {
                    currentCoroutineContext().ensureActive()
                    if (System.nanoTime() > deadlineNs) return null
                }
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex)
                        val read = if (input != null) {
                            extractor.readSampleData(input, 0)
                        } else {
                            -1
                        }
                        if (read < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inputIndex, 0, read,
                                max(0L, extractor.sampleTime), 0,
                            )
                            extractor.advance()
                        }
                    }
                }
                val outputIndex = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = codec.outputFormat
                        channels = runCatching {
                            out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }.getOrDefault(channels).coerceIn(1, 8)
                        sampleRate = runCatching {
                            out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }.getOrDefault(sampleRate).coerceAtLeast(1)
                        pcmEncoding = runCatching {
                            out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }.getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
                    }
                    outputIndex >= 0 -> {
                        val buffer = codec.getOutputBuffer(outputIndex)
                        if (buffer != null && info.size > 0) {
                            accumulate(
                                buffer, info, pcmEncoding, channels,
                                sampleRate, stride, durationUs, peaks, touched,
                            )
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                    // INFO_TRY_AGAIN_LATER / buffers-changed: loop.
                }
            }

            // A truncated/corrupt file touches only a few buckets:
            // showing that as a full waveform would be misleading.
            if (touched.count { it } < BAR_COUNT / 2) return null
            val maxPeak = peaks.maxOrNull() ?: 0f
            if (maxPeak < 0.01f) return null
            return FloatArray(BAR_COUNT) {
                (peaks[it] / maxPeak).coerceIn(0.04f, 1f)
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** Fold one decoded PCM buffer into the peak buckets. */
    private fun accumulate(
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        pcmEncoding: Int,
        channels: Int,
        sampleRate: Int,
        stride: Int,
        durationUs: Long,
        peaks: FloatArray,
        touched: BooleanArray,
    ) {
        val bytesPerSample = when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            AudioFormat.ENCODING_PCM_8BIT -> 1
            else -> 2 // PCM 16-bit, the decoder default
        }
        val frameBytes = bytesPerSample * channels
        if (frameBytes <= 0) return
        val frames = info.size / frameBytes
        if (frames <= 0) return
        val view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        view.position(info.offset)
        view.limit(info.offset + info.size)
        val baseUs = max(0L, info.presentationTimeUs)

        var frame = 0
        while (frame < frames) {
            var amplitude = 0f
            for (channel in 0 until channels) {
                // Absolute gets index from the buffer start, so the
                // decoder's info.offset must be included.
                val offset = info.offset + frame * frameBytes +
                    channel * bytesPerSample
                val sample = when (pcmEncoding) {
                    AudioFormat.ENCODING_PCM_FLOAT ->
                        abs(view.getFloat(offset)).coerceAtMost(1f)
                    AudioFormat.ENCODING_PCM_8BIT ->
                        abs(((view.get(offset).toInt() and 0xFF) - 128) / 128f)
                    else -> abs(view.getShort(offset).toInt()) / 32_768f
                }
                if (sample > amplitude) amplitude = sample
            }
            val timeUs = baseUs + frame * 1_000_000L / sampleRate
            val bucket = (timeUs * BAR_COUNT / durationUs)
                .toInt().coerceIn(0, BAR_COUNT - 1)
            if (amplitude > peaks[bucket]) peaks[bucket] = amplitude
            touched[bucket] = true
            frame += stride
        }
    }
}

/**
 * Waveform peaks for [song], loaded off the main thread. Null while
 * loading and for online-only songs (plain slider fallback). The old
 * song's peaks are cleared as soon as the song changes.
 */
@Composable
fun rememberWaveformPeaks(song: Song?): FloatArray? {
    val context = LocalContext.current.applicationContext
    val peaks by produceState<FloatArray?>(null, song?.id, song?.localUri) {
        value = null
        val current = song ?: return@produceState
        value = WaveformPeaks.peaksFor(context, current)
    }
    return peaks
}

/**
 * Seek bar with a waveform when [peaks] are available, plain Material
 * slider otherwise. Seeking happens once, on release (or tap), via
 * [onSeek] with a 0f..1f fraction — the same seek-on-release
 * behaviour the Now Playing slider always had. [onScrubChange]
 * reports the live scrub fraction (null when scrubbing ends) so the
 * caller can update its time labels without seeking.
 *
 * Played bars use the theme primary (olive-lime); unplayed bars are
 * muted. Height is fixed at 48dp in both modes so the layout does
 * not jump when peaks finish loading.
 */
@Composable
fun WaveformSeekBar(
    progress: Float,
    peaks: FloatArray?,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onScrubChange: (Float?) -> Unit = {},
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val shown = (dragFraction ?: progress).coerceIn(0f, 1f)

    // FloatArray has no isNullOrEmpty() extension; bind a non-null
    // local so the Canvas below can use it without safe calls.
    val bars = peaks?.takeIf { it.isNotEmpty() }
    if (bars == null) {
        Box(
            modifier.fillMaxWidth().height(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Slider(
                value = shown,
                enabled = enabled,
                onValueChange = {
                    dragFraction = it
                    onScrubChange(it)
                },
                onValueChangeFinished = {
                    dragFraction?.let { onSeek(it) }
                    dragFraction = null
                    onScrubChange(null)
                },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme
                        .onSurfaceVariant.copy(alpha = 0.35f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        return
    }

    var widthPx by remember { mutableIntStateOf(0) }
    fun fractionAt(x: Float): Float =
        if (widthPx > 0) (x / widthPx.toFloat()).coerceIn(0f, 1f) else 0f

    val playedColor = MaterialTheme.colorScheme.primary
    val unplayedColor = MaterialTheme.colorScheme.onSurfaceVariant
        .copy(alpha = 0.35f)
    val disabledColor = MaterialTheme.colorScheme.onSurfaceVariant
        .copy(alpha = 0.18f)

    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .onSizeChanged { widthPx = it.width }
            .semantics {
                contentDescription = "Seek bar"
                progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
                if (enabled) {
                    setProgress { target ->
                        onSeek(target.coerceIn(0f, 1f))
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val fraction = fractionAt(offset.x)
                    onScrubChange(fraction)
                    onSeek(fraction)
                    onScrubChange(null)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val fraction = fractionAt(offset.x)
                        dragFraction = fraction
                        onScrubChange(fraction)
                    },
                    onDragEnd = {
                        dragFraction?.let { onSeek(it) }
                        dragFraction = null
                        onScrubChange(null)
                    },
                    onDragCancel = {
                        dragFraction = null
                        onScrubChange(null)
                    },
                    onHorizontalDrag = { change, _ ->
                        val fraction = fractionAt(change.position.x)
                        dragFraction = fraction
                        onScrubChange(fraction)
                        change.consume()
                    },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val count = bars.size
            val gap = 2.dp.toPx()
            val barWidth = max(1f, (size.width - gap * (count - 1)) / count)
            val minBarHeight = 3.dp.toPx()
            val maxBarHeight = size.height - 4.dp.toPx()
            for (index in 0 until count) {
                val barFraction = (index + 0.5f) / count
                val barHeight = max(
                    minBarHeight,
                    bars[index].coerceIn(0f, 1f) * maxBarHeight,
                )
                val left = index * (barWidth + gap)
                val top = (size.height - barHeight) / 2f
                drawRoundRect(
                    color = when {
                        !enabled -> disabledColor
                        barFraction <= shown -> playedColor
                        else -> unplayedColor
                    },
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                )
            }
        }
    }
}
