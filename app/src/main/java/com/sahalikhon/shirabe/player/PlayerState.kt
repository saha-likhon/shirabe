package com.sahalikhon.shirabe.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide snapshot of what is playing right now.
 *
 * Written by [PlaybackService] (player listener), read by the home-screen
 * widget, the Quick Settings tile and any UI that only needs the headline
 * state without binding to the media session. Values are plain state, so
 * readers can just use `.value`; collectors get every change.
 */
object PlayerState {

    private val _title = MutableStateFlow<String?>(null)
    val title: StateFlow<String?> = _title.asStateFlow()

    private val _artist = MutableStateFlow<String?>(null)
    val artist: StateFlow<String?> = _artist.asStateFlow()

    private val _artworkUrl = MutableStateFlow<String?>(null)
    val artworkUrl: StateFlow<String?> = _artworkUrl.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    /** Song id (YouTube videoId) of the current item, or null when idle. */
    private val _isVideoMode = MutableStateFlow(false)
    val isVideoMode: StateFlow<Boolean> = _isVideoMode.asStateFlow()
    fun setVideoMode(v:Boolean){_isVideoMode.value=v}
    private val _songId = MutableStateFlow<String?>(null)
    val songId: StateFlow<String?> = _songId.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()
    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()
    fun setPosition(positionMs: Long, durationMs: Long) {
        _positionMs.value = positionMs.coerceAtLeast(0)
        _durationMs.value = durationMs.coerceAtLeast(0)
    }

    /** Replace the whole snapshot (track change, stop, ...). */
    fun update(
        title: String?,
        artist: String?,
        artworkUrl: String?,
        isPlaying: Boolean,
        songId: String?,
    ) {
        _title.value = title
        _artist.value = artist
        _artworkUrl.value = artworkUrl
        _isPlaying.value = isPlaying
        _songId.value = songId
    }

    /** FFT bar levels from the player's own PCM (see FftVisualizer). */
    val visualizerLevels: StateFlow<FloatArray> get() = VisualizerBus.levels

    /** Play/pause flip without touching the track fields. */
    fun setPlaying(isPlaying: Boolean) {
        _isPlaying.value = isPlaying
    }

    /** Back to idle (nothing loaded). */
    fun clear() {
        _isVideoMode.value=false
        update(title = null, artist = null, artworkUrl = null, isPlaying = false, songId = null)
    }
}
