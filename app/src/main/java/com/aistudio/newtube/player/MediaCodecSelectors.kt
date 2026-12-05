package com.aistudio.newtube.player

import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.aistudio.newtube.domain.model.PreferredDecoder

@OptIn(UnstableApi::class)
class ConfigurableMediaCodecSelector(
    private val preferenceProvider: () -> PreferredDecoder
) : MediaCodecSelector {

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): MutableList<MediaCodecInfo> {
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(
            mimeType,
            requiresSecureDecoder,
            requiresTunnelingDecoder
        )
        if (!mimeType.startsWith("video/") || all.size <= 1) {
            return all
        }
        return when (preferenceProvider()) {
            PreferredDecoder.AUTO -> all
            PreferredDecoder.HARDWARE -> {
                val hw = all.filter { !isSoftware(it) }.toMutableList()
                if (hw.isNotEmpty()) hw else all
            }
            PreferredDecoder.SOFTWARE -> {
                val sw = all.filter { isSoftware(it) }.toMutableList()
                if (sw.isNotEmpty()) sw else all
            }
        }
    }

    private fun isSoftware(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.softwareOnly
        }
        val name = info.name.lowercase()
        return name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            name.contains("sw")
    }
}
