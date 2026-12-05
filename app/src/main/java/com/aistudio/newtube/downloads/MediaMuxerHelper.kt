package com.aistudio.newtube.downloads

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.VideoStreamOption
import java.io.File
import java.nio.ByteBuffer

data class MuxOutput(
    val success: Boolean,
    val mimeType: String = "video/mp4",
    val extension: String = "mp4",
    val errorReason: String? = null
)

object MediaMuxerHelper {

    fun isMp4Video(option: VideoStreamOption): Boolean {
        val fmt = option.formatName.lowercase()
        val mime = option.mimeType.lowercase()
        val codec = option.codecLabel.lowercase()
        val isAv1 = codec.contains("av01") || codec.contains("av1")
        return !isAv1 && (fmt.contains("mp4") || fmt.contains("mpeg") || mime.contains("mp4") || codec.contains("avc") || codec.contains("hev") || codec.contains("h264") || codec.contains("h265"))
    }

    fun isWebmVideo(option: VideoStreamOption): Boolean {
        val fmt = option.formatName.lowercase()
        val mime = option.mimeType.lowercase()
        val codec = option.codecLabel.lowercase()
        return fmt.contains("webm") || mime.contains("webm") || codec.contains("vp9") || codec.contains("vp09") || codec.contains("vp8")
    }

    fun isMp4Audio(option: AudioStreamOption): Boolean {
        val fmt = option.formatName.lowercase()
        val codec = option.codecLabel.lowercase()
        return fmt.contains("m4a") || fmt.contains("mp4") || codec.contains("mp4a") || codec.contains("aac")
    }

    fun isWebmAudio(option: AudioStreamOption): Boolean {
        val fmt = option.formatName.lowercase()
        val codec = option.codecLabel.lowercase()
        return fmt.contains("webm") || fmt.contains("opus") || codec.contains("opus") || codec.contains("vorbis")
    }

    /**
     * Selects the best video stream for offline download that can be reliably muxed into a single
     * playable container file (preferring H.264/HEVC MP4, or VP9 WebM on API 26+).
     */
    fun selectBestDownloadableVideo(
        candidates: List<VideoStreamOption>,
        audioOptions: List<AudioStreamOption>,
        preferredHeight: Int
    ): VideoStreamOption? {
        if (candidates.isEmpty()) return null
        val hasMp4Audio = audioOptions.any { isMp4Audio(it) }
        val hasWebmAudio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioOptions.any { isWebmAudio(it) }

        val compatible = candidates.filter { opt ->
            if (!opt.isVideoOnly) true
            else if (isMp4Video(opt) && hasMp4Audio) true
            else isWebmVideo(opt) && hasWebmAudio
        }.ifEmpty { candidates }

        val atOrBelow = compatible.filter { it.height <= preferredHeight }
        val pool = atOrBelow.ifEmpty { compatible }
        val targetHeight = if (atOrBelow.isNotEmpty()) pool.maxOf { it.height } else pool.minOf { it.height }
        return pool.filter { it.height == targetHeight }
            .maxWithOrNull(
                compareBy<VideoStreamOption> { if (isMp4Video(it)) 2 else if (isWebmVideo(it)) 1 else 0 }
                    .thenBy { if (it.isVideoOnly) 1 else 0 }
                    .thenBy { it.fps }
                    .thenBy { it.bitrate }
            )
    }

    fun selectCompatibleAudioForVideo(
        videoOption: VideoStreamOption?,
        audioOptions: List<AudioStreamOption>
    ): AudioStreamOption? {
        if (audioOptions.isEmpty()) return null
        if (videoOption == null) {
            return audioOptions.firstOrNull { isMp4Audio(it) } ?: audioOptions.first()
        }
        return when {
            isMp4Video(videoOption) -> audioOptions.firstOrNull { isMp4Audio(it) } ?: audioOptions.first()
            isWebmVideo(videoOption) -> audioOptions.firstOrNull { isWebmAudio(it) } ?: audioOptions.first()
            else -> audioOptions.firstOrNull { isMp4Audio(it) } ?: audioOptions.first()
        }
    }

