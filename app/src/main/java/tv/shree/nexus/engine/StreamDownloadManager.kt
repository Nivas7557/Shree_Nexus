package tv.shree.nexus.engine

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.model.DownloadValidity
import tv.shree.nexus.model.DownloadedStreamRecord
import tv.shree.nexus.model.NexusUserAgents
import tv.shree.nexus.model.StreamQualityCap
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

// Real-time download progress snapshot exposed to UI overlays and Saved Streams cards
data class ActiveDownloadProgress(
    val sourceUrl: String,
    val title: String,
    val validity: DownloadValidity,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val fraction: Float = 0f,
    val statusNote: String = "Connecting...",
    val errorMessage: String? = null,
    val isPaused: Boolean = false
)

/**
 * Lightweight, zero-dependency background stream download engine with automatic validity/retention cleanup.
 * Supports direct HTTP/HTTPS video files (MP4/MKV/WEBM/TS) AND unencrypted HLS (.m3u8) playlists,
 * forwarding all captured Referer/Cookie/User-Agent headers seamlessly.
 */
class StreamDownloadManager(
    private val context: Context,
    private val store: NexusStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    // Track active HTTP connections so cancelDownload() / pauseDownload() immediately aborts blocking input.read() calls
    private val activeConnections = ConcurrentHashMap<String, HttpURLConnection>()
    private val pausedUrls = ConcurrentHashMap.newKeySet<String>()
    private val resumableSpecs = ConcurrentHashMap<String, ResumableDownloadSpec>()

    private data class ResumableDownloadSpec(
        val sourceUrl: String,
        val title: String,
        val format: String,
        val headers: Map<String, String>,
        val validity: DownloadValidity,
        val tempFile: File,
        val baseName: String,
        val ext: String,
        val isHls: Boolean,
        @Volatile var totalBytes: Long = -1L,
        @Volatile var downloadedBytes: Long = 0L,
        @Volatile var completedSegments: Int = 0,
        @Volatile var isFmp4: Boolean = false
    )

    private val _downloads = MutableStateFlow<List<DownloadedStreamRecord>>(emptyList())
    val downloads: StateFlow<List<DownloadedStreamRecord>> = _downloads.asStateFlow()

    private val _activeTasks = MutableStateFlow<Map<String, ActiveDownloadProgress>>(emptyMap())
    val activeTasks: StateFlow<Map<String, ActiveDownloadProgress>> = _activeTasks.asStateFlow()

    init {
        // Load persisted download records and purge expired/orphaned files strictly off the Main Thread
        scope.launch {
            _downloads.value = store.loadDownloadedStreams()
            purgeExpiredDownloads()
        }
    }

    // Resolve dedicated app-owned offline movies directory (works on Android 8-15 with zero extra permissions)
    private fun getDownloadsDir(): File {
        val base = context.applicationContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: context.applicationContext.filesDir
        val dir = File(base, "ShreeNexusDownloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    // Look up a valid non-expired offline record in memory (zero disk I/O so LazyColumn/LazyRow scroll stays 60fps)
    fun findOfflineRecord(uriOrUrl: String?): DownloadedStreamRecord? {
        if (uriOrUrl.isNullOrBlank()) return null
        val clean = uriOrUrl.removePrefix("file://")
        val now = System.currentTimeMillis()
        return _downloads.value.firstOrNull { rec ->
            (rec.sourceUrl == uriOrUrl || rec.localFilePath == clean) &&
                !rec.isExpired(now) &&
                rec.fileSizeBytes > 0L
        }
    }

    // Delete any expired or missing offline stream files from disk and update persisted metadata atomically
    fun purgeExpiredDownloads(excludeFilePath: String? = null) {
        val now = System.currentTimeMillis()
        val snapshot = _downloads.value
        val removedIds = HashSet<String>()

        snapshot.forEach { rec ->
            val file = File(rec.localFilePath)
            val isProtected = excludeFilePath != null && rec.localFilePath == excludeFilePath.removePrefix("file://")
            if (!file.exists() || (!isProtected && rec.isExpired(now))) {
                if (file.exists() && !isProtected) {
                    runCatching { file.delete() }
                }
                removedIds.add(rec.id)
            }
        }

        if (removedIds.isNotEmpty()) {
            var latestList: List<DownloadedStreamRecord> = emptyList()
            _downloads.update { current ->
                current.filterNot { it.id in removedIds }.also { latestList = it }
            }
            store.saveDownloadedStreams(latestList)
        }

        // Sweep orphaned .part temporary files left behind by crashes or power loss when idle (preserving paused downloads)
        if (activeJobs.isEmpty()) {
            val trackedPaths = _downloads.value.map { it.localFilePath }.toSet()
            val pausedPartPaths = resumableSpecs.values.map { it.tempFile.absolutePath }.toSet()
            getDownloadsDir().listFiles()?.forEach { file ->
                if (file.isFile &&
                    file.absolutePath !in pausedPartPaths &&
                    (file.name.endsWith(".part", ignoreCase = true) ||
                        (file.length() == 0L && file.absolutePath !in trackedPaths))
                ) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    // Cancel all running downloads and release the background coroutine scope on Activity destroy
    fun shutdown() {
        activeConnections.values.forEach { runCatching { it.disconnect() } }
        activeConnections.clear()
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        scope.cancel()
    }

    // Start downloading a captured/playing stream with the user's chosen validity policy
    fun startDownload(
        sourceUrl: String,
        title: String,
        format: String,
        headers: Map<String, String>,
        validity: DownloadValidity
    ) {
        if (sourceUrl.isBlank() || !sourceUrl.startsWith("http", ignoreCase = true)) return
        if (activeJobs[sourceUrl]?.isActive == true) return
        if (sourceUrl in pausedUrls && resumableSpecs.containsKey(sourceUrl)) {
            resumeDownload(sourceUrl)
            return
        }

        // If already downloaded locally, just update its validity policy instead of re-downloading
        val existing = findOfflineRecord(sourceUrl)
        if (existing != null) {
            updateValidity(existing.id, validity)
            return
        }

        val isHls = sourceUrl.lowercase().contains(".m3u8") || format.equals("HLS", ignoreCase = true)
        val ext = when {
            isHls -> "ts"
            sourceUrl.lowercase().contains(".mkv") || format.equals("MKV", ignoreCase = true) -> "mkv"
            sourceUrl.lowercase().contains(".webm") || format.equals("WEBM", ignoreCase = true) -> "webm"
            sourceUrl.lowercase().contains(".mov") -> "mov"
            else -> "mp4"
        }
        val safeTitle = title
            .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            .trim()
            .take(48)
            .ifBlank { "ShreeNexus_Video" }
        val baseName = "${safeTitle}_${System.currentTimeMillis() % 100000}"
        val tempFile = File(getDownloadsDir(), "$baseName.part")

        val spec = ResumableDownloadSpec(
            sourceUrl = sourceUrl,
            title = title,
            format = format,
            headers = headers,
            validity = validity,
            tempFile = tempFile,
            baseName = baseName,
            ext = ext,
            isHls = isHls
        )
        resumableSpecs[sourceUrl] = spec
        pausedUrls.remove(sourceUrl)
        launchDownloadJob(spec)
    }

    // Pause an active download while preserving partial file & segment checkpoint for later resume
    fun pauseDownload(sourceUrl: String) {
        val current = _activeTasks.value[sourceUrl] ?: return
        if (current.isPaused) return
        pausedUrls.add(sourceUrl)
        activeConnections.remove(sourceUrl)?.let { runCatching { it.disconnect() } }
        activeJobs.remove(sourceUrl)?.cancel()
        updateProgress(
            current.copy(
                speedBytesPerSec = 0L,
                statusNote = "Paused",
                isPaused = true,
                errorMessage = null
            )
        )
    }

    // Resume a previously paused stream download from saved byte offset or HLS segment index
    fun resumeDownload(sourceUrl: String) {
        if (activeJobs[sourceUrl]?.isActive == true) return
        val spec = resumableSpecs[sourceUrl] ?: return
        pausedUrls.remove(sourceUrl)
        val existingBytes = if (spec.tempFile.exists()) spec.tempFile.length() else 0L
        val currentProg = _activeTasks.value[sourceUrl]
        updateProgress(
            (currentProg ?: ActiveDownloadProgress(
                sourceUrl = spec.sourceUrl,
                title = spec.title,
                validity = spec.validity
            )).copy(
                downloadedBytes = existingBytes.coerceAtLeast(spec.downloadedBytes),
                isPaused = false,
                statusNote = "Resuming...",
                errorMessage = null
            )
        )
        launchDownloadJob(spec)
    }

    private fun launchDownloadJob(spec: ResumableDownloadSpec) {
        val sourceUrl = spec.sourceUrl
        val job = scope.launch {
            val tempFile = spec.tempFile
            var ext = spec.ext
            try {
                if (!_activeTasks.value.containsKey(sourceUrl)) {
                    updateProgress(
                        ActiveDownloadProgress(
                            sourceUrl = sourceUrl,
                            title = spec.title,
                            validity = spec.validity,
                            statusNote = "Connecting..."
                        )
                    )
                }

                val bytesWritten = if (spec.isHls) {
                    val hlsResult = downloadHlsPlaylist(
                        playlistUrl = sourceUrl,
                        headers = spec.headers,
                        destFile = tempFile,
                        title = spec.title,
                        validity = spec.validity,
                        qualityCap = store.loadSettings().streamQualityCap,
                        spec = spec
                    )
                    if (hlsResult.isFmp4) ext = "mp4"
                    hlsResult.bytesWritten
                } else {
                    downloadDirectStream(sourceUrl, spec.headers, tempFile, spec.title, spec.validity, spec)
                }

                if (!isActive || pausedUrls.contains(sourceUrl)) {
                    throw CancellationException("Paused or Cancelled")
                }
                if (bytesWritten <= 0L || !tempFile.exists()) {
                    throw IllegalStateException("Empty media stream received")
                }

                val finalFile = File(getDownloadsDir(), "${spec.baseName}.$ext")
                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }

                val now = System.currentTimeMillis()
                val record = DownloadedStreamRecord(
                    id = UUID.randomUUID().toString(),
                    sourceUrl = sourceUrl,
                    localFilePath = finalFile.absolutePath,
                    title = spec.title,
                    format = ext.uppercase(),
                    validityId = spec.validity.id,
                    downloadedAt = now,
                    expiresAt = spec.validity.durationMs?.let { now + it },
                    maxWatches = spec.validity.maxWatches,
                    completedWatches = 0,
                    fileSizeBytes = finalFile.length()
                )

                var updatedList: List<DownloadedStreamRecord> = emptyList()
                _downloads.update { current ->
                    (listOf(record) + current.filterNot { it.sourceUrl == sourceUrl }).also { updatedList = it }
                }
                store.saveDownloadedStreams(updatedList)
                resumableSpecs.remove(sourceUrl)
                pausedUrls.remove(sourceUrl)
                removeActiveTask(sourceUrl)
            } catch (_: CancellationException) {
                if (pausedUrls.contains(sourceUrl)) {
                    val prev = _activeTasks.value[sourceUrl]
                    val bytes = if (tempFile.exists()) tempFile.length() else spec.downloadedBytes
                    updateProgress(
                        (prev ?: ActiveDownloadProgress(
                            sourceUrl = sourceUrl,
                            title = spec.title,
                            validity = spec.validity
                        )).copy(
                            downloadedBytes = bytes,
                            speedBytesPerSec = 0L,
                            statusNote = "Paused",
                            isPaused = true,
                            errorMessage = null
                        )
                    )
                } else {
                    resumableSpecs.remove(sourceUrl)
                    runCatching { tempFile.delete() }
                    removeActiveTask(sourceUrl)
                }
            } catch (e: Exception) {
                if (pausedUrls.contains(sourceUrl)) {
                    val prev = _activeTasks.value[sourceUrl]
                    val bytes = if (tempFile.exists()) tempFile.length() else spec.downloadedBytes
                    updateProgress(
                        (prev ?: ActiveDownloadProgress(
                            sourceUrl = sourceUrl,
                            title = spec.title,
                            validity = spec.validity
                        )).copy(
                            downloadedBytes = bytes,
                            speedBytesPerSec = 0L,
                            statusNote = "Paused",
                            isPaused = true,
                            errorMessage = null
                        )
                    )
                } else {
                    resumableSpecs.remove(sourceUrl)
                    runCatching { tempFile.delete() }
                    if (!isActive) {
                        removeActiveTask(sourceUrl)
                    } else {
                        updateProgress(
                            ActiveDownloadProgress(
                                sourceUrl = sourceUrl,
                                title = spec.title,
                                validity = spec.validity,
                                statusNote = "Download Failed",
                                errorMessage = e.message?.take(80) ?: "Unable to download stream"
                            )
                        )
                    }
                }
            } finally {
                activeConnections.remove(sourceUrl)?.let { runCatching { it.disconnect() } }
                activeJobs.remove(sourceUrl)
            }
        }
        activeJobs[sourceUrl] = job
    }

    // Cancel an in-progress or paused stream download immediately and remove partial temp file
    fun cancelDownload(sourceUrl: String) {
        pausedUrls.remove(sourceUrl)
        val spec = resumableSpecs.remove(sourceUrl)
        activeConnections.remove(sourceUrl)?.let { runCatching { it.disconnect() } }
        activeJobs.remove(sourceUrl)?.cancel()
        spec?.tempFile?.let { runCatching { it.delete() } }
        removeActiveTask(sourceUrl)
    }

    // Dismiss a failed download banner from the active task map
    fun dismissTaskError(sourceUrl: String) {
        removeActiveTask(sourceUrl)
    }

    // Update the retention/validity policy atomically on an already-downloaded offline stream
    fun updateValidity(recordId: String, newValidity: DownloadValidity) {
        val now = System.currentTimeMillis()
        var updatedList: List<DownloadedStreamRecord> = emptyList()
        _downloads.update { current ->
            current.map { rec ->
                if (rec.id == recordId) {
                    rec.copy(
                        validityId = newValidity.id,
                        expiresAt = newValidity.durationMs?.let { now + it },
                        maxWatches = newValidity.maxWatches,
                        completedWatches = if (newValidity.maxWatches != null) 0 else rec.completedWatches
                    )
                } else rec
            }.also { updatedList = it }
        }
        store.saveDownloadedStreams(updatedList)
    }

    // Increment watch count atomically when a downloaded video crosses 90% completion
    fun recordFullWatch(uriOrUrl: String) {
        val clean = uriOrUrl.removePrefix("file://")
        var changed = false
        var updatedList: List<DownloadedStreamRecord> = emptyList()
        _downloads.update { current ->
            current.map { rec ->
                if ((rec.sourceUrl == uriOrUrl || rec.localFilePath == clean) && rec.maxWatches != null) {
                    changed = true
                    rec.copy(completedWatches = rec.completedWatches + 1)
                } else rec
            }.also { updatedList = it }
        }
        if (changed) {
            store.saveDownloadedStreams(updatedList)
        }
    }

    // Delete a downloaded stream file from storage immediately and update StateFlow atomically
    fun deleteDownload(recordId: String) {
        val target = _downloads.value.find { it.id == recordId } ?: return
        var updatedList: List<DownloadedStreamRecord> = emptyList()
        _downloads.update { current ->
            current.filterNot { it.id == recordId }.also { updatedList = it }
        }
        store.saveDownloadedStreams(updatedList)
        scope.launch {
            runCatching { File(target.localFilePath).delete() }
        }
    }

    // Result returned by HLS segment stitcher indicating byte size and container format (TS vs fMP4)
    private data class HlsDownloadResult(
        val bytesWritten: Long,
        val isFmp4: Boolean
    )

    // Stream a direct HTTP/HTTPS video file to disk with HTTP Range resume support, redirects, and live MB/s telemetry
    private suspend fun downloadDirectStream(
        sourceUrl: String,
        headers: Map<String, String>,
        destFile: File,
        title: String,
        validity: DownloadValidity,
        spec: ResumableDownloadSpec? = null
    ): Long {
        val existingBytes = if (destFile.exists()) destFile.length() else 0L
        val requestHeaders = if (existingBytes > 0L) {
            headers + ("Range" to "bytes=$existingBytes-")
        } else {
            headers
        }
        val conn = openRedirectedConnection(sourceUrl, requestHeaders, trackingKey = sourceUrl)
        try {
            coroutineContext.ensureActive()
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Server returned HTTP $code")
            }
            val isPartialResume = (code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L)
            val contentLength = conn.contentLengthLong
            val totalBytes = if (isPartialResume) {
                if (contentLength > 0L) existingBytes + contentLength else (spec?.totalBytes ?: -1L)
            } else {
                contentLength
            }
            spec?.totalBytes = totalBytes
            var downloaded = if (isPartialResume) existingBytes else 0L
            var lastUiUpdateMs = System.currentTimeMillis()
            var bytesAtLastTick = downloaded

            BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                FileOutputStream(destFile, isPartialResume).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        spec?.downloadedBytes = downloaded

                        val now = System.currentTimeMillis()
                        val elapsed = now - lastUiUpdateMs
                        if (elapsed >= 450L) {
                            val speed = ((downloaded - bytesAtLastTick) * 1000L) / elapsed.coerceAtLeast(1L)
                            val frac = if (totalBytes > 0L) (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                            updateProgress(
                                ActiveDownloadProgress(
                                    sourceUrl = sourceUrl,
                                    title = title,
                                    validity = validity,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speed,
                                    fraction = frac,
                                    statusNote = "Downloading..."
                                )
                            )
                            lastUiUpdateMs = now
                            bytesAtLastTick = downloaded
                        }
                    }
                    output.flush()
                }
            }
            return downloaded
        } finally {
            activeConnections.remove(sourceUrl, conn)
            conn.disconnect()
        }
    }

    // Download an unencrypted HLS (.m3u8) stream respecting quality cap, segment resume checkpoints, retries, and cancellation
    private suspend fun downloadHlsPlaylist(
        playlistUrl: String,
        headers: Map<String, String>,
        destFile: File,
        title: String,
        validity: DownloadValidity,
        qualityCap: StreamQualityCap,
        spec: ResumableDownloadSpec? = null
    ): HlsDownloadResult {
        coroutineContext.ensureActive()
        val initialText = fetchText(playlistUrl, headers, trackingKey = playlistUrl)
        val lines = initialText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // If this is a master playlist, pick the best variant within user's StreamQualityCap (never blindly 4K)
        var mediaPlaylistUrl = playlistUrl
        var mediaLines = lines
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            data class VariantCandidate(val url: String, val height: Int, val bw: Long)
            val candidates = mutableListOf<VariantCandidate>()
            var idxLine = 0
            while (idxLine < lines.size) {
                val line = lines[idxLine]
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = HLS_BANDWIDTH_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    val height = HLS_RESOLUTION_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    // Skip any intermediate comment/tag lines before the variant URI line
                    var uriIdx = idxLine + 1
                    while (uriIdx < lines.size && lines[uriIdx].startsWith("#")) {
                        if (lines[uriIdx].startsWith("#EXT-X-STREAM-INF")) break
                        uriIdx++
                    }
                    if (uriIdx < lines.size && !lines[uriIdx].startsWith("#")) {
                        candidates.add(VariantCandidate(resolveRelativeUrl(playlistUrl, lines[uriIdx]), height, bw))
                        idxLine = uriIdx
                    }
                }
                idxLine++
            }
            val chosen = if (qualityCap == StreamQualityCap.AUTO) {
                candidates.maxByOrNull { it.bw }
            } else {
                val withinCap = candidates.filter { cand ->
                    (cand.height in 1..qualityCap.maxHeight) ||
                        (cand.height == 0 && cand.bw <= qualityCap.maxBitrateBps)
                }
                withinCap.maxByOrNull { it.bw } ?: candidates.minByOrNull { it.bw }
            }
            if (chosen != null) {
                mediaPlaylistUrl = chosen.url
                // Always track variant fetch under playlistUrl so cancelDownload() aborts it immediately
                mediaLines = fetchText(mediaPlaylistUrl, headers, trackingKey = playlistUrl)
                    .lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
        }

        if (mediaLines.any { it.startsWith("#EXT-X-KEY") && !it.contains("METHOD=NONE", ignoreCase = true) }) {
            throw IllegalStateException("Encrypted HLS stream cannot be saved offline")
        }

        // Detect fMP4 HLS (#EXT-X-MAP init segment) so we write the init box first and save as valid .mp4
        val initMapUrl = mediaLines.firstOrNull { it.startsWith("#EXT-X-MAP:") }?.let { mapLine ->
            HLS_MAP_URI_REGEX.find(mapLine)?.groupValues?.getOrNull(1)?.let { rel ->
                resolveRelativeUrl(mediaPlaylistUrl, rel)
            }
        }
        val isFmp4 = initMapUrl != null

        val segments = buildList {
            if (initMapUrl != null) add(initMapUrl)
            mediaLines
                .filter { !it.startsWith("#") }
                .forEach { add(resolveRelativeUrl(mediaPlaylistUrl, it)) }
        }

        if (segments.isEmpty()) {
            throw IllegalStateException("No downloadable segments found in playlist")
        }

        val startSegIdx = (spec?.completedSegments ?: 0).takeIf { it > 0 && destFile.exists() } ?: 0
        var totalWritten = if (startSegIdx > 0) destFile.length() else 0L
        var failedSegments = 0
        var lastTick = System.currentTimeMillis()
        var bytesAtTick = totalWritten

        FileOutputStream(destFile, startSegIdx > 0).use { output ->
            val buf = ByteArray(32 * 1024)
            segments.forEachIndexed { idx, segUrl ->
                if (idx < startSegIdx) return@forEachIndexed
                coroutineContext.ensureActive()
                var segmentOk = false
                var lastHttpCode = 0
                // Retry transient segment errors once so temporary CDN hiccups don't corrupt offline videos
                for (attempt in 0 until 2) {
                    coroutineContext.ensureActive()
                    val conn = openRedirectedConnection(segUrl, headers, trackingKey = playlistUrl)
                    try {
                        lastHttpCode = conn.responseCode
                        if (lastHttpCode in 200..299) {
                            conn.inputStream.use { input ->
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val r = input.read(buf)
                                    if (r == -1) break
                                    output.write(buf, 0, r)
                                    totalWritten += r
                                }
                            }
                            segmentOk = true
                            break
                        }
                    } finally {
                        activeConnections.remove(playlistUrl, conn)
                        conn.disconnect()
                    }
                }
                if (!segmentOk) {
                    failedSegments++
                    // Missing fMP4 init segment or excessive failed segments produces an unplayable file; fail cleanly
                    if ((isFmp4 && idx == 0) || failedSegments > (segments.size / 10).coerceAtLeast(3)) {
                        throw IllegalStateException("HLS segment ${idx + 1} failed (HTTP $lastHttpCode)")
                    }
                } else {
                    spec?.completedSegments = idx + 1
                    spec?.downloadedBytes = totalWritten
                }

                val now = System.currentTimeMillis()
                val elapsed = now - lastTick
                if (elapsed >= 400L || idx == segments.lastIndex) {
                    val speed = ((totalWritten - bytesAtTick) * 1000L) / elapsed.coerceAtLeast(1L)
                    val frac = ((idx + 1).toFloat() / segments.size.toFloat()).coerceIn(0f, 1f)
                    updateProgress(
                        ActiveDownloadProgress(
                            sourceUrl = playlistUrl,
                            title = title,
                            validity = validity,
                            downloadedBytes = totalWritten,
                            totalBytes = -1L,
                            speedBytesPerSec = speed,
                            fraction = frac,
                            statusNote = "Saving segment ${idx + 1}/${segments.size}"
                        )
                    )
                    lastTick = now
                    bytesAtTick = totalWritten
                }
            }
            output.flush()
        }
        return HlsDownloadResult(bytesWritten = totalWritten, isFmp4 = isFmp4)
    }

    // Open an HttpURLConnection via shared redirect-safe utility while tracking active socket for instant cancel
    private fun openRedirectedConnection(
        rawUrl: String,
        headers: Map<String, String>,
        trackingKey: String? = null
    ): HttpURLConnection {
        val mergedHeaders = LinkedHashMap<String, String>(headers.size + 1)
        var hasUa = false
        headers.forEach { (k, v) ->
            if (k.equals("User-Agent", ignoreCase = true)) hasUa = true
            mergedHeaders[k] = v
        }
        if (!hasUa) {
            mergedHeaders["User-Agent"] = ShreeSurfCoreEngine.cachedHttpUserAgent()
        }
        return NexusHttpUtils.openRedirectSafeConnection(
            initialUrl = rawUrl,
            headers = mergedHeaders,
            connectTimeoutMs = 15_000,
            readTimeoutMs = 25_000,
            maxRedirects = 6,
            onConnectionOpened = { conn ->
                if (trackingKey != null) activeConnections[trackingKey] = conn
            }
        )
    }

    // Fetch small UTF-8 playlist text with forwarded headers and cancel-safe tracking key
    private fun fetchText(url: String, headers: Map<String, String>, trackingKey: String = url): String {
        val conn = openRedirectedConnection(url, headers, trackingKey = trackingKey)
        return try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Playlist HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            activeConnections.remove(trackingKey, conn)
            conn.disconnect()
        }
    }

    // Resolve relative HLS segment or redirect URLs cleanly against their base URL
    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        return runCatching { URI(baseUrl).resolve(relative).toString() }.getOrDefault(relative)
    }

    private fun updateProgress(progress: ActiveDownloadProgress) {
        _activeTasks.update { it + (progress.sourceUrl to progress) }
    }

    private fun removeActiveTask(sourceUrl: String) {
        _activeTasks.update { it - sourceUrl }
    }

    companion object {
        // Precompiled HLS tag regexes to avoid re-compiling regex patterns inside playlist loops
        private val HLS_BANDWIDTH_REGEX = Regex("BANDWIDTH=(\\d+)")
        private val HLS_RESOLUTION_REGEX = Regex("RESOLUTION=\\d+x(\\d+)")
        private val HLS_MAP_URI_REGEX = Regex("URI=\"([^\"]+)\"")

        // Format byte counts cleanly using the centralized NexusFormatters utility
        fun formatBytes(bytes: Long): String = NexusFormatters.formatBytes(bytes)
    }
}
