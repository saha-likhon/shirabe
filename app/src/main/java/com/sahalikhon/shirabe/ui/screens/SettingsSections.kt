package com.sahalikhon.shirabe.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.CompanionTheme
import com.sahalikhon.shirabe.data.LibrarySource
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.ThemeMode
import com.sahalikhon.shirabe.data.VisualizerColorMode
import com.sahalikhon.shirabe.data.VisualizerStyle
import com.sahalikhon.shirabe.player.VisualizerBus
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.Screen
import java.text.DateFormat
import java.util.Date
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Settings hub + sections. [SettingsHome] owns its own top bar (hub title,
 * or section title with a back arrow returning to the hub), so the caller
 * in App.kt should render it full-screen without an extra top bar.
 * All writes go through [AppViewModel.updateSettings]; strings come from
 * resources (English only).
 */

private enum class SettingsSection {
    COMPANION, APPEARANCE, VISUALIZER, LOCK_SCREEN, WIDGETS, LIBRARY,
    UPDATES, ABOUT, ACCOUNT, PLAYBACK, BACKUP,
}

private data class SettingsHubItem(
    val section: SettingsSection,
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
)

@Composable
private fun settingsSectionTitle(section: SettingsSection): String = stringResource(
    when (section) {
        SettingsSection.COMPANION -> R.string.companion
        SettingsSection.APPEARANCE -> R.string.appearance
        SettingsSection.VISUALIZER -> R.string.visualizer
        SettingsSection.LOCK_SCREEN -> R.string.lock_screen
        SettingsSection.WIDGETS -> R.string.widgets
        SettingsSection.LIBRARY -> R.string.library_settings
        SettingsSection.UPDATES -> R.string.updates
        SettingsSection.ABOUT -> R.string.about
        SettingsSection.ACCOUNT -> R.string.account
        SettingsSection.PLAYBACK -> R.string.playback_downloads
        SettingsSection.BACKUP -> R.string.backup
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHome(vm: AppViewModel) {
    val prefs by vm.prefs.collectAsState()
    var section by remember { mutableStateOf<SettingsSection?>(null) }

    BackHandler(enabled = section != null) { section = null }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    section?.let { settingsSectionTitle(it) }
                        ?: stringResource(R.string.nav_settings),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                if (section != null) {
                    IconButton(onClick = { section = null }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            },
        )

        val current = section
        if (current == null) {
            SettingsHubList(onOpen = { section = it })
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(8.dp))
                when (current) {
                    SettingsSection.COMPANION -> CompanionSection(vm, prefs)
                    SettingsSection.APPEARANCE -> AppearanceSection(vm, prefs)
                    SettingsSection.VISUALIZER -> VisualizerSection(vm, prefs)
                    SettingsSection.LOCK_SCREEN -> LockScreenSection(vm, prefs)
                    SettingsSection.WIDGETS -> WidgetsSection()
                    SettingsSection.LIBRARY -> LibrarySection(vm, prefs)
                    SettingsSection.UPDATES -> UpdatesSection(vm, prefs)
                    SettingsSection.ABOUT -> AboutSection()
                    SettingsSection.ACCOUNT -> AccountSection(vm, prefs)
                    SettingsSection.PLAYBACK -> PlaybackSection(vm, prefs)
                    SettingsSection.BACKUP -> BackupSection(vm)
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun SettingsHubList(onOpen: (SettingsSection) -> Unit) {
    val items = listOf(
        SettingsHubItem(
            SettingsSection.COMPANION, Icons.Filled.Face,
            stringResource(R.string.companion), stringResource(R.string.companion_sub),
        ),
        SettingsHubItem(
            SettingsSection.APPEARANCE, Icons.Filled.Palette,
            stringResource(R.string.appearance), stringResource(R.string.appearance_sub),
        ),
        SettingsHubItem(
            SettingsSection.VISUALIZER, Icons.Filled.GraphicEq,
            stringResource(R.string.visualizer), stringResource(R.string.visualizer_sub),
        ),
        SettingsHubItem(
            SettingsSection.LOCK_SCREEN, Icons.Filled.Lock,
            stringResource(R.string.lock_screen), stringResource(R.string.lock_screen_sub),
        ),
        SettingsHubItem(
            SettingsSection.WIDGETS, Icons.Filled.Widgets,
            stringResource(R.string.widgets), stringResource(R.string.widgets_sub),
        ),
        SettingsHubItem(
            SettingsSection.LIBRARY, Icons.Filled.LibraryMusic,
            stringResource(R.string.library_settings), stringResource(R.string.library_sub),
        ),
        SettingsHubItem(
            SettingsSection.UPDATES, Icons.Filled.SystemUpdate,
            stringResource(R.string.updates), stringResource(R.string.updates_sub),
        ),
        SettingsHubItem(
            SettingsSection.ABOUT, Icons.Filled.Info,
            stringResource(R.string.about), stringResource(R.string.about_sub),
        ),
        SettingsHubItem(
            SettingsSection.ACCOUNT, Icons.Filled.AccountCircle,
            stringResource(R.string.account), stringResource(R.string.account_sub),
        ),
        SettingsHubItem(
            SettingsSection.PLAYBACK, Icons.Filled.Download,
            stringResource(R.string.playback_downloads), stringResource(R.string.playback_sub),
        ),
        SettingsHubItem(
            SettingsSection.BACKUP, Icons.Filled.Backup,
            stringResource(R.string.backup), stringResource(R.string.backup_sub),
        ),
    )
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                stringResource(R.string.settings_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        items(items, key = { it.section.name }) { item ->
            ListItem(
                headlineContent = { Text(item.title) },
                supportingContent = { Text(item.subtitle) },
                leadingContent = {
                    Icon(
                        item.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                },
                modifier = Modifier.clickable { onOpen(item.section) },
            )
            if (item.section == SettingsSection.ABOUT) HorizontalDivider()
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

// ---------------------------------------------------------------- helpers

@Composable
private fun SettingsLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsBodyText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (description != null) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Filter chips laid out two per row so long labels never overflow. */
@Composable
private fun <T> SettingsChipRows(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (value, label) ->
                    FilterChip(
                        selected = selected == value,
                        onClick = { onSelect(value) },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
}

@Composable
private fun companionPaletteLabel(companion: CompanionTheme): String = stringResource(
    when (companion) {
        CompanionTheme.MINT -> R.string.companion_mint
        CompanionTheme.LAVENDER -> R.string.companion_lavender
        CompanionTheme.STARLIGHT -> R.string.companion_starlight
        CompanionTheme.ROSE -> R.string.companion_rose
    },
)

// ---------------------------------------------------------------- sections

@Composable
private fun CompanionSection(vm: AppViewModel, prefs: Settings.Prefs) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.shirabe_icon),
            contentDescription = stringResource(R.string.mascot_desc),
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(12.dp)),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.companion_greeting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SettingsLabel(stringResource(R.string.companion_theme))
    SettingsChipRows(
        options = CompanionTheme.entries.map { it to companionPaletteLabel(it) },
        selected = prefs.companion,
        onSelect = { companion -> vm.updateSettings { it.setCompanion(companion) } },
    )

    Spacer(Modifier.height(8.dp))
    SettingsSwitchRow(
        title = stringResource(R.string.use_companion_theme),
        description = stringResource(R.string.use_companion_theme_desc),
        checked = prefs.companionThemeUi,
        onCheckedChange = { v -> vm.updateSettings { it.setCompanionThemeUi(v) } },
    )
    if (prefs.companionThemeUi) {
        var opacity by remember(prefs.companionBgOpacity) {
            mutableFloatStateOf(prefs.companionBgOpacity)
        }
        SettingsLabel(
            "${stringResource(R.string.background_opacity)} · ${(opacity * 100).toInt()}%",
        )
        SettingsBodyText(stringResource(R.string.background_opacity_desc))
        Slider(
            value = opacity,
            onValueChange = { opacity = it },
            onValueChangeFinished = {
                vm.updateSettings { it.setCompanionBgOpacity(opacity) }
            },
            valueRange = 0f..1f,
        )
    }

    // Launcher icon: only the pref is written here; alias switching is
    // wired by the caller observing prefs.launcherIcon.
    var pendingIcon by remember { mutableStateOf<String?>(null) }
    SettingsLabel(stringResource(R.string.launcher_icon))
    SettingsBodyText(stringResource(R.string.launcher_icon_desc))
    Spacer(Modifier.height(8.dp))
    SettingsChipRows(
        options = listOf(
            "default" to stringResource(R.string.default_icon),
            "mint" to stringResource(R.string.companion_mint),
            "lavender" to stringResource(R.string.companion_lavender),
            "starlight" to stringResource(R.string.companion_starlight),
            "rose" to stringResource(R.string.companion_rose),
        ),
        selected = prefs.launcherIcon,
        onSelect = { value -> if (value != prefs.launcherIcon) pendingIcon = value },
    )
    pendingIcon?.let { value ->
        AlertDialog(
            onDismissRequest = { pendingIcon = null },
            title = { Text(stringResource(R.string.change_launcher_icon)) },
            text = { Text(stringResource(R.string.change_launcher_icon_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.updateSettings { it.setLauncherIcon(value) }
                        pendingIcon = null
                    },
                ) { Text(stringResource(R.string.change)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingIcon = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun AppearanceSection(vm: AppViewModel, prefs: Settings.Prefs) {
    SettingsLabel(stringResource(R.string.theme))
    SettingsChipRows(
        options = listOf(
            ThemeMode.LIGHT to stringResource(R.string.theme_light),
            ThemeMode.DARK to stringResource(R.string.theme_dark),
            ThemeMode.AMOLED to stringResource(R.string.theme_amoled),
            ThemeMode.SYSTEM to stringResource(R.string.theme_system),
        ),
        selected = prefs.themeMode,
        onSelect = { mode -> vm.updateSettings { it.setThemeMode(mode) } },
    )
    Spacer(Modifier.height(8.dp))
    SettingsBodyText(stringResource(R.string.amoled_desc))

    Spacer(Modifier.height(8.dp))
    SettingsSwitchRow(
        title = stringResource(R.string.dynamic_color),
        description = stringResource(R.string.dynamic_color_desc),
        checked = prefs.dynamicColor,
        onCheckedChange = { v -> vm.updateSettings { it.setDynamicColor(v) } },
    )
    SettingsSwitchRow(
        title = stringResource(R.string.liquid_glass),
        description = stringResource(R.string.liquid_glass_desc),
        checked = prefs.liquidGlass,
        onCheckedChange = { v -> vm.updateSettings { it.setLiquidGlass(v) } },
    )
}

@Composable
private fun VisualizerSection(vm: AppViewModel, prefs: Settings.Prefs) {
    val context = LocalContext.current

    var sizePct by remember(prefs.visualizerSizePct) {
        mutableFloatStateOf(prefs.visualizerSizePct.toFloat())
    }
    val previewDp = (VISUALIZER_BASE_DP * sizePct.toInt() / 100).coerceIn(24, 220)

    // Animated fake levels (sine mix) so style/colour/size/speed can be
    // previewed without music playing.
    var tickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(prefs.visualizerSpeedPct) {
        while (true) {
            tickMs = System.currentTimeMillis()
            delay(50)
        }
    }
    val t = tickMs / 1000.0 * (prefs.visualizerSpeedPct / 100.0)
    val fakeLevels = FloatArray(VisualizerBus.BAR_COUNT) { i ->
        val wave = 0.55 + 0.45 * sin(t * 2.2 + i * 0.6)
        val envelope = 0.65 + 0.35 * sin(t * 0.9 + i * 0.23)
        (wave * envelope).coerceIn(0.05, 1.0).toFloat()
    }
    VisualizerCanvas(
        magnitudes = fakeLevels,
        style = prefs.visualizerStyle,
        colorMode = prefs.visualizerColorMode,
        speedPct = prefs.visualizerSpeedPct,
        modifier = Modifier
            .fillMaxWidth()
            .height(previewDp.dp),
    )
    Spacer(Modifier.height(4.dp))
    SettingsBodyText(
        stringResource(R.string.visualizer_preview, previewDp, sizePct.toInt()),
    )

    SettingsLabel(stringResource(R.string.style))
    SettingsChipRows(
        options = listOf(
            VisualizerStyle.BEAM to stringResource(R.string.beam),
            VisualizerStyle.BOX to stringResource(R.string.box_cube),
        ),
        selected = prefs.visualizerStyle,
        onSelect = { style -> vm.updateSettings { it.setVisualizerStyle(style) } },
    )
    Spacer(Modifier.height(8.dp))
    SettingsBodyText(
        stringResource(
            if (prefs.visualizerStyle == VisualizerStyle.BEAM) {
                R.string.beam_desc
            } else {
                R.string.box_desc
            },
        ),
    )

    SettingsLabel(stringResource(R.string.color))
    SettingsChipRows(
        options = listOf(
            VisualizerColorMode.STATIC to stringResource(R.string.static_color),
            VisualizerColorMode.AUTO_RGB to stringResource(R.string.auto_rgb),
        ),
        selected = prefs.visualizerColorMode,
        onSelect = { mode -> vm.updateSettings { it.setVisualizerColorMode(mode) } },
    )

    Spacer(Modifier.height(8.dp))
    SettingsSwitchRow(
        title = stringResource(R.string.visualizer_on),
        description = stringResource(R.string.visualizer_on_desc),
        checked = prefs.visualizerEnabled,
        onCheckedChange = { v -> vm.updateSettings { it.setVisualizer(v) } },
    )

    SettingsLabel(stringResource(R.string.size_label, sizePct.toInt(), previewDp))
    Slider(
        value = sizePct,
        onValueChange = { sizePct = it },
        onValueChangeFinished = {
            vm.updateSettings { it.setVisualizerSizePct(sizePct.toInt()) }
        },
        valueRange = 50f..200f,
        steps = 29,
    )

    var speedPct by remember(prefs.visualizerSpeedPct) {
        mutableFloatStateOf(prefs.visualizerSpeedPct.toFloat())
    }
    SettingsLabel(stringResource(R.string.speed_pct, speedPct.toInt()))
    Slider(
        value = speedPct,
        onValueChange = { speedPct = it },
        onValueChangeFinished = {
            vm.updateSettings { it.setVisualizerSpeedPct(speedPct.toInt()) }
        },
        valueRange = 50f..200f,
        steps = 29,
    )

    var overlayHint by remember { mutableStateOf(false) }
    SettingsSwitchRow(
        title = stringResource(R.string.floating_visualizer),
        description = stringResource(R.string.floating_visualizer_desc),
        checked = prefs.floatingVisualizer,
        onCheckedChange = { v ->
            vm.updateSettings { it.setFloatingVisualizer(v) }
            if (v && !AndroidSettings.canDrawOverlays(context)) {
                overlayHint = true
                runCatching {
                    context.startActivity(
                        Intent(
                            AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }
            } else {
                overlayHint = false
            }
        },
    )
    if (overlayHint || (prefs.floatingVisualizer && !AndroidSettings.canDrawOverlays(context))) {
        SettingsBodyText(stringResource(R.string.overlay_permission_needed))
    }
}

@Composable
private fun LockScreenSection(vm: AppViewModel, prefs: Settings.Prefs) {
    SettingsSwitchRow(
        title = stringResource(R.string.lock_screen_player),
        description = stringResource(R.string.lock_screen_player_desc),
        checked = prefs.lockScreenPlayer,
        onCheckedChange = { v -> vm.updateSettings { it.setLockScreenPlayer(v) } },
    )
}

@Composable
private fun WidgetsSection() {
    Spacer(Modifier.height(8.dp))
    SettingsBodyText(stringResource(R.string.widget_desc))
}

@Composable
private fun LibrarySection(vm: AppViewModel, prefs: Settings.Prefs) {
    val context = LocalContext.current
    val folders = prefs.libraryFolders.lines().filter { it.isNotBlank() }

    val addFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val existing = prefs.libraryFolders.lines().filter { it.isNotBlank() }
            if (uri.toString() !in existing) {
                val updated = (existing + uri.toString()).joinToString("\n")
                vm.updateSettings { it.setLibraryFolders(updated) }
            }
        }
    }

    SettingsLabel(stringResource(R.string.library_folders))
    SettingsBodyText(stringResource(R.string.library_folders_desc))
    Spacer(Modifier.height(8.dp))
    SettingsChipRows(
        options = listOf(
            LibrarySource.ALL to stringResource(R.string.all),
            LibrarySource.INTERNAL to stringResource(R.string.internal),
            LibrarySource.SD_CARD to stringResource(R.string.sd_card),
            LibrarySource.FOLDERS to stringResource(R.string.folders),
        ),
        selected = prefs.librarySource,
        onSelect = { source -> vm.updateSettings { it.setLibrarySource(source) } },
    )

    Spacer(Modifier.height(8.dp))
    SettingsSwitchRow(
        title = stringResource(R.string.selected_folders_only),
        description = stringResource(R.string.selected_folders_only_desc),
        checked = prefs.selectedFoldersOnly,
        onCheckedChange = { v -> vm.updateSettings { it.setSelectedFoldersOnly(v) } },
    )

    SettingsLabel(stringResource(R.string.chosen_folders))
    if (folders.isEmpty()) {
        SettingsBodyText(stringResource(R.string.no_folders_chosen))
    } else {
        folders.forEach { folderUri ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    folderDisplayName(folderUri),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        val updated = folders.filter { it != folderUri }.joinToString("\n")
                        vm.updateSettings { it.setLibraryFolders(updated) }
                    },
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.remove_folder),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    OutlinedButton(onClick = { addFolderLauncher.launch(null) }) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.add_folder))
    }
}

/** Last path segment of a SAF tree URI, e.g. "primary:Music" -> "Music". */
private fun folderDisplayName(uriString: String): String {
    val segment = runCatching { Uri.parse(uriString).lastPathSegment }.getOrNull()
    val name = segment
        ?.substringAfterLast('/')
        ?.substringAfterLast(':')
        ?.trim()
    return if (name.isNullOrBlank()) uriString else name
}

@Composable
private fun UpdatesSection(vm: AppViewModel, prefs: Settings.Prefs) {
    val updateResult by vm.updateResult.collectAsState()

    SettingsSwitchRow(
        title = stringResource(R.string.auto_update_check),
        description = stringResource(R.string.auto_update_desc),
        checked = prefs.autoUpdateCheck,
        onCheckedChange = { v -> vm.updateSettings { it.setAutoUpdateCheck(v) } },
    )
    Spacer(Modifier.height(8.dp))
    SettingsBodyText(stringResource(R.string.current_version, "1.0.0"))
    Spacer(Modifier.height(4.dp))
    SettingsBodyText(
        if (prefs.lastUpdateCheckMs > 0L) {
            stringResource(
                R.string.last_checked,
                DateFormat.getDateTimeInstance().format(Date(prefs.lastUpdateCheckMs)),
            )
        } else {
            stringResource(R.string.never_checked)
        },
    )
    Spacer(Modifier.height(12.dp))
    OutlinedButton(onClick = { vm.checkUpdate() }) {
        Text(stringResource(R.string.check_updates))
    }
    updateResult?.let { result ->
        Spacer(Modifier.height(8.dp))
        Text(result, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AboutSection() {
    val context = LocalContext.current
    var showTerms by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.shirabe_icon),
            contentDescription = stringResource(R.string.mascot_desc),
            modifier = Modifier
                .size(96.dp)
                .clip(RoundedCornerShape(12.dp)),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.about_tagline),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.about_version, "1.0.0"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.about_body), style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.about_license), style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(8.dp))
    SettingsBodyText(stringResource(R.string.about_credits))

    Spacer(Modifier.height(16.dp))
    HorizontalDivider()
    ListItem(
        headlineContent = { Text(stringResource(R.string.terms)) },
        trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        },
        modifier = Modifier.clickable { showTerms = true },
    )
    ListItem(
        headlineContent = { Text(stringResource(R.string.github_repo)) },
        supportingContent = { Text("github.com/saha-likhon/shirabe") },
        trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        },
        modifier = Modifier.clickable {
            runCatching {
                context.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/saha-likhon/shirabe"),
                    ),
                )
            }
        },
    )

    ListItem(
        headlineContent = { Text(stringResource(R.string.about_developer)) },
        supportingContent = { Text("Rakesh Saha Likhon") },
    )
    ListItem(
        headlineContent = { Text(stringResource(R.string.about_telegram)) },
        supportingContent = { Text("@saha807") },
        trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        },
        modifier = Modifier.clickable {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/saha807")),
                )
            }
        },
    )
    ListItem(
        headlineContent = { Text(stringResource(R.string.about_email)) },
        supportingContent = { Text("sahalikhon.official@gmail.com") },
        trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        },
        modifier = Modifier.clickable {
            runCatching {
                context.startActivity(
                    Intent(
                        Intent.ACTION_SENDTO,
                        Uri.parse("mailto:sahalikhon.official@gmail.com"),
                    ),
                )
            }
        },
    )

    if (showTerms) {
        AlertDialog(
            onDismissRequest = { showTerms = false },
            title = { Text(stringResource(R.string.terms)) },
            text = { Text(stringResource(R.string.about_license)) },
            confirmButton = {
                TextButton(onClick = { showTerms = false }) { Text("OK") }
            },
        )
    }
}

