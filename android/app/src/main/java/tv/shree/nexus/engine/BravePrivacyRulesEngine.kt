package tv.shree.nexus.engine

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Zero-bloat Kotlin engine adopting Brave's open-source privacy rules (0 KB extra dependencies):
 * 1. Brave Debounce (`brave/adblock-lists/brave-lists/debounce.json`): unwraps bounce/redirect trackers
 *    directly to their original destination URL BEFORE WebView loads the tracker page.
 * 2. Brave De-AMP: rewrites Google AMP viewer links straight to the native publisher URL.
 * 3. Brave Query Filter (URL Sanitizer): strips cross-site tracking query params (`utm_*`, `fbclid`, `gclid`, etc.).
 */
object BravePrivacyRulesEngine {

    private const val DEBOUNCE_RULES_URL =
        "https://raw.githubusercontent.com/brave/adblock-lists/master/brave-lists/debounce.json"
    private const val DEBOUNCE_CACHE_FILE = "shree_brave_debounce_v1.json"
    private const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L

    data class DebounceRule(
        val includeHostSuffixes: List<String>,
        val excludeHostSuffixes: List<String>,
        val action: String, // "redirect" or "base64,redirect"
        val param: String
    )

    data class CleanUrlResult(
        val url: String,
        val wasDebounced: Boolean = false,
        val wasDeAmped: Boolean = false,
        val strippedParamsCount: Int = 0
    ) {
        val modified: Boolean get() = wasDebounced || wasDeAmped || strippedParamsCount > 0
    }

    // Built-in high-value bounce-redirect unwrapper rules (active even offline before first sync)
    private val builtinBounceHosts: Map<String, List<String>> = mapOf(
        "google.com" to listOf("q", "url"),
        "google.co.in" to listOf("q", "url"),
        "l.facebook.com" to listOf("u"),
        "lm.facebook.com" to listOf("u"),
        "l.instagram.com" to listOf("u"),
        "out.reddit.com" to listOf("url"),
        "t.umblr.com" to listOf("z"),
        "deref-mail.com" to listOf("redirectUrl"),
        "link.zhihu.com" to listOf("target"),
        "youtube.com" to listOf("q"),
        "m.youtube.com" to listOf("q")
    )

    // Common bounce-redirect path keywords where query params wrap the true target URL
    private val genericRedirectPaths = listOf(
        "/redirect", "/out.php", "/go.php", "/click.php", "/away.php", "/exit", "/jump", "/link", "/url"
    )
    private val genericRedirectParams = listOf(
        "url", "u", "target", "dest", "destination", "redir", "redirect", "redirect_url", "goto", "link", "to", "q"
    )

