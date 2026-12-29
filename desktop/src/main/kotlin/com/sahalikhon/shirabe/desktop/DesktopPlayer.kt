package com.sahalikhon.shirabe.desktop

import javafx.application.Platform
import javafx.embed.swing.JFXPanel
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.util.Duration
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

/**
 * Local-file playback via JavaFX Media (MP3/AAC/WAV; FLAC/OGG support is
 * platform-dependent). Online YouTube streams are Opus/WebM and need the
 * mpv/vlcj backend planned for phase 2 — see DESKTOP_PLAN.md.
 */
class DesktopPlayer {
    private var player: MediaPlayer? = null
    private val ended = AtomicBoolean(false)

    init {
        // Start the JavaFX toolkit without showing a JavaFX window.
        SwingUtilities.invokeLater { JFXPanel() }
    }

    private fun fx(block: () -> Unit) {
        if (Platform.isFxApplicationThread()) block()
        else Platform.runLater(block)
    }

    fun play(file: File) = fx {
        player?.stop()
        player?.dispose()
        ended.set(false)
        val media = Media(file.toURI().toString())
        player = MediaPlayer(media).apply {
            setOnEndOfMedia { ended.set(true) }
            setOnError { ended.set(true) }
            play()
        }
    }

    fun toggle() = fx {
        val p = player ?: return@fx
        if (p.status == MediaPlayer.Status.PLAYING) p.pause() else p.play()
    }

    fun seek(seconds: Double) = fx { player?.seek(Duration.seconds(seconds)) }

    fun positionSec(): Double =
        try { player?.currentTime?.toSeconds() ?: 0.0 } catch (e: Exception) { 0.0 }

    fun durationSec(): Double =
        try {
            val d = player?.totalDuration?.toSeconds() ?: 0.0
            if (d.isNaN() || d.isInfinite()) 0.0 else d
        } catch (e: Exception) { 0.0 }

    fun isPlaying(): Boolean = player?.status == MediaPlayer.Status.PLAYING

    fun consumeEnded(): Boolean = ended.getAndSet(false)

    fun dispose() = fx {
        player?.stop()
        player?.dispose()
        player = null
    }
}
