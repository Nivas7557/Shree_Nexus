package tv.shree.nexus.engine

import android.net.Uri
import tv.shree.nexus.model.DetectedMedia

// StreamRadar Media Sniffer + Zero-Autoplay Browser Shield.
// Captures only valid playable media streams (HLS/DASH/MP4/MKV/WEBM),
// filters out .ts chunks and ad domains, and prevents in-tab video playback.
object MediaSnifferEngine {
    // Supported playable video & adaptive streaming manifest extensions
    private val validExtensions = listOf(
        ".m3u8" to "HLS",
        ".mpd" to "DASH",
        ".mp4" to "MP4",
        ".mkv" to "MKV",
        ".webm" to "WEBM",
        ".mov" to "MOV"
    )

    // Non-playable segment chunks, images, static assets, and tracking endpoints to ignore
    private val ignoredPathMarkers = listOf(
        ".ts", ".m4s", ".vtt", ".srt", ".jpg", ".jpeg", ".png", ".webp",
        ".gif", ".svg", ".css", ".js", ".woff", ".ico", "favicon",
        "doubleclick", "googlesyndication", "analytics", "pixel", "beacon"
    )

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

        // Skip ad domains, chunk segments, and non-video assets
        if (EasyListEngine.isBlockedUrl(url)) return null
        if (ignoredPathMarkers.any { pathOnly.endsWith(it) || lower.contains("/ads/") }) return null

        val matched = validExtensions.firstOrNull { (ext, _) ->
            pathOnly.endsWith(ext) || lower.contains("$ext?") || lower.contains("$ext&")
        } ?: return null

        val parsedHost = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        // Retain only essential playback headers (Referer, User-Agent, Cookie, Origin) for ExoPlayer
        val cleanHeaders = buildMap {
            requestHeaders.forEach { (k, v) ->
                val kl = k.lowercase()
                if (kl == "referer" || kl == "user-agent" || kl == "cookie" || kl == "origin") {
                    put(k, v)
                }
            }
        }

        val cleanTitle = pageTitle?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: parsedHost.ifBlank { "Captured Stream" }

        return DetectedMedia(
            url = url,
            title = cleanTitle.take(48),
            format = matched.second,
            headers = cleanHeaders,
            host = parsedHost
        )
    }

    // Return injected JS that halts in-tab <video> playback and hooks play/fetch/XHR to sniff stream URLs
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

            function haltVideoElement(v) {
                try {
                    v.autoplay = false;
                    v.removeAttribute('autoplay');
                    v.muted = true;
                    if (!v.paused) v.pause();
                } catch(e) {}
            }

            function inspectVideo(v) {
                if (!v) return;
                reportHasVideoElement();
                haltVideoElement(v);
                if (v.currentSrc) reportMedia(v.currentSrc);
                if (v.src) reportMedia(v.src);
                var sources = v.querySelectorAll ? v.querySelectorAll('source') : [];
                sources.forEach(function(s) {
                    if (s.src) reportMedia(s.src);
                });
            }

            // Override HTMLMediaElement.play() so NO video plays inside Browser tabs
            var origPlay = HTMLMediaElement.prototype.play;
            HTMLMediaElement.prototype.play = function() {
                inspectVideo(this);
                return Promise.resolve();
            };

            document.addEventListener('play', function(e) {
                if (e.target && (e.target.tagName === 'VIDEO')) {
                    inspectVideo(e.target);
                }
            }, true);

            document.addEventListener('loadedmetadata', function(e) {
                if (e.target && (e.target.tagName === 'VIDEO')) {
                    inspectVideo(e.target);
                }
            }, true);

            // Hook fetch() & XHR to catch JS-loaded .m3u8 / .mpd / .mp4 streams immediately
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
                vids.forEach(inspectVideo);
                if (vids.length > 0 || document.querySelector('iframe[src*="player"], iframe[src*="embed"], iframe[src*="video"]')) {
                    reportHasVideoElement();
                }
            };

            window.__shreeRescanVideos();
        })();
    """.trimIndent()
}
