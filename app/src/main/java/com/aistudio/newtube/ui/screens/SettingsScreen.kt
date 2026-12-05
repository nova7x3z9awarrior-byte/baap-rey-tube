package com.aistudio.newtube.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aistudio.newtube.domain.model.PreferredDecoder
import com.aistudio.newtube.domain.model.StartupPage
import com.aistudio.newtube.domain.model.ThemeMode
import com.aistudio.newtube.ui.utils.Formatters
import com.aistudio.newtube.ui.viewmodels.SettingsViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    bottomPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val errorLogs by viewModel.errorLogs.collectAsStateWithLifecycle()
    val cacheBytes by viewModel.cacheBytes.collectAsStateWithLifecycle()
    val mediaCacheBytes by viewModel.mediaCacheBytes.collectAsStateWithLifecycle()
    val downloadsBytes by viewModel.downloadsBytes.collectAsStateWithLifecycle()
    val transportDiagnostics by viewModel.transportDiagnostics.collectAsStateWithLifecycle()
    val bandwidthSnapshot by viewModel.bandwidthSnapshot.collectAsStateWithLifecycle()

    var activePicker by remember { mutableStateOf<String?>(null) }
    var showErrorLogsDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            title = { Text("Settings", style = MaterialTheme.typography.titleLarge) }
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = bottomPadding + 24.dp)
        ) {
            // GENERAL
            item { SectionHeader("General") }
            item {
                ListItem(
                    headlineContent = { Text("Appearance") },
                    supportingContent = { Text(settings.themeMode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    modifier = Modifier.clickable { activePicker = "theme" }.testTag("setting_theme")
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Content Region & Language") },
                    supportingContent = { Text("${settings.languageCode.uppercase()} · ${settings.countryCode.uppercase()}") },
                    modifier = Modifier.clickable { activePicker = "region" }.testTag("setting_region")
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Startup Page") },
                    supportingContent = { Text(settings.startupPage.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    modifier = Modifier.clickable { activePicker = "startup" }.testTag("setting_startup")
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp)) }

            // PLAYBACK
            item { SectionHeader("Playback") }
            item {
                ListItem(
                    headlineContent = { Text("Default Video Quality") },
                    supportingContent = { Text("${settings.defaultQualityHeight}p") },
                    modifier = Modifier.clickable { activePicker = "quality" }.testTag("setting_quality")
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Default Playback Speed") },
                    supportingContent = { Text("${settings.defaultPlaybackSpeed}x") },
                    modifier = Modifier.clickable { activePicker = "speed" }.testTag("setting_speed")
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Video Decoder") },
                    supportingContent = { Text(settings.preferredDecoder.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    modifier = Modifier.clickable { activePicker = "decoder" }.testTag("setting_decoder")
                )
            }
            item {
                SwitchSettingRow(
                    title = "Background Audio Playback",
                    subtitle = "Continue playing audio when app is minimized",
                    checked = settings.audioOnlyBackground,
                    onCheckedChange = viewModel::setAudioOnlyBackground
                )
            }
            item {
                SwitchSettingRow(
                    title = "Auto-Play Next Video",
                    subtitle = "Automatically play the next queued or related video",
                    checked = settings.autoPlayNext,
                    onCheckedChange = viewModel::setAutoPlayNext
                )
            }
            item {
                SwitchSettingRow(
                    title = "Player Touch Gestures",
                    subtitle = "Vertical swipe for brightness & volume, double-tap seek",
                    checked = settings.gestureControlsEnabled,
                    onCheckedChange = viewModel::setGestureControls
                )
            }
            item {
                SwitchSettingRow(
                    title = "SponsorBlock Auto-Skip",
                    subtitle = "Automatically skip sponsored segments via sponsor.ajay.app",
                    checked = settings.sponsorBlockEnabled,
                    onCheckedChange = viewModel::setSponsorBlock
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Subtitle Text Size") },
                    supportingContent = { Text("${settings.subtitleTextSizeSp.toInt()}sp") },
                    modifier = Modifier.clickable { activePicker = "sub_size" }.testTag("setting_sub_size")
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Subtitle Caption Style") },
                    supportingContent = { Text(settings.subtitleCaptionStyle) },
                    modifier = Modifier.clickable { activePicker = "sub_style" }.testTag("setting_sub_style")
                )
            }
            item {
                SwitchSettingRow(
                    title = "Subtitle Background Box",
                    subtitle = "Draw solid dark backdrop behind captions",
                    checked = settings.subtitleBackgroundEnabled,
                    onCheckedChange = viewModel::setSubtitleBackgroundEnabled
                )
            }
            item {
                SwitchSettingRow(
                    title = "DeArrow Clean Titles",
                    subtitle = "Replace clickbait video titles with community titles",
                    checked = settings.deArrowEnabled,
                    onCheckedChange = viewModel::setDeArrow
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp)) }

            // DOWNLOADS
            item { SectionHeader("Downloads") }
            item {
                ListItem(
                    headlineContent = { Text("Download Storage Path") },
                    supportingContent = {
                        Text("${viewModel.getDownloadPath()}\nUsed: ${Formatters.formatFileSize(downloadsBytes)}")
                    }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Default Download Quality") },
                    supportingContent = { Text("${settings.defaultDownloadQualityHeight}p") },
                    modifier = Modifier.clickable { activePicker = "dl_quality" }.testTag("setting_dl_quality")
                )
            }
            item {
                SwitchSettingRow(
                    title = "Wi-Fi Only Downloads",
                    subtitle = "Pause scheduled downloads on metered mobile data",
                    checked = settings.wifiOnlyDownloads,
                    onCheckedChange = viewModel::setWifiOnlyDownloads
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Max Concurrent Downloads") },
                    supportingContent = { Text("${settings.concurrentDownloadLimit} parallel tasks") },
                    modifier = Modifier.clickable { activePicker = "dl_limit" }
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp)) }

            // HISTORY & PRIVACY
            item { SectionHeader("History & Privacy") }
            item {
                SwitchSettingRow(
                    title = "Save Watch History",
                    subtitle = "Store watched videos locally on device",
                    checked = settings.saveWatchHistory,
                    onCheckedChange = viewModel::setSaveWatchHistory
                )
            }
            item {
                SwitchSettingRow(
                    title = "Save Search History",
                    subtitle = "Keep recent searches on device",
                    checked = settings.saveSearchHistory,
                    onCheckedChange = viewModel::setSaveSearchHistory
                )
            }
            item {
                SwitchSettingRow(
                    title = "Resume Playback Position",
                    subtitle = "Continue from where you left off",
                    checked = settings.resumePlayback,
                    onCheckedChange = viewModel::setResumePlayback
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Clear Watch & Search History") },
                    supportingContent = { Text("Remove all local history entries") },
                    modifier = Modifier.clickable {
                        viewModel.clearWatchAndSearchHistory()
                        Toast.makeText(context, "History cleared", Toast.LENGTH_SHORT).show()
                    }
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp)) }

            // NETWORK & TRANSPORT DIAGNOSTICS
            item { SectionHeader("Network & Transport Diagnostics") }
            item {
                val mbps = String.format(Locale.US, "%.2f", bandwidthSnapshot.smoothedBitsPerSec / 1_000_000.0)
                val stabilityPct = (bandwidthSnapshot.stabilityScore * 100f).toInt().coerceIn(0, 100)
                val httpCacheOnly = (cacheBytes - mediaCacheBytes).coerceAtLeast(0L)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DiagnosticRow(
                            "Active Transport",
                            "${transportDiagnostics.activeTransport.label} (Cronet ${if (transportDiagnostics.cronetAvailable) "Ready" else "Unavailable"})"
                        )
                        DiagnosticRow("Protocol / Cache", "${transportDiagnostics.lastProtocol} · Reused=${transportDiagnostics.connectionReusedOrCached}")
                        DiagnosticRow("Last TTFB / Transferred", "${transportDiagnostics.lastTtfbMs} ms · ${Formatters.formatFileSize(transportDiagnostics.totalBytesTransferred)}")
                        DiagnosticRow("Estimated Bandwidth", "$mbps Mbps · Stability $stabilityPct% · ${if (bandwidthSnapshot.isMetered) "Metered" else "Unmetered"}")
                        DiagnosticRow("Cronet Failures / Fallbacks", "${transportDiagnostics.cronetFailureCount} / ${transportDiagnostics.fallbackSwitchCount} (${transportDiagnostics.lastFailureCategory.name})")
                        DiagnosticRow("Cache Usage", "Media ${Formatters.formatFileSize(mediaCacheBytes)} · HTTP ${Formatters.formatFileSize(httpCacheOnly)}")
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = {
                                viewModel.resetTransportHealth()
                                viewModel.refreshStorageInfo()
                                Toast.makeText(context, "Transport health reset", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().testTag("setting_reset_transport")
                        ) {
                            Text("Reset Transport Health")
                        }
                    }
                }
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp)) }

            // ADVANCED
            item { SectionHeader("Advanced") }
            item {
                ListItem(
                    headlineContent = { Text("Network Timeout") },
                    supportingContent = { Text("${settings.networkTimeoutSeconds} seconds") },
                    modifier = Modifier.clickable { activePicker = "timeout" }
                )
            }
            item {
                val httpCacheOnly = (cacheBytes - mediaCacheBytes).coerceAtLeast(0L)
                ListItem(
                    headlineContent = { Text("Clear Media & HTTP Cache") },
                    supportingContent = {
                        Text(
                            "Total: ${Formatters.formatFileSize(cacheBytes)} (Media: ${Formatters.formatFileSize(mediaCacheBytes)} · HTTP: ${Formatters.formatFileSize(httpCacheOnly)})"
                        )
                    },
                    modifier = Modifier.clickable {
                        viewModel.clearCaches()
                        Toast.makeText(context, "Caches cleared", Toast.LENGTH_SHORT).show()
                    }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Diagnostic Error Logs") },
                    supportingContent = { Text("${errorLogs.size} recorded entries") },
                    modifier = Modifier.clickable { showErrorLogsDialog = true }.testTag("setting_error_logs")
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text("Reset All Settings", color = MaterialTheme.colorScheme.error)
                    },
                    supportingContent = { Text("Restore default preferences") },
                    modifier = Modifier.clickable { showResetDialog = true }
                )
            }
        }
    }

    when (activePicker) {
        "theme" -> OptionPickerDialog(
            title = "Appearance",
            options = ThemeMode.entries.map { it to it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
            selected = settings.themeMode,
            onSelect = {
                viewModel.setThemeMode(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "startup" -> OptionPickerDialog(
            title = "Startup Page",
            options = StartupPage.entries.map { it to it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
            selected = settings.startupPage,
            onSelect = {
                viewModel.setStartupPage(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "region" -> {
            val regions = listOf(
                ("en" to "US") to "English (United States)",
                ("en" to "GB") to "English (United Kingdom)",
                ("en" to "CA") to "English (Canada)",
                ("es" to "ES") to "Spanish (Spain)",
                ("fr" to "FR") to "French (France)",
                ("de" to "DE") to "German (Germany)",
                ("ja" to "JP") to "Japanese (Japan)",
                ("ko" to "KR") to "Korean (South Korea)",
                ("pt" to "BR") to "Portuguese (Brazil)",
                ("hi" to "IN") to "Hindi (India)"
            )
            OptionPickerDialog(
                title = "Content Region & Language",
                options = regions,
                selected = settings.languageCode to settings.countryCode,
                onSelect = { (lang, country) ->
                    viewModel.setLanguageAndCountry(lang, country)
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        "quality" -> OptionPickerDialog(
            title = "Default Video Quality",
            options = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160).map { it to "${it}p" },
            selected = settings.defaultQualityHeight,
            onSelect = {
                viewModel.setDefaultQualityHeight(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "dl_quality" -> OptionPickerDialog(
            title = "Default Download Quality",
            options = listOf(360, 480, 720, 1080, 1440, 2160).map { it to "${it}p" },
            selected = settings.defaultDownloadQualityHeight,
            onSelect = {
                viewModel.setDefaultDownloadQuality(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "speed" -> OptionPickerDialog(
            title = "Default Playback Speed",
            options = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).map { it to "${it}x" },
            selected = settings.defaultPlaybackSpeed,
            onSelect = {
                viewModel.setDefaultPlaybackSpeed(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "decoder" -> OptionPickerDialog(
            title = "Preferred Video Decoder",
            options = PreferredDecoder.entries.map { it to it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
            selected = settings.preferredDecoder,
            onSelect = {
                viewModel.setPreferredDecoder(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "dl_limit" -> OptionPickerDialog(
            title = "Max Concurrent Downloads",
            options = listOf(1, 2, 3, 4).map { it to "$it parallel" },
            selected = settings.concurrentDownloadLimit,
            onSelect = {
                viewModel.setConcurrentDownloadLimit(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "timeout" -> OptionPickerDialog(
            title = "Network Timeout",
            options = listOf(15, 30, 45, 60).map { it to "${it}s" },
            selected = settings.networkTimeoutSeconds,
            onSelect = {
                viewModel.setNetworkTimeout(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "sub_size" -> OptionPickerDialog(
            title = "Subtitle Text Size",
            options = listOf(14f, 18f, 22f, 26f).map { it to "${it.toInt()}sp" },
            selected = settings.subtitleTextSizeSp,
            onSelect = {
                viewModel.setSubtitleTextSizeSp(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
        "sub_style" -> OptionPickerDialog(
            title = "Subtitle Caption Style",
            options = listOf("Classic", "Contrast", "Outline").map { it to it },
            selected = settings.subtitleCaptionStyle,
            onSelect = {
                viewModel.setSubtitleCaptionStyle(it)
                activePicker = null
            },
            onDismiss = { activePicker = null }
        )
    }

    if (showErrorLogsDialog) {
        AlertDialog(
            onDismissRequest = { showErrorLogsDialog = false },
            title = { Text("Diagnostic Error Logs") },
            text = {
                if (errorLogs.isEmpty()) {
                    Text("No errors recorded.")
                } else {
                    LazyColumn(modifier = Modifier.height(340.dp)) {
                        items(errorLogs, key = { it.id }) { log ->
                            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                                Text(
                                    text = "${log.tag} · ${Formatters.formatDate(log.timestamp)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = log.message,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showErrorLogsDialog = false }) { Text("Close") }
            },
            dismissButton = {
                if (errorLogs.isNotEmpty()) {
                    TextButton(onClick = { viewModel.clearErrorLogs() }) { Text("Clear logs") }
                }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset settings?") },
            text = { Text("This restores all preferences to defaults. Downloads and playlists are kept.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resetSettings()
                        showResetDialog = false
                    }
                ) { Text("Reset", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        },
        modifier = Modifier.clickable { onCheckedChange(!checked) }
    )
}

@Composable
private fun <T> OptionPickerDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(options) { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
