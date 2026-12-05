package com.aistudio.newtube.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aistudio.newtube.domain.model.PlaylistSummary
import com.aistudio.newtube.domain.model.SearchResultItem
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.ui.components.VideoCard
import com.aistudio.newtube.ui.theme.NewTubeDesignTokens
import com.aistudio.newtube.ui.utils.Formatters
import com.aistudio.newtube.ui.viewmodels.ChannelViewModel

private enum class ChannelVideoSort(val label: String) {
    LATEST("Latest"),
    POPULAR("Popular"),
    OLDEST("Oldest")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(
    viewModel: ChannelViewModel,
    initialChannelName: String,
    isSubscribed: Boolean,
    onToggleSubscribe: (channelId: String, name: String, url: String, avatar: String, subCount: Long) -> Unit,
    onPlayVideo: (VideoItem, List<VideoItem>) -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onBack: () -> Unit,
    bottomPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val channel = state.channel
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var showChannelSearch by remember { mutableStateOf(false) }
    var channelSearchQuery by remember { mutableStateOf("") }
    var bioExpanded by remember { mutableStateOf(false) }
    var selectedSort by remember { mutableStateOf(ChannelVideoSort.LATEST) }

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
                IconButton(onClick = onBack, modifier = Modifier.testTag("channel_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            title = {
                Text(
                    text = channel?.name ?: initialChannelName.ifBlank { "Channel" },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            actions = {
                IconButton(
                    onClick = {
                        showChannelSearch = !showChannelSearch
                        if (!showChannelSearch) channelSearchQuery = ""
                    },
                    modifier = Modifier.testTag("channel_search_button")
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = "Search in channel")
                }
                if (channel != null && channel.url.isNotBlank()) {
                    IconButton(
                        onClick = { Formatters.shareVideo(context, channel.name, channel.url) }
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share channel")
                    }
                }
            }
        )

        AnimatedVisibility(visible = showChannelSearch) {
            OutlinedTextField(
                value = channelSearchQuery,
                onValueChange = { channelSearchQuery = it },
                placeholder = { Text("Search in channel...") },
                singleLine = true,
                shape = RoundedCornerShape(50),
                trailingIcon = {
                    if (channelSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { channelSearchQuery = "" }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Clear channel search")
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("channel_search_input")
            )
        }

        when {
            state.isLoadingChannel && channel == null -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.error != null && channel == null -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error ?: "Unable to load channel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { viewModel.loadChannel() }) { Text("Retry") }
                    }
                }
            }
            else -> {
                val filteredAndSortedItems = remember(state.items, selectedSort, channelSearchQuery) {
                    val q = channelSearchQuery.trim()
                    val filtered = if (q.isEmpty()) {
                        state.items
                    } else {
                        state.items.filter { entry ->
                            when (entry) {
                                is SearchResultItem.Video -> entry.item.displayTitle.contains(q, ignoreCase = true)
                                is SearchResultItem.Playlist -> entry.item.title.contains(q, ignoreCase = true)
                                is SearchResultItem.Channel -> entry.item.name.contains(q, ignoreCase = true)
                            }
                        }
                    }
                    val allVideos = filtered.filterIsInstance<SearchResultItem.Video>()
                    val nonVideos = filtered.filterNot { it is SearchResultItem.Video }
                    val sortedVideos = when (selectedSort) {
                        ChannelVideoSort.LATEST -> allVideos
                        ChannelVideoSort.POPULAR -> allVideos.sortedByDescending { it.item.viewCount }
                        ChannelVideoSort.OLDEST -> allVideos.reversed()
                    }
                    sortedVideos + nonVideos
                }
                val videoItems = remember(filteredAndSortedItems) {
                    filteredAndSortedItems.filterIsInstance<SearchResultItem.Video>().map { it.item }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = bottomPadding + 20.dp)
                ) {
                    if (channel != null) {
                        item {
                            if (channel.bannerUrl.isNotBlank()) {
                                AsyncImage(
                                    model = channel.bannerUrl,
                                    contentDescription = "Channel banner",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(94.dp)
                                        .padding(horizontal = 14.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                                Spacer(Modifier.height(14.dp))
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = channel.avatarUrl,
                                    contentDescription = channel.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(70.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = channel.name,
                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (channel.isVerified) {
                                            Spacer(Modifier.width(6.dp))
                                            Icon(
                                                imageVector = Icons.Filled.Verified,
                                                contentDescription = "Verified",
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    val subText = Formatters.formatSubscribers(channel.subscriberCount)
                                    val handleCandidate = channel.url.substringAfterLast("/")
                                        .takeIf { it.startsWith("@") }
                                    if (!handleCandidate.isNullOrBlank()) {
                                        Text(
                                            text = handleCandidate,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (subText.isNotEmpty()) {
                                        Text(
                                            text = subText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (channel.description.isNotBlank()) {
                                Text(
                                    text = channel.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (bioExpanded) Int.MAX_VALUE else 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { bioExpanded = !bioExpanded }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }

                            if (channel.url.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .padding(horizontal = 14.dp)
                                        .clickable { Formatters.shareVideo(context, channel.name, channel.url) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Link,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onBackground
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = channel.url.removePrefix("https://"),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            // Full-width Subscribe pill matching mockup
                            Button(
                                onClick = {
                                    onToggleSubscribe(
                                        channel.channelId,
                                        channel.name,
                                        channel.url,
                                        channel.avatarUrl,
                                        channel.subscriberCount
                                    )
                                },
                                shape = RoundedCornerShape(50),
                                colors = if (isSubscribed) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = if (isDark) NewTubeDesignTokens.ControlPill else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    )
                                } else {
                                    ButtonDefaults.buttonColors(
                                        containerColor = if (isDark) Color.White else MaterialTheme.colorScheme.primary,
                                        contentColor = if (isDark) NewTubeDesignTokens.HeaderBase else MaterialTheme.colorScheme.onPrimary
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                                    .height(44.dp)
                                    .testTag("channel_subscribe_button")
                            ) {
                                if (isSubscribed) {
                                    Icon(
                                        imageVector = Icons.Outlined.NotificationsActive,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Subscribed", fontWeight = FontWeight.Medium)
                                } else {
                                    Text("Subscribe", fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }

                    // Tabs
                    if (state.tabs.isNotEmpty()) {
                        item {
                            PrimaryScrollableTabRow(
                                selectedTabIndex = state.selectedTabIndex.coerceIn(0, state.tabs.lastIndex),
                                containerColor = MaterialTheme.colorScheme.background,
                                edgePadding = 14.dp
                            ) {
                                state.tabs.forEachIndexed { idx, tab ->
                                    Tab(
                                        selected = state.selectedTabIndex == idx,
                                        onClick = { viewModel.selectTab(idx) },
                                        text = { Text(tab.title) },
                                        modifier = Modifier.testTag("channel_tab_$idx")
                                    )
                                }
                            }
                        }
                    }

                    // Latest | Popular | Oldest chips
                    if (videoItems.isNotEmpty()) {
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(ChannelVideoSort.entries) { sort ->
                                    val selected = selectedSort == sort
                                    FilterChip(
                                        selected = selected,
                                        onClick = { selectedSort = sort },
                                        shape = RoundedCornerShape(8.dp),
                                        label = { Text(sort.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = MaterialTheme.colorScheme.background,
                                            selectedContainerColor = if (isDark) NewTubeDesignTokens.ControlPill else MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onSurface
                                        ),
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = if (selected) Color.Transparent else MaterialTheme.colorScheme.outline
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (state.isLoadingTab && state.items.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = filteredAndSortedItems,
                            key = { idx, item ->
                                when (item) {
                                    is SearchResultItem.Video -> "v_${item.item.videoId}_$idx"
                                    is SearchResultItem.Playlist -> "p_${item.item.id}_$idx"
                                    is SearchResultItem.Channel -> "c_${item.item.channelId}_$idx"
                                }
                            }
                        ) { idx, entry ->
                            if (idx >= filteredAndSortedItems.lastIndex - 3 && state.nextPage != null && !state.isLoadingTab) {
                                LaunchedEffect(idx) {
                                    viewModel.loadMoreTabItems()
                                }
                            }
                            when (entry) {
                                is SearchResultItem.Video -> {
                                    VideoCard(
                                        video = entry.item,
                                        compactHorizontal = true,
                                        onClick = { onPlayVideo(entry.item, videoItems) },
                                        onWatchLaterClick = { onWatchLater(entry.item) },
                                        onAddToPlaylistClick = { onAddToPlaylist(entry.item) },
                                        onDownloadClick = { onDownload(entry.item) }
                                    )
                                }
                                is SearchResultItem.Playlist -> {
                                    ListItem(
                                        headlineContent = { Text(entry.item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                        supportingContent = { Text("${entry.item.streamCount} videos") },
                                        leadingContent = {
                                            Box(
                                                modifier = Modifier
                                                    .size(width = 112.dp, height = 64.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (entry.item.thumbnailUrl.isNotBlank()) {
                                                    AsyncImage(
                                                        model = entry.item.thumbnailUrl,
                                                        contentDescription = entry.item.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Icon(Icons.Outlined.PlaylistPlay, contentDescription = null)
                                                }
                                            }
                                        },
                                        modifier = Modifier.clickable { onOpenPlaylist(entry.item) }
                                    )
                                }
                                is SearchResultItem.Channel -> Unit
                            }
                        }
                        if (state.isLoadingTab && state.items.isNotEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(26.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