@Composable
private fun AccountSection(vm: AppViewModel, prefs: Settings.Prefs) {
    Spacer(Modifier.height(8.dp))
    if (prefs.cookie.isBlank()) {
        Text(
            stringResource(R.string.not_signed_in),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = { vm.go(Screen.SignIn) }) {
            Text(stringResource(R.string.sign_in))
        }
    } else {
        Text(
            stringResource(
                R.string.signed_in_as,
                prefs.accountName.ifBlank { "YouTube Music" },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = { vm.signOut() }) {
            Text(stringResource(R.string.sign_out))
        }
    }
}

@Composable
private fun PlaybackSection(vm: AppViewModel, prefs: Settings.Prefs) {
    SettingsSwitchRow(
        title = stringResource(R.string.wifi_only),
        description = stringResource(R.string.wifi_only_desc),
        checked = prefs.wifiOnlyDownloads,
        onCheckedChange = { v -> vm.updateSettings { it.setWifiOnly(v) } },
    )
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = { vm.go(Screen.Equalizer) }) {
        Text(stringResource(R.string.equalizer))
    }
}

@Composable
private fun BackupSection(vm: AppViewModel) {
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) vm.exportTo(uri) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.importFrom(uri) }

    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { exportLauncher.launch("shirabe-backup.json") }) {
            Text(stringResource(R.string.export_json))
        }
        OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
            Text(stringResource(R.string.import_json))
        }
    }
}
