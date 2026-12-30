package com.sahalikhon.shirabe.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.RemoteViews
import com.sahalikhon.shirabe.MainActivity
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.player.PlaybackService
import com.sahalikhon.shirabe.player.PlayerState
import com.sahalikhon.shirabe.ui.theme.WidgetPalette
import java.net.URL
import kotlin.concurrent.thread

/**
 * Home-screen player widget: artwork, title/artist and prev/play-pause/next.
 *
 * Buttons send ACTION_* intents to [PlaybackService] as foreground-service
 * pending intents; the service mirrors state into [PlayerState] and calls
 * [updateAll] on every change, so the widget needs no periodic updates.
 */
// App-internal Media3 unstable API use; opt-in declared below, lint detector does not accept it.
@SuppressLint("UnsafeOptInUsageError")
@OptIn(androidx.media3.common.util.UnstableApi::class)
class ShirabeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (appWidgetId in appWidgetIds) {
            // Never let a RemoteViews failure show "can't load widget":
            // fall back to the plain initial layout on any error.
            val views = runCatching { buildViews(context) }.getOrElse {
                RemoteViews(context.packageName, R.layout.widget_player)
            }
            runCatching { appWidgetManager.updateAppWidget(appWidgetId, views) }
        }
        // goAsync keeps the process alive for the artwork fetch;
        // without it the system may kill us mid-download and the
        // widget keeps the placeholder until the next update.
        val pendingResult = runCatching { goAsync() }.getOrNull()
        val started = loadArtworkIfNeeded(context, appWidgetManager, appWidgetIds) {
            runCatching { pendingResult?.finish() }
        }
        if (!started) runCatching { pendingResult?.finish() }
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
        applyPalette(context, views)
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
            views.setImageViewResource(R.id.widget_art, R.drawable.shirabe_icon)
        }
        // No reflection calls here: setClipToOutline is not a
        // @RemotableViewMethod and made launchers fail to load
        // the widget ("can't load widget").
        val duration = PlayerState.durationMs.value
        val position = PlayerState.positionMs.value
        views.setProgressBar(
            R.id.widget_progress, 1000,
            if (duration > 0) ((position * 1000) / duration).toInt().coerceIn(0, 1000) else 0,
            false,
        )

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
        // getForegroundService (API 26+) lets a tap start playback even
        // when the service is not running yet. Android 7.0/7.1 has no
        // foreground-service start restriction, so a plain service
        // PendingIntent reaches the same onStartCommand there.
        val intent = PlaybackService.intent(context, action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, requestCode, intent, flags)
        } else {
            PendingIntent.getService(context, requestCode, intent, flags)
        }
    }

    /**
     * Widget colours follow the wallpaper on Android 12+ only when
     * the user turned Dynamic color on (single DataStore pref, same
     * as the app theme); otherwise the olive-lime identity palette.
     * The dark olive background drawable is kept either way, so the
     * light tonal steps (200/50) are the readable ones on it.
     */
    private fun applyPalette(context: Context, views: RemoteViews) {
        val title: Int
        val artist: Int
        val accent: Int
        val onAccent: Int
        val icon: Int
        val playBackground: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            dynamicColorEnabled(context)
        ) {
            title = context.getColor(android.R.color.system_neutral1_50)
            artist = context.getColor(android.R.color.system_neutral2_200)
            accent = context.getColor(android.R.color.system_accent1_200)
            onAccent = 0xFF171F0B.toInt()
            icon = context.getColor(android.R.color.system_neutral1_100)
            playBackground = R.drawable.widget_play_background
        } else {
            // The user's accent choice, mirrored by Settings.
            val (accentColor, onAccentColor, background) =
                accentPalette(context)
            title = WidgetPalette.TITLE
            artist = WidgetPalette.ARTIST
            accent = accentColor
            onAccent = onAccentColor
            icon = WidgetPalette.ICON
            playBackground = background
        }
        views.setTextColor(R.id.widget_title, title)
        views.setTextColor(R.id.widget_artist, artist)
        // Accent play button: per-accent oval background resource.
        views.setInt(
            R.id.widget_play, "setBackgroundResource", playBackground,
        )
        // ImageView.setColorFilter(int) via RemoteViews reflection;
        // available on every supported API level.
        views.setInt(R.id.widget_play, "setColorFilter", onAccent)
        views.setInt(R.id.widget_prev, "setColorFilter", icon)
        views.setInt(R.id.widget_next, "setColorFilter", icon)
    }

    /** Accent colour + on-accent + play-button drawable, matching
     *  the in-app dark palettes in Theme.kt. */
    private fun accentPalette(context: Context): Triple<Int, Int, Int> {
        val name = runCatching {
            context.getSharedPreferences("shirabe_widget", Context.MODE_PRIVATE)
                .getString("accent_choice", "MONOCHROME")
        }.getOrNull() ?: "MONOCHROME"
        return when (name) {
            "MONOCHROME" -> Triple(0xFFF4F4F5.toInt(), 0xFF111214.toInt(), R.drawable.widget_play_mono)
            "SAPPHIRE" -> Triple(0xFF8EBBFF.toInt(), 0xFF0A1E42.toInt(), R.drawable.widget_play_sky)
            "AMETHYST" -> Triple(0xFFCDB4FF.toInt(), 0xFF2A1452.toInt(), R.drawable.widget_play_violet)
            "SOLAR" -> Triple(0xFFFF9A4D.toInt(), 0xFF421D00.toInt(), R.drawable.widget_play_sunset)
            "INDIGO" -> Triple(0xFF93A5FF.toInt(), 0xFF141B4D.toInt(), R.drawable.widget_play_ocean)
            "MORNYE_GREEN" -> Triple(0xFF9FD67A.toInt(), 0xFF17330B.toInt(), R.drawable.widget_play_mint)
            "GRAPHITE" -> Triple(0xFFC9CBC9.toInt(), 0xFF1A1C1A.toInt(), R.drawable.widget_play_mono)
            "MIDNIGHT_ICE" -> Triple(0xFFA8D8FF.toInt(), 0xFF0C2438.toInt(), R.drawable.widget_play_sky)
            "TEAL_LAGOON" -> Triple(0xFF7FD1C8.toInt(), 0xFF07302E.toInt(), R.drawable.widget_play_ocean)
            "POOKIE" -> Triple(0xFFFFB3D1.toInt(), 0xFF4A1730.toInt(), R.drawable.widget_play_rose)
            "DOCTOR_DOOM" -> Triple(0xFF7FB069.toInt(), 0xFF10240E.toInt(), R.drawable.widget_play_mint)
            else -> Triple(WidgetPalette.ACCENT, 0xFF171F0B.toInt(), R.drawable.widget_play_background)
        }
    }

    /**
     * The Dynamic color toggle from Settings (DataStore). Widget
     * updates are infrequent (track/play-state changes), so a
     * bounded blocking read is acceptable; any failure means off
     * (olive-lime), matching the app default.
     */
    private fun dynamicColorEnabled(context: Context): Boolean =
        // SharedPreferences mirror written by Settings.setDynamicColor.
        // A blocking DataStore read on the widget main thread could
        // stall/ANR the update and leave "can't load widget".
        runCatching {
            context.getSharedPreferences("shirabe_widget", Context.MODE_PRIVATE)
                .getBoolean("dynamic_color", false)
        }.getOrDefault(false)

    /**
     * Artwork is fetched off the main thread and cached by URL; once loaded,
     * the widget is repainted. Any failure just leaves the placeholder icon.
     */
    /** Returns true when a fetch started; [onDone] then runs on
     *  the fetch thread so the caller can finish its goAsync. */
    private fun loadArtworkIfNeeded(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        onDone: () -> Unit = {},
    ): Boolean {
        val url = PlayerState.artworkUrl.value ?: return false
        // HTTPS only: artwork URLs are sanitised upstream, and the
        // widget refuses anything else rather than fetching cleartext.
        if (!url.startsWith("https://") && !url.startsWith("content://")) return false
        if (url == cachedArtworkUrl && cachedArtwork != null) return false
        if (url == loadingArtworkUrl) return false
        loadingArtworkUrl = url
        val appContext = context.applicationContext
        thread(name = "shirabe-widget-art") {
          try {
            val bitmap = runCatching {
                // Sampled decode at widget size with a byte cap: a
                // full-size decode risks the RemoteViews bitmap limit.
                val stream = if (url.startsWith("content://")) {
                    appContext.contentResolver.openInputStream(android.net.Uri.parse(url))
                        ?: return@runCatching null
                } else {
                    val connection = URL(url).openConnection()
                        as java.net.HttpURLConnection
                    connection.connectTimeout = 4000
                    connection.readTimeout = 4000
                    connection.instanceFollowRedirects = false
                    connection.inputStream
                }
                val bytes = stream.use { input ->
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
                val decoded = BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
                // Hard cap for the RemoteViews bitmap transaction limit.
                if (decoded != null &&
                    (decoded.width > 256 || decoded.height > 256)
                ) {
                    Bitmap.createScaledBitmap(decoded, 256, 256, true)
                } else {
                    decoded
                }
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
          } finally {
            onDone()
          }
        }
        return true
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
