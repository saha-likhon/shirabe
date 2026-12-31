package com.sahalikhon.shirabe.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.BuildConfig
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.AccentChoice
import com.sahalikhon.shirabe.data.CrashLog
import com.sahalikhon.shirabe.data.Logcat
import com.sahalikhon.shirabe.data.DeviceMusic
import com.sahalikhon.shirabe.data.DohProvider
import com.sahalikhon.shirabe.data.FontChoice
import com.sahalikhon.shirabe.data.LibrarySource
import com.sahalikhon.shirabe.data.MusicSourceChoice
import com.sahalikhon.shirabe.data.PlayerDesign
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.ThemeMode
import com.sahalikhon.shirabe.data.VisualizerColorMode
import com.sahalikhon.shirabe.data.VisualizerStyle
import com.sahalikhon.shirabe.features.DynamicColorToggle
import com.sahalikhon.shirabe.features.LocalBottomChromeInset
import com.sahalikhon.shirabe.ui.theme.fontFamilyFor
import com.sahalikhon.shirabe.player.FloatingMiniPlayerService
import com.sahalikhon.shirabe.player.VisualizerBus
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.Screen
import com.sahalikhon.shirabe.widget.ShirabeWidgetProvider
import java.text.DateFormat
import java.util.Date
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings hub + sections. [SettingsHome] owns its own top bar (hub title,
 * or section title with a back arrow returning to the hub), so the caller
 * in App.kt should render it full-screen without an extra top bar.
 * All writes go through [AppViewModel.updateSettings]; strings come from
 * resources (English only).
 */

private enum class SettingsSection {
    APPEARANCE, VISUALIZER, LOCK_SCREEN, WIDGETS, LIBRARY,
    UPDATES, ABOUT, ACCOUNT, PLAYBACK, BACKUP, STATS,
}

/**
 * Search landing state: [target] is the exact control/card title
 * to highlight and scroll to; the control reports its root Y once
 * via [onPositioned] so SettingsHome can scroll it into view.
 * Internal (not private): SoundLab cards/rows anchor to it too.
 */
internal class SettingsSearchTargetState(
    val target: String?,
    val onPositioned: (String, Int) -> Unit,
)

internal val LocalSettingsSearchTarget =
    compositionLocalOf<SettingsSearchTargetState?> { null }

/** True when [title] is the control a settings search landed on. */
internal fun SettingsSearchTargetState?.matches(title: String): Boolean =
    this?.target?.equals(title, ignoreCase = true) == true

/** Report this control's position when it is the search target. */
internal fun Modifier.settingsSearchAnchor(
    title: String,
    state: SettingsSearchTargetState?,
): Modifier = if (state.matches(title)) {
    this.onGloballyPositioned { coords ->
        state?.onPositioned(title, coords.positionInRoot().y.toInt())
    }
} else {
    this
}

private data class SettingsSearchEntry(
    val label: String,
    val section: SettingsSection,
    val keywords: String,
    /** Exact control/card title to scroll to + highlight;
     *  defaults to [label] when they already match. */
    val target: String = label,
)

/**
 * Searchable settings index: specific options (highlighted in
 * their section on arrival) plus the sections themselves.
 * Keywords carry the words people actually type.
 */
private val settingsSearchEntries = listOf(
    SettingsSearchEntry("Liquid Glass", SettingsSection.APPEARANCE, "glass blur translucent mini player navigation"),
    SettingsSearchEntry("Frosted glass blur", SettingsSection.APPEARANCE, "blur frosted glass haze backdrop"),
    SettingsSearchEntry("Cover colour", SettingsSection.APPEARANCE, "cover color artwork album tint theme"),
    SettingsSearchEntry("Font", SettingsSection.APPEARANCE, "font typeface text inter jakarta hind siliguri serif mono"),
    SettingsSearchEntry("Theme pack", SettingsSection.APPEARANCE, "theme pack accent colour color olive sapphire"),
    SettingsSearchEntry("Player design", SettingsSection.APPEARANCE, "player design classic vinyl minimal now playing"),
    SettingsSearchEntry("Floating mini player", SettingsSection.APPEARANCE, "floating mini player overlay other apps"),
    SettingsSearchEntry("Theme", SettingsSection.APPEARANCE, "theme light dark amoled system appearance"),
    SettingsSearchEntry("Visualizer", SettingsSection.VISUALIZER, "visualizer bars wave beam box floating"),
    SettingsSearchEntry("Lock screen player", SettingsSection.LOCK_SCREEN, "lock screen player"),
    SettingsSearchEntry("Widgets", SettingsSection.WIDGETS, "widget home screen"),
    SettingsSearchEntry("Library", SettingsSection.LIBRARY, "library folders device songs source"),
    SettingsSearchEntry("Updates", SettingsSection.UPDATES, "update version check"),
    SettingsSearchEntry("Account", SettingsSection.ACCOUNT, "account sign in cookie youtube"),
    SettingsSearchEntry("Playback & downloads", SettingsSection.PLAYBACK, "playback downloads crossfade sponsorblock wifi speed pitch equalizer lastfm scrobble"),
    SettingsSearchEntry("Anonymous stats", SettingsSection.STATS, "stats anonymous usage privacy"),
    SettingsSearchEntry("Master preset", SettingsSection.PLAYBACK, "master preset all effects off best quality bypass pure direct reference audiophile", target = "Master preset (all effects off)"),
    SettingsSearchEntry("Lossless untouched path", SettingsSection.PLAYBACK, "lossless flac wav hi-res hires untouched bypass bit perfect bitperfect", target = "Lossless untouched path"),
    SettingsSearchEntry("Night listening", SettingsSection.PLAYBACK, "night volume quiet sleep fine 1 percent cap low", target = "Night volume"),
    SettingsSearchEntry("Car mode EQ", SettingsSection.PLAYBACK, "car mode android auto bluetooth eq preset driving vehicle", target = "Car mode EQ"),
    SettingsSearchEntry("USB DAC exact output", SettingsSection.PLAYBACK, "usb dac exact bit perfect bitperfect output dongle", target = "USB DAC exact output"),
    SettingsSearchEntry("Home region", SettingsSection.PLAYBACK, "region country home trending bangladesh locale"),
    SettingsSearchEntry("Encrypted DNS", SettingsSection.PLAYBACK, "encrypted dns doh cloudflare google privacy resolver"),
    SettingsSearchEntry("Embed cover and lyrics in downloads", SettingsSection.PLAYBACK, "embed cover lyrics download tags id3 flac sidecar"),
    SettingsSearchEntry("Navidrome server", SettingsSection.PLAYBACK, "navidrome subsonic server own collection"),
    SettingsSearchEntry("Headphone correction", SettingsSection.PLAYBACK, "autoeq headphone correction parametric eq earbuds iem harman oratory", target = "Headphone correction (AutoEq)"),
    SettingsSearchEntry("Backup", SettingsSection.BACKUP, "backup restore export import"),
    SettingsSearchEntry("About", SettingsSection.ABOUT, "about version licence license"),
)

