package com.sahalikhon.shirabe.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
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
import androidx.core.view.WindowCompat
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.ThemeMode
import com.sahalikhon.shirabe.features.ShirabeExpressive
import com.sahalikhon.shirabe.features.isDynamicColorAvailable
import com.sahalikhon.shirabe.features.rememberDynamicColorEnabled

/**
 * Approved Figma Make design (2026-12-27): near-black olive surfaces,
 * one lime-green accent, rounded cards, glass mini-player/nav.
 * Backgrounds and surfaces are the fixed tokens in Color.kt.
 */
private fun figmaScheme(dark: Boolean): ColorScheme {
    val accent = if (dark) Accent else AccentOnLight
    return if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = OnAccent,
            primaryContainer = AccentContainerDark,
            onPrimaryContainer = OnAccentContainerDark,
            secondary = TextDarkSecondary,
            onSecondary = BgDark,
            secondaryContainer = SurfaceDarkVariant,
            onSecondaryContainer = TextDark,
            tertiary = WaveDark,
            onTertiary = TextDark,
            background = BgDark,
            onBackground = TextDark,
            surface = SurfaceDark,
            onSurface = TextDark,
            surfaceVariant = SurfaceDarkVariant,
            onSurfaceVariant = TextDarkSecondary,
            surfaceContainer = SurfaceDark,
            surfaceContainerHigh = SurfaceDarkHigh,
            surfaceContainerHighest = SurfaceDarkVariant,
            surfaceContainerLow = GlassDark,
            surfaceContainerLowest = BgDarkDeep,
            outline = OutlineDark,
            outlineVariant = OutlineDark,
            error = ErrorDark,
            onError = Color(0xFF3A0A06),
            // Remaining roles from the same tokens, so Material
            // baseline purple never leaks (snackbar, warning cards,
            // tonal elevation).
            errorContainer = Color(0xFF3A1712),
            onErrorContainer = ErrorDark,
            tertiaryContainer = SurfaceDarkVariant,
            onTertiaryContainer = TextDark,
            surfaceTint = Accent,
            inverseSurface = TextDark,
            inverseOnSurface = BgDark,
            inversePrimary = AccentOnLight,
            scrim = Color.Black,
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = AccentFillLight,
            onPrimaryContainer = OnAccentLight,
            secondary = TextLightSecondary,
            onSecondary = Color.White,
            secondaryContainer = SurfaceLightVariant,
            onSecondaryContainer = TextLight,
            tertiary = WaveLight,
            onTertiary = TextLight,
            background = BgLight,
            onBackground = TextLight,
            surface = SurfaceLight,
            onSurface = TextLight,
            surfaceVariant = SurfaceLightVariant,
            onSurfaceVariant = TextLightSecondary,
            surfaceContainer = SurfaceLight,
            surfaceContainerHigh = SurfaceLightVariant,
            surfaceContainerHighest = SurfaceLightVariant,
            surfaceContainerLow = GlassLight,
            surfaceContainerLowest = BgLight,
            outline = OutlineLight,
            outlineVariant = OutlineLight,
            error = ErrorLight,
            onError = Color.White,
            errorContainer = Color(0xFFF9DEDC),
            onErrorContainer = Color(0xFF410E0B),
            tertiaryContainer = SurfaceLightVariant,
            onTertiaryContainer = TextLight,
            surfaceTint = AccentOnLight,
            inverseSurface = TextLight,
            inverseOnSurface = BgLight,
            inversePrimary = Accent,
            scrim = Color.Black,
        )
    }
}

private fun ColorScheme.asAmoled(): ColorScheme = copy(
    background = Color.Black,
    // Cards/mini-player/nav keep a whisper of olive so they separate
    // from the true-black background; only the background is pure.
    surface = GlassDark,
    surfaceVariant = GlassDark,
    surfaceContainer = BgDarkDeep,
    surfaceContainerHigh = GlassDark,
    surfaceContainerHighest = SurfaceDark,
    surfaceContainerLow = GlassDark,
    surfaceContainerLowest = Color.Black,
    onBackground = TextDark,
    onSurface = TextDark,
)

/**
 * Full theme from user prefs: [ThemeMode] (SYSTEM/LIGHT/DARK/AMOLED true
 * black) on the approved Figma tokens; Material You dynamic color
 * remains opt-in.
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
    // Dynamic color is opt-in (olive-lime is the default identity).
    // The UiFeatures toggle's SharedPreferences override wins once the
    // user has touched it; until then the DataStore pref applies, so
    // existing opt-ins survive the upgrade. API 31+ only: below that
    // Material You does not exist and the Figma scheme is used.
    val dynamicColor = rememberDynamicColorEnabled(fallback = prefs.dynamicColor)
    var scheme = when {
        dynamicColor && isDynamicColorAvailable() ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> figmaScheme(dark)
    }
    if (prefs.themeMode == ThemeMode.AMOLED) {
        // True-black background either way; with dynamic color on, the
        // wallpaper accents survive on top of the black surfaces
        // instead of the toggle appearing to do nothing in AMOLED.
        scheme = if (dynamicColor && isDynamicColorAvailable()) {
            dynamicDarkColorScheme(context).asAmoled()
        } else {
            figmaScheme(dark = true).asAmoled()
        }
    }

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
        typography = ShirabeTypography,
        // Material 3 Expressive shape tokens (identity radii kept,
        // extra-large a touch rounder); see ShirabeExpressive.
        shapes = ShirabeExpressive.shapes,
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
