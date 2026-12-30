package com.sahalikhon.shirabe.player

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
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
 * Live wallpaper visualizer: the supported way to draw on the
 * launcher home screen and the lock screen. Draws the same
 * [VisualizerBus] levels as every other surface (shared engine,
 * real audio only). Bars are touch-transparent by construction
 * (wallpaper sits behind launcher icons).
 *
 * Battery: drawing and surface registration run only while the
 * wallpaper is visible, the master + wallpaper toggles are on and
 * music is playing (plus a short pause fade). Screen off / hidden
 * stops everything.
 */
class VisualizerWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = VisualizerEngine()

    private inner class VisualizerEngine : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private val handler = Handler(Looper.getMainLooper())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val rect = RectF()
        private val displayed = FloatArray(VisualizerBus.BAR_COUNT)
        private var prefs = Settings.Prefs()
        private var playing = false
        private var visible = false
        private var surfaceHeld = false
        private var fadeAlpha = 0f
        private var lastFrameMs = 0L
        private var hueShift = 0f
        private var drawing = false

        private val drawRunnable = object : Runnable {
            override fun run() {
                if (!visible) {
                    drawing = false
                    return
                }
                stepAndDraw()
                if (playing || fadeAlpha > 0f) {
                    handler.postDelayed(this, 16)
                } else {
                    drawing = false
                    releaseSurfaceIfHeld()
                }
            }
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            scope.launch {
                combine(
                    Settings(applicationContext).prefs,
                    PlayerState.isPlaying,
                ) { p, isPlaying -> p to isPlaying }.collect { (p, isPlaying) ->
                    prefs = p
                    playing = isPlaying
                    syncSurface()
                    if (visible && playing) startDrawing()
                }
            }
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            if (visible) {
                syncSurface()
                if (playing) startDrawing() else stepAndDraw()
            } else {
                handler.removeCallbacks(drawRunnable)
                drawing = false
                releaseSurfaceIfHeld()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(drawRunnable)
            drawing = false
            releaseSurfaceIfHeld()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            handler.removeCallbacks(drawRunnable)
            releaseSurfaceIfHeld()
            scope.cancel()
            super.onDestroy()
        }

        private fun enabledHere(): Boolean =
            prefs.visualizerEnabled && prefs.visualizerWallpaper

        private fun syncSurface() {
            if (visible && enabledHere() && playing && !surfaceHeld) {
                VisualizerBus.acquireSurface()
                surfaceHeld = true
            } else if ((!visible || !enabledHere()) && surfaceHeld) {
                releaseSurfaceIfHeld()
            }
        }

        private fun releaseSurfaceIfHeld() {
            if (surfaceHeld) {
                VisualizerBus.releaseSurface()
                surfaceHeld = false
            }
        }

        private fun startDrawing() {
            if (drawing) return
            drawing = true
            lastFrameMs = 0L
            handler.post(drawRunnable)
        }

        private fun stepAndDraw() {
            val now = System.currentTimeMillis()
            val dtMs = if (lastFrameMs == 0L) 16f
            else (now - lastFrameMs).toFloat().coerceIn(1f, 50f)
            lastFrameMs = now
            val speedPct = prefs.visualizerSpeedPct.coerceIn(50, 200)
            if (prefs.visualizerColorMode == VisualizerColorMode.AUTO_RGB) {
                hueShift = (hueShift +
                    dtMs * 360f / (12000f * 100f / speedPct)) % 360f
            }
            fadeAlpha = if (playing && enabledHere()) {
                (fadeAlpha + dtMs / 320f).coerceAtMost(1f)
            } else {
                (fadeAlpha - dtMs / 320f).coerceAtLeast(0f)
            }
            val target = if (playing && enabledHere()) {
                VisualizerBus.levels.value
            } else {
                EMPTY
            }
            val attack = 1f - exp(-dtMs / 12f)
            val release = 1f - exp(-dtMs / 70f)
            for (i in displayed.indices) {
                val t = if (i < target.size) target[i] else 0f
                val rate = if (t > displayed[i]) attack else release
                displayed[i] += (t - displayed[i]) * rate
            }
            draw()
        }

        private fun draw() {
            val holder = surfaceHolder ?: return
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas() ?: return
                canvas.drawColor(BACKGROUND)
                if (!enabledHere() || fadeAlpha <= 0f) return
                val width = canvas.width.toFloat()
                val height = canvas.height.toFloat()
                if (width == 0f || height == 0f) return
                val maxBarHeight = minOf(
                    height * 0.45f,
                    (190f * prefs.visualizerSizePct / 100f) *
                        resources.displayMetrics.density,
                )
                val speedPct = prefs.visualizerSpeedPct.coerceIn(50, 200)
                val exponent = 1.4f - (speedPct - 50) / 150f * 0.8f
                val slot = width / displayed.size
                displayed.forEachIndexed { index, raw ->
                    val level = raw.coerceIn(0f, 1f).pow(exponent)
                    if (level < 0.02f) return@forEachIndexed
                    paint.color = if (
                        prefs.visualizerColorMode ==
                        VisualizerColorMode.AUTO_RGB
                    ) {
                        Color.HSVToColor(
                            floatArrayOf(
                                (hueShift +
                                    VisualizerBandMap.distanceFromCenter(
                                        index, displayed.size,
                                    ) * 360f / displayed.size) % 360f,
                                0.65f, 0.9f,
                            ),
                        )
                    } else {
                        STATIC_COLOR
                    }
                    val baseAlpha = (255f *
                        prefs.visualizerOpacityPct.coerceIn(5, 100) /
                        100f * fadeAlpha).toInt()
                    val barWidth = slot * when (prefs.visualizerStyle) {
                        VisualizerStyle.BEAM -> 0.50f
                        VisualizerStyle.BOX -> 0.72f
                    }
                    val barHeight = (level * maxBarHeight).coerceAtLeast(3f)
                    if (VisualizerBandMap.isBassEdge(index, displayed.size) &&
                        level > 0.35f
                    ) {
                        paint.alpha = (baseAlpha * 0.45f * level).toInt()
                        rect.set(
                            index * slot, height - barHeight,
                            (index + 1) * slot, height,
                        )
                        canvas.drawRoundRect(rect, slot / 2, slot / 2, paint)
                    }
                    paint.alpha = baseAlpha
                    val left = index * slot + (slot - barWidth) / 2
                    rect.set(left, height - barHeight, left + barWidth, height)
                    canvas.drawRoundRect(
                        rect, barWidth / 2, barWidth / 2, paint,
                    )
                }
            } catch (_: Exception) {
                // Surface can vanish mid-draw; next frame recovers.
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }
    }

    private companion object {
        val EMPTY = FloatArray(VisualizerBus.BAR_COUNT)
        const val BACKGROUND = 0xFF10110F.toInt()
        const val STATIC_COLOR = 0xFFD7FA77.toInt()
    }
}
