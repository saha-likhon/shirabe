package com.sahalikhon.shirabe.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.AppForeground
import com.sahalikhon.shirabe.data.CrashLog
import com.sahalikhon.shirabe.data.DirectStreams
import com.sahalikhon.shirabe.data.DohDns
import com.sahalikhon.shirabe.data.QueueStore
import com.sahalikhon.shirabe.data.SavedQueue
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.httpsOnlyUrl
import com.sahalikhon.shirabe.data.JioSaavn
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.SponsorBlock
import com.sahalikhon.shirabe.data.StatsSender
import com.sahalikhon.shirabe.data.db.PlayEventEntity
import com.sahalikhon.shirabe.data.db.ShirabeDb
import com.sahalikhon.shirabe.data.Similar
import com.sahalikhon.shirabe.data.innertube.InnerTube
import com.sahalikhon.shirabe.features.HeadphoneWatcher
import com.sahalikhon.shirabe.features.MusicHapticsEngine
import com.sahalikhon.shirabe.features.PersonalizedAutoplay
import com.sahalikhon.shirabe.features.ReplayGain
import com.sahalikhon.shirabe.features.SleepFade
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import com.sahalikhon.shirabe.data.db.SongEntity
import com.sahalikhon.shirabe.widget.ShirabeWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Background playback: ExoPlayer behind a MediaLibrarySession.
 *
 * - Media notification (id [NOTIFICATION_ID]) via Media3's default provider.
 * - Android Auto / media-browser tree: root -> Liked / Playlists /
 *   Recently played, backed by the Room sync queries.
 * - Widget and Quick Settings tile drive it through the ACTION_* intents.
 * - Player changes are mirrored into [PlayerState] and the widget.
 *
 * Items queued from the app already carry a playable URI.
 * Browsable-tree (Android Auto) items carry only the song id, so
 * [LibraryCallback.onAddMediaItems] resolves them here (downloaded
 * file first, else a fresh stream) before playback starts.
 */
@UnstableApi
class PlaybackService : MediaLibraryService() {

    private var mediaSession: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer

