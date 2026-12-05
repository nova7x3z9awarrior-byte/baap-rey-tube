package com.aistudio.newtube.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aistudio.newtube.data.local.SubscriptionEntity
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.ui.components.VideoCard
import com.aistudio.newtube.ui.viewmodels.SubscriptionsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    viewModel: SubscriptionsViewModel,
    onPlayVideo: (VideoItem, List<VideoItem>) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onOpenSearch: () -> Unit,
    bottomPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var manageChannel by remember { mutableStateOf<SubscriptionEntity?>(null) }
    var showAllChannelsDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportSubscriptions(context, uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importSubscriptions(context, uri)
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearStatusMessage()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            title = { Text("Subscriptions", style = MaterialTheme.typography.titleLarge) },
            actions = {
                IconButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier = Modifier.testTag("subs_import_button")
                ) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = "Import subscriptions JSON")
                }
                IconButton(
                    onClick = { exportLauncher.launch("newtube_subscriptions.json") },
                    modifier = Modifier.testTag("subs_export_button")
                ) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = "Export subscriptions JSON")
                }
                IconButton(
                    onClick = { viewModel.refreshFeed() },
                    modifier = Modifier.testTag("subs_refresh_button")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh feed")
                }
            }
        )

        if (subscriptions.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.Subscriptions,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("No channel subscriptions yet", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Subscribe to channels while watching videos, or import a SUII TUBE / YouTube subscriptions JSON file.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onOpenSearch) { Text("Find channels") }
                        OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) {
                            Text("Import JSON")
                        }
                    }
                }
            }
        } else {
            // Channel avatar strip
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(subscriptions, key = { it.channelId }) { sub ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(68.dp)
                            .clickable { onOpenChannel(sub.channelUrl, sub.channelName) }
                    ) {
                        AsyncImage(
                            model = sub.avatarUrl,
                            contentDescription = sub.channelName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = sub.channelName,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                item {
                    TextButton(onClick = { showAllChannelsDialog = true }) {
                        Text("Manage")
                    }
                }
            }

            // Group filter chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(groups) { group ->
                    FilterChip(
                        selected = state.selectedGroup == group,
                        onClick = { viewModel.selectGroup(group) },
                        label = { Text(group) }
                    )
                }
            }

            when {
                state.isLoadingFeed && state.feedVideos.isEmpty() -> {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.feedVideos.isEmpty() -> {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("No recent uploads loaded", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { viewModel.refreshFeed() }) { Text("Refresh") }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding + 16.dp)
                    ) {
                        items(state.feedVideos, key = { "${it.videoId}_${it.channelId}" }) { video ->
                            VideoCard(
                                video = video,
                                onClick = { onPlayVideo(video, state.feedVideos) },
                                onChannelClick = if (video.channelUrl.isNotBlank()) {
                                    { onOpenChannel(video.channelUrl, video.channelName) }
                                } else null,
                                onWatchLaterClick = { onWatchLater(video) },
                                onAddToPlaylistClick = { onAddToPlaylist(video) },
                                onDownloadClick = { onDownload(video) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAllChannelsDialog) {
        AlertDialog(
            onDismissRequest = { showAllChannelsDialog = false },
            title = { Text("Manage Subscriptions") },
            text = {
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    items(subscriptions, key = { it.channelId }) { sub ->
                        ListItem(
                            headlineContent = { Text(sub.channelName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("Group: ${sub.groupName}") },
                            trailingContent = {
                                Row {
                                    IconButton(
                                        onClick = {
                                            viewModel.toggleChannelNotifications(sub.channelId, !sub.notificationsEnabled)
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (sub.notificationsEnabled) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                                            contentDescription = "Toggle notifications"
                                        )
                                    }
                                    IconButton(onClick = { manageChannel = sub }) {
                                        Icon(Icons.Outlined.Group, contentDescription = "Set group")
                                    }
                                }
                            },
                            modifier = Modifier.clickable {
                                showAllChannelsDialog = false
                                onOpenChannel(sub.channelUrl, sub.channelName)
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAllChannelsDialog = false }) { Text("Done") }
            }
        )
    }

    manageChannel?.let { sub ->
        var groupText by remember(sub) { mutableStateOf(sub.groupName) }
        AlertDialog(
            onDismissRequest = { manageChannel = null },
            title = { Text(sub.channelName) },
            text = {
                Column {
                    OutlinedTextField(
                        value = groupText,
                        onValueChange = { groupText = it },
                        label = { Text("Subscription group") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        onClick = {
                            viewModel.unsubscribe(sub.channelId)
                            manageChannel = null
                        }
                    ) {
                        Text("Unsubscribe", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setChannelGroup(sub.channelId, groupText)
                        manageChannel = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { manageChannel = null }) { Text("Cancel") }
            }
        )
    }
}
