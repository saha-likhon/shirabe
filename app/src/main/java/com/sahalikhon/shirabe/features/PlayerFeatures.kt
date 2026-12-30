package com.sahalikhon.shirabe.features

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.ContextCompat
import com.sahalikhon.shirabe.data.HomeCache
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.db.ShirabeDb
import java.io.File
import java.io.FileInputStream
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Player feature group B building blocks, wired by PlaybackService:
 * volume normalization (ReplayGain), sleep-timer fade-out, headphone
 * unplug/plug handling, on-device personalized autoplay and music
 * haptics. Everything here is best-effort and must never break playback.
 */

// ---------------------------------------------------------------------
// 1. Volume normalization / ReplayGain
// ---------------------------------------------------------------------

object ReplayGain {

    /** A per-track gain to apply, with where it came from (for UI/debug). */
    data class Gain(val db: Float, val source: String)

    /** Gains are clamped so a bad tag can neither blast nor mute a track. */
    const val MIN_DB = -12f
    const val MAX_DB = 6f

    /**
     * Loudness assumed for a track with no metadata at all. Most modern
     * masters sit near -11 LUFS integrated, so at the default -14 LUFS
     * target an unknown track gets -3 dB of headroom instead of the
     * toggle silently doing nothing on streamed tracks.
     */
    private const val ASSUMED_LOUDNESS_LUFS = -11f

    fun clamp(db: Float): Float =
        if (db.isFinite()) db.coerceIn(MIN_DB, MAX_DB) else 0f

    fun linear(db: Float): Float = 10.0.pow(clamp(db) / 20.0).toFloat()

    /** Fallback gain for a track with no loudness metadata. */
    fun fallbackGain(targetDb: Float): Gain =
        Gain(clamp(targetDb - ASSUMED_LOUDNESS_LUFS), "fallback")

    /**
     * Gain from MediaMetadata extras, when a producer put loudness
     * there. Recognised keys (Float/Double/String values):
     *  - "replayGainDb" / "replay_gain_db": a ReplayGain track gain,
     *    applied as-is at the default -14 target and shifted by the
     *    target slider away from it.
     *  - "loudnessDb" / "integratedLoudnessLufs" / "loudnessLufs":
     *    integrated loudness; gain = target - loudness.
     * Null when no usable value is present.
     */
    fun gainForExtras(extras: Bundle?, targetDb: Float): Gain? {
        if (extras == null) return null
        for (key in listOf("replayGainDb", "replay_gain_db")) {
            val value = extras.floatValue(key) ?: continue
            return Gain(clamp(value + (targetDb + 14f)), "metadata")
        }
        for (key in listOf("loudnessDb", "integratedLoudnessLufs", "loudnessLufs")) {
            val value = extras.floatValue(key) ?: continue
            // Integrated loudness is negative LUFS; a positive value is
            // almost certainly some other scale, so ignore it.
            if (value in -60f..0f) {
                return Gain(clamp(targetDb - value), "loudness")
            }
        }
        return null
    }

    private fun Bundle.floatValue(key: String): Float? {
        if (!containsKey(key)) return null
        val raw = runCatching { get(key) }.getOrNull() ?: return null
        return when (raw) {
            is Number -> raw.toFloat().takeIf { it.isFinite() }
            is String -> raw.trim().removeSuffix("dB").trim()
                .toFloatOrNull()?.takeIf { it.isFinite() }
            else -> null
        }
    }

