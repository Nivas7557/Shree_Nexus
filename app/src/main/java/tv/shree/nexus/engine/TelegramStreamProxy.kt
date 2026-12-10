package tv.shree.nexus.engine

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import tv.shree.nexus.model.DetectedMedia
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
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
// Bridges Chromium ServiceWorker /stream/, /d/, and blob: URLs directly into native Media3 ExoPlayer
// with HTTP 206 Byte-Range seeking, 0 MB extra storage, and 0 KB extra APK libraries!
object TelegramStreamProxy {

    data class StreamEntry(
        val id: String,
        val sourceUrl: String,
        val fileName: String,
        val mimeType: String,
        val knownSize: Long,
        val webViewRef: WeakReference<WebView>
    )

    private data class RangeChunkResult(
        val statusCode: Int,
        val bytes: ByteArray,
        val totalSize: Long,
        val rangeStart: Long,
        val rangeEnd: Long,
        val contentType: String
    )

    private const val MAX_RANGE_CHUNK_BYTES = 1024L * 1024L // 1 MB per range roundtrip (fast seek, tiny RAM)
    private const val REQUEST_TIMEOUT_MS = 25_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clientPool = Executors.newCachedThreadPool()

    private val entries = ConcurrentHashMap<String, StreamEntry>()
    private val urlToId = ConcurrentHashMap<String, String>()
    private val pendingRanges = ConcurrentHashMap<String, CompletableDeferred<RangeChunkResult?>>()
    private val activeWebViews = ConcurrentHashMap<Int, WeakReference<WebView>>()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var port: Int = 0

