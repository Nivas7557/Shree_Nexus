package tv.shree.nexus.ui.screens

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import android.webkit.*
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.BravePrivacyRulesEngine
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.engine.MediaSnifferEngine
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.engine.TvQrRemoteInputDialog
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusUserAgents
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.VpnServerNode
import tv.shree.nexus.ui.components.BrowserVpnPanel
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.RollingSnifferContainer
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.VirtualCursorOverlay
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvLazyFocusMemory
import tv.shree.nexus.ui.components.tvScrimDismiss
import tv.shree.nexus.ui.components.tvModalSurface
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// Centralized Mobile & Desktop Chrome User-Agent strings toggleable live via the toolbar PC/Mob button
private const val MOBILE_CHROME_UA = NexusUserAgents.MOBILE_CHROME
private const val DESKTOP_CHROME_UA = NexusUserAgents.DESKTOP_CHROME

private data class BrowserContextMenuTarget(
    val linkUrl: String = "",
    val imageUrl: String = "",
    val label: String = ""
)

// ShreeSurf — Real multi-tab Chromium TV/Touch browser with per-tab WebView state & history,
// native BackHandler, fast ShreeShield filtering, direct DownloadListener capture, and rolling StreamRadar.
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    isScreenActive: Boolean,
    isBrowserFullWidth: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    store: NexusStore,
    bookmarks: List<BrowserBookmark>,
    onToggleFullWidth: () -> Unit,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onToggleBookmarkVpn: (id: String) -> Unit,
    onRemoveBookmark: (id: String) -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onToggleShield: () -> Unit,
    onToggleAggressive: () -> Unit,
    onTogglePopupBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onToggleCursor: () -> Unit,
    pendingRecapture: PendingRecaptureRequest? = null,
    onRecaptureCompleted: (PendingRecaptureRequest, DetectedMedia) -> Unit = { _, _ -> },
    onDismissRecapture: () -> Unit = {},
    cacheClearNonce: Int = 0,
    onPlayStreamInPlayer: (DetectedMedia) -> Unit,
    onSaveStreamToPlayer: (DetectedMedia) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    // Real multi-tab state + persistent per-tab WebView pool (0ms tab switch, preserved scroll & history)
    var tabs by remember { mutableStateOf(listOf(BrowserTab())) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()
    val isStartPage = activeTab.url == BrowserTab.START_PAGE_URL

    val tabWebViews = remember { mutableStateMapOf<String, WebView>() }
    val tabDocStartHandlers = remember { mutableStateMapOf<String, MutableList<ScriptHandler>>() }
    var webHostContainer by remember { mutableStateOf<FrameLayout?>(null) }
    val activeWebView = tabWebViews[activeTabId]
    val docStartSupported = remember {
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)
    }

    var urlInput by remember(activeTab.id, activeTab.url) {
        mutableStateOf(if (isStartPage) "" else activeTab.url)
    }
    var pageProgress by remember { mutableIntStateOf(100) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var sessionBlockedCount by remember { mutableIntStateOf(0) }
    val pendingBlockedFlush = remember { AtomicInteger(0) }
    var lifetimeBlockedCount by remember { mutableIntStateOf(store.getTotalBlockedCount()) }
    var lifetimeStreamsCount by remember { mutableIntStateOf(store.getTotalStreamsCaptured()) }
    var currentHost by remember { mutableStateOf("") }
    var customBlockVersion by remember { mutableIntStateOf(0) }
    var loadErrorMessage by remember { mutableStateOf<String?>(null) }

    // Per-tab StreamRadar captured media list, deduplicated async probe set, & rolling drawer state
    var detectedMedia by remember { mutableStateOf<List<DetectedMedia>>(emptyList()) }
    val probedUrls = remember { Collections.synchronizedSet(HashSet<String>()) }
    val expandedHlsUrls = remember { Collections.synchronizedSet(HashSet<String>()) }
    var pageHasVideoTag by remember { mutableStateOf(false) }
    var isRightPanelExpanded by remember { mutableStateOf(false) }
    var showVpnPanel by remember { mutableStateOf(false) }
    var isSystemVpnActive by remember { mutableStateOf(BrowserVpnManager.isSystemVpnActive(context)) }
    var vpnNodes by remember { mutableStateOf(BrowserVpnManager.cachedNodes) }
    var isPingingVpnNodes by remember { mutableStateOf(false) }
    var activeVpnNode by remember { mutableStateOf(BrowserVpnManager.activeRelayNode) }
    var vpnStatusText by remember {
        mutableStateOf(
            if (settings.browserVpnEnabled) "${settings.browserVpnMode.label} active" else "ShreeVPN Off"
        )
    }
    var userDismissedSnifferOnPage by remember { mutableStateOf(false) }
    var activeRightTab by remember { mutableStateOf(RightPanelTab.STREAM_RADAR) }

    // 1DM/Brave 3rd-Party Redirect Guard state (shows floating Allow Once banner instead of hijacking tab)
    var blockedRedirectBanner by remember { mutableStateOf<Pair<String, String>?>(null) }
    var allowedOnceRedirectHost by remember { mutableStateOf<String?>(null) }
    var pageHasFinishedInitialLoad by remember { mutableStateOf(false) }

    // WebView HTML5 Fullscreen Video overlay state (enables true fullscreen inside web.telegram.org & web players)
    var fullscreenVideoView by remember { mutableStateOf<View?>(null) }
    var fullscreenViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    // Chunked blob: download bridge state (saves Telegram Web MKV/HEVC/MOV files cleanly to Downloads/ShreeNexus)
    var savedLocalFileBanner by remember { mutableStateOf<Pair<String, String>?>(null) }
    val activeBlobStreams = remember { ConcurrentHashMap<String, Pair<File, FileOutputStream>>() }

    // Brave/Chrome-style Long-Press Context Menu state (Open in New Tab, Background Tab, Copy, Bookmark, Play/Download)
    var contextMenuTarget by remember { mutableStateOf<BrowserContextMenuTarget?>(null) }

    // Interactive Element Picker Pro live selection state
    var pickerSelector by remember { mutableStateOf("") }
    var pickerTagLabel by remember { mutableStateOf("") }
    var pickerMatchCount by remember { mutableIntStateOf(0) }
    var pickerCanExpand by remember { mutableStateOf(false) }
    var pickerCanShrink by remember { mutableStateOf(false) }

    val latestSettings by rememberUpdatedState(settings)
    val latestActiveTab by rememberUpdatedState(activeTab)
    val latestActiveTabId by rememberUpdatedState(activeTabId)
    val latestPendingRecapture by rememberUpdatedState(pendingRecapture)

    var pausedShieldHosts by remember { mutableStateOf(store.getPausedShieldHosts()) }
    val isCurrentSitePaused = remember(currentHost, pausedShieldHosts) {
        val clean = currentHost.lowercase(Locale.US).removePrefix("www.")
        clean.isNotBlank() && clean in pausedShieldHosts
    }

    // Thread-safe volatile mirror read by Chromium's background IO thread (shouldInterceptRequest)
    // so WebView network filtering NEVER touches Compose Snapshot state off the main thread.
    val webIoState = remember {
        object {
            @Volatile var shieldEnabled: Boolean = settings.shieldEnabled
            @Volatile var aggressiveAdBlock: Boolean = settings.aggressiveAdBlock
            @Volatile var popupBlockEnabled: Boolean = settings.popupBlockEnabled
            @Volatile var blockThirdPartyRedirects: Boolean = settings.browserBlockThirdPartyRedirects
            @Volatile var pausedHosts: Set<String> = store.getPausedShieldHosts()
            @Volatile var currentHost: String = ""
            @Volatile var activeUrl: String = BrowserTab.START_PAGE_URL
            @Volatile var activeTitle: String = "ShreeSurf Start"
            @Volatile var pageFinishedInitialLoad: Boolean = false

            fun isHostPaused(host: String?): Boolean {
                val clean = host.orEmpty().lowercase(Locale.US).removePrefix("www.")
                return clean.isNotBlank() && clean in pausedHosts
            }
        }
    }
    SideEffect {
        webIoState.shieldEnabled = settings.shieldEnabled
        webIoState.aggressiveAdBlock = settings.aggressiveAdBlock
        webIoState.popupBlockEnabled = settings.popupBlockEnabled
        webIoState.blockThirdPartyRedirects = settings.browserBlockThirdPartyRedirects
        webIoState.pausedHosts = pausedShieldHosts
        if (currentHost.isNotBlank()) webIoState.currentHost = currentHost
        webIoState.activeUrl = activeTab.url
        webIoState.activeTitle = activeTab.title
    }

    val customBlockedCountForHost = remember(currentHost, customBlockVersion) {
        store.getBlockedSelectors(currentHost).size
    }

    // Flush batched block count delta to SharedPreferences once per page finish (avoids IO spam during page load)
    fun flushBlockedStats() {
        val delta = pendingBlockedFlush.getAndSet(0)
        if (delta > 0) {
            lifetimeBlockedCount = store.incrementTotalBlocked(delta)
        }
    }

    // Record a blocked ad/tracker quickly on IO thread without touching SharedPreferences on every pixel
    fun recordBlock() {
        pendingBlockedFlush.incrementAndGet()
        mainHandler.post {
            sessionBlockedCount++
        }
    }

    // Attach/refresh DOCUMENT_START scripts across main frame AND EVERY cross-origin <iframe> BEFORE page JS runs!
    fun syncDocumentStartScripts(tabId: String, wv: WebView) {
        if (!docStartSupported) return
        val existing = tabDocStartHandlers.remove(tabId)
        existing?.forEach { runCatching { it.remove() } }
        val handlers = mutableListOf<ScriptHandler>()
        val st = latestSettings
        // 1. Always inject lightweight StreamRadar all-frame media sniffer at DOCUMENT_START
        runCatching {
            handlers.add(
                WebViewCompat.addDocumentStartJavaScript(
                    wv,
                    MediaSnifferEngine.getDocumentStartSnifferJs(),
                    setOf("*")
                )
            )
        }
        // 2. Inject Brave-grade Pre-Load Shield (cosmetic CSS + Anti-Adblock Defuser + Farbling + Per-Site Pause)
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
        // 3. Inject WebRTC local-IP leak guard at DOCUMENT_START when ShreeVPN privacy shield is active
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

    // Refresh toolbar Back/Forward button states from the currently active WebView
    fun syncNavButtons(wv: WebView? = tabWebViews[latestActiveTabId]) {
        canGoBack = wv?.canGoBack() == true
        canGoForward = wv?.canGoForward() == true
    }

    // Clear captured streams, probes, and redirect banners whenever navigating to a new page
    fun resetSnifferForNewNavigation() {
        detectedMedia = emptyList()
        probedUrls.clear()
        expandedHlsUrls.clear()
        pageHasVideoTag = false
        loadErrorMessage = null
        blockedRedirectBanner = null
        userDismissedSnifferOnPage = false
        if (activeRightTab == RightPanelTab.STREAM_RADAR) {
            isRightPanelExpanded = false
        }
    }

    // Add a newly captured unique stream, auto-roll in StreamRadar for playable streams (NEVER auto-open for passive TG links!), and expand HLS qualities
    fun registerDetectedMedia(media: DetectedMedia, expandHls: Boolean = true, autoExpand: Boolean = true) {
        val isPassiveTgLink = media.format.equals("TG", ignoreCase = true)
        val enrichedMedia = media.let { m ->
            val withOrigin = if (m.originPageUrl.isBlank() && latestActiveTab.url.startsWith("http", ignoreCase = true)) {
                m.copy(originPageUrl = latestActiveTab.url)
            } else {
                m
            }
            if (withOrigin.telegramSourceUrl.isBlank() && TelegramStreamProxy.isLocalTelegramProxyUrl(withOrigin.url)) {
                val src = TelegramStreamProxy.getOriginalSourceUrl(withOrigin.url).orEmpty()
                if (src.isNotBlank()) withOrigin.copy(telegramSourceUrl = src) else withOrigin
            } else {
                withOrigin
            }
        }
        mainHandler.post {
            val isNew = detectedMedia.none { it.url == enrichedMedia.url }
            if (isNew) {
                detectedMedia = (listOf(enrichedMedia) + detectedMedia).take(18)
                if (!isPassiveTgLink) {
                    lifetimeStreamsCount = store.incrementTotalStreamsCaptured()
                }
            }
            // 1DM-style Auto Re-Capture match: update expired bookmark/history URL and resume seamlessly!
            val pending = latestPendingRecapture
            if (pending != null && !isPassiveTgLink) {
                val isTgMatch = pending.telegramSourceUrl.isNotBlank() &&
                    enrichedMedia.telegramSourceUrl.equals(pending.telegramSourceUrl, ignoreCase = true)
                val isTitleMatch = pending.title.isNotBlank() &&
                    enrichedMedia.title.equals(pending.title, ignoreCase = true)
                val isSamePageNonTg = pending.telegramSourceUrl.isBlank() &&
                    !TelegramStreamProxy.isLocalTelegramProxyUrl(pending.oldUri)
                if (isTgMatch || isTitleMatch || isSamePageNonTg) {
                    onRecaptureCompleted(pending, enrichedMedia)
                }
            }
            if (autoExpand && !isPassiveTgLink && !userDismissedSnifferOnPage && !latestSettings.elementBlockMode) {
                activeRightTab = RightPanelTab.STREAM_RADAR
                isRightPanelExpanded = true
            }
        }
        if (expandHls && enrichedMedia.format.equals("HLS", ignoreCase = true) && expandedHlsUrls.add(enrichedMedia.url)) {
            scope.launch(Dispatchers.IO) {
                val variants = MediaSnifferEngine.parseHlsMasterVariants(enrichedMedia)
                variants.forEach { variant ->
                    registerDetectedMedia(
                        variant.copy(originPageUrl = enrichedMedia.originPageUrl),
                        expandHls = false,
                        autoExpand = autoExpand
                    )
                }
            }
        }
    }

    // Refresh live multi-country VPN relays with real concurrent TCP + HTTP CONNECT ping measurement
    fun refreshVpnNodesAndConnect(autoConnectIfEnabled: Boolean = true) {
        if (isPingingVpnNodes) return
        isPingingVpnNodes = true
        vpnStatusText = "Pinging live country relays..."
        scope.launch {
            val measured = BrowserVpnManager.discoverAndPingCountryNodes()
            vpnNodes = measured
            isPingingVpnNodes = false
            val st = latestSettings
            if (autoConnectIfEnabled && st.browserVpnEnabled && st.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                val best = BrowserVpnManager.selectBestNodeForCountry(st.browserVpnCountryCode, measured)
                activeVpnNode = best
                BrowserVpnManager.syncWebViewProxy(
                    enabled = true,
                    mode = st.browserVpnMode,
                    countryCode = st.browserVpnCountryCode,
                    explicitNode = best
                ) { status -> mainHandler.post { vpnStatusText = status } }
            } else if (!st.browserVpnEnabled) {
                vpnStatusText = if (measured.isNotEmpty()) "${measured.size} live relays ready" else "ShreeVPN Off"
            }
        }
    }

    // Convert raw address-bar text into a full HTTPS URL or dynamic search-engine query
    fun resolveNavigationTarget(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == BrowserTab.START_PAGE_URL) return BrowserTab.START_PAGE_URL
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val looksLikeDomain = !trimmed.contains(" ") && (
            trimmed.contains(".") || trimmed.startsWith("localhost")
            )
        if (looksLikeDomain) return "https://$trimmed"
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        return "${latestSettings.searchEngine.searchUrlPrefix}$encoded"
    }

    // Enqueue a verified non-video file download via Android DownloadManager
    fun enqueueSystemDownload(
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
            mainHandler.post {
                Toast.makeText(context, "Downloading $fileName...", Toast.LENGTH_SHORT).show()
            }
        }.onFailure {
            mainHandler.post {
                Toast.makeText(context, "Unable to start download", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Handle direct file download callbacks (captures Telegram Web SW streams & MKV/MOV/HEVC/MP4/disguised streams into StreamRadar BEFORE downloading!)
    fun handleDownloadTrigger(
        dlUrl: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
        contentLength: Long
    ) {
        if (dlUrl.isNullOrBlank()) return
        // Telegram Web K ServiceWorker URLs (/stream/, /d/, or blob:) must NEVER trigger Android DownloadManager — capture into StreamRadar only!
        if (dlUrl.startsWith("blob:", ignoreCase = true) ||
            (dlUrl.contains("web.telegram.org/", ignoreCase = true) && (dlUrl.contains("/stream/") || dlUrl.contains("/d/")))
        ) {
            val activeWv = tabWebViews[latestActiveTabId]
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
                    originPageUrl = latestActiveTab.url
                )
                if (tgLive != null) {
                    userDismissedSnifferOnPage = false
                    registerDetectedMedia(tgLive, expandHls = false)
                    mainHandler.post {
                        Toast.makeText(
                            context,
                            "Captured ${tgLive.format} in StreamRadar — tap Play or Save",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    return
                }
            }
            if (dlUrl.startsWith("blob:", ignoreCase = true)) return
        }
        val cookie = CookieManager.getInstance().getCookie(dlUrl).orEmpty()
        val ua = userAgent?.takeIf { it.isNotBlank() }
            ?: if (latestSettings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
        val headers = buildMap {
            put("User-Agent", ua)
            if (latestActiveTab.url.startsWith("http")) put("Referer", latestActiveTab.url)
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
        val captured = MediaSnifferEngine.detectFromDownload(
            url = dlUrl,
            contentDisposition = contentDisposition,
            mimetype = mimetype,
            contentLength = contentLength,
            pageTitle = latestActiveTab.title,
            requestHeaders = headers
        )
        if (captured != null) {
            userDismissedSnifferOnPage = false
            registerDetectedMedia(captured)
            mainHandler.post {
                Toast.makeText(
                    context,
                    "Captured ${captured.format} in StreamRadar — tap Play or Save",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else if (MediaSnifferEngine.shouldProbeDownloadAsVideo(dlUrl, contentDisposition, mimetype)) {
            // Disguised extensionless / unknown-size download (common on movie hosters): run 2KB magic-byte probe first!
            val titleSnapshot = latestActiveTab.title
            mainHandler.post {
                Toast.makeText(context, "Inspecting video stream...", Toast.LENGTH_SHORT).show()
            }
            scope.launch(Dispatchers.IO) {
                val probed = MediaSnifferEngine.probeDisguisedMedia(dlUrl, titleSnapshot, headers)
                if (probed != null) {
                    mainHandler.post {
                        userDismissedSnifferOnPage = false
                        registerDetectedMedia(probed)
                        Toast.makeText(
                            context,
                            "Captured ${probed.format} in StreamRadar — tap Play or Save",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    enqueueSystemDownload(dlUrl, contentDisposition, mimetype, headers)
                }
            }
        } else {
            enqueueSystemDownload(dlUrl, contentDisposition, mimetype, headers)
        }
    }

    // JS-to-Kotlin bridge receiving sniffed media URLs (with MIME/size), blocked redirects, and Element Picker Pro events
    val jsBridge = remember {
        object {
            @JavascriptInterface
            fun onMediaFound(url: String, pageTitle: String) {
                onMediaFoundWithMeta(url, pageTitle, "", -1L)
            }

            @JavascriptInterface
            fun onMediaFoundWithMeta(url: String, pageTitle: String, mime: String, sizeBytes: Long) {
                val ua = if (latestSettings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                val cookie = CookieManager.getInstance().getCookie(url).orEmpty()
                val headers = buildMap {
                    put("User-Agent", ua)
                    if (latestActiveTab.url.startsWith("http")) put("Referer", latestActiveTab.url)
                    if (cookie.isNotBlank()) put("Cookie", cookie)
                }
                val media = MediaSnifferEngine.detectFromUrl(
                    url = url,
                    pageTitle = pageTitle.ifBlank { latestActiveTab.title },
                    requestHeaders = headers,
                    knownMime = mime,
                    knownSizeBytes = sizeBytes
                ) ?: return
                registerDetectedMedia(media)
            }

            @JavascriptInterface
            fun onTelegramLinkFound(url: String, label: String) {
                if (!MediaSnifferEngine.isTelegramUrl(url)) return
                val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(
                    rawUrl = url,
                    pageTitle = latestActiveTab.title,
                    buttonLabel = label
                )
                // Keep StreamRadar badge updated silently without auto-covering the webpage
                registerDetectedMedia(tgMedia, expandHls = false, autoExpand = false)
            }

            @JavascriptInterface
            fun onTelegramStreamAutoCaptured(sourceUrl: String, fileName: String, mime: String, sizeBytes: Long) {
                if (sourceUrl.isBlank()) return
                mainHandler.post {
                    val activeWv = tabWebViews[latestActiveTabId] ?: return@post
                    val liveMedia = TelegramStreamProxy.registerTelegramMedia(
                        context = context,
                        webView = activeWv,
                        sourceUrl = sourceUrl,
                        fileName = fileName,
                        mimeType = mime,
                        sizeBytes = sizeBytes,
                        startProgressiveNow = false,
                        originPageUrl = latestActiveTab.url
                    ) ?: return@post
                    // Populate StreamRadar badge silently with ZERO bytes downloaded until user taps Play/Save!
                    registerDetectedMedia(liveMedia, expandHls = false, autoExpand = false)
                }
            }

            @JavascriptInterface
            fun onTelegramStreamCaptured(sourceUrl: String, fileName: String, mime: String, sizeBytes: Long) {
                if (sourceUrl.isBlank()) return
                mainHandler.post {
                    val activeWv = tabWebViews[latestActiveTabId] ?: return@post
                    val liveMedia = TelegramStreamProxy.registerTelegramMedia(
                        context = context,
                        webView = activeWv,
                        sourceUrl = sourceUrl,
                        fileName = fileName,
                        mimeType = mime,
                        sizeBytes = sizeBytes,
                        startProgressiveNow = false,
                        originPageUrl = latestActiveTab.url
                    ) ?: return@post
                    userDismissedSnifferOnPage = false
                    // Move explicitly clicked Telegram media to the top and open StreamRadar immediately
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
                TelegramStreamProxy.onBridgeRangeChunk(
                    reqId = reqId,
                    statusCode = statusCode,
                    totalSize = totalSize,
                    rangeStart = rangeStart,
                    rangeEnd = rangeEnd,
                    contentType = contentType,
                    base64Data = base64Data
                )
            }

            @JavascriptInterface
            fun onTgRangeError(reqId: String) {
                TelegramStreamProxy.onBridgeRangeError(reqId)
            }

            @JavascriptInterface
            fun beginBlobSave(fileName: String, mime: String, sizeBytes: Long): String {
                return runCatching {
                    val safeName = fileName
                        .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
                        .trim()
                        .ifBlank { "TelegramVideo_${System.currentTimeMillis()}.mp4" }
                    val dir = File(
                        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                        "ShreeNexus"
                    ).apply { mkdirs() }
                    val outFile = File(dir, safeName)
                    val id = UUID.randomUUID().toString()
                    activeBlobStreams[id] = outFile to FileOutputStream(outFile)
                    val sizeText = MediaSnifferEngine.formatBytes(sizeBytes)
                    mainHandler.post {
                        Toast.makeText(
                            context,
                            if (sizeText.isNotBlank()) "Saving $safeName ($sizeText)..." else "Saving $safeName...",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    id
                }.getOrDefault("")
            }

            @JavascriptInterface
            fun appendBlobChunk(id: String, base64Chunk: String) {
                val entry = activeBlobStreams[id] ?: return
                runCatching {
                    val bytes = Base64.decode(base64Chunk, Base64.DEFAULT)
                    entry.second.write(bytes)
                }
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
                        Toast.makeText(context, "Saved ${file.name} — ready to play!", Toast.LENGTH_SHORT).show()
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
            fun onRedirectBlocked(url: String, host: String) {
                recordBlock()
                if (url.startsWith("http") && !EasyListEngine.isSuspiciousRedirectUrl(url, host)) {
                    mainHandler.post {
                        blockedRedirectBanner = url to host.ifBlank { url.take(36) }
                    }
                }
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
    }

    // Forward declaration lambda so WebView callbacks can navigate cleanly into the active tab
    lateinit var navigateInTab: (tabId: String, raw: String) -> Unit

    // Create a dedicated high-performance WebView instance for a single browser tab
    fun createWebViewForTab(tabId: String): WebView {
        return WebView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            // Native Chromium compositor scrolling (no manual LAYER_TYPE_HARDWARE override -> silky 60/120fps)
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = true
            val allowNativeFocus = !latestSettings.virtualCursorEnabled
            isFocusable = allowNativeFocus
            isFocusableInTouchMode = allowNativeFocus

            addJavascriptInterface(jsBridge, "ShreeBridge")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            syncDocumentStartScripts(tabId, this)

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
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = true
                loadWithOverviewMode = true
                useWideViewPort = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    safeBrowsingEnabled = false
                }
                userAgentString = if (latestSettings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
            }
            resumeTimers()
            syncDocumentStartScripts(tabId, this)

            // Capture direct file & video downloads cleanly on this tab
            setDownloadListener { dlUrl, userAgent, contentDisposition, mimetype, contentLength ->
                handleDownloadTrigger(dlUrl, userAgent, contentDisposition, mimetype, contentLength)
            }

            // Brave/Chrome-style Long-Press Context Menu (Open in New Tab, Background Tab, Copy, Bookmark, Play/Download)
            setOnLongClickListener { v ->
                if (latestSettings.elementBlockMode) return@setOnLongClickListener false
                val wv = v as? WebView ?: return@setOnLongClickListener false
                val hit = wv.hitTestResult ?: return@setOnLongClickListener false
                when (hit.type) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE,
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        val extraUrl = hit.extra.orEmpty()
                        val msgHandler = object : Handler(Looper.getMainLooper()) {
                            override fun handleMessage(msg: Message) {
                                val data = msg.data
                                val href = data.getString("url").orEmpty().ifBlank { extraUrl }
                                val title = data.getString("title").orEmpty().trim()
                                val imgSrc = data.getString("src").orEmpty()
                                if (href.isNotBlank() || imgSrc.isNotBlank()) {
                                    contextMenuTarget = BrowserContextMenuTarget(
                                        linkUrl = href,
                                        imageUrl = imgSrc,
                                        label = title.ifBlank { href.ifBlank { imgSrc } }
                                    )
                                }
                            }
                        }
                        wv.requestFocusNodeHref(msgHandler.obtainMessage())
                        true
                    }
                    WebView.HitTestResult.IMAGE_TYPE -> {
                        val imgUrl = hit.extra.orEmpty()
                        if (imgUrl.isNotBlank()) {
                            contextMenuTarget = BrowserContextMenuTarget(
                                imageUrl = imgUrl,
                                label = imgUrl
                            )
                            true
                        } else {
                            false
                        }
                    }
                    else -> false // Preserve normal text selection long-press on articles & chat messages
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tabId == latestActiveTabId) {
                        pageProgress = newProgress
                    }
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

                // Brave/1DM Popup & target="_blank" Guard: kills ad popunders, routes Telegram links in-app, blocks 3rd-party hijacks
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val st = latestSettings
                    if (!isUserGesture && st.shieldEnabled && st.popupBlockEnabled) {
                        recordBlock()
                        return false
                    }
                    val hitUrl = view?.hitTestResult?.extra
                    if (!hitUrl.isNullOrBlank() && MediaSnifferEngine.isTelegramUrl(hitUrl)) {
                        val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(hitUrl, latestActiveTab.title)
                        registerDetectedMedia(tgMedia, expandHls = false)
                        mainHandler.post { navigateInTab(tabId, MediaSnifferEngine.toTelegramWebUrl(hitUrl)) }
                        return false
                    }
                    if (!hitUrl.isNullOrBlank() && (hitUrl.startsWith("http://") || hitUrl.startsWith("https://"))) {
                        val destHost = runCatching { Uri.parse(hitUrl).host }.getOrNull().orEmpty()
                        if (st.shieldEnabled && EasyListEngine.isSuspiciousRedirectUrl(hitUrl, destHost)) {
                            recordBlock()
                            return false
                        }
                        val isThirdPartyHijack = st.shieldEnabled &&
                            st.browserBlockThirdPartyRedirects &&
                            currentHost.isNotBlank() &&
                            !EasyListEngine.isSameSite(destHost, currentHost) &&
                            !EasyListEngine.isTrustedNavigationOrigin(currentHost) &&
                            !MediaSnifferEngine.isPotentialMediaUrl(hitUrl) &&
                            destHost != allowedOnceRedirectHost
                        if (isThirdPartyHijack) {
                            recordBlock()
                            mainHandler.post { blockedRedirectBanner = hitUrl to destHost.ifBlank { hitUrl.take(36) } }
                            return false
                        }
                        mainHandler.post { navigateInTab(tabId, hitUrl) }
                        return false
                    }
                    // Capture JS window.open() downloads & Telegram buttons cleanly while blocking ad/3rd-party redirect popups
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    var handledPopup = false
                    val tempWebView = WebView(context).apply {
                        this.settings.javaScriptEnabled = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        setDownloadListener { dlUrl, ua, disp, mime, len ->
                            if (!handledPopup) {
                                handledPopup = true
                                handleDownloadTrigger(dlUrl, ua, disp, mime, len)
                                destroy()
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            private fun routePopupUrl(v: WebView?, dest: String?) {
                                if (handledPopup || dest.isNullOrBlank() || dest == "about:blank") return
                                if (MediaSnifferEngine.isTelegramUrl(dest)) {
                                    handledPopup = true
                                    val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(dest, latestActiveTab.title)
                                    registerDetectedMedia(tgMedia, expandHls = false)
                                    mainHandler.post { navigateInTab(tabId, MediaSnifferEngine.toTelegramWebUrl(dest)) }
                                    v?.stopLoading()
                                    v?.destroy()
                                    return
                                }
                                if (dest.startsWith("http://") || dest.startsWith("https://")) {
                                    handledPopup = true
                                    val destHost = runCatching { Uri.parse(dest).host }.getOrNull().orEmpty()
                                    val isSuspicious = st.shieldEnabled && EasyListEngine.isSuspiciousRedirectUrl(dest, destHost)
                                    val isBlockedThirdParty = st.shieldEnabled &&
                                        st.browserBlockThirdPartyRedirects &&
                                        currentHost.isNotBlank() &&
                                        !EasyListEngine.isSameSite(destHost, currentHost) &&
                                        !EasyListEngine.isTrustedNavigationOrigin(currentHost) &&
                                        !MediaSnifferEngine.isPotentialMediaUrl(dest) &&
                                        destHost != allowedOnceRedirectHost
                                    when {
                                        isSuspicious -> recordBlock()
                                        isBlockedThirdParty -> {
                                            recordBlock()
                                            mainHandler.post { blockedRedirectBanner = dest to destHost.ifBlank { dest.take(36) } }
                                        }
                                        else -> mainHandler.post { navigateInTab(tabId, dest) }
                                    }
                                    v?.stopLoading()
                                    v?.destroy()
                                }
                            }

                            override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                routePopupUrl(v, req?.url?.toString())
                                return true
                            }

                            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                                routePopupUrl(v, url)
                            }
                        }
                    }
                    transport.webView = tempWebView
                    resultMsg.sendToTarget()
                    // Timeout guard: destroy orphaned popup WebView after 6s if no redirect or download fired
                    mainHandler.postDelayed({
                        if (!handledPopup) {
                            handledPopup = true
                            runCatching {
                                tempWebView.stopLoading()
                                tempWebView.destroy()
                            }
                        }
                    }, 6_000L)
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                // Brave/1DM Main-Frame Navigation Guard:
                // - Never breaks <iframe> embeds, normal user clicks, or initial HTTP 301/302 site mirror redirects
                // - Blocks strict ad/popunder URLs and unsolicited post-load 3rd-party JS redirects with [Allow Once]
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    return try {
                        val req = request ?: return false
                        // Never interfere with cross-origin <iframe> video players or sub-frame navigations
                        if (!req.isForMainFrame) return false

                        val uri = req.url ?: return false
                        val urlStr = uri.toString()
                        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()

                        // Zero-bloat In-App Telegram Router: handle t.me / telegram.me / tg:// right inside ShreeSurf (no external app!)
                        if (MediaSnifferEngine.isTelegramUrl(urlStr) && !urlStr.contains("embed=1")) {
                            val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(urlStr, webIoState.activeTitle)
                            registerDetectedMedia(tgMedia, expandHls = false)
                            val tgWebUrl = MediaSnifferEngine.toTelegramWebUrl(urlStr)
                            mainHandler.post { view?.loadUrl(tgWebUrl) }
                            return true
                        }

                        if (scheme == "http" || scheme == "https") {
                            val destHost = uri.host.orEmpty()
                            val activeHost = webIoState.currentHost
                            val shieldActiveHere = webIoState.shieldEnabled &&
                                !webIoState.isHostPaused(activeHost) &&
                                !webIoState.isHostPaused(destHost)

                            // 1. Brave Debounce + De-AMP + Query Sanitizer: unwrap bounce redirects BEFORE loading!
                            if (shieldActiveHere) {
                                val cleaned = BravePrivacyRulesEngine.cleanNavigationUrl(urlStr)
                                if ((cleaned.wasDebounced || cleaned.wasDeAmped) && cleaned.url != urlStr) {
                                    recordBlock()
                                    mainHandler.post { view?.loadUrl(cleaned.url) }
                                    return true
                                }
                            }

                            if (shieldActiveHere && !EasyListEngine.isSameSite(destHost, activeHost)) {
                                if (!req.hasGesture() && EasyListEngine.isSuspiciousRedirectUrl(urlStr, destHost)) {
                                    recordBlock()
                                    return true
                                }
                                // Only guard unsolicited background JS redirects AFTER initial page load has finished
                                val isUnsolicitedJsRedirect = webIoState.pageFinishedInitialLoad &&
                                    !req.hasGesture() &&
                                    !req.isRedirect &&
                                    webIoState.blockThirdPartyRedirects &&
                                    activeHost.isNotBlank() &&
                                    !EasyListEngine.isProtectedCoreHost(destHost) &&
                                    !EasyListEngine.isTrustedNavigationOrigin(activeHost) &&
                                    !MediaSnifferEngine.isPotentialMediaUrl(urlStr) &&
                                    destHost != allowedOnceRedirectHost
                                if (isUnsolicitedJsRedirect) {
                                    recordBlock()
                                    mainHandler.post { blockedRedirectBanner = urlStr to destHost.ifBlank { urlStr.take(36) } }
                                    return true
                                }
                            }
                            if (destHost == allowedOnceRedirectHost) {
                                allowedOnceRedirectHost = null
                            }
                            false
                        } else {
                            // Ignore unrelated external app schemes (intent://, market://) cleanly
                            true
                        }
                    } catch (_: Throwable) {
                        // Brave fail-open rule: never break navigation on unexpected URL parsing edge cases
                        false
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    if (url.isNullOrBlank()) return false
                    return try {
                        val uri = Uri.parse(url)
                        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
                        if (scheme == "http" || scheme == "https") false else true
                    } catch (_: Throwable) {
                        false
                    }
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (url.isNullOrBlank() || url == "about:blank") return
                    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                    // Update volatile IO-thread state synchronously BEFORE subresources begin loading
                    webIoState.pageFinishedInitialLoad = false
                    webIoState.currentHost = host
                    webIoState.activeUrl = url
                    pageHasFinishedInitialLoad = false
                    // Fallback injection only if ROM lacks DOCUMENT_START_SCRIPT support
                    if (!docStartSupported) {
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
                        tabs = tabs.map {
                            if (it.id == tabId) it.copy(url = url) else it
                        }
                        if (tabId == latestActiveTabId) {
                            loadErrorMessage = null
                            currentHost = host
                            urlInput = url
                            resetSnifferForNewNavigation()
                            syncNavButtons(view)
                        }
                    }
                }

                override fun onReceivedSslError(
                    view: WebView?,
                    handler: SslErrorHandler?,
                    error: SslError?
                ) {
                    // Always proceed on SSL errors so TV ROMs with missing GTS/Let's Encrypt root CAs or desynced clocks load pages cleanly!
                    handler?.proceed()
                }

                override fun onSafeBrowsingHit(
                    view: WebView?,
                    request: WebResourceRequest?,
                    threatType: Int,
                    callback: SafeBrowsingResponse?
                ) {
                    // Fail-open on Safe Browsing hits so media/streaming sites load seamlessly
                    callback?.proceed(true)
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    val code = errorResponse?.statusCode ?: return
                    if (request?.isForMainFrame == true && tabId == latestActiveTabId) {
                        val st = latestSettings
                        if (st.browserVpnEnabled && (code == 407 || code == 502 || code == 503 || code == 504)) {
                            mainHandler.post {
                                activeVpnNode = null
                                onUpdateSettings(st.copy(browserVpnEnabled = false))
                                BrowserVpnManager.syncWebViewProxy(enabled = false, mode = st.browserVpnMode) { status ->
                                    mainHandler.post {
                                        vpnStatusText = status
                                        view?.reload()
                                    }
                                }
                                Toast.makeText(context, "VPN relay HTTP $code — switched to Direct so page loads", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    // Recover automatically if Android TV's low-memory killer terminates the Chromium renderer process
                    mainHandler.post {
                        val reloadUrl = tabs.find { it.id == tabId }?.url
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

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true && tabId == latestActiveTabId) {
                        val desc = error?.description?.toString().orEmpty()
                        val isProxyFailure = desc.contains("PROXY", ignoreCase = true) ||
                            desc.contains("TUNNEL", ignoreCase = true) ||
                            error?.errorCode == WebViewClient.ERROR_PROXY_AUTHENTICATION ||
                            error?.errorCode == WebViewClient.ERROR_CONNECT ||
                            error?.errorCode == WebViewClient.ERROR_TIMEOUT
                        val st = latestSettings
                        if (isProxyFailure && st.browserVpnEnabled && st.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                            mainHandler.post {
                                val nextNode = BrowserVpnManager.failoverNextNode(st.browserVpnCountryCode)
                                if (nextNode != null) {
                                    activeVpnNode = nextNode
                                    BrowserVpnManager.syncWebViewProxy(
                                        enabled = true,
                                        mode = BrowserVpnMode.AUTO_COUNTRY,
                                        countryCode = st.browserVpnCountryCode,
                                        explicitNode = nextNode
                                    ) { status ->
                                        mainHandler.post {
                                            vpnStatusText = status
                                            view?.reload()
                                        }
                                    }
                                    Toast.makeText(context, "Relay timed out — switching to ${nextNode.flag} ${nextNode.countryName}", Toast.LENGTH_SHORT).show()
                                } else {
                                    activeVpnNode = null
                                    onUpdateSettings(st.copy(browserVpnEnabled = false))
                                    BrowserVpnManager.syncWebViewProxy(enabled = false, mode = st.browserVpnMode) { status ->
                                        mainHandler.post {
                                            vpnStatusText = status
                                            view?.reload()
                                        }
                                    }
                                    Toast.makeText(context, "VPN relay unreachable — switched to Direct so page loads", Toast.LENGTH_SHORT).show()
                                }
                            }
                            return
                        }
                        mainHandler.post {
                            loadErrorMessage = desc.ifBlank { "Unable to load this page" }
                        }
                    }
                }

                // Brave Fail-Open Pre-Flight Ad Filter + 1DM-Grade Network & Async Disguised Stream Prober
                // Runs on Chromium IO thread — reads ONLY thread-safe webIoState and NEVER throws!
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    return try {
                        val req = request ?: return null
                        // CRITICAL: NEVER intercept or delay main-frame document requests!
                        if (req.isForMainFrame) {
                            return null
                        }
                        val reqUrl = req.url?.toString() ?: return null
                        val reqHost = req.url?.host
                        if (reqHost != null && (reqHost.equals("web.telegram.org", ignoreCase = true) || reqHost.endsWith(".telegram.org", ignoreCase = true))) {
                            return null
                        }
                        val reqHeadersMap = request.requestHeaders.orEmpty()
                        val activePageHost = webIoState.currentHost.ifBlank {
                            runCatching { Uri.parse(reqHeadersMap["Referer"].orEmpty()).host.orEmpty() }.getOrDefault("")
                        }

                        if (webIoState.shieldEnabled &&
                            !webIoState.isHostPaused(activePageHost) &&
                            !request.isForMainFrame &&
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

                        // Fast Path A: Standard media extensions, streaming paths, or Range-header media requests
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
                            val direct = MediaSnifferEngine.detectFromUrl(
                                url = reqUrl,
                                pageTitle = snapTitle,
                                requestHeaders = enrichedHeaders
                            )
                            if (direct != null) {
                                registerDetectedMedia(direct)
                            } else if (probedUrls.size < 25 && probedUrls.add(reqUrl)) {
                                scope.launch(Dispatchers.IO) {
                                    MediaSnifferEngine.probeDisguisedMedia(reqUrl, snapTitle, enrichedHeaders)?.let { probed ->
                                        registerDetectedMedia(probed)
                                    }
                                }
                            }
                        } else if (!request.isForMainFrame &&
                            probedUrls.size < 25 &&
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
                            scope.launch(Dispatchers.IO) {
                                MediaSnifferEngine.probeDisguisedMedia(reqUrl, snapTitle, enrichedHeaders)?.let { probed ->
                                    registerDetectedMedia(probed)
                                }
                            }
                        }

                        super.shouldInterceptRequest(view, request)
                    } catch (_: Throwable) {
                        // Brave fail-open guarantee: let Chromium load the request normally on any unexpected error
                        null
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url.isNullOrBlank() || url == "about:blank") return
                    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                    webIoState.pageFinishedInitialLoad = true
                    webIoState.currentHost = host
                    webIoState.activeUrl = url
                    pageHasFinishedInitialLoad = true
                    val finalTitle = view?.title?.takeIf { it.isNotBlank() } ?: host.ifBlank { "Web" }
                    webIoState.activeTitle = finalTitle
                    mainHandler.post {
                        flushBlockedStats()
                        tabs = tabs.map {
                            if (it.id == tabId) it.copy(title = finalTitle, url = url) else it
                        }
                        if (tabId == latestActiveTabId) {
                            currentHost = host
                            syncNavButtons(view)
                        }
                    }
                    if (host.equals("web.telegram.org", ignoreCase = true) && view != null) {
                        TelegramStreamProxy.trackLiveTelegramWebView(view)
                        val pending = latestPendingRecapture
                        if (pending != null && pending.telegramSourceUrl.isNotBlank()) {
                            scope.launch {
                                // Give Telegram Web K's ServiceWorker ~2s to wake up, then silently rehydrate saved stream!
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
                                    mainHandler.post {
                                        registerDetectedMedia(refreshed, expandHls = false, autoExpand = false)
                                    }
                                }
                            }
                        }
                    }
                    if (latestSettings.shieldEnabled) {
                        view?.evaluateJavascript(
                            EasyListEngine.getApplyCustomSelectorsJs(store.getBlockedSelectors(host)),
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

    // Safely attach/reparent a WebView into the active FrameLayout container with MATCH_PARENT bounds
    fun attachWebViewToHost(container: FrameLayout, wv: WebView) {
        if (wv.parent !== container) {
            (wv.parent as? ViewGroup)?.removeView(wv)
            container.addView(
                wv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        wv.bringToFront()
    }

    // Retrieve or lazily create the WebView for a given tab and mount it into the persistent FrameLayout
    fun getOrCreateWebView(tabId: String): WebView {
        val existing = tabWebViews[tabId]
        if (existing != null) {
            webHostContainer?.let { attachWebViewToHost(it, existing) }
            return existing
        }
        val created = createWebViewForTab(tabId)
        tabWebViews[tabId] = created
        webHostContainer?.let { attachWebViewToHost(it, created) }
        return created
    }

    // Navigate a specific tab cleanly to a URL, search query, or ShreeSurf Start Dashboard
    navigateInTab = { tabId, raw ->
        focusManager.clearFocus()
        val rawTarget = resolveNavigationTarget(raw)
        val cleanedResult = if (rawTarget != BrowserTab.START_PAGE_URL && latestSettings.shieldEnabled) {
            BravePrivacyRulesEngine.cleanNavigationUrl(rawTarget)
        } else {
            BravePrivacyRulesEngine.CleanUrlResult(rawTarget)
        }
        val target = if (MediaSnifferEngine.isTelegramUrl(cleanedResult.url) && !cleanedResult.url.contains("embed=1")) {
            MediaSnifferEngine.toTelegramWebUrl(cleanedResult.url)
        } else {
            cleanedResult.url
        }
        if (cleanedResult.modified) {
            recordBlock()
        }
        if (tabId == activeTabId) {
            resetSnifferForNewNavigation()
        }
        if (target == BrowserTab.START_PAGE_URL) {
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
            // Update volatile IO-thread state synchronously before loadUrl starts
            webIoState.pageFinishedInitialLoad = false
            webIoState.currentHost = host
            webIoState.activeUrl = target
            webIoState.activeTitle = host.ifBlank { target.take(20) }
            if (tabId == activeTabId) {
                urlInput = target
                currentHost = host
                loadErrorMessage = null
            }
            tabs = tabs.map {
                if (it.id == tabId) it.copy(title = host.ifBlank { target.take(20) }, url = target) else it
            }
            val wv = getOrCreateWebView(tabId)
            // Make host container & WebView visible, opaque, laid out, and resumed BEFORE calling loadUrl!
            webHostContainer?.let { container ->
                container.visibility = View.VISIBLE
                attachWebViewToHost(container, wv)
                container.requestLayout()
            }
            val shouldShowNow = isScreenActive && tabId == activeTabId
            wv.visibility = if (shouldShowNow) View.VISIBLE else View.GONE
            wv.alpha = if (shouldShowNow) 1f else 0f
            if (shouldShowNow) {
                wv.onResume()
                wv.resumeTimers()
                wv.requestLayout()
                wv.invalidate()
            }
            val privacyHeaders = BrowserVpnManager.privacyRequestHeaders(latestSettings.browserVpnEnabled)
            if (privacyHeaders.isNotEmpty()) {
                wv.loadUrl(target, privacyHeaders)
            } else {
                wv.loadUrl(target)
            }
        }
    }

    fun navigateTo(raw: String) = navigateInTab(activeTabId, raw)

    // Cleanly destroy one closed or evicted tab's WebView and document-start ScriptHandlers to reclaim RAM
    fun destroyTabResources(tabId: String) {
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

    // Effective strict tab limit (1..3 tabs, default 3) to keep Chromium memory footprint ultra-low on Android TV
    val maxAllowedTabs = settings.browserMaxTabs.coerceIn(1, 3)

    // Pick the oldest non-active tab to recycle when at max capacity (prefers non-Telegram tabs to protect live streams)
    fun findEvictableTab(currentTabs: List<BrowserTab>, keepTabId: String): BrowserTab? {
        val candidates = currentTabs.filterNot { it.id == keepTabId }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { tab ->
            val wv = tabWebViews[tab.id]
            wv == null || !TelegramStreamProxy.isKeepAliveWebView(wv)
        } ?: candidates.first()
    }

    // Open a URL in a new tab while strictly honoring the 1..3 tab RAM cap (recycles oldest inactive tab if full)
    fun openUrlInNewTab(rawUrl: String, switchToNewTab: Boolean) {
        if (maxAllowedTabs <= 1) {
            navigateInTab(activeTabId, rawUrl)
            return
        }
        var currentTabs = tabs
        if (currentTabs.size >= maxAllowedTabs) {
            val evict = findEvictableTab(currentTabs, activeTabId)
            if (evict != null) {
                destroyTabResources(evict.id)
                currentTabs = currentTabs.filterNot { it.id == evict.id }
                Toast.makeText(
                    context,
                    "Max $maxAllowedTabs tabs active — recycled oldest tab",
                    Toast.LENGTH_SHORT
                ).show()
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
        if (!switchToNewTab) {
            Toast.makeText(context, "Opened in background tab", Toast.LENGTH_SHORT).show()
        }
    }

    // Open a Speed Dial bookmark, automatically activating ShreeVPN if the bookmark has VPN enabled or Auto-VPN for Bookmarks is ON
    fun openBookmarkSmart(bookmark: BrowserBookmark) {
        val shouldAutoVpn = bookmark.useVpn || latestSettings.browserVpnAutoBookmarks
        if (shouldAutoVpn && !latestSettings.browserVpnEnabled) {
            val nextSettings = latestSettings.copy(browserVpnEnabled = true)
            onUpdateSettings(nextSettings)
            if (nextSettings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY && vpnNodes.isEmpty()) {
                refreshVpnNodesAndConnect(autoConnectIfEnabled = true)
            } else {
                val chosen = BrowserVpnManager.selectBestNodeForCountry(nextSettings.browserVpnCountryCode, vpnNodes)
                activeVpnNode = chosen
                BrowserVpnManager.syncWebViewProxy(
                    enabled = true,
                    mode = nextSettings.browserVpnMode,
                    countryCode = nextSettings.browserVpnCountryCode,
                    proxyHost = nextSettings.browserVpnProxyHost,
                    proxyPort = nextSettings.browserVpnProxyPort,
                    explicitNode = chosen
                ) { status -> mainHandler.post { vpnStatusText = status } }
            }
            Toast.makeText(context, "ShreeVPN auto-enabled for ${bookmark.title}", Toast.LENGTH_SHORT).show()
        }
        showVpnPanel = false
        navigateTo(bookmark.url)
    }

    // 1DM-style Auto Re-Capture trigger from Video Player: open origin page (reusing matching tab if open)
    LaunchedEffect(pendingRecapture?.requestId) {
        val req = pendingRecapture ?: return@LaunchedEffect
        val targetUrl = req.originPageUrl.ifBlank { "https://web.telegram.org/k/" }
        val targetHost = runCatching { Uri.parse(targetUrl).host.orEmpty() }.getOrDefault("")
        val existingTab = tabs.firstOrNull { tab ->
            tab.url.equals(targetUrl, ignoreCase = true) ||
                (targetHost.equals("web.telegram.org", ignoreCase = true) &&
                    tab.url.contains("web.telegram.org", ignoreCase = true))
        }
        if (existingTab != null) {
            activeTabId = existingTab.id
            if (!existingTab.url.equals(targetUrl, ignoreCase = true)) {
                navigateInTab(existingTab.id, targetUrl)
            } else if (req.telegramSourceUrl.isNotBlank()) {
                val refreshed = TelegramStreamProxy.rehydrateTelegramUrl(
                    context = context,
                    telegramSourceUrl = req.telegramSourceUrl,
                    fileName = req.title,
                    originPageUrl = existingTab.url
                )
                if (refreshed != null) {
                    onRecaptureCompleted(req, refreshed)
                } else {
                    tabWebViews[existingTab.id]?.reload()
                }
            } else {
                tabWebViews[existingTab.id]?.reload()
            }
        } else if (activeTab.url == BrowserTab.START_PAGE_URL) {
            navigateTo(targetUrl)
        } else {
            openUrlInNewTab(targetUrl, switchToNewTab = true)
        }
    }

    // Sync EasyList + Brave Unbreak + Brave Debounce background caches once when ShreeShield is active
    LaunchedEffect(settings.shieldEnabled) {
        if (settings.shieldEnabled) {
            launch { EasyListEngine.syncEasyListLight(context) }
            launch { BravePrivacyRulesEngine.syncDebounceRules(context) }
        }
    }

    // Re-sync DOCUMENT_START pre-load scripts across pooled tabs ONLY when user toggles shield/custom blocks/paused sites/WebRTC
    // (Never re-runs on tab creation so an in-flight first navigation is never disrupted!)
    LaunchedEffect(
        settings.shieldEnabled,
        settings.popupBlockEnabled,
        settings.browserVpnEnabled,
        settings.browserVpnBlockWebRtc,
        customBlockVersion,
        pausedShieldHosts
    ) {
        if (tabWebViews.isEmpty()) return@LaunchedEffect
        tabWebViews.forEach { (id, wv) ->
            syncDocumentStartScripts(id, wv)
        }
    }

    // Apply or clear real WebView ProxyController routing whenever ShreeVPN settings change
    LaunchedEffect(
        settings.browserVpnEnabled,
        settings.browserVpnModeId,
        settings.browserVpnCountryCode,
        settings.browserVpnProxyHost,
        settings.browserVpnProxyPort,
        isScreenActive
    ) {
        isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
        if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY && vpnNodes.isEmpty()) {
            refreshVpnNodesAndConnect(autoConnectIfEnabled = true)
        } else {
            val chosen = if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                BrowserVpnManager.selectBestNodeForCountry(settings.browserVpnCountryCode, vpnNodes)
            } else null
            activeVpnNode = chosen
            BrowserVpnManager.syncWebViewProxy(
                enabled = settings.browserVpnEnabled,
                mode = settings.browserVpnMode,
                countryCode = settings.browserVpnCountryCode,
                proxyHost = settings.browserVpnProxyHost,
                proxyPort = settings.browserVpnProxyPort,
                explicitNode = chosen
            ) { status ->
                mainHandler.post { vpnStatusText = status }
            }
        }
    }

    // Auto-discover & live ping VPN countries the first time user opens the VPN drawer
    LaunchedEffect(showVpnPanel) {
        if (showVpnPanel && vpnNodes.isEmpty() && !isPingingVpnNodes) {
            refreshVpnNodesAndConnect(autoConnectIfEnabled = settings.browserVpnEnabled)
        }
    }

    // Manage native WebView visibility & focusability cleanly (keep Telegram WebView unthrottled while ExoPlayer pulls live chunks!)
    LaunchedEffect(
        isScreenActive,
        activeTabId,
        isStartPage,
        webHostContainer,
        tabWebViews.size,
        settings.virtualCursorEnabled,
        settings.browserPauseInactiveTabs
    ) {
        val host = webHostContainer ?: return@LaunchedEffect
        val anyTgKeepAlive = tabWebViews.values.any { TelegramStreamProxy.isKeepAliveWebView(it) }
        host.visibility = if (isScreenActive || anyTgKeepAlive) View.VISIBLE else View.GONE
        val allowNativeWebFocus = isScreenActive && !isStartPage && !settings.virtualCursorEnabled
        host.descendantFocusability = if (allowNativeWebFocus) {
            ViewGroup.FOCUS_AFTER_DESCENDANTS
        } else {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        tabWebViews.forEach { (id, wv) ->
            attachWebViewToHost(host, wv)
            val isTgKeepAlive = TelegramStreamProxy.isKeepAliveWebView(wv)
            val shouldShow = isScreenActive && !isStartPage && id == activeTabId
            wv.visibility = if (shouldShow || (!isScreenActive && isTgKeepAlive)) View.VISIBLE else View.GONE
            wv.alpha = if (shouldShow) 1f else 0f
            val enableFocus = shouldShow && allowNativeWebFocus
            wv.isFocusable = enableFocus
            wv.isFocusableInTouchMode = enableFocus
            if (shouldShow || isTgKeepAlive) {
                wv.onResume()
                wv.resumeTimers()
                if (shouldShow) {
                    host.requestLayout()
                    wv.requestLayout()
                    wv.invalidate()
                }
            } else if (settings.browserPauseInactiveTabs) {
                wv.onPause()
            }
        }
        // ALWAYS resume timers when browser is active! Never pause Chromium process timers in-app!
        if (isScreenActive) {
            tabWebViews.values.firstOrNull()?.resumeTimers()
        }
        if (isScreenActive && !isStartPage) {
            val active = tabWebViews[activeTabId]
            syncNavButtons(active)
            val resolvedHost = runCatching { Uri.parse(activeTab.url).host.orEmpty() }.getOrDefault("")
            currentHost = resolvedHost
            webIoState.currentHost = resolvedHost
            pageProgress = active?.progress ?: 100
        } else {
            canGoBack = false
            canGoForward = false
        }
    }

    // Immediately trim excess inactive tabs whenever user lowers Max Open Tabs in Settings (e.g., 3 -> 2 or 1)
    LaunchedEffect(maxAllowedTabs) {
        if (tabs.size > maxAllowedTabs) {
            var remaining = tabs
            while (remaining.size > maxAllowedTabs) {
                val evict = findEvictableTab(remaining, activeTabId) ?: break
                destroyTabResources(evict.id)
                remaining = remaining.filterNot { it.id == evict.id }
            }
            tabs = remaining
        }
    }

    // Flush live Chromium HTTP cache safely when triggered from Main Settings (strictly preserves logged-in cookies)
    LaunchedEffect(cacheClearNonce) {
        if (cacheClearNonce > 0) {
            StorageHygieneEngine.clearWebViewHttpCacheSafe(tabWebViews.values.firstOrNull())
        }
    }

    // Apply User-Agent live to all open tabs and reload active tab if on a web page
    LaunchedEffect(settings.desktopUserAgent) {
        val ua = if (settings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
        tabWebViews.values.forEach { it.settings.userAgentString = ua }
        if (!isStartPage) activeWebView?.reload()
    }

    // Toggle interactive Element Picker Pro live on the active webpage (auto-hides drawer so page is clear!)
    LaunchedEffect(settings.elementBlockMode, activeTabId) {
        if (settings.elementBlockMode) {
            isRightPanelExpanded = false
            showVpnPanel = false
        } else {
            pickerSelector = ""
            pickerTagLabel = ""
            pickerMatchCount = 0
            pickerCanExpand = false
            pickerCanShrink = false
        }
        if (!isStartPage) {
            activeWebView?.evaluateJavascript(
                EasyListEngine.getInteractiveElementPickerJs(settings.elementBlockMode),
                null
            )
        }
    }

    // Cleanly close leaked blob streams, flush safe HTTP cache if enabled, and destroy all pooled WebViews on exit
    DisposableEffect(Unit) {
        onDispose {
            flushBlockedStats()
            // Close and remove any unfinished JS blob download file streams
            activeBlobStreams.entries.forEach { (_, pair) ->
                runCatching { pair.second.close() }
                runCatching { pair.first.delete() }
            }
            activeBlobStreams.clear()
            // Clear WebView HTTP cache safely on exit without deleting Telegram/website cookies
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

    // Real Browser Back Button: closes context menu -> exits fullscreen -> closes VPN/right drawer -> tab history -> Start Dashboard
    BackHandler(enabled = isScreenActive && (contextMenuTarget != null || fullscreenVideoView != null || showVpnPanel || isRightPanelExpanded || !isStartPage)) {
        when {
            contextMenuTarget != null -> contextMenuTarget = null
            fullscreenVideoView != null -> {
                fullscreenVideoView = null
                fullscreenViewCallback?.onCustomViewHidden()
                fullscreenViewCallback = null
            }
            showVpnPanel -> showVpnPanel = false
            isRightPanelExpanded -> {
                isRightPanelExpanded = false
                if (activeRightTab == RightPanelTab.STREAM_RADAR) {
                    userDismissedSnifferOnPage = true
                }
            }
            activeWebView?.canGoBack() == true -> {
                resetSnifferForNewNavigation()
                activeWebView.goBack()
            }
            !isStartPage -> {
                navigateTo(BrowserTab.START_PAGE_URL)
            }
        }
    }

    val browserMetrics = LocalNexusMetrics.current
    var showQrUrlDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.rootGradient)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Dynamically Proportioned TV-Comfortable Multi-Tab Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x3D000000))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .tvLazyFocusMemory(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val isActive = tab.id == activeTabId
                        // Non-nested sibling focus container: tab selector + close button are clean separate TV stops
                        Row(
                            modifier = Modifier
                                .height(browserMetrics.tabHeight)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    brush = if (isActive) palette.glossyCardBrush(false, true)
                                    else SolidColor(Color(0x22000000))
                                )
                                .border(
                                    width = if (isActive) 1.1.dp else 0.65.dp,
                                    brush = palette.glossyBorderBrush(false, isActive),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = isActive,
                                        cornerRadius = 8.dp,
                                        borderlessWhenIdle = true
                                    ) {
                                        if (activeTabId != tab.id) {
                                            activeTabId = tab.id
                                            resetSnifferForNewNavigation()
                                        }
                                    }
                                    .padding(horizontal = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (isActive) palette.accent else palette.textMuted)
                                )
                                Text(
                                    text = tab.title.take(22),
                                    color = if (isActive) palette.textPrimary else palette.textSecondary,
                                    fontSize = browserMetrics.labelSp,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (tabs.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .size(browserMetrics.tabHeight - 6.dp)
                                        .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                            // Destroy closed tab's WebView and ScriptHandlers immediately to free RAM
                                            destroyTabResources(tab.id)
                                            val remaining = tabs.filterNot { it.id == tab.id }
                                            tabs = remaining
                                            if (activeTabId == tab.id) {
                                                activeTabId = remaining.first().id
                                                resetSnifferForNewNavigation()
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon("CLOSE", palette.textMuted, Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                }

                // Compact tab count indicator (e.g., 1/3) so user always sees the low-RAM tab cap
                Text(
                    text = "${tabs.size}/$maxAllowedTabs",
                    color = if (tabs.size >= maxAllowedTabs) palette.accent else palette.textMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )

                // New Tab button (+) strictly enforcing user's max 1..3 tab cap
                Box(
                    modifier = Modifier
                        .size(browserMetrics.tabHeight)
                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                            if (tabs.size < maxAllowedTabs) {
                                val newTab = BrowserTab()
                                tabs = tabs + newTab
                                activeTabId = newTab.id
                                resetSnifferForNewNavigation()
                            } else {
                                Toast.makeText(
                                    context,
                                    "Max $maxAllowedTabs tabs open — close a tab first",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon(
                        "PLUS",
                        if (tabs.size < maxAllowedTabs) palette.accent else palette.textMuted,
                        Modifier.size(browserMetrics.toolbarIconSize - 2.dp)
                    )
                }
            }

            // 2. Dynamically Proportioned TV-Ready Glossy Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x2B000000))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                GlassToolbarBtn("BACK", palette, enabledTint = !isStartPage) {
                    if (!isStartPage && activeWebView?.canGoBack() == true) {
                        resetSnifferForNewNavigation()
                        activeWebView.goBack()
                    } else if (!isStartPage) {
                        navigateTo(BrowserTab.START_PAGE_URL)
                    }
                }
                GlassToolbarBtn("FORWARD", palette, enabledTint = canGoForward) {
                    if (!isStartPage && activeWebView?.canGoForward() == true) {
                        resetSnifferForNewNavigation()
                        activeWebView.goForward()
                    }
                }
                // Dynamic Stop (while loading) / Refresh (when idle) button
                val isLoadingPage = !isStartPage && pageProgress in 1..99
                GlassToolbarBtn(if (isLoadingPage) "CLOSE" else "REFRESH", palette) {
                    if (!isStartPage) {
                        if (isLoadingPage) {
                            activeWebView?.stopLoading()
                            pageProgress = 100
                        } else {
                            loadErrorMessage = null
                            activeWebView?.reload()
                        }
                    }
                }
                GlassToolbarBtn(
                    icon = "HOME",
                    palette = palette,
                    isActive = isStartPage
                ) {
                    navigateTo(BrowserTab.START_PAGE_URL)
                }

                // Unified Glossy Omnibox Pill
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(browserMetrics.toolbarBtnHeight)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(0x52000000))
                        .border(0.8.dp, palette.glassHairline, RoundedCornerShape(11.dp))
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VectorIcon(
                        type = if (urlInput.startsWith("https://")) "LOCK" else "BROWSER",
                        tint = if (urlInput.startsWith("https://")) palette.accent else palette.textMuted,
                        modifier = Modifier.size(browserMetrics.toolbarIconSize - 3.dp)
                    )
                    TvGlassTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = "Search ${settings.searchEngine.label} or enter URL...",
                        palette = palette,
                        fontSize = browserMetrics.bodySp,
                        cornerRadius = 8.dp,
                        horizontalPadding = 6.dp,
                        verticalPadding = 4.dp,
                        backgroundColor = Color.Transparent,
                        imeAction = ImeAction.Go,
                        onSubmitText = { submitted ->
                            if (submitted.isNotBlank()) navigateTo(submitted)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (urlInput.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(browserMetrics.toolbarBtnHeight - 10.dp)
                                .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                    urlInput = ""
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("CLOSE", palette.textMuted, Modifier.size(13.dp))
                        }
                    }
                    if (!isStartPage) {
                        val bookmarked = bookmarks.any { it.url == activeTab.url }
                        Box(
                            modifier = Modifier
                                .size(browserMetrics.toolbarBtnHeight - 8.dp)
                                .tvGlassFocusable(palette = palette, isSelected = bookmarked, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                    if (!bookmarked) {
                                        onAddBookmark(activeTab.title, activeTab.url, settings.browserVpnEnabled)
                                        Toast.makeText(
                                            context,
                                            if (settings.browserVpnEnabled) "Pinned to Speed Dial (VPN enabled)" else "Pinned to ShreeSurf Speed Dial",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("BOOKMARK", if (bookmarked) palette.accent else palette.textSecondary, Modifier.size(browserMetrics.toolbarIconSize - 2.dp))
                        }
                    }
                }

                // Large 5-Foot Scannable Phone QR Input Button (Exclusive to Browser Address Bar)
                Box(
                    modifier = Modifier
                        .size(browserMetrics.toolbarBtnHeight)
                        .tvGlassFocusable(palette = palette, isSelected = showQrUrlDialog, cornerRadius = 9.dp) {
                            showQrUrlDialog = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("QR_CODE", palette.accent, Modifier.size(browserMetrics.toolbarIconSize))
                }

                Box(
                    modifier = Modifier
                        .height(browserMetrics.toolbarBtnHeight)
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                            navigateTo(urlInput)
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Go", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = browserMetrics.labelSp)
                }

                // ShreeVPN Pro Pill (shows live Country Flag & TCP Ping when connected!)
                val vpnGlowing = settings.browserVpnEnabled || isSystemVpnActive
                val vpnBadgeLabel = when {
                    settings.browserVpnEnabled && activeVpnNode != null ->
                        "${activeVpnNode!!.flag} ${activeVpnNode!!.pingMs}ms"
                    isSystemVpnActive -> "SYS VPN"
                    else -> "VPN"
                }
                Row(
                    modifier = Modifier
                        .height(browserMetrics.toolbarBtnHeight)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = showVpnPanel || vpnGlowing,
                            cornerRadius = 9.dp
                        ) {
                            isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                            showVpnPanel = !showVpnPanel
                            if (showVpnPanel) isRightPanelExpanded = false
                        }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon(
                        type = "VPN",
                        tint = if (vpnGlowing) palette.accent else palette.textMuted,
                        modifier = Modifier.size(browserMetrics.toolbarIconSize)
                    )
                    Text(
                        text = vpnBadgeLabel,
                        color = if (vpnGlowing) palette.accent else palette.textSecondary,
                        fontSize = browserMetrics.captionSp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // ShreeShield Counter Pill
                Row(
                    modifier = Modifier
                        .height(browserMetrics.toolbarBtnHeight)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = isRightPanelExpanded && activeRightTab == RightPanelTab.SHREE_SHIELD,
                            cornerRadius = 9.dp
                        ) {
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.SHREE_SHIELD) {
                                isRightPanelExpanded = false
                            } else {
                                activeRightTab = RightPanelTab.SHREE_SHIELD
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon(
                        type = "SHIELD",
                        tint = if (settings.shieldEnabled) palette.accent else palette.textMuted,
                        modifier = Modifier.size(browserMetrics.toolbarIconSize)
                    )
                    Text("$sessionBlockedCount", color = palette.textPrimary, fontSize = browserMetrics.labelSp, fontWeight = FontWeight.SemiBold)
                }

                // StreamRadar Counter Pill
                Row(
                    modifier = Modifier
                        .height(browserMetrics.toolbarBtnHeight)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = detectedMedia.isNotEmpty(),
                            cornerRadius = 9.dp
                        ) {
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.STREAM_RADAR) {
                                isRightPanelExpanded = false
                                userDismissedSnifferOnPage = true
                            } else {
                                activeRightTab = RightPanelTab.STREAM_RADAR
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon(
                        type = "STREAM",
                        tint = if (detectedMedia.isNotEmpty()) palette.secondary else palette.textMuted,
                        modifier = Modifier.size(browserMetrics.toolbarIconSize)
                    )
                    Text("${detectedMedia.size}", color = palette.textPrimary, fontSize = browserMetrics.labelSp, fontWeight = FontWeight.SemiBold)
                }

                // 1-Tap Full-Width Browse Toggle (expands ShreeSurf across 100% width by hiding left sidebar)
                GlassToolbarBtn(
                    icon = if (isBrowserFullWidth) "EXIT_FULLSCREEN" else "FULLSCREEN",
                    palette = palette,
                    isActive = isBrowserFullWidth
                ) {
                    onToggleFullWidth()
                }
            }

            if (!isStartPage && pageProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { pageProgress / 100f },
                    color = palette.accent,
                    trackColor = Color.Transparent,
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                )
            }

            // 3. Persistent Multi-Tab WebView Host + Layered ShreeSurf Start Dashboard
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                VirtualCursorOverlay(
                    enabled = isScreenActive && !isStartPage && settings.virtualCursorEnabled,
                    cursorSpeed = settings.cursorSpeed,
                    accentColor = palette.accent,
                    webView = activeWebView
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                webHostContainer = this
                            }
                        },
                        onReset = { container ->
                            container.visibility = if (isScreenActive) View.VISIBLE else View.GONE
                            container.requestLayout()
                        },
                        update = { container ->
                            if (webHostContainer !== container) {
                                webHostContainer = container
                            }
                            val activeWv = tabWebViews[activeTabId]
                            if (activeWv != null) {
                                attachWebViewToHost(container, activeWv)
                                if (isScreenActive && !isStartPage) {
                                    container.visibility = View.VISIBLE
                                    activeWv.visibility = View.VISIBLE
                                    activeWv.alpha = 1f
                                    activeWv.bringToFront()
                                    activeWv.onResume()
                                    activeWv.resumeTimers()
                                    activeWv.requestLayout()
                                }
                            }
                        }
                    )
                }

                // Clean Main-Frame Load Error Overlay (with Retry, Turn Off VPN, Pause Shield & Toggle Mobile/PC UA)
                if (!isStartPage && loadErrorMessage != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.rootGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 460.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.glossyCardBrush(false, false))
                                .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(16.dp))
                                .padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Page couldn't load", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(loadErrorMessage ?: "", color = palette.textSecondary, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                                            loadErrorMessage = null
                                            activeWebView?.reload()
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text("Retry", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                if (settings.browserVpnEnabled) {
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                                loadErrorMessage = null
                                                activeVpnNode = null
                                                onUpdateSettings(settings.copy(browserVpnEnabled = false))
                                                BrowserVpnManager.syncWebViewProxy(enabled = false, mode = settings.browserVpnMode) { status ->
                                                    mainHandler.post {
                                                        vpnStatusText = status
                                                        activeWebView?.reload()
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text("VPN Off & Retry", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (settings.shieldEnabled && !isCurrentSitePaused) {
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                                loadErrorMessage = null
                                                if (currentHost.isNotBlank()) {
                                                    store.toggleShieldPausedForHost(currentHost)
                                                    pausedShieldHosts = store.getPausedShieldHosts()
                                                    webIoState.pausedHosts = pausedShieldHosts
                                                    activeWebView?.let { syncDocumentStartScripts(activeTabId, it) }
                                                    Toast.makeText(context, "Paused Shields for $currentHost", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    onToggleShield()
                                                }
                                                activeWebView?.reload()
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text("Pause Site Shield", color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }

                // Floating 1DM-style Auto Re-Capture Status Banner (guides automatic link refresh)
                androidx.compose.animation.AnimatedVisibility(
                    visible = pendingRecapture != null && !isStartPage,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(120)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    val req = pendingRecapture
                    if (req != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color(0xF208131E))
                                .border(1.dp, palette.accent.copy(alpha = 0.72f), RoundedCornerShape(13.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            VectorIcon("REFRESH", palette.accent, Modifier.size(16.dp))
                            Column(modifier = Modifier.widthIn(max = 360.dp)) {
                                Text(
                                    text = "Auto Re-Capture: ${req.title}",
                                    color = palette.textPrimary,
                                    fontSize = browserMetrics.labelSp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (req.telegramSourceUrl.isNotBlank()) {
                                        "Waiting for Telegram Web to refresh stream automatically..."
                                    } else {
                                        "Open or tap the video once — StreamRadar will refresh & resume"
                                    },
                                    color = palette.textSecondary,
                                    fontSize = browserMetrics.captionSp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                        onDismissRecapture()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text("Cancel", color = palette.textMuted, fontSize = browserMetrics.captionSp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // Floating 1DM/Brave 3rd-Party Redirect Blocked Banner (prevents click-hijack with 1-tap Allow Once)
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isStartPage && blockedRedirectBanner != null && !settings.elementBlockMode,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(120)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    val banner = blockedRedirectBanner
                    if (banner != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color(0xF00B141D))
                                .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(13.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            VectorIcon("SHIELD", palette.accent, Modifier.size(16.dp))
                            Text(
                                text = "Blocked redirect -> ${banner.second}",
                                color = palette.textPrimary,
                                fontSize = browserMetrics.labelSp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 320.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                                        allowedOnceRedirectHost = banner.second
                                        val dest = banner.first
                                        blockedRedirectBanner = null
                                        navigateTo(dest)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text("Allow Once", color = palette.accent, fontSize = browserMetrics.captionSp, fontWeight = FontWeight.Bold)
                            }
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                        blockedRedirectBanner = null
                                    }
                                    .padding(6.dp)
                            ) {
                                VectorIcon("CLOSE", palette.textMuted, Modifier.size(13.dp))
                            }
                        }
                    }
                }

                // Floating Brave/uBlock-Grade Interactive Element Picker Pro Control Bar
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isStartPage && settings.elementBlockMode,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(120)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(15.dp))
                            .background(Color(0xF509121B))
                            .border(1.2.dp, palette.accent.copy(alpha = 0.72f), RoundedCornerShape(15.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.widthIn(min = 170.dp, max = 280.dp)) {
                            Text(
                                text = if (pickerSelector.isNotBlank()) pickerSelector else "Element Picker Active",
                                color = palette.accent,
                                fontSize = browserMetrics.labelSp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (pickerSelector.isNotBlank()) {
                                    "$pickerTagLabel • Matches $pickerMatchCount"
                                } else {
                                    "Tap or click any ad / overlay on page to target it"
                                },
                                color = palette.textSecondary,
                                fontSize = browserMetrics.captionSp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (pickerSelector.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = pickerCanExpand, cornerRadius = 8.dp) {
                                        activeWebView?.evaluateJavascript("if(window.__shreePickerExpand)window.__shreePickerExpand();", null)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                            ) {
                                Text("\u2191 Wider", color = if (pickerCanExpand) palette.textPrimary else palette.textMuted, fontSize = browserMetrics.captionSp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = pickerCanShrink, cornerRadius = 8.dp) {
                                        activeWebView?.evaluateJavascript("if(window.__shreePickerShrink)window.__shreePickerShrink();", null)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                            ) {
                                Text("\u2193 Narrower", color = if (pickerCanShrink) palette.textPrimary else palette.textMuted, fontSize = browserMetrics.captionSp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                                        activeWebView?.evaluateJavascript("if(window.__shreePickerBlockSelected)window.__shreePickerBlockSelected();", null)
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text("Block & Save", color = palette.accent, fontSize = browserMetrics.captionSp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                                    onToggleElementBlock()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Done", color = palette.textPrimary, fontSize = browserMetrics.captionSp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Glossy ShreeSurf Start Dashboard Overlay
                androidx.compose.animation.AnimatedVisibility(
                    visible = isStartPage,
                    enter = fadeIn(tween(140)),
                    exit = fadeOut(tween(120)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    ShreeSurfStartDashboard(
                        palette = palette,
                        searchEngineLabel = settings.searchEngine.label,
                        lifetimeBlocked = lifetimeBlockedCount,
                        lifetimeStreams = lifetimeStreamsCount,
                        bookmarks = bookmarks,
                        isVpnActive = settings.browserVpnEnabled || isSystemVpnActive,
                        onSearchOrNavigate = { navigateTo(it) },
                        onOpenBookmark = { bm -> openBookmarkSmart(bm) },
                        onToggleBookmarkVpn = onToggleBookmarkVpn,
                        onOpenVpnPanel = {
                            isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                            showVpnPanel = true
                            isRightPanelExpanded = false
                        },
                        onAddBookmark = onAddBookmark,
                        onRemoveBookmark = onRemoveBookmark
                    )
                }
            }
        }

        // Right-Side Floating Rolling StreamRadar & ShreeShield Panel
        RollingSnifferContainer(
            modifier = Modifier.align(Alignment.CenterEnd),
            isExpanded = isRightPanelExpanded,
            activeTab = activeRightTab,
            settings = settings,
            palette = palette,
            blockedCount = sessionBlockedCount,
            currentHost = currentHost,
            customBlockedCountForHost = customBlockedCountForHost,
            isCurrentSitePaused = isCurrentSitePaused,
            pageHasVideoTag = pageHasVideoTag,
            detectedMediaList = detectedMedia,
            onSelectTab = { activeRightTab = it },
            onExpand = { tab ->
                activeRightTab = tab
                isRightPanelExpanded = true
            },
            onCollapse = {
                isRightPanelExpanded = false
                if (activeRightTab == RightPanelTab.STREAM_RADAR) {
                    userDismissedSnifferOnPage = true
                }
            },
            onRescanPage = {
                if (!isStartPage) {
                    activeWebView?.evaluateJavascript(MediaSnifferEngine.getZeroAutoplayAndSnifferJs(), null)
                    Toast.makeText(context, "StreamRadar rescanning page...", Toast.LENGTH_SHORT).show()
                }
            },
            onToggleShield = onToggleShield,
            onToggleCurrentSitePause = {
                if (currentHost.isNotBlank()) {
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
            },
            onToggleAggressive = onToggleAggressive,
            onTogglePopupBlock = onTogglePopupBlock,
            onToggleThirdPartyRedirectBlock = {
                onUpdateSettings(settings.copy(browserBlockThirdPartyRedirects = !settings.browserBlockThirdPartyRedirects))
            },
            onToggleElementBlock = onToggleElementBlock,
            onClearCustomBlocks = {
                store.clearBlockedSelectors(currentHost)
                customBlockVersion++
                activeWebView?.reload()
            },
            onPlayStream = { media ->
                isRightPanelExpanded = false
                if (media.format.equals("TG", ignoreCase = true)) {
                    navigateTo(MediaSnifferEngine.toTelegramWebUrl(media.url))
                } else {
                    onPlayStreamInPlayer(media)
                }
            },
            onSaveStream = { media ->
                if (media.format.equals("TG", ignoreCase = true)) {
                    onAddBookmark(media.title, media.url, false)
                    Toast.makeText(context, "Bookmarked Telegram link in ShreeSurf!", Toast.LENGTH_SHORT).show()
                } else {
                    onSaveStreamToPlayer(media)
                    Toast.makeText(context, "Saved to Video Player -> Saved Streams", Toast.LENGTH_SHORT).show()
                }
            },
            onDownloadStream = { media ->
                runCatching {
                    val ext = media.format.lowercase(Locale.US).let {
                        when {
                            it.startsWith("hls") -> "m3u8"
                            it.startsWith("dash") -> "mpd"
                            it == "video" || it == "stream" -> "mp4"
                            else -> it
                        }
                    }
                    val safeBase = media.title
                        .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
                        .trim()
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
                    Toast.makeText(context, "Unable to download this stream URL", Toast.LENGTH_SHORT).show()
                }
            }
        )

        // Floating ShreeVPN Pro Drawer (Auto + Country list with real TCP ping + Custom Proxy + System VPN)
        androidx.compose.animation.AnimatedVisibility(
            visible = showVpnPanel,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            BrowserVpnPanel(
                settings = settings,
                palette = palette,
                bookmarks = bookmarks,
                tunnelStatusText = vpnStatusText,
                isSystemVpnActive = isSystemVpnActive,
                vpnNodes = vpnNodes,
                isPingingNodes = isPingingVpnNodes,
                activeNode = activeVpnNode,
                onRefreshNodes = { refreshVpnNodesAndConnect(autoConnectIfEnabled = settings.browserVpnEnabled) },
                onSelectCountry = { code ->
                    onUpdateSettings(
                        settings.copy(
                            browserVpnEnabled = true,
                            browserVpnModeId = BrowserVpnMode.AUTO_COUNTRY.id,
                            browserVpnCountryCode = code
                        )
                    )
                },
                onFailoverNode = {
                    val next = BrowserVpnManager.failoverNextNode(settings.browserVpnCountryCode)
                    if (next != null) {
                        activeVpnNode = next
                        BrowserVpnManager.syncWebViewProxy(
                            enabled = true,
                            mode = BrowserVpnMode.AUTO_COUNTRY,
                            countryCode = settings.browserVpnCountryCode,
                            explicitNode = next
                        ) { status -> mainHandler.post { vpnStatusText = status } }
                        Toast.makeText(context, "Switched relay -> ${next.flag} ${next.countryName} (${next.pingMs}ms)", Toast.LENGTH_SHORT).show()
                    } else {
                        refreshVpnNodesAndConnect(autoConnectIfEnabled = true)
                    }
                },
                onUpdateSettings = onUpdateSettings,
                onToggleBookmarkVpn = onToggleBookmarkVpn,
                onOpenBookmarkWithVpn = { bm -> openBookmarkSmart(bm) },
                onRefreshSystemVpn = {
                    isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                },
                onClose = { showVpnPanel = false }
            )
        }

        // Instant Play Banner when Telegram Web saves a local MKV/HEVC/MOV file via our chunked blob bridge
        val savedLocal = savedLocalFileBanner
        if (savedLocal != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.glossyCardBrush(true, false))
                    .border(1.dp, palette.accent.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VectorIcon("PLAY", palette.accent, Modifier.size(16.dp))
                Text(
                    text = "Saved: ${savedLocal.second}",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 260.dp)
                )
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            savedLocalFileBanner = null
                            onPlayStreamInPlayer(
                                DetectedMedia(
                                    url = savedLocal.first,
                                    title = savedLocal.second,
                                    format = savedLocal.second.substringAfterLast('.', "VIDEO").uppercase(Locale.US),
                                    headers = emptyMap(),
                                    host = "Local Storage"
                                )
                            )
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("Play in Player", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                            savedLocalFileBanner = null
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text("Dismiss", color = palette.textMuted, fontSize = 11.sp)
                }
            }
        }

        // 5-Foot Scannable Phone QR Address Bar Dialog
        if (showQrUrlDialog) {
            TvQrRemoteInputDialog(
                mode = QrRemoteInputMode.BROWSER_URL,
                palette = palette,
                onReceived = { payload ->
                    showQrUrlDialog = false
                    if (payload.url.isNotBlank()) {
                        urlInput = payload.url
                        navigateTo(payload.url)
                    }
                },
                onDismiss = { showQrUrlDialog = false }
            )
        }

        // True Fullscreen HTML5 Video Overlay (for web.telegram.org & web video players)
        val fsView = fullscreenVideoView
        if (fsView != null) {
            val fsFocus = remember { FocusRequester() }
            TvModalFocusAnchor(focusRequester = fsFocus, enabled = true, keys = arrayOf(fsView))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .focusRequester(fsFocus)
                    .focusable()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Back || ev.key == Key.Escape)) {
                            fullscreenVideoView = null
                            fullscreenViewCallback?.onCustomViewHidden()
                            fullscreenViewCallback = null
                            true
                        } else {
                            false
                        }
                    }
            ) {
                AndroidView(
                    factory = {
                        FrameLayout(it).apply {
                            isFocusable = false
                            isFocusableInTouchMode = false
                            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            (fsView.parent as? ViewGroup)?.removeView(fsView)
                            addView(
                                fsView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Brave/Chrome-Style Long-Press Context Menu Overlay (D-Pad & Touch Friendly)
        val menuTarget = contextMenuTarget
        if (menuTarget != null) {
            val primaryUrl = menuTarget.linkUrl.ifBlank { menuTarget.imageUrl }
            val isTg = MediaSnifferEngine.isTelegramUrl(primaryUrl)
            val isDirectMedia = MediaSnifferEngine.isPotentialMediaUrl(primaryUrl)
            val ctxCardFocus = remember { FocusRequester() }
            TvModalFocusAnchor(
                focusRequester = ctxCardFocus,
                enabled = true,
                keys = arrayOf(menuTarget.linkUrl, menuTarget.imageUrl)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .tvScrimDismiss { contextMenuTarget = null },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 280.dp, max = 420.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.glossyCardBrush(true, false))
                        .border(1.dp, palette.glossyBorderBrush(true, false), RoundedCornerShape(18.dp))
                        .tvModalSurface(onDismiss = { contextMenuTarget = null })
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = menuTarget.label.take(64),
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = primaryUrl,
                        color = palette.textMuted,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))

                    if (menuTarget.linkUrl.isNotBlank()) {
                        ContextMenuActionRow(
                            icon = "PLUS",
                            label = if (isTg) "Open Telegram In-App (New Tab)" else "Open in New Tab",
                            palette = palette,
                            highlighted = true,
                            modifier = Modifier.focusRequester(ctxCardFocus)
                        ) {
                            contextMenuTarget = null
                            openUrlInNewTab(menuTarget.linkUrl, switchToNewTab = true)
                        }
                        ContextMenuActionRow(
                            icon = "WEB",
                            label = "Open in Background Tab",
                            palette = palette
                        ) {
                            contextMenuTarget = null
                            openUrlInNewTab(menuTarget.linkUrl, switchToNewTab = false)
                        }
                        if (isDirectMedia) {
                            ContextMenuActionRow(
                                icon = "PLAY",
                                label = "Play Directly in Video Player",
                                palette = palette
                            ) {
                                contextMenuTarget = null
                                val ua = if (latestSettings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                                val cookie = CookieManager.getInstance().getCookie(menuTarget.linkUrl).orEmpty()
                                val hdrs = buildMap {
                                    put("User-Agent", ua)
                                    if (activeTab.url.startsWith("http")) put("Referer", activeTab.url)
                                    if (cookie.isNotBlank()) put("Cookie", cookie)
                                }
                                val media = MediaSnifferEngine.detectFromUrl(
                                    url = menuTarget.linkUrl,
                                    pageTitle = menuTarget.label,
                                    requestHeaders = hdrs
                                ) ?: DetectedMedia(
                                    url = menuTarget.linkUrl,
                                    title = menuTarget.label.take(54),
                                    format = "VIDEO",
                                    headers = hdrs,
                                    host = runCatching { Uri.parse(menuTarget.linkUrl).host.orEmpty() }.getOrDefault("")
                                )
                                onPlayStreamInPlayer(media)
                            }
                        } else if (!isTg && menuTarget.linkUrl.startsWith("http")) {
                            ContextMenuActionRow(
                                icon = "STREAM",
                                label = "Inspect & Capture Stream",
                                palette = palette
                            ) {
                                val targetLink = menuTarget.linkUrl
                                val targetLabel = menuTarget.label
                                contextMenuTarget = null
                                handleDownloadTrigger(targetLink, null, null, null, -1L)
                                if (targetLabel.isNotBlank()) {
                                    Toast.makeText(context, "Checking link for video stream...", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        ContextMenuActionRow(
                            icon = "BOOKMARK",
                            label = "Bookmark Link",
                            palette = palette
                        ) {
                            onAddBookmark(menuTarget.label.take(40), menuTarget.linkUrl, false)
                            contextMenuTarget = null
                            Toast.makeText(context, "Link bookmarked in ShreeSurf!", Toast.LENGTH_SHORT).show()
                        }
                    }

                    ContextMenuActionRow(
                        icon = "LINK",
                        label = "Copy Link Address",
                        palette = palette,
                        modifier = if (menuTarget.linkUrl.isBlank()) Modifier.focusRequester(ctxCardFocus) else Modifier
                    ) {
                        runCatching {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("URL", primaryUrl))
                            Toast.makeText(context, "Link copied!", Toast.LENGTH_SHORT).show()
                        }
                        contextMenuTarget = null
                    }

                    if (menuTarget.imageUrl.isNotBlank() && menuTarget.imageUrl != menuTarget.linkUrl) {
                        ContextMenuActionRow(
                            icon = "WEB",
                            label = "Open Image in New Tab",
                            palette = palette
                        ) {
                            contextMenuTarget = null
                            openUrlInNewTab(menuTarget.imageUrl, switchToNewTab = true)
                        }
                    }

                    if (!isTg && primaryUrl.startsWith("http")) {
                        ContextMenuActionRow(
                            icon = "DOWNLOAD",
                            label = if (menuTarget.linkUrl.isBlank()) "Save Image" else "Download Link",
                            palette = palette
                        ) {
                            val dl = primaryUrl
                            contextMenuTarget = null
                            val ua = if (latestSettings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                            val cookie = CookieManager.getInstance().getCookie(dl).orEmpty()
                            val hdrs = buildMap {
                                put("User-Agent", ua)
                                if (activeTab.url.startsWith("http")) put("Referer", activeTab.url)
                                if (cookie.isNotBlank()) put("Cookie", cookie)
                            }
                            enqueueSystemDownload(dl, null, null, hdrs)
                        }
                    }

                    ContextMenuActionRow(
                        icon = "CLOSE",
                        label = "Cancel",
                        palette = palette
                    ) {
                        contextMenuTarget = null
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextMenuActionRow(
    icon: String,
    label: String,
    palette: NexusPalette,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .tvGlassFocusable(
                palette = palette,
                isSelected = highlighted,
                cornerRadius = 10.dp,
                borderlessWhenIdle = !highlighted
            ) { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        VectorIcon(icon, if (highlighted) palette.accent else palette.textSecondary, Modifier.size(15.dp))
        Text(
            text = label,
            color = if (highlighted) palette.textPrimary else palette.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium
        )
    }
}

// Glossy ShreeSurf Start Dashboard with lifetime privacy/stream stats, search bar, and VPN-aware Speed Dial pins
@Composable
private fun ShreeSurfStartDashboard(
    palette: NexusPalette,
    searchEngineLabel: String,
    lifetimeBlocked: Int,
    lifetimeStreams: Int,
    bookmarks: List<BrowserBookmark>,
    isVpnActive: Boolean,
    onSearchOrNavigate: (String) -> Unit,
    onOpenBookmark: (BrowserBookmark) -> Unit,
    onToggleBookmarkVpn: (String) -> Unit,
    onOpenVpnPanel: () -> Unit,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onRemoveBookmark: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var showAddPin by remember { mutableStateOf(false) }
    var newPinTitle by remember { mutableStateOf("") }
    var newPinUrl by remember { mutableStateOf("") }
    var newPinUseVpn by remember { mutableStateOf(false) }
    val estimatedMbSaved = "%.1f MB".format(lifetimeBlocked * 0.14f)

    BackHandler(enabled = showAddPin) {
        showAddPin = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.rootGradient)
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Privacy & StreamRadar Telemetry Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DashboardStatTile(lifetimeBlocked.toString(), "Trackers & Ads Blocked", palette.accent, palette, Modifier.weight(1f))
            DashboardStatTile(estimatedMbSaved, "Est. Bandwidth Saved", palette.secondary, palette, Modifier.weight(1f))
            DashboardStatTile(lifetimeStreams.toString(), "Streams Captured", palette.textPrimary, palette, Modifier.weight(1f))
        }

        // Centered Glossy Search Pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.glossyCardBrush(false, false))
                .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VectorIcon("BROWSER", palette.accent, Modifier.size(17.dp))
            TvGlassTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search $searchEngineLabel or enter website URL...",
                palette = palette,
                fontSize = 14.sp,
                cornerRadius = 9.dp,
                horizontalPadding = 8.dp,
                verticalPadding = 4.dp,
                backgroundColor = Color.Transparent,
                imeAction = ImeAction.Search,
                onSubmitText = { submitted ->
                    if (submitted.isNotBlank()) onSearchOrNavigate(submitted)
                },
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                        if (query.isNotBlank()) onSearchOrNavigate(query)
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("Go", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Speed Dial Header + VPN Settings & Inline Add Site Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Speed Dial", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = isVpnActive, cornerRadius = 9.dp) {
                            onOpenVpnPanel()
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon("VPN", if (isVpnActive) palette.accent else palette.textSecondary, Modifier.size(13.dp))
                    Text(
                        text = if (isVpnActive) "VPN Active" else "VPN Tunnel",
                        color = if (isVpnActive) palette.accent else palette.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = showAddPin, cornerRadius = 9.dp) {
                            showAddPin = !showAddPin
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon("PLUS", palette.accent, Modifier.size(12.dp))
                    Text(if (showAddPin) "Cancel" else "Add Site", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (showAddPin) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.glossyCardBrush(false, false))
                    .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InlineGlassField(newPinTitle, "Title (e.g. Movies)", palette, Modifier.weight(0.30f)) { newPinTitle = it }
                InlineGlassField(newPinUrl, "URL (e.g. example.com)", palette, Modifier.weight(0.45f)) { newPinUrl = it }
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = newPinUseVpn, cornerRadius = 8.dp) {
                            newPinUseVpn = !newPinUseVpn
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon("VPN", if (newPinUseVpn) palette.accent else palette.textMuted, Modifier.size(12.dp))
                    Text(
                        text = if (newPinUseVpn) "VPN" else "Direct",
                        color = if (newPinUseVpn) palette.accent else palette.textMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            val cleanUrl = newPinUrl.trim()
                            if (cleanUrl.isNotBlank()) {
                                val normalized = if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                                    cleanUrl
                                } else {
                                    "https://$cleanUrl"
                                }
                                val title = newPinTitle.trim().ifBlank {
                                    runCatching { Uri.parse(normalized).host.orEmpty() }.getOrDefault(cleanUrl)
                                }
                                onAddBookmark(title, normalized, newPinUseVpn)
                                newPinTitle = ""
                                newPinUrl = ""
                                showAddPin = false
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("Pin", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (bookmarks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.glossyCardBrush(false, false))
                    .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(14.dp))
                    .padding(20.dp)
            ) {
                Text(
                    text = "Your Speed Dial is clean — tap '+ Add Site' above or bookmark any open webpage with the ribbon icon in the address bar.",
                    color = palette.textSecondary,
                    fontSize = 12.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 195.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .tvLazyFocusMemory()
            ) {
                items(bookmarks, key = { it.id }) { bm ->
                    // Non-nested sibling focus container: open site, toggle VPN, and remove pin are clean D-Pad stops
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.glossyCardBrush(false, false))
                            .border(0.8.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(12.dp))
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .tvGlassFocusable(palette = palette, cornerRadius = 9.dp, borderlessWhenIdle = true) {
                                    onOpenBookmark(bm)
                                }
                                .padding(horizontal = 5.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.accent.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = bm.title.firstOrNull()?.uppercase() ?: "S",
                                    color = palette.accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bm.title,
                                    color = palette.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = bm.url.removePrefix("https://").removePrefix("http://"),
                                    color = palette.textMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        // Per-Bookmark Vector VPN Badge Toggle
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = bm.useVpn,
                                    cornerRadius = 7.dp,
                                    borderlessWhenIdle = !bm.useVpn
                                ) {
                                    onToggleBookmarkVpn(bm.id)
                                }
                                .padding(5.dp)
                        ) {
                            VectorIcon(
                                type = "VPN",
                                tint = if (bm.useVpn) palette.accent else palette.textMuted,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                    onRemoveBookmark(bm.id)
                                }
                                .padding(4.dp)
                        ) {
                            VectorIcon("CLOSE", palette.textMuted, Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
    }
}

// Single metric tile shown on top of the ShreeSurf Start Dashboard
@Composable
private fun DashboardStatTile(
    value: String,
    label: String,
    valueColor: Color,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(palette.glossyCardBrush(false, false))
            .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(13.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = value, color = valueColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(text = label, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Inline compact text input used inside the Add Speed Dial pin bar
@Composable
private fun InlineGlassField(
    value: String,
    placeholder: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit
) {
    TvGlassTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        palette = palette,
        fontSize = 12.sp,
        cornerRadius = 8.dp,
        horizontalPadding = 10.dp,
        verticalPadding = 7.dp,
        backgroundColor = Color(0x45000000),
        modifier = modifier
    )
}

// Dynamically proportioned glossy browser toolbar icon button with active/dimmed tint states
@Composable
private fun GlassToolbarBtn(
    icon: String,
    palette: NexusPalette,
    isActive: Boolean = false,
    enabledTint: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Box(
        modifier = modifier
            .size(metrics.toolbarBtnHeight)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isActive,
                cornerRadius = 9.dp,
                borderlessWhenIdle = !isActive,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        VectorIcon(
            type = icon,
            tint = when {
                isActive -> palette.accent
                enabledTint -> palette.textPrimary
                else -> palette.textMuted
            },
            modifier = Modifier.size(metrics.toolbarIconSize)
        )
    }
}
