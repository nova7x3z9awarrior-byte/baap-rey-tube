package com.aistudio.newtube.downloads

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.aistudio.newtube.data.local.DownloadDao
import com.aistudio.newtube.data.local.DownloadEntity
import com.aistudio.newtube.data.local.DownloadStatus
import com.aistudio.newtube.data.preferences.SettingsDataStore
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.VideoStreamOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DownloadRepository(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val settingsDataStore: SettingsDataStore
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }
    private val queueMutex = Mutex()

    val allDownloads: Flow<List<DownloadEntity>> = downloadDao.observeAll()
    val completedDownloads: Flow<List<DownloadEntity>> = downloadDao.observeCompleted()

    suspend fun recoverInterruptedDownloads() = withContext(Dispatchers.IO) {
        queueMutex.withLock {
            val stale = downloadDao.getInProgressDownloads()
            stale.forEach { entity ->
                val partDir = DownloadStorage.getPartDir(context)
                val hasPartialData = partDir.listFiles()?.any { it.name.startsWith(entity.id) && it.length() > 0L } == true
                downloadDao.updateStatus(
                    id = entity.id,
                    status = if (hasPartialData) DownloadStatus.PAUSED else DownloadStatus.QUEUED,
                    errorMessage = if (hasPartialData) null else null
                )
            }
            scheduleNextQueuedLocked()
        }
    }

    suspend fun enqueueDownload(
        details: StreamDetails,
        videoOption: VideoStreamOption?,
        audioOption: AudioStreamOption?,
        audioOnly: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        if (details.isLive) {
            return@withContext Result.failure(IllegalStateException("Live streams cannot be downloaded."))
        }

        val existing = downloadDao.getExistingByVideoAndType(details.videoId, audioOnly)
        if (existing != null) {
            if (existing.status == DownloadStatus.COMPLETED && existing.isVerifiedPlayable) {
                return@withContext Result.failure(IllegalStateException("Already downloaded in Downloads."))
            }
            if (existing.status == DownloadStatus.QUEUED || existing.status == DownloadStatus.DOWNLOADING) {
                return@withContext Result.failure(IllegalStateException("Download already in progress."))
            }
            if (existing.status == DownloadStatus.PAUSED) {
                resumeDownload(existing.id)
                return@withContext Result.success(existing.id)
            }
        }

        val effectiveVideo = if (audioOnly) null else {
            videoOption ?: MediaMuxerHelper.selectBestDownloadableVideo(
                details.allPlayableResolutions,
                details.audioStreams,
                720
            )
        }
        val effectiveAudio = when {
            audioOnly -> audioOption ?: details.audioStreams.firstOrNull { MediaMuxerHelper.isMp4Audio(it) } ?: details.audioStreams.firstOrNull()
            effectiveVideo?.isVideoOnly == true -> MediaMuxerHelper.selectCompatibleAudioForVideo(effectiveVideo, details.audioStreams)
            else -> null
        }

        val videoUrl = effectiveVideo?.url
        val audioUrl = effectiveAudio?.url
        if (videoUrl.isNullOrBlank() && audioUrl.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("No downloadable non-DRM streams available."))
        }

        val (mime, _) = DownloadStorage.resolveMimeAndExtension(
            formatLabel = if (audioOnly) (effectiveAudio?.formatName ?: "M4A") else (effectiveVideo?.formatName ?: "MP4"),
            isAudioOnly = audioOnly
        )

        val estimatedTotalBytes = listOfNotNull(
            effectiveVideo?.contentLength?.takeIf { it > 0L },
            effectiveAudio?.contentLength?.takeIf { it > 0L }
        ).sum().coerceAtLeast(0L)

        val id = "${details.videoId}_${if (audioOnly) "audio" else (effectiveVideo?.resolution ?: "auto")}_${UUID.randomUUID().toString().take(6)}"
        val entity = DownloadEntity(
            id = id,
            videoId = details.videoId,
            videoWatchUrl = details.url,
            title = details.title,
            channelName = details.channelName,
            thumbnailUrl = details.thumbnailUrl,
            durationSeconds = details.durationSeconds,
            resolution = if (audioOnly) "Audio" else (effectiveVideo?.resolution ?: "Default"),
            formatLabel = if (audioOnly) (effectiveAudio?.formatName ?: "M4A") else (effectiveVideo?.formatName ?: "MP4"),
            isAudioOnly = audioOnly,
            videoStreamUrl = videoUrl,
            audioStreamUrl = audioUrl,
            videoFilePath = null,
            audioFilePath = null,
            outputFilePath = null,
            publicContentUri = null,
            mimeType = mime,
            totalBytes = estimatedTotalBytes,
            isVerifiedPlayable = false,
            status = DownloadStatus.QUEUED
        )

        clearInterrupted(id)
        queueMutex.withLock {
            downloadDao.upsert(entity)
            scheduleNextQueuedLocked()
        }
        Result.success(id)
    }

    suspend fun pauseDownload(id: String) = withContext(Dispatchers.IO) {
        markInterrupted(id)
        queueMutex.withLock {
            downloadDao.updateStatus(id, DownloadStatus.PAUSED, null)
            workManager.cancelUniqueWork(workName(id))
            scheduleNextQueuedLocked()
        }
    }

    suspend fun resumeDownload(id: String) = withContext(Dispatchers.IO) {
        queueMutex.withLock {
            val item = downloadDao.getById(id) ?: return@withContext
            if (item.status == DownloadStatus.COMPLETED) return@withContext
            clearInterrupted(id)
            downloadDao.updateStatus(id, DownloadStatus.QUEUED, null)
            scheduleNextQueuedLocked()
        }
    }

    suspend fun cancelAndDelete(id: String) = withContext(Dispatchers.IO) {
        markInterrupted(id)
        queueMutex.withLock {
            downloadDao.updateStatus(id, DownloadStatus.CANCELLED, null)
            workManager.cancelUniqueWork(workName(id))
            val item = downloadDao.getById(id)
            if (item != null) {
                DownloadStorage.deletePublishedAndPartFiles(context, item)
            } else {
                DownloadStorage.cleanupPartFiles(context, id)
            }
            downloadDao.deleteById(id)
            clearInterrupted(id)
            scheduleNextQueuedLocked()
        }
    }

    suspend fun scheduleNextQueuedIfAvailable() = withContext(Dispatchers.IO) {
        queueMutex.withLock {
            scheduleNextQueuedLocked()
        }
    }

    private suspend fun scheduleNextQueuedLocked() {
        val settings = settingsDataStore.settings.first()
        val limit = settings.concurrentDownloadLimit.coerceIn(1, 3)
        val activeCount = downloadDao.countActiveDownloads()
        val slots = (limit - activeCount).coerceAtLeast(0)
        if (slots <= 0) return

        val queued = downloadDao.getQueuedDownloads().take(slots)
        queued.forEach { entity ->
            scheduleWorker(entity.id, settings.wifiOnlyDownloads)
        }
    }

    fun getPublicStorageSummary(): String =
        "Public phone storage: ${DownloadStorage.getPublicFolderDisplayLabel(false)} & ${DownloadStorage.getPublicFolderDisplayLabel(true)}"

    suspend fun getUsedStorageBytes(): Long = withContext(Dispatchers.IO) {
        val completedBytes = allDownloads.first()
            .filter { it.status == DownloadStatus.COMPLETED }
            .sumOf { it.totalBytes.coerceAtLeast(it.downloadedBytes) }
        val partBytes = DownloadStorage.getPartDir(context).listFiles()?.sumOf { it.length() } ?: 0L
        completedBytes + partBytes
    }

    private fun scheduleWorker(id: String, wifiOnly: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .setInputData(Data.Builder().putString(DownloadWorker.KEY_DOWNLOAD_ID, id).build())
            .addTag("newtube_download")
            .build()

        workManager.enqueueUniqueWork(
            workName(id),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun workName(id: String) = "newtube_dl_$id"

    companion object {
        private val interruptedIds = ConcurrentHashMap.newKeySet<String>()

        fun markInterrupted(id: String) {
            interruptedIds.add(id)
        }

        fun clearInterrupted(id: String) {
            interruptedIds.remove(id)
        }

        fun isInterrupted(id: String): Boolean = interruptedIds.contains(id)
    }
}
