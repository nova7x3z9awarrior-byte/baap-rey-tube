package com.aistudio.newtube.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.newtube.data.local.DownloadEntity
import com.aistudio.newtube.data.local.PlaylistEntity
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(private val container: AppContainer) : ViewModel() {

    val history: StateFlow<List<VideoItem>> = container.database.watchHistoryDao()
        .observeAll()
        .map { list -> list.map { it.toVideoItem() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val likedVideos: StateFlow<List<VideoItem>> = container.database.watchHistoryDao()
        .observeLikedVideos()
        .map { list -> list.map { it.toVideoItem() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistEntity>> = container.database.playlistDao()
        .observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads: StateFlow<List<DownloadEntity>> = container.downloadRepository.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun removeFromHistory(videoId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.watchHistoryDao().deleteById(videoId)
        }
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.watchHistoryDao().clearAll()
        }
    }

    fun createPlaylist(name: String, description: String = "") {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            container.database.playlistDao().insertPlaylist(
                PlaylistEntity(name = name.trim(), description = description.trim())
            )
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.playlistDao().deletePlaylist(playlistId)
        }
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(container) as T
        }
    }
}
