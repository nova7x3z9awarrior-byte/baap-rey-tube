package com.aistudio.newtube.player

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.aistudio.newtube.data.cache.MediaCacheManager
import com.aistudio.newtube.data.extractor.CodecCompatibility
import com.aistudio.newtube.data.extractor.YouTubeRepository
import com.aistudio.newtube.data.local.DownloadDao
import com.aistudio.newtube.data.local.DownloadEntity
import com.aistudio.newtube.data.local.ErrorLogDao
import com.aistudio.newtube.data.local.ErrorLogEntity
import com.aistudio.newtube.data.local.WatchHistoryDao
import com.aistudio.newtube.data.local.WatchHistoryEntity
import com.aistudio.newtube.data.network.BandwidthMonitor
import com.aistudio.newtube.data.network.MediaTransportManager
import com.aistudio.newtube.data.network.OkHttpDownloader
import com.aistudio.newtube.data.network.TransportFailureCategory
import com.aistudio.newtube.data.preferences.SettingsDataStore
import com.aistudio.newtube.domain.model.AppSettings
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.PreferredDecoder
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.SubtitleOption
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.domain.model.VideoStreamOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RepeatModeState { OFF, ONE, ALL }

data class PlayerUiState(
    val activeVideo: VideoItem? = null,
    val streamDetails: StreamDetails? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val selectedVideoOption: VideoStreamOption? = null,
    val isAutoQuality: Boolean = true,
    val selectedAudioOption: AudioStreamOption? = null,
    val selectedSubtitle: SubtitleOption? = null,
    val playbackSpeed: Float = 1.0f,
    val isFullscreen: Boolean = false,
    val isPlayerExpanded: Boolean = false,
    val isAudioOnlyMode: Boolean = false,
    val isOfflinePlayback: Boolean = false,
    val isScreenLocked: Boolean = false,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val queue: List<VideoItem> = emptyList(),
    val queueIndex: Int = -1,
    val activeSponsorSkippedMessage: String? = null,
    val isUsingSoftwareFallback: Boolean = false,
    val statusNotice: String? = null,
    val videoAspectRatio: Float = 16f / 9f
) {
    val hasActiveSession: Boolean get() = activeVideo != null || isLoading
}

