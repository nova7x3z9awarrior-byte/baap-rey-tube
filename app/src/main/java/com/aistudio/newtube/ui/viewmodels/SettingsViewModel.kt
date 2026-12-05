package com.aistudio.newtube.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.newtube.data.local.ErrorLogEntity
import com.aistudio.newtube.di.AppContainer
import com.aistudio.newtube.domain.model.AppSettings
import com.aistudio.newtube.domain.model.PreferredDecoder
import com.aistudio.newtube.domain.model.StartupPage
import com.aistudio.newtube.domain.model.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<AppSettings> = container.settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val errorLogs: StateFlow<List<ErrorLogEntity>> = container.database.errorLogDao()
        .observeLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val transportDiagnostics = container.mediaTransportManager.diagnostics
    val bandwidthSnapshot = container.bandwidthMonitor.snapshot

    private val _cacheBytes = MutableStateFlow(0L)
    val cacheBytes: StateFlow<Long> = _cacheBytes.asStateFlow()

    private val _mediaCacheBytes = MutableStateFlow(0L)
    val mediaCacheBytes: StateFlow<Long> = _mediaCacheBytes.asStateFlow()

    private val _downloadsBytes = MutableStateFlow(0L)
    val downloadsBytes: StateFlow<Long> = _downloadsBytes.asStateFlow()

    init {
        refreshStorageInfo()
    }

    fun refreshStorageInfo() {
        viewModelScope.launch(Dispatchers.IO) {
            val totalCache = container.getTotalCacheSizeBytes()
            val mediaBytes = container.getMediaCacheSizeBytes()
            val dlBytes = container.downloadRepository.getUsedStorageBytes()
            _cacheBytes.value = totalCache
            _mediaCacheBytes.value = mediaBytes
            _downloadsBytes.value = dlBytes
        }
    }

    fun resetTransportHealth() {
        container.mediaTransportManager.resetHealth()
    }

    fun getDownloadPath(): String = container.downloadRepository.getPublicStorageSummary()

    fun setThemeMode(mode: ThemeMode) = launchIO { container.settingsDataStore.setThemeMode(mode) }
    fun setLanguageAndCountry(lang: String, country: String) = launchIO {
        container.settingsDataStore.setLanguageAndCountry(lang, country)
        container.youTubeRepository.clearMemoryCaches()
    }
    fun setDefaultQualityHeight(height: Int) = launchIO { container.settingsDataStore.setDefaultQualityHeight(height) }
    fun setDefaultPlaybackSpeed(speed: Float) = launchIO { container.settingsDataStore.setDefaultPlaybackSpeed(speed) }
    fun setStartupPage(page: StartupPage) = launchIO { container.settingsDataStore.setStartupPage(page) }
    fun setPreferredDecoder(decoder: PreferredDecoder) = launchIO { container.settingsDataStore.setPreferredDecoder(decoder) }
    fun setAudioOnlyBackground(enabled: Boolean) = launchIO { container.settingsDataStore.setAudioOnlyBackground(enabled) }
    fun setAutoPlayNext(enabled: Boolean) = launchIO { container.settingsDataStore.setAutoPlayNext(enabled) }
    fun setGestureControls(enabled: Boolean) = launchIO { container.settingsDataStore.setGestureControlsEnabled(enabled) }
    fun setSponsorBlock(enabled: Boolean) = launchIO { container.settingsDataStore.setSponsorBlockEnabled(enabled) }
    fun setDeArrow(enabled: Boolean) = launchIO { container.settingsDataStore.setDeArrowEnabled(enabled) }
    fun setDefaultDownloadQuality(height: Int) = launchIO { container.settingsDataStore.setDefaultDownloadQualityHeight(height) }
    fun setWifiOnlyDownloads(enabled: Boolean) = launchIO { container.settingsDataStore.setWifiOnlyDownloads(enabled) }
    fun setConcurrentDownloadLimit(limit: Int) = launchIO { container.settingsDataStore.setConcurrentDownloadLimit(limit) }
    fun setSaveWatchHistory(enabled: Boolean) = launchIO { container.settingsDataStore.setSaveWatchHistory(enabled) }
    fun setSaveSearchHistory(enabled: Boolean) = launchIO { container.settingsDataStore.setSaveSearchHistory(enabled) }
    fun setResumePlayback(enabled: Boolean) = launchIO { container.settingsDataStore.setResumePlayback(enabled) }
    fun setNetworkTimeout(seconds: Int) = launchIO { container.settingsDataStore.setNetworkTimeoutSeconds(seconds) }
    fun setSubtitleTextSizeSp(sizeSp: Float) = launchIO { container.settingsDataStore.setSubtitleTextSizeSp(sizeSp) }
    fun setSubtitleBackgroundEnabled(enabled: Boolean) = launchIO { container.settingsDataStore.setSubtitleBackgroundEnabled(enabled) }
    fun setSubtitleCaptionStyle(style: String) = launchIO { container.settingsDataStore.setSubtitleCaptionStyle(style) }

    fun clearWatchAndSearchHistory() = launchIO {
        container.database.watchHistoryDao().clearAll()
        container.database.searchHistoryDao().clearAll()
    }

    fun clearCaches() {
        viewModelScope.launch(Dispatchers.IO) {
            container.clearAllMediaAndHttpCaches()
            refreshStorageInfo()
        }
    }

    fun clearErrorLogs() = launchIO {
        container.database.errorLogDao().clearAll()
    }

    fun resetSettings() = launchIO {
        container.settingsDataStore.resetAll()
    }

    private fun launchIO(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) { block() }
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(container) as T
        }
    }
}
