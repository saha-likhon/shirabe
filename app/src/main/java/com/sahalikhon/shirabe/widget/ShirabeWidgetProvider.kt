package com.sahalikhon.shirabe.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import com.sahalikhon.shirabe.MainActivity
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.player.PlaybackService
import com.sahalikhon.shirabe.player.PlayerState
import java.net.URL
import kotlin.concurrent.thread

/**
 * Home-screen player widget: artwork, title/artist and prev/play-pause/next.
 *
 * Buttons send ACTION_* intents to [PlaybackService] as foreground-service
 * pending intents; the service mirrors state into [PlayerState] and calls
 * [updateAll] on every change, so the widget needs no periodic updates.
 */
class ShirabeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (appWidgetId in appWidgetIds) {
            val views = buildViews(context)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
        loadArtworkIfNeeded(context, appWidgetManager, appWidgetIds)
    }

    private fun buildViews(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_player)

        val title = PlayerState.title.value
        val artist = PlayerState.artist.value
        views.setTextViewText(
            R.id.widget_title,
            if (title.isNullOrBlank()) "Shirabe" else title,
        )
        views.setTextViewText(R.id.widget_artist, artist ?: "")
        views.setImageViewResource(
            R.id.widget_play,
            if (PlayerState.isPlaying.value) {
                android.R.drawable.ic_media_pause
            } else {
                android.R.drawable.ic_media_play
            },
        )

        val cachedArt = cachedArtwork
        if (cachedArt != null && cachedArtworkUrl == PlayerState.artworkUrl.value) {
            views.setImageViewBitmap(R.id.widget_art, cachedArt)
        } else {
            views.setImageViewResource(R.id.widget_art, R.drawable.ic_notification)
        }

        views.setOnClickPendingIntent(
            R.id.widget_play,
            servicePendingIntent(context, PlaybackService.ACTION_TOGGLE, REQUEST_TOGGLE),
        )
        views.setOnClickPendingIntent(
            R.id.widget_next,
            servicePendingIntent(context, PlaybackService.ACTION_NEXT, REQUEST_NEXT),
        )
        views.setOnClickPendingIntent(
            R.id.widget_prev,
            servicePendingIntent(context, PlaybackService.ACTION_PREV, REQUEST_PREV),
        )
        // Tapping the widget body (not the buttons) opens the app.
        val openIntent = PendingIntent.getActivity(
            context, REQUEST_OPEN,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_root, openIntent)
        views.setOnClickPendingIntent(R.id.widget_art, openIntent)
        views.setOnClickPendingIntent(R.id.widget_title, openIntent)
        views.setOnClickPendingIntent(R.id.widget_artist, openIntent)
        return views
    }

    private fun servicePendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent {
        // minSdk 26, so getForegroundService is always available; it lets a
        // tap start playback even when the service is not running yet.
        return PendingIntent.getForegroundService(
            context,
            requestCode,
            PlaybackService.intent(context, action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Artwork is fetched off the main thread and cached by URL; once loaded,
     * the widget is repainted. Any failure just leaves the placeholder icon.
     */
    private fun loadArtworkIfNeeded(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val url = PlayerState.artworkUrl.value ?: return
        // HTTPS only: artwork URLs are sanitised upstream, and the
        // widget refuses anything else rather than fetching cleartext.
        if (!url.startsWith("https://")) return
        if (url == cachedArtworkUrl && cachedArtwork != null) return
        if (url == loadingArtworkUrl) return
        loadingArtworkUrl = url
        val appContext = context.applicationContext
        thread(name = "shirabe-widget-art") {
            val bitmap = runCatching {
                // Sampled decode at widget size with a byte cap: a
                // full-size decode risks the RemoteViews bitmap limit.
                val connection = URL(url).openConnection()
                    as java.net.HttpURLConnection
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.instanceFollowRedirects = false
                val bytes = connection.inputStream.use { input ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(chunk)
                        if (read <= 0) break
                        total += read
                        if (total > 2 * 1024 * 1024) return@runCatching null
                        buffer.write(chunk, 0, read)
                    }
                    buffer.toByteArray()
                }
                val bounds = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 160 &&
                    bounds.outHeight / (sample * 2) >= 160
                ) {
                    sample *= 2
                }
                BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
            }.getOrNull()
            if (loadingArtworkUrl == url) loadingArtworkUrl = null
            if (bitmap != null && PlayerState.artworkUrl.value == url) {
                cachedArtwork?.takeIf { it !== bitmap }?.recycle()
                cachedArtworkUrl = url
                cachedArtwork = bitmap
                runCatching {
                    for (appWidgetId in appWidgetIds) {
                        val views = RemoteViews(appContext.packageName, R.layout.widget_player)
                        views.setImageViewBitmap(R.id.widget_art, bitmap)
                        appWidgetManager.partiallyUpdateAppWidget(appWidgetId, views)
                    }
                }
            }
        }
    }

    companion object {
        private const val REQUEST_TOGGLE = 2001
        private const val REQUEST_NEXT = 2002
        private const val REQUEST_OPEN = 2004
        private const val REQUEST_PREV = 2003

        @Volatile private var cachedArtworkUrl: String? = null
        @Volatile private var cachedArtwork: Bitmap? = null
        @Volatile private var loadingArtworkUrl: String? = null

        /** Repaint every placed widget from the current [PlayerState]. */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, ShirabeWidgetProvider::class.java),
            )
            if (ids.isEmpty()) return
            ShirabeWidgetProvider().onUpdate(context, manager, ids)
        }
    }
}
