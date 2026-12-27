package com.sahalikhon.shirabe.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.db.ShirabeDb
import com.sahalikhon.shirabe.data.db.SongEntity
import com.sahalikhon.shirabe.widget.ShirabeWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Background playback: ExoPlayer behind a MediaLibrarySession.
 *
 * - Media notification (id [NOTIFICATION_ID]) via Media3's default provider.
 * - Android Auto / media-browser tree: root -> Liked / Playlists /
 *   Recently played, backed by the Room sync queries.
 * - Widget and Quick Settings tile drive it through the ACTION_* intents.
 * - Player changes are mirrored into [PlayerState] and the widget.
 *
 * Stream resolution is the UI's job: items queued from the app already carry
 * a playable URI. Browsable-tree (Auto) items carry only the song id as
 * mediaId plus metadata, and [LibraryCallback.onAddMediaItems] returns items
 * unchanged, so Auto-initiated playback of an unresolved id will not start
 * until the UI layer adds stream resolution there.
 */
class PlaybackService : MediaLibraryService() {

    private var mediaSession: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(playerListener)

        mediaSession = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .build()
                .apply { setSmallIcon(R.drawable.ic_notification) },
        )

        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            AudioEffects.attach(this, player.audioSessionId)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_TOGGLE -> {
                if (player.mediaItemCount == 0) {
                    // Nothing loaded (e.g. tile tapped before any playback):
                    // stop again instead of lingering as a foreground service.
                    stopSelf()
                } else if (player.isPlaying) {
                    player.pause()
                } else {
                    player.play()
                }
            }
            ACTION_NEXT -> {
                if (player.mediaItemCount == 0) stopSelf() else player.seekToNext()
            }
            ACTION_PREV -> {
                if (player.mediaItemCount == 0) stopSelf() else player.seekToPrevious()
            }
            ACTION_STOP -> {
                player.stop()
                PlayerState.clear()
                refreshWidget()
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.isPlaying) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        AudioEffects.release()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        PlayerState.clear()
        refreshWidget()
        super.onDestroy()
    }

    // -- player -> PlayerState / widget / effects --------------------------

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            PlayerState.setPlaying(isPlaying)
            refreshWidget()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val metadata = mediaItem?.mediaMetadata
            PlayerState.update(
                title = metadata?.title?.toString(),
                artist = metadata?.artist?.toString(),
                artworkUrl = metadata?.artworkUri?.toString(),
                isPlaying = player.isPlaying,
                songId = mediaItem?.mediaId?.takeIf { it.isNotEmpty() },
            )
            refreshWidget()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                AudioEffects.attach(this@PlaybackService, audioSessionId)
            }
        }
    }

    private fun refreshWidget() {
        runCatching { ShirabeWidgetProvider.updateAll(this) }
    }

    // -- Android Auto / media browser tree ---------------------------------

    private inner class LibraryCallback : MediaLibrarySession.Callback {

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
                                LibraryResult.RESULT_ERROR_BAD_VALUE,
                            )
                    }
                    LibraryResult.ofItemList(ImmutableList.copyOf(children), params)
                }.getOrElse {
                    LibraryResult.ofError<ImmutableList<MediaItem>>(
                        LibraryResult.RESULT_ERROR_UNKNOWN,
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
            // Items are returned as-is: the UI resolves stream URIs before
            // queueing, and Auto items carry only the song id (see class doc).
            return Futures.immediateFuture(mediaItems)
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
            .setArtworkUri(artworkUrl?.let { Uri.parse(it) })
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

        const val NOTIFICATION_ID = 1001

        private const val ROOT_ID = "root"
        private const val LIKED_ID = "liked"
        private const val PLAYLISTS_ID = "playlists"
        private const val RECENT_ID = "recent"
        private const val PLAYLIST_PREFIX = "playlist:"

        fun intent(context: Context, action: String): Intent =
            Intent(context, PlaybackService::class.java).setAction(action)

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
