package tv.shree.nexus.engine

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.OptIn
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
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.VpnExitInfo
import tv.shree.nexus.model.VpnServerNode
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Collections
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
    private val mainLooperHandler = Handler(Looper.getMainLooper())
    private val mainThreadExecutor = Executor { runnable -> mainLooperHandler.post(runnable) }
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var activePingJob: Job? = null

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

    // Increments only when the effective proxy endpoint or enabled tunnel route actually changes
    private val _tunnelRevisionFlow = MutableStateFlow(0L)
    val tunnelRevisionFlow: StateFlow<Long> = _tunnelRevisionFlow.asStateFlow()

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
    // or stock DefaultHttpDataSource when direct or using Device System VPN.
    @OptIn(UnstableApi::class)
    fun createMedia3HttpDataSource(
        headers: Map<String, String>,
        connectTimeoutMs: Int = 12_000,
        readTimeoutMs: Int = 20_000
    ): HttpDataSource {
        val proxy = activeJavaProxy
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

    // Queries public relay pools across supported countries and verifies end-to-end HTTPS tunneling latency
    suspend fun discoverAndPingCountryNodes(): List<VpnServerNode> = withContext(Dispatchers.IO) {
        failedNodeIds.clear()
        val rawCandidates = fetchLiveProxyCandidates()
        if (rawCandidates.isEmpty()) return@withContext emptyList()

        // Test top 3 candidates per country + top global candidates concurrently
        val testBatch = buildList {
            supportedCountries.forEach { spec ->
                addAll(rawCandidates.filter { it.countryCode == spec.code }.take(3))
            }
        }.distinctBy { "${it.host}:${it.port}" }.take(24)

        val verified = coroutineScope {
            testBatch.map { node ->
                async(Dispatchers.IO) {
                    val javaProxy = Proxy(
                        if (node.protocol.equals("SOCKS5", ignoreCase = true)) Proxy.Type.SOCKS else Proxy.Type.HTTP,
                        InetSocketAddress(node.host, node.port)
                    )
                    val info = probeCloudflareTrace(javaProxy)
                    if (info != null) {
                        node.copy(pingMs = info.latencyMs, reachable = true)
                    } else {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }.sortedBy { it.pingMs }

        cachedNodes = verified
        _nodesFlow.value = verified
        verified
    }

    private suspend fun fetchLiveProxyCandidates(): List<VpnServerNode> = coroutineScope {
        val countryCsv = supportedCountries.joinToString(",") { it.code }
        val geoNodeJob = async(Dispatchers.IO) {
            fetchGeoNodeProxies(supportedCountries.map { it.code }.toSet())
        }
        val proxyScrapeHttpJob = async(Dispatchers.IO) {
            fetchProxyScrape("http", countryCsv)
        }
        val proxyScrapeSocksJob = async(Dispatchers.IO) {
            fetchProxyScrape("socks5", countryCsv)
        }
        (geoNodeJob.await() + proxyScrapeHttpJob.await() + proxyScrapeSocksJob.await())
            .distinctBy { "${it.host}:${it.port}" }
    }

    private fun fetchGeoNodeProxies(allowedCountries: Set<String>): List<VpnServerNode> {
        return runCatching {
            val apiUrl = "https://proxylist.geonode.com/api/proxy-list?limit=80&page=1&sort_by=lastChecked&sort_type=desc&protocols=http%2Chttps%2Csocks5"
            val conn = (URL(apiUrl).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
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
                        val country = obj.optString("country").trim().uppercase()
                        val protocols = obj.optJSONArray("protocols")
                        val proto = protocols?.optString(0)?.trim()?.uppercase().orEmpty().ifBlank { "HTTP" }
                        if (ip.isNotBlank() && port in 1..65535 && country in allowedCountries) {
                            val spec = countryLookup[country] ?: continue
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

    private fun fetchProxyScrape(protocol: String, countryCsv: String): List<VpnServerNode> {
        return runCatching {
            val apiUrl = "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&proxy_format=protocolipport&format=json&protocol=$protocol&country=$countryCsv&timeout=3500"
            val conn = (URL(apiUrl).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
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
                        val country = obj.optJSONObject("ip_data")?.optString("countryCode")?.trim()?.uppercase().orEmpty()
                        val spec = countryLookup[country] ?: continue
                        if (ip.isNotBlank() && port in 1..65535) {
                            add(
                                VpnServerNode(
                                    id = "ps-$country-$ip-$port",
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
     * Ensures Live TV, Video Player, and ShreeSurf Browser work seamlessly even if the Browser tab was never opened.
     */
    fun syncTunnelFromSettings(context: Context, settings: NexusSettingsState) {
        refreshSystemVpnState(context)
        if (!settings.browserVpnEnabled) {
            syncWebViewProxy(enabled = false, mode = settings.browserVpnMode)
            return
        }
        if (settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY && _nodesFlow.value.isEmpty()) {
            refreshNodesAndConnect(context = context, settings = settings, autoConnectIfEnabled = true)
            return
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
    }

    /**
     * Discovers and pings live country relays on a shared manager scope, then connects the fastest match if enabled.
     */
    fun refreshNodesAndConnect(
        context: Context,
        settings: NexusSettingsState,
        autoConnectIfEnabled: Boolean = true,
        onCompleted: ((Boolean, VpnServerNode?) -> Unit)? = null
    ) {
        if (_isPingingFlow.value) return
        _isPingingFlow.value = true
        _statusTextFlow.value = "Pinging live relays..."
        activePingJob?.cancel()
        activePingJob = managerScope.launch {
            val measured = discoverAndPingCountryNodes()
            _isPingingFlow.value = false
            if (autoConnectIfEnabled && settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                val best = selectBestNodeForCountry(settings.browserVpnCountryCode, measured)
                val (ok, _) = syncWebViewProxy(
                    enabled = true,
                    mode = settings.browserVpnMode,
                    countryCode = settings.browserVpnCountryCode,
                    proxyHost = settings.browserVpnProxyHost,
                    proxyPort = settings.browserVpnProxyPort,
                    explicitNode = best
                )
                onCompleted?.invoke(ok, if (ok) activeRelayNode else null)
            } else if (!settings.browserVpnEnabled) {
                _statusTextFlow.value = if (measured.isNotEmpty()) "${measured.size} relays online" else "ShreeVPN Off"
                onCompleted?.invoke(false, null)
            } else {
                refreshSystemVpnState(context)
                onCompleted?.invoke(true, activeRelayNode)
            }
        }
    }

    /**
     * Rotates to the next healthy relay node in the selected region (or refreshes pool if exhausted).
     * Shared across Browser, Live TV, and Video Player for one-click geo-block & stall failover.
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
        while (cursor != null && depth < 8) {
            cursor.message?.let { messages += it }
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

        val isProxyTunnelError = vpnEnabled && (
            httpCode == 407 ||
                httpCode == 502 ||
                httpCode == 504 ||
                combinedText.contains("proxy") ||
                combinedText.contains("tunnel") ||
                (hasTimeoutOrConnectFailure && activeNode != null)
            )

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

    private fun probeCloudflareTrace(javaProxy: Proxy): VpnExitInfo? {
        val start = System.currentTimeMillis()
        return runCatching {
            val conn = (URL("https://cloudflare.com/cdn-cgi/trace").openConnection(javaProxy) as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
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
                val loc = map["loc"].orEmpty().uppercase()
                val colo = map["colo"].orEmpty().uppercase()
                val ms = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                if (ip.isBlank()) null
                else {
                    val spec = countryLookup[loc]
                    val label = if (spec != null) "${spec.flag} ${spec.name}" else loc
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
                    val errorBody = runCatching { conn.errorStream?.readBytes() }.getOrNull() ?: ByteArray(0)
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

        private fun openFollowingRedirects(dataSpec: DataSpec): HttpURLConnection {
            var currentUrl = dataSpec.uri.toString()
            var redirects = 0
            while (true) {
                val urlObj = URL(currentUrl)
                val targetProxy = if (isLocalOrLanHost(urlObj.host.orEmpty().lowercase())) {
                    Proxy.NO_PROXY
                } else {
                    proxy
                }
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
                val code = conn.responseCode
                val isRedirect = code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 ||
                    code == 308
                if (isRedirect && redirects < 6) {
                    val location = conn.getHeaderField("Location")?.trim()
                    if (!location.isNullOrBlank()) {
                        val resolved = URL(urlObj, location).toString()
                        conn.disconnect()
                        currentUrl = resolved
                        redirects++
                        continue
                    }
                }
                return conn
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
