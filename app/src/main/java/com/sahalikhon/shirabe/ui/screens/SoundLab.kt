package com.sahalikhon.shirabe.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.data.AutoEq
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.features.shirabeSwitchColors
import com.sahalikhon.shirabe.player.CarUsb
import com.sahalikhon.shirabe.player.PeqBand
import com.sahalikhon.shirabe.ui.AppViewModel
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sound Lab: master/lossless bypass, listening modes, night volume,
 * bass/clarity/width/room, parametric EQ, AutoEq headphone
 * correction, car EQ and USB exact output. Shown in the Equalizer
 * tab and Atelier > Sound; a compact car/USB/master block is reused
 * in Settings > Playback.
 */

private val CAR_PRESETS: List<Pair<String, List<Float>>> = listOf(
    "Road" to listOf(2f, 0f, 2f, 3f, 2f),
    "Vocal" to listOf(-2f, 0f, 4f, 3f, 0f),
    "Bass Cut" to listOf(-6f, -3f, 1f, 2f, 1f),
    "Highway" to listOf(4f, 1f, 2f, 4f, 3f),
    "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
)

private val PEQ_PRESETS: List<Pair<String, List<PeqBand>>> = listOf(
    "Flat" to PeqBand.DEFAULTS,
    "Warm" to listOf(
        PeqBand("LSC", 105f, 4f, 0.70f),
        PeqBand("PK", 250f, 1f, 1.0f),
        PeqBand("PK", 1000f, 0f, 1.0f),
        PeqBand("PK", 4000f, -1f, 1.0f),
        PeqBand("HSC", 10000f, -2f, 0.70f),
    ),
    "Bright" to listOf(
        PeqBand("LSC", 105f, -1f, 0.70f),
        PeqBand("PK", 250f, -1f, 1.0f),
        PeqBand("PK", 1000f, 0f, 1.0f),
        PeqBand("PK", 4000f, 2f, 1.0f),
        PeqBand("HSC", 10000f, 4f, 0.70f),
    ),
    "Vocal Focus" to listOf(
        PeqBand("LSC", 105f, -3f, 0.70f),
        PeqBand("PK", 250f, -1f, 1.0f),
        PeqBand("PK", 1000f, 3f, 0.9f),
        PeqBand("PK", 3000f, 4f, 1.0f),
        PeqBand("HSC", 10000f, 1f, 0.70f),
    ),
)

@Composable
private fun SoundCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    // Settings search lands here: highlight + scroll anchor.
    val searchTarget = LocalSettingsSearchTarget.current
    val highlighted = searchTarget.matches(title)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (highlighted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .settingsSearchAnchor(title, searchTarget)
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SoundSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val searchTarget = LocalSettingsSearchTarget.current
    val highlighted = searchTarget.matches(title)
    Row(
        Modifier
            .settingsSearchAnchor(title, searchTarget)
            .fillMaxWidth()
            .then(
                if (highlighted) {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            MaterialTheme.colorScheme.primaryContainer
                                .copy(alpha = 0.55f),
                        )
                        .padding(horizontal = 8.dp)
                } else {
                    Modifier
                },
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = shirabeSwitchColors(),
        )
    }
}

@Composable
private fun SoundSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Text(valueLabel, style = MaterialTheme.typography.bodyMedium)
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onFinished,
        valueRange = range,
        steps = steps,
        enabled = enabled,
    )
}

@Composable
fun SoundLabSection(vm: AppViewModel) {
    val prefs by vm.prefs.collectAsState()
    val bypass = prefs.masterBypass || prefs.losslessMode

    Text(
        "Sound Lab",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
    )
    Text(
        "Car EQ, headphone correction, parametric EQ and listening " +
            "modes. Master preset turns everything off in one tap.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 12.dp),
    )

    MasterLosslessCard(vm, prefs)
    ModesCard(vm, prefs, bypass)
    NightCard(vm, prefs)
    ToneCard(vm, prefs, bypass)
    ParametricEqCard(vm, prefs, bypass)
    AutoEqCard(vm, prefs, bypass)
    CarCard(vm, prefs)
    UsbCard(vm, prefs)
}

