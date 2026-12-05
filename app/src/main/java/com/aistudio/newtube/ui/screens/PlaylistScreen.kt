package com.aistudio.newtube.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.ui.components.VideoCard
import com.aistudio.newtube.ui.theme.NewTubeDesignTokens
import com.aistudio.newtube.ui.viewmodels.PlaylistViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(
    viewModel: PlaylistViewModel,
    onPlayQueue: (VideoItem, List<VideoItem>) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onBack: () -> Unit,
    bottomPadding: Dp = 0.dp
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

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
                IconButton(onClick = onBack, modifier = Modifier.testTag("playlist_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            title = {
                Text(
                    text = state.summary?.title ?: "Playlist",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        )

        when {
            state.isLoading && state.videos.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.error != null && state.videos.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error ?: "Unable to load playlist")
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { viewModel.loadRemotePlaylist() }) { Text("Retry") }
                    }
                }
            }
            else -> {
                val heroThumb = state.summary?.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: state.videos.firstOrNull()?.thumbnailUrl.orEmpty()

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = bottomPadding + 20.dp)
                ) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            if (isDark) NewTubeDesignTokens.GlowCrimson.copy(alpha = 0.34f)
                                            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                            MaterialTheme.colorScheme.background
                                        )
                                    )
                                )
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Column {
                                if (heroThumb.isNotBlank()) {
                                    AsyncImage(
                                        model = heroThumb,
                                        contentDescription = state.summary?.title ?: "Playlist artwork",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(16f / 9f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                    Spacer(Modifier.height(14.dp))
                                }
                                Text(
                                    text = state.summary?.title ?: "Playlist",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(Modifier.height(4.dp))
                                val uploader = state.summary?.uploaderName?.takeIf { it.isNotBlank() }
                                val count = state.videos.size
                                Text(
                                    text = listOfNotNull(uploader, "$count videos").joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(14.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        enabled = state.videos.isNotEmpty(),
                                        onClick = { onPlayQueue(state.videos.first(), state.videos) },
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isDark) Color.White else MaterialTheme.colorScheme.primary,
                                            contentColor = if (isDark) NewTubeDesignTokens.HeaderBase else MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier.weight(1f).height(44.dp).testTag("playlist_play_all_button")
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Play all", fontWeight = FontWeight.SemiBold)
                                    }
                                    OutlinedButton(
                                        enabled = state.videos.isNotEmpty(),
                                        onClick = {
                                            val shuffled = state.videos.shuffled()
                                            onPlayQueue(shuffled.first(), shuffled)
                                        },
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.weight(1f).height(44.dp).testTag("playlist_shuffle_button")
                                    ) {
                                        Icon(Icons.Outlined.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Shuffle")
                                    }
                                }
                            }
                        }
                    }

                    if (state.videos.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "This playlist is empty.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        itemsIndexed(state.videos, key = { idx, v -> "${v.videoId}_$idx" }) { idx, video ->
                            if (!state.isLocal && idx >= state.videos.lastIndex - 3 && state.nextPage != null && !state.isLoading) {
                                LaunchedEffect(idx) {
                                    viewModel.loadMoreRemote()
                                }
                            }
                            Column {
                                VideoCard(
                                    video = video,
                                    compactHorizontal = true,
                                    onClick = { onPlayQueue(video, state.videos) },
                                    onChannelClick = if (video.channelUrl.isNotBlank()) {
                                        { onOpenChannel(video.channelUrl, video.channelName) }
                                    } else null,
                                    onWatchLaterClick = { onWatchLater(video) },
                                    onAddToPlaylistClick = { onAddToPlaylist(video) },
                                    onDownloadClick = { onDownload(video) }
                                )
                                if (state.isLocal) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        IconButton(
                                            enabled = idx > 0,
                                            onClick = { viewModel.moveLocalVideo(idx, idx - 1) }
                                        ) {
                                            Icon(Icons.Outlined.ArrowUpward, contentDescription = "Move up")
                                        }
                                        IconButton(
                                            enabled = idx < state.videos.lastIndex,
                                            onClick = { viewModel.moveLocalVideo(idx, idx + 1) }
                                        ) {
                                            Icon(Icons.Outlined.ArrowDownward, contentDescription = "Move down")
                                        }
                                        IconButton(
                                            onClick = { viewModel.removeLocalVideo(video.videoId) }
                                        ) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove from playlist")
                                        }
                                    }
                                }
                            }
                        }
                        if (state.isLoading) {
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
