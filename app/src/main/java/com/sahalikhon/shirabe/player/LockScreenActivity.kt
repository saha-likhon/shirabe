package com.sahalikhon.shirabe.player

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.AppForeground
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.ui.screens.BottomVisualizer
import com.sahalikhon.shirabe.ui.theme.ShirabeTheme
import kotlinx.coroutines.delay

/**
 * Lock-screen player: artwork, title/artist, seek bar, transport controls
 * and the bottom visualizer over the keyguard while music plays.
 * Reads [PlayerState] flows; controls go back to [PlaybackService] as
 * ACTION_* intents. Finishes by itself once nothing is loaded any more.
 */
// App-internal Media3 unstable API use; opt-in declared below, lint detector does not accept it.
@SuppressLint("UnsafeOptInUsageError")
@OptIn(androidx.media3.common.util.UnstableApi::class)
class LockScreenActivity : ComponentActivity() {

    // If the user turns the screen off again, close instead of fighting
    // the keyguard (prevents screen-off -> relaunch loops).
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) finish()
        }
    }
    private var receiverRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD,
            )
        }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }

        setContent {
            val prefs by remember { Settings(applicationContext).prefs }
                .collectAsState(initial = Settings.Prefs())
            ShirabeTheme(prefs) {
                LockScreenPlayer(
                    prefs = prefs,
                    onCommand = { action -> sendCommand(action) },
                    onSeek = { positionMs -> sendSeek(positionMs) },
                    onIdle = { finish() },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Own visualizer strip shows here; hide the floating
        // overlay so the lock screen never shows both.
        AppForeground.lockScreenVisible = true
    }

    override fun onStop() {
        AppForeground.lockScreenVisible = false
        super.onStop()
    }

    override fun onDestroy() {
        AppForeground.lockScreenVisible = false
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    private fun sendCommand(action: String) {
        val intent = PlaybackService.intent(this, action)
        // Service is already foreground while playing; startService is the
        // plain route, foreground-start is the fallback if it is not.
        runCatching { startService(intent) }
            .onFailure { runCatching { ContextCompat.startForegroundService(this, intent) } }
    }

    private fun sendSeek(positionMs: Long) {
        // Literal action (no PlaybackService.ACTION_SEEK constant yet):
        // the service side must handle "com.sahalikhon.shirabe.SEEK" with
        // a Long extra named "positionMs".
        val intent = PlaybackService.intent(this, ACTION_SEEK)
            .putExtra(EXTRA_POSITION_MS, positionMs)
        runCatching { startService(intent) }
            .onFailure { runCatching { ContextCompat.startForegroundService(this, intent) } }
    }

    companion object {
        const val ACTION_SEEK = "com.sahalikhon.shirabe.SEEK"
        const val EXTRA_POSITION_MS = "positionMs"
    }
}

// App-internal Media3 unstable API use; opt-in declared below, lint detector does not accept it.
@SuppressLint("UnsafeOptInUsageError")
@OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun LockScreenPlayer(
    prefs: Settings.Prefs,
    onCommand: (String) -> Unit,
    onSeek: (Long) -> Unit,
    onIdle: () -> Unit,
) {
    val title by PlayerState.title.collectAsState()
    val artist by PlayerState.artist.collectAsState()
    val artworkUrl by PlayerState.artworkUrl.collectAsState()
    val isPlaying by PlayerState.isPlaying.collectAsState()
    val songId by PlayerState.songId.collectAsState()
    val positionMs by PlayerState.positionMs.collectAsState()
    val durationMs by PlayerState.durationMs.collectAsState()

    // Nothing loaded -> close. Small grace period so a track transition
    // (or a cold start racing the first PlayerState publish) does not
    // flash the activity shut.
    val lockActivity = androidx.activity.compose.LocalActivity.current
    LaunchedEffect(isPlaying) {
        // Keep screen on only while actually playing; paused lock
        // screen must be allowed to sleep (battery).
        if (isPlaying) {
            lockActivity?.window?.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            )
        } else {
            lockActivity?.window?.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            )
        }
    }
    LaunchedEffect(songId) {
        if (songId == null) {
            delay(1_500)
            if (PlayerState.songId.value == null) onIdle()
        }
    }

    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val shownPositionMs = scrubMs ?: positionMs

    Surface(Modifier.fillMaxSize()) {
      Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(
                    start = 24.dp,
                    end = 24.dp,
                    top = 32.dp,
                    // Reserve the strip area so controls never push
                    // the bars off the bottom of the screen.
                    bottom = if (prefs.visualizerEnabled) 180.dp else 32.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))

            val artwork = artworkUrl
            if (!artwork.isNullOrBlank()) {
                AsyncImage(
                    model = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(280.dp)
                        .clip(RoundedCornerShape(28.dp)),
                )
            } else {
                Image(
                    painter = painterResource(R.drawable.shirabe_icon),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(280.dp)
                        .clip(RoundedCornerShape(28.dp)),
                )
            }

            Spacer(Modifier.height(24.dp))
            Text(
                title ?: "",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!artist.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    artist ?: "",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(24.dp))
            Slider(
                value = shownPositionMs.toFloat()
                    .coerceIn(0f, durationMs.coerceAtLeast(1L).toFloat()),
                onValueChange = { scrubMs = it.toLong() },
                onValueChangeFinished = {
                    scrubMs?.let { onSeek(it) }
                    scrubMs = null
                },
                valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(
                    formatLockMs(shownPositionMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    formatLockMs(durationMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                IconButton(
                    onClick = { onCommand(PlaybackService.ACTION_PREV) },
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "Previous",
                        modifier = Modifier.size(40.dp),
                    )
                }
                FilledIconButton(
                    onClick = { onCommand(PlaybackService.ACTION_TOGGLE) },
                    shape = androidx.compose.foundation.shape.CircleShape,
                    modifier = Modifier.size(76.dp),
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(44.dp),
                    )
                }
                IconButton(
                    onClick = { onCommand(PlaybackService.ACTION_NEXT) },
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "Next",
                        modifier = Modifier.size(40.dp),
                    )
                }
            }

            Spacer(Modifier.weight(1f))
        }
        // ON: bars pinned to the bottom (above nav bar), never
        // clipped by the controls. OFF: BottomVisualizer returns
        // early on the master switch, so nothing shows.
        BottomVisualizer(
            prefs,
            isPlaying,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
            overlay = false,
        )
      }
    }
}

private fun formatLockMs(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
