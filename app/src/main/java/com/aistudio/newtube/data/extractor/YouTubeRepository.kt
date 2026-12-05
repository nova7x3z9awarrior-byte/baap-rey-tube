package com.aistudio.newtube.data.extractor

import android.net.Uri
import com.aistudio.newtube.data.innertube.DashManifestBuilder
import com.aistudio.newtube.data.innertube.InnerTubeClientProfile
import com.aistudio.newtube.data.innertube.InnerTubeGateway
import com.aistudio.newtube.data.innertube.InnerTubeParser
import com.aistudio.newtube.data.local.ErrorLogDao
import com.aistudio.newtube.data.local.ErrorLogEntity
import com.aistudio.newtube.data.local.SubscriptionEntity
import com.aistudio.newtube.data.network.OkHttpDownloader
import com.aistudio.newtube.data.network.SponsorBlockAndDeArrowClient
import com.aistudio.newtube.domain.model.ChannelSummary
import com.aistudio.newtube.domain.model.CommentItem
import com.aistudio.newtube.domain.model.PlaylistSummary
import com.aistudio.newtube.domain.model.SearchContentFilter
import com.aistudio.newtube.domain.model.SearchResultItem
import com.aistudio.newtube.domain.model.SearchSortOption
import com.aistudio.newtube.domain.model.SponsorSegment
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class PagedResult<T>(
    val items: List<T>,
    val nextPage: String?,
    val handlerUrl: String = ""
)

data class ChannelPageData(
    val summary: ChannelSummary,
    val tabs: List<ChannelTabDescriptor>
)

data class ChannelTabDescriptor(
    val title: String,
    val browseId: String,
    val params: String? = null,
    val initialItems: List<SearchResultItem> = emptyList(),
    val continuation: String? = null
)

data class PlaylistPageData(
    val summary: PlaylistSummary,
    val items: List<VideoItem>,
    val nextPage: String?
)

/**
 * Native SmartTube/InnerTube YouTube extraction engine replacing NewPipeExtractor.
 * Uses multi-client `/player` fallback (ANDROID_VR -> IOS -> TVHTML5_SIMPLY -> ANDROID),
 * `/browse`, `/search`, `/next`, comments continuations, and DashManifestBuilder over unified OkHttp.
 */
