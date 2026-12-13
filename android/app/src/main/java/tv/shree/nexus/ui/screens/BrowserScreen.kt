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
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import kotlinx.coroutines.withContext
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.engine.MediaSnifferEngine
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.engine.ShieldFilterPreset
import tv.shree.nexus.engine.ShreePrivacyRulesEngine
import tv.shree.nexus.engine.ShreeSurfCoreEngine
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.engine.TvQrRemoteInputDialog
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.ui.components.BrowserHistoryDialog
import tv.shree.nexus.ui.components.BrowserVpnPanel
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.RollingSnifferContainer
import tv.shree.nexus.ui.components.ShreeShieldSettingsDialog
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
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

private data class SurfContextTarget(
    val linkUrl: String = "",
    val imageUrl: String = "",
    val label: String = ""
)

// Host FrameLayout enabling true optical WebView scaling below 100% (50%..99%).
// Chromium's WebView.zoomBy() clamps at min_page_scale_factor = 1.0 on responsive viewport pages;
// expanding child WebView bounds by (1 / opticalScale) and scaling down from (0, 0) renders crisp full-bleed sub-100% pages with zero JS injection.
private class ZoomableWebHostLayout(context: Context) : FrameLayout(context) {
    private var opticalScale: Float = 1f

    fun setOpticalScale(scale: Float) {
        val clamped = scale.coerceIn(0.5f, 1.0f)
        if (abs(clamped - opticalScale) < 0.005f) return
        opticalScale = clamped
        for (i in 0 until childCount) {
            applyChildScale(getChildAt(i))
        }
        requestLayout()
    }

    private fun applyChildScale(child: View) {
        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = opticalScale
        child.scaleY = opticalScale
    }

    override fun addView(child: View?, index: Int, params: ViewGroup.LayoutParams?) {
        super.addView(child, index, params)
        if (child != null) applyChildScale(child)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        if (childCount == 0 || w <= 0 || h <= 0) return
        val childW = if (opticalScale < 0.995f) (w / opticalScale).roundToInt().coerceAtLeast(w) else w
        val childH = if (opticalScale < 0.995f) (h / opticalScale).roundToInt().coerceAtLeast(h) else h
        val cwSpec = MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY)
        val chSpec = MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility != View.GONE) {
                child.measure(cwSpec, chSpec)
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility != View.GONE) {
                child.layout(0, 0, child.measuredWidth, child.measuredHeight)
                applyChildScale(child)
            }
        }
    }
}

