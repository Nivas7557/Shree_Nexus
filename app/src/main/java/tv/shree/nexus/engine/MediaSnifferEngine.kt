package tv.shree.nexus.engine

import tv.shree.nexus.model.DetectedMedia

object MediaSnifferEngine {
    private val mediaExtensions = listOf(".m3u8", ".mpd", ".mp4", ".mkv", ".webm", ".ts")

    fun detectFromUrl(url: String?, pageTitle: String?): DetectedMedia? {
        if (url.isNullOrBlank()) return null
        val lower = url.lowercase()
        if (AdBlockEngine.isAdHost(url)) return null

        val matchedExt = mediaExtensions.firstOrNull { lower.contains(it) } ?: return null
        val cleanTitle = (pageTitle?.takeIf { it.isNotBlank() } ?: "Captured Stream") + " (${matchedExt.uppercase()})"
        return DetectedMedia(
            url = url,
            title = cleanTitle,
            format = matchedExt.removePrefix(".").uppercase()
        )
    }

    // Extracts HTML5 <video> source URLs directly from DOM
    fun getDomVideoExtractorJs(): String = """
        (function() {
            var videos = document.querySelectorAll('video, video source');
            var urls = [];
            videos.forEach(function(v) {
                if (v.src && v.src.startsWith('http')) urls.push(v.src);
                if (v.currentSrc && v.currentSrc.startsWith('http')) urls.push(v.currentSrc);
            });
            return urls.join('|');
        })();
    """.trimIndent()
}