    @Volatile
    private var lastServedAtMs: Long = 0L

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
                    clientPool.execute { handleClient(sock) }
                }
            }, "ShreeTgProxyAccept").apply { isDaemon = true }.start()
            port
        }.getOrDefault(0)
    }

    fun getPort(): Int = ensureStarted()

    // Keep the Telegram WebView awake (skip onPause) while ExoPlayer is actively pulling bytes from it
    fun isKeepAliveWebView(webView: WebView?): Boolean {
        if (webView == null || entries.isEmpty()) return false
        val id = System.identityHashCode(webView)
        if (!activeWebViews.containsKey(id)) return false
        // Keep alive if a Telegram stream was registered or served recently
        return entries.values.any { it.webViewRef.get() === webView }
    }

    fun hasActiveStreams(): Boolean = entries.isNotEmpty()

    // Register a Telegram Web K ServiceWorker (/stream/ or /d/) or blob: video URL and return an ExoPlayer-ready local DetectedMedia
    fun registerTelegramMedia(
        webView: WebView,
        sourceUrl: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long
    ): DetectedMedia? {
        val localPort = ensureStarted()
        if (localPort <= 0 || sourceUrl.isBlank()) return null

        val cleanName = fileName
            .ifBlank { inferFileNameFromStreamUrl(sourceUrl) }
            .ifBlank { "Telegram_Video_${System.currentTimeMillis()}.mkv" }
            .replace(Regex("[/\\\\\\r\\n]"), "_")

        val resolvedSize = if (sizeBytes > 0L) sizeBytes else inferSizeFromStreamUrl(sourceUrl)
        val resolvedMime = mimeType.ifBlank { inferMimeFromName(cleanName) }

        val id = urlToId[sourceUrl] ?: UUID.randomUUID().toString().replace("-", "").take(12).also {
            urlToId[sourceUrl] = it
        }

        entries[id] = StreamEntry(
            id = id,
            sourceUrl = sourceUrl,
            fileName = cleanName,
            mimeType = resolvedMime,
            knownSize = resolvedSize,
            webViewRef = WeakReference(webView)
        )
        activeWebViews[System.identityHashCode(webView)] = WeakReference(webView)

        val encodedFile = runCatching { URLEncoder.encode(cleanName, "UTF-8").replace("+", "%20") }
            .getOrDefault("video.mkv")
        val proxyUrl = "http://127.0.0.1:$localPort/tg/$id/$encodedFile"

        val extFormat = inferFormatFromName(cleanName, resolvedMime)
        return DetectedMedia(
            url = proxyUrl,
            title = cleanName.take(56),
            format = extFormat,
            headers = emptyMap(),
            host = "Telegram Live Stream",
            sizeLabel = MediaSnifferEngine.formatBytes(resolvedSize)
        )
    }

    // Fallback bridge called from JS via ShreeBridge.pushTgRange if localhost POST is blocked on any ROM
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
        socket.use { sock ->
            sock.soTimeout = 30_000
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

            when {
                method == "OPTIONS" && fullPath.startsWith("/push") -> {
                    writeCorsPreflight(output)
                }
                method == "POST" && fullPath.startsWith("/push") -> {
                    handleBinaryPush(fullPath, headers, input, output)
                }
                (method == "GET" || method == "HEAD") && fullPath.startsWith("/tg/") -> {
                    handleExoPlayerStream(method, fullPath, headers, output)
                }
                else -> {
                    writeSimpleResponse(output, 404, "Not Found")
                }
            }
        }
    }

    private fun handleBinaryPush(
        fullPath: String,
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream
    ) {
        val uri = runCatching { Uri.parse("http://127.0.0.1$fullPath") }.getOrNull()
        val reqId = uri?.getQueryParameter("req").orEmpty()
        val status = uri?.getQueryParameter("status")?.toIntOrNull() ?: 206
        val total = uri?.getQueryParameter("total")?.toLongOrNull() ?: -1L
        val start = uri?.getQueryParameter("start")?.toLongOrNull() ?: 0L
        val end = uri?.getQueryParameter("end")?.toLongOrNull() ?: -1L
        val ct = uri?.getQueryParameter("ct").orEmpty()
        val contentLen = headers["content-length"]?.toIntOrNull() ?: 0

        val body = if (contentLen > 0) {
            val buf = ByteArray(contentLen)
            var offset = 0
            while (offset < contentLen) {
                val r = input.read(buf, offset, contentLen - offset)
                if (r <= 0) break
                offset += r
            }
            if (offset == contentLen) buf else buf.copyOf(offset)
        } else {
            ByteArray(0)
        }

        pendingRanges.remove(reqId)?.complete(
            RangeChunkResult(
                statusCode = status,
                bytes = body,
                totalSize = total,
                rangeStart = start,
                rangeEnd = if (end >= start) end else (start + body.size - 1L).coerceAtLeast(start),
                contentType = ct
            )
        )

        val resp = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Private-Network: true\r\n")
            append("Content-Length: 2\r\n")
            append("Connection: close\r\n\r\nOK")
        }
        output.write(resp.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun handleExoPlayerStream(
        method: String,
        fullPath: String,
        headers: Map<String, String>,
        output: OutputStream
    ) {
        val segs = fullPath.substringBefore("?").split("/").filter { it.isNotBlank() }
        val id = segs.getOrNull(1) ?: run {
            writeSimpleResponse(output, 404, "Missing stream id")
            return
        }
        val entry = entries[id] ?: run {
            writeSimpleResponse(output, 404, "Stream expired")
            return
        }
        val wv = entry.webViewRef.get() ?: run {
            writeSimpleResponse(output, 503, "Telegram tab closed")
            return
        }

        lastServedAtMs = System.currentTimeMillis()
        val rangeHeader = headers["range"]
        val (reqStart, reqEndRaw) = parseRangeHeader(rangeHeader, entry.knownSize)
        val clampedEnd = when {
            reqEndRaw > 0L && (reqEndRaw - reqStart + 1L) <= MAX_RANGE_CHUNK_BYTES -> reqEndRaw
            entry.knownSize > 0L -> (reqStart + MAX_RANGE_CHUNK_BYTES - 1L).coerceAtMost(entry.knownSize - 1L)
            else -> reqStart + MAX_RANGE_CHUNK_BYTES - 1L
        }.coerceAtLeast(reqStart)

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

        val reqId = UUID.randomUUID().toString().replace("-", "").take(12)
        val deferred = CompletableDeferred<RangeChunkResult?>()
        pendingRanges[reqId] = deferred

        val jsCall = buildString {
            append("if (window.__shreeFetchTgRange) { window.__shreeFetchTgRange(")
            append(JSONObject.quote(reqId)).append(",")
            append(JSONObject.quote(entry.sourceUrl)).append(",")
            append(reqStart).append(",")
            append(clampedEnd).append(",")
            append(port)
            append("); } else if (window.ShreeBridge && window.ShreeBridge.onTgRangeError) { window.ShreeBridge.onTgRangeError(")
            append(JSONObject.quote(reqId)).append("); }")
        }

        mainHandler.post {
            runCatching { wv.evaluateJavascript(jsCall, null) }
                .onFailure { onBridgeRangeError(reqId) }
        }

        val chunk = runBlocking {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) { deferred.await() }
        }
        pendingRanges.remove(reqId)

        if (chunk == null || (chunk.statusCode !in 200..299 && chunk.statusCode != 206)) {
            writeSimpleResponse(output, 502, "Telegram chunk unavailable")
            return
        }

        val totalSize = if (chunk.totalSize > 0L) chunk.totalSize else entry.knownSize
        if (totalSize > 0L && entry.knownSize <= 0L) {
            entries[id] = entry.copy(knownSize = totalSize)
        }
        val contentType = chunk.contentType.ifBlank { entry.mimeType }
        val data = chunk.bytes

        val statusLine = if (totalSize > 0L && (rangeHeader != null || data.size.toLong() < totalSize)) {
            "HTTP/1.1 206 Partial Content"
        } else {
            "HTTP/1.1 200 OK"
        }

        val headerText = buildString {
            append(statusLine).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: ").append(data.size).append("\r\n")
            if (statusLine.contains("206") && totalSize > 0L && data.isNotEmpty()) {
                val actualStart = chunk.rangeStart.coerceAtLeast(0L)
                val actualEnd = (actualStart + data.size - 1L).coerceAtMost(totalSize - 1L)
                append("Content-Range: bytes ").append(actualStart).append("-").append(actualEnd).append("/").append(totalSize).append("\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(headerText.toByteArray(Charsets.US_ASCII))
        if (method != "HEAD" && data.isNotEmpty()) {
            output.write(data)
        }
        output.flush()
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

    private fun writeCorsPreflight(output: OutputStream) {
        val resp = buildString {
            append("HTTP/1.1 204 No Content\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: *\r\n")
            append("Access-Control-Allow-Private-Network: true\r\n")
            append("Access-Control-Max-Age: 86400\r\n")
            append("Content-Length: 0\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(resp.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun writeSimpleResponse(output: OutputStream, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val resp = "HTTP/1.1 $code $body\r\nContent-Type: text/plain\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(resp.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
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
