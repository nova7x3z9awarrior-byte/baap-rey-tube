package com.aistudio.newtube.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.util.TypedValue
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.BrightnessHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.aistudio.newtube.domain.model.AppSettings
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.player.PlaybackManager
import com.aistudio.newtube.player.PlayerUiState
import com.aistudio.newtube.ui.components.VideoCard
import com.aistudio.newtube.ui.theme.NewTubeDesignTokens
import com.aistudio.newtube.ui.utils.Formatters
import com.aistudio.newtube.ui.viewmodels.CommentsUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class SurfaceDragMode {
    NONE,
    HORIZONTAL_SEEK,
    BRIGHTNESS,
    VOLUME,
    MINIMIZE_EXPAND
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerOverlay(
    playbackManager: PlaybackManager,
    state: PlayerUiState,
    commentsState: CommentsUiState,
    appSettings: AppSettings,
    bottomNavReservedDp: Dp,
    inPipMode: Boolean,
    isLiked: Boolean,
    isSubscribed: Boolean,
    onEnterPip: () -> Unit,
    onPipBoundsChanged: (Rect) -> Unit = {},
    onToggleLike: (VideoItem) -> Unit,
    onToggleSubscribe: (id: String, name: String, url: String, avatar: String, subs: Long) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onLoadComments: (String) -> Unit,
    onLoadMoreComments: () -> Unit,
    onUpdateSubtitleAppearance: (textSizeSp: Float, backgroundEnabled: Boolean, style: String) -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val video = state.activeVideo ?: return
    val details = state.streamDetails
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val gestureControlsEnabled = appSettings.gestureControlsEnabled

    var showControls by remember { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var swipeSeekTargetMs by remember { mutableStateOf<Long?>(null) }
    var swipeSeekDeltaSec by remember { mutableStateOf(0L) }
    var gestureIndicator by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var playerBoxSize by remember { mutableStateOf(IntSize.Zero) }
    var isDescriptionExpanded by remember { mutableStateOf(false) }

    // Floating PiP Mini-Player position & pinch-to-resize scale
    var pipScale by remember { mutableFloatStateOf(1f) }
    var pipOffsetXPx by remember { mutableFloatStateOf(Float.NaN) }
    var pipOffsetYPx by remember { mutableFloatStateOf(Float.NaN) }

    var showQualityDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }

    val expandAnim = remember { Animatable(if (state.isPlayerExpanded) 1f else 0f) }

    val currentFullscreen by rememberUpdatedState(state.isFullscreen)
    val currentPositionMs by rememberUpdatedState(state.currentPositionMs)
    val currentDurationMs by rememberUpdatedState(state.durationMs)
    val currentScreenLocked by rememberUpdatedState(state.isScreenLocked)
    val currentGestureEnabled by rememberUpdatedState(gestureControlsEnabled)

    LaunchedEffect(state.isPlayerExpanded, inPipMode, state.isFullscreen) {
        val target = if (inPipMode || state.isFullscreen || state.isPlayerExpanded) 1f else 0f
        expandAnim.animateTo(
            targetValue = target,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.88f)
        )
    }

    // Back button minimizes fullscreen -> watch -> floating PiP
    BackHandler(enabled = state.isFullscreen || state.isPlayerExpanded) {
        if (state.isFullscreen) {
            playbackManager.setFullscreen(false)
        } else if (state.isPlayerExpanded) {
            playbackManager.setPlayerExpanded(false)
        }
    }

    // Handle fullscreen orientation and system bar visibility
    LaunchedEffect(state.isFullscreen, inPipMode) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        if (state.isFullscreen && !inPipMode) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                WindowCompat.getInsetsController(win, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Auto-hide controls while playing
    LaunchedEffect(showControls, state.isPlaying, lastInteractionMs, state.isPlayerExpanded) {
        if (showControls && state.isPlaying && state.isPlayerExpanded) {
            delay(3500L)
            showControls = false
        }
    }

    // Auto-clear double-tap feedback
    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(850L)
            seekFeedback = null
        }
    }

    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    val movablePlayerView = remember {
        movableContentOf {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setKeepContentOnPlayerReset(true)
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        player = playbackManager.player
                    }
                },
                update = { pv ->
                    if (pv.player !== playbackManager.player) {
                        pv.player = playbackManager.player
                    }
                    pv.subtitleView?.let { sv ->
                        sv.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, appSettings.subtitleTextSizeSp)
                        val bgColor = if (appSettings.subtitleBackgroundEnabled) {
                            AndroidColor.argb(200, 11, 13, 18)
                        } else {
                            AndroidColor.TRANSPARENT
                        }
                        val style = when (appSettings.subtitleCaptionStyle) {
                            "Contrast" -> CaptionStyleCompat(
                                AndroidColor.YELLOW,
                                AndroidColor.BLACK,
                                AndroidColor.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_NONE,
                                AndroidColor.BLACK,
                                null
                            )
                            "Outline" -> CaptionStyleCompat(
                                AndroidColor.WHITE,
                                bgColor,
                                AndroidColor.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                AndroidColor.BLACK,
                                null
                            )
                            else -> CaptionStyleCompat(
                                AndroidColor.WHITE,
                                bgColor,
                                AndroidColor.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                AndroidColor.BLACK,
                                null
                            )
                        }
                        sv.setStyle(style)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    // Single persistent PlayerView surface kept mounted between expanded, fullscreen & floating PiP mini-player
    val persistentPlayerSurface: @Composable (Modifier, Boolean) -> Unit = { surfaceModifier, allowExpandedInteractions ->
        Box(
            modifier = surfaceModifier
                .background(Color.Black)
                .onSizeChanged { playerBoxSize = it }
                .onGloballyPositioned { coords ->
                    if (!inPipMode && (state.isPlayerExpanded || state.isFullscreen)) {
                        val b = coords.boundsInWindow()
                        if (b.width > 0f && b.height > 0f) {
                            onPipBoundsChanged(
                                Rect(
                                    b.left.roundToInt(),
                                    b.top.roundToInt(),
                                    b.right.roundToInt(),
                                    b.bottom.roundToInt()
                                )
                            )
                        }
                    }
                }
                .then(
                    if (inPipMode || !allowExpandedInteractions) {
                        Modifier
                    } else {
                        Modifier
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = {
                                        showControls = !showControls
                                        lastInteractionMs = System.currentTimeMillis()
                                    },
                                    onDoubleTap = { offset ->
                                        if (currentScreenLocked) return@detectTapGestures
                                        val w = playerBoxSize.width.coerceAtLeast(1)
                                        val fraction = offset.x / w.toFloat()
                                        when {
                                            fraction < 0.35f -> {
                                                playbackManager.seekBy(-10_000L)
                                                seekFeedback = "-10s"
                                            }
                                            fraction > 0.65f -> {
                                                playbackManager.seekBy(10_000L)
                                                seekFeedback = "+10s"
                                            }
                                            else -> playbackManager.togglePlayPause()
                                        }
                                        lastInteractionMs = System.currentTimeMillis()
                                    }
                                )
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val touchSlop = viewConfiguration.touchSlop
                                    var dragMode = SurfaceDragMode.NONE
                                    var totalDx = 0f
                                    var totalDy = 0f
                                    var basePosMs = currentPositionMs
                                    var baseLevel = 0.5f

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break

                                        val delta = change.positionChange()
                                        totalDx += delta.x
                                        totalDy += delta.y

                                        if (dragMode == SurfaceDragMode.NONE) {
                                            if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                                                val boxW = playerBoxSize.width.coerceAtLeast(1).toFloat()
                                                val startFraction = down.position.x / boxW
                                                dragMode = when {
                                                    abs(totalDx) > abs(totalDy) * 1.15f && !currentScreenLocked && currentDurationMs > 0L -> {
                                                        basePosMs = currentPositionMs
                                                        SurfaceDragMode.HORIZONTAL_SEEK
                                                    }
                                                    currentGestureEnabled && !currentScreenLocked && startFraction < 0.25f -> {
                                                        val b = activity?.window?.attributes?.screenBrightness ?: -1f
                                                        baseLevel = if (b < 0f) 0.5f else b
                                                        SurfaceDragMode.BRIGHTNESS
                                                    }
                                                    currentGestureEnabled && !currentScreenLocked && startFraction > 0.75f -> {
                                                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                                        baseLevel = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol.toFloat()
                                                        SurfaceDragMode.VOLUME
                                                    }
                                                    !currentScreenLocked && !currentFullscreen -> {
                                                        SurfaceDragMode.MINIMIZE_EXPAND
                                                    }
                                                    else -> SurfaceDragMode.NONE
                                                }
                                            }
                                        }

                                        when (dragMode) {
                                            SurfaceDragMode.HORIZONTAL_SEEK -> {
                                                change.consume()
                                                val boxW = playerBoxSize.width.coerceAtLeast(1).toFloat()
                                                val scrubSpanMs = minOf(currentDurationMs, 120_000L).coerceAtLeast(10_000L)
                                                val deltaMs = ((totalDx / boxW) * scrubSpanMs).toLong()
                                                val targetMs = (basePosMs + deltaMs).coerceIn(0L, currentDurationMs)
                                                swipeSeekTargetMs = targetMs
                                                swipeSeekDeltaSec = (targetMs - basePosMs) / 1000L
                                            }
                                            SurfaceDragMode.BRIGHTNESS -> {
                                                change.consume()
                                                val h = playerBoxSize.height.coerceAtLeast(200).toFloat()
                                                val level = (baseLevel - totalDy / (h * 0.85f)).coerceIn(0.01f, 1f)
                                                activity?.window?.let { win ->
                                                    val lp = win.attributes
                                                    lp.screenBrightness = level
                                                    win.attributes = lp
                                                }
                                                gestureIndicator = "Brightness" to level
                                            }
                                            SurfaceDragMode.VOLUME -> {
                                                change.consume()
                                                val h = playerBoxSize.height.coerceAtLeast(200).toFloat()
                                                val level = (baseLevel - totalDy / (h * 0.85f)).coerceIn(0.0f, 1f)
                                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                                val targetVol = (level * maxVol).roundToInt().coerceIn(0, maxVol)
                                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                                gestureIndicator = "Volume" to level
                                            }
                                            SurfaceDragMode.MINIMIZE_EXPAND -> {
                                                change.consume()
                                                val collapseDistancePx = with(density) { 260.dp.toPx() }
                                                val newFraction = (1f - (totalDy / collapseDistancePx)).coerceIn(0f, 1f)
                                                coroutineScope.launch { expandAnim.snapTo(newFraction) }
                                            }
                                            SurfaceDragMode.NONE -> Unit
                                        }
                                    }

                                    when (dragMode) {
                                        SurfaceDragMode.HORIZONTAL_SEEK -> {
                                            swipeSeekTargetMs?.let { playbackManager.seekTo(it) }
                                            swipeSeekTargetMs = null
                                        }
                                        SurfaceDragMode.BRIGHTNESS, SurfaceDragMode.VOLUME -> {
                                            gestureIndicator = null
                                        }
                                        SurfaceDragMode.MINIMIZE_EXPAND -> {
                                            val collapse = expandAnim.value < 0.7f
                                            if (collapse) {
                                                playbackManager.setPlayerExpanded(false)
                                            } else {
                                                coroutineScope.launch {
                                                    expandAnim.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow))
                                                }
                                            }
                                        }
                                        SurfaceDragMode.NONE -> Unit
                                    }
                                }
                            }
                    }
                )
        ) {
            if (state.isAudioOnlyMode && !inPipMode) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = video.thumbnailUrl,
                        contentDescription = video.displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)))
                    if (allowExpandedInteractions) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Outlined.AudioFile,
                                contentDescription = "Audio only mode",
                                tint = Color.White,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text("Audio Only Mode", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else {
                movablePlayerView()

                // Instant thumbnail underlay while extracting metadata / preparing first frame
                if (!inPipMode && state.isLoading && state.currentPositionMs == 0L && video.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = video.thumbnailUrl,
                        contentDescription = video.displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
                }
            }

            if (!inPipMode && allowExpandedInteractions) {
                if (state.isLoading || (state.isBuffering && state.errorMessage == null)) {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                state.errorMessage?.let { err ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.88f))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = err,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { playbackManager.retryCurrentVideo() }) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry")
                            }
                        }
                    }
                }

                // Swipe horizontal seek pill
                swipeSeekTargetMs?.let { targetMs ->
                    val sign = if (swipeSeekDeltaSec >= 0) "+" else ""
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, NewTubeDesignTokens.GlassWhiteBorder),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Text(
                            text = "${Formatters.formatDurationMs(targetMs)} ($sign${swipeSeekDeltaSec}s)",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }

                // Double-tap seek feedback
                seekFeedback?.let { label ->
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, NewTubeDesignTokens.GlassWhiteBorder),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (label.startsWith("-")) Icons.Outlined.Replay10 else Icons.Outlined.Forward10,
                                contentDescription = label,
                                tint = Color.White
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(label, color = Color.White, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }

                // Brightness / Volume gesture pill
                gestureIndicator?.let { (label, level) ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, NewTubeDesignTokens.GlassWhiteBorder),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (label == "Brightness") Icons.Outlined.BrightnessHigh else Icons.Outlined.VolumeUp,
                                contentDescription = label,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "$label ${(level * 100).roundToInt()}%",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                // Status / SponsorBlock notices
                val topNotice = state.activeSponsorSkippedMessage ?: state.statusNotice
                topNotice?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                    ) {
                        Text(
                            text = msg,
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                // Controls HUD
                AnimatedVisibility(
                    visible = showControls && state.errorMessage == null && swipeSeekTargetMs == null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (state.isScreenLocked) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                                border = BorderStroke(1.dp, NewTubeDesignTokens.GlassWhiteBorder),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(16.dp)
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        playbackManager.toggleScreenLock()
                                        lastInteractionMs = System.currentTimeMillis()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.Lock, contentDescription = "Unlock screen", tint = Color.White)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Unlock", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.65f),
                                            Color.Black.copy(alpha = 0.14f),
                                            Color.Black.copy(alpha = 0.72f)
                                        )
                                    )
                                )
                        ) {
                            // Top HUD bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        if (state.isFullscreen) playbackManager.setFullscreen(false)
                                        else playbackManager.setPlayerExpanded(false)
                                    },
                                    modifier = Modifier.testTag("player_collapse_button")
                                ) {
                                    Icon(
                                        Icons.Outlined.KeyboardArrowDown,
                                        contentDescription = "Minimize to PiP",
                                        tint = Color.White
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                if (!state.isOfflinePlayback && details != null) {
                                    IconButton(onClick = { playbackManager.setAudioOnlyMode(!state.isAudioOnlyMode) }) {
                                        Icon(
                                            Icons.Outlined.AudioFile,
                                            contentDescription = "Audio only",
                                            tint = if (state.isAudioOnlyMode) MaterialTheme.colorScheme.primary else Color.White
                                        )
                                    }
                                    if (details.subtitles.isNotEmpty()) {
                                        IconButton(onClick = { showSubtitleDialog = true }) {
                                            Icon(
                                                imageVector = if (state.selectedSubtitle != null) Icons.Outlined.Subtitles else Icons.Outlined.ClosedCaption,
                                                contentDescription = "Subtitles",
                                                tint = if (state.selectedSubtitle != null) MaterialTheme.colorScheme.primary else Color.White
                                            )
                                        }
                                    }
                                    IconButton(onClick = { showSpeedDialog = true }) {
                                        Icon(Icons.Outlined.Speed, contentDescription = "Speed", tint = Color.White)
                                    }
                                    IconButton(
                                        onClick = { showQualityDialog = true },
                                        modifier = Modifier.testTag("player_quality_button")
                                    ) {
                                        Icon(Icons.Outlined.Tune, contentDescription = "Quality", tint = Color.White)
                                    }
                                }
                                IconButton(onClick = { playbackManager.toggleScreenLock() }) {
                                    Icon(Icons.Outlined.LockOpen, contentDescription = "Lock controls", tint = Color.White)
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    IconButton(onClick = onEnterPip) {
                                        Icon(Icons.Outlined.PictureInPictureAlt, contentDescription = "Picture in Picture", tint = Color.White)
                                    }
                                }
                            }

                            // Center transport controls
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        playbackManager.playPrevious()
                                        lastInteractionMs = System.currentTimeMillis()
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                                IconButton(
                                    onClick = {
                                        playbackManager.seekBy(-10_000L)
                                        seekFeedback = "-10s"
                                        lastInteractionMs = System.currentTimeMillis()
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.Replay10, contentDescription = "Seek back 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.55f),
                                    border = BorderStroke(1.dp, NewTubeDesignTokens.GlassWhiteBorder),
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clickable {
                                            playbackManager.togglePlayPause()
                                            lastInteractionMs = System.currentTimeMillis()
                                        }
                                        .testTag("player_play_pause_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                                            tint = Color.White,
                                            modifier = Modifier.size(36.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        playbackManager.seekBy(10_000L)
                                        seekFeedback = "+10s"
                                        lastInteractionMs = System.currentTimeMillis()
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.Forward10, contentDescription = "Seek forward 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                                IconButton(
                                    onClick = {
                                        playbackManager.playNext()
                                        lastInteractionMs = System.currentTimeMillis()
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                            }

                            // Bottom seekbar with buffered progress + SponsorBlock + fullscreen
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                var sliderDragging by remember { mutableStateOf(false) }
                                var dragPosMs by remember { mutableFloatStateOf(0f) }
                                val durationFloat = state.durationMs.coerceAtLeast(1L).toFloat()
                                val displayPos = if (sliderDragging) dragPosMs else state.currentPositionMs.toFloat().coerceIn(0f, durationFloat)
                                val bufferedFrac = (state.bufferedPositionMs.toFloat() / durationFloat).coerceIn(0f, 1f)

                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .align(Alignment.Center)
                                            .padding(horizontal = 8.dp)
                                    ) {
                                        drawRect(color = Color.White.copy(alpha = 0.28f), size = size)
                                        if (bufferedFrac > 0f) {
                                            drawRect(
                                                color = Color.White.copy(alpha = 0.62f),
                                                size = Size(size.width * bufferedFrac, size.height)
                                            )
                                        }
                                        val segments = details?.sponsorSegments.orEmpty()
                                        if (segments.isNotEmpty() && state.durationMs > 0L) {
                                            val totalSec = state.durationMs / 1000f
                                            segments.forEach { seg ->
                                                val startX = (seg.startSec / totalSec).coerceIn(0f, 1f) * size.width
                                                val endX = (seg.endSec / totalSec).coerceIn(0f, 1f) * size.width
                                                drawRect(
                                                    color = NewTubeDesignTokens.SponsorGreen,
                                                    topLeft = Offset(startX, 0f),
                                                    size = Size((endX - startX).coerceAtLeast(4f), size.height)
                                                )
                                            }
                                        }
                                    }

                                    Slider(
                                        value = displayPos,
                                        onValueChange = {
                                            sliderDragging = true
                                            dragPosMs = it
                                            lastInteractionMs = System.currentTimeMillis()
                                        },
                                        onValueChangeFinished = {
                                            playbackManager.seekTo(dragPosMs.toLong())
                                            sliderDragging = false
                                        },
                                        valueRange = 0f..durationFloat,
                                        colors = SliderDefaults.colors(
                                            thumbColor = NewTubeDesignTokens.RedAccent,
                                            activeTrackColor = NewTubeDesignTokens.RedAccent,
                                            inactiveTrackColor = Color.Transparent
                                        ),
                                        modifier = Modifier.fillMaxWidth().height(28.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${Formatters.formatDurationMs(displayPos.toLong())} / ${Formatters.formatDurationMs(state.durationMs)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White
                                    )
                                    val qualityTag = when {
                                        state.isAudioOnlyMode -> "Audio"
                                        state.isAutoQuality -> "Auto ${state.selectedVideoOption?.resolution.orEmpty()}".trim()
                                        else -> state.selectedVideoOption?.resolution.orEmpty()
                                    }
                                    if (qualityTag.isNotEmpty()) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = qualityTag,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.8f)
                                        )
                                    }
                                    if (state.playbackSpeed != 1.0f) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "${state.playbackSpeed}x",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NewTubeDesignTokens.RedAccent
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = { playbackManager.setFullscreen(!state.isFullscreen) },
                                        modifier = Modifier.testTag("player_fullscreen_button")
                                    ) {
                                        Icon(
                                            imageVector = if (state.isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                            contentDescription = if (state.isFullscreen) "Exit fullscreen" else "Fullscreen",
                                            tint = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // System PiP or Fullscreen renders ONLY the video surface
    if (inPipMode || state.isFullscreen) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            persistentPlayerSurface(Modifier.fillMaxSize(), !inPipMode)
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val fullW = maxWidth
            val fullH = maxHeight
            val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val collapsedBottomOffset = bottomNavReservedDp + navInset
            val f = expandAnim.value.coerceIn(0f, 1f)

            val pipWidth = (210.dp * pipScale).coerceIn(158.dp, (fullW - 24.dp).coerceAtLeast(158.dp))
            val pipHeight = pipWidth * 9f / 16f

            val minX = 12.dp
            val maxX = (fullW - pipWidth - 12.dp).coerceAtLeast(minX)
            val minY = topInset + 12.dp
            val maxY = (fullH - pipHeight - collapsedBottomOffset - 14.dp).coerceAtLeast(minY)

            val defaultXPx = with(density) { maxX.toPx() }
            val defaultYPx = with(density) { maxY.toPx() }
            val minXPx = with(density) { minX.toPx() }
            val maxXPx = with(density) { maxX.toPx() }
            val minYPx = with(density) { minY.toPx() }
            val maxYPx = with(density) { maxY.toPx() }

            if (pipOffsetXPx.isNaN()) pipOffsetXPx = defaultXPx
            if (pipOffsetYPx.isNaN()) pipOffsetYPx = defaultYPx

            val clampedXPx = pipOffsetXPx.coerceIn(minXPx, maxXPx)
            val clampedYPx = pipOffsetYPx.coerceIn(minYPx, maxYPx)
            val collapsedX = with(density) { clampedXPx.toDp() }
            val collapsedY = with(density) { clampedYPx.toDp() }

            val sheetOffsetX = lerp(collapsedX, 0.dp, f)
            val sheetOffsetY = lerp(collapsedY, 0.dp, f)
            val sheetWidth = lerp(pipWidth, fullW, f)
            val sheetHeight = lerp(pipHeight, fullH, f)
            val cornerRadius = lerp(14.dp, 0.dp, f)

            val expandedVideoHeight = (fullW * 9f / 16f).coerceAtMost(fullH * 0.48f)
            val videoH = lerp(pipHeight, expandedVideoHeight, f)
            val topPaddingForStatusBar = lerp(0.dp, topInset, f)

            val miniProgress = if (state.durationMs > 0L) {
                (state.currentPositionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f

            Surface(
                color = if (f < 0.35f) Color.Black else MaterialTheme.colorScheme.background,
                shape = RoundedCornerShape(cornerRadius),
                border = if (f < 0.35f) BorderStroke(1.dp, NewTubeDesignTokens.GlassWhiteBorder) else null,
                shadowElevation = if (f < 0.35f) 14.dp else 0.dp,
                modifier = Modifier
                    .offset(x = sheetOffsetX, y = sheetOffsetY)
                    .width(sheetWidth)
                    .height(sheetHeight)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topPaddingForStatusBar)
                ) {
                    // Persistent PlayerView container — floating draggable/pinchable PiP card when collapsed
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(videoH)
                            .then(
                                if (f < 0.35f) {
                                    Modifier
                                        .pointerInput(minXPx, maxXPx, minYPx, maxYPx) {
                                            detectTransformGestures { _, pan, zoom, _ ->
                                                pipScale = (pipScale * zoom).coerceIn(0.75f, 1.45f)
                                                pipOffsetXPx = (pipOffsetXPx + pan.x).coerceIn(minXPx, maxXPx)
                                                pipOffsetYPx = (pipOffsetYPx + pan.y).coerceIn(minYPx, maxYPx)
                                            }
                                        }
                                        .clickable { playbackManager.setPlayerExpanded(true) }
                                        .testTag("mini_player_bar")
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        persistentPlayerSurface(Modifier.fillMaxSize(), f > 0.72f)

                        if (f < 0.35f) {
                            val overlayAlpha = (1f - f * 2.8f).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = overlayAlpha }
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = 0.45f),
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.60f)
                                            )
                                        )
                                    )
                            ) {
                                // Top-right Close (X) button
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .minimumInteractiveComponentSize()
                                        .clickable { playbackManager.closePlayer() }
                                        .testTag("mini_player_close")
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.6f),
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = "Close player",
                                                tint = Color.White,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }

                                // Centered Expand button
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .minimumInteractiveComponentSize()
                                        .clickable { playbackManager.setPlayerExpanded(true) }
                                        .testTag("mini_player_expand")
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.62f),
                                        border = BorderStroke(1.dp, NewTubeDesignTokens.GlassWhiteBorder),
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.OpenInFull,
                                                contentDescription = "Expand video",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                // Bottom title + Play/Pause button
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.BottomCenter)
                                        .padding(start = 8.dp, end = 4.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = buildString {
                                            append(video.displayTitle)
                                            if (state.isOfflinePlayback) append(" · Offline")
                                            else if (state.isAudioOnlyMode) append(" · Audio")
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = Color.White.copy(alpha = 0.92f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                                    )

                                    if (state.isBuffering || state.isLoading) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.padding(6.dp).size(18.dp)
                                        )
                                    } else {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable { playbackManager.togglePlayPause() }
                                                .testTag("mini_player_play_pause")
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = Color.Black.copy(alpha = 0.62f),
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // 2.5dp Red bottom progress bar
                                LinearProgressIndicator(
                                    progress = { miniProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.5.dp)
                                        .align(Alignment.BottomCenter),
                                    color = NewTubeDesignTokens.RedAccent,
                                    trackColor = Color.White.copy(alpha = 0.25f)
                                )
                            }
                        }
                    }

                    if (f > 0.15f) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .graphicsLayer { alpha = ((f - 0.15f) / 0.85f).coerceIn(0f, 1f) },
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            item {
                                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                    Text(
                                        text = video.displayTitle,
                                        style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.clickable { isDescriptionExpanded = !isDescriptionExpanded }
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    val metaLine = buildList {
                                        val views = Formatters.formatViews(details?.viewCount ?: video.viewCount)
                                        if (views.isNotEmpty()) add(views)
                                        val date = details?.uploadDateText ?: video.uploadDateText
                                        if (date.isNotBlank()) add(date)
                                        if (state.isUsingSoftwareFallback) add("Software Decoder")
                                    }.joinToString(" · ")
                                    Text(
                                        text = metaLine,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            // Action Chips Row
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    item {
                                        AssistChip(
                                            onClick = { onToggleLike(video) },
                                            label = { Text(if (isLiked) "Liked" else "Like") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                                    contentDescription = "Like",
                                                    tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                            ),
                                            modifier = Modifier.testTag("player_like_button")
                                        )
                                    }
                                    item {
                                        AssistChip(
                                            onClick = { onWatchLater(video) },
                                            label = { Text("Watch Later") },
                                            leadingIcon = { Icon(Icons.Outlined.WatchLater, contentDescription = null) },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                            )
                                        )
                                    }
                                    item {
                                        AssistChip(
                                            onClick = { onAddToPlaylist(video) },
                                            label = { Text("Save") },
                                            leadingIcon = { Icon(Icons.Outlined.PlaylistAdd, contentDescription = null) },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                            )
                                        )
                                    }
                                    if (!video.isLive && !state.isOfflinePlayback) {
                                        item {
                                            AssistChip(
                                                onClick = { onDownload(video) },
                                                label = { Text("Download") },
                                                leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null) },
                                                colors = AssistChipDefaults.assistChipColors(
                                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                                ),
                                                modifier = Modifier.testTag("player_download_button")
                                            )
                                        }
                                    }
                                    item {
                                        AssistChip(
                                            onClick = { Formatters.shareVideo(context, video.displayTitle, video.url) },
                                            label = { Text("Share") },
                                            leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                            )
                                        )
                                    }
                                    item {
                                        AssistChip(
                                            onClick = { showQueueSheet = true },
                                            label = { Text("Queue (${state.queue.size})") },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = null) },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                            )
                                        )
                                    }
                                    if (details != null && details.audioStreams.size > 1) {
                                        item {
                                            AssistChip(
                                                onClick = { showAudioDialog = true },
                                                label = { Text("Audio Track") },
                                                leadingIcon = { Icon(Icons.Outlined.AudioFile, contentDescription = null) },
                                                colors = AssistChipDefaults.assistChipColors(
                                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            // Channel row
                            item {
                                HorizontalDivider(modifier = Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.outline)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = (details?.channelUrl ?: video.channelUrl).isNotBlank()) {
                                            playbackManager.setPlayerExpanded(false)
                                            onOpenChannel(details?.channelUrl ?: video.channelUrl, details?.channelName ?: video.channelName)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = details?.channelAvatarUrl ?: video.channelAvatarUrl,
                                        contentDescription = video.channelName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = details?.channelName ?: video.channelName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val subs = Formatters.formatSubscribers(details?.subscriberCount ?: -1L)
                                        if (subs.isNotEmpty()) {
                                            Text(
                                                text = subs,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            onToggleSubscribe(
                                                details?.channelId ?: video.channelId,
                                                details?.channelName ?: video.channelName,
                                                details?.channelUrl ?: video.channelUrl,
                                                details?.channelAvatarUrl ?: video.channelAvatarUrl,
                                                details?.subscriberCount ?: -1L
                                            )
                                        },
                                        shape = RoundedCornerShape(50),
                                        colors = if (isSubscribed) {
                                            ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                contentColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        } else {
                                            ButtonDefaults.buttonColors(
                                                containerColor = if (isDark) Color.White else MaterialTheme.colorScheme.primary,
                                                contentColor = if (isDark) NewTubeDesignTokens.HeaderBase else MaterialTheme.colorScheme.onPrimary
                                            )
                                        },
                                        modifier = Modifier.testTag("player_subscribe_button")
                                    ) {
                                        Text(if (isSubscribed) "Subscribed" else "Subscribe")
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            }

                            // Description expandable
                            if (!details?.description.isNullOrBlank()) {
                                item {
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                            .clickable { isDescriptionExpanded = !isDescriptionExpanded },
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = details!!.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = if (isDescriptionExpanded) Int.MAX_VALUE else 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (isDescriptionExpanded) "Show less" else "Show more",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(top = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Chapters strip
                            if (details != null && details.chapters.isNotEmpty()) {
                                item {
                                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Chapters", style = MaterialTheme.typography.titleSmall)
                                            TextButton(onClick = { showChaptersSheet = true }) { Text("View all") }
                                        }
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            items(details.chapters) { chap ->
                                                Card(
                                                    modifier = Modifier
                                                        .width(156.dp)
                                                        .clickable { playbackManager.seekTo(chap.startTimeSeconds * 1000L) },
                                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Column(modifier = Modifier.padding(10.dp)) {
                                                        Text(
                                                            text = Formatters.formatDuration(chap.startTimeSeconds.toLong()),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                        Spacer(Modifier.height(2.dp))
                                                        Text(
                                                            text = chap.title,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Comments card
                            if (!state.isOfflinePlayback) {
                                item {
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .clickable {
                                                onLoadComments(video.url.ifBlank { video.videoId })
                                                showCommentsSheet = true
                                            }
                                            .testTag("player_comments_card"),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Outlined.Comment, contentDescription = null)
                                            Spacer(Modifier.width(10.dp))
                                            Text("Comments", style = MaterialTheme.typography.titleSmall)
                                            Spacer(Modifier.weight(1f))
                                            Text(
                                                text = "Tap to view",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            // Related videos
                            if (details != null && details.relatedVideos.isNotEmpty()) {
                                item {
                                    Text(
                                        text = "Up next",
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                }
                                items(details.relatedVideos, key = { "rel_${it.videoId}" }) { related ->
                                    VideoCard(
                                        video = related,
                                        compactHorizontal = true,
                                        onClick = {
                                            playbackManager.playVideo(related, details.relatedVideos, expandPlayer = true)
                                        },
                                        onChannelClick = if (related.channelUrl.isNotBlank()) {
                                            {
                                                playbackManager.setPlayerExpanded(false)
                                                onOpenChannel(related.channelUrl, related.channelName)
                                            }
                                        } else null,
                                        onWatchLaterClick = { onWatchLater(related) },
                                        onAddToPlaylistClick = { onAddToPlaylist(related) },
                                        onDownloadClick = { onDownload(related) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogs & Bottom Sheets
    if (showQualityDialog && details != null) {
        QualityPickerDialog(
            details = details,
            selectedVideo = state.selectedVideoOption,
            isAutoQuality = state.isAutoQuality,
            isAudioOnly = state.isAudioOnlyMode,
            onSelectAuto = { playbackManager.selectAutoQuality() },
            onSelectQuality = { playbackManager.selectVideoQuality(it) },
            onSelectAudioOnly = { playbackManager.setAudioOnlyMode(true) },
            onDismiss = { showQualityDialog = false }
        )
    }

    if (showAudioDialog && details != null) {
        AudioTrackPickerDialog(
            tracks = details.audioStreams,
            selectedTrack = state.selectedAudioOption,
            onSelect = { playbackManager.selectAudioTrack(it) },
            onDismiss = { showAudioDialog = false }
        )
    }

    if (showSubtitleDialog && details != null) {
        SubtitlePickerDialog(
            subtitles = details.subtitles,
            selectedSubtitle = state.selectedSubtitle,
            appSettings = appSettings,
            onSelect = { playbackManager.selectSubtitle(it) },
            onUpdateAppearance = onUpdateSubtitleAppearance,
            onDismiss = { showSubtitleDialog = false }
        )
    }

    if (showSpeedDialog) {
        SpeedPickerDialog(
            currentSpeed = state.playbackSpeed,
            onSelectSpeed = { playbackManager.setPlaybackSpeed(it) },
            onDismiss = { showSpeedDialog = false }
        )
    }

    if (showChaptersSheet && details != null) {
        ChaptersBottomSheet(
            chapters = details.chapters,
            currentPositionMs = state.currentPositionMs,
            onSelectChapter = { playbackManager.seekTo(it.startTimeSeconds * 1000L) },
            onDismiss = { showChaptersSheet = false }
        )
    }

    if (showQueueSheet) {
        QueueBottomSheet(
            queue = state.queue,
            currentIndex = state.queueIndex,
            isShuffleEnabled = state.isShuffleEnabled,
            repeatMode = state.repeatMode,
            onToggleShuffle = { playbackManager.toggleShuffle() },
            onCycleRepeat = { playbackManager.cycleRepeatMode() },
            onSelectVideo = { playbackManager.playVideo(it, state.queue, expandPlayer = true) },
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showCommentsSheet) {
        CommentsBottomSheet(
            state = commentsState,
            onLoadMore = onLoadMoreComments,
            onRetry = { onLoadComments(video.url.ifBlank { video.videoId }) },
            onDismiss = { showCommentsSheet = false }
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
