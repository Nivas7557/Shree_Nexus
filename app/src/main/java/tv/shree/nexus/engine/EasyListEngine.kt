package tv.shree.nexus.engine

import android.webkit.WebResourceResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.URL
import java.util.Collections

object EasyListEngine {
    // Thread-safe, low-memory HashSet for O(1) instant lookup
    private val blockedHosts: MutableSet<String> = Collections.synchronizedSet(
        hashSetOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "adnxs.com", "adsafeprotected.com", "advertising.com", "taboola.com",
            "outbrain.com", "criteo.com", "pubmatic.com", "rubiconproject.com",
            "openx.net", "scorecardresearch.com", "zedo.com", "popads.net",
            "propellerads.com", "adsterra.com", "exoclick.com", "juicyads.com",
            "trafficjunky.net", "mgid.com", "revcontent.com", "smartadserver.com",
            "https://unity3d.com", "applovin.com", "vungle.com", "inmobi.com",
            "chartboost.com", "moatads.com", "amazon-adsystem.com", "https://facebook.com",
            "adcolony.com", "mediavine.com", "adthrive.com", "yieldmo.com"
        )
    )

    private val emptyResponse = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
    private var isEasyListSynced = false

    // Streams EasyList network domains directly without bloating disk/RAM
    suspend fun syncEasyListLight() = withContext(Dispatchers.IO) {
        if (isEasyListSynced) return@withContext
        try {
            val url = URL("https://easylist.to")
            url.openStream().bufferedReader().useLines { lines ->
                var count = 0
                for (line in lines) {
                    if (count >= 15000) break // Cap at 15k top rules to guarantee zero RAM lag on TV
                    if (line.startsWith("||") && line.endsWith("^")) {
                        val domain = line.substring(2, line.length - 1).lowercase()
                        if (!domain.contains("/") && !domain.contains("*")) {
                            blockedHosts.add(domain)
                            count++
                        }
                    }
                }
            }
            isEasyListSynced = true
        } catch (_: Exception) {
            // Fails silently and continues using built-in high-priority list
        }
    }

    fun isBlocked(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val clean = host.lowercase()
        if (blockedHosts.contains(clean)) return true
        var idx = clean.indexOf('.')
        while (idx != -1) {
            if (blockedHosts.contains(clean.substring(idx + 1))) return true
            idx = clean.indexOf('.', idx + 1)
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse = emptyResponse

    fun getBlockerScript(interactiveElementMode: Boolean): String {
        val cosmeticCss = """
            (function() {
                if (!document.getElementById('shree-easylist-css')) {
                    var s = document.createElement('style');
                    s.id = 'shree-easylist-css';
                    s.textContent = '[id*="google_ads"],[class*="adsbygoogle"],[class*="ad-container"],[id*="banner_ad"],iframe[src*="doubleclick"],iframe[src*="ads"],.ytp-ad-module,.video-ads{display:none!important}';
                    document.head.appendChild(s);
                }
            })();
        """.trimIndent()

        if (!interactiveElementMode) return cosmeticCss

        return cosmeticCss + """
            (function() {
                if (window.__shreePicker) return;
                window.__shreePicker = true;
                document.addEventListener('mouseover', function(e) {
                    if (window.__shreePicker) e.target.style.outline = '2px solid #00E5FF';
                }, true);
                document.addEventListener('mouseout', function(e) {
                    e.target.style.outline = '';
                }, true);
                document.addEventListener('click', function(e) {
                    if (!window.__shreePicker) return;
                    e.preventDefault(); e.stopPropagation();
                    e.target.style.setProperty('display', 'none', 'important');
                }, true);
            })();
        """.trimIndent()
    }
}