@Composable
private fun MasterLosslessCard(vm: AppViewModel, prefs: Settings.Prefs) {
    SoundCard(
        "Master preset & lossless",
        "Best quality: every effect bypassed, samples untouched.",
    ) {
        SoundSwitchRow(
            title = "Master preset (all effects off)",
            description = "Disables EQ, correction, bass, width, room, " +
                "modes and normalization. Turn it off to restore your " +
                "exact previous sound.",
            checked = prefs.masterBypass,
            onCheckedChange = { v -> vm.updateSettings { it.setMasterBypass(v) } },
        )
        SoundSwitchRow(
            title = "Lossless untouched path",
            description = "Bypasses all processors for FLAC and other " +
                "lossless files. Pair with USB exact output for a DAC.",
            checked = prefs.losslessMode,
            onCheckedChange = { v -> vm.updateSettings { it.setLosslessMode(v) } },
        )
    }
}

@Composable
private fun ModesCard(vm: AppViewModel, prefs: Settings.Prefs, bypass: Boolean) {
    SoundCard(
        "Listening modes",
        "Slowed and sped change speed + pitch; 8D pans around your " +
            "head; sing-along reduces centred vocals (bass kept).",
    ) {
        val modes = listOf(
            "NONE" to "Normal",
            "SLOWED" to "Slowed + reverb",
            "SPED" to "Sped up",
            "EIGHT_D" to "8D",
            "SING_ALONG" to "Sing-along",
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            modes.forEach { (key, label) ->
                FilterChip(
                    selected = prefs.soundMode == key,
                    enabled = !bypass,
                    onClick = { vm.setSoundMode(key) },
                    label = { Text(label) },
                )
            }
        }
        if (bypass) {
            Text(
                "Modes are paused while Master preset / Lossless is on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NightCard(vm: AppViewModel, prefs: Settings.Prefs) {
    var pct by remember(prefs.nightVolumePct) {
        mutableFloatStateOf(prefs.nightVolumePct.toFloat())
    }
    SoundCard(
        "Night listening",
        "Fine volume in 1% steps, down to 1% — far below the " +
            "system volume steps, for quiet rooms.",
    ) {
        SoundSwitchRow(
            title = "Night volume",
            description = "Player volume is capped at the level below.",
            checked = prefs.nightEnabled,
            onCheckedChange = { v -> vm.updateSettings { it.setNightEnabled(v) } },
        )
        SoundSliderRow(
            title = "Volume",
            valueLabel = "${pct.roundToInt()}%",
            value = pct,
            range = 1f..100f,
            steps = 98,
            enabled = prefs.nightEnabled,
            onValueChange = { pct = it },
            onFinished = {
                vm.updateSettings { it.setNightVolumePct(pct.roundToInt()) }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 20, 50).forEach { preset ->
                FilterChip(
                    selected = prefs.nightEnabled && prefs.nightVolumePct == preset,
                    onClick = {
                        pct = preset.toFloat()
                        vm.updateSettings {
                            it.setNightEnabled(true)
                            it.setNightVolumePct(preset)
                        }
                    },
                    label = { Text("$preset%") },
                )
            }
        }
    }
}

@Composable
private fun ToneCard(vm: AppViewModel, prefs: Settings.Prefs, bypass: Boolean) {
    var bass by remember(prefs.bassControl) { mutableFloatStateOf(prefs.bassControl.toFloat()) }
    var clarity by remember(prefs.clarityControl) {
        mutableFloatStateOf(prefs.clarityControl.toFloat())
    }
    var width by remember(prefs.stereoWidth) { mutableFloatStateOf(prefs.stereoWidth.toFloat()) }
    var room by remember(prefs.roomAmount) { mutableFloatStateOf(prefs.roomAmount.toFloat()) }
    SoundCard(
        "Bass, clarity, width & room",
        "Real DSP in the player chain: bass shelf, presence + air " +
            "shelves, mid/side stereo width and a room reverb.",
    ) {
        SoundSliderRow(
            "Bass", "${bass.roundToInt()}%", bass, -100f..100f,
            enabled = !bypass,
            onValueChange = { bass = it },
            onFinished = { vm.updateSettings { it.setBassControl(bass.roundToInt()) } },
        )
        SoundSliderRow(
            "Clarity", "${clarity.roundToInt()}%", clarity, -100f..100f,
            enabled = !bypass,
            onValueChange = { clarity = it },
            onFinished = {
                vm.updateSettings { it.setClarityControl(clarity.roundToInt()) }
            },
        )
        SoundSliderRow(
            "Stereo width", "${width.roundToInt()}%", width, 0f..200f,
            enabled = !bypass,
            onValueChange = { width = it },
            onFinished = { vm.updateSettings { it.setStereoWidth(width.roundToInt()) } },
        )
        SoundSliderRow(
            "Room", "${room.roundToInt()}%", room, 0f..100f,
            enabled = !bypass,
            onValueChange = { room = it },
            onFinished = { vm.updateSettings { it.setRoomAmount(room.roundToInt()) } },
        )
    }
}

@Composable
private fun ParametricEqCard(vm: AppViewModel, prefs: Settings.Prefs, bypass: Boolean) {
    var bands by remember(prefs.peqBands) {
        // Pad short/corrupt lists to the 5-band shape: indexing a
        // 2-band list with selected=2 crashed the screen.
        val parsed = PeqBand.parse(prefs.peqBands)
        mutableStateOf(
            List(PeqBand.DEFAULTS.size) { i ->
                parsed.getOrElse(i) { PeqBand.DEFAULTS[i] }
            },
        )
    }
    var selected by remember { mutableIntStateOf(2) }
    val safeSelected = selected.coerceIn(0, bands.lastIndex.coerceAtLeast(0))
    var showSave by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val savedPresets = remember(prefs.peqPresets) {
        prefs.peqPresets.lines().mapNotNull { line ->
            val name = line.substringBefore('\t', "").trim()
            val raw = line.substringAfter('\t', "")
            val parsed = PeqBand.parse(raw)
            if (name.isBlank() || parsed.isEmpty()) null else name to parsed
        }
    }

    fun apply(newBands: List<PeqBand>) {
        bands = newBands
        vm.updateSettings {
            it.setPeqBands(PeqBand.serializeAll(newBands))
            it.setPeqEnabled(true)
        }
    }

    SoundCard(
        "Parametric EQ",
        "Drag a point: left-right is frequency, up-down is gain. " +
            "Fine-tune the selected band below.",
    ) {
        SoundSwitchRow(
            title = "Parametric EQ",
            description = "5-band peaking/shelf filters in the player chain.",
            checked = prefs.peqEnabled,
            enabled = !bypass,
            onCheckedChange = { v -> vm.updateSettings { it.setPeqEnabled(v) } },
        )
        PeqCurve(
            bands = bands,
            selected = safeSelected,
            enabled = prefs.peqEnabled && !bypass,
            onSelect = { selected = it.coerceIn(0, bands.lastIndex) },
            onBandChange = { index, band ->
                val updated = bands.toMutableList()
                if (index in updated.indices) {
                    updated[index] = band
                    bands = updated
                }
            },
            onFinished = { apply(bands) },
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PEQ_PRESETS.forEach { (name, preset) ->
                FilterChip(
                    selected = false,
                    enabled = !bypass,
                    onClick = { apply(preset) },
                    label = { Text(name) },
                )
            }
            savedPresets.forEach { (name, preset) ->
                FilterChip(
                    selected = false,
                    enabled = !bypass,
                    onClick = { apply(preset) },
                    label = { Text(name) },
                )
            }
            FilterChip(
                selected = false,
                enabled = !bypass,
                onClick = { presetName = ""; showSave = true },
                label = { Text("Save preset") },
            )
        }
        val band = bands.getOrNull(safeSelected) ?: PeqBand.DEFAULTS[2]
        Spacer(Modifier.height(8.dp))
        Text(
            "Band ${safeSelected + 1} · ${band.type} · ${band.freqHz.roundToInt()} Hz · " +
                String.format(Locale.US, "%+.1f dB", band.gainDb) +
                " · Q " + String.format(Locale.US, "%.2f", band.q),
            style = MaterialTheme.typography.titleSmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("LSC" to "Low shelf", "PK" to "Peaking", "HSC" to "High shelf")
                .forEach { (type, label) ->
                    FilterChip(
                        selected = band.type == type,
                        enabled = prefs.peqEnabled && !bypass,
                        onClick = {
                            val updated = bands.toMutableList()
                            updated[safeSelected] = band.copy(type = type)
                            apply(updated)
                        },
                        label = { Text(label) },
                    )
                }
        }
        var freqLog by remember(band.freqHz) { mutableFloatStateOf(ln(band.freqHz)) }
        var gain by remember(band.gainDb) { mutableFloatStateOf(band.gainDb) }
        var q by remember(band.q) { mutableFloatStateOf(band.q) }
        SoundSliderRow(
            "Frequency", "${exp(freqLog).roundToInt()} Hz",
            freqLog, ln(20f)..ln(20000f),
            enabled = prefs.peqEnabled && !bypass,
            onValueChange = { freqLog = it },
            onFinished = {
                val updated = bands.toMutableList()
                updated[safeSelected] = band.copy(freqHz = exp(freqLog))
                apply(updated)
            },
        )
        SoundSliderRow(
            "Gain", String.format(Locale.US, "%+.1f dB", gain),
            gain, -15f..15f,
            enabled = prefs.peqEnabled && !bypass,
            onValueChange = { gain = it },
            onFinished = {
                val updated = bands.toMutableList()
                updated[safeSelected] = band.copy(gainDb = gain)
                apply(updated)
            },
        )
        SoundSliderRow(
            "Q", String.format(Locale.US, "%.2f", q),
            q, 0.3f..10f,
            enabled = prefs.peqEnabled && !bypass,
            onValueChange = { q = it },
            onFinished = {
                val updated = bands.toMutableList()
                updated[safeSelected] = band.copy(q = q)
                apply(updated)
            },
        )
    }

    if (showSave) {
        AlertDialog(
            onDismissRequest = { showSave = false },
            title = { Text("Save parametric preset") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = presetName.isNotBlank(),
                    onClick = {
                        val name = presetName.replace('\t', ' ')
                            .replace('\n', ' ').trim()
                        val merged = savedPresets.filter { it.first != name } +
                            (name to bands)
                        val serialized = merged.joinToString("\n") { (n, b) ->
                            "$n\t${PeqBand.serializeAll(b)}"
                        }
                        vm.updateSettings { it.setPeqPresets(serialized) }
                        showSave = false
                        vm.notify("Parametric preset saved: $name")
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSave = false }) { Text("Cancel") }
            },
        )
    }
}

/** Draggable PEQ curve: x = log frequency, y = gain. */
@Composable
private fun PeqCurve(
    bands: List<PeqBand>,
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    onBandChange: (Int, PeqBand) -> Unit,
    onFinished: () -> Unit,
) {
    val currentBands by rememberUpdatedState(bands)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentSelect by rememberUpdatedState(onSelect)
    val currentChange by rememberUpdatedState(onBandChange)
    val currentFinished by rememberUpdatedState(onFinished)
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val selectedColor = MaterialTheme.colorScheme.tertiary

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(200.dp)
            .pointerInput(Unit) {
                fun handle(position: Offset) {
                    if (!currentEnabled || currentBands.isEmpty()) return
                    val padX = 28f
                    val padY = 28f
                    val width = (size.width - padX * 2).coerceAtLeast(1f)
                    val height = (size.height - padY * 2).coerceAtLeast(1f)
                    fun xFor(band: PeqBand): Float = padX + width *
                        ((ln(band.freqHz) - ln(20f)) / (ln(20000f) - ln(20f)))
                    val index = currentBands.indices.minByOrNull { i ->
                        kotlin.math.abs(xFor(currentBands[i]) - position.x)
                    } ?: return
                    val freqFraction = ((position.x - padX) / width).coerceIn(0f, 1f)
                    val freq = exp(ln(20f) + freqFraction * (ln(20000f) - ln(20f)))
                    val gainFraction = 1f - ((position.y - padY) / height).coerceIn(0f, 1f)
                    val gain = -15f + gainFraction * 30f
                    currentSelect(index)
                    currentChange(
                        index,
                        currentBands[index].copy(freqHz = freq, gainDb = gain),
                    )
                }
                detectDragGestures(
                    onDragStart = { handle(it) },
                    onDrag = { change, _ -> handle(change.position); change.consume() },
                    onDragEnd = { if (currentEnabled) currentFinished() },
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { position ->
                    if (!currentEnabled) return@detectTapGestures
                    val padX = 28f
                    val width = (size.width - padX * 2).coerceAtLeast(1f)
                    fun xFor(band: PeqBand): Float = padX + width *
                        ((ln(band.freqHz) - ln(20f)) / (ln(20000f) - ln(20f)))
                    val index = currentBands.indices.minByOrNull { i ->
                        kotlin.math.abs(xFor(currentBands[i]) - position.x)
                    } ?: return@detectTapGestures
                    currentSelect(index)
                }
            },
    ) {
        val padX = 28f
        val padY = 28f
        val width = (size.width - padX * 2).coerceAtLeast(1f)
        val height = (size.height - padY * 2).coerceAtLeast(1f)
        fun xFor(band: PeqBand): Float = padX + width *
            ((ln(band.freqHz) - ln(20f)) / (ln(20000f) - ln(20f)))
        fun yFor(gainDb: Float): Float =
            padY + (1f - ((gainDb + 15f) / 30f).coerceIn(0f, 1f)) * height
        listOf(15f, 0f, -15f).forEach { gain ->
            drawLine(
                color = gridColor,
                start = Offset(padX, yFor(gain)),
                end = Offset(size.width - padX, yFor(gain)),
                strokeWidth = 1f,
            )
        }
        val sorted = bands.sortedBy { it.freqHz }
        val path = Path()
        sorted.forEachIndexed { i, band ->
            val point = Offset(xFor(band), yFor(band.gainDb))
            if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(path, color = lineColor, style = Stroke(width = 3.dp.toPx()))
        bands.forEachIndexed { index, band ->
            drawCircle(
                color = if (index == selected) selectedColor else lineColor,
                radius = if (index == selected) 9.dp.toPx() else 7.dp.toPx(),
                center = Offset(xFor(band), yFor(band.gainDb)),
            )
        }
    }
}

@Composable
private fun AutoEqCard(vm: AppViewModel, prefs: Settings.Prefs, bypass: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AutoEq.Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        results = withContext(Dispatchers.IO) {
            runCatching { AutoEq.search(context, query) }.getOrDefault(emptyList())
        }
    }

    SoundCard(
        "Headphone correction (AutoEq)",
        "Bangladesh-popular earbuds first, then ~2,800 measured " +
            "models. Popular profiles are built " +
            "in for offline use; others download once from the free " +
            "AutoEq project and are cached.",
    ) {
        SoundSwitchRow(
            title = "Headphone correction",
            description = if (prefs.autoEqName.isBlank()) {
                "Pick your headphone below first."
            } else {
                "${prefs.autoEqName} · ${prefs.autoEqSource}"
            },
            checked = prefs.autoEqEnabled,
            enabled = !bypass && prefs.autoEqProfile.isNotBlank(),
            onCheckedChange = { v -> vm.updateSettings { it.setAutoEqEnabled(v) } },
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search headphone model") },
            placeholder = { Text("e.g. EQ34, QCY, Oraimo, HD 650") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        // Brand chips: Bangladesh-popular brands first, tap to filter.
        Row(
            Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "All", "Hoco", "QCY", "Oraimo", "Realme", "Redmi",
                "Soundcore", "SoundPeats", "Edifier", "Baseus",
                "Haylou", "OnePlus", "Samsung", "Apple", "Sony",
                "JBL", "boAt", "Noise", "Nothing",
            ).forEach { brand ->
                FilterChip(
                    selected = if (brand == "All") {
                        query.isBlank()
                    } else {
                        query.equals(brand, ignoreCase = true)
                    },
                    onClick = { query = if (brand == "All") "" else brand },
                    label = { Text(brand) },
                )
            }
        }
        if (query.isBlank()) {
            Text(
                "Popular in Bangladesh",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(
                    "  Loading correction profile…",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Column(
            Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
        ) {
            if (results.isEmpty()) {
                Text(
                    "No model matches \"$query\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            results.forEach { entry ->
                val isCurrent = prefs.autoEqName == entry.name &&
                    prefs.autoEqSource == entry.source
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            entry.source + if (entry.bundledProfile != null) {
                                " · offline"
                            } else {
                                " · downloads once"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        enabled = !loading,
                        onClick = {
                            loading = true
                            scope.launch {
                                val profile = runCatching {
                                    AutoEq.profile(context, entry)
                                }.getOrNull()
                                loading = false
                                if (profile == null) {
                                    vm.notify(
                                        "Could not load ${entry.name} — " +
                                            "check your connection and retry",
                                    )
                                } else {
                                    vm.updateSettings {
                                        it.setAutoEq(
                                            true, entry.name, entry.source, profile,
                                        )
                                    }
                                    vm.notify("Correction on: ${entry.name}")
                                }
                            }
                        },
                    ) {
                        Text(if (isCurrent && prefs.autoEqEnabled) "Active" else "Use")
                    }
                }
            }
        }
        Text(
            "Correction data: AutoEq by Jaakko Pasanen (MIT License), " +
                "measurements from AutoEq contributors. Generic tunings " +
                "are labelled and are not measurements. " +
                "github.com/jaakkopasanen/AutoEq",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CarCard(vm: AppViewModel, prefs: Settings.Prefs) {
    val context = LocalContext.current
    val status by CarUsb.status.collectAsState()
    var curve by remember(prefs.carEqCurve) {
        mutableStateOf(
            prefs.carEqCurve.split(',').mapNotNull { it.trim().toFloatOrNull() }
                .let { if (it.size == 5) it else listOf(2f, 0f, 2f, 3f, 2f) },
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { CarUsb.refresh(context) }

    LaunchedEffect(Unit) { CarUsb.refresh(context) }

    SoundCard(
        "Car mode EQ",
        "A separate preset for the car. It applies automatically " +
            "with Android Auto or a car Bluetooth connection and " +
            "your normal tuning returns on disconnect.",
    ) {
        Text(
            status.carStatusText,
            style = MaterialTheme.typography.titleSmall,
            color = if (status.carDetected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        SoundSwitchRow(
            title = "Auto car EQ",
            description = "Apply the car preset when a car is detected.",
            checked = prefs.carAutoEq,
            onCheckedChange = { v -> vm.updateSettings { it.setCarAutoEq(v) } },
        )
        SoundSwitchRow(
            title = "Car mode now (manual)",
            description = "Force the car preset on, detected or not.",
            checked = prefs.carManual,
            onCheckedChange = { v -> vm.updateSettings { it.setCarManual(v) } },
        )
        if (Build.VERSION.SDK_INT >= 31 && !CarUsb.hasBluetoothPermission(context)) {
            OutlinedButton(
                onClick = {
                    permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                },
            ) {
                Text("Allow Nearby devices (name car Bluetooth)")
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CAR_PRESETS.forEach { (name, preset) ->
                FilterChip(
                    selected = prefs.carEqPresetName == name,
                    onClick = {
                        curve = preset
                        vm.updateSettings {
                            it.setCarEqCurve(
                                preset.joinToString(",") { v ->
                                    if (v % 1f == 0f) v.toInt().toString() else v.toString()
                                },
                                name,
                            )
                        }
                    },
                    label = { Text(name) },
                )
            }
        }
        val labels = listOf("60 Hz", "250 Hz", "1 kHz", "4 kHz", "12 kHz")
        labels.forEachIndexed { index, label ->
            var value by remember(curve, index) {
                mutableFloatStateOf(curve.getOrElse(index) { 0f })
            }
            SoundSliderRow(
                title = label,
                valueLabel = String.format(Locale.US, "%+.0f dB", value),
                value = value,
                range = -12f..12f,
                onValueChange = { value = it },
                onFinished = {
                    val updated = curve.toMutableList()
                    updated[index] = value.roundToInt().toFloat()
                    curve = updated
                    vm.updateSettings {
                        it.setCarEqCurve(
                            updated.joinToString(",") { v -> v.toInt().toString() },
                            "Custom",
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun UsbCard(vm: AppViewModel, prefs: Settings.Prefs) {
    val context = LocalContext.current
    val status by CarUsb.status.collectAsState()
    LaunchedEffect(Unit) { CarUsb.refresh(context) }
    SoundCard(
        "USB DAC exact output",
        "Routes playback to a USB DAC. On Android 14+ phones that " +
            "expose it, a bit-perfect mixer profile is requested " +
            "(no mixing, no software volume — use the DAC volume).",
    ) {
        Text(
            status.usbStatusText,
            style = MaterialTheme.typography.titleSmall,
            color = if (status.usbName != null) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        SoundSwitchRow(
            title = "USB exact output",
            description = "Prefer the USB DAC; bit-perfect where the " +
                "phone supports it, honest fallback otherwise.",
            checked = prefs.usbExactOutput,
            onCheckedChange = { v ->
                vm.updateSettings { it.setUsbExactOutput(v) }
            },
        )
    }
}

/** Compact block for Settings > Playback & downloads. */
@Composable
fun SoundSettingsSection(vm: AppViewModel) {
    val prefs by vm.prefs.collectAsState()
    MasterLosslessCard(vm, prefs)
    NightCard(vm, prefs)
    AutoEqCard(
        vm, prefs,
        bypass = prefs.masterBypass || prefs.losslessMode,
    )
    CarCard(vm, prefs)
    UsbCard(vm, prefs)
    Text(
        "Parametric EQ, bass/clarity/width/room and listening " +
            "modes live in the Equalizer tab and Atelier > Sound.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