@OptIn(UnstableApi::class)
class PlaybackManager(
    private val context: Context,
    private val repository: YouTubeRepository,
    private val watchHistoryDao: WatchHistoryDao,
    private val downloadDao: DownloadDao,
    private val errorLogDao: ErrorLogDao,
    private val settingsDataStore: SettingsDataStore,
    @Suppress("UNUSED_PARAMETER") downloader: OkHttpDownloader,
    private val mediaTransportManager: MediaTransportManager,
    private val mediaCacheManager: MediaCacheManager,
    private val bandwidthMonitor: BandwidthMonitor
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sourceFactory = MediaSourceFactoryHelper(
        context = context,
        mediaTransportManager = mediaTransportManager,
        mediaCacheManager = mediaCacheManager,
        bandwidthMonitor = bandwidthMonitor
    )
    private val loadControl = MeteredBufferLoadControl(context, bandwidthMonitor)
    private val nextPreloader = Media3NextPreloader(
        repository = repository,
        cacheManager = mediaCacheManager,
        transportManager = mediaTransportManager,
        bandwidthMonitor = bandwidthMonitor,
        scope = scope
    )
    private val trackSelector = DefaultTrackSelector(context, AdaptiveTrackSelection.Factory())

    private var currentSettings = AppSettings()
    private var forceSoftwareFallback = false
    private var decoderRetryCount = 0
    private var urlRefreshAttempts = 0
    private var currentLoadJob: Job? = null
    private var enhancementsJob: Job? = null
    private var tickerJob: Job? = null
    private var isInBackground = false

    // Buffering watchdog state
    private var bufferingStartedAtMs = 0L
    private var lastObservedBufferedMs = -1L
    private var stallRecoveryCount = 0

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    val player: ExoPlayer by lazy { createExoPlayer() }

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            bandwidthMonitor.refreshConnectivityState()
            scope.launch {
                val state = _uiState.value
                if (!state.hasActiveSession || state.isOfflinePlayback) return@launch
                if (state.errorMessage != null || (state.isBuffering && player.playbackState == Player.STATE_IDLE)) {
                    urlRefreshAttempts = 0
                    retryCurrentVideo()
                }
            }
        }
    }

    init {
        scope.launch {
            settingsDataStore.settings.collect { settings ->
                currentSettings = settings
                updateTrackSelectorConstraints(settings.defaultQualityHeight, _uiState.value.isAutoQuality)
            }
        }
        scope.launch {
            bandwidthMonitor.snapshot.collect {
                if (_uiState.value.isAutoQuality && _uiState.value.hasActiveSession) {
                    updateTrackSelectorConstraints(currentSettings.defaultQualityHeight, true)
                }
            }
        }
        registerNetworkRecoveryCallback()
    }

    private fun registerNetworkRecoveryCallback() {
        val cm = connectivityManager ?: return
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, networkCallback)
        }
    }

    private fun createExoPlayer(): ExoPlayer {
        val codecSelector = ConfigurableMediaCodecSelector {
            if (forceSoftwareFallback) PreferredDecoder.SOFTWARE else currentSettings.preferredDecoder
        }
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(codecSelector)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(sourceFactory.bandwidthMeter)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                addListener(playerListener)
            }
    }

    private fun updateTrackSelectorConstraints(maxHeight: Int, isAuto: Boolean) {
        runCatching {
            val isMetered = loadControl.isMeteredNetwork()
            val cappedHeight = if (isAuto) {
                bandwidthMonitor.recommendedMaxHeight(
                    configuredMaxHeight = maxHeight,
                    isMetered = isMetered
                )
            } else {
                maxHeight.coerceAtLeast(360)
            }
            val builder = trackSelector.buildUponParameters()
                .setMaxVideoSize(Int.MAX_VALUE, cappedHeight)
                .setPreferredAudioLanguage(currentSettings.languageCode)
                .setPreferredTextLanguage(currentSettings.languageCode)
            if (isAuto) {
                builder.setMaxVideoBitrate(bandwidthMonitor.recommendedMaxVideoBitrate())
            } else {
                builder.setMaxVideoBitrate(Int.MAX_VALUE)
            }
            trackSelector.parameters = builder.build()
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                bufferingStartedAtMs = 0L
                startPlaybackServiceIfNeeded()
                startProgressTicker()
            } else {
                nextPreloader.cancelForPause()
                saveProgressNow()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            if (buffering) {
                if (bufferingStartedAtMs == 0L) {
                    bufferingStartedAtMs = System.currentTimeMillis()
                    lastObservedBufferedMs = player.bufferedPosition
                    if (player.currentPosition > 1_500L) {
                        bandwidthMonitor.recordRebufferEvent()
                    }
                }
            } else {
                bufferingStartedAtMs = 0L
                if (playbackState == Player.STATE_READY) {
                    stallRecoveryCount = 0
                }
            }
            _uiState.update {
                it.copy(
                    isBuffering = buffering,
                    durationMs = player.duration.coerceAtLeast(0L)
                )
            }
            if (playbackState == Player.STATE_ENDED) {
                handleTrackEnded()
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                if (ratio > 0.1f && !ratio.isNaN()) {
                    _uiState.update { it.copy(videoAspectRatio = ratio) }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            scope.launch {
                handlePlaybackError(error)
            }
        }
    }

    fun playVideo(
        video: VideoItem,
        queue: List<VideoItem> = emptyList(),
        expandPlayer: Boolean = true
    ) {
        val filteredQueue = queue.filterNot { it.isShorts || it.url.contains("/shorts/") }
        val effectiveQueue = if (filteredQueue.isNotEmpty()) filteredQueue else listOf(video)
        val idx = effectiveQueue.indexOfFirst { it.videoId == video.videoId }.coerceAtLeast(0)
        decoderRetryCount = 0
        urlRefreshAttempts = 0
        stallRecoveryCount = 0
        bufferingStartedAtMs = 0L
        forceSoftwareFallback = false
        nextPreloader.reset()

        _uiState.update {
            it.copy(
                activeVideo = video,
                isLoading = true,
                errorMessage = null,
                statusNotice = null,
                isPlayerExpanded = expandPlayer,
                isOfflinePlayback = false,
                isUsingSoftwareFallback = false,
                isAutoQuality = true,
                queue = effectiveQueue,
                queueIndex = idx,
                playbackSpeed = currentSettings.defaultPlaybackSpeed
            )
        }
        loadVideoInternal(video, forceRefreshUrl = false)
    }

    fun playOfflineDownload(download: DownloadEntity) {
        nextPreloader.reset()
        val video = VideoItem(
            videoId = download.videoId,
            url = download.videoWatchUrl,
            title = download.title,
            channelName = download.channelName,
            thumbnailUrl = download.thumbnailUrl,
            durationSeconds = download.durationSeconds
        )
        _uiState.update {
            it.copy(
                activeVideo = video,
                streamDetails = null,
                isLoading = true,
                errorMessage = null,
                statusNotice = null,
                isPlayerExpanded = true,
                isOfflinePlayback = true,
                isAudioOnlyMode = download.isAudioOnly,
                queue = listOf(video),
                queueIndex = 0
            )
        }
        val mediaSource = sourceFactory.buildOfflineMediaSource(download)
        if (mediaSource == null) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = "Offline media file could not be found on device."
                )
            }
            return
        }

        scope.launch {
            val savedPos = if (currentSettings.resumePlayback) {
                watchHistoryDao.getById(video.videoId)?.watchedPositionMs ?: 0L
            } else 0L
            prepareAndPlaySource(mediaSource, video, savedPos)
        }
    }

    private fun loadVideoInternal(
        video: VideoItem,
        forceRefreshUrl: Boolean,
        overridePositionMs: Long? = null,
        preferAutoAbr: Boolean = true
    ) {
        currentLoadJob?.cancel()
        enhancementsJob?.cancel()
        currentLoadJob = scope.launch {
            val offlineCopy = withContext(Dispatchers.IO) {
                downloadDao.getCompletedForVideo(video.videoId)
            }

            // Extract playable streams immediately without blocking startup on SponsorBlock / DeArrow.
            val result = repository.extractStreamDetails(
                videoUrlOrId = video.url.ifBlank { video.videoId },
                forceRefresh = forceRefreshUrl,
                fetchSponsorBlock = false,
                fetchDeArrow = false
            )

            if (result.isFailure) {
                if (offlineCopy != null && !forceRefreshUrl) {
                    playOfflineDownload(offlineCopy)
                    return@launch
                }
                val err = result.exceptionOrNull()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = friendlyErrorMessage(err)
                    )
                }
                return@launch
            }

            val details = result.getOrThrow()
            val canUseAutoAbr = preferAutoAbr &&
                (!details.dashManifestUrl.isNullOrBlank() || !details.hlsManifestUrl.isNullOrBlank())
            val chosenVideo = pickBestVideoOption(details, currentSettings.defaultQualityHeight)
            val chosenAudio = pickPreferredAudio(details)

            val updatedVideo = video.copy(
                title = details.title.ifBlank { video.title },
                channelName = details.channelName.ifBlank { video.channelName },
                channelId = details.channelId.ifBlank { video.channelId },
                channelUrl = details.channelUrl.ifBlank { video.channelUrl },
                channelAvatarUrl = details.channelAvatarUrl.ifBlank { video.channelAvatarUrl },
                thumbnailUrl = details.thumbnailUrl.ifBlank { video.thumbnailUrl },
                durationSeconds = if (details.durationSeconds > 0) details.durationSeconds else video.durationSeconds,
                viewCount = if (details.viewCount >= 0) details.viewCount else video.viewCount,
                uploadDateText = details.uploadDateText.ifBlank { video.uploadDateText },
                deArrowTitle = details.deArrowTitle ?: video.deArrowTitle
            )

            val savedPos = overridePositionMs ?: if (currentSettings.resumePlayback && !details.isLive) {
                withContext(Dispatchers.IO) {
                    watchHistoryDao.getById(updatedVideo.videoId)?.watchedPositionMs ?: 0L
                }
            } else 0L

            if (currentSettings.saveWatchHistory) {
                withContext(Dispatchers.IO) {
                    val existing = watchHistoryDao.getById(updatedVideo.videoId)
                    watchHistoryDao.upsert(
                        WatchHistoryEntity(
                            videoId = updatedVideo.videoId,
                            url = updatedVideo.url,
                            title = updatedVideo.title,
                            channelName = updatedVideo.channelName,
                            channelId = updatedVideo.channelId,
                            channelUrl = updatedVideo.channelUrl,
                            channelAvatarUrl = updatedVideo.channelAvatarUrl,
                            thumbnailUrl = updatedVideo.thumbnailUrl,
                            durationSeconds = updatedVideo.durationSeconds,
                            viewCount = updatedVideo.viewCount,
                            uploadDateText = updatedVideo.uploadDateText,
                            watchedPositionMs = savedPos,
                            totalDurationMs = updatedVideo.durationSeconds * 1000L,
                            lastWatchedAt = System.currentTimeMillis(),
                            isLiked = existing?.isLiked ?: false,
                            isShorts = false
                        )
                    )
                }
            }

            val audioOnly = isInBackground && currentSettings.audioOnlyBackground && chosenAudio != null
            updateTrackSelectorConstraints(currentSettings.defaultQualityHeight, canUseAutoAbr)
            val mediaSource = sourceFactory.buildOnlineMediaSource(
                details = details,
                selectedVideo = chosenVideo,
                selectedAudio = chosenAudio,
                selectedSubtitle = _uiState.value.selectedSubtitle,
                audioOnly = audioOnly,
                autoAbr = canUseAutoAbr
            )

            if (mediaSource == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        streamDetails = details,
                        errorMessage = "No playable streams found for this video."
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    activeVideo = updatedVideo,
                    streamDetails = details,
                    selectedVideoOption = chosenVideo,
                    isAutoQuality = canUseAutoAbr,
                    selectedAudioOption = chosenAudio,
                    isAudioOnlyMode = audioOnly,
                    errorMessage = null
                )
            }

            prepareAndPlaySource(mediaSource, updatedVideo, savedPos)
            launchAsyncStreamEnhancements(updatedVideo.videoId)
        }
    }

    private fun launchAsyncStreamEnhancements(videoId: String) {
        if (!currentSettings.sponsorBlockEnabled && !currentSettings.deArrowEnabled) return
        enhancementsJob?.cancel()
        enhancementsJob = scope.launch {
            val (segments, deArrow) = repository.fetchStreamEnhancements(
                videoId = videoId,
                fetchSponsorBlock = currentSettings.sponsorBlockEnabled,
                fetchDeArrow = currentSettings.deArrowEnabled
            )
            _uiState.update { state ->
                if (state.activeVideo?.videoId != videoId) state
                else state.copy(
                    activeVideo = state.activeVideo.copy(
                        deArrowTitle = deArrow ?: state.activeVideo.deArrowTitle
                    ),
                    streamDetails = state.streamDetails?.copy(
                        sponsorSegments = if (segments.isNotEmpty()) segments else state.streamDetails.sponsorSegments,
                        deArrowTitle = deArrow ?: state.streamDetails.deArrowTitle
                    )
                )
            }
        }
    }

    private fun prepareAndPlaySource(
        mediaSource: MediaSource,
        video: VideoItem,
        startPosMs: Long
    ) {
        val metadata = MediaMetadata.Builder()
            .setTitle(video.displayTitle)
            .setArtist(video.channelName)
            .setArtworkUri(video.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
            .build()
        player.setMediaSource(mediaSource)
        if (startPosMs > 1000L) {
            player.seekTo(startPosMs)
        }
        player.setPlaybackSpeed(_uiState.value.playbackSpeed)
        player.prepare()
        player.playWhenReady = true
        if (player.mediaItemCount > 0) {
            val current = player.getMediaItemAt(0)
            val updated = current.buildUpon().setMediaMetadata(metadata).build()
            player.replaceMediaItem(0, updated)
        }
        _uiState.update { it.copy(isLoading = false, errorMessage = null) }
        startPlaybackServiceIfNeeded()
        startProgressTicker()
    }

    private fun pickPreferredAudio(details: StreamDetails): AudioStreamOption? {
        val lang = currentSettings.languageCode
        return details.audioStreams.firstOrNull {
            it.languageCode?.startsWith(lang, ignoreCase = true) == true &&
                it.trackName?.contains("descriptive", ignoreCase = true) != true
        } ?: details.audioStreams.firstOrNull()
    }

    private fun pickBestVideoOption(details: StreamDetails, targetHeight: Int): VideoStreamOption? {
        val candidates = (details.videoOnlyStreams + details.muxedStreams)
            .filter { CodecCompatibility.isStreamPlayable(it) }
        if (candidates.isEmpty()) return null
        val preferHw = currentSettings.preferredDecoder != PreferredDecoder.SOFTWARE
        val effectiveCap = if (loadControl.isMeteredNetwork()) minOf(targetHeight, 720) else targetHeight
        val atOrBelow = candidates.filter { it.height <= effectiveCap }
        val pool = atOrBelow.ifEmpty { candidates }
        val bestHeight = if (atOrBelow.isNotEmpty()) pool.maxOf { it.height } else pool.minOf { it.height }
        return pool.filter { it.height == bestHeight }
            .maxWithOrNull(
                compareBy<VideoStreamOption> { if (it.isVideoOnly) 1 else 0 }
                    .thenBy { CodecCompatibility.codecPriorityScore(it.codecLabel, preferHw) }
                    .thenBy { it.fps }
            )
    }

    fun selectAutoQuality() {
        val details = _uiState.value.streamDetails ?: return
        val hasManifest = !details.dashManifestUrl.isNullOrBlank() || !details.hlsManifestUrl.isNullOrBlank()
        val chosenVideo = pickBestVideoOption(details, currentSettings.defaultQualityHeight)
        val audio = _uiState.value.selectedAudioOption ?: pickPreferredAudio(details)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        updateTrackSelectorConstraints(currentSettings.defaultQualityHeight, true)
        val mediaSource = sourceFactory.buildOnlineMediaSource(
            details = details,
            selectedVideo = chosenVideo,
            selectedAudio = audio,
            selectedSubtitle = _uiState.value.selectedSubtitle,
            audioOnly = false,
            autoAbr = hasManifest
        ) ?: return
        _uiState.update {
            it.copy(
                selectedVideoOption = chosenVideo,
                isAutoQuality = true,
                isAudioOnlyMode = false
            )
        }
        player.setMediaSource(mediaSource)
        player.seekTo(pos)
        player.prepare()
        player.playWhenReady = wasPlaying
    }

    fun selectVideoQuality(option: VideoStreamOption) {
        val details = _uiState.value.streamDetails ?: return
        val audio = _uiState.value.selectedAudioOption ?: pickPreferredAudio(details)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        updateTrackSelectorConstraints(option.height.coerceAtLeast(360), false)
        val mediaSource = sourceFactory.buildOnlineMediaSource(
            details = details,
            selectedVideo = option,
            selectedAudio = audio,
            selectedSubtitle = _uiState.value.selectedSubtitle,
            audioOnly = false,
            autoAbr = false
        ) ?: return
        _uiState.update {
            it.copy(
                selectedVideoOption = option,
                isAutoQuality = false,
                isAudioOnlyMode = false
            )
        }
        player.setMediaSource(mediaSource)
        player.seekTo(pos)
        player.prepare()
        player.playWhenReady = wasPlaying
    }

    fun selectAudioTrack(audio: AudioStreamOption) {
        val details = _uiState.value.streamDetails ?: return
        val video = _uiState.value.selectedVideoOption ?: pickBestVideoOption(details, currentSettings.defaultQualityHeight)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        val mediaSource = sourceFactory.buildOnlineMediaSource(
            details = details,
            selectedVideo = video,
            selectedAudio = audio,
            selectedSubtitle = _uiState.value.selectedSubtitle,
            audioOnly = _uiState.value.isAudioOnlyMode,
            autoAbr = false
        ) ?: return
        _uiState.update { it.copy(selectedAudioOption = audio, isAutoQuality = false) }
        player.setMediaSource(mediaSource)
        player.seekTo(pos)
        player.prepare()
        player.playWhenReady = wasPlaying
    }

    fun selectSubtitle(subtitle: SubtitleOption?) {
        val details = _uiState.value.streamDetails ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        val mediaSource = sourceFactory.buildOnlineMediaSource(
            details = details,
            selectedVideo = _uiState.value.selectedVideoOption,
            selectedAudio = _uiState.value.selectedAudioOption,
            selectedSubtitle = subtitle,
            audioOnly = _uiState.value.isAudioOnlyMode,
            autoAbr = _uiState.value.isAutoQuality
        ) ?: return
        _uiState.update { it.copy(selectedSubtitle = subtitle) }
        player.setMediaSource(mediaSource)
        player.seekTo(pos)
        player.prepare()
        player.playWhenReady = wasPlaying
    }

    fun setAudioOnlyMode(enabled: Boolean) {
        val details = _uiState.value.streamDetails ?: return
        val audio = _uiState.value.selectedAudioOption ?: details.audioStreams.firstOrNull() ?: return
        if (_uiState.value.isAudioOnlyMode == enabled) return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        val mediaSource = sourceFactory.buildOnlineMediaSource(
            details = details,
            selectedVideo = _uiState.value.selectedVideoOption,
            selectedAudio = audio,
            selectedSubtitle = _uiState.value.selectedSubtitle,
            audioOnly = enabled,
            autoAbr = _uiState.value.isAutoQuality && !enabled
        ) ?: return
        _uiState.update { it.copy(isAudioOnlyMode = enabled) }
        player.setMediaSource(mediaSource)
        player.seekTo(pos)
        player.prepare()
        player.playWhenReady = wasPlaying
    }

    fun onAppBackgroundChanged(inBackground: Boolean, inPipMode: Boolean) {
        isInBackground = inBackground
        if (!_uiState.value.hasActiveSession || _uiState.value.isOfflinePlayback) return
        if (inBackground && !inPipMode) {
            if (currentSettings.audioOnlyBackground) {
                setAudioOnlyMode(true)
            } else {
                player.pause()
            }
        } else if (!inBackground && _uiState.value.isAudioOnlyMode) {
            setAudioOnlyMode(false)
        }
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        player.seekTo(clamped)
        _uiState.update { it.copy(currentPositionMs = clamped) }
    }

    fun seekBy(deltaMs: Long) {
        val target = (player.currentPosition + deltaMs).coerceIn(0L, player.duration.coerceAtLeast(0L))
        seekTo(target)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 2.5f)
        player.setPlaybackSpeed(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _uiState.update { it.copy(isFullscreen = fullscreen) }
    }

    fun setPlayerExpanded(expanded: Boolean) {
        _uiState.update {
            it.copy(
                isPlayerExpanded = expanded,
                isFullscreen = if (!expanded) false else it.isFullscreen
            )
        }
    }

    fun toggleScreenLock() {
        _uiState.update { it.copy(isScreenLocked = !it.isScreenLocked) }
    }

    fun toggleShuffle() {
        _uiState.update { it.copy(isShuffleEnabled = !it.isShuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _uiState.update { state ->
            val next = when (state.repeatMode) {
                RepeatModeState.OFF -> RepeatModeState.ALL
                RepeatModeState.ALL -> RepeatModeState.ONE
                RepeatModeState.ONE -> RepeatModeState.OFF
            }
            state.copy(repeatMode = next)
        }
    }

    fun playNext() {
        val state = _uiState.value
        val queue = state.queue
        if (queue.isEmpty()) {
            val related = state.streamDetails?.relatedVideos?.firstOrNull() ?: return
            playVideo(related, expandPlayer = state.isPlayerExpanded)
            return
        }
        val nextIdx = if (state.isShuffleEnabled && queue.size > 1) {
            (queue.indices - state.queueIndex).random()
        } else {
            state.queueIndex + 1
        }
        if (nextIdx in queue.indices) {
            playVideo(queue[nextIdx], queue, state.isPlayerExpanded)
        } else if (state.repeatMode == RepeatModeState.ALL) {
            playVideo(queue.first(), queue, state.isPlayerExpanded)
        } else if (currentSettings.autoPlayNext) {
            val related = state.streamDetails?.relatedVideos?.firstOrNull() ?: return
            playVideo(related, queue + related, state.isPlayerExpanded)
        }
    }

    fun playPrevious() {
        val state = _uiState.value
        if (player.currentPosition > 4000L) {
            seekTo(0L)
            return
        }
        val prevIdx = state.queueIndex - 1
        if (prevIdx in state.queue.indices) {
            playVideo(state.queue[prevIdx], state.queue, state.isPlayerExpanded)
        } else {
            seekTo(0L)
        }
    }

    fun retryCurrentVideo() {
        val video = _uiState.value.activeVideo ?: return
        _uiState.update { it.copy(isLoading = true, errorMessage = null, statusNotice = null) }
        loadVideoInternal(video, forceRefreshUrl = true, overridePositionMs = player.currentPosition.coerceAtLeast(0L))
    }

    fun closePlayer() {
        saveProgressNow()
        currentLoadJob?.cancel()
        enhancementsJob?.cancel()
        tickerJob?.cancel()
        nextPreloader.reset()
        player.stop()
        player.clearMediaItems()
        _uiState.value = PlayerUiState()
        stopPlaybackService()
    }

    fun onTrimMemory(@Suppress("UNUSED_PARAMETER") level: Int) {
        nextPreloader.onTrimMemory()
    }

    private fun handleTrackEnded() {
        saveProgressNow()
        when (_uiState.value.repeatMode) {
            RepeatModeState.ONE -> {
                seekTo(0L)
                player.play()
            }
            RepeatModeState.ALL -> playNext()
            RepeatModeState.OFF -> {
                if (currentSettings.autoPlayNext) {
                    playNext()
                }
            }
        }
    }

    private suspend fun handlePlaybackError(error: PlaybackException) {
        nextPreloader.cancelForError()
        val state = _uiState.value
        val active = state.activeVideo ?: return
        val resumePos = player.currentPosition.coerceAtLeast(0L)
        val failureCategory = MediaTransportManager.classifyHttpDataSourceException(error)

        withContext(Dispatchers.IO) {
            errorLogDao.insert(
                ErrorLogEntity(
                    tag = "PlaybackError:${active.videoId}",
                    message = "${error.errorCodeName} [$failureCategory]: ${error.message}",
                    details = error.stackTraceToString().take(1500)
                )
            )
        }

        val isDecoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED

        val isNetworkOrExpired = failureCategory == TransportFailureCategory.HTTP_EXPIRED_403_410 ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED

        if (isDecoderError && decoderRetryCount < 2) {
            decoderRetryCount++
            // SmartTube TrackErrorFixer cascade: first try H.264/AVC hardware stream, then software fallback
            val useSwNow = decoderRetryCount >= 2
            forceSoftwareFallback = useSwNow
            val details = state.streamDetails
            val currentId = state.selectedVideoOption?.id
            val fallbackVideo = details?.let { d ->
                val avcPool = (d.videoOnlyStreams + d.muxedStreams).filter {
                    it.id != currentId && it.codecLabel.contains("avc", ignoreCase = true)
                }
                avcPool.firstOrNull { it.height <= 1080 }
                    ?: d.muxedStreams.firstOrNull { it.id != currentId }
                    ?: d.videoOnlyStreams.lastOrNull { it.height <= 720 }
                    ?: d.muxedStreams.firstOrNull()
            }
            if (details != null && fallbackVideo != null) {
                val src = sourceFactory.buildOnlineMediaSource(
                    details = details,
                    selectedVideo = fallbackVideo,
                    selectedAudio = state.selectedAudioOption ?: details.audioStreams.firstOrNull(),
                    selectedSubtitle = state.selectedSubtitle,
                    audioOnly = false,
                    autoAbr = false
                )
                if (src != null) {
                    _uiState.update {
                        it.copy(
                            selectedVideoOption = fallbackVideo,
                            isAutoQuality = false,
                            isUsingSoftwareFallback = useSwNow,
                            errorMessage = null
                        )
                    }
                    prepareAndPlaySource(src, active, resumePos)
                    return
                }
            }
        }

        if (isNetworkOrExpired && !state.isOfflinePlayback && urlRefreshAttempts < 2) {
            urlRefreshAttempts++
            val expiredUrl = failureCategory == TransportFailureCategory.HTTP_EXPIRED_403_410
            if (!expiredUrl && urlRefreshAttempts == 1 && mediaTransportManager.shouldUseCronet()) {
                // Switch transport conservatively to OkHttp cooldown before abandoning the session.
                mediaTransportManager.forceFallbackToOkHttpForCooldown(failureCategory)
            }
            val useAbr = urlRefreshAttempts == 1 && state.isAutoQuality
            loadVideoInternal(
                video = active,
                forceRefreshUrl = true,
                overridePositionMs = resumePos,
                preferAutoAbr = useAbr
            )
            return
        }

        _uiState.update {
            it.copy(
                isLoading = false,
                errorMessage = "Playback failed (${error.errorCodeName}). Tap Retry to refresh streams."
            )
        }
    }

    private fun startProgressTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            var tickCounter = 0
            while (isActive) {
                if (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.coerceAtLeast(0L)
                    val buf = player.bufferedPosition.coerceAtLeast(0L)
                    _uiState.update {
                        it.copy(
                            currentPositionMs = pos,
                            durationMs = dur,
                            bufferedPositionMs = buf
                        )
                    }
                    checkSponsorBlockSkip(pos)
                    checkPreloadNext(pos, dur)
                    checkBufferingWatchdog(buf)
                    tickCounter++
                    if (tickCounter % 30 == 0) {
                        saveProgressNow()
                    }
                }
                delay(500L)
            }
        }
    }

    private fun checkPreloadNext(posMs: Long, durMs: Long) {
        if (durMs <= 0L) return
        val state = _uiState.value
        if (state.isOfflinePlayback) return
        val isHealthy = state.isPlaying && !state.isBuffering && state.errorMessage == null
        nextPreloader.maybePreloadNext(
            queue = state.queue,
            currentIndex = state.queueIndex,
            relatedFallback = state.streamDetails?.relatedVideos.orEmpty(),
            progressFraction = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f),
            isPlaybackHealthy = isHealthy,
            targetQualityHeight = state.selectedVideoOption?.height ?: currentSettings.defaultQualityHeight,
            audioOnlyMode = state.isAudioOnlyMode
        )
    }

    private fun checkBufferingWatchdog(bufferedMs: Long) {
        val state = _uiState.value
        if (state.isOfflinePlayback || !player.playWhenReady || player.playbackState != Player.STATE_BUFFERING) {
            bufferingStartedAtMs = 0L
            return
        }
        val now = System.currentTimeMillis()
        if (bufferedMs > lastObservedBufferedMs + 1_500L) {
            lastObservedBufferedMs = bufferedMs
            bufferingStartedAtMs = now
            return
        }
        if (bufferingStartedAtMs > 0L && now - bufferingStartedAtMs > 12_000L && stallRecoveryCount < 2) {
            stallRecoveryCount++
            bufferingStartedAtMs = now
            val details = state.streamDetails
            val currentHeight = state.selectedVideoOption?.height ?: 720
            val lowerOption = details?.allPlayableResolutions?.firstOrNull { it.height in 240 until currentHeight }
            if (lowerOption != null && !state.isAutoQuality) {
                selectVideoQuality(lowerOption)
                showTransientNotice("Switched to ${lowerOption.resolution} to reduce buffering")
            } else {
                val active = state.activeVideo ?: return
                loadVideoInternal(
                    video = active,
                    forceRefreshUrl = true,
                    overridePositionMs = player.currentPosition.coerceAtLeast(0L),
                    preferAutoAbr = true
                )
                showTransientNotice("Refreshing stream for smoother playback...")
            }
        }
    }

    private fun showTransientNotice(message: String) {
        _uiState.update { it.copy(statusNotice = message) }
        scope.launch {
            delay(3000L)
            _uiState.update { if (it.statusNotice == message) it.copy(statusNotice = null) else it }
        }
    }

    private fun checkSponsorBlockSkip(positionMs: Long) {
        if (!currentSettings.sponsorBlockEnabled) return
        val segments = _uiState.value.streamDetails?.sponsorSegments ?: return
        if (segments.isEmpty()) return
        val posSec = positionMs / 1000f
        val hit = segments.firstOrNull {
            it.actionType == "skip" && posSec >= it.startSec && posSec < (it.endSec - 0.75f)
        }
        if (hit != null) {
            val targetMs = (hit.endSec * 1000f).toLong()
            player.seekTo(targetMs)
            _uiState.update {
                it.copy(activeSponsorSkippedMessage = "Skipped ${hit.category} segment")
            }
            scope.launch {
                delay(2500L)
                _uiState.update { it.copy(activeSponsorSkippedMessage = null) }
            }
        }
    }

    private fun saveProgressNow() {
        val active = _uiState.value.activeVideo ?: return
        if (!currentSettings.saveWatchHistory) return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(active.durationSeconds * 1000L)
        scope.launch(Dispatchers.IO) {
            watchHistoryDao.updateProgress(active.videoId, pos, dur, System.currentTimeMillis())
        }
    }

    private fun startPlaybackServiceIfNeeded() {
        val intent = Intent(context, NewTubePlaybackService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private fun stopPlaybackService() {
        runCatching {
            context.stopService(Intent(context, NewTubePlaybackService::class.java))
        }
    }

    private fun friendlyErrorMessage(err: Throwable?): String {
        val msg = err?.message.orEmpty()
        return when {
            msg.contains("UnknownHost", ignoreCase = true) || msg.contains("Unable to resolve", ignoreCase = true) ->
                "No internet connection. Check your network or play an offline download."
            msg.contains("timeout", ignoreCase = true) ->
                "Network timed out while extracting video streams."
            msg.contains("reCaptcha", ignoreCase = true) ->
                "Rate-limited by provider (HTTP 429). Try again shortly."
            msg.contains("unavailable", ignoreCase = true) || msg.contains("private", ignoreCase = true) ->
                "This video is unavailable, private, or restricted."
            else -> msg.ifBlank { "Unable to extract playable streams for this video." }
        }
    }
}
