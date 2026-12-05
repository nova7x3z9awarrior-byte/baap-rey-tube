package com.aistudio.newtube.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aistudio.newtube.R
import com.aistudio.newtube.data.local.SubscriptionEntity
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.ui.components.VideoCard
import com.aistudio.newtube.ui.theme.NewTubeDesignTokens
import com.aistudio.newtube.ui.viewmodels.HomeCategory
import com.aistudio.newtube.ui.viewmodels.HomeViewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class TabBounds(val leftPx: Float, val widthPx: Float)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    isExpandedWidth: Boolean,
    activeDownloadCount: Int = 0,
    onPlayVideo: (VideoItem, List<VideoItem>) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSearchQuery: (String) -> Unit = { onOpenSearch() },
    onOpenDownloads: () -> Unit,
    onOpenSubscriptions: () -> Unit = {},
    onOpenSettings: () -> Unit,
    bottomPadding: Dp = 0.dp
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()

    val categories = HomeCategory.entries
    val initialPage = categories.indexOf(state.selectedCategory).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { categories.size })
    val coroutineScope = rememberCoroutineScope()

    var showQuickSearch by remember { mutableStateOf(false) }
    var quickSearchText by remember { mutableStateOf("") }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { pageIdx ->
            categories.getOrNull(pageIdx)?.let { cat ->
                if (state.selectedCategory != cat) {
                    viewModel.selectCategory(cat)
                }
            }
        }
    }

    val columns = when {
        isExpandedWidth -> 3
        state.isGridLayout -> 2
        else -> 1
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val headerGlowFraction = remember(pagerState.currentPage, pagerState.currentPageOffsetFraction) {
        val pos = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
            .coerceIn(0f, (categories.size - 1).coerceAtLeast(1).toFloat())
        0.15f + (pos / (categories.size - 1).coerceAtLeast(1).toFloat()) * 0.70f
    }

    val tabBoundsMap = remember { mutableStateMapOf<Int, TabBounds>() }
    val density = LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Ambient warm-crimson radial glow header matching mockup
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(if (isDark) NewTubeDesignTokens.HeaderBase else backgroundColorFallback(isDark))
                    if (isDark) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    NewTubeDesignTokens.GlowCrimson.copy(alpha = 0.42f),
                                    NewTubeDesignTokens.GlowCrimsonSoft.copy(alpha = 0.40f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * headerGlowFraction, size.height * 0.86f),
                                radius = size.width * 0.65f
                            ),
                            center = Offset(size.width * headerGlowFraction, size.height * 0.86f),
                            radius = size.width * 0.65f
                        )
                    }
                }
                .statusBarsPadding()
        ) {
            // Brand Row: Logo + SUII TUBE | Bell (badge) + Search + Layout + Settings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            coroutineScope.launch { pagerState.animateScrollToPage(0) }
                        }
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                        .testTag("home_brand_header")
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_suii_tube_1796423667190),
                        contentDescription = "Suii Tube Logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "SUII TUBE",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenDownloads,
                        modifier = Modifier.testTag("home_notifications_button")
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
                                Icon(
                                    imageVector = Icons.Outlined.Notifications,
                                    contentDescription = "Downloads & notifications"
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Notifications,
                                contentDescription = "Downloads & notifications"
                            )
                        }
                    }

                    IconButton(
                        onClick = { showQuickSearch = !showQuickSearch },
                        modifier = Modifier.testTag("home_search_button")
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = "Search")
                    }

                    IconButton(
                        onClick = { viewModel.toggleLayoutMode() },
                        modifier = Modifier.testTag("home_layout_toggle")
                    ) {
                        Icon(
                            imageVector = if (state.isGridLayout) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                            contentDescription = "Toggle grid or list"
                        )
                    }

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("home_settings_button")
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                }
            }

            // Collapsible Quick Search Input (filters or launches full YouTube search)
            AnimatedVisibility(visible = showQuickSearch) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = quickSearchText,
                        onValueChange = { quickSearchText = it },
                        placeholder = { Text("Search SUII TUBE...") },
                        singleLine = true,
                        shape = RoundedCornerShape(50),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                val trimmed = quickSearchText.trim()
                                showQuickSearch = false
                                if (trimmed.isNotEmpty()) onOpenSearchQuery(trimmed)
                                else onOpenSearch()
                            }
                        ),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (quickSearchText.isNotEmpty()) {
                                    IconButton(onClick = { quickSearchText = "" }) {
                                        Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val trimmed = quickSearchText.trim()
                                        showQuickSearch = false
                                        if (trimmed.isNotEmpty()) onOpenSearchQuery(trimmed)
                                        else onOpenSearch()
                                    }
                                ) {
                                    Icon(Icons.Outlined.Search, contentDescription = "Submit search")
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            focusedBorderColor = Color.White.copy(alpha = 0.25f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.10f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_quick_search_input")
                    )
                }
            }

            // Sliding Liquid-Glass Pill Tabs (Home | Subs | Music | Live)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp)
            ) {
                val activePos = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                    .coerceIn(0f, (categories.size - 1).toFloat())
                val i0 = activePos.toInt().coerceIn(0, categories.lastIndex)
                val i1 = (i0 + 1).coerceIn(0, categories.lastIndex)
                val frac = (activePos - i0).coerceIn(0f, 1f)
                val b0 = tabBoundsMap[i0]
                val b1 = tabBoundsMap[i1]

                if (b0 != null && b1 != null) {
                    val leftPx = b0.leftPx + (b1.leftPx - b0.leftPx) * frac
                    val widthPx = b0.widthPx + (b1.widthPx - b0.widthPx) * frac
                    val widthDp = with(density) { widthPx.toDp() }
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(leftPx.roundToInt(), 0) }
                            .width(widthDp)
                            .height(38.dp)
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(50))
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    listOf(
                                        NewTubeDesignTokens.PillBorderWhite,
                                        NewTubeDesignTokens.PillBorderRose,
                                        NewTubeDesignTokens.PillBorderFaint
                                    )
                                ),
                                shape = RoundedCornerShape(50)
                            )
                            .background(
                                brush = Brush.linearGradient(
                                    if (isDark) {
                                        listOf(
                                            NewTubeDesignTokens.PillFillStart,
                                            NewTubeDesignTokens.PillFillMid,
                                            NewTubeDesignTokens.PillFillEnd
                                        )
                                    } else {
                                        listOf(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.primaryContainer
                                        )
                                    }
                                )
                            )
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    categories.forEachIndexed { index, category ->
                        val selected = pagerState.currentPage == index
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(48.dp)
                                .onGloballyPositioned { coords ->
                                    tabBoundsMap[index] = TabBounds(
                                        leftPx = coords.positionInParent().x,
                                        widthPx = coords.size.width.toFloat()
                                    )
                                }
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    coroutineScope.launch { pagerState.animateScrollToPage(index) }
                                    viewModel.selectCategory(category)
                                }
                                .padding(horizontal = 16.dp)
                                .testTag("home_category_${category.name}")
                        ) {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onBackground
                                } else {
                                    MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Swipeable 4-Page HorizontalPager (Home | Subs | Music | Live)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f)
        ) { pageIndex ->
            val category = categories[pageIndex]
            val pageVideos = state.videosFor(category)
            val isPageLoading = state.isCategoryLoading(category)
            val isPageRefreshing = state.isCategoryRefreshing(category)
            val pageError = state.errorFor(category)
            val gridState = rememberLazyGridState()

            val filteredVideos = remember(pageVideos, quickSearchText, showQuickSearch) {
                val filterQ = quickSearchText.trim()
                if (showQuickSearch && filterQ.isNotEmpty()) {
                    pageVideos.filter {
                        it.displayTitle.contains(filterQ, ignoreCase = true) ||
                            it.channelName.contains(filterQ, ignoreCase = true)
                    }
                } else pageVideos
            }

            PullToRefreshBox(
                isRefreshing = isPageRefreshing || (isPageLoading && pageVideos.isNotEmpty()),
                onRefresh = { viewModel.refresh(category) },
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    isPageLoading && pageVideos.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "Loading ${category.label} feed...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    pageError != null && pageVideos.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Outlined.WifiOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = pageError,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(
                                        onClick = { viewModel.refresh(category) },
                                        modifier = Modifier.testTag("home_retry_button")
                                    ) {
                                        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Retry")
                                    }
                                    Button(onClick = onOpenDownloads) {
                                        Icon(Icons.Outlined.Download, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Offline Downloads")
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(columns),
                            contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding + 16.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (category == HomeCategory.HOME && state.isPersonalizedSignedInFeed) {
                                item(span = { GridItemSpan(columns) }) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.VerifiedUser,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = "Personalized for your YouTube account",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }

                            if (category == HomeCategory.SUBS) {
                                item(span = { GridItemSpan(columns) }) {
                                    SubsChannelsBar(
                                        subscriptions = subscriptions,
                                        onOpenChannel = onOpenChannel,
                                        onOpenAll = onOpenSubscriptions
                                    )
                                }
                                if (filteredVideos.isEmpty() && subscriptions.isEmpty()) {
                                    item(span = { GridItemSpan(columns) }) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(32.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Subscriptions,
                                                contentDescription = null,
                                                modifier = Modifier.size(48.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            Text(
                                                text = "No channel subscriptions yet",
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = "Subscribe to channels or sign in on Profile to populate your Subscriptions feed.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(Modifier.height(14.dp))
                                            Button(onClick = onOpenSearch) {
                                                Text("Find channels")
                                            }
                                        }
                                    }
                                }
                            }

                            items(
                                items = filteredVideos,
                                key = { "${category.name}_${it.videoId}_${it.url}" }
                            ) { video ->
                                VideoCard(
                                    video = video,
                                    onClick = { onPlayVideo(video, filteredVideos) },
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
    }
}

private fun backgroundColorFallback(isDark: Boolean): Color =
    if (isDark) NewTubeDesignTokens.HeaderBase else Color(0xFFF6F7FA)

@Composable
private fun SubsChannelsBar(
    subscriptions: List<SubscriptionEntity>,
    onOpenChannel: (String, String) -> Unit,
    onOpenAll: () -> Unit
) {
    Surface(
        color = Color.Transparent,
        border = BorderStroke(0.dp, Color.Transparent),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (subscriptions.isEmpty()) {
                Text(
                    text = "Subscribed channels appear here",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
            } else {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(subscriptions, key = { it.channelId }) { sub ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(60.dp)
                                .clickable { onOpenChannel(sub.channelUrl, sub.channelName) }
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.size(52.dp)
                            ) {
                                if (sub.avatarUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = sub.avatarUrl,
                                        contentDescription = sub.channelName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                                    )
                                } else {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = sub.channelName.take(1).uppercase().ifBlank { "C" },
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = sub.channelName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            TextButton(
                onClick = onOpenAll,
                modifier = Modifier.testTag("subs_all_button")
            ) {
                Text(
                    text = "All",
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
