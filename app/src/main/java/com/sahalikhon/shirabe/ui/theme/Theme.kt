package com.sahalikhon.shirabe.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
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
/**
 * Seed-derived tonal palette per theme preset, in the spirit of
 * Google material-color-utilities (Apache-2.0) / MaterialKolor (MIT):
 * one seed colour drives primary, container and tinted surfaces.
 * Palettes are hand-tuned constants, no extra dependency.
 */
private data class AccentPalette(
    val darkPrimary: Color,
    val onDarkPrimary: Color,
    val darkContainer: Color,
    val onDarkContainer: Color,
    val lightPrimary: Color,
    val lightContainer: Color,
    val onLightContainer: Color,
    val darkBg: Color = BgDark,
    val darkSurface: Color = SurfaceDark,
    val lightBg: Color = BgLight,
    val lightSurface: Color = SurfaceLight,
)

private fun accentPalette(choice: AccentChoice): AccentPalette = when (choice) {
    // Monochrome (default): neutral chrome, colour comes from artwork.
    AccentChoice.MONOCHROME -> AccentPalette(
        Color(0xFFF4F4F5), Color(0xFF111214), Color(0xFF2C2D31),
        Color(0xFFF4F4F5), Color(0xFF111214), Color(0xFFE1E3E6),
        Color(0xFF111214),
    )
    AccentChoice.LIME -> AccentPalette(
        Accent, OnAccent, AccentContainerDark, OnAccentContainerDark,
        AccentOnLight, AccentFillLight, OnAccentLight,
    )
    // Sapphire Night: deep navy, electric ice.
    AccentChoice.SAPPHIRE -> AccentPalette(
        Color(0xFF8EBBFF), Color(0xFF0A1E42), Color(0xFF1D3A6E),
        Color(0xFFDCE9FF), Color(0xFF2456A6), Color(0xFFD3E3FF),
        Color(0xFF0A1E42),
        darkBg = Color(0xFF0A1020), darkSurface = Color(0xFF16233F), lightBg = Color(0xFFF4F8FF), lightSurface = Color(0xFFDCE8FA),
    )
    // Amethyst Smoke: smoked violet, silver lilac.
    AccentChoice.AMETHYST -> AccentPalette(
        Color(0xFFCDB4FF), Color(0xFF2A1452), Color(0xFF45306E),
        Color(0xFFEDE4FF), Color(0xFF6542A6), Color(0xFFE6DAFF),
        Color(0xFF2E1A5E),
        darkBg = Color(0xFF130F1E), darkSurface = Color(0xFF261E3D), lightBg = Color(0xFFFAF7FF), lightSurface = Color(0xFFE9E0F7),
    )
    // Solar Flare: charcoal, tangerine, gold.
    AccentChoice.SOLAR -> AccentPalette(
        Color(0xFFFF9A4D), Color(0xFF421D00), Color(0xFF6B3410),
        Color(0xFFFFE4CC), Color(0xFFA64B00), Color(0xFFFFDFC2),
        Color(0xFF4A2400),
        darkBg = Color(0xFF17110C), darkSurface = Color(0xFF2B2016), lightBg = Color(0xFFFFF8F0), lightSurface = Color(0xFFF7E4CC),
    )
    // Indigo Wave: indigo, cyan, violet glow.
    AccentChoice.INDIGO -> AccentPalette(
        Color(0xFF93A5FF), Color(0xFF141B4D), Color(0xFF2B3573),
        Color(0xFFE0E5FF), Color(0xFF3D4DB3), Color(0xFFDCE2FF),
        Color(0xFF1B2566),
        darkBg = Color(0xFF0D1024), darkSurface = Color(0xFF1C2142), lightBg = Color(0xFFF5F6FF), lightSurface = Color(0xFFDFE3FA),
    )
    // Mornye Green: Mornye seed #386A20, fresh leaf surfaces.
    AccentChoice.MORNYE_GREEN -> AccentPalette(
        Color(0xFF9FD67A), Color(0xFF17330B), Color(0xFF2E521C),
        Color(0xFFE2F5D2), Color(0xFF386A20), Color(0xFFD8EDC4),
        Color(0xFF1E3D10),
        darkBg = Color(0xFF0E140B), darkSurface = Color(0xFF1C2A16), lightBg = Color(0xFFF6FBF1), lightSurface = Color(0xFFDFEDD2),
    )
    // AMOLED Graphite: pure black, neutral graphite accent.
    AccentChoice.GRAPHITE -> AccentPalette(
        Color(0xFFC9CBC9), Color(0xFF1A1C1A), Color(0xFF343734),
        Color(0xFFEDEEED), Color(0xFF454945), Color(0xFFE0E2E0),
        Color(0xFF242624),
        darkBg = Color(0xFF000000), darkSurface = Color(0xFF141414), lightBg = Color(0xFFFAFAFA), lightSurface = Color(0xFFE8E8E8),
    )
    // Midnight Ice: navy #24293E, ice blue.
    AccentChoice.MIDNIGHT_ICE -> AccentPalette(
        Color(0xFFA8D8FF), Color(0xFF0C2438), Color(0xFF24455E),
        Color(0xFFE1F2FF), Color(0xFF2E6B96), Color(0xFFD6EDFF),
        Color(0xFF12344A),
        darkBg = Color(0xFF111522), darkSurface = Color(0xFF24293E), lightBg = Color(0xFFF3F9FF), lightSurface = Color(0xFFDCEBF7),
    )
    // Teal Lagoon: deep teal seed #39656C, lagoon surfaces.
    AccentChoice.TEAL_LAGOON -> AccentPalette(
        Color(0xFF7FD1C8), Color(0xFF07302E), Color(0xFF1E4A4A),
        Color(0xFFD2F2EE), Color(0xFF39656C), Color(0xFFCDEAE6),
        Color(0xFF1E444A),
        darkBg = Color(0xFF0A1414), darkSurface = Color(0xFF17302F), lightBg = Color(0xFFF2FAF9), lightSurface = Color(0xFFD8ECE9),
    )
    // Pookie: cute soft pink, peach, lavender premium.
    AccentChoice.POOKIE -> AccentPalette(
        Color(0xFFFFB3D1), Color(0xFF4A1730), Color(0xFF5E2A44),
        // Darkened light primary: white on the old pink was
        // below 4.5:1 for button text.
        Color(0xFFFFE3EF), Color(0xFF9C3A66), Color(0xFFFFDCEB),
        Color(0xFF5E2140),
        darkBg = Color(0xFF1B1118), darkSurface = Color(0xFF32202C), lightBg = Color(0xFFFFF6F9), lightSurface = Color(0xFFFBE3EC),
    )
    // Doctor Doom: dark green cloak, steel silver, gold (colours only).
    AccentChoice.DOCTOR_DOOM -> AccentPalette(
        Color(0xFF7FB069), Color(0xFF10240E), Color(0xFF2C4A2A),
        Color(0xFFDDEBD2), Color(0xFF2F5D33), Color(0xFFD9EAD2),
        Color(0xFF1C3A1E),
        darkBg = Color(0xFF0B120C), darkSurface = Color(0xFF1B2A1D), lightBg = Color(0xFFF4F8F1), lightSurface = Color(0xFFDDE8D6),
    )
}

