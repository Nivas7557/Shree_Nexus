package tv.shree.nexus.engine

import androidx.media3.common.text.Cue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

// Single parsed subtitle entry in milliseconds for frame-accurate syncing and offset adjustment
data class TimedSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

// Search hit returned by public no-key online subtitle providers
data class OnlineSubtitleCandidate(
    val id: String,
    val title: String,
    val language: String,
    val format: String,
    val downloadUrl: String,
    val sourceLabel: String
)

/**
 * Pure-Kotlin subtitle parser, online subtitle searcher, archive extractor (.zip / .gz / .srt / .vtt),
 * and playback-sync offset evaluator.
 */
object OnlineSubtitleEngine {

    private val FILE_EXT_REGEX = Regex("\\.(mkv|mp4|avi|mov|webm|ts|m4v|flv)$", RegexOption.IGNORE_CASE)
    private val RELEASE_TAGS_REGEX = Regex(
        """(\[.*?\]|\(.*?\)|\b(2160p|1080p|720p|480p|4k|uhd|hdr10?|dv|web[-_. ]?dl|webrip|bluray|bdrip|hdrip|dvdrip|x264|x265|h264|h265|hevc|aac|dts|ddp5\.1|eac3|10bit|yts|yify|rarbg)\b)""",
        RegexOption.IGNORE_CASE
    )
    private val SEPARATORS_REGEX = Regex("[._+]+")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val ASS_TAG_REGEX = Regex("\\{\\\\[^}]*\\}")

    // Support both comma (SRT) and dot (VTT) milliseconds, optional hours (MM:SS.mmm or HH:MM:SS,mmm)
    private val TIMING_LINE_REGEX = Regex(
        """(\d{1,2}:)?(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}:)?(\d{2}):(\d{2})[,.](\d{1,3})"""
    )

    // Strip release noise from filenames so online search hits relevant movie/episode subtitles
    fun cleanSearchQuery(rawTitle: String): String {
        val noExt = rawTitle.trim().replace(FILE_EXT_REGEX, "")
        val spaced = noExt.replace(SEPARATORS_REGEX, " ")
        val cleaned = spaced.replace(RELEASE_TAGS_REGEX, " ")
        return cleaned.replace(WHITESPACE_REGEX, " ").trim().ifBlank { noExt.trim() }
    }

