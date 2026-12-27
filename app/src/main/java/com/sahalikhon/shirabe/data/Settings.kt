package com.sahalikhon.shirabe.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "shirabe_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }
enum class CompanionTheme { MINT, LAVENDER, STARLIGHT, ROSE }

/** All user settings + sign-in cookies, on-device only (DataStore). */
class Settings(private val context: Context) {

    data class Prefs(
        val themeMode: ThemeMode = ThemeMode.SYSTEM,
        val dynamicColor: Boolean = false,
        val companion: CompanionTheme = CompanionTheme.MINT,
        val language: String = "en", // "en" or "bn"
        val wifiOnlyDownloads: Boolean = false,
        val visualizerEnabled: Boolean = false,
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
        val language = stringPreferencesKey("language")
        val wifiOnly = booleanPreferencesKey("wifi_only_downloads")
        val visualizer = booleanPreferencesKey("visualizer")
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
            language = p[Keys.language] ?: "en",
            wifiOnlyDownloads = p[Keys.wifiOnly] ?: false,
            visualizerEnabled = p[Keys.visualizer] ?: false,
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
    suspend fun setLanguage(v: String) = edit { it[Keys.language] = v }
    suspend fun setWifiOnly(v: Boolean) = edit { it[Keys.wifiOnly] = v }
    suspend fun setVisualizer(v: Boolean) = edit { it[Keys.visualizer] = v }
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