class YouTubeRepository(
    downloader: OkHttpDownloader,
    private val sponsorBlockClient: SponsorBlockAndDeArrowClient,
    private val errorLogDao: ErrorLogDao
) {
    private val gateway = InnerTubeGateway(downloader)

    @Volatile
    private var languageCode: String = "en"

    @Volatile
    private var countryCode: String = "US"

    private data class CachedFeed(val items: List<VideoItem>, val fetchedAt: Long)

    private val streamCache = ConcurrentHashMap<String, StreamDetails>()
    private val feedCache = ConcurrentHashMap<String, CachedFeed>()
    private val commentsTokenCache = ConcurrentHashMap<String, String>()

    fun ensureInitialized(languageCode: String = "en", countryCode: String = "US") {
        this.languageCode = languageCode.ifBlank { "en" }
        this.countryCode = countryCode.ifBlank { "US" }
    }

    fun clearMemoryCaches() {
        streamCache.clear()
        feedCache.clear()
        commentsTokenCache.clear()
    }

    fun clearSessionCaches() {
        clearMemoryCaches()
    }

    fun trimCachesOnLowMemory() {
        if (streamCache.size > 8) streamCache.clear()
        if (feedCache.size > 4) feedCache.clear()
        if (commentsTokenCache.size > 20) commentsTokenCache.clear()
    }

    suspend fun fetchStreamEnhancements(
        videoId: String,
        fetchSponsorBlock: Boolean,
        fetchDeArrow: Boolean
    ): Pair<List<SponsorSegment>, String?> = withContext(Dispatchers.IO) {
        coroutineScope {
            val sbDeferred = async {
                if (fetchSponsorBlock) runCatching { sponsorBlockClient.fetchSkipSegments(videoId) }.getOrDefault(emptyList())
                else emptyList()
            }
            val daDeferred = async {
                if (fetchDeArrow) runCatching { sponsorBlockClient.fetchDeArrowTitle(videoId) }.getOrNull()
                else null
            }
            val segments = sbDeferred.await()
            val deArrow = daDeferred.await()
            streamCache[videoId]?.let { cached ->
                streamCache[videoId] = cached.copy(
                    sponsorSegments = if (segments.isNotEmpty()) segments else cached.sponsorSegments,
                    deArrowTitle = deArrow ?: cached.deArrowTitle
                )
            }
            segments to deArrow
        }
    }

    suspend fun fetchHomeRecommendations(
        recentWatchUrls: List<String>,
        subscriptions: List<SubscriptionEntity>,
        forceRefresh: Boolean = false
    ): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        runCatchingLogged("HomeRecommendations") {
            val cacheKey = "home_rec_${recentWatchUrls.take(3).joinToString(",")}_${subscriptions.size}_${languageCode}_$countryCode"
            val cached = feedCache[cacheKey]
            if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.fetchedAt < 8 * 60_000L) {
                return@runCatchingLogged cached.items
            }

            val results = coroutineScope {
                val browseHomeDeferred = async {
                    runCatching {
                        val root = gateway.postBrowse(
                            browseId = "FEwhat_to_watch",
                            profile = InnerTubeClientProfile.WEB,
                            languageCode = languageCode,
                            countryCode = countryCode
                        )
                        InnerTubeParser.parseVideoItemsFromBrowse(root)
                    }.getOrDefault(emptyList())
                }

                val historyRelatedDeferred = recentWatchUrls.take(2).map { url ->
                    async {
                        runCatching {
                            val vid = extractVideoId(url)
                            val nextJson = gateway.postNext(
                                videoId = vid,
                                profile = InnerTubeClientProfile.WEB,
                                languageCode = languageCode,
                                countryCode = countryCode
                            )
                            InnerTubeParser.parseNext(nextJson).relatedVideos
                        }.getOrDefault(emptyList())
                    }
                }

                val subUploadsDeferred = async {
                    if (subscriptions.isEmpty()) emptyList()
                    else fetchSubscriptionsFeed(subscriptions.take(6)).getOrDefault(emptyList())
                }

                val browseHome = browseHomeDeferred.await()
                val related = historyRelatedDeferred.awaitAll().flatten()
                val subVideos = subUploadsDeferred.await()

                val discovery = if (browseHome.size < 8) {
                    val discoveryTopics = listOf(
                        "documentary science explained",
                        "live music performance full",
                        "technology engineering deep dive"
                    )
                    discoveryTopics.map { topic ->
                        async {
                            runCatching {
                                val searchRoot = gateway.postSearch(
                                    query = topic,
                                    params = buildSearchParams(SearchContentFilter.VIDEOS, SearchSortOption.RELEVANCE),
                                    languageCode = languageCode,
                                    countryCode = countryCode
                                )
                                InnerTubeParser.parseSearch(searchRoot).items
                                    .filterIsInstance<SearchResultItem.Video>()
                                    .map { it.item }
                                    .take(8)
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll()
                } else {
                    emptyList()
                }

                val interleaved = buildList {
                    val maxLen = maxOf(
                        browseHome.size,
                        related.size,
                        subVideos.size,
                        discovery.maxOfOrNull { it.size } ?: 0
                    )
                    for (i in 0 until maxLen) {
                        if (i < subVideos.size) add(subVideos[i])
                        if (i < related.size) add(related[i])
                        if (i < browseHome.size) add(browseHome[i])
                        discovery.forEach { bucket ->
                            if (i < bucket.size) add(bucket[i])
                        }
                    }
                }
                interleaved
                    .filter { !it.isShorts && !it.url.contains("/shorts/") }
                    .distinctBy { it.videoId }
            }

            feedCache[cacheKey] = CachedFeed(results, System.currentTimeMillis())
            results
        }
    }

    suspend fun fetchCategoryFeed(categoryQuery: String, forceRefresh: Boolean = false): Result<List<VideoItem>> =
        withContext(Dispatchers.IO) {
            runCatchingLogged("Category:$categoryQuery") {
                val cacheKey = "cat_${categoryQuery}_${languageCode}_$countryCode"
                val cached = feedCache[cacheKey]
                if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.fetchedAt < 10 * 60_000L) {
                    return@runCatchingLogged cached.items
                }
                val root = gateway.postSearch(
                    query = categoryQuery,
                    params = buildSearchParams(SearchContentFilter.VIDEOS, SearchSortOption.RELEVANCE),
                    languageCode = languageCode,
                    countryCode = countryCode
                )
                val videos = InnerTubeParser.parseSearch(root).items
                    .filterIsInstance<SearchResultItem.Video>()
                    .map { it.item }
                    .filter { !it.isShorts && !it.url.contains("/shorts/") }
                feedCache[cacheKey] = CachedFeed(videos, System.currentTimeMillis())
                videos
            }
        }

    suspend fun fetchSubscriptionsFeed(
        subscriptions: List<SubscriptionEntity>
    ): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        if (subscriptions.isEmpty()) return@withContext Result.success(emptyList())
        runCatchingLogged("SubscriptionsFeed") {
            coroutineScope {
                subscriptions.take(25).map { sub ->
                    async {
                        runCatching {
                            val browseId = resolveChannelBrowseId(sub.channelId.ifBlank { sub.channelUrl })
                                ?: return@runCatching emptyList()
                            val root = gateway.postBrowse(
                                browseId = browseId,
                                params = CHANNEL_VIDEOS_TAB_PARAMS,
                                profile = InnerTubeClientProfile.WEB,
                                languageCode = languageCode,
                                countryCode = countryCode
                            )
                            InnerTubeParser.parseVideoItemsFromBrowse(root)
                                .take(10)
                                .map { item ->
                                    item.copy(
                                        channelName = item.channelName.ifBlank { sub.channelName },
                                        channelId = item.channelId.ifBlank { browseId },
                                        channelUrl = item.channelUrl.ifBlank { sub.channelUrl },
                                        channelAvatarUrl = sub.avatarUrl.ifBlank { item.channelAvatarUrl }
                                    )
                                }
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }
        }
    }

    suspend fun getSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        runCatching {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl=$languageCode&gl=$countryCode&q=$encoded"
            val body = gateway.getText(url)
            InnerTubeParser.parseSuggestions(body)
        }.getOrDefault(emptyList())
    }

    suspend fun search(
        query: String,
        filter: SearchContentFilter,
        sort: SearchSortOption,
        page: String? = null
    ): Result<PagedResult<SearchResultItem>> = withContext(Dispatchers.IO) {
        runCatchingLogged("Search:$query") {
            val root = gateway.postSearch(
                query = query,
                params = if (page == null) buildSearchParams(filter, sort) else null,
                continuation = page,
                languageCode = languageCode,
                countryCode = countryCode
            )
            InnerTubeParser.parseSearch(root)
        }
    }

    suspend fun extractStreamDetails(
        videoUrlOrId: String,
        forceRefresh: Boolean = false,
        fetchSponsorBlock: Boolean = true,
        fetchDeArrow: Boolean = false
    ): Result<StreamDetails> = withContext(Dispatchers.IO) {
        val videoId = extractVideoId(videoUrlOrId)
        val watchUrl = normalizeVideoUrl(videoId)
        runCatchingLogged("ExtractStream:$videoId") {
            val cached = streamCache[videoId]
            if (!forceRefresh && cached != null && !cached.isExpired()) {
                return@runCatchingLogged cached
            }

            coroutineScope {
                val nextDeferred = async {
                    runCatching {
                        val nextJson = gateway.postNext(
                            videoId = videoId,
                            profile = InnerTubeClientProfile.WEB,
                            languageCode = languageCode,
                            countryCode = countryCode
                        )
                        InnerTubeParser.parseNext(nextJson)
                    }.getOrNull()
                }
                val sbDeferred = async {
                    if (fetchSponsorBlock) runCatching { sponsorBlockClient.fetchSkipSegments(videoId) }.getOrDefault(emptyList())
                    else emptyList()
                }
                val daDeferred = async {
                    if (fetchDeArrow) runCatching { sponsorBlockClient.fetchDeArrowTitle(videoId) }.getOrNull()
                    else null
                }

                // Multi-client SmartTube fallback cascade
                val clientPriority = listOf(
                    InnerTubeClientProfile.ANDROID_VR,
                    InnerTubeClientProfile.IOS,
                    InnerTubeClientProfile.TVHTML5_SIMPLY,
                    InnerTubeClientProfile.ANDROID
                )

                var baseDetails: StreamDetails? = null
                var lastFailureReason = "Could not extract playable streams"

                for (profile in clientPriority) {
                    val parsed = runCatching {
                        val playerJson = gateway.postPlayer(
                            videoId = videoId,
                            profile = profile,
                            languageCode = languageCode,
                            countryCode = countryCode
                        )
                        InnerTubeParser.parsePlayer(playerJson, videoId)
                    }.getOrNull()

                    if (parsed != null) {
                        val details = parsed.details
                        if (details != null && hasAnyPlayableStream(details)) {
                            baseDetails = details
                            break
                        }
                        if (parsed.playabilityReason.isNotBlank()) {
                            lastFailureReason = parsed.playabilityReason
                        }
                    }
                }

                val extracted = baseDetails ?: error(lastFailureReason)
                val nextInfo = nextDeferred.await()
                val sponsorSegments = sbDeferred.await()
                val deArrowTitle = daDeferred.await()

                nextInfo?.commentsContinuation?.let { token ->
                    commentsTokenCache[videoId] = token
                }

                val merged = extracted.copy(
                    url = watchUrl,
                    channelAvatarUrl = nextInfo?.channelAvatarUrl?.takeIf { it.isNotBlank() }
                        ?: extracted.channelAvatarUrl,
                    subscriberCount = nextInfo?.subscriberCount?.takeIf { it >= 0L }
                        ?: extracted.subscriberCount,
                    likeCount = nextInfo?.likeCount?.takeIf { it >= 0L }
                        ?: extracted.likeCount,
                    uploadDateText = extracted.uploadDateText.ifBlank {
                        nextInfo?.uploadDateText.orEmpty()
                    },
                    chapters = nextInfo?.chapters.orEmpty(),
                    relatedVideos = nextInfo?.relatedVideos.orEmpty(),
                    sponsorSegments = sponsorSegments,
                    deArrowTitle = deArrowTitle
                )

                // Synthesize real static DASH MPD from initRange/indexRange if YouTube omitted dashManifestUrl
                val effectiveDashUrl = merged.dashManifestUrl
                    ?: DashManifestBuilder.buildDataUri(merged)

                val finalDetails = merged.copy(dashManifestUrl = effectiveDashUrl)
                streamCache[finalDetails.videoId] = finalDetails
                finalDetails
            }
        }
    }

    suspend fun fetchChannelDetails(channelUrl: String): Result<ChannelPageData> =
        withContext(Dispatchers.IO) {
            runCatchingLogged("Channel:$channelUrl") {
                val browseId = resolveChannelBrowseId(channelUrl)
                    ?: error("Could not resolve channel ID for $channelUrl")
                val root = gateway.postBrowse(
                    browseId = browseId,
                    profile = InnerTubeClientProfile.WEB,
                    languageCode = languageCode,
                    countryCode = countryCode
                )
                InnerTubeParser.parseChannelSummaryAndTabs(root, channelUrl)
            }
        }

    suspend fun fetchChannelTabItems(
        tab: ChannelTabDescriptor,
        page: String? = null
    ): Result<PagedResult<SearchResultItem>> = withContext(Dispatchers.IO) {
        runCatchingLogged("ChannelTab:${tab.browseId}:${tab.title}") {
            if (page == null && tab.initialItems.isNotEmpty()) {
                return@runCatchingLogged PagedResult(
                    items = tab.initialItems,
                    nextPage = tab.continuation,
                    handlerUrl = tab.browseId
                )
            }
            val root = if (page != null) {
                gateway.postBrowse(
                    continuation = page,
                    profile = InnerTubeClientProfile.WEB,
                    languageCode = languageCode,
                    countryCode = countryCode
                )
            } else {
                gateway.postBrowse(
                    browseId = tab.browseId,
                    params = tab.params,
                    profile = InnerTubeClientProfile.WEB,
                    languageCode = languageCode,
                    countryCode = countryCode
                )
            }
            val parsed = InnerTubeParser.parseSearch(root)
            parsed.copy(handlerUrl = tab.browseId)
        }
    }

    suspend fun fetchPlaylistDetails(
        playlistUrl: String,
        page: String? = null
    ): Result<PlaylistPageData> = withContext(Dispatchers.IO) {
        runCatchingLogged("Playlist:$playlistUrl") {
            val root = if (page != null) {
                gateway.postBrowse(
                    continuation = page,
                    profile = InnerTubeClientProfile.WEB,
                    languageCode = languageCode,
                    countryCode = countryCode
                )
            } else {
                val listId = extractPlaylistId(playlistUrl)
                val browseId = if (listId.startsWith("VL")) listId else "VL$listId"
                gateway.postBrowse(
                    browseId = browseId,
                    profile = InnerTubeClientProfile.WEB,
                    languageCode = languageCode,
                    countryCode = countryCode
                )
            }
            InnerTubeParser.parsePlaylist(root, playlistUrl)
        }
    }

    suspend fun fetchComments(
        videoUrl: String,
        page: String? = null
    ): Result<PagedResult<CommentItem>> = withContext(Dispatchers.IO) {
        runCatchingLogged("Comments:$videoUrl") {
            val videoId = extractVideoId(videoUrl)
            val token = page ?: commentsTokenCache[videoId] ?: run {
                val nextJson = gateway.postNext(
                    videoId = videoId,
                    profile = InnerTubeClientProfile.WEB,
                    languageCode = languageCode,
                    countryCode = countryCode
                )
                InnerTubeParser.parseNext(nextJson).commentsContinuation?.also {
                    commentsTokenCache[videoId] = it
                }
            }
            if (token.isNullOrBlank()) {
                return@runCatchingLogged PagedResult(emptyList(), null, normalizeVideoUrl(videoId))
            }
            val commentsJson = gateway.postNext(
                continuation = token,
                profile = InnerTubeClientProfile.WEB,
                languageCode = languageCode,
                countryCode = countryCode
            )
            val parsed = InnerTubeParser.parseComments(commentsJson)
            parsed.copy(handlerUrl = normalizeVideoUrl(videoId))
        }
    }

    private fun resolveChannelBrowseId(channelUrlOrId: String): String? {
        val trimmed = channelUrlOrId.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("UC") && !trimmed.contains('/')) return trimmed
        if (trimmed.contains("/channel/")) {
            val id = trimmed.substringAfter("/channel/").substringBefore('/').substringBefore('?')
            if (id.startsWith("UC")) return id
        }
        val normalizedUrl = if (trimmed.startsWith("http")) trimmed else "https://www.youtube.com/$trimmed"
        return gateway.resolveBrowseIdFromUrl(normalizedUrl, languageCode, countryCode)
    }

    private fun extractPlaylistId(urlOrId: String): String {
        if (!urlOrId.startsWith("http")) return urlOrId
        return runCatching {
            Uri.parse(urlOrId).getQueryParameter("list")
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: urlOrId
    }

    private fun hasAnyPlayableStream(details: StreamDetails): Boolean {
        return details.muxedStreams.isNotEmpty() ||
            (details.videoOnlyStreams.isNotEmpty() && details.audioStreams.isNotEmpty()) ||
            !details.hlsManifestUrl.isNullOrBlank() ||
            !details.dashManifestUrl.isNullOrBlank()
    }

    private fun buildSearchParams(filter: SearchContentFilter, sort: SearchSortOption): String? {
        return when (filter) {
            SearchContentFilter.ALL -> when (sort) {
                SearchSortOption.RELEVANCE -> null
                SearchSortOption.UPLOAD_DATE -> "CAI="
                SearchSortOption.VIEW_COUNT -> "CAM="
            }
            SearchContentFilter.VIDEOS -> when (sort) {
                SearchSortOption.RELEVANCE -> "EgIQAQ=="
                SearchSortOption.UPLOAD_DATE -> "CAISAhAB"
                SearchSortOption.VIEW_COUNT -> "CAMSAhAB"
            }
            SearchContentFilter.CHANNELS -> "EgIQAg=="
            SearchContentFilter.PLAYLISTS -> "EgIQAw=="
        }
    }

    private suspend fun <T> runCatchingLogged(tag: String, block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (t: Throwable) {
            runCatching {
                errorLogDao.insert(
                    ErrorLogEntity(
                        tag = tag,
                        message = t.message ?: t.javaClass.simpleName,
                        details = t.stackTraceToString().take(2000)
                    )
                )
                errorLogDao.trimOld()
            }
            Result.failure(t)
        }
    }

    companion object {
        private const val CHANNEL_VIDEOS_TAB_PARAMS = "EgZ2aWRlb3PyBgQKAjoA"

        fun normalizeVideoUrl(urlOrId: String): String {
            return if (urlOrId.startsWith("http")) {
                urlOrId
            } else {
                "https://www.youtube.com/watch?v=$urlOrId"
            }
        }

        fun extractVideoId(urlOrId: String): String {
            if (!urlOrId.startsWith("http")) return urlOrId
            val uri = runCatching { Uri.parse(urlOrId) }.getOrNull() ?: return urlOrId
            uri.getQueryParameter("v")?.let { return it }
            if (uri.host?.contains("youtu.be", ignoreCase = true) == true) {
                uri.pathSegments.firstOrNull()?.let { return it }
            }
            val segments = uri.pathSegments
            val shortsIdx = segments.indexOf("shorts")
            if (shortsIdx >= 0 && shortsIdx + 1 < segments.size) {
                return segments[shortsIdx + 1]
            }
            return segments.lastOrNull() ?: urlOrId
        }

        fun extractChannelId(channelUrl: String?): String {
            if (channelUrl.isNullOrBlank()) return ""
            return runCatching {
                Uri.parse(channelUrl).pathSegments.lastOrNull().orEmpty()
            }.getOrDefault(channelUrl)
        }
    }
}
