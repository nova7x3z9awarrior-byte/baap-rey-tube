package com.aistudio.newtube.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import com.aistudio.newtube.data.cache.MediaCacheManager
import com.aistudio.newtube.data.extractor.CodecCompatibility
import com.aistudio.newtube.data.extractor.YouTubeRepository
import com.aistudio.newtube.data.network.BandwidthMonitor
import com.aistudio.newtube.data.network.MediaTransportManager
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Controlled next-video preloader that extracts upcoming metadata and warms bounded initial bytes
 * into SimpleCache using CacheWriter. Respects metered limits, quality compatibility, pause,
 * buffering/errors, and system memory pressure.
 */
@OptIn(UnstableApi::class)
class Media3NextPreloader(
    private val repository: YouTubeRepository,
    private val cacheManager: MediaCacheManager,
    private val transportManager: MediaTransportManager,
    private val bandwidthMonitor: BandwidthMonitor,
    private val scope: CoroutineScope
) {
    private var lastPreloadedVideoId: String? = null
    private var lastPreloadedTargetHeight: Int = 0
    private var preloadJob: Job? = null

    fun maybePreloadNext(
        queue: List<VideoItem>,
        currentIndex: Int,
        relatedFallback: List<VideoItem>,
        progressFraction: Float,
        isPlaybackHealthy: Boolean = true,
        targetQualityHeight: Int = 720,
        audioOnlyMode: Boolean = false
    ) {
        if (!isPlaybackHealthy || progressFraction < TRIGGER_PROGRESS_FRACTION) return

        val candidate = queue.getOrNull(currentIndex + 1) ?: relatedFallback.firstOrNull() ?: return
        if (candidate.videoId.isBlank() || candidate.isLive) return
        if (candidate.videoId == lastPreloadedVideoId && lastPreloadedTargetHeight == targetQualityHeight) {
            return
        }

        val metered = bandwidthMonitor.isMeteredNetwork()
        val bandwidthSnap = bandwidthMonitor.snapshot.value
        val byteBudget = computeByteBudget(metered, bandwidthSnap.smoothedBitsPerSec)

        lastPreloadedVideoId = candidate.videoId
        lastPreloadedTargetHeight = targetQualityHeight
        preloadJob?.cancel()
        preloadJob = scope.launch {
            try {
                val details = repository.extractStreamDetails(
                    videoUrlOrId = candidate.url.ifBlank { candidate.videoId },
                    forceRefresh = false,
                    fetchSponsorBlock = false,
                    fetchDeArrow = false
                ).getOrNull() ?: return@launch

                if (details.isLive || byteBudget <= 0L) return@launch

                preloadHeadBytes(
                    details = details,
                    targetHeight = targetQualityHeight,
                    audioOnly = audioOnlyMode,
                    totalBudgetBytes = byteBudget
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Preloading is strictly best-effort and must never surface errors to the user.
            }
        }
    }

    private suspend fun preloadHeadBytes(
        details: StreamDetails,
        targetHeight: Int,
        audioOnly: Boolean,
        totalBudgetBytes: Long
    ) = withContext(Dispatchers.IO) {
        val audioUrl = details.audioStreams.firstOrNull()?.url
        val videoUrl = if (audioOnly) {
            null
        } else {
            val candidates = (details.videoOnlyStreams + details.muxedStreams)
                .filter { CodecCompatibility.isStreamPlayable(it) }
            val atOrBelow = candidates.filter { it.height <= targetHeight }
            val pool = atOrBelow.ifEmpty { candidates }
            val bestHeight = if (atOrBelow.isNotEmpty()) pool.maxOfOrNull { it.height } else pool.minOfOrNull { it.height }
            pool.firstOrNull { it.height == bestHeight }?.url
        }

        val targets = buildList {
            if (!audioUrl.isNullOrBlank()) {
                val audioBytes = if (videoUrl == null) totalBudgetBytes else (totalBudgetBytes / 3L)
                add(audioUrl to audioBytes)
            }
            if (!videoUrl.isNullOrBlank()) {
                val videoBytes = if (audioUrl == null) totalBudgetBytes else (totalBudgetBytes - (totalBudgetBytes / 3L))
                add(videoUrl to videoBytes)
            }
        }
        if (targets.isEmpty()) return@withContext

        withTimeoutOrNull(PRELOAD_TIMEOUT_MS) {
            val preloadFactory = cacheManager.createPreloadCacheDataSourceFactory(transportManager.mediaHttpFactory)
            for ((streamUrl, limitBytes) in targets) {
                if (limitBytes <= 0L) continue
                val dataSource = preloadFactory.createDataSource()
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(streamUrl))
                    .setPosition(0L)
                    .setLength(limitBytes)
                    .build()
                val writer = CacheWriter(dataSource, spec, null, null)
                try {
                    writer.cache()
                } catch (ce: CancellationException) {
                    writer.cancel()
                    throw ce
                } catch (_: Throwable) {
                    writer.cancel()
                } finally {
                    runCatching { dataSource.close() }
                }
            }
        }
    }

    fun cancelForPause() {
        preloadJob?.cancel()
        preloadJob = null
    }

    fun cancelForError() {
        preloadJob?.cancel()
        preloadJob = null
    }

    fun onTrimMemory() {
        preloadJob?.cancel()
        preloadJob = null
    }

    fun reset() {
        preloadJob?.cancel()
        preloadJob = null
        lastPreloadedVideoId = null
        lastPreloadedTargetHeight = 0
    }

    companion object {
        private const val TRIGGER_PROGRESS_FRACTION = 0.60f
        private const val PRELOAD_TIMEOUT_MS = 8_000L
        const val UNMETERED_BYTE_BUDGET = 1_048_576L // 1 MB
        const val METERED_BYTE_BUDGET = 393_216L     // 384 KB

        internal fun computeByteBudget(isMetered: Boolean, smoothedBitsPerSec: Long): Long {
            if (smoothedBitsPerSec in 1L until 700_000L) return 0L
            return if (isMetered) METERED_BYTE_BUDGET else UNMETERED_BYTE_BUDGET
        }
    }
}
