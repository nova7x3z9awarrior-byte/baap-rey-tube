package com.aistudio.newtube.data.extractor

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import com.aistudio.newtube.domain.model.VideoStreamOption

object CodecCompatibility {

    data class CodecCapability(
        val supportsHardware: Boolean,
        val supportsSoftware: Boolean,
        val maxWidth: Int,
        val maxHeight: Int
    ) {
        val isSupported: Boolean get() = supportsHardware || supportsSoftware
    }

    private val capabilityCache: Map<String, CodecCapability> by lazy {
        scanDecoders()
    }

    private fun scanDecoders(): Map<String, CodecCapability> {
        val map = mutableMapOf<String, CodecCapability>()
        val targetMimes = listOf(
            "video/avc",
            "video/hevc",
            "video/x-vnd.on2.vp9",
            "video/av01"
        )
        val codecs = runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        }.getOrDefault(emptyArray())

        for (mime in targetMimes) {
            var hw = false
            var sw = false
            var maxW = 0
            var maxH = 0
            for (info in codecs) {
                if (info.isEncoder) continue
                if (!info.supportedTypes.any { it.equals(mime, ignoreCase = true) }) continue
                val isSoftware = isSoftwareCodec(info)
                if (isSoftware) sw = true else hw = true
                runCatching {
                    val caps = info.getCapabilitiesForType(mime).videoCapabilities
                    if (caps != null) {
                        maxW = maxOf(maxW, caps.supportedWidths.upper)
                        maxH = maxOf(maxH, caps.supportedHeights.upper)
                    }
                }
            }
            // Fallback reasonable limits if MediaCodecList doesn't report bounds
            if ((hw || sw) && (maxW == 0 || maxH == 0)) {
                maxW = 3840
                maxH = 2160
            }
            map[mime] = CodecCapability(hw, sw, maxW, maxH)
        }
        return map
    }

    private fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isSoftwareOnly
        }
        val name = info.name.lowercase()
        return name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            name.contains("sw")
    }

    fun normalizeMimeType(codecLabel: String, formatMime: String): String {
        val c = codecLabel.lowercase()
        return when {
            c.startsWith("av01") || c.contains("av1") -> "video/av01"
            c.startsWith("vp9") || c.startsWith("vp09") -> "video/x-vnd.on2.vp9"
            c.startsWith("hev") || c.startsWith("hvc") || c.contains("hevc") -> "video/hevc"
            c.startsWith("avc") || c.contains("h264") -> "video/avc"
            formatMime.contains("webm", ignoreCase = true) -> "video/x-vnd.on2.vp9"
            else -> "video/avc"
        }
    }

    fun isStreamPlayable(option: VideoStreamOption): Boolean {
        val mime = normalizeMimeType(option.codecLabel, option.mimeType)
        val cap = capabilityCache[mime]
        // Always permit H.264 baseline/main up to 1080p as universal Android guarantee
        if (cap == null || !cap.isSupported) {
            return mime == "video/avc" && option.height <= 1080
        }
        if (option.height <= 0) return true
        // Check portrait/landscape flexibility (e.g. 2160p height on 3840x2160 decoder)
        return option.height <= maxOf(cap.maxHeight, cap.maxWidth)
    }

    fun codecPriorityScore(codecLabel: String, preferHardware: Boolean = true): Int {
        val c = codecLabel.lowercase()
        val mime = normalizeMimeType(codecLabel, "")
        val cap = capabilityCache[mime]
        val hwBonus = if (preferHardware && cap?.supportsHardware == true) 10 else 0
        return hwBonus + when {
            c.startsWith("avc") || c.contains("h264") -> 4
            c.startsWith("vp9") || c.startsWith("vp09") -> 5
            c.startsWith("hev") || c.startsWith("hvc") -> 3
            c.startsWith("av01") || c.contains("av1") -> if (cap?.supportsHardware == true) 6 else 1
            else -> 2
        }
    }
}
