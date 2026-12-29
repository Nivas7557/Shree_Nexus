package tv.shree.nexus.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.Xml
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import tv.shree.nexus.model.NexusUserAgents
import tv.shree.nexus.model.YourTubeChannelPin
import tv.shree.nexus.model.YourTubeVideoItem
import java.io.StringReader
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Zero-RAM Official YourTube RSS Feed, Handle Resolver, Light HTML Search & Thumbnail Cache.
 * Runs cleanly without any WebView or heavy dependency footprint so ShreeNexus idle RAM stays near 0 MB.
 */
object YourTubeHubEngine {

    private const val MAX_JSON_WALK_DEPTH = 40
    private val DIRECT_UC_REGEX = Regex("""(UC[A-Za-z0-9_-]{22})""")
    private val CHANNEL_URL_REGEX = Regex("""https://www\.youtube\.com/channel/(UC[A-Za-z0-9_-]{22})""")
    private val EXTERNAL_ID_REGEX = Regex(""""externalId"\s*:\s*"(UC[A-Za-z0-9_-]{22})"""")
    private val BROWSE_ID_REGEX = Regex(""""browseId"\s*:\s*"(UC[A-Za-z0-9_-]{22})"""")
    private val OG_TITLE_REGEX = Regex("""<meta\s+property="og:title"\s+content="([^"]+)"""")

    // Bounded ~8 MB LRU thumbnail cache for crisp TV grid scrolling without Coil/Glide overhead
    private val thumbCache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    // Deduplicates concurrent network fetches for the same thumbnail URL during rapid grid scrolling
    private val inFlightThumbs = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    // Resize thumbnail cache strictly by device RAM tier (2 MB on 1 GB TV, 4 MB on 2 GB, 8 MB on Standard)
    fun configureForTier(tier: DeviceRamTier) {
        val kb = when (tier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> 2 * 1024
            DeviceRamTier.CONSTRAINED_2GB -> 4 * 1024
            DeviceRamTier.STANDARD -> 8 * 1024
        }
        thumbCache.resize(kb)
    }

    fun configureForLowRam(isLowRam: Boolean) {
        thumbCache.resize(if (isLowRam) 4 * 1024 else 8 * 1024)
    }

    // Soft-trim half of the thumbnail cache under moderate TV memory pressure
    fun trimThumbCacheHalf() {
        thumbCache.trimToSize((thumbCache.size() / 2).coerceAtLeast(0))
    }

    fun clearThumbCache() {
        thumbCache.evictAll()
    }

    // Load thumbnail from LRU cache or coalesced IO download so identical URLs never double-fetch
    suspend fun loadThumbnailBitmap(url: String): Bitmap? {
        if (url.isBlank()) return null
        thumbCache.get(url)?.let { if (!it.isRecycled) return it }

        val existing = inFlightThumbs[url]
        if (existing != null) return existing.await()

        val deferred = CompletableDeferred<Bitmap?>()
        val raced = inFlightThumbs.putIfAbsent(url, deferred)
        if (raced != null) return raced.await()

        return try {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = NexusHttpUtils.openRedirectSafeConnection(
                        initialUrl = url,
                        headers = mapOf("User-Agent" to ShreeSurfCoreEngine.cachedHttpUserAgent()),
                        connectTimeoutMs = 6_000,
                        readTimeoutMs = 8_000
                    )
                    try {
                        if (conn.responseCode !in 200..299) return@runCatching null
                        val bytes = conn.inputStream.use { NexusHttpUtils.readCappedBytes(it, 2 * 1024 * 1024) }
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
            deferred.complete(decoded)
            decoded
        } catch (t: Throwable) {
            deferred.complete(null)
            throw t
        } finally {
            inFlightThumbs.remove(url, deferred)
        }
    }

    // Resolve channel ID (UC...) and human title from @handle, channel URL, or raw UC ID
    suspend fun resolveChannelPin(rawInput: String): Result<YourTubeChannelPin> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = rawInput.trim()
            if (clean.isBlank()) error("Enter a YourTube @handle, channel URL, or UC... ID")

            val directUc = DIRECT_UC_REGEX.find(clean)?.groupValues?.getOrNull(1)
            if (directUc != null) {
                val feedVideos = fetchChannelFeed(directUc).getOrDefault(emptyList())
                val title = feedVideos.firstOrNull()?.channelName?.takeIf { it.isNotBlank() } ?: directUc
                return@runCatching YourTubeChannelPin(channelId = directUc, title = title)
            }

            val pageUrl = when {
                clean.startsWith("http://") || clean.startsWith("https://") -> clean
                clean.startsWith("@") -> "https://www.youtube.com/$clean"
                else -> "https://www.youtube.com/@${clean.removePrefix("@")}"
            }

            val html = fetchText(pageUrl)
            val channelId = CHANNEL_URL_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?: EXTERNAL_ID_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?: BROWSE_ID_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?: error("Could not resolve channel ID from '$clean'")

            val title = OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()
                ?.ifBlank { null }
                ?: fetchChannelFeed(channelId).getOrNull()?.firstOrNull()?.channelName
                ?: clean

            YourTubeChannelPin(
                channelId = channelId,
                title = decodeBasicHtml(title),
                handle = if (clean.startsWith("@")) clean else ""
            )
        }
    }

    // Fetch latest uploads from official public YourTube Atom XML feed (0 BotGuard blocking)
    suspend fun fetchChannelFeed(channelId: String): Result<List<YourTubeVideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = channelId.trim()
            if (!cleanId.startsWith("UC")) error("Invalid channel ID")
            val xml = fetchText("https://www.youtube.com/feeds/videos.xml?channel_id=$cleanId")
            parseYourTubeAtomFeed(xml, cleanId)
        }
    }

