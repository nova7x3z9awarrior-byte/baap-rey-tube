package com.aistudio.newtube.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.newtube.data.local.DownloadEntity
import com.aistudio.newtube.data.local.PlaylistEntity
import com.aistudio.newtube.data.local.PlaylistVideoEntity
import com.aistudio.newtube.data.local.SubscriptionEntity
import com.aistudio.newtube.data.local.WatchHistoryEntity
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.AppSettings
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.CommentItem
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.domain.model.VideoStreamOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DownloadSheetState(
    val video: VideoItem? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    val details: StreamDetails? = null
)

data class CommentsUiState(
    val isLoading: Boolean = false,
    val items: List<CommentItem> = emptyList(),
    val nextPage: String? = null,
    val error: String? = null,
    val videoUrl: String = ""
)

class MainViewModel(private val container: AppContainer) : ViewModel() {

    val playbackManager = container.playbackManager
    val playerState = playbackManager.uiState
    val transportDiagnostics = container.mediaTransportManager.diagnostics
    val bandwidthSnapshot = container.bandwidthMonitor.snapshot

    val settings: StateFlow<AppSettings> = container.settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val playlists: StateFlow<List<PlaylistEntity>> = container.database.playlistDao()
        .observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val subscriptions: StateFlow<List<SubscriptionEntity>> = container.database.subscriptionDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val likedVideos: StateFlow<List<WatchHistoryEntity>> = container.database.watchHistoryDao()
        .observeLikedVideos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads: StateFlow<List<DownloadEntity>> = container.downloadRepository.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _toastMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessages = _toastMessages.asSharedFlow()

    private val _playlistPickerVideo = MutableStateFlow<VideoItem?>(null)
    val playlistPickerVideo: StateFlow<VideoItem?> = _playlistPickerVideo.asStateFlow()

    private val _downloadSheet = MutableStateFlow(DownloadSheetState())
    val downloadSheet: StateFlow<DownloadSheetState> = _downloadSheet.asStateFlow()

    private val _commentsState = MutableStateFlow(CommentsUiState())
    val commentsState: StateFlow<CommentsUiState> = _commentsState.asStateFlow()

    fun openPlaylistPicker(video: VideoItem) {
        _playlistPickerVideo.value = video
    }

