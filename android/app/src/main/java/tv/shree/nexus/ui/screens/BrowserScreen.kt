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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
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
import tv.shree.nexus.ui.components.BrowserHistoryDialog
import tv.shree.nexus.ui.components.BrowserVpnPanel
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.RollingSnifferContainer
import tv.shree.nexus.ui.components.ShreeSurfStartDashboard
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.VirtualCursorOverlay
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvLazyFocusMemory
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private const val MOBILE_CHROME_UA = NexusUserAgents.MOBILE_CHROME
private const val DESKTOP_CHROME_UA = NexusUserAgents.DESKTOP_CHROME

private data class SurfContextTarget(
    val linkUrl: String = "",
    val imageUrl: String = "",
    val label: String = ""
)

// ShreeSurf v2 (Rebuilt Cleanly From Scratch):
// - Direct AndroidView WebView mounting (zero FrameLayout/onReset blank-white compositor stalls)
// - Native Chromium link & Cloudflare handling (zero broken links)
// - Full ShreeVPN Pro, ShreeShield Adblocker, Browsing History (search/delete/clear all),
//   StreamRadar + Telegram Proxy, VirtualCursor TV Pointer, and Mobile Phone QR input.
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
    val metrics = LocalNexusMetrics.current

    // Multi-tab state (strictly capped to 1..3 tabs for Android TV RAM safety)
    var tabs by remember { mutableStateOf(listOf(BrowserTab())) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()
    val isStartPage = activeTab.url == BrowserTab.START_PAGE_URL
    val maxAllowedTabs = settings.browserMaxTabs.coerceIn(1, 3)

    // Persistent per-tab WebView pool & deferred initial load URLs
    val tabWebViews = remember { mutableStateMapOf<String, WebView>() }
    val tabDocStartHandlers = remember { mutableStateMapOf<String, MutableList<ScriptHandler>>() }
    val pendingLoadUrls = remember { ConcurrentHashMap<String, String>() }
    val activeWebView = tabWebViews[activeTabId]
    val docStartSupported = remember {
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)
    }

    // Address bar, navigation & page status state
    var urlInput by remember(activeTab.id, activeTab.url) {
        mutableStateOf(if (isStartPage) "" else activeTab.url)
    }
    var pageProgress by remember { mutableIntStateOf(100) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var currentHost by remember { mutableStateOf("") }
    var loadErrorMessage by remember { mutableStateOf<String?>(null) }

    // History, Shield & StreamRadar stats
    var historyItems by remember { mutableStateOf(store.getBrowserHistory()) }
    var sessionBlockedCount by remember { mutableIntStateOf(0) }
    val pendingBlockedFlush = remember { AtomicInteger(0) }
    var lifetimeBlockedCount by remember { mutableIntStateOf(store.getTotalBlockedCount()) }
    var lifetimeStreamsCount by remember { mutableIntStateOf(store.getTotalStreamsCaptured()) }
    var customBlockVersion by remember { mutableIntStateOf(0) }
    var pausedShieldHosts by remember { mutableStateOf(store.getPausedShieldHosts()) }
    val isCurrentSitePaused = remember(currentHost, pausedShieldHosts) {
        val clean = currentHost.lowercase(Locale.US).removePrefix("www.")
        clean.isNotBlank() && clean in pausedShieldHosts
    }

    // StreamRadar captured streams & panels
    var detectedMedia by remember { mutableStateOf<List<DetectedMedia>>(emptyList()) }
    val probedUrls = remember { Collections.synchronizedSet(HashSet<String>()) }
    val expandedHlsUrls = remember { Collections.synchronizedSet(HashSet<String>()) }
    var pageHasVideoTag by remember { mutableStateOf(false) }
    var userDismissedSnifferOnPage by remember { mutableStateOf(false) }
    var isRightPanelExpanded by remember { mutableStateOf(false) }
    var activeRightTab by remember { mutableStateOf(RightPanelTab.STREAM_RADAR) }

    // Modal & drawer toggles
    var showVpnPanel by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var qrDialogMode by remember { mutableStateOf(QrRemoteInputMode.BROWSER_URL) }

    // ShreeVPN Pro state
    var isSystemVpnActive by remember { mutableStateOf(BrowserVpnManager.isSystemVpnActive(context)) }
    var vpnNodes by remember { mutableStateOf(BrowserVpnManager.cachedNodes) }
    var isPingingVpnNodes by remember { mutableStateOf(false) }
    var activeVpnNode by remember { mutableStateOf(BrowserVpnManager.activeRelayNode) }
    var vpnStatusText by remember {
        mutableStateOf(if (settings.browserVpnEnabled) "${settings.browserVpnMode.label} active" else "ShreeVPN Off")
    }
    var hasSyncedInitialProxy by remember { mutableStateOf(false) }

    // Element Picker Pro, Long-Press Context Menu, Fullscreen Video & Telegram Blob Downloads
    var pickerSelector by remember { mutableStateOf("") }
    var pickerTagLabel by remember { mutableStateOf("") }
    var pickerMatchCount by remember { mutableIntStateOf(0) }
    var pickerCanExpand by remember { mutableStateOf(false) }
    var pickerCanShrink by remember { mutableStateOf(false) }
    var contextMenuTarget by remember { mutableStateOf<SurfContextTarget?>(null) }
    var fullscreenVideoView by remember { mutableStateOf<View?>(null) }
    var fullscreenViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var savedLocalFileBanner by remember { mutableStateOf<Pair<String, String>?>(null) }
    val activeBlobStreams = remember { ConcurrentHashMap<String, Pair<File, FileOutputStream>>() }

    val latestSettings by rememberUpdatedState(settings)
    val latestActiveTab by rememberUpdatedState(activeTab)
    val latestActiveTabId by rememberUpdatedState(activeTabId)
    val latestPendingRecapture by rememberUpdatedState(pendingRecapture)

    // Thread-safe volatile snapshot read by Chromium's IO thread inside shouldInterceptRequest
    val webIoState = remember {
        object {
            @Volatile var shieldEnabled: Boolean = settings.shieldEnabled
            @Volatile var aggressiveAdBlock: Boolean = settings.aggressiveAdBlock
            @Volatile var pausedHosts: Set<String> = store.getPausedShieldHosts()
            @Volatile var currentHost: String = ""
            @Volatile var activeUrl: String = BrowserTab.START_PAGE_URL
            @Volatile var activeTitle: String = "ShreeSurf Start"

            fun isHostPaused(host: String?): Boolean {
                val clean = host.orEmpty().lowercase(Locale.US).removePrefix("www.")
                return clean.isNotBlank() && clean in pausedHosts
            }
        }
    }
    SideEffect {
        webIoState.shieldEnabled = settings.shieldEnabled
        webIoState.aggressiveAdBlock = settings.aggressiveAdBlock
        webIoState.pausedHosts = pausedShieldHosts
        if (currentHost.isNotBlank()) webIoState.currentHost = currentHost
        webIoState.activeUrl = activeTab.url
        webIoState.activeTitle = activeTab.title
    }

    val customBlockedCountForHost = remember(currentHost, customBlockVersion) {
        store.getBlockedSelectors(currentHost).size
    }

    fun flushBlockedStats() {
        val delta = pendingBlockedFlush.getAndSet(0)
        if (delta > 0) {
            lifetimeBlockedCount = store.incrementTotalBlocked(delta)
        }
    }

    fun recordBlock() {
        pendingBlockedFlush.incrementAndGet()
        mainHandler.post { sessionBlockedCount++ }
    }

    fun syncNavButtons(wv: WebView? = tabWebViews[latestActiveTabId]) {
        canGoBack = wv?.canGoBack() == true
        canGoForward = wv?.canGoForward() == true
    }

    fun resetSnifferForNewNavigation() {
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

    fun registerDetectedMedia(media: DetectedMedia, expandHls: Boolean = true, autoExpand: Boolean = true) {
        val isPassiveTgLink = media.format.equals("TG", ignoreCase = true)
        val enrichedMedia = media.let { m ->
            val withOrigin = if (m.originPageUrl.isBlank() && latestActiveTab.url.startsWith("http", ignoreCase = true)) {
                m.copy(originPageUrl = latestActiveTab.url)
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

    fun resolveNavigationTarget(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == BrowserTab.START_PAGE_URL) return BrowserTab.START_PAGE_URL
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val lower = trimmed.lowercase(Locale.US)
        val domainTlds = listOf("cloud", "com", "org", "net", "in", "co", "io", "tv", "to", "app", "xyz", "site", "live")
        val spaceDomainMatch = domainTlds.firstOrNull { lower.endsWith(" $it") }
        val effective = if (spaceDomainMatch != null) {
            trimmed.substring(0, trimmed.length - spaceDomainMatch.length - 1).trim() + "." + spaceDomainMatch
        } else trimmed
        val looksLikeDomain = !effective.contains(" ") && (effective.contains(".") || effective.startsWith("localhost"))
        if (looksLikeDomain) return "https://$effective"
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        return "${latestSettings.searchEngine.searchUrlPrefix}$encoded"
    }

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
            mainHandler.post { Toast.makeText(context, "Downloading $fileName...", Toast.LENGTH_SHORT).show() }
        }.onFailure {
            mainHandler.post { Toast.makeText(context, "Unable to start download", Toast.LENGTH_SHORT).show() }
        }
    }

    fun handleDownloadTrigger(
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
                        Toast.makeText(context, "Captured ${tgLive.format} in StreamRadar", Toast.LENGTH_SHORT).show()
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
            mainHandler.post { Toast.makeText(context, "Captured ${captured.format} in StreamRadar", Toast.LENGTH_SHORT).show() }
        } else if (MediaSnifferEngine.shouldProbeDownloadAsVideo(dlUrl, contentDisposition, mimetype)) {
            val titleSnapshot = latestActiveTab.title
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

    // JS-to-Kotlin bridge for StreamRadar, Telegram live range proxy, blob downloads, and Element Picker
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
                val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(url, latestActiveTab.title, label)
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

    lateinit var navigateInTab: (tabId: String, raw: String) -> Unit

    // Helper: issue loadUrl cleanly with optional privacy headers
    fun issueLoadUrl(wv: WebView, target: String) {
        val headers = BrowserVpnManager.privacyRequestHeaders(latestSettings.browserVpnEnabled)
        if (headers.isNotEmpty()) wv.loadUrl(target, headers) else wv.loadUrl(target)
    }

    // Create a clean, modern Chromium WebView instance configured for maximum site compatibility
    fun createWebViewForTab(tabId: String, viewContext: Context): WebView {
        return WebView(viewContext).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = true
            val allowNativeFocus = !latestSettings.virtualCursorEnabled
            isFocusable = allowNativeFocus
            isFocusableInTouchMode = allowNativeFocus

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
                        val msgHandler = object : Handler(Looper.getMainLooper()) {
                            override fun handleMessage(msg: Message) {
                                val data = msg.data
                                val href = data.getString("url").orEmpty().ifBlank { extraUrl }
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
                        wv.requestFocusNodeHref(msgHandler.obtainMessage())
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
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val req = request ?: return false
                    if (!req.isForMainFrame) return false
                    val uri = req.url ?: return false
                    val urlStr = uri.toString()
                    val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()

                    if (MediaSnifferEngine.isTelegramUrl(urlStr) && !urlStr.contains("embed=1")) {
                        val tgMedia = MediaSnifferEngine.buildTelegramDetectedMedia(urlStr, webIoState.activeTitle)
                        registerDetectedMedia(tgMedia, expandHls = false, autoExpand = false)
                        val tgWebUrl = MediaSnifferEngine.toTelegramWebUrl(urlStr)
                        mainHandler.post { view?.loadUrl(tgWebUrl) }
                        return true
                    }

                    if (scheme == "http" || scheme == "https") {
                        val destHost = uri.host.orEmpty()
                        if (webIoState.shieldEnabled &&
                            !webIoState.isHostPaused(webIoState.currentHost) &&
                            !req.hasGesture() &&
                            EasyListEngine.isStrictAdHost(destHost)
                        ) {
                            recordBlock()
                            return true
                        }
                        // Native Chromium navigation for every user click, redirect, and Cloudflare challenge
                        return false
                    }
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (url.isNullOrBlank() || url == "about:blank") return
                    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                    webIoState.currentHost = host
                    webIoState.activeUrl = url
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
                        tabs = tabs.map { if (it.id == tabId) it.copy(url = url) else it }
                        if (tabId == latestActiveTabId) {
                            loadErrorMessage = null
                            currentHost = host
                            urlInput = url
                            resetSnifferForNewNavigation()
                            syncNavButtons(view)
                        }
                    }
                }

                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                    // Proceed cleanly on TV ROMs with outdated intermediate CAs or clock skew
                    handler?.proceed()
                }

                override fun onSafeBrowsingHit(
                    view: WebView?,
                    request: WebResourceRequest?,
                    threatType: Int,
                    callback: SafeBrowsingResponse?
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        callback?.proceed(true)
                    }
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
                                Toast.makeText(context, "VPN relay HTTP $code — switched to Direct", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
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

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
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
                                    Toast.makeText(context, "Switched relay -> ${nextNode.flag} ${nextNode.countryName}", Toast.LENGTH_SHORT).show()
                                } else {
                                    activeVpnNode = null
                                    onUpdateSettings(st.copy(browserVpnEnabled = false))
                                    BrowserVpnManager.syncWebViewProxy(enabled = false, mode = st.browserVpnMode) { status ->
                                        mainHandler.post {
                                            vpnStatusText = status
                                            view?.reload()
                                        }
                                    }
                                    Toast.makeText(context, "VPN relay unreachable — switched to Direct", Toast.LENGTH_SHORT).show()
                                }
                            }
                            return
                        }
                        mainHandler.post { loadErrorMessage = desc.ifBlank { "Unable to load this page" } }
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
                            } else if (probedUrls.size < 25 && probedUrls.add(reqUrl)) {
                                scope.launch(Dispatchers.IO) {
                                    MediaSnifferEngine.probeDisguisedMedia(reqUrl, snapTitle, enrichedHeaders)?.let { registerDetectedMedia(it) }
                                }
                            }
                        } else if (probedUrls.size < 25 &&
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
                                MediaSnifferEngine.probeDisguisedMedia(reqUrl, snapTitle, enrichedHeaders)?.let { registerDetectedMedia(it) }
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

                    // Record visit into persistent Browsing History
                    store.recordBrowserHistory(finalTitle, url)

                    mainHandler.post {
                        flushBlockedStats()
                        historyItems = store.getBrowserHistory()
                        tabs = tabs.map { if (it.id == tabId) it.copy(title = finalTitle, url = url) else it }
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

                    if (latestSettings.shieldEnabled && !webIoState.isHostPaused(host)) {
                        view?.evaluateJavascript(EasyListEngine.getApplyCustomSelectorsJs(store.getBlockedSelectors(host)), null)
                        if (latestSettings.elementBlockMode) {
                            view?.evaluateJavascript(EasyListEngine.getInteractiveElementPickerJs(true), null)
                        }
                    }
                    view?.evaluateJavascript(MediaSnifferEngine.getZeroAutoplayAndSnifferJs(), null)
                }
            }
        }
    }

    fun getOrCreateWebView(tabId: String, viewContext: Context): WebView {
        return tabWebViews[tabId] ?: createWebViewForTab(tabId, viewContext).also { tabWebViews[tabId] = it }
    }

    navigateInTab = { tabId, raw ->
        focusManager.clearFocus()
        val rawTarget = resolveNavigationTarget(raw)
        val cleaned = if (rawTarget != BrowserTab.START_PAGE_URL && latestSettings.shieldEnabled) {
            BravePrivacyRulesEngine.cleanNavigationUrl(rawTarget)
        } else {
            BravePrivacyRulesEngine.CleanUrlResult(rawTarget)
        }
        val target = if (MediaSnifferEngine.isTelegramUrl(cleaned.url) && !cleaned.url.contains("embed=1")) {
            MediaSnifferEngine.toTelegramWebUrl(cleaned.url)
        } else cleaned.url
        if (cleaned.modified) recordBlock()
        if (tabId == activeTabId) resetSnifferForNewNavigation()

        if (target == BrowserTab.START_PAGE_URL) {
            pendingLoadUrls.remove(tabId)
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
                issueLoadUrl(existingWv, target)
            } else {
                // Deferred until AndroidView mounts and lays out the WebView at exact full dimensions
                pendingLoadUrls[tabId] = target
            }
        }
    }

    fun navigateTo(raw: String) = navigateInTab(activeTabId, raw)

    fun destroyTabResources(tabId: String) {
        pendingLoadUrls.remove(tabId)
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

    fun findEvictableTab(currentTabs: List<BrowserTab>, keepTabId: String): BrowserTab? {
        val candidates = currentTabs.filterNot { it.id == keepTabId }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { tab ->
            val wv = tabWebViews[tab.id]
            wv == null || !TelegramStreamProxy.isKeepAliveWebView(wv)
        } ?: candidates.first()
    }

    fun openUrlInNewTab(rawUrl: String, switchToNewTab: Boolean) {
        if (maxAllowedTabs <= 1) {
            navigateInTab(activeTabId, rawUrl)
            return
        }
        var currentTabs = tabs
        if (currentTabs.size >= maxAllowedTabs) {
            findEvictableTab(currentTabs, activeTabId)?.let { evict ->
                destroyTabResources(evict.id)
                currentTabs = currentTabs.filterNot { it.id == evict.id }
                Toast.makeText(context, "Max $maxAllowedTabs tabs — recycled oldest tab", Toast.LENGTH_SHORT).show()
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

    // Auto Re-Capture trigger from Video Player
    LaunchedEffect(pendingRecapture?.requestId) {
        val req = pendingRecapture ?: return@LaunchedEffect
        val targetUrl = req.originPageUrl.ifBlank { "https://web.telegram.org/k/" }
        val targetHost = runCatching { Uri.parse(targetUrl).host.orEmpty() }.getOrDefault("")
        val existingTab = tabs.firstOrNull { tab ->
            tab.url.equals(targetUrl, ignoreCase = true) ||
                (targetHost.equals("web.telegram.org", ignoreCase = true) && tab.url.contains("web.telegram.org", ignoreCase = true))
        }
        if (existingTab != null) {
            activeTabId = existingTab.id
            if (!existingTab.url.equals(targetUrl, ignoreCase = true)) {
                navigateInTab(existingTab.id, targetUrl)
            } else if (req.telegramSourceUrl.isNotBlank()) {
                val refreshed = TelegramStreamProxy.rehydrateTelegramUrl(context, req.telegramSourceUrl, req.title, existingTab.url)
                if (refreshed != null) onRecaptureCompleted(req, refreshed) else tabWebViews[existingTab.id]?.reload()
            } else {
                tabWebViews[existingTab.id]?.reload()
            }
        } else if (activeTab.url == BrowserTab.START_PAGE_URL) {
            navigateTo(targetUrl)
        } else {
            openUrlInNewTab(targetUrl, switchToNewTab = true)
        }
    }

    // Background sync EasyList + Brave Debounce caches when Shield is enabled
    LaunchedEffect(settings.shieldEnabled) {
        if (settings.shieldEnabled) {
            launch { EasyListEngine.syncEasyListLight(context) }
            launch { BravePrivacyRulesEngine.syncDebounceRules(context) }
        }
    }

    // Re-sync DOCUMENT_START scripts only when user toggles shield / custom rules / WebRTC
    LaunchedEffect(
        settings.shieldEnabled,
        settings.popupBlockEnabled,
        settings.browserVpnEnabled,
        settings.browserVpnBlockWebRtc,
        customBlockVersion,
        pausedShieldHosts
    ) {
        if (tabWebViews.isEmpty()) return@LaunchedEffect
        tabWebViews.forEach { (id, wv) -> syncDocumentStartScripts(id, wv) }
    }

    // Sync WebView ProxyController cleanly ONLY when VPN settings actually change (never interrupts active loads!)
    LaunchedEffect(
        settings.browserVpnEnabled,
        settings.browserVpnModeId,
        settings.browserVpnCountryCode,
        settings.browserVpnProxyHost,
        settings.browserVpnProxyPort
    ) {
        isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
        if (!settings.browserVpnEnabled && hasSyncedInitialProxy) {
            activeVpnNode = null
            BrowserVpnManager.syncWebViewProxy(enabled = false, mode = settings.browserVpnMode) { status ->
                mainHandler.post { vpnStatusText = status }
            }
            return@LaunchedEffect
        }
        hasSyncedInitialProxy = true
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
            ) { status -> mainHandler.post { vpnStatusText = status } }
        }
    }

    LaunchedEffect(showVpnPanel) {
        if (showVpnPanel && vpnNodes.isEmpty() && !isPingingVpnNodes) {
            refreshVpnNodesAndConnect(autoConnectIfEnabled = settings.browserVpnEnabled)
        }
    }

    // Sync toolbar nav buttons when switching tabs
    LaunchedEffect(activeTabId, isStartPage) {
        if (!isStartPage) {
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

    // Trim excess tabs if user lowers Max Open Tabs in Settings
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

    LaunchedEffect(cacheClearNonce) {
        if (cacheClearNonce > 0) {
            StorageHygieneEngine.clearWebViewHttpCacheSafe(tabWebViews.values.firstOrNull())
        }
    }

    LaunchedEffect(settings.desktopUserAgent) {
        val ua = if (settings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
        tabWebViews.values.forEach { it.settings.userAgentString = ua }
        if (!isStartPage) activeWebView?.reload()
    }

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
            activeWebView?.evaluateJavascript(EasyListEngine.getInteractiveElementPickerJs(settings.elementBlockMode), null)
        }
    }

    // Clean disposal when leaving app
    DisposableEffect(Unit) {
        onDispose {
            flushBlockedStats()
            activeBlobStreams.entries.forEach { (_, pair) ->
                runCatching { pair.second.close() }
                runCatching { pair.first.delete() }
            }
            activeBlobStreams.clear()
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

    // Native Back key hierarchy inside ShreeSurf
    BackHandler(
        enabled = isScreenActive && (
            fullscreenVideoView != null ||
                contextMenuTarget != null ||
                showHistoryDialog ||
                showQrDialog ||
                showVpnPanel ||
                isRightPanelExpanded ||
                settings.elementBlockMode ||
                !isStartPage
            )
    ) {
        when {
            fullscreenVideoView != null -> {
                fullscreenVideoView = null
                fullscreenViewCallback?.onCustomViewHidden()
                fullscreenViewCallback = null
            }
            contextMenuTarget != null -> contextMenuTarget = null
            showHistoryDialog -> showHistoryDialog = false
            showQrDialog -> showQrDialog = false
            showVpnPanel -> showVpnPanel = false
            isRightPanelExpanded -> {
                isRightPanelExpanded = false
                if (activeRightTab == RightPanelTab.STREAM_RADAR) userDismissedSnifferOnPage = true
            }
            settings.elementBlockMode -> onToggleElementBlock()
            !isStartPage && activeWebView?.canGoBack() == true -> {
                resetSnifferForNewNavigation()
                activeWebView.goBack()
            }
            !isStartPage -> navigateTo(BrowserTab.START_PAGE_URL)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Compact Glossy Tab Bar (1..3 tabs + PC/Mob UA toggle + New Tab)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.bgTop.copy(alpha = 0.90f))
                    .padding(horizontal = metrics.gapMd, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .tvLazyFocusMemory(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val selected = tab.id == activeTabId
                        Row(
                            modifier = Modifier
                                .height(32.dp)
                                .widthIn(min = 128.dp, max = 215.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.glossyCardBrush(selected, false))
                                .border(0.8.dp, palette.glossyBorderBrush(selected, false), RoundedCornerShape(10.dp))
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                        if (activeTabId != tab.id) {
                                            activeTabId = tab.id
                                            resetSnifferForNewNavigation()
                                            urlInput = if (tab.url == BrowserTab.START_PAGE_URL) "" else tab.url
                                        }
                                    }
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) palette.accent else palette.textMuted)
                                )
                                Text(
                                    text = tab.title,
                                    color = if (selected) palette.textPrimary else palette.textSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (tabs.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                            destroyTabResources(tab.id)
                                            val remaining = tabs.filterNot { it.id == tab.id }
                                            tabs = remaining
                                            if (activeTabId == tab.id) {
                                                activeTabId = remaining.last().id
                                                resetSnifferForNewNavigation()
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon("CLOSE", palette.textMuted, Modifier.size(10.dp))
                                }
                            }
                        }
                    }
                }

                // Live Desktop / Mobile User-Agent Switch
                Box(
                    modifier = Modifier
                        .height(30.dp)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = settings.desktopUserAgent,
                            cornerRadius = 8.dp,
                            borderlessWhenIdle = !settings.desktopUserAgent
                        ) {
                            onUpdateSettings(settings.copy(desktopUserAgent = !settings.desktopUserAgent))
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (settings.desktopUserAgent) "PC Mode" else "Mobile",
                        color = if (settings.desktopUserAgent) palette.accent else palette.textSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // TV Virtual Pointer Toggle
                Box(
                    modifier = Modifier
                        .height(30.dp)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = settings.virtualCursorEnabled,
                            cornerRadius = 8.dp,
                            borderlessWhenIdle = !settings.virtualCursorEnabled
                        ) {
                            onToggleCursor()
                        }
                        .padding(horizontal = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon(
                        type = "CURSOR",
                        tint = if (settings.virtualCursorEnabled) palette.accent else palette.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }

                Text(
                    text = "${tabs.size}/$maxAllowedTabs",
                    color = palette.textMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )

                // New Tab Button
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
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
                        },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("PLUS", palette.accent, Modifier.size(14.dp))
                }
            }

            // 2. Unified Navigation & Feature Action Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.bgTop.copy(alpha = 0.80f))
                    .padding(horizontal = metrics.gapMd, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SurfToolbarIcon("BACK", palette, enabledTint = !isStartPage) {
                    if (!isStartPage && activeWebView?.canGoBack() == true) {
                        resetSnifferForNewNavigation()
                        activeWebView.goBack()
                    } else if (!isStartPage) {
                        navigateTo(BrowserTab.START_PAGE_URL)
                    }
                }
                SurfToolbarIcon("FORWARD", palette, enabledTint = canGoForward) {
                    if (!isStartPage && activeWebView?.canGoForward() == true) {
                        resetSnifferForNewNavigation()
                        activeWebView.goForward()
                    }
                }
                val isLoadingPage = !isStartPage && pageProgress in 1..99
                SurfToolbarIcon(if (isLoadingPage) "CLOSE" else "REFRESH", palette) {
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
                SurfToolbarIcon("HOME", palette, isActive = isStartPage) {
                    navigateTo(BrowserTab.START_PAGE_URL)
                }

                // Omnibox Pill
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(metrics.toolbarBtnHeight)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(0x52000000))
                        .border(0.8.dp, palette.glassHairline, RoundedCornerShape(11.dp))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    VectorIcon(
                        type = if (urlInput.startsWith("https://")) "LOCK" else "BROWSER",
                        tint = if (urlInput.startsWith("https://")) palette.accent else palette.textMuted,
                        modifier = Modifier.size(metrics.toolbarIconSize - 3.dp)
                    )
                    TvGlassTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = "Search ${settings.searchEngine.label} or enter URL...",
                        palette = palette,
                        fontSize = metrics.bodySp,
                        cornerRadius = 8.dp,
                        horizontalPadding = 5.dp,
                        verticalPadding = 4.dp,
                        backgroundColor = Color.Transparent,
                        imeAction = ImeAction.Go,
                        onSubmitText = { submitted -> if (submitted.isNotBlank()) navigateTo(submitted) },
                        modifier = Modifier.weight(1f)
                    )
                    if (urlInput.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(metrics.toolbarBtnHeight - 10.dp)
                                .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                    urlInput = ""
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("CLOSE", palette.textMuted, Modifier.size(12.dp))
                        }
                    }
                    if (!isStartPage) {
                        val bookmarked = bookmarks.any { it.url == activeTab.url }
                        Box(
                            modifier = Modifier
                                .size(metrics.toolbarBtnHeight - 8.dp)
                                .tvGlassFocusable(palette = palette, isSelected = bookmarked, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                    if (!bookmarked) {
                                        onAddBookmark(activeTab.title, activeTab.url, settings.browserVpnEnabled)
                                        Toast.makeText(context, "Pinned to Speed Dial", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("BOOKMARK", if (bookmarked) palette.accent else palette.textSecondary, Modifier.size(metrics.toolbarIconSize - 2.dp))
                        }
                    }
                }

                // Phone QR Input Button
                Box(
                    modifier = Modifier
                        .size(metrics.toolbarBtnHeight)
                        .tvGlassFocusable(palette = palette, isSelected = showQrDialog, cornerRadius = 9.dp) {
                            qrDialogMode = QrRemoteInputMode.BROWSER_URL
                            showQrDialog = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("QR_CODE", palette.accent, Modifier.size(metrics.toolbarIconSize))
                }

                // Go Button
                Box(
                    modifier = Modifier
                        .height(metrics.toolbarBtnHeight)
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                            navigateTo(urlInput)
                        }
                        .padding(horizontal = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Go", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = metrics.labelSp)
                }

                // History Button
                SurfToolbarIcon("HISTORY", palette, isActive = showHistoryDialog) {
                    historyItems = store.getBrowserHistory()
                    showHistoryDialog = true
                    showVpnPanel = false
                    isRightPanelExpanded = false
                }

                // ShreeVPN Pill
                val vpnGlowing = settings.browserVpnEnabled || isSystemVpnActive
                val vpnBadgeLabel = when {
                    settings.browserVpnEnabled && activeVpnNode != null -> "${activeVpnNode!!.flag} ${activeVpnNode!!.pingMs}ms"
                    isSystemVpnActive -> "SYS"
                    else -> "VPN"
                }
                Row(
                    modifier = Modifier
                        .height(metrics.toolbarBtnHeight)
                        .tvGlassFocusable(palette = palette, isSelected = showVpnPanel || vpnGlowing, cornerRadius = 9.dp) {
                            isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                            showVpnPanel = !showVpnPanel
                            if (showVpnPanel) isRightPanelExpanded = false
                        }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon("VPN", if (vpnGlowing) palette.accent else palette.textMuted, Modifier.size(metrics.toolbarIconSize - 1.dp))
                    Text(
                        text = vpnBadgeLabel,
                        color = if (vpnGlowing) palette.accent else palette.textSecondary,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // ShreeShield Pill
                Row(
                    modifier = Modifier
                        .height(metrics.toolbarBtnHeight)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = isRightPanelExpanded && activeRightTab == RightPanelTab.SHREE_SHIELD,
                            cornerRadius = 9.dp
                        ) {
                            showVpnPanel = false
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.SHREE_SHIELD) {
                                isRightPanelExpanded = false
                            } else {
                                activeRightTab = RightPanelTab.SHREE_SHIELD
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon("SHIELD", if (settings.shieldEnabled) palette.accent else palette.textMuted, Modifier.size(metrics.toolbarIconSize - 1.dp))
                    Text("$sessionBlockedCount", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                }

                // StreamRadar Pill
                Row(
                    modifier = Modifier
                        .height(metrics.toolbarBtnHeight)
                        .tvGlassFocusable(palette = palette, isSelected = detectedMedia.isNotEmpty(), cornerRadius = 9.dp) {
                            showVpnPanel = false
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.STREAM_RADAR) {
                                isRightPanelExpanded = false
                                userDismissedSnifferOnPage = true
                            } else {
                                activeRightTab = RightPanelTab.STREAM_RADAR
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon("STREAM", if (detectedMedia.isNotEmpty()) palette.secondary else palette.textMuted, Modifier.size(metrics.toolbarIconSize - 1.dp))
                    Text("${detectedMedia.size}", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                }

                // Full-Width Browse Toggle
                SurfToolbarIcon(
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

            // 3. Main Viewport: Fresh Start Dashboard OR Direct AndroidView WebView inside VirtualCursorOverlay
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (isStartPage) {
                    ShreeSurfStartDashboard(
                        palette = palette,
                        searchEngineLabel = settings.searchEngine.label,
                        lifetimeBlocked = lifetimeBlockedCount,
                        lifetimeStreams = lifetimeStreamsCount,
                        bookmarks = bookmarks,
                        historyItems = historyItems,
                        isVpnActive = settings.browserVpnEnabled || isSystemVpnActive,
                        onSearchOrNavigate = { navigateTo(it) },
                        onOpenBookmark = { bm -> openBookmarkSmart(bm) },
                        onToggleBookmarkVpn = onToggleBookmarkVpn,
                        onOpenVpnPanel = {
                            isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                            showVpnPanel = true
                            isRightPanelExpanded = false
                        },
                        onOpenHistory = {
                            historyItems = store.getBrowserHistory()
                            showHistoryDialog = true
                            showVpnPanel = false
                            isRightPanelExpanded = false
                        },
                        onAddBookmark = onAddBookmark,
                        onRemoveBookmark = onRemoveBookmark,
                        onOpenQrDialog = { mode ->
                            qrDialogMode = mode
                            showQrDialog = true
                        }
                    )
                } else {
                    VirtualCursorOverlay(
                        enabled = isScreenActive && settings.virtualCursorEnabled,
                        cursorSpeed = settings.cursorSpeed,
                        accentColor = palette.accent,
                        webView = activeWebView
                    ) {
                        // Direct per-tab AndroidView mount: guarantees exact measured dimensions & instant Chromium painting
                        key(activeTabId) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    val wv = getOrCreateWebView(activeTabId, ctx)
                                    (wv.parent as? ViewGroup)?.removeView(wv)
                                    wv.layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    wv.visibility = View.VISIBLE
                                    wv.alpha = 1f
                                    wv.onResume()
                                    wv.resumeTimers()
                                    val deferred = pendingLoadUrls.remove(activeTabId)
                                    val fallbackUrl = tabs.find { it.id == activeTabId }?.url
                                    val toLoad = deferred ?: fallbackUrl?.takeIf {
                                        it != BrowserTab.START_PAGE_URL && wv.url.isNullOrBlank()
                                    }
                                    if (!toLoad.isNullOrBlank()) {
                                        wv.post { issueLoadUrl(wv, toLoad) }
                                    }
                                    wv
                                },
                                update = { wv ->
                                    val allowNativeFocus = isScreenActive && !settings.virtualCursorEnabled
                                    if (wv.isFocusable != allowNativeFocus) {
                                        wv.isFocusable = allowNativeFocus
                                        wv.isFocusableInTouchMode = allowNativeFocus
                                    }
                                    val deferred = pendingLoadUrls.remove(activeTabId)
                                    if (!deferred.isNullOrBlank()) {
                                        issueLoadUrl(wv, deferred)
                                    }
                                }
                            )
                        }
                    }

                    // Main-Frame Load Error Recovery Card
                    if (loadErrorMessage != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.rootGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 480.dp)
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
                                                    } else {
                                                        onToggleShield()
                                                    }
                                                    activeWebView?.reload()
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text("Pause Shield", color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Auto Re-Capture Banner
                    androidx.compose.animation.AnimatedVisibility(
                        visible = pendingRecapture != null,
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
                                    Text("Auto Re-Capture: ${req.title}", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (req.telegramSourceUrl.isNotBlank()) "Waiting for Telegram Web to refresh stream..." else "Tap the video once — StreamRadar will resume",
                                        color = palette.textSecondary,
                                        fontSize = metrics.captionSp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) { onDismissRecapture() }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text("Cancel", color = palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    // Interactive Element Picker Pro Control Bar
                    androidx.compose.animation.AnimatedVisibility(
                        visible = settings.elementBlockMode,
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
                                    text = pickerSelector.ifBlank { "Element Picker Active" },
                                    color = palette.accent,
                                    fontSize = metrics.labelSp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (pickerSelector.isNotBlank()) "$pickerTagLabel • Matches $pickerMatchCount" else "Tap any ad or overlay on the page",
                                    color = palette.textSecondary,
                                    fontSize = metrics.captionSp,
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
                                    Text("\u2191 Wider", color = if (pickerCanExpand) palette.textPrimary else palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                                }
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, isSelected = pickerCanShrink, cornerRadius = 8.dp) {
                                            activeWebView?.evaluateJavascript("if(window.__shreePickerShrink)window.__shreePickerShrink();", null)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 6.dp)
                                ) {
                                    Text("\u2193 Narrower", color = if (pickerCanShrink) palette.textPrimary else palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                                }
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                                            activeWebView?.evaluateJavascript("if(window.__shreePickerBlockSelected)window.__shreePickerBlockSelected();", null)
                                        }
                                        .padding(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Text("Block & Save", color = palette.accent, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) { onToggleElementBlock() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Done", color = palette.textPrimary, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Right-Side Floating Rolling StreamRadar & ShreeShield Drawer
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
                showVpnPanel = false
                activeRightTab = tab
                isRightPanelExpanded = true
            },
            onCollapse = {
                isRightPanelExpanded = false
                if (activeRightTab == RightPanelTab.STREAM_RADAR) userDismissedSnifferOnPage = true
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
                    Toast.makeText(context, "Bookmarked Telegram link!", Toast.LENGTH_SHORT).show()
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
                    Toast.makeText(context, "Unable to download this stream URL", Toast.LENGTH_SHORT).show()
                }
            }
        )

        // Floating ShreeVPN Pro Drawer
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
                        Toast.makeText(context, "Switched relay -> ${next.flag} ${next.countryName}", Toast.LENGTH_SHORT).show()
                    } else {
                        refreshVpnNodesAndConnect(autoConnectIfEnabled = true)
                    }
                },
                onUpdateSettings = onUpdateSettings,
                onToggleBookmarkVpn = onToggleBookmarkVpn,
                onOpenBookmarkWithVpn = { bm -> openBookmarkSmart(bm) },
                onRefreshSystemVpn = { isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context) },
                onClose = { showVpnPanel = false }
            )
        }

        // Browsing History Modal Dialog (Search, 1-Click Reopen, Single Delete, Clear All History)
        if (showHistoryDialog) {
            BrowserHistoryDialog(
                palette = palette,
                historyItems = historyItems,
                onSelectUrl = { selectedUrl ->
                    showHistoryDialog = false
                    navigateTo(selectedUrl)
                },
                onDeleteItem = { id ->
                    store.deleteBrowserHistoryItem(id)
                    historyItems = store.getBrowserHistory()
                },
                onClearAll = {
                    store.clearBrowserHistory()
                    historyItems = emptyList()
                    tabWebViews.values.forEach { wv -> runCatching { wv.clearHistory() } }
                    syncNavButtons()
                    Toast.makeText(context, "Browsing history cleared", Toast.LENGTH_SHORT).show()
                },
                onDismiss = { showHistoryDialog = false }
            )
        }

        // Saved Telegram Local File Quick-Play Banner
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

        // Mobile Phone QR Remote Input Dialog (Search / Open URL AND Add Quick Site)
        if (showQrDialog) {
            TvQrRemoteInputDialog(
                mode = qrDialogMode,
                palette = palette,
                onReceived = { payload ->
                    showQrDialog = false
                    if (payload.actionType == "add_quick_site" || qrDialogMode == QrRemoteInputMode.BROWSER_QUICK_SITE) {
                        val cleanUrl = payload.url.trim()
                        if (cleanUrl.isNotBlank()) {
                            val normalized = if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) cleanUrl else "https://$cleanUrl"
                            val title = payload.siteTitle.ifBlank { payload.playlistName }.ifBlank {
                                runCatching { Uri.parse(normalized).host.orEmpty() }.getOrDefault(cleanUrl)
                            }
                            onAddBookmark(title, normalized, payload.useVpn)
                            Toast.makeText(context, "Pinned '$title' to Speed Dial!", Toast.LENGTH_SHORT).show()
                        }
                    } else if (payload.url.isNotBlank()) {
                        urlInput = payload.url
                        navigateTo(payload.url)
                    }
                },
                onDismiss = { showQrDialog = false }
            )
        }

        // True Fullscreen HTML5 Video Overlay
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
                        } else false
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

        // Long-Press Link & Image Context Menu
        val menuTarget = contextMenuTarget
        if (menuTarget != null) {
            val primaryUrl = menuTarget.linkUrl.ifBlank { menuTarget.imageUrl }
            val isDirectMedia = MediaSnifferEngine.isPotentialMediaUrl(primaryUrl)
            val ctxFocus = remember { FocusRequester() }
            TvModalFocusAnchor(focusRequester = ctxFocus, enabled = true, keys = arrayOf(primaryUrl))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .tvScrimDismiss { contextMenuTarget = null },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 320.dp, max = 440.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xF60A1520))
                        .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .tvModalSurface(onDismiss = { contextMenuTarget = null })
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = menuTarget.label.take(70),
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (menuTarget.linkUrl.isNotBlank()) {
                        SurfContextAction("PLUS", "Open in New Tab", palette, true, Modifier.focusRequester(ctxFocus)) {
                            contextMenuTarget = null
                            openUrlInNewTab(menuTarget.linkUrl, switchToNewTab = true)
                        }
                        SurfContextAction("BROWSER", "Open in Background Tab", palette) {
                            contextMenuTarget = null
                            openUrlInNewTab(menuTarget.linkUrl, switchToNewTab = false)
                        }
                        SurfContextAction("BOOKMARK", "Pin to Speed Dial", palette) {
                            val url = menuTarget.linkUrl
                            val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("Site")
                            onAddBookmark(host, url, settings.browserVpnEnabled)
                            contextMenuTarget = null
                            Toast.makeText(context, "Pinned $host to Speed Dial", Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (isDirectMedia) {
                        SurfContextAction("PLAY", "Play in Video Player", palette, true) {
                            val ua = if (settings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                            val headers = mapOf("User-Agent" to ua, "Referer" to activeTab.url)
                            val media = MediaSnifferEngine.detectFromUrl(primaryUrl, activeTab.title, headers)
                            contextMenuTarget = null
                            if (media != null) onPlayStreamInPlayer(media)
                        }
                    }
                    SurfContextAction(
                        icon = "EDIT",
                        label = "Copy Address",
                        palette = palette,
                        modifier = if (menuTarget.linkUrl.isBlank()) Modifier.focusRequester(ctxFocus) else Modifier
                    ) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("URL", primaryUrl))
                        contextMenuTarget = null
                        Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                    }
                    SurfContextAction("CLOSE", "Cancel", palette) {
                        contextMenuTarget = null
                    }
                }
            }
        }
    }
}

@Composable
private fun SurfContextAction(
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

@Composable
private fun SurfToolbarIcon(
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
