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
        ".flv" to "FLV"
    )

    // Non-playable segment chunks and pure static web assets to skip in fast path
    private val ignoredExtensions = listOf(
        ".ts", ".m4s", ".vtt", ".srt", ".css", ".js", ".woff", ".woff2",
        ".ttf", ".otf", ".ico", ".svg", ".gif", ".webp"
    )

    private val hardSkipKeywords = listOf(
        "favicon", "doubleclick", "googlesyndication", "analytics", "pixel", "beacon",
        "fonts.googleapis", "fonts.gstatic", "recaptcha", "cloudflareinsights"
    )

    // Disguised stream URL hints (strictly streaming-specific so normal web APIs/images are never probed)
    private val disguisedStreamHints = listOf(
        "master.m3u", "playlist.m3u", "chunklist", "manifest.mpd", "/hls/", ".m3u8", "index-v",
        "videoplayback", "mime=video", "/get_file/", "filemoon", "vidsrc", "dood",
        "mixdrop", "streamtape", "lulustream", "vidplay", "/hls2/", "/m3u8/"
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
            lowerMime.contains("webm") -> "WEBM"
            lowerMime.startsWith("video/mp4") -> "MP4"
            lowerMime.startsWith("video/") -> "VIDEO"
            lower.contains("mime=video") || lower.contains("videoplayback") -> "STREAM"
            else -> null
        } ?: return null

        val parsedHost = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        val cleanHeaders = filterPlaybackHeaders(requestHeaders)
        val baseTitle = pageTitle?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: parsedHost.ifBlank { "Captured Stream" }
        val finalTitle = if (qualityTag.isNotBlank()) "$qualityTag • $baseTitle" else baseTitle

        return DetectedMedia(
            url = url,
            title = finalTitle.take(54),
            format = if (qualityTag.isNotBlank() && matchedFormat == "HLS") "HLS $qualityTag" else matchedFormat,
            headers = cleanHeaders,
            host = parsedHost,
            sizeLabel = formatBytes(knownSizeBytes)
        )
    }

    // Async lightweight 2KB Magic-Byte + Content-Type Prober (1DM engine for disguised URLs & file-size discovery!)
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
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("Range", "bytes=0-2047")
                cleanHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299 && code != 206) return@runCatching null

                val contentType = conn.contentType.orEmpty().lowercase(Locale.US)
                val contentRange = conn.getHeaderField("Content-Range").orEmpty()
                val totalLength = parseTotalLengthFromHeaders(contentRange, conn.contentLengthLong)

                val headBuf = ByteArray(2048)
                val readCount = runCatching { conn.inputStream.read(headBuf) }.getOrDefault(0).coerceAtLeast(0)
                val headText = if (readCount > 0) String(headBuf, 0, readCount.coerceAtMost(256), Charsets.UTF_8).trimStart() else ""

                // Magic-byte & Content-Type detection (catches disguised .txt/.png/.jpg HLS & MP4/MKV streams!)
                val isHlsMagic = headText.startsWith("#EXTM3U")
                val isDashMagic = headText.startsWith("<?xml") && headText.contains("<MPD", ignoreCase = true) || headText.startsWith("<MPD", ignoreCase = true)
                val isMp4Magic = readCount >= 8 &&
                    headBuf[4] == 'f'.code.toByte() && headBuf[5] == 't'.code.toByte() &&
                    headBuf[6] == 'y'.code.toByte() && headBuf[7] == 'p'.code.toByte()
                val isMkvMagic = readCount >= 4 &&
                    headBuf[0] == 0x1A.toByte() && headBuf[1] == 0x45.toByte() &&
                    headBuf[2] == 0xDF.toByte() && headBuf[3] == 0xA3.toByte()

                val isVideoMime = contentType.startsWith("video/") ||
                    contentType.contains("mpegurl") ||
                    contentType.contains("dash+xml") ||
                    contentType.contains("matroska")

                val isLargeBinaryStream = contentType.contains("octet-stream") && totalLength > 5L * 1024L * 1024L

                val format = when {
                    isHlsMagic || contentType.contains("mpegurl") -> "HLS"
                    isDashMagic || contentType.contains("dash+xml") -> "DASH"
                    isMp4Magic || contentType.contains("mp4") -> "MP4"
                    isMkvMagic || contentType.contains("matroska") -> "MKV"
                    contentType.contains("webm") -> "WEBM"
                    isVideoMime || isLargeBinaryStream -> "VIDEO"
                    else -> null
                } ?: return@runCatching null

                // Skip tiny HLS media-segment chunks if we accidentally probed a single .ts/.m4s segment
                if (format == "VIDEO" && totalLength in 1L..(350_000L)) return@runCatching null
                // Skip HLS sub-playlists that only contain #EXTINF segments when we want master or playable stream?
                // Keep playable #EXTM3U playlists — ExoPlayer plays BOTH master and media playlists!

                val finalUrl = conn.url?.toString() ?: url
                val parsedHost = runCatching { Uri.parse(finalUrl).host.orEmpty() }.getOrDefault("")
                val title = pageTitle.takeIf { it.isNotBlank() && it != "about:blank" } ?: parsedHost.ifBlank { "Captured Stream" }

                DetectedMedia(
                    url = finalUrl,
                    title = title.take(54),
                    format = format,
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

        val guessedName = runCatching {
            URLUtil.guessFileName(url, contentDisposition, mimetype)
        }.getOrDefault("")
        val lowerName = guessedName.lowercase(Locale.US)
        val lowerMime = mimetype.orEmpty().lowercase(Locale.US)
        val lowerUrl = url.lowercase(Locale.US)

        val extFormat = validExtensions.firstOrNull { (ext, _) ->
            lowerName.endsWith(ext) || lowerUrl.contains(ext)
        }?.second

        val isVideoMime = lowerMime.startsWith("video/") ||
            lowerMime.contains("mpegurl") ||
            lowerMime.contains("dash+xml") ||
            lowerMime.contains("matroska")

        val isLargeBinaryVideo = (lowerMime.contains("octet-stream") || lowerMime.isBlank()) &&
            contentLength > 15L * 1024L * 1024L &&
            !lowerName.endsWith(".apk") &&
            !lowerName.endsWith(".zip") &&
            !lowerName.endsWith(".rar") &&
            !lowerName.endsWith(".pdf")

        if (extFormat == null && !isVideoMime && !isLargeBinaryVideo) return null

        val format = extFormat ?: when {
            lowerMime.contains("matroska") -> "MKV"
            lowerMime.contains("webm") -> "WEBM"
            lowerMime.contains("mpegurl") -> "HLS"
            lowerMime.contains("dash") -> "DASH"
            else -> "VIDEO"
        }

        val parsedHost = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        val title = guessedName.takeIf { it.isNotBlank() && it != "downloadfile.bin" }
            ?: pageTitle?.takeIf { it.isNotBlank() }
            ?: parsedHost.ifBlank { "Captured Video" }

        return DetectedMedia(
            url = url,
            title = title.take(56),
            format = format,
            headers = filterPlaybackHeaders(requestHeaders),
            host = parsedHost,
            sizeLabel = formatBytes(contentLength)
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
    // Runs inside BOTH main frame AND EVERY cross-origin <iframe> video player BEFORE player JS executes:
    // - Hooks fetch() response Content-Type + URL
    // - Hooks XHR open/load Content-Type + #EXTM3U / <MPD magic headers (catches completely disguised streams!)
    // - Hooks HTMLMediaElement.src & <video>/<source> loadstart/loadedmetadata
    fun getDocumentStartSnifferJs(): String = """
        (function() {
            if (window.__shreeSnifferStartInstalled) return;
            window.__shreeSnifferStartInstalled = true;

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
                    l.indexOf('matroska') !== -1;
            }

            function looksLikeMediaUrl(u) {
                if (!u || typeof u !== 'string') return false;
                var l = u.toLowerCase();
                return /\.(m3u8|mpd|mp4|mkv|webm|mov|m4v|flv)(\?|#|&|$)/.test(l) ||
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

            // 5. Brave playlist-component style metadata extractor (OpenGraph og:video + JSON-LD VideoObject)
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