// ShreeSurf v3 Clean Architecture:
// - Dynamic Chromium User-Agent + Sec-CH-UA UserAgentMetadata sync (PC Mode & Mobile Mode both pass WAF/Turnstile)
// - Native multi-window popup gate via WebChromeClient.onCreateWindow (kills ad popunders without breaking target=_blank links)
// - Bot-challenge & OAuth frame immunity (never hooks fetch/XHR/DOM inside Cloudflare Turnstile, hCaptcha, or login frames)
// - Full touch-keyboard + TV VirtualCursor dual-input support
// - Built-in ShreeVPN Pro, ShreeShield (EasyList + Unbreak + Debounce + Element Picker), Browsing History,
//   StreamRadar + Telegram Live Range Proxy, Speed Dial, and Mobile Phone QR Remote Input.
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

    // Multi-tab state (strictly capped to 1..3 tabs for Android TV RAM stability)
    var tabs by remember { mutableStateOf(listOf(BrowserTab())) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()
    val isStartPage = activeTab.url == BrowserTab.START_PAGE_URL
    val maxAllowedTabs = settings.browserMaxTabs.coerceIn(1, 3)

    // Persistent per-tab WebView pool, zoom levels & deferred initial load URLs
    val tabWebViews = remember { mutableStateMapOf<String, WebView>() }
    val tabZoomLevels = remember { mutableStateMapOf<String, Int>() }
    val tabDocStartHandlers = remember { mutableStateMapOf<String, MutableList<ScriptHandler>>() }
    val pendingLoadUrls = remember { ConcurrentHashMap<String, String>() }
    // Track last auto-initiated URL per tab so recompositions before wv.url populates never re-trigger loadUrl
    val initiatedLoadUrls = remember { ConcurrentHashMap<String, String>() }
    // Cap concurrent headless popup inspector WebViews so ad popup storms cannot cause TV OOM crashes
    val activePopupInspectors = remember { AtomicInteger(0) }
    val activeWebView = tabWebViews[activeTabId]
    val defaultBrowserZoomPercent = if (settings.desktopUserAgent) 80 else 100
    val activeZoomPercent = tabZoomLevels[activeTabId] ?: defaultBrowserZoomPercent
    val docStartSupported = remember {
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)
    }

    // Address bar state (guarded so redirects never overwrite active typing)
    var urlInput by remember { mutableStateOf("") }
    var isAddressBarFocused by remember { mutableStateOf(false) }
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

    // StreamRadar captured media & side drawer state
    var detectedMedia by remember { mutableStateOf<List<DetectedMedia>>(emptyList()) }
    val probedUrls = remember { Collections.synchronizedSet(HashSet<String>()) }
    val expandedHlsUrls = remember { Collections.synchronizedSet(HashSet<String>()) }
    var pageHasVideoTag by remember { mutableStateOf(false) }
    var userDismissedSnifferOnPage by remember { mutableStateOf(false) }
    var isRightPanelExpanded by remember { mutableStateOf(false) }
    var activeRightTab by remember { mutableStateOf(RightPanelTab.STREAM_RADAR) }

    // Modals & drawers
    var showVpnPanel by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var qrDialogMode by remember { mutableStateOf(QrRemoteInputMode.BROWSER_URL) }
    var showShieldSettingsDialog by remember { mutableStateOf(false) }
    // Transient toast prompt (host to url) when an unknown 3rd-party popup is intercepted so user can Allow Once if needed
    var blockedPopupPrompt by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(blockedPopupPrompt) {
        if (blockedPopupPrompt != null) {
            delay(4_500L)
            blockedPopupPrompt = null
        }
    }

    // ShreeVPN Pro state
    var isSystemVpnActive by remember { mutableStateOf(BrowserVpnManager.isSystemVpnActive(context)) }
    var vpnNodes by remember { mutableStateOf(BrowserVpnManager.cachedNodes) }
    var isPingingVpnNodes by remember { mutableStateOf(false) }
    var activeVpnNode by remember { mutableStateOf(BrowserVpnManager.activeRelayNode) }
    var vpnStatusText by remember {
        mutableStateOf(if (settings.browserVpnEnabled) "${settings.browserVpnMode.label} active" else "ShreeVPN Off")
    }
    var hasSyncedInitialProxy by remember { mutableStateOf(false) }

    // Track last applied Desktop/Mobile mode so initial mount never causes a spurious reload
    var lastAppliedDesktopMode by remember { mutableStateOf(settings.desktopUserAgent) }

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

    // Reused main-thread handler for WebView long-press anchor extraction (avoids per-press allocations)
    val hrefMsgHandler = remember {
        object : Handler(Looper.getMainLooper()) {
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
    }

    // Thread-safe volatile snapshot read by Chromium IO thread inside shouldInterceptRequest
    val webIoState = remember {
        object {
            @Volatile var shieldEnabled: Boolean = settings.shieldEnabled
            @Volatile var aggressiveAdBlock: Boolean = settings.aggressiveAdBlock
            @Volatile var popupBlockEnabled: Boolean = settings.popupBlockEnabled
            @Volatile var blockThirdPartyRedirects: Boolean = settings.browserBlockThirdPartyRedirects
            @Volatile var vpnEnabled: Boolean = settings.browserVpnEnabled
            @Volatile var pausedHosts: Set<String> = store.getPausedShieldHosts()
            @Volatile var currentHost: String = ""
            @Volatile var activeUrl: String = BrowserTab.START_PAGE_URL
            @Volatile var activeTitle: String = "ShreeSurf Start"
            @Volatile var desktopUserAgent: Boolean = settings.desktopUserAgent
            @Volatile var isChallengePage: Boolean = false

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
        webIoState.vpnEnabled = settings.browserVpnEnabled
        webIoState.pausedHosts = pausedShieldHosts
        if (currentHost.isNotBlank()) webIoState.currentHost = currentHost
        webIoState.activeUrl = activeTab.url
        webIoState.activeTitle = activeTab.title
        webIoState.desktopUserAgent = settings.desktopUserAgent
    }

    val customBlockedCountForHost = remember(currentHost, customBlockVersion) {
        store.getBlockedSelectors(currentHost).size
    }

    fun currentResolvedUa(): String =
        ShreeSurfCoreEngine.resolveUserAgent(context, latestSettings.desktopUserAgent)

    val sessionBlockedAtomic = remember { AtomicInteger(0) }
    val pendingBlockUiUpdate = remember { java.util.concurrent.atomic.AtomicBoolean(false) }

    fun flushBlockedStats() {
        val delta = pendingBlockedFlush.getAndSet(0)
        if (delta > 0) {
            lifetimeBlockedCount = store.incrementTotalBlocked(delta)
        }
    }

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
        val ua = userAgent?.takeIf { it.isNotBlank() } ?: currentResolvedUa()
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

    // JS-to-Kotlin bridge for StreamRadar, Telegram Live Range Proxy, blob downloads & Element Picker
    val jsBridge = remember {
        object {
            @JavascriptInterface
            fun onMediaFound(url: String, pageTitle: String) {
                onMediaFoundWithMeta(url, pageTitle, "", -1L)
            }

            @JavascriptInterface
            fun onMediaFoundWithMeta(url: String, pageTitle: String, mime: String, sizeBytes: Long) {
                // Read thread-safe @Volatile webIoState on JS bridge thread instead of Compose snapshot state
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

    // Safe default lambdas avoid UninitializedPropertyAccessException if WebView callbacks fire early
    var navigateInTab: (tabId: String, raw: String) -> Unit = { _, _ -> }
    var openUrlInNewTabFn: (rawUrl: String, switchToNewTab: Boolean) -> Unit = { _, _ -> }

    fun issueLoadUrl(wv: WebView, target: String) {
        val headers = BrowserVpnManager.privacyRequestHeaders(latestSettings.browserVpnEnabled)
        if (headers.isNotEmpty()) wv.loadUrl(target, headers) else wv.loadUrl(target)
    }

    // Create a clean ShreeSurf WebView instance with synced Client Hints & native multi-window popup gate
    fun createWebViewForTab(tabId: String, viewContext: Context): WebView {
        // Signal StorageHygieneEngine that Chromium WebView is live so raw cache files are never deleted on disk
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
            // Always keep WebView natively focusable for touchscreen keyboards & taps; VirtualCursorOverlay takes over only on TV D-Pad
            isFocusable = true
            isFocusableInTouchMode = true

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
                // Native multi-window support lets WebChromeClient.onCreateWindow kill ad popunders cleanly without breaking real links!
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                textZoom = 100
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    safeBrowsingEnabled = false
                }
                ShreeSurfCoreEngine.applyBrowserProfile(viewContext, this, latestSettings.desktopUserAgent)
            }

            // Sub-100% optical zoom is handled cleanly by ZoomableWebHostLayout; use initialScale only above 100%
            val initZoom = tabZoomLevels[tabId] ?: if (latestSettings.desktopUserAgent) 80 else 100
            if (initZoom > 100) {
                val density = resources.displayMetrics.density.coerceIn(0.75f, 5.0f)
                setInitialScale((density * initZoom.toFloat()).roundToInt().coerceIn(25, 800))
            } else {
                setInitialScale(0)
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
                    if (tabId == latestActiveTabId) {
                        pageProgress = newProgress
                    }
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

                // Native popup & target="_blank" window gate (kills unsolicited popunders, routes real links cleanly)
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val st = latestSettings
                    val paused = webIoState.isHostPaused(webIoState.currentHost)
                    // 1. Immediately block unsolicited background popunders when Shield Popup Blocker is active
                    if (!isUserGesture && st.shieldEnabled && !paused && st.popupBlockEnabled) {
                        recordBlock()
                        return false
                    }
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false

                    // 2. Cap concurrent popup inspector WebViews (max 2) so ad popup storms cannot OOM low-RAM TVs
                    if (activePopupInspectors.incrementAndGet() > 2) {
                        activePopupInspectors.decrementAndGet()
                        recordBlock()
                        return false
                    }

                    // 3. Attach a lightweight headless inspector WebView to inspect the real target URL before deciding
                    var popupDestroyed = false
                    var cleanupRunnable: Runnable? = null
                    val popupInspector = runCatching {
                        WebView(viewContext).apply {
                            this.settings.javaScriptEnabled = false
                            val destroyPopupOnce = {
                                if (!popupDestroyed) {
                                    popupDestroyed = true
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
                                        mainHandler.post { openUrlInNewTabFn(tgWeb, true) }
                                        return true
                                    }

                                    val popupDecision = ShreeSurfCoreEngine.classifyPopupDestination(
                                        url = popupUrl,
                                        currentHost = activeHost,
                                        shieldEnabled = latestSettings.shieldEnabled,
                                        isCurrentSitePaused = sitePaused,
                                        popupBlockEnabled = latestSettings.popupBlockEnabled
                                    )
                                    when (popupDecision) {
                                        ShreeSurfCoreEngine.PopupDecision.BLOCK_AD_SILENT -> {
                                            recordBlock()
                                            return true
                                        }
                                        ShreeSurfCoreEngine.PopupDecision.BLOCK_CROSS_DOMAIN_PROMPT -> {
                                            recordBlock()
                                            val hostLabel = runCatching { Uri.parse(popupUrl).host.orEmpty() }
                                                .getOrDefault("")
                                                .ifBlank { popupUrl.take(40) }
                                            mainHandler.post {
                                                blockedPopupPrompt = hostLabel to popupUrl
                                            }
                                            return true
                                        }
                                        ShreeSurfCoreEngine.PopupDecision.ALLOW -> {
                                            mainHandler.post {
                                                openUrlInNewTabFn(popupUrl, true)
                                            }
                                            return true
                                        }
                                    }
                                }

                                override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                                    val u = request?.url?.toString().orEmpty()
                                    return routePopupUrl(u)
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
                    transport.webView = popupInspector
                    resultMsg.sendToTarget()
                    // Safety cleanup in case popup stays blank and never triggers navigation (canceled automatically if already destroyed)
                    val fallbackCleanup = Runnable {
                        if (!popupDestroyed) {
                            popupDestroyed = true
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

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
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
                        if (tabId == latestActiveTabId) {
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
                    // Reject untrusted/mismatched SSL certificates to keep browsing secure and Play-compliant
                    handler?.cancel()
                    if (tabId == latestActiveTabId) {
                        val failedHost = runCatching { Uri.parse(error?.url.orEmpty()).host.orEmpty() }.getOrDefault("")
                        mainHandler.post {
                            pageProgress = 100
                            loadErrorMessage = if (failedHost.isNotBlank()) {
                                "SSL certificate error on $failedHost (check TV date/time or site HTTPS)"
                            } else {
                                "SSL certificate error — connection blocked for security"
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
                    // Show Safe Browsing warning instead of silently bypassing flagged malicious URLs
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

                        // Never intercept Telegram Web or Cloudflare/CAPTCHA/OAuth challenge frames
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

                        // 1. ShreeShield network ad/tracker blocker (CORS-safe 200 OK noop responses)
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

                        // 2. Passive StreamRadar detection (never fires background probes during VPN or WAF challenges!)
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
                                scope.launch(Dispatchers.IO) {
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
                            scope.launch(Dispatchers.IO) {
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

                    // Flush session cookies (keeps Cloudflare cf_clearance & logins persisted across reloads!)
                    runCatching { CookieManager.getInstance().flush() }

                    val isChallenge = ShreeSurfCoreEngine.isBotChallengeOrAuthUrl(host, url) ||
                        ShreeSurfCoreEngine.isBotChallengeTitle(finalTitle)
                    webIoState.isChallengePage = isChallenge
                    // Persist browsing history off the Main Thread to avoid SharedPreferences/JSON jank on TV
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
                        if (tabId == latestActiveTabId) {
                            // Always complete progress on onPageFinished so Stop (X) icon resets back to Refresh cleanly!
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

    fun getOrCreateWebView(tabId: String, viewContext: Context): WebView {
        return tabWebViews[tabId] ?: createWebViewForTab(tabId, viewContext).also { tabWebViews[tabId] = it }
    }

    // True native optical zoom (50%..200%): sub-100% uses layout-compensated container scaling, >100% uses Chromium zoomBy
    fun applyNativeOpticalScale(wv: WebView, zoomPercent: Int, liveAdjust: Boolean) {
        val clamped = zoomPercent.coerceIn(50, 200)
        runCatching {
            if (wv.settings.textZoom != 100) {
                wv.settings.textZoom = 100
            }
            val density = wv.resources.displayMetrics.density.coerceIn(0.75f, 5.0f)
            val host = wv.parent as? ZoomableWebHostLayout
            host?.setOpticalScale(if (clamped < 100) clamped / 100f else 1f)

            if (clamped > 100) {
                wv.setInitialScale((density * clamped.toFloat()).roundToInt().coerceIn(25, 800))
            } else {
                wv.setInitialScale(0)
            }

            if (liveAdjust) {
                wv.post {
                    runCatching {
                        @Suppress("DEPRECATION")
                        val currentRealScale = wv.scale
                        if (currentRealScale <= 0.1f) return@runCatching
                        if (clamped > 100) {
                            val targetRealScale = density * (clamped.toFloat() / 100f)
                            if (abs(currentRealScale - targetRealScale) > 0.015f) {
                                val factor = (targetRealScale / currentRealScale).coerceIn(0.25f, 4.0f)
                                wv.zoomBy(factor)
                            }
                        } else if (currentRealScale > density + 0.02f) {
                            val factor = (density / currentRealScale).coerceIn(0.25f, 1.0f)
                            wv.zoomBy(factor)
                        }
                    }
                }
            }
        }
    }

    fun applyActiveTabZoom(targetPercent: Int) {
        val clamped = targetPercent.coerceIn(50, 200)
        val current = tabZoomLevels[activeTabId] ?: defaultBrowserZoomPercent
        if (clamped == current) return
        tabZoomLevels[activeTabId] = clamped
        val wv = tabWebViews[activeTabId] ?: return
        applyNativeOpticalScale(wv, clamped, liveAdjust = true)
    }

    fun destroyTabResources(tabId: String) {
        pendingLoadUrls.remove(tabId)
        tabZoomLevels.remove(tabId)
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

    navigateInTab = { tabId, raw ->
        focusManager.clearFocus()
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
                pendingLoadUrls[tabId] = target
            }
        }
    }

    fun navigateTo(raw: String) = navigateInTab(activeTabId, raw)

    openUrlInNewTabFn = { rawUrl, switchToNewTab ->
        if (maxAllowedTabs <= 1) {
            navigateInTab(activeTabId, rawUrl)
        } else {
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
            openUrlInNewTabFn(targetUrl, true)
        }
    }

    // Background sync EasyList + ShreePrivacy Debounce rules
    LaunchedEffect(settings.shieldEnabled) {
        if (settings.shieldEnabled) {
            launch { EasyListEngine.syncEasyListLight(context) }
            launch { ShreePrivacyRulesEngine.syncDebounceRules(context) }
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

    // Sync WebView ProxyController ONLY when VPN settings actually change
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

    // Sync toolbar nav & address bar when switching tabs
    LaunchedEffect(activeTabId, isStartPage) {
        if (!isStartPage) {
            val active = tabWebViews[activeTabId]
            syncNavButtons(active)
            val resolvedHost = runCatching { Uri.parse(activeTab.url).host.orEmpty() }.getOrDefault("")
            currentHost = resolvedHost
            webIoState.currentHost = resolvedHost
            if (!isAddressBarFocused) urlInput = activeTab.url
            pageProgress = active?.progress?.takeIf { it in 1..100 } ?: 100
        } else {
            if (!isAddressBarFocused) urlInput = ""
            pageProgress = 100
            canGoBack = false
            canGoForward = false
        }
    }

    // Safety guard: if Chromium stops advancing progress due to a blocked tracker subresource, snap back to Refresh cleanly
    LaunchedEffect(activeTabId, isStartPage, pageProgress) {
        if (!isStartPage && pageProgress in 1..99) {
            delay(10_000L)
            if (pageProgress in 1..99) {
                val realProg = tabWebViews[activeTabId]?.progress ?: 100
                if (realProg >= 90 || realProg == 0) {
                    pageProgress = 100
                }
            }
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

    // Sync User-Agent, Sec-CH-UA Client Hints, and default optical zoom ONLY when user toggles Desktop <-> Mobile Agent
    LaunchedEffect(settings.desktopUserAgent) {
        if (settings.desktopUserAgent == lastAppliedDesktopMode) return@LaunchedEffect
        lastAppliedDesktopMode = settings.desktopUserAgent
        val modeDefaultZoom = if (settings.desktopUserAgent) 80 else 100
        tabZoomLevels.clear()
        tabWebViews.values.forEach { wv ->
            ShreeSurfCoreEngine.applyBrowserProfile(context, wv.settings, settings.desktopUserAgent)
            applyNativeOpticalScale(wv, modeDefaultZoom, liveAdjust = false)
        }
        if (!isStartPage) {
            loadErrorMessage = null
            activeWebView?.reload()
        }
    }

    // Pause inactive background WebViews (never pausing Telegram Keep-Alive WebViews) to save RAM & CPU
    LaunchedEffect(isScreenActive, activeTabId, settings.browserPauseInactiveTabs) {
        tabWebViews.forEach { (id, wv) ->
            val shouldBeActive = isScreenActive && id == activeTabId && !isStartPage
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
            mainHandler.removeCallbacksAndMessages(null)
            probedUrls.clear()
            expandedHlsUrls.clear()
            flushBlockedStats()
            runCatching { CookieManager.getInstance().flush() }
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

    val isOverlayActive = isRightPanelExpanded ||
        showVpnPanel ||
        showHistoryDialog ||
        showQrDialog ||
        showShieldSettingsDialog ||
        contextMenuTarget != null ||
        fullscreenVideoView != null

    LaunchedEffect(isOverlayActive, activeTabId) {
        if (isOverlayActive) {
            focusManager.clearFocus(force = true)
        }
        tabWebViews[activeTabId]?.let { wv ->
            if (isOverlayActive && wv.hasFocus()) {
                wv.clearFocus()
            }
            wv.isFocusable = !isOverlayActive
            wv.isFocusableInTouchMode = !isOverlayActive
            (wv.parent as? ViewGroup)?.descendantFocusability =
                if (isOverlayActive) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        @OptIn(ExperimentalComposeUiApi::class)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .focusGroup()
                .focusProperties {
                    if (isOverlayActive) {
                        enter = { FocusRequester.Cancel }
                    }
                }
        ) {
            // 1. Viewport-Responsive Glossy Tab Bar (scales proportionally to screen size via LocalNexusMetrics)
            val tabBarBtnH = metrics.browserControlHeight
            val tabCloseBtnH = (metrics.browserTabHeight - 8.dp).coerceAtLeast(18.dp)
            val zoomStepBtnH = (tabBarBtnH - 4.dp).coerceAtLeast(18.dp)
            val navBtnH = metrics.browserNavBtnHeight
            val navIconSz = metrics.browserNavIconSize
            val barPadH = metrics.pctW(0.014f, min = 8.dp, max = 16.dp)
            val barGap = metrics.browserGap

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.bgTop.copy(alpha = 0.92f))
                    .padding(horizontal = barPadH, vertical = metrics.browserBarPadV),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(barGap)
            ) {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .tvLazyFocusMemory(),
                    horizontalArrangement = Arrangement.spacedBy(barGap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(tabs, key = { _, tab -> "tab_${tab.id}" }) { _, tab ->
                        val selected = tab.id == activeTabId
                        Row(
                            modifier = Modifier
                                .height(metrics.browserTabHeight)
                                .widthIn(
                                    min = metrics.pctW(0.11f, min = 96.dp, max = 140.dp),
                                    max = metrics.pctW(0.21f, min = 155.dp, max = 220.dp)
                                )
                                .clip(RoundedCornerShape(9.dp))
                                .background(palette.glossyCardBrush(selected, false))
                                .border(0.8.dp, palette.glossyBorderBrush(selected, false), RoundedCornerShape(9.dp))
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                        if (activeTabId != tab.id) {
                                            activeTabId = tab.id
                                            resetSnifferForNewNavigation()
                                            urlInput = if (tab.url == BrowserTab.START_PAGE_URL) "" else tab.url
                                        }
                                    }
                                    .padding(horizontal = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(5.5.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) palette.accent else palette.textMuted)
                                )
                                Text(
                                    text = tab.title,
                                    color = if (selected) palette.textPrimary else palette.textSecondary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (tabs.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .size(tabCloseBtnH)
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
                                    VectorIcon("CLOSE", palette.textMuted, Modifier.size((navIconSz - 5.dp).coerceAtLeast(9.dp)))
                                }
                            }
                        }
                    }
                }

                // Native True Optical Page Zoom Controls (- 80% +) — zero JS injection, zero Cloudflare/cursor impact
                if (!isStartPage) {
                    Row(
                        modifier = Modifier
                            .height(tabBarBtnH)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x42000000))
                            .border(0.7.dp, palette.glassHairline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(zoomStepBtnH)
                                .tvGlassFocusable(
                                    palette = palette,
                                    cornerRadius = 6.dp,
                                    borderlessWhenIdle = true
                                ) {
                                    applyActiveTabZoom(activeZoomPercent - 10)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "−",
                                color = if (activeZoomPercent > 50) palette.textPrimary else palette.textMuted,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .height(zoomStepBtnH)
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = activeZoomPercent != 100,
                                    cornerRadius = 6.dp,
                                    borderlessWhenIdle = true
                                ) {
                                    applyActiveTabZoom(if (activeZoomPercent == 100) defaultBrowserZoomPercent else 100)
                                }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${activeZoomPercent}%",
                                color = if (activeZoomPercent != 100) palette.accent else palette.textSecondary,
                                fontSize = metrics.microSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(zoomStepBtnH)
                                .tvGlassFocusable(
                                    palette = palette,
                                    cornerRadius = 6.dp,
                                    borderlessWhenIdle = true
                                ) {
                                    applyActiveTabZoom(activeZoomPercent + 10)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+",
                                color = if (activeZoomPercent < 200) palette.textPrimary else palette.textMuted,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // TV Virtual Pointer Toggle
                Box(
                    modifier = Modifier
                        .height(tabBarBtnH)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = settings.virtualCursorEnabled,
                            cornerRadius = 8.dp,
                            borderlessWhenIdle = !settings.virtualCursorEnabled
                        ) {
                            onToggleCursor()
                        }
                        .padding(horizontal = metrics.pctW(0.007f, min = 5.dp, max = 8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon(
                        type = "CURSOR",
                        tint = if (settings.virtualCursorEnabled) palette.accent else palette.textMuted,
                        modifier = Modifier.size((navIconSz - 2.dp).coerceAtLeast(12.dp))
                    )
                }

                Text(
                    text = "${tabs.size}/$maxAllowedTabs",
                    color = palette.textMuted,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.SemiBold
                )

                // New Tab Button
                Box(
                    modifier = Modifier
                        .size(tabBarBtnH)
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
                    VectorIcon("PLUS", palette.accent, Modifier.size((navIconSz - 2.dp).coerceAtLeast(12.dp)))
                }
            }

            // 2. Unified Viewport-Responsive Navigation & Feature Action Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.bgTop.copy(alpha = 0.82f))
                    .padding(horizontal = barPadH, vertical = metrics.browserBarPadV),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(barGap)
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
                        .height(navBtnH)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x52000000))
                        .border(0.8.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = metrics.pctW(0.010f, min = 7.dp, max = 11.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(barGap)
                ) {
                    VectorIcon(
                        type = if (urlInput.startsWith("https://")) "LOCK" else "BROWSER",
                        tint = if (urlInput.startsWith("https://")) palette.accent else palette.textMuted,
                        modifier = Modifier.size((navIconSz - 2.dp).coerceAtLeast(11.dp))
                    )
                    TvGlassTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = "Search ${settings.searchEngine.label} or enter URL...",
                        palette = palette,
                        fontSize = metrics.labelSp,
                        cornerRadius = 7.dp,
                        horizontalPadding = 4.dp,
                        verticalPadding = 2.dp,
                        backgroundColor = Color.Transparent,
                        imeAction = ImeAction.Go,
                        onSubmitText = { submitted -> if (submitted.isNotBlank()) navigateTo(submitted) },
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { isAddressBarFocused = it.hasFocus }
                    )
                    if (isAddressBarFocused && urlInput.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size((navBtnH - 8.dp).coerceAtLeast(20.dp))
                                .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                    urlInput = ""
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("CLOSE", palette.textMuted, Modifier.size((navIconSz - 4.dp).coerceAtLeast(10.dp)))
                        }
                    }
                    if (!isStartPage) {
                        val bookmarked = bookmarks.any { it.url == activeTab.url }
                        Box(
                            modifier = Modifier
                                .size((navBtnH - 6.dp).coerceAtLeast(22.dp))
                                .tvGlassFocusable(palette = palette, isSelected = bookmarked, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                    if (!bookmarked) {
                                        onAddBookmark(activeTab.title, activeTab.url, settings.browserVpnEnabled)
                                        Toast.makeText(context, "Pinned to Speed Dial", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("BOOKMARK", if (bookmarked) palette.accent else palette.textSecondary, Modifier.size((navIconSz - 2.dp).coerceAtLeast(11.dp)))
                        }
                    }
                }

                // Mobile Phone QR Input Button
                Box(
                    modifier = Modifier
                        .size(navBtnH)
                        .tvGlassFocusable(palette = palette, isSelected = showQrDialog, cornerRadius = 8.dp) {
                            qrDialogMode = QrRemoteInputMode.BROWSER_URL
                            showQrDialog = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("QR_CODE", palette.accent, Modifier.size(navIconSz))
                }

                // Go Button
                Box(
                    modifier = Modifier
                        .height(navBtnH)
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            navigateTo(urlInput)
                        }
                        .padding(horizontal = metrics.pctW(0.011f, min = 8.dp, max = 12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Go", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = metrics.captionSp)
                }

                // Browsing History Button
                SurfToolbarIcon("HISTORY", palette, isActive = showHistoryDialog) {
                    historyItems = store.getBrowserHistory()
                    showHistoryDialog = true
                    showVpnPanel = false
                    isRightPanelExpanded = false
                }

                // ShreeVPN Pill
                val vpnGlowing = settings.browserVpnEnabled || isSystemVpnActive
                val vpnNode = activeVpnNode
                val vpnBadgeLabel = when {
                    settings.browserVpnEnabled && vpnNode != null -> "${vpnNode.flag} ${vpnNode.pingMs}ms"
                    isSystemVpnActive -> "SYS"
                    else -> "VPN"
                }
                Row(
                    modifier = Modifier
                        .height(navBtnH)
                        .tvGlassFocusable(palette = palette, isSelected = showVpnPanel || vpnGlowing, cornerRadius = 8.dp) {
                            isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                            showVpnPanel = !showVpnPanel
                            if (showVpnPanel) isRightPanelExpanded = false
                        }
                        .padding(horizontal = metrics.pctW(0.008f, min = 6.dp, max = 9.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    VectorIcon("VPN", if (vpnGlowing) palette.accent else palette.textMuted, Modifier.size((navIconSz - 1.dp).coerceAtLeast(12.dp)))
                    Text(
                        text = vpnBadgeLabel,
                        color = if (vpnGlowing) palette.accent else palette.textSecondary,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // ShreeShield Pill
                Row(
                    modifier = Modifier
                        .height(navBtnH)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = isRightPanelExpanded && activeRightTab == RightPanelTab.SHREE_SHIELD,
                            cornerRadius = 8.dp
                        ) {
                            showVpnPanel = false
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.SHREE_SHIELD) {
                                isRightPanelExpanded = false
                            } else {
                                activeRightTab = RightPanelTab.SHREE_SHIELD
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = metrics.pctW(0.008f, min = 6.dp, max = 9.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    VectorIcon(
                        type = "SHIELD",
                        tint = if (settings.shieldEnabled && !isCurrentSitePaused) palette.accent else palette.textMuted,
                        modifier = Modifier.size((navIconSz - 1.dp).coerceAtLeast(12.dp))
                    )
                    Text("$sessionBlockedCount", color = palette.textPrimary, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                }

                // StreamRadar Pill
                Row(
                    modifier = Modifier
                        .height(navBtnH)
                        .tvGlassFocusable(palette = palette, isSelected = detectedMedia.isNotEmpty(), cornerRadius = 8.dp) {
                            showVpnPanel = false
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.STREAM_RADAR) {
                                isRightPanelExpanded = false
                                userDismissedSnifferOnPage = true
                            } else {
                                activeRightTab = RightPanelTab.STREAM_RADAR
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = metrics.pctW(0.008f, min = 6.dp, max = 9.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    VectorIcon("STREAM", if (detectedMedia.isNotEmpty()) palette.secondary else palette.textMuted, Modifier.size((navIconSz - 1.dp).coerceAtLeast(12.dp)))
                    Text("${detectedMedia.size}", color = palette.textPrimary, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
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

            // 3. Main Viewport: Start Dashboard OR Direct Per-Tab AndroidView WebView inside VirtualCursorOverlay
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
                        enabled = isScreenActive && settings.virtualCursorEnabled && !isOverlayActive,
                        cursorSpeed = settings.cursorSpeed,
                        accentColor = palette.accent,
                        webView = activeWebView,
                        allowWebViewFocus = isScreenActive && !isOverlayActive
                    ) {
                        // Single permanent ZoomableWebHostLayout host: swaps tab WebViews in-place and applies crisp sub-100% optical scale!
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                ZoomableWebHostLayout(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                }
                            },
                            update = { container ->
                                val wv = getOrCreateWebView(activeTabId, container.context)
                                container.setOpticalScale(if (activeZoomPercent < 100) activeZoomPercent / 100f else 1f)
                                container.descendantFocusability = if (isOverlayActive) {
                                    ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                } else {
                                    ViewGroup.FOCUS_AFTER_DESCENDANTS
                                }
                                if (isOverlayActive && wv.hasFocus()) {
                                    wv.clearFocus()
                                }
                                wv.isFocusable = !isOverlayActive
                                wv.isFocusableInTouchMode = !isOverlayActive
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
                                // Guard against duplicate loadUrl calls during rapid recompositions before wv.url populates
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
                        )
                    }

                    // Main-Frame Load Error Recovery Card (with 1-tap Mobile/PC Switch, Retry, VPN Off, Pause Shield)
                    if (loadErrorMessage != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.rootGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 520.dp)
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
                                            Text("VPN Off", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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

        // Touch-only scrim behind expanded StreamRadar / ShreeShield / ShreeVPN drawers
        if (isRightPanelExpanded || showVpnPanel) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
                    .tvScrimDismiss {
                        if (isRightPanelExpanded) {
                            isRightPanelExpanded = false
                            if (activeRightTab == RightPanelTab.STREAM_RADAR) userDismissedSnifferOnPage = true
                        }
                        showVpnPanel = false
                    }
            )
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
            onApplyShieldPreset = { preset ->
                val updatedSettings = when (preset) {
                    ShieldFilterPreset.MAXIMUM -> settings.copy(
                        shieldEnabled = true,
                        aggressiveAdBlock = true,
                        popupBlockEnabled = true,
                        browserBlockThirdPartyRedirects = true
                    )
                    ShieldFilterPreset.BALANCED -> settings.copy(
                        shieldEnabled = true,
                        aggressiveAdBlock = false,
                        popupBlockEnabled = true,
                        browserBlockThirdPartyRedirects = true
                    )
                    ShieldFilterPreset.CUSTOM -> settings
                }
                if (updatedSettings != settings) onUpdateSettings(updatedSettings)
                scope.launch {
                    EasyListEngine.applyPreset(context, preset)
                    Toast.makeText(context, "ShreeShield set to ${preset.label}", Toast.LENGTH_SHORT).show()
                }
            },
            onOpenShieldSettings = {
                isRightPanelExpanded = false
                showShieldSettingsDialog = true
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

        // Browsing History Modal Dialog (Search, 1-Click Open, Single Delete, Clear All History)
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

        // Mobile Phone QR Remote Input Dialog (Search/URL AND Quick Sites)
        if (showQrDialog) {
            val qrQuickChips = remember(bookmarks) {
                bookmarks.take(6).map { it.title to it.url }
            }
            TvQrRemoteInputDialog(
                mode = qrDialogMode,
                palette = palette,
                quickSites = qrQuickChips,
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
                // Key by fsView and detach cleanly in onRelease so consecutive fullscreen videos swap properly
                key(fsView) {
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
                        onRelease = { container ->
                            runCatching { container.removeAllViews() }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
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
                            openUrlInNewTabFn(menuTarget.linkUrl, true)
                        }
                        SurfContextAction("BROWSER", "Open in Background Tab", palette) {
                            contextMenuTarget = null
                            openUrlInNewTabFn(menuTarget.linkUrl, false)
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
                            val ua = currentResolvedUa()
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

        // Transient glass bar when ShreeShield blocks a cross-domain popup (lets user Allow Once if intentional)
        val popupPrompt = blockedPopupPrompt
        if (popupPrompt != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE071512))
                    .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VectorIcon("SHIELD", palette.accent, Modifier.size(16.dp))
                Text(
                    text = "Blocked popup: ${popupPrompt.first}",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 280.dp)
                )
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            val targetUrl = popupPrompt.second
                            blockedPopupPrompt = null
                            openUrlInNewTabFn(targetUrl, true)
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text("Allow Once", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                            blockedPopupPrompt = null
                        }
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                ) {
                    Text("✕", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // ShreeShield Pro Glass Customization Popup (AdGuard HostlistsRegistry + OISD + HaGeZi + uBlock + Custom URLs)
        if (showShieldSettingsDialog) {
            ShreeShieldSettingsDialog(
                palette = palette,
                onPresetApplied = { preset ->
                    val updatedSettings = when (preset) {
                        ShieldFilterPreset.MAXIMUM -> settings.copy(
                            shieldEnabled = true,
                            aggressiveAdBlock = true,
                            popupBlockEnabled = true,
                            browserBlockThirdPartyRedirects = true
                        )
                        ShieldFilterPreset.BALANCED -> settings.copy(
                            shieldEnabled = true,
                            aggressiveAdBlock = false,
                            popupBlockEnabled = true,
                            browserBlockThirdPartyRedirects = true
                        )
                        ShieldFilterPreset.CUSTOM -> settings
                    }
                    if (updatedSettings != settings) onUpdateSettings(updatedSettings)
                    scope.launch {
                        EasyListEngine.applyPreset(context, preset)
                        Toast.makeText(context, "ShreeShield set to ${preset.label}", Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { showShieldSettingsDialog = false }
            )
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
            .size(metrics.browserNavBtnHeight)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isActive,
                cornerRadius = 8.dp,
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
            modifier = Modifier.size(metrics.browserNavIconSize)
        )
    }
}
