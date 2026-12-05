package com.aistudio.newtube.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.newtube.data.local.SearchHistoryEntity
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.SearchContentFilter
import com.aistudio.newtube.domain.model.SearchResultItem
import com.aistudio.newtube.domain.model.SearchSortOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val suggestions: List<String> = emptyList(),
    val results: List<SearchResultItem> = emptyList(),
    val nextPage: String? = null,
    val selectedFilter: SearchContentFilter = SearchContentFilter.ALL,
    val selectedSort: SearchSortOption = SearchSortOption.RELEVANCE,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasSearched: Boolean = false,
    val error: String? = null
)

class SearchViewModel(private val container: AppContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    val searchHistory: StateFlow<List<SearchHistoryEntity>> = container.database.searchHistoryDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var suggestionJob: Job? = null
    private var searchJob: Job? = null

    fun onQueryChanged(newQuery: String) {
        _uiState.update { it.copy(query = newQuery) }
        suggestionJob?.cancel()
        if (newQuery.isBlank()) {
            _uiState.update { it.copy(suggestions = emptyList()) }
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(250L)
            val list = container.youTubeRepository.getSearchSuggestions(newQuery)
            _uiState.update { it.copy(suggestions = list) }
        }
    }

    fun selectFilter(filter: SearchContentFilter) {
        if (_uiState.value.selectedFilter == filter) return
        _uiState.update { it.copy(selectedFilter = filter) }
        if (_uiState.value.query.isNotBlank() && _uiState.value.hasSearched) {
            executeSearch(_uiState.value.query)
        }
    }

    fun selectSort(sort: SearchSortOption) {
        if (_uiState.value.selectedSort == sort) return
        _uiState.update { it.copy(selectedSort = sort) }
        if (_uiState.value.query.isNotBlank() && _uiState.value.hasSearched) {
            executeSearch(_uiState.value.query)
        }
    }

    fun executeSearch(queryOverride: String? = null) {
        val q = (queryOverride ?: _uiState.value.query).trim()
        if (q.isBlank()) return
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                query = q,
                suggestions = emptyList(),
                isLoading = true,
                hasSearched = true,
                error = null
            )
        }
        searchJob = viewModelScope.launch {
            val saveHistory = container.settingsDataStore.settings.first().saveSearchHistory
            if (saveHistory) {
                launch(Dispatchers.IO) {
                    container.database.searchHistoryDao().upsert(
                        SearchHistoryEntity(query = q, timestamp = System.currentTimeMillis())
                    )
                }
            }
            val res = container.youTubeRepository.search(
                query = q,
                filter = _uiState.value.selectedFilter,
                sort = _uiState.value.selectedSort,
                page = null
            )
            _uiState.update { state ->
                if (res.isSuccess) {
                    val data = res.getOrThrow()
                    state.copy(
                        results = data.items,
                        nextPage = data.nextPage,
                        isLoading = false,
                        error = null
                    )
                } else {
                    state.copy(
                        isLoading = false,
                        error = res.exceptionOrNull()?.message ?: "Search failed"
                    )
                }
            }
        }
    }

    fun loadMore() {
        val current = _uiState.value
        val next = current.nextPage ?: return
        if (current.isLoadingMore || current.isLoading) return
        _uiState.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            val res = container.youTubeRepository.search(
                query = current.query,
                filter = current.selectedFilter,
                sort = current.selectedSort,
                page = next
            )
            _uiState.update { state ->
                if (res.isSuccess) {
                    val data = res.getOrThrow()
                    state.copy(
                        results = state.results + data.items,
                        nextPage = data.nextPage,
                        isLoadingMore = false
                    )
                } else {
                    state.copy(isLoadingMore = false)
                }
            }
        }
    }

    fun deleteHistoryItem(query: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.searchHistoryDao().delete(query)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.searchHistoryDao().clearAll()
        }
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(container) as T
        }
    }
}
