package tv.shree.nexus.engine

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import tv.shree.nexus.model.EpgProgram
import tv.shree.nexus.model.IptvPlaylistSource
import tv.shree.nexus.model.IptvSourceType
import tv.shree.nexus.model.LiveTvChannel
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

// Parsed playlist result containing channels and any auto-discovered XMLTV EPG URL
data class ParsedPlaylistResult(
    val channels: List<LiveTvChannel>,
    val discoveredEpgUrl: String = ""
)

/**
 * Pure-Kotlin, zero-bloat IPTV Engine supporting M3U/M3U8 (URL & Local File),
 * Xtream Codes API, custom stream headers (M3U directive & pipe headers), and streaming XMLTV (.xml/.xml.gz) EPG.
 */
object LiveTvEngine {

    private const val MAX_PLAYLIST_CHANNELS = 15_000
    private const val MAX_EPG_CHANNELS = 4_000
    private val attrRegex = Regex("""([a-zA-Z0-9\-_]+)="([^"]*)"""")

    // Copy a user-selected local .m3u/.m3u8 SAF document into app-owned storage so it persists across reboots
    suspend fun importLocalM3uFile(context: Context, uri: Uri, playlistId: String): String =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "iptv_playlists").apply { if (!exists()) mkdirs() }
            val target = File(dir, "playlist_${playlistId}.m3u")
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Unable to read selected M3U file")
            target.absolutePath
        }

    // Load channels from any configured IPTV source (M3U URL, Local M3U File, or Xtream Codes API)
    suspend fun loadChannels(source: IptvPlaylistSource): ParsedPlaylistResult =
        withContext(Dispatchers.IO) {
            when (source.type) {
                IptvSourceType.M3U_URL -> {
                    val conn = openHttp(source.url)
                    try {
                        if (conn.responseCode !in 200..299) {
                            error("Playlist server returned HTTP ${conn.responseCode}")
                        }
                        parseM3uStream(conn.inputStream, source.id)
                    } finally {
                        conn.disconnect()
                    }
                }
                IptvSourceType.M3U_LOCAL -> {
                    val file = File(source.localFilePath)
                    if (!file.exists()) error("Local M3U file not found")
                    file.inputStream().use { parseM3uStream(it, source.id) }
                }
                IptvSourceType.XTREAM -> {
                    loadXtreamChannels(source)
                }
            }
        }

    // Stream-parse an M3U/M3U8 playlist line by line (handles large 10k+ channel lists without OOM)
    internal fun parseM3uStream(input: InputStream, sourceId: String): ParsedPlaylistResult {
        val channels = mutableListOf<LiveTvChannel>()
        val seenIds = HashMap<String, Int>(256)
        var discoveredEpgUrl = ""

        var pendingName = ""
        var pendingGroup = "General"
        var pendingLogo = ""
        var pendingTvgId = ""
        val pendingHeaders = mutableMapOf<String, String>()
        var hasExtInf = false

        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val trimmed = line?.trim().orEmpty()
                if (trimmed.isEmpty()) continue

                when {
                    trimmed.startsWith("#EXTM3U", ignoreCase = true) -> {
                        val attrs = extractAttributes(trimmed)
                        // Split comma-separated url-tvg lists and pick the first valid HTTP(S) EPG feed
                        val rawEpgAttr = attrs["url-tvg"]
                            ?: attrs["x-tvg-url"]
                            ?: attrs["tvg-url"]
                            ?: ""
                        discoveredEpgUrl = rawEpgAttr
                            .split(',')
                            .map { it.trim() }
                            .firstOrNull {
                                it.startsWith("http://", ignoreCase = true) ||
                                    it.startsWith("https://", ignoreCase = true)
                            }.orEmpty()
                    }

                    trimmed.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val attrs = extractAttributes(trimmed)
                        pendingTvgId = attrs["tvg-id"].orEmpty()
                        pendingLogo = attrs["tvg-logo"].orEmpty()
                        pendingGroup = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: "General"
                        val commaIdx = trimmed.lastIndexOf(',')
                        val displayAfterComma = if (commaIdx >= 0 && commaIdx + 1 < trimmed.length) {
                            trimmed.substring(commaIdx + 1).trim()
                        } else ""
                        pendingName = displayAfterComma
                            .ifBlank { attrs["tvg-name"].orEmpty() }
                            .ifBlank { "Channel ${channels.size + 1}" }
                        hasExtInf = true
                    }

                    trimmed.startsWith("#EXTGRP:", ignoreCase = true) -> {
                        val grp = trimmed.substringAfter(":").trim()
                        if (grp.isNotBlank()) pendingGroup = grp
                    }

                    trimmed.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val opt = trimmed.substringAfter(":").trim()
                        when {
                            opt.startsWith("http-user-agent=", ignoreCase = true) -> {
                                pendingHeaders["User-Agent"] = opt.substringAfter("=").trim()
                            }
                            opt.startsWith("http-referrer=", ignoreCase = true) -> {
                                pendingHeaders["Referer"] = opt.substringAfter("=").trim()
                            }
                            opt.startsWith("http-origin=", ignoreCase = true) -> {
                                pendingHeaders["Origin"] = opt.substringAfter("=").trim()
                            }
                        }
                    }

                    trimmed.startsWith("#") -> {
                        // Ignore other directive comments
                    }

                    // Accept HTTP/HTTPS streams supported natively by Media3 (skip unbundled rtmp/rtsp links)
                    trimmed.startsWith("http://", ignoreCase = true) ||
                        trimmed.startsWith("https://", ignoreCase = true) -> {
                        // Support Kodi-style inline pipe headers (e.g. url|User-Agent=...&Referer=...)
                        val headers = pendingHeaders.toMutableMap()
                        val cleanUrl = if (trimmed.contains("|")) {
                            val parts = trimmed.split("|", limit = 2)
                            parsePipeHeaders(parts.getOrElse(1) { "" }, headers)
                            parts[0].trim()
                        } else {
                            trimmed
                        }

                        if (cleanUrl.isNotBlank() && channels.size < MAX_PLAYLIST_CHANNELS) {
                            val number = channels.size + 1
                            val title = if (hasExtInf && pendingName.isNotBlank()) pendingName else "Channel $number"
                            // Use deterministic content-based ID so Favorites & Recents survive playlist reordering
                            val stableId = buildDeterministicChannelId(
                                sourceId = sourceId,
                                keySeed = "${pendingTvgId.ifBlank { title }}|$cleanUrl",
                                seenIds = seenIds
                            )
                            channels.add(
                                LiveTvChannel(
                                    id = stableId,
                                    name = title,
                                    streamUrl = cleanUrl,
                                    groupTitle = pendingGroup.ifBlank { "General" },
                                    logoUrl = pendingLogo,
                                    tvgId = pendingTvgId,
                                    headers = headers.toMap(),
                                    sourceId = sourceId,
                                    channelNumber = number
                                )
                            )
                        }
                        // Reset pending metadata for next entry
                        pendingName = ""
                        pendingGroup = "General"
                        pendingLogo = ""
                        pendingTvgId = ""
                        pendingHeaders.clear()
                        hasExtInf = false
                    }
                }
            }
        }

        return ParsedPlaylistResult(channels = channels, discoveredEpgUrl = discoveredEpgUrl)
    }

    // Fetch Live TV categories & live streams via streaming JsonReader (prevents OOM on 30-80MB Xtream portals)
    private fun loadXtreamChannels(source: IptvPlaylistSource): ParsedPlaylistResult {
        val base = source.url.trim().trimEnd('/')
        val user = URLEncoder.encode(source.username.trim(), "UTF-8")
        val pass = URLEncoder.encode(source.password.trim(), "UTF-8")
        // Encode path segments safely so credentials containing #, ?, /, @, or spaces never break stream URLs
        val pathUser = Uri.encode(source.username.trim())
        val pathPass = Uri.encode(source.password.trim())

        val categoryMap = mutableMapOf<String, String>()
        runCatching {
            val catConn = openHttp("$base/player_api.php?username=$user&password=$pass&action=get_live_categories")
            try {
                if (catConn.responseCode in 200..299) {
                    JsonReader(BufferedReader(InputStreamReader(catConn.inputStream, Charsets.UTF_8))).use { reader ->
                        reader.isLenient = true
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                                    var catId = ""
                                    var catName = ""
                                    reader.beginObject()
                                    while (reader.hasNext()) {
                                        when (reader.nextName()) {
                                            "category_id" -> catId = readJsonScalarAsString(reader)
                                            "category_name" -> catName = readJsonScalarAsString(reader)
                                            else -> reader.skipValue()
                                        }
                                    }
                                    reader.endObject()
                                    if (catId.isNotBlank() && catName.isNotBlank()) {
                                        categoryMap[catId] = catName
                                    }
                                } else {
                                    reader.skipValue()
                                }
                            }
                            reader.endArray()
                        }
                    }
                }
            } finally {
                catConn.disconnect()
            }
        }

        val channels = mutableListOf<LiveTvChannel>()
        val seenXtreamIds = HashMap<String, Int>(256)
        val streamsConn = openHttp("$base/player_api.php?username=$user&password=$pass&action=get_live_streams")
        try {
            if (streamsConn.responseCode !in 200..299) {
                error("Portal returned HTTP ${streamsConn.responseCode}")
            }
            JsonReader(BufferedReader(InputStreamReader(streamsConn.inputStream, Charsets.UTF_8))).use { reader ->
                reader.isLenient = true
                if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                    reader.beginArray()
                    var idx = 0
                    while (reader.hasNext() && channels.size < MAX_PLAYLIST_CHANNELS) {
                        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                            var streamId = ""
                            var name = ""
                            var catId = ""
                            var logo = ""
                            var epgId = ""
                            reader.beginObject()
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "stream_id" -> streamId = readJsonScalarAsString(reader)
                                    "name" -> name = readJsonScalarAsString(reader)
                                    "category_id" -> catId = readJsonScalarAsString(reader)
                                    "stream_icon" -> logo = readJsonScalarAsString(reader)
                                    "epg_channel_id" -> epgId = readJsonScalarAsString(reader)
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            idx++
                            if (streamId.isNotBlank()) {
                                val resolvedName = name.ifBlank { "Channel $idx" }
                                val group = categoryMap[catId] ?: "Live TV"
                                val streamUrl = "$base/live/$pathUser/$pathPass/$streamId.m3u8"
                                // Keep Xtream IDs tied to stream_id (independent of list index) so favorites stay stable
                                val baseId = "${source.id}_xt_$streamId"
                                val dupCount = seenXtreamIds[baseId] ?: 0
                                seenXtreamIds[baseId] = dupCount + 1
                                val stableId = if (dupCount == 0) baseId else "${baseId}_$dupCount"
                                channels.add(
                                    LiveTvChannel(
                                        id = stableId,
                                        name = resolvedName,
                                        streamUrl = streamUrl,
                                        groupTitle = group,
                                        logoUrl = logo,
                                        tvgId = epgId,
                                        sourceId = source.id,
                                        channelNumber = idx
                                    )
                                )
                            }
                        } else {
                            reader.skipValue()
                        }
                    }
                }
            }
        } finally {
            streamsConn.disconnect()
        }

        val autoEpg = source.epgUrl.ifBlank {
            "$base/xmltv.php?username=$user&password=$pass"
        }
        return ParsedPlaylistResult(channels = channels, discoveredEpgUrl = autoEpg)
    }

    // Safely read any JSON scalar token (string, number, boolean, or null) as String without throwing
    private fun readJsonScalarAsString(reader: JsonReader): String {
        return when (reader.peek()) {
            JsonToken.NULL -> {
                reader.nextNull()
                ""
            }
            JsonToken.STRING -> reader.nextString().orEmpty()
            JsonToken.NUMBER -> reader.nextString().orEmpty()
            JsonToken.BOOLEAN -> reader.nextBoolean().toString()
            else -> {
                reader.skipValue()
                ""
            }
        }
    }

    // Stream-parse XMLTV (.xml or .xml.gz) EPG feed keeping only active + upcoming 12-hour programs for loaded channels
    suspend fun loadXmltvEpg(
        epgUrl: String,
        validChannelKeys: Set<String> = emptySet()
    ): Map<String, List<EpgProgram>> =
        withContext(Dispatchers.IO) {
            if (epgUrl.isBlank()) return@withContext emptyMap()
            val nowMs = System.currentTimeMillis()
            val windowStart = nowMs - 15L * 60_000L
            val windowEnd = nowMs + 12L * 3_600_000L

            val conn = runCatching { openHttp(epgUrl) }.getOrNull() ?: return@withContext emptyMap()
            try {
                if (conn.responseCode !in 200..299) return@withContext emptyMap()
                val buffered = BufferedInputStream(conn.inputStream, 32 * 1024)
                buffered.mark(4)
                val b0 = buffered.read()
                val b1 = buffered.read()
                buffered.reset()
                val isGzip = (b0 == 0x1F && b1 == 0x8B) || epgUrl.lowercase().endsWith(".gz")
                val xmlStream: InputStream = if (isGzip) GZIPInputStream(buffered) else buffered

                // Always close XML/GZIP stream via .use so native Inflater memory & sockets never leak
                xmlStream.use { stream ->
                    val result = mutableMapOf<String, MutableList<EpgProgram>>()
                    val factory = XmlPullParserFactory.newInstance()
                    val parser = factory.newPullParser()
                    parser.setInput(stream, "UTF-8")

                    // Reuse two SimpleDateFormat instances across the entire XMLTV stream (avoids 100k+ GC allocations)
                    val sdfWithTz = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
                    val sdfUtc = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }

                    var currentChannelId = ""
                    var currentStartMs = 0L
                    var currentEndMs = 0L
                    var currentTitle = ""
                    var currentDesc = ""
                    var inProgramme = false
                    var currentTag = ""

                    var eventType = parser.eventType
                    while (eventType != XmlPullParser.END_DOCUMENT) {
                        when (eventType) {
                            XmlPullParser.START_TAG -> {
                                currentTag = parser.name?.lowercase().orEmpty()
                                if (currentTag == "programme") {
                                    currentChannelId = parser.getAttributeValue(null, "channel").orEmpty()
                                    val keyLower = currentChannelId.lowercase()
                                    val matchesPlaylist = validChannelKeys.isEmpty() || keyLower in validChannelKeys
                                    if (currentChannelId.isNotBlank() && matchesPlaylist && (result.size < MAX_EPG_CHANNELS || keyLower in result)) {
                                        currentStartMs = parseXmltvTime(parser.getAttributeValue(null, "start"), sdfWithTz, sdfUtc)
                                        currentEndMs = parseXmltvTime(parser.getAttributeValue(null, "stop"), sdfWithTz, sdfUtc)
                                        currentTitle = ""
                                        currentDesc = ""
                                        inProgramme = currentEndMs >= windowStart && currentStartMs <= windowEnd
                                    } else {
                                        inProgramme = false
                                    }
                                }
                            }
                            XmlPullParser.TEXT -> {
                                if (inProgramme) {
                                    when (currentTag) {
                                        "title" -> if (currentTitle.isEmpty()) currentTitle = parser.text?.trim().orEmpty()
                                        "desc" -> if (currentDesc.isEmpty()) currentDesc = parser.text?.trim().orEmpty().take(240)
                                    }
                                }
                            }
                            XmlPullParser.END_TAG -> {
                                if (parser.name.equals("programme", ignoreCase = true) && inProgramme) {
                                    if (currentTitle.isNotBlank()) {
                                        val list = result.getOrPut(currentChannelId.lowercase()) { mutableListOf() }
                                        if (list.size < 8) {
                                            list.add(
                                                EpgProgram(
                                                    channelId = currentChannelId,
                                                    title = currentTitle,
                                                    description = currentDesc,
                                                    startMs = currentStartMs,
                                                    endMs = currentEndMs
                                                )
                                            )
                                        }
                                    }
                                    inProgramme = false
                                }
                                currentTag = ""
                            }
                        }
                        eventType = parser.next()
                    }
                    result.mapValues { (_, progs) -> progs.sortedBy { it.startMs } }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyMap()
            } finally {
                runCatching { conn.disconnect() }
            }
        }

    // Parse standard XMLTV timestamp format (e.g. "20261208143000 +0530") using reused formatters
    private fun parseXmltvTime(raw: String?, sdfWithTz: SimpleDateFormat, sdfUtc: SimpleDateFormat): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim()
        val parsedWithTz = runCatching { sdfWithTz.parse(cleaned) }.getOrNull()
        if (parsedWithTz != null) return parsedWithTz.time
        val parsedUtc = runCatching { sdfUtc.parse(cleaned) }.getOrNull()
        return parsedUtc?.time ?: 0L
    }

    // Extract key="value" attributes from #EXTM3U / #EXTINF lines
    private fun extractAttributes(line: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        attrRegex.findAll(line).forEach { match ->
            map[match.groupValues[1].lowercase()] = match.groupValues[2]
        }
        return map
    }

    // Parse Kodi-style pipe header query string (User-Agent=...&Referer=...)
    private fun parsePipeHeaders(raw: String, out: MutableMap<String, String>) {
        raw.split("&").forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = pair.substring(0, idx).trim()
                val v = pair.substring(idx + 1).trim()
                if (k.isNotBlank() && v.isNotBlank()) out[k] = v
            }
        }
    }

    // Build a deterministic FNV-1a 64-bit hash channel ID with collision deduplication so Favorites stay pinned across reloads
    private fun buildDeterministicChannelId(
        sourceId: String,
        keySeed: String,
        seenIds: MutableMap<String, Int>
    ): String {
        var hash = -3750763034362895579L
        for (ch in keySeed) {
            hash = hash xor ch.code.toLong()
            hash *= 1099511628211L
        }
        val baseId = "${sourceId}_${java.lang.Long.toUnsignedString(hash, 36)}"
        val count = seenIds[baseId] ?: 0
        seenIds[baseId] = count + 1
        return if (count == 0) baseId else "${baseId}_$count"
    }

    // Open HTTP connection safely handling HTTP <-> HTTPS redirects with browser User-Agent & clean timeouts
    private fun openHttp(rawUrl: String): HttpURLConnection {
        return NexusHttpUtils.openRedirectSafeConnection(
            initialUrl = rawUrl,
            headers = mapOf("User-Agent" to ShreeSurfCoreEngine.cachedHttpUserAgent()),
            connectTimeoutMs = 15_000,
            readTimeoutMs = 20_000
        )
    }
}
