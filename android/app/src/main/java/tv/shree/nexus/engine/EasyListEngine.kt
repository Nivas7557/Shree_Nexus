package tv.shree.nexus.engine

import android.content.Context
import android.webkit.WebResourceResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// ShreeShield Pro (Brave + 1DM Grade Engine):
// 1. Safe multi-list pre-flight network filter (pure unconditional domain rules only + protected core CDN whitelist!)
// 2. DOCUMENT_START pre-load scriptlet injection (executes BEFORE page scripts in main frame + all cross-origin iframes)
// 3. Touch-sensitive invisible overlay click-hijack neutralizer + window.open/synthetic-click popunder killer
// 4. Brave/uBlock-grade interactive Element Picker Pro with isolated capture shield + Wider/Narrower parent-child selection
object EasyListEngine {
    private const val OLD_CACHE_FILE_V2 = "shree_shield_pro_domains_v2.txt"
    private const val OLD_CACHE_FILE_V3 = "shree_shield_pro_domains_v3.txt"
    private const val CACHE_FILE = "shree_shield_pro_domains_v4.txt"
    private const val UNBREAK_CACHE_FILE = "shree_shield_brave_unbreak_v4.txt"
    private const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_DOMAINS = 25_000

    // Curated pure-domain adblock sources + Brave's official open-source filter lists (github.com/brave/adblock-lists)
    private val remoteFilterLists = listOf(
        "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext",
        "https://raw.githubusercontent.com/brave/adblock-lists/master/brave-lists/brave-specific.txt",
        "https://easylist.to/easylist/easylist.txt"
    )

    // Brave's official Unbreak allowlist (@@||domain^ rules that prevent websites from breaking under EasyList!)
    private const val BRAVE_UNBREAK_LIST_URL =
        "https://raw.githubusercontent.com/brave/adblock-lists/master/brave-lists/brave-unbreak.txt"

    // Core web infrastructure, CDNs, auth, search & video hosts that MUST NEVER be blocked by any filter list!
    private val protectedCoreHosts: Set<String> = hashSetOf(
        "google.com", "google.co.in", "googleapis.com", "gstatic.com", "googleusercontent.com",
        "googlevideo.com", "youtube.com", "youtu.be", "ytimg.com", "ggpht.com",
        "cloudflare.com", "cloudflareinsights.com", "challenges.cloudflare.com", "cf-ipfs.com",
        "cloudfront.net", "amazonaws.com", "s3.amazonaws.com",
        "jsdelivr.net", "unpkg.com", "cdnjs.com", "bootstrapcdn.com", "jquery.com",
        "akamaihd.net", "akamaized.net", "fastly.net", "fastlylb.net", "edgecastcdn.net", "stackpathcdn.com",
        "duckduckgo.com", "bing.com", "startpage.com", "yahoo.com", "wikipedia.org", "wikimedia.org",
        "github.com", "githubusercontent.com", "gitlab.com", "reddit.com", "redd.it", "redditstatic.com",
        "vimeo.com", "vimeocdn.com", "dailymotion.com", "dmcdn.net", "twitch.tv", "jtvnw.net",
        "imdb.com", "media-amazon.com", "tmdb.org", "themoviedb.org",
        "apple.com", "icloud.com", "microsoft.com", "live.com", "msn.com", "azureedge.net",
        "hcaptcha.com", "recaptcha.net", "stripe.com", "paypal.com", "gravatar.com", "wp.com",
        "instagram.com", "cdninstagram.com", "fbcdn.net", "twitter.com", "x.com", "twimg.com",
        "telegram.org", "web.telegram.org", "t.me", "telegram.me", "telegram.dog", "telesco.pe", "cdn-telegram.org"
    )

