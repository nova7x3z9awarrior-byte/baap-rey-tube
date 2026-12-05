package com.aistudio.newtube.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.aistudio.newtube.MainActivity
import com.aistudio.newtube.NewTubeApplication
import com.aistudio.newtube.R
import com.aistudio.newtube.data.local.DownloadDao
import com.aistudio.newtube.data.local.DownloadEntity
import com.aistudio.newtube.data.local.DownloadStatus
import com.aistudio.newtube.data.local.ErrorLogEntity
import com.aistudio.newtube.data.network.BandwidthMonitor
import com.aistudio.newtube.data.network.MediaTransportManager
import com.aistudio.newtube.data.network.TransportFailureCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private class ExpiredStreamUrlException(code: Int) : IllegalStateException("Stream URL expired (HTTP $code)")

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val downloadId = inputData.getString(KEY_DOWNLOAD_ID) ?: return@withContext Result.failure()
        val container = (applicationContext as NewTubeApplication).appContainer
        val dao = container.database.downloadDao()
        val errorDao = container.database.errorLogDao()
        val transportManager = container.mediaTransportManager
        val bandwidthMonitor = container.bandwidthMonitor

        if (DownloadRepository.isInterrupted(downloadId)) {
            return@withContext Result.success()
        }

        var record = dao.getById(downloadId) ?: return@withContext Result.failure()
        if (record.status == DownloadStatus.CANCELLED || record.status == DownloadStatus.PAUSED) {
            return@withContext Result.success()
        }

        ensureNotificationChannel()
        runCatching { setForeground(createForegroundInfo(record.title, 0)) }
        dao.updateStatus(downloadId, DownloadStatus.DOWNLOADING, null)

        val partDir = DownloadStorage.getPartDir(applicationContext)

        try {
            var refreshedAlready = false
            while (true) {
                try {
                    record = dao.getById(downloadId) ?: return@withContext Result.failure()
                    val videoPart = if (!record.isAudioOnly && !record.videoStreamUrl.isNullOrBlank()) {
                        File(partDir, "${record.id}_video.part")
                    } else null

                    val audioPart = if (!record.audioStreamUrl.isNullOrBlank()) {
                        File(partDir, "${record.id}_audio.part")
                    } else null

                    if (videoPart == null && audioPart == null) {
                        dao.updateStatus(downloadId, DownloadStatus.FAILED, "No downloadable stream URL available.")
                        return@withContext Result.failure()
                    }

                    val videoProbe = videoPart?.let {
                        runCatching { transportManager.probeDownloadHeaders(record.videoStreamUrl!!) }.getOrNull()
                    }
                    val audioProbe = audioPart?.let {
                        runCatching { transportManager.probeDownloadHeaders(record.audioStreamUrl!!) }.getOrNull()
                    }

                    val videoExpected = videoProbe?.contentLength?.coerceAtLeast(0L) ?: 0L
                    val audioExpected = audioProbe?.contentLength?.coerceAtLeast(0L) ?: 0L
                    val combinedTotal = (videoExpected + audioExpected).coerceAtLeast(0L)

                    var currentVerifiedVideo = record.verifiedVideoBytes
                    var currentVerifiedAudio = record.verifiedAudioBytes
                    var currentETag = videoProbe?.eTag ?: audioProbe?.eTag ?: record.eTag

                    if (combinedTotal > 0L && record.totalBytes != combinedTotal) {
                        dao.updateProgress(
                            id = record.id,
                            downloadedBytes = (currentVerifiedVideo + currentVerifiedAudio).coerceAtLeast(0L),
                            totalBytes = combinedTotal,
                            speed = 0L,
                            eta = -1L,
                            status = DownloadStatus.DOWNLOADING
                        )
                    }

                    // Invalidate partial files only if server ETag explicitly changed for the video segment.
                    if (videoPart != null &&
                        !record.eTag.isNullOrBlank() &&
                        !videoProbe?.eTag.isNullOrBlank() &&
                        record.eTag != videoProbe?.eTag
                    ) {
                        runCatching { videoPart.delete() }
                        currentVerifiedVideo = 0L
                    }

                    var videoDone = 0L
                    if (videoPart != null) {
                        videoDone = downloadFileWithResume(
                            transportManager = transportManager,
                            bandwidthMonitor = bandwidthMonitor,
                            url = record.videoStreamUrl!!,
                            partFile = videoPart,
                            isVideoSegment = true,
                            verifiedSavedBytes = currentVerifiedVideo,
                            expectedTotalLength = videoExpected,
                            alreadyCompletedBytes = 0L,
                            combinedTotalBytes = combinedTotal,
                            record = record,
                            dao = dao,
                            onVerifiedProgress = { verifiedBytes ->
                                currentVerifiedVideo = verifiedBytes
                                dao.updateRangeMetadata(record.id, currentETag, currentVerifiedVideo, currentVerifiedAudio)
                            }
                        )
                    }

                    if (audioPart != null) {
                        downloadFileWithResume(
                            transportManager = transportManager,
                            bandwidthMonitor = bandwidthMonitor,
                            url = record.audioStreamUrl!!,
                            partFile = audioPart,
                            isVideoSegment = false,
                            verifiedSavedBytes = currentVerifiedAudio,
                            expectedTotalLength = audioExpected,
                            alreadyCompletedBytes = videoDone,
                            combinedTotalBytes = combinedTotal,
                            record = record,
                            dao = dao,
                            onVerifiedProgress = { verifiedBytes ->
                                currentVerifiedAudio = verifiedBytes
                                dao.updateRangeMetadata(record.id, currentETag, currentVerifiedVideo, currentVerifiedAudio)
                            }
                        )
                    }

                    val tempMergedFile: File
                    val finalMime: String
                    val finalExt: String

                    if (videoPart != null && audioPart != null) {
                        val extAttempt = if (record.formatLabel.contains("WEBM", ignoreCase = true)) "webm" else "mp4"
                        val candidateOut = File(partDir, "${record.id}_muxed.$extAttempt")
                        val muxResult = MediaMuxerHelper.muxVideoAndAudio(videoPart, audioPart, candidateOut)
                        if (!muxResult.success || !candidateOut.exists()) {
                            throw IllegalStateException(
                                muxResult.errorReason ?: "Unable to mux video and audio into a playable file"
                            )
                        }
                        tempMergedFile = candidateOut
                        finalMime = muxResult.mimeType
                        finalExt = muxResult.extension
                    } else if (videoPart != null) {
                        val (mime, ext) = DownloadStorage.resolveMimeAndExtension(record.formatLabel, isAudioOnly = false)
                        if (!MediaMuxerHelper.verifyPlayableMediaFile(videoPart, expectVideo = true, expectAudio = false)) {
                            throw IllegalStateException("Downloaded video file failed playability verification")
                        }
                        tempMergedFile = videoPart
                        finalMime = mime
                        finalExt = ext
                    } else {
                        val (mime, ext) = DownloadStorage.resolveMimeAndExtension(record.formatLabel, isAudioOnly = true)
                        if (!MediaMuxerHelper.verifyPlayableMediaFile(audioPart!!, expectVideo = false, expectAudio = true)) {
                            throw IllegalStateException("Downloaded audio file failed playability verification")
                        }
                        tempMergedFile = audioPart
                        finalMime = mime
                        finalExt = ext
                    }

                    val published = DownloadStorage.publishToPublicStorage(
                        context = applicationContext,
                        tempFile = tempMergedFile,
                        title = record.title,
                        resolution = record.resolution,
                        isAudioOnly = record.isAudioOnly,
                        mimeType = finalMime,
                        extension = finalExt
                    ) ?: throw IllegalStateException("Failed to publish file to ${DownloadStorage.getPublicFolderDisplayLabel(record.isAudioOnly)}")

                    DownloadStorage.cleanupPartFiles(applicationContext, record.id)

                    dao.upsert(
                        record.copy(
                            videoFilePath = null,
                            audioFilePath = null,
                            outputFilePath = published.filePath,
                            publicContentUri = published.contentUri,
                            mimeType = finalMime,
                            isVerifiedPlayable = true,
                            downloadedBytes = published.sizeBytes,
                            totalBytes = published.sizeBytes,
                            speedBytesPerSec = 0L,
                            etaSeconds = 0L,
                            status = DownloadStatus.COMPLETED,
                            errorMessage = null,
                            verifiedVideoBytes = 0L,
                            verifiedAudioBytes = 0L,
                            completedAt = System.currentTimeMillis()
                        )
                    )
                    showCompletionNotification(record)
                    return@withContext Result.success()
                } catch (expired: ExpiredStreamUrlException) {
                    if (refreshedAlready) throw expired
                    refreshedAlready = true
                    val streamCompatible = refreshDownloadUrls(container, record)
                    if (!streamCompatible.refreshed) throw expired
                    if (!streamCompatible.sameFormatAndResolution) {
                        DownloadStorage.cleanupPartFiles(applicationContext, record.id)
                        dao.updateRangeMetadata(record.id, null, 0L, 0L)
                    }
                }
            }
            Result.success()
        } catch (ce: CancellationException) {
            val latest = dao.getById(downloadId)
            if (latest != null && latest.status == DownloadStatus.DOWNLOADING) {
                dao.updateStatus(downloadId, DownloadStatus.PAUSED, null)
            }
            throw ce
        } catch (t: Throwable) {
            dao.updateStatus(
                downloadId,
                DownloadStatus.FAILED,
                t.message ?: "Download interrupted"
            )
            errorDao.insert(
                ErrorLogEntity(
                    tag = "DownloadWorker:${record.videoId}",
                    message = t.message ?: t.javaClass.simpleName,
                    details = t.stackTraceToString().take(1500)
                )
            )
            Result.failure()
        } finally {
            runCatching { container.downloadRepository.scheduleNextQueuedIfAvailable() }
        }
    }

    private data class UrlRefreshOutcome(
        val refreshed: Boolean,
        val sameFormatAndResolution: Boolean
    )

    private suspend fun refreshDownloadUrls(
        container: com.aistudio.newtube.di.AppContainer,
        record: DownloadEntity
    ): UrlRefreshOutcome {
        val details = container.youTubeRepository.extractStreamDetails(
            videoUrlOrId = record.videoWatchUrl.ifBlank { record.videoId },
            forceRefresh = true,
            fetchSponsorBlock = false,
            fetchDeArrow = false
        ).getOrNull() ?: return UrlRefreshOutcome(refreshed = false, sameFormatAndResolution = false)

        val newAudio = if (record.isAudioOnly) {
            details.audioStreams.firstOrNull { MediaMuxerHelper.isMp4Audio(it) } ?: details.audioStreams.firstOrNull()
        } else null

        val targetHeight = record.resolution.filter { it.isDigit() }.toIntOrNull() ?: 720
        val newVideo = if (!record.isAudioOnly) {
            MediaMuxerHelper.selectBestDownloadableVideo(
                candidates = details.allPlayableResolutions,
                audioOptions = details.audioStreams,
                preferredHeight = targetHeight
            )
        } else null

        val pairedAudio = if (!record.isAudioOnly && newVideo?.isVideoOnly == true) {
            MediaMuxerHelper.selectCompatibleAudioForVideo(newVideo, details.audioStreams)
        } else newAudio

        val vUrl = if (record.isAudioOnly) null else newVideo?.url
        val aUrl = pairedAudio?.url
        if (vUrl.isNullOrBlank() && aUrl.isNullOrBlank()) {
            return UrlRefreshOutcome(refreshed = false, sameFormatAndResolution = false)
        }

        val sameSpec = if (record.isAudioOnly) {
            pairedAudio?.formatName.equals(record.formatLabel, ignoreCase = true)
        } else {
            newVideo?.resolution.equals(record.resolution, ignoreCase = true) &&
                newVideo?.formatName.equals(record.formatLabel, ignoreCase = true)
        }

        container.database.downloadDao().updateStreamUrls(record.id, vUrl, aUrl)
        return UrlRefreshOutcome(refreshed = true, sameFormatAndResolution = sameSpec)
    }

    private suspend fun downloadFileWithResume(
        transportManager: MediaTransportManager,
        bandwidthMonitor: BandwidthMonitor,
        url: String,
        partFile: File,
        isVideoSegment: Boolean,
        verifiedSavedBytes: Long,
        expectedTotalLength: Long,
        alreadyCompletedBytes: Long,
        combinedTotalBytes: Long,
        record: DownloadEntity,
        dao: DownloadDao,
        onVerifiedProgress: suspend (Long) -> Unit
    ): Long {
        var attempt = 0
        while (true) {
            try {
                return downloadFileAttempt(
                    transportManager = transportManager,
                    bandwidthMonitor = bandwidthMonitor,
                    url = url,
                    partFile = partFile,
                    isVideoSegment = isVideoSegment,
                    verifiedSavedBytes = verifiedSavedBytes,
                    expectedTotalLength = expectedTotalLength,
                    alreadyCompletedBytes = alreadyCompletedBytes,
                    combinedTotalBytes = combinedTotalBytes,
                    record = record,
                    dao = dao,
                    onVerifiedProgress = onVerifiedProgress
                )
            } catch (expired: ExpiredStreamUrlException) {
                throw expired
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val category = MediaTransportManager.classifyException(t)
                if (category == TransportFailureCategory.HTTP_EXPIRED_403_410) {
                    throw ExpiredStreamUrlException(403)
                }
                attempt++
                if (attempt >= 3) throw t
                delay(attempt * 1500L)
            }
        }
    }

    private suspend fun downloadFileAttempt(
        transportManager: MediaTransportManager,
        bandwidthMonitor: BandwidthMonitor,
        url: String,
        partFile: File,
        isVideoSegment: Boolean,
        verifiedSavedBytes: Long,
        expectedTotalLength: Long,
        alreadyCompletedBytes: Long,
        combinedTotalBytes: Long,
        record: DownloadEntity,
        dao: DownloadDao,
        onVerifiedProgress: suspend (Long) -> Unit
    ): Long {
        val fileLen = if (partFile.exists()) partFile.length() else 0L
        val verifiedOffset = if (verifiedSavedBytes > 0L) minOf(fileLen, verifiedSavedBytes) else fileLen

        if (expectedTotalLength > 0L && verifiedOffset >= expectedTotalLength) {
            return expectedTotalLength
        }

        val httpStream = try {
            transportManager.openDownloadStream(url = url, rangeStart = verifiedOffset)
        } catch (httpErr: MediaTransportManager.HttpStatusIOException) {
            if (httpErr.statusCode == 403 || httpErr.statusCode == 410) {
                throw ExpiredStreamUrlException(httpErr.statusCode)
            }
            if (httpErr.statusCode == 416 && verifiedOffset > 0L) {
                return verifiedOffset
            }
            throw httpErr
        }

        httpStream.use { stream ->
            val isPartialResume = stream.responseCode == 206 && verifiedOffset > 0L
            val startOffset = if (isPartialResume) verifiedOffset else 0L
            val fileTotal = stream.totalLength
                ?: if (isPartialResume && stream.contentLength > 0L) startOffset + stream.contentLength
                else stream.contentLength.coerceAtLeast(0L)
            val effectiveTotal = if (combinedTotalBytes > 0L) combinedTotalBytes else (alreadyCompletedBytes + fileTotal)

            var currentFileBytes = startOffset
            val buffer = ByteArray(64 * 1024)
            var lastReportTime = System.currentTimeMillis()
            var bytesSinceLastReport = 0L

            RandomAccessFile(partFile, "rw").use { raf ->
                if (!isPartialResume && partFile.length() > 0L) {
                    raf.setLength(0L)
                }
                raf.seek(startOffset)

                while (true) {
                    if (isStopped || DownloadRepository.isInterrupted(record.id)) {
                        throw CancellationException("WorkManager stopped or user paused/cancelled download")
                    }

                    val read = stream.inputStream.read(buffer)
                    if (read == -1) break
                    raf.write(buffer, 0, read)
                    currentFileBytes += read
                    bytesSinceLastReport += read

                    val now = System.currentTimeMillis()
                    val elapsedMs = now - lastReportTime
                    if (elapsedMs >= 500L) {
                        val latestStatus = dao.getById(record.id)?.status
                        if (latestStatus == DownloadStatus.PAUSED || latestStatus == DownloadStatus.CANCELLED) {
                            throw CancellationException("User paused or cancelled")
                        }
                        bandwidthMonitor.recordDirectTransferSample(
                            bytes = bytesSinceLastReport,
                            durationMs = elapsedMs,
                            isDownload = true
                        )
                        val speed = (bytesSinceLastReport * 1000L) / elapsedMs.coerceAtLeast(1L)
                        val totalDone = alreadyCompletedBytes + currentFileBytes
                        val remaining = (effectiveTotal - totalDone).coerceAtLeast(0L)
                        val eta = if (speed > 0L && effectiveTotal > 0L) remaining / speed else -1L
                        dao.updateProgress(
                            id = record.id,
                            downloadedBytes = totalDone,
                            totalBytes = effectiveTotal,
                            speed = speed,
                            eta = eta,
                            status = DownloadStatus.DOWNLOADING
                        )
                        onVerifiedProgress(currentFileBytes)
                        val pct = if (effectiveTotal > 0L) ((totalDone * 100) / effectiveTotal).toInt() else 0
                        runCatching { setForeground(createForegroundInfo(record.title, pct)) }
                        lastReportTime = now
                        bytesSinceLastReport = 0L
                    }
                }
                raf.fd.sync()
                onVerifiedProgress(currentFileBytes)
            }
            if (isVideoSegment && currentFileBytes == 0L) {
                throw IllegalStateException("Downloaded zero bytes for video stream")
            }
            return currentFileBytes
        }
    }

    private fun showCompletionNotification(record: DownloadEntity) {
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        val tapIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            record.id.hashCode(),
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val folder = DownloadStorage.getPublicFolderDisplayLabel(record.isAudioOnly)
        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(applicationContext.getString(R.string.download_completed_notif, record.title))
            .setContentText("Saved to $folder")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(record.id.hashCode(), notif) }
    }

    private fun createForegroundInfo(title: String, progressPercent: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.download_in_progress, title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent.coerceIn(0, 100), progressPercent <= 0)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.download_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        private const val CHANNEL_ID = "newtube_downloads_channel"
        private const val NOTIFICATION_ID = 4021
    }
}
