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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.VpnExitInfo
import tv.shree.nexus.model.VpnServerNode
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

// ShreeVPN Pro Engine:
// - Live multi-country relay discovery (GeoNode + ProxyScrape public verified pools)
// - Real concurrent TCP socket ping + HTTP CONNECT tunnel reachability testing (zero fake pings)
// - Auto (Fastest) country routing + one-tap Auto-Failover via AndroidX WebView ProxyController
// - Real Exit IP & country verification + Cloudflare DoH + WebRTC local-IP leak shield
object BrowserVpnManager {

    data class CountrySpec(
        val code: String,
        val name: String,
        val flag: String
    )

    val supportedCountries: List<CountrySpec> = listOf(
        CountrySpec("SG", "Singapore", "\uD83C\uDDF8\uD83C\uDDEC"),
        CountrySpec("JP", "Japan", "\uD83C\uDDEF\uD83C\uDDF5"),
        CountrySpec("NL", "Netherlands", "\uD83C\uDDF3\uD83C\uDDF1"),
        CountrySpec("DE", "Germany", "\uD83C\uDDE9\uD83C\uDDEA"),
        CountrySpec("GB", "United Kingdom", "\uD83C\uDDEC\uD83C\uDDE7"),
        CountrySpec("US", "United States", "\uD83C\uDDFA\uD83C\uDDF8"),
        CountrySpec("CA", "Canada", "\uD83C\uDDE8\uD83C\uDDE6"),
        CountrySpec("IN", "India", "\uD83C\uDDEE\uD83C\uDDF3")
    )

    private val countryLookup: Map<String, CountrySpec> = supportedCountries.associateBy { it.code }
    private val mainThreadExecutor = Executor { runnable -> runnable.run() }
    private val dohCache = ConcurrentHashMap<String, Pair<String, Long>>()

    // Cached verified country server pool & active node for instant reconnect and auto-failover
    @Volatile
    var cachedNodes: List<VpnServerNode> = emptyList()
        private set

    @Volatile
    var activeRelayNode: VpnServerNode? = null
        private set

    private val failedNodeIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // JavaScript snippet injected at DOCUMENT_START into ShreeSurf tabs when VPN privacy mode is ON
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

    // Check whether Android currently has an active system-level VPN tunnel (WireGuard, OpenVPN, WARP, Orbot VPN)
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