    // Brave Query Filter tracking parameters stripped before navigation
    private val trackingQueryParams: Set<String> = hashSetOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id", "utm_cid",
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "ttclid",
        "mc_cid", "mc_eid", "igshid", "igsh", "ref_src", "ref_url",
        "aff_id", "clickid", "click_id", "subid", "sub_id", "spm", "_hsenc", "_hsmi", "mkt_tok"
    )

    private val dynamicDebounceRules = CopyOnWriteArrayList<DebounceRule>()

    @Volatile
    private var isSynced = false

    // Background sync of Brave's official debounce.json (lightweight ~30KB JSON, cached 7 days in filesDir)
    suspend fun syncDebounceRules(context: Context) = withContext(Dispatchers.IO) {
        if (isSynced) return@withContext
        val cacheFile = File(context.applicationContext.filesDir, DEBOUNCE_CACHE_FILE)
        try {
            val rawJson = if (cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified() < CACHE_TTL_MS)) {
                cacheFile.readText()
            } else {
                val conn = (URL(DEBOUNCE_RULES_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0 ShreeNexusTV")
                }
                try {
                    if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        if (body.trimStart().startsWith("[")) {
                            cacheFile.writeText(body)
                            body
                        } else null
                    } else null
                } finally {
                    conn.disconnect()
                }
            }

            if (!rawJson.isNullOrBlank()) {
                parseDebounceJson(rawJson)
            }
            isSynced = true
        } catch (_: Throwable) {
            // Silently fall back to built-in rules if offline
        }
    }

    private fun parseDebounceJson(rawJson: String) {
        val parsed = mutableListOf<DebounceRule>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val action = obj.optString("action").lowercase(Locale.US)
                val param = obj.optString("param").trim()
                if (param.isBlank() || (action != "redirect" && action != "base64,redirect")) continue

                val includes = extractHostSuffixes(obj.optJSONArray("include"))
                if (includes.isEmpty()) continue
                val excludes = extractHostSuffixes(obj.optJSONArray("exclude"))
                parsed.add(
                    DebounceRule(
                        includeHostSuffixes = includes,
                        excludeHostSuffixes = excludes,
                        action = action,
                        param = param
                    )
                )
            }
        }
        if (parsed.isNotEmpty()) {
            dynamicDebounceRules.clear()
            dynamicDebounceRules.addAll(parsed)
        }
    }

    private fun extractHostSuffixes(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val pattern = arr.optString(i).trim().lowercase(Locale.US)
            // Brave debounce match patterns look like "*://*.domain.com/*" or "https://domain.com/*"
            val afterScheme = pattern.substringAfter("://", "")
            if (afterScheme.isBlank()) continue
            val hostPart = afterScheme.substringBefore("/").removePrefix("*.")
            if (hostPart.isNotBlank() && hostPart != "*" && !hostPart.contains("*")) {
                result.add(hostPart)
            }
        }
        return result
    }

    private fun hostMatchesAny(host: String, suffixes: List<String>): Boolean {
        if (host.isBlank() || suffixes.isEmpty()) return false
        for (s in suffixes) {
            if (host == s || host.endsWith(".$s")) return true
        }
        return false
    }

    /**
     * Full fail-open Brave URL pipeline:
     * 1. Debounce bounce-tracking redirects (up to 2 hops)
     * 2. De-AMP Google AMP viewer URLs
     * 3. Sanitize cross-site tracking query parameters
     */
    fun cleanNavigationUrl(rawUrl: String): CleanUrlResult {
        return try {
            if (!rawUrl.startsWith("http://", ignoreCase = true) &&
                !rawUrl.startsWith("https://", ignoreCase = true)
            ) {
                return CleanUrlResult(rawUrl)
            }

            var current = rawUrl
            var debounced = false
            var deAmped = false

            // 1. Debounce up to 2 nested redirect wrappers cleanly
            repeat(2) {
                val unwrapped = tryDebounceSingleHop(current)
                if (unwrapped != null && unwrapped != current) {
                    current = unwrapped
                    debounced = true
                }
            }

            // 2. De-AMP Google AMP viewer URLs (e.g. google.com/amp/s/example.com/article -> https://example.com/article)
            val nativeUrl = tryDeAmp(current)
            if (nativeUrl != null && nativeUrl != current) {
                current = nativeUrl
                deAmped = true
            }

            // 3. Strip tracking query parameters (Brave Query Filter)
            val (sanitized, stripped) = sanitizeTrackingParams(current)
            CleanUrlResult(
                url = sanitized,
                wasDebounced = debounced,
                wasDeAmped = deAmped,
                strippedParamsCount = stripped
            )
        } catch (_: Throwable) {
            CleanUrlResult(rawUrl)
        }
    }

    private fun tryDebounceSingleHop(urlStr: String): String? {
        val uri = runCatching { Uri.parse(urlStr) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: return null
        val path = uri.path?.lowercase(Locale.US).orEmpty()
        if (uri.queryParameterNames.isEmpty()) return null

        // A. Match Brave's synced debounce.json rules first
        for (rule in dynamicDebounceRules) {
            if (hostMatchesAny(host, rule.includeHostSuffixes) && !hostMatchesAny(host, rule.excludeHostSuffixes)) {
                val rawVal = uri.getQueryParameter(rule.param) ?: continue
                val extracted = decodeCandidateUrl(rawVal, isBase64 = rule.action.startsWith("base64"))
                if (extracted != null) return extracted
            }
        }

        // B. Match built-in major portal bounce redirectors (google.com/url, youtube.com/redirect, l.facebook.com, etc.)
        val isKnownPortalRedirectPath = (host == "google.com" || host == "google.co.in") && path == "/url" ||
            (host == "youtube.com" || host == "m.youtube.com") && path == "/redirect" ||
            host == "l.facebook.com" || host == "lm.facebook.com" || host == "l.instagram.com" ||
            host == "out.reddit.com" || host == "t.umblr.com" || host == "link.zhihu.com"

        if (isKnownPortalRedirectPath) {
            val paramNames = builtinBounceHosts[host].orEmpty()
            for (p in paramNames) {
                val rawVal = uri.getQueryParameter(p) ?: continue
                val extracted = decodeCandidateUrl(rawVal, isBase64 = false)
                if (extracted != null) return extracted
            }
        }

        // C. Match generic ad/redirect wrapper scripts (/out.php?url=..., /redirect.php?target=...)
        if (genericRedirectPaths.any { path == it || path.startsWith("$it.") || path.startsWith("$it/") }) {
            for (p in genericRedirectParams) {
                val rawVal = uri.getQueryParameter(p) ?: continue
                val extracted = decodeCandidateUrl(rawVal, isBase64 = false)
                if (extracted != null && !EasyListEngine.isStrictAdHost(runCatching { Uri.parse(extracted).host }.getOrNull())) {
                    return extracted
                }
            }
        }
        return null
    }

    private fun decodeCandidateUrl(raw: String, isBase64: Boolean): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val decoded = if (isBase64) {
            runCatching {
                val bytes = android.util.Base64.decode(trimmed, android.util.Base64.URL_SAFE or android.util.Base64.DEFAULT)
                String(bytes, Charsets.UTF_8).trim()
            }.getOrNull() ?: return null
        } else {
            runCatching { URLDecoder.decode(trimmed, "UTF-8").trim() }.getOrDefault(trimmed)
        }
        if (!decoded.startsWith("http://", ignoreCase = true) && !decoded.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val destHost = runCatching { Uri.parse(decoded).host }.getOrNull()
        return if (!destHost.isNullOrBlank() && destHost.contains(".")) decoded else null
    }

    // Brave De-AMP: unwrap https://www.google.com/amp/s/example.com/path -> https://example.com/path
    private fun tryDeAmp(urlStr: String): String? {
        val uri = runCatching { Uri.parse(urlStr) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: return null
        val path = uri.path.orEmpty()
        if ((host.startsWith("google.") || host.endsWith(".ampproject.org")) && path.startsWith("/amp/")) {
            val rest = when {
                path.startsWith("/amp/s/") -> "https://${path.removePrefix("/amp/s/")}"
                path.startsWith("/amp/") -> "https://${path.removePrefix("/amp/")}"
                else -> return null
            }
            val parsed = runCatching { Uri.parse(rest) }.getOrNull() ?: return null
            if (!parsed.host.isNullOrBlank() && parsed.host!!.contains(".")) {
                return rest
            }
        }
        return null
    }

    // Brave Query Filter: strip cross-site tracking query params while preserving all real site params
    private fun sanitizeTrackingParams(urlStr: String): Pair<String, Int> {
        val uri = runCatching { Uri.parse(urlStr) }.getOrNull() ?: return urlStr to 0
        val names = runCatching { uri.queryParameterNames }.getOrNull() ?: return urlStr to 0
        if (names.isEmpty()) return urlStr to 0

        var strippedCount = 0
        val toKeep = mutableListOf<Pair<String, String>>()
        for (name in names) {
            val lower = name.lowercase(Locale.US)
            if (lower in trackingQueryParams) {
                strippedCount++
            } else {
                val values = uri.getQueryParameters(name)
                if (values.isEmpty()) {
                    toKeep.add(name to "")
                } else {
                    values.forEach { v -> toKeep.add(name to v) }
                }
            }
        }
        if (strippedCount == 0) return urlStr to 0

        val rebuilt = uri.buildUpon().clearQuery().apply {
            toKeep.forEach { (k, v) -> appendQueryParameter(k, v) }
        }.build().toString()
        return rebuilt to strippedCount
    }
}
