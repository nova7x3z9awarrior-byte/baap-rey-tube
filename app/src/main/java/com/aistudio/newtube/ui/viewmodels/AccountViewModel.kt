package com.aistudio.newtube.ui.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.newtube.auth.AccountSession
import com.aistudio.newtube.auth.SignInFlowState
import com.aistudio.newtube.data.local.PlaylistEntity
import com.aistudio.newtube.data.local.SubscriptionEntity
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.PlaylistSummary
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AccountSectionTab(val label: String) {
    SUBSCRIPTIONS("Subscriptions"),
    HISTORY("History"),
    WATCH_LATER("Watch Later"),
    PLAYLISTS("Playlists")
}

data class AccountHubUiState(
    val selectedTab: AccountSectionTab = AccountSectionTab.SUBSCRIPTIONS,
    val remoteSubscriptionsFeed: List<VideoItem> = emptyList(),
    val localSubscriptionsFeed: List<VideoItem> = emptyList(),
    val remoteHistory: List<VideoItem> = emptyList(),
    val remoteWatchLater: List<VideoItem> = emptyList(),
    val remotePlaylists: List<PlaylistSummary> = emptyList(),
    val isSyncingAccountFeeds: Boolean = false
)

class AccountViewModel(private val container: AppContainer) : ViewModel() {

    val activeAccount: StateFlow<AccountSession?> = container.accountManager.activeAccount
    val accounts: StateFlow<List<AccountSession>> = container.accountManager.accounts
    val signInState: StateFlow<SignInFlowState> = container.accountManager.signInState
    val hasCustomOAuthConfig: StateFlow<Boolean> = container.accountManager.hasCustomOAuthConfig

    val localSubscriptions: StateFlow<List<SubscriptionEntity>> = container.database.subscriptionDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localHistory: StateFlow<List<VideoItem>> = container.database.watchHistoryDao()
        .observeAll()
        .map { list -> list.filterNot { it.isShorts }.map { it.toVideoItem() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localPlaylists: StateFlow<List<PlaylistEntity>> = container.database.playlistDao()
        .observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _hubState = MutableStateFlow(AccountHubUiState())
    val hubState: StateFlow<AccountHubUiState> = _hubState.asStateFlow()

    init {
        viewModelScope.launch {
            activeAccount.collect { account ->
                if (account != null) {
                    syncAccountFeeds()
                } else {
                    _hubState.update {
                        it.copy(
                            remoteSubscriptionsFeed = emptyList(),
                            remoteHistory = emptyList(),
                            remoteWatchLater = emptyList(),
                            remotePlaylists = emptyList()
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            localSubscriptions.collect { subs ->
                if (subs.isNotEmpty() && _hubState.value.localSubscriptionsFeed.isEmpty()) {
                    refreshLocalSubscriptionsFeed(subs)
                }
            }
        }
    }

    fun selectTab(tab: AccountSectionTab) {
        _hubState.update { it.copy(selectedTab = tab) }
    }

    fun startSignIn() = container.accountManager.startDeviceCodeSignIn()

    fun cancelSignIn() = container.accountManager.cancelDeviceCodeSignIn()

    fun openSignInUrl(context: Context, url: String) =
        container.accountManager.launchVerificationInCustomTab(context, url)

    fun saveOAuthClientCredentials(clientId: String, clientSecret: String) {
        container.accountManager.saveCustomOAuthCredentials(clientId, clientSecret)
    }

    fun switchAccount(accountId: String) = container.accountManager.switchAccount(accountId)

    fun signOut(accountId: String? = activeAccount.value?.accountId) =
        container.accountManager.signOut(accountId)

    fun syncAccountFeeds() {
        viewModelScope.launch {
            if (!container.accountManager.isSignedIn()) {
                refreshLocalSubscriptionsFeed(localSubscriptions.value)
                return@launch
            }
            _hubState.update { it.copy(isSyncingAccountFeeds = true) }
            val subsDeferred = async { container.accountManager.fetchSignedInSubscriptionsFeed() }
            val histDeferred = async { container.accountManager.fetchSignedInHistory() }
            val wlDeferred = async { container.accountManager.fetchSignedInWatchLater() }
            val plDeferred = async { container.accountManager.fetchSignedInPlaylists() }
            _hubState.update {
                it.copy(
                    remoteSubscriptionsFeed = subsDeferred.await(),
                    remoteHistory = histDeferred.await(),
                    remoteWatchLater = wlDeferred.await(),
                    remotePlaylists = plDeferred.await(),
                    isSyncingAccountFeeds = false
                )
            }
        }
    }

    private fun refreshLocalSubscriptionsFeed(subs: List<SubscriptionEntity>) {
        if (subs.isEmpty()) return
        viewModelScope.launch {
            val res = container.youTubeRepository.fetchSubscriptionsFeed(subs)
            if (res.isSuccess) {
                _hubState.update { it.copy(localSubscriptionsFeed = res.getOrThrow()) }
            }
        }
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            container.database.playlistDao().insertPlaylist(PlaylistEntity(name = name.trim()))
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.playlistDao().deletePlaylist(playlistId)
        }
    }

    fun clearLocalHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.watchHistoryDao().clearAll()
        }
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AccountViewModel(container) as T
        }
    }
}
