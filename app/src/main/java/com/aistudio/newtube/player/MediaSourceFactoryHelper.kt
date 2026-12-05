package com.aistudio.newtube.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.aistudio.newtube.data.cache.MediaCacheManager
import com.aistudio.newtube.data.local.DownloadEntity
import com.aistudio.newtube.data.network.BandwidthMonitor
import com.aistudio.newtube.data.network.MediaTransportManager
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.SubtitleOption
import com.aistudio.newtube.domain.model.VideoStreamOption
import java.io.File
import java.io.IOException
import kotlin.math.min

/**
 * Builds Media3 MediaSources backed by:
 * - Strict local-only DataSource for offline downloads (never touches HTTP)
 * - Cronet/OkHttp health-scored transport + persistent 200 MB SimpleCache for VOD playback
 * - Direct live transport for live streams (skipping SimpleCache)
 */
@OptIn(UnstableApi::class)
class MediaSourceFactoryHelper(
    private val context: Context,
    private val mediaTransportManager: MediaTransportManager,
    private val mediaCacheManager: MediaCacheManager,
    private val bandwidthMonitor: BandwidthMonitor
) {
    val bandwidthMeter: DefaultBandwidthMeter by lazy {
        DefaultBandwidthMeter.Builder(context.applicationContext)
            .setInitialBitrateEstimate(bandwidthMonitor.currentEstimatedBitrateBps())
            .build()
    }

    private val loadErrorPolicy: LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(4) {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val code = (loadErrorInfo.exception as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
            // Fail fast on 403/410/404 so PlaybackManager immediately refreshes expired URLs or switches transport.
            if (code == 403 || code == 410 || code == 404) return C.TIME_UNSET
            return min((loadErrorInfo.errorCount * 900L), 4000L)
        }
    }

    private val networkHttpFactory: DataSource.Factory
        get() = mediaTransportManager.mediaHttpFactory

    private val cachedVodDataSourceFactory: DataSource.Factory
        get() = mediaCacheManager.createPlaybackCacheDataSourceFactory(networkHttpFactory)

    /**
     * Strictly local DataSource factory for offline downloads. Handles file:// and content://
     * locally and fails explicitly if a remote http(s) URI is ever passed.
     */
    private val localOnlyFactory: DataSource.Factory = DataSource.Factory {
        val localDefault = DefaultDataSource.Factory(context.applicationContext, FileDataSource.Factory())
            .createDataSource()
        object : DataSource {
            override fun addTransferListener(transferListener: TransferListener) {
                localDefault.addTransferListener(transferListener)
            }

            override fun open(dataSpec: DataSpec): Long {
                val scheme = dataSpec.uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https") {
                    throw IOException("Network access prohibited for offline playback")
                }
                return localDefault.open(dataSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                return localDefault.read(buffer, offset, length)
            }

            override fun getUri(): Uri? = localDefault.uri

            override fun getResponseHeaders(): MutableMap<String, MutableList<String>> {
                return localDefault.responseHeaders
            }

            override fun close() {
                localDefault.close()
            }
        }
    }

    fun buildOfflineMediaSource(download: DownloadEntity): MediaSource? {
        val publicUriStr = download.publicContentUri
        if (!publicUriStr.isNullOrBlank()) {
            val uri = Uri.parse(publicUriStr)
            val exists = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (exists) {
                val item = MediaItem.Builder()
                    .setUri(uri)
                    .setMediaId(download.videoId)
                    .build()
                return ProgressiveMediaSource.Factory(localOnlyFactory).createMediaSource(item)
            }
        }

        val outputPath = download.outputFilePath
        if (!outputPath.isNullOrBlank() && File(outputPath).exists()) {
            val item = MediaItem.Builder()
                .setUri(Uri.fromFile(File(outputPath)))
                .setMediaId(download.videoId)
                .build()
            return ProgressiveMediaSource.Factory(localOnlyFactory).createMediaSource(item)
        }

        val vPath = download.videoFilePath
        val aPath = download.audioFilePath
        val vExists = !vPath.isNullOrBlank() && File(vPath).exists()
        val aExists = !aPath.isNullOrBlank() && File(aPath).exists()

        return when {
            vExists && aExists -> {
                val videoSrc = ProgressiveMediaSource.Factory(localOnlyFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.fromFile(File(vPath!!))))
                val audioSrc = ProgressiveMediaSource.Factory(localOnlyFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.fromFile(File(aPath!!))))
                MergingMediaSource(true, videoSrc, audioSrc)
            }
            aExists -> {
                ProgressiveMediaSource.Factory(localOnlyFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.fromFile(File(aPath!!))))
            }
            vExists -> {
                ProgressiveMediaSource.Factory(localOnlyFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.fromFile(File(vPath!!))))
            }
            else -> null
        }
    }

    fun buildOnlineMediaSource(
        details: StreamDetails,
        selectedVideo: VideoStreamOption?,
        selectedAudio: AudioStreamOption?,
        selectedSubtitle: SubtitleOption?,
        audioOnly: Boolean,
        autoAbr: Boolean = false
    ): MediaSource? {
        val effectiveDataSource = if (details.isLive) networkHttpFactory else cachedVodDataSourceFactory
        val dashCapableDataSource = DefaultDataSource.Factory(context.applicationContext, effectiveDataSource)

        val subtitleSource = selectedSubtitle?.let { sub ->
            val mime = when {
                sub.mimeType.contains("ttml", ignoreCase = true) -> MimeTypes.APPLICATION_TTML
                sub.mimeType.contains("srt", ignoreCase = true) -> MimeTypes.APPLICATION_SUBRIP
                else -> MimeTypes.TEXT_VTT
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(mime)
                .setLanguage(sub.languageCode)
                .setLabel(sub.displayName)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            SingleSampleMediaSource.Factory(effectiveDataSource)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(subConfig, C.TIME_UNSET)
        }

        val primarySource: MediaSource? = when {
            audioOnly && selectedAudio != null -> {
                ProgressiveMediaSource.Factory(effectiveDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(selectedAudio.url))
            }
            details.isLive && !details.hlsManifestUrl.isNullOrBlank() -> {
                HlsMediaSource.Factory(networkHttpFactory)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(details.hlsManifestUrl))
            }
            autoAbr && !details.dashManifestUrl.isNullOrBlank() -> {
                DashMediaSource.Factory(dashCapableDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(details.dashManifestUrl))
            }
            autoAbr && !details.hlsManifestUrl.isNullOrBlank() -> {
                HlsMediaSource.Factory(effectiveDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(details.hlsManifestUrl))
            }
            selectedVideo != null && !selectedVideo.isVideoOnly -> {
                ProgressiveMediaSource.Factory(effectiveDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(selectedVideo.url))
            }
            selectedVideo != null && selectedVideo.isVideoOnly && selectedAudio != null -> {
                val videoSrc = ProgressiveMediaSource.Factory(effectiveDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(selectedVideo.url))
                val audioSrc = ProgressiveMediaSource.Factory(effectiveDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(selectedAudio.url))
                MergingMediaSource(true, videoSrc, audioSrc)
            }
            !details.hlsManifestUrl.isNullOrBlank() -> {
                HlsMediaSource.Factory(effectiveDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(details.hlsManifestUrl))
            }
            !details.dashManifestUrl.isNullOrBlank() -> {
                DashMediaSource.Factory(dashCapableDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(details.dashManifestUrl))
            }
            selectedAudio != null -> {
                ProgressiveMediaSource.Factory(effectiveDataSource)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(MediaItem.fromUri(selectedAudio.url))
            }
            else -> null
        }

        return when {
            primarySource == null -> null
            subtitleSource != null -> MergingMediaSource(primarySource, subtitleSource)
            else -> primarySource
        }
    }
}
