package com.aistudio.newtube.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import coil.request.ImageRequest
import com.aistudio.newtube.NewTubeApplication
import com.aistudio.newtube.data.local.SubscriptionEntity
import com.aistudio.newtube.data.local.WatchHistoryEntity
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class HomeCategory(val label: String, val query: String?) {
    HOME("Home", null),
    SUBS("Subs", null),
    MUSIC("Music", "new music videos full"),
    LIVE("Live", "live stream 24/7 news music gaming")
}

data class HomeUiState(
    val selectedCategory: HomeCategory = HomeCategory.HOME,
    val videos: List<VideoItem> = emptyList(),
    val categoryFeeds: Map<HomeCategory, List<VideoItem>> = emptyMap(),
    val loadingCategories: Set<HomeCategory> = setOf(HomeCategory.HOME),
    val refreshingCategories: Set<HomeCategory> = emptySet(),
    val categoryErrors: Map<HomeCategory, String> = emptyMap(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val isGridLayout: Boolean = false,
    val isPersonalizedSignedInFeed: Boolean = false
) {
    fun videosFor(category: HomeCategory): List<VideoItem> = categoryFeeds[category].orEmpty()
    fun isCategoryLoading(category: HomeCategory): Boolean = category in loadingCategories
    fun isCategoryRefreshing(category: HomeCategory): Boolean = category in refreshingCategories
    fun errorFor(category: HomeCategory): String? = categoryErrors[category]
}

class HomeViewModel(
    private val container: AppContainer,
    private val application: NewTubeApplication? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val subscriptions: StateFlow<List<SubscriptionEntity>> = container.database.subscriptionDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val generationIds = ConcurrentHashMap<HomeCategory, AtomicLong>()
    private var thumbnailWarmupJob: Job? = null

    init {
        loadCategory(HomeCategory.HOME, forceRefresh = false)
        viewModelScope.launch {
            var lastAccountId = container.accountManager.activeAccount.value?.accountId
            container.accountManager.activeAccount.collect { account ->
                val currentId = account?.accountId
                if (currentId != lastAccountId) {
                    lastAccountId = currentId
                    loadCategory(HomeCategory.HOME, forceRefresh = true)
                    if (_uiState.value.selectedCategory == HomeCategory.SUBS) {
                        loadCategory(HomeCategory.SUBS, forceRefresh = true)
                    }
                }
            }
        }
    }

    fun selectCategory(category: HomeCategory) {
        _uiState.update { state ->
            state.copy(
                selectedCategory = category,
                videos = state.videosFor(category),
                isLoading = state.isCategoryLoading(category) && state.videosFor(category).isEmpty(),
                error = state.errorFor(category)
            )
        }
        if (_uiState.value.videosFor(category).isEmpty()) {
            loadCategory(category, forceRefresh = false)
        }
    }

    fun refresh(category: HomeCategory = _uiState.value.selectedCategory) {
        loadCategory(category, forceRefresh = true)
    }

    fun toggleLayoutMode() {
        _uiState.update { it.copy(isGridLayout = !it.isGridLayout) }
    }

    private fun loadCategory(category: HomeCategory, forceRefresh: Boolean) {
        val genCounter = generationIds.getOrPut(category) { AtomicLong(0L) }
        val requestGen = genCounter.incrementAndGet()

        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) {
                container.feedCacheStore.getFeed(category.name)?.videos
            }.orEmpty().filterNot { it.isShorts || it.url.contains("/shorts/") }

            if (genCounter.get() != requestGen) return@launch

            val existing = _uiState.value.videosFor(category)
            val immediateVideos = if (existing.isNotEmpty()) existing else cached

            _uiState.update { state ->
                val updatedFeeds = if (immediateVideos.isNotEmpty()) {
                    state.categoryFeeds + (category to immediateVideos)
                } else state.categoryFeeds
                val nextErrors = state.categoryErrors - category
                val showSpinner = immediateVideos.isEmpty()
                state.copy(
                    categoryFeeds = updatedFeeds,
                    loadingCategories = if (showSpinner) state.loadingCategories + category else state.loadingCategories - category,
                    refreshingCategories = if (!showSpinner) state.refreshingCategories + category else state.refreshingCategories,
                    categoryErrors = nextErrors,
                    videos = if (state.selectedCategory == category) immediateVideos else state.videos,
                    isLoading = if (state.selectedCategory == category) showSpinner else state.isLoading,
                    error = if (state.selectedCategory == category) null else state.error
                )
            }

            if (immediateVideos.isNotEmpty() && _uiState.value.selectedCategory == category) {
                warmThumbnails(immediateVideos)
            }

            var personalized = false
            val result: Result<List<VideoItem>> = when (category) {
                HomeCategory.HOME -> {
                    val signedInHome = runCatching {
                        if (container.accountManager.isSignedIn()) {
                            val videos = container.accountManager.fetchSignedInHomeFeed()
                            if (videos.isNotEmpty()) {
                                personalized = true
                                videos
                            } else null
                        } else null
                    }.getOrNull()

                    if (signedInHome != null) {
                        Result.success(signedInHome)
                    } else {
                        val (historyUrls, subs) = withContext(Dispatchers.IO) {
                            val history = container.database.watchHistoryDao().observeAll().first()
                                .filterNot { it.isShorts }
                                .take(4)
                                .map { it.url }
                            val subscriptionsList = container.database.subscriptionDao().getAllSync()
                            history to subscriptionsList
                        }
                        container.youTubeRepository.fetchHomeRecommendations(
                            recentWatchUrls = historyUrls,
                            subscriptions = subs,
                            forceRefresh = forceRefresh
                        )
                    }
                }
                HomeCategory.SUBS -> {
                    withContext(Dispatchers.IO) {
                        val remoteDeferred = async {
                            if (container.accountManager.isSignedIn()) {
                                runCatching { container.accountManager.fetchSignedInSubscriptionsFeed() }
                                    .getOrDefault(emptyList())
                            } else emptyList()
                        }
                        val localSubs = container.database.subscriptionDao().getAllSync()
                        val localResult = if (localSubs.isNotEmpty()) {
                            container.youTubeRepository.fetchSubscriptionsFeed(localSubs)
                        } else Result.success(emptyList())
                        val remoteVideos = remoteDeferred.await()
                        if (remoteVideos.isNotEmpty() || localResult.isSuccess) {
                            val combined = (remoteVideos + localResult.getOrDefault(emptyList()))
                                .filterNot { it.isShorts || it.url.contains("/shorts/") }
                                .distinctBy { it.videoId }
                            Result.success(combined)
                        } else {
                            localResult
                        }
                    }
                }
                else -> {
                    container.youTubeRepository.fetchCategoryFeed(category.query.orEmpty(), forceRefresh)
                }
            }

            // Discard stale response if user switched/restarted load for this category
            if (genCounter.get() != requestGen) return@launch

            if (result.isSuccess) {
                val fresh = result.getOrThrow()
                    .filterNot { it.isShorts || it.url.contains("/shorts/") }
                    .distinctBy { it.videoId }
                if (fresh.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        container.feedCacheStore.saveFeed(category.name, fresh)
                    }
                }
                _uiState.update { state ->
                    val nextFeeds = if (fresh.isNotEmpty() || category == HomeCategory.SUBS) {
                        state.categoryFeeds + (category to fresh)
                    } else state.categoryFeeds
                    val activeVideos = nextFeeds[state.selectedCategory].orEmpty()
                    state.copy(
                        categoryFeeds = nextFeeds,
                        loadingCategories = state.loadingCategories - category,
                        refreshingCategories = state.refreshingCategories - category,
                        categoryErrors = state.categoryErrors - category,
                        videos = activeVideos,
                        isLoading = state.selectedCategory in (state.loadingCategories - category) && activeVideos.isEmpty(),
                        error = if (state.selectedCategory == category) null else state.error,
                        isPersonalizedSignedInFeed = if (category == HomeCategory.HOME) personalized else state.isPersonalizedSignedInFeed
                    )
                }
                if (_uiState.value.selectedCategory == category && fresh.isNotEmpty()) {
                    warmThumbnails(fresh)
                }
            } else {
                val errMsg = result.exceptionOrNull()?.message ?: "Unable to load ${category.label} feed. Check connection."
                _uiState.update { state ->
                    val hasExisting = state.videosFor(category).isNotEmpty()
                    val nextErrors = if (!hasExisting) state.categoryErrors + (category to errMsg) else state.categoryErrors
                    state.copy(
                        loadingCategories = state.loadingCategories - category,
                        refreshingCategories = state.refreshingCategories - category,
                        categoryErrors = nextErrors,
                        isLoading = if (state.selectedCategory == category) false else state.isLoading,
                        error = if (state.selectedCategory == category && !hasExisting) errMsg else state.error
                    )
                }
            }
        }
    }

    private fun warmThumbnails(videos: List<VideoItem>) {
        val app = application ?: return
        thumbnailWarmupJob?.cancel()
        thumbnailWarmupJob = viewModelScope.launch(Dispatchers.IO) {
            val semaphore = Semaphore(3)
            val imageLoader = app.imageLoader
            videos.asSequence()
                .map { it.thumbnailUrl }
                .filter { it.isNotBlank() }
                .take(6)
                .forEach { url ->
                    launch {
                        try {
                            semaphore.withPermit {
                                val request = ImageRequest.Builder(app)
                                    .data(url)
                                    .allowHardware(true)
                                    .build()
                                imageLoader.execute(request)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Ignore warmup failures gracefully
                        }
                    }
                }
        }
    }

    companion object {
        fun factory(container: AppContainer, application: NewTubeApplication? = null) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(container, application) as T
        }
    }
}

fun WatchHistoryEntity.toVideoItem(): VideoItem = VideoItem(
    videoId = videoId,
    url = url,
    title = title,
    channelName = channelName,
    channelId = channelId,
    channelUrl = channelUrl,
    channelAvatarUrl = channelAvatarUrl,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    viewCount = viewCount,
    uploadDateText = uploadDateText,
    watchedPositionMs = watchedPositionMs,
    totalDurationMs = totalDurationMs,
    isLiked = isLiked,
    isShorts = isShorts
)
