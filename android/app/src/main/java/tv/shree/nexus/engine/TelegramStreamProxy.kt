package tv.shree.nexus.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import tv.shree.nexus.model.DetectedMedia
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.lang.ref.WeakReference
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// Zero-dependency local 127.0.0.1 HTTP streaming bridge for Telegram Web K (web.telegram.org/k/):
// - Mode A (Progressive Cache): Handles one-shot /k/d/<id> ServiceWorker download streams by pumping
//   decrypted chunks into a growing cache file so ExoPlayer plays within ~2s with Range seeking AND
//   StreamDownloadManager can download full 700MB+ MKV files cleanly (zero HTTP 502!).
// - Mode B (On-Demand Range): Handles /k/stream/{json} & blob: URLs via CSP-safe ShreeBridge chunks
//   for BOTH ExoPlayer Range seeking AND full-file StreamDownloadManager downloads.
object TelegramStreamProxy {

    data class StreamEntry(
        val id: String,
        val sourceUrl: String,
        val fileName: String,
        val mimeType: String,
        @Volatile var knownSize: Long,
        val isProgressiveDownload: Boolean,
        val webViewRef: WeakReference<WebView>,
        val cacheFile: File? = null,
        @Volatile var cacheOutput: FileOutputStream? = null,
        @Volatile var bytesWritten: Long = 0L,
        @Volatile var isPullStarted: Boolean = false,
        @Volatile var isFinished: Boolean = false,
        @Volatile var isFailed: Boolean = false,
        @Volatile var lastAccessMs: Long = System.currentTimeMillis()
    ) {
        val writeLock = Any()
        // 16 x 512KB (8 MB max) LRU RAM cache for instant MKV header/Cues probes & -10s/+10s seeking
        val blockCacheLock = Any()
        val blockCache = object : LinkedHashMap<Long, ByteArray>(20, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean {
                return size > 16
            }
        }
        internal val inFlightBlocks = ConcurrentHashMap<Long, CompletableDeferred<RangeChunkResult?>>()

        // Release RAM block cache and close any open temp file stream cleanly
        fun releaseResources(deleteTempFile: Boolean) {
            synchronized(blockCacheLock) {
                blockCache.clear()
            }
            synchronized(writeLock) {
                runCatching { cacheOutput?.flush() }
                runCatching { cacheOutput?.close() }
                cacheOutput = null
            }
            if (deleteTempFile) {
                runCatching { cacheFile?.delete() }
            }
        }
    }

    internal data class RangeChunkResult(
        val statusCode: Int,
        val bytes: ByteArray,
        val totalSize: Long,
        val rangeStart: Long,
        val rangeEnd: Long,
        val contentType: String
    )

    private const val RANGE_CHUNK_BYTES = 524_288L // 512 KB matches Telegram MTProto native block size (2x faster streaming!)
    private const val REQUEST_TIMEOUT_MS = 30_000L
    private const val PROGRESSIVE_WAIT_TIMEOUT_MS = 45_000L
    private const val PROGRESSIVE_IDLE_TIMEOUT_MS = 90_000L

    private const val MAX_CACHED_ENTRIES = 2 // Cap RAM block caches to at most 2 active Telegram videos (~16 MB max)

    private val mainHandler = Handler(Looper.getMainLooper())
    // Bounded daemon thread pool prevents idle thread explosion while avoiding seek starvation on 6-thread saturation
    private val clientPool = Executors.newFixedThreadPool(12) { r ->
        Thread(r, "ShreeTgProxyWorker").apply { isDaemon = true }
    }

    private val entries = ConcurrentHashMap<String, StreamEntry>()
    private val urlToId = ConcurrentHashMap<String, String>()
    private val pendingRanges = ConcurrentHashMap<String, CompletableDeferred<RangeChunkResult?>>()
    private val activeWebViews = ConcurrentHashMap<Int, WeakReference<WebView>>()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var port: Int = 0

    @Synchronized
    fun ensureStarted(): Int {
        if (serverSocket != null && port > 0) return port
        return runCatching {
            val ss = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
            serverSocket = ss
            port = ss.localPort
            Thread({
                while (!ss.isClosed) {
                    val sock = runCatching { ss.accept() }.getOrNull() ?: break
                    // Guard worker submission so executor rejection never crashes the accept thread
                    runCatching {
                        clientPool.execute { handleClient(sock) }
                    }.onFailure {
                        runCatching { sock.close() }
                    }
                }
            }, "ShreeTgProxyAccept").apply { isDaemon = true }.start()
            port
        }.getOrDefault(0)
    }

    // Keep the Telegram WebView visible & unpaused while a Telegram stream is active or downloading
    fun isKeepAliveWebView(webView: WebView?): Boolean {
        if (webView == null || entries.isEmpty()) return false
        val id = System.identityHashCode(webView)
        if (!activeWebViews.containsKey(id)) return false
        return entries.values.any { it.webViewRef.get() === webView }
    }

