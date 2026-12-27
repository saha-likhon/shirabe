package com.sahalikhon.shirabe.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.sahalikhon.shirabe.data.CompanionTheme
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.ThemeMode

/**
 * Approved Stitch design (2026-12-27): mature dark premium / clean light,
 * flat Material You, 12dp corners, one muted teal accent. The companion
 * choice is a subtle optional accent only — backgrounds and surfaces are
 * the fixed tokens in Color.kt for every companion.
 */
private fun accentFor(companion: CompanionTheme): Color = when (companion) {
    CompanionTheme.MINT -> Accent
    CompanionTheme.LAVENDER -> AccentLavender
    CompanionTheme.STARLIGHT -> AccentStarlight
    CompanionTheme.ROSE -> AccentRose
}

private fun stitchScheme(companion: CompanionTheme, dark: Boolean): ColorScheme {
    val accent = accentFor(companion)
    return if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = OnAccent,
            primaryContainer = AccentContainerDark,
            onPrimaryContainer = Color(0xFFB9EAE2),
            secondary = TextDarkSecondary,
            onSecondary = BgDark,
            secondaryContainer = SurfaceDarkVariant,
            onSecondaryContainer = TextDark,
            tertiary = accent,
            onTertiary = OnAccent,
            background = BgDark,
            onBackground = TextDark,
            surface = SurfaceDark,
            onSurface = TextDark,
            surfaceVariant = SurfaceDarkVariant,
            onSurfaceVariant = TextDarkSecondary,
            surfaceContainer = SurfaceDark,
            surfaceContainerHigh = SurfaceDarkHigh,
            surfaceContainerHighest = SurfaceDarkVariant,
            surfaceContainerLow = Color(0xFF15181E),
            surfaceContainerLowest = BgDarkDeep,
            outline = OutlineDark,
            outlineVariant = Color(0xFF242934),
            error = ErrorDark,
            onError = Color(0xFF2B0B0B),
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = AccentContainerLight,
            onPrimaryContainer = Color(0xFF0E3A34),
            secondary = TextLightSecondary,
            onSecondary = Color.White,
            secondaryContainer = SurfaceLightVariant,
            onSecondaryContainer = TextLight,
            tertiary = accent,
            onTertiary = Color.White,
            background = BgLight,
            onBackground = TextLight,
            surface = SurfaceLight,
            onSurface = TextLight,
            surfaceVariant = SurfaceLightVariant,
            onSurfaceVariant = TextLightSecondary,
            surfaceContainer = SurfaceLight,
            surfaceContainerHigh = SurfaceLightVariant,
            surfaceContainerHighest = Color(0xFFE8EAEE),
            surfaceContainerLow = BgLight,
            surfaceContainerLowest = SurfaceLight,
            outline = OutlineLight,
            outlineVariant = Color(0xFFECEEF1),
            error = ErrorLight,
            onError = Color.White,
        )
    }
}

private fun ColorScheme.asAmoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color(0xFF12151B),
    surfaceContainer = Color(0xFF0B0D11),
    surfaceContainerHigh = Color(0xFF15181E),
    surfaceContainerHighest = Color(0xFF1A1D24),
    surfaceContainerLow = Color.Black,
    surfaceContainerLowest = Color.Black,
    onBackground = TextDark,
    onSurface = TextDark,
)

/**
 * Full theme from user prefs: [ThemeMode] (SYSTEM/LIGHT/DARK/AMOLED true
 * black) on the approved Stitch tokens; Material You dynamic color and
 * the companion accent remain opt-in.
 */
@Composable
fun ShirabeTheme(
    prefs: Settings.Prefs,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (prefs.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val context = LocalContext.current
    var scheme = when {
        prefs.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> stitchScheme(prefs.companion, dark)
    }
    if (prefs.themeMode == ThemeMode.AMOLED) scheme = scheme.asAmoled()

    // System bars follow the theme: without this the nav bar stayed
    // light (dark icons on light scrim) in Dark/AMOLED. Edge-to-edge is
    // on, so appearance flags decide icon colour; bar colours are set
    // too for pre-Android-15 and gesture/3-button nav. AMOLED scheme
    // background is true black, so the bar is black as well.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.navigationBarColor = scheme.background.toArgb()
            @Suppress("DEPRECATION")
            window.statusBarColor = scheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightNavigationBars = !dark
                isAppearanceLightStatusBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(16.dp),
            extraLarge = RoundedCornerShape(16.dp),
        ),
        content = content,
    )
}

/** Original signature, kept so existing callers keep compiling. */
@Composable
fun ShirabeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    ShirabeTheme(
        prefs = Settings.Prefs(
            themeMode = if (darkTheme) ThemeMode.DARK else ThemeMode.LIGHT,
            dynamicColor = dynamicColor,
        ),
        content = content,
    )
}
