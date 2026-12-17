package tv.shree.nexus.engine

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.wireguard.config.Config
import com.wireguard.crypto.Key
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.VpnExitInfo
import tv.shree.nexus.model.VpnServerNode
import java.io.ByteArrayInputStream
import java.io.File
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

// ShreeVPN Pro Engine powered by NexusVpnService + WireGuard GoBackend:
// - Auto / Fastest Mode: Zero-login Cloudflare WARP WireGuard keypair registration + local .conf persistence
// - Country Selector Mode (SG, JP, NL, DE, GB, US, CA, IN): Per-country .conf profiles + real ping checks + auto-failover to WARP
// - Per-app split tunneling: GoBackend enforces builder.addAllowedApplication(context.packageName) for this app ONLY
object BrowserVpnManager {

    data class CountrySpec(
        val code: String,
        val name: String,
        val flag: String
    )

    data class WireGuardStats(
        val rxBytes: Long,
        val txBytes: Long,
        val latestHandshakeEpochMs: Long,
        val endpoint: String
    )

    data class WireGuardConfigSummary(
        val endpoint: String,
        val host: String,
        val port: Int,
        val peerPublicKeyShort: String,
        val addressLabel: String,
        val splitTunnelPackage: String
    )

    data class TunnelUiState(
        val isConnected: Boolean = false,
        val statusText: String = "ShreeVPN Off",
        val activeEndpoint: String = "",
        val isFailoverWarp: Boolean = false
    )

    sealed class VpnSyncResult {
        data class Connected(val status: String, val node: VpnServerNode? = null) : VpnSyncResult()
        data class Disconnected(val status: String) : VpnSyncResult()
        data class PermissionRequired(val intent: Intent, val status: String = "Grant Android VPN permission") : VpnSyncResult()
        data class Error(val status: String) : VpnSyncResult()
    }

    private data class WarpProfile(
        val privateKey: String,
        val ipv4: String,
        val ipv6: String,
        val peerPublicKey: String,
        val defaultEndpoint: String,
        val savedConf: String
    )

    private data class WarpEdgeSpec(
        val id: String,
        val host: String,
        val port: Int,
        val label: String
    )

    private const val WARP_PREFS_NAME = "shree_wg_warp_profile"
    private const val COUNTRY_PREFS_NAME = "shree_wg_country_profiles"
    private const val WARP_CONF_FILENAME = "warp_wireguard.conf"
    private const val DEFAULT_WARP_PEER_PUBKEY = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="

    private val builtInWarpEdges = listOf(
        WarpEdgeSpec("wg-warp-192-1", "162.159.192.1", 2408, "Cloudflare WARP 1"),
        WarpEdgeSpec("wg-warp-193-1", "162.159.193.1", 2408, "Cloudflare WARP 2"),
        WarpEdgeSpec("wg-warp-195-1", "162.159.195.1", 2408, "Cloudflare WARP 3"),
        WarpEdgeSpec("wg-warp-192-6", "162.159.192.6", 2408, "Cloudflare WARP 4"),
        WarpEdgeSpec("wg-warp-engage", "engage.cloudflareclient.com", 2408, "Cloudflare WARP Anycast")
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
    private val tunnelMutex = Mutex()

    private val _tunnelStateFlow = MutableStateFlow(TunnelUiState())
    val tunnelStateFlow: StateFlow<TunnelUiState> = _tunnelStateFlow.asStateFlow()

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

    fun isWireGuardTunnelActive(): Boolean = NexusVpnService.isTunnelUp()

    fun prepareVpnPermission(context: Context): Intent? =
        runCatching { VpnService.prepare(context.applicationContext) }.getOrNull()

    fun isSystemVpnActive(context: Context): Boolean {
        if (isWireGuardTunnelActive()) return false
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val activeNet = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNet) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(false)
    }

