package tv.shree.nexus.engine

import android.net.Uri
import android.webkit.URLUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.shree.nexus.model.DetectedMedia
import java.net.URL
import java.util.Locale

// StreamRadar Pro (1DM / IDM-Grade Video Grabber Engine):
// 1. All-Frames DOCUMENT_START JS hooks (runs inside BOTH main page AND every cross-origin <iframe> video player!)
//    - Intercepts fetch() & XMLHttpRequest response Content-Type AND #EXTM3U / <MPD magic headers (catches disguised .txt/.png/.jpg streams!)
//    - Intercepts HTMLMediaElement.src & <video>/<source> without breaking player manifest initialization
// 2. Network-Level Range-Header & Async Disguised Stream Prober (checks Content-Type, Content-Length, #EXTM3U, <MPD, MP4 ftyp, MKV EBML)
// 3. HLS Master Playlist Quality Parser (extracts 1080p / 720p / 480p variants just like 1DM!)
object MediaSnifferEngine {

    private val HLS_RES_REGEX = Regex("RESOLUTION=(\\d+)x(\\d+)")
    private val HLS_BW_REGEX = Regex("BANDWIDTH=(\\d+)")
    private val RFC5987_FILENAME_REGEX = Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)?''([^;\\r\\n]+)")
    private val STD_FILENAME_REGEX = Regex("filename\\s*=\\s*\"?([^;\"]+)\"?")

    private val validExtensions = listOf(
        ".m3u8" to "HLS",
        ".mpd" to "DASH",
        ".mp4" to "MP4",
        ".mkv" to "MKV",
        ".webm" to "WEBM",
        ".mov" to "MOV",
        ".avi" to "AVI",
        ".m4v" to "MP4",
        ".flv" to "FLV",
        ".m2ts" to "TS",
        ".mpg" to "MPG",
        ".mpeg" to "MPG",
        ".3gp" to "3GP",
        ".ogv" to "OGV",
        ".hevc" to "HEVC",
        ".h265" to "HEVC"
    )

    // Non-playable segment chunks and pure static web assets to skip in fast path
    private val ignoredExtensions = listOf(
        ".ts", ".m4s", ".vtt", ".srt", ".css", ".js", ".woff", ".woff2",
        ".ttf", ".otf", ".ico", ".svg", ".gif", ".webp"
    )

    // Extensions that are definitively NOT video files (never waste a 2KB probe on these)
    private val nonVideoDownloadExtensions = listOf(
        ".apk", ".xapk", ".zip", ".rar", ".7z", ".tar", ".gz", ".pdf", ".doc", ".docx",
        ".xls", ".xlsx", ".ppt", ".pptx", ".epub", ".txt", ".srt", ".vtt", ".ass",
        ".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".mp3", ".aac", ".flac", ".wav"
    )

    private val hardSkipKeywords = listOf(
        "favicon", "doubleclick", "googlesyndication", "analytics", "pixel", "beacon",
        "fonts.googleapis", "fonts.gstatic", "recaptcha", "cloudflareinsights"
    )

    // Disguised stream & direct movie-hoster URL hints (for async 2KB magic-byte probing; never probe broad generic CDNs)
    private val disguisedStreamHints = listOf(
        "master.m3u", "playlist.m3u", "chunklist", "manifest.mpd", "/hls/", ".m3u8", "index-v",
        "videoplayback", "mime=video", "/get_file/", "filemoon", "vidsrc", "dood",
        "mixdrop", "streamtape", "lulustream", "vidplay", "/hls2/", "/m3u8/",
        "pixeldrain.com/api/file/", "hubcloud", "gdflix", "filepress"
    )

    // Fast O(1) network pre-check inside WebView.shouldInterceptRequest
    fun isPotentialMediaUrl(url: String?, requestHeaders: Map<String, String> = emptyMap()): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (hardSkipKeywords.any { lower.contains(it) }) return false
        val pathOnly = lower.substringBefore("?").substringBefore("#")
        if (ignoredExtensions.any { pathOnly.endsWith(it) }) return false

        // 1. Direct media extension or standard streaming endpoint
        if (validExtensions.any { (ext, _) -> pathOnly.endsWith(ext) || lower.contains("$ext?") || lower.contains("$ext&") }) {
            return true
        }
        if (lower.contains("mime=video") ||
            lower.contains("videoplayback") ||
            lower.contains("application/vnd.apple.mpegurl") ||
            lower.contains("master.m3u") ||
            lower.contains("playlist.m3u")
        ) {
            return true
        }

        // 2. 1DM Secret Weapon: HTTP Range header is sent by browsers almost exclusively for streaming media!
        val hasRange = requestHeaders.entries.any { (k, v) ->
            k.equals("range", ignoreCase = true) && v.startsWith("bytes=", ignoreCase = true)
        }
        if (hasRange && !pathOnly.endsWith(".jpg") && !pathOnly.endsWith(".jpeg") && !pathOnly.endsWith(".png")) {
            return true
        }

        return false
    }

    // Decide whether a non-extension URL looks like a disguised stream manifest/video worth async 2KB magic-byte probing
    fun isDisguisedMediaCandidate(url: String?, requestHeaders: Map<String, String> = emptyMap()): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (hardSkipKeywords.any { lower.contains(it) } || EasyListEngine.isBlockedUrl(url)) return false
        val pathOnly = lower.substringBefore("?").substringBefore("#")
        if (ignoredExtensions.any { pathOnly.endsWith(it) }) return false
        if (pathOnly.endsWith(".html") || pathOnly.endsWith(".htm") || pathOnly.endsWith(".json") ||
            pathOnly.endsWith(".jpg") || pathOnly.endsWith(".jpeg") || pathOnly.endsWith(".png") ||
            pathOnly.endsWith(".xml") && !lower.contains("mpd") && !lower.contains("manifest")
        ) return false

        val hasRange = requestHeaders.entries.any { (k, v) ->
            k.equals("range", ignoreCase = true) && v.startsWith("bytes=", ignoreCase = true)
        }
        if (hasRange) return true

        return disguisedStreamHints.any { lower.contains(it) }
    }

    // Validate a direct network/DOM URL, preserve auth/referer/cookie/origin headers, and return DetectedMedia
    fun detectFromUrl(
        url: String?,
        pageTitle: String?,
        requestHeaders: Map<String, String> = emptyMap(),
        knownMime: String = "",
        knownSizeBytes: Long = -1L,
        qualityTag: String = ""
    ): DetectedMedia? {
        if (url.isNullOrBlank()) return null
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null

        val lower = url.lowercase(Locale.US)
        val pathOnly = lower.substringBefore("?").substringBefore("#")
        val lowerMime = knownMime.lowercase(Locale.US)

        if (EasyListEngine.isBlockedUrl(url)) return null
        if (ignoredExtensions.any { pathOnly.endsWith(it) } || lower.contains("/ads/")) return null

        val matchedFormat = validExtensions.firstOrNull { (ext, _) ->
            pathOnly.endsWith(ext) || lower.contains("$ext?") || lower.contains("$ext&")
        }?.second ?: when {
            lowerMime.contains("mpegurl") || lower.contains("application/vnd.apple.mpegurl") -> "HLS"
            lowerMime.contains("dash+xml") -> "DASH"
            lowerMime.contains("matroska") -> "MKV"
            lowerMime.contains("quicktime") -> "MOV"
            lowerMime.contains("msvideo") || lowerMime.contains("video/avi") -> "AVI"
            lowerMime.contains("x-flv") -> "FLV"
            lowerMime.contains("mp2t") -> "TS"
            lowerMime.contains("hevc") || lowerMime.contains("h265") -> "HEVC"
            lowerMime.contains("webm") -> "WEBM"
            lowerMime.startsWith("video/mp4") || lowerMime.contains("x-m4v") -> "MP4"
            lowerMime.startsWith("video/") -> "VIDEO"
            lower.contains("mime=video") || lower.contains("videoplayback") -> "STREAM"
            else -> null
        } ?: return null

        val parsedHost = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        val cleanHeaders = filterPlaybackHeaders(requestHeaders)
        val baseTitle = pageTitle?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: parsedHost.ifBlank { "Captured Stream" }
        val finalTitle = if (qualityTag.isNotBlank()) "$qualityTag • $baseTitle" else baseTitle
        val enrichedFormat = refineFormatWithHevcHint(matchedFormat, "$url $baseTitle")

        return DetectedMedia(
            url = url,
            title = finalTitle.take(54),
            format = if (qualityTag.isNotBlank() && enrichedFormat == "HLS") "HLS $qualityTag" else enrichedFormat,
            headers = cleanHeaders,
            host = parsedHost,
            sizeLabel = formatBytes(knownSizeBytes)
        )
    }

    // Async lightweight 2KB Magic-Byte + Content-Type + Content-Disposition Prober (1DM engine for disguised URLs & MKV/MOV/HEVC!)
    // Downloads at most 2048 bytes using Range: bytes=0-2047 with the exact WebView Referer/Cookie/UA headers.
    suspend fun probeDisguisedMedia(
        url: String,
        pageTitle: String,
        requestHeaders: Map<String, String>
    ): DetectedMedia? = withContext(Dispatchers.IO) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return@withContext null
        val cleanHeaders = filterPlaybackHeaders(requestHeaders)

        runCatching {
            val probeHeaders = LinkedHashMap<String, String>(cleanHeaders.size + 1).apply {
                putAll(cleanHeaders)
                put("Range", "bytes=0-2047")
            }
            val conn = NexusHttpUtils.openRedirectSafeConnection(
                initialUrl = url,
                headers = probeHeaders,
                connectTimeoutMs = 4500,
                readTimeoutMs = 4500
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299 && code != 206) return@runCatching null

                val contentType = conn.contentType.orEmpty().lowercase(Locale.US)
                val contentDisposition = conn.getHeaderField("Content-Disposition")
                val contentRange = conn.getHeaderField("Content-Range").orEmpty()
                val totalLength = parseTotalLengthFromHeaders(contentRange, conn.contentLengthLong)
                val finalUrl = conn.url?.toString() ?: url
                val dispFileName = extractFileNameFromDisposition(finalUrl, contentDisposition, contentType)
                val lowerDispName = dispFileName.lowercase(Locale.US)

                if (nonVideoDownloadExtensions.any { lowerDispName.endsWith(it) }) {
                    return@runCatching null
                }

                // Read up to 2048 bytes in a loop so short TCP/TLS chunks never truncate magic-byte headers
                val headBuf = ByteArray(2048)
                var readCount = 0
                runCatching {
                    val input = conn.inputStream
                    while (readCount < headBuf.size) {
                        val n = input.read(headBuf, readCount, headBuf.size - readCount)
                        if (n <= 0) break
                        readCount += n
                    }
                }
                val headText = if (readCount > 0) String(headBuf, 0, readCount.coerceAtMost(256), Charsets.UTF_8).trimStart() else ""

                // Magic-byte & Content-Type detection (catches disguised HLS, DASH, MP4, MOV, MKV, WEBM, AVI, FLV, HEVC!)
                val isHlsMagic = headText.startsWith("#EXTM3U")
                val isDashMagic = (headText.startsWith("<?xml") && headText.contains("<MPD", ignoreCase = true)) ||
                    headText.startsWith("<MPD", ignoreCase = true)
                val boxTag = if (readCount >= 8) String(headBuf, 4, 4, Charsets.US_ASCII) else ""
                val majorBrand = if (readCount >= 12) String(headBuf, 8, 4, Charsets.US_ASCII) else ""
                val isQuickTimeMovMagic = (boxTag == "ftyp" && majorBrand.startsWith("qt")) ||
                    boxTag == "moov" || boxTag == "mdat" || boxTag == "wide" || boxTag == "free"
                val isMp4Magic = boxTag == "ftyp" && !majorBrand.startsWith("qt")
                val isEbmlMagic = readCount >= 4 &&
                    headBuf[0] == 0x1A.toByte() && headBuf[1] == 0x45.toByte() &&
                    headBuf[2] == 0xDF.toByte() && headBuf[3] == 0xA3.toByte()
                val isWebmMagic = isEbmlMagic && (
                    contentType.contains("webm") ||
                        lowerDispName.endsWith(".webm") ||
                        String(headBuf, 0, readCount.coerceAtMost(64), Charsets.ISO_8859_1).contains("webm", ignoreCase = true)
                    )
                val isAviMagic = readCount >= 12 &&
                    String(headBuf, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                    String(headBuf, 8, 4, Charsets.US_ASCII) == "AVI "
                val isFlvMagic = readCount >= 4 &&
                    headBuf[0] == 'F'.code.toByte() && headBuf[1] == 'L'.code.toByte() &&
                    headBuf[2] == 'V'.code.toByte() && headBuf[3] == 0x01.toByte()
                val isMpegTsMagic = readCount >= 189 && headBuf[0] == 0x47.toByte() && headBuf[188] == 0x47.toByte()

                val dispExtFormat = validExtensions.firstOrNull { (ext, _) -> lowerDispName.endsWith(ext) }?.second

                val isVideoMime = contentType.startsWith("video/") ||
                    contentType.contains("mpegurl") ||
                    contentType.contains("dash+xml") ||
                    contentType.contains("matroska") ||
                    contentType.contains("quicktime")

                val isLargeBinaryStream = (contentType.contains("octet-stream") || contentType.isBlank()) &&
                    totalLength > 5L * 1024L * 1024L

                val baseFormat = when {
                    isHlsMagic || contentType.contains("mpegurl") -> "HLS"
                    isDashMagic || contentType.contains("dash+xml") -> "DASH"
                    isQuickTimeMovMagic || contentType.contains("quicktime") || dispExtFormat == "MOV" -> "MOV"
                    isWebmMagic || contentType.contains("webm") -> "WEBM"
                    isEbmlMagic || contentType.contains("matroska") || dispExtFormat == "MKV" -> "MKV"
                    isAviMagic || contentType.contains("msvideo") -> "AVI"
                    isFlvMagic || contentType.contains("x-flv") -> "FLV"
                    isMp4Magic || contentType.contains("mp4") -> "MP4"
                    isMpegTsMagic || contentType.contains("mp2t") -> "TS"
                    dispExtFormat != null -> dispExtFormat
                    isVideoMime || isLargeBinaryStream -> "VIDEO"
                    else -> null
                } ?: return@runCatching null

                // Skip tiny non-manifest fragments if we accidentally probed a tiny segment
                if (baseFormat == "VIDEO" && totalLength in 1L..(350_000L)) return@runCatching null

                val parsedHost = runCatching { Uri.parse(finalUrl).host.orEmpty() }.getOrDefault("")
                val title = dispFileName.takeIf { it.isNotBlank() && it != "downloadfile.bin" && !it.endsWith(".html", true) }
                    ?: pageTitle.takeIf { it.isNotBlank() && it != "about:blank" }
                    ?: parsedHost.ifBlank { "Captured Stream" }
                val finalFormat = refineFormatWithHevcHint(baseFormat, "$title $finalUrl")

                DetectedMedia(
                    url = finalUrl,
                    title = title.take(56),
                    format = finalFormat,
                    headers = cleanHeaders,
                    host = parsedHost,
                    sizeLabel = formatBytes(totalLength)
                )
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    // 1DM-STYLE HLS MASTER PLAYLIST QUALITY PARSER:
    // Parses #EXT-X-STREAM-INF variants (e.g., 1080p, 720p, 480p) so user can pick exact quality to Play or Download!
    suspend fun parseHlsMasterVariants(masterMedia: DetectedMedia): List<DetectedMedia> = withContext(Dispatchers.IO) {
        if (!masterMedia.format.startsWith("HLS", ignoreCase = true)) return@withContext emptyList()
        runCatching {
            val conn = NexusHttpUtils.openRedirectSafeConnection(
                initialUrl = masterMedia.url,
                headers = masterMedia.headers,
                connectTimeoutMs = 4000,
                readTimeoutMs = 4500
            )
            try {
                if (conn.responseCode !in 200..299) return@runCatching emptyList()
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                if (!text.contains("#EXT-X-STREAM-INF")) return@runCatching emptyList()

                val baseUrl = conn.url ?: URL(masterMedia.url)
                val lines = text.lines()
                val variants = mutableListOf<Pair<Int, DetectedMedia>>()
                var i = 0
                while (i < lines.size) {
                    val line = lines[i].trim()
                    if (line.startsWith("#EXT-X-STREAM-INF:")) {
                        val resMatch = HLS_RES_REGEX.find(line)
                        val height = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
                        val bwMatch = HLS_BW_REGEX.find(line)
                        val kbps = (bwMatch?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L) / 1000L

                        // Find the next non-comment URI line
                        var j = i + 1
                        while (j < lines.size && (lines[j].isBlank() || lines[j].trim().startsWith("#"))) {
                            j++
                        }
                        if (j < lines.size) {
                            val rawUri = lines[j].trim()
                            val resolved = runCatching { URL(baseUrl, rawUri).toString() }.getOrNull()
                            if (!resolved.isNullOrBlank() && resolved != masterMedia.url) {
                                val resTag = when {
                                    height >= 2000 -> "4K"
                                    height > 0 -> "${height}p"
                                    kbps >= 1000 -> "${String.format(Locale.US, "%.1f", kbps / 1000f)}M"
                                    kbps > 0 -> "${kbps}k"
                                    else -> "HLS"
                                }
                                val rateLabel = if (kbps >= 1000) {
                                    "${String.format(Locale.US, "%.1f", kbps / 1000f)} Mbps"
                                } else if (kbps > 0) {
                                    "${kbps} kbps"
                                } else ""

                                variants.add(
                                    height to masterMedia.copy(
                                        url = resolved,
                                        format = "HLS $resTag",
                                        sizeLabel = rateLabel
                                    )
                                )
                            }
                            i = j
                        }
                    }
                    i++
                }
                variants
                    .distinctBy { it.second.url }
                    .sortedByDescending { it.first }
                    .map { it.second }
                    .take(5)
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }

    // Inspect a WebView DownloadListener trigger (e.g. "Download file · 1.56 GB") and capture video files into StreamRadar
    fun detectFromDownload(
        url: String?,
        contentDisposition: String?,
        mimetype: String?,
        contentLength: Long,
        pageTitle: String?,
        requestHeaders: Map<String, String>
    ): DetectedMedia? {
        if (url.isNullOrBlank()) return null
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null

        val guessedName = extractFileNameFromDisposition(url, contentDisposition, mimetype)
        val lowerName = guessedName.lowercase(Locale.US)
        val lowerMime = mimetype.orEmpty().lowercase(Locale.US)
        val lowerUrl = url.lowercase(Locale.US)

        if (nonVideoDownloadExtensions.any { lowerName.endsWith(it) }) return null

        val extFormat = validExtensions.firstOrNull { (ext, _) ->
            lowerName.endsWith(ext) || lowerUrl.contains("$ext?") || lowerUrl.contains("$ext&") || lowerUrl.substringBefore("?").endsWith(ext)
        }?.second

        val isVideoMime = lowerMime.startsWith("video/") ||
            lowerMime.contains("mpegurl") ||
            lowerMime.contains("dash+xml") ||
            lowerMime.contains("matroska") ||
            lowerMime.contains("quicktime")

        val isLargeBinaryVideo = (lowerMime.contains("octet-stream") || lowerMime.isBlank()) &&
            contentLength > 15L * 1024L * 1024L

        if (extFormat == null && !isVideoMime && !isLargeBinaryVideo) return null

        val baseFormat = extFormat ?: when {
            lowerMime.contains("matroska") -> "MKV"
            lowerMime.contains("quicktime") -> "MOV"
            lowerMime.contains("webm") -> "WEBM"
            lowerMime.contains("msvideo") -> "AVI"
            lowerMime.contains("x-flv") -> "FLV"
            lowerMime.contains("mpegurl") -> "HLS"
            lowerMime.contains("dash") -> "DASH"
            lowerMime.contains("mp4") -> "MP4"
            else -> "VIDEO"
        }

        val parsedHost = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        val title = guessedName.takeIf { it.isNotBlank() && it != "downloadfile.bin" && !it.endsWith(".html", true) }
            ?: pageTitle?.takeIf { it.isNotBlank() }
            ?: parsedHost.ifBlank { "Captured Video" }
        val format = refineFormatWithHevcHint(baseFormat, "$title $url")

        return DetectedMedia(
            url = url,
            title = title.take(56),
            format = format,
            headers = filterPlaybackHeaders(requestHeaders),
            host = parsedHost,
            sizeLabel = formatBytes(contentLength)
        )
    }

    // Decide whether an unidentified download trigger (e.g., application/octet-stream with unknown size -1) should be 2KB-probed as a hidden video
    fun shouldProbeDownloadAsVideo(
        url: String?,
        contentDisposition: String?,
        mimetype: String?
    ): Boolean {
        if (url.isNullOrBlank()) return false
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        val guessed = extractFileNameFromDisposition(url, contentDisposition, mimetype).lowercase(Locale.US)
        if (nonVideoDownloadExtensions.any { guessed.endsWith(it) }) return false
        val mime = mimetype.orEmpty().lowercase(Locale.US)
        if (mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("text/") ||
            mime.contains("pdf") || mime.contains("zip") || mime.contains("android.package")
        ) {
            return false
        }
        return true
    }

    // Properly decode RFC 5987 UTF-8 filename*=UTF-8''... as well as standard filename="..." headers
    fun extractFileNameFromDisposition(
        url: String,
        contentDisposition: String?,
        mimetype: String?
    ): String {
        if (!contentDisposition.isNullOrBlank()) {
            // 1. RFC 5987: filename*=UTF-8''Movie%201080p%20HEVC.mkv
            val extMatch = RFC5987_FILENAME_REGEX.find(contentDisposition)
            if (extMatch != null) {
                val raw = extMatch.groupValues[1].trim().trim('"', '\'')
                val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
                if (decoded.isNotBlank()) return decoded
            }
            // 2. Standard: filename="Movie.mkv" or filename=Movie.mkv
            val stdMatch = STD_FILENAME_REGEX.find(contentDisposition)
            if (stdMatch != null) {
                val raw = stdMatch.groupValues[1].trim()
                if (raw.isNotBlank()) return raw
            }
        }
        return runCatching { URLUtil.guessFileName(url, contentDisposition, mimetype) }.getOrDefault("")
    }

    // Delegate HEVC/H.265 format badge refinement to shared NexusFormatters
    private fun refineFormatWithHevcHint(baseFormat: String, hintText: String): String =
        NexusFormatters.refineFormatWithHevcHint(baseFormat, hintText)

    // --- ZERO-BLOAT IN-APP TELEGRAM ROUTER (Stays 100% inside ShreeSurf via web.telegram.org/k/) ---
    fun isTelegramUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.trim().lowercase(Locale.US)
        if (lower.startsWith("tg://")) return true
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val host = runCatching { Uri.parse(lower).host.orEmpty() }.getOrDefault("").removePrefix("www.")
        if (host == "web.telegram.org") return false
        return host == "t.me" || host == "telegram.me" || host == "telegram.dog"
    }

    // Convert any t.me / telegram.me / tg:// deep link into an in-app Telegram Web K URL preserving bot ?start= payload
    fun toTelegramWebUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase(Locale.US)
        val tgAddr = if (lower.startsWith("tg://")) {
            trimmed
        } else {
            val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return "https://web.telegram.org/k/"
            val segs = uri.pathSegments.orEmpty().filter { it.isNotBlank() }
            val startParam = uri.getQueryParameter("start")
            val startApp = uri.getQueryParameter("startapp")
            val startGroup = uri.getQueryParameter("startgroup")
            when {
                segs.isEmpty() -> return "https://web.telegram.org/k/"
                segs[0].startsWith("+") -> {
                    val hash = segs[0].removePrefix("+")
                    "tg://join?invite=$hash"
                }
                segs[0].equals("joinchat", ignoreCase = true) && segs.size >= 2 -> {
                    "tg://join?invite=${segs[1]}"
                }
                segs[0].equals("c", ignoreCase = true) && segs.size >= 2 -> {
                    val chatId = segs[1]
                    val postId = segs.getOrNull(2)?.takeIf { it.all(Char::isDigit) }
                    if (!postId.isNullOrBlank()) {
                        "tg://privatepost?channel=$chatId&post=$postId"
                    } else {
                        return "https://web.telegram.org/k/#-100$chatId"
                    }
                }
                else -> {
                    val domain = segs[0]
                    val post = segs.getOrNull(1)?.takeIf { it.all(Char::isDigit) }
                    buildString {
                        append("tg://resolve?domain=").append(domain)
                        if (!post.isNullOrBlank()) append("&post=").append(post)
                        if (!startParam.isNullOrBlank()) append("&start=").append(startParam)
                        if (!startGroup.isNullOrBlank()) append("&startgroup=").append(startGroup)
                        if (!startApp.isNullOrBlank()) append("&startapp=").append(startApp)
                    }
                }
            }
        }
        val encoded = runCatching { java.net.URLEncoder.encode(tgAddr, "UTF-8") }.getOrDefault(tgAddr)
        return "https://web.telegram.org/k/#?tgaddr=$encoded"
    }

    // Build a StreamRadar card for a captured Telegram download/bot/channel link (Bookmarkable & 1-tap In-App Open)
    fun buildTelegramDetectedMedia(rawUrl: String, pageTitle: String, buttonLabel: String = ""): DetectedMedia {
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull()
        val domainHint = if (rawUrl.startsWith("tg://", ignoreCase = true)) {
            uri?.getQueryParameter("domain").orEmpty()
        } else {
            uri?.pathSegments?.firstOrNull().orEmpty()
        }
        val cleanPage = pageTitle
            .takeIf { it.isNotBlank() && it != "about:blank" && !it.startsWith("http", ignoreCase = true) }
            .orEmpty()
        val cleanLabel = buttonLabel
            .replace("↗", "")
            .trim()
            .takeIf { it.isNotBlank() && !it.equals("Open Telegram download", ignoreCase = true) && !it.equals("Telegram", ignoreCase = true) }
            .orEmpty()
        val title = when {
            cleanPage.isNotBlank() && domainHint.isNotBlank() -> "$cleanPage (@$domainHint)"
            cleanPage.isNotBlank() -> cleanPage
            cleanLabel.isNotBlank() -> cleanLabel
            domainHint.isNotBlank() -> "@$domainHint (Telegram)"
            else -> "Telegram Link"
        }
        return DetectedMedia(
            url = rawUrl,
            title = title.take(56),
            format = "TG",
            headers = emptyMap(),
            host = if (domainHint.isNotBlank()) "t.me/$domainHint" else "t.me",
            sizeLabel = "In-App"
        )
    }

    private fun parseTotalLengthFromHeaders(contentRange: String, fallbackLen: Long): Long {
        val slash = contentRange.lastIndexOf('/')
        if (slash != -1 && slash < contentRange.length - 1) {
            val parsed = contentRange.substring(slash + 1).trim().toLongOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return fallbackLen
    }

    private fun filterPlaybackHeaders(requestHeaders: Map<String, String>): Map<String, String> = buildMap {
        requestHeaders.forEach { (k, v) ->
            val kl = k.lowercase(Locale.US)
            if (kl == "referer" || kl == "user-agent" || kl == "cookie" || kl == "origin") {
                put(k, v)
            }
        }
    }

    // Delegate byte size formatting (empty on <= 0) to shared NexusFormatters
    fun formatBytes(bytes: Long): String = NexusFormatters.formatBytes(bytes, emptyOnNonPositive = true)

    // ALL-FRAMES DOCUMENT_START SNIFFER JS (Injected via WebViewCompat.addDocumentStartJavaScript with setOf("*")!)
    // - Runs inside BOTH main frame AND EVERY cross-origin <iframe> video player BEFORE player JS executes
    // - Auto-lightweight mode on web.telegram.org (zero fetch/XHR overhead, native chunked blob download bridge!)
    // - Scans page <a> download buttons for Telegram links (t.me / tg://) for instant StreamRadar capture & bookmarking
    fun getDocumentStartSnifferJs(): String = """
        (function() {
            if (window.__shreeSnifferStartInstalled) return;
            window.__shreeSnifferStartInstalled = true;

            var curHost = (location.hostname || '').toLowerCase();
            var curHref = (location.href || '').toLowerCase();
            // Never hook fetch/XHR/DOM inside Cloudflare Turnstile/WAF challenges, CAPTCHAs, or OAuth login frames
            if (!curHost ||
                curHost === 'challenges.cloudflare.com' || curHost.endsWith('.cloudflare.com') ||
                curHost === 'hcaptcha.com' || curHost.endsWith('.hcaptcha.com') ||
                curHost === 'recaptcha.net' || curHost.endsWith('.recaptcha.net') ||
                curHost === 'accounts.google.com' || curHost === 'login.microsoftonline.com' ||
                curHref.indexOf('/cdn-cgi/challenge-platform') !== -1 ||
                curHref.indexOf('/cdn-cgi/l/chk_') !== -1 ||
                curHref.indexOf('__cf_chl_') !== -1
            ) return;
            var isTelegramWeb = (curHost === 'web.telegram.org' || curHost.endsWith('.telegram.org'));

            // On web.telegram.org: 0-lag mode + True Range-Seekable /k/stream/{json} Capture + Zero Unwanted Browser Downloads!
            if (isTelegramWeb) {
                var tgCapturedSet = {};
                var tgBlobCache = {};
                var tgDocMetaById = {};
                var tgDocMetaByName = {};
                var tgLastClickedVideoMeta = null;
                var tgLastClickedAt = 0;
                var tgBypassClickDocId = null;
                var videoExtRe = /\.(mkv|mp4|mov|webm|avi|flv|m4v|m2ts|mpg|mpeg|3gp|hevc|h265)(\?|#|&|$)/i;

                function isVideoFileMeta(name, mime) {
                    var n = String(name || '');
                    var m = String(mime || '').toLowerCase();
                    if (videoExtRe.test(n)) return true;
                    if (m.indexOf('video/') === 0 || m.indexOf('matroska') !== -1 || m.indexOf('quicktime') !== -1) return true;
                    return false;
                }

                function inferTgMime(name, mime) {
                    if (mime && String(mime).indexOf('video/') === 0) return String(mime);
                    var n = String(name || '').toLowerCase();
                    if (n.indexOf('.mkv') !== -1) return 'video/x-matroska';
                    if (n.indexOf('.mov') !== -1) return 'video/quicktime';
                    if (n.indexOf('.webm') !== -1) return 'video/webm';
                    if (n.indexOf('.avi') !== -1) return 'video/x-msvideo';
                    if (n.indexOf('.flv') !== -1) return 'video/x-flv';
                    return mime || 'video/mp4';
                }

                function normalizeFileRef(ref) {
                    if (!ref) return [];
                    if (Array.isArray(ref)) return ref.slice();
                    if (ArrayBuffer.isView(ref)) return Array.from(new Uint8Array(ref.buffer, ref.byteOffset, ref.byteLength));
                    if (ref instanceof ArrayBuffer) return Array.from(new Uint8Array(ref));
                    if (typeof ref === 'object') {
                        var out = [];
                        for (var k = 0; k < 128; k++) {
                            if (typeof ref[k] === 'number') out.push(ref[k]);
                            else break;
                        }
                        if (out.length > 0) return out;
                    }
                    return [];
                }

                function extractDocFileName(doc) {
                    if (!doc || typeof doc !== 'object') return '';
                    if (typeof doc.file_name === 'string' && doc.file_name) return doc.file_name;
                    if (typeof doc.fileName === 'string' && doc.fileName) return doc.fileName;
                    var attrs = doc.attributes;
                    if (Array.isArray(attrs)) {
                        for (var i = 0; i < attrs.length; i++) {
                            var a = attrs[i];
                            if (a && typeof a.file_name === 'string' && a.file_name) return a.file_name;
                        }
                    }
                    return '';
                }

                var tgLastClickedDocEl = null;
                var tgAutoReportedIds = {};
                var tgAutoReportedOrder = [];
                var tgBlobCacheOrder = [];

                // Bound JS cache maps so long Telegram Web K sessions never leak WebView RAM
                function putBoundedMap(map, order, key, val, maxEntries) {
                    if (!Object.prototype.hasOwnProperty.call(map, key)) {
                        order.push(key);
                        while (order.length > maxEntries) {
                            var oldest = order.shift();
                            if (oldest != null) delete map[oldest];
                        }
                    }
                    map[key] = val;
                }

                function storeTgDocMeta(doc) {
                    try {
                        if (!doc || typeof doc !== 'object') return;
                        var id = doc.id != null ? String(doc.id) : '';
                        var accessHash = doc.access_hash != null ? String(doc.access_hash) : '';
                        var dcId = Number(doc.dc_id || doc.dcId || 0);
                        var size = Number(doc.size || 0);
                        if (!id || !accessHash || !dcId || size <= 0) return;
                        var fileName = extractDocFileName(doc);
                        var mime = String(doc.mime_type || doc.mimeType || '');
                        if (!isVideoFileMeta(fileName, mime)) return;
                        var fref = normalizeFileRef(doc.file_reference);
                        var meta = {
                            id: id,
                            accessHash: accessHash,
                            dcId: dcId,
                            size: size,
                            fileRef: fref,
                            mimeType: inferTgMime(fileName, mime),
                            fileName: fileName || ('Telegram_Video_' + id + '.mkv')
                        };
                        tgDocMetaById[id] = meta;
                        if (meta.fileName) {
                            tgDocMetaByName[meta.fileName.toLowerCase()] = meta;
                        }
                        // AUTO-CAPTURE: Immediately list real video files (>= 2 MB) in StreamRadar with ZERO bytes downloaded!
                        if (size >= 2 * 1024 * 1024 && !tgAutoReportedIds[id]) {
                            putBoundedMap(tgAutoReportedIds, tgAutoReportedOrder, id, true, 250);
                            var autoUrl = buildTgStreamUrl(meta);
                            if (window.ShreeBridge && window.ShreeBridge.onTelegramStreamAutoCaptured) {
                                window.ShreeBridge.onTelegramStreamAutoCaptured(
                                    autoUrl,
                                    meta.fileName,
                                    meta.mimeType,
                                    meta.size
                                );
                            }
                        }
                    } catch (e) {}
                }

                function buildTgStreamUrl(meta) {
                    var payload = {
                        dcId: meta.dcId,
                        location: {
                            _: 'inputDocumentFileLocation',
                            id: meta.id,
                            access_hash: meta.accessHash,
                            file_reference: meta.fileRef
                        },
                        size: meta.size,
                        mimeType: meta.mimeType,
                        fileName: meta.fileName
                    };
                    return new URL('stream/' + encodeURIComponent(JSON.stringify(payload)), location.href).href;
                }

                // Ultra-lightweight bounded sniffer (<0.3ms) that learns ALL chat video document MTProto locations from Worker/MessagePort/SW traffic
                var skipKeys = {
                    bytes: 1, stripped_bytes: 1, thumbs: 1, video_thumbs: 1, waveform: 1,
                    entities: 1, reactions: 1, users: 1, chats: 1, file_reference: 1,
                    photo: 1, sizes: 1, participants: 1, dialogs: 1, pFlags: 1,
                    peers: 1, stickers: 1, emoji: 1, colors: 1, reply_markup: 1
                };
                function sniffTgDocs(root) {
                    if (!root || typeof root !== 'object') return;
                    var stack = [{ v: root, d: 0 }];
                    var visited = 0;
                    while (stack.length > 0 && visited < 2500) {
                        var cur = stack.pop();
                        var obj = cur.v;
                        var depth = cur.d;
                        if (!obj || typeof obj !== 'object') continue;
                        if (ArrayBuffer.isView(obj) || obj instanceof ArrayBuffer || obj instanceof Blob) continue;
                        visited++;
                        if (obj._ === 'document' && obj.id && obj.access_hash) {
                            storeTgDocMeta(obj);
                            continue;
                        }
                        if (obj.location && obj.location._ === 'inputDocumentFileLocation' && obj.dcId && obj.size) {
                            storeTgDocMeta({
                                id: obj.location.id,
                                access_hash: obj.location.access_hash,
                                file_reference: obj.location.file_reference,
                                dc_id: obj.dcId,
                                size: obj.size,
                                mime_type: obj.mimeType,
                                file_name: obj.fileName
                            });
                            continue;
                        }
                        if (depth >= 8) continue;
                        if (Array.isArray(obj)) {
                            var lim = Math.min(obj.length, 120);
                            for (var i = 0; i < lim; i++) {
                                var item = obj[i];
                                if (item && typeof item === 'object') stack.push({ v: item, d: depth + 1 });
                            }
                        } else {
                            var keys = Object.keys(obj);
                            var klim = Math.min(keys.length, 160);
                            for (var k = 0; k < klim; k++) {
                                var key = keys[k];
                                if (skipKeys[key]) continue;
                                var val = obj[key];
                                if (val && typeof val === 'object') stack.push({ v: val, d: depth + 1 });
                            }
                        }
                    }
                }

                function patchMessageEndpoint(proto) {
                    if (!proto) return;
                    try {
                        var origPost = proto.postMessage;
                        if (origPost) {
                            proto.postMessage = function(msg) {
                                try { if (msg && typeof msg === 'object') sniffTgDocs(msg); } catch (e) {}
                                return origPost.apply(this, arguments);
                            };
                        }
                    } catch (e) {}
                    try {
                        var origAdd = proto.addEventListener;
                        if (origAdd) {
                            proto.addEventListener = function(type, listener, opts) {
                                if (type === 'message' && typeof listener === 'function') {
                                    var wrapped = function(ev) {
                                        try { if (ev && ev.data && typeof ev.data === 'object') sniffTgDocs(ev.data); } catch (e) {}
                                        return listener.apply(this, arguments);
                                    };
                                    return origAdd.call(this, type, wrapped, opts);
                                }
                                return origAdd.apply(this, arguments);
                            };
                        }
                    } catch (e) {}
                    try {
                        var desc = Object.getOwnPropertyDescriptor(proto, 'onmessage');
                        if (desc && desc.set) {
                            Object.defineProperty(proto, 'onmessage', {
                                get: desc.get,
                                set: function(fn) {
                                    if (typeof fn === 'function') {
                                        var wrappedOnMsg = function(ev) {
                                            try { if (ev && ev.data && typeof ev.data === 'object') sniffTgDocs(ev.data); } catch (e) {}
                                            return fn.apply(this, arguments);
                                        };
                                        return desc.set.call(this, wrappedOnMsg);
                                    }
                                    return desc.set.call(this, fn);
                                },
                                configurable: true
                            });
                        }
                    } catch (e) {}
                }
                patchMessageEndpoint(window.Worker && Worker.prototype);
                patchMessageEndpoint(window.MessagePort && MessagePort.prototype);
                patchMessageEndpoint(window.ServiceWorker && ServiceWorker.prototype);
                patchMessageEndpoint(window.ServiceWorkerContainer && ServiceWorkerContainer.prototype);

                // Cancel any active in-bubble Telegram Web K download spinner so ZERO mobile data is wasted!
                function cancelTgBubbleDownload(el) {
                    try {
                        var root = el || document;
                        var spinners = root.querySelectorAll ? root.querySelectorAll('.document.is-downloading, .document-container.is-downloading, .preloader-container.is-visible, .media-container .preloader-container') : [];
                        for (var i = 0; i < spinners.length; i++) {
                            var node = spinners[i];
                            var doc = node.closest ? (node.closest('.document[data-doc-id], .document-container') || node) : node;
                            var docId = doc.getAttribute ? (doc.getAttribute('data-doc-id') || '') : '';
                            var btn = doc.querySelector ? (doc.querySelector('.document-ico, .preloader-container, .btn-icon') || doc) : doc;
                            if (docId) tgBypassClickDocId = docId;
                            try { btn.click(); } catch (ce) {}
                        }
                    } catch (e) {}
                }

                // Kill any background <video> buffering & optional spinning bubble downloads inside Telegram Web K!
                window.__shreeStopTgBrowserDownloads = function(cancelBubbles) {
                    try {
                        var vids = document.querySelectorAll('video');
                        for (var i = 0; i < vids.length; i++) {
                            try {
                                vids[i].pause();
                                vids[i].removeAttribute('src');
                                vids[i].load();
                            } catch (ve) {}
                        }
                        if (cancelBubbles) {
                            cancelTgBubbleDownload(document);
                        }
                    } catch (e) {}
                };

                var tgStreamVerifiedCache = {};

                function reportTgStream(streamUrl, fileName, mime, sizeBytes, forceNotify) {
                    if (!streamUrl || typeof streamUrl !== 'string') return;
                    try {
                        if (streamUrl.indexOf('blob:') !== 0 && streamUrl.indexOf('http://') !== 0 && streamUrl.indexOf('https://') !== 0) {
                            streamUrl = new URL(streamUrl, location.href).href;
                        }
                    } catch (e) { return; }
                    var key = streamUrl.slice(0, 220) + '|' + (fileName || '');
                    if (!forceNotify && tgCapturedSet[key]) return;
                    tgCapturedSet[key] = true;
                    if (window.ShreeBridge && window.ShreeBridge.onTelegramStreamCaptured) {
                        window.ShreeBridge.onTelegramStreamCaptured(
                            streamUrl,
                            String(fileName || ''),
                            String(mime || ''),
                            Number(sizeBytes || -1)
                        );
                    }
                }

                // Report a direct /k/stream/{json} URL immediately with ZERO wasted probe bytes when metadata is already known!
                function verifyAndReportTgStream(meta, onFail, forceNotify) {
                    try {
                        var streamUrl = tgStreamVerifiedCache[meta.id] || buildTgStreamUrl(meta);
                        tgStreamVerifiedCache[meta.id] = streamUrl;
                        reportTgStream(streamUrl, meta.fileName, meta.mimeType, meta.size, true);
                    } catch (e) {
                        if (onFail) onFail();
                    }
                }

                function parseStreamJsonMeta(url) {
                    try {
                        var idx = url.indexOf('/stream/');
                        if (idx === -1) return null;
                        var raw = url.slice(idx + 8).split('?')[0].split('#')[0];
                        return JSON.parse(decodeURIComponent(raw));
                    } catch (e) { return null; }
                }

                function bytesToBase64(uint8) {
                    var bin = '';
                    var chunk = 8192;
                    for (var i = 0; i < uint8.length; i += chunk) {
                        bin += String.fromCharCode.apply(null, uint8.subarray(i, Math.min(i + chunk, uint8.length)));
                    }
                    return btoa(bin);
                }

                // 1A. Progressive Stream Pump for fallback one-shot /k/d/<id> ServiceWorker downloads (AbortController-backed so idle pulls stop immediately!)
                var activeTgPulls = {};
                var activeTgAbortControllers = {};
                window.__shreeAbortTgProgressive = function(streamId) {
                    try {
                        var ctrl = activeTgAbortControllers[streamId];
                        if (ctrl) {
                            ctrl.abort();
                            delete activeTgAbortControllers[streamId];
                        }
                        delete activeTgPulls[streamId];
                    } catch (e) {}
                };

                window.__shreeStartTgProgressive = function(streamId, sourceUrl) {
                    if (!streamId || !sourceUrl || activeTgPulls[streamId]) return;
                    activeTgPulls[streamId] = true;
                    var ctrl = (typeof AbortController !== 'undefined') ? new AbortController() : null;
                    if (ctrl) activeTgAbortControllers[streamId] = ctrl;
                    var fetchOpts = ctrl ? { signal: ctrl.signal, cache: 'no-store' } : { cache: 'no-store' };
                    fetch(sourceUrl, fetchOpts).then(function(resp) {
                        if (!resp || !resp.ok || !resp.body || !resp.body.getReader) {
                            delete activeTgPulls[streamId];
                            delete activeTgAbortControllers[streamId];
                            if (window.ShreeBridge && window.ShreeBridge.finishTgLive) window.ShreeBridge.finishTgLive(streamId, true);
                            return;
                        }
                        var ct = (resp.headers && resp.headers.get('content-type')) || 'video/x-matroska';
                        var cl = parseInt((resp.headers && resp.headers.get('content-length')) || '-1', 10);
                        if (window.ShreeBridge && window.ShreeBridge.setTgLiveMeta) {
                            window.ShreeBridge.setTgLiveMeta(streamId, isNaN(cl) ? -1 : cl, ct);
                        }
                        var reader = resp.body.getReader();
                        var pending = [];
                        var pendingBytes = 0;
                        var firstChunkSent = false;

                        function flushPending() {
                            if (pendingBytes <= 0) return;
                            var merged = new Uint8Array(pendingBytes);
                            var off = 0;
                            for (var p = 0; p < pending.length; p++) {
                                merged.set(pending[p], off);
                                off += pending[p].length;
                            }
                            pending = [];
                            pendingBytes = 0;
                            firstChunkSent = true;
                            if (window.ShreeBridge && window.ShreeBridge.appendTgLiveChunk) {
                                window.ShreeBridge.appendTgLiveChunk(streamId, bytesToBase64(merged));
                            }
                        }

                        function pump() {
                            if (!activeTgPulls[streamId]) {
                                try { reader.cancel(); } catch (ce) {}
                                return;
                            }
                            return reader.read().then(function(res) {
                                if (res.done) {
                                    flushPending();
                                    delete activeTgPulls[streamId];
                                    delete activeTgAbortControllers[streamId];
                                    if (window.ShreeBridge && window.ShreeBridge.finishTgLive) {
                                        window.ShreeBridge.finishTgLive(streamId, false);
                                    }
                                    return;
                                }
                                if (res.value && res.value.length > 0) {
                                    pending.push(res.value);
                                    pendingBytes += res.value.length;
                                    var threshold = firstChunkSent ? (192 * 1024) : (64 * 1024);
                                    if (pendingBytes >= threshold) {
                                        flushPending();
                                    }
                                }
                                return pump();
                            });
                        }
                        return pump();
                    }).catch(function() {
                        delete activeTgPulls[streamId];
                        delete activeTgAbortControllers[streamId];
                        if (window.ShreeBridge && window.ShreeBridge.finishTgLive) {
                            window.ShreeBridge.finishTgLive(streamId, true);
                        }
                    });
                };

                // 1B. Byte-Exact On-Demand Range Fetcher for /k/stream/{json} & blob: URLs
                // Strictly verifies Content-Range vs HTTP 200 offsets and aborts hung fetches cleanly so byte-0 data NEVER corrupts mid-file MKV clusters!
                window.__shreeFetchTgRange = function(reqId, sourceUrl, start, end) {
                    function sendBridgeBytes(status, total, rStart, rEnd, ct, uint8) {
                        try {
                            if (window.ShreeBridge && window.ShreeBridge.pushTgRange) {
                                window.ShreeBridge.pushTgRange(reqId, status, total, rStart, rEnd, ct || 'video/mp4', bytesToBase64(uint8));
                            }
                        } catch (e2) {
                            if (window.ShreeBridge && window.ShreeBridge.onTgRangeError) window.ShreeBridge.onTgRangeError(reqId);
                        }
                    }
                    function failReq() {
                        if (window.ShreeBridge && window.ShreeBridge.onTgRangeError) window.ShreeBridge.onTgRangeError(reqId);
                    }

                    try {
                        if (sourceUrl.indexOf('blob:') === 0) {
                            var blobPromise = tgBlobCache[sourceUrl]
                                ? Promise.resolve(tgBlobCache[sourceUrl])
                                : fetch(sourceUrl).then(function(r) { return r.blob(); }).then(function(b) {
                                    putBoundedMap(tgBlobCache, tgBlobCacheOrder, sourceUrl, b, 4);
                                    return b;
                                });
                            blobPromise.then(function(blob) {
                                var total = blob.size || 0;
                                if (start >= total) { failReq(); return; }
                                var clampedEnd = Math.min(end, Math.max(0, total - 1));
                                var slice = blob.slice(start, clampedEnd + 1);
                                return slice.arrayBuffer().then(function(ab) {
                                    sendBridgeBytes(206, total, start, clampedEnd, blob.type || 'video/mp4', new Uint8Array(ab));
                                });
                            }).catch(failReq);
                            return;
                        }

                        var targetLen = Math.max(1, (end - start + 1));
                        var ctrl = (typeof AbortController !== 'undefined') ? new AbortController() : null;
                        var timer = ctrl ? setTimeout(function() { try { ctrl.abort(); } catch (ae) {} }, 25000) : null;
                        var fetchOpts = { headers: { 'Range': 'bytes=' + start + '-' + end }, cache: 'no-store' };
                        if (ctrl) fetchOpts.signal = ctrl.signal;

                        fetch(sourceUrl, fetchOpts).then(function(resp) {
                            if (!resp || (!resp.ok && resp.status !== 206)) {
                                if (timer) clearTimeout(timer);
                                failReq();
                                return;
                            }
                            var ct = (resp.headers && resp.headers.get('content-type')) || 'video/mp4';
                            var cr = (resp.headers && resp.headers.get('content-range')) || '';
                            var total = -1;
                            var rStart = 0;
                            var m = /bytes\s+(\d+)-(\d+)\/(\d+|\*)/i.exec(cr);
                            if (m) {
                                rStart = parseInt(m[1], 10);
                                if (m[3] !== '*') total = parseInt(m[3], 10);
                                // Reject responses that start AFTER the requested byte offset!
                                if (isNaN(rStart) || rStart > start) {
                                    if (timer) clearTimeout(timer);
                                    if (ctrl) try { ctrl.abort(); } catch (ae) {}
                                    failReq();
                                    return;
                                }
                            } else {
                                // HTTP 200 without Content-Range ALWAYS starts at byte 0 — never pretend it starts at `start`!
                                rStart = 0;
                                var cl = parseInt((resp.headers && resp.headers.get('content-length')) || '-1', 10);
                                if (!isNaN(cl) && cl > 0) total = cl;
                                if (start > 4 * 1024 * 1024) {
                                    if (timer) clearTimeout(timer);
                                    if (ctrl) try { ctrl.abort(); } catch (ae) {}
                                    failReq();
                                    return;
                                }
                            }

                            var skipBytes = start - rStart;
                            var needTotal = skipBytes + targetLen;

                            function emitWindow(parts, got) {
                                if (timer) clearTimeout(timer);
                                if (got <= skipBytes) {
                                    failReq();
                                    return;
                                }
                                var outLen = Math.min(got - skipBytes, targetLen);
                                var out = new Uint8Array(outLen);
                                var streamPos = 0;
                                var outPos = 0;
                                for (var i = 0; i < parts.length && outPos < outLen; i++) {
                                    var p = parts[i];
                                    var pEnd = streamPos + p.length;
                                    if (pEnd > skipBytes) {
                                        var localStart = Math.max(0, skipBytes - streamPos);
                                        var copyCount = Math.min(p.length - localStart, outLen - outPos);
                                        out.set(p.subarray(localStart, localStart + copyCount), outPos);
                                        outPos += copyCount;
                                    }
                                    streamPos = pEnd;
                                }
                                sendBridgeBytes(206, total, start, start + out.length - 1, ct, out);
                            }

                            if (resp.body && resp.body.getReader) {
                                var reader = resp.body.getReader();
                                var parts = [];
                                var got = 0;
                                function readSlice() {
                                    return reader.read().then(function(res) {
                                        if (res.value && res.value.length > 0) {
                                            parts.push(res.value);
                                            got += res.value.length;
                                        }
                                        if (res.done || got >= needTotal) {
                                            try { reader.cancel(); } catch (ce) {}
                                            emitWindow(parts, got);
                                            return;
                                        }
                                        return readSlice();
                                    });
                                }
                                return readSlice();
                            }
                            return resp.arrayBuffer().then(function(ab) {
                                var full = new Uint8Array(ab);
                                emitWindow([full], full.length);
                            });
                        }).catch(function() {
                            if (timer) clearTimeout(timer);
                            failReq();
                        });
                    } catch (e) {
                        failReq();
                    }
                };

                // 2. Capture inline <video> stream URLs AND immediately pause/unload <video> so Telegram never double-downloads in the background!
                function inspectTgVideo(v) {
                    if (!v) return;
                    var src = v.currentSrc || v.src || '';
                    if (src && (src.indexOf('/stream/') !== -1 || src.indexOf('blob:') === 0)) {
                        var meta = parseStreamJsonMeta(src);
                        var fname = (meta && meta.fileName) || ('Telegram_Video_' + Date.now() + '.mp4');
                        var mime = (meta && meta.mimeType) || 'video/mp4';
                        var sz = (meta && meta.size) || -1;
                        reportTgStream(src, fname, mime, sz, true);
                        // Stop Telegram's built-in <video> from buffering in background & wasting mobile data!
                        try {
                            v.pause();
                            if (src.indexOf('/stream/') !== -1) {
                                v.removeAttribute('src');
                                v.load();
                            }
                        } catch (ve) {}
                    }
                }
                document.addEventListener('loadstart', function(e) { if (e.target && e.target.tagName === 'VIDEO') inspectTgVideo(e.target); }, true);
                document.addEventListener('loadedmetadata', function(e) { if (e.target && e.target.tagName === 'VIDEO') inspectTgVideo(e.target); }, true);
                document.addEventListener('playing', function(e) { if (e.target && e.target.tagName === 'VIDEO') inspectTgVideo(e.target); }, true);

                // 3. Click-Interception on Telegram Video Document Bubbles:
                // Captures true Range-seekable /k/stream/{json} directly AND stops Telegram from downloading the file in the browser!
                function findDocMetaForElement(docEl) {
                    if (!docEl) return null;
                    var docId = docEl.getAttribute('data-doc-id');
                    if (docId && tgDocMetaById[docId]) return tgDocMetaById[docId];
                    var innerDoc = docEl.querySelector ? docEl.querySelector('[data-doc-id]') : null;
                    if (innerDoc) {
                        var innerId = innerDoc.getAttribute('data-doc-id');
                        if (innerId && tgDocMetaById[innerId]) return tgDocMetaById[innerId];
                    }
                    var nameEl = docEl.querySelector ? docEl.querySelector('.document-name') : null;
                    var rawName = nameEl ? (nameEl.textContent || '').trim().toLowerCase() : '';
                    if (rawName && tgDocMetaByName[rawName]) return tgDocMetaByName[rawName];
                    return null;
                }

                document.addEventListener('click', function(e) {
                    try {
                        var target = e.target;
                        if (!target || !target.closest) return;
                        var docEl = target.closest('.document[data-doc-id], .document-container[data-doc-id], .document-container, [data-doc-id]');
                        if (!docEl) return;
                        tgLastClickedDocEl = docEl;
                        var docId = docEl.getAttribute('data-doc-id') || (docEl.querySelector('[data-doc-id]') && docEl.querySelector('[data-doc-id]').getAttribute('data-doc-id')) || '';
                        if (docId && tgBypassClickDocId === docId) {
                            tgBypassClickDocId = null;
                            return;
                        }
                        var meta = findDocMetaForElement(docEl);
                        if (!meta || !isVideoFileMeta(meta.fileName, meta.mimeType)) return;
                        tgLastClickedVideoMeta = meta;
                        tgLastClickedAt = Date.now();
                        // Prevent Telegram Web K from starting an unwanted browser download (ZERO data waste)!
                        e.preventDefault();
                        e.stopPropagation();
                        e.stopImmediatePropagation();
                        verifyAndReportTgStream(meta, function() {
                            tgBypassClickDocId = docId || meta.id;
                            try { docEl.click(); } catch (ce) {}
                        }, true);
                    } catch (err) {}
                }, true);

                // 4. Block ALL programmatic browser downloads (a.click, a.dispatchEvent, iframe.src, iframe.setAttribute)
                function isTgDownloadRoute(u) {
                    if (!u || typeof u !== 'string') return false;
                    return u.indexOf('/stream/') !== -1 || u.indexOf('stream/') === 0 ||
                        u.indexOf('/d/') !== -1 || u.indexOf('d/') === 0 ||
                        u.indexOf('blob:') === 0;
                }

                function handleInterceptedTgRoute(href, fname) {
                    var meta = parseStreamJsonMeta(href);
                    var finalName = fname || (meta && meta.fileName) || '';
                    var finalMime = (meta && meta.mimeType) || '';
                    var finalSize = (meta && meta.size) || -1;
                    var isStreamOrD = href.indexOf('/stream/') !== -1 || href.indexOf('stream/') === 0 ||
                        href.indexOf('/d/') !== -1 || href.indexOf('d/') === 0;
                    if (!isVideoFileMeta(finalName, finalMime) && !isStreamOrD) return false;

                    // If Telegram tried /d/<id> fallback, upgrade to true Range-seekable /k/stream/{json} AND cancel Telegram's bubble download!
                    if (href.indexOf('/d/') !== -1 || href.indexOf('d/') === 0) {
                        var matched = (finalName && tgDocMetaByName[finalName.toLowerCase()]) ||
                            ((Date.now() - tgLastClickedAt) < 8000 ? tgLastClickedVideoMeta : null);
                        if (matched) {
                            setTimeout(function() { cancelTgBubbleDownload(tgLastClickedDocEl || document); }, 80);
                            verifyAndReportTgStream(matched, function() {
                                reportTgStream(href, finalName || matched.fileName, finalMime || matched.mimeType, finalSize > 0 ? finalSize : matched.size, true);
                            }, true);
                            return true;
                        }
                    }
                    reportTgStream(href, finalName, finalMime, finalSize, true);
                    return true;
                }

                try {
                    var origAnchorClick = HTMLAnchorElement.prototype.click;
                    HTMLAnchorElement.prototype.click = function() {
                        try {
                            var href = this.getAttribute('href') || this.href || '';
                            var fname = this.getAttribute('download') || '';
                            if (isTgDownloadRoute(href) && handleInterceptedTgRoute(href, fname)) {
                                return;
                            }
                        } catch (e) {}
                        return origAnchorClick.apply(this, arguments);
                    };
                } catch (e) {}

                try {
                    var origAnchorDispatch = HTMLAnchorElement.prototype.dispatchEvent;
                    HTMLAnchorElement.prototype.dispatchEvent = function(ev) {
                        try {
                            if (ev && ev.type === 'click') {
                                var href = this.getAttribute('href') || this.href || '';
                                var fname = this.getAttribute('download') || '';
                                if (isTgDownloadRoute(href) && handleInterceptedTgRoute(href, fname)) {
                                    return false;
                                }
                            }
                        } catch (e) {}
                        return origAnchorDispatch.apply(this, arguments);
                    };
                } catch (e) {}

                try {
                    var iframeSrcDesc = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, 'src');
                    if (iframeSrcDesc && iframeSrcDesc.set) {
                        Object.defineProperty(HTMLIFrameElement.prototype, 'src', {
                            get: iframeSrcDesc.get,
                            set: function(val) {
                                try {
                                    if (typeof val === 'string' && isTgDownloadRoute(val) && handleInterceptedTgRoute(val, '')) {
                                        return;
                                    }
                                } catch (e) {}
                                return iframeSrcDesc.set.call(this, val);
                            },
                            configurable: true
                        });
                    }
                } catch (e) {}

                try {
                    var origSetAttr = Element.prototype.setAttribute;
                    Element.prototype.setAttribute = function(name, val) {
                        try {
                            if (this.tagName === 'IFRAME' && String(name || '').toLowerCase() === 'src' && typeof val === 'string' && isTgDownloadRoute(val)) {
                                if (handleInterceptedTgRoute(val, '')) return;
                            }
                        } catch (e) {}
                        return origSetAttr.apply(this, arguments);
                    };
                } catch (e) {}

                try {
                    document.addEventListener('click', function(e) {
                        var a = e.target && e.target.closest ? e.target.closest('a[href^="blob:"]') : null;
                        if (!a) return;
                        var blobUrl = a.getAttribute('href');
                        if (!blobUrl || blobUrl.indexOf('blob:') !== 0) return;
                        var fname = a.getAttribute('download') || ('TelegramVideo_' + Date.now() + '.mp4');
                        if (isVideoFileMeta(fname, '')) {
                            e.preventDefault();
                            e.stopPropagation();
                            reportTgStream(blobUrl, fname, '', -1, true);
                            return;
                        }
                        if (!window.ShreeBridge || !window.ShreeBridge.beginBlobSave) return;
                        e.preventDefault();
                        e.stopPropagation();
                        fetch(blobUrl).then(function(r) { return r.blob(); }).then(function(blob) {
                            var id = window.ShreeBridge.beginBlobSave(fname, blob.type || 'video/mp4', blob.size || -1);
                            if (!id) return;
                            var chunkSize = 512 * 1024;
                            var offset = 0;
                            function nextChunk() {
                                if (offset >= blob.size) { window.ShreeBridge.finishBlobSave(id); return; }
                                var slice = blob.slice(offset, Math.min(offset + chunkSize, blob.size));
                                var reader = new FileReader();
                                reader.onload = function() {
                                    var res = String(reader.result || '');
                                    var comma = res.indexOf(',');
                                    window.ShreeBridge.appendBlobChunk(id, comma >= 0 ? res.slice(comma + 1) : res);
                                    offset += chunkSize;
                                    setTimeout(nextChunk, 0);
                                };
                                reader.onerror = function() { window.ShreeBridge.abortBlobSave(id); };
                                reader.readAsDataURL(slice);
                            }
                            nextChunk();
                        }).catch(function(){});
                    }, true);
                } catch (e) {}

                // Block main-thread CacheStorage writes for streamed video files so WebView Data never bloats to 1 GB+
                try {
                    if (window.Cache && Cache.prototype) {
                        var origCachePut = Cache.prototype.put;
                        if (origCachePut) {
                            Cache.prototype.put = function(req, resp) {
                                try {
                                    var rUrl = typeof req === 'string' ? req : ((req && req.url) || '');
                                    var rType = (resp && resp.headers && resp.headers.get && resp.headers.get('content-type')) || '';
                                    var rLen = parseInt((resp && resp.headers && resp.headers.get && resp.headers.get('content-length')) || '0', 10) || 0;
                                    if (rUrl.indexOf('/stream/') !== -1 || rUrl.indexOf('/d/') !== -1 || rType.indexOf('video/') === 0 || videoExtRe.test(rUrl) || rLen > 4 * 1024 * 1024) {
                                        return Promise.resolve();
                                    }
                                } catch (ce) {}
                                return origCachePut.apply(this, arguments);
                            };
                        }
                    }
                } catch (e) {}

                // Live pruner called during/after Telegram streaming to keep WebView CacheStorage/OPFS ~0 MB while preserving logins 100%
                var tgPruneBusy = false;
                window.__shreePruneTgMediaCache = function() {
                    if (tgPruneBusy) return;
                    tgPruneBusy = true;
                    setTimeout(function() { tgPruneBusy = false; }, 4000);
                    try {
                        if (window.caches && caches.keys) {
                            caches.keys().then(function(names) {
                                for (var i = 0; i < names.length; i++) {
                                    (function(cName) {
                                        var lowerName = String(cName || '').toLowerCase();
                                        if (lowerName.indexOf('file') !== -1 || lowerName.indexOf('stream') !== -1 || lowerName.indexOf('media') !== -1 || lowerName.indexOf('chunk') !== -1 || lowerName.indexOf('download') !== -1) {
                                            caches.delete(cName).catch(function(){});
                                            return;
                                        }
                                        caches.open(cName).then(function(cache) {
                                            cache.keys().then(function(reqs) {
                                                for (var j = 0; j < reqs.length; j++) {
                                                    (function(req) {
                                                        var u = String((req && req.url) || '');
                                                        if (u.indexOf('/stream/') !== -1 || u.indexOf('/d/') !== -1 || videoExtRe.test(u)) {
                                                            cache.delete(req).catch(function(){});
                                                            return;
                                                        }
                                                        cache.match(req).then(function(resp) {
                                                            if (!resp || !resp.headers) return;
                                                            var ct = String(resp.headers.get('content-type') || '').toLowerCase();
                                                            var cl = parseInt(resp.headers.get('content-length') || '0', 10) || 0;
                                                            if (ct.indexOf('video/') === 0 || cl >= 1048576) {
                                                                cache.delete(req).catch(function(){});
                                                            }
                                                        }).catch(function(){});
                                                    })(reqs[j]);
                                                }
                                            }).catch(function(){});
                                        }).catch(function(){});
                                    })(names[i]);
                                }
                            }).catch(function(){});
                        }
                    } catch (e) {}
                    try {
                        if (navigator.storage && navigator.storage.getDirectory) {
                            navigator.storage.getDirectory().then(function(root) {
                                if (!root || !root.entries) return;
                                function walkAndClean(dir, depth) {
                                    if (depth > 3 || !dir || !dir.entries) return;
                                    var it = dir.entries();
                                    function step() {
                                        it.next().then(function(res) {
                                            if (!res || res.done) return;
                                            var entryName = String(res.value[0] || '');
                                            var handle = res.value[1];
                                            if (handle && handle.kind === 'file') {
                                                if (videoExtRe.test(entryName) || entryName.indexOf('stream') !== -1 || entryName.indexOf('download') !== -1) {
                                                    dir.removeEntry(entryName).catch(function(){});
                                                } else if (handle.getFile) {
                                                    handle.getFile().then(function(f) {
                                                        if (f && f.size >= 1048576 && (videoExtRe.test(f.name || '') || String(f.type || '').indexOf('video/') === 0 || (f.size >= 8 * 1024 * 1024))) {
                                                            dir.removeEntry(entryName).catch(function(){});
                                                        }
                                                    }).catch(function(){});
                                                }
                                            } else if (handle && handle.kind === 'directory') {
                                                walkAndClean(handle, depth + 1);
                                            }
                                            step();
                                        }).catch(function(){});
                                    }
                                    step();
                                }
                                walkAndClean(root, 0);
                            }).catch(function(){});
                        }
                    } catch (e2) {}
                };

                window.__shreeRescanVideos = function() {
                    var vids = document.querySelectorAll('video');
                    for (var i = 0; i < vids.length; i++) inspectTgVideo(vids[i]);
                    // Also push any visible Telegram chat video documents into StreamRadar on demand (zero bytes downloaded!)
                    var docNodes = document.querySelectorAll('[data-doc-id]');
                    for (var d = 0; d < docNodes.length; d++) {
                        var did = docNodes[d].getAttribute('data-doc-id');
                        var m = did && tgDocMetaById[did];
                        if (m && m.size >= 2 * 1024 * 1024 && isVideoFileMeta(m.fileName, m.mimeType)) {
                            var su = buildTgStreamUrl(m);
                            if (window.ShreeBridge && window.ShreeBridge.onTelegramStreamAutoCaptured) {
                                window.ShreeBridge.onTelegramStreamAutoCaptured(su, m.fileName, m.mimeType, m.size);
                            }
                        }
                    }
                };
                return;
            }

            function reportMedia(url, mime, sizeBytes) {
                if (!url || typeof url !== 'string') return;
                if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) {
                    try { url = new URL(url, location.href).href; } catch (e) { return; }
                }
                if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;
                if (window.ShreeBridge && window.ShreeBridge.onMediaFoundWithMeta) {
                    window.ShreeBridge.onMediaFoundWithMeta(url, document.title || '', String(mime || ''), Number(sizeBytes || -1));
                } else if (window.ShreeBridge && window.ShreeBridge.onMediaFound) {
                    window.ShreeBridge.onMediaFound(url, document.title || '');
                }
            }

            function reportVideoPresent() {
                if (window.ShreeBridge && window.ShreeBridge.onVideoElementDetected) {
                    window.ShreeBridge.onVideoElementDetected();
                }
            }

            function isMediaMime(ct) {
                if (!ct) return false;
                var l = ct.toLowerCase();
                return l.indexOf('video/') === 0 ||
                    l.indexOf('mpegurl') !== -1 ||
                    l.indexOf('dash+xml') !== -1 ||
                    l.indexOf('matroska') !== -1 ||
                    l.indexOf('quicktime') !== -1;
            }

            function looksLikeMediaUrl(u) {
                if (!u || typeof u !== 'string') return false;
                var l = u.toLowerCase();
                return /\.(m3u8|mpd|mp4|mkv|webm|mov|m4v|flv|avi|m2ts|mpg|mpeg|3gp|ogv|hevc|h265)(\?|#|&|$)/.test(l) ||
                    l.indexOf('videoplayback') !== -1 ||
                    l.indexOf('mime=video') !== -1 ||
                    l.indexOf('master.m3u') !== -1 ||
                    l.indexOf('playlist.m3u') !== -1 ||
                    l.indexOf('/hls/') !== -1 ||
                    l.indexOf('/hls2/') !== -1;
            }

            function isWafChallengeDocument() {
                try {
                    var t = (document.title || '').toLowerCase();
                    if (t.indexOf('just a moment') !== -1 || t.indexOf('attention required') !== -1 || t.indexOf('checking your browser') !== -1) return true;
                    if (document.getElementById('challenge-running') ||
                        document.getElementById('challenge-stage') ||
                        document.getElementById('cf-wrapper') ||
                        document.querySelector('.cf-turnstile, script[src*="cdn-cgi/challenge-platform"], form[action*="__cf_chl"]')) {
                        return true;
                    }
                } catch (e) {}
                return false;
            }

            function installSnifferHooksSafely() {
                if (window.__shreeSnifferHooksActive || isWafChallengeDocument()) return;
                window.__shreeSnifferHooksActive = true;

                // 1. Hook window.fetch() — only bridge to Android for media URLs, video MIMEs, or disguised #EXTM3U/<MPD!
                try {
                    var origFetch = window.fetch;
                    if (origFetch) {
                        window.fetch = function(input, init) {
                            var reqUrl = (typeof input === 'string') ? input : (input && input.url);
                            if (reqUrl && looksLikeMediaUrl(reqUrl)) reportMedia(reqUrl, '', -1);
                            var p = origFetch.apply(this, arguments);
                            if (p && p.then) {
                                p.then(function(resp) {
                                    try {
                                        if (!resp) return;
                                        var finalUrl = resp.url || reqUrl || '';
                                        var ct = (resp.headers && resp.headers.get('content-type')) || '';
                                        var cl = parseInt((resp.headers && resp.headers.get('content-length')) || '-1', 10);
                                        if (isMediaMime(ct)) {
                                            reportMedia(finalUrl, ct, isNaN(cl) ? -1 : cl);
                                        } else if (looksLikeMediaUrl(finalUrl) && (ct.indexOf('text/') === 0 || ct.indexOf('octet-stream') !== -1 || ct === '')) {
                                            if (cl <= 262144 && resp.clone) {
                                                resp.clone().text().then(function(txt) {
                                                    if (!txt) return;
                                                    var head = txt.slice(0, 64).trim();
                                                    if (head.indexOf('#EXTM3U') === 0) {
                                                        reportMedia(finalUrl, 'application/vnd.apple.mpegurl', -1);
                                                    } else if (head.indexOf('<MPD') !== -1) {
                                                        reportMedia(finalUrl, 'application/dash+xml', -1);
                                                    }
                                                }).catch(function(){});
                                            }
                                        }
                                    } catch (e) {}
                                }).catch(function(){});
                            }
                            return p;
                        };
                    }
                } catch (e) {}

                // 2. Hook XMLHttpRequest — only bridge to Android for media URLs, video MIMEs, or #EXTM3U/<MPD text!
                try {
                    var origOpen = XMLHttpRequest.prototype.open;
                    var origSend = XMLHttpRequest.prototype.send;
                    XMLHttpRequest.prototype.open = function(method, url) {
                        this.__shreeReqUrl = url ? String(url) : '';
                        if (this.__shreeReqUrl && looksLikeMediaUrl(this.__shreeReqUrl)) {
                            reportMedia(this.__shreeReqUrl, '', -1);
                        }
                        return origOpen.apply(this, arguments);
                    };
                    XMLHttpRequest.prototype.send = function() {
                        var xhr = this;
                        xhr.addEventListener('load', function() {
                            try {
                                var finalUrl = xhr.responseURL || xhr.__shreeReqUrl || '';
                                if (!finalUrl) return;
                                var ct = xhr.getResponseHeader ? (xhr.getResponseHeader('content-type') || '') : '';
                                var cl = parseInt((xhr.getResponseHeader && xhr.getResponseHeader('content-length')) || '-1', 10);
                                if (isMediaMime(ct)) {
                                    reportMedia(finalUrl, ct, isNaN(cl) ? -1 : cl);
                                } else if ((!xhr.responseType || xhr.responseType === 'text') && xhr.responseText && xhr.responseText.length < 262144) {
                                    var txt = xhr.responseText.slice(0, 64).trim();
                                    if (txt.indexOf('#EXTM3U') === 0) {
                                        reportMedia(finalUrl, 'application/vnd.apple.mpegurl', -1);
                                    } else if (txt.indexOf('<MPD') !== -1) {
                                        reportMedia(finalUrl, 'application/dash+xml', -1);
                                    }
                                }
                            } catch (e) {}
                        });
                        return origSend.apply(this, arguments);
                    };
                } catch (e) {}

                // 3. Hook HTMLMediaElement.src & MediaSource so dynamic player injections are captured immediately
                try {
                    var mediaSrcDesc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
                    if (mediaSrcDesc && mediaSrcDesc.set) {
                        Object.defineProperty(HTMLMediaElement.prototype, 'src', {
                            get: mediaSrcDesc.get,
                            set: function(val) {
                                if (val && typeof val === 'string') {
                                    reportVideoPresent();
                                    reportMedia(val, 'video/mp4', -1);
                                }
                                return mediaSrcDesc.set.call(this, val);
                            },
                            configurable: true
                        });
                    }
                } catch (e) {}

                try {
                    if (window.MediaSource && MediaSource.prototype.addSourceBuffer) {
                        var origAddBuf = MediaSource.prototype.addSourceBuffer;
                        MediaSource.prototype.addSourceBuffer = function(mime) {
                            reportVideoPresent();
                            return origAddBuf.apply(this, arguments);
                        };
                    }
                } catch (e) {}

                extractPageMediaMeta();
            }

            // 4. Inspect <video> elements gently (never block player init before stream manifest is fetched!)
            function inspectVideo(v) {
                if (!v) return;
                try {
                    reportVideoPresent();
                    if (v.currentSrc && v.currentSrc.indexOf('http') === 0) reportMedia(v.currentSrc, 'video/mp4', -1);
                    if (v.src && v.src.indexOf('http') === 0) reportMedia(v.src, 'video/mp4', -1);
                    var sources = v.querySelectorAll ? v.querySelectorAll('source') : [];
                    for (var i = 0; i < sources.length; i++) {
                        if (sources[i].src) reportMedia(sources[i].src, sources[i].type || 'video/mp4', -1);
                    }
                } catch (e) {}
            }

            document.addEventListener('loadstart', function(e) {
                if (e.target && e.target.tagName === 'VIDEO') inspectVideo(e.target);
            }, true);
            document.addEventListener('loadedmetadata', function(e) {
                if (e.target && e.target.tagName === 'VIDEO') inspectVideo(e.target);
            }, true);
            document.addEventListener('playing', function(e) {
                if (e.target && e.target.tagName === 'VIDEO') inspectVideo(e.target);
            }, true);

            // 5. ShreeSurf page metadata extractor + Telegram download link detector
            function extractPageMediaMeta() {
                if (isWafChallengeDocument()) return;
                try {
                    var metaSels = [
                        'meta[property="og:video:secure_url"]',
                        'meta[property="og:video:url"]',
                        'meta[property="og:video"]',
                        'meta[name="twitter:player:stream"]'
                    ];
                    for (var i = 0; i < metaSels.length; i++) {
                        var m = document.querySelector(metaSels[i]);
                        var c = m && m.getAttribute('content');
                        if (c && looksLikeMediaUrl(c)) {
                            reportVideoPresent();
                            reportMedia(c, '', -1);
                        }
                    }
                    var ldScripts = document.querySelectorAll('script[type="application/ld+json"]');
                    for (var j = 0; j < ldScripts.length; j++) {
                        try {
                            var raw = ldScripts[j].textContent || '';
                            if (raw.indexOf('contentUrl') === -1) continue;
                            var parsed = JSON.parse(raw);
                            var items = Array.isArray(parsed) ? parsed : [parsed];
                            for (var k = 0; k < items.length; k++) {
                                var cu = items[k] && items[k].contentUrl;
                                if (typeof cu === 'string' && looksLikeMediaUrl(cu)) {
                                    reportVideoPresent();
                                    reportMedia(cu, '', -1);
                                }
                            }
                        } catch (e) {}
                    }
                    // Scan page buttons/links for direct video links (.mkv/.mov/.mp4/.hevc) AND specific Telegram file/bot download links (NEVER channel invite banners!)
                    var seenTg = {};
                    var links = document.querySelectorAll('a[href]');
                    for (var aIdx = 0; aIdx < links.length && aIdx < 160; aIdx++) {
                        var href = links[aIdx].href || links[aIdx].getAttribute('href') || '';
                        if (!href) continue;
                        var hl = href.toLowerCase();
                        if (looksLikeMediaUrl(href)) {
                            reportMedia(href, '', -1);
                        } else if (
                            (hl.indexOf('tg://') === 0 ||
                             hl.indexOf('://t.me/') !== -1 ||
                             hl.indexOf('://telegram.me/') !== -1 ||
                             hl.indexOf('://telegram.dog/') !== -1) &&
                            !seenTg[href]
                        ) {
                            // Strictly ignore generic channel invites (+hash / joinchat), /share/, and "Join Our Telegram Channel" promo banners!
                            var lbl = (links[aIdx].innerText || links[aIdx].textContent || '').trim().slice(0, 64);
                            var lblLow = lbl.toLowerCase();
                            var isInviteOrPromo = hl.indexOf('/+') !== -1 ||
                                hl.indexOf('/joinchat/') !== -1 ||
                                hl.indexOf('/share/') !== -1 ||
                                lblLow.indexOf('join') !== -1 ||
                                lblLow.indexOf('updates') !== -1 ||
                                lblLow.indexOf('channel') !== -1;
                            var isBotOrFileDownload = hl.indexOf('start=') !== -1 ||
                                hl.indexOf('startapp=') !== -1 ||
                                /t\.me\/[^\/]+\/\d+/.test(hl) ||
                                lblLow.indexOf('download') !== -1 ||
                                lblLow.indexOf('watch') !== -1 ||
                                lblLow.indexOf('stream') !== -1;
                            if (!isInviteOrPromo && isBotOrFileDownload) {
                                seenTg[href] = true;
                                if (window.ShreeBridge && window.ShreeBridge.onTelegramLinkFound) {
                                    window.ShreeBridge.onTelegramLinkFound(href, lbl);
                                }
                            }
                        }
                    }
                } catch (e) {}
            }

            if (document.readyState === 'interactive' || document.readyState === 'complete') {
                installSnifferHooksSafely();
            } else {
                document.addEventListener('DOMContentLoaded', installSnifferHooksSafely, true);
            }

            window.__shreeRescanVideos = function() {
                if (isWafChallengeDocument()) return;
                installSnifferHooksSafely();
                extractPageMediaMeta();
                var vids = document.querySelectorAll('video');
                for (var i = 0; i < vids.length; i++) inspectVideo(vids[i]);
                if (vids.length > 0 || document.querySelector('iframe[src*="player"], iframe[src*="embed"], iframe[src*="video"]')) {
                    reportVideoPresent();
                }
            };
        })();
    """.trimIndent()

    // On-demand rescan trigger used when user taps "Rescan Page"
    fun getZeroAutoplayAndSnifferJs(): String =
        "${getDocumentStartSnifferJs()}\nif (window.__shreeRescanVideos) window.__shreeRescanVideos();"
}
