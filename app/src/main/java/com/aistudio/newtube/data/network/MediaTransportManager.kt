package com.aistudio.newtube.data.network

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.cronet.CronetDataSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.chromium.net.CronetEngine
import org.chromium.net.CronetException
import org.chromium.net.UrlRequest
import org.chromium.net.UrlResponseInfo
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class TransportKind(val label: String) {
    CRONET("Cronet"),
    OKHTTP("OkHttp")
}

enum class TransportFailureCategory {
    NONE,
    HTTP_EXPIRED_403_410,
    NETWORK_TIMEOUT,
    SOCKET_DISCONNECT,
    SERVER_5XX,
    TRANSPORT_INIT_OR_QUIC,
    OTHER
}

data class TransportDiagnostics(
    val activeTransport: TransportKind = TransportKind.OKHTTP,
    val cronetAvailable: Boolean = false,
    val lastProtocol: String = "unknown",
    val connectionReusedOrCached: Boolean = false,
    val lastTtfbMs: Long = 0L,
    val totalBytesTransferred: Long = 0L,
    val cronetFailureCount: Int = 0,
    val fallbackSwitchCount: Int = 0,
    val lastFailureCategory: TransportFailureCategory = TransportFailureCategory.NONE
)

data class DownloadProbeResult(
    val supportsRanges: Boolean,
    val contentLength: Long,
    val eTag: String?,
    val responseCode: Int,
    val transportUsed: TransportKind
)

data class DownloadHttpStream(
    val inputStream: InputStream,
    val responseCode: Int,
    val contentLength: Long,
    val totalLength: Long?,
    val eTag: String?,
    val supportsRanges: Boolean,
    val transportUsed: TransportKind,
    private val closeHandle: () -> Unit
) : Closeable {
    override fun close() {
        runCatching { inputStream.close() }
        runCatching { closeHandle() }
    }
}

/**
 * Manages Chromium Cronet as the primary media transport (HTTP/2, QUIC/HTTP3, disk HTTP cache)
 * with conservative health-scored fallback to OkHttpDataSource. Never stores or exposes sensitive
 * signed URLs or tokens in diagnostics.
 */