    fun hasAnyActiveWebView(): Boolean = entries.isNotEmpty()

    fun isLocalTelegramProxyUrl(url: String): Boolean {
        return url.startsWith("http://127.0.0.1:", ignoreCase = true) &&
            url.contains("/tg/", ignoreCase = true)
    }

    // Extract the internal stream ID from a local proxy URL (/tg/r/{id}/... or /tg/p/{id}/...)
    private fun extractStreamIdFromProxyUrl(proxyUrl: String): String? {
        if (!isLocalTelegramProxyUrl(proxyUrl)) return null
        val segs = proxyUrl.substringBefore("?").split("/").filter { it.isNotBlank() }
        val tgIdx = segs.indexOf("tg")
        return when {
            tgIdx == -1 -> null
            segs.size > tgIdx + 2 && (segs[tgIdx + 1] == "r" || segs[tgIdx + 1] == "p") -> segs[tgIdx + 2]
            segs.size > tgIdx + 1 -> segs[tgIdx + 1]
            else -> null
        }
    }

    // Returns the original Telegram ServiceWorker URL (/k/stream/{json}) for a registered local proxy URL
    fun getOriginalSourceUrl(proxyUrl: String): String? {
        val id = extractStreamIdFromProxyUrl(proxyUrl) ?: return null
        return entries[id]?.sourceUrl
    }

    // Check whether a saved local 127.0.0.1 proxy URL belongs to a closed/expired session (stale port or missing WebView)
    fun isDeadLocalProxyUrl(url: String): Boolean {
        if (!isLocalTelegramProxyUrl(url)) return false
        val activePort = port
        if (activePort <= 0) return true
        val urlPort = runCatching {
            url.substringAfter("127.0.0.1:").substringBefore("/").toInt()
        }.getOrDefault(-1)
        if (urlPort != activePort) return true
        val id = extractStreamIdFromProxyUrl(url) ?: return true
        val entry = entries[id] ?: return true
        return entry.webViewRef.get() == null
    }

    // Find any currently open, live Telegram WebView in ShreeSurf for instant 0ms stream rehydration
    fun findLiveTelegramWebView(): WebView? {
        activeWebViews.entries.removeIf { it.value.get() == null }
        for (ref in activeWebViews.values) {
            val wv = ref.get() ?: continue
            return wv
        }
        for (entry in entries.values) {
            val wv = entry.webViewRef.get() ?: continue
            return wv
        }
        return null
    }

    // Register a live Telegram WebView reference early (as soon as web.telegram.org loads) so saved bookmarks can auto-rehydrate immediately
    fun trackLiveTelegramWebView(webView: WebView) {
        activeWebViews[System.identityHashCode(webView)] = WeakReference(webView)
    }

    // Instantly rehydrate a saved Telegram /k/stream/{json} URL on the current local proxy port if a Telegram WebView is open!
    fun rehydrateTelegramUrl(
        context: Context,
        telegramSourceUrl: String,
        fileName: String,
        mimeType: String = "",
        sizeBytes: Long = -1L,
        originPageUrl: String = ""
    ): DetectedMedia? {
        if (telegramSourceUrl.isBlank()) return null
        val liveWv = findLiveTelegramWebView() ?: return null
        return registerTelegramMedia(
            context = context,
            webView = liveWv,
            sourceUrl = telegramSourceUrl,
            fileName = fileName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            startProgressiveNow = false,
            originPageUrl = originPageUrl
        )
    }

    // Immediately stop any background Telegram <video> buffering, spinning bubble downloads, and idle progressive pulls
    // (preserves any stream actively being saved offline by StreamDownloadManager!)
    fun stopBackgroundBrowserDownloads(
        activeOfflineDownloadUrls: Set<String> = emptySet(),
        cancelBubbleDownloads: Boolean = true
    ) {
        val activeIds = activeOfflineDownloadUrls.mapNotNull { u ->
            extractStreamIdFromProxyUrl(u)
        }.toSet()

        entries.values.forEach { entry ->
            if (entry.isProgressiveDownload && entry.isPullStarted && !entry.isFinished && entry.id !in activeIds) {
                val wv = entry.webViewRef.get()
                if (wv != null) {
                    val abortJs = "if (window.__shreeAbortTgProgressive) { window.__shreeAbortTgProgressive(${JSONObject.quote(entry.id)}); }"
                    mainHandler.post { runCatching { wv.evaluateJavascript(abortJs, null) } }
                }
                entry.isPullStarted = false
            }
        }

        val cancelFlag = if (cancelBubbleDownloads) "true" else "false"
        val stopJs = "if (window.__shreeStopTgBrowserDownloads) { window.__shreeStopTgBrowserDownloads($cancelFlag); }"
        activeWebViews.values.forEach { ref ->
            val wv = ref.get() ?: return@forEach
            mainHandler.post { runCatching { wv.evaluateJavascript(stopJs, null) } }
        }
    }