    // Supervisor + handler: no background job (restore, floating sync,
    // Auto browse) may ever crash the process with an uncaught error.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
            if (error !is CancellationException) {
                android.util.Log.w("ShirabeService", "background job failed", error)
            }
        },
    )

    /** Shared resolver for queue restore + Android Auto items. */
    private val innerTube: InnerTube by lazy {
        val settings = Settings(this)
        InnerTube(
            cookieProvider = {
                runCatching { settings.current().cookie }.getOrDefault("")
            },
            context = applicationContext,
            visitorDataLoad = {
                runCatching { settings.current().visitorData }.getOrDefault("")
            },
            visitorDataSave = { vd ->
                runCatching { settings.setVisitorData(vd) }
            },
        )
    }
    private val queueStore by lazy { QueueStore(this) }
    @Volatile private var restoring = false
    @Volatile private var pendingPlay = false
    @Volatile private var pendingIndexOffset = 0
    /** Suppress queue persistence while a restore is rebuilding it. */
    @Volatile private var suppressPersist = false
    @Volatile private var restoredOnce = false
    /** Bumped by any queue change that is not the restore itself;
     *  a restore holding an older token aborts instead of appending
     *  its songs into the user's new queue. */
    @Volatile private var queueGeneration = 0
    @Volatile private var restoreApplying = false
    private val persistSeq = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var lastPersistedSeq = 0L
    private val persistMutex = Mutex()
    // Service-side player-error recovery (works with the UI gone):
    // at most 3 retries per song per 5 minutes.
    private val errorAttempts = mutableMapOf<String, Pair<Int, Long>>()
    private val lastClientBySong = mutableMapOf<String, String>()
    @Volatile private var screenReceiverRegistered = false
    @Volatile private var lastLockLaunchMs = 0L
    @Volatile private var floatingRunning = false
    @Volatile private var floatingStopJob: Job? = null

    /**
     * Latest settings snapshot, collected from DataStore in onCreate.
     * The 500ms tick reads this, never DataStore. Defaults match the
     * Prefs defaults until the first emission lands.
     */
    @Volatile private var cachedPrefs = Settings.Prefs()
    /** Mirrors onIsPlayingChanged so the fast tick can skip its
     *  main-thread hop entirely while paused. */
    @Volatile private var playerPlaying = false
    // SponsorBlock segments for the current item (empty = none/unknown).
    @Volatile private var currentSegments: List<SponsorBlock.Segment> = emptyList()
    @Volatile private var currentSegmentVideoId: String? = null
    /** Start of the last segment we seeked out of (repeat-seek guard;
     *  also lets a user seek back into that segment and hear it). */
    @Volatile private var lastSkippedSegmentStart = -1.0
    /** Crossfade fade-in start (elapsedRealtime ms), 0 = not fading in. */
    @Volatile private var fadeInStartMs = 0L

    // ---- player features (group B) ----
    // player.volume is the product of independent factors so crossfade
    // and sleep fade never fight: normalization gain lives in
    // AudioEffects (PCM attenuation + LoudnessEnhancer), not here.
    @Volatile private var crossfadeFactor = 1f
    @Volatile private var sleepFactor = 1f
    /** Song the current normalization gain belongs to. */
    @Volatile private var normalizationSongId: String? = null
    private var sleepJob: kotlinx.coroutines.Job? = null
    /** When playback was paused by a headphone unplug (0 = not). */
    @Volatile private var pausedByUnplugAtMs = 0L
    /** Last playing->paused transition (noisy-pause race guard). */
    @Volatile private var lastPauseAtMs = 0L
    private var headphoneWatcher: HeadphoneWatcher? = null
    private var hapticsEngine: MusicHapticsEngine? = null
    private var hapticsJob: kotlinx.coroutines.Job? = null
    @Volatile private var hapticsSurfaceHeld = false
    @Volatile private var autoplayFilling = false
    /** Tail song id of the last autoplay batch (retrigger guard). */
    @Volatile private var autoplayTailId: String? = null

    // ---- play-event tracking (Your Stats + anonymous stats) ----
    // Current item being listened to; listened time only accumulates
    // while actually playing (fast tick). A checkpoint row is written
    // after a few seconds so process death loses little; the row is
    // finalized on track change / end. All DB writes are serialized
    // through statsMutex and are best-effort: stats must never break
    // playback.
    private val statsMutex = Mutex()
    private val statsSender by lazy { StatsSender(this) }
    @Volatile private var statsSongId: String? = null
    @Volatile private var statsTitle: String = ""
    @Volatile private var statsArtist: String = ""
    @Volatile private var statsStartedAtMs: Long = 0L
    @Volatile private var statsListenedMs: Long = 0L
    @Volatile private var statsLastTickMs: Long = 0L
    @Volatile private var statsEventRowId: Long = 0L
    @Volatile private var statsAllowedAtStart: Boolean = false
    /** Identity of the current stats event; checkpoint/finalize jobs
     *  capture it and write only if it is still current. */
    @Volatile private var statsEventToken: Long = 0L

    /**
     * Lock-screen player: when the screen turns on over the keyguard while music plays and
     * the user enabled it, show [LockScreenActivity] over the keyguard.
     * Direct startActivity from a foreground service; some OEMs block
     * background launches, hence runCatching (basic, device-untested).
     */
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_ON) return
            val km = context.getSystemService(android.app.KeyguardManager::class.java)
            if (km?.isKeyguardLocked != true) return
            if (!::player.isInitialized || !player.playWhenReady) return
            scope.launch {
                val prefs = runCatching { Settings(context).current() }.getOrNull()
                    ?: return@launch
                val now = System.currentTimeMillis()
                // Throttle: LockScreenActivity turns the screen on, so a
                // screen-off -> launch -> timeout -> screen-off cycle must
                // never relaunch in a tight loop.
                // Gate is the lock-screen toggle ONLY: the visualizer
                // switch must not silently disable the lock player.
                if (prefs.lockScreenPlayer &&
                    now - lastLockLaunchMs > 3_000
                ) {
                    lastLockLaunchMs = now
                    runCatching {
                        context.startActivity(
                            Intent(context, LockScreenActivity::class.java)
                                .addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                                ),
                        )
                    }
                }
            }
        }
    }

    private val volumeObserver = object :
        android.database.ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            updateVisualizerOutputScale()
        }
    }

    /** Visualizer bars follow ACTUAL audible output: system
     *  music volume (0 = flat/stop) x player volume factor. */
    private fun updateVisualizerOutputScale() {
        val am = getSystemService(AudioManager::class.java)
        val max = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
        val cur = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val system = if (max > 0) {
            Math.pow((cur.toFloat() / max).toDouble(), 0.7).toFloat()
        } else {
            0f
        }
        val playerFactor = if (::player.isInitialized) {
            player.volume
        } else {
            1f
        }
        VisualizerBus.outputScale =
            (system * playerFactor).coerceIn(0f, 1f)
        if (VisualizerBus.outputScale == 0f) VisualizerBus.clear()
    }

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        runCatching {
            contentResolver.registerContentObserver(
                AndroidSettings.System.CONTENT_URI, true, volumeObserver,
            )
        }
        updateVisualizerOutputScale()

        val fftProcessor = FftAudioProcessor()
        val soundProcessor = SoundAudioProcessor()
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(soundProcessor, fftProcessor))
                .build()
        }
        player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // DefaultLoadControl waits for 5s of buffer after a
            // rebuffer (every seek) before resuming: position held,
            // silence for 3-7s, online and downloaded alike. Audio
            // needs far less: start at 0.5s, resume after seek at 1s.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        /* minBufferMs = */ 15_000,
                        /* maxBufferMs = */ 50_000,
                        /* bufferForPlaybackMs = */ 500,
                        /* bufferForPlaybackAfterRebufferMs = */ 1_000,
                    )
                    .build(),
            )
            // Per-item User-Agent of the resolving InnerTube client.
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    DefaultDataSource.Factory(this, UaDataSource.Factory()),
                ),
            )
            .build()

        player.addListener(playerListener)

        mediaSession = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(
                android.app.PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, com.sahalikhon.shirabe.MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .build()
                .apply { setSmallIcon(R.drawable.ic_notification) },
        )

        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            runCatching { AudioEffects.attach(this, player.audioSessionId) }
        }
        registerScreenReceiverOnce()
        headphoneWatcher = HeadphoneWatcher(
            context = this,
            onUnplug = { onHeadphoneUnplug() },
            onPlug = { onHeadphonePlug() },
        ).also { it.register() }
        CarUsb.register(this) {
            // Car/USB routing changed: re-apply car EQ + USB exact.
            scope.launch {
                withContext(Dispatchers.Main) {
                    if (::player.isInitialized) {
                        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                            runCatching {
                                AudioEffects.attach(
                                    this@PlaybackService,
                                    player.audioSessionId,
                                )
                            }
                        }
                        applyUsbExact()
                    }
                }
            }
        }
        SoundEngine.applyPrefs(cachedPrefs)
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            runCatching { AudioEffects.attach(this, player.audioSessionId) }
        }
        applyUsbExact()
        restoreQueueIfNeeded()
        // Periodic position persistence while playing (process-death resume).
        scope.launch {
            while (isActive) {
                // Idle/paused: wake rarely (battery, 2026-12-30).
                delay(if (playerPlaying) 10_000 else 60_000)
                if (playerPlaying) runCatching { periodicTick() }
            }
        }
        // Cache prefs for the tick/transition paths (see cachedPrefs)
        // and apply player-feature toggles live when they change.
        scope.launch {
            runCatching {
                Settings(this@PlaybackService).prefs.collect { prefs ->
                    val previous = cachedPrefs
                    cachedPrefs = prefs
                    DohDns.provider = prefs.dohProvider
                    onPrefsChanged(previous, prefs)
                    syncAndroidVisualizer()
                }
            }
        }
        // Fast tick for SponsorBlock auto-skip + crossfade volume ramps.
        // The player is only touched on the main thread, and only while
        // playing.
        scope.launch {
            while (isActive) {
                delay(if (playerPlaying) 500 else 5_000)
                if (playerPlaying) {
                    runCatching { withContext(Dispatchers.Main) { fastTick() } }
                }
            }
        }
    }

    private suspend fun periodicTick() {
                val snapshot = withContext(Dispatchers.Main) {
                    if (::player.isInitialized && player.isPlaying &&
                        player.mediaItemCount > 0 &&
                        !suppressPersist && !restoring
                    ) {
                        player.currentMediaItemIndex to player.currentPosition
                    } else {
                        null
                    }
                }
                if (snapshot != null && !suppressPersist && !restoring) {
                    runCatching { queueStore.savePosition(snapshot.first, snapshot.second) }
                }
                withContext(Dispatchers.Main) {
                    if (::player.isInitialized) {
                        PlayerState.setPosition(
                            player.currentPosition,
                            if (player.duration > 0) player.duration else 0L,
                        )
                    }
                }
                syncFloatingVisualizer()
                syncFloatingMiniPlayer()
                checkpointStats()
                // Throttled inside (1h, toggle-aware); hourly while
                // the service lives, plus app start in the ViewModel.
                runCatching { statsSender.maybeSend() }
    }

    /**
     * 500ms tick while playing: SponsorBlock auto-skip + crossfade.
     * Main thread only (called via Dispatchers.Main).
     *
     * Crossfade is best-effort, honestly: one ExoPlayer cannot overlap
     * two items, so this is a fade-out/fade-in volume dip (volume
     * only — speed/pitch/EQ untouched), not a true crossfade. Volume
     * is restored to 1f on pause, user seek, stop, and whenever
     * crossfade is off, so it can never stay stuck low.
     */
    private fun fastTick() {
        if (!::player.isInitialized || !player.isPlaying) return
        accumulateStatsTick()
        val prefs = cachedPrefs
        // --- SponsorBlock auto-skip ---
        if (prefs.sponsorBlockEnabled && currentSegments.isNotEmpty() &&
            currentSegmentVideoId == player.currentMediaItem?.mediaId
        ) {
            val positionSec = player.currentPosition / 1000.0
            val durationSec = if (player.duration > 0) player.duration / 1000.0 else 0.0
            val segment = currentSegments.firstOrNull {
                positionSec >= it.startSec + 0.3 && positionSec <= it.endSec - 0.5
            }
            if (segment != null && segment.startSec != lastSkippedSegmentStart) {
                lastSkippedSegmentStart = segment.startSec
                if (durationSec > 0 && segment.endSec >= durationSec - 1.0) {
                    // Outro runs to the very end. Repeat-one must loop
                    // this song, never skip to the next one.
                    if (player.repeatMode == Player.REPEAT_MODE_ONE) {
                        player.seekTo(0L)
                    } else if (player.hasNextMediaItem()) {
                        player.seekToNextMediaItem()
                    }
                } else {
                    player.seekTo((segment.endSec * 1000).toLong() + 80)
                }
                return // position just jumped; crossfade math next tick
            }
        }
        // --- Crossfade (fade-out / fade-in volume dip) ---
        // Sets crossfadeFactor only; applyVolume() multiplies it with
        // the sleep-timer factor so the two fades compose.
        val crossfadeSec = prefs.crossfadeSec
        if (crossfadeSec <= 0) {
            fadeInStartMs = 0L
            crossfadeFactor = 1f
            applyVolume()
            return
        }
        val durationMs = player.duration
        val remainingSec = if (durationMs > 0) {
            (durationMs - player.currentPosition) / 1000.0
        } else {
            Double.MAX_VALUE
        }
        if (player.hasNextMediaItem() &&
            player.repeatMode != Player.REPEAT_MODE_ONE &&
            remainingSec > 0 && remainingSec <= crossfadeSec
        ) {
            // Fade-out wins over any fade-in still running (short song).
            fadeInStartMs = 0L
            crossfadeFactor =
                (remainingSec / crossfadeSec).toFloat().coerceIn(0.05f, 1f)
            applyVolume()
            return
        }
        val fadeInStart = fadeInStartMs
        if (fadeInStart > 0L) {
            val fraction = (SystemClock.elapsedRealtime() - fadeInStart) /
                (crossfadeSec * 1000.0)
            if (fraction >= 1.0) {
                fadeInStartMs = 0L
                crossfadeFactor = 1f
            } else {
                crossfadeFactor =
                    (0.05 + 0.95 * fraction).toFloat().coerceIn(0.05f, 1f)
            }
            applyVolume()
            return
        }
        // Not fading either way (e.g. the user seeked back out of the
        // outro): never leave the volume dipped.
        crossfadeFactor = 1f
        applyVolume()
    }

    /**
     * player.volume = crossfade x sleep-timer x night-listening
     * factors. Night volume is a fine 1%-step control (down to 1%,
     * well below the system volume steps). Main thread.
     */
    private fun applyVolume() {
        if (!::player.isInitialized) return
        val nightFactor = if (cachedPrefs.nightEnabled) {
            cachedPrefs.nightVolumePct / 100f
        } else {
            1f
        }
        val volume = (crossfadeFactor * sleepFactor * nightFactor)
            .coerceIn(0f, 1f)
        if (player.volume != volume) player.volume = volume
        updateVisualizerOutputScale()
    }

    /**
     * Cancel any crossfade dip (pause/seek/stop). The sleep-timer
     * factor is owned by the sleep job and is not reset here.
     */
    private fun resetVolume() {
        fadeInStartMs = 0L
        crossfadeFactor = 1f
        applyVolume()
    }

    /**
     * New item: fetch its SponsorBlock segments and, for auto-advance
     * or manual next/prev with crossfade on, start the fade-in dip.
     * Playlist loads (first tap, queue restore) and repeat-one loops
     * do not fade in. Main thread (player listener).
     */
    private fun onItemChanged(mediaItem: MediaItem?, reason: Int) {
        onStatsItemChanged(mediaItem, reason)
        lastSkippedSegmentStart = -1.0
        currentSegments = emptyList()
        val mediaId = mediaItem?.mediaId
        currentSegmentVideoId = mediaId
        if (cachedPrefs.crossfadeSec > 0 && player.playWhenReady &&
            (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        ) {
            fadeInStartMs = SystemClock.elapsedRealtime()
            crossfadeFactor = 0.05f
            applyVolume()
        } else {
            resetVolume()
        }
        updateNormalization(mediaItem)
        // Bit-perfect profile preference follows the track rate.
        if (cachedPrefs.usbExactOutput) applyUsbExact()
        maybeExtendQueueWithAutoplay()
        // SponsorBlock only knows YouTube ids; device songs are local:*.
        if (mediaId.isNullOrBlank() || mediaId.startsWith("local:") ||
            mediaId.length < 6 || !cachedPrefs.sponsorBlockEnabled
        ) {
            return
        }
        scope.launch {
            val segments = runCatching { SponsorBlock.segments(mediaId) }
                .getOrDefault(emptyList())
            // Ignore a slow fetch if the user already moved on.
            if (currentSegmentVideoId == mediaId) {
                currentSegments = segments
            }
        }
    }

    // -- player features (group B) --------------------------------------

    /**
     * Apply player-feature toggles live. Called from the prefs
     * collector (IO thread); player touches hop to Main.
     */
    private fun onPrefsChanged(
        previous: Settings.Prefs,
        prefs: Settings.Prefs,
    ) {
        // Sound lab: processor state, master bypass, car EQ,
        // night volume and USB exact output follow prefs live.
        SoundEngine.applyPrefs(prefs)
        // Speed/pitch live in the service too: widget/tile/BT
        // playback after process death has no ViewModel to apply
        // the saved values. Same rules as the ViewModel.
        scope.launch {
            withContext(Dispatchers.Main) {
                if (::player.isInitialized) {
                    val (speedFactor, pitchFactor) = when {
                        prefs.masterBypass || prefs.losslessMode ->
                            1f to 1f
                        prefs.soundMode == "SLOWED" -> 0.85f to 0.92f
                        prefs.soundMode == "SPED" -> 1.25f to 1.12f
                        else -> (prefs.playbackSpeed
                            .takeIf { it.isFinite() }
                            ?.coerceIn(0.25f, 2f) ?: 1f) to
                            Math.pow(
                                2.0,
                                prefs.pitchSemitones.coerceIn(-12, 12) / 12.0,
                            ).toFloat()
                    }
                    runCatching {
                        player.playbackParameters = PlaybackParameters(
                            speedFactor,
                            pitchFactor,
                        )
                    }
                }
            }
        }
        runCatching {
            AudioEffects.setBypass(prefs.masterBypass || prefs.losslessMode)
        }
        if (previous.carAutoEq != prefs.carAutoEq ||
            previous.carManual != prefs.carManual ||
            previous.carEqCurve != prefs.carEqCurve ||
            previous.masterBypass != prefs.masterBypass ||
            previous.losslessMode != prefs.losslessMode
        ) {
            scope.launch {
                withContext(Dispatchers.Main) {
                    if (::player.isInitialized &&
                        player.audioSessionId != C.AUDIO_SESSION_ID_UNSET
                    ) {
                        runCatching {
                            AudioEffects.attach(
                                this@PlaybackService,
                                player.audioSessionId,
                            )
                        }
                    }
                }
            }
        }
        if (previous.nightEnabled != prefs.nightEnabled ||
            previous.nightVolumePct != prefs.nightVolumePct
        ) {
            scope.launch {
                withContext(Dispatchers.Main) { applyVolume() }
            }
        }
        if (previous.usbExactOutput != prefs.usbExactOutput) {
            scope.launch {
                withContext(Dispatchers.Main) { applyUsbExact() }
            }
        }
        if (previous.pauseOnHeadphoneUnplug != prefs.pauseOnHeadphoneUnplug) {
            scope.launch {
                withContext(Dispatchers.Main) {
                    if (::player.isInitialized) {
                        runCatching {
                            player.setHandleAudioBecomingNoisy(
                                prefs.pauseOnHeadphoneUnplug,
                            )
                        }
                    }
                }
            }
        }
        if (previous.volumeNormalization != prefs.volumeNormalization ||
            previous.normalizationTargetDb != prefs.normalizationTargetDb
        ) {
            scope.launch {
                withContext(Dispatchers.Main) {
                    if (::player.isInitialized) {
                        updateNormalization(player.currentMediaItem)
                    }
                }
            }
        }
        if (previous.musicHaptics != prefs.musicHaptics ||
            previous.musicHapticsIntensity != prefs.musicHapticsIntensity
        ) {
            hapticsEngine?.intensity = prefs.musicHapticsIntensity
            syncMusicHaptics()
        }
        if (!previous.personalizedAutoplay && prefs.personalizedAutoplay) {
            scope.launch {
                withContext(Dispatchers.Main) {
                    maybeExtendQueueWithAutoplay()
                }
            }
        }
    }

    /**
     * Per-track normalization gain for [mediaItem]: metadata extras
     * first, then local-file tags (async), else the fallback target
     * gain. Applied through AudioEffects (PCM attenuation for
     * negative gain, LoudnessEnhancer for positive), independent of
     * the EQ master switch. Main thread.
     */
    private fun updateNormalization(mediaItem: MediaItem?) {
        val prefs = cachedPrefs
        val songId = mediaItem?.mediaId?.takeIf { it.isNotBlank() }
        normalizationSongId = songId
        if (!prefs.volumeNormalization || mediaItem == null || songId == null) {
            currentNormalizationDb = 0f
            runCatching { AudioEffects.setNormalizationDb(0f) }
            return
        }
        val targetDb = prefs.normalizationTargetDb
        val fromExtras = ReplayGain.gainForExtras(
            mediaItem.mediaMetadata.extras,
            targetDb,
        )
        if (fromExtras != null) {
            currentNormalizationDb = fromExtras.db
            runCatching { AudioEffects.setNormalizationDb(fromExtras.db) }
            return
        }
        // Fallback now (no loudness jump later if no tag is found),
        // then refine from local file tags if there are any.
        val fallback = ReplayGain.fallbackGain(targetDb)
        currentNormalizationDb = fallback.db
        runCatching { AudioEffects.setNormalizationDb(fallback.db) }
        val uri = mediaItem.localConfiguration?.uri ?: return
        if (uri.scheme != "content" && uri.scheme != "file") return
        scope.launch {
            val fromTag = ReplayGain.gainForLocalUri(
                this@PlaybackService,
                uri,
                targetDb,
            ) ?: return@launch
            // Ignore a slow tag read if the user already moved on or
            // the toggle went off meanwhile.
            if (normalizationSongId == songId &&
                cachedPrefs.volumeNormalization
            ) {
                currentNormalizationDb = fromTag.db
                runCatching { AudioEffects.setNormalizationDb(fromTag.db) }
            }
        }
    }

    /**
     * Service-owned sleep timer: survives the UI/ViewModel going
     * away (the old ViewModel timer did not). With sleepFadeOut on,
     * volume fades over the last 30s (or last half of a short
     * timer) before pausing; the factor composes with crossfade.
     * [minutes] <= 0 cancels. Main thread.
     */
    private fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        sleepJob = null
        sleepEndsAtElapsedMs = 0L
        sleepFactor = 1f
        applyVolume()
        if (minutes <= 0) return
        val totalMs = minutes * 60_000L
        val deadline = SystemClock.elapsedRealtime() + totalMs
        sleepEndsAtElapsedMs = deadline
        sleepJob = scope.launch {
            // The fade toggle is read on every tick, so turning it
            // on/off during the timer takes effect immediately
            // (off mid-fade restores full volume at once).
            while (true) {
                val remainingMs = deadline - SystemClock.elapsedRealtime()
                if (remainingMs <= 0L) break
                val fadeMs = SleepFade.fadeDurationMs(
                    totalMs,
                    cachedPrefs.sleepFadeOut,
                )
                val inFade = fadeMs > 0L && remainingMs <= fadeMs
                withContext(Dispatchers.Main) {
                    val factor = if (inFade) {
                        SleepFade.factor(remainingMs, fadeMs)
                    } else {
                        1f
                    }
                    if (factor != sleepFactor) {
                        sleepFactor = factor
                        applyVolume()
                    }
                }
                // Fine ticks inside the fade, coarse outside it.
                delay(
                    minOf(
                        if (inFade) 200L else 1_000L,
                        remainingMs,
                    ),
                )
            }
            withContext(Dispatchers.Main) {
                        sleepEndsAtElapsedMs = 0L
                if (::player.isInitialized && player.playWhenReady) {
                    player.pause()
                }
                // Restore full volume for the next play press; the
                // pause above already landed at (near) silence.
                sleepFactor = 1f
                applyVolume()
                persistQueue()
            }
        }
    }

    /** USB exact output for the current track. Main thread. */
    private fun applyUsbExact() {
        if (!::player.isInitialized) return
        val sampleRate = runCatching { player.audioFormat?.sampleRate }
            .getOrNull() ?: 0
        runCatching {
            CarUsb.applyUsbExact(
                this,
                player,
                cachedPrefs.usbExactOutput,
                sampleRate,
            )
        }
    }

    /** Output device lost: pause (if enabled) and remember it was us. */
    private fun onHeadphoneUnplug() {
        if (!::player.isInitialized) return
        if (!cachedPrefs.pauseOnHeadphoneUnplug) return
        val now = SystemClock.elapsedRealtime()
        if (player.playWhenReady) {
            pausedByUnplugAtMs = now
            runCatching { player.pause() }
        } else if (player.mediaItemCount > 0 &&
            now - lastPauseAtMs in 0..1_500L
        ) {
            // ExoPlayer's own noisy handling paused first; the pause
            // landing within 1.5s of this unplug was almost
            // certainly caused by it, so plug-resume may still apply.
            pausedByUnplugAtMs = now
        }
    }

    /**
     * Output device gained: resume only a pause we caused by an
     * unplug, only when the user opted in, and only within 10
     * minutes (plugging in hours later must not blast music).
     */
    private fun onHeadphonePlug() {
        if (!::player.isInitialized) return
        if (!cachedPrefs.resumeOnHeadphonePlug) return
        val pausedAt = pausedByUnplugAtMs
        if (pausedAt == 0L) return
        if (SystemClock.elapsedRealtime() - pausedAt > 10 * 60_000L) {
            pausedByUnplugAtMs = 0L
            return
        }
        if (!player.playWhenReady && player.mediaItemCount > 0) {
            pausedByUnplugAtMs = 0L
            runCatching { player.play() }
        }
    }

    /**
     * Personalized autoplay: when the queue is about to run out
     * (last item, or within two of the end outside shuffle), append
     * on-device suggestions (see PersonalizedAutoplay). Repeat modes
     * never trigger it; an ended queue resumes into the appended
     * batch. Main thread; resolution happens async.
     */
    private fun maybeExtendQueueWithAutoplay() {
        if (!::player.isInitialized || autoplayFilling) return
        val prefs = cachedPrefs
        if (!prefs.personalizedAutoplay) return
        if (player.repeatMode != Player.REPEAT_MODE_OFF) return
        if (player.mediaItemCount == 0) return
        val ended = player.playbackState == Player.STATE_ENDED
        val nearEnd = !player.hasNextMediaItem() ||
            (!player.shuffleModeEnabled &&
                player.mediaItemCount - 1 - player.currentMediaItemIndex <= 2)
        if (!ended && !nearEnd) return
        if (!ended && !player.playWhenReady) return
        val tailId = player.getMediaItemAt(player.mediaItemCount - 1).mediaId
        // One batch per tail: a failed/empty fill must not retrigger
        // on every transition; the next real tail re-arms it.
        if (!ended && tailId == autoplayTailId) return
        autoplayTailId = tailId
        autoplayFilling = true
        val queueIds = (0 until player.mediaItemCount)
            .map { player.getMediaItemAt(it).mediaId }
            .toSet()
        val current = player.currentMediaItem
        val currentSong = current?.let {
            Song(
                id = it.mediaId,
                title = it.mediaMetadata.title?.toString() ?: "",
                artist = it.mediaMetadata.artist?.toString() ?: "",
                durationSec = it.mediaMetadata.extras
                    ?.getInt("durationSec") ?: 0,
            )
        }
        scope.launch {
            try {
                // Similar is only consulted when the user configured
                // a Last.fm key; otherwise autoplay is purely local.
                val similarSongs = if (
                    currentSong != null && prefs.lastFmApiKey.isNotBlank()
                ) {
                    runCatching {
                        Similar.similar(currentSong, prefs.lastFmApiKey)
                            .take(5)
                            .mapNotNull { track ->
                                runCatching {
                                    innerTube.search(
                                        "${track.title} ${track.artist}",
                                    ).songs.firstOrNull()
                                }.getOrNull()
                            }
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val suggestions = PersonalizedAutoplay.suggestions(
                    context = this@PlaybackService,
                    excludeIds = queueIds,
                    limit = 10,
                    similarSongs = similarSongs,
                )
                var appended = 0
                var firstAppendedIndex = -1
                // Expected queue tail, advancing with each append so
                // a user queue replacement mid-fill still aborts us.
                var expectedTailId = tailId
                for (song in suggestions) {
                    val uri = resolveSongUri(song) ?: continue
                    val added = withContext(Dispatchers.Main) {
                        // Bail if the user replaced the queue or turned
                        // autoplay/repeat on while we were resolving.
                        if (!cachedPrefs.personalizedAutoplay ||
                            player.repeatMode != Player.REPEAT_MODE_OFF ||
                            player.mediaItemCount == 0 ||
                            player.getMediaItemAt(
                                player.mediaItemCount - 1,
                            ).mediaId != expectedTailId
                        ) {
                            false
                        } else {
                            val indexBeforeAdd = player.mediaItemCount
                            val success = runCatching {
                                player.addMediaItem(
                                    song.toPlayableMediaItem(uri),
                                )
                            }.isSuccess
                            if (success && firstAppendedIndex < 0) {
                                firstAppendedIndex = indexBeforeAdd
                            }
                            success
                        }
                    }
                    if (!added) break
                    expectedTailId = song.id
                    appended++
                }
                if (appended > 0) {
                    withContext(Dispatchers.Main) {
                        autoplayTailId =
                            player.getMediaItemAt(player.mediaItemCount - 1)
                                .mediaId
                        if (player.playbackState == Player.STATE_ENDED &&
                            player.playWhenReady
                        ) {
                            // Queue had run out: continue into the
                            // first appended track.
                            player.seekTo(
                                firstAppendedIndex.coerceAtLeast(0),
                                0L,
                            )
                            player.prepare()
                            player.play()
                        }
                        persistQueue()
                    }
                }
            } finally {
                autoplayFilling = false
            }
        }
    }

    /** Playable URI for [song]: local, download, stream, JioSaavn. */
    private suspend fun resolveSongUri(song: Song): String? {
        song.localContentUri()?.let { return it }
        if (song.isDirectStream) {
            return DirectStreams.streamUrl(song, Settings(this))
        }
        val dao = ShirabeDb.get(this).dao()
        val path = runCatching { dao.song(song.id)?.downloadPath }.getOrNull()
        if (!path.isNullOrBlank() && File(path).exists()) {
            return Uri.fromFile(File(path)).toString()
        }
        val info = runCatching {
            (innerTube.streamResult(song.id) as?
                com.sahalikhon.shirabe.data.innertube
                    .StreamResult.Success)?.info
        }.getOrNull()
        if (info != null && info.clientName.isNotBlank()) {
            lastClientBySong[song.id] = info.clientName
        }
        return info?.playbackUri() ?: jioSaavnFallback(song)
    }

    /**
     * Music haptics: run the beat engine while playing with the
     * toggle on. Holds a VisualizerBus surface so FFT analysis runs
     * even when no visualizer is on screen. No-op without the VIBRATE
     * manifest permission (see MusicHapticsEngine).
     */
    @Synchronized
    private fun syncMusicHaptics() {
        val prefs = cachedPrefs
        val want = prefs.musicHaptics && playerPlaying
        if (!want) {
            hapticsJob?.cancel()
            hapticsJob = null
            if (hapticsSurfaceHeld) {
                hapticsSurfaceHeld = false
                VisualizerBus.releaseSurface()
            }
            hapticsEngine?.reset()
            return
        }
        val engine = hapticsEngine ?: MusicHapticsEngine(this).also {
            hapticsEngine = it
        }
        engine.intensity = prefs.musicHapticsIntensity
        if (hapticsJob?.isActive == true) return
        if (!engine.isSupported()) return
        if (!hapticsSurfaceHeld) {
            hapticsSurfaceHeld = true
            VisualizerBus.acquireSurface()
        }
        engine.reset()
        hapticsJob = scope.launch {
            VisualizerBus.levels.collect { levels ->
                if (playerPlaying && cachedPrefs.musicHaptics) {
                    engine.onLevels(levels)
                }
            }
        }
    }

    /**
     * JioSaavn stream fallback when InnerTube cannot resolve a song
     * (queue restore + Android Auto). Null when disabled/unavailable.
     * Reads prefs fresh: at cold start the cached snapshot may still
     * be defaults while a restore is already resolving.
     */
    private suspend fun jioSaavnFallback(song: Song): String? {
        if (song.isLocal) return null
        val enabled = runCatching { Settings(this).current().jioSaavnFallback }
            .getOrDefault(cachedPrefs.jioSaavnFallback)
        if (!enabled) return null
        return runCatching { JioSaavn.streamUrl(song) }.getOrNull()
    }

    /**
     * After process death the player starts empty; rebuild the persisted
     * queue (downloaded file first, else fresh stream) paused at the saved
     * index/position so notification/widget/tile/BT play resumes.
     */
    private fun restoreQueueIfNeeded() {
        if (restoredOnce || restoring || player.mediaItemCount > 0) return
        restoring = true
        val generation = queueGeneration
        scope.launch {
            try {
                val saved = runCatching { queueStore.load() }.getOrNull()
                // ExoPlayer may only be touched on its application
                // (main) thread. Reading mediaItemCount here on IO
                // threw IllegalStateException ("accessed on the wrong
                // thread") and crashed app entry whenever a queue had
                // been persisted — i.e. after the user had played songs.
                val playerEmpty = withContext(Dispatchers.Main) {
                    !::player.isInitialized || player.mediaItemCount == 0
                }
                if (saved != null && saved.songs.isNotEmpty() && playerEmpty) {
                    val dao = ShirabeDb.get(this@PlaybackService).dao()
                    suspend fun resolve(song: Song): String? {
                        val path = runCatching { dao.song(song.id)?.downloadPath }
                            .getOrNull()
                        return song.localContentUri()
                            ?: if (song.isDirectStream) {
                                DirectStreams.streamUrl(
                                    song,
                                    Settings(this@PlaybackService),
                                )
                            } else if (!path.isNullOrBlank() && File(path).exists()) {
                                Uri.fromFile(File(path)).toString()
                            } else {
                                val info = runCatching {
                                    (innerTube.streamResult(song.id) as?
                                        com.sahalikhon.shirabe.data.innertube
                                            .StreamResult.Success)?.info
                                }.getOrNull()
                                if (info != null &&
                                    info.clientName.isNotBlank()
                                ) {
                                    lastClientBySong[song.id] = info.clientName
                                }
                                info?.playbackUri() ?: jioSaavnFallback(song)
                            }
                    }
                    // Resolve ONLY the start song first so widget/tile/BT
                    // play starts in seconds, not after the whole queue;
                    // the rest fills lazily behind it. Persistence is
                    // suppressed throughout, so a partial restore can
                    // never shrink the saved queue.
                    suppressPersist = true
                    val startIndex = (saved.index + pendingIndexOffset)
                        .coerceIn(0, saved.songs.lastIndex)
                    pendingIndexOffset = 0
                    var startSong: Song? = null
                    var startUri: String? = null
                    var startPos = -1
                    for (i in startIndex..saved.songs.lastIndex) {
                        val uri = resolve(saved.songs[i])
                        if (uri != null) {
                            startSong = saved.songs[i]
                            startUri = uri
                            startPos = i
                            break
                        }
                    }
                    if (startSong != null && startUri != null &&
                        generation == queueGeneration
                    ) {
                        val first = startSong
                        withContext(Dispatchers.Main) {
                            if (player.mediaItemCount == 0 &&
                                generation == queueGeneration
                            ) {
                                restoreApplying = true
                                try {
                                player.shuffleModeEnabled = saved.shuffle
                                player.repeatMode = saved.repeatMode
                                player.setMediaItem(
                                    first.toPlayableMediaItem(startUri),
                                    if (startPos == saved.index) {
                                        saved.positionMs
                                    } else {
                                        0L
                                    },
                                )
                                player.prepare()
                                if (pendingPlay) {
                                    pendingPlay = false
                                    player.play()
                                }
                                } finally {
                                    restoreApplying = false
                                }
                            }
                        }
                        for (song in saved.songs.drop(startPos + 1)) {
                            if (generation != queueGeneration) break
                            val uri = resolve(song) ?: continue
                            if (generation != queueGeneration) break
                            withContext(Dispatchers.Main) {
                                if (generation == queueGeneration) {
                                    restoreApplying = true
                                    try {
                                        player.addMediaItem(
                                            song.toPlayableMediaItem(uri),
                                        )
                                    } finally {
                                        restoreApplying = false
                                    }
                                }
                            }
                        }
                        for (song in saved.songs.take(startPos).asReversed()) {
                            if (generation != queueGeneration) break
                            val uri = resolve(song) ?: continue
                            if (generation != queueGeneration) break
                            withContext(Dispatchers.Main) {
                                if (generation == queueGeneration) {
                                    restoreApplying = true
                                    try {
                                        player.addMediaItem(
                                            0, song.toPlayableMediaItem(uri),
                                        )
                                    } finally {
                                        restoreApplying = false
                                    }
                                }
                            }
                        }
                    } else {
                        pendingPlay = false
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Restore is best-effort: a bad saved queue, dead
                // stream or DB error must never crash app entry.
                android.util.Log.w("ShirabeService", "queue restore failed", error)
                pendingPlay = false
            } finally {
                suppressPersist = false
                restoring = false
                restoredOnce = true
            }
        }
    }

    private fun Song.toPlayableMediaItem(uri: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setUri(uri)
            .apply {
                if (uri.contains("manifest/hls") || uri.contains(".m3u8")) {
                    setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
                }
            }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setArtworkUri(httpsOnlyUrl(artworkUrl)?.let { Uri.parse(it) })
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .apply { if (durationSec > 0) setDurationMs(durationSec * 1000L) }
                    .setExtras(
                        android.os.Bundle().apply {
                            localUri?.let { putString("localUri", it) }
                            if (durationSec > 0) putInt("durationSec", durationSec)
                        },
                    )
                    .build(),
            )
            .build()

    /** Snapshot the live queue into [QueueStore] (main-thread player read). */
    private fun persistQueue() {
        if (suppressPersist) return
        runCatching { persistQueueLocked() }
    }

    private fun persistQueueLocked() {
        if (!::player.isInitialized || player.mediaItemCount == 0) return
        val songs = (0 until minOf(player.mediaItemCount, 500)).mapNotNull { i ->
            val item = player.getMediaItemAt(i)
            if (item.mediaId.isBlank()) return@mapNotNull null
            val md = item.mediaMetadata
            Song(
                id = item.mediaId,
                title = md.title?.toString() ?: "Unknown",
                artist = md.artist?.toString() ?: "",
                album = md.albumTitle?.toString(),
                artworkUrl = md.artworkUri?.toString(),
                localUri = md.extras?.getString("localUri"),
                durationSec = md.extras?.getInt("durationSec") ?: 0,
            )
        }
        if (songs.isEmpty()) return
        val snapshot = SavedQueue(
            songs = songs,
            index = player.currentMediaItemIndex.coerceIn(0, songs.lastIndex),
            positionMs = player.currentPosition.coerceAtLeast(0),
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
        )
        val seq = persistSeq.incrementAndGet()
        scope.launch {
            // Single writer, latest wins: an older snapshot that was
            // queued behind a newer one is dropped, never written.
            persistMutex.withLock {
                if (seq > lastPersistedSeq) {
                    runCatching { queueStore.save(snapshot) }
                    lastPersistedSeq = seq
                }
            }
        }
    }


    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // Custom ACTION_* commands require our per-install token
        // (widget/tile/lock-screen intents carry it via intent()).
        // The service is exported for the media session, so without
        // this any app could drive playback by guessing the action.
        if (intent?.action in CUSTOM_ACTIONS &&
            intent?.getStringExtra(EXTRA_TOKEN) != serviceToken(this)
        ) {
            // May have been started as a foreground service: satisfy
            // the startForeground deadline, then stop.
            runCatching {
                val manager = getSystemService(
                    android.app.NotificationManager::class.java,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    manager?.createNotificationChannel(
                        android.app.NotificationChannel(
                            "playback", "Playback",
                            android.app.NotificationManager.IMPORTANCE_LOW,
                        ),
                    )
                }
                startForeground(
                    NOTIFICATION_ID,
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) android.app.Notification.Builder(this, "playback") else @Suppress("DEPRECATION") android.app.Notification.Builder(this))
                        .setContentTitle("Shirabe")
                        .setSmallIcon(R.drawable.ic_notification)
                        .build(),
                )
            }
            if (!playerPlaying) stopSelf(startId)
            return START_NOT_STICKY
        }
        // Widget/tile start us as a foreground service; Android kills
        // the process if startForeground() is not called within ~5s,
        // and queue restore (stream resolves) can take longer. Post a
        // placeholder now; Media3 replaces it once playback starts.
        if (intent?.action in listOf(
                ACTION_TOGGLE, ACTION_NEXT, ACTION_PREV, ACTION_SLEEP_TIMER,
            ) &&
            ::player.isInitialized && !player.isPlaying
        ) {
            runCatching {
                val manager = getSystemService(android.app.NotificationManager::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    manager?.createNotificationChannel(
                        android.app.NotificationChannel(
                            "playback",
                            "Playback",
                            android.app.NotificationManager.IMPORTANCE_LOW,
                        ),
                    )
                }
                val notification = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) android.app.Notification.Builder(this, "playback") else @Suppress("DEPRECATION") android.app.Notification.Builder(this))
                    .setContentTitle("Shirabe")
                    .setContentText("Preparing playback…")
                    .setSmallIcon(R.drawable.ic_notification)
                    .build()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
        }
        when (intent?.action) {
            ACTION_TOGGLE -> {
                if (player.mediaItemCount == 0) {
                    // Process was dead: restore persisted queue, then play.
                    pendingPlay = true
                    restoredOnce = false
                    CarUsb.register(this) {
            // Car/USB routing changed: re-apply car EQ + USB exact.
            scope.launch {
                withContext(Dispatchers.Main) {
                    if (::player.isInitialized) {
                        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                            runCatching {
                                AudioEffects.attach(
                                    this@PlaybackService,
                                    player.audioSessionId,
                                )
                            }
                        }
                        applyUsbExact()
                    }
                }
            }
        }
        SoundEngine.applyPrefs(cachedPrefs)
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            runCatching { AudioEffects.attach(this, player.audioSessionId) }
        }
        applyUsbExact()
        restoreQueueIfNeeded()
                    scope.launch {
                        delay(15_000)
                        val idle = withContext(Dispatchers.Main) {
                            !::player.isInitialized ||
                                (player.mediaItemCount == 0 && !player.isPlaying)
                        }
                        if (!restoring && idle) stopSelf()
                    }
                } else if (player.playWhenReady) {
                    // Explicit pause: never resurrect via plug-resume
                    // or a pending restore-play.
                    pausedByUnplugAtMs = 0L
                    pendingPlay = false
                    player.pause()
                    persistQueue()
                } else {
                    player.play()
                }
            }
            ACTION_NEXT -> {
                if (player.mediaItemCount == 0) {
                    pendingPlay = true
                    pendingIndexOffset = 1
                    restoredOnce = false
                    CarUsb.register(this) {
            // Car/USB routing changed: re-apply car EQ + USB exact.
            scope.launch {
                withContext(Dispatchers.Main) {
                    if (::player.isInitialized) {
                        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                            runCatching {
                                AudioEffects.attach(
                                    this@PlaybackService,
                                    player.audioSessionId,
                                )
                            }
                        }
                        applyUsbExact()
                    }
                }
            }
        }
        SoundEngine.applyPrefs(cachedPrefs)
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            runCatching { AudioEffects.attach(this, player.audioSessionId) }
        }
        applyUsbExact()
        restoreQueueIfNeeded()
                    scope.launch {
                        delay(20_000)
                        val idle = withContext(Dispatchers.Main) {
                            !::player.isInitialized ||
                                (player.mediaItemCount == 0 && !player.isPlaying)
                        }
                        if (!restoring && idle) stopSelf()
                    }
                } else {
                    player.seekToNext()
                }
            }
            ACTION_PREV -> {
                if (player.mediaItemCount == 0) {
                    pendingPlay = true
                    pendingIndexOffset = -1
                    restoredOnce = false
                    CarUsb.register(this) {
            // Car/USB routing changed: re-apply car EQ + USB exact.
            scope.launch {
                withContext(Dispatchers.Main) {
                    if (::player.isInitialized) {
                        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                            runCatching {
                                AudioEffects.attach(
                                    this@PlaybackService,
                                    player.audioSessionId,
                                )
                            }
                        }
                        applyUsbExact()
                    }
                }
            }
        }
        SoundEngine.applyPrefs(cachedPrefs)
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            runCatching { AudioEffects.attach(this, player.audioSessionId) }
        }
        applyUsbExact()
        restoreQueueIfNeeded()
                    scope.launch {
                        delay(20_000)
                        val idle = withContext(Dispatchers.Main) {
                            !::player.isInitialized ||
                                (player.mediaItemCount == 0 && !player.isPlaying)
                        }
                        if (!restoring && idle) stopSelf()
                    }
                } else {
                    player.seekToPrevious()
                }
            }
            ACTION_SEEK -> {
                val position = intent.getLongExtra(EXTRA_POSITION_MS, -1L)
                if (position >= 0 && player.mediaItemCount > 0) {
                    player.seekTo(position)
                    PlayerState.setPosition(
                        position,
                        if (player.duration > 0) player.duration else 0L,
                    )
                }
            }
            ACTION_SLEEP_TIMER -> {
                startSleepTimer(
                    intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0),
                )
            }
            ACTION_STOP -> {
                startSleepTimer(0)
                persistQueue()
                resetVolume()
                player.stop()
                PlayerState.clear()
                refreshWidget()
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Buffering (playWhenReady, not yet isPlaying) and an
        // in-flight restore must survive task removal.
        if (!::player.isInitialized ||
            (!player.playWhenReady && !restoring && !pendingPlay)
        ) {
            stopSelf()
        }
    }


    // -- play-event tracking helpers -----------------------------------

    private fun accumulateStatsTick() {
        if (statsSongId == null) return
        val now = SystemClock.elapsedRealtime()
        val last = statsLastTickMs
        statsLastTickMs = now
        if (last > 0L) {
            // Cap the delta: a stalled tick must not invent listening.
            statsListenedMs += (now - last).coerceIn(0L, 2_000L)
        }
    }

    private fun onStatsItemChanged(mediaItem: MediaItem?, reason: Int) {
        // Playlist rebuilds (queue restore/edit) are not new plays of
        // the same item; a repeat-one restart is.
        val newId = mediaItem?.mediaId?.takeIf { it.isNotBlank() }
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
            newId == statsSongId
        ) {
            return
        }
        finalizeStatsEvent()
        statsEventToken++
        statsSongId = newId
        statsTitle = mediaItem?.mediaMetadata?.title?.toString() ?: ""
        statsArtist = mediaItem?.mediaMetadata?.artist?.toString() ?: ""
        statsStartedAtMs = System.currentTimeMillis()
        statsListenedMs = 0L
        statsLastTickMs = 0L
        statsEventRowId = 0L
        statsAllowedAtStart = cachedPrefs.anonymousStats
    }

    /** Write/update the checkpoint row once real listening happened. */
    private fun checkpointStats() {
        val songId = statsSongId ?: return
        val listenedSec = (statsListenedMs / 1000L).toInt()
        if (listenedSec < 3) return
        val title = statsTitle
        val artist = statsArtist
        val startedAt = statsStartedAtMs
        val token = statsEventToken
        // Recorded while stats are off: mark never-send at birth, so
        // turning stats back on later cannot upload off-period plays.
        val neverSend = !(statsAllowedAtStart && cachedPrefs.anonymousStats)
        scope.launch {
            statsMutex.withLock {
                // Identity check: this job may run after a track
                // change; it must never write into the new event.
                if (token != statsEventToken) return@withLock
                runCatching {
                    val dao = ShirabeDb.get(this@PlaybackService).dao()
                    if (statsEventRowId == 0L) {
                        val rowId = dao.insertPlayEvent(
                            PlayEventEntity(
                                songId = songId,
                                title = title,
                                artist = artist,
                                startedAt = startedAt,
                                listenedSec = listenedSec,
                                sent = neverSend,
                            ),
                        )
                        if (token == statsEventToken) statsEventRowId = rowId
                    } else {
                        dao.updatePlayEventListened(statsEventRowId, listenedSec)
                    }
                }
            }
        }
    }

    private fun finalizeStatsEvent() {
        val songId = statsSongId ?: return
        val listenedSec = (statsListenedMs / 1000L).toInt()
        val rowId = statsEventRowId
        val title = statsTitle
        val artist = statsArtist
        val startedAt = statsStartedAtMs
        val neverSend = !(statsAllowedAtStart && cachedPrefs.anonymousStats)
        // Clear + invalidate identity first so a second call (end +
        // destroy) is a no-op and queued checkpoints cannot write.
        statsSongId = null
        statsEventRowId = 0L
        statsListenedMs = 0L
        statsLastTickMs = 0L
        statsEventToken++
        if (listenedSec < 3 && rowId == 0L) return // skipped instantly
        scope.launch {
            finalizeStatsSuspend(
                songId, title, artist, startedAt, listenedSec, rowId,
                neverSend,
            )
            // A finished song is a good moment to flush the queue
            // (throttled + toggle-aware inside).
            runCatching { statsSender.maybeSend(force = true) }
        }
    }

    private suspend fun finalizeStatsSuspend(
        songId: String,
        title: String,
        artist: String,
        startedAt: Long,
        listenedSec: Int,
        rowId: Long,
        neverSend: Boolean,
    ) {
        statsMutex.withLock {
            runCatching {
                val dao = ShirabeDb.get(this@PlaybackService).dao()
                if (rowId != 0L) {
                    dao.finalizePlayEvent(rowId, listenedSec)
                    if (neverSend) {
                        // Checkpoint was born while stats were on but
                        // the toggle went off mid-song: purge covers
                        // queued rows; this row is finalized now, so
                        // mark it never-send explicitly via purge of
                        // just-finalized unsent rows when off.
                        dao.purgeUnsentPlayEvents()
                    }
                } else {
                    dao.insertPlayEvent(
                        PlayEventEntity(
                            songId = songId,
                            title = title,
                            artist = artist,
                            startedAt = startedAt,
                            listenedSec = listenedSec,
                            finalized = true,
                            sent = neverSend,
                        ),
                    )
                }
            }
        }
    }

    /** Synchronous flush for onDestroy, before the scope is cancelled. */
    private fun flushStatsOnDestroy() {
        val songId = statsSongId ?: return
        val listenedSec = (statsListenedMs / 1000L).toInt()
        val rowId = statsEventRowId
        if (listenedSec < 3 && rowId == 0L) return
        val title = statsTitle
        val artist = statsArtist
        val startedAt = statsStartedAtMs
        val neverSend = !(statsAllowedAtStart && cachedPrefs.anonymousStats)
        statsSongId = null
        statsEventToken++
        runCatching {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                kotlinx.coroutines.withTimeoutOrNull(2_000) {
                    finalizeStatsSuspend(
                        songId, title, artist, startedAt, listenedSec,
                        rowId, neverSend,
                    )
                }
            }
        }
    }

    private fun registerScreenReceiverOnce() {
        if (screenReceiverRegistered) return
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_ON),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenReceiverRegistered = true
        }
    }

    override fun onDestroy() {
        runCatching {
            contentResolver.unregisterContentObserver(volumeObserver)
        }
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            screenReceiverRegistered = false
        }
        runCatching { headphoneWatcher?.unregister() }
        headphoneWatcher = null
        sleepJob?.cancel()
        sleepJob = null
        sleepEndsAtElapsedMs = 0L
        hapticsJob?.cancel()
        hapticsJob = null
        if (hapticsSurfaceHeld) {
            hapticsSurfaceHeld = false
            VisualizerBus.releaseSurface()
        }
        runCatching { stopService(Intent(this, FloatingVisualizerService::class.java)) }
        // Flush BEFORE cancelling the scope, or the finalize job is
        // cancelled with it and the last play is lost.
        flushStatsOnDestroy()
        scope.cancel()
        runCatching { AndroidVisualizerEngine.release() }
        runCatching { AudioEffects.release() }
        mediaSession?.run {
            runCatching { player.release() }
            runCatching { release() }
        }
        mediaSession = null
        PlayerState.clear()
        refreshWidget()
        super.onDestroy()
    }

    // -- player -> PlayerState / widget / effects --------------------------

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playerPlaying = isPlaying
            if (isPlaying) {
                player.currentMediaItem?.mediaId?.let {
                    errorAttempts.remove(it)
                }
            }
            if (!isPlaying) resetVolume()
            if (isPlaying) {
                // Any play press supersedes an unplug pause.
                pausedByUnplugAtMs = 0L
            } else {
                lastPauseAtMs = SystemClock.elapsedRealtime()
            }
            PlayerState.setPlaying(
                player.playWhenReady &&
                    player.playbackState != Player.STATE_ENDED,
            )
            refreshWidget()
            syncFloatingVisualizer()
            syncAndroidVisualizer()
            syncFloatingMiniPlayer()
            syncMusicHaptics()
            if (!isPlaying) persistQueue()
        }

        override fun onPlayWhenReadyChanged(
            playWhenReady: Boolean,
            reason: Int,
        ) {
            PlayerState.setPlaying(
                playWhenReady &&
                    player.playbackState != Player.STATE_ENDED,
            )
            refreshWidget()
            syncFloatingVisualizer()
            syncAndroidVisualizer()
            syncFloatingMiniPlayer()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            PlayerState.setPlaying(
                player.playWhenReady &&
                    playbackState != Player.STATE_ENDED,
            )
            if (playbackState == Player.STATE_ENDED) {
                finalizeStatsEvent()
                maybeExtendQueueWithAutoplay()
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            // Any queue change not made by the restore itself aborts
            // an in-flight restore (generation token check there).
            if (!restoreApplying) queueGeneration++
            persistQueue()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            persistQueue()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            persistQueue()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            // User seek within the item: cancel any crossfade dip.
            // (Item changes are handled in onMediaItemTransition; our
            // own SponsorBlock seek also lands here and harmlessly
            // re-asserts full volume before the next tick.)
            if (reason == Player.DISCONTINUITY_REASON_SEEK &&
                oldPosition.mediaItemIndex == newPosition.mediaItemIndex
            ) {
                resetVolume()
            }
            persistQueue()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val metadata = mediaItem?.mediaMetadata
            PlayerState.update(
                title = metadata?.title?.toString(),
                artist = metadata?.artist?.toString(),
                artworkUrl = metadata?.artworkUri?.toString(),
                isPlaying = player.playWhenReady,
                songId = mediaItem?.mediaId?.takeIf { it.isNotEmpty() },
            )
            refreshWidget()
            persistQueue()
            onItemChanged(mediaItem, reason)
        }

        override fun onPlayerError(
            error: androidx.media3.common.PlaybackException,
        ) {
            recoverFromPlayerError(error)
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                runCatching { AudioEffects.attach(this@PlaybackService, audioSessionId) }
            }
            syncAndroidVisualizer()
        }
    }

    /**
     * Service-side source-error recovery: re-resolve the current song
     * through a different client and swap the item in place. Lives
     * here (not only in the ViewModel) so playback recovers with the
     * UI gone. Time-based cap: 3 retries per song per 5 minutes, and
     * a paused player (playWhenReady=false) is never force-played.
     */
    private fun recoverFromPlayerError(
        error: androidx.media3.common.PlaybackException,
    ) {
        if (!::player.isInitialized) return
        val item = player.currentMediaItem ?: return
        val songId = item.mediaId
        if (songId.isBlank() || songId.startsWith("local:")) return
        val now = SystemClock.elapsedRealtime()
        val (count, firstMs) = errorAttempts[songId] ?: (0 to now)
        val inWindow = now - firstMs < 5 * 60_000L
        val attempts = if (inWindow) count + 1 else 1
        errorAttempts[songId] = attempts to if (inWindow) firstMs else now
        if (attempts > 3) {
            android.util.Log.w(
                "ShirabeService",
                "player error recovery cap reached for $songId",
                error,
            )
            return
        }
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        val wasPlayWhenReady = player.playWhenReady
        val md = item.mediaMetadata
        val song = Song(
            id = songId,
            title = md.title?.toString() ?: "",
            artist = md.artist?.toString() ?: "",
            album = md.albumTitle?.toString(),
            artworkUrl = md.artworkUri?.toString(),
            durationSec = md.extras?.getInt("durationSec") ?: 0,
        )
        scope.launch {
            innerTube.invalidateStream(songId)
            val exclude = setOfNotNull(lastClientBySong[songId])
            val info = runCatching {
                (innerTube.streamResult(
                    songId,
                    excludeClients = exclude,
                    forceFresh = true,
                ) as? com.sahalikhon.shirabe.data.innertube
                    .StreamResult.Success)?.info
            }.getOrNull()
            if (info != null && info.clientName.isNotBlank()) {
                lastClientBySong[songId] = info.clientName
            }
            val uri = if (song.isDirectStream) {
                DirectStreams.streamUrl(
                    song, Settings(this@PlaybackService),
                )
            } else {
                info?.playbackUri() ?: jioSaavnFallback(song)
            } ?: return@launch
            withContext(Dispatchers.Main) {
                // Only if the user has not moved to another song.
                if (player.currentMediaItem?.mediaId != songId) {
                    return@withContext
                }
                runCatching {
                    player.replaceMediaItem(
                        index, song.toPlayableMediaItem(uri),
                    )
                    player.seekTo(index, position)
                    player.prepare()
                    if (wasPlayWhenReady && player.playWhenReady) {
                        player.play()
                    }
                }
            }
        }
    }

    /**
     * Floating visualizer overlay: runs while playing, the master
     * visualizer switch and the floating toggle are on, and the user
     * has granted draw-over-apps. Checked on play/pause and every 5s.
     * On pause the service is NOT stopped at once: it stays up just
     * long enough for its ~320 ms bar fade-out to run (stopping it
     * immediately made the fade unreachable and the bars vanished
     * abruptly), then stops if still paused.
     */
    /**
     * Shared visualizer engine: Android Visualizer on the exact
     * ExoPlayer audio session when RECORD_AUDIO is granted, PCM
     * tap fallback otherwise. Capture stops on pause / master
     * off / no visible surface (engine enforces all gates).
     */
    private fun syncAndroidVisualizer() {
        val session = if (::player.isInitialized &&
            player.audioSessionId != C.AUDIO_SESSION_ID_UNSET
        ) {
            player.audioSessionId
        } else {
            0
        }
        val playingNow = ::player.isInitialized && player.isPlaying
        runCatching {
            AndroidVisualizerEngine.update(
                this, session, playingNow, cachedPrefs.visualizerEnabled,
            )
        }
    }

    private fun syncFloatingVisualizer() {
        scope.launch {
            val prefs = runCatching { Settings(this@PlaybackService).current() }.getOrNull()
            // Player state read on the main thread only (see restore).
            val playing = withContext(Dispatchers.Main) {
                ::player.isInitialized && player.playWhenReady
            }
            val enabled = prefs != null && prefs.visualizerEnabled &&
                prefs.floatingVisualizer &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    AndroidSettings.canDrawOverlays(this@PlaybackService))
            if (enabled && playing) {
                floatingStopJob?.cancel()
                floatingStopJob = null
                if (!floatingRunning) {
                    floatingRunning = true
                    runCatching {
                        startService(Intent(this@PlaybackService, FloatingVisualizerService::class.java))
                    }.onFailure { floatingRunning = false }
                }
            } else if (enabled && floatingRunning) {
                // Paused but still enabled: let the fade finish,
                // then stop. A resume cancels this job above.
                if (floatingStopJob?.isActive != true) {
                    floatingStopJob = scope.launch {
                        delay(600)
                        val stillPlaying = withContext(Dispatchers.Main) {
                            ::player.isInitialized && player.playWhenReady
                        }
                        if (!stillPlaying && floatingRunning) {
                            floatingRunning = false
                            runCatching {
                                stopService(Intent(this@PlaybackService, FloatingVisualizerService::class.java))
                            }
                        }
                    }
                }
            } else if (!enabled && floatingRunning) {
                floatingStopJob?.cancel()
                floatingStopJob = null
                floatingRunning = false
                runCatching {
                    stopService(Intent(this@PlaybackService, FloatingVisualizerService::class.java))
                }
            }
        }
    }

    /**
     * Floating mini player overlay: (re)start it while playing when
     * the toggle is on and overlay permission is granted. The
     * service itself hides/stops when the toggle turns off, the
     * permission is revoked, or nothing is loaded; pausing keeps
     * the card so playback can be resumed from it.
     */
    private fun syncFloatingMiniPlayer() {
        scope.launch {
            val prefs = runCatching {
                Settings(this@PlaybackService).current()
            }.getOrNull() ?: return@launch
            if (prefs.floatingMiniPlayer && PlayerState.isVideoMode.value &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    AndroidSettings.canDrawOverlays(this@PlaybackService))
            ) {
                FloatingMiniPlayerService.start(this@PlaybackService)
            }
        }
    }

    private fun refreshWidget() {
        runCatching { ShirabeWidgetProvider.updateAll(this) }
    }

    // -- Android Auto / media browser tree ---------------------------------

    // Player.Commands.Builder is Media3 @UnstableApi; used only to
    // grant seek commands to the system notification/lock screen.
    @SuppressLint("UnsafeOptInUsageError")
    @OptIn(UnstableApi::class)
    private inner class LibraryCallback : MediaLibrarySession.Callback {

        /**
         * Controller allowlist: our own app, the system UI / media
         * button host, Android Auto and Bluetooth. Any other app
         * gets a connection with no commands, so it cannot drive
         * playback or browse the library through the exported
         * session service.
         */
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val pkg = controller.packageName
            val allowed = pkg == packageName ||
                pkg == "android" ||
                pkg == "com.android.systemui" ||
                pkg == "com.android.bluetooth" ||
                pkg == "com.google.android.projection.gearhead" ||
                pkg == "com.google.android.gms" ||
                pkg.startsWith("com.google.android.apps.auto")
            return if (allowed) {
                // Explicitly grant seek so the system media
                // notification / lock screen shows a draggable
                // seek bar (position + duration come from the
                // player; metadata duration is set per item).
                MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailablePlayerCommands(
                        Player.Commands.Builder()
                            .addAllCommands()
                            .build(),
                    )
                    .build()
            } else {
                MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(
                        androidx.media3.session.SessionCommands.EMPTY,
                    )
                    .setAvailablePlayerCommands(Player.Commands.EMPTY)
                    .build()
            }
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = browsableItem(
                id = ROOT_ID,
                title = "Shirabe",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            )
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            // Room sync queries must not run on the main thread; answer async.
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            scope.launch {
                val result: LibraryResult<ImmutableList<MediaItem>> = runCatching {
                    val dao = ShirabeDb.get(this@PlaybackService).dao()
                    val children: List<MediaItem> = when {
                        parentId == ROOT_ID -> listOf(
                            browsableItem(LIKED_ID, "Liked", MediaMetadata.MEDIA_TYPE_PLAYLIST),
                            browsableItem(
                                PLAYLISTS_ID, "Playlists",
                                MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                            ),
                            browsableItem(
                                RECENT_ID, "Recently played",
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                        )
                        parentId == LIKED_ID -> dao.likedSync().map { it.toMediaItem() }
                        parentId == RECENT_ID -> dao.historySync().map { it.toMediaItem() }
                        parentId == PLAYLISTS_ID -> dao.playlistsSync().map { playlist ->
                            browsableItem(
                                id = PLAYLIST_PREFIX + playlist.id,
                                title = playlist.name,
                                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            )
                        }
                        parentId.startsWith(PLAYLIST_PREFIX) -> {
                            val playlistId = parentId.removePrefix(PLAYLIST_PREFIX).toLongOrNull()
                            if (playlistId == null) {
                                emptyList()
                            } else {
                                dao.playlistSongsSync(playlistId).map { it.toMediaItem() }
                            }
                        }
                        else -> return@runCatching LibraryResult
                            .ofError<ImmutableList<MediaItem>>(
                                SessionError.ERROR_BAD_VALUE,
                            )
                    }
                    LibraryResult.ofItemList(ImmutableList.copyOf(children), params)
                }.getOrElse {
                    LibraryResult.ofError<ImmutableList<MediaItem>>(
                        SessionError.ERROR_UNKNOWN,
                    )
                }
                future.set(result)
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            // App-queued items already carry a URI. Android Auto items
            // carry only the song id: resolve each one (downloaded file
            // first, else stream) or Auto playback can never start.
            if (mediaItems.all { it.localConfiguration?.uri != null }) {
                return Futures.immediateFuture(mediaItems)
            }
            val future = SettableFuture.create<MutableList<MediaItem>>()
            scope.launch {
                val dao = ShirabeDb.get(this@PlaybackService).dao()
                val resolved = mutableListOf<MediaItem>()
                for (item in mediaItems) {
                    if (item.localConfiguration?.uri != null) {
                        resolved.add(item)
                        continue
                    }
                    val path = runCatching { dao.song(item.mediaId)?.downloadPath }
                        .getOrNull()
                    // Device songs in Liked/History carry local: ids;
                    // rebuild their content URI instead of asking
                    // InnerTube for a video called "local:...".
                    val localId = item.mediaId.removePrefix("local:")
                        .toLongOrNull()
                        ?.takeIf { item.mediaId.startsWith("local:") }
                    val uri = when {
                        localId != null ->
                            "content://media/external/audio/media/$localId"
                        !path.isNullOrBlank() && File(path).exists() ->
                            Uri.fromFile(File(path)).toString()
                        else -> runCatching {
                            innerTube.stream(item.mediaId)?.playbackUri()
                        }.getOrNull() ?: jioSaavnFallback(
                            // Auto items carry only the id + metadata.
                            Song(
                                id = item.mediaId,
                                title = item.mediaMetadata.title?.toString() ?: "",
                                artist = item.mediaMetadata.artist?.toString() ?: "",
                                durationSec = ((item.mediaMetadata.durationMs ?: 0L) / 1000)
                                    .toInt(),
                            ),
                        )
                    }
                    if (uri != null) {
                        resolved.add(
                            item.buildUpon()
                                .setUri(uri)
                                .apply {
                                    if (uri.contains("manifest/hls") ||
                                        uri.contains(".m3u8")
                                    ) {
                                        setMimeType(
                                            androidx.media3.common.MimeTypes
                                                .APPLICATION_M3U8,
                                        )
                                    }
                                }
                                .build(),
                        )
                    }
                }
                future.set(resolved)
            }
            return future
        }
    }

    private fun browsableItem(id: String, title: String, mediaType: Int): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun SongEntity.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(httpsOnlyUrl(artworkUrl)?.let { Uri.parse(it) })
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .apply {
                if (durationSec > 0) setDurationMs(durationSec * 1000L)
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metadata)
            .build()
    }

    companion object {
        const val ACTION_TOGGLE = "com.sahalikhon.shirabe.TOGGLE"
        const val ACTION_NEXT = "com.sahalikhon.shirabe.NEXT"
        const val ACTION_PREV = "com.sahalikhon.shirabe.PREV"
        const val ACTION_STOP = "com.sahalikhon.shirabe.STOP"
        const val ACTION_SEEK = "com.sahalikhon.shirabe.SEEK"
        const val EXTRA_POSITION_MS = "positionMs"
        /** Set/cancel the service sleep timer (EXTRA_SLEEP_MINUTES). */
        const val ACTION_SLEEP_TIMER = "com.sahalikhon.shirabe.SLEEP_TIMER"
        const val EXTRA_SLEEP_MINUTES = "sleepMinutes"

        /**
         * Sleep timer deadline (elapsedRealtime ms, 0 = off), for UI
         * countdown display. The timer itself lives in the service.
         */
        @Volatile var sleepEndsAtElapsedMs: Long = 0L
            private set

        /** Normalization gain applied to the current track, dB. */
        @Volatile var currentNormalizationDb: Float = 0f
            private set

        /** Milliseconds left on the sleep timer (0 = off/expired). */
        fun sleepRemainingMs(): Long {
            val endsAt = sleepEndsAtElapsedMs
            if (endsAt <= 0L) return 0L
            return (endsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }

        const val NOTIFICATION_ID = 1001

        private const val ROOT_ID = "root"
        private const val LIKED_ID = "liked"
        private const val PLAYLISTS_ID = "playlists"
        private const val RECENT_ID = "recent"
        private const val PLAYLIST_PREFIX = "playlist:"

        private const val EXTRA_TOKEN = "shirabe_service_token"
        private val CUSTOM_ACTIONS = setOf(
            ACTION_TOGGLE, ACTION_NEXT, ACTION_PREV, ACTION_STOP, ACTION_SEEK,
            ACTION_SLEEP_TIMER,
        )

        /** Per-install random token for custom service commands. */
        fun serviceToken(context: Context): String {
            val prefs = context.getSharedPreferences(
                "service_token", Context.MODE_PRIVATE,
            )
            var token = prefs.getString("token", null)
            if (token.isNullOrBlank()) {
                token = java.util.UUID.randomUUID().toString()
                prefs.edit().putString("token", token).apply()
            }
            return token
        }

        fun intent(context: Context, action: String): Intent =
            Intent(context, PlaybackService::class.java)
                .setAction(action)
                .putExtra(EXTRA_TOKEN, serviceToken(context))

        fun sleepTimerIntent(context: Context, minutes: Int): Intent =
            intent(context, ACTION_SLEEP_TIMER)
                .putExtra(EXTRA_SLEEP_MINUTES, minutes)

        /** Set (minutes > 0) or cancel (0) the service sleep timer. */
        fun sendSleepTimer(context: Context, minutes: Int) {
            ContextCompat.startForegroundService(
                context,
                sleepTimerIntent(context, minutes),
            )
        }

        fun toggleIntent(context: Context): Intent = intent(context, ACTION_TOGGLE)
        fun nextIntent(context: Context): Intent = intent(context, ACTION_NEXT)
        fun prevIntent(context: Context): Intent = intent(context, ACTION_PREV)
        fun stopIntent(context: Context): Intent = intent(context, ACTION_STOP)

        /** Send one of the ACTION_* commands, starting the service if needed. */
        fun send(context: Context, action: String) {
            ContextCompat.startForegroundService(context, intent(context, action))
        }
    }
}