    // Discover live HTTPS/HTTP/SOCKS5 relays across supported countries and run real concurrent TCP + tunnel pings
    suspend fun discoverAndPingCountryNodes(): List<VpnServerNode> = withContext(Dispatchers.IO) {
        failedNodeIds.clear()
        val rawCandidates = mutableListOf<VpnServerNode>()

        // 1. Primary live relay source: GeoNode verified fast proxies sorted by speed/uptime
        runCatching {
            val url = "https://proxylist.geonode.com/api/proxy-list?limit=80&page=1&sort_by=lastChecked&sort_type=desc&protocols=http%2Chttps%2Csocks5"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                setRequestProperty("User-Agent", "Mozilla/5.0 ShreeNexusTV")
            }
            try {
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val data = JSONObject(body).optJSONArray("data")
                    if (data != null) {
                        for (i in 0 until data.length()) {
                            val item = data.getJSONObject(i)
                            val cc = item.optString("country").uppercase()
                            val spec = countryLookup[cc] ?: continue
                            val ip = item.optString("ip").trim()
                            val port = item.optString("port").toIntOrNull() ?: continue
                            val protos = item.optJSONArray("protocols")
                            val proto = if (protos != null && protos.length() > 0) {
                                protos.optString(0, "http").uppercase()
                            } else "HTTP"
                            if (ip.isNotBlank() && port in 1..65535) {
                                rawCandidates.add(
                                    VpnServerNode(
                                        id = "$cc-$ip:$port",
                                        countryCode = cc,
                                        countryName = spec.name,
                                        flag = spec.flag,
                                        host = ip,
                                        port = port,
                                        protocol = if (proto == "SOCKS5") "SOCKS5" else "HTTP"
                                    )
                                )
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }

        // 2. Secondary per-country live relay source: ProxyScrape (fills any country missing from GeoNode)
        coroutineScope {
            supportedCountries.map { spec ->
                async(Dispatchers.IO) {
                    val existingForCountry = synchronized(rawCandidates) {
                        rawCandidates.count { it.countryCode == spec.code }
                    }
                    if (existingForCountry >= 3) return@async
                    runCatching {
                        val apiUrl = "https://api.proxyscrape.com/v2/?request=displayproxies&protocol=http&timeout=3500&country=${spec.code}&ssl=yes&anonymity=all"
                        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 4000
                            readTimeout = 4500
                            setRequestProperty("User-Agent", "Mozilla/5.0 ShreeNexusTV")
                        }
                        try {
                            if (conn.responseCode == 200) {
                                conn.inputStream.bufferedReader().useLines { lines ->
                                    var added = 0
                                    for (line in lines) {
                                        if (added >= 4) break
                                        val parts = line.trim().split(":")
                                        if (parts.size == 2) {
                                            val host = parts[0].trim()
                                            val port = parts[1].trim().toIntOrNull() ?: continue
                                            if (host.isNotBlank() && port in 1..65535) {
                                                synchronized(rawCandidates) {
                                                    rawCandidates.add(
                                                        VpnServerNode(
                                                            id = "${spec.code}-$host:$port",
                                                            countryCode = spec.code,
                                                            countryName = spec.name,
                                                            flag = spec.flag,
                                                            host = host,
                                                            port = port,
                                                            protocol = "HTTP"
                                                        )
                                                    )
                                                }
                                                added++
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
            }.awaitAll()
        }

        // Pick up to 4 unique candidates per country and run REAL concurrent TCP + proxy reachability pings
        val boundedCandidates = rawCandidates
            .distinctBy { "${it.host}:${it.port}" }
            .groupBy { it.countryCode }
            .values
            .flatMap { it.take(4) }

        val measured = coroutineScope {
            boundedCandidates.map { node ->
                async(Dispatchers.IO) {
                    val ping = measureRealNodePingMs(node)
                    if (ping > 0) node.copy(pingMs = ping, reachable = true)
                    else node.copy(pingMs = -1, reachable = false)
                }
            }.awaitAll()
        }

        val reachableSorted = measured
            .filter { it.reachable }
            .sortedBy { it.pingMs }

        cachedNodes = reachableSorted
        reachableSorted
    }

    // Measure real TCP socket connect latency + quick HTTP proxy handshake check (returns -1 if unreachable)
    private fun measureRealNodePingMs(node: VpnServerNode): Int {
        val start = System.currentTimeMillis()
        return runCatching {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(node.host, node.port), 2200)
                sock.soTimeout = 2000
                val tcpMs = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                if (node.protocol == "SOCKS5") {
                    // Send real SOCKS5 greeting (version 5, 1 auth method: no-auth) and verify 0x05 reply
                    sock.getOutputStream().write(byteArrayOf(0x05, 0x01, 0x00))
                    sock.getOutputStream().flush()
                    val reply = ByteArray(2)
                    val read = sock.getInputStream().read(reply)
                    if (read == 2 && reply[0] == 0x05.toByte()) {
                        (System.currentTimeMillis() - start).toInt().coerceAtLeast(tcpMs)
                    } else -1
                } else {
                    // Verify HTTP proxy responds cleanly to a lightweight CONNECT probe to 1.1.1.1:443
                    val probe = "CONNECT 1.1.1.1:443 HTTP/1.1\r\nHost: 1.1.1.1:443\r\n\r\n"
                    sock.getOutputStream().write(probe.toByteArray())
                    sock.getOutputStream().flush()
                    val buf = ByteArray(64)
                    val read = sock.getInputStream().read(buf)
                    val statusLine = if (read > 0) String(buf, 0, read) else ""
                    if (statusLine.startsWith("HTTP/1.1 200") || statusLine.startsWith("HTTP/1.0 200")) {
                        (System.currentTimeMillis() - start).toInt().coerceAtLeast(tcpMs)
                    } else -1
                }
            }
        }.getOrDefault(-1)
    }

    // Pick best available verified node for either "AUTO" (globally fastest) or a specific country code
    fun selectBestNodeForCountry(countryCode: String, nodes: List<VpnServerNode> = cachedNodes): VpnServerNode? {
        val pool = nodes.filter { it.reachable && it.id !in failedNodeIds }
        if (pool.isEmpty()) return null
        return if (countryCode.equals("AUTO", ignoreCase = true)) {
            pool.minByOrNull { it.pingMs }
        } else {
            pool.filter { it.countryCode.equals(countryCode, ignoreCase = true) }
                .minByOrNull { it.pingMs }
                ?: pool.minByOrNull { it.pingMs }
        }
    }

    // Mark current relay as failed and switch to the next fastest verified node
    fun failoverNextNode(countryCode: String): VpnServerNode? {
        activeRelayNode?.let { failedNodeIds.add(it.id) }
        return selectBestNodeForCountry(countryCode)
    }

    // Best single node summary per supported country for UI list rendering
    fun bestNodePerCountry(nodes: List<VpnServerNode>): Map<String, VpnServerNode> {
        return nodes
            .filter { it.reachable }
            .groupBy { it.countryCode }
            .mapValues { (_, list) -> list.minBy { it.pingMs } }
    }

    // Apply or clear real WebView-scoped Proxy/VPN Gateway routing (affects only ShreeSurf WebView, never other apps)
    fun syncWebViewProxy(
        enabled: Boolean,
        mode: BrowserVpnMode,
        countryCode: String = "AUTO",
        proxyHost: String = "",
        proxyPort: Int = 8118,
        explicitNode: VpnServerNode? = null,
        onStatus: (String) -> Unit = {}
    ) {
        if (!isProxyOverrideSupported()) {
            onStatus("WebView Proxy Override unsupported on this ROM")
            return
        }

        val controller = ProxyController.getInstance()
        if (!enabled) {
            activeRelayNode = null
            runCatching {
                controller.clearProxyOverride(mainThreadExecutor) {
                    onStatus("ShreeVPN Off")
                }
            }
            return
        }

        when (mode) {
            BrowserVpnMode.AUTO_COUNTRY -> {
                val chosen = explicitNode ?: selectBestNodeForCountry(countryCode)
                if (chosen != null) {
                    activeRelayNode = chosen
                    runCatching {
                        val config = ProxyConfig.Builder()
                            .addProxyRule(chosen.proxyRule)
                            .addBypassRule("localhost")
                            .addBypassRule("127.0.0.1")
                            .build()
                        controller.setProxyOverride(config, mainThreadExecutor) {
                            val tag = if (countryCode.equals("AUTO", ignoreCase = true)) "Auto -> " else ""
                            onStatus("$tag${chosen.flag} ${chosen.countryName} (${chosen.pingMs}ms)")
                        }
                    }.onFailure { err ->
                        onStatus("Relay error: ${err.message ?: "failed"}")
                    }
                } else {
                    activeRelayNode = null
                    runCatching {
                        controller.clearProxyOverride(mainThreadExecutor) {
                            onStatus("No live relay found — tap Refresh Ping")
                        }
                    }
                }
            }

            BrowserVpnMode.CUSTOM_PROXY -> {
                activeRelayNode = null
                if (proxyHost.isNotBlank() && proxyPort in 1..65535) {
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
                            onStatus("Custom Tunnel: $rule")
                        }
                    }.onFailure { err ->
                        onStatus("Proxy error: ${err.message ?: "invalid host"}")
                    }
                } else {
                    onStatus("Enter proxy host & port")
                }
            }

            BrowserVpnMode.SYSTEM_VPN -> {
                activeRelayNode = null
                runCatching {
                    controller.clearProxyOverride(mainThreadExecutor) {
                        onStatus("Routing via Android System VPN")
                    }
                }
            }
        }
    }

    // Verify real public Exit IP & Country via Cloudflare trace (routes through active relay node when enabled)
    suspend fun verifyExitIp(
        useTunnel: Boolean,
        mode: BrowserVpnMode,
        customHost: String = "",
        customPort: Int = 8118
    ): VpnExitInfo? = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val javaProxy: Proxy = when {
            !useTunnel || mode == BrowserVpnMode.SYSTEM_VPN -> Proxy.NO_PROXY
            mode == BrowserVpnMode.AUTO_COUNTRY -> {
                val node = activeRelayNode ?: return@withContext null
                val type = if (node.protocol == "SOCKS5") Proxy.Type.SOCKS else Proxy.Type.HTTP
                Proxy(type, InetSocketAddress(node.host, node.port))
            }
            mode == BrowserVpnMode.CUSTOM_PROXY && customHost.isNotBlank() -> {
                val isSocks = customHost.startsWith("socks", ignoreCase = true)
                val cleanHost = customHost.substringAfter("://").substringBefore(":")
                Proxy(if (isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP, InetSocketAddress(cleanHost, customPort))
            }
            else -> Proxy.NO_PROXY
        }

        runCatching {
            val conn = (URL("https://cloudflare.com/cdn-cgi/trace").openConnection(javaProxy) as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0 ShreeNexusTV")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val lines = conn.inputStream.bufferedReader().use { it.readLines() }
                val map = lines.mapNotNull { line ->
                    val idx = line.indexOf('=')
                    if (idx > 0) line.substring(0, idx) to line.substring(idx + 1) else null
                }.toMap()
                val ip = map["ip"].orEmpty()
                val loc = map["loc"].orEmpty().uppercase()
                val ms = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                if (ip.isBlank()) null
                else {
                    val spec = countryLookup[loc]
                    VpnExitInfo(
                        ip = ip,
                        countryCode = loc.ifBlank { "??" },
                        locationLabel = spec?.let { "${it.flag} ${it.name}" } ?: loc,
                        latencyMs = ms,
                        viaTunnel = javaProxy != Proxy.NO_PROXY
                    )
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    // Resolve a hostname via Cloudflare 1.1.1.1 DNS-over-HTTPS (JSON DoH)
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

    // Open Android's native VPN Settings screen cleanly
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

    // Extra privacy headers sent on loadUrl when ShreeVPN is active
    fun privacyRequestHeaders(enabled: Boolean): Map<String, String> {
        if (!enabled) return emptyMap()
        return mapOf(
            "DNT" to "1",
            "Sec-GPC" to "1"
        )
    }
}
