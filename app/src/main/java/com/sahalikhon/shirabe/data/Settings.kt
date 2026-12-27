package com.sahalikhon.shirabe.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "shirabe_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }
enum class CompanionTheme { MINT, LAVENDER, STARLIGHT, ROSE }
enum class VisualizerStyle { BEAM, BOX }
enum class VisualizerColorMode { STATIC, AUTO_RGB }
enum class LibrarySource { ALL, INTERNAL, SD_CARD, FOLDERS }

/** All user settings + sign-in cookies, on-device only (DataStore). */
class Settings(private val context: Context) {

    data class Prefs(
        val themeMode: ThemeMode = ThemeMode.SYSTEM,
        val dynamicColor: Boolean = false,
        val companion: CompanionTheme = CompanionTheme.MINT,
        val wifiOnlyDownloads: Boolean = false,
        val visualizerEnabled: Boolean = true,
        val visualizerStyle: VisualizerStyle = VisualizerStyle.BOX,
        val visualizerColorMode: VisualizerColorMode = VisualizerColorMode.STATIC,
        val visualizerSizePct: Int = 100, // 50..200
        val visualizerSpeedPct: Int = 100, // 50..200
        val floatingVisualizer: Boolean = false,
        val lockScreenPlayer: Boolean = false,
        val liquidGlass: Boolean = false,
        val companionThemeUi: Boolean = false,
        val companionBgOpacity: Float = 0.4f,
        val launcherIcon: String = "default",
        val autoUpdateCheck: Boolean = true,
        val lastUpdateCheckMs: Long = 0L,
        val librarySource: LibrarySource = LibrarySource.ALL,
        val selectedFoldersOnly: Boolean = false,
        val libraryFolders: String = "", // newline-separated SAF tree URIs
        val pitchSemitones: Int = 0, // -12..12
        val preampDb: Float = 0f, // -12..12
        val loudness: Int = 0, // 0..1000
        val eqCustomPresets: String = "", // name=bands;name=bands
        val eqEnabled: Boolean = false,
        val eqPreset: Int = 0,
        val eqBands: String = "", // comma-separated millibels
        val bassBoost: Int = 0, // 0..1000
        val virtualizer: Int = 0, // 0..1000
        val playbackSpeed: Float = 1f,
        val cookie: String = "",
        val accountName: String = "",
    )

    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val companion = stringPreferencesKey("companion")
        val wifiOnly = booleanPreferencesKey("wifi_only_downloads")
        val visualizer = booleanPreferencesKey("visualizer")
        val visualizerStyle = stringPreferencesKey("visualizer_style")
        val visualizerColorMode = stringPreferencesKey("visualizer_color_mode")
        val visualizerSizePct = intPreferencesKey("visualizer_size_pct")
        val visualizerSpeedPct = intPreferencesKey("visualizer_speed_pct")
        val floatingVisualizer = booleanPreferencesKey("floating_visualizer")
        val lockScreenPlayer = booleanPreferencesKey("lock_screen_player")
        val liquidGlass = booleanPreferencesKey("liquid_glass")
        val companionThemeUi = booleanPreferencesKey("companion_theme_ui")
        val companionBgOpacity = floatPreferencesKey("companion_bg_opacity")
        val launcherIcon = stringPreferencesKey("launcher_icon")
        val autoUpdateCheck = booleanPreferencesKey("auto_update_check")
        val lastUpdateCheckMs = longPreferencesKey("last_update_check_ms")
        val librarySource = stringPreferencesKey("library_source")
        val selectedFoldersOnly = booleanPreferencesKey("selected_folders_only")
        val libraryFolders = stringPreferencesKey("library_folders")
        val pitchSemitones = intPreferencesKey("pitch_semitones")
        val preampDb = floatPreferencesKey("preamp_db")
        val loudness = intPreferencesKey("loudness")
        val eqCustomPresets = stringPreferencesKey("eq_custom_presets")
        val eqEnabled = booleanPreferencesKey("eq_enabled")
        val eqPreset = intPreferencesKey("eq_preset")
        val eqBands = stringPreferencesKey("eq_bands")
        val bassBoost = intPreferencesKey("bass_boost")
        val virtualizer = intPreferencesKey("virtualizer")
        val speed = floatPreferencesKey("playback_speed")
        val cookie = stringPreferencesKey("yt_cookie")
        val accountName = stringPreferencesKey("account_name")
    }

    val prefs: Flow<Prefs> = context.dataStore.data.map { p ->
        Prefs(
            themeMode = runCatching { ThemeMode.valueOf(p[Keys.themeMode] ?: "SYSTEM") }
                .getOrDefault(ThemeMode.SYSTEM),
            dynamicColor = p[Keys.dynamicColor] ?: false,
            companion = runCatching { CompanionTheme.valueOf(p[Keys.companion] ?: "MINT") }
                .getOrDefault(CompanionTheme.MINT),
            wifiOnlyDownloads = p[Keys.wifiOnly] ?: false,
            visualizerEnabled = p[Keys.visualizer] ?: true,
            visualizerStyle = runCatching { VisualizerStyle.valueOf(p[Keys.visualizerStyle] ?: "BOX") }.getOrDefault(VisualizerStyle.BOX),
            visualizerColorMode = runCatching { VisualizerColorMode.valueOf(p[Keys.visualizerColorMode] ?: "STATIC") }.getOrDefault(VisualizerColorMode.STATIC),
            visualizerSizePct = (p[Keys.visualizerSizePct] ?: 100).coerceIn(50, 200),
            visualizerSpeedPct = (p[Keys.visualizerSpeedPct] ?: 100).coerceIn(50, 200),
            floatingVisualizer = p[Keys.floatingVisualizer] ?: false,
            lockScreenPlayer = p[Keys.lockScreenPlayer] ?: false,
            liquidGlass = p[Keys.liquidGlass] ?: false,
            companionThemeUi = p[Keys.companionThemeUi] ?: false,
            companionBgOpacity = (p[Keys.companionBgOpacity] ?: 0.4f).coerceIn(0f, 1f),
            launcherIcon = p[Keys.launcherIcon] ?: "default",
            autoUpdateCheck = p[Keys.autoUpdateCheck] ?: true,
            lastUpdateCheckMs = p[Keys.lastUpdateCheckMs] ?: 0L,
            librarySource = runCatching { LibrarySource.valueOf(p[Keys.librarySource] ?: "ALL") }.getOrDefault(LibrarySource.ALL),
            selectedFoldersOnly = p[Keys.selectedFoldersOnly] ?: false,
            libraryFolders = p[Keys.libraryFolders] ?: "",
            pitchSemitones = (p[Keys.pitchSemitones] ?: 0).coerceIn(-12, 12),
            preampDb = (p[Keys.preampDb] ?: 0f).coerceIn(-12f, 12f),
            loudness = (p[Keys.loudness] ?: 0).coerceIn(0, 1000),
            eqCustomPresets = p[Keys.eqCustomPresets] ?: "",
            eqEnabled = p[Keys.eqEnabled] ?: false,
            eqPreset = p[Keys.eqPreset] ?: 0,
            eqBands = p[Keys.eqBands] ?: "",
            bassBoost = p[Keys.bassBoost] ?: 0,
            virtualizer = p[Keys.virtualizer] ?: 0,
            playbackSpeed = p[Keys.speed] ?: 1f,
            cookie = p[Keys.cookie] ?: "",
            accountName = p[Keys.accountName] ?: "",
        )
    }

    suspend fun current(): Prefs = prefs.first()

    suspend fun setThemeMode(v: ThemeMode) = edit { it[Keys.themeMode] = v.name }
    suspend fun setDynamicColor(v: Boolean) = edit { it[Keys.dynamicColor] = v }
    suspend fun setCompanion(v: CompanionTheme) = edit { it[Keys.companion] = v.name }
    suspend fun setWifiOnly(v: Boolean) = edit { it[Keys.wifiOnly] = v }
    suspend fun setVisualizer(v: Boolean) = edit { it[Keys.visualizer] = v }
    suspend fun setVisualizerStyle(v: VisualizerStyle) = edit { it[Keys.visualizerStyle] = v.name }
    suspend fun setVisualizerColorMode(v: VisualizerColorMode) = edit { it[Keys.visualizerColorMode] = v.name }
    suspend fun setVisualizerSizePct(v: Int) = edit { it[Keys.visualizerSizePct] = v.coerceIn(50, 200) }
    suspend fun setVisualizerSpeedPct(v: Int) = edit { it[Keys.visualizerSpeedPct] = v.coerceIn(50, 200) }
    suspend fun setFloatingVisualizer(v: Boolean) = edit { it[Keys.floatingVisualizer] = v }
    suspend fun setLockScreenPlayer(v: Boolean) = edit { it[Keys.lockScreenPlayer] = v }
    suspend fun setLiquidGlass(v: Boolean) = edit { it[Keys.liquidGlass] = v }
    suspend fun setCompanionThemeUi(v: Boolean) = edit { it[Keys.companionThemeUi] = v }
    suspend fun setCompanionBgOpacity(v: Float) = edit { it[Keys.companionBgOpacity] = v.coerceIn(0f, 1f) }
    suspend fun setLauncherIcon(v: String) = edit { it[Keys.launcherIcon] = v }
    suspend fun setAutoUpdateCheck(v: Boolean) = edit { it[Keys.autoUpdateCheck] = v }
    suspend fun setLastUpdateCheckMs(v: Long) = edit { it[Keys.lastUpdateCheckMs] = v }
    suspend fun setLibrarySource(v: LibrarySource) = edit { it[Keys.librarySource] = v.name }
    suspend fun setSelectedFoldersOnly(v: Boolean) = edit { it[Keys.selectedFoldersOnly] = v }
    suspend fun setLibraryFolders(v: String) = edit { it[Keys.libraryFolders] = v }
    suspend fun setPitchSemitones(v: Int) = edit { it[Keys.pitchSemitones] = v.coerceIn(-12, 12) }
    suspend fun setPreampDb(v: Float) = edit { it[Keys.preampDb] = v.coerceIn(-12f, 12f) }
    suspend fun setLoudness(v: Int) = edit { it[Keys.loudness] = v.coerceIn(0, 1000) }
    suspend fun setEqCustomPresets(v: String) = edit { it[Keys.eqCustomPresets] = v }
    suspend fun setEqEnabled(v: Boolean) = edit { it[Keys.eqEnabled] = v }
    suspend fun setEqPreset(v: Int) = edit { it[Keys.eqPreset] = v }
    suspend fun setEqBands(v: String) = edit { it[Keys.eqBands] = v }
    suspend fun setBassBoost(v: Int) = edit { it[Keys.bassBoost] = v }
    suspend fun setVirtualizer(v: Int) = edit { it[Keys.virtualizer] = v }
    suspend fun setSpeed(v: Float) = edit { it[Keys.speed] = v }
    suspend fun setCookie(cookie: String, accountName: String) = edit {
        it[Keys.cookie] = cookie
        it[Keys.accountName] = accountName
    }
    suspend fun signOut() = edit {
        it[Keys.cookie] = ""
        it[Keys.accountName] = ""
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }
}
