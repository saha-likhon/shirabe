package com.sahalikhon.shirabe.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.player.AudioEffects
import com.sahalikhon.shirabe.ui.AppViewModel
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/** Shirabe's own 10-band preset curves, in dB (31 Hz .. 16 kHz). */
private val BUILT_IN_PRESETS: List<Pair<String, List<Float>>> = listOf(
    "Flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    "Mint Pop" to listOf(3f, 2f, 1f, 0f, -1f, 1f, 2f, 3f, 2f, 1f),
    "Starlight" to listOf(1f, 1f, 0f, -1f, 0f, 1f, 2f, 4f, 5f, 4f),
    "Bass+" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 1f, 1f, 1f),
    "Vocal" to listOf(-2f, -1f, 0f, 2f, 4f, 4f, 3f, 1f, 0f, -1f),
    "Anime OST" to listOf(2f, 3f, 1f, 0f, 2f, 3f, 2f, 3f, 4f, 3f),
)

private val FALLBACK_FREQS = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

/** Nearest-neighbour resample of a curve onto [count] device bands. */
private fun mapToCount(values: List<Float>, count: Int): List<Float> {
    if (values.isEmpty() || count <= 0) return List(count.coerceAtLeast(0)) { 0f }
    if (values.size == count) return values
    if (count == 1) return listOf(values[values.size / 2])
    return List(count) { i ->
        val src = (i.toFloat() * (values.size - 1) / (count - 1)).roundToInt()
        values[src.coerceIn(0, values.lastIndex)]
    }
}

/** Parse prefs.eqCustomPresets: "name=b1,b2,...;name2=..." (millibels). */
private fun parseCustomPresets(raw: String): List<Pair<String, List<Int>>> =
    raw.split(';').mapNotNull { entry ->
        val name = entry.substringBefore('=', "").trim()
        val bands = entry.substringAfter('=', "")
            .split(',').mapNotNull { it.trim().toIntOrNull() }
        if (name.isBlank() || bands.isEmpty()) null else name to bands
    }

/**
 * Equalizer: enable switch, preset chips (Shirabe built-ins + device
 * presets + saved custom presets), a draggable curve, and effect cards
 * (preamp, bass boost, virtualizer, loudness). Everything live-applies
 * through [AudioEffects] and persists through Settings; moving any band
 * or effect makes the tuning Custom (eqPreset = -1).
 */
