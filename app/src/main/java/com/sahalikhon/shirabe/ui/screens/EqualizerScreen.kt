package com.sahalikhon.shirabe.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.player.AudioEffects
import com.sahalikhon.shirabe.ui.AppViewModel

/**
 * Equalizer: enable switch, preset chips, per-band sliders plus bass boost
 * and virtualizer strength. Everything persists through Settings; band and
 * preset changes are pushed to [AudioEffects] immediately.
 */
@Composable
fun EqualizerScreen(vm: AppViewModel) {
    val prefs by vm.prefs.collectAsState()

    val presets = remember { runCatching { AudioEffects.presetNames() }.getOrDefault(emptyList()) }
    val bandCount = remember { runCatching { AudioEffects.bandCount() }.getOrDefault(0) }
    val range = remember {
        runCatching { AudioEffects.bandLevelRange() }.getOrDefault(-1500 to 1500)
    }
    val savedBands = remember(prefs.eqBands, bandCount) {
        val parsed = prefs.eqBands.split(",").mapNotNull { it.trim().toIntOrNull() }
        List(bandCount) { index -> parsed.getOrElse(index) { 0 } }
    }
    var bands by remember(savedBands) { mutableStateOf(savedBands) }
    var bass by remember(prefs.bassBoost) { mutableStateOf(prefs.bassBoost.toFloat()) }
    var virtualizer by remember(prefs.virtualizer) {
        mutableStateOf(prefs.virtualizer.toFloat())
    }

    fun persistBands(values: List<Int>) {
        vm.updateSettings { it.setEqBands(values.joinToString(",")) }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Equalizer", vm)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Equalizer", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Shape the sound to your taste",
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
                )
            }
            Spacer(Modifier.height(16.dp))

            if (presets.isNotEmpty()) {
                Text("Presets", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    presets.forEachIndexed { index, name ->
                        FilterChip(
                            selected = prefs.eqPreset == index,
                            onClick = {
                                val levels = runCatching { AudioEffects.applyPreset(index) }
                                    .getOrDefault(emptyList())
                                if (levels.isNotEmpty()) bands = levels
                                // Preset replaces custom bands (no conflict on re-attach).
                                vm.updateSettings { s ->
                                    s.setEqPreset(index)
                                    s.setEqBands("")
                                }
                            },
                            label = { Text(name) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            if (bandCount == 0) {
                Text(
                    "Equalizer bands are unavailable until playback starts.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
            }
            bands.forEachIndexed { index, millibels ->
                Text(
                    "Band ${index + 1}: ${millibels / 100} dB",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = millibels.toFloat(),
                    onValueChange = { value ->
                        val updated = bands.toMutableList()
                        updated[index] = value.toInt()
                        bands = updated
                        runCatching { AudioEffects.setBand(index, value.toInt()) }
                    },
                    onValueChangeFinished = {
                        persistBands(bands)
                        // Custom bands: no preset is selected anymore.
                        if (prefs.eqPreset >= 0) {
                            vm.updateSettings { it.setEqPreset(-1) }
                        }
                    },
                    valueRange = range.first.toFloat()..range.second.toFloat(),
                    enabled = prefs.eqEnabled,
                )
            }

            Spacer(Modifier.height(16.dp))
            Text("Bass boost: ${bass.toInt() / 10}%", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = bass,
                onValueChange = {
                    bass = it
                    runCatching { AudioEffects.setBassBoost(it.toInt()) }
                },
                onValueChangeFinished = {
                    vm.updateSettings { s -> s.setBassBoost(bass.toInt()) }
                },
                valueRange = 0f..1000f,
                enabled = prefs.eqEnabled,
            )
            Text(
                "Virtualizer: ${virtualizer.toInt() / 10}%",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = virtualizer,
                onValueChange = {
                    virtualizer = it
                    runCatching { AudioEffects.setVirtualizer(it.toInt()) }
                },
                onValueChangeFinished = {
                    vm.updateSettings { s -> s.setVirtualizer(virtualizer.toInt()) }
                },
                valueRange = 0f..1000f,
                enabled = prefs.eqEnabled,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}
