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
import android.os.IBinder
import android.provider.Settings as AndroidSettings
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.sahalikhon.shirabe.data.AppForeground
import com.sahalikhon.shirabe.data.OverlayVisibility
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.VisualizerColorMode
import com.sahalikhon.shirabe.data.VisualizerStyle
import kotlin.math.exp
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Floating visualizer: FFT bars anchored to the bottom of the
 * screen over other apps (e.g. the home screen dock), touch-through.
 *
 * Animation is frame-driven with [Choreographer] (display refresh,
 * no Handler polling): displayed levels interpolate toward the
 * latest FFT publish with frame-time attack/release, so bars glide
 * instead of stepping at a fixed timer rate. Pause fades the bars
 * out, then the overlay detaches.
 *
 * Mutually exclusive with the in-app full-screen overlay: this
 * only shows while the app is NOT in the foreground, the in-app
 * overlay only while it is — never two visualizers at once.
 *
 * Prefs (style/colour/size/speed) are collected live; size is the
 * max bar height. Levels come from [VisualizerBus] (player PCM,
 * no mic). Needs SYSTEM_ALERT_WINDOW plus the user's overlay
 * permission; without it the service stops itself.
 */
class FloatingVisualizerService : Service() {

    private data class FloatingInputs(
        val prefs: Settings.Prefs,
        val foreground: Boolean,
        val playing: Boolean,
        val lockVisible: Boolean,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var windowManager: WindowManager? = null
    private var overlayView: FloatingVisualizerView? = null
    private var surfaceAcquired = false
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

        // Collect prefs live: attach on first emission, then follow
        // style/colour/size/speed changes without a restart.
        scope.launch {
            runCatching {
                combine(
                    Settings(applicationContext).prefs,
                    AppForeground.flow,
                    PlayerState.isPlaying,
                    AppForeground.lockScreenFlow,
                ) { prefs, foreground, playing, lockVisible ->
                    FloatingInputs(prefs, foreground, playing, lockVisible)
                }.collect { (prefs, foreground, playing, lockVisible) ->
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
                    // hasContent stays true while paused so the
                    // view can fade out smoothly; it detaches
                    // itself via onHidden once fully faded.
                    val show = OverlayVisibility.shouldShow(
                        enabled = prefs.floatingVisualizer &&
                            prefs.visualizerEnabled,
                        appForeground = foreground,
                        hasContent = true,
                        canDrawOverlays = true,
                        lockScreenVisible = lockVisible,
                    )
                    if (!show) {
                        detachOverlay()
                    } else {
                        val view = overlayView
                        if (view == null) {
                            // Nothing to show until first play; the
                            // view starts faded out and fades in.
                            if (playing) attachOverlay(prefs, playing)
                        } else {
                            view.prefs = prefs
                            updateOverlayHeight(prefs)
                            view.setPlaying(playing)
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun overlayHeightPx(prefs: Settings.Prefs): Int {
        // Size setting = max bar height; the window is exactly
        // that tall, bars anchored to its bottom edge.
        val heightDp = (BASE_HEIGHT_DP * prefs.visualizerSizePct / 100)
            .coerceIn(60, MAX_HEIGHT_DP)
        return (heightDp * resources.displayMetrics.density).toInt()
    }

    private fun updateOverlayHeight(prefs: Settings.Prefs) {
        val view = overlayView ?: return
        val wm = windowManager ?: return
        val heightPx = overlayHeightPx(prefs)
        val params = view.layoutParams as? WindowManager.LayoutParams
            ?: return
        if (params.height != heightPx) {
            params.height = heightPx
            runCatching { wm.updateViewLayout(view, params) }
        }
    }

    private fun attachOverlay(prefs: Settings.Prefs, playing: Boolean) {
        if (overlayView != null) return
        val wm = getSystemService(WindowManager::class.java) ?: run {
            stopSelf()
            return
        }
        windowManager = wm

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayHeightPx(prefs),
            type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = 0
            // End ABOVE the system navigation bar, never under
            // back/home/recents (Saha, 2026-12-30).
            y = navigationBarHeightPx()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes =
                    android.view.WindowInsets.Type.navigationBars()
            }
        }

        val view = FloatingVisualizerView(this, prefs)
        view.onHidden = { detachOverlay() }
        val added = runCatching { wm.addView(view, params) }.isSuccess
        if (!added) {
            stopSelf()
            return
        }
        overlayView = view
        VisualizerBus.acquireSurface()
        surfaceAcquired = true
        view.setPlaying(playing)
    }

    private fun navigationBarHeightPx(): Int {
        val id = resources.getIdentifier(
            "navigation_bar_height", "dimen", "android",
        )
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun detachOverlay() {
        overlayView?.let { view ->
            view.onHidden = null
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
        /** Max bar height (dp) at 100% size; mirrors the in-app
         *  overlay's VISUALIZER_BASE_DP. */
        private const val BASE_HEIGHT_DP = 190
        private const val MAX_HEIGHT_DP = 380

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
     * Canvas twin of the Compose VisualizerCanvas: smooth rounded
     * low-alpha bars (Box = wider), anchored to the bottom.
     * Frame-driven via [Choreographer]: each vsync interpolates
     * displayed levels toward the latest FFT publish with
     * frame-time attack/release and advances the pause fade.
     */
    private class FloatingVisualizerView(
        context: Context,
        var prefs: Settings.Prefs,
    ) : View(context) {

        var onHidden: (() -> Unit)? = null

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val rect = RectF()
        private val displayed = FloatArray(VisualizerBus.BAR_COUNT)
        private var playing = false
        private var fadeAlpha = 0f
        private var lastFrameNanos = 0L
        private var hueShift = 0f
        private var framePosted = false

        private val frameCallback = Choreographer.FrameCallback { frameNanos ->
            framePosted = false
            if (!isAttachedToWindow) return@FrameCallback
            step(frameNanos)
            invalidate()
            if (playing || fadeAlpha > 0f) {
                postFrame()
            } else {
                // Fully faded out after pause: detach the window.
                onHidden?.invoke()
            }
        }

        fun setPlaying(value: Boolean) {
            playing = value
            if (isAttachedToWindow) postFrame()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            lastFrameNanos = 0L
            postFrame()
        }

        override fun onDetachedFromWindow() {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            framePosted = false
            super.onDetachedFromWindow()
        }

        private fun postFrame() {
            if (framePosted) return
            framePosted = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }

        private fun step(frameNanos: Long) {
            val dtMs = if (lastFrameNanos == 0L) {
                16f
            } else {
                ((frameNanos - lastFrameNanos) / 1_000_000f)
                    .coerceIn(1f, 50f)
            }
            lastFrameNanos = frameNanos
            val speedPct = prefs.visualizerSpeedPct.coerceIn(50, 200)
            // Static colour never reads hueShift: don't advance it
            // (battery) unless Auto RGB is actually showing.
            if (prefs.visualizerColorMode ==
                VisualizerColorMode.AUTO_RGB
            ) {
                hueShift = (hueShift +
                    dtMs * 360f / (12000f * 100f / speedPct)) % 360f
            }
            // Pause fade: ~320 ms in/out, frame-time based.
            val fadeRate = dtMs / 320f
            fadeAlpha = if (playing) {
                (fadeAlpha + fadeRate).coerceAtMost(1f)
            } else {
                (fadeAlpha - fadeRate).coerceAtLeast(0f)
            }
            val target = if (playing) {
                VisualizerBus.levels.value
            } else {
                EMPTY_LEVELS
            }
            // Fast attack (catch the beat), slower release — the
            // same smoothing as the in-app overlay.
            val attack = 1f - exp(-dtMs / 12f)
            val release = 1f - exp(-dtMs / 70f)
            for (i in displayed.indices) {
                val t = if (i < target.size) target[i] else 0f
                val rate = if (t > displayed[i]) attack else release
                displayed[i] += (t - displayed[i]) * rate
            }
        }

        override fun onDraw(canvas: Canvas) {
            runCatching { drawBars(canvas) }
        }

        private fun drawBars(canvas: Canvas) {
            if (width == 0 || height == 0 || fadeAlpha <= 0f) return
            val speedPct = prefs.visualizerSpeedPct.coerceIn(50, 200)
            val exponent = 1.4f - (speedPct - 50) / 150f * 0.8f
            val slot = width.toFloat() / displayed.size

            displayed.forEachIndexed { index, raw ->
                val level = raw.coerceIn(0f, 1f).pow(exponent)
                if (level < 0.02f) return@forEachIndexed
                paint.color = if (
                    prefs.visualizerColorMode == VisualizerColorMode.AUTO_RGB
                ) {
                    Color.HSVToColor(
                        floatArrayOf(
                            (hueShift + VisualizerBandMap.distanceFromCenter(
                                index, displayed.size,
                            ) * 360f / displayed.size) % 360f,
                            0.65f,
                            0.9f,
                        ),
                    )
                } else {
                    STATIC_COLOR
                }
                // Subtle over other apps, never opaque blocks.
                paint.alpha = (255f * prefs.visualizerOpacityPct.coerceIn(5, 100) / 100f * fadeAlpha).toInt()
                val barWidth = slot * when (prefs.visualizerStyle) {
                    VisualizerStyle.BEAM -> 0.50f
                    VisualizerStyle.BOX -> 0.72f
                }
                val barHeight = (level * height).coerceAtLeast(3f)
                // Bass glow on kick/bass hits: bass bars are at
                // both far edges in the symmetric mapping.
                if (VisualizerBandMap.isBassEdge(index, displayed.size) &&
                    level > 0.35f
                ) {
                    paint.alpha = (255f * prefs.visualizerOpacityPct.coerceIn(5, 100) / 100f * 0.45f * level * fadeAlpha).toInt()
                    rect.set(
                        index * slot,
                        height - barHeight,
                        (index + 1) * slot,
                        height.toFloat(),
                    )
                    canvas.drawRoundRect(rect, slot / 2, slot / 2, paint)
                    paint.alpha = (255f * prefs.visualizerOpacityPct.coerceIn(5, 100) / 100f * fadeAlpha).toInt()
                }
                val left = index * slot + (slot - barWidth) / 2
                rect.set(left, height - barHeight, left + barWidth, height.toFloat())
                val radius = barWidth / 2
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
        }

        private companion object {
            val EMPTY_LEVELS = FloatArray(VisualizerBus.BAR_COUNT)
        }
    }
}
