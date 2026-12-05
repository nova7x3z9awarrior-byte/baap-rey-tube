package com.aistudio.newtube.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.aistudio.newtube.data.network.BandwidthMonitor

/**
 * Dynamic LoadControl driven by network metered state, live EWMA bandwidth, and throughput
 * stability so playback starts fast on strong connections while expanding rebuffer safety margins
 * on unstable links.
 */
@OptIn(UnstableApi::class)
class MeteredBufferLoadControl(
    context: Context,
    private val bandwidthMonitor: BandwidthMonitor? = null
) : LoadControl {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)

    private val delegate: DefaultLoadControl = DefaultLoadControl.Builder()
        .setAllocator(allocator)
        .setBufferDurationsMs(
            /* minBufferMs = */ UNMETERED_MIN_BUFFER_MS,
            /* maxBufferMs = */ UNMETERED_MAX_BUFFER_MS,
            /* bufferForPlaybackMs = */ UNMETERED_START_MS,
            /* bufferForPlaybackAfterRebufferMs = */ UNMETERED_REBUFFER_MS
        )
        .setTargetBufferBytes(UNMETERED_TARGET_BYTES)
        .setPrioritizeTimeOverSizeThresholds(true)
        .setBackBuffer(10_000, true)
        .build()

    fun isMeteredNetwork(): Boolean {
        val cm = connectivityManager ?: return false
        val activeNetwork = cm.activeNetwork
        val caps = if (activeNetwork != null) cm.getNetworkCapabilities(activeNetwork) else null
        if (caps != null) {
            return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }
        return cm.isActiveNetworkMetered
    }

    override fun onPrepared(playerId: PlayerId) {
        delegate.onPrepared(playerId)
    }

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>
    ) {
        delegate.onTracksSelected(parameters, trackGroups, trackSelections)
    }

    override fun onStopped(playerId: PlayerId) {
        delegate.onStopped(playerId)
    }

    override fun onReleased(playerId: PlayerId) {
        delegate.onReleased(playerId)
    }

    override fun getAllocator(): Allocator = allocator

    override fun getBackBufferDurationUs(playerId: PlayerId): Long {
        return delegate.getBackBufferDurationUs(playerId)
    }

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean {
        return delegate.retainBackBufferFromKeyframe(playerId)
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val metered = isMeteredNetwork()
        val snap = bandwidthMonitor?.snapshot?.value
        val unstableOrSlow = snap != null && (snap.stabilityScore < 0.55f || snap.smoothedBitsPerSec < 1_800_000L)
        val fastUnmetered = !metered && snap != null && snap.smoothedBitsPerSec >= 8_000_000L && snap.stabilityScore >= 0.75f

        val targetBytes = when {
            metered -> METERED_TARGET_BYTES
            fastUnmetered -> FAST_UNMETERED_TARGET_BYTES
            else -> UNMETERED_TARGET_BYTES
        }
        val minBufferMs = when {
            unstableOrSlow && !metered -> UNSTABLE_MIN_BUFFER_MS
            metered -> METERED_MIN_BUFFER_MS
            else -> UNMETERED_MIN_BUFFER_MS
        }
        val maxBufferMs = when {
            metered -> METERED_MAX_BUFFER_MS
            fastUnmetered -> FAST_UNMETERED_MAX_BUFFER_MS
            else -> UNMETERED_MAX_BUFFER_MS
        }

        val bufferedUs = parameters.bufferedDurationUs
        if (allocator.totalBytesAllocated >= targetBytes) {
            return false
        }
        if (bufferedUs < minBufferMs * 1000L) {
            return true
        }
        if (bufferedUs >= maxBufferMs * 1000L) {
            return false
        }
        return delegate.shouldContinueLoading(parameters)
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val metered = isMeteredNetwork()
        val snap = bandwidthMonitor?.snapshot?.value
        val fastAndStable = snap != null && snap.smoothedBitsPerSec >= 6_000_000L && snap.stabilityScore >= 0.75f
        val unstable = snap != null && snap.stabilityScore < 0.50f

        val thresholdMs = when {
            parameters.rebuffering && unstable -> UNSTABLE_REBUFFER_MS
            parameters.rebuffering && metered -> METERED_REBUFFER_MS
            parameters.rebuffering -> UNMETERED_REBUFFER_MS
            fastAndStable && !metered -> FAST_START_MS
            metered -> METERED_START_MS
            else -> UNMETERED_START_MS
        }
        val playbackSpeed = parameters.playbackSpeed.coerceAtLeast(0.25f)
        val requiredUs = (thresholdMs * 1000L * playbackSpeed).toLong()
        return parameters.bufferedDurationUs >= requiredUs
    }

    companion object {
        private const val FAST_START_MS = 900
        private const val UNMETERED_START_MS = 1_100
        private const val UNMETERED_REBUFFER_MS = 2_400
        private const val UNMETERED_MIN_BUFFER_MS = 20_000
        private const val UNMETERED_MAX_BUFFER_MS = 55_000
        private const val UNMETERED_TARGET_BYTES = 40 * 1024 * 1024

        private const val FAST_UNMETERED_MAX_BUFFER_MS = 65_000
        private const val FAST_UNMETERED_TARGET_BYTES = 48 * 1024 * 1024

        private const val UNSTABLE_MIN_BUFFER_MS = 26_000
        private const val UNSTABLE_REBUFFER_MS = 3_200

        private const val METERED_MIN_BUFFER_MS = 12_000
        private const val METERED_MAX_BUFFER_MS = 28_000
        private const val METERED_START_MS = 1_300
        private const val METERED_REBUFFER_MS = 2_800
        private const val METERED_TARGET_BYTES = 16 * 1024 * 1024
    }
}