@OptIn(UnstableApi::class)
class MediaTransportManager(
    context: Context,
    private val downloader: OkHttpDownloader,
    private val bandwidthMonitor: BandwidthMonitor
) {
    private val appContext = context.applicationContext
    private val cronetExecutor = Executors.newFixedThreadPool(4)
    private val cronetCacheDir = File(appContext.cacheDir, "cronet_http_cache").apply { mkdirs() }
    private val lock = Any()

    private val cronetEngine: CronetEngine? = createCronetEngineSafely()

    private var consecutiveCronetFailures = 0
    private var cronetTotalFailures = 0
    private var fallbackSwitchCount = 0
    private var okHttpCooldownUntilElapsedMs = 0L
    private var totalBytesTransferred = 0L

    private val _diagnostics = MutableStateFlow(
        TransportDiagnostics(
            activeTransport = if (cronetEngine != null) TransportKind.CRONET else TransportKind.OKHTTP,
            cronetAvailable = cronetEngine != null
        )
    )
    val diagnostics: StateFlow<TransportDiagnostics> = _diagnostics.asStateFlow()

    val mediaHttpFactory: HttpDataSource.Factory = HealthScoredMediaHttpDataSourceFactory()

    private fun createCronetEngineSafely(): CronetEngine? {
        return runCatching {
            CronetEngine.Builder(appContext)
                .enableHttp2(true)
                .enableQuic(true)
                .enableBrotli(true)
                .setUserAgent(OkHttpDownloader.USER_AGENT)
                .setStoragePath(cronetCacheDir.absolutePath)
                .enableHttpCache(CronetEngine.Builder.HTTP_CACHE_DISK, CRONET_HTTP_CACHE_BYTES)
                .build()
        }.getOrNull()
    }

    fun shouldUseCronet(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (cronetEngine == null) return false
        return synchronized(lock) {
            if (okHttpCooldownUntilElapsedMs <= 0L) {
                true
            } else if (nowElapsedMs >= okHttpCooldownUntilElapsedMs) {
                // Cooldown elapsed: probe Cronet again cleanly.
                okHttpCooldownUntilElapsedMs = 0L
                consecutiveCronetFailures = 0
                true
            } else {
                false
            }
        }
    }

    fun recordTransferSuccess(
        transport: TransportKind,
        protocol: String = "",
        wasCached: Boolean = false,
        ttfbMs: Long = -1L,
        bytes: Long = 0L
    ) {
        if (ttfbMs >= 0L) {
            bandwidthMonitor.recordTtfbSample(ttfbMs)
        }
        val updated = synchronized(lock) {
            if (transport == TransportKind.CRONET) {
                consecutiveCronetFailures = 0
                okHttpCooldownUntilElapsedMs = 0L
            }
            if (bytes > 0L) {
                totalBytesTransferred += bytes
            }
            _diagnostics.value.copy(
                activeTransport = transport,
                lastProtocol = protocol.ifBlank { _diagnostics.value.lastProtocol },
                connectionReusedOrCached = wasCached,
                lastTtfbMs = if (ttfbMs >= 0L) ttfbMs else _diagnostics.value.lastTtfbMs,
                totalBytesTransferred = totalBytesTransferred
            )
        }
        _diagnostics.value = updated
    }

    /**
     * Records a failure on the active transport. HTTP 403/410 expired URLs or user cancellations do
     * not penalize Cronet transport health; only repeated genuine transport/network failures trip
     * the cooldown fallback to OkHttp.
     */
    fun recordTransportFailure(
        transport: TransportKind,
        category: TransportFailureCategory,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ) {
        val updated = synchronized(lock) {
            var nextActive = _diagnostics.value.activeTransport
            if (transport == TransportKind.CRONET && category.isTransportPenalizing()) {
                consecutiveCronetFailures++
                cronetTotalFailures++
                if (consecutiveCronetFailures >= FAILURE_THRESHOLD) {
                    okHttpCooldownUntilElapsedMs = nowElapsedMs + COOLDOWN_WINDOW_MS
                    fallbackSwitchCount++
                    nextActive = TransportKind.OKHTTP
                }
            }
            _diagnostics.value.copy(
                activeTransport = nextActive,
                cronetFailureCount = cronetTotalFailures,
                fallbackSwitchCount = fallbackSwitchCount,
                lastFailureCategory = category
            )
        }
        _diagnostics.value = updated
    }

    fun forceFallbackToOkHttpForCooldown(
        category: TransportFailureCategory = TransportFailureCategory.TRANSPORT_INIT_OR_QUIC,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ) {
        val updated = synchronized(lock) {
            okHttpCooldownUntilElapsedMs = nowElapsedMs + COOLDOWN_WINDOW_MS
            fallbackSwitchCount++
            _diagnostics.value.copy(
                activeTransport = TransportKind.OKHTTP,
                fallbackSwitchCount = fallbackSwitchCount,
                lastFailureCategory = category
            )
        }
        _diagnostics.value = updated
    }

    fun resetHealth() {
        val updated = synchronized(lock) {
            consecutiveCronetFailures = 0
            okHttpCooldownUntilElapsedMs = 0L
            _diagnostics.value.copy(
                activeTransport = if (cronetEngine != null) TransportKind.CRONET else TransportKind.OKHTTP,
                lastFailureCategory = TransportFailureCategory.NONE
            )
        }
        _diagnostics.value = updated
    }

    fun getHttpCacheSizeBytes(): Long {
        return runCatching {
            cronetCacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L) + downloader.getCacheSizeBytes()
    }

    fun clearHttpCaches() {
        downloader.clearHttpCache()
    }

    fun probeDownloadHeaders(url: String): DownloadProbeResult {
        val client = downloader.okHttpClient
        val headReq = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .header("Origin", DEFAULT_ORIGIN)
            .header("Referer", DEFAULT_REFERER)
            .build()

        runCatching {
            client.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 206) {
                    val acceptRanges = resp.header("Accept-Ranges").orEmpty()
                    val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val eTag = resp.header("ETag")
                    if (length > 0L) {
                        return DownloadProbeResult(
                            supportsRanges = acceptRanges.contains("bytes", ignoreCase = true),
                            contentLength = length,
                            eTag = eTag,
                            responseCode = resp.code,
                            transportUsed = TransportKind.OKHTTP
                        )
                    }
                }
            }
        }

        // Some YouTube CDN hosts disallow HEAD and require Range: bytes=0-0 probe.
        val rangeReq = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .header("Origin", DEFAULT_ORIGIN)
            .header("Referer", DEFAULT_REFERER)
            .header("Range", "bytes=0-0")
            .build()

        client.newCall(rangeReq).execute().use { resp ->
            val contentRange = resp.header("Content-Range")
            val totalFromRange = parseTotalLengthFromContentRange(contentRange)
            val fallbackLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val supportsRange = resp.code == 206 ||
                resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            return DownloadProbeResult(
                supportsRanges = supportsRange,
                contentLength = totalFromRange ?: fallbackLength,
                eTag = resp.header("ETag"),
                responseCode = resp.code,
                transportUsed = TransportKind.OKHTTP
            )
        }
    }

    @Throws(IOException::class)
    fun openDownloadStream(
        url: String,
        rangeStart: Long = 0L
    ): DownloadHttpStream {
        val engine = cronetEngine
        if (engine != null && shouldUseCronet()) {
            try {
                return openViaCronet(engine, url, rangeStart)
            } catch (e: IOException) {
                val category = classifyException(e)
                recordTransportFailure(TransportKind.CRONET, category)
                if (category == TransportFailureCategory.HTTP_EXPIRED_403_410) {
                    throw e
                }
            }
        }
        return openViaOkHttp(downloader.okHttpClient, url, rangeStart)
    }

    @Throws(IOException::class)
    private fun openViaCronet(
        engine: CronetEngine,
        url: String,
        rangeStart: Long
    ): DownloadHttpStream {
        val startMs = SystemClock.elapsedRealtime()
        val headersLatch = CountDownLatch(1)
        val responseInfoRef = AtomicReference<UrlResponseInfo?>(null)
        val failureRef = AtomicReference<Throwable?>(null)
        val queue = ArrayBlockingQueue<ChunkSignal>(64)
        val closed = AtomicBoolean(false)

        val callback = object : UrlRequest.Callback() {
            override fun onRedirectReceived(
                request: UrlRequest,
                info: UrlResponseInfo,
                newLocationUrl: String
            ) {
                if (closed.get()) {
                    request.cancel()
                } else {
                    request.followRedirect()
                }
            }

            override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) {
                responseInfoRef.set(info)
                headersLatch.countDown()
                if (!closed.get()) {
                    request.read(ByteBuffer.allocateDirect(64 * 1024))
                } else {
                    request.cancel()
                }
            }

            override fun onReadCompleted(
                request: UrlRequest,
                info: UrlResponseInfo,
                byteBuffer: ByteBuffer
            ) {
                if (closed.get()) {
                    request.cancel()
                    return
                }
                byteBuffer.flip()
                val copy = ByteArray(byteBuffer.remaining())
                byteBuffer.get(copy)
                queue.put(ChunkSignal.Data(copy))
                byteBuffer.clear()
                if (!closed.get()) {
                    request.read(byteBuffer)
                }
            }

            override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) {
                headersLatch.countDown()
                queue.offer(ChunkSignal.Eof)
            }

            override fun onFailed(
                request: UrlRequest,
                info: UrlResponseInfo?,
                error: CronetException
            ) {
                failureRef.set(IOException("Cronet request failed (${error.message ?: "unknown"})", error))
                headersLatch.countDown()
                queue.offer(ChunkSignal.Error(failureRef.get()!!))
            }

            override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) {
                val ex = IOException("Cronet request canceled")
                failureRef.compareAndSet(null, ex)
                headersLatch.countDown()
                queue.offer(ChunkSignal.Error(ex))
            }
        }

        val reqBuilder = engine.newUrlRequestBuilder(url, callback, cronetExecutor)
            .setHttpMethod("GET")
            .addHeader("User-Agent", OkHttpDownloader.USER_AGENT)
            .addHeader("Origin", DEFAULT_ORIGIN)
            .addHeader("Referer", DEFAULT_REFERER)
        if (rangeStart > 0L) {
            reqBuilder.addHeader("Range", "bytes=$rangeStart-")
        }
        val urlRequest = reqBuilder.build()
        urlRequest.start()

        val timeoutSec = downloader.timeoutSeconds.toLong().coerceIn(10L, 60L)
        if (!headersLatch.await(timeoutSec, TimeUnit.SECONDS)) {
            closed.set(true)
            urlRequest.cancel()
            throw IOException("Cronet response headers timed out")
        }

        failureRef.get()?.let { err ->
            closed.set(true)
            urlRequest.cancel()
            throw (err as? IOException) ?: IOException(err.message, err)
        }

        val info = responseInfoRef.get() ?: run {
            closed.set(true)
            urlRequest.cancel()
            throw IOException("Cronet returned empty response info")
        }

        val code = info.httpStatusCode
        if (code == 403 || code == 410 || code !in 200..299) {
            closed.set(true)
            urlRequest.cancel()
            throw HttpStatusIOException(code, "HTTP $code from media stream")
        }

        val headersMap = info.allHeaders
        val contentRange = firstHeaderCaseInsensitive(headersMap, "Content-Range")
        val contentLength = firstHeaderCaseInsensitive(headersMap, "Content-Length")?.toLongOrNull() ?: -1L
        val eTag = firstHeaderCaseInsensitive(headersMap, "ETag")
        val acceptRanges = firstHeaderCaseInsensitive(headersMap, "Accept-Ranges").orEmpty()
        val totalLength = parseTotalLengthFromContentRange(contentRange)
            ?: if (code == 200 && contentLength > 0L) contentLength else null

        val ttfb = SystemClock.elapsedRealtime() - startMs
        recordTransferSuccess(
            transport = TransportKind.CRONET,
            protocol = info.negotiatedProtocol.orEmpty(),
            wasCached = info.wasCached(),
            ttfbMs = ttfb
        )

        val stream = object : InputStream() {
            private var currentBuf: ByteArray = ByteArray(0)
            private var currentIdx = 0
            private var eofReached = false

            override fun read(): Int {
                val one = ByteArray(1)
                val count = read(one, 0, 1)
                return if (count <= 0) -1 else one[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                while (currentIdx >= currentBuf.size) {
                    if (eofReached) return -1
                    val next = queue.poll(timeoutSec, TimeUnit.SECONDS)
                        ?: throw IOException("Cronet stream read timed out")
                    when (next) {
                        is ChunkSignal.Data -> {
                            currentBuf = next.bytes
                            currentIdx = 0
                        }
                        ChunkSignal.Eof -> {
                            eofReached = true
                            return -1
                        }
                        is ChunkSignal.Error -> {
                            throw (next.error as? IOException) ?: IOException(next.error.message, next.error)
                        }
                    }
                }
                val toCopy = minOf(len, currentBuf.size - currentIdx)
                System.arraycopy(currentBuf, currentIdx, b, off, toCopy)
                currentIdx += toCopy
                return toCopy
            }

            override fun close() {
                if (closed.compareAndSet(false, true)) {
                    urlRequest.cancel()
                }
            }
        }

        return DownloadHttpStream(
            inputStream = stream,
            responseCode = code,
            contentLength = contentLength,
            totalLength = totalLength,
            eTag = eTag,
            supportsRanges = code == 206 || acceptRanges.contains("bytes", ignoreCase = true),
            transportUsed = TransportKind.CRONET,
            closeHandle = {
                if (closed.compareAndSet(false, true)) {
                    urlRequest.cancel()
                }
            }
        )
    }

    @Throws(IOException::class)
    private fun openViaOkHttp(
        client: OkHttpClient,
        url: String,
        rangeStart: Long
    ): DownloadHttpStream {
        val startMs = SystemClock.elapsedRealtime()
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .header("Origin", DEFAULT_ORIGIN)
            .header("Referer", DEFAULT_REFERER)
        if (rangeStart > 0L) {
            reqBuilder.header("Range", "bytes=$rangeStart-")
        }

        val response = client.newCall(reqBuilder.build()).execute()
        val code = response.code
        if (!response.isSuccessful && code != 206) {
            response.close()
            throw HttpStatusIOException(code, "HTTP $code from media stream")
        }

        val body = response.body ?: run {
            response.close()
            throw IOException("Empty HTTP response body")
        }

        val contentRange = response.header("Content-Range")
        val contentLength = response.header("Content-Length")?.toLongOrNull() ?: body.contentLength()
        val totalLength = parseTotalLengthFromContentRange(contentRange)
            ?: if (code == 200 && contentLength > 0L) contentLength else null
        val ttfb = SystemClock.elapsedRealtime() - startMs

        recordTransferSuccess(
            transport = TransportKind.OKHTTP,
            protocol = response.protocol.toString(),
            wasCached = response.cacheResponse != null,
            ttfbMs = ttfb
        )

        return DownloadHttpStream(
            inputStream = body.byteStream(),
            responseCode = code,
            contentLength = contentLength,
            totalLength = totalLength,
            eTag = response.header("ETag"),
            supportsRanges = code == 206 ||
                response.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true,
            transportUsed = TransportKind.OKHTTP,
            closeHandle = { response.close() }
        )
    }

    private inner class HealthScoredMediaHttpDataSourceFactory : HttpDataSource.Factory {
        private val defaultProps = HttpDataSource.RequestProperties().apply {
            set(DEFAULT_MEDIA_HEADERS)
        }

        private val okHttpFactory: OkHttpDataSource.Factory
            get() = OkHttpDataSource.Factory(downloader.okHttpClient)
                .setUserAgent(OkHttpDownloader.USER_AGENT)
                .setTransferListener(bandwidthMonitor)
                .setDefaultRequestProperties(DEFAULT_MEDIA_HEADERS)

        private val cronetFactory: CronetDataSource.Factory?
            get() = cronetEngine?.let { engine ->
                val timeoutMs = downloader.timeoutSeconds.coerceIn(10, 60) * 1000
                CronetDataSource.Factory(engine, cronetExecutor)
                    .setUserAgent(OkHttpDownloader.USER_AGENT)
                    .setConnectionTimeoutMs(timeoutMs)
                    .setReadTimeoutMs(timeoutMs)
                    .setResetTimeoutOnRedirects(true)
                    .setHandleSetCookieRequests(true)
                    .setTransferListener(bandwidthMonitor)
                    .setDefaultRequestProperties(DEFAULT_MEDIA_HEADERS)
            }

        override fun createDataSource(): HttpDataSource {
            val useCronet = shouldUseCronet()
            val cf = if (useCronet) cronetFactory else null
            return if (cf != null) {
                DiagnosticsHttpDataSource(
                    delegate = cf.createDataSource(),
                    fallbackFactory = { okHttpFactory.createDataSource() },
                    currentTransport = TransportKind.CRONET
                )
            } else {
                DiagnosticsHttpDataSource(
                    delegate = okHttpFactory.createDataSource(),
                    fallbackFactory = null,
                    currentTransport = TransportKind.OKHTTP
                )
            }
        }

        override fun setDefaultRequestProperties(
            defaultRequestProperties: MutableMap<String, String>
        ): HttpDataSource.Factory {
            defaultProps.clearAndSet(defaultRequestProperties)
            return this
        }
    }

    /**
     * Wraps the selected HttpDataSource to collect sanitized TTFB + byte stats and transparently
     * fall back to OkHttp on Cronet open errors without dropping the playback session.
     */
    private inner class DiagnosticsHttpDataSource(
        private var delegate: HttpDataSource,
        private val fallbackFactory: (() -> HttpDataSource)?,
        private var currentTransport: TransportKind
    ) : HttpDataSource {

        private var bytesThisOpen = 0L

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            delegate.addTransferListener(transferListener)
        }

        @Throws(HttpDataSource.HttpDataSourceException::class)
        override fun open(dataSpec: DataSpec): Long {
            val startMs = SystemClock.elapsedRealtime()
            bytesThisOpen = 0L
            return try {
                val len = delegate.open(dataSpec)
                val ttfb = SystemClock.elapsedRealtime() - startMs
                val proto = delegate.responseHeaders["x-protocol"]?.firstOrNull()
                    ?: if (currentTransport == TransportKind.CRONET) "h2/h3" else "http/1.1"
                recordTransferSuccess(
                    transport = currentTransport,
                    protocol = proto,
                    ttfbMs = ttfb
                )
                len
            } catch (e: HttpDataSource.HttpDataSourceException) {
                val category = classifyHttpDataSourceException(e)
                recordTransportFailure(currentTransport, category)
                val fallback = fallbackFactory
                if (currentTransport == TransportKind.CRONET &&
                    fallback != null &&
                    category != TransportFailureCategory.HTTP_EXPIRED_403_410
                ) {
                    runCatching { delegate.close() }
                    val ok = fallback()
                    delegate = ok
                    currentTransport = TransportKind.OKHTTP
                    val fallbackStart = SystemClock.elapsedRealtime()
                    val len = ok.open(dataSpec)
                    recordTransferSuccess(
                        transport = TransportKind.OKHTTP,
                        protocol = "http/1.1",
                        ttfbMs = SystemClock.elapsedRealtime() - fallbackStart
                    )
                    return len
                }
                throw e
            }
        }

        @Throws(HttpDataSource.HttpDataSourceException::class)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return try {
                val read = delegate.read(buffer, offset, length)
                if (read > 0) {
                    bytesThisOpen += read.toLong()
                }
                read
            } catch (e: HttpDataSource.HttpDataSourceException) {
                recordTransportFailure(currentTransport, classifyHttpDataSourceException(e))
                throw e
            }
        }

        override fun getUri() = delegate.uri

        override fun getResponseHeaders() = delegate.responseHeaders

        override fun getResponseCode() = delegate.responseCode

        @Throws(HttpDataSource.HttpDataSourceException::class)
        override fun close() {
            if (bytesThisOpen > 0L) {
                recordTransferSuccess(currentTransport, bytes = bytesThisOpen)
                bytesThisOpen = 0L
            }
            delegate.close()
        }

        override fun setRequestProperty(name: String, value: String) {
            delegate.setRequestProperty(name, value)
        }

        override fun clearRequestProperty(name: String) {
            delegate.clearRequestProperty(name)
        }

        override fun clearAllRequestProperties() {
            delegate.clearAllRequestProperties()
        }
    }

    private sealed class ChunkSignal {
        class Data(val bytes: ByteArray) : ChunkSignal()
        data object Eof : ChunkSignal()
        class Error(val error: Throwable) : ChunkSignal()
    }

    class HttpStatusIOException(
        val statusCode: Int,
        message: String
    ) : IOException(message)

    companion object {
        private const val CRONET_HTTP_CACHE_BYTES = 64L * 1024L * 1024L
        private const val FAILURE_THRESHOLD = 2
        private const val COOLDOWN_WINDOW_MS = 60_000L
        private const val DEFAULT_ORIGIN = "https://www.youtube.com"
        private const val DEFAULT_REFERER = "https://www.youtube.com/"

        private val DEFAULT_MEDIA_HEADERS = mapOf(
            "Origin" to DEFAULT_ORIGIN,
            "Referer" to DEFAULT_REFERER
        )

        fun parseTotalLengthFromContentRange(contentRange: String?): Long? {
            if (contentRange.isNullOrBlank()) return null
            val slashIdx = contentRange.lastIndexOf('/')
            if (slashIdx < 0 || slashIdx == contentRange.lastIndex) return null
            return contentRange.substring(slashIdx + 1).trim().toLongOrNull()
        }

        private fun firstHeaderCaseInsensitive(
            headers: Map<String, List<String>>,
            target: String
        ): String? {
            headers[target]?.firstOrNull()?.let { return it }
            return headers.entries.firstOrNull { it.key.equals(target, ignoreCase = true) }
                ?.value?.firstOrNull()
        }

        fun classifyHttpDataSourceException(e: Throwable): TransportFailureCategory {
            var cursor: Throwable? = e
            while (cursor != null) {
                if (cursor is HttpDataSource.InvalidResponseCodeException) {
                    return when (cursor.responseCode) {
                        403, 410 -> TransportFailureCategory.HTTP_EXPIRED_403_410
                        in 500..599 -> TransportFailureCategory.SERVER_5XX
                        else -> TransportFailureCategory.OTHER
                    }
                }
                cursor = cursor.cause
            }
            return classifyException(e)
        }

        fun classifyException(e: Throwable): TransportFailureCategory {
            if (e is HttpStatusIOException) {
                return when (e.statusCode) {
                    403, 410 -> TransportFailureCategory.HTTP_EXPIRED_403_410
                    in 500..599 -> TransportFailureCategory.SERVER_5XX
                    else -> TransportFailureCategory.OTHER
                }
            }
            val msg = e.message.orEmpty().lowercase()
            return when {
                msg.contains("403") || msg.contains("410") -> TransportFailureCategory.HTTP_EXPIRED_403_410
                msg.contains("timeout") || msg.contains("timed out") -> TransportFailureCategory.NETWORK_TIMEOUT
                msg.contains("reset") || msg.contains("broken pipe") ||
                    msg.contains("closed") || msg.contains("eof") ||
                    msg.contains("connection") -> TransportFailureCategory.SOCKET_DISCONNECT
                msg.contains("quic") || msg.contains("cronet") -> TransportFailureCategory.TRANSPORT_INIT_OR_QUIC
                else -> TransportFailureCategory.OTHER
            }
        }

        private fun TransportFailureCategory.isTransportPenalizing(): Boolean {
            return this == TransportFailureCategory.NETWORK_TIMEOUT ||
                this == TransportFailureCategory.SOCKET_DISCONNECT ||
                this == TransportFailureCategory.SERVER_5XX ||
                this == TransportFailureCategory.TRANSPORT_INIT_OR_QUIC
        }
    }
}
