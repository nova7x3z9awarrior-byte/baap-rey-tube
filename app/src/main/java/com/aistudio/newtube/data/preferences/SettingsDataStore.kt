package com.aistudio.newtube.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aistudio.newtube.domain.model.AppSettings
import com.aistudio.newtube.domain.model.PreferredDecoder
import com.aistudio.newtube.domain.model.StartupPage
import com.aistudio.newtube.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "newtube_settings")

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val COUNTRY_CODE = stringPreferencesKey("country_code")
        val DEFAULT_QUALITY_HEIGHT = intPreferencesKey("default_quality_height")
        val DEFAULT_PLAYBACK_SPEED = floatPreferencesKey("default_playback_speed")
        val STARTUP_PAGE = stringPreferencesKey("startup_page")
        val PREFERRED_DECODER = stringPreferencesKey("preferred_decoder")
        val AUDIO_ONLY_BACKGROUND = booleanPreferencesKey("audio_only_background")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val GESTURE_CONTROLS = booleanPreferencesKey("gesture_controls")
        val SPONSORBLOCK_ENABLED = booleanPreferencesKey("sponsorblock_enabled")
        val DEARROW_ENABLED = booleanPreferencesKey("dearrow_enabled")
        val DEFAULT_DOWNLOAD_QUALITY = intPreferencesKey("default_download_quality")
        val DOWNLOAD_REMEMBER_UNTIL_MS = longPreferencesKey("download_remember_until_ms")
        val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
        val CONCURRENT_DOWNLOAD_LIMIT = intPreferencesKey("concurrent_download_limit")
        val SAVE_WATCH_HISTORY = booleanPreferencesKey("save_watch_history")
        val SAVE_SEARCH_HISTORY = booleanPreferencesKey("save_search_history")
        val RESUME_PLAYBACK = booleanPreferencesKey("resume_playback")
        val NETWORK_TIMEOUT_SECONDS = intPreferencesKey("network_timeout_seconds")
        val SUBTITLE_TEXT_SIZE_SP = floatPreferencesKey("subtitle_text_size_sp")
        val SUBTITLE_BACKGROUND_ENABLED = booleanPreferencesKey("subtitle_background_enabled")
        val SUBTITLE_CAPTION_STYLE = stringPreferencesKey("subtitle_caption_style")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            languageCode = prefs[Keys.LANGUAGE_CODE] ?: "en",
            countryCode = prefs[Keys.COUNTRY_CODE] ?: "US",
            defaultQualityHeight = prefs[Keys.DEFAULT_QUALITY_HEIGHT] ?: 720,
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_PLAYBACK_SPEED] ?: 1.0f,
            startupPage = prefs[Keys.STARTUP_PAGE]?.let { runCatching { StartupPage.valueOf(it) }.getOrNull() } ?: StartupPage.HOME,
            preferredDecoder = prefs[Keys.PREFERRED_DECODER]?.let { runCatching { PreferredDecoder.valueOf(it) }.getOrNull() } ?: PreferredDecoder.AUTO,
            audioOnlyBackground = prefs[Keys.AUDIO_ONLY_BACKGROUND] ?: true,
            autoPlayNext = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            gestureControlsEnabled = prefs[Keys.GESTURE_CONTROLS] ?: true,
            sponsorBlockEnabled = prefs[Keys.SPONSORBLOCK_ENABLED] ?: true,
            deArrowEnabled = prefs[Keys.DEARROW_ENABLED] ?: false,
            defaultDownloadQualityHeight = prefs[Keys.DEFAULT_DOWNLOAD_QUALITY] ?: 720,
            downloadRememberSettingsUntilMs = prefs[Keys.DOWNLOAD_REMEMBER_UNTIL_MS] ?: 0L,
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY_DOWNLOADS] ?: false,
            concurrentDownloadLimit = prefs[Keys.CONCURRENT_DOWNLOAD_LIMIT] ?: 2,
            saveWatchHistory = prefs[Keys.SAVE_WATCH_HISTORY] ?: true,
            saveSearchHistory = prefs[Keys.SAVE_SEARCH_HISTORY] ?: true,
            resumePlayback = prefs[Keys.RESUME_PLAYBACK] ?: true,
            networkTimeoutSeconds = prefs[Keys.NETWORK_TIMEOUT_SECONDS] ?: 30,
            subtitleTextSizeSp = prefs[Keys.SUBTITLE_TEXT_SIZE_SP] ?: 18f,
            subtitleBackgroundEnabled = prefs[Keys.SUBTITLE_BACKGROUND_ENABLED] ?: true,
            subtitleCaptionStyle = prefs[Keys.SUBTITLE_CAPTION_STYLE] ?: "Classic"
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) = update { it[Keys.THEME_MODE] = mode.name }
    suspend fun setLanguageAndCountry(languageCode: String, countryCode: String) = update {
        it[Keys.LANGUAGE_CODE] = languageCode
        it[Keys.COUNTRY_CODE] = countryCode
    }
    suspend fun setDefaultQualityHeight(height: Int) = update { it[Keys.DEFAULT_QUALITY_HEIGHT] = height }
    suspend fun setDefaultPlaybackSpeed(speed: Float) = update { it[Keys.DEFAULT_PLAYBACK_SPEED] = speed }
    suspend fun setStartupPage(page: StartupPage) = update { it[Keys.STARTUP_PAGE] = page.name }
    suspend fun setPreferredDecoder(decoder: PreferredDecoder) = update { it[Keys.PREFERRED_DECODER] = decoder.name }
    suspend fun setAudioOnlyBackground(enabled: Boolean) = update { it[Keys.AUDIO_ONLY_BACKGROUND] = enabled }
    suspend fun setAutoPlayNext(enabled: Boolean) = update { it[Keys.AUTO_PLAY_NEXT] = enabled }
    suspend fun setGestureControlsEnabled(enabled: Boolean) = update { it[Keys.GESTURE_CONTROLS] = enabled }
    suspend fun setSponsorBlockEnabled(enabled: Boolean) = update { it[Keys.SPONSORBLOCK_ENABLED] = enabled }
    suspend fun setDeArrowEnabled(enabled: Boolean) = update { it[Keys.DEARROW_ENABLED] = enabled }
    suspend fun setDefaultDownloadQualityHeight(height: Int) = update { it[Keys.DEFAULT_DOWNLOAD_QUALITY] = height }
    suspend fun setDownloadRememberSettingsFor30Days(
        remember: Boolean,
        qualityHeight: Int,
        nowMs: Long = System.currentTimeMillis()
    ) = update {
        it[Keys.DEFAULT_DOWNLOAD_QUALITY] = qualityHeight
        it[Keys.DOWNLOAD_REMEMBER_UNTIL_MS] = if (remember) nowMs + THIRTY_DAYS_MS else 0L
    }
    suspend fun setWifiOnlyDownloads(enabled: Boolean) = update { it[Keys.WIFI_ONLY_DOWNLOADS] = enabled }
    suspend fun setConcurrentDownloadLimit(limit: Int) = update { it[Keys.CONCURRENT_DOWNLOAD_LIMIT] = limit.coerceIn(1, 3) }
    suspend fun setSaveWatchHistory(enabled: Boolean) = update { it[Keys.SAVE_WATCH_HISTORY] = enabled }
    suspend fun setSaveSearchHistory(enabled: Boolean) = update { it[Keys.SAVE_SEARCH_HISTORY] = enabled }
    suspend fun setResumePlayback(enabled: Boolean) = update { it[Keys.RESUME_PLAYBACK] = enabled }
    suspend fun setNetworkTimeoutSeconds(seconds: Int) = update { it[Keys.NETWORK_TIMEOUT_SECONDS] = seconds.coerceIn(10, 60) }
    suspend fun setSubtitleTextSizeSp(sizeSp: Float) = update { it[Keys.SUBTITLE_TEXT_SIZE_SP] = sizeSp.coerceIn(12f, 28f) }
    suspend fun setSubtitleBackgroundEnabled(enabled: Boolean) = update { it[Keys.SUBTITLE_BACKGROUND_ENABLED] = enabled }
    suspend fun setSubtitleCaptionStyle(style: String) = update { it[Keys.SUBTITLE_CAPTION_STYLE] = style }

    suspend fun resetAll() {
        context.dataStore.edit { it.clear() }
    }

    private suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }

    companion object {
        const val THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
