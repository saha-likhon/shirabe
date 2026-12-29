package com.sahalikhon.shirabe.features

import android.content.Context
import androidx.annotation.ChecksSdkIntAtLeast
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow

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
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
fun isDynamicColorAvailable(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * High-contrast switch colours for every toggle in the app. The
 * Material defaults washed out to grey on Shirabe's tinted light
 * surfaces (thumb invisible when off); checked = solid primary,
 * unchecked = outlined track with a clearly visible thumb.
 */
@Composable
fun shirabeSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
    disabledCheckedThumbColor = MaterialTheme.colorScheme.onPrimary,
    disabledCheckedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
    disabledUncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
    disabledUncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
    disabledUncheckedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
)

/**
 * Dynamic color has ONE store: the DataStore `dynamicColor` pref in
 * Settings. (Earlier builds also kept a SharedPreferences override
 * that won over DataStore, which made backup restore appear to do
 * nothing; the toggle always mirrored into DataStore, so no choice
 * is lost by dropping the override.) The theme and the widget both
 * read that single pref.
 */

/**
 * Ready-made settings row for dynamic color. Disabled with an
 * explanation below Android 12, where Material You does not exist;
 * the olive-lime scheme is used there regardless. [enabled] is the
 * DataStore pref; [onChanged] writes it back.
 */
@Composable
fun DynamicColorToggle(
    modifier: Modifier = Modifier,
    enabled: Boolean = false,
    onChanged: (Boolean) -> Unit = {},
) {
    val available = isDynamicColorAvailable()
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
            onCheckedChange = onChanged,
            colors = shirabeSwitchColors(),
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
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(paneSpacing),
            ) {
                Box(
                    modifier = Modifier
                        .weight(primaryWeight)
                        .fillMaxHeight(),
                ) { primary() }
                Box(
                    modifier = Modifier
                        .weight(1f - primaryWeight)
                        .fillMaxHeight(),
                ) { secondary() }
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
        extraSmall = RoundedCornerShape(10.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(36.dp),
    )

    /** Expressive card silhouette used across Atelier/home/player. */
    val cardShape = RoundedCornerShape(
        topStart = 28.dp, topEnd = 10.dp,
        bottomEnd = 28.dp, bottomStart = 10.dp,
    )
    val blobShape = RoundedCornerShape(
        topStart = 36.dp, topEnd = 14.dp,
        bottomEnd = 36.dp, bottomStart = 14.dp,
    )

    /** Asymmetric hero/artwork shape, the one expressive silhouette. */
    val heroShape = RoundedCornerShape(
        topStart = 28.dp,
        topEnd = 10.dp,
        bottomEnd = 28.dp,
        bottomStart = 10.dp,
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
