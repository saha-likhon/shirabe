package com.sahalikhon.shirabe.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Exact Figma Make design tokens (inspected from the generated code,
 * 2026-12-27): near-black olive surfaces, one lime accent, saturated
 * artwork supplies the rest of the colour. AMOLED keeps true black
 * with the dark accent/text. Values marked "derived" are tonal steps
 * between the exact tokens, for container levels Figma does not name.
 */
// Dark (exact)
val BgDark = Color(0xFF10110F)
val SurfaceDark = Color(0xFF20221E)
val OutlineDark = Color(0xFF30332B)
val TextDark = Color(0xFFF4F5EF)
val TextDarkSecondary = Color(0xFFADB0A7)
val GlassDark = Color(0xFF161814)
val WaveDark = Color(0xFF454C38)
// Dark (derived tonal steps)
val BgDarkDeep = Color(0xFF0B0C0A)
val SurfaceDarkHigh = Color(0xFF262922)
val SurfaceDarkVariant = Color(0xFF2A2D26)
val TextDarkTertiary = Color(0xFF7E8276)

// Light (exact)
val BgLight = Color(0xFFFAFBF6)
val SurfaceLight = Color(0xFFE9EDE3)
val OutlineLight = Color(0xFFD7DCCF)
val TextLight = Color(0xFF191D16)
val TextLightSecondary = Color(0xFF52594B)
val GlassLight = Color(0xFFF6F8EF)
val WaveLight = Color(0xFFB8C1AC)
// Light (derived tonal steps)
val SurfaceLightVariant = Color(0xFFDFE5D5)

// Accent (exact): dark lime fill; light theme splits fill vs mark/text
// so small text/icons keep contrast on the pale background.
val Accent = Color(0xFFD7FA77)
val OnAccent = Color(0xFF171F0B)
val AccentFillLight = Color(0xFFCBE96B)
val AccentOnLight = Color(0xFF426119)
val OnAccentLight = Color(0xFF1D2C09)
// Accent containers (derived tonal steps)
val AccentHover = Color(0xFFE4FC9B)
val AccentContainerDark = Color(0xFF39431F)
val AccentContainerLight = Color(0xFFDCEFBB)
val OnAccentContainerDark = Color(0xFFEAF7C8)
val OnAccentContainerLight = Color(0xFF2C4700)

val ErrorDark = Color(0xFFFFB4AB)
val ErrorLight = Color(0xFFB3261E)

/**
 * Widget fallback palette as raw ARGB ints (RemoteViews cannot use
 * Compose colours). These match the olive-lime widget layout exactly
 * and are used below Android 12, where system dynamic/wallpaper
 * colours do not exist; on API 31+ the widget provider resolves the
 * system accent/neutral tones instead.
 */
object WidgetPalette {
    val TITLE = 0xFFF2F5E9.toInt()
    val ARTIST = 0xFFB9C4A8.toInt()
    val ACCENT = 0xFFD7FA77.toInt()
    val ICON = 0xFFF2F5E9.toInt()
}