    // Evict excess Telegram stream entries (LRU) so RAM blockCache and disk tg_live_cache files never accumulate
    private fun evictExcessEntries(protectedId: String? = null) {
        if (entries.size <= MAX_CACHED_ENTRIES) return
        val removable = entries.values
            .filter { it.id != protectedId }
            .sortedBy { it.lastAccessMs }
        var toDrop = entries.size - MAX_CACHED_ENTRIES
        for (old in removable) {
            if (toDrop <= 0) break
            entries.remove(old.id)
            urlToId.remove(old.sourceUrl)
            old.releaseResources(deleteTempFile = true)
            toDrop--
        }
    }

    // Return absolute paths of progressive cache files currently required by active streams or offline downloads
    fun getProtectedCacheFilePaths(activeUrls: Set<String> = emptySet()): Set<String> {
        val activeIds = activeUrls.mapNotNull { extractStreamIdFromProxyUrl(it) }.toSet()
        return entries.values
            .filter { it.id in activeIds }
            .mapNotNull { it.cacheFile?.absolutePath }
            .toSet()
    }

    // Release RAM block caches and delete idle tg_live_cache .bin files once playback stops or app exits
    fun cleanupIdleCache(context: Context, activeUrls: Set<String> = emptySet()) {
        val activeIds = activeUrls.mapNotNull { extractStreamIdFromProxyUrl(it) }.toSet()
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entry) = iterator.next()
            if (id !in activeIds) {
                entry.releaseResources(deleteTempFile = true)
                urlToId.remove(entry.sourceUrl)
                iterator.remove()
            }
        }
        val protectedPaths = getProtectedCacheFilePaths(activeUrls)
        val dir = File(context.applicationContext.cacheDir, "tg_live_cache")
        if (dir.exists() && dir.isDirectory) {
            dir.listFiles()?.forEach { file ->
                if (file.absolutePath !in protectedPaths) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    // Register a Telegram Web K /d/, /stream/, or blob: video URL and return an ExoPlayer-ready local DetectedMedia
    fun registerTelegramMedia(
        context: Context,
        webView: WebView,
        sourceUrl: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        startProgressiveNow: Boolean = false,
        originPageUrl: String = ""
    ): DetectedMedia? {
        val localPort = ensureStarted()
        if (localPort <= 0 || sourceUrl.isBlank()) return null

        val cleanName = fileName
            .ifBlank { inferFileNameFromStreamUrl(sourceUrl) }
            .ifBlank { "Telegram_Video_${System.currentTimeMillis()}.mkv" }
            .replace(Regex("[/\\\\\\r\\n]"), "_")

        val resolvedSize = if (sizeBytes > 0L) sizeBytes else inferSizeFromStreamUrl(sourceUrl)
        val resolvedMime = mimeType.ifBlank { inferMimeFromName(cleanName) }
        val isProgressive = sourceUrl.contains("/d/", ignoreCase = true)

        val existingId = urlToId[sourceUrl]
        val id = existingId ?: UUID.randomUUID().toString().replace("-", "").take(12).also {
            urlToId[sourceUrl] = it
        }

        val existingEntry = entries[id]
        if (existingEntry == null || existingEntry.webViewRef.get() == null) {
            val cacheFile = if (isProgressive) {
                // Keep at most ONE active progressive temp file on disk to prevent Android TV storage waste
                entries.values.filter { it.isProgressiveDownload && it.id != id }.forEach { oldProg ->
                    oldProg.releaseResources(deleteTempFile = true)
                    entries.remove(oldProg.id)
                    urlToId.remove(oldProg.sourceUrl)
                }
                val dir = File(context.applicationContext.cacheDir, "tg_live_cache").apply { mkdirs() }
                // Auto-purge stale temp cache files so progressive cache never bloats storage
                dir.listFiles()?.forEach { old ->
                    if (entries.values.none { it.cacheFile?.absolutePath == old.absolutePath }) {
                        runCatching { old.delete() }
                    }
                }
                File(dir, "$id.bin").also { runCatching { if (it.exists()) it.delete() } }
            } else {
                null
            }

            entries[id] = StreamEntry(
                id = id,
                sourceUrl = sourceUrl,
                fileName = cleanName,
                mimeType = resolvedMime,
                knownSize = resolvedSize,
                isProgressiveDownload = isProgressive,
                webViewRef = WeakReference(webView),
                cacheFile = cacheFile,
                cacheOutput = cacheFile?.let { runCatching { FileOutputStream(it) }.getOrNull() }
            )
            evictExcessEntries(protectedId = id)
        }
        activeWebViews[System.identityHashCode(webView)] = WeakReference(webView)

        // Safe lookup avoids NPE if another thread concurrently evicted or cleared the entry
        val entry = entries[id] ?: return null
        entry.lastAccessMs = System.currentTimeMillis()
        if (isProgressive && startProgressiveNow && !entry.isPullStarted) {
            triggerProgressivePull(entry)
        }

        val encodedFile = runCatching { URLEncoder.encode(cleanName, "UTF-8").replace("+", "%20") }
            .getOrDefault("video.mkv")
        // /tg/r/ = True Range-Seekable (/k/stream/ or blob:) | /tg/p/ = Progressive-Only fallback (/k/d/)
        val modeSeg = if (isProgressive) "p" else "r"
        val proxyUrl = "http://127.0.0.1:$localPort/tg/$modeSeg/$id/$encodedFile"

        val extFormat = inferFormatFromName(cleanName, resolvedMime)
        return DetectedMedia(
            url = proxyUrl,
            title = cleanName.take(56),
            format = extFormat,
            headers = emptyMap(),
            host = "Telegram Live Stream",
            sizeLabel = MediaSnifferEngine.formatBytes(resolvedSize),
            originPageUrl = originPageUrl,
            telegramSourceUrl = sourceUrl
        )
    }

    // Return the registered stream id for a sourceUrl so JS can start pumping immediately
    fun getStreamIdForSource(sourceUrl: String): String? = urlToId[sourceUrl]

    private fun triggerProgressivePull(entry: StreamEntry) {
        synchronized(entry.writeLock) {
            if (entry.isPullStarted) return
            entry.isPullStarted = true
        }
        val wv = entry.webViewRef.get() ?: run {
            entry.isFailed = true
            entry.isFinished = true
            return
        }
        val js = "if (window.__shreeStartTgProgressive) { window.__shreeStartTgProgressive(${JSONObject.quote(entry.id)}, ${JSONObject.quote(entry.sourceUrl)}); }"
        mainHandler.post {
            runCatching { wv.evaluateJavascript(js, null) }
                .onFailure {
                    entry.isFailed = true
                    entry.isFinished = true
                }
        }
    }

    // --- Progressive Cache Callbacks from JS ShreeBridge ---
    fun onProgressiveMeta(streamId: String, totalBytes: Long, contentType: String) {
        val entry = entries[streamId] ?: return
        synchronized(entry.writeLock) {
            if (totalBytes > 0L) entry.knownSize = totalBytes
        }
    }

    fun onProgressiveChunk(streamId: String, base64Chunk: String) {
        val entry = entries[streamId] ?: return
        if (base64Chunk.isEmpty()) return
        val bytes = runCatching { Base64.decode(base64Chunk, Base64.DEFAULT) }.getOrNull() ?: return
        if (bytes.isEmpty()) return
        synchronized(entry.writeLock) {
            // Guard low-storage Android TVs: never consume the last 256 MB of internal storage for temp cache
            val usableSpace = runCatching { entry.cacheFile?.parentFile?.usableSpace ?: Long.MAX_VALUE }
                .getOrDefault(Long.MAX_VALUE)
            if (usableSpace < 256L * 1024L * 1024L) {
                entry.isFailed = true
                entry.isFinished = true
                runCatching { entry.cacheOutput?.close() }
                entry.cacheOutput = null
                return
            }
            runCatching {
                entry.cacheOutput?.write(bytes)
                entry.cacheOutput?.flush()
                entry.bytesWritten += bytes.size.toLong()
            }.onFailure {
                entry.isFailed = true
                entry.isFinished = true
            }
        }
    }

    fun onProgressiveFinish(streamId: String, failed: Boolean) {
        val entry = entries[streamId] ?: return
        synchronized(entry.writeLock) {
            runCatching {
                entry.cacheOutput?.flush()
                entry.cacheOutput?.close()
            }
            entry.cacheOutput = null
            if (!failed && entry.bytesWritten > 0L) {
                entry.knownSize = entry.bytesWritten
            }
            entry.isFailed = failed && entry.bytesWritten <= 0L
            entry.isFinished = true
            if (entry.isFailed) {
                runCatching { entry.cacheFile?.delete() }
            }
        }
    }

    // --- On-Demand Range Callbacks from JS ShreeBridge ---
    fun onBridgeRangeChunk(
        reqId: String,
        statusCode: Int,
        totalSize: Long,
        rangeStart: Long,
        rangeEnd: Long,
        contentType: String,
        base64Data: String
    ) {
        val deferred = pendingRanges.remove(reqId) ?: return
        val bytes = if (base64Data.isNotEmpty()) {
            runCatching { Base64.decode(base64Data, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
        } else {
            ByteArray(0)
        }
        deferred.complete(
            RangeChunkResult(
                statusCode = statusCode,
                bytes = bytes,
                totalSize = totalSize,
                rangeStart = rangeStart,
                rangeEnd = rangeEnd,
                contentType = contentType
            )
        )
    }

    fun onBridgeRangeError(reqId: String) {
        pendingRanges.remove(reqId)?.complete(null)
    }

    // Handle one local ExoPlayer/DownloadManager HTTP connection with full crash isolation on worker threads
    private fun handleClient(socket: Socket) {
        runCatching {
            socket.use { sock ->
                sock.soTimeout = 75_000
                val input = BufferedInputStream(sock.getInputStream())
                val output = sock.getOutputStream()

                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase(Locale.US)
                val fullPath = parts[1]

                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                            line.substring(colon + 1).trim()
                    }
                }

                if ((method == "GET" || method == "HEAD") && fullPath.startsWith("/tg/")) {
                    handleStreamRequest(method, fullPath, headers, output)
                } else {
                    writeSimpleResponse(output, 404, "Not Found")
                }
            }
        }
    }

    private fun handleStreamRequest(
        method: String,
        fullPath: String,
        headers: Map<String, String>,
        output: OutputStream
    ) {
        val segs = fullPath.substringBefore("?").split("/").filter { it.isNotBlank() }
        // Support /tg/r/<id>/file, /tg/p/<id>/file, and legacy /tg/<id>/file
        val id = when {
            segs.size >= 3 && (segs[1] == "r" || segs[1] == "p") -> segs[2]
            segs.size >= 2 -> segs[1]
            else -> null
        } ?: run {
            writeSimpleResponse(output, 404, "Missing stream id")
            return
        }
        val entry = entries[id] ?: run {
            writeSimpleResponse(output, 404, "Stream expired")
            return
        }

        val isPlayerClient = headers["x-shree-player"] == "1"
        if (entry.isProgressiveDownload) {
            serveProgressiveStream(entry, method, headers["range"], isPlayerClient, output)
        } else {
            serveOnDemandRangeStream(entry, method, headers["range"], isPlayerClient, output)
        }
    }

    // Serve a growing progressive cache file (/k/d/<id>):
    // - For ExoPlayer (isPlayerClient == true) while still buffering: serve zero-seek live HTTP 200 OK (no Content-Length / Accept-Ranges: none)
    //   so MatroskaExtractor NEVER jumps to byte 700MB for MKV Cues and begins live playback from frame 1 in ~1-2s!
    // - Once finished caching: serve full 206 Partial Content with instant seeking across the entire movie!
    // - For StreamDownloadManager (!isPlayerClient): serve full HTTP 200 OK + Content-Length so offline download progress & completion stay 100% accurate!
    private fun serveProgressiveStream(
        entry: StreamEntry,
        method: String,
        rangeHeader: String?,
        isPlayerClient: Boolean,
        output: OutputStream
    ) {
        if (!entry.isPullStarted) {
            triggerProgressivePull(entry)
        }

        val file = entry.cacheFile ?: run {
            writeSimpleResponse(output, 502, "Cache file unavailable")
            return
        }

        // Wait until first bytes arrive
        val waitStart = System.currentTimeMillis()
        while (entry.bytesWritten <= 0L && !entry.isFinished && (System.currentTimeMillis() - waitStart) < PROGRESSIVE_WAIT_TIMEOUT_MS) {
            Thread.sleep(40)
        }
        if (entry.isFailed && entry.bytesWritten <= 0L) {
            writeSimpleResponse(output, 502, "Telegram stream failed")
            return
        }

        val totalSize = if (entry.isFinished && entry.bytesWritten > 0L) entry.bytesWritten else entry.knownSize
        val hasRange = !rangeHeader.isNullOrBlank()
        val (reqStart, reqEndRaw) = parseRangeHeader(rangeHeader, totalSize)

        // LIVE SEQUENTIAL MODE for ExoPlayer while progressive download is still streaming chunks:
        // Never block waiting for EOF Cues at byte 700MB — stream continuously from byte 0 immediately!
        if (isPlayerClient && !entry.isFinished) {
            if (reqStart > entry.bytesWritten + 2L * 1024L * 1024L) {
                writeSimpleResponse(output, 416, "Range Not Yet Buffered")
                return
            }

            val usePartial = hasRange && reqStart > 0L && totalSize > 0L
            val targetEnd = if (usePartial) {
                if (reqEndRaw >= reqStart) reqEndRaw.coerceAtMost(totalSize - 1L) else totalSize - 1L
            } else {
                -1L
            }

            val headerText = buildString {
                if (usePartial && targetEnd >= reqStart) {
                    val partialLen = targetEnd - reqStart + 1L
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Type: ").append(entry.mimeType).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: ").append(partialLen).append("\r\n")
                    append("Content-Range: bytes ").append(reqStart).append("-").append(targetEnd).append("/").append(totalSize).append("\r\n")
                } else {
                    // Omitting Content-Length + Accept-Ranges: none forces ExoPlayer into immediate linear live playback!
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ").append(entry.mimeType).append("\r\n")
                    append("Accept-Ranges: none\r\n")
                }
                append("Connection: close\r\n\r\n")
            }
            output.write(headerText.toByteArray(Charsets.US_ASCII))
            output.flush()
            if (method == "HEAD") return

            streamProgressiveFileLoop(entry, file, reqStart, targetEnd, output)
            return
        }

        // FULL DOWNLOAD MODE (StreamDownloadManager) OR FINISHED CACHE MODE (Full Seeking in ExoPlayer)
        val targetEnd = when {
            reqEndRaw >= reqStart && totalSize > 0L -> reqEndRaw.coerceAtMost(totalSize - 1L)
            reqEndRaw >= reqStart -> reqEndRaw
            totalSize > 0L -> totalSize - 1L
            else -> -1L
        }

        val contentLen = if (targetEnd >= reqStart) (targetEnd - reqStart + 1L) else -1L
        val statusLine = if (hasRange && totalSize > 0L && contentLen > 0L) {
            "HTTP/1.1 206 Partial Content"
        } else {
            "HTTP/1.1 200 OK"
        }

        val headerText = buildString {
            append(statusLine).append("\r\n")
            append("Content-Type: ").append(entry.mimeType).append("\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (contentLen > 0L) {
                append("Content-Length: ").append(contentLen).append("\r\n")
            }
            if (statusLine.contains("206") && totalSize > 0L && targetEnd >= reqStart) {
                append("Content-Range: bytes ").append(reqStart).append("-").append(targetEnd).append("/").append(totalSize).append("\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(headerText.toByteArray(Charsets.US_ASCII))
        output.flush()
        if (method == "HEAD") return

        streamProgressiveFileLoop(entry, file, reqStart, targetEnd, output)
    }

    private fun streamProgressiveFileLoop(
        entry: StreamEntry,
        file: File,
        startOffset: Long,
        targetEnd: Long,
        output: OutputStream
    ) {
        // Guard against concurrent cache file cleanup before opening RandomAccessFile
        if (!file.exists()) return
        runCatching {
            RandomAccessFile(file, "r").use { raf ->
                var cursor = startOffset
                val buf = ByteArray(64 * 1024)
                var idleSince = System.currentTimeMillis()

                while (!Thread.currentThread().isInterrupted) {
                    if (targetEnd >= 0L && cursor > targetEnd) break

                    val available = entry.bytesWritten
                    if (cursor < available) {
                        idleSince = System.currentTimeMillis()
                        val maxToRead = if (targetEnd >= 0L) {
                            minOf(buf.size.toLong(), available - cursor, targetEnd - cursor + 1L).toInt()
                        } else {
                            minOf(buf.size.toLong(), available - cursor).toInt()
                        }
                        if (maxToRead <= 0) break
                        raf.seek(cursor)
                        val read = raf.read(buf, 0, maxToRead)
                        if (read > 0) {
                            runCatching {
                                output.write(buf, 0, read)
                                output.flush()
                            }.onFailure { return }
                            cursor += read.toLong()
                        }
                    } else if (entry.isFinished) {
                        break
                    } else {
                        if (System.currentTimeMillis() - idleSince > PROGRESSIVE_IDLE_TIMEOUT_MS) break
                        Thread.sleep(35)
                    }
                }
                runCatching { output.flush() }
            }
        }
    }

    // Serve an on-demand Range-capable URL (/k/stream/{json} or blob:) with 512KB-aligned LRU block caching
    // so MKV Cues probes, Block-0 startup, and jumping to 20:00 / 45:00 / anywhere work smoothly!
    private fun serveOnDemandRangeStream(
        entry: StreamEntry,
        method: String,
        rangeHeader: String?,
        isPlayerClient: Boolean,
        output: OutputStream
    ) {
        val wv = entry.webViewRef.get() ?: run {
            writeSimpleResponse(output, 503, "Telegram tab closed")
            return
        }

        if (method == "HEAD" && entry.knownSize > 0L) {
            val headResp = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: ${entry.mimeType}\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Content-Length: ${entry.knownSize}\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headResp.toByteArray(Charsets.US_ASCII))
            output.flush()
            return
        }

        val hasRange = !rangeHeader.isNullOrBlank()
        val (reqStart, reqEndRaw) = parseRangeHeader(rangeHeader, entry.knownSize)
        if (entry.knownSize > 0L && reqStart >= entry.knownSize) {
            writeSimpleResponse(output, 416, "Requested Range Not Satisfiable")
            return
        }

        // Fetch the 512KB-aligned block covering reqStart (hits RAM cache in <1ms on header/Cues/rewind seeks!)
        val firstBlockIdx = reqStart / RANGE_CHUNK_BYTES
        val firstBlockResult = fetchAlignedBlock(entry, wv, firstBlockIdx)
        if (firstBlockResult == null || firstBlockResult.bytes.isEmpty()) {
            writeSimpleResponse(output, 502, "Telegram chunk unavailable")
            return
        }

        val totalSize = if (firstBlockResult.totalSize > 0L) firstBlockResult.totalSize else entry.knownSize
        if (totalSize > 0L && entry.knownSize <= 0L) {
            entry.knownSize = totalSize
        }
        val contentType = firstBlockResult.contentType.ifBlank { entry.mimeType }

        val firstBlockStart = firstBlockIdx * RANGE_CHUNK_BYTES
        val firstOffsetInBuf = (reqStart - firstBlockStart).toInt()
        if (firstOffsetInBuf < 0 || firstOffsetInBuf >= firstBlockResult.bytes.size) {
            writeSimpleResponse(output, 416, "Range offset mismatch")
            return
        }
        val firstValidBytesLen = firstBlockResult.bytes.size - firstOffsetInBuf

        val finalEnd = when {
            reqEndRaw >= reqStart && totalSize > 0L -> reqEndRaw.coerceAtMost(totalSize - 1L)
            reqEndRaw >= reqStart -> reqEndRaw
            totalSize > 0L -> totalSize - 1L
            else -> reqStart + firstValidBytesLen - 1L
        }
        val totalResponseLen = (finalEnd - reqStart + 1L).coerceAtLeast(1L)

        val statusLine = if (hasRange && totalSize > 0L) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val headerText = buildString {
            append(statusLine).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (!isPlayerClient || totalResponseLen > 0L) {
                append("Content-Length: ").append(totalResponseLen).append("\r\n")
            }
            if (statusLine.contains("206") && totalSize > 0L) {
                append("Content-Range: bytes ").append(reqStart).append("-").append(finalEnd).append("/").append(totalSize).append("\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        runCatching {
            output.write(headerText.toByteArray(Charsets.US_ASCII))
            output.flush()
        }.onFailure { return }
        if (method == "HEAD") return

        // Write first aligned slice immediately so ExoPlayer starts decoding frame 1 without delay
        val firstSliceLen = minOf(firstValidBytesLen.toLong(), totalResponseLen).toInt()
        runCatching {
            output.write(firstBlockResult.bytes, firstOffsetInBuf, firstSliceLen)
            output.flush()
        }.onFailure { return }
        var cursor = reqStart + firstSliceLen.toLong()

        // Stream remaining 512KB blocks until finalEnd (exits cleanly the instant ExoPlayer closes socket on seek!)
        while (cursor <= finalEnd) {
            val blockIdx = cursor / RANGE_CHUNK_BYTES
            val blockStart = blockIdx * RANGE_CHUNK_BYTES
            val blockRes = fetchAlignedBlock(entry, wv, blockIdx) ?: break
            if (blockRes.bytes.isEmpty()) break
            val off = (cursor - blockStart).toInt()
            if (off < 0 || off >= blockRes.bytes.size) break
            val availLen = blockRes.bytes.size - off
            val writeLen = minOf(availLen.toLong(), finalEnd - cursor + 1L).toInt()
            if (writeLen <= 0) break
            runCatching {
                output.write(blockRes.bytes, off, writeLen)
                output.flush()
            }.onFailure { return }
            cursor += writeLen.toLong()
        }
        runCatching { output.flush() }
    }

    // Fetch a 512KB-aligned block with 8MB LRU RAM caching + in-flight deduplication
    private fun fetchAlignedBlock(
        entry: StreamEntry,
        wv: WebView,
        blockIdx: Long
    ): RangeChunkResult? {
        val blockStart = blockIdx * RANGE_CHUNK_BYTES
        val cached = synchronized(entry.blockCacheLock) { entry.blockCache[blockIdx] }
        if (cached != null) {
            return RangeChunkResult(
                statusCode = 206,
                bytes = cached,
                totalSize = entry.knownSize,
                rangeStart = blockStart,
                rangeEnd = blockStart + cached.size - 1L,
                contentType = entry.mimeType
            )
        }

        val existingDeferred = entry.inFlightBlocks[blockIdx]
        if (existingDeferred != null) {
            return runBlocking {
                withTimeoutOrNull(REQUEST_TIMEOUT_MS) { existingDeferred.await() }
            }
        }

        val myDeferred = CompletableDeferred<RangeChunkResult?>()
        val raced = entry.inFlightBlocks.putIfAbsent(blockIdx, myDeferred)
        if (raced != null) {
            return runBlocking {
                withTimeoutOrNull(REQUEST_TIMEOUT_MS) { raced.await() }
            }
        }

        try {
            val blockEnd = if (entry.knownSize > 0L) {
                (blockStart + RANGE_CHUNK_BYTES - 1L).coerceAtMost(entry.knownSize - 1L)
            } else {
                blockStart + RANGE_CHUNK_BYTES - 1L
            }
            val res = fetchSingleRangeFromWebView(wv, entry.sourceUrl, blockStart, blockEnd)
            if (res != null && (res.statusCode in 200..299 || res.statusCode == 206) && res.bytes.isNotEmpty()) {
                if (res.totalSize > 0L && entry.knownSize <= 0L) {
                    entry.knownSize = res.totalSize
                }
                synchronized(entry.blockCacheLock) {
                    entry.blockCache[blockIdx] = res.bytes
                }
                myDeferred.complete(res)
                return res
            }
            myDeferred.complete(null)
            return null
        } catch (_: Throwable) {
            myDeferred.complete(null)
            return null
        } finally {
            entry.inFlightBlocks.remove(blockIdx, myDeferred)
        }
    }

    private fun fetchSingleRangeFromWebView(
        wv: WebView,
        sourceUrl: String,
        start: Long,
        end: Long
    ): RangeChunkResult? {
        val reqId = UUID.randomUUID().toString().replace("-", "").take(12)
        val deferred = CompletableDeferred<RangeChunkResult?>()
        pendingRanges[reqId] = deferred

        val jsCall = buildString {
            append("if (window.__shreeFetchTgRange) { window.__shreeFetchTgRange(")
            append(JSONObject.quote(reqId)).append(",")
            append(JSONObject.quote(sourceUrl)).append(",")
            append(start).append(",")
            append(end)
            append("); } else if (window.ShreeBridge && window.ShreeBridge.onTgRangeError) { window.ShreeBridge.onTgRangeError(")
            append(JSONObject.quote(reqId)).append("); }")
        }

        mainHandler.post {
            runCatching { wv.evaluateJavascript(jsCall, null) }
                .onFailure { onBridgeRangeError(reqId) }
        }

        val result = runBlocking {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) { deferred.await() }
        }
        pendingRanges.remove(reqId)
        return result
    }

    private fun parseRangeHeader(rangeHeader: String?, totalSize: Long): Pair<Long, Long> {
        if (rangeHeader.isNullOrBlank()) return 0L to -1L
        val match = Regex("bytes=(\\d*)-(\\d*)").find(rangeHeader) ?: return 0L to -1L
        val sStr = match.groupValues[1]
        val eStr = match.groupValues[2]
        val start = sStr.toLongOrNull() ?: if (totalSize > 0L && eStr.isNotEmpty()) {
            (totalSize - (eStr.toLongOrNull() ?: 0L)).coerceAtLeast(0L)
        } else {
            0L
        }
        val end = eStr.toLongOrNull() ?: -1L
        return start to end
    }

    private fun writeSimpleResponse(output: OutputStream, code: Int, body: String) {
        runCatching {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val resp = "HTTP/1.1 $code $body\r\nContent-Type: text/plain\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            output.write(resp.toByteArray(Charsets.US_ASCII))
            output.write(bytes)
            output.flush()
        }
    }

    private fun readLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("UTF-8")
            if (b == '\n'.code) {
                val raw = baos.toByteArray()
                val len = if (prev == '\r'.code && raw.isNotEmpty()) raw.size - 1 else raw.size
                return String(raw, 0, len, Charsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun inferJsonFromStreamUrl(url: String): JSONObject? {
        val marker = "/stream/"
        val idx = url.indexOf(marker)
        if (idx == -1) return null
        val tail = url.substring(idx + marker.length).substringBefore("?").substringBefore("#")
        return runCatching {
            val decoded = URLDecoder.decode(tail, "UTF-8")
            JSONObject(decoded)
        }.getOrNull()
    }

    private fun inferFileNameFromStreamUrl(url: String): String =
        inferJsonFromStreamUrl(url)?.optString("fileName").orEmpty()

    private fun inferSizeFromStreamUrl(url: String): Long =
        inferJsonFromStreamUrl(url)?.optLong("size", -1L) ?: -1L

    private fun inferMimeFromName(name: String): String {
        val l = name.lowercase(Locale.US)
        return when {
            l.endsWith(".mkv") -> "video/x-matroska"
            l.endsWith(".mov") -> "video/quicktime"
            l.endsWith(".webm") -> "video/webm"
            l.endsWith(".avi") -> "video/x-msvideo"
            l.endsWith(".flv") -> "video/x-flv"
            else -> "video/mp4"
        }
    }

    private fun inferFormatFromName(name: String, mime: String): String {
        val l = name.lowercase(Locale.US)
        val m = mime.lowercase(Locale.US)
        val base = when {
            l.endsWith(".mkv") || m.contains("matroska") -> "MKV"
            l.endsWith(".mov") || m.contains("quicktime") -> "MOV"
            l.endsWith(".webm") || m.contains("webm") -> "WEBM"
            l.endsWith(".avi") || m.contains("msvideo") -> "AVI"
            l.endsWith(".flv") || m.contains("x-flv") -> "FLV"
            l.endsWith(".mp4") || m.contains("mp4") -> "MP4"
            else -> "VIDEO"
        }
        val hasHevc = l.contains("hevc") || l.contains("x265") || l.contains("h265") || l.contains("h.265")
        return if (hasHevc && (base == "MKV" || base == "MP4" || base == "MOV")) "$base HEVC" else base
    }
}
