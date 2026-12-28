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
import com.sahalikhon.shirabe.data.AccentChoice
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.ThemeMode
import com.sahalikhon.shirabe.features.ShirabeExpressive
import com.sahalikhon.shirabe.features.isDynamicColorAvailable

/**
 * Approved Figma Make design (2026-12-27): near-black olive surfaces,
 * one lime-green accent, rounded cards, glass mini-player/nav.
 * Backgrounds and surfaces are the fixed tokens in Color.kt.
 */
/** One accent palette: primary for dark/light + containers. */
private data class AccentPalette(
    val darkPrimary: Color,
    val onDarkPrimary: Color,
    val darkContainer: Color,
    val onDarkContainer: Color,
    val lightPrimary: Color,
    val lightContainer: Color,
    val onLightContainer: Color,
)

private fun accentPalette(choice: AccentChoice): AccentPalette = when (choice) {
    AccentChoice.LIME -> AccentPalette(
        Accent, OnAccent, AccentContainerDark, OnAccentContainerDark,
        AccentOnLight, AccentFillLight, OnAccentLight,
    )
    AccentChoice.MINT -> AccentPalette(
        Color(0xFF7BF1C0), Color(0xFF06281A), Color(0xFF1E4634),
        Color(0xFFC8F7DE), Color(0xFF0B6B45), Color(0xFFB9EFD2),
        Color(0xFF06301F),
    )
    AccentChoice.SKY -> AccentPalette(
        Color(0xFF8FD3FF), Color(0xFF06283D), Color(0xFF1E3D52),
        Color(0xFFCFEAFF), Color(0xFF075E8F), Color(0xFFC2E6FF),
        Color(0xFF06304A),
    )
    AccentChoice.VIOLET -> AccentPalette(
        Color(0xFFCDB4FF), Color(0xFF2A1452), Color(0xFF3D2A63),
        Color(0xFFE9DFFF), Color(0xFF5B3FA8), Color(0xFFE2D6FF),
        Color(0xFF2E1A5E),
    )
    AccentChoice.ROSE -> AccentPalette(
        Color(0xFFFFB3C7), Color(0xFF471222), Color(0xFF55263A),
        Color(0xFFFFDCE6), Color(0xFF9C2B4E), Color(0xFFFFD3DF),
        Color(0xFF4A1226),
    )
    AccentChoice.AMBER -> AccentPalette(
        Color(0xFFFFD479), Color(0xFF3A2803), Color(0xFF4F3B14),
        Color(0xFFFFEBC2), Color(0xFF7A5200), Color(0xFFFFE3A3),
        Color(0xFF3D2A00),
    )
}

private fun figmaScheme(
    dark: Boolean,
    accentChoice: AccentChoice = AccentChoice.LIME,
): ColorScheme {
    val palette = accentPalette(accentChoice)
    val accent = if (dark) palette.darkPrimary else palette.lightPrimary
    return if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = palette.onDarkPrimary,
            primaryContainer = palette.darkContainer,
            onPrimaryContainer = palette.onDarkContainer,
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
            surfaceTint = palette.darkPrimary,
            inverseSurface = TextDark,
            inverseOnSurface = BgDark,
            inversePrimary = palette.lightPrimary,
            scrim = Color.Black,
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = palette.lightContainer,
            onPrimaryContainer = palette.onLightContainer,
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
            surfaceTint = palette.lightPrimary,
            inverseSurface = TextLight,
            inverseOnSurface = BgLight,
            inversePrimary = palette.darkPrimary,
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
    // Dynamic color is opt-in (olive-lime is the default identity)
    // and has a single store: the DataStore pref. API 31+ only:
    // below that Material You does not exist and the Figma scheme
    // is used.
    val dynamicColor = prefs.dynamicColor
    var scheme = when {
        dynamicColor && isDynamicColorAvailable() ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> figmaScheme(dark, prefs.accentChoice)
    }
    if (dynamicColor && isDynamicColorAvailable()) {
        // The accent choice is explicit, so it wins the primary
        // roles even over Material You (surfaces stay dynamic).
        val palette = accentPalette(prefs.accentChoice)
        scheme = scheme.copy(
            primary = if (dark) palette.darkPrimary else palette.lightPrimary,
            onPrimary = if (dark) palette.onDarkPrimary else Color.White,
            primaryContainer = if (dark) {
                palette.darkContainer
            } else {
                palette.lightContainer
            },
            onPrimaryContainer = if (dark) {
                palette.onDarkContainer
            } else {
                palette.onLightContainer
            },
            surfaceTint = if (dark) palette.darkPrimary else palette.lightPrimary,
        )
    }
    if (prefs.themeMode == ThemeMode.AMOLED) {
        // True-black background either way; with dynamic color on, the
        // wallpaper accents survive on top of the black surfaces
        // instead of the toggle appearing to do nothing in AMOLED.
        scheme = if (dynamicColor && isDynamicColorAvailable()) {
            val palette = accentPalette(prefs.accentChoice)
            dynamicDarkColorScheme(context).asAmoled().copy(
                primary = palette.darkPrimary,
                onPrimary = palette.onDarkPrimary,
                primaryContainer = palette.darkContainer,
                onPrimaryContainer = palette.onDarkContainer,
                surfaceTint = palette.darkPrimary,
            )
        } else {
            figmaScheme(dark = true, prefs.accentChoice).asAmoled()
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
