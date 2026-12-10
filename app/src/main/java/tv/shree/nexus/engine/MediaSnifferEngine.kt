package tv.shree.nexus.engine

import android.net.Uri
import android.webkit.URLUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.shree.nexus.model.DetectedMedia
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

// StreamRadar Pro (1DM / IDM-Grade Video Grabber Engine):
// 1. All-Frames DOCUMENT_START JS hooks (runs inside BOTH main page AND every cross-origin <iframe> video player!)
//    - Intercepts fetch() & XMLHttpRequest response Content-Type AND #EXTM3U / <MPD magic headers (catches disguised .txt/.png/.jpg streams!)
//    - Intercepts HTMLMediaElement.src & <video>/<source> without breaking player manifest initialization
// 2. Network-Level Range-Header & Async Disguised Stream Prober (checks Content-Type, Content-Length, #EXTM3U, <MPD, MP4 ftyp, MKV EBML)
// 3. HLS Master Playlist Quality Parser (extracts 1080p / 720p / 480p variants just like 1DM!)
object MediaSnifferEngine {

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

    // Disguised stream & direct movie-hoster URL hints (for async 2KB magic-byte probing)
    private val disguisedStreamHints = listOf(
        "master.m3u", "playlist.m3u", "chunklist", "manifest.mpd", "/hls/", ".m3u8", "index-v",
        "videoplayback", "mime=video", "/get_file/", "filemoon", "vidsrc", "dood",
        "mixdrop", "streamtape", "lulustream", "vidplay", "/hls2/", "/m3u8/",
        "pixeldrain.com/api/file/", "hubcloud", "gdflix", "filepress", "workers.dev",
        "r2.dev", "b-cdn.net", "gofile.io", "mediafire.com", "/download/", "/dl/", "/stream/"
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
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 4500
                readTimeout = 4500
                setRequestProperty("Range", "bytes=0-2047")
                cleanHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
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

                val headBuf = ByteArray(2048)
                val readCount = runCatching { conn.inputStream.read(headBuf) }.getOrDefault(0).coerceAtLeast(0)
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
            val conn = (URL(masterMedia.url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 4000
                readTimeout = 4500
                masterMedia.headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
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
                        val resMatch = Regex("RESOLUTION=(\\d+)x(\\d+)").find(line)
                        val height = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
                        val bwMatch = Regex("BANDWIDTH=(\\d+)").find(line)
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
            val extMatch = Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)?''([^;\\r\\n]+)").find(contentDisposition)
            if (extMatch != null) {
                val raw = extMatch.groupValues[1].trim().trim('"', '\'')
                val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
                if (decoded.isNotBlank()) return decoded
            }
            // 2. Standard: filename="Movie.mkv" or filename=Movie.mkv
            val stdMatch = Regex("filename\\s*=\\s*\"?([^;\"]+)\"?").find(contentDisposition)
            if (stdMatch != null) {
                val raw = stdMatch.groupValues[1].trim()
                if (raw.isNotBlank()) return raw
            }
        }
        return runCatching { URLUtil.guessFileName(url, contentDisposition, mimetype) }.getOrDefault("")
    }

