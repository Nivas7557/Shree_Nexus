package tv.shree.nexus.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import tv.shree.nexus.model.NexusUserAgents
import tv.shree.nexus.model.YouTubeChannelPin
import tv.shree.nexus.model.YouTubeVideoItem
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Zero-RAM Official YouTube RSS Feed, Handle Resolver, Light HTML Search & Thumbnail Cache.
 * Runs cleanly without any WebView or heavy dependency footprint so ShreeNexus idle RAM stays near 0 MB.
 */
object YouTubeHubEngine {

    // Bounded ~8 MB LRU thumbnail cache for crisp TV grid scrolling without Coil/Glide overhead
    private val thumbCache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun clearThumbCache() {
        thumbCache.evictAll()
    }

    suspend fun loadThumbnailBitmap(url: String): Bitmap? {
        if (url.isBlank()) return null
        thumbCache.get(url)?.let { if (!it.isRecycled) return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000
                    readTimeout = 8_000
                    setRequestProperty("User-Agent", NexusUserAgents.MOBILE_CHROME)
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val bytes = conn.inputStream.use { it.readBytes() }
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = 2
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.also { bmp ->
                        thumbCache.put(url, bmp)
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }
    }

    // Resolve channel ID (UC...) and human title from @handle, channel URL, or raw UC ID
    suspend fun resolveChannelPin(rawInput: String): Result<YouTubeChannelPin> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = rawInput.trim()
            if (clean.isBlank()) error("Enter a YouTube @handle, channel URL, or UC... ID")

            val directUc = Regex("""(UC[A-Za-z0-9_-]{22})""").find(clean)?.groupValues?.getOrNull(1)
            if (directUc != null) {
                val feedVideos = fetchChannelFeed(directUc).getOrDefault(emptyList())
                val title = feedVideos.firstOrNull()?.channelName?.takeIf { it.isNotBlank() } ?: directUc
                return@runCatching YouTubeChannelPin(channelId = directUc, title = title)
            }

            val pageUrl = when {
                clean.startsWith("http://") || clean.startsWith("https://") -> clean
                clean.startsWith("@") -> "https://www.youtube.com/$clean"
                else -> "https://www.youtube.com/@${clean.removePrefix("@")}"
            }

            val html = fetchText(pageUrl)
            val channelId = Regex("""https://www\.youtube\.com/channel/(UC[A-Za-z0-9_-]{22})""")
                .find(html)?.groupValues?.getOrNull(1)
                ?: Regex(""""externalId"\s*:\s*"(UC[A-Za-z0-9_-]{22})"""")
                    .find(html)?.groupValues?.getOrNull(1)
                ?: Regex(""""browseId"\s*:\s*"(UC[A-Za-z0-9_-]{22})"""")
                    .find(html)?.groupValues?.getOrNull(1)
                ?: error("Could not resolve YouTube channel ID from '$clean'")

            val title = Regex("""<meta\s+property="og:title"\s+content="([^"]+)"""")
                .find(html)?.groupValues?.getOrNull(1)?.trim()
                ?.ifBlank { null }
                ?: fetchChannelFeed(channelId).getOrNull()?.firstOrNull()?.channelName
                ?: clean

            YouTubeChannelPin(
                channelId = channelId,
                title = decodeBasicHtml(title),
                handle = if (clean.startsWith("@")) clean else ""
            )
        }
    }

    // Fetch latest uploads from official public YouTube Atom XML feed (0 BotGuard blocking)
    suspend fun fetchChannelFeed(channelId: String): Result<List<YouTubeVideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = channelId.trim()
            if (!cleanId.startsWith("UC")) error("Invalid YouTube channel ID")
            val xml = fetchText("https://www.youtube.com/feeds/videos.xml?channel_id=$cleanId")
            parseYouTubeAtomFeed(xml, cleanId)
        }
    }

