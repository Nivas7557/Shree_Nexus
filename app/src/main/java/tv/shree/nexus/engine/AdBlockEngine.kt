package tv.shree.nexus.engine

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

object AdBlockEngine {
    // High-speed HashSet for O(1) memory lookup (Zero RAM lag)
    private val blockedDomains = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adnxs.com", "adsafeprotected.com", "advertising.com", "taboola.com",
        "outbrain.com", "criteo.com", "pubmatic.com", "rubiconproject.com",
        "openx.net", "scorecardresearch.com", "zedo.com", "popads.net",
        "propellerads.com", "adsterra.com", "exoclick.com", "juicyads.com",
        "trafficjunky.net", "mgid.com", "revcontent.com", "smartadserver.com",
        "https://unity3d.com", "applovin.com", "vungle.com", "inmobi.com",
        "chartboost.com", "moatads.com", "amazon-adsystem.com", "https://facebook.com"
    )

    private val emptyResponse = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    fun isAdHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val cleanHost = host.lowercase()
        if (blockedDomains.contains(cleanHost)) return true
        
        var dotIndex = cleanHost.indexOf('.')
        while (dotIndex != -1) {
            val subDomain = cleanHost.substring(dotIndex + 1)
            if (blockedDomains.contains(subDomain)) return true
            dotIndex = cleanHost.indexOf('.', dotIndex + 1)
        }
        return false
    }

    fun getEmptyResponse(): WebResourceResponse = emptyResponse

    // Brave-style Cosmetic & Interactive Element Blocker JS
    fun getCosmeticAndElementBlockerJs(interactiveMode: Boolean): String {
        val baseCssHide = """
            (function() {
                var style = document.getElementById('shree-adblock-style');
                if (!style) {
                    style = document.createElement('style');
                    style.id = 'shree-adblock-style';
                    style.innerHTML = '[id*="google_ads"], [class*="ad-banner"], [class*="adsbygoogle"], iframe[src*="ads"], .popup-overlay { display: none !important; }';
                    document.head.appendChild(style);
                }
            })();
        """.trimIndent()

        if (!interactiveMode) return baseCssHide

        return baseCssHide + """
            (function() {
                if (window.shreeElementPickerActive) return;
                window.shreeElementPickerActive = true;
                document.addEventListener('mouseover', function(e) {
                    if (!window.shreeElementPickerActive) return;
                    e.target.style.outline = '2px solid #00E5FF';
                }, true);
                document.addEventListener('mouseout', function(e) {
                    e.target.style.outline = '';
                }, true);
                document.addEventListener('click', function(e) {
                    if (!window.shreeElementPickerActive) return;
                    e.preventDefault();
                    e.stopPropagation();
                    e.target.style.setProperty('display', 'none', 'important');
                }, true);
            })();
        """.trimIndent()
    }
}