@Composable
fun EqualizerScreen(vm: AppViewModel) {
    val prefs by vm.prefs.collectAsState()
    val context = LocalContext.current
    val customLabel = stringResource(R.string.custom)

    // Re-query when playback starts: the audio session (and thus
    // band count / device presets / range) may not exist yet when
    // this screen first opens.
    val isPlaying by vm.isPlaying.collectAsState()
    var devicePresets by remember { mutableStateOf(emptyList<String>()) }
    var bandCount by remember { mutableStateOf(0) }
    var range by remember { mutableStateOf(-1500 to 1500) }
    LaunchedEffect(isPlaying) {
        devicePresets = runCatching { AudioEffects.presetNames() }
            .getOrDefault(emptyList())
        bandCount = runCatching { AudioEffects.bandCount() }
            .getOrDefault(0)
        range = runCatching { AudioEffects.bandLevelRange() }
            .getOrDefault(-1500 to 1500)
    }
    // Before playback there may be no session yet: show a 10-band curve;
    // saved levels are applied (clamped) when the session attaches.
    val displayCount = if (bandCount > 0) bandCount else 10
    val savedBands = remember(prefs.eqBands, displayCount) {
        val parsed = prefs.eqBands.split(",").mapNotNull { it.trim().toIntOrNull() }
        List(displayCount) { index -> parsed.getOrElse(index) { 0 } }
    }
    // Preset identity persists across visits ("" = Custom).
    var selectedKey by remember(prefs.eqPresetKey) {
        mutableStateOf(prefs.eqPresetKey.ifBlank { null })
    }
    var bands by remember(displayCount) { mutableStateOf(savedBands) }
    // Follow persisted bands (async prefs load) except while a device
    // preset is active: choosing one clears eqBands in prefs, which
    // must not flatten the curve on screen.
    LaunchedEffect(savedBands) {
        if (selectedKey?.startsWith("device:") != true) bands = savedBands
    }
    var preamp by remember(prefs.preampDb) { mutableStateOf(prefs.preampDb) }
    var bass by remember(prefs.bassBoost) { mutableStateOf(prefs.bassBoost.toFloat()) }
    var virtualizer by remember(prefs.virtualizer) {
        mutableStateOf(prefs.virtualizer.toFloat())
    }
    var loudness by remember(prefs.loudness) { mutableStateOf(prefs.loudness.toFloat()) }
    // "builtin:<name>" / "device:<index>" / "custom:<name>"; null = Custom
    // (or a device preset restored from prefs.eqPreset).
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }

    val customPresets = remember(prefs.eqCustomPresets) {
        parseCustomPresets(prefs.eqCustomPresets)
    }
    val freqLabels = remember(displayCount, bandCount) {
        List(displayCount) { index ->
            val (low, high) = if (bandCount > 0) {
                runCatching { AudioEffects.bandFreqRange(index) }.getOrDefault(0 to 0)
            } else {
                0 to 0
            }
            val hz = if (low > 0 && high > 0) {
                (sqrt(low.toDouble() * high.toDouble()) / 1000.0).roundToInt()
            } else {
                mapToCount(FALLBACK_FREQS.map { it.toFloat() }, displayCount)[index]
                    .roundToInt()
            }
            when {
                hz >= 1000 && hz % 1000 == 0 -> "${hz / 1000}k"
                hz >= 1000 -> String.format(Locale.US, "%.1fk", hz / 1000f)
                else -> "$hz"
            }
        }
    }

    fun clampBands(values: List<Int>): List<Int> =
        values.map { it.coerceIn(range.first, range.second) }

    /** Apply band levels live + persist; preset becomes [key] (null=Custom). */
    fun applyBands(values: List<Int>, key: String?) {
        val clamped = clampBands(values)
        bands = clamped
        clamped.forEachIndexed { index, level ->
            runCatching { AudioEffects.setBand(index, level) }
        }
        selectedKey = key
        vm.updateSettings { s ->
            s.setEqBands(clamped.joinToString(","))
            s.setEqPreset(-1)
            s.setEqPresetKey(key ?: "")
        }
    }

    /** Any manual band/effect move turns the tuning into Custom. */
    fun markCustom() {
        selectedKey = null
        vm.updateSettings { s ->
            s.setEqBands(bands.joinToString(","))
            s.setEqPreset(-1)
            s.setEqPresetKey("")
        }
    }

    fun applyEffects(pPreamp: Float, pBass: Int, pVirtualizer: Int, pLoudness: Int) {
        preamp = if (pPreamp.isFinite()) {
            pPreamp.coerceIn(-12f, 12f)
        } else {
            0f
        }
        bass = pBass.coerceIn(0, 1000).toFloat()
        virtualizer = pVirtualizer.coerceIn(0, 1000).toFloat()
        loudness = pLoudness.coerceIn(0, 1000).toFloat()
        runCatching { AudioEffects.setPreampDb(preamp) }
        runCatching { AudioEffects.setBassBoost(bass.toInt()) }
        runCatching { AudioEffects.setVirtualizer(virtualizer.toInt()) }
        runCatching { AudioEffects.setLoudness(loudness.toInt()) }
    }

    fun persistEffects() {
        vm.updateSettings { s ->
            s.setPreampDb(preamp)
            s.setBassBoost(bass.toInt())
            s.setVirtualizer(virtualizer.toInt())
            s.setLoudness(loudness.toInt())
        }
    }

    val exportName = when {
        selectedKey == null -> customLabel
        selectedKey!!.startsWith("device:") ->
            devicePresets.getOrElse(selectedKey!!.substringAfter(':').toIntOrNull() ?: -1) {
                customLabel
            }
        else -> selectedKey!!.substringAfter(':').ifBlank { customLabel }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = JSONObject()
                    .put("name", exportName)
                    .put("unit", "millibels")
                    .put("bands", JSONArray(bands))
                    .put("preamp", preamp.toDouble())
                    .put("bass", bass.toInt())
                    .put("virtualizer", virtualizer.toInt())
                    .put("loudness", loudness.toInt())
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(json.toString(2).toByteArray())
                } ?: error("no output stream")
                vm.notify("Preset exported: $exportName")
            }.onFailure {
                vm.notify("Export failed: ${it.message}")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                // Cap import size: a preset JSON is tiny; an
                // unbounded read of a huge file OOMs the screen.
                val text = context.contentResolver.openInputStream(uri)
                    ?.use { input ->
                        val bytes = ByteArray(1_000_001)
                        var read = 0
                        while (read < bytes.size) {
                            val n = input.read(bytes, read, bytes.size - read)
                            if (n < 0) break
                            read += n
                        }
                        if (read > 1_000_000) error("preset file too large")
                        bytes.decodeToString(0, read)
                    } ?: return@runCatching
                val json = JSONObject(text)
                val name = json.optString("name").trim()
                val rawBands = json.optJSONArray("bands")?.let { array ->
                    List(array.length()) {
                        array.optDouble(it, 0.0).toFloat()
                            .takeIf { v -> v.isFinite() } ?: 0f
                    }
                } ?: emptyList()
                if (rawBands.isEmpty()) error("no bands in file")
                // Explicit unit wins; legacy files: small values = dB.
                val unit = json.optString("unit").lowercase()
                val asDb = when (unit) {
                    "db", "decibels" -> true
                    "millibels", "mb" -> false
                    else -> rawBands.all { it in -15f..15f }
                }
                val millibels = mapToCount(rawBands, displayCount)
                    .map { (if (asDb) it * 100 else it).roundToInt() }
                val cleanName = name.replace(';', ' ').replace('=', ' ')
                    .trim()
                applyBands(
                    millibels,
                    if (cleanName.isBlank()) null else "custom:$cleanName",
                )
                if (cleanName.isNotBlank()) {
                    // Keep the imported preset for later use.
                    val merged = customPresets
                        .filter { it.first != cleanName } +
                        (cleanName to clampBands(millibels))
                    val serialized = merged.joinToString(";") { (n, b) ->
                        "$n=${b.joinToString(",")}"
                    }
                    vm.updateSettings { it.setEqCustomPresets(serialized) }
                }
                applyEffects(
                    json.optDouble("preamp", 0.0).toFloat()
                        .takeIf { it.isFinite() } ?: 0f,
                    json.optInt("bass", 0),
                    json.optInt("virtualizer", 0),
                    json.optInt("loudness", 0),
                )
                persistEffects()
                vm.notify(
                    if (name.isBlank()) "Preset imported"
                    else "Preset imported: $name",
                )
            }.onFailure {
                vm.notify("Import failed: ${it.message}")
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.equalizer), vm)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 16.dp, end = 16.dp,
                    bottom = com.sahalikhon.shirabe.features
                        .LocalBottomChromeInset.current,
                ),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.equalizer),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.eq_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = prefs.eqEnabled,
                    onCheckedChange = { enabled ->
                        runCatching { AudioEffects.setEnabled(enabled) }
                        vm.updateSettings { it.setEqEnabled(enabled) }
                    },
                    colors = com.sahalikhon.shirabe.features.shirabeSwitchColors(),
                )
            }
            Spacer(Modifier.height(16.dp))

            Text(
                stringResource(R.string.presets),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    enabled = prefs.eqEnabled,
                    selected = selectedKey == null && prefs.eqPreset == -1,
                    onClick = { markCustom() },
                    label = { Text(customLabel) },
                )
                BUILT_IN_PRESETS.forEach { (name, curveDb) ->
                    FilterChip(
                        enabled = prefs.eqEnabled,
                        selected = selectedKey == "builtin:$name",
                        onClick = {
                            val millibels = mapToCount(curveDb, displayCount)
                                .map { (it * 100).roundToInt() }
                            applyBands(millibels, "builtin:$name")
                        },
                        label = { Text(name) },
                    )
                }
                devicePresets.forEachIndexed { index, name ->
                    FilterChip(
                        enabled = prefs.eqEnabled,
                        selected = selectedKey == "device:$index" ||
                            (selectedKey == null && prefs.eqPreset == index),
                        onClick = {
                            val levels = runCatching { AudioEffects.applyPreset(index) }
                                .getOrDefault(emptyList())
                            if (levels.isNotEmpty()) bands = clampBands(levels)
                            selectedKey = "device:$index"
                            // Device preset replaces custom bands on re-attach.
                            vm.updateSettings { s ->
                                s.setEqPreset(index)
                                s.setEqBands("")
                                s.setEqPresetKey("device:$index")
                            }
                        },
                        label = { Text(name) },
                    )
                }
                customPresets.forEach { (name, saved) ->
                    FilterChip(
                        enabled = prefs.eqEnabled,
                        selected = selectedKey == "custom:$name",
                        onClick = {
                            val millibels = mapToCount(
                                saved.map { it.toFloat() },
                                displayCount,
                            ).map { it.roundToInt() }
                            applyBands(millibels, "custom:$name")
                        },
                        label = { Text(name) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { exportLauncher.launch("$exportName.json") }) {
                    Text(stringResource(R.string.export_preset))
                }
                OutlinedButton(
                    enabled = prefs.eqEnabled,
                    onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                ) {
                    Text(stringResource(R.string.import_preset))
                }
                OutlinedButton(
                    enabled = prefs.eqEnabled,
                    onClick = {
                        presetNameInput = ""
                        showSaveDialog = true
                    },
                ) {
                    Text(stringResource(R.string.save_my_preset))
                }
                OutlinedButton(
                    enabled = prefs.eqEnabled,
                    onClick = {
                    // Reset Custom: flat bands + zero effects.
                    applyEffects(0f, 0, 0, 0)
                    persistEffects()
                    applyBands(List(displayCount) { 0 }, null)
                    },
                ) {
                    Text(stringResource(R.string.reset_custom))
                }
            }
            val selectedCustomName = selectedKey
                ?.takeIf { it.startsWith("custom:") }
                ?.substringAfter(':')
            if (selectedCustomName != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    enabled = prefs.eqEnabled,
                    onClick = {
                        val remaining = customPresets
                            .filter { it.first != selectedCustomName }
                        val serialized = remaining.joinToString(";") { (n, b) ->
                            "$n=${b.joinToString(",")}"
                        }
                        vm.updateSettings { s ->
                            s.setEqCustomPresets(serialized)
                            s.setEqPresetKey("")
                        }
                        selectedKey = null
                        vm.notify("Preset deleted: $selectedCustomName")
                    },
                ) {
                    Text("Delete preset \"$selectedCustomName\"")
                }
            }
            Spacer(Modifier.height(16.dp))

            if (bandCount == 0) {
                Text(
                    "Equalizer bands are unavailable until playback starts.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            }

            EqCurve(
                bands = bands,
                range = range,
                enabled = prefs.eqEnabled,
                onBandChange = { index, millibels ->
                    val updated = bands.toMutableList()
                    if (index in updated.indices) {
                        updated[index] = millibels.coerceIn(range.first, range.second)
                        bands = updated
                        runCatching { AudioEffects.setBand(index, updated[index]) }
                    }
                },
                onFinished = { markCustom() },
            )
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                freqLabels.forEach { label ->
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Row(Modifier.fillMaxWidth()) {
                bands.forEach { millibels ->
                    val db = millibels / 100
                    Text(
                        if (db > 0) "+$db" else "$db",
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            Text(
                stringResource(R.string.effects),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(8.dp))
            EffectCard(
                title = stringResource(R.string.preamp),
                description = stringResource(R.string.preamp_desc),
                valueLabel = String.format(Locale.US, "%+.1f dB", preamp),
                value = preamp,
                valueRange = -12f..12f,
                enabled = prefs.eqEnabled,
                onValueChange = {
                    preamp = it
                    runCatching { AudioEffects.setPreampDb(it) }
                },
                onValueChangeFinished = {
                    persistEffects()
                    markCustom()
                },
            )
            EffectCard(
                title = stringResource(R.string.bass_boost),
                description = stringResource(R.string.bass_boost_desc),
                valueLabel = "${bass.toInt() / 10}%",
                value = bass,
                valueRange = 0f..1000f,
                enabled = prefs.eqEnabled,
                onValueChange = {
                    bass = it
                    runCatching { AudioEffects.setBassBoost(it.toInt()) }
                },
                onValueChangeFinished = {
                    persistEffects()
                    markCustom()
                },
            )
            EffectCard(
                title = stringResource(R.string.virtualizer),
                description = stringResource(R.string.virtualizer_desc),
                valueLabel = "${virtualizer.toInt() / 10}%",
                value = virtualizer,
                valueRange = 0f..1000f,
                enabled = prefs.eqEnabled,
                onValueChange = {
                    virtualizer = it
                    runCatching { AudioEffects.setVirtualizer(it.toInt()) }
                },
                onValueChangeFinished = {
                    persistEffects()
                    markCustom()
                },
            )
            EffectCard(
                title = stringResource(R.string.loudness),
                description = stringResource(R.string.loudness_desc),
                valueLabel = "${loudness.toInt() / 10}%",
                value = loudness,
                valueRange = 0f..1000f,
                enabled = prefs.eqEnabled,
                onValueChange = {
                    loudness = it
                    runCatching { AudioEffects.setLoudness(it.toInt()) }
                },
                onValueChangeFinished = {
                    persistEffects()
                    markCustom()
                },
            )
            SoundLabSection(vm)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.eq_tip),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text(stringResource(R.string.save_my_preset)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = presetNameInput,
                        onValueChange = { presetNameInput = it },
                        label = { Text(stringResource(R.string.preset_name)) },
                        singleLine = true,
                    )
                    val cleaned = presetNameInput
                        .replace(';', ' ').replace('=', ' ').trim()
                    if (cleaned.isNotBlank() &&
                        customPresets.any { it.first == cleaned }
                    ) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "A preset with this name exists; saving " +
                                "will overwrite it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                val cleanedName = presetNameInput
                    .replace(';', ' ').replace('=', ' ').trim()
                TextButton(
                    enabled = cleanedName.isNotBlank(),
                    onClick = {
                        // ';' and '=' are separators in eqCustomPresets.
                        val name = presetNameInput
                            .replace(';', ' ').replace('=', ' ').trim()
                        if (name.isNotBlank()) {
                            val merged = customPresets
                                .filter { it.first != name } + (name to bands)
                            val serialized = merged.joinToString(";") { (n, b) ->
                                "$n=${b.joinToString(",")}"
                            }
                            vm.updateSettings { s ->
                                s.setEqCustomPresets(serialized)
                                s.setEqPresetKey("custom:$name")
                            }
                            selectedKey = "custom:$name"
                        }
                        showSaveDialog = false
                    },
                ) {
                    Text(
                        if (customPresets.any { it.first == cleanedName }) {
                            "Overwrite"
                        } else {
                            stringResource(R.string.save)
                        },
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/** Draggable EQ curve: one dot per band, drag/tap vertically to set dB. */
@Composable
private fun EqCurve(
    bands: List<Int>,
    range: Pair<Int, Int>,
    enabled: Boolean,
    onBandChange: (Int, Int) -> Unit,
    onFinished: () -> Unit,
) {
    val currentBands by rememberUpdatedState(bands)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnBandChange by rememberUpdatedState(onBandChange)
    val currentOnFinished by rememberUpdatedState(onFinished)
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(220.dp)
            .pointerInput(Unit) {
                fun handle(position: Offset) {
                    if (!currentEnabled || currentBands.isEmpty()) return
                    val padX = 28f
                    val padY = 28f
                    val width = (size.width - padX * 2).coerceAtLeast(1f)
                    val height = (size.height - padY * 2).coerceAtLeast(1f)
                    val index = if (currentBands.size == 1) {
                        0
                    } else {
                        ((position.x - padX) / width * (currentBands.size - 1))
                            .roundToInt().coerceIn(0, currentBands.lastIndex)
                    }
                    val fraction = 1f - ((position.y - padY) / height).coerceIn(0f, 1f)
                    val millibels = (range.first + fraction * (range.second - range.first))
                        .roundToInt()
                    currentOnBandChange(index, millibels)
                }
                detectDragGestures(
                    onDragStart = { handle(it) },
                    onDrag = { change, _ ->
                        handle(change.position)
                        change.consume()
                    },
                    onDragEnd = { if (currentEnabled) currentOnFinished() },
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { position ->
                    if (!currentEnabled || currentBands.isEmpty()) return@detectTapGestures
                    val padX = 28f
                    val padY = 28f
                    val width = (size.width - padX * 2).coerceAtLeast(1f)
                    val height = (size.height - padY * 2).coerceAtLeast(1f)
                    val index = if (currentBands.size == 1) {
                        0
                    } else {
                        ((position.x - padX) / width * (currentBands.size - 1))
                            .roundToInt().coerceIn(0, currentBands.lastIndex)
                    }
                    val fraction = 1f - ((position.y - padY) / height).coerceIn(0f, 1f)
                    val millibels = (range.first + fraction * (range.second - range.first))
                        .roundToInt()
                    currentOnBandChange(index, millibels)
                    currentOnFinished()
                }
            },
    ) {
        if (bands.isEmpty()) return@Canvas
        val padX = 28f
        val padY = 28f
        val width = (size.width - padX * 2).coerceAtLeast(1f)
        val height = (size.height - padY * 2).coerceAtLeast(1f)
        fun xFor(index: Int): Float =
            if (bands.size == 1) size.width / 2 else padX + width * index / (bands.size - 1)
        fun yFor(millibels: Int): Float {
            val fraction = (millibels - range.first).toFloat() /
                (range.second - range.first).coerceAtLeast(1)
            return padY + (1f - fraction.coerceIn(0f, 1f)) * height
        }
        // Grid: max / 0 dB / min lines plus a faint line per band.
        listOf(range.second, 0, range.first).forEach { level ->
            drawLine(
                color = gridColor,
                start = Offset(padX, yFor(level)),
                end = Offset(size.width - padX, yFor(level)),
                strokeWidth = 1f,
            )
        }
        bands.indices.forEach { index ->
            drawLine(
                color = gridColor,
                start = Offset(xFor(index), padY),
                end = Offset(xFor(index), size.height - padY),
                strokeWidth = 1f,
            )
        }
        val path = Path()
        bands.forEachIndexed { index, millibels ->
            val point = Offset(xFor(index), yFor(millibels))
            if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(path, color = lineColor, style = Stroke(width = 3.dp.toPx()))
        bands.forEachIndexed { index, millibels ->
            drawCircle(
                color = lineColor,
                radius = 7.dp.toPx(),
                center = Offset(xFor(index), yFor(millibels)),
            )
        }
    }
}

@Composable
private fun EffectCard(
    title: String,
    description: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Card(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(valueLabel, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            EffectKnob(
                value = value,
                valueRange = valueRange,
                enabled = enabled,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
            )
        }
    }
}

/** Rotary knob with a 270 degree sweep; drag up or right to raise. */
@Composable
private fun EffectKnob(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    val span = valueRange.endInclusive - valueRange.start
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val active = if (enabled) colors.primary else colors.outline
    Canvas(
        modifier
            .size(96.dp)
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                var dragged = 0f
                detectDragGestures(
                    onDragStart = { dragged = current },
                    onDragEnd = { finished() },
                    onDragCancel = { finished() },
                ) { input, amount ->
                    input.consume()
                    dragged = (dragged + (amount.x - amount.y) / 200.dp.toPx() * span)
                        .coerceIn(valueRange.start, valueRange.endInclusive)
                    change(dragged)
                }
            },
    ) {
        val ring = Stroke(8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val inset = 6.dp.toPx()
        val arcSize = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2)
        val topLeft = Offset(inset, inset)
        drawArc(colors.onSurface.copy(alpha = 0.12f), 135f, 270f, false, topLeft, arcSize, style = ring)
        drawArc(active, 135f, 270f * fraction, false, topLeft, arcSize, style = ring)
        drawCircle(colors.surfaceContainerHighest, radius = size.minDimension * 0.30f)
        val angle = Math.toRadians((135f + 270f * fraction).toDouble())
        val dot = size.minDimension * 0.20f
        drawCircle(
            active,
            radius = 4.dp.toPx(),
            center = center + Offset(
                (kotlin.math.cos(angle) * dot).toFloat(),
                (kotlin.math.sin(angle) * dot).toFloat(),
            ),
        )
    }
}
