package com.aistudio.newtube.ui.viewmodels

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.newtube.data.local.SubscriptionEntity
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class SubscriptionsUiState(
    val selectedGroup: String = "All",
    val feedVideos: List<VideoItem> = emptyList(),
    val isLoadingFeed: Boolean = false,
    val error: String? = null,
    val statusMessage: String? = null
)

@Serializable
data class SubscriptionExportDto(
    val subscriptions: List<SubscriptionBackupItem> = emptyList()
)

@Serializable
data class SubscriptionBackupItem(
    val url: String,
    val name: String,
    val service_id: Int = 0,
    val group: String = "All"
)

class SubscriptionsViewModel(private val container: AppContainer) : ViewModel() {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    val subscriptions: StateFlow<List<SubscriptionEntity>> = container.database.subscriptionDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(SubscriptionsUiState())
    val uiState: StateFlow<SubscriptionsUiState> = _uiState.asStateFlow()

    val groups: StateFlow<List<String>> = subscriptions.combine(_uiState) { subs, _ ->
        val customGroups = subs.map { it.groupName }.filter { it.isNotBlank() && it != "All" }.distinct().sorted()
        listOf("All") + customGroups
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), listOf("All"))

    init {
        viewModelScope.launch {
            subscriptions.collect { subs ->
                if (subs.isNotEmpty() && _uiState.value.feedVideos.isEmpty() && !_uiState.value.isLoadingFeed) {
                    refreshFeed(subs)
                } else if (subs.isEmpty()) {
                    _uiState.update { it.copy(feedVideos = emptyList(), isLoadingFeed = false) }
                }
            }
        }
    }

    fun selectGroup(group: String) {
        _uiState.update { it.copy(selectedGroup = group) }
        refreshFeed()
    }

    fun refreshFeed(overrideSubs: List<SubscriptionEntity>? = null) {
        val allSubs = overrideSubs ?: subscriptions.value
        val group = _uiState.value.selectedGroup
        val targetSubs = if (group == "All") allSubs else allSubs.filter { it.groupName == group }
        if (targetSubs.isEmpty()) {
            _uiState.update { it.copy(feedVideos = emptyList(), isLoadingFeed = false, error = null) }
            return
        }
        _uiState.update { it.copy(isLoadingFeed = true, error = null) }
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchSubscriptionsFeed(targetSubs)
            _uiState.update {
                if (res.isSuccess) {
                    it.copy(feedVideos = res.getOrThrow(), isLoadingFeed = false, error = null)
                } else {
                    it.copy(
                        isLoadingFeed = false,
                        error = res.exceptionOrNull()?.message ?: "Failed to refresh subscriptions feed"
                    )
                }
            }
        }
    }

    fun setChannelGroup(channelId: String, groupName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.subscriptionDao().updateGroup(channelId, groupName.trim().ifBlank { "All" })
        }
    }

    fun toggleChannelNotifications(channelId: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.subscriptionDao().setNotificationsEnabled(channelId, enabled)
        }
    }

    fun unsubscribe(channelId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.subscriptionDao().delete(channelId)
        }
    }

    fun exportSubscriptions(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val subs = container.database.subscriptionDao().getAllSync()
                val payload = SubscriptionExportDto(
                    subscriptions = subs.map {
                        SubscriptionBackupItem(
                            url = it.channelUrl,
                            name = it.channelName,
                            group = it.groupName
                        )
                    }
                )
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.encodeToString(payload).toByteArray())
                }
                _uiState.update { it.copy(statusMessage = "Exported ${subs.size} subscriptions") }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "Export failed: ${err.message}") }
            }
        }
    }

    fun importSubscriptions(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                val dto = json.decodeFromString<SubscriptionExportDto>(content)
                var imported = 0
                dto.subscriptions.forEach { item ->
                    if (item.url.isNotBlank()) {
                        val id = item.url.substringAfterLast("/").ifBlank { item.name }
                        container.database.subscriptionDao().upsert(
                            SubscriptionEntity(
                                channelId = id,
                                channelName = item.name.ifBlank { "Channel" },
                                channelUrl = item.url,
                                avatarUrl = "",
                                subscriberCount = -1L,
                                groupName = item.group.ifBlank { "All" }
                            )
                        )
                        imported++
                    }
                }
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Imported $imported subscriptions") }
                    refreshFeed()
                }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "Import failed: ${err.message}") }
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SubscriptionsViewModel(container) as T
        }
    }
}
