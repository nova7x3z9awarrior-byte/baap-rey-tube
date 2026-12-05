package com.aistudio.newtube.di

import android.content.ComponentCallbacks2
import android.content.Context
import com.aistudio.newtube.auth.AccountSessionStore
import com.aistudio.newtube.auth.InnerTubeClient
import com.aistudio.newtube.auth.SignInService
import com.aistudio.newtube.auth.YouTubeAccountManager
import com.aistudio.newtube.data.cache.MediaCacheManager
import com.aistudio.newtube.data.extractor.YouTubeRepository
import com.aistudio.newtube.data.local.FeedCacheStore
import com.aistudio.newtube.data.local.NewTubeDatabase
import com.aistudio.newtube.data.network.BandwidthMonitor
import com.aistudio.newtube.data.network.MediaTransportManager
import com.aistudio.newtube.data.network.OkHttpDownloader
import com.aistudio.newtube.data.network.SponsorBlockAndDeArrowClient
import com.aistudio.newtube.data.preferences.SettingsDataStore
import com.aistudio.newtube.downloads.DownloadRepository
import com.aistudio.newtube.player.PlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settingsDataStore = SettingsDataStore(appContext)
    val database = NewTubeDatabase.build(appContext)
    val downloader = OkHttpDownloader(appContext)
    val bandwidthMonitor = BandwidthMonitor(appContext)
    val mediaTransportManager = MediaTransportManager(appContext, downloader, bandwidthMonitor)
    val mediaCacheManager = MediaCacheManager(appContext)
    val feedCacheStore = FeedCacheStore(appContext)
    val sponsorBlockClient = SponsorBlockAndDeArrowClient(downloader.okHttpClient)

    val accountSessionStore = AccountSessionStore(appContext)
    val signInService = SignInService(downloader.okHttpClient, accountSessionStore)
    val innerTubeClient = InnerTubeClient(downloader.okHttpClient)
    val accountManager = YouTubeAccountManager(
        context = appContext,
        sessionStore = accountSessionStore,
        signInService = signInService,
        innerTubeClient = innerTubeClient,
        errorLogDao = database.errorLogDao()
    )

    val youTubeRepository = YouTubeRepository(
        downloader = downloader,
        sponsorBlockClient = sponsorBlockClient,
        errorLogDao = database.errorLogDao()
    )

    val downloadRepository = DownloadRepository(
        context = appContext,
        downloadDao = database.downloadDao(),
        settingsDataStore = settingsDataStore
    )

    val playbackManager = PlaybackManager(
        context = appContext,
        repository = youTubeRepository,
        watchHistoryDao = database.watchHistoryDao(),
        downloadDao = database.downloadDao(),
        errorLogDao = database.errorLogDao(),
        settingsDataStore = settingsDataStore,
        downloader = downloader,
        mediaTransportManager = mediaTransportManager,
        mediaCacheManager = mediaCacheManager,
        bandwidthMonitor = bandwidthMonitor
    )

    init {
        initScope.launch {
            database.ensureSystemPlaylists()
            downloadRepository.recoverInterruptedDownloads()
            settingsDataStore.settings.collect { settings ->
                downloader.updateTimeout(settings.networkTimeoutSeconds)
                youTubeRepository.ensureInitialized(settings.languageCode, settings.countryCode)
            }
        }
    }

    fun getMediaCacheSizeBytes(): Long = mediaCacheManager.getCacheSizeBytes()

    fun getTotalCacheSizeBytes(): Long {
        return mediaCacheManager.getCacheSizeBytes() + mediaTransportManager.getHttpCacheSizeBytes()
    }

    fun clearAllMediaAndHttpCaches() {
        mediaCacheManager.clearCache()
        mediaTransportManager.clearHttpCaches()
        youTubeRepository.clearSessionCaches()
    }

    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            playbackManager.onTrimMemory(level)
            youTubeRepository.trimCachesOnLowMemory()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            mediaCacheManager.trimOldestToTarget(MediaCacheManager.MAX_CACHE_BYTES / 2L)
        }
    }
}