    // Strict ad, popunder, push-spam, and streaming-redirect networks safe to block everywhere
    private val strictAdHosts: Set<String> = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "googletagservices.com", "google-analytics.com", "adnxs.com",
        "adsafeprotected.com", "advertising.com", "taboola.com", "outbrain.com",
        "criteo.com", "pubmatic.com", "rubiconproject.com", "openx.net",
        "scorecardresearch.com", "zedo.com", "popads.net", "popcash.net",
        "propellerads.com", "adsterra.com", "exoclick.com", "juicyads.com",
        "trafficjunky.net", "mgid.com", "revcontent.com", "smartadserver.com",
        "unityads.unity3d.com", "applovin.com", "vungle.com", "inmobi.com",
        "chartboost.com", "moatads.com", "amazon-adsystem.com", "adcolony.com",
        "mediavine.com", "adthrive.com", "yieldmo.com", "bidswitch.net",
        "casalemedia.com", "indexww.com", "sharethrough.com", "33across.com",
        "histats.com", "statcounter.com", "hotjar.com", "adskeeper.com",
        "hilltopads.net", "clickadu.com", "monetag.com", "acscdn.com",
        "onclickmax.com", "realsrv.com", "tsyndicate.com", "wpadmngr.com",
        "adcash.com", "admaven.com", "richpush.co", "pushub.net",
        "betteradsystem.com", "highperformanceformat.com", "topcreativeformat.com",
        "profitablegate.com", "effectivegatecpm.com", "pemsrv.com", "magsrv.com",
        "bidgear.com", "galaksion.com", "evadav.com", "twinrdsrv.com",
        "a-ads.com", "coinzilla.com", "dtscout.com", "trafficstars.com",
        "ero-advertising.com", "plugrush.com", "zeroredirect1.com", "adsco.re",
        "adspyglass.com", "onclkds.com", "clkmon.com", "o333o.com",
        "mybestclick.net", "notifpush.com", "pushame.com", "pushwhy.com",
        "alwingulla.com", "glizauvo.net", "whugesto.net", "dolohen.com",
        "aucdn.net", "mndsrv.com", "exosrv.com", "adtng.com", "juicyads.in", "adxadserv.com"
    )

    // Standard ad subresource URL markers (never matched against media files)
    private val standardAdUrlPatterns = listOf(
        "/pagead/", "/popunder", "popunder.js", "/adserver/", "/vast.xml",
        "/vpaid", "googlesyndication", "doubleclick", "banner_ad", "/ad_banner",
        "/popads", "/adsterra", "/exoclick", "/clickadu", "/pu.js", "/pop.js"
    )

    // Extra aggressive tracker, telemetry & click-hijack URL patterns
    private val aggressiveAdUrlPatterns = listOf(
        "/ads.js", "/ad.js", "/prebid", "/analytics.js", "fbevents.js",
        "gtm.js", "/pixel?", "/beacon", "/collect?", "/telemetry", "/click.php",
        "/out.php", "/redirect.php", "/interstitial", "/push-sw",
        "serviceworker-push", "zoneid=", "popunder"
    )

    // Trusted search engines & portals where cross-domain outbound links are intentional user clicks
    private val searchAndPortalRoots: Set<String> = hashSetOf(
        "google.com", "google.co.in", "duckduckgo.com", "bing.com",
        "startpage.com", "yahoo.com", "brave.com", "wikipedia.org",
        "github.com", "reddit.com", "youtube.com", "youtu.be", "imdb.com",
        "telegram.org", "web.telegram.org", "t.me", "telegram.me", "telegram.dog"
    )

    // Lock-free volatile immutable domain sets swapped atomically after background sync (zero IO-thread lock contention)
    @Volatile
    private var blockedSubresourceHosts: Set<String> = strictAdHosts

    // Brave Unbreak allowlist (@@||domain^ hosts that must stay unblocked for site compatibility)
    @Volatile
    private var braveUnbreakHosts: Set<String> = emptySet()

    // Common two-part public suffixes so sites like foo.co.in and ad.co.in are never misclassified as same-site
    private val multiPartSuffixes: Set<String> = hashSetOf(
        "co.in", "org.in", "net.in", "ac.in", "gov.in", "edu.in", "gen.in", "ind.in",
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk",
        "com.au", "net.au", "org.au", "co.nz", "co.jp", "ne.jp", "or.jp",
        "com.br", "com.sg", "com.my", "com.pk", "com.bd", "com.tr", "com.mx", "co.za", "co.id"
    )

    @Volatile
    private var isSynced = false

    // Sync & cache Brave Unbreak allowlist + strictly unconditional pure ad domains (||domain^ ONLY)
    suspend fun syncEasyListLight(context: Context) = withContext(Dispatchers.IO) {
        if (isSynced) return@withContext
        val dir = context.applicationContext.filesDir
        // Clean up any legacy v2/v3 cache files automatically
        runCatching { File(dir, OLD_CACHE_FILE_V2).delete() }
        runCatching { File(dir, OLD_CACHE_FILE_V3).delete() }

        val cacheFile = File(dir, CACHE_FILE)
        val unbreakFile = File(dir, UNBREAK_CACHE_FILE)
        try {
            if (cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified() < CACHE_TTL_MS)) {
                val loadedUnbreak = HashSet<String>()
                if (unbreakFile.exists()) {
                    unbreakFile.bufferedReader().useLines { lines ->
                        lines.forEach { domain ->
                            val clean = domain.trim().lowercase()
                            if (clean.isNotBlank()) loadedUnbreak.add(clean)
                        }
                    }
                }
                val loadedBlocked = HashSet<String>(strictAdHosts)
                cacheFile.bufferedReader().useLines { lines ->
                    lines.forEach { domain ->
                        val clean = domain.trim().lowercase()
                        if (clean.isNotBlank() &&
                            !matchesSet(clean, protectedCoreHosts) &&
                            !matchesSet(clean, loadedUnbreak)
                        ) {
                            loadedBlocked.add(clean)
                        }
                    }
                }
                braveUnbreakHosts = loadedUnbreak
                blockedSubresourceHosts = loadedBlocked
                isSynced = true
                return@withContext
            }

            // 1. Fetch Brave's official Unbreak allowlist FIRST so we never block whitelisted domains
            val parsedUnbreak = LinkedHashSet<String>()
            runCatching {
                val conn = (URL(BRAVE_UNBREAK_LIST_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0 ShreeNexusTV")
                }
                try {
                    if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                        conn.inputStream.bufferedReader().useLines { lines ->
                            for (line in lines) {
                                val trimmed = line.trim()
                                if (trimmed.startsWith("@@||") && trimmed.endsWith("^") && !trimmed.contains("$")) {
                                    val domain = trimmed.substring(4, trimmed.length - 1).lowercase()
                                    if (domain.length in 4..64 && !domain.contains("/") && !domain.contains("*") && domain.contains(".")) {
                                        parsedUnbreak.add(domain)
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
            if (parsedUnbreak.isNotEmpty()) {
                unbreakFile.writeText(parsedUnbreak.joinToString("\n"))
            }

            // 2. Fetch unconditional whole-domain ad rules (||domain^ with NO $ conditional options)
            val parsed = LinkedHashSet<String>(MAX_DOMAINS)
            for (listUrl in remoteFilterLists) {
                if (parsed.size >= MAX_DOMAINS) break
                runCatching {
                    val conn = (URL(listUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 7000
                        setRequestProperty("User-Agent", "Mozilla/5.0 ShreeNexusTV")
                    }
                    try {
                        if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                            conn.inputStream.bufferedReader().useLines { lines ->
                                for (line in lines) {
                                    if (parsed.size >= MAX_DOMAINS) break
                                    val trimmed = line.trim()
                                    if (trimmed.startsWith("||") && trimmed.endsWith("^") && !trimmed.contains("$")) {
                                        val domain = trimmed.substring(2, trimmed.length - 1).lowercase()
                                        if (domain.length in 4..64 &&
                                            !domain.contains("/") &&
                                            !domain.contains("*") &&
                                            domain.contains(".") &&
                                            !matchesSet(domain, protectedCoreHosts) &&
                                            !matchesSet(domain, parsedUnbreak)
                                        ) {
                                            parsed.add(domain)
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            }
            if (parsed.isNotEmpty()) {
                cacheFile.writeText(parsed.joinToString("\n"))
            }
            // Atomic lock-free publication of refreshed filter snapshots
            val mergedBlocked = HashSet<String>(strictAdHosts.size + parsed.size).apply {
                addAll(strictAdHosts)
                addAll(parsed)
            }
            braveUnbreakHosts = parsedUnbreak
            blockedSubresourceHosts = mergedBlocked
            isSynced = true
        } catch (_: Exception) {
            // Silently fall back to built-in strict ad host set when offline
        }
    }

    private fun matchesSet(host: String?, domainSet: Set<String>): Boolean {
        if (host.isNullOrBlank()) return false
        val clean = host.lowercase().removePrefix("www.")
        if (domainSet.contains(clean)) return true
        var idx = clean.indexOf('.')
        while (idx != -1) {
            if (domainSet.contains(clean.substring(idx + 1))) return true
            idx = clean.indexOf('.', idx + 1)
        }
        return false
    }

    // Extract registrable eTLD+1 root while respecting multi-part TLDs like .co.in and .co.uk
    private fun extractSiteRoot(host: String): String {
        val parts = host.split(".").filter { it.isNotBlank() }
        if (parts.size <= 2) return host
        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in multiPartSuffixes) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    // Check if two hosts share the same registrable site (first-party check)
    fun isSameSite(hostA: String?, hostB: String?): Boolean {
        if (hostA.isNullOrBlank() || hostB.isNullOrBlank()) return false
        val a = hostA.lowercase().removePrefix("www.")
        val b = hostB.lowercase().removePrefix("www.")
        if (a == b) return true
        val rootA = extractSiteRoot(a)
        val rootB = extractSiteRoot(b)
        return rootA.isNotBlank() && rootA == rootB
    }

    // Check if host is a protected core web/CDN/search/auth site that must never be blocked
    fun isProtectedCoreHost(host: String?): Boolean = matchesSet(host, protectedCoreHosts)

    // Check if the current page is a search engine / portal where external outbound clicks are expected
    fun isTrustedNavigationOrigin(pageHost: String?): Boolean = matchesSet(pageHost, searchAndPortalRoots)

    // Strict check for known pop-under / ad-redirect networks
    fun isStrictAdHost(host: String?): Boolean {
        if (isProtectedCoreHost(host)) return false
        return matchesSet(host, strictAdHosts)
    }

    // Check if a navigation URL is strictly an ad / popunder redirect (never blocks normal sites or CDNs!)
    fun isSuspiciousRedirectUrl(url: String?, destHost: String?): Boolean {
        if (isProtectedCoreHost(destHost)) return false
        if (isStrictAdHost(destHost)) return true
        val lower = url.orEmpty().lowercase()
        return lower.contains("/popunder") ||
            lower.contains("/click.php") ||
            lower.contains("/out.php") ||
            lower.contains("/redirect.php") ||
            lower.contains("zoneid=") ||
            lower.contains("clickid=") ||
            lower.contains("aff_id=")
    }

    // Check if a third-party sub-resource request should be blocked BEFORE network load
    fun isBlockedSubresource(
        requestHost: String?,
        requestUrl: String?,
        pageHost: String?,
        aggressive: Boolean
    ): Boolean {
        if (requestHost.isNullOrBlank()) return false
        // Never block core web infrastructure/CDNs, Brave Unbreak hosts, or playable media files
        if (isProtectedCoreHost(requestHost) || matchesSet(requestHost, braveUnbreakHosts)) return false
        if (isMediaResourceUrl(requestUrl)) return false

        val sameSite = isSameSite(requestHost, pageHost)
        val lowerUrl = requestUrl.orEmpty().lowercase()

        if (!sameSite && matchesSet(requestHost, blockedSubresourceHosts)) return true
        if (!sameSite && standardAdUrlPatterns.any { lowerUrl.contains(it) }) return true

        if (aggressive) {
            if (!sameSite && aggressiveAdUrlPatterns.any { lowerUrl.contains(it) }) return true
            if (sameSite && (lowerUrl.contains("popunder") || lowerUrl.contains("/vast.xml") || lowerUrl.contains("/pu.js"))) {
                return true
            }
        }
        return false
    }

    // Detect if a URL is a video/stream asset that must NEVER be blocked by ad filters
    fun isMediaResourceUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val path = url.lowercase().substringBefore("?").substringBefore("#")
        return path.endsWith(".m3u8") ||
            path.endsWith(".mpd") ||
            path.endsWith(".mp4") ||
            path.endsWith(".mkv") ||
            path.endsWith(".webm") ||
            path.endsWith(".mov") ||
            path.endsWith(".avi") ||
            path.endsWith(".ts") ||
            path.endsWith(".m4s") ||
            path.endsWith(".vtt") ||
            path.endsWith(".srt") ||
            url.lowercase().contains("videoplayback")
    }

    fun isBlockedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { URL(url).host }.getOrNull()
        return isStrictAdHost(host)
    }

    // Brave adblock-resources style typed noop stubs (prevents "Disable Adblock" crashes on blocked scripts/CSS/pixels!)
    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    private val noopJsBytes = "/* ShreeShield noop */(function(){})();".toByteArray(Charsets.UTF_8)
    private val noopCssBytes = "/* ShreeShield noop */".toByteArray(Charsets.UTF_8)
    // 1x1 transparent GIF (43 bytes)
    private val transparentGifBytes = byteArrayOf(
        0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00, 0x80.toByte(), 0x00, 0x00,
        0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x21, 0xF9.toByte(), 0x04,
        0x01, 0x00, 0x00, 0x00, 0x00, 0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00,
        0x00, 0x02, 0x01, 0x44, 0x00, 0x3B
    )

    fun blockedResponseForUrl(requestUrl: String?): WebResourceResponse {
        val path = requestUrl.orEmpty().lowercase().substringBefore("?").substringBefore("#")
        return when {
            path.endsWith(".js") || path.endsWith(".mjs") ->
                WebResourceResponse("application/javascript", "UTF-8", ByteArrayInputStream(noopJsBytes))
            path.endsWith(".css") ->
                WebResourceResponse("text/css", "UTF-8", ByteArrayInputStream(noopCssBytes))
            path.endsWith(".gif") || path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp") ->
                WebResourceResponse("image/gif", null, ByteArrayInputStream(transparentGifBytes))
            else -> emptyResponse()
        }
    }

    // BRAVE + 1DM PRE-LOAD SHIELD SCRIPTLET (Injected at DOCUMENT_START via WebViewCompat.addDocumentStartJavaScript!)
    // Includes: Per-Site Pause check, Cosmetic CSS, Anti-Adblock Defuser, Light Farbling, Popunder & Click-Hijack Guard.
    fun getDocumentStartShieldJs(
        blockPopups: Boolean,
        savedSelectorsByHost: Map<String, Set<String>>,
        pausedHosts: Set<String> = emptySet()
    ): String {
        val hostRulesJson = JSONObject().apply {
            savedSelectorsByHost.forEach { (host, sels) ->
                if (host.isNotBlank() && sels.isNotEmpty()) {
                    put(host.lowercase(), sels.joinToString(","))
                }
            }
        }.toString()

        val pausedJson = JSONObject().apply {
            pausedHosts.forEach { h ->
                val clean = h.lowercase().removePrefix("www.")
                if (clean.isNotBlank()) put(clean, true)
            }
        }.toString()

        val baseCosmeticSelectors = listOf(
            "[id*='google_ads']", "[class*='adsbygoogle']", "[class*='ad-container']",
            "[id*='banner_ad']", "[class*='ad-banner']", "[id*='ad_overlay']",
            "iframe[src*='doubleclick']", "iframe[src*='googlesyndication']",
            "iframe[src*='exoclick']", "iframe[src*='adsterra']", "iframe[src*='popads']",
            "iframe[src*='hilltopads']", "iframe[src*='clickadu']", "iframe[src*='realsrv']",
            ".ytp-ad-module", ".video-ads", ".popunder-overlay", ".ad-overlay",
            ".adsbox", "#popunder", "[data-ad-slot]", "[data-ad-client]"
        ).joinToString(",")

        return """
        (function() {
            if (window.__shreeShieldStartInstalled) return;
            window.__shreeShieldStartInstalled = true;
            var PAUSED_HOSTS = $pausedJson;
            var curHost = (location.hostname || '').toLowerCase().replace(/^www\./, '');
            if (curHost && (PAUSED_HOSTS[curHost] || curHost === 'web.telegram.org' || curHost.endsWith('.telegram.org'))) return;

            var BLOCK_POPUPS = $blockPopups;
            var HOST_RULES = $hostRulesJson;
            var BASE_CSS = ${JSONObject.quote("$baseCosmeticSelectors { display: none !important; visibility: hidden !important; pointer-events: none !important; }")};

            function injectStyle(id, cssText) {
                if (!cssText) return;
                var root = document.head || document.documentElement;
                if (!root) return;
                var el = document.getElementById(id);
                if (!el) {
                    el = document.createElement('style');
                    el.id = id;
                    root.appendChild(el);
                }
                el.textContent = cssText;
            }

            function applyEarlyCosmetics() {
                injectStyle('shree-easylist-css', BASE_CSS);
                var h = (location.hostname || '').toLowerCase();
                var customSel = HOST_RULES[h] || HOST_RULES[h.replace(/^www\./, '')] || '';
                if (customSel) {
                    injectStyle('shree-custom-block-css', customSel + ' { display: none !important; visibility: hidden !important; pointer-events: none !important; }');
                }
            }

            applyEarlyCosmetics();
            document.addEventListener('DOMContentLoaded', applyEarlyCosmetics, true);

            // 1. Kill popunder window.open & synthetic off-screen <a target="_blank">.click() traps BEFORE page scripts load
            if (BLOCK_POPUPS) {
                try {
                    var origOpen = window.open;
                    window.open = function(url, name, specs) {
                        try {
                            var u = String(url || '');
                            if (!u || u === 'about:blank') return null;
                            var parsed = new URL(u, location.href);
                            var curRoot = location.hostname.split('.').slice(-2).join('.');
                            var dstRoot = parsed.hostname.split('.').slice(-2).join('.');
                            if (curRoot && dstRoot && curRoot !== dstRoot) {
                                if (window.ShreeBridge && window.ShreeBridge.onRedirectBlocked) {
                                    window.ShreeBridge.onRedirectBlocked(parsed.href, parsed.hostname);
                                }
                                return null;
                            }
                            return origOpen ? origOpen.apply(window, arguments) : null;
                        } catch (e) {
                            return null;
                        }
                    };
                } catch (e) {}

                try {
                    var origAnchorClick = HTMLAnchorElement.prototype.click;
                    HTMLAnchorElement.prototype.click = function() {
                        try {
                            var href = this.href || '';
                            if (href && this.target === '_blank') {
                                var parsed = new URL(href, location.href);
                                var curRoot = location.hostname.split('.').slice(-2).join('.');
                                var dstRoot = parsed.hostname.split('.').slice(-2).join('.');
                                var rect = this.getBoundingClientRect();
                                var isHiddenOrOffscreen = !this.isConnected || (rect.width <= 2 && rect.height <= 2);
                                if (curRoot && dstRoot && curRoot !== dstRoot && isHiddenOrOffscreen) {
                                    if (window.ShreeBridge && window.ShreeBridge.onRedirectBlocked) {
                                        window.ShreeBridge.onRedirectBlocked(parsed.href, parsed.hostname);
                                    }
                                    return;
                                }
                            }
                        } catch (e) {}
                        return origAnchorClick.apply(this, arguments);
                    };
                } catch (e) {}
            }

            // 2. Lightweight Click-Hijack Overlay Guard + Brave Anti-Adblock Defuser + Light Farbling
            var isCorePortal = /(^|\.)(google\.|youtube\.com|duckduckgo\.com|bing\.com|wikipedia\.org|github\.com|reddit\.com|vimeo\.com|twitch\.tv|imdb\.com)$/.test(curHost);

            // Brave adblock-resources style Anti-Adblock Defuser on streaming/media sites
            if (!isCorePortal) {
                try {
                    Object.defineProperty(window, 'canRunAds', { get: function() { return true; }, set: function() {}, configurable: true });
                    Object.defineProperty(window, 'isAdBlockActive', { get: function() { return false; }, set: function() {}, configurable: true });
                    Object.defineProperty(window, 'adblock', { get: function() { return false; }, set: function() {}, configurable: true });
                    Object.defineProperty(window, 'google_ad_status', { get: function() { return 1; }, set: function() {}, configurable: true });
                    if (!window.adsbygoogle) {
                        window.adsbygoogle = { loaded: true, push: function() {} };
                    }
                } catch (e) {}
            }

            // Brave Light Farbling (session-scoped subtle canvas fingerprint noise, zero visual/video impact)
            try {
                var farbSeed = (Math.floor(Math.random() * 3) - 1);
                var origToDataURL = HTMLCanvasElement.prototype.toDataURL;
                if (origToDataURL && farbSeed !== 0) {
                    HTMLCanvasElement.prototype.toDataURL = function() {
                        try {
                            if (this.width > 0 && this.width <= 400 && this.height > 0 && this.height <= 200) {
                                var ctx = this.getContext && this.getContext('2d');
                                if (ctx) {
                                    var img = ctx.getImageData(0, 0, 1, 1);
                                    img.data[0] = (img.data[0] + farbSeed + 256) % 256;
                                    ctx.putImageData(img, 0, 0);
                                }
                            }
                        } catch (e) {}
                        return origToDataURL.apply(this, arguments);
                    };
                }
            } catch (e) {}

            function isInvisibleClickTrap(el) {
                if (isCorePortal || !el || el.nodeType !== 1) return false;
                var id = el.id || '';
                if (id.indexOf('shree-picker') === 0) return false;
                var tag = el.tagName;
                if (tag === 'VIDEO' || tag === 'AUDIO' || tag === 'HTML' || tag === 'BODY' || tag === 'HEAD' || tag === 'SCRIPT' || tag === 'STYLE' || tag === 'INPUT' || tag === 'BUTTON') return false;
                try {
                    var cs = getComputedStyle(el);
                    if (cs.display === 'none' || cs.pointerEvents === 'none') return false;
                    var pos = cs.position;
                    if (pos !== 'fixed' && pos !== 'absolute') return false;
                    var z = parseInt(cs.zIndex, 10);
                    if (isNaN(z) || z < 9999) return false;
                    var rect = el.getBoundingClientRect();
                    var vw = window.innerWidth || 1;
                    var vh = window.innerHeight || 1;
                    if (rect.width < vw * 0.55 || rect.height < vh * 0.40) return false;
                    if (el.querySelector && el.querySelector('video, iframe, input, form, button, nav')) return false;
                    var opacity = parseFloat(cs.opacity || '1');
                    var bg = cs.backgroundColor || '';
                    var isTransparentBg = (bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)' || opacity <= 0.08);
                    var textLen = (el.innerText || '').trim().length;
                    var hasExternalHref = (tag === 'A' && el.href && el.hostname && el.hostname !== location.hostname);
                    return isTransparentBg && (textLen === 0 || hasExternalHref);
                } catch (e) {}
                return false;
            }

            if (!isCorePortal) {
                document.addEventListener('click', function(e) {
                    if (window.__shreePickerActive) return;
                    try {
                        var target = e.target;
                        if (isInvisibleClickTrap(target)) {
                            e.preventDefault();
                            e.stopImmediatePropagation();
                            target.style.setProperty('pointer-events', 'none', 'important');
                            target.style.setProperty('display', 'none', 'important');
                            if (window.ShreeBridge && window.ShreeBridge.onOverlayKilled) {
                                window.ShreeBridge.onOverlayKilled();
                            }
                        }
                    } catch (err) {}
                }, true);
            }
        })();
        """.trimIndent()
    }

    // Apply live custom cosmetic CSS immediately when user blocks an element
    fun getApplyCustomSelectorsJs(savedSelectors: Set<String>): String {
        val joined = savedSelectors.joinToString(",")
        return """
        (function() {
            var root = document.head || document.documentElement;
            if (!root) return;
            var cs = document.getElementById('shree-custom-block-css');
            if (!cs) {
                cs = document.createElement('style');
                cs.id = 'shree-custom-block-css';
                root.appendChild(cs);
            }
            cs.textContent = ${JSONObject.quote(if (joined.isBlank()) "" else "$joined { display: none !important; visibility: hidden !important; pointer-events: none !important; }")};
        })();
        """.trimIndent()
    }

    // BRAVE / uBLOCK-GRADE INTERACTIVE ELEMENT PICKER PRO
    fun getInteractiveElementPickerJs(active: Boolean): String {
        if (!active) {
            return "if (window.__shreePickerStop) window.__shreePickerStop();"
        }
        return """
        (function() {
            if (window.__shreePickerStop) window.__shreePickerStop();
            window.__shreePickerActive = true;

            var shield = document.createElement('div');
            shield.id = 'shree-picker-shield';
            shield.style.cssText = 'position:fixed;inset:0;z-index:2147483645;background:rgba(4,12,18,0.10);cursor:crosshair;touch-action:none;';

            var highlight = document.createElement('div');
            highlight.id = 'shree-picker-box';
            highlight.style.cssText = 'position:fixed;z-index:2147483646;pointer-events:none;border:2.5px solid #2EE58D;background:rgba(46,229,141,0.18);box-shadow:0 0 0 1px rgba(0,0,0,0.6),0 0 18px rgba(46,229,141,0.55);border-radius:6px;display:none;transition:all 80ms ease-out;';

            var root = document.documentElement || document.body;
            root.appendChild(shield);
            root.appendChild(highlight);

            var currentEl = null;
            var historyStack = [];

            function buildSmartSelector(el) {
                if (!el || el === document.body || el === document.documentElement) return '';
                if (el.id && !/^\d/.test(el.id) && el.id.length <= 48) {
                    return '#' + CSS.escape(el.id);
                }
                var tag = el.tagName.toLowerCase();
                if (typeof el.className === 'string' && el.className.trim()) {
                    var classes = el.className.trim().split(/\s+/).filter(function(c) {
                        return c.length >= 2 && c.length <= 36 && !/^\d/.test(c);
                    }).slice(0, 2);
                    if (classes.length > 0) {
                        return tag + '.' + classes.map(function(c) { return CSS.escape(c); }).join('.');
                    }
                }
                if (el.getAttribute && el.getAttribute('src')) {
                    var src = el.getAttribute('src');
                    try {
                        var u = new URL(src, location.href);
                        if (u.hostname && u.hostname !== location.hostname) {
                            return tag + '[src*="' + u.hostname.replace(/"/g, '') + '"]';
                        }
                    } catch (e) {}
                }
                if (el.parentElement && el.parentElement !== document.body) {
                    var p = el.parentElement;
                    var pTag = p.tagName.toLowerCase();
                    var pId = p.id ? ('#' + CSS.escape(p.id)) : pTag;
                    var siblings = Array.prototype.slice.call(p.children);
                    var idx = siblings.indexOf(el) + 1;
                    return pId + ' > ' + tag + ':nth-child(' + idx + ')';
                }
                return tag;
            }

            function updateHighlightAndReport(el) {
                currentEl = el;
                if (!el) {
                    highlight.style.display = 'none';
                    return;
                }
                var r = el.getBoundingClientRect();
                highlight.style.display = 'block';
                highlight.style.left = Math.max(0, r.left) + 'px';
                highlight.style.top = Math.max(0, r.top) + 'px';
                highlight.style.width = Math.max(12, r.width) + 'px';
                highlight.style.height = Math.max(12, r.height) + 'px';

                var sel = buildSmartSelector(el);
                var count = 1;
                try { if (sel) count = document.querySelectorAll(sel).length; } catch (e) {}
                var canExpand = !!(el.parentElement && el.parentElement !== document.body && el.parentElement !== document.documentElement);
                var canShrink = historyStack.length > 0;
                var tagLabel = el.tagName.toLowerCase() + ' (' + Math.round(r.width) + 'x' + Math.round(r.height) + ')';
                if (window.ShreeBridge && window.ShreeBridge.onPickerSelection) {
                    window.ShreeBridge.onPickerSelection(sel, tagLabel, count, canExpand, canShrink);
                }
            }

            function pickAtPoint(x, y) {
                shield.style.pointerEvents = 'none';
                var list = document.elementsFromPoint ? document.elementsFromPoint(x, y) : [document.elementFromPoint(x, y)];
                shield.style.pointerEvents = 'auto';
                for (var i = 0; i < list.length; i++) {
                    var candidate = list[i];
                    if (!candidate) continue;
                    var cid = candidate.id || '';
                    if (cid === 'shree-picker-shield' || cid === 'shree-picker-box') continue;
                    if (candidate === document.documentElement || candidate === document.body) continue;
                    historyStack = [];
                    updateHighlightAndReport(candidate);
                    return;
                }
            }

            function handleShieldTouch(e) {
                e.preventDefault();
                e.stopImmediatePropagation();
                var pt = (e.changedTouches && e.changedTouches[0]) || (e.touches && e.touches[0]) || e;
                if (pt && typeof pt.clientX === 'number') {
                    pickAtPoint(pt.clientX, pt.clientY);
                }
            }

            shield.addEventListener('touchstart', function(e) { e.preventDefault(); e.stopImmediatePropagation(); }, true);
            shield.addEventListener('touchend', handleShieldTouch, true);
            shield.addEventListener('mousedown', function(e) { e.preventDefault(); e.stopImmediatePropagation(); }, true);
            shield.addEventListener('click', handleShieldTouch, true);

            window.__shreePickerExpand = function() {
                if (currentEl && currentEl.parentElement && currentEl.parentElement !== document.body && currentEl.parentElement !== document.documentElement) {
                    historyStack.push(currentEl);
                    updateHighlightAndReport(currentEl.parentElement);
                }
            };

            window.__shreePickerShrink = function() {
                if (historyStack.length > 0) {
                    var prev = historyStack.pop();
                    updateHighlightAndReport(prev);
                }
            };

            window.__shreePickerBlockSelected = function() {
                if (!currentEl) return;
                var sel = buildSmartSelector(currentEl);
                try {
                    if (sel) {
                        var matches = document.querySelectorAll(sel);
                        matches.forEach(function(m) {
                            m.style.setProperty('display', 'none', 'important');
                            m.style.setProperty('pointer-events', 'none', 'important');
                        });
                    } else {
                        currentEl.style.setProperty('display', 'none', 'important');
                    }
                } catch (e) {
                    currentEl.style.setProperty('display', 'none', 'important');
                }
                if (sel && window.ShreeBridge && window.ShreeBridge.onElementBlocked) {
                    window.ShreeBridge.onElementBlocked(location.hostname, sel);
                }
                currentEl = null;
                historyStack = [];
                highlight.style.display = 'none';
            };

            window.__shreePickerStop = function() {
                window.__shreePickerActive = false;
                currentEl = null;
                historyStack = [];
                var s = document.getElementById('shree-picker-shield');
                if (s && s.parentNode) s.parentNode.removeChild(s);
                var b = document.getElementById('shree-picker-box');
                if (b && b.parentNode) b.parentNode.removeChild(b);
            };
        })();
        """.trimIndent()
    }
}
