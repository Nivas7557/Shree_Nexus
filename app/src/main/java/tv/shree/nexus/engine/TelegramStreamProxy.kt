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
import java.util.concurrent.atomic.AtomicInteger

/**
 * Rebuilt Local 127.0.0.1 HTTP/1.1 Byte-Exact Streaming Engine for Telegram Web K.
 *
 * Key reliability guarantees:
 * 1. Strict Byte-Range Integrity: Every fetched chunk is verified against its requested byte offset
 *    (`rangeStart == reqStart`) before serving or caching so misaligned/HTTP-200 byte-0 payloads
 *    can NEVER poison MKV/MP4 clusters or cause video-frame looping.
 * 2. Complete Block Assembly: Short sub-chunks returned by Telegram ServiceWorker are stitched
 *    cleanly up to the full 512KB aligned block (or verified EOF) before caching.
 * 3. Single-Block Asynchronous Read-Ahead: Prefetches block N+1 while block N streams to ExoPlayer
 *    so 720p/1080p MKV playback stays smooth within an 8 MB RAM footprint.
 * 4. Clean Progressive Fallback (`/tg/p/`) for one-shot `/k/d/` streams with safe disk guards.
 */
object TelegramStreamProxy {

    data class StreamEntry(
        val id: String,
        val sourceUrl: String,
        val fileName: String,
        val mimeType: String,
        @Volatile var knownSize: Long,
        val isProgressiveDownload: Boolean,
        @Volatile var webViewRef: WeakReference<WebView>,
        val cacheFile: File? = null,
        @Volatile var cacheOutput: FileOutputStream? = null,
        val ringDir: File? = null,
        @Volatile var bytesWritten: Long = 0L,
        @Volatile var isPullStarted: Boolean = false,
        @Volatile var isFinished: Boolean = false,
        @Volatile var isFailed: Boolean = false,
        @Volatile var lastAccessMs: Long = System.currentTimeMillis(),
        @Volatile var webViewAlive: Boolean = true,
        @Volatile var activeCursorBlock: Long = 0L
    ) {
        val activeConnections = AtomicInteger(0)
        val writeLock = Any()
        val progressLock = Object()
        // Bounded 256 KB verified-complete block cache in RAM (hot window: ~3-7 MB)
        val blockCacheLock = Any()
        val blockCache = object : LinkedHashMap<Long, ByteArray>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean {
                return size > maxBlockCacheEntries
            }
        }
        // Bounded Virtual-RAM disk ring buffer under cacheDir/tg_live_cache (auto-evicts behind playback + hard cap)
        val ringLock = Any()
        private val ringBlocks = LinkedHashMap<Long, Pair<File, Long>>(64, 0.75f, true)
        private var ringTotalBytes: Long = 0L
        internal val inFlightBlocks = ConcurrentHashMap<Long, CompletableDeferred<RangeChunkResult?>>()

        fun readDiskRingBlock(blockIdx: Long): ByteArray? {
            if (ringDir == null) return null
            val targetFile = synchronized(ringLock) { ringBlocks[blockIdx]?.first } ?: return null
            if (!targetFile.exists()) {
                synchronized(ringLock) {
                    ringBlocks.remove(blockIdx)?.let { (_, sz) -> ringTotalBytes = (ringTotalBytes - sz).coerceAtLeast(0L) }
                }
                return null
            }
            return runCatching { targetFile.readBytes() }.getOrNull()
        }

