package com.aistudio.newtube.data.cache

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Singleton Media3 disk cache manager backed by SimpleCache (200 MB LRU) with normalized
 * YouTube cache keys so rotating CDN query signatures reuse previously buffered chunks.
 */
@OptIn(UnstableApi::class)
class MediaCacheManager(context: Context) {

    private val appContext = context.applicationContext
    private val cacheDirectory = File(appContext.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
    private val databaseProvider = StandaloneDatabaseProvider(appContext)
    private val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)

    @Volatile
    private var released = false

    val cache: SimpleCache = SimpleCache(cacheDirectory, evictor, databaseProvider)

    val cacheKeyFactory: CacheKeyFactory = CacheKeyFactory { dataSpec: DataSpec ->
        buildStableCacheKey(dataSpec)
    }

    fun createPlaybackCacheDataSourceFactory(
        upstreamFactory: DataSource.Factory
    ): CacheDataSource.Factory {
        val cacheSinkFactory = CacheDataSink.Factory()
            .setCache(cache)
            .setFragmentSize(CACHE_FRAGMENT_BYTES)

        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheWriteDataSinkFactory(cacheSinkFactory)
            .setCacheKeyFactory(cacheKeyFactory)
            .setFlags(
                CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR or
                    CacheDataSource.FLAG_IGNORE_CACHE_FOR_UNSET_LENGTH_REQUESTS
            )
    }

    fun createPreloadCacheDataSourceFactory(
        upstreamFactory: DataSource.Factory
    ): CacheDataSource.Factory {
        val cacheSinkFactory = CacheDataSink.Factory()
            .setCache(cache)
            .setFragmentSize(CACHE_FRAGMENT_BYTES)

        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheWriteDataSinkFactory(cacheSinkFactory)
            .setCacheKeyFactory(cacheKeyFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun getCacheSizeBytes(): Long {
        if (released) return 0L
        return runCatching { cache.cacheSpace }.getOrDefault(0L)
    }

    fun clearCache() {
        if (released) return
        runCatching {
            cache.keys.toList().forEach { key ->
                runCatching { cache.removeResource(key) }
            }
        }
    }

    fun trimOldestToTarget(targetMaxBytes: Long = MAX_CACHE_BYTES / 2L) {
        if (released) return
        runCatching {
            val current = cache.cacheSpace
            if (current <= targetMaxBytes) return
            val keys = cache.keys.toList()
            for (key in keys) {
                if (cache.cacheSpace <= targetMaxBytes) break
                runCatching { cache.removeResource(key) }
            }
        }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { cache.release() }
    }

    companion object {
        private const val CACHE_DIR_NAME = "media_simple_cache"
        const val MAX_CACHE_BYTES = 200L * 1024L * 1024L
        private const val CACHE_FRAGMENT_BYTES = 2L * 1024L * 1024L

        /**
         * Derives a stable cache key for Media3 spans so changing YouTube `sig`, `expire`, `ip`,
         * or `sparams` query parameters do not invalidate cached media segments.
         */
        fun buildStableCacheKey(dataSpec: DataSpec): String {
            dataSpec.key?.takeIf { it.isNotBlank() }?.let { return it }
            return buildStableCacheKey(dataSpec.uri)
        }

        fun buildStableCacheKey(uri: Uri): String {
            val host = uri.host.orEmpty().lowercase()
            val path = uri.path.orEmpty()
            val isYouTubeMedia = host.contains("googlevideo.com") || path.contains("videoplayback")
            if (!isYouTubeMedia) {
                return uri.toString()
            }

            val id = uri.getQueryParameter("id")
                ?: uri.getQueryParameter("ei")
                ?: uri.getQueryParameter("lmt")
                ?: host
            val itag = uri.getQueryParameter("itag") ?: "unk"
            val sq = uri.getQueryParameter("sq")
            val clen = uri.getQueryParameter("clen")
            val mime = uri.getQueryParameter("mime")?.substringBefore(';')?.replace('/', '_')

            return buildString {
                append("yt::")
                append(id)
                append("::itag=")
                append(itag)
                if (!mime.isNullOrBlank()) {
                    append("::")
                    append(mime)
                }
                if (!clen.isNullOrBlank()) {
                    append("::clen=")
                    append(clen)
                }
                if (!sq.isNullOrBlank()) {
                    append("::sq=")
                    append(sq)
                }
            }
        }
    }
}
