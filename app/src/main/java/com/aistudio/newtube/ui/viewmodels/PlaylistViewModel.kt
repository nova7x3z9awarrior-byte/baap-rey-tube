package com.aistudio.newtube.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.PlaylistSummary
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaylistUiState(
    val summary: PlaylistSummary? = null,
    val videos: List<VideoItem> = emptyList(),
    val nextPage: String? = null,
    val isLoading: Boolean = true,
    val isLocal: Boolean = false,
    val error: String? = null
)

class PlaylistViewModel(
    private val container: AppContainer,
    private val localPlaylistId: Long,
    private val remotePlaylistUrl: String,
    private val initialTitle: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PlaylistUiState(
            summary = PlaylistSummary(
                id = if (localPlaylistId > 0) localPlaylistId.toString() else remotePlaylistUrl,
                url = remotePlaylistUrl,
                title = initialTitle,
                isLocal = localPlaylistId > 0
            ),
            isLocal = localPlaylistId > 0
        )
    )
    val uiState: StateFlow<PlaylistUiState> = _uiState.asStateFlow()

    init {
        if (localPlaylistId > 0) {
            observeLocalPlaylist()
        } else {
            loadRemotePlaylist()
        }
    }

    private fun observeLocalPlaylist() {
        viewModelScope.launch {
            val playlist = container.database.playlistDao().getById(localPlaylistId)
            container.database.playlistDao().observePlaylistVideos(localPlaylistId).collect { list ->
                val items = list.map {
                    VideoItem(
                        videoId = it.videoId,
                        url = it.url,
                        title = it.title,
                        channelName = it.channelName,
                        channelId = it.channelId,
                        channelUrl = it.channelUrl,
                        thumbnailUrl = it.thumbnailUrl,
                        durationSeconds = it.durationSeconds,
                        viewCount = it.viewCount,
                        uploadDateText = it.uploadDateText
                    )
                }
                _uiState.update {
                    it.copy(
                        summary = PlaylistSummary(
                            id = localPlaylistId.toString(),
                            url = "",
                            title = playlist?.name ?: initialTitle,
                            uploaderName = "Local Playlist",
                            streamCount = items.size.toLong(),
                            isLocal = true
                        ),
                        videos = items,
                        isLoading = false,
                        isLocal = true
                    )
                }
            }
        }
    }

    fun loadRemotePlaylist() {
        if (remotePlaylistUrl.isBlank()) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchPlaylistDetails(remotePlaylistUrl, null)
            _uiState.update {
                if (res.isSuccess) {
                    val data = res.getOrThrow()
                    it.copy(
                        summary = data.summary,
                        videos = data.items,
                        nextPage = data.nextPage,
                        isLoading = false,
                        error = null
                    )
                } else {
                    it.copy(
                        isLoading = false,
                        error = res.exceptionOrNull()?.message ?: "Failed to load playlist"
                    )
                }
            }
        }
    }

    fun loadMoreRemote() {
        val next = _uiState.value.nextPage ?: return
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchPlaylistDetails(remotePlaylistUrl, next)
            _uiState.update {
                if (res.isSuccess) {
                    val data = res.getOrThrow()
                    it.copy(
                        videos = it.videos + data.items,
                        nextPage = data.nextPage,
                        isLoading = false
                    )
                } else {
                    it.copy(isLoading = false)
                }
            }
        }
    }

    fun removeLocalVideo(videoId: String) {
        if (localPlaylistId <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            container.database.playlistDao().removeVideo(localPlaylistId, videoId)
        }
    }

    fun moveLocalVideo(fromIndex: Int, toIndex: Int) {
        if (localPlaylistId <= 0) return
        val list = _uiState.value.videos.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices) return
        val moved = list.removeAt(fromIndex)
        list.add(toIndex, moved)
        viewModelScope.launch(Dispatchers.IO) {
            container.database.playlistDao().reorderVideos(
                localPlaylistId,
                list.map { it.videoId }
            )
        }
    }

    companion object {
        fun factory(
            container: AppContainer,
            localPlaylistId: Long,
            remotePlaylistUrl: String,
            title: String
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                PlaylistViewModel(container, localPlaylistId, remotePlaylistUrl, title) as T
        }
    }
}
