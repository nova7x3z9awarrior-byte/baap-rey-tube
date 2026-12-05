package com.aistudio.newtube.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aistudio.newtube.auth.AccountSession
import com.aistudio.newtube.auth.MobileSignInActivity
import com.aistudio.newtube.auth.SignInFlowState
import com.aistudio.newtube.data.extractor.YouTubeRepository
import com.aistudio.newtube.data.local.PlaylistEntity
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.ui.components.VideoCard
import com.aistudio.newtube.ui.theme.NewTubeDesignTokens
import com.aistudio.newtube.ui.utils.Formatters
import com.aistudio.newtube.ui.viewmodels.AccountSectionTab
import com.aistudio.newtube.ui.viewmodels.AccountViewModel

@Composable
fun AccountScreen(
    viewModel: AccountViewModel,
    activeDownloadCount: Int = 0,
    onPlayVideo: (VideoItem, List<VideoItem>) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onOpenLocalPlaylist: (Long, String) -> Unit,
    onOpenRemotePlaylist: (String, String) -> Unit,
    onOpenSubscriptionsManager: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onOpenSettings: () -> Unit,
    bottomPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    val activeAccount by viewModel.activeAccount.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val signInState by viewModel.signInState.collectAsStateWithLifecycle()
    val hubState by viewModel.hubState.collectAsStateWithLifecycle()
    val localSubs by viewModel.localSubscriptions.collectAsStateWithLifecycle()
    val localHistory by viewModel.localHistory.collectAsStateWithLifecycle()
    val localPlaylists by viewModel.localPlaylists.collectAsStateWithLifecycle()

    var showSwitchAccountDialog by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    val launchMobileSignIn: () -> Unit = {
        context.startActivity(MobileSignInActivity.createIntent(context))
    }
    val mergedHistory = remember(hubState.remoteHistory, localHistory) {
        (hubState.remoteHistory + localHistory).distinctBy { it.videoId }
    }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // Profile Top App Bar: Accounts pill + Bell (badge) + Search + Settings
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isDark) NewTubeDesignTokens.ControlPill else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, NewTubeDesignTokens.SubtleWhiteBorder),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        if (accounts.isNotEmpty()) showSwitchAccountDialog = true
                        else launchMobileSignIn()
                    }
                    .testTag("account_top_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Accounts",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "Manage accounts",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (activeAccount != null) {
                    IconButton(
                        onClick = { viewModel.syncAccountFeeds() },
                        modifier = Modifier.testTag("account_sync_button")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Sync account feeds")
                    }
                }
                IconButton(
                    onClick = onOpenDownloads,
                    modifier = Modifier.testTag("account_notifications_button")
                ) {
                    if (activeDownloadCount > 0) {
                        BadgedBox(
                            badge = {
                                Badge(
                                    containerColor = NewTubeDesignTokens.RedAccent,
                                    contentColor = Color.White
                                ) {
                                    Text(activeDownloadCount.toString())
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Notifications, contentDescription = "Downloads & notifications")
                        }
                    } else {
                        Icon(Icons.Outlined.Notifications, contentDescription = "Downloads & notifications")
                    }
                }
                IconButton(
                    onClick = onOpenSearch,
                    modifier = Modifier.testTag("account_search_button")
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = "Search")
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("account_settings_button")
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = bottomPadding + 24.dp)
        ) {
            item {
                AccountProfileAndSignInCard(
                    activeAccount = activeAccount,
                    accountCount = accounts.size,
                    signInState = signInState,
                    isDark = isDark,
                    onStartSignIn = launchMobileSignIn,
                    onCancelSignIn = { viewModel.cancelSignIn() },
                    onOpenBrowser = { url -> viewModel.openSignInUrl(context, url) },
                    onCopyCode = { code ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Google Sign-In Code", code))
                        Toast.makeText(context, "Code $code copied", Toast.LENGTH_SHORT).show()
                    },
                    onViewChannel = {
                        val acc = activeAccount
                        if (acc != null) {
                            val handlePath = acc.handle.trim()
                            val url = when {
                                handlePath.startsWith("@") -> "https://www.youtube.com/$handlePath"
                                acc.accountId.startsWith("UC") -> "https://www.youtube.com/channel/${acc.accountId}"
                                else -> ""
                            }
                            if (url.isNotBlank()) {
                                onOpenChannel(url, acc.channelName)
                            } else {
                                onOpenSubscriptionsManager()
                            }
                        }
                    },
                    onSwitchAccount = { showSwitchAccountDialog = true },
                    onSignOut = { viewModel.signOut() }
                )
            }

            // Horizontal History > strip matching mockup
            item {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectTab(AccountSectionTab.HISTORY) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "History",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = "Open full history",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    if (mergedHistory.isEmpty()) {
                        Text(
                            text = "Videos you watch appear here for quick resuming.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(mergedHistory.take(15), key = { "hist_strip_${it.videoId}" }) { video ->
                                HistoryStripCard(
                                    video = video,
                                    onClick = { onPlayVideo(video, mergedHistory) }
                                )
                            }
                        }
                    }
                }
            }

            // Library section header + Filter chips
            item {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
                    Text(
                        text = "Library",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(AccountSectionTab.entries) { tab ->
                            val selected = hubState.selectedTab == tab
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                shape = RoundedCornerShape(8.dp),
                                label = { Text(tab.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    selectedContainerColor = if (isDark) NewTubeDesignTokens.ControlPill else MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = NewTubeDesignTokens.SubtleWhiteBorder,
                                    selectedBorderColor = NewTubeDesignTokens.GlassWhiteBorder
                                ),
                                modifier = Modifier.testTag("account_tab_${tab.name}")
                            )
                        }
                    }
                }
            }

            when (hubState.selectedTab) {
                AccountSectionTab.SUBSCRIPTIONS -> {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (activeAccount != null) "YouTube Subscriptions" else "Subscribed Channels (${localSubs.size})",
                                style = MaterialTheme.typography.titleMedium
                            )
                            TextButton(onClick = onOpenSubscriptionsManager) {
                                Text("Manage")
                            }
                        }
                    }

                    val subVideos = (hubState.remoteSubscriptionsFeed + hubState.localSubscriptionsFeed)
                        .distinctBy { it.videoId }
                    if (hubState.isSyncingAccountFeeds && subVideos.isEmpty()) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (subVideos.isEmpty()) {
                        item {
                            EmptyAccountSectionCard(
                                icon = Icons.Outlined.Subscriptions,
                                title = "No subscription feed videos yet",
                                subtitle = "Sign in to YouTube or subscribe to channels to see their latest uploads here."
                            )
                        }
                    } else {
                        items(subVideos, key = { "asub_${it.videoId}" }) { video ->
                            VideoCard(
                                video = video,
                                onClick = { onPlayVideo(video, subVideos) },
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

                AccountSectionTab.HISTORY -> {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Watch History", style = MaterialTheme.typography.titleMedium)
                            if (localHistory.isNotEmpty()) {
                                TextButton(onClick = { viewModel.clearLocalHistory() }) {
                                    Text("Clear local")
                                }
                            }
                        }
                    }
                    if (mergedHistory.isEmpty()) {
                        item {
                            EmptyAccountSectionCard(
                                icon = Icons.Outlined.History,
                                title = "No watch history yet",
                                subtitle = "Videos you watch will appear here for quick resuming."
                            )
                        }
                    } else {
                        items(mergedHistory, key = { "ahist_${it.videoId}" }) { video ->
                            VideoCard(
                                video = video,
                                compactHorizontal = true,
                                onClick = { onPlayVideo(video, mergedHistory) },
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

                AccountSectionTab.WATCH_LATER -> {
                    val watchLaterLocal = localPlaylists.firstOrNull { it.systemKey == PlaylistEntity.KEY_WATCH_LATER }
                    val remoteWl = hubState.remoteWatchLater
                    if (watchLaterLocal != null) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .clickable { onOpenLocalPlaylist(watchLaterLocal.id, watchLaterLocal.name) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.WatchLater, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Saved Watch Later", style = MaterialTheme.typography.titleSmall)
                                        Text("Open your device Watch Later queue", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                                }
                            }
                        }
                    }
                    if (remoteWl.isNotEmpty()) {
                        items(remoteWl, key = { "rwl_${it.videoId}" }) { video ->
                            VideoCard(
                                video = video,
                                compactHorizontal = true,
                                onClick = { onPlayVideo(video, remoteWl) },
                                onChannelClick = if (video.channelUrl.isNotBlank()) {
                                    { onOpenChannel(video.channelUrl, video.channelName) }
                                } else null,
                                onWatchLaterClick = { onWatchLater(video) },
                                onAddToPlaylistClick = { onAddToPlaylist(video) },
                                onDownloadClick = { onDownload(video) }
                            )
                        }
                    } else if (activeAccount == null && watchLaterLocal == null) {
                        item {
                            EmptyAccountSectionCard(
                                icon = Icons.Outlined.WatchLater,
                                title = "Watch Later is empty",
                                subtitle = "Tap the menu on any video to save it to Watch Later."
                            )
                        }
                    }
                }

                AccountSectionTab.PLAYLISTS -> {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Playlists", style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { showCreatePlaylistDialog = true }) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New playlist")
                            }
                        }
                    }

                    items(localPlaylists, key = { "lpl_${it.id}" }) { playlist ->
                        ListItem(
                            headlineContent = { Text(playlist.name) },
                            supportingContent = { Text(if (playlist.isSystem) "Built-in playlist" else playlist.description.ifBlank { "Device playlist" }) },
                            leadingContent = {
                                Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            },
                            trailingContent = {
                                if (!playlist.isSystem) {
                                    IconButton(onClick = { viewModel.deletePlaylist(playlist.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete playlist")
                                    }
                                }
                            },
                            modifier = Modifier.clickable { onOpenLocalPlaylist(playlist.id, playlist.name) }
                        )
                    }

                    if (hubState.remotePlaylists.isNotEmpty()) {
                        item {
                            Text(
                                text = "YouTube Account Playlists",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        items(hubState.remotePlaylists, key = { "rpl_${it.id}" }) { pl ->
                            ListItem(
                                headlineContent = { Text(pl.title) },
                                supportingContent = { Text("${pl.streamCount} videos") },
                                leadingContent = {
                                    Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, contentDescription = null)
                                },
                                modifier = Modifier.clickable { onOpenRemotePlaylist(pl.url, pl.title) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSwitchAccountDialog) {
        AlertDialog(
            onDismissRequest = { showSwitchAccountDialog = false },
            title = { Text("Switch YouTube Account") },
            text = {
                Column {
                    accounts.forEach { acc ->
                        ListItem(
                            headlineContent = { Text(acc.channelName) },
                            supportingContent = { if (acc.handle.isNotBlank()) Text(acc.handle) },
                            leadingContent = {
                                AccountAvatar(acc.avatarUrl, acc.channelName, 36.dp)
                            },
                            modifier = Modifier.clickable {
                                viewModel.switchAccount(acc.accountId)
                                showSwitchAccountDialog = false
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            showSwitchAccountDialog = false
                            launchMobileSignIn()
                        }
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add another account")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSwitchAccountDialog = false }) { Text("Close") }
            }
        )
    }

    if (showCreatePlaylistDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        viewModel.createPlaylist(name)
                        showCreatePlaylistDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HistoryStripCard(
    video: VideoItem,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = video.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (video.durationSeconds > 0L) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color.Black.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                ) {
                    Text(
                        text = Formatters.formatDuration(video.durationSeconds),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
            if (video.progressFraction > 0.01f) {
                LinearProgressIndicator(
                    progress = { video.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter),
                    color = NewTubeDesignTokens.RedAccent
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = video.displayTitle,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = video.channelName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AccountProfileAndSignInCard(
    activeAccount: AccountSession?,
    accountCount: Int,
    signInState: SignInFlowState,
    isDark: Boolean,
    onStartSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onCopyCode: (String) -> Unit,
    onViewChannel: () -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (activeAccount != null && signInState !is SignInFlowState.WaitingForUser && signInState !is SignInFlowState.RequestingCode) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AccountAvatar(activeAccount.avatarUrl, activeAccount.channelName, 66.dp)
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeAccount.channelName,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (activeAccount.handle.isNotBlank()) {
                        Text(
                            text = activeAccount.handle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (activeAccount.authEndpointFlavor == "GOOGLE_PKCE") {
                            "Signed in with Google OAuth"
                        } else {
                            "Signed in with YouTube"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            // Full-width "View channel" warm pill matching mockup
            Button(
                onClick = onViewChannel,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDark) NewTubeDesignTokens.WarmButton else MaterialTheme.colorScheme.primary,
                    contentColor = if (isDark) NewTubeDesignTokens.HeaderBase else MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .testTag("account_view_channel_button")
            ) {
                Text("View channel", fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = if (accountCount > 1) onSwitchAccount else onStartSignIn,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(44.dp).testTag("account_switch_button")
                ) {
                    Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (accountCount > 1) "Switch" else "Add Account")
                }
                Button(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.weight(1f).height(44.dp).testTag("account_sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sign Out")
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    when (signInState) {
                        SignInFlowState.RequestingCode -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Spacer(Modifier.width(12.dp))
                                Text("Preparing YouTube sign-in...")
                            }
                        }
                        is SignInFlowState.WaitingForBrowserPkce -> {
                            Text("Google OAuth Sign-In", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Tap Continue to approve YouTube access in your browser.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { onOpenBrowser(signInState.authUrl) },
                                    modifier = Modifier.weight(1f).testTag("account_continue_google_button")
                                ) {
                                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Continue")
                                }
                                OutlinedButton(onClick = onCancelSignIn) {
                                    Text("Cancel")
                                }
                            }
                        }
                        is SignInFlowState.WaitingForUser -> {
                            Text("YouTube Device-Code Sign-In", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Tap Continue to approve access on Google, then return to SUII TUBE.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = signInState.userCode,
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            letterSpacing = 3.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    IconButton(onClick = { onCopyCode(signInState.userCode) }) {
                                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy activation code")
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Code expires in ${signInState.remainingSeconds / 60}m ${signInState.remainingSeconds % 60}s · Waiting for approval...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        onCopyCode(signInState.userCode)
                                        onOpenBrowser(signInState.verificationUrl)
                                    },
                                    modifier = Modifier.weight(1f).testTag("account_continue_google_button")
                                ) {
                                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Continue")
                                }
                                OutlinedButton(onClick = onCancelSignIn) {
                                    Text("Cancel")
                                }
                            }
                        }
                        is SignInFlowState.Error -> {
                            Text("Sign-In Issue", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(4.dp))
                            Text(signInState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = onStartSignIn, modifier = Modifier.fillMaxWidth()) {
                                Text("Try Again")
                            }
                        }
                        else -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.AccountCircle, contentDescription = null, modifier = Modifier.size(34.dp))
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Sign in to YouTube", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "Sync personalized Home, Subscriptions, Watch History, Watch Later, and Playlists.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = onStartSignIn,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp).testTag("account_sign_in_button")
                            ) {
                                Text("Sign In")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountAvatar(url: String, name: String, size: Dp) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, NewTubeDesignTokens.SubtleWhiteBorder),
        modifier = Modifier.size(size)
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape)
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = name.take(1).uppercase().ifBlank { "Y" },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun EmptyAccountSectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(38.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
