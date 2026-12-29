package com.sahalikhon.shirabe.player

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import com.sahalikhon.shirabe.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Equalizer + bass boost + virtualizer attached to the player's audio
 * session (android.media.audiofx, priority 0).
 *
 * [PlaybackService] calls [attach] whenever ExoPlayer reports a (new)
 * audioSessionId; the saved [Settings] prefs (eqEnabled, eqPreset, eqBands
 * as comma-separated millibels, bassBoost/virtualizer 0..1000) are then
 * applied. The settings UI can drive the live effects through [setBand],
 * [applyPreset] and [setEnabled] and persist the same values itself.
 *
 * Every call is wrapped in runCatching: audio effects are best-effort and
 * must never take playback down (some devices throw on creation).
 */
object AudioEffects {

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private var attachedSessionId: Int = 0
    private var masterEnabled: Boolean = false
    private var bassStrength: Int = 0
    private var virtualizerStrength: Int = 0
    private var preampDb: Float = 0f
    private var loudnessStrength: Int = 0 // 0..1000, read as millibels of gain
    /** Per-track ReplayGain normalization gain (0 = off/unity). Owned
     *  by PlaybackService, which recomputes it per track; it is
     *  independent of the EQ master switch. */
    private var normalizationDb: Float = 0f
    /** Master/lossless bypass: every effect off, best quality. */
    private var bypass: Boolean = false
    /** Car EQ curve active (auto-detected or manual toggle). */
    private var carActive: Boolean = false

    private var cachedPresetNames: List<String> = emptyList()
    private var cachedBandCount: Int = 0
    private var cachedBandLevelRange: Pair<Int, Int> = Pair(-1500, 1500)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * (Re)create the effects for [audioSessionId] and apply saved prefs.
     * Session 0 / unset is ignored. Safe to call repeatedly.
     */
    @Synchronized
    fun attach(context: Context, audioSessionId: Int) {
        if (audioSessionId == 0) return
        if (audioSessionId == attachedSessionId && equalizer != null) {
            applySavedPrefs(context)
            return
        }
        releaseLocked()
        attachedSessionId = audioSessionId
        equalizer = runCatching { Equalizer(0, audioSessionId) }.getOrNull()
        bassBoost = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
        virtualizer = runCatching { Virtualizer(0, audioSessionId) }.getOrNull()
        loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
        cacheCapabilitiesLocked()
        applySavedPrefs(context)
    }

    /** Names of the device EQ presets, in preset-index order. */
    @Synchronized
    fun presetNames(): List<String> {
        if (cachedPresetNames.isEmpty()) queryCapabilitiesWithoutSession()
        return cachedPresetNames
    }

    /** Number of EQ bands (0 if the device reports none / unknown yet). */
    @Synchronized
    fun bandCount(): Int {
        if (cachedBandCount == 0) queryCapabilitiesWithoutSession()
        return cachedBandCount
    }

    /** Frequency range of [band] in milliHertz, low to high. */
    @Synchronized
    fun bandFreqRange(band: Int): Pair<Int, Int> = runCatching {
        val eq = equalizer ?: return Pair(0, 0)
        if (band < 0 || band >= eq.numberOfBands.toInt()) return Pair(0, 0)
        val range = eq.getBandFreqRange(band.toShort())
        Pair(range[0], range[1])
    }.getOrDefault(Pair(0, 0))

    /** Allowed band level range in millibels, low to high. */
    @Synchronized
    fun bandLevelRange(): Pair<Int, Int> {
        if (equalizer == null) queryCapabilitiesWithoutSession()
        return cachedBandLevelRange
    }

    /** Current level of [band] in millibels (0 when unavailable). */
    @Synchronized
    fun bandLevel(band: Int): Int = runCatching {
        val eq = equalizer ?: return 0
        if (band < 0 || band >= eq.numberOfBands.toInt()) return 0
        eq.getBandLevel(band.toShort()).toInt()
    }.getOrDefault(0)

    /** Set one band's level in millibels, clamped to the device range. */
    @Synchronized
    fun setBand(band: Int, millibels: Int) {
        runCatching {
            val eq = equalizer ?: return
            if (band < 0 || band >= eq.numberOfBands.toInt()) return
            val range = bandLevelRange()
            eq.setBandLevel(
                band.toShort(),
                millibels.coerceIn(range.first, range.second).toShort(),
            )
        }
    }

    /**
     * Apply a device preset by index (see [presetNames]) live and return
     * the resulting band levels so the UI sliders can follow. Choosing a
     * preset replaces custom bands (caller clears saved eqBands).
     */
    @Synchronized
    fun applyPreset(index: Int): List<Int> {
        runCatching {
            val eq = equalizer ?: return emptyList()
            if (index < 0 || index >= eq.numberOfPresets.toInt()) return emptyList()
            eq.usePreset(index.toShort())
        }
        return bandLevels()
    }

    /** All current band levels in millibels. */
    @Synchronized
    fun bandLevels(): List<Int> =
        (0 until bandCount()).map { bandLevel(it) }

