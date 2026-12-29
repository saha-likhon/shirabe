package com.sahalikhon.shirabe.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Technical facts about a local audio file: codec, sample rate,
 * channels, bitrate and (where the container states it) bit depth.
 * MediaExtractor reports mime/sample-rate/channels; bit depth comes
 * from the FLAC STREAMINFO header or the WAV fmt chunk, because
 * MediaFormat has no portable bit-depth key for compressed audio.
 */
object LocalAudioInfo {

    data class Info(
        val codec: String,
        val sampleRateHz: Int = 0,
        val channels: Int = 0,
        val bitrateKbps: Int = 0,
        val bitDepth: Int = 0,
    ) {
        val isLossless: Boolean
            get() = codec in setOf("FLAC", "WAV", "ALAC", "AIFF", "APE", "WavPack")

        /** e.g. "FLAC · 24-bit · 96 kHz · stereo · 2,304 kbps" */
        fun label(): String {
            val parts = mutableListOf(codec)
            if (bitDepth > 0) parts += "$bitDepth-bit"
            if (sampleRateHz > 0) {
                parts += if (sampleRateHz % 1000 == 0) {
                    "${sampleRateHz / 1000} kHz"
                } else {
                    String.format(
                        java.util.Locale.US, "%.1f kHz", sampleRateHz / 1000f,
                    )
                }
            }
            if (channels == 1) parts += "mono"
            if (channels == 2) parts += "stereo"
            if (channels > 2) parts += "$channels ch"
            if (bitrateKbps > 0) parts += "$bitrateKbps kbps"
            return parts.joinToString(" · ")
        }
    }

    private val cache = ConcurrentHashMap<String, Info>()

    fun codecForMime(mime: String?, displayName: String? = null): String {
        val ext = displayName?.substringAfterLast('.', "")?.lowercase()
        return when {
            mime?.contains("flac") == true || ext == "flac" -> "FLAC"
            mime?.contains("mpeg") == true || ext == "mp3" -> "MP3"
            mime?.contains("mp4a") == true || ext == "m4a" || ext == "aac" -> "AAC"
            mime?.contains("opus") == true || ext == "opus" -> "Opus"
            mime?.contains("vorbis") == true || ext == "ogg" || ext == "oga" -> "Vorbis"
            mime?.contains("wav") == true || mime?.contains("wave") == true ||
                ext == "wav" -> "WAV"
            mime?.contains("alac") == true -> "ALAC"
            ext == "aiff" || ext == "aif" -> "AIFF"
            ext == "ape" -> "APE"
            ext == "wv" -> "WavPack"
            ext == "wma" -> "WMA"
            !ext.isNullOrBlank() -> ext.uppercase()
            else -> "Audio"
        }
    }

    fun isLosslessFormat(format: String?): Boolean =
        format?.uppercase() in setOf("FLAC", "WAV", "ALAC", "AIFF", "APE", "WAVPACK")

    suspend fun probe(context: Context, uriString: String): Info? {
        cache[uriString]?.let { return it }
        val info = withContext(Dispatchers.IO) {
            runCatching { probeBlocking(context.applicationContext, uriString) }
                .getOrNull()
        } ?: return null
        cache[uriString] = info
        return info
    }

    private fun probeBlocking(context: Context, uriString: String): Info? {
        val uri = Uri.parse(uriString)
        var mime: String? = null
        var sampleRate = 0
        var channels = 0
        var bitrate = 0
        var bitDepth = 0
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!trackMime.startsWith("audio/")) continue
                mime = trackMime
                if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                }
                if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                    bitrate = format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                }
                if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    // Literal encoding values: the 24/32-bit
                    // constants are API 31+, minSdk is 24.
                    bitDepth = when (format.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                        AudioFormat.ENCODING_PCM_16BIT -> 16
                        21 /* ENCODING_PCM_24BIT_PACKED */ -> 24
                        22 /* ENCODING_PCM_32BIT */ -> 32
                        AudioFormat.ENCODING_PCM_8BIT -> 8
                        else -> 0
                    }
                }
                break
            }
        } finally {
            runCatching { extractor.release() }
        }
        val codec = codecForMime(mime, uri.lastPathSegment)
        if (bitDepth == 0 && (codec == "FLAC" || codec == "WAV")) {
            val header = readHeader(context, uri, 4096)
            if (header != null) {
                val parsed = if (codec == "FLAC") {
                    parseFlacStreamInfo(header)
                } else {
                    parseWavFmt(header)
                }
                if (parsed != null) {
                    if (bitDepth == 0) bitDepth = parsed.first
                    if (sampleRate == 0) sampleRate = parsed.second
                    if (channels == 0) channels = parsed.third
                }
            }
        }
        if (mime == null && codec == "Audio") return null
        return Info(codec, sampleRate, channels, bitrate, bitDepth)
    }

    private fun readHeader(context: Context, uri: Uri, maxBytes: Int): ByteArray? =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(maxBytes)
                var read = 0
                while (read < maxBytes) {
                    val n = stream.read(buffer, read, maxBytes - read)
                    if (n <= 0) break
                    read += n
                }
                buffer.copyOf(read)
            }
        }.getOrNull()

    /**
     * FLAC STREAMINFO (RFC 9639): after "fLaC" + 4-byte block header,
     * bytes 10..17 of the 34-byte block pack sample rate (20 bits),
     * channels-1 (3), bits-per-sample-1 (5), total samples (36).
     * Returns (bitDepth, sampleRate, channels).
     */
    fun parseFlacStreamInfo(bytes: ByteArray): Triple<Int, Int, Int>? {
        if (bytes.size < 42) return null
        if (bytes[0] != 'f'.code.toByte() || bytes[1] != 'L'.code.toByte() ||
            bytes[2] != 'a'.code.toByte() || bytes[3] != 'C'.code.toByte()
        ) {
            return null
        }
        // First metadata block must be STREAMINFO (type 0).
        if ((bytes[4].toInt() and 0x7F) != 0) return null
        var packed = 0L
        for (i in 0 until 8) {
            packed = (packed shl 8) or (bytes[18 + i].toLong() and 0xFF)
        }
        val sampleRate = (packed shr 44).toInt() and 0xFFFFF
        val channels = ((packed shr 41).toInt() and 0x7) + 1
        val bitDepth = ((packed shr 36).toInt() and 0x1F) + 1
        if (sampleRate <= 0 || bitDepth !in 4..32) return null
        return Triple(bitDepth, sampleRate, channels)
    }

    /** WAV fmt chunk: channels, sample rate, bits per sample. */
    fun parseWavFmt(bytes: ByteArray): Triple<Int, Int, Int>? {
        if (bytes.size < 44) return null
        fun tag(offset: Int): String =
            String(bytes, offset, 4, Charsets.US_ASCII)
        if (tag(0) != "RIFF" || tag(8) != "WAVE") return null
        fun u16(offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8)
        fun u32(offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val chunkId = tag(offset)
            val chunkSize = u32(offset + 4)
            if (chunkId == "fmt " && chunkSize >= 16 && offset + 24 <= bytes.size) {
                val channels = u16(offset + 10)
                val sampleRate = u32(offset + 12)
                val bitDepth = u16(offset + 22)
                if (sampleRate <= 0) return null
                return Triple(bitDepth, sampleRate, channels)
            }
            if (chunkSize < 0) return null
            offset += 8 + chunkSize + (chunkSize % 2)
        }
        return null
    }
}
