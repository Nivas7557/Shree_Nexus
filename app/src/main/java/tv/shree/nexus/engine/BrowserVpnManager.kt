package tv.shree.nexus.engine

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import tv.shree.nexus.BuildConfig
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.VpnExitInfo
import tv.shree.nexus.model.VpnServerNode
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

// Lightweight in-app ShreeVPN engine (no VpnService, no native .so binaries, zero system-wide routing).
// Scoped cleanly as a single source of truth across ShreeSurf WebView (ProxyController) + Live TV & Video Player streams (java.net.Proxy).
object BrowserVpnManager {

    data class CountrySpec(
        val code: String,
        val name: String,
        val flag: String
    )

    // Semantic playback error categories used by Live TV & Video Player to suggest geo-bypass vs relay failover
    enum class StreamFailureKind {
        NONE,
        GEO_OR_ACCESS_BLOCKED,
        PROXY_OR_TUNNEL_ERROR,
        NETWORK_TIMEOUT_OR_DROP
    }

    data class StreamFailureDiagnostic(
        val kind: StreamFailureKind,
        val httpStatusCode: Int?,
        val headline: String,
        val detail: String,
        val shouldOfferVpnBypass: Boolean
    )

    // Open-source VPNGate OpenVPN relay profile entry (imported directly into OpenVPN Connect / OpenVPN for Android)
    data class OpenVpnRelayNode(
        val id: String,
        val hostName: String,
        val ip: String,
        val countryCode: String,
        val countryName: String,
        val flag: String,
        val pingMs: Int,
        val speedMbps: Float,
        val sessions: Int,
        val ovpnBase64: String
    )

    // Baseline popular countries used as fallback before global live relays finish discovering
    val supportedCountries: List<CountrySpec> = listOf(
        CountrySpec("SG", "Singapore", codeToFlagEmoji("SG")),
        CountrySpec("JP", "Japan", codeToFlagEmoji("JP")),
        CountrySpec("IN", "India", codeToFlagEmoji("IN")),
        CountrySpec("US", "United States", codeToFlagEmoji("US")),
        CountrySpec("GB", "United Kingdom", codeToFlagEmoji("GB")),
        CountrySpec("DE", "Germany", codeToFlagEmoji("DE")),
        CountrySpec("NL", "Netherlands", codeToFlagEmoji("NL")),
        CountrySpec("CA", "Canada", codeToFlagEmoji("CA")),
        CountrySpec("AU", "Australia", codeToFlagEmoji("AU")),
        CountrySpec("FR", "France", codeToFlagEmoji("FR")),
        CountrySpec("KR", "South Korea", codeToFlagEmoji("KR")),
        CountrySpec("BR", "Brazil", codeToFlagEmoji("BR"))
    )

    private val countryLookup: MutableMap<String, CountrySpec> = ConcurrentHashMap(
        supportedCountries.associateBy { it.code }
    )
    private val mainLooperHandler = Handler(Looper.getMainLooper())
    private val mainThreadExecutor = Executor { runnable -> mainLooperHandler.post(runnable) }
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var activePingJob: Job? = null

    @Volatile
    private var activeOpenVpnJob: Job? = null

    @Volatile
    private var activeHealthCheckJob: Job? = null

    // Stores the most recent settings requested while a relay discovery ping is already running
    @Volatile
    private var pendingPingSettings: NexusSettingsState? = null

    @Volatile
    private var lastRoutingSignature: String = "off"

    @Volatile
    var cachedNodes: List<VpnServerNode> = emptyList()
        private set

    @Volatile
    var activeRelayNode: VpnServerNode? = null
        private set

    @Volatile
    var activeJavaProxy: Proxy? = null
        private set

    // Shared reactive StateFlows observed by Browser, Live TV, Video Player, and status badges
    private val _nodesFlow = MutableStateFlow<List<VpnServerNode>>(emptyList())
    val nodesFlow: StateFlow<List<VpnServerNode>> = _nodesFlow.asStateFlow()

    private val _activeNodeFlow = MutableStateFlow<VpnServerNode?>(null)
    val activeNodeFlow: StateFlow<VpnServerNode?> = _activeNodeFlow.asStateFlow()

    private val _isPingingFlow = MutableStateFlow(false)
    val isPingingFlow: StateFlow<Boolean> = _isPingingFlow.asStateFlow()

    private val _statusTextFlow = MutableStateFlow("ShreeVPN Off")
    val statusTextFlow: StateFlow<String> = _statusTextFlow.asStateFlow()

    private val _isSystemVpnFlow = MutableStateFlow(false)
    val isSystemVpnFlow: StateFlow<Boolean> = _isSystemVpnFlow.asStateFlow()

    // Live VPNGate open-source OpenVPN relay pool flows
    private val _openVpnNodesFlow = MutableStateFlow<List<OpenVpnRelayNode>>(emptyList())
    val openVpnNodesFlow: StateFlow<List<OpenVpnRelayNode>> = _openVpnNodesFlow.asStateFlow()

    private val _isLoadingOpenVpnFlow = MutableStateFlow(false)
    val isLoadingOpenVpnFlow: StateFlow<Boolean> = _isLoadingOpenVpnFlow.asStateFlow()

    private val _openVpnStatusFlow = MutableStateFlow("Tap Refresh to load open-source VPNGate OpenVPN servers")
    val openVpnStatusFlow: StateFlow<String> = _openVpnStatusFlow.asStateFlow()

    // Increments only when the effective proxy endpoint or enabled tunnel route actually changes
    private val _tunnelRevisionFlow = MutableStateFlow(0L)
    val tunnelRevisionFlow: StateFlow<Long> = _tunnelRevisionFlow.asStateFlow()

    private val _lastPingTimestampFlow = MutableStateFlow(0L)
    val lastPingTimestampFlow: StateFlow<Long> = _lastPingTimestampFlow.asStateFlow()

    private const val VPN_CACHE_PREFS = "shree_vpn_cache_prefs"
    private const val KEY_VERIFIED_NODES_JSON = "verified_nodes_json"
    private const val KEY_LAST_PING_MS = "last_ping_ms"

    private val failedNodeIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // Returns true when the verified relay pool is empty or older than maxAgeMs
    fun isNodeCacheStale(maxAgeMs: Long = 180_000L): Boolean {
        if (_nodesFlow.value.isEmpty()) return true
        val lastMs = _lastPingTimestampFlow.value
        return lastMs <= 0L || (System.currentTimeMillis() - lastMs) >= maxAgeMs
    }