    /** Live bass-boost strength 0..1000 (applies immediately). */
    @Synchronized
    fun setBassBoost(strength: Int) {
        bassStrength = strength.coerceIn(0, 1000)
        runCatching {
            bassBoost?.let { if (it.strengthSupported) it.setStrength(bassStrength.toShort()) }
        }
        applyEnabledLocked()
    }

    /** Live virtualizer strength 0..1000 (applies immediately). */
    @Synchronized
    fun setVirtualizer(strength: Int) {
        virtualizerStrength = strength.coerceIn(0, 1000)
        runCatching {
            virtualizer?.let {
                if (it.strengthSupported) it.setStrength(virtualizerStrength.toShort())
            }
        }
        applyEnabledLocked()
    }

    /**
     * Live preamp gain -12..+12 dB. Positive gain folds into the
     * [LoudnessEnhancer]; negative gain is real attenuation applied
     * in the PCM chain ([PreampGain]), so -12 dB actually quiets
     * the signal instead of hitting the enhancer's 0 mB floor.
     */
    @Synchronized
    fun setPreampDb(db: Float) {
        preampDb = db.coerceIn(-12f, 12f)
        applyGainLocked()
        applyEnabledLocked()
    }

    /** Live loudness strength 0..1000 (applies immediately). */
    @Synchronized
    fun setLoudness(strength: Int) {
        loudnessStrength = strength.coerceIn(0, 1000)
        applyGainLocked()
        applyEnabledLocked()
    }

    /**
     * Live per-track normalization gain in dB (clamped -12..+6).
     * Positive gain folds into the [LoudnessEnhancer]; negative gain
     * is real attenuation in the PCM chain, combined with any
     * negative preamp. Applies whether or not the EQ master switch
     * is on; 0 restores unity. Stored, so it survives effect
     * re-creation on a new audio session.
     */
    @Synchronized
    fun setNormalizationDb(db: Float) {
        normalizationDb = if (db.isFinite()) db.coerceIn(-12f, 6f) else 0f
        applyGainLocked()
        applyEnabledLocked()
    }

    /** Current normalization gain in dB (0 = off/unity). */
    @Synchronized
    fun normalizationDb(): Float = normalizationDb

    /**
     * Master switch: EQ on/off; bass boost, virtualizer and the
     * preamp/loudness gain follow it when above zero.
     */
    @Synchronized
    fun setEnabled(enabled: Boolean) {
        masterEnabled = enabled
        // Enhancer target depends on the master switch (EQ-side gain
        // drops out, normalization gain stays), so retarget too.
        applyGainLocked()
        applyEnabledLocked()
    }

    /**
     * Master/lossless bypass: disables EQ, bass, virtualizer,
     * loudness, preamp and normalization gain in one tap. Turning
     * it off restores the previous settings exactly (they were
     * never overwritten, only gated).
     */
    @Synchronized
    fun setBypass(value: Boolean) {
        if (bypass == value) return
        bypass = value
        applyGainLocked()
        applyEnabledLocked()
    }

    fun isBypass(): Boolean = bypass

    /**
     * Car mode on/off. While on, the separate car EQ curve replaces
     * the normal bands; turning it off re-applies the saved normal
     * tuning (restore on disconnect).
     */
    @Synchronized
    fun setCarActive(context: Context, active: Boolean) {
        if (carActive == active) return
        carActive = active
        applySavedPrefs(context)
    }

    fun isCarActive(): Boolean = carActive

    /** Release all effects. Playback continues without them. */
    @Synchronized
    fun release() {
        releaseLocked()
        attachedSessionId = 0
        normalizationDb = 0f
        PreampGain.setDb(0f, false)
    }

    // -- internals ---------------------------------------------------------

