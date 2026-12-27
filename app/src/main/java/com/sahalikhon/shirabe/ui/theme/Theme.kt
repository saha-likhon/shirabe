package com.sahalikhon.shirabe.ui.theme

import android.app.Activity
import android.os.Build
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
import com.sahalikhon.shirabe.data.CompanionTheme
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.ThemeMode

/**
 * Original companion color schemes. Each companion is a palette, not a copy of
 * any existing app: MINT (brand mint/lavender), LAVENDER (soft violet),
 * STARLIGHT (gold on deep indigo), ROSE (warm pink/cream).
 */
private data class CompanionPalette(
    val primaryLight: Color,
    val primaryDark: Color,
    val secondaryLight: Color,
    val secondaryDark: Color,
    val tertiary: Color,
    val bgLight: Color,
    val bgDark: Color,
    val containerLight: Color,
    val containerDark: Color,
)

private fun palette(companion: CompanionTheme): CompanionPalette = when (companion) {
    CompanionTheme.MINT -> CompanionPalette(
        primaryLight = MintDark, primaryDark = Mint,
        secondaryLight = LavenderDeep, secondaryDark = Lavender,
        tertiary = StarGold,
        bgLight = Color(0xFFF6F3FC), bgDark = Color(0xFF14121D),
        containerLight = MintLight, containerDark = MintDark,
    )
    CompanionTheme.LAVENDER -> CompanionPalette(
        primaryLight = Color(0xFF6A57B8), primaryDark = Color(0xFFC9BDF5),
        secondaryLight = Color(0xFF8E7CC3), secondaryDark = Color(0xFFD9CFF2),
        tertiary = Color(0xFFF2B8C6),
        bgLight = Color(0xFFF7F4FD), bgDark = Color(0xFF17131F),
        containerLight = Color(0xFFE4DCF8), containerDark = Color(0xFF3D3266),
    )
    CompanionTheme.STARLIGHT -> CompanionPalette(
        primaryLight = Color(0xFF9A6B12), primaryDark = StarGold,
        secondaryLight = Color(0xFF44548F), secondaryDark = Color(0xFFB9C4EE),
        tertiary = Color(0xFF7FC8BC),
        bgLight = Color(0xFFFFFBF0), bgDark = Color(0xFF10131F),
        containerLight = Color(0xFFF7E3B0), containerDark = Color(0xFF5C4712),
    )
    CompanionTheme.ROSE -> CompanionPalette(
        primaryLight = Color(0xFFB03A5B), primaryDark = Color(0xFFF2A7BC),
        secondaryLight = Color(0xFF9C5B70), secondaryDark = Color(0xFFE8C3CF),
        tertiary = Color(0xFF8FC1A9),
        bgLight = Color(0xFFFFF6F7), bgDark = Color(0xFF1D1216),
        containerLight = Color(0xFFF9DCE4), containerDark = Color(0xFF5E2438),
    )
}

private fun companionScheme(companion: CompanionTheme, dark: Boolean): ColorScheme {
    val p = palette(companion)
    return if (dark) {
        darkColorScheme(
            primary = p.primaryDark,
            onPrimary = Color(0xFF14121D),
            primaryContainer = p.containerDark,
            onPrimaryContainer = Color.White,
            secondary = p.secondaryDark,
            onSecondary = Color(0xFF1E1A2E),
            secondaryContainer = p.containerDark,
            onSecondaryContainer = Color.White,
            tertiary = p.tertiary,
            onTertiary = InkOnLight,
            background = p.bgDark,
            onBackground = InkOnDark,
            surface = p.bgDark,
            onSurface = InkOnDark,
            surfaceVariant = p.containerDark.copy(alpha = 0.55f),
            onSurfaceVariant = Color(0xFFD8D2E8),
        )
    } else {
        lightColorScheme(
            primary = p.primaryLight,
            onPrimary = Color.White,
            primaryContainer = p.containerLight,
            onPrimaryContainer = InkOnLight,
            secondary = p.secondaryLight,
            onSecondary = Color.White,
            secondaryContainer = p.containerLight,
            onSecondaryContainer = InkOnLight,
            tertiary = p.tertiary,
            onTertiary = InkOnLight,
            background = p.bgLight,
            onBackground = InkOnLight,
            surface = p.bgLight,
            onSurface = InkOnLight,
            surfaceVariant = p.containerLight.copy(alpha = 0.7f),
            onSurfaceVariant = Color(0xFF4A4458),
        )
    }
}

private fun ColorScheme.asAmoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color(0xFF121212),
    onBackground = Color.White,
    onSurface = Color.White,
)

/**
 * Full theme from user prefs: [ThemeMode] (SYSTEM/LIGHT/DARK/AMOLED pure
 * black), Material You dynamic color, and the chosen companion palette.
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
        else -> companionScheme(prefs.companion, dark)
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
    MaterialTheme(colorScheme = scheme, content = content)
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
