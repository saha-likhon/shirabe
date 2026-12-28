package com.sahalikhon.shirabe.features

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Group D UI features: Material You dynamic color (opt-in, olive-lime
 * stays the default identity), tablet / large-screen adaptive layout
 * helpers, and Material 3 Expressive shape/motion tokens.
 *
 * Everything here is safe on Android 7.0 (API 24): dynamic color is
 * only ever read behind an API 31 guard, and the layout helpers are
 * pure Compose (BoxWithConstraints), no WindowManager APIs.
 */

// ---------------------------------------------------------------------
// 10. Dynamic color toggle
// ---------------------------------------------------------------------

/** True only where Material You dynamic color exists (Android 12+). */
fun isDynamicColorAvailable(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * SharedPreferences-backed dynamic-color setting.
 *
 * Semantics: until the user touches [DynamicColorToggle] there is no
 * stored override and the caller's existing value (the DataStore
 * `dynamicColor` pref) applies, so upgrading users keep their choice.
 * Once toggled, the stored value is authoritative and is published on
 * [override] so the theme recomposes immediately, wherever the toggle
 * was placed. Default (no override, no DataStore opt-in) is OFF:
 * the olive-lime identity scheme is Shirabe's default look.
 */
object DynamicColorPrefs {
    private const val PREFS_NAME = "shirabe_ui_features"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color_override"

    private val _override = MutableStateFlow<Boolean?>(null)

    /** Stored user choice, or null if the toggle was never touched. */
    val override: StateFlow<Boolean?> = _override.asStateFlow()

    @Volatile
    private var initialised = false

    /** Load the stored override once. Cheap; safe from composition. */
    fun init(context: Context) {
        if (initialised) return
        synchronized(this) {
            if (initialised) return
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _override.value = if (prefs.contains(KEY_DYNAMIC_COLOR)) {
                prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
            } else {
                null
            }
            initialised = true
        }
    }

    /** Effective value: stored override if present, else [fallback]. */
    fun isEnabled(context: Context, fallback: Boolean = false): Boolean {
        init(context)
        return _override.value ?: fallback
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        init(context)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DYNAMIC_COLOR, enabled)
            .apply()
        _override.value = enabled
    }

    /** Drop the override, returning control to the caller's fallback. */
    fun clearOverride(context: Context) {
        init(context)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_DYNAMIC_COLOR)
            .apply()
        _override.value = null
    }
}

/**
 * Effective dynamic-color state for composition: the stored override
 * if the user ever toggled it, otherwise [fallback] (pass the
 * DataStore pref here). Recomposes when the toggle changes.
 */
@Composable
fun rememberDynamicColorEnabled(fallback: Boolean = false): Boolean {
    val context = LocalContext.current
    remember(context) { DynamicColorPrefs.init(context) }
    val override by DynamicColorPrefs.override.collectAsState()
    return override ?: fallback
}

/**
 * Ready-made settings row for dynamic color. Disabled with an
 * explanation below Android 12, where Material You does not exist;
 * the olive-lime scheme is used there regardless.
 *
 * [fallbackEnabled] should be the existing DataStore pref so the
 * switch shows the user's current effective choice before the first
 * toggle. [onChanged] lets the caller mirror the value elsewhere
 * (e.g. back into DataStore) if it wants a single record.
 */
@Composable
fun DynamicColorToggle(
    modifier: Modifier = Modifier,
    fallbackEnabled: Boolean = false,
    onChanged: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val available = isDynamicColorAvailable()
    val enabled = rememberDynamicColorEnabled(fallbackEnabled)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Dynamic color",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (available) {
                    "Use your wallpaper colors (Material You) instead of " +
                        "Shirabe's olive-lime theme."
                } else {
                    "Requires Android 12 or newer. Shirabe's olive-lime " +
                        "theme is used on this device."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Switch(
            checked = enabled && available,
            enabled = available,
            onCheckedChange = { value ->
                DynamicColorPrefs.setEnabled(context, value)
                onChanged?.invoke(value)
            },
        )
    }
}

// ---------------------------------------------------------------------
// 19. Tablet / large-screen adaptive layout helpers
// ---------------------------------------------------------------------

/**
 * Window width classes, mirroring Material 3 window size classes
 * (compact < 600dp, medium 600-839dp, expanded >= 840dp) without
 * pulling in the material3-window-size-class artifact.
 */
