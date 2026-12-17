package tv.shree.nexus.engine

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserHistoryItem
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.VpnServerNode
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.RightPanelTab
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Represents a long-pressed link or image target captured from the live WebView DOM. */
data class SurfContextTarget(
    val linkUrl: String = "",
    val imageUrl: String = "",
    val label: String = ""
)

/**
 * Centralized browser engine controller for ShreeSurf.
 * Manages WebView tab pooling, ShreeShield request/DOM blocking, StreamRadar stream capture,
 * Telegram Web progressive streaming, Android DownloadManager integration, interactive element
 * picking, and ShreeVPN ProxyController routing.
 */
@Stable
class ShreeSurfSession(
    private val context: Context,
    private val store: NexusStore,
    private val scope: CoroutineScope,
    private val focusManager: FocusManager,
    private val isTvDevice: Boolean
) {
    val mainHandler = Handler(Looper.getMainLooper())

    // Multi-tab state capped cleanly between 1 and 3 tabs to keep Android TV RAM usage low.
    var tabs by mutableStateOf(listOf(BrowserTab()))
    var activeTabId by mutableStateOf(tabs.first().id)
    val activeTab: BrowserTab get() = tabs.find { it.id == activeTabId } ?: tabs.first()
    val isStartPage: Boolean get() = activeTab.url == BrowserTab.START_PAGE_URL

    // WebView pool, pending deferred navigations, and active network probe tracking.
    val tabWebViews = mutableStateMapOf<String, WebView>()
    private val tabDocStartHandlers = mutableStateMapOf<String, MutableList<ScriptHandler>>()
    private val pendingLoadUrls = ConcurrentHashMap<String, String>()
    private val initiatedLoadUrls = ConcurrentHashMap<String, String>()
    private val activePopupInspectors = AtomicInteger(0)
    private val activePopupWebViews = Collections.synchronizedSet(HashSet<WebView>())
    private val activeProbeJobs = Collections.synchronizedList(mutableListOf<Job>())
    val activeWebView: WebView? get() = tabWebViews[activeTabId]

    private val docStartSupported: Boolean = runCatching {
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    }.getOrDefault(false)

    // Address bar, navigation button enablement, host identity, and page load error state.
    var urlInput by mutableStateOf("")
    var isAddressBarFocused by mutableStateOf(false)
    var isClearBtnFocused by mutableStateOf(false)
    var pageProgress by mutableIntStateOf(100)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var currentHost by mutableStateOf("")
    var loadErrorMessage by mutableStateOf<String?>(null)

    // Browsing history, ShreeShield counters, and per-host pause controls.
    var historyItems by mutableStateOf<List<BrowserHistoryItem>>(store.getBrowserHistory())
    var sessionBlockedCount by mutableIntStateOf(0)
    private val pendingBlockedFlush = AtomicInteger(0)
    private val sessionBlockedAtomic = AtomicInteger(0)
    private val pendingBlockUiUpdate = AtomicBoolean(false)
    var lifetimeBlockedCount by mutableIntStateOf(store.getTotalBlockedCount())
    var lifetimeStreamsCount by mutableIntStateOf(store.getTotalStreamsCaptured())
    var customBlockVersion by mutableIntStateOf(0)
    var pausedShieldHosts by mutableStateOf(store.getPausedShieldHosts())
    val isCurrentSitePaused: Boolean
        get() {
            val clean = currentHost.lowercase(Locale.US).removePrefix("www.")
            return clean.isNotBlank() && clean in pausedShieldHosts
        }
    val customBlockedCountForHost: Int
        get() = store.getBlockedSelectors(currentHost).size

    // StreamRadar captured media list and side-drawer coordination.
    var detectedMedia by mutableStateOf<List<DetectedMedia>>(emptyList())
    private val probedUrls = Collections.synchronizedSet(HashSet<String>())
    private val expandedHlsUrls = Collections.synchronizedSet(HashSet<String>())
    var pageHasVideoTag by mutableStateOf(false)
    var userDismissedSnifferOnPage by mutableStateOf(false)
    var isRightPanelExpanded by mutableStateOf(false)
    var activeRightTab by mutableStateOf(RightPanelTab.STREAM_RADAR)

    // Modal visibility states for VPN, History, Phone QR input, Filter settings, and popup prompts.
    var showVpnPanel by mutableStateOf(false)
    var showHistoryDialog by mutableStateOf(false)
    var showQrDialog by mutableStateOf(false)
    var qrDialogMode by mutableStateOf(QrRemoteInputMode.BROWSER_URL)
    var showShieldSettingsDialog by mutableStateOf(false)
    var blockedPopupPrompt by mutableStateOf<Pair<String, String>?>(null)

    // ShreeVPN Pro WireGuard tunnel telemetry, Android VpnService consent nonce, and external VPN detection.
    var isSystemVpnActive by mutableStateOf(BrowserVpnManager.isSystemVpnActive(context))
    var vpnNodes by mutableStateOf(BrowserVpnManager.cachedNodes)
    var isPingingVpnNodes by mutableStateOf(false)
    var activeVpnNode by mutableStateOf(BrowserVpnManager.activeRelayNode)
    var vpnStatusText by mutableStateOf("ShreeVPN Off")
    var hasSyncedInitialProxy by mutableStateOf(false)
    var vpnPermissionNonce by mutableIntStateOf(0)
    @Volatile var onRequestVpnPermission: (Intent) -> Unit = {}
    var lastAppliedDesktopMode by mutableStateOf(true)

    // Interactive element picker, context menus, HTML5 fullscreen video, and Telegram blob saves.
    var pickerSelector by mutableStateOf("")
    var pickerTagLabel by mutableStateOf("")
    var pickerMatchCount by mutableIntStateOf(0)
    var pickerCanExpand by mutableStateOf(false)
    var pickerCanShrink by mutableStateOf(false)
    var contextMenuTarget by mutableStateOf<SurfContextTarget?>(null)
    var fullscreenVideoView by mutableStateOf<View?>(null)
    var fullscreenViewCallback by mutableStateOf<WebChromeClient.CustomViewCallback?>(null)
    var savedLocalFileBanner by mutableStateOf<Pair<String, String>?>(null)
    private val activeBlobStreams = ConcurrentHashMap<String, Pair<File, FileOutputStream>>()

    // Volatile mirrors keep background WebViewClient threads synchronized with latest Compose settings.
    @Volatile var latestSettings: NexusSettingsState = NexusSettingsState()
    @Volatile var latestOnUpdateSettings: (NexusSettingsState) -> Unit = {}
    @Volatile var latestPendingRecapture: PendingRecaptureRequest? = null
    @Volatile var latestOnRecaptureCompleted: (PendingRecaptureRequest, DetectedMedia) -> Unit = { _, _ -> }

    private val webIoState = object {
        @Volatile var shieldEnabled: Boolean = true
        @Volatile var aggressiveAdBlock: Boolean = false
        @Volatile var popupBlockEnabled: Boolean = true
        @Volatile var blockThirdPartyRedirects: Boolean = true
        @Volatile var vpnEnabled: Boolean = false
        @Volatile var pausedHosts: Set<String> = emptySet()
        @Volatile var currentHost: String = ""
        @Volatile var activeUrl: String = BrowserTab.START_PAGE_URL
        @Volatile var activeTitle: String = "ShreeSurf Start"
        @Volatile var desktopUserAgent: Boolean = true
        @Volatile var isChallengePage: Boolean = false

        // Checks whether ShreeShield is temporarily paused for the given host domain.
        fun isHostPaused(host: String?): Boolean {
            val clean = host.orEmpty().lowercase(Locale.US).removePrefix("www.")
            return clean.isNotBlank() && clean in pausedHosts
        }
    }

    // Mirrors latest immutable Compose parameters into thread-safe volatile state for WebView callbacks.
    fun syncComposeState(
        settings: NexusSettingsState,
        onUpdateSettings: (NexusSettingsState) -> Unit,
        pendingRecapture: PendingRecaptureRequest?,
        onRecaptureCompleted: (PendingRecaptureRequest, DetectedMedia) -> Unit
    ) {
        latestSettings = settings
        latestOnUpdateSettings = onUpdateSettings
        latestPendingRecapture = pendingRecapture
        latestOnRecaptureCompleted = onRecaptureCompleted

        webIoState.shieldEnabled = settings.shieldEnabled
        webIoState.aggressiveAdBlock = settings.aggressiveAdBlock
        webIoState.popupBlockEnabled = settings.popupBlockEnabled
        webIoState.blockThirdPartyRedirects = settings.browserBlockThirdPartyRedirects
        webIoState.vpnEnabled = settings.browserVpnEnabled
        webIoState.pausedHosts = pausedShieldHosts
        if (currentHost.isNotBlank()) webIoState.currentHost = currentHost
        webIoState.activeUrl = activeTab.url
        webIoState.activeTitle = activeTab.title
        webIoState.desktopUserAgent = settings.desktopUserAgent
    }

    // Resolves the currently active Desktop or Mobile User-Agent string.
    fun currentResolvedUa(): String =
        ShreeSurfCoreEngine.resolveUserAgent(context, latestSettings.desktopUserAgent)

    // Persists buffered ad-block increments to permanent storage without hitting disk on every request.
    fun flushBlockedStats() {
        val delta = pendingBlockedFlush.getAndSet(0)
        if (delta > 0) {
            lifetimeBlockedCount = store.incrementTotalBlocked(delta)
        }
    }

    // Increments session/lifetime ad-block counts and batches UI state updates at 250ms cadence.
    fun recordBlock() {
        pendingBlockedFlush.incrementAndGet()
        sessionBlockedAtomic.incrementAndGet()
        if (pendingBlockUiUpdate.compareAndSet(false, true)) {
            mainHandler.postDelayed({
                pendingBlockUiUpdate.set(false)
                val latest = sessionBlockedAtomic.get()
                if (sessionBlockedCount != latest) {
                    sessionBlockedCount = latest
                }
            }, 250L)
        }
    }

    // Refreshes Back/Forward button states from the active WebView history stack.
    fun syncNavButtons(wv: WebView? = tabWebViews[activeTabId]) {
        canGoBack = wv?.canGoBack() == true
        canGoForward = wv?.canGoForward() == true
    }

    // Cancels all ongoing background HLS/stream inspection coroutines when navigating away.
    fun cancelActiveMediaProbes() {
        synchronized(activeProbeJobs) {
            activeProbeJobs.forEach { it.cancel() }
            activeProbeJobs.clear()
        }
    }

    // Launches and tracks a background IO coroutine for media sniffing so tab switches clean it up.
    private fun launchTrackedMediaProbe(block: suspend CoroutineScope.() -> Unit) {
        val job = scope.launch(Dispatchers.IO, block = block)
        activeProbeJobs.add(job)
        job.invokeOnCompletion { activeProbeJobs.remove(job) }
    }

    // Clears previous page sniffer matches and error cards before loading a new URL.
    fun resetSnifferForNewNavigation() {
        cancelActiveMediaProbes()
        detectedMedia = emptyList()
        probedUrls.clear()
        expandedHlsUrls.clear()
        pageHasVideoTag = false
        loadErrorMessage = null
        userDismissedSnifferOnPage = false
        if (activeRightTab == RightPanelTab.STREAM_RADAR) {
            isRightPanelExpanded = false
        }
    }

    // Installs document-start JS hooks (StreamRadar sniffer, ShreeShield adblock, WebRTC VPN guard).
    fun syncDocumentStartScripts(tabId: String, wv: WebView) {
        if (!docStartSupported) return
        tabDocStartHandlers.remove(tabId)?.forEach { runCatching { it.remove() } }
        val handlers = mutableListOf<ScriptHandler>()
        val st = latestSettings
        runCatching {
            handlers.add(
                WebViewCompat.addDocumentStartJavaScript(
                    wv,
                    MediaSnifferEngine.getDocumentStartSnifferJs(),
                    setOf("*")
                )
            )
        }
        if (st.shieldEnabled) {
            runCatching {
                handlers.add(
                    WebViewCompat.addDocumentStartJavaScript(
                        wv,
                        EasyListEngine.getDocumentStartShieldJs(
                            blockPopups = st.popupBlockEnabled,
                            savedSelectorsByHost = store.getAllBlockedSelectorsByHost(),
                            pausedHosts = pausedShieldHosts
                        ),
                        setOf("*")
                    )
                )
            }
        }
        if (st.browserVpnEnabled && st.browserVpnBlockWebRtc) {
            runCatching {
                handlers.add(
                    WebViewCompat.addDocumentStartJavaScript(
                        wv,
                        BrowserVpnManager.WEB_RTC_LEAK_GUARD_JS,
                        setOf("*")
                    )
                )
            }
        }
        tabDocStartHandlers[tabId] = handlers
    }

    // Deduplicates and registers detected streams in StreamRadar, triggers auto-recapture, and expands HLS variants.
    fun registerDetectedMedia(media: DetectedMedia, expandHls: Boolean = true, autoExpand: Boolean = true) {
        val isPassiveTgLink = media.format.equals("TG", ignoreCase = true)
        val enrichedMedia = media.let { m ->
            val currentPageUrl = webIoState.activeUrl
            val withOrigin = if (m.originPageUrl.isBlank() && currentPageUrl.startsWith("http", ignoreCase = true)) {
                m.copy(originPageUrl = currentPageUrl)
            } else m
            if (withOrigin.telegramSourceUrl.isBlank() && TelegramStreamProxy.isLocalTelegramProxyUrl(withOrigin.url)) {
                val src = TelegramStreamProxy.getOriginalSourceUrl(withOrigin.url).orEmpty()
                if (src.isNotBlank()) withOrigin.copy(telegramSourceUrl = src) else withOrigin
            } else withOrigin
        }
        mainHandler.post {
            val isNew = detectedMedia.none { it.url == enrichedMedia.url }
            if (isNew) {
                detectedMedia = (listOf(enrichedMedia) + detectedMedia).take(18)
                if (!isPassiveTgLink) {
                    lifetimeStreamsCount = store.incrementTotalStreamsCaptured()
                }
            }
            val pending = latestPendingRecapture
            if (pending != null && !isPassiveTgLink) {
                val isTgMatch = pending.telegramSourceUrl.isNotBlank() &&
                    enrichedMedia.telegramSourceUrl.equals(pending.telegramSourceUrl, ignoreCase = true)
                val isTitleMatch = pending.title.isNotBlank() &&
                    enrichedMedia.title.equals(pending.title, ignoreCase = true)
                val isSamePageNonTg = pending.telegramSourceUrl.isBlank() &&
                    !TelegramStreamProxy.isLocalTelegramProxyUrl(pending.oldUri)
                if (isTgMatch || isTitleMatch || isSamePageNonTg) {
                    latestOnRecaptureCompleted(pending, enrichedMedia)
                }
            }
            if (autoExpand && !isPassiveTgLink && !userDismissedSnifferOnPage && !latestSettings.elementBlockMode) {
                activeRightTab = RightPanelTab.STREAM_RADAR
                isRightPanelExpanded = true
            }
        }
        if (expandHls && enrichedMedia.format.equals("HLS", ignoreCase = true) && expandedHlsUrls.add(enrichedMedia.url)) {
            launchTrackedMediaProbe {
                MediaSnifferEngine.parseHlsMasterVariants(enrichedMedia).forEach { variant ->
                    registerDetectedMedia(
                        variant.copy(originPageUrl = enrichedMedia.originPageUrl),
                        expandHls = false,
                        autoExpand = autoExpand
                    )
                }
            }
        }
    }

    // Synchronizes WireGuard VpnService (or custom Orbot fallback) and handles Android VPN consent prompts cleanly.
    fun applyVpnSyncResult(res: BrowserVpnManager.VpnSyncResult, onConnected: (() -> Unit)? = null) {
        when (res) {
            is BrowserVpnManager.VpnSyncResult.Connected -> {
                activeVpnNode = res.node
                isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                vpnStatusText = res.status
                onConnected?.invoke()
            }
            is BrowserVpnManager.VpnSyncResult.Disconnected -> {
                activeVpnNode = null
                isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                vpnStatusText = res.status
                onConnected?.invoke()
            }
            is BrowserVpnManager.VpnSyncResult.PermissionRequired -> {
                activeVpnNode = null
                vpnStatusText = res.status
                onRequestVpnPermission(res.intent)
            }
            is BrowserVpnManager.VpnSyncResult.Error -> {
                activeVpnNode = null
                vpnStatusText = res.status
            }
        }
    }

    // Discovers live WireGuard WARP edge endpoints, measures latency, and optionally brings the VpnService tunnel UP.
    fun refreshVpnNodesAndConnect(autoConnectIfEnabled: Boolean = true) {
        if (isPingingVpnNodes) return
        isPingingVpnNodes = true
        vpnStatusText = "Probing WireGuard edges..."
        scope.launch {
            val measured = BrowserVpnManager.discoverAndPingCountryNodes(context)
            vpnNodes = measured
            isPingingVpnNodes = false
            val st = latestSettings
            if (autoConnectIfEnabled && st.browserVpnEnabled && st.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                val best = BrowserVpnManager.selectBestNodeForCountry(st.browserVpnCountryCode, measured)
                val res = BrowserVpnManager.syncVpnTunnel(
                    context = context,
                    enabled = true,
                    mode = st.browserVpnMode,
                    countryCode = st.browserVpnCountryCode,
                    proxyHost = st.browserVpnProxyHost,
                    proxyPort = st.browserVpnProxyPort,
                    wireGuardConfigText = st.browserVpnWireGuardConfig,
                    explicitNode = best
                )
                mainHandler.post { applyVpnSyncResult(res) }
            } else if (!st.browserVpnEnabled) {
                vpnStatusText = if (measured.isNotEmpty()) "${measured.size} WireGuard edges ready" else "ShreeVPN Off"
            }
        }
    }

    // Rotates to the next WireGuard WARP edge endpoint if the current endpoint stalls or fails handshake.
    fun failoverVpnNode() {
        val st = latestSettings
        val next = BrowserVpnManager.failoverNextNode(st.browserVpnCountryCode)
        if (next != null) {
            scope.launch {
                val res = BrowserVpnManager.syncVpnTunnel(
                    context = context,
                    enabled = true,
                    mode = BrowserVpnMode.AUTO_COUNTRY,
                    countryCode = st.browserVpnCountryCode,
                    explicitNode = next
                )
                mainHandler.post {
                    applyVpnSyncResult(res)
                    if (res is BrowserVpnManager.VpnSyncResult.Connected) {
                        Toast.makeText(context, "Switched WireGuard edge -> ${next.host}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        } else {
            refreshVpnNodesAndConnect(autoConnectIfEnabled = true)
        }
    }

    // Disables ShreeVPN WireGuard tunnel and reloads the active page directly.
    fun turnOffVpnAndReload() {
        loadErrorMessage = null
        activeVpnNode = null
        val st = latestSettings
        latestOnUpdateSettings(st.copy(browserVpnEnabled = false))
        scope.launch {
            val res = BrowserVpnManager.syncVpnTunnel(
                context = context,
                enabled = false,
                mode = st.browserVpnMode
            )
            mainHandler.post {
                applyVpnSyncResult(res) { activeWebView?.reload() }
            }
        }
    }

    // Toggles ShreeShield pause status for the current domain and refreshes document-start hooks.
    fun toggleCurrentSitePause() {
        if (currentHost.isBlank()) return
        val nowPaused = store.toggleShieldPausedForHost(currentHost)
        pausedShieldHosts = store.getPausedShieldHosts()
        webIoState.pausedHosts = pausedShieldHosts
        activeWebView?.let { wv ->
            syncDocumentStartScripts(activeTabId, wv)
            wv.reload()
        }
        Toast.makeText(
            context,
            if (nowPaused) "Shields paused for $currentHost" else "Shields restored for $currentHost",
            Toast.LENGTH_SHORT
        ).show()
    }

    // Pauses ShreeShield on load error so sites incompatible with ad filtering can reload cleanly.
    fun pauseShieldOnErrorAndReload(onToggleGlobalShield: () -> Unit) {
        loadErrorMessage = null
        if (currentHost.isNotBlank()) {
            store.toggleShieldPausedForHost(currentHost)
            pausedShieldHosts = store.getPausedShieldHosts()
            webIoState.pausedHosts = pausedShieldHosts
            activeWebView?.let { syncDocumentStartScripts(activeTabId, it) }
        } else {
            onToggleGlobalShield()
        }
        activeWebView?.reload()
    }

    // Removes all user-picked CSS selectors blocked on the current site and reloads.
    fun clearCustomBlocksForCurrentHost() {
        store.clearBlockedSelectors(currentHost)
        customBlockVersion++
        activeWebView?.reload()
    }

    // Applies Balanced/Maximum/Custom EasyList filter presets and updates settings accordingly.
    fun applyShieldPreset(preset: ShieldFilterPreset) {
        val st = latestSettings
        val updatedSettings = when (preset) {
            ShieldFilterPreset.MAXIMUM -> st.copy(
                shieldEnabled = true,
                aggressiveAdBlock = true,
                popupBlockEnabled = true,
                browserBlockThirdPartyRedirects = true
            )
            ShieldFilterPreset.BALANCED -> st.copy(
                shieldEnabled = true,
                aggressiveAdBlock = false,
                popupBlockEnabled = true,
                browserBlockThirdPartyRedirects = true
            )
            ShieldFilterPreset.CUSTOM -> st
        }
        if (updatedSettings != st) latestOnUpdateSettings(updatedSettings)
        scope.launch {
            EasyListEngine.applyPreset(context, preset)
            Toast.makeText(context, "ShreeShield set to ${preset.label}", Toast.LENGTH_SHORT).show()
        }
    }

    // Enqueues a detected stream or media asset into Android's DownloadManager with auth headers.
    fun downloadDetectedMedia(media: DetectedMedia) {
        runCatching {
            val ext = media.format.lowercase(Locale.US).let {
                when {
                    it.startsWith("hls") -> "m3u8"
                    it.startsWith("dash") -> "mpd"
                    it == "video" || it == "stream" -> "mp4"
                    else -> it
                }
            }
            val safeBase = media.title.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim()
                .ifBlank { "ShreeNexus_${System.currentTimeMillis()}" }
            val fileName = if (safeBase.contains(".")) safeBase else "$safeBase.$ext"
            val req = DownloadManager.Request(Uri.parse(media.url))
                .setTitle(fileName)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            media.headers.forEach { (k, v) -> req.addRequestHeader(k, v) }
            (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            Toast.makeText(context, "Downloading $fileName...", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "Unable to start download", Toast.LENGTH_SHORT).show()
        }
    }

    // Enqueues standard file downloads triggered by WebView's DownloadListener.
    private fun enqueueSystemDownload(
        dlUrl: String,
        contentDisposition: String?,
        mimetype: String?,
        headers: Map<String, String>
    ) {
        runCatching {
            val fileName = MediaSnifferEngine.extractFileNameFromDisposition(dlUrl, contentDisposition, mimetype)
                .ifBlank { URLUtil.guessFileName(dlUrl, contentDisposition, mimetype) }
            val req = DownloadManager.Request(Uri.parse(dlUrl))
                .setTitle(fileName)
                .setMimeType(mimetype)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            headers.forEach { (k, v) -> req.addRequestHeader(k, v) }
            (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            mainHandler.post { Toast.makeText(context, "Downloading $fileName...", Toast.LENGTH_SHORT).show() }
        }.onFailure {
            mainHandler.post { Toast.makeText(context, "Unable to start download", Toast.LENGTH_SHORT).show() }
        }
    }

    // Routes WebView download triggers to Telegram Proxy, StreamRadar capture, or Android DownloadManager.
    private fun handleDownloadTrigger(
        dlUrl: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
        contentLength: Long
    ) {
        if (dlUrl.isNullOrBlank()) return
        if (dlUrl.startsWith("blob:", ignoreCase = true) ||
            (dlUrl.contains("web.telegram.org/", ignoreCase = true) && (dlUrl.contains("/stream/") || dlUrl.contains("/d/")))
        ) {
            val activeWv = tabWebViews[activeTabId]
            if (activeWv != null) {
                val dispName = MediaSnifferEngine.extractFileNameFromDisposition(dlUrl, contentDisposition, mimetype)
                val tgLive = TelegramStreamProxy.registerTelegramMedia(
                    context = context,
                    webView = activeWv,
                    sourceUrl = dlUrl,
                    fileName = dispName,
                    mimeType = mimetype.orEmpty(),
                    sizeBytes = contentLength,
                    startProgressiveNow = false,
                    originPageUrl = activeTab.url
                )
                if (tgLive != null) {
                    userDismissedSnifferOnPage = false
                    registerDetectedMedia(tgLive, expandHls = false)
                    mainHandler.post {
                        Toast.makeText(context, "Captured ${tgLive.format} in StreamRadar", Toast.LENGTH_SHORT).show()
                    }
                    return
                }
            }
            if (dlUrl.startsWith("blob:", ignoreCase = true)) return
        }

        val cookie = CookieManager.getInstance().getCookie(dlUrl).orEmpty()
        val ua = userAgent?.takeIf { it.isNotBlank() } ?: currentResolvedUa()
        val headers = buildMap {
            put("User-Agent", ua)
            if (activeTab.url.startsWith("http")) put("Referer", activeTab.url)
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
        val captured = MediaSnifferEngine.detectFromDownload(
            url = dlUrl,
            contentDisposition = contentDisposition,
            mimetype = mimetype,
            contentLength = contentLength,
            pageTitle = activeTab.title,
            requestHeaders = headers
        )
        if (captured != null) {
            userDismissedSnifferOnPage = false
            registerDetectedMedia(captured)
            mainHandler.post { Toast.makeText(context, "Captured ${captured.format} in StreamRadar", Toast.LENGTH_SHORT).show() }
        } else if (MediaSnifferEngine.shouldProbeDownloadAsVideo(dlUrl, contentDisposition, mimetype)) {
            val titleSnapshot = activeTab.title
            mainHandler.post { Toast.makeText(context, "Inspecting video stream...", Toast.LENGTH_SHORT).show() }
            scope.launch(Dispatchers.IO) {
                val probed = MediaSnifferEngine.probeDisguisedMedia(dlUrl, titleSnapshot, headers)
                if (probed != null) {
                    mainHandler.post {
                        userDismissedSnifferOnPage = false
                        registerDetectedMedia(probed)
                        Toast.makeText(context, "Captured ${probed.format} in StreamRadar", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    enqueueSystemDownload(dlUrl, contentDisposition, mimetype, headers)
                }
            }
        } else {
            enqueueSystemDownload(dlUrl, contentDisposition, mimetype, headers)
        }
    }

    // Receives hit-tested href targets after native WebView long-press queries.
    private val hrefMsgHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            val fallbackHref = (msg.obj as? String).orEmpty()
            val data = msg.data
            val href = data.getString("url").orEmpty().ifBlank { fallbackHref }
            val title = data.getString("title").orEmpty().trim()
            val imgSrc = data.getString("src").orEmpty()
            if (href.isNotBlank() || imgSrc.isNotBlank()) {
                contextMenuTarget = SurfContextTarget(
                    linkUrl = href,
                    imageUrl = imgSrc,
                    label = title.ifBlank { href.ifBlank { imgSrc } }
                )
            }
        }
    }

    // JavaScript bridge receiving DOM sniffer hits, Telegram progressive chunks, blob saves, and element picker events.
    private val jsBridge = object {
        @JavascriptInterface
        fun onCursorLongPressResult(href: String, imgSrc: String, label: String) {
            val cleanHref = href.trim()
            val cleanImg = imgSrc.trim()
            if (cleanHref.isNotBlank() || cleanImg.isNotBlank()) {
                mainHandler.post {
                    contextMenuTarget = SurfContextTarget(
                        linkUrl = cleanHref,
                        imageUrl = cleanImg,
                        label = label.trim().ifBlank { cleanHref.ifBlank { cleanImg } }
                    )
                }
            }
        }

        @JavascriptInterface
        fun onMediaFound(url: String, pageTitle: String) {
            onMediaFoundWithMeta(url, pageTitle, "", -1L)
        }

        @JavascriptInterface
        fun onMediaFoundWithMeta(url: String, pageTitle: String, mime: String, sizeBytes: Long) {
            val activeUrlSnap = webIoState.activeUrl
            val activeTitleSnap = webIoState.activeTitle
            val ua = ShreeSurfCoreEngine.resolveUserAgent(context, webIoState.desktopUserAgent)
            val cookie = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
            val headers = buildMap {
                put("User-Agent", ua)
                if (activeUrlSnap.startsWith("http")) put("Referer", activeUrlSnap)
                if (cookie.isNotBlank()) put("Cookie", cookie)
            }
            val media = MediaSnifferEngine.detectFromUrl(
                url = url,
                pageTitle = pageTitle.ifBlank { activeTitleSnap },
                requestHeaders = headers,
                knownMime = mime,
                knownSizeBytes = sizeBytes
            ) ?: return
            registerDetectedMedia(media)
        }

        @JavascriptInterface
        fun onTelegramLinkFound(url: String, label: String) {
            if (!MediaSnifferEngine.isTelegramUrl(url)) return
            val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(url, webIoState.activeTitle, label)
            registerDetectedMedia(tgMedia, expandHls = false, autoExpand = false)
        }

        @JavascriptInterface
        fun onTelegramStreamAutoCaptured(sourceUrl: String, fileName: String, mime: String, sizeBytes: Long) {
            if (sourceUrl.isBlank()) return
            mainHandler.post {
                val activeWv = tabWebViews[activeTabId] ?: return@post
                val liveMedia = TelegramStreamProxy.registerTelegramMedia(
                    context = context,
                    webView = activeWv,
                    sourceUrl = sourceUrl,
                    fileName = fileName,
                    mimeType = mime,
                    sizeBytes = sizeBytes,
                    startProgressiveNow = false,
                    originPageUrl = activeTab.url
                ) ?: return@post
                registerDetectedMedia(liveMedia, expandHls = false, autoExpand = false)
            }
        }

        @JavascriptInterface
        fun onTelegramStreamCaptured(sourceUrl: String, fileName: String, mime: String, sizeBytes: Long) {
            if (sourceUrl.isBlank()) return
            mainHandler.post {
                val activeWv = tabWebViews[activeTabId] ?: return@post
                val liveMedia = TelegramStreamProxy.registerTelegramMedia(
                    context = context,
                    webView = activeWv,
                    sourceUrl = sourceUrl,
                    fileName = fileName,
                    mimeType = mime,
                    sizeBytes = sizeBytes,
                    startProgressiveNow = false,
                    originPageUrl = activeTab.url
                ) ?: return@post
                userDismissedSnifferOnPage = false
                detectedMedia = (listOf(liveMedia) + detectedMedia.filterNot { it.url == liveMedia.url }).take(18)
                registerDetectedMedia(liveMedia, expandHls = false, autoExpand = true)
            }
        }

        @JavascriptInterface
        fun setTgLiveMeta(streamId: String, totalBytes: Long, contentType: String) {
            TelegramStreamProxy.onProgressiveMeta(streamId, totalBytes, contentType)
        }

        @JavascriptInterface
        fun appendTgLiveChunk(streamId: String, base64Chunk: String) {
            TelegramStreamProxy.onProgressiveChunk(streamId, base64Chunk)
        }

        @JavascriptInterface
        fun finishTgLive(streamId: String, failed: Boolean) {
            TelegramStreamProxy.onProgressiveFinish(streamId, failed)
        }

        @JavascriptInterface
        fun pushTgRange(
            reqId: String,
            statusCode: Int,
            totalSize: Long,
            rangeStart: Long,
            rangeEnd: Long,
            contentType: String,
            base64Data: String
        ) {
            TelegramStreamProxy.onBridgeRangeChunk(reqId, statusCode, totalSize, rangeStart, rangeEnd, contentType, base64Data)
        }

        @JavascriptInterface
        fun onTgRangeError(reqId: String) {
            TelegramStreamProxy.onBridgeRangeError(reqId)
        }

        @JavascriptInterface
        fun beginBlobSave(fileName: String, mime: String, sizeBytes: Long): String {
            return runCatching {
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim()
                    .ifBlank { "TelegramVideo_${System.currentTimeMillis()}.mp4" }
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                    "ShreeNexus"
                ).apply { mkdirs() }
                val outFile = File(dir, safeName)
                val id = UUID.randomUUID().toString()
                activeBlobStreams[id] = outFile to FileOutputStream(outFile)
                mainHandler.post { Toast.makeText(context, "Saving $safeName...", Toast.LENGTH_SHORT).show() }
                id
            }.getOrDefault("")
        }

        @JavascriptInterface
        fun appendBlobChunk(id: String, base64Chunk: String) {
            val entry = activeBlobStreams[id] ?: return
            runCatching { entry.second.write(Base64.decode(base64Chunk, Base64.DEFAULT)) }
        }

        @JavascriptInterface
        fun finishBlobSave(id: String) {
            val entry = activeBlobStreams.remove(id) ?: return
            runCatching {
                entry.second.flush()
                entry.second.close()
                val file = entry.first
                mainHandler.post {
                    savedLocalFileBanner = Uri.fromFile(file).toString() to file.name
                    Toast.makeText(context, "Saved ${file.name} - ready to play!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun abortBlobSave(id: String) {
            val entry = activeBlobStreams.remove(id) ?: return
            runCatching {
                entry.second.close()
                entry.first.delete()
            }
        }

        @JavascriptInterface
        fun onVideoElementDetected() {
            mainHandler.post { pageHasVideoTag = true }
        }

        @JavascriptInterface
        fun onOverlayKilled() {
            recordBlock()
        }

        @JavascriptInterface
        fun onPickerSelection(
            selector: String,
            tagLabel: String,
            matchCount: Int,
            canExpand: Boolean,
            canShrink: Boolean
        ) {
            mainHandler.post {
                pickerSelector = selector
                pickerTagLabel = tagLabel
                pickerMatchCount = matchCount
                pickerCanExpand = canExpand
                pickerCanShrink = canShrink
            }
        }

        @JavascriptInterface
        fun onElementBlocked(host: String, selector: String) {
            if (host.isNotBlank() && selector.isNotBlank()) {
                store.addBlockedSelector(host, selector)
                mainHandler.post {
                    customBlockVersion++
                    pickerSelector = ""
                    pickerTagLabel = ""
                    pickerMatchCount = 0
                    pickerCanExpand = false
                    pickerCanShrink = false
                    Toast.makeText(context, "Blocked & saved for $host", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Loads a URL into the WebView with privacy/DNT headers when ShreeVPN is active.
    private fun issueLoadUrl(wv: WebView, target: String) {
        val headers = BrowserVpnManager.privacyRequestHeaders(latestSettings.browserVpnEnabled)
        if (headers.isNotEmpty()) wv.loadUrl(target, headers) else wv.loadUrl(target)
    }

    // Inspects the DOM element directly beneath the TV virtual cursor during a long-OK press.
    fun inspectCursorTargetForContextMenu(cursorX: Float, cursorY: Float) {
        val wv = activeWebView ?: return
        val js = """
            (function(){
              try {
                var dpr = window.devicePixelRatio || 1;
                var el = document.elementFromPoint($cursorX / dpr, $cursorY / dpr);
                if (!el) return;
                var linkEl = el.closest ? el.closest('a[href]') : null;
                var href = linkEl ? (linkEl.href || '') : '';
                var imgEl = (el.tagName === 'IMG') ? el : (el.closest ? el.closest('img') : null);
                var imgSrc = imgEl ? (imgEl.currentSrc || imgEl.src || '') : '';
                var label = ((linkEl && linkEl.innerText) || (el.innerText) || (imgEl && imgEl.alt) || '').trim();
                if (href || imgSrc) {
                  ShreeBridge.onCursorLongPressResult(href, imgSrc, label);
                }
              } catch(e) {}
            })();
        """.trimIndent()
        wv.evaluateJavascript(js, null)
    }

    // Creates and configures a hardware-accelerated WebView instance bound to a specific tab ID.
    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebViewForTab(tabId: String, viewContext: Context): WebView {
        StorageHygieneEngine.markWebViewProcessActive()
        return WebView(viewContext).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = true
            isFocusable = false
            isFocusableInTouchMode = false

            addJavascriptInterface(jsBridge, "ShreeBridge")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            this.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                allowContentAccess = true
                allowFileAccess = true
                loadsImagesAutomatically = true
                blockNetworkImage = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                mediaPlaybackRequiresUserGesture = false
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                textZoom = 100
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    safeBrowsingEnabled = false
                }
                ShreeSurfCoreEngine.applyBrowserProfile(viewContext, this, latestSettings.desktopUserAgent)
            }

            setInitialScale(0)
            resumeTimers()
            syncDocumentStartScripts(tabId, this)

            setDownloadListener { dlUrl, userAgent, contentDisposition, mimetype, contentLength ->
                handleDownloadTrigger(dlUrl, userAgent, contentDisposition, mimetype, contentLength)
            }

            setOnLongClickListener { v ->
                if (latestSettings.elementBlockMode) return@setOnLongClickListener false
                val wv = v as? WebView ?: return@setOnLongClickListener false
                val hit = wv.hitTestResult ?: return@setOnLongClickListener false
                when (hit.type) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE,
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        val extraUrl = hit.extra.orEmpty()
                        wv.requestFocusNodeHref(hrefMsgHandler.obtainMessage(0, extraUrl))
                        true
                    }
                    WebView.HitTestResult.IMAGE_TYPE -> {
                        val imgUrl = hit.extra.orEmpty()
                        if (imgUrl.isNotBlank()) {
                            contextMenuTarget = SurfContextTarget(imageUrl = imgUrl, label = imgUrl)
                            true
                        } else false
                    }
                    else -> false
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tabId == activeTabId) pageProgress = newProgress
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    val cleanTitle = title?.trim().orEmpty()
                    if (cleanTitle.isNotBlank() && !cleanTitle.equals("about:blank", ignoreCase = true)) {
                        webIoState.activeTitle = cleanTitle
                        webIoState.isChallengePage = ShreeSurfCoreEngine.isBotChallengeTitle(cleanTitle)
                        mainHandler.post {
                            val existing = tabs.find { it.id == tabId }
                            if (existing != null && existing.title != cleanTitle) {
                                tabs = tabs.map { if (it.id == tabId) it.copy(title = cleanTitle) else it }
                            }
                        }
                    }
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val st = latestSettings
                    val paused = webIoState.isHostPaused(webIoState.currentHost)
                    if (!isUserGesture && st.shieldEnabled && !paused && st.popupBlockEnabled) {
                        recordBlock()
                        return false
                    }
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    if (activePopupInspectors.incrementAndGet() > 2) {
                        activePopupInspectors.decrementAndGet()
                        recordBlock()
                        return false
                    }

                    var popupDestroyed = false
                    var cleanupRunnable: Runnable? = null
                    val popupInspector = runCatching {
                        WebView(viewContext).apply {
                            this.settings.javaScriptEnabled = false
                            val destroyPopupOnce = {
                                if (!popupDestroyed) {
                                    popupDestroyed = true
                                    activePopupWebViews.remove(this)
                                    activePopupInspectors.updateAndGet { (it - 1).coerceAtLeast(0) }
                                    cleanupRunnable?.let { mainHandler.removeCallbacks(it) }
                                    cleanupRunnable = null
                                    mainHandler.post {
                                        runCatching {
                                            stopLoading()
                                            destroy()
                                        }
                                    }
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                private var handled = false

                                private fun routePopupUrl(popupUrl: String): Boolean {
                                    if (handled) return true
                                    handled = true
                                    val activeHost = webIoState.currentHost
                                    val sitePaused = webIoState.isHostPaused(activeHost)
                                    destroyPopupOnce()
                                    if (popupUrl.isBlank() || popupUrl == "about:blank") return true

                                    if (MediaSnifferEngine.isTelegramUrl(popupUrl) && !popupUrl.contains("embed=1")) {
                                        val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(popupUrl, webIoState.activeTitle)
                                        registerDetectedMedia(tgMedia, expandHls = false, autoExpand = false)
                                        val tgWeb = MediaSnifferEngine.toTelegramWebUrl(popupUrl)
                                        mainHandler.post { openUrlInNewTab(tgWeb, true) }
                                        return true
                                    }

                                    when (
                                        ShreeSurfCoreEngine.classifyPopupDestination(
                                            url = popupUrl,
                                            currentHost = activeHost,
                                            shieldEnabled = latestSettings.shieldEnabled,
                                            isCurrentSitePaused = sitePaused,
                                            popupBlockEnabled = latestSettings.popupBlockEnabled
                                        )
                                    ) {
                                        ShreeSurfCoreEngine.PopupDecision.BLOCK_AD_SILENT -> {
                                            recordBlock()
                                            return true
                                        }
                                        ShreeSurfCoreEngine.PopupDecision.BLOCK_CROSS_DOMAIN_PROMPT -> {
                                            recordBlock()
                                            val hostLabel = runCatching { Uri.parse(popupUrl).host.orEmpty() }
                                                .getOrDefault("")
                                                .ifBlank { popupUrl.take(40) }
                                            mainHandler.post { blockedPopupPrompt = hostLabel to popupUrl }
                                            return true
                                        }
                                        ShreeSurfCoreEngine.PopupDecision.ALLOW -> {
                                            mainHandler.post { openUrlInNewTab(popupUrl, true) }
                                            return true
                                        }
                                    }
                                }

                                override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                                    return routePopupUrl(request?.url?.toString().orEmpty())
                                }

                                override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                                    if (!url.isNullOrBlank() && url != "about:blank") {
                                        routePopupUrl(url)
                                    }
                                }
                            }
                        }
                    }.getOrNull() ?: run {
                        activePopupInspectors.updateAndGet { (it - 1).coerceAtLeast(0) }
                        return false
                    }
                    activePopupWebViews.add(popupInspector)
                    transport.webView = popupInspector
                    resultMsg.sendToTarget()
                    val fallbackCleanup = Runnable {
                        if (!popupDestroyed) {
                            popupDestroyed = true
                            activePopupWebViews.remove(popupInspector)
                            activePopupInspectors.updateAndGet { (it - 1).coerceAtLeast(0) }
                            runCatching {
                                popupInspector.stopLoading()
                                popupInspector.destroy()
                            }
                        }
                    }
                    cleanupRunnable = fallbackCleanup
                    mainHandler.postDelayed(fallbackCleanup, 4_500L)
                    return true
                }

                override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                    callback?.invoke(origin, false, false)
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    filePathCallback?.onReceiveValue(null)
                    return true
                }

                override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                    result?.confirm()
                    return true
                }

                override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                    result?.cancel()
                    return true
                }

                override fun onJsPrompt(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    defaultValue: String?,
                    result: JsPromptResult?
                ): Boolean {
                    result?.cancel()
                    return true
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    fullscreenViewCallback?.onCustomViewHidden()
                    fullscreenVideoView = view
                    fullscreenViewCallback = callback
                }

                override fun onHideCustomView() {
                    fullscreenVideoView = null
                    fullscreenViewCallback?.onCustomViewHidden()
                    fullscreenViewCallback = null
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val req = request ?: return false
                    if (!req.isForMainFrame) return false
                    val urlStr = req.url?.toString() ?: return false

                    val action = ShreeSurfCoreEngine.classifyMainFrameNavigation(
                        url = urlStr,
                        currentHost = webIoState.currentHost,
                        hasUserGesture = req.hasGesture(),
                        isRedirect = req.isRedirect,
                        shieldEnabled = webIoState.shieldEnabled,
                        isCurrentSitePaused = webIoState.isHostPaused(webIoState.currentHost),
                        blockThirdPartyRedirects = webIoState.blockThirdPartyRedirects
                    )

                    return when (action) {
                        ShreeSurfCoreEngine.NavigationAction.OPEN_TELEGRAM_WEB -> {
                            val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(urlStr, webIoState.activeTitle)
                            registerDetectedMedia(tgMedia, expandHls = false, autoExpand = false)
                            val tgWebUrl = MediaSnifferEngine.toTelegramWebUrl(urlStr)
                            mainHandler.post { view?.loadUrl(tgWebUrl) }
                            true
                        }
                        ShreeSurfCoreEngine.NavigationAction.BLOCK_AD_REDIRECT -> {
                            recordBlock()
                            true
                        }
                        ShreeSurfCoreEngine.NavigationAction.IGNORE_EXTERNAL_SCHEME -> true
                        ShreeSurfCoreEngine.NavigationAction.ALLOW_NATIVE -> false
                    }
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (url.isNullOrBlank() || url == "about:blank") return
                    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                    webIoState.currentHost = host
                    webIoState.activeUrl = url

                    val isChallenge = ShreeSurfCoreEngine.isBotChallengeOrAuthUrl(host, url)
                    webIoState.isChallengePage = isChallenge
                    if (!docStartSupported && !isChallenge) {
                        if (latestSettings.browserVpnEnabled && latestSettings.browserVpnBlockWebRtc) {
                            view?.evaluateJavascript(BrowserVpnManager.WEB_RTC_LEAK_GUARD_JS, null)
                        }
                        if (latestSettings.shieldEnabled && !webIoState.isHostPaused(host)) {
                            view?.evaluateJavascript(
                                EasyListEngine.getDocumentStartShieldJs(
                                    blockPopups = latestSettings.popupBlockEnabled,
                                    savedSelectorsByHost = store.getAllBlockedSelectorsByHost(),
                                    pausedHosts = webIoState.pausedHosts
                                ),
                                null
                            )
                        }
                        view?.evaluateJavascript(MediaSnifferEngine.getDocumentStartSnifferJs(), null)
                    }

                    mainHandler.post {
                        val existing = tabs.find { it.id == tabId }
                        if (existing != null && existing.url != url) {
                            tabs = tabs.map { if (it.id == tabId) it.copy(url = url) else it }
                        }
                        if (tabId == activeTabId) {
                            loadErrorMessage = null
                            currentHost = host
                            if (pageProgress >= 100) pageProgress = 15
                            if (!isAddressBarFocused && urlInput != url) urlInput = url
                            resetSnifferForNewNavigation()
                            syncNavButtons(view)
                        }
                    }
                }

                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                    handler?.cancel()
                    if (tabId == activeTabId) {
                        val failedHost = runCatching { Uri.parse(error?.url.orEmpty()).host.orEmpty() }.getOrDefault("")
                        mainHandler.post {
                            pageProgress = 100
                            loadErrorMessage = if (failedHost.isNotBlank()) {
                                "SSL certificate error on $failedHost (check TV date/time or site HTTPS)"
                            } else {
                                "SSL certificate error - connection blocked for security"
                            }
                        }
                    }
                }

                override fun onSafeBrowsingHit(
                    view: WebView?,
                    request: WebResourceRequest?,
                    threatType: Int,
                    callback: SafeBrowsingResponse?
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        callback?.showInterstitial(true)
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    val code = errorResponse?.statusCode ?: return
                    if (request?.isForMainFrame == true && tabId == activeTabId) {
                        val st = latestSettings
                        // Only auto-disable for HTTP 407 Proxy Auth errors in custom proxy mode; never drop WireGuard on upstream 5xx
                        val isProxyAuthError = code == 407 &&
                            st.browserVpnMode == BrowserVpnMode.CUSTOM_PROXY &&
                            !BrowserVpnManager.isWireGuardConfigText(st.browserVpnWireGuardConfig)
                        if (st.browserVpnEnabled && isProxyAuthError) {
                            mainHandler.post {
                                activeVpnNode = null
                                latestOnUpdateSettings(st.copy(browserVpnEnabled = false))
                                scope.launch {
                                    val res = BrowserVpnManager.syncVpnTunnel(context, enabled = false, mode = st.browserVpnMode)
                                    mainHandler.post { applyVpnSyncResult(res) { view?.reload() } }
                                }
                                Toast.makeText(context, "Proxy HTTP $code - switched to Direct", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    mainHandler.post {
                        val reloadUrl = tabs.find { it.id == tabId }?.url
                        initiatedLoadUrls.remove(tabId)
                        tabWebViews.remove(tabId)?.let { deadWv ->
                            (deadWv.parent as? ViewGroup)?.removeView(deadWv)
                            runCatching { deadWv.destroy() }
                        }
                        tabDocStartHandlers.remove(tabId)?.forEach { runCatching { it.remove() } }
                        if (!reloadUrl.isNullOrBlank() && reloadUrl != BrowserTab.START_PAGE_URL) {
                            navigateInTab(tabId, reloadUrl)
                        }
                    }
                    return true
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    if (request?.isForMainFrame == true && tabId == activeTabId) {
                        val desc = error?.description?.toString().orEmpty()
                        val isProxyFailure = desc.contains("PROXY", ignoreCase = true) ||
                            desc.contains("TUNNEL", ignoreCase = true) ||
                            error?.errorCode == WebViewClient.ERROR_PROXY_AUTHENTICATION ||
                            error?.errorCode == WebViewClient.ERROR_CONNECT ||
                            error?.errorCode == WebViewClient.ERROR_TIMEOUT
                        val st = latestSettings
                        if (isProxyFailure && st.browserVpnEnabled && st.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                            val nextNode = BrowserVpnManager.failoverNextNode(st.browserVpnCountryCode)
                            if (nextNode != null && nextNode.id != activeVpnNode?.id) {
                                scope.launch {
                                    val res = BrowserVpnManager.syncVpnTunnel(
                                        context = context,
                                        enabled = true,
                                        mode = BrowserVpnMode.AUTO_COUNTRY,
                                        countryCode = st.browserVpnCountryCode,
                                        explicitNode = nextNode
                                    )
                                    mainHandler.post {
                                        applyVpnSyncResult(res) { view?.reload() }
                                        if (res is BrowserVpnManager.VpnSyncResult.Connected) {
                                            Toast.makeText(context, "Switched WireGuard edge -> ${nextNode.host}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                                return
                            }
                        }
                        mainHandler.post {
                            pageProgress = 100
                            loadErrorMessage = desc.ifBlank { "Unable to load this page" }
                        }
                    }
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    return try {
                        val req = request ?: return null
                        if (req.isForMainFrame) return null
                        val reqUrl = req.url?.toString() ?: return null
                        val reqHost = req.url?.host

                        if (reqHost != null && (reqHost.equals("web.telegram.org", ignoreCase = true) || reqHost.endsWith(".telegram.org", ignoreCase = true))) {
                            return null
                        }
                        if (ShreeSurfCoreEngine.isBotChallengeOrAuthUrl(reqHost, reqUrl)) {
                            return null
                        }

                        val reqHeadersMap = req.requestHeaders.orEmpty()
                        val activePageHost = webIoState.currentHost.ifBlank {
                            runCatching { Uri.parse(reqHeadersMap["Referer"].orEmpty()).host.orEmpty() }.getOrDefault("")
                        }

                        if (webIoState.shieldEnabled &&
                            !webIoState.isHostPaused(activePageHost) &&
                            EasyListEngine.isBlockedSubresource(
                                requestHost = reqHost,
                                requestUrl = reqUrl,
                                pageHost = activePageHost,
                                aggressive = webIoState.aggressiveAdBlock
                            )
                        ) {
                            recordBlock()
                            return EasyListEngine.blockedResponseForUrl(reqUrl)
                        }

                        val allowBackgroundProbes = !webIoState.vpnEnabled && !webIoState.isChallengePage
                        if (MediaSnifferEngine.isPotentialMediaUrl(reqUrl, reqHeadersMap)) {
                            val enrichedHeaders = reqHeadersMap.toMutableMap()
                            val cookie = runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
                            if (!cookie.isNullOrBlank() && !enrichedHeaders.containsKey("Cookie")) {
                                enrichedHeaders["Cookie"] = cookie
                            }
                            val snapUrl = webIoState.activeUrl
                            val snapTitle = webIoState.activeTitle
                            if (!enrichedHeaders.containsKey("Referer") && snapUrl.startsWith("http")) {
                                enrichedHeaders["Referer"] = snapUrl
                            }
                            val direct = MediaSnifferEngine.detectFromUrl(reqUrl, snapTitle, enrichedHeaders)
                            if (direct != null) {
                                registerDetectedMedia(direct)
                            } else if (allowBackgroundProbes && probedUrls.size < 10 && probedUrls.add(reqUrl)) {
                                launchTrackedMediaProbe {
                                    MediaSnifferEngine.probeDisguisedMedia(reqUrl, snapTitle, enrichedHeaders)
                                        ?.let { registerDetectedMedia(it) }
                                }
                            }
                        } else if (allowBackgroundProbes &&
                            probedUrls.size < 10 &&
                            MediaSnifferEngine.isDisguisedMediaCandidate(reqUrl, reqHeadersMap) &&
                            probedUrls.add(reqUrl)
                        ) {
                            val enrichedHeaders = reqHeadersMap.toMutableMap()
                            val cookie = runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
                            if (!cookie.isNullOrBlank() && !enrichedHeaders.containsKey("Cookie")) {
                                enrichedHeaders["Cookie"] = cookie
                            }
                            val snapUrl = webIoState.activeUrl
                            val snapTitle = webIoState.activeTitle
                            if (!enrichedHeaders.containsKey("Referer") && snapUrl.startsWith("http")) {
                                enrichedHeaders["Referer"] = snapUrl
                            }
                            launchTrackedMediaProbe {
                                MediaSnifferEngine.probeDisguisedMedia(reqUrl, snapTitle, enrichedHeaders)
                                    ?.let { registerDetectedMedia(it) }
                            }
                        }
                        null
                    } catch (_: Throwable) {
                        null
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url.isNullOrBlank() || url == "about:blank") return
                    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                    webIoState.currentHost = host
                    webIoState.activeUrl = url
                    val finalTitle = view?.title?.takeIf { it.isNotBlank() } ?: host.ifBlank { "Web" }
                    webIoState.activeTitle = finalTitle

                    scope.launch(Dispatchers.IO) {
                        runCatching { CookieManager.getInstance().flush() }
                    }

                    val isChallenge = ShreeSurfCoreEngine.isBotChallengeOrAuthUrl(host, url) ||
                        ShreeSurfCoreEngine.isBotChallengeTitle(finalTitle)
                    webIoState.isChallengePage = isChallenge
                    if (!isChallenge) {
                        scope.launch(Dispatchers.IO) {
                            store.recordBrowserHistory(finalTitle, url)
                            val updatedHistory = store.getBrowserHistory()
                            withContext(Dispatchers.Main) {
                                historyItems = updatedHistory
                            }
                        }
                    }

                    mainHandler.post {
                        flushBlockedStats()
                        val existing = tabs.find { it.id == tabId }
                        if (existing != null && (existing.title != finalTitle || existing.url != url)) {
                            tabs = tabs.map { if (it.id == tabId) it.copy(title = finalTitle, url = url) else it }
                        }
                        if (tabId == activeTabId) {
                            pageProgress = 100
                            currentHost = host
                            if (!isAddressBarFocused && urlInput != url) urlInput = url
                            syncNavButtons(view)
                        }
                    }

                    if (host.equals("web.telegram.org", ignoreCase = true) && view != null) {
                        TelegramStreamProxy.trackLiveTelegramWebView(view)
                        val pending = latestPendingRecapture
                        if (pending != null && pending.telegramSourceUrl.isNotBlank()) {
                            scope.launch {
                                delay(2_000)
                                val stillPending = latestPendingRecapture ?: return@launch
                                if (stillPending.requestId != pending.requestId) return@launch
                                val refreshed = TelegramStreamProxy.rehydrateTelegramUrl(
                                    context = context,
                                    telegramSourceUrl = stillPending.telegramSourceUrl,
                                    fileName = stillPending.title,
                                    originPageUrl = url
                                )
                                if (refreshed != null) {
                                    mainHandler.post { registerDetectedMedia(refreshed, expandHls = false, autoExpand = false) }
                                }
                            }
                        }
                    }

                    if (!isChallenge) {
                        if (latestSettings.shieldEnabled && !webIoState.isHostPaused(host)) {
                            view?.evaluateJavascript(
                                EasyListEngine.getApplyCustomSelectorsJs(store.getBlockedSelectors(host), host),
                                null
                            )
                            if (latestSettings.elementBlockMode) {
                                view?.evaluateJavascript(EasyListEngine.getInteractiveElementPickerJs(true), null)
                            }
                        }
                        view?.evaluateJavascript(MediaSnifferEngine.getZeroAutoplayAndSnifferJs(), null)
                    }
                }
            }
        }
    }

    // Returns the cached WebView for a tab or provisions a new one if absent.
    fun getOrCreateWebView(tabId: String, viewContext: Context): WebView {
        return tabWebViews[tabId] ?: createWebViewForTab(tabId, viewContext).also { tabWebViews[tabId] = it }
    }

    // Safely detaches, pauses, and destroys WebView and JS handlers belonging to a closed or evicted tab.
    fun destroyTabResources(tabId: String) {
        pendingLoadUrls.remove(tabId)
        initiatedLoadUrls.remove(tabId)
        tabDocStartHandlers.remove(tabId)?.forEach { runCatching { it.remove() } }
        tabWebViews.remove(tabId)?.let { oldWv ->
            (oldWv.parent as? ViewGroup)?.removeView(oldWv)
            runCatching {
                oldWv.stopLoading()
                oldWv.onPause()
                oldWv.destroy()
            }
        }
    }

    // Selects the oldest non-active tab eligible for recycling (avoiding active Telegram stream tabs).
    fun findEvictableTab(currentTabs: List<BrowserTab>, keepTabId: String): BrowserTab? {
        val candidates = currentTabs.filterNot { it.id == keepTabId }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { tab ->
            val wv = tabWebViews[tab.id]
            wv == null || !TelegramStreamProxy.isKeepAliveWebView(wv)
        } ?: candidates.first()
    }

    // Resolves search terms vs URLs, strips tracking params via ShreePrivacyRulesEngine, and starts loading in a tab.
    fun navigateInTab(tabId: String, raw: String) {
        if (!isTvDevice) {
            focusManager.clearFocus()
        }
        val rawTarget = ShreeSurfCoreEngine.resolveNavigationTarget(raw, latestSettings.searchEngine.searchUrlPrefix)
        val cleaned = if (rawTarget != BrowserTab.START_PAGE_URL && latestSettings.shieldEnabled) {
            ShreePrivacyRulesEngine.cleanNavigationUrl(rawTarget)
        } else {
            ShreePrivacyRulesEngine.CleanUrlResult(rawTarget)
        }
        val target = if (MediaSnifferEngine.isTelegramUrl(cleaned.url) && !cleaned.url.contains("embed=1")) {
            MediaSnifferEngine.toTelegramWebUrl(cleaned.url)
        } else {
            cleaned.url
        }
        if (cleaned.modified) recordBlock()
        if (tabId == activeTabId) resetSnifferForNewNavigation()

        if (target == BrowserTab.START_PAGE_URL) {
            pendingLoadUrls.remove(tabId)
            initiatedLoadUrls.remove(tabId)
            tabWebViews[tabId]?.stopLoading()
            if (tabId == activeTabId) {
                urlInput = ""
                currentHost = ""
            }
            tabs = tabs.map {
                if (it.id == tabId) it.copy(title = "ShreeSurf Start", url = BrowserTab.START_PAGE_URL) else it
            }
        } else {
            val host = runCatching { Uri.parse(target).host.orEmpty() }.getOrDefault("")
            webIoState.currentHost = host
            webIoState.activeUrl = target
            webIoState.activeTitle = host.ifBlank { target.take(20) }
            if (tabId == activeTabId) {
                urlInput = target
                currentHost = host
                loadErrorMessage = null
                pageProgress = 12
            }
            tabs = tabs.map {
                if (it.id == tabId) it.copy(title = host.ifBlank { target.take(20) }, url = target) else it
            }
            val existingWv = tabWebViews[tabId]
            if (existingWv != null && existingWv.isAttachedToWindow) {
                pendingLoadUrls.remove(tabId)
                initiatedLoadUrls[tabId] = target
                issueLoadUrl(existingWv, target)
            } else {
                pendingLoadUrls[tabId] = target
            }
        }
    }

    // Convenience helper navigating the currently active tab.
    fun navigateTo(raw: String) = navigateInTab(activeTabId, raw)

    // Opens a link in a new tab (recycling oldest tab if quota is reached) or reuses active tab when maxTabs == 1.
    fun openUrlInNewTab(rawUrl: String, switchToNewTab: Boolean) {
        val maxAllowedTabs = latestSettings.browserMaxTabs.coerceIn(1, 3)
        if (maxAllowedTabs <= 1) {
            navigateInTab(activeTabId, rawUrl)
        } else {
            var currentTabs = tabs
            if (currentTabs.size >= maxAllowedTabs) {
                findEvictableTab(currentTabs, activeTabId)?.let { evict ->
                    destroyTabResources(evict.id)
                    currentTabs = currentTabs.filterNot { it.id == evict.id }
                    Toast.makeText(context, "Max $maxAllowedTabs tabs - recycled oldest tab", Toast.LENGTH_SHORT).show()
                }
            }
            val newTab = BrowserTab(
                title = runCatching { Uri.parse(rawUrl).host.orEmpty() }.getOrDefault("").ifBlank { "New Tab" },
                url = rawUrl
            )
            tabs = currentTabs + newTab
            if (switchToNewTab) {
                activeTabId = newTab.id
                resetSnifferForNewNavigation()
            }
            navigateInTab(newTab.id, rawUrl)
            if (!switchToNewTab) Toast.makeText(context, "Opened in background tab", Toast.LENGTH_SHORT).show()
        }
    }

    // Spawns a fresh Start Page tab within the allowed tab limit and switches focus to it.
    fun createNewStartTab() {
        val maxAllowedTabs = latestSettings.browserMaxTabs.coerceIn(1, 3)
        var currentTabs = tabs
        if (currentTabs.size >= maxAllowedTabs) {
            findEvictableTab(currentTabs, activeTabId)?.let { evict ->
                destroyTabResources(evict.id)
                currentTabs = currentTabs.filterNot { it.id == evict.id }
            }
        }
        val newTab = BrowserTab()
        tabs = currentTabs + newTab
        activeTabId = newTab.id
        urlInput = ""
        resetSnifferForNewNavigation()
    }

    // Switches active tab and updates omnibox and sniffer state accordingly.
    fun selectTab(tab: BrowserTab) {
        if (activeTabId != tab.id) {
            activeTabId = tab.id
            resetSnifferForNewNavigation()
            urlInput = if (tab.url == BrowserTab.START_PAGE_URL) "" else tab.url
        }
    }

    // Closes a tab, destroys its native WebView resources, and falls back to the neighboring tab.
    fun closeTab(tabId: String) {
        if (tabs.size <= 1) return
        destroyTabResources(tabId)
        val remaining = tabs.filterNot { it.id == tabId }
        tabs = remaining
        if (activeTabId == tabId) {
            val next = remaining.last()
            activeTabId = next.id
            urlInput = if (next.url == BrowserTab.START_PAGE_URL) "" else next.url
            resetSnifferForNewNavigation()
        }
    }

    // Opens a bookmark, automatically enabling ShreeVPN Pro WireGuard tunnel if flagged for VPN or global bookmark routing.
    fun openBookmarkSmart(bookmark: BrowserBookmark) {
        val st = latestSettings
        val shouldAutoVpn = bookmark.useVpn || st.browserVpnAutoBookmarks
        if (shouldAutoVpn && !st.browserVpnEnabled) {
            val nextSettings = st.copy(browserVpnEnabled = true)
            latestOnUpdateSettings(nextSettings)
            Toast.makeText(context, "ShreeVPN auto-enabled for ${bookmark.title}", Toast.LENGTH_SHORT).show()
        }
        showVpnPanel = false
        navigateTo(bookmark.url)
    }

    // Mounts the active tab's WebView inside the Compose viewport container and dispatches any pending load URL.
    fun attachActiveWebViewToContainer(container: FrameLayout, blockWebViewFocus: Boolean) {
        val wv = activeWebView ?: return
        container.descendantFocusability = if (blockWebViewFocus) {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS
        } else {
            ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        if (blockWebViewFocus && wv.hasFocus()) {
            wv.clearFocus()
        }
        if (container.childCount != 1 || container.getChildAt(0) !== wv) {
            container.removeAllViews()
            (wv.parent as? ViewGroup)?.removeView(wv)
            container.addView(
                wv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            wv.visibility = View.VISIBLE
            wv.alpha = 1f
            wv.onResume()
            wv.resumeTimers()
        }
        val deferred = pendingLoadUrls.remove(activeTabId)
        val fallbackUrl = tabs.find { it.id == activeTabId }?.url
        val toLoad = when {
            !deferred.isNullOrBlank() -> {
                initiatedLoadUrls[activeTabId] = deferred
                deferred
            }
            !fallbackUrl.isNullOrBlank() &&
                fallbackUrl != BrowserTab.START_PAGE_URL &&
                wv.url.isNullOrBlank() &&
                initiatedLoadUrls[activeTabId] != fallbackUrl -> {
                initiatedLoadUrls[activeTabId] = fallbackUrl
                fallbackUrl
            }
            else -> null
        }
        if (!toLoad.isNullOrBlank()) {
            wv.post { issueLoadUrl(wv, toLoad) }
        }
    }

    // Re-syncs document-start JavaScript injectors across every live tab after setting changes.
    fun syncScriptsForAllTabs() {
        if (tabWebViews.isEmpty()) return
        tabWebViews.forEach { (id, wv) -> syncDocumentStartScripts(id, wv) }
    }

    // Reloads browsing history snapshot from persistent store.
    fun refreshHistory() {
        historyItems = store.getBrowserHistory()
    }

    // Exits HTML5 fullscreen video mode cleanly and notifies WebChromeClient callback.
    fun dismissFullscreenVideo() {
        fullscreenVideoView = null
        fullscreenViewCallback?.onCustomViewHidden()
        fullscreenViewCallback = null
    }

    // Releases all WebViews, handlers, probes, cookies, and temporary blob streams on screen teardown.
    fun disposeAll() {
        mainHandler.removeCallbacksAndMessages(null)
        cancelActiveMediaProbes()
        probedUrls.clear()
        expandedHlsUrls.clear()
        flushBlockedStats()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { CookieManager.getInstance().flush() }
            runCatching { BrowserVpnManager.disconnectTunnel(context.applicationContext) }
        }
        activeBlobStreams.entries.forEach { (_, pair) ->
            runCatching { pair.second.close() }
            runCatching { pair.first.delete() }
        }
        activeBlobStreams.clear()
        val leftoverPopups = synchronized(activePopupWebViews) {
            activePopupWebViews.toList().also { activePopupWebViews.clear() }
        }
        leftoverPopups.forEach { popupWv ->
            runCatching {
                popupWv.stopLoading()
                popupWv.destroy()
            }
        }
        activePopupInspectors.set(0)
        if (latestSettings.browserAutoCleanCache) {
            StorageHygieneEngine.clearWebViewHttpCacheSafe(tabWebViews.values.firstOrNull())
        }
        tabDocStartHandlers.values.forEach { list -> list.forEach { runCatching { it.remove() } } }
        tabDocStartHandlers.clear()
        tabWebViews.values.forEach { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            runCatching {
                wv.stopLoading()
                wv.onPause()
                wv.destroy()
            }
        }
        tabWebViews.clear()
    }
}

/**
 * Remembers and binds a [ShreeSurfSession] lifecycle-safely to the active browser screen,
 * keeping WebView instances, ShreeVPN ProxyController, EasyList filters, and auto-recapture synced.
 */
@Composable
fun rememberShreeSurfSession(
    isScreenActive: Boolean,
    settings: NexusSettingsState,
    store: NexusStore,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    pendingRecapture: PendingRecaptureRequest?,
    onRecaptureCompleted: (PendingRecaptureRequest, DetectedMedia) -> Unit,
    cacheClearNonce: Int
): ShreeSurfSession {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val metrics = LocalNexusMetrics.current

    val session = remember(store) {
        ShreeSurfSession(
            context = context,
            store = store,
            scope = scope,
            focusManager = focusManager,
            isTvDevice = metrics.isTv
        ).also {
            it.vpnStatusText = if (settings.browserVpnEnabled) "${settings.browserVpnMode.label} active" else "ShreeVPN Off"
            it.lastAppliedDesktopMode = settings.desktopUserAgent
        }
    }

    val latestOnUpdateSettings by rememberUpdatedState(onUpdateSettings)
    val latestOnRecaptureCompleted by rememberUpdatedState(onRecaptureCompleted)
    SideEffect {
        session.syncComposeState(
            settings = settings,
            onUpdateSettings = latestOnUpdateSettings,
            pendingRecapture = pendingRecapture,
            onRecaptureCompleted = latestOnRecaptureCompleted
        )
    }

    // Auto-dismiss cross-domain popup prompt after a brief window.
    LaunchedEffect(session.blockedPopupPrompt) {
        if (session.blockedPopupPrompt != null) {
            delay(4_500L)
            session.blockedPopupPrompt = null
        }
    }

    // Handles expired-stream auto re-capture handoffs coming from the Video Player.
    LaunchedEffect(pendingRecapture?.requestId) {
        val req = pendingRecapture ?: return@LaunchedEffect
        val targetUrl = req.originPageUrl.ifBlank { "https://web.telegram.org/k/" }
        val targetHost = runCatching { Uri.parse(targetUrl).host.orEmpty() }.getOrDefault("")
        val existingTab = session.tabs.firstOrNull { tab ->
            tab.url.equals(targetUrl, ignoreCase = true) ||
                (targetHost.equals("web.telegram.org", ignoreCase = true) && tab.url.contains("web.telegram.org", ignoreCase = true))
        }
        if (existingTab != null) {
            session.activeTabId = existingTab.id
            if (!existingTab.url.equals(targetUrl, ignoreCase = true)) {
                session.navigateInTab(existingTab.id, targetUrl)
            } else if (req.telegramSourceUrl.isNotBlank()) {
                val refreshed = TelegramStreamProxy.rehydrateTelegramUrl(context, req.telegramSourceUrl, req.title, existingTab.url)
                if (refreshed != null) latestOnRecaptureCompleted(req, refreshed) else session.tabWebViews[existingTab.id]?.reload()
            } else {
                session.tabWebViews[existingTab.id]?.reload()
            }
        } else if (session.activeTab.url == BrowserTab.START_PAGE_URL) {
            session.navigateTo(targetUrl)
        } else {
            session.openUrlInNewTab(targetUrl, true)
        }
    }

    // Syncs filter lists & debounce rules whenever ShreeShield is enabled.
    LaunchedEffect(settings.shieldEnabled) {
        if (settings.shieldEnabled) {
            launch { EasyListEngine.syncEasyListLight(context) }
            launch { ShreePrivacyRulesEngine.syncDebounceRules(context) }
        }
    }

    // Re-injects document-start scripts across tabs when shield or VPN WebRTC settings change.
    LaunchedEffect(
        settings.shieldEnabled,
        settings.popupBlockEnabled,
        settings.browserVpnEnabled,
        settings.browserVpnBlockWebRtc,
        session.customBlockVersion,
        session.pausedShieldHosts
    ) {
        session.syncScriptsForAllTabs()
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            session.vpnPermissionNonce++
        } else {
            val currentSt = session.latestSettings
            if (currentSt.browserVpnEnabled) {
                latestOnUpdateSettings(currentSt.copy(browserVpnEnabled = false))
            }
            session.vpnStatusText = "Android VPN permission denied"
            Toast.makeText(context, "VPN permission is required for WireGuard tunnel", Toast.LENGTH_SHORT).show()
        }
    }

    SideEffect {
        session.onRequestVpnPermission = { intent ->
            runCatching { vpnPermissionLauncher.launch(intent) }.onFailure {
                session.vpnStatusText = "Unable to open VPN permission prompt"
            }
        }
    }

    // Keep UI/settings synced if user disconnects via foreground notification or Android OS revokes VPN.
    LaunchedEffect(Unit) {
        var sawConnected = BrowserVpnManager.isWireGuardTunnelActive()
        BrowserVpnManager.tunnelStateFlow.collect { state ->
            session.vpnStatusText = state.statusText
            if (state.isConnected) {
                sawConnected = true
            } else if (sawConnected) {
                sawConnected = false
                session.activeVpnNode = null
                session.isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                val currentSt = session.latestSettings
                if (currentSt.browserVpnEnabled && currentSt.browserVpnMode != BrowserVpnMode.SYSTEM_VPN) {
                    latestOnUpdateSettings(currentSt.copy(browserVpnEnabled = false))
                }
            }
        }
    }

    // Synchronizes WireGuard VpnService (or custom Orbot fallback) with ShreeVPN mode, config, or consent grant.
    LaunchedEffect(
        settings.browserVpnEnabled,
        settings.browserVpnModeId,
        settings.browserVpnCountryCode,
        settings.browserVpnProxyHost,
        settings.browserVpnProxyPort,
        settings.browserVpnWireGuardConfig,
        session.vpnPermissionNonce
    ) {
        session.isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
        if (!settings.browserVpnEnabled && !session.hasSyncedInitialProxy && !BrowserVpnManager.isWireGuardTunnelActive()) {
            session.hasSyncedInitialProxy = true
            return@LaunchedEffect
        }
        session.hasSyncedInitialProxy = true
        if (!settings.browserVpnEnabled) {
            val res = BrowserVpnManager.syncVpnTunnel(
                context = context,
                enabled = false,
                mode = settings.browserVpnMode
            )
            session.applyVpnSyncResult(res)
            return@LaunchedEffect
        }
        if (settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY && session.vpnNodes.isEmpty()) {
            session.refreshVpnNodesAndConnect(autoConnectIfEnabled = true)
        } else {
            val chosen = if (settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                BrowserVpnManager.selectBestNodeForCountry(settings.browserVpnCountryCode, session.vpnNodes)
            } else null
            val res = BrowserVpnManager.syncVpnTunnel(
                context = context,
                enabled = true,
                mode = settings.browserVpnMode,
                countryCode = settings.browserVpnCountryCode,
                proxyHost = settings.browserVpnProxyHost,
                proxyPort = settings.browserVpnProxyPort,
                wireGuardConfigText = settings.browserVpnWireGuardConfig,
                explicitNode = chosen
            )
            session.applyVpnSyncResult(res)
        }
    }

    // Auto-probes WireGuard edge nodes the first time the user opens the ShreeVPN dialog.
    LaunchedEffect(session.showVpnPanel) {
        if (session.showVpnPanel && session.vpnNodes.isEmpty() && !session.isPingingVpnNodes) {
            session.refreshVpnNodesAndConnect(autoConnectIfEnabled = settings.browserVpnEnabled)
        }
    }

    // Ensures the active tab's WebView and toolbar indicators stay aligned on tab switches.
    LaunchedEffect(session.activeTabId, session.isStartPage) {
        if (!session.isStartPage) {
            val active = session.getOrCreateWebView(session.activeTabId, context)
            session.syncNavButtons(active)
            val resolvedHost = runCatching { Uri.parse(session.activeTab.url).host.orEmpty() }.getOrDefault("")
            session.currentHost = resolvedHost
            if (!session.isAddressBarFocused) session.urlInput = session.activeTab.url
            session.pageProgress = active.progress.takeIf { it in 1..100 } ?: 100
        } else {
            if (!session.isAddressBarFocused) session.urlInput = ""
            session.pageProgress = 100
            session.canGoBack = false
            session.canGoForward = false
        }
    }

    // Watchdog prevents stalled progress bars when pages finish asynchronously.
    val isActiveTabLoading = !session.isStartPage && session.pageProgress in 1..99
    LaunchedEffect(session.activeTabId, isActiveTabLoading) {
        if (isActiveTabLoading) {
            delay(10_000L)
            if (session.pageProgress in 1..99) {
                val realProg = session.tabWebViews[session.activeTabId]?.progress ?: 100
                if (realProg >= 90 || realProg == 0) {
                    session.pageProgress = 100
                }
            }
        }
    }

    // Enforces user-configured max tab count when Settings reduces browserMaxTabs.
    val maxAllowedTabs = settings.browserMaxTabs.coerceIn(1, 3)
    LaunchedEffect(maxAllowedTabs) {
        if (session.tabs.size > maxAllowedTabs) {
            var remaining = session.tabs
            while (remaining.size > maxAllowedTabs) {
                val evict = session.findEvictableTab(remaining, session.activeTabId) ?: break
                session.destroyTabResources(evict.id)
                remaining = remaining.filterNot { it.id == evict.id }
            }
            session.tabs = remaining
        }
    }

    // Clears WebView HTTP cache safely when triggered from Storage Hygiene settings.
    LaunchedEffect(cacheClearNonce) {
        if (cacheClearNonce > 0) {
            StorageHygieneEngine.clearWebViewHttpCacheSafe(session.tabWebViews.values.firstOrNull())
        }
    }

    // Applies Desktop vs Mobile User-Agent switches across all mounted tabs and reloads live page.
    LaunchedEffect(settings.desktopUserAgent) {
        if (settings.desktopUserAgent == session.lastAppliedDesktopMode) return@LaunchedEffect
        session.lastAppliedDesktopMode = settings.desktopUserAgent
        session.tabWebViews.values.forEach { wv ->
            ShreeSurfCoreEngine.applyBrowserProfile(context, wv.settings, settings.desktopUserAgent)
            wv.setInitialScale(0)
        }
        if (!session.isStartPage) {
            session.loadErrorMessage = null
            session.activeWebView?.reload()
        }
    }

    // Pauses inactive background tabs (preserving Telegram keep-alive streams) to conserve TV CPU/RAM.
    LaunchedEffect(isScreenActive, session.activeTabId, settings.browserPauseInactiveTabs) {
        session.tabWebViews.forEach { (id, wv) ->
            val shouldBeActive = isScreenActive && id == session.activeTabId && !session.isStartPage
            if (shouldBeActive) {
                runCatching {
                    wv.onResume()
                    wv.resumeTimers()
                }
            } else if (settings.browserPauseInactiveTabs && !TelegramStreamProxy.isKeepAliveWebView(wv)) {
                runCatching { wv.onPause() }
            }
        }
    }

    // Syncs interactive DOM Element Picker highlight overlays on live pages.
    LaunchedEffect(settings.elementBlockMode, session.activeTabId) {
        if (settings.elementBlockMode) {
            session.isRightPanelExpanded = false
            session.showVpnPanel = false
        } else {
            session.pickerSelector = ""
            session.pickerTagLabel = ""
            session.pickerMatchCount = 0
            session.pickerCanExpand = false
            session.pickerCanShrink = false
        }
        if (!session.isStartPage) {
            session.activeWebView?.evaluateJavascript(EasyListEngine.getInteractiveElementPickerJs(settings.elementBlockMode), null)
        }
    }

    DisposableEffect(Unit) {
        onDispose { session.disposeAll() }
    }

    return session
}