private data class SettingsHubItem(
    val section: SettingsSection,
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
)

@Composable
private fun settingsSectionTitle(section: SettingsSection): String = stringResource(
    when (section) {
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
        SettingsSection.STATS -> R.string.anonymous_stats
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHome(vm: AppViewModel) {
    val prefs by vm.prefs.collectAsState()
    var section by remember { mutableStateOf<SettingsSection?>(null) }
    var highlight by remember { mutableStateOf<String?>(null) }
    var highlightTarget by remember { mutableStateOf<String?>(null) }
    // Root Y of the search target control (reported once by the
    // control itself) and of the scroll viewport, for scroll-to.
    var targetRootY by remember { mutableStateOf<Int?>(null) }
    var containerRootY by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(highlight) {
        if (highlight != null) {
            delay(6000)
            highlight = null
            highlightTarget = null
        }
    }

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
                // Section -> hub; hub -> previous screen.
                IconButton(onClick = {
                    if (section != null) section = null else vm.back()
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
        )

        val current = section
        if (current == null) {
            SettingsHubList(onOpen = { target, label, control ->
                section = target
                highlight = label
                highlightTarget = control
                targetRootY = null
            })
        } else {
            // Each section keeps its own scroll position.
            val sectionScroll = rememberSaveable(
                current,
                saver = ScrollState.Saver,
            ) { ScrollState(0) }
            // Scroll the searched control into view once it reports
            // its position (controls sit far down long sections,
            // e.g. Sound Lab at the bottom of Playback).
            LaunchedEffect(highlightTarget, targetRootY, containerRootY) {
                val targetY = targetRootY
                val containerY = containerRootY
                if (highlightTarget != null && targetY != null &&
                    containerY != null
                ) {
                    val dest = (sectionScroll.value + targetY -
                        containerY - 64).coerceAtLeast(0)
                    sectionScroll.animateScrollTo(dest)
                }
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .onGloballyPositioned {
                        containerRootY =
                            it.positionInRoot().y.toInt()
                    }
                    .verticalScroll(sectionScroll)
                    .padding(
                        start = 16.dp, end = 16.dp,
                        bottom = LocalBottomChromeInset.current,
                    ),
            ) {
                Spacer(Modifier.height(8.dp))
                val found = highlight
                if (found != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                MaterialTheme.colorScheme.primaryContainer,
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme
                                .onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            found,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme
                                .onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                highlight = null
                                highlightTarget = null
                            },
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Dismiss",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                CompositionLocalProvider(
                    LocalSettingsSearchTarget provides
                        SettingsSearchTargetState(highlightTarget) { _, y ->
                            // First report only: later layouts are
                            // the scroll animation itself moving it.
                            if (targetRootY == null) targetRootY = y
                        },
                ) {
                when (current) {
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
                    SettingsSection.STATS -> StatsSection(vm, prefs)
                }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun SettingsHubList(
    onOpen: (SettingsSection, String?, String?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val items = listOf(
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
            SettingsSection.STATS, Icons.Filled.BarChart,
            stringResource(R.string.anonymous_stats),
            stringResource(R.string.anonymous_stats_sub),
        ),
        SettingsHubItem(
            SettingsSection.BACKUP, Icons.Filled.Backup,
            stringResource(R.string.backup), stringResource(R.string.backup_sub),
        ),
    )
    val trimmed = query.trim()
    val results = if (trimmed.isEmpty()) {
        emptyList()
    } else {
        settingsSearchEntries.filter { entry ->
            entry.label.contains(trimmed, ignoreCase = true) ||
                entry.keywords.contains(trimmed, ignoreCase = true)
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            bottom = LocalBottomChromeInset.current,
        ),
    ) {
        item {
            Text(
                stringResource(R.string.settings_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search settings") },
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Clear search",
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        if (trimmed.isNotEmpty()) {
            if (results.isEmpty()) {
                item {
                    Text(
                        "No settings match \"$trimmed\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(results, key = { it.label }) { entry ->
                ListItem(
                    headlineContent = { Text(entry.label) },
                    supportingContent = {
                        Text(settingsSectionTitle(entry.section))
                    },
                    leadingContent = {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                        )
                    },
                    modifier = Modifier.clickable {
                        onOpen(entry.section, entry.label, entry.target)
                    },
                )
            }
        } else {
        item {
            ListItem(
                headlineContent = { Text("Add widget") },
                supportingContent = { Text("Add the Shirabe player to your home screen") },
                leadingContent = { Icon(Icons.Filled.Widgets, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                modifier = Modifier.clickable { onOpen(SettingsSection.WIDGETS, null, null) },
            )
            HorizontalDivider()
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
                modifier = Modifier.clickable {
                    onOpen(item.section, null, null)
                },
            )
            if (item.section == SettingsSection.ABOUT) HorizontalDivider()
        }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

// ---------------------------------------------------------------- helpers

@Composable
private fun SettingsLabel(text: String) {
    val searchTarget = LocalSettingsSearchTarget.current
    val highlighted = searchTarget.matches(text)
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .settingsSearchAnchor(text, searchTarget)
            .padding(top = 16.dp, bottom = 8.dp)
            .then(
                if (highlighted) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            MaterialTheme.colorScheme.primaryContainer,
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                } else {
                    Modifier
                },
            ),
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = com.sahalikhon.shirabe.features.shirabeSwitchColors(),
        )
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
    // Single store: the DataStore pref drives theme and widget.
    // In AMOLED the wallpaper accents sit on true black surfaces.
    val appearanceContext = LocalContext.current
    LaunchedEffect(prefs.dynamicColor) {
        // Widget palette follows the same toggle.
        ShirabeWidgetProvider.updateAll(appearanceContext)
    }
    DynamicColorToggle(
        enabled = prefs.dynamicColor,
        onChanged = { v -> vm.updateSettings { it.setDynamicColor(v) } },
    )
    if (prefs.themeMode == ThemeMode.AMOLED) {
        SettingsBodyText(
            "In AMOLED, dynamic color keeps pure-black surfaces " +
                "and only changes the accents.",
        )
    }
    SettingsSwitchRow(
        title = stringResource(R.string.liquid_glass),
        description = stringResource(R.string.liquid_glass_desc),
        checked = prefs.liquidGlass,
        onCheckedChange = { v -> vm.updateSettings { it.setLiquidGlass(v) } },
    )
    SettingsSwitchRow(
        title = "Frosted glass blur",
        description = if (prefs.liquidGlass) {
            "Real backdrop blur behind the mini-player and " +
                "navigation bar. Turn off if scrolling feels slow."
        } else {
            "Real backdrop blur behind the mini-player and " +
                "navigation bar. Turning this on also turns on " +
                "Liquid Glass, which it blurs behind."
        },
        // Effective state only: frosted needs Liquid Glass, so a
        // stored-on frosted with Liquid Glass off must not show
        // as a greyed-out "on". Always tappable; turning it on
        // enables Liquid Glass too.
        checked = prefs.liquidGlass && prefs.frostedGlass,
        onCheckedChange = { v ->
            vm.updateSettings { settings ->
                if (v) settings.setLiquidGlass(true)
                settings.setFrostedGlass(v)
            }
        },
    )
    SettingsSwitchRow(
        title = "Cover colour",
        description = "Tint the app from the current album " +
            "cover. Off keeps your theme pack colours.",
        checked = prefs.coverColorTheme,
        onCheckedChange = { v ->
            vm.updateSettings { it.setCoverColorTheme(v) }
        },
    )

    SettingsLabel("Font")
    SettingsChipRows(
        options = listOf(
            FontChoice.DEFAULT to "Default",
            FontChoice.INTER to "Inter",
            FontChoice.JAKARTA to "Plus Jakarta Sans",
            FontChoice.HIND_SILIGURI to "Hind Siliguri",
            FontChoice.SYSTEM to "System",
            FontChoice.SERIF to "Serif",
            FontChoice.MONO to "Monospace",
        ),
        selected = prefs.fontChoice,
        onSelect = { choice ->
            vm.updateSettings { it.setFontChoice(choice) }
        },
    )
    Spacer(Modifier.height(8.dp))
    Text(
        "Find your sound — Shirabe 123",
        style = MaterialTheme.typography.titleMedium,
        fontFamily = fontFamilyFor(prefs.fontChoice),
    )
    Spacer(Modifier.height(4.dp))
    SettingsBodyText(
        "Default pairs Plus Jakarta Sans headlines with Inter. " +
            "Every other choice applies one font across the app.",
    )

    SettingsLabel("Theme pack")
    val themePack = listOf(
        Triple(AccentChoice.LIME, "Olive", Color(0xFFD7FA77)),
        Triple(AccentChoice.SAPPHIRE, "Sapphire Night", Color(0xFF8EBBFF)),
        Triple(AccentChoice.AMETHYST, "Amethyst Smoke", Color(0xFFCDB4FF)),
        Triple(AccentChoice.SOLAR, "Solar Flare", Color(0xFFFF9A4D)),
        Triple(AccentChoice.INDIGO, "Indigo Wave", Color(0xFF93A5FF)),
        Triple(AccentChoice.MORNYE_GREEN, "Mornye Green", Color(0xFF9FD67A)),
        Triple(AccentChoice.GRAPHITE, "AMOLED Graphite", Color(0xFFC9CBC9)),
        Triple(AccentChoice.MIDNIGHT_ICE, "Midnight Ice", Color(0xFFA8D8FF)),
        Triple(AccentChoice.TEAL_LAGOON, "Teal Lagoon", Color(0xFF7FD1C8)),
        Triple(AccentChoice.POOKIE, "Pookie", Color(0xFFFFB3D1)),
        Triple(AccentChoice.DOCTOR_DOOM, "Doctor Doom", Color(0xFF7FB069)),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        themePack.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (choice, name, colour) ->
                    val selected = prefs.accentChoice == choice
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(colour.copy(alpha = 0.22f))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable {
                                vm.updateSettings { it.setAccentChoice(choice) }
                            }
                            .padding(horizontal = 6.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(colour),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "Selected theme",
                                    tint = Color(0xFF171F0B),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Text(
                            name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 2,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    SettingsBodyText(
        "One seed colour drives the whole app: buttons, highlights, " +
            "player and tinted surfaces change at once. Olive is the " +
            "Shirabe identity.",
    )

    SettingsLabel("Player design")
    SettingsChipRows(
        options = listOf(
            PlayerDesign.CLASSIC to "Classic",
            PlayerDesign.VINYL to "Vinyl",
            PlayerDesign.MINIMAL to "Minimal",
        ),
        selected = prefs.playerDesign,
        onSelect = { design ->
            vm.updateSettings { it.setPlayerDesign(design) }
        },
    )
    Spacer(Modifier.height(8.dp))
    SettingsBodyText(
        "Classic is the full cover, Vinyl is a round record with " +
            "centred titles, Minimal keeps a small cover and more air. " +
            "You can also change it inside Now Playing.",
    )

    val floatingContext = LocalContext.current
    var floatingHint by remember { mutableStateOf(false) }
    SettingsSwitchRow(
        title = "Floating mini player (video only)",
        description = "Video only. Audio uses the home-screen widget instead. " +
            "Needs display-over-apps permission.",
        checked = prefs.floatingMiniPlayer,
        onCheckedChange = { v ->
            vm.updateSettings { it.setFloatingMiniPlayer(v) }
            if (v) {
                if (AndroidSettings.canDrawOverlays(floatingContext)) {
                    floatingHint = false
                    FloatingMiniPlayerService.start(floatingContext)
                } else {
                    floatingHint = true
                    runCatching {
                        floatingContext.startActivity(
                            Intent(
                                AndroidSettings
                                    .ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse(
                                    "package:${floatingContext.packageName}",
                                ),
                            ),
                        )
                    }
                }
            } else {
                floatingHint = false
                FloatingMiniPlayerService.stop(floatingContext)
            }
        },
    )
    if (floatingHint ||
        (prefs.floatingMiniPlayer &&
            !AndroidSettings.canDrawOverlays(floatingContext))
    ) {
        SettingsBodyText(stringResource(R.string.overlay_permission_needed))
    }
}

@Composable
private fun VisualizerSection(vm: AppViewModel, prefs: Settings.Prefs) {
    val context = LocalContext.current

    var sizePct by remember(prefs.visualizerSizePct) {
        mutableFloatStateOf(prefs.visualizerSizePct.toFloat())
    }
    var opacityPct by remember(prefs.visualizerOpacityPct) {
        mutableFloatStateOf(prefs.visualizerOpacityPct.toFloat())
    }
    // Size = max bar height of the full-screen overlay; the
    // preview box itself is capped so Settings stays compact.
    val previewDp = (VISUALIZER_BASE_DP * sizePct.toInt() / 100).coerceIn(60, VISUALIZER_MAX_DP)

    // REAL preview only: live PCM levels from VisualizerBus.
    // No fake/sine animation — flat when nothing plays.
    val liveLevels = VisualizerBus.levels.collectAsState()
    androidx.compose.runtime.DisposableEffect(Unit) {
        VisualizerBus.acquireSurface()
        onDispose { VisualizerBus.releaseSurface() }
    }
    VisualizerCanvas(
        magnitudesState = liveLevels,
        style = prefs.visualizerStyle,
        colorMode = prefs.visualizerColorMode,
        speedPct = prefs.visualizerSpeedPct,
        opacityPct = opacityPct.toInt(),
        maxBarHeightDp = previewDp,
        modifier = Modifier
            .fillMaxWidth()
            .height(previewDp.coerceAtMost(170).dp),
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
    var audioPermissionGranted by remember {
        mutableStateOf(
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.RECORD_AUDIO,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> audioPermissionGranted = granted }
    SettingsSwitchRow(
        title = stringResource(R.string.visualizer_on),
        description = stringResource(R.string.visualizer_on_desc),
        checked = prefs.visualizerEnabled,
        onCheckedChange = { v ->
            vm.updateSettings { it.setVisualizer(v) }
            // Request only when the user turns the visualizer on.
            if (v && !audioPermissionGranted) {
                audioPermissionLauncher.launch(
                    android.Manifest.permission.RECORD_AUDIO,
                )
            }
        },
    )
    SettingsBodyText(stringResource(R.string.visualizer_permission_desc))
    SettingsBodyText(
        stringResource(
            if (audioPermissionGranted) {
                R.string.visualizer_permission_granted
            } else {
                R.string.visualizer_permission_denied
            },
        ),
    )
    SettingsSwitchRow(
        title = stringResource(R.string.visualizer_in_app),
        description = stringResource(R.string.visualizer_in_app_desc),
        checked = prefs.visualizerInApp,
        onCheckedChange = { v ->
            vm.updateSettings { it.setVisualizerInApp(v) }
        },
    )
    SettingsSwitchRow(
        title = stringResource(R.string.visualizer_lock),
        description = stringResource(R.string.visualizer_lock_desc),
        checked = prefs.visualizerLock,
        onCheckedChange = { v ->
            vm.updateSettings { it.setVisualizerLock(v) }
        },
    )
    SettingsSwitchRow(
        title = stringResource(R.string.visualizer_wallpaper),
        description = stringResource(R.string.visualizer_wallpaper_desc),
        checked = prefs.visualizerWallpaper,
        onCheckedChange = { v ->
            vm.updateSettings { it.setVisualizerWallpaper(v) }
            if (v) {
                // Wallpaper must be chosen by the user in the
                // system picker; Android allows no silent set.
                val component = android.content.ComponentName(
                    context,
                    com.sahalikhon.shirabe.player
                        .VisualizerWallpaperService::class.java,
                )
                val opened = runCatching {
                    context.startActivity(
                        Intent(
                            android.app.WallpaperManager
                                .ACTION_CHANGE_LIVE_WALLPAPER,
                        ).putExtra(
                            android.app.WallpaperManager
                                .EXTRA_LIVE_WALLPAPER_COMPONENT,
                            component,
                        ),
                    )
                }.isSuccess
                if (!opened) {
                    runCatching {
                        context.startActivity(
                            Intent(
                                android.app.WallpaperManager
                                    .ACTION_LIVE_WALLPAPER_CHOOSER,
                            ),
                        )
                    }
                }
            }
        },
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

    SettingsLabel(stringResource(R.string.visualizer_opacity, opacityPct.toInt()))
    Slider(
        value = opacityPct,
        onValueChange = { opacityPct = it },
        onValueChangeFinished = {
            vm.updateSettings { it.setVisualizerOpacityPct(opacityPct.toInt()) }
        },
        valueRange = 5f..100f,
        steps = 18,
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
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showHelp by remember { mutableStateOf(false) }
    var pinStatus by remember { mutableStateOf<String?>(null) }
    Spacer(Modifier.height(8.dp))
    SettingsBodyText(stringResource(R.string.widget_desc))
    Spacer(Modifier.height(12.dp))
    // Some launchers (FuntouchOS/iQOO, MIUI/Xiaomi) accept the pin
    // request and silently do nothing, so always show manual steps
    // too, and verify afterwards instead of closing silently.
    OutlinedButton(onClick = { showHelp = true }) {
        Text("Add widget to home screen")
    }
    pinStatus?.let { status ->
        Spacer(Modifier.height(8.dp))
        SettingsBodyText(status)
    }
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("Add Shirabe widget") },
            text = {
                Text(
                    "1. Long-press an empty area on your home screen\n" +
                        "2. Tap Widgets\n" +
                        "3. Find Shirabe and drag it to your home screen\n\n" +
                        "Or tap Add below and confirm if your phone asks.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showHelp = false
                    val widgetManager =
                        android.appwidget.AppWidgetManager.getInstance(context)
                    val provider = android.content.ComponentName(
                        context,
                        com.sahalikhon.shirabe.widget
                            .ShirabeWidgetProvider::class.java,
                    )
                    val before = runCatching {
                        widgetManager.getAppWidgetIds(provider).size
                    }.getOrDefault(0)
                    val requested = if (
                        android.os.Build.VERSION.SDK_INT >=
                        android.os.Build.VERSION_CODES.O &&
                        widgetManager.isRequestPinAppWidgetSupported
                    ) {
                        runCatching {
                            widgetManager.requestPinAppWidget(
                                provider,
                                null,
                                null,
                            )
                        }.getOrDefault(false)
                    } else {
                        false
                    }
                    if (!requested) {
                        pinStatus = "This phone did not accept the " +
                            "add request. Long-press home screen > " +
                            "Widgets > Shirabe."
                        android.widget.Toast.makeText(
                            context,
                            "Long-press home screen > Widgets > Shirabe",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        pinStatus = "Confirm on your home screen " +
                            "if your phone asks…"
                        // MIUI/Xiaomi silently drops the pin when
                        // "Home screen shortcuts" permission is off,
                        // even though the request returns true.
                        // Verify a widget actually appeared.
                        scope.launch {
                            delay(5_000)
                            val after = runCatching {
                                widgetManager.getAppWidgetIds(provider).size
                            }.getOrDefault(before)
                            pinStatus = if (after > before) {
                                "Widget added to your home screen."
                            } else {
                                "No widget was added. On Xiaomi, " +
                                    "allow Settings > Apps > Shirabe > " +
                                    "Permissions > Home screen " +
                                    "shortcuts, then try again — or " +
                                    "long-press home screen > " +
                                    "Widgets > Shirabe."
                            }
                        }
                    }
                }) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showHelp = false }) {
                    Text("Close")
                }
            },
        )
    }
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
            val updated = if (uri.toString() in existing) {
                existing.joinToString("\n")
            } else {
                (existing + uri.toString()).joinToString("\n")
            }
            // Picking a folder here makes it the offline source,
            // exactly like the onboarding choice.
            vm.setMusicSource(
                MusicSourceChoice.FOLDER,
                folderUri = uri.toString(),
                libraryFolders = updated,
                scan = true,
            )
        }
    }

    val allowAllLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        // Only switch source when actually granted, else every
        // launch/Library visit would nag for the same permission.
        if (granted) vm.setMusicSource(MusicSourceChoice.ALL_AUDIO, scan = true)
    }

    SettingsLabel("Where your songs come from")
    SettingsBodyText(
        when (prefs.musicSourceChoice) {
            MusicSourceChoice.FOLDER ->
                "Only songs inside your chosen folder are shown."
            MusicSourceChoice.ALL_AUDIO ->
                "Every song on your phone and SD card is shown."
            else -> "Choose a folder, or allow all audio on this phone."
        },
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { addFolderLauncher.launch(null) }) {
            Text("Choose a folder")
        }
        OutlinedButton(
            onClick = { allowAllLauncher.launch(DeviceMusic.permission) },
        ) {
            Text("Allow all audio")
        }
    }
    Spacer(Modifier.height(8.dp))

    if (prefs.musicSourceChoice == MusicSourceChoice.FOLDER) {
        // Folder mode ignores the source filter below: hide the
        // dead controls instead of letting them do nothing.
        SettingsBodyText(
            "Folder mode is on, so the source filter below does " +
                "not apply. Choose \"Allow all audio\" above to use it.",
        )
        Spacer(Modifier.height(8.dp))
    }
    SettingsLabel(stringResource(R.string.library_folders))
    SettingsBodyText(stringResource(R.string.library_folders_desc))
    Spacer(Modifier.height(8.dp))
    if (prefs.musicSourceChoice != MusicSourceChoice.FOLDER) {
    SettingsChipRows(
        options = listOf(
            LibrarySource.ALL to stringResource(R.string.all),
            LibrarySource.INTERNAL to stringResource(R.string.internal),
            LibrarySource.SD_CARD to stringResource(R.string.sd_card),
            LibrarySource.FOLDERS to stringResource(R.string.folders),
        ),
        selected = prefs.librarySource,
        onSelect = { source -> vm.updateSettingsAndRescan { it.setLibrarySource(source) } },
    )

    Spacer(Modifier.height(8.dp))
    SettingsSwitchRow(
        title = stringResource(R.string.selected_folders_only),
        description = stringResource(R.string.selected_folders_only_desc),
        checked = prefs.selectedFoldersOnly,
        onCheckedChange = { v -> vm.updateSettingsAndRescan { it.setSelectedFoldersOnly(v) } },
    )
    }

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
                        if (folderUri == prefs.onboardingFolderUri) {
                            // The removed folder WAS the offline source:
                            // clear it so Library stops scanning it.
                            vm.setMusicSource(
                                MusicSourceChoice.SKIPPED,
                                libraryFolders = updated,
                                scan = true,
                            )
                            vm.updateSettings { it.setOnboardingFolderUri("") }
                        } else {
                            vm.updateSettingsAndRescan { it.setLibraryFolders(updated) }
                        }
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
    SettingsBodyText(stringResource(R.string.current_version, BuildConfig.VERSION_NAME))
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
    val clipboard = LocalClipboardManager.current
    var showTerms by remember { mutableStateOf(false) }
    var crashEntry by remember { mutableStateOf(CrashLog.lastEntry(context)) }
    var showCrash by remember { mutableStateOf(false) }
    var crashCopied by remember { mutableStateOf(false) }
    var showLogcat by remember { mutableStateOf(false) }
    var logcatText by remember { mutableStateOf("") }
    var logcatCopied by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.shirabe_icon),
            contentDescription = stringResource(R.string.app_icon_desc),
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
            stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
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
    crashEntry?.let {
        ListItem(
            headlineContent = { Text(stringResource(R.string.crash_log)) },
            supportingContent = { Text(stringResource(R.string.crash_log_sub)) },
            trailingContent = {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                )
            },
            modifier = Modifier.clickable { showCrash = true },
        )
    }
    ListItem(
        headlineContent = {
            Text("Credits: Metrolist, Hibiki (GPL-3.0), AutoEq (MIT)")
        },
        supportingContent = { Text("Shirabe is free and open-source under GPL-3.0") },
    )
    ListItem(
        headlineContent = { Text("Logcat") },
        supportingContent = { Text("View, copy or share this app's recent logs") },
        trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        },
        modifier = Modifier.clickable {
            logcatText = "Loading…"
            showLogcat = true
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

    if (showCrash) {
        val entry = crashEntry.orEmpty()
        val shareLabel = stringResource(R.string.crash_log_share)
        AlertDialog(
            onDismissRequest = { showCrash = false },
            title = { Text(stringResource(R.string.crash_log)) },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    SelectionContainer {
                        Text(
                            entry,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    if (crashCopied) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.crash_log_copied),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(entry))
                    crashCopied = true
                }) { Text(stringResource(R.string.crash_log_copy)) }
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Shirabe crash log")
                                    putExtra(Intent.EXTRA_TEXT, entry)
                                },
                                shareLabel,
                            ),
                        )
                    }
                }) { Text(stringResource(R.string.crash_log_share)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    CrashLog.clear(context)
                    crashEntry = null
                    showCrash = false
                }) { Text(stringResource(R.string.crash_log_clear)) }
                TextButton(onClick = { showCrash = false }) { Text("OK") }
            },
        )
    }
    if (showLogcat) {
        LaunchedEffect(showLogcat) {
            logcatText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                Logcat.dump()
            }
        }
        AlertDialog(
            onDismissRequest = { showLogcat = false },
            title = { Text("Logcat") },
            text = {
                Column(
                    Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                ) {
                    SelectionContainer {
                        Text(logcatText, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                    if (logcatCopied) {
                        Spacer(Modifier.height(8.dp))
                        Text("Copied", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(logcatText)); logcatCopied = true
                }) { Text("Copy") }
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Shirabe logcat")
                                putExtra(Intent.EXTRA_TEXT, logcatText)
                            }, "Share logcat"))
                    }
                }) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = { showLogcat = false }) { Text("OK") }
            },
        )
    }
    if (showTerms) {
        AlertDialog(
            onDismissRequest = { showTerms = false },
            title = { Text(stringResource(R.string.terms)) },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    TermsCards()
                }
            },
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
    SettingsLabel("Home region")
    SettingsBodyText(
        "Trending and Home shelves follow your country, like " +
            "YouTube Music. Auto detects it from your phone's " +
            "locale and timezone; pick a country to override. " +
            "Currently: " +
            com.sahalikhon.shirabe.data.Region.displayName(
                com.sahalikhon.shirabe.data.Region.current(),
            ) + ". Home reloads automatically when this changes.",
    )
    Spacer(Modifier.height(8.dp))
    SettingsChipRows(
        options = listOf(
            "" to "Auto",
            "BD" to "Bangladesh",
            "IN" to "India",
            "PK" to "Pakistan",
            "US" to "United States",
            "GB" to "United Kingdom",
        ),
        selected = prefs.regionOverride,
        onSelect = { v ->
            vm.updateSettings { it.setRegionOverride(v) }
        },
    )
    SettingsLabel("Encrypted DNS")
    SettingsBodyText(
        "Route the app's lookups (search, lyrics, downloads, " +
            "artwork) through DNS-over-HTTPS so your network " +
            "cannot see which music servers you contact. Off by " +
            "default. If the encrypted resolver is unreachable, " +
            "Shirabe falls back to normal DNS so nothing breaks. " +
            "Song streaming itself still uses the system resolver.",
    )
    Spacer(Modifier.height(8.dp))
    SettingsChipRows(
        options = listOf(
            DohProvider.OFF to "Off (system DNS)",
            DohProvider.CLOUDFLARE to "Cloudflare (1.1.1.1)",
            DohProvider.GOOGLE to "Google (8.8.8.8)",
        ),
        selected = prefs.dohProvider,
        onSelect = { v -> vm.updateSettings { it.setDohProvider(v) } },
    )
    SettingsSwitchRow(
        title = "Embed cover and lyrics in downloads",
        description = "When a download finishes, put its cover " +
            "art and lyrics inside the file (MP3 and FLAC). " +
            "Other formats get .lrc lyrics and cover files " +
            "saved next to the download instead.",
        checked = prefs.embedDownloadTags,
        onCheckedChange = { v ->
            vm.updateSettings { it.setEmbedDownloadTags(v) }
        },
    )
    SettingsLabel("Navidrome server")
    SettingsBodyText(
        if (prefs.subsonicUrl.isBlank()) {
            "No server connected yet. Add your Navidrome or " +
                "Subsonic server in Atelier > Discover > Server."
        } else {
            "Connected server: ${prefs.subsonicUrl} " +
                "(user ${prefs.subsonicUser}). Manage it in " +
                "Atelier > Discover > Server."
        },
    )
    SettingsSwitchRow(
        title = stringResource(R.string.wifi_only),
        description = stringResource(R.string.wifi_only_desc),
        checked = prefs.wifiOnlyDownloads,
        onCheckedChange = { v -> vm.updateSettings { it.setWifiOnly(v) } },
    )
    SettingsSwitchRow(
        title = stringResource(R.string.sponsorblock),
        description = stringResource(R.string.sponsorblock_desc),
        checked = prefs.sponsorBlockEnabled,
        onCheckedChange = { v -> vm.updateSettings { it.setSponsorBlock(v) } },
    )
    SettingsSwitchRow(
        title = stringResource(R.string.backup_stream),
        description = stringResource(R.string.backup_stream_desc),
        checked = prefs.jioSaavnFallback,
        onCheckedChange = { v -> vm.updateSettings { it.setJioSaavnFallback(v) } },
    )
    SettingsSwitchRow(
        title = "Volume normalization",
        description = "Per-track gain from ReplayGain/R128 tags " +
            "in local files. Songs without loudness tags " +
            "(most streams) get a fixed assumed-loudness " +
            "adjustment, not a measured one, so results vary.",
        checked = prefs.volumeNormalization,
        onCheckedChange = { v ->
            vm.updateSettings { it.setVolumeNormalization(v) }
        },
    )
    if (prefs.volumeNormalization) {
        var targetDb by remember(prefs.normalizationTargetDb) {
            mutableFloatStateOf(prefs.normalizationTargetDb)
        }
        SettingsLabel(
            "Normalization target: ${targetDb.toInt()} LUFS",
        )
        Slider(
            value = targetDb,
            onValueChange = { targetDb = it },
            onValueChangeFinished = {
                vm.updateSettings {
                    it.setNormalizationTargetDb(
                        targetDb.toInt().toFloat(),
                    )
                }
            },
            valueRange = -23f..-8f,
            steps = 14,
        )
        SettingsBodyText(
            "Louder target (-8) raises quiet songs more; quieter " +
                "target (-23) leaves more headroom. -14 is the " +
                "usual streaming level.",
        )
    }
    SettingsSwitchRow(
        title = "Sleep timer fade-out",
        description = "Fade the volume down over the last seconds " +
            "of the sleep timer instead of stopping suddenly.",
        checked = prefs.sleepFadeOut,
        onCheckedChange = { v -> vm.updateSettings { it.setSleepFadeOut(v) } },
    )
    SettingsSwitchRow(
        title = "Pause when headphones unplug",
        description = "Pause playback when headphones or a " +
            "Bluetooth output disconnects.",
        checked = prefs.pauseOnHeadphoneUnplug,
        onCheckedChange = { v ->
            vm.updateSettings { settings ->
                settings.setPauseOnHeadphoneUnplug(v)
                // Resume depends on the unplug pause: turning pause
                // off turns resume off too, never a dead toggle.
                if (!v) settings.setResumeOnHeadphonePlug(false)
            }
        },
    )
    SettingsSwitchRow(
        title = "Resume when headphones reconnect",
        description = if (prefs.pauseOnHeadphoneUnplug) {
            "Resume after a headphone-unplug pause when " +
                "the output reconnects."
        } else {
            "Needs \"Pause when headphones unplug\" above: " +
                "there is no unplug pause to resume from without it."
        },
        checked = prefs.resumeOnHeadphonePlug &&
            prefs.pauseOnHeadphoneUnplug,
        enabled = prefs.pauseOnHeadphoneUnplug,
        onCheckedChange = { v ->
            vm.updateSettings { it.setResumeOnHeadphonePlug(v) }
        },
    )
    SettingsSwitchRow(
        title = "Personalized autoplay",
        description = "When the queue ends, keep playing songs " +
            "picked on this device from your listening history.",
        checked = prefs.personalizedAutoplay,
        onCheckedChange = { v ->
            vm.updateSettings { it.setPersonalizedAutoplay(v) }
        },
    )
    SettingsSwitchRow(
        title = "Resume long songs",
        description = "Songs longer than 10 minutes restart where " +
            "you left off instead of from the beginning.",
        checked = prefs.resumeLongSongs,
        onCheckedChange = { v ->
            vm.updateSettings { it.setResumeLongSongs(v) }
        },
    )
    SettingsSwitchRow(
        title = "Music haptics",
        description = "Gentle vibration in time with the music " +
            "while a song plays.",
        checked = prefs.musicHaptics,
        onCheckedChange = { v -> vm.updateSettings { it.setMusicHaptics(v) } },
    )
    if (prefs.musicHaptics) {
        var hapticsIntensity by remember(prefs.musicHapticsIntensity) {
            mutableFloatStateOf(prefs.musicHapticsIntensity.toFloat())
        }
        SettingsLabel("Music haptics intensity: ${hapticsIntensity.toInt()}%")
        Slider(
            value = hapticsIntensity,
            onValueChange = { hapticsIntensity = it },
            onValueChangeFinished = {
                vm.updateSettings {
                    it.setMusicHapticsIntensity(hapticsIntensity.toInt())
                }
            },
            valueRange = 0f..100f,
        )
    }

    var crossfadeSec by remember(prefs.crossfadeSec) {
        mutableFloatStateOf(prefs.crossfadeSec.toFloat())
    }
    SettingsLabel(
        stringResource(
            R.string.crossfade_label,
            if (crossfadeSec.toInt() == 0) {
                stringResource(R.string.crossfade_off)
            } else {
                "${crossfadeSec.toInt()}s"
            },
        ),
    )
    Slider(
        value = crossfadeSec,
        onValueChange = { crossfadeSec = it },
        onValueChangeFinished = {
            vm.updateSettings { it.setCrossfadeSec(crossfadeSec.toInt()) }
        },
        valueRange = 0f..12f,
        steps = 11,
    )
    SettingsBodyText(stringResource(R.string.crossfade_desc))

    // Last.fm key: saved debounced while typing, and immediately on
    // the keyboard Done action. Local state re-seeds from prefs, so
    // the stored (trimmed) value is what stays on screen.
    var lastFmKey by remember(prefs.lastFmApiKey) { mutableStateOf(prefs.lastFmApiKey) }
    LaunchedEffect(lastFmKey) {
        if (lastFmKey.trim() != prefs.lastFmApiKey) {
            delay(800)
            vm.updateSettings { it.setLastFmApiKey(lastFmKey.trim()) }
        }
    }
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
        value = lastFmKey,
        onValueChange = { lastFmKey = it },
        label = { Text(stringResource(R.string.lastfm_key)) },
        supportingText = { Text(stringResource(R.string.lastfm_key_desc)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = {
                vm.updateSettings { it.setLastFmApiKey(lastFmKey.trim()) }
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    )

    SettingsSwitchRow(
        title = "Last.fm scrobbling",
        description = "Send played songs to your Last.fm profile " +
            "after half the song (or 4 minutes) has played. " +
            "Needs your own API key, shared secret and session key.",
        checked = prefs.lastFmScrobble,
        onCheckedChange = { v ->
            vm.updateSettings { it.setLastFmScrobble(v) }
        },
    )
    if (prefs.lastFmScrobble) {
        var lastFmSecret by remember(prefs.lastFmSecret) {
            mutableStateOf(prefs.lastFmSecret)
        }
        LaunchedEffect(lastFmSecret) {
            if (lastFmSecret.trim() != prefs.lastFmSecret) {
                delay(800)
                vm.updateSettings { it.setLastFmSecret(lastFmSecret) }
            }
        }
        OutlinedTextField(
            value = lastFmSecret,
            onValueChange = { lastFmSecret = it },
            label = { Text("Last.fm shared secret") },
            supportingText = {
                Text("From your Last.fm API account. Stored only on this phone.")
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    vm.updateSettings { it.setLastFmSecret(lastFmSecret) }
                },
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        var lastFmSession by remember(prefs.lastFmSessionKey) {
            mutableStateOf(prefs.lastFmSessionKey)
        }
        LaunchedEffect(lastFmSession) {
            if (lastFmSession.trim() != prefs.lastFmSessionKey) {
                delay(800)
                vm.updateSettings { it.setLastFmSessionKey(lastFmSession) }
            }
        }
        OutlinedTextField(
            value = lastFmSession,
            onValueChange = { lastFmSession = it },
            label = { Text("Last.fm session key") },
            supportingText = {
                Text(
                    "The session key (sk) from Last.fm API auth for " +
                        "your account. Scrobbling stays off until " +
                        "key, secret and session are all filled in.",
                )
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    vm.updateSettings {
                        it.setLastFmSessionKey(lastFmSession)
                    }
                },
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        SettingsBodyText(
            if (prefs.lastFmApiKey.isNotBlank() &&
                prefs.lastFmSecret.isNotBlank() &&
                prefs.lastFmSessionKey.isNotBlank()
            ) {
                "Scrobbling is ready: songs will appear on Last.fm " +
                    "as they play."
            } else {
                "Fill in the API key above plus secret and session " +
                    "key to start scrobbling."
            },
        )
    }

    // Bandsintown app ID: same debounced-save pattern as Last.fm.
    // Blank = artist pages show honest "Find concerts" links only.
    var bandsintownId by remember(prefs.bandsintownAppId) {
        mutableStateOf(prefs.bandsintownAppId)
    }
    LaunchedEffect(bandsintownId) {
        if (bandsintownId.trim() != prefs.bandsintownAppId) {
            delay(800)
            vm.updateSettings { it.setBandsintownAppId(bandsintownId) }
        }
    }
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
        value = bandsintownId,
        onValueChange = { bandsintownId = it },
        label = { Text("Bandsintown app ID (optional)") },
        supportingText = {
            Text(
                "For concert listings on artist pages. Without " +
                    "one, artist pages show Find concerts links.",
            )
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = {
                vm.updateSettings { it.setBandsintownAppId(bandsintownId) }
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    )

    Spacer(Modifier.height(16.dp))
    SoundSettingsSection(vm)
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
    SettingsBodyText(
        "One backup file with your library, playlists and " +
            "settings — the same backup as Atelier > Backup. " +
            "Sign-in cookie and API keys are never included. " +
            "Importing merges and never deletes what is here.",
    )
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { exportLauncher.launch("shirabe-backup.json") }) {
            Text(stringResource(R.string.export_json))
        }
        OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
            Text(stringResource(R.string.import_json))
        }
    }
}

@Composable
private fun StatsSection(vm: AppViewModel, prefs: Settings.Prefs) {
    SettingsSwitchRow(
        title = stringResource(R.string.anonymous_stats_toggle),
        description = stringResource(R.string.anonymous_stats_desc),
        checked = prefs.anonymousStats,
        // Turning off also purges the unsent queue; plays made
        // while off are never uploaded later.
        onCheckedChange = { v -> vm.setAnonymousStats(v) },
    )
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = { vm.go(Screen.Stats) }) {
        Text(stringResource(R.string.your_stats))
    }
    Spacer(Modifier.height(16.dp))
    SettingsBodyText(stringResource(R.string.stats_reset_id_desc))
    Spacer(Modifier.height(8.dp))
    var resetDone by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = {
            // Also purges the unsent queue, so old events cannot
            // be re-linked to the new ID.
            vm.resetStatsInstallId()
            resetDone = true
        },
    ) {
        Text(stringResource(R.string.stats_reset_id))
    }
    if (resetDone) {
        Spacer(Modifier.height(8.dp))
        SettingsBodyText(stringResource(R.string.stats_id_reset_done))
    }
}
