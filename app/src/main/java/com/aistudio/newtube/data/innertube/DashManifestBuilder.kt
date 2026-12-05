package com.aistudio.newtube.data.innertube

import com.aistudio.newtube.data.extractor.CodecCompatibility
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.VideoStreamOption
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Generates an RFC-compliant static MPEG-DASH MPD manifest from InnerTube adaptiveFormats
 * carrying `initRange` and `indexRange` byte ranges (SmartTube DASH adaptation pattern).
 * Returned as a `data:application/dash+xml;base64,...` URI consumed natively by Media3's
 * DataSchemeDataSource + DashMediaSource for seamless ABR switching and fast seeking.
 */
object DashManifestBuilder {

    private val RANGE_REGEX = Regex("^\\d+-\\d+$")

    fun buildDataUri(details: StreamDetails): String? {
        val xml = buildMpdXml(details) ?: return null
        val encoded = Base64.getEncoder().encodeToString(xml.toByteArray(StandardCharsets.UTF_8))
        return "data:application/dash+xml;base64,$encoded"
    }

    fun buildMpdXml(details: StreamDetails): String? {
        if (details.isLive || details.durationSeconds <= 0L) return null

        val validVideos = details.videoOnlyStreams.filter {
            it.url.isNotBlank() &&
                !it.initRange.isNullOrBlank() &&
                !it.indexRange.isNullOrBlank() &&
                RANGE_REGEX.matches(it.initRange) &&
                RANGE_REGEX.matches(it.indexRange) &&
                it.bitrate > 0
        }
        val validAudios = details.audioStreams.filter {
            it.url.isNotBlank() &&
                !it.initRange.isNullOrBlank() &&
                !it.indexRange.isNullOrBlank() &&
                RANGE_REGEX.matches(it.initRange) &&
                RANGE_REGEX.matches(it.indexRange) &&
                it.bitrate > 0
        }

        if (validVideos.isEmpty() || validAudios.isEmpty()) return null

        val sb = StringBuilder(2048)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" ")
        sb.append("profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\" ")
        sb.append("type=\"static\" ")
        sb.append("minBufferTime=\"PT1.5S\" ")
        sb.append("mediaPresentationDuration=\"PT${details.durationSeconds}S\">\n")
        sb.append("  <Period>\n")

        var adaptationId = 0

        // Group video streams by container MIME type (video/mp4 vs video/webm)
        val videoGroups = validVideos.groupBy { normalizeContainerMime(it.mimeType, isAudio = false) }
        videoGroups.forEach { (containerMime, streams) ->
            sb.append("    <AdaptationSet id=\"${adaptationId++}\" mimeType=\"${escapeXml(containerMime)}\" subsegmentAlignment=\"true\">\n")
            streams.distinctBy { it.id }.forEach { video ->
                appendVideoRepresentation(sb, video)
            }
            sb.append("    </AdaptationSet>\n")
        }

        // Group audio streams by container MIME type (audio/mp4 vs audio/webm)
        val audioGroups = validAudios.groupBy { normalizeContainerMime(it.mimeType, isAudio = true) }
        audioGroups.forEach { (containerMime, streams) ->
            sb.append("    <AdaptationSet id=\"${adaptationId++}\" mimeType=\"${escapeXml(containerMime)}\" subsegmentAlignment=\"true\">\n")
            streams.distinctBy { it.id }.forEach { audio ->
                appendAudioRepresentation(sb, audio)
            }
            sb.append("    </AdaptationSet>\n")
        }

        sb.append("  </Period>\n")
        sb.append("</MPD>")
        return sb.toString()
    }

    private fun appendVideoRepresentation(sb: StringBuilder, video: VideoStreamOption) {
        val width = if (video.width > 0) video.width else ((video.height.coerceAtLeast(144) * 16) / 9)
        val height = video.height.coerceAtLeast(144)
        val fps = video.fps.coerceAtLeast(24)
        val codecs = video.codecLabel.ifBlank {
            if (CodecCompatibility.normalizeMimeType(video.codecLabel, video.mimeType) == "video/x-vnd.on2.vp9") {
                "vp9"
            } else {
                "avc1.4d401f"
            }
        }
        sb.append("      <Representation id=\"${escapeXml(video.id)}\" ")
        sb.append("codecs=\"${escapeXml(codecs)}\" ")
        sb.append("width=\"$width\" height=\"$height\" frameRate=\"$fps\" ")
        sb.append("bandwidth=\"${video.bitrate}\">\n")
        sb.append("        <BaseURL>${escapeXml(video.url)}</BaseURL>\n")
        sb.append("        <SegmentBase indexRange=\"${escapeXml(video.indexRange!!)}\">\n")
        sb.append("          <Initialization range=\"${escapeXml(video.initRange!!)}\"/>\n")
        sb.append("        </SegmentBase>\n")
        sb.append("      </Representation>\n")
    }

    private fun appendAudioRepresentation(sb: StringBuilder, audio: AudioStreamOption) {
        val codecs = audio.codecLabel.ifBlank {
            if (audio.mimeType.contains("webm", ignoreCase = true)) "opus" else "mp4a.40.2"
        }
        val sampleRate = audio.audioSampleRate.coerceAtLeast(8000)
        sb.append("      <Representation id=\"${escapeXml(audio.id)}\" ")
        sb.append("codecs=\"${escapeXml(codecs)}\" ")
        sb.append("audioSamplingRate=\"$sampleRate\" ")
        sb.append("bandwidth=\"${audio.bitrate}\">\n")
        sb.append("        <BaseURL>${escapeXml(audio.url)}</BaseURL>\n")
        sb.append("        <SegmentBase indexRange=\"${escapeXml(audio.indexRange!!)}\">\n")
        sb.append("          <Initialization range=\"${escapeXml(audio.initRange!!)}\"/>\n")
        sb.append("        </SegmentBase>\n")
        sb.append("      </Representation>\n")
    }

    private fun normalizeContainerMime(rawMime: String, isAudio: Boolean): String {
        val base = rawMime.substringBefore(';').trim().lowercase()
        return when {
            base.contains("webm") -> if (isAudio) "audio/webm" else "video/webm"
            base.contains("mp4") -> if (isAudio) "audio/mp4" else "video/mp4"
            else -> if (isAudio) "audio/mp4" else "video/mp4"
        }
    }

    private fun escapeXml(input: String): String {
        return buildString(input.length + 16) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }
    }
}