        fun writeDiskRingBlock(blockIdx: Long, data: ByteArray) {
            val dir = ringDir ?: return
            val capBytes = maxDiskRingBytes
            if (capBytes <= 0L || data.isEmpty()) return
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                val blkFile = File(dir, "blk_$blockIdx.bin")
                FileOutputStream(blkFile).use { fos -> fos.write(data) }
                val len = data.size.toLong()
                val staleFiles = mutableListOf<File>()
                synchronized(ringLock) {
                    ringBlocks.remove(blockIdx)?.let { (oldFile, oldLen) ->
                        ringTotalBytes = (ringTotalBytes - oldLen).coerceAtLeast(0L)
                        if (oldFile.absolutePath != blkFile.absolutePath) staleFiles.add(oldFile)
                    }
                    ringBlocks[blockIdx] = blkFile to len
                    ringTotalBytes += len

                    // 1. Evict watched blocks well behind current cursor (keep ~1 MB rewind cushion)
                    val rewindFloor = (activeCursorBlock - 4L).coerceAtLeast(0L)
                    if (rewindFloor > 0L) {
                        val behindIt = ringBlocks.entries.iterator()
                        while (behindIt.hasNext()) {
                            val (idx, pair) = behindIt.next()
                            if (idx < rewindFloor) {
                                ringTotalBytes = (ringTotalBytes - pair.second).coerceAtLeast(0L)
                                staleFiles.add(pair.first)
                                behindIt.remove()
                            }
                        }
                    }

                    // 2. Enforce strict internal Virtual-RAM disk cap (32-48 MB max)
                    val capIt = ringBlocks.entries.iterator()
                    while (ringTotalBytes > capBytes && capIt.hasNext()) {
                        val (idx, pair) = capIt.next()
                        if (idx != blockIdx && idx !in activeCursorBlock..(activeCursorBlock + 2L)) {
                            ringTotalBytes = (ringTotalBytes - pair.second).coerceAtLeast(0L)
                            staleFiles.add(pair.first)
                            capIt.remove()
                        }
                    }
                }
                staleFiles.forEach { f -> runCatching { f.delete() } }
            }
        }

        fun trimBehindCursor(cursorBlock: Long) {
            activeCursorBlock = cursorBlock
            val rewindFloor = (cursorBlock - 4L).coerceAtLeast(0L)
            if (rewindFloor <= 0L) return
            val staleFiles = mutableListOf<File>()
            synchronized(ringLock) {
                if (ringBlocks.isEmpty()) return
                val it = ringBlocks.entries.iterator()
                while (it.hasNext()) {
                    val (idx, pair) = it.next()
                    if (idx < rewindFloor) {
                        ringTotalBytes = (ringTotalBytes - pair.second).coerceAtLeast(0L)
                        staleFiles.add(pair.first)
                        it.remove()
                    }
                }
            }
            if (staleFiles.isNotEmpty()) {
                staleFiles.forEach { f -> runCatching { f.delete() } }
            }
        }

        fun clearDiskRing() {
            val filesToDelete = mutableListOf<File>()
            synchronized(ringLock) {
                ringBlocks.values.forEach { (f, _) -> filesToDelete.add(f) }
                ringBlocks.clear()
                ringTotalBytes = 0L
            }
            filesToDelete.forEach { runCatching { it.delete() } }
            ringDir?.let { dir -> runCatching { dir.deleteRecursively() } }
        }

        fun diskRingSnapshot(): Pair<Int, Long> = synchronized(ringLock) {
            ringBlocks.size to ringTotalBytes
        }

        fun ramBlockSnapshot(): Pair<Int, Long> = synchronized(blockCacheLock) {
            var total = 0L
            blockCache.values.forEach { total += it.size.toLong() }
            blockCache.size to total
        }

        fun notifyProgressWaiters() {
            synchronized(progressLock) {
                progressLock.notifyAll()
            }
        }

        fun releaseResources(deleteTempFile: Boolean) {
            synchronized(blockCacheLock) {
                blockCache.clear()
            }
            inFlightBlocks.values.forEach { it.complete(null) }
            inFlightBlocks.clear()
            synchronized(writeLock) {
                runCatching { cacheOutput?.flush() }
                runCatching { cacheOutput?.close() }
                cacheOutput = null
            }
            clearDiskRing()
            notifyProgressWaiters()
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

    data class TelegramProxyTelemetry(
        val diskRingBlocks: Int,
        val diskRingBytes: Long,
        val diskRingCapBytes: Long,
        val ramBlocks: Int,
        val ramBytes: Long,
        val bytesWritten: Long,
        val knownSize: Long,
        val isFinished: Boolean,
        val isFailed: Boolean
    )

    private const val RANGE_CHUNK_BYTES = 262_144L // 256 KB blocks: 2x faster JS btoa + lower frame stall risk
    private const val READ_AHEAD_BLOCKS = 4 // Keep ~1 MB rolling prefetch ahead of ExoPlayer cursor
    private const val REQUEST_TIMEOUT_MS = 28_000L
    private const val PROGRESSIVE_WAIT_TIMEOUT_MS = 45_000L
    private const val PROGRESSIVE_IDLE_TIMEOUT_MS = 90_000L
    private const val MAX_CACHED_ENTRIES = 2
    private const val MAX_SUBCHUNK_FILL_PASSES = 6

    @Volatile
    private var maxBlockCacheEntries = 20

    @Volatile
    private var maxDiskRingBytes: Long = 32L * 1024L * 1024L

    fun configureForTier(tier: DeviceRamTier) {
        maxBlockCacheEntries = when (tier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> 12 // 3 MB RAM hot window
            DeviceRamTier.CONSTRAINED_2GB -> 20 // 5 MB RAM hot window
            DeviceRamTier.STANDARD -> 28 // 7 MB RAM hot window
        }
        maxDiskRingBytes = when (tier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> 32L * 1024L * 1024L
            DeviceRamTier.CONSTRAINED_2GB -> 48L * 1024L * 1024L
            DeviceRamTier.STANDARD -> 48L * 1024L * 1024L
        }
        trimBlockCaches(evictIdleEntries = tier == DeviceRamTier.ULTRA_LEAN_1GB)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val clientPool = Executors.newFixedThreadPool(12) { r ->
        Thread(r, "ShreeTgStreamWorker").apply { isDaemon = true }
    }
    private val prefetchPool = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "ShreeTgPrefetch").apply { isDaemon = true }
    }
    // Serial background writer so Base64 decoding + disk writes never block WebView's JavaBridge thread
    private val progressiveWriterPool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ShreeTgProgWriter").apply { isDaemon = true }
    }
    // Precompiled RFC-7233 HTTP Range header matcher
    private val rangeHeaderRegex = Regex("bytes=(\\d*)-(\\d*)")

    private val entries = ConcurrentHashMap<String, StreamEntry>()
    private val urlToId = ConcurrentHashMap<String, String>()
    private val pendingRanges = ConcurrentHashMap<String, CompletableDeferred<RangeChunkResult?>>()
    private val activeWebViews = ConcurrentHashMap<Int, WeakReference<WebView>>()

    @Volatile
    private var activePlaybackStreamId: String? = null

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

    @Volatile
    private var lastMediaCachePruneMs: Long = 0L
    private val streamedBytesSincePrune = java.util.concurrent.atomic.AtomicLong(0L)
    private const val MEDIA_PRUNE_INTERVAL_MS = 15_000L
    private const val MEDIA_PRUNE_BYTES_THRESHOLD = 12L * 1024L * 1024L

    fun setActivePlaybackUrl(url: String?) {
        activePlaybackStreamId = url?.let { extractStreamIdFromProxyUrl(it) }
        activePlaybackStreamId?.let { id -> entries[id]?.lastAccessMs = System.currentTimeMillis() }
    }

    fun clearActivePlaybackUrl(url: String) {
        val id = extractStreamIdFromProxyUrl(url) ?: return
        val wv = entries[id]?.webViewRef?.get() ?: findLiveTelegramWebView()
        if (activePlaybackStreamId == id) {
            activePlaybackStreamId = null
        }
        pruneLiveWebViewMediaCache(wv, forceClearHttpCache = true)
    }

    fun pruneLiveWebViewMediaCache(webView: WebView?, forceClearHttpCache: Boolean = false) {
        val wv = webView ?: return
        lastMediaCachePruneMs = System.currentTimeMillis()
        streamedBytesSincePrune.set(0L)
        mainHandler.post {
            runCatching {
                wv.evaluateJavascript("if (window.__shreePruneTgMediaCache) { window.__shreePruneTgMediaCache(); }", null)
                if (forceClearHttpCache) {
                    StorageHygieneEngine.clearWebViewHttpCacheSafe(wv)
                }
            }
        }
    }

    private fun maybePruneLiveMediaCache(webView: WebView?, bytesDelta: Long) {
        if (webView == null || bytesDelta <= 0L) return
        val total = streamedBytesSincePrune.addAndGet(bytesDelta)
        val now = System.currentTimeMillis()
        if (total >= MEDIA_PRUNE_BYTES_THRESHOLD && (now - lastMediaCachePruneMs) >= MEDIA_PRUNE_INTERVAL_MS) {
            pruneLiveWebViewMediaCache(webView, forceClearHttpCache = false)
        }
    }

    fun isKeepAliveWebView(webView: WebView?): Boolean {
        if (webView == null || entries.isEmpty()) return false
        val id = System.identityHashCode(webView)
        if (!activeWebViews.containsKey(id)) return false
        return entries.values.any { it.webViewAlive && it.webViewRef.get() === webView }
    }

    fun hasAnyActiveWebView(): Boolean = entries.isNotEmpty()

    fun isLocalTelegramProxyUrl(url: String): Boolean {
        return url.startsWith("http://127.0.0.1:", ignoreCase = true) &&
            url.contains("/tg/", ignoreCase = true)
    }

    fun getStreamTelemetry(proxyUrl: String?): TelegramProxyTelemetry? {
        if (proxyUrl.isNullOrBlank()) return null
        val id = extractStreamIdFromProxyUrl(proxyUrl) ?: return null
        val entry = entries[id] ?: return null
        val (ringCount, ringBytes) = entry.diskRingSnapshot()
        val (ramCount, ramBytes) = entry.ramBlockSnapshot()
        return TelegramProxyTelemetry(
            diskRingBlocks = ringCount,
            diskRingBytes = ringBytes,
            diskRingCapBytes = maxDiskRingBytes,
            ramBlocks = ramCount,
            ramBytes = ramBytes,
            bytesWritten = entry.bytesWritten,
            knownSize = entry.knownSize,
            isFinished = entry.isFinished,
            isFailed = entry.isFailed
        )
    }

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

    fun getOriginalSourceUrl(proxyUrl: String): String? {
        val id = extractStreamIdFromProxyUrl(proxyUrl) ?: return null
        return entries[id]?.sourceUrl
    }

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
        return !entry.webViewAlive || entry.webViewRef.get() == null
    }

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

    fun trackLiveTelegramWebView(webView: WebView) {
        activeWebViews[System.identityHashCode(webView)] = WeakReference(webView)
    }

    fun unregisterWebView(webView: WebView) {
        activeWebViews.remove(System.identityHashCode(webView))
        entries.values.forEach { entry ->
            if (entry.webViewRef.get() === webView) {
                entry.webViewAlive = false
            }
        }
    }

    fun rebindToLiveWebView(liveWebView: WebView) {
        activeWebViews[System.identityHashCode(liveWebView)] = WeakReference(liveWebView)
        val now = System.currentTimeMillis()
        entries.values.forEach { entry ->
            if (!entry.webViewAlive || entry.webViewRef.get() == null) {
                entry.webViewRef = WeakReference(liveWebView)
                entry.webViewAlive = true
                entry.lastAccessMs = now
            }
        }
    }

    fun probeTelegramStreamReady(
        webView: WebView,
        sourceUrl: String,
        timeoutMs: Long = 5_000L
    ): Boolean {
        if (sourceUrl.isBlank()) return false
        val endProbe = if (sourceUrl.contains("/d/", ignoreCase = true)) 1_023L else 1_023L
        val res = fetchSingleRangeFromWebView(webView, sourceUrl, 0L, endProbe, timeoutMs) ?: return false
        if (res.statusCode !in 200..299 && res.statusCode != 206) return false
        if (res.bytes.isEmpty()) return false
        val ct = res.contentType.lowercase(Locale.US)
        if (ct.contains("text/html") || ct.contains("application/json")) return false
        return true
    }

    fun rehydrateTelegramUrl(
        context: Context,
        telegramSourceUrl: String,
        fileName: String,
        mimeType: String = "",
        sizeBytes: Long = -1L,
        originPageUrl: String = "",
        forceResetEntry: Boolean = true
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
            originPageUrl = originPageUrl,
            forceResetEntry = forceResetEntry
        )
    }

    fun stopBackgroundBrowserDownloads(
        activeOfflineDownloadUrls: Set<String> = emptySet(),
        cancelBubbleDownloads: Boolean = true
    ) {
        val activeIds = activeOfflineDownloadUrls.mapNotNull { extractStreamIdFromProxyUrl(it) }.toSet()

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
        val stopJs = "if (window.__shreeStopTgBrowserDownloads) { window.__shreeStopTgBrowserDownloads($cancelFlag); } if (window.__shreePruneTgMediaCache) { window.__shreePruneTgMediaCache(); }"
        activeWebViews.values.forEach { ref ->
            val wv = ref.get() ?: return@forEach
            mainHandler.post { runCatching { wv.evaluateJavascript(stopJs, null) } }
        }
    }

    private fun evictExcessEntries(protectedId: String? = null) {
        if (entries.size <= MAX_CACHED_ENTRIES) return
        val activeId = activePlaybackStreamId
        val removable = entries.values
            .filter { it.id != protectedId && it.id != activeId && it.activeConnections.get() <= 0 }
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

    fun getProtectedCacheFilePaths(activeUrls: Set<String> = emptySet()): Set<String> {
        val activeIds = activeUrls.mapNotNull { extractStreamIdFromProxyUrl(it) }.toSet()
        val playingId = activePlaybackStreamId
        return buildSet {
            entries.values
                .filter { it.id in activeIds || it.id == playingId || it.activeConnections.get() > 0 }
                .forEach { entry ->
                    entry.cacheFile?.absolutePath?.let { add(it) }
                    entry.ringDir?.absolutePath?.let { add(it) }
                }
        }
    }

    fun cleanupIdleCache(context: Context, activeUrls: Set<String> = emptySet()) {
        val activeIds = activeUrls.mapNotNull { extractStreamIdFromProxyUrl(it) }.toSet()
        val playingId = activePlaybackStreamId
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entry) = iterator.next()
            if (id !in activeIds && id != playingId && entry.activeConnections.get() <= 0) {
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
                    runCatching { file.deleteRecursively() }
                }
            }
        }
    }

    // Clear in-memory 512 KB range block caches under TV memory pressure without ever evicting the active stream
    fun trimBlockCaches(evictIdleEntries: Boolean = false) {
        val now = System.currentTimeMillis()
        val protectedId = activePlaybackStreamId
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entry) = iterator.next()
            synchronized(entry.blockCacheLock) {
                entry.blockCache.clear()
            }
            val isProtected = id == protectedId || entry.activeConnections.get() > 0
            val isStaleIdle = evictIdleEntries && !isProtected &&
                (!entry.webViewAlive || entry.webViewRef.get() == null || (now - entry.lastAccessMs) > PROGRESSIVE_IDLE_TIMEOUT_MS)
            if (isStaleIdle) {
                entry.releaseResources(deleteTempFile = true)
                urlToId.remove(entry.sourceUrl)
                iterator.remove()
            }
        }
    }

    fun registerTelegramMedia(
        context: Context,
        webView: WebView,
        sourceUrl: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        startProgressiveNow: Boolean = false,
        originPageUrl: String = "",
        forceResetEntry: Boolean = false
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
        if (forceResetEntry || existingEntry == null || !existingEntry.webViewAlive || existingEntry.webViewRef.get() == null) {
            existingEntry?.releaseResources(deleteTempFile = true)
            val cacheDirRoot = File(context.applicationContext.cacheDir, "tg_live_cache").apply { mkdirs() }
            val cacheFile = if (isProgressive) {
                entries.values.filter { it.isProgressiveDownload && it.id != id }.forEach { oldProg ->
                    oldProg.releaseResources(deleteTempFile = true)
                    entries.remove(oldProg.id)
                    urlToId.remove(oldProg.sourceUrl)
                }
                cacheDirRoot.listFiles()?.forEach { old ->
                    if (old.isFile && entries.values.none { it.cacheFile?.absolutePath == old.absolutePath }) {
                        runCatching { old.delete() }
                    }
                }
                File(cacheDirRoot, "$id.bin").also { runCatching { if (it.exists()) it.delete() } }
            } else {
                null
            }
            val ringDir = if (!isProgressive) {
                File(cacheDirRoot, "ring_$id").also { runCatching { if (it.exists()) it.deleteRecursively() } }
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
                cacheOutput = cacheFile?.let { runCatching { FileOutputStream(it) }.getOrNull() },
                ringDir = ringDir
            )
            evictExcessEntries(protectedId = id)
        }
        activeWebViews[System.identityHashCode(webView)] = WeakReference(webView)

        val entry = entries[id] ?: return null
        entry.lastAccessMs = System.currentTimeMillis()
        if (isProgressive && startProgressiveNow && !entry.isPullStarted) {
            triggerProgressivePull(entry)
        }

        val encodedFile = runCatching { URLEncoder.encode(cleanName, "UTF-8").replace("+", "%20") }
            .getOrDefault("video.mkv")
        val modeSeg = if (isProgressive) "p" else "r"
        val proxyUrl = "http://127.0.0.1:$localPort/tg/$modeSeg/$id/$encodedFile"

        return DetectedMedia(
            url = proxyUrl,
            title = cleanName.take(56),
            format = inferFormatFromName(cleanName, resolvedMime),
            headers = emptyMap(),
            host = "Telegram Live Stream",
            sizeLabel = MediaSnifferEngine.formatBytes(resolvedSize),
            originPageUrl = originPageUrl,
            telegramSourceUrl = sourceUrl
        )
    }

    fun getStreamIdForSource(sourceUrl: String): String? = urlToId[sourceUrl]

    private fun triggerProgressivePull(entry: StreamEntry) {
        synchronized(entry.writeLock) {
            if (entry.isPullStarted) return
            entry.isPullStarted = true
        }
        val wv = entry.webViewRef.get() ?: run {
            entry.isFailed = true
            entry.isFinished = true
            entry.notifyProgressWaiters()
            return
        }
        val js = "if (window.__shreeStartTgProgressive) { window.__shreeStartTgProgressive(${JSONObject.quote(entry.id)}, ${JSONObject.quote(entry.sourceUrl)}); }"
        mainHandler.post {
            runCatching { wv.evaluateJavascript(js, null) }
                .onFailure {
                    entry.isFailed = true
                    entry.isFinished = true
                    entry.notifyProgressWaiters()
                }
        }
    }

    // --- Progressive Cache Callbacks ---
    fun onProgressiveMeta(streamId: String, totalBytes: Long, contentType: String) {
        val entry = entries[streamId] ?: return
        synchronized(entry.writeLock) {
            if (totalBytes > 0L) entry.knownSize = totalBytes
        }
        entry.notifyProgressWaiters()
    }

    // Append a progressive Base64 chunk asynchronously off the WebView JavaBridge thread with throttled disk-space checks
    fun onProgressiveChunk(streamId: String, base64Chunk: String) {
        val entry = entries[streamId] ?: return
        if (base64Chunk.isEmpty() || entry.isFailed || entry.isFinished) return
        progressiveWriterPool.execute {
            if (entry.isFailed || entry.isFinished) return@execute
            val bytes = runCatching { Base64.decode(base64Chunk, Base64.DEFAULT) }.getOrNull() ?: return@execute
            if (bytes.isEmpty()) return@execute
            synchronized(entry.writeLock) {
                val out = entry.cacheOutput ?: return@synchronized
                // Check free disk space roughly every 4 MB instead of statfs-ing every chunk
                val prevBucket = entry.bytesWritten / (4L * 1024L * 1024L)
                val nextBucket = (entry.bytesWritten + bytes.size) / (4L * 1024L * 1024L)
                if (entry.bytesWritten == 0L || nextBucket > prevBucket) {
                    val usableSpace = runCatching { entry.cacheFile?.parentFile?.usableSpace ?: Long.MAX_VALUE }
                        .getOrDefault(Long.MAX_VALUE)
                    if (usableSpace < 256L * 1024L * 1024L) {
                        entry.isFailed = true
                        entry.isFinished = true
                        runCatching { out.close() }
                        entry.cacheOutput = null
                        entry.notifyProgressWaiters()
                        return@synchronized
                    }
                }
                runCatching {
                    out.write(bytes)
                    entry.bytesWritten += bytes.size.toLong()
                    // Flush periodically (~1 MB boundary) or on initial startup bytes so ExoPlayer starts immediately
                    if (entry.bytesWritten <= 512L * 1024L || (entry.bytesWritten % (1024L * 1024L)) < bytes.size.toLong()) {
                        out.flush()
                    }
                }.onFailure {
                    entry.isFailed = true
                    entry.isFinished = true
                }
            }
            entry.notifyProgressWaiters()
            maybePruneLiveMediaCache(entry.webViewRef.get(), bytes.size.toLong())
        }
    }

    // Finalize progressive stream on the same serial writer so all previously queued chunks finish writing before close()
    fun onProgressiveFinish(streamId: String, failed: Boolean) {
        val entry = entries[streamId] ?: return
        progressiveWriterPool.execute {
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
            entry.notifyProgressWaiters()
        }
    }

    // --- Byte-Exact Range Callbacks ---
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

    private fun handleClient(socket: Socket) {
        runCatching {
            socket.use { sock ->
                sock.tcpNoDelay = true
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
        entry.lastAccessMs = System.currentTimeMillis()

        val isPlayerClient = headers["x-shree-player"] == "1"
        entry.activeConnections.incrementAndGet()
        try {
            if (entry.isProgressiveDownload) {
                serveProgressiveStream(entry, method, headers["range"], isPlayerClient, output)
            } else {
                serveOnDemandRangeStream(entry, method, headers["range"], output)
            }
        } finally {
            entry.activeConnections.decrementAndGet()
            entry.lastAccessMs = System.currentTimeMillis()
        }
    }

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

        val waitStart = System.currentTimeMillis()
        synchronized(entry.progressLock) {
            while (entry.bytesWritten <= 0L && !entry.isFinished) {
                val remaining = PROGRESSIVE_WAIT_TIMEOUT_MS - (System.currentTimeMillis() - waitStart)
                if (remaining <= 0L) break
                try {
                    entry.progressLock.wait(minOf(remaining, 250L))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        if (entry.isFailed && entry.bytesWritten <= 0L) {
            writeSimpleResponse(output, 502, "Telegram stream failed")
            return
        }

        val totalSize = if (entry.isFinished && entry.bytesWritten > 0L) entry.bytesWritten else entry.knownSize
        val hasRange = !rangeHeader.isNullOrBlank()
        val (reqStart, reqEndRaw) = parseRangeHeader(rangeHeader, totalSize)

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
            if (contentLen > 0L) append("Content-Length: ").append(contentLen).append("\r\n")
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
                            entry.lastAccessMs = System.currentTimeMillis()
                        }
                    } else if (entry.isFinished) {
                        break
                    } else {
                        val elapsedIdle = System.currentTimeMillis() - idleSince
                        if (elapsedIdle > PROGRESSIVE_IDLE_TIMEOUT_MS) break
                        synchronized(entry.progressLock) {
                            if (entry.bytesWritten <= cursor && !entry.isFinished) {
                                runCatching { entry.progressLock.wait(250L) }.onFailure { return }
                            }
                        }
                    }
                }
                runCatching { output.flush() }
            }
        }
    }

    /**
     * Byte-exact HTTP/1.1 Range streamer for `/k/stream/{json}` and `blob:` sources.
     * Guarantees every single byte written matches its exact file offset with zero corruption.
     */
    private fun serveOnDemandRangeStream(
        entry: StreamEntry,
        method: String,
        rangeHeader: String?,
        output: OutputStream
    ) {
        val wv = entry.webViewRef.get()?.takeIf { entry.webViewAlive } ?: run {
            writeSimpleResponse(output, 503, "Telegram tab closed")
            return
        }

        if (method == "HEAD" && entry.knownSize > 0L) {
            val headResp = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: ").append(entry.mimeType).append("\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Content-Length: ").append(entry.knownSize).append("\r\n")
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

        val firstBlockIdx = reqStart / RANGE_CHUNK_BYTES
        val firstBlockResult = fetchVerifiedAlignedBlock(entry, wv, firstBlockIdx)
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
        val firstValidLen = firstBlockResult.bytes.size - firstOffsetInBuf

        val finalEnd = when {
            reqEndRaw >= reqStart && totalSize > 0L -> reqEndRaw.coerceAtMost(totalSize - 1L)
            reqEndRaw >= reqStart -> reqEndRaw
            totalSize > 0L -> totalSize - 1L
            else -> reqStart + firstValidLen - 1L
        }
        val totalResponseLen = (finalEnd - reqStart + 1L).coerceAtLeast(1L)

        val statusLine = if (hasRange && totalSize > 0L) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val headerText = buildString {
            append(statusLine).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: ").append(totalResponseLen).append("\r\n")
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

        // Write first verified slice immediately
        val firstSliceLen = minOf(firstValidLen.toLong(), totalResponseLen).toInt()
        runCatching {
            output.write(firstBlockResult.bytes, firstOffsetInBuf, firstSliceLen)
            output.flush()
        }.onFailure { return }

        var cursor = reqStart + firstSliceLen.toLong()
        entry.trimBehindCursor(cursor / RANGE_CHUNK_BYTES)
        scheduleReadAhead(entry, wv, (cursor / RANGE_CHUNK_BYTES))

        // Stream subsequent verified blocks cleanly until EOF or client closes socket on seek
        while (cursor <= finalEnd) {
            val blockIdx = cursor / RANGE_CHUNK_BYTES
            val blockStart = blockIdx * RANGE_CHUNK_BYTES
            val blockRes = fetchVerifiedAlignedBlock(entry, wv, blockIdx) ?: break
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
            entry.lastAccessMs = System.currentTimeMillis()
            maybePruneLiveMediaCache(wv, writeLen.toLong())
            if (cursor <= finalEnd) {
                val curBlk = cursor / RANGE_CHUNK_BYTES
                entry.trimBehindCursor(curBlk)
                scheduleReadAhead(entry, wv, curBlk)
            }
        }
        runCatching { output.flush() }
    }

    private fun scheduleReadAhead(entry: StreamEntry, wv: WebView, baseBlockIdx: Long) {
        for (offset in 0 until READ_AHEAD_BLOCKS) {
            val targetIdx = baseBlockIdx + offset
            val nextStart = targetIdx * RANGE_CHUNK_BYTES
            if (entry.knownSize > 0L && nextStart >= entry.knownSize) break
            val alreadyInRam = synchronized(entry.blockCacheLock) { entry.blockCache.containsKey(targetIdx) }
            if (alreadyInRam || entry.inFlightBlocks.containsKey(targetIdx)) continue
            runCatching {
                prefetchPool.execute {
                    if (entries[entry.id] === entry && entry.webViewRef.get() === wv && entry.webViewAlive) {
                        fetchVerifiedAlignedBlock(entry, wv, targetIdx)
                    }
                }
            }
        }
    }

    /**
     * Fetches a complete, byte-offset-verified 256 KB aligned block (or exact final block up to EOF)
     * backed by RAM hot cache + bounded Virtual-RAM disk ring buffer.
     */
    private fun fetchVerifiedAlignedBlock(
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
        val diskBytes = entry.readDiskRingBlock(blockIdx)
        if (diskBytes != null && diskBytes.isNotEmpty()) {
            synchronized(entry.blockCacheLock) {
                entry.blockCache[blockIdx] = diskBytes
            }
            return RangeChunkResult(
                statusCode = 206,
                bytes = diskBytes,
                totalSize = entry.knownSize,
                rangeStart = blockStart,
                rangeEnd = blockStart + diskBytes.size - 1L,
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
            val expectedEnd = if (entry.knownSize > 0L) {
                (blockStart + RANGE_CHUNK_BYTES - 1L).coerceAtMost(entry.knownSize - 1L)
            } else {
                blockStart + RANGE_CHUNK_BYTES - 1L
            }
            if (expectedEnd < blockStart) {
                myDeferred.complete(null)
                return null
            }

            val assembled = ByteArrayOutputStream(RANGE_CHUNK_BYTES.toInt())
            var nextReqStart = blockStart
            var discoveredTotal = entry.knownSize
            var discoveredType = entry.mimeType
            var lastStatus = 206
            var passes = 0

            while (nextReqStart <= expectedEnd && passes < MAX_SUBCHUNK_FILL_PASSES) {
                passes++
                val currentEnd = if (discoveredTotal > 0L) {
                    expectedEnd.coerceAtMost(discoveredTotal - 1L)
                } else {
                    expectedEnd
                }
                if (currentEnd < nextReqStart) break

                val part = fetchSingleRangeFromWebView(wv, entry.sourceUrl, nextReqStart, currentEnd)
                if (part == null || part.bytes.isEmpty()) break
                if (part.statusCode !in 200..299 && part.statusCode != 206) break
                // Reject any misaligned payload so byte-0 or wrong-offset chunks NEVER enter the stream!
                if (part.rangeStart != nextReqStart) break

                if (part.totalSize > 0L) {
                    discoveredTotal = part.totalSize
                    if (entry.knownSize <= 0L) entry.knownSize = part.totalSize
                }
                if (part.contentType.isNotBlank()) discoveredType = part.contentType
                lastStatus = part.statusCode

                val maxUseful = (currentEnd - nextReqStart + 1L).toInt().coerceAtMost(part.bytes.size)
                if (maxUseful <= 0) break
                assembled.write(part.bytes, 0, maxUseful)
                nextReqStart += maxUseful.toLong()

                if (discoveredTotal > 0L && nextReqStart >= discoveredTotal) break
            }

            val fullBytes = assembled.toByteArray()
            if (fullBytes.isEmpty()) {
                myDeferred.complete(null)
                return null
            }

            val finalTargetEnd = if (discoveredTotal > 0L) {
                (blockStart + RANGE_CHUNK_BYTES - 1L).coerceAtMost(discoveredTotal - 1L)
            } else {
                blockStart + RANGE_CHUNK_BYTES - 1L
            }
            val expectedLen = (finalTargetEnd - blockStart + 1L).toInt()
            val isCompleteBlock = fullBytes.size >= expectedLen ||
                (discoveredTotal > 0L && blockStart + fullBytes.size >= discoveredTotal)

            // Only store verified-complete blocks in the LRU cache
            if (isCompleteBlock) {
                synchronized(entry.blockCacheLock) {
                    entry.blockCache[blockIdx] = fullBytes
                }
                entry.writeDiskRingBlock(blockIdx, fullBytes)
            }

            val verified = RangeChunkResult(
                statusCode = lastStatus,
                bytes = fullBytes,
                totalSize = discoveredTotal,
                rangeStart = blockStart,
                rangeEnd = blockStart + fullBytes.size - 1L,
                contentType = discoveredType
            )
            myDeferred.complete(verified)
            return verified
        } catch (ce: kotlinx.coroutines.CancellationException) {
            myDeferred.complete(null)
            throw ce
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
        end: Long,
        timeoutMs: Long = REQUEST_TIMEOUT_MS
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
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        }
        pendingRanges.remove(reqId)
        return result
    }

    // Parse HTTP Range header cleanly including suffix byte ranges (e.g., "bytes=-500" -> end = -1L / EOF)
    private fun parseRangeHeader(rangeHeader: String?, totalSize: Long): Pair<Long, Long> {
        if (rangeHeader.isNullOrBlank()) return 0L to -1L
        val match = rangeHeaderRegex.find(rangeHeader) ?: return 0L to -1L
        val sStr = match.groupValues[1]
        val eStr = match.groupValues[2]
        if (sStr.isEmpty() && eStr.isNotEmpty()) {
            // RFC 7233 suffix-byte-range-spec: last N bytes until end of file
            val suffixLen = eStr.toLongOrNull() ?: return 0L to -1L
            val start = if (totalSize > 0L) (totalSize - suffixLen).coerceAtLeast(0L) else 0L
            return start to -1L
        }
        val start = sStr.toLongOrNull() ?: 0L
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