    // Parse SRT or WebVTT text into sorted TimedSubtitleCue entries
    fun parseSubtitleText(raw: String): List<TimedSubtitleCue> {
        if (raw.isBlank()) return emptyList()
        val normalized = raw
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val lines = normalized.lines()
        val out = ArrayList<TimedSubtitleCue>(lines.size / 3)
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val match = TIMING_LINE_REGEX.find(line)
            if (match == null) {
                i++
                continue
            }
            val startMs = parseTimestampMs(
                hours = match.groupValues[1],
                minutes = match.groupValues[2],
                seconds = match.groupValues[3],
                millis = match.groupValues[4]
            )
            val endMs = parseTimestampMs(
                hours = match.groupValues[5],
                minutes = match.groupValues[6],
                seconds = match.groupValues[7],
                millis = match.groupValues[8]
            )
            i++
            val textLines = ArrayList<String>(3)
            while (i < lines.size && lines[i].isNotBlank()) {
                val clean = cleanCueLine(lines[i])
                if (clean.isNotEmpty()) {
                    textLines.add(clean)
                }
                i++
            }
            if (textLines.isNotEmpty() && endMs > startMs) {
                out.add(TimedSubtitleCue(startMs = startMs, endMs = endMs, text = textLines.joinToString("\n")))
            }
        }
        return out.sortedBy { it.startMs }
    }

    private fun parseTimestampMs(hours: String, minutes: String, seconds: String, millis: String): Long {
        val h = hours.removeSuffix(":").toLongOrNull() ?: 0L
        val m = minutes.toLongOrNull() ?: 0L
        val s = seconds.toLongOrNull() ?: 0L
        val msPadded = millis.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return ((h * 3600L + m * 60L + s) * 1000L) + msPadded
    }

    private fun cleanCueLine(rawLine: String): String {
        return rawLine
            .replace(ASS_TAG_REGEX, "")
            .replace(HTML_TAG_REGEX, "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .trim()
    }

    // Extract SRT/VTT text transparently from raw bytes, .zip archives, or .gz payloads
    fun extractSubtitleFromBytes(bytes: ByteArray, fileNameHint: String = ""): List<TimedSubtitleCue> {
        if (bytes.isEmpty()) return emptyList()
        val lowerHint = fileNameHint.lowercase(Locale.US)

        // GZIP magic bytes: 0x1F 0x8B
        if ((bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) || lowerHint.endsWith(".gz")) {
            val unzipped = runCatching {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { gz ->
                    NexusHttpUtils.readCappedBytes(gz, 2 * 1024 * 1024)
                }
            }.getOrNull()
            if (unzipped != null) {
                return extractSubtitleFromBytes(unzipped, lowerHint.removeSuffix(".gz"))
            }
        }

        // ZIP magic bytes: PK (0x50 0x4B)
        if ((bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) || lowerHint.endsWith(".zip")) {
            val zipText = runCatching {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    var bestText: String? = null
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val name = entry.name.lowercase(Locale.US)
                        if (!entry.isDirectory && (name.endsWith(".srt") || name.endsWith(".vtt"))) {
                            val buf = ByteArrayOutputStream()
                            val chunk = ByteArray(8192)
                            while (true) {
                                val read = zis.read(chunk)
                                if (read == -1) break
                                buf.write(chunk, 0, read)
                            }
                            bestText = buf.toString(StandardCharsets.UTF_8.name())
                            zis.closeEntry()
                            break
                        }
                        zis.closeEntry()
                    }
                    bestText
                }
            }.getOrNull()
            if (!zipText.isNullOrBlank()) {
                return parseSubtitleText(zipText)
            }
        }

        val text = String(bytes, StandardCharsets.UTF_8)
        return parseSubtitleText(text)
    }

    /**
     * Evaluate active TimedSubtitleCues at [positionMs] with VLC-style [offsetMs]:
     * - Positive offsetMs (+500ms) DELAYS subtitles so they appear 500ms later (lookup at positionMs - offsetMs).
     * - Negative offsetMs (-500ms) ADVANCES subtitles so they appear 500ms earlier (lookup at positionMs - offsetMs).
     *
     * Uses binary search on sorted startMs to eliminate O(N) allocation and GC churn on every playback frame.
     */
    fun cuesAtPosition(
        cues: List<TimedSubtitleCue>,
        positionMs: Long,
        offsetMs: Long = 0L
    ): List<TimedSubtitleCue> {
        if (cues.isEmpty()) return emptyList()
        val effectivePos = positionMs - offsetMs
        if (effectivePos < 0L) return emptyList()

        // Fast path for small cue lists
        if (cues.size < 24) {
            return cues.filter { cue -> effectivePos >= cue.startMs && effectivePos <= cue.endMs }
        }

        // Binary search: find highest index where startMs <= effectivePos
        var low = 0
        var high = cues.size - 1
        var candidateIndex = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= effectivePos) {
                candidateIndex = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (candidateIndex == -1) return emptyList()

        // Scan backwards from candidateIndex while cue start time is within reasonable span
        val result = mutableListOf<TimedSubtitleCue>()
        var idx = candidateIndex
        while (idx >= 0) {
            val cue = cues[idx]
            if (effectivePos >= cue.startMs && effectivePos <= cue.endMs) {
                result.add(cue)
            } else if (effectivePos - cue.startMs > 35_000L) {
                // Cease scan once cue starts more than 35s prior to current playback position
                break
            }
            idx--
        }
        return if (result.size > 1) result.reversed() else result
    }

    fun toMedia3Cues(cues: List<TimedSubtitleCue>): List<Cue> {
        if (cues.isEmpty()) return emptyList()
        return cues.map { cue ->
            Cue.Builder()
                .setText(cue.text)
                .build()
        }
    }

    // Format millisecond sync offset cleanly (e.g., "+0.50s", "0.00s", "-1.25s")
    fun formatOffsetLabel(offsetMs: Long): String {
        if (offsetMs == 0L) return "0.0s"
        val sec = offsetMs / 1000f
        return String.format(Locale.US, "%+.2fs", sec).replace(".00s", ".0s")
    }

    // Search real public no-key subtitle endpoints cleanly off Main thread
    suspend fun searchOnline(rawQuery: String): Result<List<OnlineSubtitleCandidate>> = withContext(Dispatchers.IO) {
        val query = cleanSearchQuery(rawQuery)
        if (query.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a movie or show name"))
        }

        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val results = ArrayList<OnlineSubtitleCandidate>()
        var lastError: Throwable? = null

        // Provider 1: OpenSubtitles public REST search endpoint (no API key required)
        runCatching {
            val url = "https://rest.opensubtitles.org/search/query-$encoded"
            val conn = NexusHttpUtils.openRedirectSafeConnection(
                initialUrl = url,
                headers = mapOf(
                    "User-Agent" to "TemporaryUserAgent",
                    "Accept" to "application/json"
                ),
                connectTimeoutMs = 7_000,
                readTimeoutMs = 10_000
            )
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val arr = JSONArray(body)
                    for (i in 0 until arr.length().coerceAtMost(20)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val dl = obj.optString("SubDownloadLink").trim()
                        if (dl.isBlank()) continue
                        val subName = obj.optString("SubFileName").ifBlank { obj.optString("MovieName") }.trim()
                        val lang = obj.optString("LanguageName").ifBlank {
                            obj.optString("ISO639").uppercase(Locale.US)
                        }.ifBlank { "Unknown" }
                        val fmt = obj.optString("SubFormat").uppercase(Locale.US).ifBlank { "SRT" }
                        results.add(
                            OnlineSubtitleCandidate(
                                id = "os_${obj.optString("IDSubtitleFile").ifBlank { i.toString() }}",
                                title = subName.ifBlank { query },
                                language = lang,
                                format = fmt,
                                downloadUrl = dl,
                                sourceLabel = "OpenSubtitles"
                            )
                        )
                    }
                }
            } finally {
                conn.disconnect()
            }
        }.onFailure { lastError = it }

        // Provider 2: Wyzie public subtitle mirror (fallback / additional results)
        if (results.size < 6) {
            runCatching {
                val url = "https://sub.wyzie.ru/search?query=$encoded"
                val conn = NexusHttpUtils.openRedirectSafeConnection(
                    initialUrl = url,
                    headers = mapOf(
                        "User-Agent" to ShreeSurfCoreEngine.cachedHttpUserAgent(),
                        "Accept" to "application/json"
                    ),
                    connectTimeoutMs = 6_000,
                    readTimeoutMs = 8_000
                )
                try {
                    if (conn.responseCode in 200..299) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        val arr = JSONArray(body)
                        for (i in 0 until arr.length().coerceAtMost(15)) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val dl = obj.optString("url").trim()
                            if (dl.isBlank()) continue
                            val lang = obj.optString("display").ifBlank {
                                obj.optString("language").uppercase(Locale.US)
                            }.ifBlank { "English" }
                            val fmt = obj.optString("format").uppercase(Locale.US).ifBlank { "SRT" }
                            val label = obj.optString("fileName").ifBlank { "$query ($lang)" }
                            results.add(
                                OnlineSubtitleCandidate(
                                    id = "wy_${obj.optString("id").ifBlank { i.toString() }}",
                                    title = label,
                                    language = lang,
                                    format = fmt,
                                    downloadUrl = dl,
                                    sourceLabel = "Wyzie"
                                )
                            )
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }.onFailure { if (lastError == null) lastError = it }
        }

        val deduped = results.distinctBy { it.downloadUrl }
        if (deduped.isEmpty() && lastError != null) {
            Result.failure(lastError!!)
        } else {
            Result.success(deduped)
        }
    }

    // Download & extract cues from an online subtitle URL
    suspend fun downloadSubtitleCues(candidate: OnlineSubtitleCandidate): Result<List<TimedSubtitleCue>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = NexusHttpUtils.openRedirectSafeConnection(
                    initialUrl = candidate.downloadUrl,
                    headers = mapOf("User-Agent" to "TemporaryUserAgent"),
                    connectTimeoutMs = 10_000,
                    readTimeoutMs = 15_000
                )
                val bytes = try {
                    if (conn.responseCode !in 200..299) {
                        error("Subtitle download HTTP ${conn.responseCode}")
                    }
                    conn.inputStream.use { NexusHttpUtils.readCappedBytes(it, 2 * 1024 * 1024) }
                } finally {
                    conn.disconnect()
                }
                val cues = extractSubtitleFromBytes(bytes, candidate.downloadUrl)
                if (cues.isEmpty()) {
                    error("Subtitle file contained no readable cues")
                }
                cues
            }
        }
}