    // Zero-RAM lightweight search using public results ytInitialData (zero WebView)
    suspend fun searchLight(query: String): Result<List<YourTubeVideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim()
            if (q.isBlank()) return@runCatching emptyList()
            val encoded = URLEncoder.encode(q, Charsets.UTF_8.name())
            val html = fetchText(
                url = "https://www.youtube.com/results?search_query=$encoded",
                userAgent = NexusUserAgents.DESKTOP_CHROME
            )
            // Locate start of ytInitialData JSON assignment block
            val marker = "var ytInitialData = "
            val start = html.indexOf(marker).takeIf { it >= 0 }?.let { it + marker.length }
                ?: html.indexOf("ytInitialData = ").takeIf { it >= 0 }?.let { it + "ytInitialData = ".length }
                ?: error("Search data unavailable right now")
            // Locate closing script tag; support both standard ;</script> and minified </script>
            val end = html.indexOf(";</script>", startIndex = start).takeIf { it > start }
                ?: html.indexOf("</script>", startIndex = start).takeIf { it > start }
                ?: error("Malformed search response")
            val rawJson = html.substring(start, end).trimEnd(';')
            val json = JSONObject(rawJson)
            val results = mutableListOf<YourTubeVideoItem>()
            collectVideoRenderers(json, results, maxItems = 24)
            results.distinctBy { it.videoId }
        }
    }

    private fun parseYourTubeAtomFeed(xml: String, fallbackChannelId: String): List<YourTubeVideoItem> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var feedAuthor = ""
        val items = mutableListOf<YourTubeVideoItem>()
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
                                YourTubeVideoItem(
                                    videoId = videoId,
                                    title = title,
                                    channelName = author.ifBlank { "YourTube" },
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

    // Recursively walk ytInitialData JSON with explicit depth cap to prevent stack overflow on malformed payloads
    private fun collectVideoRenderers(
        node: Any?,
        out: MutableList<YourTubeVideoItem>,
        maxItems: Int,
        depth: Int = 0
    ) {
        if (out.size >= maxItems || node == null || depth > MAX_JSON_WALK_DEPTH) return
        when (node) {
            is JSONObject -> {
                val renderer = node.optJSONObject("videoRenderer")
                if (renderer != null) {
                    val vid = renderer.optString("videoId").trim()
                    val title = readTextRuns(renderer.optJSONObject("title"))
                    if (vid.isNotBlank() && title.isNotBlank()) {
                        val channel = readTextRuns(renderer.optJSONObject("ownerText"))
                            .ifBlank { readTextRuns(renderer.optJSONObject("longBylineText")) }
                            .ifBlank { "YourTube" }
                        val duration = readTextRuns(renderer.optJSONObject("lengthText"))
                        val published = readTextRuns(renderer.optJSONObject("publishedTimeText"))
                        out.add(
                            YourTubeVideoItem(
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
                    collectVideoRenderers(node.opt(keys.next()), out, maxItems, depth + 1)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= maxItems) break
                    collectVideoRenderers(node.opt(i), out, maxItems, depth + 1)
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

    // Fetch RSS/HTML text safely across redirects using up-to-date device/desktop User-Agent
    private fun fetchText(url: String, userAgent: String = ShreeSurfCoreEngine.cachedHttpUserAgent()): String {
        val conn = NexusHttpUtils.openRedirectSafeConnection(
            initialUrl = url,
            headers = mapOf(
                "User-Agent" to userAgent,
                "Accept-Language" to "en-US,en;q=0.9"
            ),
            connectTimeoutMs = 10_000,
            readTimeoutMs = 12_000
        )
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("Video feed returned HTTP $code")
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

// Backward-compatibility alias
typealias YouTubeHubEngine = YourTubeHubEngine
