package com.sahalikhon.shirabe.tile

import android.annotation.SuppressLint
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.player.PlaybackService
import com.sahalikhon.shirabe.player.PlayerState

/**
 * Quick Settings tile: shows the current track, tap toggles play/pause.
 *
 * The tap is forwarded to [PlaybackService] as a foreground-service start
 * (ACTION_TOGGLE); if nothing is loaded the service stops itself again.
 * Tile state is refreshed from [PlayerState] whenever the panel opens.
 */
// App-internal Media3 unstable API use; opt-in declared below, lint detector does not accept it.
@SuppressLint("UnsafeOptInUsageError")
@OptIn(androidx.media3.common.util.UnstableApi::class)
class ShirabeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        runCatching { PlaybackService.send(this, PlaybackService.ACTION_TOGGLE) }
        // Optimistic flip so the tile reacts instantly; the next
        // onStartListening re-reads the authoritative PlayerState.
        if (PlayerState.songId.value != null) {
            updateTile(playing = !PlayerState.isPlaying.value)
        } else {
            updateTile()
        }
    }

    private fun updateTile(playing: Boolean = PlayerState.isPlaying.value) {
        val tile = qsTile ?: return
        val title = PlayerState.title.value
        tile.label = if (title.isNullOrBlank()) "Shirabe" else title
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = PlayerState.artist.value ?: ""
        }
        tile.state = if (playing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        tile.contentDescription = tile.label
        tile.updateTile()
    }
}
