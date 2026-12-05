package com.aistudio.newtube.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.newtube.data.extractor.ChannelTabDescriptor
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.ChannelSummary
import com.aistudio.newtube.domain.model.SearchResultItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChannelUiState(
    val channel: ChannelSummary? = null,
    val tabs: List<ChannelTabDescriptor> = emptyList(),
    val selectedTabIndex: Int = 0,
    val items: List<SearchResultItem> = emptyList(),
    val nextPage: String? = null,
    val isLoadingChannel: Boolean = true,
    val isLoadingTab: Boolean = false,
    val error: String? = null
)

class ChannelViewModel(
    private val container: AppContainer,
    private val channelUrl: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChannelUiState())
    val uiState: StateFlow<ChannelUiState> = _uiState.asStateFlow()

    init {
        loadChannel()
    }

    fun loadChannel() {
        _uiState.update { it.copy(isLoadingChannel = true, error = null) }
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchChannelDetails(channelUrl)
            if (res.isSuccess) {
                val data = res.getOrThrow()
                _uiState.update {
                    it.copy(
                        channel = data.summary,
                        tabs = data.tabs,
                        selectedTabIndex = 0,
                        isLoadingChannel = false
                    )
                }
                if (data.tabs.isNotEmpty()) {
                    loadTab(0)
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoadingChannel = false,
                        error = res.exceptionOrNull()?.message ?: "Failed to load channel"
                    )
                }
            }
        }
    }

    fun selectTab(index: Int) {
        if (index !in _uiState.value.tabs.indices) return
        _uiState.update { it.copy(selectedTabIndex = index) }
        loadTab(index)
    }

    private fun loadTab(index: Int) {
        val tab = _uiState.value.tabs.getOrNull(index) ?: return
        _uiState.update { it.copy(isLoadingTab = true, items = emptyList(), nextPage = null) }
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchChannelTabItems(tab, null)
            _uiState.update {
                if (res.isSuccess) {
                    val data = res.getOrThrow()
                    it.copy(items = data.items, nextPage = data.nextPage, isLoadingTab = false)
                } else {
                    it.copy(
                        isLoadingTab = false,
                        error = res.exceptionOrNull()?.message ?: "Could not load tab"
                    )
                }
            }
        }
    }

    fun loadMoreTabItems() {
        val state = _uiState.value
        val tab = state.tabs.getOrNull(state.selectedTabIndex) ?: return
        val next = state.nextPage ?: return
        if (state.isLoadingTab) return
        _uiState.update { it.copy(isLoadingTab = true) }
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchChannelTabItems(tab, next)
            _uiState.update {
                if (res.isSuccess) {
                    val data = res.getOrThrow()
                    it.copy(
                        items = it.items + data.items,
                        nextPage = data.nextPage,
                        isLoadingTab = false
                    )
                } else {
                    it.copy(isLoadingTab = false)
                }
            }
        }
    }

    companion object {
        fun factory(container: AppContainer, channelUrl: String) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ChannelViewModel(container, channelUrl) as T
        }
    }
}
