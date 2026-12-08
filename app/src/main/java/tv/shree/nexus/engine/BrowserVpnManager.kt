package tv.shree.nexus.engine

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.shree.nexus.model.BrowserVpnMode
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

// ShreeVPN Engine: manages real per-browser WebView ProxyController VPN/Proxy routing,
// Cloudflare DNS-over-HTTPS (DoH) resolution, WebRTC local-IP leak protection, and Android system VPN detection.
object BrowserVpnManager {

    private val mainThreadExecutor = Executor { runnable -> runnable.run() }

    // In-memory DNS-over-HTTPS cache (host -> Pair(resolvedIp, expiresAtMs))
    private val dohCache = ConcurrentHashMap<String, Pair<String, Long>>()

    // JavaScript snippet injected into ShreeSurf tabs when VPN privacy mode is ON to block WebRTC local IP leaks
    const val WEB_RTC_LEAK_GUARD_JS: String = """
        (function() {
            try {
                if (window.__shreeVpnWebRtcGuard) return;
                window.__shreeVpnWebRtcGuard = true;
                var block = function() {
                    throw new Error('Blocked by ShreeVPN WebRTC Leak Guard');
                };
                if ('RTCPeerConnection' in window) window.RTCPeerConnection = block;
                if ('webkitRTCPeerConnection' in window) window.webkitRTCPeerConnection = block;
                if ('mozRTCPeerConnection' in window) window.mozRTCPeerConnection = block;
                Object.defineProperty(navigator, 'doNotTrack', { get: function() { return '1'; }, configurable: true });
                Object.defineProperty(navigator, 'globalPrivacyControl', { get: function() { return true; }, configurable: true });
            } catch (e) {}
        })();
    """

    // Check whether Android currently has an active system-level VPN tunnel (e.g. WireGuard, OpenVPN, WARP, Orbot VPN)
    fun isSystemVpnActive(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val activeNet = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNet) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(false)
    }

    // Check whether Android WebView on this device supports real per-app ProxyController overrides
    fun isProxyOverrideSupported(): Boolean {
        return runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        }.getOrDefault(false)
    }

    // Apply or clear real WebView-scoped Proxy/VPN Gateway routing (affects only ShreeSurf WebView, never other apps)
    fun syncWebViewProxy(
        enabled: Boolean,
        mode: BrowserVpnMode,
        proxyHost: String,
        proxyPort: Int,
        onStatus: (String) -> Unit = {}
    ) {
        if (!isProxyOverrideSupported()) {
            onStatus("WebView Proxy Override not supported on this ROM")
            return
        }

        val controller = ProxyController.getInstance()
        if (enabled && mode == BrowserVpnMode.CUSTOM_PROXY && proxyHost.isNotBlank() && proxyPort in 1..65535) {
            val cleanHost = proxyHost.trim()
            val rule = if (cleanHost.contains("://")) {
                if (cleanHost.substringAfter("://").contains(":")) cleanHost else "$cleanHost:$proxyPort"
            } else {
                "$cleanHost:$proxyPort"
            }
            runCatching {
                val config = ProxyConfig.Builder()
                    .addProxyRule(rule)
                    .addBypassRule("localhost")
                    .addBypassRule("127.0.0.1")
                    .build()
                controller.setProxyOverride(config, mainThreadExecutor) {
                    onStatus("Tunnel active via $rule")
                }
            }.onFailure { err ->
                onStatus("Proxy error: ${err.message ?: "invalid host"}")
            }
        } else {
            runCatching {
                controller.clearProxyOverride(mainThreadExecutor) {
                    onStatus(
                        when {
                            !enabled -> "ShreeVPN Off"
                            mode == BrowserVpnMode.SMART_DOH -> "Smart DoH Shield active"
                            else -> "Monitoring Device System VPN"
                        }
                    )
                }
            }
        }
    }

    // Resolve a hostname via Cloudflare 1.1.1.1 DNS-over-HTTPS (JSON DoH) to bypass ISP DNS blocks & check reachability
    suspend fun resolveHostViaDoH(host: String): String? = withContext(Dispatchers.IO) {
        val cleanHost = host.trim().lowercase()
        if (cleanHost.isBlank() || cleanHost == "localhost") return@withContext null

        val now = System.currentTimeMillis()
        dohCache[cleanHost]?.let { (cachedIp, exp) ->
            if (now < exp) return@withContext cachedIp
        }

        runCatching {
            val encoded = URLEncoder.encode(cleanHost, "UTF-8")
            val conn = (URL("https://cloudflare-dns.com/dns-query?name=$encoded&type=A").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4500
                readTimeout = 4500
                setRequestProperty("Accept", "application/dns-json")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val answers = JSONObject(body).optJSONArray("Answer") ?: return@runCatching null
                for (i in 0 until answers.length()) {
                    val item = answers.getJSONObject(i)
                    if (item.optInt("type") == 1) {
                        val ip = item.optString("data").trim()
                        if (ip.isNotBlank()) {
                            val ttlMs = (item.optLong("TTL", 300L).coerceIn(60L, 600L)) * 1000L
                            dohCache[cleanHost] = ip to (now + ttlMs)
                            return@runCatching ip
                        }
                    }
                }
                null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    // Open Android's native VPN Settings screen cleanly (1-tap launch for Device System VPN mode)
    fun openSystemVpnSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_VPN_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                val fallback = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }
        }
    }

    // Build extra privacy HTTP headers sent on WebView loadUrl when ShreeVPN is active
    fun privacyRequestHeaders(enabled: Boolean): Map<String, String> {
        if (!enabled) return emptyMap()
        return mapOf(
            "DNT" to "1",
            "Sec-GPC" to "1"
        )
    }
}