    /**
     * Gain from tags in a local file (content:// or file:// only;
     * streamed tracks are never downloaded just to read tags).
     *
     * This is a bounded scan of the first megabyte for the plain-text
     * ReplayGain fields that ID3v2 TXXX, FLAC/Ogg Vorbis comments and
     * Opus R128 tags carry, not a full tag parser: tags stored at the
     * end of the file (APEv2, some MP4 atoms) are not found and the
     * caller falls back. Null when nothing usable is present.
     */
    suspend fun gainForLocalUri(
        context: Context,
        uri: Uri,
        targetDb: Float,
    ): Gain? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = readHead(context, uri) ?: return@runCatching null
            // Vorbis comments are UTF-8/ASCII; ID3 TXXX is often
            // UTF-16LE. Scan both decodings.
            val texts = listOf(
                String(bytes, Charsets.ISO_8859_1),
                String(bytes, Charsets.UTF_16LE),
            )
            for (text in texts) {
                REPLAY_GAIN_REGEX.find(text)?.groupValues?.getOrNull(1)
                    ?.toFloatOrNull()?.let { tagDb ->
                        return@runCatching Gain(
                            clamp(tagDb + (targetDb + 14f)),
                            "tag",
                        )
                    }
                R128_REGEX.find(text)?.groupValues?.getOrNull(1)
                    ?.toIntOrNull()?.let { r128 ->
                        // R128 gain is Q7.8 fixed point toward -23 LUFS.
                        return@runCatching Gain(
                            clamp(r128 / 256f + (targetDb + 23f)),
                            "r128-tag",
                        )
                    }
            }
            null
        }.getOrNull()
    }

    private val REPLAY_GAIN_REGEX = Regex(
        """(?i)REPLAYGAIN_TRACK_GAIN[^-\d+]{0,16}([-+]?\d+(?:\.\d+)?)\s*dB""",
    )
    private val R128_REGEX = Regex(
        """(?i)R128_TRACK_GAIN[^-\d+]{0,16}([-+]?\d+)""",
    )

    private const val MAX_TAG_BYTES = 1_048_576

    private fun readHead(context: Context, uri: Uri): ByteArray? {
        val stream = when (uri.scheme?.lowercase()) {
            "content" -> context.contentResolver.openInputStream(uri)
            "file" -> uri.path?.let { FileInputStream(File(it)) }
            else -> return null
        } ?: return null
        return stream.use { input ->
            val buffer = ByteArray(MAX_TAG_BYTES)
            var total = 0
            while (total < buffer.size) {
                val read = input.read(buffer, total, buffer.size - total)
                if (read <= 0) break
                total += read
            }
            if (total == 0) null else buffer.copyOf(total)
        }
    }
}

// ---------------------------------------------------------------------
// 6. Sleep timer fade-out (math; PlaybackService owns the timer)
// ---------------------------------------------------------------------

object SleepFade {

    /** Fade over the last 30s, or the last half of a short timer. */
    fun fadeDurationMs(totalMs: Long, enabled: Boolean): Long =
        if (!enabled || totalMs <= 0L) 0L else minOf(30_000L, totalMs / 2)

    /** Volume factor 0f..1f for [remainingMs] of a [fadeMs] fade. */
    fun factor(remainingMs: Long, fadeMs: Long): Float {
        if (fadeMs <= 0L || remainingMs >= fadeMs) return 1f
        if (remainingMs <= 0L) return 0f
        val x = remainingMs.toFloat() / fadeMs.toFloat()
        // Smoothstep: gentle at both ends, no audible step at expiry.
        return (x * x * (3f - 2f * x)).coerceIn(0f, 1f)
    }
}

// ---------------------------------------------------------------------
// 9. Headphone unplug auto-pause / plug resume
// ---------------------------------------------------------------------

/**
 * Watches for output-device loss/gain: AUDIO_BECOMING_NOISY (wired or
 * Bluetooth output going away), ACTION_HEADSET_PLUG (wired), and
 * AudioDeviceCallback (Bluetooth/USB/wired add/remove, which also
 * covers plug-resume for Bluetooth). Callbacks fire on the main
 * thread and may fire more than once for one physical event (e.g.
 * noisy + device-removed); the caller must make them idempotent.
 */
