package com.aistudio.newtube.data.local

import android.content.Context
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class CachedFeedSnapshot(
    val categoryKey: String,
    val updatedAtMs: Long,
    val videos: List<VideoItem>
)

@Serializable
private data class FeedCacheEnvelope(
    val feeds: Map<String, CachedFeedSnapshot> = emptyMap()
)

/**
 * Persists cached Home/Subs/Music/Live video feeds atomically in app filesDir so cold starts
 * render meaningful content immediately while background refresh validates fresh streams.
 */
class FeedCacheStore(context: Context) {

    private val cacheFile = File(context.applicationContext.filesDir, "feed_cache.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()

    suspend fun getFeed(categoryKey: String): CachedFeedSnapshot? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            readEnvelopeLocked().feeds[categoryKey]
        }
    }

    suspend fun saveFeed(
        categoryKey: String,
        videos: List<VideoItem>,
        updatedAtMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (videos.isEmpty()) return@withContext
        synchronized(lock) {
            val current = readEnvelopeLocked()
            val updatedFeeds = current.feeds.toMutableMap().apply {
                put(
                    categoryKey,
                    CachedFeedSnapshot(
                        categoryKey = categoryKey,
                        updatedAtMs = updatedAtMs,
                        videos = videos.take(40)
                    )
                )
            }
            writeEnvelopeLocked(FeedCacheEnvelope(updatedFeeds))
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            runCatching { cacheFile.delete() }
        }
    }

    private fun readEnvelopeLocked(): FeedCacheEnvelope {
        if (!cacheFile.exists()) return FeedCacheEnvelope()
        return runCatching {
            val text = cacheFile.readText()
            if (text.isBlank()) FeedCacheEnvelope()
            else json.decodeFromString(FeedCacheEnvelope.serializer(), text)
        }.getOrDefault(FeedCacheEnvelope())
    }

    private fun writeEnvelopeLocked(envelope: FeedCacheEnvelope) {
        runCatching {
            val tempFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tempFile.writeText(json.encodeToString(FeedCacheEnvelope.serializer(), envelope))
            if (!tempFile.renameTo(cacheFile)) {
                tempFile.copyTo(cacheFile, overwrite = true)
                tempFile.delete()
            }
        }
    }
}
