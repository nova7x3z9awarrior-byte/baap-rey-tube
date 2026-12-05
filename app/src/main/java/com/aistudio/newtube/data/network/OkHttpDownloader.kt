package com.aistudio.newtube.data.network

import android.content.Context
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttp client provider and 50 MB HTTP response cache shared across
 * InnerTube extraction, MediaTransportManager, SponsorBlock/DeArrow, auth, and Coil.
 */
class OkHttpDownloader(context: Context) {

    private val cacheDir = File(context.cacheDir, "http_cache")
    private val cache = Cache(cacheDir, 50L * 1024L * 1024L) // 50 MB HTTP cache

    @Volatile
    var timeoutSeconds: Int = 30
        private set

    @Volatile
    var okHttpClient: OkHttpClient = buildClient(30)
        private set

    private fun buildClient(timeoutSec: Int): OkHttpClient {
        return OkHttpClient.Builder()
            .cache(cache)
            .connectTimeout(timeoutSec.toLong(), TimeUnit.SECONDS)
            .readTimeout(timeoutSec.toLong(), TimeUnit.SECONDS)
            .writeTimeout(timeoutSec.toLong(), TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun updateTimeout(seconds: Int) {
        val clamped = seconds.coerceIn(10, 60)
        if (clamped != timeoutSeconds) {
            timeoutSeconds = clamped
            okHttpClient = okHttpClient.newBuilder()
                .connectTimeout(clamped.toLong(), TimeUnit.SECONDS)
                .readTimeout(clamped.toLong(), TimeUnit.SECONDS)
                .writeTimeout(clamped.toLong(), TimeUnit.SECONDS)
                .build()
        }
    }

    fun clearHttpCache() {
        runCatching { cache.evictAll() }
    }

    fun getCacheSizeBytes(): Long {
        return runCatching { cache.size() }.getOrDefault(0L)
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
    }
}