private fun figmaScheme(
    dark: Boolean,
    accentChoice: AccentChoice = AccentChoice.MONOCHROME,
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
            onSecondary = palette.darkBg,
            // Container/variant/outline steps derive from THIS
            // pack's surfaces; the fixed olive tokens here made
            // every non-Olive theme's cards olive-tinted.
            secondaryContainer = lerp(palette.darkSurface, TextDark, 0.08f),
            onSecondaryContainer = TextDark,
            // Tertiary is used as a foreground (selected points,
            // icons): the old wave tone was ~2:1 on dark surfaces.
            tertiary = lerp(palette.darkPrimary, palette.darkSurface, 0.20f),
            onTertiary = palette.onDarkPrimary,
            background = palette.darkBg,
            onBackground = TextDark,
            surface = palette.darkSurface,
            onSurface = TextDark,
            surfaceVariant = lerp(palette.darkSurface, TextDark, 0.08f),
            onSurfaceVariant = TextDarkSecondary,
            surfaceContainer = palette.darkSurface,
            surfaceContainerHigh = lerp(palette.darkSurface, TextDark, 0.05f),
            surfaceContainerHighest = lerp(palette.darkSurface, TextDark, 0.10f),
            surfaceContainerLow = lerp(palette.darkBg, palette.darkSurface, 0.5f),
            surfaceContainerLowest = palette.darkBg,
            outline = lerp(palette.darkSurface, TextDark, 0.20f),
            outlineVariant = lerp(palette.darkSurface, TextDark, 0.14f),
            error = ErrorDark,
            onError = Color(0xFF3A0A06),
            // Remaining roles from the same tokens, so Material
            // baseline purple never leaks (snackbar, warning cards,
            // tonal elevation).
            errorContainer = Color(0xFF3A1712),
            onErrorContainer = ErrorDark,
            tertiaryContainer = lerp(palette.darkSurface, TextDark, 0.08f),
            onTertiaryContainer = TextDark,
            surfaceTint = palette.darkPrimary,
            inverseSurface = TextDark,
            inverseOnSurface = palette.darkBg,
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
            secondaryContainer = lerp(palette.lightSurface, TextLight, 0.06f),
            onSecondaryContainer = TextLight,
            tertiary = palette.lightPrimary,
            onTertiary = Color.White,
            background = palette.lightBg,
            onBackground = TextLight,
            surface = palette.lightSurface,
            onSurface = TextLight,
            surfaceVariant = lerp(palette.lightSurface, TextLight, 0.06f),
            onSurfaceVariant = TextLightSecondary,
            surfaceContainer = palette.lightSurface,
            surfaceContainerHigh = lerp(palette.lightSurface, TextLight, 0.04f),
            surfaceContainerHighest = lerp(palette.lightSurface, TextLight, 0.08f),
            surfaceContainerLow = lerp(palette.lightBg, palette.lightSurface, 0.5f),
            surfaceContainerLowest = palette.lightBg,
            outline = lerp(palette.lightSurface, TextLight, 0.20f),
            outlineVariant = lerp(palette.lightSurface, TextLight, 0.14f),
            error = ErrorLight,
            onError = Color.White,
            errorContainer = Color(0xFFF9DEDC),
            onErrorContainer = Color(0xFF410E0B),
            tertiaryContainer = lerp(palette.lightSurface, TextLight, 0.06f),
            onTertiaryContainer = TextLight,
            surfaceTint = palette.lightPrimary,
            inverseSurface = TextLight,
            inverseOnSurface = palette.lightBg,
            inversePrimary = palette.darkPrimary,
            scrim = Color.Black,
        )
    }
}