class HeadphoneWatcher(
    private val context: Context,
    private val onUnplug: () -> Unit,
    private val onPlug: () -> Unit,
) {
    private var registered = false
    /** Last wired-headset state; -1 = unknown (first sticky broadcast). */
    private var headsetState = -1

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> onUnplug()
                Intent.ACTION_HEADSET_PLUG -> {
                    val state = intent.getIntExtra("state", -1)
                    if (state < 0) return
                    val previous = headsetState
                    headsetState = state
                    // The first broadcast after registering is sticky
                    // (current state, not a change): never act on it.
                    if (previous < 0 || previous == state) return
                    if (state == 1) onPlug() else onUnplug()
                }
            }
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) {
            if (addedDevices.any { it.isHeadphoneLike() }) onPlug()
        }

        override fun onAudioDevicesRemoved(
            removedDevices: Array<AudioDeviceInfo>,
        ) {
            if (removedDevices.any { it.isHeadphoneLike() }) onUnplug()
        }
    }

    private fun AudioDeviceInfo.isHeadphoneLike(): Boolean =
        isSink && type in HEADPHONE_TYPES

    fun register() {
        if (registered) return
        registered = true
        runCatching {
            // Both actions are protected system broadcasts (exempt
            // from the Android 14 export-flag requirement), but the
            // explicit NOT_EXPORTED flag via ContextCompat keeps
            // lint happy and blocks spoofed broadcasts from other
            // apps; system broadcasts are still delivered. The flag
            // is ignored below API 33 by ContextCompat.
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter().apply {
                    addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                    addAction(Intent.ACTION_HEADSET_PLUG)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        runCatching {
            val audioManager = context.getSystemService(AudioManager::class.java)
            audioManager?.registerAudioDeviceCallback(
                deviceCallback,
                Handler(Looper.getMainLooper()),
            )
        }
    }

    fun unregister() {
        if (!registered) return
        registered = false
        runCatching { context.unregisterReceiver(receiver) }
        runCatching {
            val audioManager = context.getSystemService(AudioManager::class.java)
            audioManager?.unregisterAudioDeviceCallback(deviceCallback)
        }
    }

    private companion object {
        /**
         * Headphone-like sink types, gated by the API level that
         * introduced each constant (minSdk 24): wired/Bluetooth
         * types are API 23, TYPE_USB_HEADSET is API 26 and
         * TYPE_BLE_HEADSET is API 31. The constants are inlined ints
         * so referencing them could not crash, but gating keeps
         * NewApi lint clean and the intent explicit.
         */
        val HEADPHONE_TYPES: Set<Int> = buildSet {
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(AudioDeviceInfo.TYPE_USB_HEADSET)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }
    }
}

// ---------------------------------------------------------------------
// 16. Personalized autoplay (on-device)
// ---------------------------------------------------------------------

/**
 * Queue suggestions generated entirely on-device from local listening
 * history: play_events top songs/artists, liked, history, most-played
 * (Room via Db) and the cached home shelves (HomeCache). No server is
 * involved; [similarSongs] is an optional caller-supplied extra (the
 * service only passes it when the user configured a Last.fm key for
 * the existing Similar feature) and is scored like any other source.
 */
object PersonalizedAutoplay {

    suspend fun suggestions(
        context: Context,
        excludeIds: Set<String>,
        limit: Int = 10,
        similarSongs: List<Song> = emptyList(),
    ): List<Song> {
        if (limit <= 0) return emptyList()
        val dao = ShirabeDb.get(context).dao()
        val scores = HashMap<String, Float>()
        val candidates = HashMap<String, Song>()

        fun offer(song: Song, score: Float) {
            if (song.id.isBlank() || song.id in excludeIds) return
            candidates.putIfAbsent(song.id, song)
            scores[song.id] = (scores[song.id] ?: 0f) + score
        }

        // Artist affinity from local play_events.
        val topArtists = runCatching { dao.topArtists(20).first() }
            .getOrDefault(emptyList())
        val artistAffinity = HashMap<String, Float>()
        topArtists.forEachIndexed { index, row ->
            val weight = (20 - index) / 20f * 10f +
                minOf(row.plays, 50) / 10f +
                minOf(row.listenedSec, 36_000L) / 7_200f
            artistAffinity[row.artist.trim().lowercase()] = weight
        }
        fun affinity(artist: String): Float =
            artistAffinity[artist.trim().lowercase()] ?: 0f

        // Top songs by plays/listened time (play_events). Entities are
        // re-read for artwork/duration; a missing row still yields a
        // playable id + title/artist from the event itself.
        val topSongs = runCatching { dao.topSongs(50).first() }
            .getOrDefault(emptyList())
        for (row in topSongs) {
            val song = runCatching { dao.song(row.songId)?.toSong() }
                .getOrNull()
                ?: Song(id = row.songId, title = row.title, artist = row.artist)
            offer(
                song,
                4f + minOf(row.plays, 50) * 0.4f +
                    minOf(row.listenedSec, 3_600L) / 600f +
                    affinity(song.artist),
            )
        }

        runCatching { dao.liked().first() }.getOrDefault(emptyList())
            .forEach { entity ->
                val song = entity.toSong()
                offer(song, 6f + affinity(song.artist) * 0.5f)
            }

        runCatching { dao.mostPlayed().first() }.getOrDefault(emptyList())
            .filter { it.playCount > 0 }
            .forEach { entity ->
                val song = entity.toSong()
                offer(
                    song,
                    minOf(entity.playCount, 50) * 0.3f +
                        affinity(song.artist) * 0.5f,
                )
            }

        // Recent history: familiar, but the very latest plays are
        // penalised so autoplay does not immediately repeat them.
        runCatching { dao.history().first() }.getOrDefault(emptyList())
            .forEachIndexed { index, entity ->
                val song = entity.toSong()
                val recency = maxOf(0f, 5f - index * 0.1f)
                val justPlayedPenalty = if (index < 3) 8f else 0f
                offer(song, recency - justPlayedPenalty + affinity(song.artist) * 0.5f)
            }

        // Cached home shelves: fresh material, ranked by whether its
        // artist is one the user actually listens to.
        runCatching { HomeCache(context).load() }.getOrDefault(emptyList())
            .flatMap { it.songs }
            .forEach { song -> offer(song, 2f + affinity(song.artist)) }

        similarSongs.forEach { song ->
            offer(song, 7f + affinity(song.artist) * 0.5f)
        }

        if (candidates.isEmpty()) return emptyList()

        // Small jitter so repeated autoplay runs are not identical.
        val ranked = candidates.values
            .map { song -> song to ((scores[song.id] ?: 0f) + Random.nextFloat() * 3f) }
            .sortedByDescending { it.second }
            .map { it.first }

        // Diversity: at most two tracks per artist in the first pass,
        // then backfill from the rest if the pool is narrow.
        val picked = ArrayList<Song>(limit)
        val perArtist = HashMap<String, Int>()
        for (song in ranked) {
            if (picked.size >= limit) break
            val key = song.artist.trim().lowercase()
            val count = perArtist[key] ?: 0
            if (key.isNotEmpty() && count >= 2) continue
            perArtist[key] = count + 1
            picked += song
        }
        if (picked.size < limit) {
            for (song in ranked) {
                if (picked.size >= limit) break
                if (song !in picked) picked += song
            }
        }
        return picked
    }
}

// ---------------------------------------------------------------------
// 18. Music haptics
// ---------------------------------------------------------------------

/**
 * Beat-synced vibration driven by the FFT visualizer levels
 * (VisualizerBus): bass-band energy onsets trigger a short pulse
 * whose amplitude follows the beat strength and the user's intensity
 * setting. The service feeds [onLevels] while playing and holds a
 * visualizer surface so analysis runs.
 *
 * NOTE: vibrating needs android.permission.VIBRATE in the manifest
 * (a normal, install-time permission). It is not declared yet, so
 * [hasPermission] is false and this engine is a no-op until the
 * manifest gains it; the check also keeps it crash-free regardless.
 */
class MusicHapticsEngine(private val context: Context) {

    /** 0..100, updated live from settings. */
    @Volatile var intensity: Int = 50

    private var bassEma = 0f
    private var previousBass = 0f
    private var lastBeatMs = 0L

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? by lazy {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)
                    ?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.VIBRATE) ==
            PackageManager.PERMISSION_GRANTED

    fun isSupported(): Boolean =
        hasPermission() && vibrator?.hasVibrator() == true

    fun reset() {
        bassEma = 0f
        previousBass = 0f
        lastBeatMs = 0L
    }

    /** Feed one FFT level frame (32 bars, 0f..1f). Main thread. */
    fun onLevels(levels: FloatArray) {
        if (levels.isEmpty() || intensity <= 0) return
        // Lowest bars cover roughly 40-120 Hz: the kick/bass region.
        val bassCount = minOf(6, levels.size)
        var sum = 0f
        for (i in 0 until bassCount) sum += levels[i]
        val bass = sum / bassCount

        val now = SystemClock.elapsedRealtime()
        val threshold = maxOf(0.45f, bassEma + 0.18f)
        val isOnset = bass > threshold && bass > previousBass + 0.08f
        bassEma += (bass - bassEma) * 0.03f
        previousBass = bass

        if (!isOnset || now - lastBeatMs < MIN_BEAT_INTERVAL_MS) return
        lastBeatMs = now
        pulse(bass)
    }

    @Suppress("DEPRECATION") // pre-API-26 vibrate(long) fallback below
    private fun pulse(bass: Float) {
        val device = vibrator ?: return
        if (!hasPermission()) return
        // Gentle tick, not a thud: half amplitude cap, short pulse.
        val strength = (intensity.coerceIn(0, 100) / 100f) *
            (0.3f + 0.7f * bass.coerceIn(0f, 1f)) * 0.5f
        val amplitude = (strength * 255f).toInt().coerceIn(1, 128)
        val durationMs = 15L + intensity.coerceIn(0, 100) / 10L
        runCatching {
            // VibrationEffect + hasAmplitudeControl are API 26;
            // minSdk is 24, so API 24-25 use the deprecated
            // duration-only vibrate (strength scales the duration,
            // there is no amplitude control to scale).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (device.hasAmplitudeControl()) {
                    VibrationEffect.createOneShot(durationMs, amplitude)
                } else {
                    VibrationEffect.createOneShot(
                        durationMs,
                        VibrationEffect.DEFAULT_AMPLITUDE,
                    )
                }
                device.vibrate(effect)
            } else {
                device.vibrate((10L + strength * 20L).toLong())
            }
        }
    }

    private companion object {
        /** 300ms floor: at most ~3 pulses/sec, no thud-thud blur. */
        const val MIN_BEAT_INTERVAL_MS = 300L
    }
}