    // Zero-RAM lightweight search using public YouTube results ytInitialData (zero WebView)
    suspend fun searchLight(query: String): Result<List<YouTubeVideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim()
            if (q.isBlank()) return@runCatching emptyList()
            val encoded = URLEncoder.encode(q, Charsets.UTF_8.name())
            val html = fetchText(
                url = "https://www.youtube.com/results?search_query=$encoded",
                userAgent = NexusUserAgents.DESKTOP_CHROME
            )
            val marker = "var ytInitialData = "
            val start = html.indexOf(marker).takeIf { it >= 0 }?.let { it + marker.length }
                ?: html.indexOf("ytInitialData = ").takeIf { it >= 0 }?.let { it + "ytInitialData = ".length }
                ?: error("Search data unavailable right now")
            val end = html.indexOf(";</script>", startIndex = start).takeIf { it > start }
                ?: error("Malformed search response")
            val json = JSONObject(html.substring(start, end))
            val results = mutableListOf<YouTubeVideoItem>()
            collectVideoRenderers(json, results, maxItems = 24)
            results.distinctBy { it.videoId }
        }
    }

    private fun parseYouTubeAtomFeed(xml: String, fallbackChannelId: String): List<YouTubeVideoItem> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var feedAuthor = ""
        val items = mutableListOf<YouTubeVideoItem>()
        var inEntry = false
        var currentTag = ""
        var videoId = ""
        var title = ""
        var author = ""
        var published = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.orEmpty()
                    if (currentTag == "entry") {
                        inEntry = true
                        videoId = ""
                        title = ""
                        author = feedAuthor
                        published = ""
                    }
                }
                XmlPullParser.TEXT -> {
                    val txt = parser.text.orEmpty().trim()
                    if (txt.isNotBlank()) {
                        if (!inEntry) {
                            if (currentTag == "name" && feedAuthor.isBlank()) feedAuthor = txt
                        } else {
                            when (currentTag) {
                                "yt:videoId" -> videoId = txt
                                "title" -> if (title.isBlank()) title = txt
                                "name" -> author = txt
                                "published" -> if (published.isBlank()) published = txt.take(10)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "entry" && inEntry) {
                        inEntry = false
                        if (videoId.isNotBlank() && title.isNotBlank()) {
                            items.add(
                                YouTubeVideoItem(
                                    videoId = videoId,
                                    title = title,
                                    channelName = author.ifBlank { "YouTube" },
                                    channelId = fallbackChannelId,
                                    publishedLabel = published
                                )
                            )
                        }
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }
        return items
    }

    private fun collectVideoRenderers(node: Any?, out: MutableList<YouTubeVideoItem>, maxItems: Int) {
        if (out.size >= maxItems || node == null) return
        when (node) {
            is JSONObject -> {
                val renderer = node.optJSONObject("videoRenderer")
                if (renderer != null) {
                    val vid = renderer.optString("videoId").trim()
                    val title = readTextRuns(renderer.optJSONObject("title"))
                    if (vid.isNotBlank() && title.isNotBlank()) {
                        val channel = readTextRuns(renderer.optJSONObject("ownerText"))
                            .ifBlank { readTextRuns(renderer.optJSONObject("longBylineText")) }
                            .ifBlank { "YouTube" }
                        val duration = readTextRuns(renderer.optJSONObject("lengthText"))
                        val published = readTextRuns(renderer.optJSONObject("publishedTimeText"))
                        out.add(
                            YouTubeVideoItem(
                                videoId = vid,
                                title = title,
                                channelName = channel,
                                publishedLabel = published,
                                durationLabel = duration
                            )
                        )
                    }
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < maxItems) {
                    collectVideoRenderers(node.opt(keys.next()), out, maxItems)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= maxItems) break
                    collectVideoRenderers(node.opt(i), out, maxItems)
                }
            }
        }
    }

    private fun readTextRuns(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText").trim()
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString().trim()
    }

    private fun fetchText(url: String, userAgent: String = NexusUserAgents.MOBILE_CHROME): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("YouTube returned HTTP $code")
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun decodeBasicHtml(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}
