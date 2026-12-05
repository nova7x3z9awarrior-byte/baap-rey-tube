package com.aistudio.newtube.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.sqrt

data class BandwidthSnapshot(
    val instantBitsPerSec: Long = 0L,
    val smoothedBitsPerSec: Long = 4_000_000L,
    val stabilityScore: Float = 0.85f,
    val downloadBytesPerSec: Long = 0L,
    val isMetered: Boolean = false,
    val rebufferCount: Int = 0,
    val lastTtfbMs: Long = 0L,
    val totalSamples: Int = 0
)

/**
 * Shared application-wide bandwidth and stability estimator fed by both Media3 playback transfers
 * and smart range downloads. Drives ABR resolution caps, adaptive buffering, and next-video
 * preloading without duplicate measurement subsystems.
 */
@OptIn(UnstableApi::class)
class BandwidthMonitor(
    private val context: Context? = null
) : TransferListener {

    private val lock = Any()
    private val recentSamplesBps = ArrayDeque<Long>(MAX_WINDOW_SAMPLES)

    private var activeStreams = 0
    private var sampleStartElapsedMs = 0L
    private var sampleBytesTransferred = 0L

    private var ewmaBitsPerSec = DEFAULT_INITIAL_BPS
    private var downloadEwmaBytesPerSec = 0L
    private var rebufferCount = 0
    private var lastTtfbMs = 0L
    private var totalSamples = 0
    private var lastDownloadEmitElapsedMs = 0L

    private val _snapshot = MutableStateFlow(
        BandwidthSnapshot(
            smoothedBitsPerSec = DEFAULT_INITIAL_BPS,
            isMetered = computeIsMetered()
        )
    )
    val snapshot: StateFlow<BandwidthSnapshot> = _snapshot.asStateFlow()

    override fun onTransferInitializing(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean
    ) {
        if (!isNetwork) return
        synchronized(lock) {
            if (activeStreams == 0) {
                sampleStartElapsedMs = SystemClock.elapsedRealtime()
            }
        }
    }

    override fun onTransferStart(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean
    ) {
        if (!isNetwork) return
        synchronized(lock) {
            if (activeStreams == 0) {
                sampleStartElapsedMs = SystemClock.elapsedRealtime()
                sampleBytesTransferred = 0L
            }
            activeStreams++
        }
    }

    override fun onBytesTransferred(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean,
        bytesTransferred: Int
    ) {
        if (!isNetwork || bytesTransferred <= 0) return
        synchronized(lock) {
            sampleBytesTransferred += bytesTransferred.toLong()
        }
    }

    override fun onTransferEnd(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean
    ) {
        if (!isNetwork) return
        var completedBytes = 0L
        var elapsedMs = 0L
        synchronized(lock) {
            if (activeStreams > 0) {
                activeStreams--
            }
            if (activeStreams == 0) {
                elapsedMs = (SystemClock.elapsedRealtime() - sampleStartElapsedMs).coerceAtLeast(1L)
                completedBytes = sampleBytesTransferred
                sampleBytesTransferred = 0L
            }
        }
        if (completedBytes >= MIN_SAMPLE_BYTES && elapsedMs > 0L) {
            recordDirectTransferSample(completedBytes, elapsedMs, isDownload = false)
        }
    }

    fun recordDirectTransferSample(
        bytes: Long,
        durationMs: Long,
        isDownload: Boolean = false
    ) {
        if (bytes <= 0L || durationMs <= 0L) return
        val clampedDurationMs = durationMs.coerceAtLeast(1L)
        val bitsPerSec = ((bytes * 8L * 1000L) / clampedDurationMs).coerceIn(64_000L, 400_000_000L)
        val bytesPerSec = bitsPerSec / 8L

        val emittedSnapshot: BandwidthSnapshot? = synchronized(lock) {
            if (recentSamplesBps.size >= MAX_WINDOW_SAMPLES) {
                recentSamplesBps.removeFirst()
            }
            recentSamplesBps.addLast(bitsPerSec)
            totalSamples++

            val alpha = if (bitsPerSec < ewmaBitsPerSec) 0.35 else 0.25
            ewmaBitsPerSec = if (totalSamples == 1) {
                bitsPerSec
            } else {
                ((ewmaBitsPerSec * (1.0 - alpha)) + (bitsPerSec * alpha)).toLong()
                    .coerceIn(64_000L, 400_000_000L)
            }

            if (isDownload) {
                downloadEwmaBytesPerSec = if (downloadEwmaBytesPerSec == 0L) {
                    bytesPerSec
                } else {
                    ((downloadEwmaBytesPerSec * 0.65) + (bytesPerSec * 0.35)).toLong()
                }
            }

            val nowElapsed = SystemClock.elapsedRealtime()
            val shouldEmit = !isDownload || (nowElapsed - lastDownloadEmitElapsedMs >= 250L)
            if (shouldEmit) {
                lastDownloadEmitElapsedMs = nowElapsed
                BandwidthSnapshot(
                    instantBitsPerSec = bitsPerSec,
                    smoothedBitsPerSec = ewmaBitsPerSec,
                    stabilityScore = computeStabilityLocked(),
                    downloadBytesPerSec = downloadEwmaBytesPerSec,
                    isMetered = computeIsMetered(),
                    rebufferCount = rebufferCount,
                    lastTtfbMs = lastTtfbMs,
                    totalSamples = totalSamples
                )
            } else {
                null
            }
        }

        if (emittedSnapshot != null) {
            _snapshot.value = emittedSnapshot
        }
    }

    fun recordTtfbSample(ttfbMs: Long) {
        if (ttfbMs < 0L) return
        val updated = synchronized(lock) {
            lastTtfbMs = ttfbMs
            _snapshot.value.copy(
                lastTtfbMs = ttfbMs,
                isMetered = computeIsMetered()
            )
        }
        _snapshot.value = updated
    }

    fun recordRebufferEvent() {
        val updated = synchronized(lock) {
            rebufferCount++
            // Gently back off EWMA on active rebuffer so ABR converges conservatively.
            ewmaBitsPerSec = (ewmaBitsPerSec * 0.80).toLong().coerceAtLeast(180_000L)
            _snapshot.value.copy(
                smoothedBitsPerSec = ewmaBitsPerSec,
                rebufferCount = rebufferCount,
                stabilityScore = computeStabilityLocked(),
                isMetered = computeIsMetered()
            )
        }
        _snapshot.value = updated
    }

    fun resetRebufferCounter() {
        synchronized(lock) {
            rebufferCount = 0
            _snapshot.value = _snapshot.value.copy(rebufferCount = 0)
        }
    }

    fun refreshConnectivityState(): Boolean {
        val metered = computeIsMetered()
        _snapshot.value = _snapshot.value.copy(isMetered = metered)
        return metered
    }

    fun isMeteredNetwork(): Boolean = computeIsMetered()

    fun currentEstimatedBitrateBps(): Long {
        val snap = _snapshot.value
        return if (snap.smoothedBitsPerSec > 0L) snap.smoothedBitsPerSec else DEFAULT_INITIAL_BPS
    }

    /**
     * Suggests a safe adaptive resolution ceiling based on live EWMA bandwidth, stability score,
     * metered state, and the user's configured maximum resolution preference.
     */
    fun recommendedMaxHeight(
        configuredMaxHeight: Int,
        isMetered: Boolean = computeIsMetered()
    ): Int {
        val snap = _snapshot.value
        val effectiveBitrate = (snap.smoothedBitsPerSec * (0.70f + 0.30f * snap.stabilityScore)).toLong()
        val bandwidthCap = when {
            effectiveBitrate >= 16_000_000L -> 2160
            effectiveBitrate >= 7_500_000L -> 1440
            effectiveBitrate >= 4_200_000L -> 1080
            effectiveBitrate >= 2_000_000L -> 720
            effectiveBitrate >= 1_000_000L -> 480
            else -> 360
        }
        val networkCeiling = if (isMetered) {
            minOf(configuredMaxHeight, 720, bandwidthCap)
        } else {
            minOf(configuredMaxHeight, bandwidthCap)
        }
        return networkCeiling.coerceAtLeast(360)
    }

    fun recommendedMaxVideoBitrate(): Int {
        val snap = _snapshot.value
        val cap = (snap.smoothedBitsPerSec * (0.75 + 0.15 * snap.stabilityScore)).toLong()
        return cap.coerceIn(500_000L, 45_000_000L).toInt()
    }

    private fun computeStabilityLocked(): Float {
        if (recentSamplesBps.size < 2) return 0.85f
        var sum = 0.0
        for (s in recentSamplesBps) {
            sum += s.toDouble()
        }
        val mean = sum / recentSamplesBps.size
        if (mean <= 1.0) return 0.5f

        var sqDiffSum = 0.0
        for (s in recentSamplesBps) {
            val diff = abs(s.toDouble() - mean)
            sqDiffSum += diff * diff
        }
        val stdDev = sqrt(sqDiffSum / recentSamplesBps.size)
        val cv = (stdDev / mean).toFloat().coerceIn(0f, 1.5f)
        return (1f - (cv / 1.5f)).coerceIn(0.20f, 1.0f)
    }

    private fun computeIsMetered(): Boolean {
        val appContext = context ?: return false
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(false)
    }

    companion object {
        private const val MAX_WINDOW_SAMPLES = 10
        private const val MIN_SAMPLE_BYTES = 16L * 1024L
        const val DEFAULT_INITIAL_BPS = 4_000_000L
        const val NO_ESTIMATE = C.LENGTH_UNSET.toLong()
    }
}