    /**
     * Muxes separate video + audio elementary files into a single self-contained MP4 (or WebM on API 26+).
     * Validates both container tracks and readable frames before returning success.
     */
    fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File): MuxOutput {
        if (!videoFile.exists() || videoFile.length() == 0L || !audioFile.exists() || audioFile.length() == 0L) {
            return MuxOutput(false, errorReason = "Missing video or audio part file")
        }
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        return try {
            videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
            audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }

            val videoTrackIdx = findTrackIndex(videoExtractor, "video/")
            val audioTrackIdx = findTrackIndex(audioExtractor, "audio/")
            if (videoTrackIdx < 0 || audioTrackIdx < 0) {
                return MuxOutput(false, errorReason = "Source tracks missing in part files")
            }

            val videoFormat = videoExtractor.getTrackFormat(videoTrackIdx)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIdx)
            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()

            val isMp4Pair = (videoMime.contains("avc") || videoMime.contains("hevc")) && audioMime.contains("mp4a")
            val isWebmPair = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                (videoMime.contains("vp9") || videoMime.contains("vp8")) &&
                (audioMime.contains("opus") || audioMime.contains("vorbis"))

            val outputFormat: Int
            val outMime: String
            val outExt: String
            when {
                isMp4Pair -> {
                    outputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                    outMime = "video/mp4"
                    outExt = "mp4"
                }
                isWebmPair -> {
                    outputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                    outMime = "video/webm"
                    outExt = "webm"
                }
                else -> {
                    return MuxOutput(
                        false,
                        errorReason = "Incompatible codecs for container muxing ($videoMime + $audioMime)"
                    )
                }
            }

            videoExtractor.selectTrack(videoTrackIdx)
            audioExtractor.selectTrack(audioTrackIdx)

            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, outputFormat)
            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val maxInputVideo = runCatching { videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
            val maxInputAudio = runCatching { audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
            val initialCapacity = maxOf(2 * 1024 * 1024, maxInputVideo, maxInputAudio)
            val bufferHolder = arrayOf(ByteBuffer.allocateDirect(initialCapacity))
            val bufferInfo = MediaCodec.BufferInfo()

            copySamples(videoExtractor, muxer, outVideoTrack, bufferHolder, bufferInfo)
            copySamples(audioExtractor, muxer, outAudioTrack, bufferHolder, bufferInfo)

            muxer.stop()

            val verified = verifyPlayableMediaFile(outputFile, expectVideo = true, expectAudio = true)
            if (!verified) {
                runCatching { outputFile.delete() }
                MuxOutput(false, errorReason = "Muxed file failed playability verification")
            } else {
                MuxOutput(true, mimeType = outMime, extension = outExt)
            }
        } catch (t: Throwable) {
            runCatching { outputFile.delete() }
            MuxOutput(false, errorReason = t.message ?: t.javaClass.simpleName)
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor?.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    /**
     * Verifies using MediaExtractor that a finalized local media file has valid playable tracks
     * and readable sample frames before marking a download COMPLETED.
     */
    fun verifyPlayableMediaFile(
        file: File,
        expectVideo: Boolean,
        expectAudio: Boolean
    ): Boolean {
        if (!file.exists() || file.length() <= 1024L) return false
        var extractor: MediaExtractor? = null
        return try {
            extractor = MediaExtractor().apply { setDataSource(file.absolutePath) }
            val vIdx = findTrackIndex(extractor, "video/")
            val aIdx = findTrackIndex(extractor, "audio/")
            if (expectVideo && vIdx < 0) return false
            if (expectAudio && aIdx < 0) return false
            val checkTrack = if (vIdx >= 0) vIdx else aIdx
            if (checkTrack < 0) return false
            extractor.selectTrack(checkTrack)
            val probeBuf = ByteBuffer.allocate(512 * 1024)
            val firstSample = extractor.readSampleData(probeBuf, 0)
            firstSample > 0
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor?.release() }
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return i
        }
        return -1
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        trackIndex: Int,
        bufferHolder: Array<ByteBuffer>,
        info: MediaCodec.BufferInfo
    ) {
        var baseOffsetUs = -1L
        var lastPtsUs = -1L
        while (true) {
            var buf = bufferHolder[0]
            val sampleSize = try {
                buf.clear()
                extractor.readSampleData(buf, 0)
            } catch (_: IllegalArgumentException) {
                val larger = (buf.capacity() * 2).coerceAtMost(12 * 1024 * 1024)
                if (larger <= buf.capacity()) throw IllegalStateException("Media sample exceeds max 12MB buffer")
                buf = ByteBuffer.allocateDirect(larger)
                bufferHolder[0] = buf
                extractor.readSampleData(buf, 0)
            }
            if (sampleSize < 0) break

            val rawPts = extractor.sampleTime
            if (baseOffsetUs < 0L) {
                baseOffsetUs = if (rawPts < 0L) 0L else rawPts
            }
            var normalizedPts = (rawPts - baseOffsetUs).coerceAtLeast(0L)
            if (normalizedPts <= lastPtsUs) {
                normalizedPts = lastPtsUs + 1L
            }
            lastPtsUs = normalizedPts

            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = normalizedPts
            info.flags = mapSampleFlags(extractor.sampleFlags)
            buf.position(0)
            buf.limit(sampleSize)
            muxer.writeSampleData(trackIndex, buf, info)
            extractor.advance()
        }
    }

    @Suppress("DEPRECATION")
    private fun mapSampleFlags(extractorFlags: Int): Int {
        var muxerFlags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            muxerFlags = muxerFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
            muxerFlags = muxerFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return muxerFlags
    }
}