    private fun refineFormatWithHevcHint(baseFormat: String, hintText: String): String {
        val lower = hintText.lowercase(Locale.US)
        val hasHevc = lower.contains("hevc") || lower.contains("x265") || lower.contains("h265") || lower.contains("h.265")
        return when {
            hasHevc && baseFormat == "MKV" -> "MKV HEVC"
            hasHevc && baseFormat == "MP4" -> "MP4 HEVC"
            hasHevc && baseFormat == "MOV" -> "MOV HEVC"
            else -> baseFormat
        }
    }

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
                    val postId = segs.getOrNull(2)
                    return if (!postId.isNullOrBlank()) {
                        "https://web.telegram.org/k/#-100$chatId"
                    } else {
                        "https://web.telegram.org/k/#-100$chatId"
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

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        }
    }

    // ALL-FRAMES DOCUMENT_START SNIFFER JS (Injected via WebViewCompat.addDocumentStartJavaScript with setOf("*")!)
    // - Runs inside BOTH main frame AND EVERY cross-origin <iframe> video player BEFORE player JS executes
    // - Auto-lightweight mode on web.telegram.org (zero fetch/XHR overhead, native chunked blob download bridge!)
    // - Scans page <a> download buttons for Telegram links (t.me / tg://) for instant StreamRadar capture & bookmarking
    fun getDocumentStartSnifferJs(): String = """
        (function() {
            if (window.__shreeSnifferStartInstalled) return;
            window.__shreeSnifferStartInstalled = true;

            var curHost = (location.hostname || '').toLowerCase();
            var isTelegramWeb = (curHost === 'web.telegram.org' || curHost.endsWith('.telegram.org'));

            // On web.telegram.org: 0-lag mode (no generic fetch/XHR hook!) + Live MKV/MP4/MOV StreamRadar & 127.0.0.1 Range Bridge!
            if (isTelegramWeb) {
                var tgCapturedSet = {};
                var tgBlobCache = {};
                var videoExtRe = /\.(mkv|mp4|mov|webm|avi|flv|m4v|m2ts|mpg|mpeg|3gp|hevc|h265)(\?|#|&|$)/i;

                function isVideoFileMeta(name, mime) {
                    var n = String(name || '');
                    var m = String(mime || '').toLowerCase();
                    if (videoExtRe.test(n)) return true;
                    if (m.indexOf('video/') === 0 || m.indexOf('matroska') !== -1 || m.indexOf('quicktime') !== -1) return true;
                    return false;
                }

                function reportTgStream(streamUrl, fileName, mime, sizeBytes) {
                    if (!streamUrl || typeof streamUrl !== 'string') return;
                    try {
                        if (streamUrl.indexOf('blob:') !== 0 && streamUrl.indexOf('http://') !== 0 && streamUrl.indexOf('https://') !== 0) {
                            streamUrl = new URL(streamUrl, location.href).href;
                        }
                    } catch (e) { return; }
                    var key = streamUrl.slice(0, 220) + '|' + (fileName || '');
                    if (tgCapturedSet[key]) return;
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

                function parseStreamJsonMeta(url) {
                    try {
                        var idx = url.indexOf('/stream/');
                        if (idx === -1) return null;
                        var raw = url.slice(idx + 8).split('?')[0].split('#')[0];
                        return JSON.parse(decodeURIComponent(raw));
                    } catch (e) { return null; }
                }

                // 1. Range Fetcher called by Kotlin TelegramStreamProxy (127.0.0.1) for instant ExoPlayer streaming + seeking!
                window.__shreeFetchTgRange = function(reqId, sourceUrl, start, end, proxyPort) {
                    function sendBytes(status, total, rStart, rEnd, ct, arrayBuf) {
                        var pushUrl = 'http://127.0.0.1:' + proxyPort + '/push?req=' + encodeURIComponent(reqId) +
                            '&status=' + status + '&total=' + total + '&start=' + rStart + '&end=' + rEnd +
                            '&ct=' + encodeURIComponent(ct || 'video/mp4');
                        fetch(pushUrl, { method: 'POST', body: arrayBuf }).catch(function() {
                            // Fallback via ShreeBridge Base64 if WebView blocks localhost POST
                            try {
                                var bytes = new Uint8Array(arrayBuf);
                                var bin = '';
                                for (var i = 0; i < bytes.length; i += 8192) {
                                    bin += String.fromCharCode.apply(null, bytes.subarray(i, Math.min(i + 8192, bytes.length)));
                                }
                                var b64 = btoa(bin);
                                if (window.ShreeBridge && window.ShreeBridge.pushTgRange) {
                                    window.ShreeBridge.pushTgRange(reqId, status, total, rStart, rEnd, ct || 'video/mp4', b64);
                                }
                            } catch (e2) {
                                if (window.ShreeBridge && window.ShreeBridge.onTgRangeError) {
                                    window.ShreeBridge.onTgRangeError(reqId);
                                }
                            }
                        });
                    }

                    try {
                        if (sourceUrl.indexOf('blob:') === 0) {
                            var blobPromise = tgBlobCache[sourceUrl] ? Promise.resolve(tgBlobCache[sourceUrl]) : fetch(sourceUrl).then(function(r) { return r.blob(); }).then(function(b) { tgBlobCache[sourceUrl] = b; return b; });
                            blobPromise.then(function(blob) {
                                var total = blob.size || 0;
                                var clampedEnd = Math.min(end, Math.max(0, total - 1));
                                var slice = blob.slice(start, clampedEnd + 1);
                                return slice.arrayBuffer().then(function(ab) {
                                    sendBytes(206, total, start, clampedEnd, blob.type || 'video/mp4', ab);
                                });
                            }).catch(function() {
                                if (window.ShreeBridge && window.ShreeBridge.onTgRangeError) window.ShreeBridge.onTgRangeError(reqId);
                            });
                            return;
                        }

                        fetch(sourceUrl, { headers: { 'Range': 'bytes=' + start + '-' + end } }).then(function(resp) {
                            var ct = (resp.headers && resp.headers.get('content-type')) || 'video/mp4';
                            var cr = (resp.headers && resp.headers.get('content-range')) || '';
                            var total = -1;
                            var rStart = start;
                            var rEnd = end;
                            var m = /bytes\s+(\d+)-(\d+)\/(\d+|\*)/i.exec(cr);
                            if (m) {
                                rStart = parseInt(m[1], 10);
                                rEnd = parseInt(m[2], 10);
                                if (m[3] !== '*') total = parseInt(m[3], 10);
                            } else {
                                var cl = parseInt((resp.headers && resp.headers.get('content-length')) || '-1', 10);
                                if (!isNaN(cl) && cl > 0) total = cl;
                            }
                            return resp.arrayBuffer().then(function(ab) {
                                sendBytes(resp.status || 206, total, rStart, rEnd, ct, ab);
                            });
                        }).catch(function() {
                            if (window.ShreeBridge && window.ShreeBridge.onTgRangeError) window.ShreeBridge.onTgRangeError(reqId);
                        });
                    } catch (e) {
                        if (window.ShreeBridge && window.ShreeBridge.onTgRangeError) window.ShreeBridge.onTgRangeError(reqId);
                    }
                };

                // 2. Capture <video> elements inside Telegram Web K (MP4/MOV/WebM streaming URLs)
                function inspectTgVideo(v) {
                    if (!v) return;
                    var src = v.currentSrc || v.src || '';
                    if (src && (src.indexOf('/stream/') !== -1 || src.indexOf('blob:') === 0)) {
                        var meta = parseStreamJsonMeta(src);
                        var fname = (meta && meta.fileName) || ('Telegram_Video_' + Date.now() + '.mp4');
                        var mime = (meta && meta.mimeType) || 'video/mp4';
                        var sz = (meta && meta.size) || -1;
                        reportTgStream(src, fname, mime, sz);
                    }
                }
                try {
                    var tgSrcDesc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
                    if (tgSrcDesc && tgSrcDesc.set) {
                        Object.defineProperty(HTMLMediaElement.prototype, 'src', {
                            get: tgSrcDesc.get,
                            set: function(val) {
                                if (val && typeof val === 'string' && (val.indexOf('/stream/') !== -1 || val.indexOf('blob:') === 0)) {
                                    var meta = parseStreamJsonMeta(val);
                                    reportTgStream(val, (meta && meta.fileName) || '', (meta && meta.mimeType) || 'video/mp4', (meta && meta.size) || -1);
                                }
                                return tgSrcDesc.set.call(this, val);
                            },
                            configurable: true
                        });
                    }
                } catch (e) {}
                document.addEventListener('loadstart', function(e) { if (e.target && e.target.tagName === 'VIDEO') inspectTgVideo(e.target); }, true);
                document.addEventListener('playing', function(e) { if (e.target && e.target.tagName === 'VIDEO') inspectTgVideo(e.target); }, true);

                // 3. Secret Weapon for Purple .MKV / .MOV / HEVC Document Cards in Telegram Web K:
                // Inspect Worker & ServiceWorker MTProto document objects (result.messages[].media.document) and synthesize /k/stream/{json}!
                function toPlainRef(ref) {
                    if (!ref) return [];
                    if (Array.isArray(ref)) return ref;
                    if (ArrayBuffer.isView(ref)) return Array.prototype.slice.call(ref);
                    return ref;
                }

                var tgWalkKeys = ['result', 'payload', 'args', 'data', 'value', 'info', 'downloadOptions', 'messages', 'message', 'media', 'document', 'updates', 'update'];

                function scanObjForTgDoc(obj, depth) {
                    if (!obj || typeof obj !== 'object' || depth > 6) return;
                    try {
                        // Direct download/stream descriptor: { dcId, location: { _: 'inputDocumentFileLocation', ... }, size, fileName, mimeType }
                        if (obj.location && typeof obj.location === 'object' && obj.location._ === 'inputDocumentFileLocation' && obj.dcId) {
                            var fn = obj.fileName || obj.file_name || '';
                            var mt = obj.mimeType || obj.mime_type || '';
                            var sz = Number(obj.size || -1);
                            if (isVideoFileMeta(fn, mt) || sz > 20 * 1024 * 1024) {
                                var locCopy = {
                                    _: 'inputDocumentFileLocation',
                                    id: String(obj.location.id || ''),
                                    access_hash: String(obj.location.access_hash || ''),
                                    file_reference: toPlainRef(obj.location.file_reference),
                                    thumb_size: obj.location.thumb_size || ''
                                };
                                var streamObj = {
                                    dcId: obj.dcId,
                                    location: locCopy,
                                    size: sz > 0 ? sz : undefined,
                                    mimeType: mt || (videoExtRe.test(fn) ? 'video/x-matroska' : 'video/mp4'),
                                    fileName: fn || ('Telegram_' + (locCopy.id || Date.now()) + '.mkv')
                                };
                                var basePath = location.pathname.indexOf('/k') === 0 ? '/k/stream/' : '/stream/';
                                var synthUrl = location.origin + basePath + encodeURIComponent(JSON.stringify(streamObj));
                                reportTgStream(synthUrl, streamObj.fileName, streamObj.mimeType, sz);
                                return;
                            }
                        }
                        // Direct MTProto Document object: { _: 'document', id, access_hash, file_reference, dc_id, size, mime_type, attributes }
                        if (obj._ === 'document' && obj.id && obj.access_hash && obj.dc_id) {
                            var docName = '';
                            if (Array.isArray(obj.attributes)) {
                                for (var ai = 0; ai < obj.attributes.length; ai++) {
                                    if (obj.attributes[ai] && obj.attributes[ai].file_name) {
                                        docName = obj.attributes[ai].file_name;
                                        break;
                                    }
                                }
                            }
                            var docMime = obj.mime_type || '';
                            var docSize = Number(obj.size || -1);
                            if (isVideoFileMeta(docName, docMime)) {
                                var docStream = {
                                    dcId: obj.dc_id,
                                    location: {
                                        _: 'inputDocumentFileLocation',
                                        id: String(obj.id),
                                        access_hash: String(obj.access_hash),
                                        file_reference: toPlainRef(obj.file_reference),
                                        thumb_size: ''
                                    },
                                    size: docSize > 0 ? docSize : undefined,
                                    mimeType: docMime || 'video/x-matroska',
                                    fileName: docName || ('Telegram_' + obj.id + '.mkv')
                                };
                                var bp = location.pathname.indexOf('/k') === 0 ? '/k/stream/' : '/stream/';
                                reportTgStream(location.origin + bp + encodeURIComponent(JSON.stringify(docStream)), docStream.fileName, docStream.mimeType, docSize);
                                return;
                            }
                        }
                        if (Array.isArray(obj)) {
                            for (var i = 0; i < obj.length && i < 24; i++) {
                                var item = obj[i];
                                if (item && typeof item === 'object') scanObjForTgDoc(item, depth + 1);
                            }
                        } else {
                            for (var k = 0; k < tgWalkKeys.length; k++) {
                                var v = obj[tgWalkKeys[k]];
                                if (v && typeof v === 'object') scanObjForTgDoc(v, depth + 1);
                            }
                        }
                    } catch (e) {}
                }

                try {
                    if (window.ServiceWorker && ServiceWorker.prototype.postMessage) {
                        var origSwPost = ServiceWorker.prototype.postMessage;
                        ServiceWorker.prototype.postMessage = function(msg) {
                            scanObjForTgDoc(msg, 0);
                            return origSwPost.apply(this, arguments);
                        };
                    }
                } catch (e) {}

                try {
                    if (window.Worker) {
                        if (Worker.prototype.postMessage) {
                            var origWPost = Worker.prototype.postMessage;
                            Worker.prototype.postMessage = function(msg) {
                                scanObjForTgDoc(msg, 0);
                                return origWPost.apply(this, arguments);
                            };
                        }
                        var OrigWorker = window.Worker;
                        var WrappedWorker = function(scriptURL, options) {
                            var w = options !== undefined ? new OrigWorker(scriptURL, options) : new OrigWorker(scriptURL);
                            try {
                                w.addEventListener('message', function(ev) {
                                    if (ev && ev.data && typeof ev.data === 'object') {
                                        scanObjForTgDoc(ev.data, 0);
                                    }
                                });
                            } catch (e) {}
                            return w;
                        };
                        WrappedWorker.prototype = OrigWorker.prototype;
                        window.Worker = WrappedWorker;
                    }
                } catch (e) {}

                // 4. Intercept programmatic <a download> clicks & hidden download <iframe> triggers (stream/, d/, blob:)
                try {
                    var origAnchorClick = HTMLAnchorElement.prototype.click;
                    HTMLAnchorElement.prototype.click = function() {
                        try {
                            var href = this.getAttribute('href') || this.href || '';
                            var fname = this.getAttribute('download') || '';
                            if (href && (href.indexOf('/stream/') !== -1 || href.indexOf('stream/') === 0 || href.indexOf('blob:') === 0)) {
                                var meta = parseStreamJsonMeta(href);
                                var finalName = fname || (meta && meta.fileName) || '';
                                var finalMime = (meta && meta.mimeType) || '';
                                var finalSize = (meta && meta.size) || -1;
                                if (isVideoFileMeta(finalName, finalMime) || href.indexOf('/stream/') !== -1) {
                                    reportTgStream(href, finalName, finalMime, finalSize);
                                    return; // Captured cleanly in StreamRadar — don't trigger broken WebView blob/SW download!
                                }
                            }
                        } catch (e) {}
                        return origAnchorClick.apply(this, arguments);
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
                            reportTgStream(blobUrl, fname, '', -1);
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

                // Also inspect ServiceWorker replies (e.g., tweb caches/responds with document metadata via MessageChannel or navigator.serviceWorker)
                window.__shreeRescanVideos = function() {
                    var vids = document.querySelectorAll('video');
                    for (var i = 0; i < vids.length; i++) inspectTgVideo(vids[i]);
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

            // 5. Brave playlist-component style metadata extractor + Telegram download link detector
            function extractPageMediaMeta() {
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

            document.addEventListener('DOMContentLoaded', extractPageMediaMeta, true);

            window.__shreeRescanVideos = function() {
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
