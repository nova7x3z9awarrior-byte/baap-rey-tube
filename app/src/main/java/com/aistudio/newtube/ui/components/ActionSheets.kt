package com.aistudio.newtube.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aistudio.newtube.data.local.PlaylistEntity
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.VideoStreamOption
import com.aistudio.newtube.ui.theme.NewTubeDesignTokens
import com.aistudio.newtube.ui.utils.Formatters

@Composable
fun PlaylistPickerDialog(
    playlists: List<PlaylistEntity>,
    onSelectPlaylist: (Long) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var showCreateField by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save to playlist") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (showCreateField) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new_playlist_name_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showCreateField = false }) { Text("Cancel") }
                        TextButton(
                            onClick = {
                                if (newName.isNotBlank()) {
                                    onCreatePlaylist(newName.trim())
                                    newName = ""
                                    showCreateField = false
                                }
                            }
                        ) { Text("Create") }
                    }
                } else {
                    TextButton(
                        onClick = { showCreateField = true },
                        modifier = Modifier.testTag("create_playlist_inline_button")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("New playlist")
                    }
                }

                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    items(playlists, key = { it.id }) { playlist ->
                        ListItem(
                            headlineContent = { Text(playlist.name) },
                            leadingContent = {
                                Icon(Icons.Outlined.PlaylistPlay, contentDescription = null)
                            },
                            modifier = Modifier
                                .clickable { onSelectPlaylist(playlist.id) }
                                .testTag("pick_playlist_${playlist.id}")
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadOptionsSheet(
    title: String,
    isLoading: Boolean,
    error: String?,
    details: StreamDetails?,
    defaultQualityHeight: Int,
    remembered30Days: Boolean = false,
    onSaveRemember30Days: (Boolean, Int) -> Unit = { _, _ -> },
    onStartDownload: (VideoStreamOption?, AudioStreamOption?, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = NewTubeDesignTokens.SheetSurface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
        ) {
            Text(
                text = "Download quality",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Saves MP4 to Movies/Suii-Tubee/ or audio to Music/Suii-Tubee/",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Spacer(Modifier.height(12.dp))

            when {
                isLoading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Discovering available streams...")
                    }
                }
                error != null -> {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
                details != null && details.isLive -> {
                    Text(
                        text = "Live streams cannot be downloaded while broadcasting.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
                details != null -> {
                    var selectedTab by remember { mutableIntStateOf(0) }
                    val videoOptions = remember(details) { details.allPlayableResolutions }
                    val audioOptions = remember(details) { details.audioStreams }
                    var chosenVideo by remember(details) {
                        mutableStateOf(
                            videoOptions.firstOrNull { it.height <= defaultQualityHeight }
                                ?: videoOptions.firstOrNull()
                        )
                    }
                    var chosenAudio by remember(details) {
                        mutableStateOf(audioOptions.firstOrNull())
                    }
                    var rememberFor30Days by remember(details, remembered30Days) {
                        mutableStateOf(remembered30Days)
                    }

                    PrimaryTabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = NewTubeDesignTokens.SheetSurface
                    ) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("Video") },
                            icon = { Icon(Icons.Outlined.HighQuality, contentDescription = null) }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Audio Only") },
                            icon = { Icon(Icons.Outlined.AudioFile, contentDescription = null) }
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    if (selectedTab == 0) {
                        if (videoOptions.isEmpty()) {
                            Text(
                                text = "No downloadable video streams found.",
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        } else {
                            LazyColumn(modifier = Modifier.heightIn(max = 248.dp)) {
                                items(videoOptions, key = { "${it.id}_${it.height}_${it.codecLabel}" }) { opt ->
                                    val sizeLabel = opt.contentLength.takeIf { it > 0 }
                                        ?.let { Formatters.formatFileSize(it) } ?: "Adaptive"
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .clickable { chosenVideo = opt }
                                            .padding(horizontal = 4.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = chosenVideo == opt,
                                            onClick = { chosenVideo = opt }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${opt.resolution} ${if (opt.fps > 30) "${opt.fps}fps" else ""}".trim(),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "${opt.formatName} (${opt.codecLabel})",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = sizeLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    HorizontalDivider(color = NewTubeDesignTokens.SubtleWhiteBorder)
                                }
                            }
                        }
                    } else {
                        if (audioOptions.isEmpty()) {
                            Text(
                                text = "No audio-only streams found.",
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        } else {
                            LazyColumn(modifier = Modifier.heightIn(max = 248.dp)) {
                                items(audioOptions, key = { "${it.id}_${it.bitrate}" }) { audio ->
                                    val sizeLabel = audio.contentLength.takeIf { it > 0 }
                                        ?.let { Formatters.formatFileSize(it) } ?: "Audio"
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .clickable { chosenAudio = audio }
                                            .padding(horizontal = 4.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = chosenAudio == audio,
                                            onClick = { chosenAudio = audio }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${audio.formatName} · ${audio.bitrate} kbps",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = audio.codecLabel,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = sizeLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    HorizontalDivider(color = NewTubeDesignTokens.SubtleWhiteBorder)
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(top = 6.dp),
                        color = NewTubeDesignTokens.SubtleWhiteBorder
                    )

                    // Remember my settings for 30 days checkbox
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { rememberFor30Days = !rememberFor30Days }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = rememberFor30Days,
                            onCheckedChange = { rememberFor30Days = it },
                            modifier = Modifier.testTag("download_remember_30days_checkbox")
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Remember my settings for 30 days",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    val canConfirm = if (selectedTab == 0) chosenVideo != null else chosenAudio != null
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text(
                                text = "Cancel",
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Button(
                            enabled = canConfirm,
                            onClick = {
                                val chosenHeight = chosenVideo?.height ?: defaultQualityHeight
                                onSaveRemember30Days(rememberFor30Days, chosenHeight)
                                if (selectedTab == 0) {
                                    onStartDownload(chosenVideo, chosenAudio, false)
                                } else {
                                    onStartDownload(null, chosenAudio, true)
                                }
                                onDismiss()
                            },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag(if (selectedTab == 0) "confirm_download_video" else "confirm_download_audio")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Download",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}