private fun ColorScheme.asAmoled(
    palette: AccentPalette = accentPalette(AccentChoice.MONOCHROME),
): ColorScheme = copy(
    background = Color.Black,
    // Cards/mini-player/nav keep a whisper of the ACCENT's dark
    // surface tint so they separate from true black and the theme
    // pack still reads in AMOLED; only the background is pure.
    surface = palette.darkBg,
    surfaceVariant = palette.darkBg,
    surfaceContainer = palette.darkBg,
    surfaceContainerHigh = palette.darkSurface,
    surfaceContainerHighest = palette.darkSurface,
    surfaceContainerLow = palette.darkBg,
    surfaceContainerLowest = Color.Black,
    secondaryContainer = palette.darkSurface,
    tertiaryContainer = palette.darkSurface,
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
    coverColor: Color? = null,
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
            dynamicDarkColorScheme(context).asAmoled(palette).copy(
                primary = palette.darkPrimary,
                onPrimary = palette.onDarkPrimary,
                primaryContainer = palette.darkContainer,
                onPrimaryContainer = palette.onDarkContainer,
                surfaceTint = palette.darkPrimary,
            )
        } else {
            figmaScheme(dark = true, prefs.accentChoice)
                .asAmoled(accentPalette(prefs.accentChoice))
        }
    }

    // Cover-colour theming (opt-in, default off): the current
    // artwork's dominant colour drives the accent and lightly
    // tints the surfaces. Animated between songs; turning the
    // toggle off (coverColor = null) restores the theme pack.
    var lastCover by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(coverColor) {
        if (coverColor != null) lastCover = coverColor
    }
    val animatedCover by animateColorAsState(
        targetValue = lastCover ?: Color.Transparent,
        animationSpec = tween(600),
        label = "coverColor",
    )
    if (coverColor != null && lastCover != null) {
        scheme = scheme.withCoverColor(
            animatedCover,
            dark = dark,
            amoled = prefs.themeMode == ThemeMode.AMOLED,
        )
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
        typography = shirabeTypography(prefs.fontChoice),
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

/**
 * Recolour a scheme from cover art: the cover hue becomes the
 * accent (saturation/value normalised so text stays readable on
 * both light and dark), containers and surfaces take a light
 * tint of it. AMOLED keeps its true-black background.
 */
private fun ColorScheme.withCoverColor(
    cover: Color,
    dark: Boolean,
    amoled: Boolean,
): ColorScheme {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(
        android.graphics.Color.rgb(
            (cover.red * 255).toInt().coerceIn(0, 255),
            (cover.green * 255).toInt().coerceIn(0, 255),
            (cover.blue * 255).toInt().coerceIn(0, 255),
        ),
        hsv,
    )
    // Hue gate: a near-grey cover has no meaningful hue; forcing
    // saturation would invent a random tint. Keep the theme pack.
    if (hsv[1] < 0.18f) return this
    val accent = Color.hsv(
        hue = hsv[0],
        saturation = hsv[1].coerceIn(0.35f, 0.85f),
        value = if (dark) 0.88f else 0.52f,
    )
    // Pick by actual contrast ratio, not a luminance threshold:
    // mid-luminance accents got white text at ~2-3:1 before.
    fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }
    val darkText = Color(0xFF171F0B)
    val onAccent = if (
        contrastRatio(accent, darkText) >= contrastRatio(accent, Color.White)
    ) {
        darkText
    } else {
        Color.White
    }
    return copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = lerp(surfaceContainerHigh, accent, 0.38f),
        onPrimaryContainer = onSurface,
        surfaceTint = accent,
        background = if (amoled) {
            Color.Black
        } else {
            lerp(background, accent, if (dark) 0.10f else 0.06f)
        },
        surface = lerp(surface, accent, if (dark) 0.14f else 0.08f),
        surfaceContainer = lerp(
            surfaceContainer, accent, if (dark) 0.12f else 0.07f,
        ),
        surfaceContainerHigh = lerp(
            surfaceContainerHigh, accent, if (dark) 0.16f else 0.10f,
        ),
        surfaceContainerLow = lerp(
            surfaceContainerLow, accent, if (dark) 0.10f else 0.05f,
        ),
    )
}