    private fun applySavedPrefs(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val prefs = runCatching { Settings(appContext).current() }.getOrNull()
                ?: return@launch
            synchronized(this@AudioEffects) {
                bypass = prefs.masterBypass || prefs.losslessMode
                carActive = prefs.carManual ||
                    (prefs.carAutoEq && CarUsb.status.value.carDetected)
                masterEnabled = prefs.eqEnabled
                bassStrength = prefs.bassBoost.coerceIn(0, 1000)
                virtualizerStrength = prefs.virtualizer.coerceIn(0, 1000)
                preampDb = prefs.preampDb.coerceIn(-12f, 12f)
                loudnessStrength = prefs.loudness.coerceIn(0, 1000)
                // Per-track normalization gain is owned by the
                // service; only clear it here when the toggle is off.
                if (!prefs.volumeNormalization) normalizationDb = 0f

                runCatching {
                    val eq = equalizer
                    if (eq != null && carActive) {
                        // Separate car preset: 5-point dB curve
                        // (60/250/1k/4k/12k Hz) mapped onto the
                        // device bands by log-frequency position.
                        val curve = prefs.carEqCurve.split(',')
                            .mapNotNull { it.trim().toFloatOrNull() }
                            .ifEmpty { listOf(2f, 0f, 2f, 3f, 2f) }
                        val count = eq.numberOfBands.toInt()
                        for (band in 0 until count) {
                            val fraction = if (count == 1) {
                                0.5f
                            } else {
                                band.toFloat() / (count - 1)
                            }
                            val pos = fraction * (curve.size - 1)
                            val low = pos.toInt().coerceIn(0, curve.lastIndex)
                            val high = (low + 1).coerceAtMost(curve.lastIndex)
                            val db = curve[low] +
                                (curve[high] - curve[low]) * (pos - low)
                            setBand(band, (db * 100).toInt())
                        }
                    } else if (eq != null) {
                        val bands = prefs.eqBands
                            .split(',')
                            .mapNotNull { it.trim().toIntOrNull() }
                        if (bands.isNotEmpty()) {
                            // Explicit band levels win over the preset.
                            bands.forEachIndexed { band, level -> setBand(band, level) }
                        } else if (prefs.eqPreset in 0 until eq.numberOfPresets.toInt()) {
                            eq.usePreset(prefs.eqPreset.toShort())
                        }
                    }
                }
                runCatching {
                    bassBoost?.let { if (it.strengthSupported) it.setStrength(bassStrength.toShort()) }
                }
                runCatching {
                    virtualizer?.let {
                        if (it.strengthSupported) it.setStrength(virtualizerStrength.toShort())
                    }
                }
                applyGainLocked()
                applyEnabledLocked()
            }
        }
    }

    /** Positive preamp + loudness target gain, capped +20 dB. */
    private fun combinedGainMb(): Int =
        ((preampDb.coerceAtLeast(0f) * 100).toInt() + loudnessStrength)
            .coerceIn(0, 2000)

    /**
     * Total LoudnessEnhancer target: the EQ-side gain (only while the
     * master switch is on) plus positive normalization gain (which
     * follows its own toggle), capped +20 dB.
     */
    private fun enhancerGainMb(): Int {
        if (bypass) return 0
        val eqGainMb = if (masterEnabled) combinedGainMb() else 0
        val normalizationMb = (normalizationDb.coerceAtLeast(0f) * 100).toInt()
        return (eqGainMb + normalizationMb).coerceIn(0, 2000)
    }

    /**
     * PCM-chain attenuation: negative preamp (EQ master on only) plus
     * negative normalization gain. Positive parts never attenuate
     * here; they go through the enhancer above.
     */
    private fun applyPcmGainLocked() {
        if (bypass) {
            PreampGain.setDb(0f, false)
            return
        }
        val negativeDb = (if (masterEnabled) preampDb.coerceAtMost(0f) else 0f) +
            normalizationDb.coerceAtMost(0f)
        // EQ off = unity preamp, whatever the slider says;
        // normalization still applies on its own toggle.
        PreampGain.setDb(negativeDb, negativeDb < 0f)
    }

    private fun applyGainLocked() {
        runCatching { loudnessEnhancer?.setTargetGain(enhancerGainMb()) }
        applyPcmGainLocked()
    }

    private fun applyEnabledLocked() {
        val on = masterEnabled && !bypass
        // Car preset drives the equalizer even if the normal EQ
        // switch is off; bass/virtualizer stay with the switch.
        runCatching { equalizer?.enabled = on || (carActive && !bypass) }
        runCatching { bassBoost?.enabled = on && bassStrength > 0 }
        runCatching { virtualizer?.enabled = on && virtualizerStrength > 0 }
        runCatching {
            loudnessEnhancer?.enabled = enhancerGainMb() > 0
        }
        applyPcmGainLocked()
    }

    private fun cacheCapabilitiesLocked() {
        runCatching {
            val eq = equalizer ?: return
            cachedBandCount = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            if (range.size >= 2) {
                cachedBandLevelRange = Pair(range[0].toInt(), range[1].toInt())
            }
            cachedPresetNames = (0 until eq.numberOfPresets.toInt()).map { preset ->
                runCatching { eq.getPresetName(preset.toShort()) }.getOrDefault("Preset $preset")
            }
        }
    }

    /**
     * Before playback starts there is no session yet; a throwaway Equalizer
     * on the global session (0) still reports presets/bands on most devices
     * so the settings UI can render. Failure just leaves the defaults.
     */
    private fun queryCapabilitiesWithoutSession() {
        if (equalizer != null) {
            cacheCapabilitiesLocked()
            return
        }
        runCatching {
            val probe = Equalizer(0, 0)
            try {
                cachedBandCount = probe.numberOfBands.toInt()
                val range = probe.bandLevelRange
                if (range.size >= 2) {
                    cachedBandLevelRange = Pair(range[0].toInt(), range[1].toInt())
                }
                cachedPresetNames = (0 until probe.numberOfPresets.toInt()).map { preset ->
                    runCatching { probe.getPresetName(preset.toShort()) }
                        .getOrDefault("Preset $preset")
                }
            } finally {
                runCatching { probe.release() }
            }
        }
    }

    private fun releaseLocked() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
    }
}