    fun dismissPlaylistPicker() {
        _playlistPickerVideo.value = null
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.playlistDao().insertPlaylist(PlaylistEntity(name = name))
            _toastMessages.tryEmit("Created playlist \"$name\"")
        }
    }

    fun addVideoToPlaylist(playlistId: Long, video: VideoItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val dao = container.database.playlistDao()
            val nextPos = dao.getMaxPosition(playlistId) + 1
            dao.upsertVideo(
                PlaylistVideoEntity(
                    playlistId = playlistId,
                    videoId = video.videoId,
                    url = video.url,
                    title = video.title,
                    channelName = video.channelName,
                    channelId = video.channelId,
                    channelUrl = video.channelUrl,
                    thumbnailUrl = video.thumbnailUrl,
                    durationSeconds = video.durationSeconds,
                    viewCount = video.viewCount,
                    uploadDateText = video.uploadDateText,
                    position = nextPos
                )
            )
            _toastMessages.tryEmit("Saved to playlist")
            _playlistPickerVideo.value = null
        }
    }

    fun saveToWatchLater(video: VideoItem) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.ensureSystemPlaylists()
            val watchLater = container.database.playlistDao()
                .getBySystemKey(PlaylistEntity.KEY_WATCH_LATER) ?: return@launch
            addVideoToPlaylist(watchLater.id, video)
        }
    }

    fun toggleLike(video: VideoItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val historyDao = container.database.watchHistoryDao()
            val playlistDao = container.database.playlistDao()
            container.database.ensureSystemPlaylists()
            val existing = historyDao.getById(video.videoId)
            val newLiked = !(existing?.isLiked ?: false)
            if (existing != null) {
                historyDao.setLiked(video.videoId, newLiked)
            } else {
                historyDao.upsert(
                    WatchHistoryEntity(
                        videoId = video.videoId,
                        url = video.url,
                        title = video.title,
                        channelName = video.channelName,
                        channelId = video.channelId,
                        channelUrl = video.channelUrl,
                        channelAvatarUrl = video.channelAvatarUrl,
                        thumbnailUrl = video.thumbnailUrl,
                        durationSeconds = video.durationSeconds,
                        viewCount = video.viewCount,
                        uploadDateText = video.uploadDateText,
                        watchedPositionMs = 0L,
                        totalDurationMs = video.durationSeconds * 1000L,
                        lastWatchedAt = System.currentTimeMillis(),
                        isLiked = newLiked,
                        isShorts = video.isShorts
                    )
                )
            }
            val likedPlaylist = playlistDao.getBySystemKey(PlaylistEntity.KEY_LIKED_VIDEOS)
            if (likedPlaylist != null) {
                if (newLiked) {
                    val pos = playlistDao.getMaxPosition(likedPlaylist.id) + 1
                    playlistDao.upsertVideo(
                        PlaylistVideoEntity(
                            playlistId = likedPlaylist.id,
                            videoId = video.videoId,
                            url = video.url,
                            title = video.title,
                            channelName = video.channelName,
                            channelId = video.channelId,
                            channelUrl = video.channelUrl,
                            thumbnailUrl = video.thumbnailUrl,
                            durationSeconds = video.durationSeconds,
                            viewCount = video.viewCount,
                            uploadDateText = video.uploadDateText,
                            position = pos
                        )
                    )
                } else {
                    playlistDao.removeVideo(likedPlaylist.id, video.videoId)
                }
            }
            _toastMessages.tryEmit(if (newLiked) "Added to Liked Videos" else "Removed from Liked Videos")
        }
    }

    fun toggleSubscribe(
        channelId: String,
        channelName: String,
        channelUrl: String,
        avatarUrl: String,
        subscriberCount: Long = -1L
    ) {
        if (channelId.isBlank() && channelUrl.isBlank()) return
        val resolvedId = channelId.ifBlank { channelUrl }
        viewModelScope.launch(Dispatchers.IO) {
            val dao = container.database.subscriptionDao()
            if (dao.isSubscribed(resolvedId)) {
                dao.delete(resolvedId)
                _toastMessages.tryEmit("Unsubscribed from $channelName")
            } else {
                dao.upsert(
                    SubscriptionEntity(
                        channelId = resolvedId,
                        channelName = channelName,
                        channelUrl = channelUrl,
                        avatarUrl = avatarUrl,
                        subscriberCount = subscriberCount
                    )
                )
                _toastMessages.tryEmit("Subscribed to $channelName")
            }
        }
    }

    fun openDownloadSheet(video: VideoItem, preloadedDetails: StreamDetails? = null) {
        if (preloadedDetails != null && preloadedDetails.videoId == video.videoId) {
            _downloadSheet.value = DownloadSheetState(video = video, isLoading = false, details = preloadedDetails)
            return
        }
        _downloadSheet.value = DownloadSheetState(video = video, isLoading = true)
        viewModelScope.launch {
            val result = container.youTubeRepository.extractStreamDetails(
                videoUrlOrId = video.url.ifBlank { video.videoId },
                fetchSponsorBlock = false,
                fetchDeArrow = false
            )
            _downloadSheet.update { state ->
                if (result.isSuccess) {
                    state.copy(isLoading = false, details = result.getOrThrow(), error = null)
                } else {
                    state.copy(
                        isLoading = false,
                        error = result.exceptionOrNull()?.message ?: "Failed to load stream options"
                    )
                }
            }
        }
    }

    fun dismissDownloadSheet() {
        _downloadSheet.value = DownloadSheetState()
    }

    fun saveDownloadQualityPreference(rememberFor30Days: Boolean, chosenHeight: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            container.settingsDataStore.setDownloadRememberSettingsFor30Days(rememberFor30Days, chosenHeight)
        }
    }

    fun enqueueDownload(
        details: StreamDetails,
        videoOption: VideoStreamOption?,
        audioOption: AudioStreamOption?,
        audioOnly: Boolean
    ) {
        viewModelScope.launch {
            val res = container.downloadRepository.enqueueDownload(details, videoOption, audioOption, audioOnly)
            if (res.isSuccess) {
                _toastMessages.tryEmit("Download started: ${details.title}")
            } else {
                _toastMessages.tryEmit(res.exceptionOrNull()?.message ?: "Could not start download")
            }
        }
    }

    fun pauseDownload(id: String) {
        viewModelScope.launch { container.downloadRepository.pauseDownload(id) }
    }

    fun resumeDownload(id: String) {
        viewModelScope.launch { container.downloadRepository.resumeDownload(id) }
    }

    fun cancelDownload(id: String) {
        viewModelScope.launch { container.downloadRepository.cancelAndDelete(id) }
    }

    fun loadComments(videoUrl: String, refresh: Boolean = false) {
        if (!refresh && _commentsState.value.videoUrl == videoUrl && _commentsState.value.items.isNotEmpty()) return
        _commentsState.value = CommentsUiState(isLoading = true, videoUrl = videoUrl)
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchComments(videoUrl, null)
            _commentsState.update {
                if (res.isSuccess) {
                    val pageData = res.getOrThrow()
                    it.copy(isLoading = false, items = pageData.items, nextPage = pageData.nextPage)
                } else {
                    it.copy(
                        isLoading = false,
                        error = res.exceptionOrNull()?.message ?: "Comments unavailable for this video"
                    )
                }
            }
        }
    }

    fun loadMoreComments() {
        val current = _commentsState.value
        val next = current.nextPage ?: return
        if (current.isLoading) return
        _commentsState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchComments(current.videoUrl, next)
            _commentsState.update {
                if (res.isSuccess) {
                    val pageData = res.getOrThrow()
                    it.copy(
                        isLoading = false,
                        items = it.items + pageData.items,
                        nextPage = pageData.nextPage
                    )
                } else {
                    it.copy(isLoading = false)
                }
            }
        }
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(container) as T
        }
    }
}