enum class ShirabeWindowWidthClass { Compact, Medium, Expanded }

fun windowWidthClassFor(width: Dp): ShirabeWindowWidthClass = when {
    width < 600.dp -> ShirabeWindowWidthClass.Compact
    width < 840.dp -> ShirabeWindowWidthClass.Medium
    else -> ShirabeWindowWidthClass.Expanded
}

/** Report the width class of the space actually given to this layout. */
@Composable
fun WithWindowWidthClass(
    modifier: Modifier = Modifier,
    content: @Composable (ShirabeWindowWidthClass, Dp) -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        content(windowWidthClassFor(maxWidth), maxWidth)
    }
}

/**
 * Two-pane wrapper for tablets / foldables / landscape large screens:
 * side-by-side panes at or above [breakpoint] (default the expanded
 * 840dp class), stacked single column below it.
 *
 * Pane content should size itself for both arrangements (e.g. its own
 * scroll container); in the stacked form panes get wrap height, in
 * the two-pane form they share the row height.
 */
@Composable
fun AdaptiveTwoPane(
    modifier: Modifier = Modifier,
    breakpoint: Dp = 840.dp,
    primaryWeight: Float = 0.42f,
    paneSpacing: Dp = 16.dp,
    primary: @Composable () -> Unit,
    secondary: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        if (maxWidth >= breakpoint) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(paneSpacing),
            ) {
                Box(modifier = Modifier.weight(primaryWeight)) { primary() }
                Box(modifier = Modifier.weight(1f - primaryWeight)) { secondary() }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                primary()
                Spacer(modifier = Modifier.height(paneSpacing))
                secondary()
            }
        }
    }
}

/**
 * Cap content width on large screens and centre it, so lists and
 * settings do not stretch edge-to-edge on a tablet. No-op on phones
 * narrower than [maxContentWidth].
 */
@Composable
fun AdaptiveContent(
    modifier: Modifier = Modifier,
    maxContentWidth: Dp = 840.dp,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .widthIn(max = maxContentWidth)
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        ) {
            content()
        }
    }
}

// ---------------------------------------------------------------------
// 20. Material 3 Expressive touches (identity-preserving)
// ---------------------------------------------------------------------

/**
 * Expressive shape/motion tokens. Deliberately restrained: the
 * olive-lime palette and the existing card radii stay, expressiveness
 * comes from one asymmetric hero shape, fully-round pills for chips /
 * transport controls, and springy (slightly under-damped) motion for
 * state changes instead of linear tweens everywhere.
 */
object ShirabeExpressive {
    /** Theme shapes: same radii as before, extra-large a touch rounder. */
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(32.dp),
    )

    /** Asymmetric hero/artwork shape, the one expressive silhouette. */
    val heroShape = RoundedCornerShape(
        topStart = 32.dp,
        topEnd = 12.dp,
        bottomEnd = 32.dp,
        bottomStart = 12.dp,
    )

    /** Chips, filter pills and transport buttons. */
    val pillShape = CircleShape

    /** Standard expressive spring: quick, with a hint of overshoot. */
    fun <T> springSpec(): SpringSpec<T> = spring(
        dampingRatio = 0.72f,
        stiffness = 380f,
    )

    /** Gentler spring for large surfaces (sheets, player expand). */
    fun <T> gentleSpringSpec(): SpringSpec<T> = spring(
        dampingRatio = 0.85f,
        stiffness = 220f,
    )

    /** Emphasised tween for fades / colour changes. */
    fun <T> emphasizedTween(durationMs: Int = 300): TweenSpec<T> = tween(
        durationMillis = durationMs,
        easing = FastOutSlowInEasing,
    )
}

// ---------------------------------------------------------------------
// Safe haptics (Android 7-safe vibration)
// ---------------------------------------------------------------------

/**
 * Short haptic tick that works on every supported Android version:
 * VibratorManager on API 31+, VibrationEffect on API 26-30, and the
 * deprecated timed vibrate below that. Needs the VIBRATE permission
 * (declared in the manifest). Never throws.
 */
object ShirabeHaptics {
    fun tick(context: Context, durationMs: Long = 18L) {
        runCatching {
            val vibrator: Vibrator? = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                context.getSystemService(VibratorManager::class.java)
                    ?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() != true) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(
                        durationMs,
                        VibrationEffect.DEFAULT_AMPLITUDE,
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        }
    }
}
