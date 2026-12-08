package tv.shree.nexus.engine

import android.net.Uri
import android.webkit.URLUtil
import tv.shree.nexus.model.DetectedMedia

// StreamRadar Media Sniffer + Smart Zero-Playback Browser Guard.
// Allows pages/players to load stream manifests & download URLs cleanly so they are captured,
// while automatically muting & pausing in-tab <video> elements so videos never play inside browser tabs.
object MediaSnifferEngine {
    // Supported playable video & adaptive streaming manifest extensions
    private val validExtensions = listOf(
        ".m3u8" to "HLS",
        ".mpd" to "DASH",
        ".mp4" to "MP4",
        ".mkv" to "MKV",
        ".webm" to "WEBM",
        ".mov" to "MOV",
        ".avi" to "AVI"
    )

    // Non-playable segment chunks, images, static assets, and tracking endpoints to ignore
    private val ignoredPathMarkers = listOf(
        ".ts", ".m4s", ".vtt", ".srt", ".jpg", ".jpeg", ".png", ".webp",
        ".gif", ".svg", ".css", ".js", ".woff", ".woff2", ".ico", "favicon",
        "doubleclick", "googlesyndication", "analytics", "pixel", "beacon"
    )

    // Ultra-fast O(1) pre-check used inside WebView.shouldInterceptRequest to avoid expensive CookieManager IPC on images/JS/CSS
    fun isPotentialMediaUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        val pathOnly = lower.substringBefore("?").substringBefore("#")
        if (ignoredPathMarkers.any { pathOnly.endsWith(it) }) return false
        if (validExtensions.any { (ext, _) -> pathOnly.endsWith(ext) || lower.contains("$ext?") || lower.contains("$ext&") }) {
            return true
        }
        return lower.contains("mime=video") ||
            lower.contains("videoplayback") ||
            lower.contains("application/vnd.apple.mpegurl")
    }

    // Validate a network/DOM URL, preserve auth/referer headers, and return DetectedMedia if playable
    fun detectFromUrl(
        url: String?,
        pageTitle: String?,
        requestHeaders: Map<String, String> = emptyMap()
    ): DetectedMedia? {
        if (url.isNullOrBlank()) return null
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null

        val lower = url.lowercase()
        val pathOnly = lower.substringBefore("?").substringBefore("#")

        // Skip strict ad domains, chunk segments, and non-video static assets
        if (EasyListEngine.isBlockedUrl(url)) return null
        if (ignoredPathMarkers.any { pathOnly.endsWith(it) || lower.contains("/ads/") }) return null

        val matchedFormat = validExtensions.firstOrNull { (ext, _) ->
            pathOnly.endsWith(ext) || lower.contains("$ext?") || lower.contains("$ext&")
        }?.second ?: when {
            lower.contains("mime=video") || lower.contains("videoplayback") -> "STREAM"
            lower.contains("application/vnd.apple.mpegurl") -> "HLS"
            else -> null
        } ?: return null

        val parsedHost = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        val cleanHeaders = filterPlaybackHeaders(requestHeaders)

        val cleanTitle = pageTitle?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: parsedHost.ifBlank { "Captured Stream" }

        return DetectedMedia(
            url = url,
            title = cleanTitle.take(48),
            format = matchedFormat,
            headers = cleanHeaders,
            host = parsedHost
        )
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
        val lowerName = guessedName.lowercase()
        val lowerMime = mimetype.orEmpty().lowercase()
        val lowerUrl = url.lowercase()

        // Determine if this download link is a streamable video file
        val extFormat = validExtensions.firstOrNull { (ext, _) ->
            lowerName.endsWith(ext) || lowerUrl.contains(ext)
        }?.second

        val isVideoMime = lowerMime.startsWith("video/") ||
            lowerMime.contains("mpegurl") ||
            lowerMime.contains("dash+xml") ||
            lowerMime.contains("matroska")

        // Also treat large binary downloads (> 15 MB) with non-archive extensions as streamable media links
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

    // Retain only essential playback headers (Referer, User-Agent, Cookie, Origin) for ExoPlayer & DownloadManager
    private fun filterPlaybackHeaders(requestHeaders: Map<String, String>): Map<String, String> = buildMap {
        requestHeaders.forEach { (k, v) ->
            val kl = k.lowercase()
            if (kl == "referer" || kl == "user-agent" || kl == "cookie" || kl == "origin") {
                put(k, v)
            }
        }
    }

    // Format byte length cleanly (e.g., "1.56 GB", "740 MB")
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> "%.2f GB".format(gb)
            mb >= 1.0 -> "%.1f MB".format(mb)
            else -> "%.0f KB".format(bytes / 1024.0)
        }
    }

    // Injected JS that lets stream metadata/manifests load so StreamRadar captures the URL,
    // while keeping <video> muted and pausing immediately when playback starts (zero in-tab video playback!)
    fun getZeroAutoplayAndSnifferJs(): String = """
        (function() {
            if (window.__shreeSnifferInstalled) {
                if (window.__shreeRescanVideos) window.__shreeRescanVideos();
                return;
            }
            window.__shreeSnifferInstalled = true;

            function reportMedia(url) {
                if (!url || typeof url !== 'string') return;
                if (url.startsWith('http://') || url.startsWith('https://')) {
                    if (window.ShreeBridge && window.ShreeBridge.onMediaFound) {
                        window.ShreeBridge.onMediaFound(url, document.title || '');
                    }
                }
            }

            function reportHasVideoElement() {
                if (window.ShreeBridge && window.ShreeBridge.onVideoElementDetected) {
                    window.ShreeBridge.onVideoElementDetected();
                }
            }

            function inspectAndSilence(v, pauseNow) {
                if (!v) return;
                try {
                    reportHasVideoElement();
                    v.autoplay = false;
                    v.removeAttribute('autoplay');
                    v.muted = true;
                    if (v.currentSrc) reportMedia(v.currentSrc);
                    if (v.src) reportMedia(v.src);
                    var sources = v.querySelectorAll ? v.querySelectorAll('source') : [];
                    sources.forEach(function(s) {
                        if (s.src) reportMedia(s.src);
                    });
                    if (pauseNow && !v.paused) {
                        v.pause();
                    }
                } catch(e) {}
            }

            // Allow player JS to initialize & fetch stream manifest, then immediately mute & pause once playing starts
            document.addEventListener('loadstart', function(e) {
                if (e.target && e.target.tagName === 'VIDEO') {
                    inspectAndSilence(e.target, false);
                }
            }, true);

            document.addEventListener('loadedmetadata', function(e) {
                if (e.target && e.target.tagName === 'VIDEO') {
                    inspectAndSilence(e.target, true);
                }
            }, true);

            document.addEventListener('playing', function(e) {
                if (e.target && e.target.tagName === 'VIDEO') {
                    inspectAndSilence(e.target, true);
                }
            }, true);

            document.addEventListener('timeupdate', function(e) {
                if (e.target && e.target.tagName === 'VIDEO' && !e.target.paused && e.target.currentTime > 0.15) {
                    inspectAndSilence(e.target, true);
                }
            }, true);

            // Hook fetch() & XHR to capture JS-loaded .m3u8 / .mpd / .mp4 / .mkv streams immediately
            var origFetch = window.fetch;
            if (origFetch) {
                window.fetch = function(input, init) {
                    try {
                        var u = (typeof input === 'string') ? input : (input && input.url);
                        if (u) reportMedia(u);
                    } catch(e) {}
                    return origFetch.apply(this, arguments);
                };
            }

            var origOpen = XMLHttpRequest.prototype.open;
            XMLHttpRequest.prototype.open = function(method, url) {
                try {
                    if (url) reportMedia(url.toString());
                } catch(e) {}
                return origOpen.apply(this, arguments);
            };

            window.__shreeRescanVideos = function() {
                var vids = document.querySelectorAll('video');
                vids.forEach(function(v) { inspectAndSilence(v, !v.paused); });
                if (vids.length > 0 || document.querySelector('iframe[src*="player"], iframe[src*="embed"], iframe[src*="video"]')) {
                    reportHasVideoElement();
                }
            };

            window.__shreeRescanVideos();
        })();
    """.trimIndent()
}
