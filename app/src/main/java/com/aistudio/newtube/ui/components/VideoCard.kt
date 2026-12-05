package com.aistudio.newtube.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.ui.theme.NewTubeDesignTokens
import com.aistudio.newtube.ui.utils.Formatters

@Composable
fun VideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    onChannelClick: (() -> Unit)? = null,
    onWatchLaterClick: (() -> Unit)? = null,
    onAddToPlaylistClick: (() -> Unit)? = null,
    onDownloadClick: (() -> Unit)? = null,
    compactHorizontal: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }

    if (compactHorizontal) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 7.dp)
                .testTag("video_card_${video.videoId}"),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(160.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = video.thumbnailUrl,
                    contentDescription = video.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                DurationOrLiveBadge(
                    video = video,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                )
                if (video.progressFraction > 0.02f) {
                    LinearProgressIndicator(
                        progress = { video.progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .align(Alignment.BottomCenter),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.Black.copy(alpha = 0.55f)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                if (video.channelName.isNotBlank()) {
                    Text(
                        text = video.channelName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val meta = buildMetadataLine(video)
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OverflowMenuBox(
                expanded = menuExpanded,
                onExpand = { menuExpanded = true },
                onDismiss = { menuExpanded = false },
                video = video,
                onChannelClick = onChannelClick,
                onWatchLaterClick = onWatchLaterClick,
                onAddToPlaylistClick = onAddToPlaylistClick,
                onDownloadClick = onDownloadClick,
                onShareClick = { Formatters.shareVideo(context, video.displayTitle, video.url) }
            )
        }
    } else {
        val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f || isSystemInDarkTheme()
        val footerBrush = if (isDarkSurface) {
            Brush.verticalGradient(
                listOf(
                    NewTubeDesignTokens.CardFooterTop,
                    NewTubeDesignTokens.CardFooterMid,
                    NewTubeDesignTokens.CardFooterBottom
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.surfaceContainerLow,
                    MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }

        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .testTag("video_card_${video.videoId}"),
            shape = RoundedCornerShape(14.dp),
            color = Color.Transparent,
            border = BorderStroke(
                width = 1.dp,
                color = if (isDarkSurface) NewTubeDesignTokens.SubtleWhiteBorder else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    AsyncImage(
                        model = video.thumbnailUrl,
                        contentDescription = video.displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    DurationOrLiveBadge(
                        video = video,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    )
                    if (video.progressFraction > 0.02f) {
                        LinearProgressIndicator(
                            progress = { video.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .align(Alignment.BottomCenter),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.Black.copy(alpha = 0.55f)
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(footerBrush)
                        .padding(start = 12.dp, top = 11.dp, end = 4.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(enabled = onChannelClick != null && video.channelUrl.isNotBlank()) {
                                onChannelClick?.invoke()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (video.channelAvatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = video.channelAvatarUrl,
                                contentDescription = video.channelName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                text = video.channelName.take(1).uppercase().ifBlank { "S" },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = video.displayTitle,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                        val line = buildList {
                            if (video.channelName.isNotBlank()) add(video.channelName)
                            val views = Formatters.formatViews(video.viewCount)
                            if (views.isNotBlank()) add(views)
                            if (video.uploadDateText.isNotBlank()) add(video.uploadDateText)
                        }.joinToString(" · ")
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OverflowMenuBox(
                        expanded = menuExpanded,
                        onExpand = { menuExpanded = true },
                        onDismiss = { menuExpanded = false },
                        video = video,
                        onChannelClick = onChannelClick,
                        onWatchLaterClick = onWatchLaterClick,
                        onAddToPlaylistClick = onAddToPlaylistClick,
                        onDownloadClick = onDownloadClick,
                        onShareClick = { Formatters.shareVideo(context, video.displayTitle, video.url) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DurationOrLiveBadge(video: VideoItem, modifier: Modifier = Modifier) {
    val label = when {
        video.isLive -> "LIVE"
        video.durationSeconds > 0 -> Formatters.formatDuration(video.durationSeconds)
        else -> ""
    }
    if (label.isNotEmpty()) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(6.dp),
            color = if (video.isLive) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.82f)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun OverflowMenuBox(
    expanded: Boolean,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    video: VideoItem,
    onChannelClick: (() -> Unit)?,
    onWatchLaterClick: (() -> Unit)?,
    onAddToPlaylistClick: (() -> Unit)?,
    onDownloadClick: (() -> Unit)?,
    onShareClick: () -> Unit
) {
    Box {
        IconButton(
            onClick = onExpand,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("video_more_${video.videoId}")
        ) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = "More options",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            if (onWatchLaterClick != null) {
                DropdownMenuItem(
                    text = { Text("Save to Watch later") },
                    leadingIcon = { Icon(Icons.Outlined.WatchLater, null) },
                    onClick = {
                        onDismiss()
                        onWatchLaterClick()
                    }
                )
            }
            if (onAddToPlaylistClick != null) {
                DropdownMenuItem(
                    text = { Text("Save to playlist") },
                    leadingIcon = { Icon(Icons.Outlined.PlaylistAdd, null) },
                    onClick = {
                        onDismiss()
                        onAddToPlaylistClick()
                    }
                )
            }
            if (onDownloadClick != null && !video.isLive) {
                DropdownMenuItem(
                    text = { Text("Download") },
                    leadingIcon = { Icon(Icons.Outlined.Download, null) },
                    onClick = {
                        onDismiss()
                        onDownloadClick()
                    }
                )
            }
            if (onChannelClick != null && video.channelUrl.isNotBlank()) {
                DropdownMenuItem(
                    text = { Text("Go to channel") },
                    leadingIcon = { Icon(Icons.Outlined.Person, null) },
                    onClick = {
                        onDismiss()
                        onChannelClick()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("Share") },
                leadingIcon = { Icon(Icons.Outlined.Share, null) },
                onClick = {
                    onDismiss()
                    onShareClick()
                }
            )
        }
    }
}

private fun buildMetadataLine(video: VideoItem): String {
    return buildList {
        val views = Formatters.formatViews(video.viewCount)
        if (views.isNotBlank()) add(views)
        if (video.uploadDateText.isNotBlank()) add(video.uploadDateText)
    }.joinToString(" · ")
}