    fun isProxyOverrideSupported(): Boolean {
        return runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        }.getOrDefault(false)
    }

    fun isWireGuardConfigText(raw: String): Boolean {
        val text = raw.trim()
        return text.contains("[Interface]", ignoreCase = true) &&
            text.contains("[Peer]", ignoreCase = true)
    }

    // Validate WireGuard .conf syntax and inspect resolved endpoint + app-only split tunnel package
    fun validateWireGuardConfig(context: Context, rawConf: String): Result<WireGuardConfigSummary> {
        return runCatching {
            val appCtx = context.applicationContext
            val parsed = NexusVpnService.parseWithAppSplitTunneling(appCtx, rawConf)
            val peer = parsed.peers.firstOrNull()
                ?: throw IllegalArgumentException("WireGuard config must define at least one [Peer]")
            val ep = peer.endpoint.orElse(null)
            val endpointStr = ep?.toString() ?: "dynamic"
            val host = ep?.host ?: ""
            val port = ep?.port ?: 51820
            val pubShort = peer.publicKey.toBase64().take(10) + "…"
            val addr = parsed.`interface`.addresses.joinToString(", ") { it.toString() }.ifBlank { "auto" }
            WireGuardConfigSummary(
                endpoint = endpointStr,
                host = host,
                port = port,
                peerPublicKeyShort = pubShort,
                addressLabel = addr,
                splitTunnelPackage = appCtx.packageName
            )
        }
    }

    // Save/read/remove user-imported WireGuard .conf profiles per country code (SG, JP, NL, DE, GB, US, CA, IN)
    fun saveCountryWireGuardConfig(context: Context, countryCode: String, rawConf: String): Result<WireGuardConfigSummary> {
        val code = countryCode.trim().uppercase()
        if (code !in countryLookup) {
            return Result.failure(IllegalArgumentException("Unsupported country code: $code"))
        }
        val check = validateWireGuardConfig(context, rawConf)
        if (check.isFailure) return check
        context.applicationContext
            .getSharedPreferences(COUNTRY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("wg_conf_$code", rawConf.trim())
            .apply()
        return check
    }

    fun getCountryWireGuardConfig(context: Context, countryCode: String): String {
        val code = countryCode.trim().uppercase()
        if (code.isBlank() || code == "AUTO") return ""
        return context.applicationContext
            .getSharedPreferences(COUNTRY_PREFS_NAME, Context.MODE_PRIVATE)
            .getString("wg_conf_$code", "")
            .orEmpty()
    }

    fun clearCountryWireGuardConfig(context: Context, countryCode: String) {
        val code = countryCode.trim().uppercase()
        context.applicationContext
            .getSharedPreferences(COUNTRY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("wg_conf_$code")
            .apply()
    }

    fun getConfiguredCountryCodes(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(COUNTRY_PREFS_NAME, Context.MODE_PRIVATE)
        return supportedCountries.mapNotNull { spec ->
            val saved = prefs.getString("wg_conf_${spec.code}", "").orEmpty()
            if (isWireGuardConfigText(saved)) spec.code else null
        }.toSet()
    }

    // Called by NexusVpnService when notification "Disconnect" button or Android OS onRevoke() stops the tunnel
    internal fun onServiceTunnelStopped(reason: String) {
        activeRelayNode = null
        _tunnelStateFlow.value = TunnelUiState(
            isConnected = false,
            statusText = reason,
            activeEndpoint = "",
            isFailoverWarp = false
        )
    }

    // Probe real WireGuard endpoints: user country .conf servers + built-in Cloudflare WARP Anycast edges
    suspend fun discoverAndPingCountryNodes(context: Context? = null): List<VpnServerNode> = withContext(Dispatchers.IO) {
        failedNodeIds.clear()
        val traceInfo = probeCloudflareTrace(Proxy.NO_PROXY)
        val baseTraceLatency = traceInfo?.latencyMs ?: -1

        val countryNodesFuture = async(Dispatchers.IO) {
            if (context == null) return@async emptyList<VpnServerNode>()
            supportedCountries.map { spec ->
                async(Dispatchers.IO) {
                    val conf = getCountryWireGuardConfig(context, spec.code)
                    if (!isWireGuardConfigText(conf)) return@async null
                    val summary = validateWireGuardConfig(context, conf).getOrNull() ?: return@async null
                    val ping = if (summary.host.isNotBlank()) measureEndpointLatencyMs(summary.host, -1) else -1
                    VpnServerNode(
                        id = "wg-country-${spec.code}",
                        countryCode = spec.code,
                        countryName = spec.name,
                        flag = spec.flag,
                        host = summary.host,
                        port = summary.port,
                        protocol = "WG",
                        pingMs = ping,
                        reachable = ping > 0,
                        endpoint = summary.endpoint,
                        publicKey = summary.peerPublicKeyShort
                    )
                }
            }.awaitAll().filterNotNull()
        }

        val warpNodesFuture = async(Dispatchers.IO) {
            builtInWarpEdges.map { edge ->
                async(Dispatchers.IO) {
                    val rtt = measureEndpointLatencyMs(edge.host, baseTraceLatency)
                    val warpCountryCode = traceInfo?.countryCode?.takeIf { it in countryLookup } ?: "AUTO"
                    val spec = countryLookup[warpCountryCode]
                    VpnServerNode(
                        id = edge.id,
                        countryCode = "AUTO",
                        countryName = spec?.let { "WARP (${it.name})" } ?: edge.label,
                        flag = spec?.flag ?: "\uD83D\uDEE1\uFE0F",
                        host = edge.host,
                        port = edge.port,
                        protocol = "WG",
                        pingMs = rtt,
                        reachable = rtt > 0,
                        endpoint = "${edge.host}:${edge.port}",
                        publicKey = DEFAULT_WARP_PEER_PUBKEY,
                        colo = traceInfo?.locationLabel.orEmpty()
                    )
                }
            }.awaitAll()
        }

        val allMeasured = (countryNodesFuture.await() + warpNodesFuture.await())
            .filter { it.reachable }
            .sortedBy { it.pingMs }

        cachedNodes = allMeasured
        allMeasured
    }

    private fun measureEndpointLatencyMs(host: String, fallbackTraceMs: Int): Int {
        val start = System.currentTimeMillis()
        val resolved = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return -1
        val tcpRtt = runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(resolved, 443), 1400)
            }
            (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        }.recoverCatching { err ->
            if (err is ConnectException) {
                (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
            } else {
                -1
            }
        }.getOrDefault(-1)

        if (tcpRtt > 0) return tcpRtt
        return if (fallbackTraceMs > 0) fallbackTraceMs else -1
    }

    fun selectBestNodeForCountry(countryCode: String, nodes: List<VpnServerNode> = cachedNodes): VpnServerNode? {
        val pool = nodes.filter { it.reachable && it.id !in failedNodeIds }
        if (pool.isEmpty()) return null
        return if (countryCode.equals("AUTO", ignoreCase = true)) {
            pool.filter { it.countryCode == "AUTO" }.minByOrNull { it.pingMs } ?: pool.minByOrNull { it.pingMs }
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
     * Synchronizes WireGuard VpnService (via NexusVpnService + GoBackend) with strict per-app split tunneling.
     * - AUTO_COUNTRY ("AUTO"): Zero-login Cloudflare WARP WireGuard profile
     * - AUTO_COUNTRY (SG/JP/NL/DE/GB/US/CA/IN): Uses country .conf if present, with automatic failover to WARP on failure
     * - CUSTOM_PROXY: Uses custom WireGuard .conf if present, else falls back cleanly to local Orbot HTTP/SOCKS5 relay
     */
    suspend fun syncVpnTunnel(
        context: Context,
        enabled: Boolean,
        mode: BrowserVpnMode,
        countryCode: String = "AUTO",
        proxyHost: String = "",
        proxyPort: Int = 8118,
        wireGuardConfigText: String = "",
        explicitNode: VpnServerNode? = null
    ): VpnSyncResult = withContext(Dispatchers.IO) {
        tunnelMutex.withLock {
            val appContext = context.applicationContext

            if (!enabled) {
                NexusVpnService.stopTunnel(appContext)
                clearWebViewProxyOverride()
                activeRelayNode = null
                _tunnelStateFlow.value = TunnelUiState(isConnected = false, statusText = "ShreeVPN Off")
                return@withLock VpnSyncResult.Disconnected("ShreeVPN Off")
            }

            when (mode) {
                BrowserVpnMode.AUTO_COUNTRY -> {
                    val prepareIntent = prepareVpnPermission(appContext)
                    if (prepareIntent != null) {
                        _tunnelStateFlow.value = TunnelUiState(isConnected = false, statusText = "Grant Android VPN permission")
                        return@withLock VpnSyncResult.PermissionRequired(
                            intent = prepareIntent,
                            status = "Grant Android VPN permission to connect"
                        )
                    }

                    clearWebViewProxyOverride()
                    val normalizedCode = countryCode.trim().uppercase().ifBlank { "AUTO" }
                    val countrySpec = countryLookup[normalizedCode]

                    // 1. Country Selector Mode: Try user-imported/live WireGuard .conf for selected country first
                    if (normalizedCode != "AUTO" && countrySpec != null) {
                        val countryConf = getCountryWireGuardConfig(appContext, normalizedCode)
                        if (isWireGuardConfigText(countryConf)) {
                            val summary = validateWireGuardConfig(appContext, countryConf).getOrNull()
                            val countryNode = explicitNode?.takeIf { it.countryCode == normalizedCode }
                                ?: cachedNodes.firstOrNull { it.countryCode == normalizedCode && it.reachable }
                                ?: VpnServerNode(
                                    id = "wg-country-$normalizedCode",
                                    countryCode = normalizedCode,
                                    countryName = countrySpec.name,
                                    flag = countrySpec.flag,
                                    host = summary?.host.orEmpty(),
                                    port = summary?.port ?: 51820,
                                    protocol = "WG",
                                    pingMs = if (!summary?.host.isNullOrBlank()) measureEndpointLatencyMs(summary!!.host, -1) else -1,
                                    reachable = true,
                                    endpoint = summary?.endpoint.orEmpty()
                                )

                            if (summary != null && (countryNode.pingMs > 0 || summary.host.isBlank())) {
                                val startRes = NexusVpnService.startTunnel(
                                    context = appContext,
                                    wgQuickConf = countryConf,
                                    label = "WireGuard • ${countrySpec.flag} ${countrySpec.name}",
                                    endpoint = summary.endpoint,
                                    signature = "COUNTRY|$normalizedCode|${countryConf.hashCode()}"
                                )
                                if (startRes is NexusVpnService.ServiceCommandResult.Started) {
                                    activeRelayNode = countryNode
                                    val status = buildString {
                                        append("WireGuard • ${countrySpec.flag} ${countrySpec.name}")
                                        if (countryNode.pingMs > 0) append(" (${countryNode.pingMs}ms)")
                                    }
                                    _tunnelStateFlow.value = TunnelUiState(
                                        isConnected = true,
                                        statusText = status,
                                        activeEndpoint = summary.endpoint,
                                        isFailoverWarp = false
                                    )
                                    return@withLock VpnSyncResult.Connected(status, countryNode)
                                }
                            }
                            // Country node unreachable or tunnel failed -> automatic failover to Cloudflare WARP below
                            return@withLock connectCloudflareWarp(
                                appContext = appContext,
                                explicitNode = explicitNode?.takeIf { it.countryCode == "AUTO" },
                                failoverBanner = "${countrySpec.flag} ${countrySpec.name} unavailable — failover to WARP"
                            )
                        } else {
                            // No custom .conf imported for this country -> automatic failover to Cloudflare WARP
                            return@withLock connectCloudflareWarp(
                                appContext = appContext,
                                explicitNode = explicitNode?.takeIf { it.countryCode == "AUTO" },
                                failoverBanner = "WARP Failover (${countrySpec.flag} ${countrySpec.name} has no .conf)"
                            )
                        }
                    }

                    // 2. Auto / Fastest Mode: Zero-login Cloudflare WARP WireGuard
                    return@withLock connectCloudflareWarp(
                        appContext = appContext,
                        explicitNode = explicitNode
                    )
                }

                BrowserVpnMode.CUSTOM_PROXY -> {
                    val trimmedConf = wireGuardConfigText.trim()
                    if (isWireGuardConfigText(trimmedConf)) {
                        val prepareIntent = prepareVpnPermission(appContext)
                        if (prepareIntent != null) {
                            return@withLock VpnSyncResult.PermissionRequired(
                                intent = prepareIntent,
                                status = "Grant Android VPN permission for WireGuard .conf"
                            )
                        }
                        clearWebViewProxyOverride()
                        val summary = validateWireGuardConfig(appContext, trimmedConf).getOrElse { err ->
                            return@withLock VpnSyncResult.Error("Invalid WireGuard .conf: ${err.message ?: "parse error"}")
                        }
                        val startRes = NexusVpnService.startTunnel(
                            context = appContext,
                            wgQuickConf = trimmedConf,
                            label = "WireGuard Custom",
                            endpoint = summary.endpoint,
                            signature = "CUSTOM_CONF|${trimmedConf.hashCode()}"
                        )
                        return@withLock when (startRes) {
                            is NexusVpnService.ServiceCommandResult.Started -> {
                                activeRelayNode = null
                                val status = "WireGuard Custom • ${summary.endpoint}"
                                _tunnelStateFlow.value = TunnelUiState(
                                    isConnected = true,
                                    statusText = status,
                                    activeEndpoint = summary.endpoint,
                                    isFailoverWarp = false
                                )
                                VpnSyncResult.Connected(status)
                            }
                            is NexusVpnService.ServiceCommandResult.Failed -> {
                                val rePrompt = prepareVpnPermission(appContext)
                                if (rePrompt != null) {
                                    VpnSyncResult.PermissionRequired(rePrompt, "Grant Android VPN permission")
                                } else {
                                    VpnSyncResult.Error("WireGuard error: ${startRes.error}")
                                }
                            }
                            is NexusVpnService.ServiceCommandResult.Stopped -> VpnSyncResult.Disconnected(startRes.reason)
                        }
                    }

                    // Local Orbot HTTP/SOCKS5 proxy fallback when no WireGuard .conf is specified
                    NexusVpnService.stopTunnel(appContext)
                    activeRelayNode = null
                    val endpoint = parseCustomProxyEndpoint(proxyHost, proxyPort)
                        ?: return@withLock VpnSyncResult.Error("Paste WireGuard .conf or enter proxy host & port")
                    if (!isProxyOverrideSupported()) {
                        return@withLock VpnSyncResult.Error("WebView Proxy Override unsupported — paste WireGuard .conf")
                    }
                    val proxyRes = applyWebViewProxyOverride(endpoint.webViewRule)
                    return@withLock if (proxyRes.isSuccess) {
                        val status = "Local Relay: ${endpoint.webViewRule}"
                        _tunnelStateFlow.value = TunnelUiState(isConnected = true, statusText = status, activeEndpoint = endpoint.webViewRule)
                        VpnSyncResult.Connected(status)
                    } else {
                        VpnSyncResult.Error("Proxy error: ${proxyRes.exceptionOrNull()?.message ?: "failed"}")
                    }
                }

                BrowserVpnMode.SYSTEM_VPN -> {
                    NexusVpnService.stopTunnel(appContext)
                    clearWebViewProxyOverride()
                    activeRelayNode = null
                    _tunnelStateFlow.value = TunnelUiState(isConnected = false, statusText = "Routing via Android System VPN")
                    return@withLock VpnSyncResult.Connected("Routing via Android System VPN")
                }
            }
        }
    }

    private suspend fun connectCloudflareWarp(
        appContext: Context,
        explicitNode: VpnServerNode? = null,
        failoverBanner: String? = null
    ): VpnSyncResult {
        val chosen = explicitNode
            ?: selectBestNodeForCountry("AUTO")
            ?: defaultFallbackWarpNode()
        val warpProfile = ensureWarpProfile(appContext)
            ?: return VpnSyncResult.Error("Cloudflare WARP registration failed — check internet or import .conf")

        val endpointStr = chosen.endpoint.ifBlank { warpProfile.defaultEndpoint }
        val wgQuickConf = buildWarpWgQuickConfig(warpProfile, endpointStr)
        val label = if (failoverBanner != null) "Cloudflare WARP (Failover)" else "Cloudflare WARP"

        val startRes = NexusVpnService.startTunnel(
            context = appContext,
            wgQuickConf = wgQuickConf,
            label = label,
            endpoint = endpointStr,
            signature = "WARP|$endpointStr|${warpProfile.ipv4}"
        )

        return when (startRes) {
            is NexusVpnService.ServiceCommandResult.Started -> {
                activeRelayNode = chosen
                val status = failoverBanner ?: buildString {
                    append("WireGuard WARP")
                    if (chosen.pingMs > 0) append(" (${chosen.pingMs}ms)")
                }
                _tunnelStateFlow.value = TunnelUiState(
                    isConnected = true,
                    statusText = status,
                    activeEndpoint = endpointStr,
                    isFailoverWarp = failoverBanner != null
                )
                VpnSyncResult.Connected(status, chosen)
            }
            is NexusVpnService.ServiceCommandResult.Failed -> {
                val rePrompt = prepareVpnPermission(appContext)
                if (rePrompt != null) {
                    VpnSyncResult.PermissionRequired(rePrompt, "Grant Android VPN permission")
                } else {
                    _tunnelStateFlow.value = TunnelUiState(isConnected = false, statusText = "WireGuard error: ${startRes.error}")
                    VpnSyncResult.Error("WireGuard error: ${startRes.error}")
                }
            }
            is NexusVpnService.ServiceCommandResult.Stopped -> {
                _tunnelStateFlow.value = TunnelUiState(isConnected = false, statusText = startRes.reason)
                VpnSyncResult.Disconnected(startRes.reason)
            }
        }
    }

    fun getTunnelStats(context: Context): WireGuardStats? {
        val stats = NexusVpnService.getStatistics(context) ?: return null
        val latestHandshake = stats.peers()
            .mapNotNull { key -> stats.peer(key)?.latestHandshakeEpochMillis() }
            .maxOrNull() ?: 0L
        return WireGuardStats(
            rxBytes = stats.totalRx(),
            txBytes = stats.totalTx(),
            latestHandshakeEpochMs = latestHandshake,
            endpoint = NexusVpnService.activeEndpoint
        )
    }

    suspend fun disconnectTunnel(context: Context) = withContext(Dispatchers.IO) {
        tunnelMutex.withLock {
            NexusVpnService.stopTunnel(context.applicationContext)
            clearWebViewProxyOverride()
            activeRelayNode = null
            _tunnelStateFlow.value = TunnelUiState(isConnected = false, statusText = "ShreeVPN Off")
        }
    }

    private fun buildWarpWgQuickConfig(profile: WarpProfile, endpointHostPort: String): String {
        val addressLine = if (profile.ipv6.isNotBlank()) "${profile.ipv4}/32, ${profile.ipv6}/128" else "${profile.ipv4}/32"
        val allowedIpsLine = if (profile.ipv6.isNotBlank()) "0.0.0.0/0, ::/0" else "0.0.0.0/0"
        return """
            [Interface]
            PrivateKey = ${profile.privateKey}
            Address = $addressLine
            DNS = 1.1.1.1, 1.0.0.1
            MTU = 1280

            [Peer]
            PublicKey = ${profile.peerPublicKey}
            AllowedIPs = $allowedIpsLine
            Endpoint = $endpointHostPort
            PersistentKeepalive = 25
        """.trimIndent()
    }

    private fun defaultFallbackWarpNode(): VpnServerNode {
        val first = builtInWarpEdges.first()
        return VpnServerNode(
            id = first.id,
            countryCode = "AUTO",
            countryName = first.label,
            flag = "\uD83D\uDEE1\uFE0F",
            host = first.host,
            port = first.port,
            protocol = "WG",
            pingMs = -1,
            reachable = true,
            endpoint = "${first.host}:${first.port}",
            publicKey = DEFAULT_WARP_PEER_PUBKEY
        )
    }

    // Load cached Cloudflare WARP WireGuard profile or register a new Curve25519 keypair and persist .conf locally
    private fun ensureWarpProfile(appContext: Context): WarpProfile? {
        val prefs = appContext.getSharedPreferences(WARP_PREFS_NAME, Context.MODE_PRIVATE)
        val savedPriv = prefs.getString("private_key", null).orEmpty()
        val savedV4 = prefs.getString("ipv4", null).orEmpty()
        val savedV6 = prefs.getString("ipv6", null).orEmpty()
        val savedPeerPub = prefs.getString("peer_pubkey", null).orEmpty()
        val savedEndpoint = prefs.getString("endpoint", null).orEmpty()
        val savedConf = prefs.getString("wg_conf", null).orEmpty()

        if (savedPriv.isNotBlank() && savedV4.isNotBlank() && savedPeerPub.isNotBlank()) {
            val validKey = runCatching { Key.fromBase64(savedPriv) }.isSuccess
            if (validKey) {
                return WarpProfile(
                    privateKey = savedPriv,
                    ipv4 = savedV4,
                    ipv6 = savedV6,
                    peerPublicKey = savedPeerPub,
                    defaultEndpoint = savedEndpoint.ifBlank { "162.159.192.1:2408" },
                    savedConf = savedConf
                )
            }
        }

        val keyPair = KeyPair()
        val privateB64 = keyPair.privateKey.toBase64()
        val publicB64 = keyPair.publicKey.toBase64()

        return runCatching {
            val payload = JSONObject().apply {
                put("key", publicB64)
                put("install_id", "")
                put("fcm_token", "")
                put("tos", Instant.now().toString())
                put("model", "Android TV")
                put("type", "Android")
                put("locale", "en_US")
            }.toString()

            val conn = (URL("https://api.cloudflareclient.com/v0a2158/reg").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 7000
                readTimeout = 7000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", "okhttp/3.12.1")
                setRequestProperty("CF-Client-Version", "a-6.10-2158")
            }
            try {
                conn.outputStream.use { os ->
                    os.write(payload.toByteArray(StandardCharsets.UTF_8))
                }
                if (conn.responseCode !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val cfg = root.optJSONObject("config") ?: return@runCatching null
                val addresses = cfg.optJSONObject("interface")?.optJSONObject("addresses")
                val ipv4 = addresses?.optString("v4")?.trim().orEmpty().ifBlank { "172.16.0.2" }
                val ipv6 = addresses?.optString("v6")?.trim().orEmpty()
                val peer = cfg.optJSONArray("peers")?.optJSONObject(0)
                val peerPub = peer?.optString("public_key")?.trim().orEmpty().ifBlank { DEFAULT_WARP_PEER_PUBKEY }
                val epObj = peer?.optJSONObject("endpoint")
                val epV4 = epObj?.optString("v4")?.trim().orEmpty()
                val epHost = epObj?.optString("host")?.trim().orEmpty()
                val resolvedEp = when {
                    epV4.contains(":") -> epV4
                    epHost.contains(":") -> epHost
                    else -> "162.159.192.1:2408"
                }

                val profile = WarpProfile(
                    privateKey = privateB64,
                    ipv4 = ipv4,
                    ipv6 = ipv6,
                    peerPublicKey = peerPub,
                    defaultEndpoint = resolvedEp,
                    savedConf = ""
                )
                val generatedConf = buildWarpWgQuickConfig(profile, resolvedEp)

                prefs.edit()
                    .putString("private_key", privateB64)
                    .putString("ipv4", ipv4)
                    .putString("ipv6", ipv6)
                    .putString("peer_pubkey", peerPub)
                    .putString("endpoint", resolvedEp)
                    .putString("wg_conf", generatedConf)
                    .apply()

                runCatching {
                    File(appContext.filesDir, WARP_CONF_FILENAME).writeText(generatedConf, StandardCharsets.UTF_8)
                }

                profile.copy(savedConf = generatedConf)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun clearWebViewProxyOverride() {
        if (!isProxyOverrideSupported()) return
        mainLooperHandler.post {
            runCatching {
                ProxyController.getInstance().clearProxyOverride(mainThreadExecutor) {}
            }
        }
    }

    private fun applyWebViewProxyOverride(rule: String): Result<Unit> {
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
        }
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

    // Verify real public Exit IP & Country via Cloudflare trace (automatically traverses WireGuard VpnService when active)
    suspend fun verifyExitIp(
        useTunnel: Boolean,
        mode: BrowserVpnMode,
        customHost: String = "",
        customPort: Int = 8118,
        wireGuardConfigText: String = ""
    ): VpnExitInfo? = withContext(Dispatchers.IO) {
        val usingWg = useTunnel && (
            mode == BrowserVpnMode.AUTO_COUNTRY ||
                (mode == BrowserVpnMode.CUSTOM_PROXY && isWireGuardConfigText(wireGuardConfigText))
            )
        val javaProxy: Proxy = when {
            !useTunnel || mode == BrowserVpnMode.SYSTEM_VPN || usingWg -> Proxy.NO_PROXY
            mode == BrowserVpnMode.CUSTOM_PROXY -> {
                val endpoint = parseCustomProxyEndpoint(customHost, customPort) ?: return@withContext null
                Proxy(
                    if (endpoint.isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP,
                    InetSocketAddress(endpoint.host, endpoint.port)
                )
            }
            else -> Proxy.NO_PROXY
        }
        val probed = probeCloudflareTrace(javaProxy) ?: return@withContext null
        val tunnelActive = if (usingWg) isWireGuardTunnelActive() else (javaProxy != Proxy.NO_PROXY)
        probed.copy(viaTunnel = tunnelActive)
    }

    private fun probeCloudflareTrace(javaProxy: Proxy): VpnExitInfo? {
        val start = System.currentTimeMillis()
        return runCatching {
            val conn = (URL("https://cloudflare.com/cdn-cgi/trace").openConnection(javaProxy) as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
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
                val warpFlag = map["warp"].orEmpty()
                val ms = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                if (ip.isBlank()) null
                else {
                    val spec = countryLookup[loc]
                    val label = buildString {
                        append(spec?.let { "${it.flag} ${it.name}" } ?: loc.ifBlank { "Edge" })
                        if (colo.isNotBlank()) append(" ($colo)")
                        if (warpFlag.equals("on", ignoreCase = true) || warpFlag.equals("plus", ignoreCase = true)) {
                            append(" • WARP")
                        }
                    }
                    VpnExitInfo(
                        ip = ip,
                        countryCode = loc.ifBlank { "??" },
                        locationLabel = label,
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
}
