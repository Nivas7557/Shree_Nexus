package tv.shree.nexus.engine

import android.content.Context
import android.webkit.WebResourceResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

// ShreeShield Ad & Tracker Blocker + Persistent Per-Domain Element Blocker.
// Uses O(1) HashSet domain lookup + 7-day local disk cache for zero RAM/network overhead on TV.
object EasyListEngine {
    private const val CACHE_FILE = "easylist_domains_cache.txt"
    private const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_DOMAINS = 15_000
    private const val EASYLIST_URL = "https://easylist.to/easylist/easylist.txt"

    // Built-in instant fallback blocklist of major ad, tracker, and pop-under domains
    private val blockedHosts: MutableSet<String> = Collections.synchronizedSet(
        hashSetOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "googletagservices.com", "googletagmanager.com", "google-analytics.com",
            "adnxs.com", "adsafeprotected.com", "advertising.com", "taboola.com",
            "outbrain.com", "criteo.com", "pubmatic.com", "rubiconproject.com",
            "openx.net", "scorecardresearch.com", "zedo.com", "popads.net",
            "popcash.net", "propellerads.com", "adsterra.com", "exoclick.com",
            "juicyads.com", "trafficjunky.net", "mgid.com", "revcontent.com",
            "smartadserver.com", "unityads.unity3d.com", "applovin.com", "vungle.com",
            "inmobi.com", "chartboost.com", "moatads.com", "amazon-adsystem.com",
            "adcolony.com", "mediavine.com", "adthrive.com", "yieldmo.com",
            "bidswitch.net", "casalemedia.com", "indexww.com", "sharethrough.com",
            "33across.com", "histats.com", "statcounter.com", "hotjar.com",
            "adskeeper.com", "hilltopads.net", "clickadu.com", "monetag.com"
        )
    )

    @Volatile
    private var isSynced = false

    // Download and cache up to 15,000 EasyList ad domains on background IO thread (refreshes every 7 days)
    suspend fun syncEasyListLight(context: Context) = withContext(Dispatchers.IO) {
        if (isSynced) return@withContext
        val cacheFile = File(context.applicationContext.filesDir, CACHE_FILE)
        try {
            // Load directly from disk cache if still fresh (< 7 days old)
            if (cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified() < CACHE_TTL_MS)) {
                cacheFile.bufferedReader().useLines { lines ->
                    lines.forEach { domain ->
                        if (domain.isNotBlank()) blockedHosts.add(domain)
                    }
                }
                isSynced = true
                return@withContext
            }

            // Fetch remote EasyList rules and extract pure domain-block entries (||domain^)
            val conn = (URL(EASYLIST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 ShreeNexusTV")
            }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val parsed = ArrayList<String>(MAX_DOMAINS)
                conn.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (parsed.size >= MAX_DOMAINS) break
                        if (line.startsWith("||") && line.endsWith("^")) {
                            val domain = line.substring(2, line.length - 1).lowercase()
                            if (domain.length in 4..64 && !domain.contains("/") && !domain.contains("*") && domain.contains(".")) {
                                blockedHosts.add(domain)
                                parsed.add(domain)
                            }
                        }
                    }
                }
                if (parsed.isNotEmpty()) {
                    cacheFile.writeText(parsed.joinToString("\n"))
                }
            }
            conn.disconnect()
            isSynced = true
        } catch (_: Exception) {
            // Fall back silently to built-in high-priority blocklist when offline
        }
    }

    // Check host and all parent subdomains against the O(1) blockedHosts HashSet
    fun isBlockedHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val clean = host.lowercase().removePrefix("www.")
        if (blockedHosts.contains(clean)) return true
        var idx = clean.indexOf('.')
        while (idx != -1) {
            if (blockedHosts.contains(clean.substring(idx + 1))) return true
            idx = clean.indexOf('.', idx + 1)
        }
        return false
    }

    // Convenience helper to extract host from a full URL and check if it is blocked
    fun isBlockedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { URL(url).host }.getOrNull()
        return isBlockedHost(host)
    }

    // Return an empty HTTP 200 text response to cleanly drop blocked ad requests in WebView
    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    // Build injected JS for cosmetic ad-hiding, saved per-site element rules, and interactive Element Picker
    fun getBlockerScript(
        interactiveElementMode: Boolean,
        savedSelectors: Set<String>
    ): String {
        val customCss = if (savedSelectors.isEmpty()) {
            ""
        } else {
            val joined = savedSelectors.joinToString(",")
            JSONArray(listOf(joined)).getString(0)
        }

        val customRuleJs = if (customCss.isNotBlank()) {
            """
            (function() {
                var cs = document.getElementById('shree-custom-block-css');
                if (!cs) {
                    cs = document.createElement('style');
                    cs.id = 'shree-custom-block-css';
                    document.head.appendChild(cs);
                }
                cs.textContent = ${JSONObject.quote("$customCss { display: none !important; }")};
            })();
            """.trimIndent()
        } else ""

        val baseCosmeticCss = """
            (function() {
                if (!document.getElementById('shree-easylist-css')) {
                    var s = document.createElement('style');
                    s.id = 'shree-easylist-css';
                    s.textContent = '[id*="google_ads"],[class*="adsbygoogle"],[class*="ad-container"],[id*="banner_ad"],iframe[src*="doubleclick"],iframe[src*="googlesyndication"],.ytp-ad-module,.video-ads,.popunder-overlay{display:none!important}';
                    document.head.appendChild(s);
                }
            })();
        """.trimIndent()

        val pickerJs = if (interactiveElementMode) {
            """
            (function() {
                window.__shreePicker = true;
                if (window.__shreePickerInstalled) return;
                window.__shreePickerInstalled = true;
                function buildSelector(el) {
                    if (!el || el === document.body || el === document.documentElement) return '';
                    if (el.id) return '#' + CSS.escape(el.id);
                    var cls = (typeof el.className === 'string' && el.className.trim())
                        ? '.' + el.className.trim().split(/\s+/).slice(0, 2).map(function(c){ return CSS.escape(c); }).join('.')
                        : '';
                    return el.tagName.toLowerCase() + cls;
                }
                document.addEventListener('mouseover', function(e) {
                    if (window.__shreePicker && e.target && e.target.style) {
                        e.target.style.outline = '2px solid #FF5A1F';
                    }
                }, true);
                document.addEventListener('mouseout', function(e) {
                    if (e.target && e.target.style) e.target.style.outline = '';
                }, true);
                document.addEventListener('click', function(e) {
                    if (!window.__shreePicker) return;
                    e.preventDefault();
                    e.stopPropagation();
                    var sel = buildSelector(e.target);
                    if (e.target && e.target.style) {
                        e.target.style.setProperty('display', 'none', 'important');
                    }
                    if (sel && window.ShreeBridge && window.ShreeBridge.onElementBlocked) {
                        window.ShreeBridge.onElementBlocked(location.hostname, sel);
                    }
                }, true);
            })();
            """.trimIndent()
        } else {
            "window.__shreePicker = false;"
        }

        return "$baseCosmeticCss\n$customRuleJs\n$pickerJs"
    }
}
