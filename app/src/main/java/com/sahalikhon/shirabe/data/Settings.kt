package com.sahalikhon.shirabe.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// Corruption handler: a damaged settings file must reset to defaults,
// never crash-loop every launch (DataStore throws CorruptionException
// on read otherwise, and prefs are read on the cold-start path).
private val Context.dataStore by preferencesDataStore(
    name = "shirabe_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }
enum class VisualizerStyle { BEAM, BOX }
enum class VisualizerColorMode { STATIC, AUTO_RGB }
enum class LibrarySource { ALL, INTERNAL, SD_CARD, FOLDERS }

/** Accent colour choice; LIME is the olive-lime identity default. */
enum class AccentChoice { LIME, SAPPHIRE, AMETHYST, SOLAR, INDIGO, MORNYE_GREEN, GRAPHITE, MIDNIGHT_ICE, TEAL_LAGOON, POOKIE, DOCTOR_DOOM }

/** App-wide font choice; DEFAULT is Jakarta headlines + Inter body. */
enum class FontChoice { DEFAULT, INTER, JAKARTA, HIND_SILIGURI, SYSTEM, SERIF, MONO }

/** Now Playing layout designs. */
enum class PlayerDesign { CLASSIC, VINYL, MINIMAL }

/** Where offline songs come from, chosen in onboarding / Settings. */
enum class MusicSourceChoice { UNDECIDED, ALL_AUDIO, FOLDER, SKIPPED }

/** All user settings + sign-in cookies, on-device only (DataStore). */
class Settings(private val context: Context) {

    data class Prefs(
        val themeMode: ThemeMode = ThemeMode.SYSTEM,
        val dynamicColor: Boolean = false,
        val wifiOnlyDownloads: Boolean = false,
        val visualizerEnabled: Boolean = false,
        val visualizerStyle: VisualizerStyle = VisualizerStyle.BOX,
        val visualizerColorMode: VisualizerColorMode = VisualizerColorMode.STATIC,
        val visualizerSizePct: Int = 100, // 50..200
        val visualizerSpeedPct: Int = 100, // 50..200
        val visualizerOpacityPct: Int = 25, // 5..100, default very light
        val floatingVisualizer: Boolean = false,
        /** Per-surface visualizer toggles (master switch still gates all). */
        val visualizerInApp: Boolean = true,
        val visualizerWallpaper: Boolean = false,
        val visualizerLock: Boolean = true,
        val lockScreenPlayer: Boolean = false,
        val liquidGlass: Boolean = false,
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
        val onboardingAccepted: Boolean = false,
        val musicSourceChoice: MusicSourceChoice = MusicSourceChoice.UNDECIDED,
        val onboardingFolderUri: String = "",
        val visitorData: String = "",
        val sponsorBlockEnabled: Boolean = true,
        val jioSaavnFallback: Boolean = true,
        val crossfadeSec: Int = 0, // 0..12, 0 = off
        val lastFmApiKey: String = "",
        /** User-supplied Bandsintown app_id for concert listings. */
        val bandsintownAppId: String = "",
        // Anonymous usage stats: ON by default, clearly disclosed in
        // Settings (not onboarding), can be turned off anytime.
        // Full payload honesty lives in Stats.kt / Settings copy.
        val anonymousStats: Boolean = true,
        val statsInstallId: String = "",
        val statsLastSentMs: Long = 0L,
        /** One-time local stats seeding done (see StatsSender). */
        val statsSeeded: Boolean = false,
        /** EQ preset identity: "builtin:<name>"/"device:<i>"/"custom:<name>", "" = Custom. */
        val eqPresetKey: String = "",
        /** Home sign-in card dismissed for good. */
        val signInCardDismissed: Boolean = false,
        // ---- Player features (group B) ----
        /** ReplayGain-style per-track volume normalization. */
        val volumeNormalization: Boolean = false,
        /** Normalization target loudness, LUFS (-23..-8). */
        val normalizationTargetDb: Float = -14f,
        /** Fade out over the last seconds of the sleep timer. */
        val sleepFadeOut: Boolean = true,
        /** Pause when headphones/Bluetooth output disconnects. */
        val pauseOnHeadphoneUnplug: Boolean = true,
        /** Resume after a headphone-unplug pause when reconnected. */
        val resumeOnHeadphonePlug: Boolean = false,
        /** On-device personalized autoplay queue extension. */
        val personalizedAutoplay: Boolean = false,
        /** Beat-synced vibration while playing. */
        val musicHaptics: Boolean = false,
        /** Music haptics strength 0..100. */
        val musicHapticsIntensity: Int = 25,
        /** Resume position for songs longer than 10 minutes. */
        val resumeLongSongs: Boolean = true,
        // ---- Player extras pack ----
        val accentChoice: AccentChoice = AccentChoice.LIME,
        val playerDesign: PlayerDesign = PlayerDesign.CLASSIC,
        /** Floating mini-player overlay over other apps. */
        val floatingMiniPlayer: Boolean = false,
        /** Last.fm scrobbling (user's own API credentials). */
        val lastFmScrobble: Boolean = false,
        val lastFmSecret: String = "",
        val lastFmSessionKey: String = "",
        /** Real backdrop blur on the Liquid Glass surfaces. */
        val frostedGlass: Boolean = false,
        /** Tint the app from the current cover art (default off). */
        val coverColorTheme: Boolean = false,
        val fontChoice: FontChoice = FontChoice.DEFAULT,
        /** App version whose What's New cards were already shown. */
        val whatsNewSeenVersion: String = "",
        // ---- Sound lab (Batch 2) ----
        /** Master preset: one tap disables every effect. */
        val masterBypass: Boolean = false,
        /** Lossless untouched path: processors bypassed. */
        val losslessMode: Boolean = false,
        val carAutoEq: Boolean = true,
        val carManual: Boolean = false,
        /** Car curve, 5 dB values (60/250/1k/4k/12k Hz). */
        val carEqCurve: String = "2,0,2,3,2",
        val carEqPresetName: String = "Road",
        val autoEqEnabled: Boolean = false,
        val autoEqName: String = "",
        val autoEqSource: String = "",
        /** Serialized AutoEq profile: preamp|TYPE:fc:gain:Q;... */
        val autoEqProfile: String = "",
        val peqEnabled: Boolean = false,
        /** Serialized PEQ bands: TYPE,fc,gain,q;... */
        val peqBands: String = "",
        /** Saved PEQ presets, one "name<TAB>bands" per line. */
        val peqPresets: String = "",
        val bassControl: Int = 0, // -100..100
        val clarityControl: Int = 0, // -100..100
        val stereoWidth: Int = 100, // 0..200 %
        val roomAmount: Int = 0, // 0..100
        /** NONE / SLOWED / SPED / EIGHT_D / SING_ALONG */
        val soundMode: String = "NONE",
        val nightEnabled: Boolean = false,
        val nightVolumePct: Int = 20, // 1..100, 1% steps
        val usbExactOutput: Boolean = false,
        // ---- Batch 3 ----
        /** Encrypted DNS (DoH) provider for app HTTP clients. */
        val dohProvider: DohProvider = DohProvider.OFF,
        /** Navidrome/Subsonic server (user's own). Password stays
         *  on-device in DataStore like the sign-in cookie; it is
         *  never logged and only sent to this server (as a salted
         *  MD5 token, per the Subsonic API). */
        val subsonicUrl: String = "",
        val subsonicUser: String = "",
        val subsonicPassword: String = "",
        /** Embed cover + lyrics into downloads when possible. */
        val embedDownloadTags: Boolean = true,
        /** Home region override ("" = auto from locale/timezone). */
        val regionOverride: String = "",
    )

    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val wifiOnly = booleanPreferencesKey("wifi_only_downloads")
        val visualizer = booleanPreferencesKey("visualizer")
        val visualizerStyle = stringPreferencesKey("visualizer_style")
        val visualizerColorMode = stringPreferencesKey("visualizer_color_mode")
        val visualizerSizePct = intPreferencesKey("visualizer_size_pct")
        val visualizerSpeedPct = intPreferencesKey("visualizer_speed_pct")
        val visualizerOpacityPct = intPreferencesKey("visualizer_opacity_pct")
        val floatingVisualizer = booleanPreferencesKey("floating_visualizer")
        val visualizerInApp = booleanPreferencesKey("visualizer_in_app")
        val visualizerWallpaper = booleanPreferencesKey("visualizer_wallpaper")
        val visualizerLock = booleanPreferencesKey("visualizer_lock")
        val lockScreenPlayer = booleanPreferencesKey("lock_screen_player")
        val liquidGlass = booleanPreferencesKey("liquid_glass")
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
        val onboardingAccepted = booleanPreferencesKey("onboarding_accepted")
        val musicSourceChoice = stringPreferencesKey("music_source_choice")
        val onboardingFolderUri = stringPreferencesKey("onboarding_folder_uri")
        val visitorData = stringPreferencesKey("yt_visitor_data")
        val sponsorBlockEnabled = booleanPreferencesKey("sponsorblock_enabled")
        val jioSaavnFallback = booleanPreferencesKey("jiosaavn_fallback")
        val crossfadeSec = intPreferencesKey("crossfade_sec")
        val lastFmApiKey = stringPreferencesKey("lastfm_api_key")
        val bandsintownAppId = stringPreferencesKey("bandsintown_app_id")
        val anonymousStats = booleanPreferencesKey("anonymous_stats")
        val statsInstallId = stringPreferencesKey("stats_install_id")
        val statsLastSentMs = longPreferencesKey("stats_last_sent_ms")
        val statsSeeded = booleanPreferencesKey("stats_seeded")
        val eqPresetKey = stringPreferencesKey("eq_preset_key")
        val signInCardDismissed = booleanPreferencesKey("sign_in_card_dismissed")
        val volumeNormalization = booleanPreferencesKey("volume_normalization")
        val normalizationTargetDb = floatPreferencesKey("normalization_target_db")
        val sleepFadeOut = booleanPreferencesKey("sleep_fade_out")
        val pauseOnHeadphoneUnplug = booleanPreferencesKey("pause_on_headphone_unplug")
        val resumeOnHeadphonePlug = booleanPreferencesKey("resume_on_headphone_plug")
        val personalizedAutoplay = booleanPreferencesKey("personalized_autoplay")
        val musicHaptics = booleanPreferencesKey("music_haptics")
        // One-time v1.2.1 reset: beat pulses felt like thud-thud
        // vibration; stored ON from earlier testing must not keep
        // vibrating until the user explicitly turns it on again.
        val musicHapticsResetV121 =
            booleanPreferencesKey("music_haptics_reset_v121")
        val musicHapticsIntensity = intPreferencesKey("music_haptics_intensity")
        val resumeLongSongs = booleanPreferencesKey("resume_long_songs")
        val accentChoice = stringPreferencesKey("accent_choice")
        val playerDesign = stringPreferencesKey("player_design")
        val floatingMiniPlayer = booleanPreferencesKey("floating_mini_player")
        val lastFmScrobble = booleanPreferencesKey("lastfm_scrobble")
        val lastFmSecret = stringPreferencesKey("lastfm_secret")
        val lastFmSessionKey = stringPreferencesKey("lastfm_session_key")
        val frostedGlass = booleanPreferencesKey("frosted_glass")
        val coverColorTheme = booleanPreferencesKey("cover_color_theme")
        val fontChoice = stringPreferencesKey("font_choice")
        val whatsNewSeenVersion = stringPreferencesKey("whats_new_seen_version")
        val masterBypass = booleanPreferencesKey("master_bypass")
        val losslessMode = booleanPreferencesKey("lossless_mode")
        val carAutoEq = booleanPreferencesKey("car_auto_eq")
        val carManual = booleanPreferencesKey("car_manual")
        val carEqCurve = stringPreferencesKey("car_eq_curve")
        val carEqPresetName = stringPreferencesKey("car_eq_preset_name")
        val autoEqEnabled = booleanPreferencesKey("autoeq_enabled")
        val autoEqName = stringPreferencesKey("autoeq_name")
        val autoEqSource = stringPreferencesKey("autoeq_source")
        val autoEqProfile = stringPreferencesKey("autoeq_profile")
        val peqEnabled = booleanPreferencesKey("peq_enabled")
        val peqBands = stringPreferencesKey("peq_bands")
        val peqPresets = stringPreferencesKey("peq_presets")
        val bassControl = intPreferencesKey("bass_control")
        val clarityControl = intPreferencesKey("clarity_control")
        val stereoWidth = intPreferencesKey("stereo_width")
        val roomAmount = intPreferencesKey("room_amount")
        val soundMode = stringPreferencesKey("sound_mode")
        val nightEnabled = booleanPreferencesKey("night_enabled")
        val nightVolumePct = intPreferencesKey("night_volume_pct")
        val usbExactOutput = booleanPreferencesKey("usb_exact_output")
        val dohProvider = stringPreferencesKey("doh_provider")
        val subsonicUrl = stringPreferencesKey("subsonic_url")
        val subsonicUser = stringPreferencesKey("subsonic_user")
        val subsonicPassword = stringPreferencesKey("subsonic_password")
        val embedDownloadTags = booleanPreferencesKey("embed_download_tags")
        val regionOverride = stringPreferencesKey("region_override")
    }

    val prefs: Flow<Prefs> = context.dataStore.data.map { p ->
        Prefs(
            themeMode = runCatching { ThemeMode.valueOf(p[Keys.themeMode] ?: "SYSTEM") }
                .getOrDefault(ThemeMode.SYSTEM),
            dynamicColor = p[Keys.dynamicColor] ?: false,
            wifiOnlyDownloads = p[Keys.wifiOnly] ?: false,
            visualizerEnabled = p[Keys.visualizer] ?: false,
            visualizerStyle = runCatching { VisualizerStyle.valueOf(p[Keys.visualizerStyle] ?: "BOX") }.getOrDefault(VisualizerStyle.BOX),
            visualizerColorMode = runCatching { VisualizerColorMode.valueOf(p[Keys.visualizerColorMode] ?: "STATIC") }.getOrDefault(VisualizerColorMode.STATIC),
            visualizerSizePct = (p[Keys.visualizerSizePct] ?: 100).coerceIn(50, 200),
            visualizerSpeedPct = (p[Keys.visualizerSpeedPct] ?: 100).coerceIn(50, 200),
            visualizerOpacityPct = (p[Keys.visualizerOpacityPct] ?: 25).coerceIn(5, 100),
            floatingVisualizer = p[Keys.floatingVisualizer] ?: false,
            visualizerInApp = p[Keys.visualizerInApp] ?: true,
            visualizerWallpaper = p[Keys.visualizerWallpaper] ?: false,
            visualizerLock = p[Keys.visualizerLock] ?: true,
            lockScreenPlayer = p[Keys.lockScreenPlayer] ?: false,
            liquidGlass = p[Keys.liquidGlass] ?: false,
            autoUpdateCheck = p[Keys.autoUpdateCheck] ?: true,
            lastUpdateCheckMs = p[Keys.lastUpdateCheckMs] ?: 0L,
            librarySource = runCatching { LibrarySource.valueOf(p[Keys.librarySource] ?: "ALL") }.getOrDefault(LibrarySource.ALL),
            selectedFoldersOnly = p[Keys.selectedFoldersOnly] ?: false,
            libraryFolders = p[Keys.libraryFolders] ?: "",
            pitchSemitones = (p[Keys.pitchSemitones] ?: 0).coerceIn(-12, 12),
            preampDb = (p[Keys.preampDb] ?: 0f)
                .takeIf { it.isFinite() }?.coerceIn(-12f, 12f) ?: 0f,
            loudness = (p[Keys.loudness] ?: 0).coerceIn(0, 1000),
            eqCustomPresets = p[Keys.eqCustomPresets] ?: "",
            eqEnabled = p[Keys.eqEnabled] ?: false,
            // -1 = Custom; coerceAtLeast(0) silently turned a
            // custom tuning back into device preset 0 on restart.
            eqPreset = (p[Keys.eqPreset] ?: 0).coerceIn(-1, 64),
            eqBands = p[Keys.eqBands] ?: "",
            bassBoost = (p[Keys.bassBoost] ?: 0).coerceIn(0, 1000),
            virtualizer = (p[Keys.virtualizer] ?: 0).coerceIn(0, 1000),
            playbackSpeed = (p[Keys.speed] ?: 1f).takeIf { it.isFinite() }
                ?.coerceIn(0.25f, 2f) ?: 1f,
            cookie = p[Keys.cookie] ?: "",
            accountName = p[Keys.accountName] ?: "",
            onboardingAccepted = p[Keys.onboardingAccepted] ?: false,
            musicSourceChoice = runCatching {
                MusicSourceChoice.valueOf(p[Keys.musicSourceChoice] ?: "UNDECIDED")
            }.getOrDefault(MusicSourceChoice.UNDECIDED),
            onboardingFolderUri = p[Keys.onboardingFolderUri] ?: "",
            visitorData = p[Keys.visitorData] ?: "",
            sponsorBlockEnabled = p[Keys.sponsorBlockEnabled] ?: true,
            jioSaavnFallback = p[Keys.jioSaavnFallback] ?: true,
            crossfadeSec = (p[Keys.crossfadeSec] ?: 0).coerceIn(0, 12),
            lastFmApiKey = p[Keys.lastFmApiKey] ?: "",
            bandsintownAppId = p[Keys.bandsintownAppId] ?: "",
            anonymousStats = p[Keys.anonymousStats] ?: true,
            statsInstallId = p[Keys.statsInstallId] ?: "",
            statsLastSentMs = p[Keys.statsLastSentMs] ?: 0L,
            statsSeeded = p[Keys.statsSeeded] ?: false,
            eqPresetKey = p[Keys.eqPresetKey] ?: "",
            signInCardDismissed = p[Keys.signInCardDismissed] ?: false,
            volumeNormalization = p[Keys.volumeNormalization] ?: false,
            normalizationTargetDb = (p[Keys.normalizationTargetDb] ?: -14f)
                .takeIf { it.isFinite() }?.coerceIn(-23f, -8f) ?: -14f,
            sleepFadeOut = p[Keys.sleepFadeOut] ?: true,
            pauseOnHeadphoneUnplug = p[Keys.pauseOnHeadphoneUnplug] ?: true,
            resumeOnHeadphonePlug = p[Keys.resumeOnHeadphonePlug] ?: false,
            personalizedAutoplay = p[Keys.personalizedAutoplay] ?: false,
            musicHaptics = (p[Keys.musicHapticsResetV121] == true) &&
                (p[Keys.musicHaptics] ?: false),
            musicHapticsIntensity = (p[Keys.musicHapticsIntensity] ?: 25)
                .coerceIn(0, 100),
            resumeLongSongs = p[Keys.resumeLongSongs] ?: true,
            accentChoice = runCatching {
                AccentChoice.valueOf(p[Keys.accentChoice] ?: "LIME")
            }.getOrDefault(AccentChoice.LIME),
            playerDesign = runCatching {
                PlayerDesign.valueOf(p[Keys.playerDesign] ?: "CLASSIC")
            }.getOrDefault(PlayerDesign.CLASSIC),
            floatingMiniPlayer = p[Keys.floatingMiniPlayer] ?: false,
            lastFmScrobble = p[Keys.lastFmScrobble] ?: false,
            lastFmSecret = p[Keys.lastFmSecret] ?: "",
            lastFmSessionKey = p[Keys.lastFmSessionKey] ?: "",
            frostedGlass = p[Keys.frostedGlass] ?: false,
            coverColorTheme = p[Keys.coverColorTheme] ?: false,
            fontChoice = runCatching {
                FontChoice.valueOf(p[Keys.fontChoice] ?: "DEFAULT")
            }.getOrDefault(FontChoice.DEFAULT),
            whatsNewSeenVersion = p[Keys.whatsNewSeenVersion] ?: "",
            masterBypass = p[Keys.masterBypass] ?: false,
            losslessMode = p[Keys.losslessMode] ?: false,
            carAutoEq = p[Keys.carAutoEq] ?: true,
            carManual = p[Keys.carManual] ?: false,
            carEqCurve = p[Keys.carEqCurve] ?: "2,0,2,3,2",
            carEqPresetName = p[Keys.carEqPresetName] ?: "Road",
            autoEqEnabled = p[Keys.autoEqEnabled] ?: false,
            autoEqName = p[Keys.autoEqName] ?: "",
            autoEqSource = p[Keys.autoEqSource] ?: "",
            autoEqProfile = p[Keys.autoEqProfile] ?: "",
            peqEnabled = p[Keys.peqEnabled] ?: false,
            peqBands = p[Keys.peqBands] ?: "",
            peqPresets = p[Keys.peqPresets] ?: "",
            bassControl = (p[Keys.bassControl] ?: 0).coerceIn(-100, 100),
            clarityControl = (p[Keys.clarityControl] ?: 0).coerceIn(-100, 100),
            stereoWidth = (p[Keys.stereoWidth] ?: 100).coerceIn(0, 200),
            roomAmount = (p[Keys.roomAmount] ?: 0).coerceIn(0, 100),
            soundMode = p[Keys.soundMode] ?: "NONE",
            nightEnabled = p[Keys.nightEnabled] ?: false,
            nightVolumePct = (p[Keys.nightVolumePct] ?: 20).coerceIn(1, 100),
            usbExactOutput = p[Keys.usbExactOutput] ?: false,
            dohProvider = runCatching {
                DohProvider.valueOf(p[Keys.dohProvider] ?: "OFF")
            }.getOrDefault(DohProvider.OFF),
            subsonicUrl = p[Keys.subsonicUrl] ?: "",
            subsonicUser = p[Keys.subsonicUser] ?: "",
            subsonicPassword = p[Keys.subsonicPassword] ?: "",
            embedDownloadTags = p[Keys.embedDownloadTags] ?: true,
            regionOverride = p[Keys.regionOverride] ?: "",
        )
    }.catch { error ->
        // Any storage failure (corruption, IO) falls back to defaults
        // instead of crashing startup; the next edit rewrites the file.
        if (error is CancellationException) throw error
        emit(Prefs())
    }

    suspend fun current(): Prefs = prefs.first()

    suspend fun setThemeMode(v: ThemeMode) = edit { it[Keys.themeMode] = v.name }
    suspend fun setDynamicColor(v: Boolean) {
        // Mirror for the home-screen widget, which must not block on
        // DataStore during onUpdate.
        runCatching {
            context.applicationContext.getSharedPreferences("shirabe_widget", android.content.Context.MODE_PRIVATE)
                .edit().putBoolean("dynamic_color", v).apply()
        }
        edit { it[Keys.dynamicColor] = v }
    }
    suspend fun setWifiOnly(v: Boolean) = edit { it[Keys.wifiOnly] = v }
    suspend fun setVisualizer(v: Boolean) = edit { it[Keys.visualizer] = v }
    suspend fun setVisualizerStyle(v: VisualizerStyle) = edit { it[Keys.visualizerStyle] = v.name }
    suspend fun setVisualizerColorMode(v: VisualizerColorMode) = edit { it[Keys.visualizerColorMode] = v.name }
    suspend fun setVisualizerSizePct(v: Int) = edit { it[Keys.visualizerSizePct] = v.coerceIn(50, 200) }
    suspend fun setVisualizerSpeedPct(v: Int) = edit { it[Keys.visualizerSpeedPct] = v.coerceIn(50, 200) }
    suspend fun setVisualizerOpacityPct(v: Int) = edit { it[Keys.visualizerOpacityPct] = v.coerceIn(5, 100) }
    suspend fun setFloatingVisualizer(v: Boolean) = edit { it[Keys.floatingVisualizer] = v }
    suspend fun setVisualizerInApp(v: Boolean) = edit { it[Keys.visualizerInApp] = v }
    suspend fun setVisualizerWallpaper(v: Boolean) = edit { it[Keys.visualizerWallpaper] = v }
    suspend fun setVisualizerLock(v: Boolean) = edit { it[Keys.visualizerLock] = v }
    suspend fun setLockScreenPlayer(v: Boolean) = edit { it[Keys.lockScreenPlayer] = v }
    suspend fun setLiquidGlass(v: Boolean) = edit { it[Keys.liquidGlass] = v }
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
    suspend fun setEqPreset(v: Int) =
        edit { it[Keys.eqPreset] = v.coerceIn(-1, 64) }
    suspend fun setEqBands(v: String) = edit { it[Keys.eqBands] = v }
    suspend fun setBassBoost(v: Int) = edit { it[Keys.bassBoost] = v }
    suspend fun setVirtualizer(v: Int) = edit { it[Keys.virtualizer] = v }
    suspend fun setSpeed(v: Float) = edit {
        it[Keys.speed] = if (v.isFinite()) v.coerceIn(0.25f, 2f) else 1f
    }
    suspend fun setCookie(cookie: String, accountName: String) = edit {
        it[Keys.cookie] = cookie
        it[Keys.accountName] = accountName
    }
    suspend fun setOnboardingAccepted(v: Boolean) = edit { it[Keys.onboardingAccepted] = v }
    suspend fun setMusicSourceChoice(v: MusicSourceChoice) =
        edit { it[Keys.musicSourceChoice] = v.name }
    suspend fun setOnboardingFolderUri(v: String) = edit { it[Keys.onboardingFolderUri] = v }
    suspend fun setVisitorData(v: String) = edit { it[Keys.visitorData] = v }
    suspend fun setSponsorBlock(v: Boolean) = edit { it[Keys.sponsorBlockEnabled] = v }
    suspend fun setJioSaavnFallback(v: Boolean) = edit { it[Keys.jioSaavnFallback] = v }
    suspend fun setCrossfadeSec(v: Int) = edit { it[Keys.crossfadeSec] = v.coerceIn(0, 12) }
    suspend fun setLastFmApiKey(v: String) = edit { it[Keys.lastFmApiKey] = v.trim() }
    suspend fun setBandsintownAppId(v: String) =
        edit { it[Keys.bandsintownAppId] = v.trim() }
    suspend fun setAnonymousStats(v: Boolean) = edit { it[Keys.anonymousStats] = v }
    suspend fun setStatsInstallId(v: String) = edit { it[Keys.statsInstallId] = v }
    suspend fun setStatsLastSentMs(v: Long) = edit { it[Keys.statsLastSentMs] = v }
    suspend fun setStatsSeeded(v: Boolean) = edit { it[Keys.statsSeeded] = v }
    suspend fun setEqPresetKey(v: String) = edit { it[Keys.eqPresetKey] = v }
    suspend fun setSignInCardDismissed(v: Boolean) =
        edit { it[Keys.signInCardDismissed] = v }
    suspend fun setVolumeNormalization(v: Boolean) =
        edit { it[Keys.volumeNormalization] = v }
    suspend fun setNormalizationTargetDb(v: Float) =
        edit { it[Keys.normalizationTargetDb] = v.coerceIn(-23f, -8f) }
    suspend fun setSleepFadeOut(v: Boolean) = edit { it[Keys.sleepFadeOut] = v }
    suspend fun setPauseOnHeadphoneUnplug(v: Boolean) =
        edit { it[Keys.pauseOnHeadphoneUnplug] = v }
    suspend fun setResumeOnHeadphonePlug(v: Boolean) =
        edit { it[Keys.resumeOnHeadphonePlug] = v }
    suspend fun setPersonalizedAutoplay(v: Boolean) =
        edit { it[Keys.personalizedAutoplay] = v }
    suspend fun setMusicHaptics(v: Boolean) = edit {
        it[Keys.musicHaptics] = v
        it[Keys.musicHapticsResetV121] = true
    }
    suspend fun setMusicHapticsIntensity(v: Int) =
        edit { it[Keys.musicHapticsIntensity] = v.coerceIn(0, 100) }
    suspend fun setResumeLongSongs(v: Boolean) =
        edit { it[Keys.resumeLongSongs] = v }
    suspend fun setAccentChoice(v: AccentChoice) {
        // Mirror for the widget (same reason as dynamic color).
        runCatching {
            context.applicationContext.getSharedPreferences("shirabe_widget", android.content.Context.MODE_PRIVATE)
                .edit().putString("accent_choice", v.name).apply()
        }
        edit { it[Keys.accentChoice] = v.name }
    }
    suspend fun setPlayerDesign(v: PlayerDesign) =
        edit { it[Keys.playerDesign] = v.name }
    suspend fun setFloatingMiniPlayer(v: Boolean) =
        edit { it[Keys.floatingMiniPlayer] = v }
    suspend fun setLastFmScrobble(v: Boolean) =
        edit { it[Keys.lastFmScrobble] = v }
    suspend fun setLastFmSecret(v: String) =
        edit { it[Keys.lastFmSecret] = v.trim() }
    suspend fun setLastFmSessionKey(v: String) =
        edit { it[Keys.lastFmSessionKey] = v.trim() }
    suspend fun setFrostedGlass(v: Boolean) =
        edit { it[Keys.frostedGlass] = v }
    suspend fun setCoverColorTheme(v: Boolean) =
        edit { it[Keys.coverColorTheme] = v }
    suspend fun setFontChoice(v: FontChoice) =
        edit { it[Keys.fontChoice] = v.name }
    suspend fun setWhatsNewSeenVersion(v: String) =
        edit { it[Keys.whatsNewSeenVersion] = v }
    suspend fun setMasterBypass(v: Boolean) =
        edit { it[Keys.masterBypass] = v }
    suspend fun setLosslessMode(v: Boolean) =
        edit { it[Keys.losslessMode] = v }
    suspend fun setCarAutoEq(v: Boolean) = edit { it[Keys.carAutoEq] = v }
    suspend fun setCarManual(v: Boolean) = edit { it[Keys.carManual] = v }
    suspend fun setCarEqCurve(v: String, name: String) = edit {
        it[Keys.carEqCurve] = v
        it[Keys.carEqPresetName] = name
    }
    suspend fun setAutoEq(enabled: Boolean, name: String, source: String, profile: String) = edit {
        it[Keys.autoEqEnabled] = enabled
        it[Keys.autoEqName] = name
        it[Keys.autoEqSource] = source
        it[Keys.autoEqProfile] = profile
    }
    suspend fun setAutoEqEnabled(v: Boolean) =
        edit { it[Keys.autoEqEnabled] = v }
    suspend fun setPeqEnabled(v: Boolean) = edit { it[Keys.peqEnabled] = v }
    suspend fun setPeqBands(v: String) = edit { it[Keys.peqBands] = v }
    suspend fun setPeqPresets(v: String) = edit { it[Keys.peqPresets] = v }
    suspend fun setBassControl(v: Int) =
        edit { it[Keys.bassControl] = v.coerceIn(-100, 100) }
    suspend fun setClarityControl(v: Int) =
        edit { it[Keys.clarityControl] = v.coerceIn(-100, 100) }
    suspend fun setStereoWidth(v: Int) =
        edit { it[Keys.stereoWidth] = v.coerceIn(0, 200) }
    suspend fun setRoomAmount(v: Int) =
        edit { it[Keys.roomAmount] = v.coerceIn(0, 100) }
    suspend fun setSoundMode(v: String) = edit { it[Keys.soundMode] = v }
    suspend fun setNightEnabled(v: Boolean) =
        edit { it[Keys.nightEnabled] = v }
    suspend fun setNightVolumePct(v: Int) =
        edit { it[Keys.nightVolumePct] = v.coerceIn(1, 100) }
    suspend fun setUsbExactOutput(v: Boolean) =
        edit { it[Keys.usbExactOutput] = v }
    suspend fun setDohProvider(v: DohProvider) {
        // Flip the live resolver at once; DataStore persists it.
        DohDns.provider = v
        edit { it[Keys.dohProvider] = v.name }
    }
    suspend fun setSubsonic(url: String, user: String, password: String) = edit {
        it[Keys.subsonicUrl] = url.trim().trimEnd('/')
        it[Keys.subsonicUser] = user.trim()
        it[Keys.subsonicPassword] = password
    }
    suspend fun setEmbedDownloadTags(v: Boolean) =
        edit { it[Keys.embedDownloadTags] = v }
    suspend fun setRegionOverride(v: String) {
        Region.override = v
        edit { it[Keys.regionOverride] = v }
    }
    suspend fun signOut() = edit {
        it[Keys.cookie] = ""
        it[Keys.accountName] = ""
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        // Settings writes are best-effort: a storage failure must never
        // crash the caller (many setters run in bare viewModelScope jobs).
        try {
            context.dataStore.edit(block)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Ignored: defaults remain in effect.
        }
    }
}
