package com.sahalikhon.shirabe.player

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.AppForeground
import com.sahalikhon.shirabe.data.OverlayVisibility
import com.sahalikhon.shirabe.data.VisualizerColorMode
import com.sahalikhon.shirabe.data.VisualizerStyle
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Floating visualizer: the bottom FFT wave as a touch-through overlay
 * locked to the bottom of the screen over other apps.
 *
 * Prefs (style/colour/size/speed) are collected live, so changing
 * them in Settings updates the overlay (and its height) at once;
 * turning the feature off stops the service. Levels come from
 * [VisualizerBus] (player PCM, no mic).
 * Needs SYSTEM_ALERT_WINDOW in the manifest plus the user's overlay
 * permission; without the permission the service stops itself.
 */
class FloatingVisualizerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var overlayView: FloatingVisualizerView? = null
    private var surfaceAcquired = false
    private var destroyed = false
    private var collecting = false

    private val invalidateLoop = object : Runnable {
        override fun run() {
            if (destroyed) return
            // In-app wave is showing: overlay is detached by the
            // collector; just skip drawing, do not kill the service
            // (killing it made the overlay return late or never).
            if (AppForeground.isForeground) {
                handler.postDelayed(this, FRAME_MS); return
            }
            runCatching { overlayView?.invalidate() }
            handler.postDelayed(this, FRAME_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!AndroidSettings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (collecting) return START_NOT_STICKY
        collecting = true

        // Collect prefs live: attach on first emission, then follow
        // style/colour/size/speed changes without a restart.
        scope.launch {
            runCatching {
                combine(
                    Settings(applicationContext).prefs,
                    AppForeground.flow,
                    PlayerState.isPlaying,
                ) { prefs, foreground, playing ->
                    Triple(prefs, foreground, playing)
                }.collect { (prefs, foreground, playing) ->
                    if (destroyed) return@collect
                    if (!prefs.floatingVisualizer ||
                        !prefs.visualizerEnabled
                    ) {
                        stopSelf()
                        return@collect
                    }
                    if (!AndroidSettings
                            .canDrawOverlays(this@FloatingVisualizerService)
                    ) {
                        stopSelf()
                        return@collect
                    }
                    val show = OverlayVisibility.shouldShow(
                        enabled = prefs.floatingVisualizer &&
                            prefs.visualizerEnabled,
                        appForeground = foreground,
                        hasContent = playing,
                        canDrawOverlays = true,
                    )
                    if (!show) {
                        detachOverlay()
                    } else {
                        val view = overlayView
                        if (view == null) {
                            attachOverlay(prefs)
                        } else {
                            view.prefs = prefs
                            updateOverlayHeight(prefs)
                            view.invalidate()
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun updateOverlayHeight(prefs: Settings.Prefs) {
        val view = overlayView ?: return
        val wm = windowManager ?: return
        val heightDp = (BASE_HEIGHT_DP * prefs.visualizerSizePct / 100)
            .coerceIn(24, 220)
        val heightPx = (heightDp * resources.displayMetrics.density).toInt()
        val params = view.layoutParams as? WindowManager.LayoutParams
            ?: return
        if (params.height != heightPx) {
            params.height = heightPx
            runCatching { wm.updateViewLayout(view, params) }
        }
    }

    private fun attachOverlay(prefs: Settings.Prefs) {
        if (overlayView != null) return
        val wm = getSystemService(WindowManager::class.java) ?: run {
            stopSelf()
            return
        }
        windowManager = wm

        val heightDp = (BASE_HEIGHT_DP * prefs.visualizerSizePct / 100).coerceIn(24, 220)
        val heightPx = (heightDp * resources.displayMetrics.density).toInt()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            heightPx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = 0
            y = 0
        }

        val view = FloatingVisualizerView(this, prefs)
        val added = runCatching { wm.addView(view, params) }.isSuccess
        if (!added) {
            stopSelf()
            return
        }
        overlayView = view
        VisualizerBus.acquireSurface()
        surfaceAcquired = true
        handler.removeCallbacks(invalidateLoop)
        handler.post(invalidateLoop)
    }

    private fun detachOverlay() {
        handler.removeCallbacks(invalidateLoop)
        overlayView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        overlayView = null
        if (surfaceAcquired) {
            VisualizerBus.releaseSurface()
            surfaceAcquired = false
        }
    }

    override fun onDestroy() {
        destroyed = true
        detachOverlay()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val FRAME_MS = 33L

        /** Wave height (dp) at 100% size; mirrors VISUALIZER_BASE_DP. */
        private const val BASE_HEIGHT_DP = 88

        /** Figma accent lime (ui/theme Accent), static colour mode. */
        private const val STATIC_COLOR = 0xFFD7FA77.toInt()

        fun start(context: Context) {
            if (!AndroidSettings.canDrawOverlays(context)) return
            runCatching {
                context.startService(Intent(context, FloatingVisualizerService::class.java))
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FloatingVisualizerService::class.java))
            }
        }
    }

    /**
     * Canvas twin of the Compose VisualizerCanvas: Beam = one rounded bar
     * per band, Box = LED-stacked cubes. Colour is static mint or a
     * time-rotated rainbow (Auto RGB); speed shapes peak response + hue.
     */
    private class FloatingVisualizerView(
        context: Context,
        var prefs: Settings.Prefs,
    ) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            runCatching { drawBars(canvas) }
        }

        private fun drawBars(canvas: Canvas) {
            // View.onDraw is a no-op; bars are drawn directly below.
            val levels = VisualizerBus.levels.value
            if (levels.isEmpty() || width == 0 || height == 0) return

            val speedPct = prefs.visualizerSpeedPct.coerceIn(50, 200)
            val exponent = 1.4f - (speedPct - 50) / 150f * 0.8f
            val slot = width.toFloat() / levels.size
            val hueShift = (System.currentTimeMillis() / (12000f / speedPct * 100f) * 360f) % 360f

            levels.forEachIndexed { index, raw ->
                val level = raw.coerceIn(0f, 1f).pow(exponent).coerceAtLeast(0.03f)
                paint.color = if (prefs.visualizerColorMode == VisualizerColorMode.AUTO_RGB) {
                    Color.HSVToColor(
                        floatArrayOf(
                            (hueShift + index * 360f / levels.size) % 360f,
                            0.65f,
                            0.9f,
                        ),
                    )
                } else {
                    STATIC_COLOR
                }
                when (prefs.visualizerStyle) {
                    VisualizerStyle.BEAM -> {
                        val barWidth = slot * 0.55f
                        val barHeight = (level * height).coerceAtLeast(3f)
                        val left = index * slot + (slot - barWidth) / 2
                        rect.set(left, height - barHeight, left + barWidth, height.toFloat())
                        val radius = barWidth / 2
                        canvas.drawRoundRect(rect, radius, radius, paint)
                    }
                    VisualizerStyle.BOX -> {
                        val cell = slot * 0.62f
                        val gap = cell * 0.35f
                        val rows = ((level * height) / (cell + gap)).toInt().coerceAtLeast(1)
                        val left = index * slot + (slot - cell) / 2
                        for (row in 0 until rows) {
                            val top = height - (row + 1) * (cell + gap) + gap
                            if (top < -cell) break
                            rect.set(left, top, left + cell, top + cell)
                            val radius = cell * 0.25f
                            canvas.drawRoundRect(rect, radius, radius, paint)
                        }
                    }
                }
            }
        }
    }
}
