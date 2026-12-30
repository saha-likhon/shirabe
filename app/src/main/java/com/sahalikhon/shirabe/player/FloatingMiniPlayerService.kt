package com.sahalikhon.shirabe.player

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.sahalikhon.shirabe.MainActivity
import com.sahalikhon.shirabe.data.AppForeground
import com.sahalikhon.shirabe.data.OverlayVisibility
import com.sahalikhon.shirabe.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Floating mini player: a small draggable overlay card (title/artist
 * + previous / play-pause / next / close) shown over other apps
 * while a song is loaded. Same overlay pattern as
 * [FloatingVisualizerService]: needs SYSTEM_ALERT_WINDOW plus the
 * user's draw-over-apps permission; without it the service stops
 * itself quietly. State comes from [PlayerState]; controls go
 * through [PlaybackService]'s token-guarded ACTION_* intents.
 * Tapping the title opens Shirabe; dragging moves the card.
 */
// App-internal Media3 unstable API use; opt-in declared below, lint detector does not accept it.
@SuppressLint("UnsafeOptInUsageError")
@OptIn(androidx.media3.common.util.UnstableApi::class)
class FloatingMiniPlayerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null
    private var card: View? = null
    private var titleView: TextView? = null
    private var artistView: TextView? = null
    private var playButton: ImageButton? = null
    private var destroyed = false
    private var collecting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!AndroidSettings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (collecting) return START_NOT_STICKY
        collecting = true
        scope.launch {
            runCatching {
                val enabledFlow = combine(
                    Settings(applicationContext).prefs,
                    PlayerState.isVideoMode,
                ) { prefs, video -> prefs.floatingMiniPlayer && video }
                combine(
                    enabledFlow,
                    PlayerState.title,
                    PlayerState.artist,
                    PlayerState.isPlaying,
                    AppForeground.flow,
                ) { enabled, title, artist, playing, foreground ->
                    State(enabled, title, artist, playing, foreground)
                }.collect { state ->
                    if (destroyed) return@collect
                    if (!state.enabled ||
                        !AndroidSettings.canDrawOverlays(
                            this@FloatingMiniPlayerService,
                        )
                    ) {
                        stopSelf()
                        return@collect
                    }
                    if (!OverlayVisibility.shouldShow(
                            enabled = state.enabled,
                            appForeground = state.foreground,
                            hasContent = !state.title.isNullOrBlank(),
                            canDrawOverlays = true,
                        )
                    ) {
                        // In-app (or nothing loaded): hide the card but
                        // keep the service alive so it returns instantly
                        // when the app leaves the foreground. Never show
                        // alongside the in-app mini player.
                        detach()
                        // Hidden + paused: stop entirely instead
                        // of holding a service for nothing.
                        if (!state.playing) stopSelf()
                    } else {
                        attachIfNeeded()
                        titleView?.text = state.title
                        artistView?.text = state.artist.orEmpty()
                        playButton?.setImageResource(
                            if (state.playing) {
                                android.R.drawable.ic_media_pause
                            } else {
                                android.R.drawable.ic_media_play
                            },
                        )
                        playButton?.contentDescription =
                            if (state.playing) "Pause" else "Play"
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private data class State(
        val enabled: Boolean,
        val title: String?,
        val artist: String?,
        val playing: Boolean,
        val foreground: Boolean,
    )

    private fun attachIfNeeded() {
        if (card != null) return
        val wm = getSystemService(WindowManager::class.java) ?: run {
            stopSelf()
            return
        }
        windowManager = wm
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        // Olive card, lime controls — the app identity, in Views.
        val cardBackground = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(0xF2161814.toInt())
            setStroke(dp(1), 0xFF30332B.toInt())
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            )
        }
        titleView = TextView(this).apply {
            setTextColor(0xFFF4F5EF.toInt())
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener { openApp() }
        }
        artistView = TextView(this).apply {
            setTextColor(0xFFADB0A7.toInt())
            textSize = 12f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener { openApp() }
        }
        texts.addView(titleView)
        texts.addView(artistView)

        fun control(icon: Int, description: String, action: () -> Unit) =
            ImageButton(this).apply {
                setImageResource(icon)
                contentDescription = description
                setBackgroundColor(0x00000000)
                setColorFilter(0xFFD7FA77.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener { action() }
            }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = cardBackground
            setPadding(dp(14), dp(8), dp(6), dp(8))
            addView(texts)
            addView(
                control(
                    android.R.drawable.ic_media_previous,
                    "Previous",
                ) { PlaybackService.send(this@FloatingMiniPlayerService, PlaybackService.ACTION_PREV) },
            )
            playButton = control(
                android.R.drawable.ic_media_play,
                "Play",
            ) { PlaybackService.send(this@FloatingMiniPlayerService, PlaybackService.ACTION_TOGGLE) }
            addView(playButton)
            addView(
                control(
                    android.R.drawable.ic_media_next,
                    "Next",
                ) { PlaybackService.send(this@FloatingMiniPlayerService, PlaybackService.ACTION_NEXT) },
            )
            addView(
                control(android.R.drawable.ic_menu_close_clear_cancel, "Close") {
                    // Close hides the card and turns the feature off,
                    // so it does not pop straight back.
                    scope.launch {
                        runCatching {
                            Settings(applicationContext)
                                .setFloatingMiniPlayer(false)
                        }
                    }
                    stopSelf()
                },
            )
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(84)
        }
        installDrag(row, params)
        val added = runCatching { wm.addView(row, params) }.isSuccess
        if (!added) {
            stopSelf()
            return
        }
        card = row
    }

    /** Drag the card anywhere; a plain tap still reaches the buttons. */
    private fun installDrag(view: View, params: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > 12 || kotlin.math.abs(dy) > 12) {
                        // Gravity is BOTTOM: moving up increases y.
                        params.x = startX + dx
                        params.y = (startY - dy).coerceAtLeast(0)
                        runCatching {
                            windowManager?.updateViewLayout(v, params)
                        }
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
    }

    private fun openApp() {
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                    putExtra("screen", "nowplaying")
                },
            )
        }
    }

    private fun detach() {
        card?.let { view -> runCatching { windowManager?.removeView(view) } }
        card = null
        titleView = null
        artistView = null
        playButton = null
    }

    override fun onDestroy() {
        destroyed = true
        detach()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            if (!AndroidSettings.canDrawOverlays(context)) return
            runCatching {
                context.startService(
                    Intent(context, FloatingMiniPlayerService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(
                    Intent(context, FloatingMiniPlayerService::class.java),
                )
            }
        }
    }
}