    // Restores previously verified lowest-ping relays from SharedPreferences for instant startup readiness
    fun restoreCachedNodes(context: Context) {
        if (_nodesFlow.value.isNotEmpty()) return
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(VPN_CACHE_PREFS, Context.MODE_PRIVATE)
            val savedAt = prefs.getLong(KEY_LAST_PING_MS, 0L)
            val rawJson = prefs.getString(KEY_VERIFIED_NODES_JSON, null) ?: return
            val arr = JSONArray(rawJson)
            val restored = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val host = obj.optString("host").trim()
                    val port = obj.optInt("port", -1)
                    val code = obj.optString("countryCode").trim().uppercase(Locale.ROOT)
                    if (host.isNotBlank() && port in 1..65535 && code.length == 2) {
                        val spec = countrySpecFor(code, obj.optString("countryName"))
                        add(
                            VpnServerNode(
                                id = obj.optString("id").ifBlank { "cache-$code-$host-$port" },
                                countryCode = spec.code,
                                countryName = spec.name,
                                flag = spec.flag,
                                host = host,
                                port = port,
                                protocol = obj.optString("protocol").ifBlank { "HTTP" },
                                pingMs = obj.optInt("pingMs", 999).coerceAtLeast(1),
                                reachable = obj.optBoolean("reachable", true)
                            )
                        )
                    }
                }
            }.sortedBy { it.pingMs }
            if (restored.isNotEmpty()) {
                cachedNodes = restored
                _nodesFlow.value = restored
                _lastPingTimestampFlow.value = savedAt
            }
        }
    }

    private fun saveCachedNodes(context: Context, nodes: List<VpnServerNode>, timestampMs: Long) {
        runCatching {
            val arr = JSONArray()
            nodes.take(60).forEach { node ->
                arr.put(
                    JSONObject().apply {
                        put("id", node.id)
                        put("countryCode", node.countryCode)
                        put("countryName", node.countryName)
                        put("host", node.host)
                        put("port", node.port)
                        put("protocol", node.protocol)
                        put("pingMs", node.pingMs)
                        put("reachable", node.reachable)
                    }
                )
            }
            context.applicationContext.getSharedPreferences(VPN_CACHE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_VERIFIED_NODES_JSON, arr.toString())
                .putLong(KEY_LAST_PING_MS, timestampMs)
                .apply()
        }
    }

    // Converts a 2-letter ISO-3166 country code (e.g. "IN", "JP") into its regional-indicator flag emoji
    fun codeToFlagEmoji(rawCode: String): String {
        val code = rawCode.trim().uppercase(Locale.ROOT)
        if (code.length != 2 || !code[0].isLetter() || !code[1].isLetter()) return "\uD83C\uDF10"
        val first = Character.codePointAt(code, 0) - 'A'.code + 0x1F1E6
        val second = Character.codePointAt(code, 1) - 'A'.code + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    // Dynamically resolves any ISO-3166 country code to a display CountrySpec (no hardcoded country cap)
    fun countrySpecFor(rawCode: String, fallbackName: String = ""): CountrySpec {
        val code = rawCode.trim().uppercase(Locale.ROOT)
        if (code.length != 2 || !code[0].isLetter() || !code[1].isLetter()) {
            return CountrySpec(code.ifBlank { "GL" }, fallbackName.ifBlank { "Global" }, "\uD83C\uDF10")
        }
        return countryLookup.getOrPut(code) {
            val resolvedName = fallbackName.trim().ifBlank {
                runCatching { Locale("", code).getDisplayCountry(Locale.ENGLISH) }
                    .getOrDefault(code)
                    .ifBlank { code }
            }
            CountrySpec(code = code, name = resolvedName, flag = codeToFlagEmoji(code))
        }
    }

    // Builds the full dynamic country matrix from live probed nodes first, keeping user-selected/baseline fallback when empty
    fun countrySpecsFromNodes(
        nodes: List<VpnServerNode>,
        selectedCountryCode: String = "AUTO"
    ): List<CountrySpec> {
        val liveSpecs = bestNodePerCountry(nodes)
            .values
            .sortedBy { it.pingMs }
            .map { node ->
                CountrySpec(
                    code = node.countryCode,
                    name = node.countryName.ifBlank { countrySpecFor(node.countryCode).name },
                    flag = node.flag.ifBlank { codeToFlagEmoji(node.countryCode) }
                )
            }
        if (liveSpecs.isEmpty()) {
            return supportedCountries
        }
        val presentCodes = liveSpecs.mapTo(HashSet()) { it.code.uppercase(Locale.ROOT) }
        val extras = buildList {
            val sel = selectedCountryCode.trim().uppercase(Locale.ROOT)
            if (sel.length == 2 && sel != "AUTO" && sel !in presentCodes) {
                presentCodes.add(sel)
                add(countrySpecFor(sel))
            }
            // Keep priority popular countries appended at the end if still unprobed so users always have quick fallback probes
            supportedCountries.forEach { base ->
                if (base.code !in presentCodes) add(base)
            }
        }
        return liveSpecs + extras
    }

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

    /**
     * Checks Android ConnectivityManager for an active system-wide VPN transport and updates [isSystemVpnFlow].
     */
    fun isSystemVpnActive(context: Context): Boolean {
        val active = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val activeNet = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNet) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(false)
        _isSystemVpnFlow.value = active
        return active
    }

    /**
     * Refreshes [isSystemVpnFlow] immediately on demand (e.g. from VPN dialog or screen resume).
     */
    fun refreshSystemVpnState(context: Context): Boolean = isSystemVpnActive(context)

    fun isProxyOverrideSupported(): Boolean {
        return runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        }.getOrDefault(false)
    }

    // Returns the active java.net.Proxy for external URLs, bypassing loopback and local LAN hosts
    fun currentJavaProxyForUrl(urlString: String): Proxy? {
        val proxy = activeJavaProxy ?: return null
        val host = runCatching { Uri.parse(urlString).host.orEmpty().lowercase() }.getOrDefault("")
        if (host.isBlank() || isLocalOrLanHost(host)) return null
        return proxy
    }

    private fun isLocalOrLanHost(host: String): Boolean {
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host.endsWith(".local")) {
            return true
        }
        return host.startsWith("192.168.") ||
            host.startsWith("10.") ||
            Regex("^172\\.(1[6-9]|2[0-9]|3[0-1])\\.").containsMatchIn(host)
    }

    // Builds a Media3 HttpDataSource honoring active in-app proxy routing when ShreeVPN is ON,
    // or stock DefaultHttpDataSource when direct, explicitly bypassed (e.g. IP-signed YourTube/local proxy), or using Device System VPN.
    @OptIn(UnstableApi::class)
    fun createMedia3HttpDataSource(
        headers: Map<String, String>,
        connectTimeoutMs: Int = 12_000,
        readTimeoutMs: Int = 20_000,
        bypassProxy: Boolean = false
    ): HttpDataSource {
        val proxy = if (bypassProxy) null else activeJavaProxy
        if (proxy == null) {
            return DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(connectTimeoutMs)
                .setReadTimeoutMs(readTimeoutMs)
                .setDefaultRequestProperties(headers)
                .createDataSource()
        }
        return ProxiedHttpDataSource(
            proxy = proxy,
            defaultRequestProperties = headers,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        )
    }

    private val connectStatusCodeRegex = Regex("connect:\\s*(\\d{3})", RegexOption.IGNORE_CASE)

    internal fun extractConnectStatusCode(message: String?): Int? {
        if (message.isNullOrBlank()) return null
        return connectStatusCodeRegex.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    internal fun isProxyTunnelException(error: Throwable): Boolean {
        var cursor: Throwable? = error
        var depth = 0
        while (cursor != null && depth < 8) {
            val msg = cursor.message.orEmpty().lowercase()
            if (msg.contains("connect:") ||
                msg.contains("proxy") ||
                msg.contains("tunnel") ||
                cursor is ConnectException ||
                cursor is SocketTimeoutException ||
                cursor is UnknownHostException ||
                cursor is java.net.NoRouteToHostException ||
                cursor is java.net.SocketException
            ) {
                return true
            }
            cursor = cursor.cause
            depth++
        }
        return false
    }

    // Queries public relay pools globally (plus target country boost) using 2-stage TCP pre-filter + real HTTPS TLS ping probe
    suspend fun discoverAndPingCountryNodes(preferredCountryCode: String = "AUTO"): List<VpnServerNode> = withContext(Dispatchers.IO) {
        failedNodeIds.clear()
        val normalizedTarget = preferredCountryCode.trim().uppercase(Locale.ROOT)
        val rawCandidates = fetchLiveProxyCandidates(normalizedTarget)
        if (rawCandidates.isEmpty()) return@withContext emptyList()

        // Stage 1: Prioritize user-selected country candidates, then sample diverse global relays up to 160 total
        val byCountry = rawCandidates.groupBy { it.countryCode }
        val candidateQueue = buildList {
            if (normalizedTarget.length == 2 && normalizedTarget != "AUTO") {
                byCountry[normalizedTarget]?.take(18)?.let { addAll(it) }
            }
            supportedCountries.forEach { spec ->
                byCountry[spec.code]?.take(4)?.let { addAll(it) }
            }
            byCountry.forEach { (code, list) ->
                if (supportedCountries.none { it.code == code } && code != normalizedTarget) {
                    addAll(list.take(3))
                }
            }
        }.distinctBy { "${it.host}:${it.port}" }.take(160)

        val tcpSemaphore = Semaphore(permits = 24)
        val tcpReachable = coroutineScope {
            candidateQueue.map { node ->
                async(Dispatchers.IO) {
                    tcpSemaphore.withPermit {
                        val tcpMs = probeTcpSocket(node.host, node.port, timeoutMs = 1300)
                        if (tcpMs > 0) node to tcpMs else null
                    }
                }
            }.awaitAll().filterNotNull()
        }.sortedWith(
            compareBy<Pair<VpnServerNode, Int>> {
                if (normalizedTarget.length == 2 && it.first.countryCode == normalizedTarget) 0 else 1
            }.thenBy { it.second }
        ).map { it.first }.take(68)

        if (tcpReachable.isEmpty()) return@withContext emptyList()

        // Stage 2: Verify real end-to-end TLS CONNECT tunneling via Cloudflare trace across fastest TCP-alive nodes
        val httpsSemaphore = Semaphore(permits = 12)
        val verified = coroutineScope {
            tcpReachable.map { node ->
                async(Dispatchers.IO) {
                    httpsSemaphore.withPermit {
                        val javaProxy = Proxy(
                            if (node.protocol.equals("SOCKS5", ignoreCase = true)) Proxy.Type.SOCKS else Proxy.Type.HTTP,
                            InetSocketAddress(node.host, node.port)
                        )
                        val info = probeCloudflareTrace(javaProxy, timeoutMs = 2800)
                        if (info != null) {
                            val liveCode = info.countryCode.trim().uppercase(Locale.ROOT)
                            val resolvedSpec = if (liveCode.length == 2 && liveCode != "??") {
                                countrySpecFor(liveCode)
                            } else {
                                countrySpecFor(node.countryCode, node.countryName)
                            }
                            node.copy(
                                countryCode = resolvedSpec.code,
                                countryName = resolvedSpec.name,
                                flag = resolvedSpec.flag,
                                pingMs = info.latencyMs,
                                reachable = true
                            )
                        } else {
                            null
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }.sortedWith(
            // Sort primarily by lowest round-trip ping, lightly preferring HTTP CONNECT on tight ties
            compareBy<VpnServerNode> { it.pingMs }
                .thenBy { if (it.protocol.equals("SOCKS5", ignoreCase = true)) 1 else 0 }
        )

        val now = System.currentTimeMillis()
        cachedNodes = verified
        _nodesFlow.value = verified
        _lastPingTimestampFlow.value = now
        verified
    }

    // Performs a lightweight TCP socket handshake check so dead IPs are discarded before HTTPS tunneling probes
    private fun probeTcpSocket(host: String, port: Int, timeoutMs: Int = 1300): Int {
        val start = System.currentTimeMillis()
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        }.getOrDefault(-1)
    }

    // Verifies a single candidate relay with fast TCP + live TLS trace so cached stale relays are caught immediately
    private suspend fun verifySingleNodeHealth(node: VpnServerNode): VpnServerNode? = withContext(Dispatchers.IO) {
        val tcpMs = probeTcpSocket(node.host, node.port, timeoutMs = 1200)
        if (tcpMs <= 0) return@withContext null
        val javaProxy = Proxy(
            if (node.protocol.equals("SOCKS5", ignoreCase = true)) Proxy.Type.SOCKS else Proxy.Type.HTTP,
            InetSocketAddress(node.host, node.port)
        )
        val trace = probeCloudflareTrace(javaProxy, timeoutMs = 2800) ?: return@withContext null
        node.copy(pingMs = trace.latencyMs, reachable = true)
    }

    // Fetches public proxy candidates globally (and targeted country if selected) across GeoNode, ProxyScrape & Proxifly
    private suspend fun fetchLiveProxyCandidates(preferredCountryCode: String = "AUTO"): List<VpnServerNode> = coroutineScope {
        val hasTargetCountry = preferredCountryCode.length == 2 && preferredCountryCode != "AUTO"
        val proxyScrapeSslJob = async(Dispatchers.IO) { fetchProxyScrape("http", sslOnly = true) }
        val targetScrapeJob = async(Dispatchers.IO) {
            if (hasTargetCountry) fetchProxyScrape("http", sslOnly = false, country = preferredCountryCode) else emptyList()
        }
        val geoNodeJob = async(Dispatchers.IO) { fetchGeoNodeProxies() }
        val proxiflyJob = async(Dispatchers.IO) { fetchProxiflyProxies() }
        val proxyScrapeHttpJob = async(Dispatchers.IO) { fetchProxyScrape("http", sslOnly = false) }
        val proxyScrapeSocksJob = async(Dispatchers.IO) { fetchProxyScrape("socks5", sslOnly = false) }
        (
            targetScrapeJob.await() +
                proxyScrapeSslJob.await() +
                geoNodeJob.await() +
                proxiflyJob.await() +
                proxyScrapeHttpJob.await() +
                proxyScrapeSocksJob.await()
            ).distinctBy { "${it.host}:${it.port}" }
    }

    private fun fetchGeoNodeProxies(): List<VpnServerNode> {
        return runCatching {
            val apiUrl = "https://proxylist.geonode.com/api/proxy-list?limit=200&page=1&sort_by=upTime&sort_type=desc&protocols=http%2Chttps%2Csocks5"
            val conn = (URL(apiUrl).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6500
                setRequestProperty("User-Agent", ShreeSurfCoreEngine.cachedHttpUserAgent())
            }
            try {
                if (conn.responseCode != 200) return emptyList()
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val data = JSONObject(text).optJSONArray("data") ?: return emptyList()
                buildList {
                    for (i in 0 until data.length()) {
                        val obj = data.optJSONObject(i) ?: continue
                        val ip = obj.optString("ip").trim()
                        val port = obj.optInt("port", -1)
                        val country = obj.optString("country").trim().uppercase(Locale.ROOT)
                        val protocols = obj.optJSONArray("protocols")
                        val proto = protocols?.optString(0)?.trim()?.uppercase(Locale.ROOT).orEmpty().ifBlank { "HTTP" }
                        if (ip.isNotBlank() && port in 1..65535 && country.length == 2) {
                            val spec = countrySpecFor(country)
                            add(
                                VpnServerNode(
                                    id = "gn-$country-$ip-$port",
                                    countryCode = spec.code,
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
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }

    // Fetches additional verified geo-tagged HTTP/SOCKS5 candidates from CDN-backed Proxifly open list
    private fun fetchProxiflyProxies(): List<VpnServerNode> {
        return runCatching {
            val apiUrl = "https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/proxies/all/data.json"
            val conn = (URL(apiUrl).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 6000
                setRequestProperty("User-Agent", ShreeSurfCoreEngine.cachedHttpUserAgent())
            }
            try {
                if (conn.responseCode != 200) return emptyList()
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONArray(text)
                buildList {
                    for (i in 0 until minOf(arr.length(), 220)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val proto = obj.optString("protocol").trim().uppercase(Locale.ROOT)
                        if (proto != "HTTP" && proto != "HTTPS" && proto != "SOCKS5") continue
                        val ip = obj.optString("ip").trim()
                        val port = obj.optInt("port", -1)
                        val geo = obj.optJSONObject("geolocation")
                        val country = geo?.optString("country")?.trim()?.uppercase(Locale.ROOT).orEmpty()
                        if (ip.isNotBlank() && port in 1..65535 && country.length == 2) {
                            val spec = countrySpecFor(country)
                            add(
                                VpnServerNode(
                                    id = "pf-$country-$ip-$port",
                                    countryCode = spec.code,
                                    countryName = spec.name,
                                    flag = spec.flag,
                                    host = ip,
                                    port = port,
                                    protocol = if (proto == "SOCKS5") "SOCKS5" else proto
                                )
                            )
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchProxyScrape(protocol: String, sslOnly: Boolean = false, country: String = "all"): List<VpnServerNode> {
        return runCatching {
            val sslParam = if (sslOnly && protocol.equals("http", true)) "&ssl=yes" else ""
            val countryParam = if (country.equals("all", true)) "all" else country.uppercase(Locale.ROOT)
            val apiUrl = "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&proxy_format=protocolipport&format=json&protocol=$protocol$sslParam&country=$countryParam&timeout=3500"
            val conn = (URL(apiUrl).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6500
                setRequestProperty("User-Agent", ShreeSurfCoreEngine.cachedHttpUserAgent())
            }
            try {
                if (conn.responseCode != 200) return emptyList()
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(text).optJSONArray("proxies") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (!obj.optBoolean("alive", true)) continue
                        val ip = obj.optString("ip").trim()
                        val port = obj.optInt("port", -1)
                        val ipData = obj.optJSONObject("ip_data")
                        val resolvedCode = ipData?.optString("countryCode")?.trim()?.uppercase(Locale.ROOT).orEmpty()
                        val countryName = ipData?.optString("country")?.trim().orEmpty()
                        if (ip.isNotBlank() && port in 1..65535 && resolvedCode.length == 2) {
                            val spec = countrySpecFor(resolvedCode, fallbackName = countryName)
                            add(
                                VpnServerNode(
                                    id = "ps-$resolvedCode-$ip-$port",
                                    countryCode = spec.code,
                                    countryName = spec.name,
                                    flag = spec.flag,
                                    host = ip,
                                    port = port,
                                    protocol = if (protocol.equals("socks5", true)) "SOCKS5" else "HTTP"
                                )
                            )
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }

    // Discovers public open-source OpenVPN relays from University of Tsukuba VPNGate API
    fun refreshOpenVpnRelays() {
        if (_isLoadingOpenVpnFlow.value) return
        _isLoadingOpenVpnFlow.value = true
        _openVpnStatusFlow.value = "Fetching open-source VPNGate OpenVPN relays..."
        activeOpenVpnJob?.cancel()
        activeOpenVpnJob = managerScope.launch {
            val relays = withContext(Dispatchers.IO) { fetchOpenVpnRelaysFromVpnGate() }
            _openVpnNodesFlow.value = relays
            _isLoadingOpenVpnFlow.value = false
            _openVpnStatusFlow.value = if (relays.isNotEmpty()) {
                "${relays.size} VPNGate OpenVPN relays ready across ${relays.map { it.countryCode }.distinct().size} countries"
            } else {
                "Could not reach VPNGate relay feed — retry or check connection"
            }
        }
    }

    private fun fetchOpenVpnRelaysFromVpnGate(): List<OpenVpnRelayNode> {
        val endpoints = listOf(
            "https://www.vpngate.net/api/iphone/",
            "http://www.vpngate.net/api/iphone/"
        )
        for (endpoint in endpoints) {
            val parsed = runCatching {
                val conn = (URL(endpoint).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                    connectTimeout = 6500
                    readTimeout = 9000
                    setRequestProperty("User-Agent", ShreeSurfCoreEngine.cachedHttpUserAgent())
                }
                try {
                    if (conn.responseCode != 200) return@runCatching emptyList()
                    val collected = mutableListOf<OpenVpnRelayNode>()
                    conn.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { rawLine ->
                            val line = rawLine.trim()
                            if (line.isEmpty() || line.startsWith("*") || line.startsWith("#")) return@forEach
                            val cols = line.split(",")
                            if (cols.size < 15) return@forEach
                            val hostName = cols[0].trim()
                            val ip = cols[1].trim()
                            val ping = cols[3].trim().toIntOrNull()?.coerceAtLeast(1) ?: 250
                            val speedBps = cols[4].trim().toLongOrNull() ?: 0L
                            val countryLong = cols[5].trim()
                            val countryShort = cols[6].trim().uppercase(Locale.ROOT)
                            val sessions = cols[7].trim().toIntOrNull() ?: 0
                            val ovpnBase64 = cols[14].trim()
                            if (ip.isBlank() || countryShort.length != 2 || ovpnBase64.length < 32) return@forEach
                            val spec = countrySpecFor(countryShort, fallbackName = countryLong)
                            val speedMbps = (speedBps / 1_000_000f).coerceAtLeast(0.1f)
                            collected.add(
                                OpenVpnRelayNode(
                                    id = "vpngate-$countryShort-$ip",
                                    hostName = hostName.ifBlank { ip },
                                    ip = ip,
                                    countryCode = spec.code,
                                    countryName = spec.name,
                                    flag = spec.flag,
                                    pingMs = ping,
                                    speedMbps = speedMbps,
                                    sessions = sessions,
                                    ovpnBase64 = ovpnBase64
                                )
                            )
                        }
                    }
                    // Keep top 2 highest-throughput servers per country for clean global coverage
                    collected
                        .groupBy { it.countryCode }
                        .values
                        .flatMap { list -> list.sortedByDescending { it.speedMbps }.take(2) }
                        .sortedWith(compareByDescending<OpenVpnRelayNode> { it.speedMbps }.thenBy { it.pingMs })
                        .take(50)
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    // Writes the selected .ovpn profile to cache and launches installed OpenVPN Connect / OpenVPN for Android
    fun connectViaOpenVpnClient(context: Context, node: OpenVpnRelayNode): Boolean {
        return runCatching {
            val decodedBytes = Base64.decode(node.ovpnBase64, Base64.DEFAULT)
            val vpnDir = File(context.cacheDir, "shree_vpn").apply { mkdirs() }
            val safeIp = node.ip.replace(Regex("[^A-Za-z0-9_.-]"), "_")
            val ovpnFile = File(vpnDir, "shreevpn_${node.countryCode}_$safeIp.ovpn")
            ovpnFile.writeBytes(decodedBytes)

            val uri = FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                ovpnFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/x-openvpn-profile")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pm = context.packageManager
            val preferredPackages = listOf("net.openvpn.openvpn", "de.blinkt.openvpn")
            val installedPkg = preferredPackages.firstOrNull { pkg ->
                runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
            }
            if (installedPkg != null) {
                intent.setPackage(installedPkg)
            }
            try {
                context.startActivity(intent)
                showToastOnMain(
                    context,
                    "Importing ${node.flag} ${node.countryName} (${node.ip}) into OpenVPN...",
                    Toast.LENGTH_SHORT
                )
                true
            } catch (_: ActivityNotFoundException) {
                showToastOnMain(
                    context,
                    "Install OpenVPN Connect or OpenVPN for Android to use .ovpn profiles",
                    Toast.LENGTH_LONG
                )
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=net.openvpn.openvpn"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                false
            }
        }.getOrElse { err ->
            showToastOnMain(context, "OpenVPN launch error: ${err.message ?: "failed"}", Toast.LENGTH_SHORT)
            false
        }
    }

    private fun showToastOnMain(context: Context, message: String, duration: Int) {
        val appCtx = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Toast.makeText(appCtx, message, duration).show()
        } else {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(appCtx, message, duration).show()
            }
        }
    }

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

    fun failoverNextNode(countryCode: String): VpnServerNode? {
        if (failedNodeIds.size > 64) failedNodeIds.clear()
        activeRelayNode?.let { failedNodeIds.add(it.id) }
        return selectBestNodeForCountry(countryCode)
    }

    fun bestNodePerCountry(nodes: List<VpnServerNode>): Map<String, VpnServerNode> {
        return nodes
            .filter { it.reachable }
            .groupBy { it.countryCode }
            .mapValues { (_, list) -> list.minBy { it.pingMs } }
    }

    /**
     * Clears both WebView ProxyController override and in-app Java proxy routing on app shutdown or VPN disable.
     */
    fun disconnectTunnel() {
        clearWebViewProxyOverride()
        activeRelayNode = null
        activeJavaProxy = null
        _activeNodeFlow.value = null
        _statusTextFlow.value = "ShreeVPN Off"
        notifyRoutingChanged(signature = "off")
    }

    /**
     * Increments [tunnelRevisionFlow] only when the underlying proxy routing signature changes,
     * allowing Live TV & Video Player to seamlessly re-prepare active network streams without redundant reloads.
     */
    private fun notifyRoutingChanged(signature: String) {
        if (signature != lastRoutingSignature) {
            lastRoutingSignature = signature
            _tunnelRevisionFlow.value = _tunnelRevisionFlow.value + 1L
        }
    }

    /**
     * Single-source-of-truth app-wide synchronizer invoked by MainActivity whenever persisted VPN settings change.
     * Ensures stale cached proxies trigger a fresh discovery or background health check instead of sticking on dead IPs.
     */
    fun syncTunnelFromSettings(context: Context, settings: NexusSettingsState) {
        refreshSystemVpnState(context)
        restoreCachedNodes(context)
        if (!settings.browserVpnEnabled) {
            activeHealthCheckJob?.cancel()
            syncWebViewProxy(enabled = false, mode = settings.browserVpnMode)
            return
        }
        if (settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
            val pool = _nodesFlow.value
            val hasCountryMatch = settings.browserVpnCountryCode.equals("AUTO", ignoreCase = true) ||
                pool.any { it.reachable && it.id !in failedNodeIds && it.countryCode.equals(settings.browserVpnCountryCode, ignoreCase = true) }
            // Refresh relays automatically if cache is empty, expired, or lacks any node for the newly picked country
            if (pool.isEmpty() || isNodeCacheStale() || !hasCountryMatch) {
                refreshNodesAndConnect(context = context, settings = settings, autoConnectIfEnabled = true)
                return
            }
        }
        val chosen = if (settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
            selectBestNodeForCountry(settings.browserVpnCountryCode, _nodesFlow.value)
        } else {
            null
        }
        syncWebViewProxy(
            enabled = true,
            mode = settings.browserVpnMode,
            countryCode = settings.browserVpnCountryCode,
            proxyHost = settings.browserVpnProxyHost,
            proxyPort = settings.browserVpnProxyPort,
            explicitNode = chosen
        )
        // Verify selected cached relay in the background so dead free proxies fail over automatically
        if (settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY && chosen != null) {
            verifyActiveNodeOrFailover(context = context, settings = settings, targetNode = chosen)
        }
    }

    // Verifies the active relay node off the main thread and automatically rotates if the proxy died since last check
    private fun verifyActiveNodeOrFailover(
        context: Context,
        settings: NexusSettingsState,
        targetNode: VpnServerNode
    ) {
        activeHealthCheckJob?.cancel()
        activeHealthCheckJob = managerScope.launch {
            val checked = verifySingleNodeHealth(targetNode)
            if (!settings.browserVpnEnabled || settings.browserVpnMode != BrowserVpnMode.AUTO_COUNTRY) return@launch
            if (checked != null) {
                // Refresh measured live ping in pool and keep status accurate
                val updatedPool = _nodesFlow.value.map { if (it.id == checked.id) checked else it }
                cachedNodes = updatedPool
                _nodesFlow.value = updatedPool
                if (activeRelayNode?.id == checked.id) {
                    activeRelayNode = checked
                    _activeNodeFlow.value = checked
                    _statusTextFlow.value = "Tunnel: ${checked.flag} ${checked.countryName} (${checked.pingMs}ms)"
                }
            } else {
                // Mark dead node failed and step through up to 3 alternates before refreshing the full relay pool
                failedNodeIds.add(targetNode.id)
                val updatedPool = _nodesFlow.value.filterNot { it.id == targetNode.id }
                cachedNodes = updatedPool
                _nodesFlow.value = updatedPool
                var switched = false
                for (attempt in 0 until 3) {
                    val candidate = selectBestNodeForCountry(settings.browserVpnCountryCode, _nodesFlow.value) ?: break
                    val liveCandidate = verifySingleNodeHealth(candidate)
                    if (liveCandidate != null) {
                        syncWebViewProxy(
                            enabled = true,
                            mode = BrowserVpnMode.AUTO_COUNTRY,
                            countryCode = settings.browserVpnCountryCode,
                            explicitNode = liveCandidate
                        )
                        switched = true
                        break
                    } else {
                        failedNodeIds.add(candidate.id)
                    }
                }
                if (!switched) {
                    refreshNodesAndConnect(context = context, settings = settings, autoConnectIfEnabled = true)
                }
            }
        }
    }

    /**
     * Discovers and pings live country relays on a shared manager scope, then connects the latest requested choice.
     */
    fun refreshNodesAndConnect(
        context: Context,
        settings: NexusSettingsState,
        autoConnectIfEnabled: Boolean = true,
        onCompleted: ((Boolean, VpnServerNode?) -> Unit)? = null
    ) {
        pendingPingSettings = settings
        if (_isPingingFlow.value) return
        restoreCachedNodes(context)
        _isPingingFlow.value = true
        _statusTextFlow.value = "Probing live relays (${settings.browserVpnCountryCode})..."
        activePingJob?.cancel()
        activePingJob = managerScope.launch {
            val requestedCountry = (pendingPingSettings ?: settings).browserVpnCountryCode
            val measured = discoverAndPingCountryNodes(preferredCountryCode = requestedCountry)
            if (measured.isNotEmpty()) {
                saveCachedNodes(context, measured, System.currentTimeMillis())
            }
            _isPingingFlow.value = false
            val latest = pendingPingSettings ?: settings
            if (autoConnectIfEnabled && latest.browserVpnEnabled && latest.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                val best = selectBestNodeForCountry(latest.browserVpnCountryCode, measured.ifEmpty { cachedNodes })
                val (ok, _) = syncWebViewProxy(
                    enabled = true,
                    mode = latest.browserVpnMode,
                    countryCode = latest.browserVpnCountryCode,
                    proxyHost = latest.browserVpnProxyHost,
                    proxyPort = latest.browserVpnProxyPort,
                    explicitNode = best
                )
                onCompleted?.invoke(ok, if (ok) activeRelayNode else null)
            } else if (!latest.browserVpnEnabled) {
                val poolCount = measured.ifEmpty { cachedNodes }.size
                _statusTextFlow.value = if (poolCount > 0) "$poolCount relays online (lowest ping ready)" else "ShreeVPN Off"
                onCompleted?.invoke(false, null)
            } else {
                refreshSystemVpnState(context)
                onCompleted?.invoke(true, activeRelayNode)
            }
        }
    }

    /**
     * Rotates to the next healthy relay node in the selected region (or refreshes pool if exhausted).
     * Verifies candidate liveliness asynchronously so broken nodes are skipped automatically.
     */
    fun failoverAndReconnect(
        context: Context,
        settings: NexusSettingsState,
        showToast: Boolean = true
    ): VpnServerNode? {
        val next = failoverNextNode(settings.browserVpnCountryCode)
        if (next != null) {
            val (ok, _) = syncWebViewProxy(
                enabled = true,
                mode = BrowserVpnMode.AUTO_COUNTRY,
                countryCode = settings.browserVpnCountryCode,
                explicitNode = next
            )
            verifyActiveNodeOrFailover(context = context, settings = settings, targetNode = next)
            if (ok && showToast) {
                mainLooperHandler.post {
                    Toast.makeText(
                        context.applicationContext,
                        "Switched relay -> ${next.flag} ${next.countryName}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            return if (ok) next else null
        }
        refreshNodesAndConnect(context = context, settings = settings, autoConnectIfEnabled = true)
        return null
    }

    /**
     * Classifies ExoPlayer [PlaybackException] causes so Live TV and Video Player can distinguish
     * likely regional/geo blocks (HTTP 403/451/401) and relay failures from normal stream unavailability.
     */
    @OptIn(UnstableApi::class)
    fun classifyPlaybackFailure(
        error: PlaybackException,
        vpnEnabled: Boolean,
        activeNode: VpnServerNode? = activeRelayNode
    ): StreamFailureDiagnostic {
        var httpCode: Int? = null
        var hasTimeoutOrConnectFailure = false
        val messages = mutableListOf<String>()
        error.message?.let { messages += it }
        messages += error.errorCodeName

        var cursor: Throwable? = error.cause
        var depth = 0
        var hasConnectTunnelFailure = false
        while (cursor != null && depth < 8) {
            val msg = cursor.message
            if (msg != null) {
                messages += msg
                if (httpCode == null) {
                    val connectCode = extractConnectStatusCode(msg)
                    if (connectCode != null) {
                        httpCode = connectCode
                        hasConnectTunnelFailure = true
                    }
                } else if (msg.contains("CONNECT:", ignoreCase = true)) {
                    hasConnectTunnelFailure = true
                }
            }
            if (cursor is HttpDataSource.InvalidResponseCodeException && httpCode == null) {
                httpCode = cursor.responseCode
            }
            if (cursor is SocketTimeoutException ||
                cursor is ConnectException ||
                cursor is UnknownHostException
            ) {
                hasTimeoutOrConnectFailure = true
            }
            cursor = cursor.cause
            depth++
        }

        val combinedText = messages.joinToString(" | ").lowercase()
        val hasGeoKeywords = combinedText.contains("geo") ||
            combinedText.contains("region") ||
            combinedText.contains("country") ||
            combinedText.contains("unavailable in your") ||
            combinedText.contains("not available in") ||
            combinedText.contains("forbidden")

        val isProxyTunnelError = (vpnEnabled || hasConnectTunnelFailure) && (
            hasConnectTunnelFailure ||
                combinedText.contains("connect:") ||
                httpCode == 407 ||
                httpCode == 502 ||
                httpCode == 504 ||
                combinedText.contains("proxy") ||
                combinedText.contains("tunnel") ||
                (hasTimeoutOrConnectFailure && activeNode != null)
            )

        if (isProxyTunnelError) {
            val nodeTag = activeNode?.let { "${it.flag} ${it.countryName}" } ?: "active relay"
            return StreamFailureDiagnostic(
                kind = StreamFailureKind.PROXY_OR_TUNNEL_ERROR,
                httpStatusCode = httpCode,
                headline = "VPN Relay Stalled (${httpCode?.let { "HTTP $it" } ?: "Tunnel"})",
                detail = "The $nodeTag proxy could not complete the stream tunnel. Switch relay or go Direct.",
                shouldOfferVpnBypass = true
            )
        }

        if (httpCode == 451 || httpCode == 403 || (httpCode == 401 && hasGeoKeywords) || hasGeoKeywords) {
            val codeTag = httpCode?.let { "HTTP $it" } ?: "Region Lock"
            return StreamFailureDiagnostic(
                kind = StreamFailureKind.GEO_OR_ACCESS_BLOCKED,
                httpStatusCode = httpCode,
                headline = if (vpnEnabled) "Region or Access Blocked ($codeTag)" else "Likely Geo-Blocked Stream ($codeTag)",
                detail = if (vpnEnabled) {
                    val loc = activeNode?.let { "${it.flag} ${it.countryName}" } ?: "current VPN route"
                    "Server rejected $loc. Switch VPN country/relay or refresh relays to bypass."
                } else {
                    "This stream rejected your region/IP ($codeTag). Enable ShreeVPN Pro to route via another country."
                },
                shouldOfferVpnBypass = true
            )
        }

        if (hasTimeoutOrConnectFailure || (httpCode != null && httpCode >= 500)) {
            return StreamFailureDiagnostic(
                kind = StreamFailureKind.NETWORK_TIMEOUT_OR_DROP,
                httpStatusCode = httpCode,
                headline = if (httpCode != null) "Upstream Server Error (HTTP $httpCode)" else "Stream Connection Timed Out",
                detail = if (!vpnEnabled) {
                    "ISP throttling or regional route drop may be blocking this host. Try ShreeVPN or Retry."
                } else {
                    "Stream timed out through current relay. Try switching relay or retrying."
                },
                shouldOfferVpnBypass = true
            )
        }

        return StreamFailureDiagnostic(
            kind = StreamFailureKind.NONE,
            httpStatusCode = httpCode,
            headline = "Stream Unavailable",
            detail = error.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "The broadcaster feed may be offline or blocked in your region.",
            shouldOfferVpnBypass = !vpnEnabled
        )
    }

    // Applies or clears WebView ProxyController AND in-app Java Proxy synchronously
    fun syncWebViewProxy(
        enabled: Boolean,
        mode: BrowserVpnMode,
        countryCode: String = "AUTO",
        proxyHost: String = "",
        proxyPort: Int = 8118,
        explicitNode: VpnServerNode? = null
    ): Pair<Boolean, String> {
        val overrideSupported = isProxyOverrideSupported()

        if (!enabled || mode == BrowserVpnMode.SYSTEM_VPN) {
            clearWebViewProxyOverride()
            activeRelayNode = null
            activeJavaProxy = null
            _activeNodeFlow.value = null
            val status = if (enabled) "Routing via Device System VPN" else "ShreeVPN Off"
            _statusTextFlow.value = status
            notifyRoutingChanged(signature = if (enabled) "system" else "off")
            return true to status
        }

        val ruleAndNode: Pair<String, VpnServerNode?> = when (mode) {
            BrowserVpnMode.AUTO_COUNTRY -> {
                val chosen = explicitNode ?: selectBestNodeForCountry(countryCode)
                if (chosen == null) {
                    clearWebViewProxyOverride()
                    activeRelayNode = null
                    activeJavaProxy = null
                    _activeNodeFlow.value = null
                    val status = "No reachable relay yet — tap Ping Relays"
                    _statusTextFlow.value = status
                    notifyRoutingChanged(signature = "awaiting_relay:$countryCode")
                    return false to status
                }
                chosen.proxyRule to chosen
            }
            BrowserVpnMode.CUSTOM_PROXY -> {
                val endpoint = parseCustomProxyEndpoint(proxyHost, proxyPort)
                    ?: run {
                        clearWebViewProxyOverride()
                        activeRelayNode = null
                        activeJavaProxy = null
                        _activeNodeFlow.value = null
                        val status = "Enter custom proxy host & port (e.g. 127.0.0.1:8118)"
                        _statusTextFlow.value = status
                        notifyRoutingChanged(signature = "invalid_custom")
                        return false to status
                    }
                endpoint.webViewRule to null
            }
            BrowserVpnMode.SYSTEM_VPN -> "" to null
        }

        val rule = ruleAndNode.first
        val chosenNode = ruleAndNode.second
        val resolvedJavaProxy = buildJavaProxyFromRule(rule)

        if (!overrideSupported) {
            // Even on rare WebViews without PROXY_OVERRIDE, in-app HTTP/streams still route via activeJavaProxy
            activeRelayNode = chosenNode
            activeJavaProxy = resolvedJavaProxy
            _activeNodeFlow.value = chosenNode
            val status = if (chosenNode != null) {
                "Streams via ${chosenNode.flag} ${chosenNode.countryName} (${chosenNode.pingMs}ms)"
            } else {
                "Streams via $rule"
            }
            _statusTextFlow.value = status
            notifyRoutingChanged(signature = "proxy:$rule")
            return false to status
        }

        return runCatching {
            val config = ProxyConfig.Builder()
                .addProxyRule(rule)
                .addBypassRule("localhost")
                .addBypassRule("127.0.0.1")
                .build()
            mainLooperHandler.post {
                runCatching {
                    ProxyController.getInstance().setProxyOverride(config, mainThreadExecutor) {}
                }
            }
            activeRelayNode = chosenNode
            activeJavaProxy = resolvedJavaProxy
            _activeNodeFlow.value = chosenNode
            val status = if (chosenNode != null) {
                "Tunnel: ${chosenNode.flag} ${chosenNode.countryName} (${chosenNode.pingMs}ms)"
            } else {
                "Tunnel: $rule"
            }
            _statusTextFlow.value = status
            notifyRoutingChanged(signature = "proxy:$rule")
            true to status
        }.getOrElse { err ->
            activeRelayNode = null
            activeJavaProxy = null
            _activeNodeFlow.value = null
            val status = "Proxy error: ${err.message ?: "failed"}"
            _statusTextFlow.value = status
            notifyRoutingChanged(signature = "error")
            false to status
        }
    }

    private fun clearWebViewProxyOverride() {
        if (!isProxyOverrideSupported()) return
        mainLooperHandler.post {
            runCatching {
                ProxyController.getInstance().clearProxyOverride(mainThreadExecutor) {}
            }
        }
    }

    private fun buildJavaProxyFromRule(rule: String): Proxy? {
        val parsed = parseCustomProxyEndpoint(rule, 8080) ?: return null
        return Proxy(
            if (parsed.isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP,
            InetSocketAddress(parsed.host, parsed.port)
        )
    }

    private data class ParsedProxyEndpoint(
        val scheme: String,
        val host: String,
        val port: Int,
        val isSocks: Boolean
    ) {
        val webViewRule: String
            get() = if (scheme.isNotBlank()) "$scheme://$host:$port" else "$host:$port"
    }

    private fun parseCustomProxyEndpoint(rawHost: String, fallbackPort: Int): ParsedProxyEndpoint? {
        val trimmed = rawHost.trim()
        if (trimmed.isBlank()) return null
        val scheme = if (trimmed.contains("://")) trimmed.substringBefore("://").lowercase() else ""
        val authority = (if (scheme.isNotBlank()) trimmed.substringAfter("://") else trimmed)
            .substringBefore("/")
            .trim()
        if (authority.isBlank()) return null

        val lastColon = authority.lastIndexOf(':')
        val parsedHost: String
        val parsedPort: Int
        if (lastColon > 0 && authority.indexOf(':') == lastColon) {
            parsedHost = authority.substring(0, lastColon).trim()
            parsedPort = authority.substring(lastColon + 1).trim().toIntOrNull() ?: fallbackPort
        } else {
            parsedHost = authority
            parsedPort = fallbackPort
        }
        if (parsedHost.isBlank() || parsedPort !in 1..65535) return null
        return ParsedProxyEndpoint(
            scheme = scheme,
            host = parsedHost,
            port = parsedPort,
            isSocks = scheme.startsWith("socks")
        )
    }

    // Verify public Exit IP & Country via Cloudflare trace through the active in-app proxy tunnel
    suspend fun verifyExitIp(
        useTunnel: Boolean,
        mode: BrowserVpnMode,
        customHost: String = "",
        customPort: Int = 8118,
        activeRelay: VpnServerNode? = activeRelayNode
    ): VpnExitInfo? = withContext(Dispatchers.IO) {
        val javaProxy: Proxy = when {
            !useTunnel || mode == BrowserVpnMode.SYSTEM_VPN -> Proxy.NO_PROXY
            mode == BrowserVpnMode.AUTO_COUNTRY -> {
                val node = activeRelay ?: return@withContext null
                Proxy(
                    if (node.protocol.equals("SOCKS5", ignoreCase = true)) Proxy.Type.SOCKS else Proxy.Type.HTTP,
                    InetSocketAddress(node.host, node.port)
                )
            }
            mode == BrowserVpnMode.CUSTOM_PROXY -> {
                val endpoint = parseCustomProxyEndpoint(customHost, customPort) ?: return@withContext null
                Proxy(
                    if (endpoint.isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP,
                    InetSocketAddress(endpoint.host, endpoint.port)
                )
            }
            else -> Proxy.NO_PROXY
        }
        probeCloudflareTrace(javaProxy)
    }

    // Probes Cloudflare trace endpoints in sequence to accurately extract exit IP, country code, and PoP latency
    private fun probeCloudflareTrace(javaProxy: Proxy, timeoutMs: Int = 4500): VpnExitInfo? {
        val endpoints = listOf(
            "https://cloudflare.com/cdn-cgi/trace",
            "https://1.1.1.1/cdn-cgi/trace"
        )
        for (traceUrl in endpoints) {
            val start = System.currentTimeMillis()
            val result = runCatching {
                val conn = (URL(traceUrl).openConnection(javaProxy) as HttpURLConnection).apply {
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    useCaches = false
                    setRequestProperty("User-Agent", ShreeSurfCoreEngine.cachedHttpUserAgent())
                }
                try {
                    if (conn.responseCode != 200) return@runCatching null
                    val lines = conn.inputStream.bufferedReader().use { it.readLines() }
                    val map = lines.mapNotNull { line ->
                        val idx = line.indexOf('=')
                        if (idx > 0) line.substring(0, idx) to line.substring(idx + 1) else null
                    }.toMap()
                    val ip = map["ip"].orEmpty()
                    val loc = map["loc"].orEmpty().uppercase(Locale.ROOT)
                    val colo = map["colo"].orEmpty().uppercase(Locale.ROOT)
                    val ms = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                    if (ip.isBlank()) null
                    else {
                        val spec = countrySpecFor(loc)
                        val label = "${spec.flag} ${spec.name}"
                        val detailed = if (colo.isNotBlank()) "$label ($colo)" else label
                        VpnExitInfo(
                            ip = ip,
                            countryCode = loc.ifBlank { "??" },
                            locationLabel = detailed,
                            latencyMs = ms,
                            viaTunnel = javaProxy != Proxy.NO_PROXY
                        )
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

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

    fun privacyRequestHeaders(enabled: Boolean): Map<String, String> {
        if (!enabled) return emptyMap()
        return mapOf(
            "DNT" to "1",
            "Sec-GPC" to "1"
        )
    }

    /**
     * Ultra-lightweight Media3 HttpDataSource backed by java.net.HttpURLConnection(proxy)
     * so Live TV & Video Player streams respect the active in-app proxy when ShreeVPN is ON.
     * Bypasses proxy automatically for localhost / 127.0.0.1 / LAN URLs.
     */
    @OptIn(UnstableApi::class)
    private class ProxiedHttpDataSource(
        private val proxy: Proxy,
        defaultRequestProperties: Map<String, String>,
        private val connectTimeoutMs: Int,
        private val readTimeoutMs: Int
    ) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

        private val customHeaders = LinkedHashMap<String, String>().apply {
            putAll(defaultRequestProperties)
        }
        private var currentDataSpec: DataSpec? = null
        private var connection: HttpURLConnection? = null
        private var inputStream: InputStream? = null
        private var opened = false
        private var lastResponseCode = -1
        private var bytesToRead: Long = 0L
        private var bytesRead: Long = 0L

        override fun setRequestProperty(name: String, value: String) {
            customHeaders[name] = value
        }

        override fun clearRequestProperty(name: String) {
            customHeaders.remove(name)
        }

        override fun clearAllRequestProperties() {
            customHeaders.clear()
        }

        override fun getResponseCode(): Int = if (opened) lastResponseCode else -1

        override fun getResponseHeaders(): Map<String, List<String>> =
            connection?.headerFields ?: Collections.emptyMap()

        override fun getUri(): Uri? =
            connection?.url?.toString()?.let { Uri.parse(it) } ?: currentDataSpec?.uri

        @Throws(HttpDataSource.HttpDataSourceException::class)
        override fun open(dataSpec: DataSpec): Long {
            currentDataSpec = dataSpec
            bytesRead = 0L
            bytesToRead = 0L
            transferInitializing(dataSpec)

            val conn: HttpURLConnection
            try {
                conn = openFollowingRedirects(dataSpec)
                connection = conn
                lastResponseCode = conn.responseCode
                val responseMessage = conn.responseMessage
                if (lastResponseCode < 200 || lastResponseCode > 299) {
                    val headers = conn.headerFields ?: emptyMap()
                    val errorBody = runCatching {
                        conn.errorStream?.use { errStream -> NexusHttpUtils.readCappedBytes(errStream, 16_384) }
                    }.getOrNull() ?: ByteArray(0)
                    closeConnectionQuietly()
                    throw HttpDataSource.InvalidResponseCodeException(
                        lastResponseCode,
                        responseMessage,
                        null,
                        headers,
                        dataSpec,
                        errorBody
                    )
                }
                val contentLengthHeader = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                bytesToRead = when {
                    dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
                    contentLengthHeader >= 0L -> contentLengthHeader
                    else -> C.LENGTH_UNSET.toLong()
                }
                inputStream = conn.inputStream
            } catch (e: HttpDataSource.HttpDataSourceException) {
                throw e
            } catch (e: IOException) {
                closeConnectionQuietly()
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    dataSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }

            opened = true
            transferStarted(dataSpec)
            return bytesToRead
        }

        @Volatile private var sessionBypassProxy = false

        private fun openSingleAttempt(urlObj: URL, targetProxy: Proxy, dataSpec: DataSpec): HttpURLConnection {
            val conn = (urlObj.openConnection(targetProxy) as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                useCaches = false
                requestMethod = dataSpec.httpMethodString
                customHeaders.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) setRequestProperty(k, v)
                }
                dataSpec.httpRequestHeaders.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) setRequestProperty(k, v)
                }
                if (dataSpec.position > 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
                    val rangeHeader = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                        "bytes=${dataSpec.position}-${dataSpec.position + dataSpec.length - 1L}"
                    } else {
                        "bytes=${dataSpec.position}-"
                    }
                    setRequestProperty("Range", rangeHeader)
                }
                val body = dataSpec.httpBody
                if (body != null) {
                    doOutput = true
                    setFixedLengthStreamingMode(body.size)
                    outputStream.use { it.write(body) }
                }
            }
            return conn
        }

        private fun openFollowingRedirects(dataSpec: DataSpec): HttpURLConnection {
            var currentUrl = dataSpec.uri.toString()
            var redirects = 0
            while (true) {
                val urlObj = URL(currentUrl)
                val host = urlObj.host.orEmpty().lowercase()
                val targetProxy = if (sessionBypassProxy || isLocalOrLanHost(host)) {
                    Proxy.NO_PROXY
                } else {
                    proxy
                }
                var attemptConn: HttpURLConnection? = null
                val (activeConn, code) = try {
                    val c = openSingleAttempt(urlObj, targetProxy, dataSpec)
                    attemptConn = c
                    val respCode = c.responseCode
                    if (targetProxy != Proxy.NO_PROXY && (respCode == 407 || respCode == 502 || respCode == 504)) {
                        runCatching { c.disconnect() }
                        sessionBypassProxy = true
                        val directConn = openSingleAttempt(urlObj, Proxy.NO_PROXY, dataSpec)
                        attemptConn = directConn
                        directConn to directConn.responseCode
                    } else {
                        c to respCode
                    }
                } catch (e: IOException) {
                    runCatching { attemptConn?.disconnect() }
                    if (targetProxy != Proxy.NO_PROXY && isProxyTunnelException(e)) {
                        sessionBypassProxy = true
                        val directConn = openSingleAttempt(urlObj, Proxy.NO_PROXY, dataSpec)
                        directConn to directConn.responseCode
                    } else {
                        throw e
                    }
                }
                val isRedirect = code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 ||
                    code == 308
                if (isRedirect && redirects < 6) {
                    val location = activeConn.getHeaderField("Location")?.trim()
                    if (!location.isNullOrBlank()) {
                        val resolved = URL(urlObj, location).toString()
                        activeConn.disconnect()
                        currentUrl = resolved
                        redirects++
                        continue
                    }
                }
                return activeConn
            }
        }

        @Throws(HttpDataSource.HttpDataSourceException::class)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val stream = inputStream ?: return C.RESULT_END_OF_INPUT
            return try {
                val maxToRead = if (bytesToRead == C.LENGTH_UNSET.toLong()) {
                    length
                } else {
                    val remaining = bytesToRead - bytesRead
                    if (remaining <= 0L) return C.RESULT_END_OF_INPUT
                    minOf(length.toLong(), remaining).toInt()
                }
                val readCount = stream.read(buffer, offset, maxToRead)
                if (readCount == -1) {
                    if (bytesToRead != C.LENGTH_UNSET.toLong() && bytesRead < bytesToRead) {
                        throw HttpDataSource.HttpDataSourceException(
                            "Premature EOF while reading proxied stream",
                            currentDataSpec!!,
                            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                            HttpDataSource.HttpDataSourceException.TYPE_READ
                        )
                    }
                    return C.RESULT_END_OF_INPUT
                }
                bytesRead += readCount
                bytesTransferred(readCount)
                readCount
            } catch (e: HttpDataSource.HttpDataSourceException) {
                throw e
            } catch (e: IOException) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    currentDataSpec!!,
                    HttpDataSource.HttpDataSourceException.TYPE_READ
                )
            }
        }

        @Throws(HttpDataSource.HttpDataSourceException::class)
        override fun close() {
            try {
                inputStream?.close()
            } catch (e: IOException) {
                val spec = currentDataSpec
                closeConnectionQuietly()
                if (spec != null) {
                    throw HttpDataSource.HttpDataSourceException(
                        e,
                        spec,
                        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                        HttpDataSource.HttpDataSourceException.TYPE_CLOSE
                    )
                }
            } finally {
                closeConnectionQuietly()
                if (opened) {
                    opened = false
                    transferEnded()
                }
                currentDataSpec = null
            }
        }

        private fun closeConnectionQuietly() {
            runCatching { inputStream?.close() }
            inputStream = null
            runCatching { connection?.disconnect() }
            connection = null
            lastResponseCode = -1
        }
    }
}
