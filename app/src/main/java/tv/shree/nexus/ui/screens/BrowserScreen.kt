package tv.shree.nexus.ui.screens

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.engine.MediaSnifferEngine
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.BrowserVpnPanel
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.RollingSnifferContainer
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.VirtualCursorOverlay
import tv.shree.nexus.ui.components.tvGlassFocusable
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

// Standard Mobile & Desktop Chrome User-Agent strings toggleable live via the toolbar PC/Mob button
private const val MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
private const val DESKTOP_CHROME_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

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
    onToggleDesktopUa: () -> Unit,
    onToggleCursor: () -> Unit,
    onPlayStreamInPlayer: (DetectedMedia) -> Unit,
    onSaveStreamToPlayer: (DetectedMedia) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    // Real multi-tab state + persistent per-tab WebView pool (0ms tab switch, preserved scroll & history)
    var tabs by remember { mutableStateOf(listOf(BrowserTab())) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()
    val isStartPage = activeTab.url == BrowserTab.START_PAGE_URL

    val tabWebViews = remember { mutableStateMapOf<String, WebView>() }
    var webHostContainer by remember { mutableStateOf<FrameLayout?>(null) }
    val activeWebView = tabWebViews[activeTabId]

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

    // Per-tab StreamRadar captured media list & rolling drawer state
    var detectedMedia by remember { mutableStateOf<List<DetectedMedia>>(emptyList()) }
    var pageHasVideoTag by remember { mutableStateOf(false) }
    var isRightPanelExpanded by remember { mutableStateOf(false) }
    var showVpnPanel by remember { mutableStateOf(false) }
    var isSystemVpnActive by remember { mutableStateOf(BrowserVpnManager.isSystemVpnActive(context)) }
    var vpnStatusText by remember {
        mutableStateOf(
            if (settings.browserVpnEnabled) "${settings.browserVpnMode.label} active" else "ShreeVPN Off"
        )
    }
    var userDismissedSnifferOnPage by remember { mutableStateOf(false) }
    var activeRightTab by remember { mutableStateOf(RightPanelTab.STREAM_RADAR) }

    val latestSettings by rememberUpdatedState(settings)
    val latestActiveTab by rememberUpdatedState(activeTab)
    val latestActiveTabId by rememberUpdatedState(activeTabId)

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

    // Refresh toolbar Back/Forward button states from the currently active WebView
    fun syncNavButtons(wv: WebView? = tabWebViews[latestActiveTabId]) {
        canGoBack = wv?.canGoBack() == true
        canGoForward = wv?.canGoForward() == true
    }

    // Clear captured streams and dock StreamRadar cleanly whenever navigating to a new page
    fun resetSnifferForNewNavigation() {
        detectedMedia = emptyList()
        pageHasVideoTag = false
        loadErrorMessage = null
        userDismissedSnifferOnPage = false
        if (activeRightTab == RightPanelTab.STREAM_RADAR) {
            isRightPanelExpanded = false
        }
    }

    // Add a newly captured unique stream and auto-roll in StreamRadar from the right edge
    fun registerDetectedMedia(media: DetectedMedia) {
        mainHandler.post {
            if (detectedMedia.none { it.url == media.url }) {
                detectedMedia = (listOf(media) + detectedMedia).take(12)
                lifetimeStreamsCount = store.incrementTotalStreamsCaptured()
                if (!userDismissedSnifferOnPage) {
                    activeRightTab = RightPanelTab.STREAM_RADAR
                    isRightPanelExpanded = true
                }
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

    // Handle direct file download callbacks (both main WebView and target="_blank" popup WebViews)
    fun handleDownloadTrigger(
        dlUrl: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
        contentLength: Long
    ) {
        if (dlUrl.isNullOrBlank()) return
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
                    "Captured in StreamRadar — tap Play, Save, or DL",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else {
            runCatching {
                val fileName = URLUtil.guessFileName(dlUrl, contentDisposition, mimetype)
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
    }

    // JS-to-Kotlin bridge receiving sniffed media URLs, <video> detection, and picked element rules
    val jsBridge = remember {
        object {
            @JavascriptInterface
            fun onMediaFound(url: String, pageTitle: String) {
                val ua = if (latestSettings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                val media = MediaSnifferEngine.detectFromUrl(
                    url = url,
                    pageTitle = pageTitle.ifBlank { latestActiveTab.title },
                    requestHeaders = mapOf("Referer" to latestActiveTab.url, "User-Agent" to ua)
                ) ?: return
                registerDetectedMedia(media)
            }

            @JavascriptInterface
            fun onVideoElementDetected() {
                mainHandler.post { pageHasVideoTag = true }
            }

            @JavascriptInterface
            fun onElementBlocked(host: String, selector: String) {
                if (host.isNotBlank() && selector.isNotBlank()) {
                    store.addBlockedSelector(host, selector)
                    mainHandler.post {
                        customBlockVersion++
                        Toast.makeText(context, "Blocked element saved for $host", Toast.LENGTH_SHORT).show()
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
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                mediaPlaybackRequiresUserGesture = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = false
                loadWithOverviewMode = true
                useWideViewPort = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                userAgentString = if (latestSettings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
            }

            // Capture direct file & video downloads cleanly on this tab
            setDownloadListener { dlUrl, userAgent, contentDisposition, mimetype, contentLength ->
                handleDownloadTrigger(dlUrl, userAgent, contentDisposition, mimetype, contentLength)
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tabId == latestActiveTabId) {
                        pageProgress = newProgress
                    }
                }

                // Handle user-clicked target="_blank" links & JS window.open() download buttons seamlessly
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    if (!isUserGesture && latestSettings.shieldEnabled && latestSettings.popupBlockEnabled) {
                        recordBlock()
                        return false
                    }
                    val hitUrl = view?.hitTestResult?.extra
                    if (!hitUrl.isNullOrBlank() && (hitUrl.startsWith("http://") || hitUrl.startsWith("https://"))) {
                        val host = runCatching { Uri.parse(hitUrl).host }.getOrNull()
                        if (latestSettings.shieldEnabled && EasyListEngine.isStrictAdHost(host)) {
                            recordBlock()
                            return false
                        }
                        mainHandler.post { navigateInTab(tabId, hitUrl) }
                        return false
                    }
                    // Capture JS <button onclick="window.open(...)"> URLs and direct downloads via temporary WebView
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
                                if (dest.startsWith("http://") || dest.startsWith("https://")) {
                                    handledPopup = true
                                    val host = runCatching { Uri.parse(dest).host }.getOrNull()
                                    if (latestSettings.shieldEnabled && EasyListEngine.isStrictAdHost(host)) {
                                        recordBlock()
                                    } else {
                                        mainHandler.post { navigateInTab(tabId, dest) }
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
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                // Allow all user http/https clicks & download links; drop only strict third-party ad redirects
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    val scheme = uri.scheme?.lowercase().orEmpty()
                    if (scheme == "http" || scheme == "https") {
                        val isThirdPartyStrictAd = latestSettings.shieldEnabled &&
                            EasyListEngine.isStrictAdHost(uri.host) &&
                            !EasyListEngine.isSameSite(uri.host, currentHost)
                        if (isThirdPartyStrictAd) {
                            recordBlock()
                            return true
                        }
                        return false
                    }
                    // Ignore external app schemes (tg://, intent://, market://) cleanly without showing an error page
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (url.isNullOrBlank() || url == "about:blank") return
                    if (latestSettings.browserVpnEnabled && latestSettings.browserVpnBlockWebRtc) {
                        view?.evaluateJavascript(BrowserVpnManager.WEB_RTC_LEAK_GUARD_JS, null)
                    }
                    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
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

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true && tabId == latestActiveTabId) {
                        mainHandler.post {
                            loadErrorMessage = error?.description?.toString() ?: "Unable to load this page"
                        }
                    }
                }

                // Fast sub-resource filter & O(1) media pre-check (skips CookieManager IPC on images/CSS/JS!)
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString() ?: return null
                    val reqHost = request.url?.host

                    if (latestSettings.shieldEnabled &&
                        !request.isForMainFrame &&
                        EasyListEngine.isBlockedSubresource(
                            requestHost = reqHost,
                            requestUrl = reqUrl,
                            pageHost = currentHost,
                            aggressive = latestSettings.aggressiveAdBlock
                        )
                    ) {
                        recordBlock()
                        return EasyListEngine.emptyResponse()
                    }

                    // Fast O(1) check before touching CookieManager (10x faster page loads!)
                    if (MediaSnifferEngine.isPotentialMediaUrl(reqUrl)) {
                        val reqHeaders = request.requestHeaders.orEmpty().toMutableMap()
                        val cookie = CookieManager.getInstance().getCookie(reqUrl)
                        if (!cookie.isNullOrBlank() && !reqHeaders.containsKey("Cookie")) {
                            reqHeaders["Cookie"] = cookie
                        }
                        MediaSnifferEngine.detectFromUrl(
                            url = reqUrl,
                            pageTitle = latestActiveTab.title,
                            requestHeaders = reqHeaders
                        )?.let { media ->
                            registerDetectedMedia(media)
                        }
                    }

                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url.isNullOrBlank() || url == "about:blank") return
                    val finalTitle = view?.title?.takeIf { it.isNotBlank() } ?: currentHost.ifBlank { "Web" }
                    val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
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
                    if (latestSettings.browserVpnEnabled && latestSettings.browserVpnBlockWebRtc) {
                        view?.evaluateJavascript(BrowserVpnManager.WEB_RTC_LEAK_GUARD_JS, null)
                    }
                    if (latestSettings.shieldEnabled) {
                        view?.evaluateJavascript(
                            EasyListEngine.getBlockerScript(
                                interactiveElementMode = latestSettings.elementBlockMode,
                                savedSelectors = store.getBlockedSelectors(host)
                            ),
                            null
                        )
                    }
                    view?.evaluateJavascript(MediaSnifferEngine.getZeroAutoplayAndSnifferJs(), null)
                }
            }
        }
    }

    // Retrieve or lazily create the WebView for a given tab and mount it into the persistent FrameLayout
    fun getOrCreateWebView(tabId: String): WebView {
        val existing = tabWebViews[tabId]
        if (existing != null) return existing
        val created = createWebViewForTab(tabId)
        tabWebViews[tabId] = created
        webHostContainer?.addView(created)
        return created
    }

    // Navigate a specific tab cleanly to a URL, search query, or ShreeSurf Start Dashboard
    navigateInTab = { tabId, raw ->
        focusManager.clearFocus()
        val target = resolveNavigationTarget(raw)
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
            if (tabId == activeTabId) {
                urlInput = target
                currentHost = host
            }
            tabs = tabs.map {
                if (it.id == tabId) it.copy(title = host.ifBlank { target.take(20) }, url = target) else it
            }
            val wv = getOrCreateWebView(tabId)
            wv.visibility = if (isScreenActive && tabId == activeTabId) View.VISIBLE else View.GONE
            val privacyHeaders = BrowserVpnManager.privacyRequestHeaders(latestSettings.browserVpnEnabled)
            if (privacyHeaders.isNotEmpty()) {
                wv.loadUrl(target, privacyHeaders)
            } else {
                wv.loadUrl(target)
            }
        }
    }

    fun navigateTo(raw: String) = navigateInTab(activeTabId, raw)

    // Open a Speed Dial bookmark, automatically activating ShreeVPN if the bookmark has VPN enabled or Auto-VPN for Bookmarks is ON
    fun openBookmarkSmart(bookmark: BrowserBookmark) {
        val shouldAutoVpn = bookmark.useVpn || latestSettings.browserVpnAutoBookmarks
        if (shouldAutoVpn && !latestSettings.browserVpnEnabled) {
            val nextSettings = latestSettings.copy(browserVpnEnabled = true)
            onUpdateSettings(nextSettings)
            BrowserVpnManager.syncWebViewProxy(
                enabled = true,
                mode = nextSettings.browserVpnMode,
                proxyHost = nextSettings.browserVpnProxyHost,
                proxyPort = nextSettings.browserVpnProxyPort
            ) { status -> mainHandler.post { vpnStatusText = status } }
            Toast.makeText(context, "ShreeVPN auto-enabled for ${bookmark.title}", Toast.LENGTH_SHORT).show()
        }
        showVpnPanel = false
        navigateTo(bookmark.url)
    }

    // Sync EasyList background cache once when ShreeShield is active
    LaunchedEffect(settings.shieldEnabled) {
        if (settings.shieldEnabled) EasyListEngine.syncEasyListLight(context)
    }

    // Apply or clear real WebView ProxyController routing whenever ShreeVPN settings change
    LaunchedEffect(
        settings.browserVpnEnabled,
        settings.browserVpnModeId,
        settings.browserVpnProxyHost,
        settings.browserVpnProxyPort,
        isScreenActive
    ) {
        isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
        BrowserVpnManager.syncWebViewProxy(
            enabled = settings.browserVpnEnabled,
            mode = settings.browserVpnMode,
            proxyHost = settings.browserVpnProxyHost,
            proxyPort = settings.browserVpnProxyPort
        ) { status ->
            mainHandler.post { vpnStatusText = status }
        }
    }

    // Manage native WebView visibility & pause/resume when switching tabs OR switching workspace modules!
    LaunchedEffect(isScreenActive, activeTabId, isStartPage, webHostContainer, tabWebViews.size) {
        val host = webHostContainer ?: return@LaunchedEffect
        host.visibility = if (isScreenActive && !isStartPage) View.VISIBLE else View.GONE
        tabWebViews.forEach { (id, wv) ->
            if (wv.parent == null) host.addView(wv)
            val shouldShow = isScreenActive && !isStartPage && id == activeTabId
            wv.visibility = if (shouldShow) View.VISIBLE else View.GONE
            if (shouldShow) {
                wv.onResume()
            } else {
                wv.onPause()
            }
        }
        if (isScreenActive && !isStartPage) {
            val active = tabWebViews[activeTabId]
            syncNavButtons(active)
            currentHost = runCatching { Uri.parse(activeTab.url).host.orEmpty() }.getOrDefault("")
            pageProgress = active?.progress ?: 100
        } else {
            canGoBack = false
            canGoForward = false
        }
    }

    // Apply User-Agent live to all open tabs and reload active tab if on a web page
    LaunchedEffect(settings.desktopUserAgent) {
        val ua = if (settings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
        tabWebViews.values.forEach { it.settings.userAgentString = ua }
        if (!isStartPage) activeWebView?.reload()
    }

    // Toggle interactive Element Blocker JS live on the active webpage
    LaunchedEffect(settings.elementBlockMode) {
        if (!isStartPage) {
            activeWebView?.evaluateJavascript(
                EasyListEngine.getBlockerScript(
                    interactiveElementMode = settings.elementBlockMode,
                    savedSelectors = store.getBlockedSelectors(currentHost)
                ),
                null
            )
        }
    }

    // Cleanly destroy all pooled WebViews only when the app itself is disposed
    DisposableEffect(Unit) {
        onDispose {
            flushBlockedStats()
            tabWebViews.values.forEach { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.stopLoading()
                wv.destroy()
            }
            tabWebViews.clear()
        }
    }

    // Real Browser Back Button: closes VPN/right drawer -> navigates tab history back -> returns to Start Dashboard
    BackHandler(enabled = isScreenActive && (showVpnPanel || isRightPanelExpanded || !isStartPage)) {
        when {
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.rootGradient)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Compact Sleek Multi-Tab Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x3D000000))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val isActive = tab.id == activeTabId
                        // Non-nested sibling focus container: tab selector + close button are clean separate TV stops
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    brush = if (isActive) palette.glossyCardBrush(false, true)
                                    else SolidColor(Color(0x22000000))
                                )
                                .border(
                                    width = if (isActive) 1.dp else 0.6.dp,
                                    brush = palette.glossyBorderBrush(false, isActive),
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .padding(horizontal = 3.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = isActive,
                                        cornerRadius = 7.dp,
                                        borderlessWhenIdle = true
                                    ) {
                                        if (activeTabId != tab.id) {
                                            activeTabId = tab.id
                                            resetSnifferForNewNavigation()
                                        }
                                    }
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (isActive) palette.accent else palette.textMuted)
                                )
                                Text(
                                    text = tab.title.take(20),
                                    color = if (isActive) palette.textPrimary else palette.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (tabs.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = 5.dp, borderlessWhenIdle = true) {
                                            // Destroy closed tab's WebView immediately to free RAM
                                            tabWebViews.remove(tab.id)?.let { oldWv ->
                                                (oldWv.parent as? ViewGroup)?.removeView(oldWv)
                                                oldWv.stopLoading()
                                                oldWv.destroy()
                                            }
                                            val remaining = tabs.filterNot { it.id == tab.id }
                                            tabs = remaining
                                            if (activeTabId == tab.id) {
                                                activeTabId = remaining.first().id
                                                resetSnifferForNewNavigation()
                                            }
                                        }
                                        .padding(4.dp)
                                ) {
                                    VectorIcon("CLOSE", palette.textMuted, Modifier.size(9.dp))
                                }
                            }
                        }
                    }
                }

                // New Tab button (+)
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                            if (tabs.size < 6) {
                                val newTab = BrowserTab()
                                tabs = tabs + newTab
                                activeTabId = newTab.id
                                resetSnifferForNewNavigation()
                            } else {
                                Toast.makeText(context, "Max 6 tabs open for low-RAM speed", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    VectorIcon("PLUS", palette.accent, Modifier.size(13.dp))
                }
            }

            // 2. Compact Real-Browser Glossy Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x2B000000))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                GlassToolbarBtn("HOME", palette, isActive = isStartPage) {
                    navigateTo(BrowserTab.START_PAGE_URL)
                }

                // Unified Glossy Omnibox Pill
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(0x52000000))
                        .border(0.75.dp, palette.glassHairline, RoundedCornerShape(11.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    VectorIcon(
                        type = if (urlInput.startsWith("https://")) "LOCK" else "BROWSER",
                        tint = if (urlInput.startsWith("https://")) palette.accent else palette.textMuted,
                        modifier = Modifier.size(12.dp)
                    )
                    TvGlassTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = "Search ${settings.searchEngine.label} or enter URL...",
                        palette = palette,
                        fontSize = 12.sp,
                        cornerRadius = 8.dp,
                        horizontalPadding = 6.dp,
                        verticalPadding = 3.dp,
                        backgroundColor = Color.Transparent,
                        imeAction = ImeAction.Go,
                        onSubmit = { navigateTo(urlInput) },
                        modifier = Modifier.weight(1f)
                    )
                    if (urlInput.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                    urlInput = ""
                                }
                                .padding(3.dp)
                        ) {
                            VectorIcon("CLOSE", palette.textMuted, Modifier.size(10.dp))
                        }
                    }
                    if (!isStartPage) {
                        val bookmarked = bookmarks.any { it.url == activeTab.url }
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = bookmarked, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                    if (!bookmarked) {
                                        onAddBookmark(activeTab.title, activeTab.url, settings.browserVpnEnabled)
                                        Toast.makeText(
                                            context,
                                            if (settings.browserVpnEnabled) "Pinned to Speed Dial (VPN enabled)" else "Pinned to ShreeSurf Speed Dial",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                                .padding(3.dp)
                        ) {
                            VectorIcon("BOOKMARK", if (bookmarked) palette.accent else palette.textSecondary, Modifier.size(12.dp))
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            navigateTo(urlInput)
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text("Go", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }

                // ShreeVPN Privacy Tunnel Pill (Vector VPN Icon)
                val vpnGlowing = settings.browserVpnEnabled || isSystemVpnActive
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = showVpnPanel || vpnGlowing,
                            cornerRadius = 8.dp
                        ) {
                            isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                            showVpnPanel = !showVpnPanel
                            if (showVpnPanel) isRightPanelExpanded = false
                        }
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon(
                        type = "VPN",
                        tint = if (vpnGlowing) palette.accent else palette.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (vpnGlowing) "VPN" else "VPN",
                        color = if (vpnGlowing) palette.accent else palette.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // ShreeShield Counter Pill
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = isRightPanelExpanded && activeRightTab == RightPanelTab.SHREE_SHIELD,
                            cornerRadius = 8.dp
                        ) {
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.SHREE_SHIELD) {
                                isRightPanelExpanded = false
                            } else {
                                activeRightTab = RightPanelTab.SHREE_SHIELD
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon(
                        type = "SHIELD",
                        tint = if (settings.shieldEnabled) palette.accent else palette.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text("$sessionBlockedCount", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // StreamRadar Counter Pill
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = detectedMedia.isNotEmpty(),
                            cornerRadius = 8.dp
                        ) {
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.STREAM_RADAR) {
                                isRightPanelExpanded = false
                                userDismissedSnifferOnPage = true
                            } else {
                                activeRightTab = RightPanelTab.STREAM_RADAR
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VectorIcon(
                        type = "STREAM",
                        tint = if (detectedMedia.isNotEmpty()) palette.secondary else palette.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text("${detectedMedia.size}", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // Desktop / Mobile Mode Switch
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = settings.desktopUserAgent, cornerRadius = 8.dp) {
                            onToggleDesktopUa()
                        }
                        .padding(horizontal = 7.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (settings.desktopUserAgent) "PC" else "Mob",
                        color = if (settings.desktopUserAgent) palette.accent else palette.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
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
                        }
                    )
                }

                // Clean Main-Frame Load Error Overlay (with Retry & Toggle Mobile/PC UA)
                if (!isStartPage && loadErrorMessage != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.rootGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 420.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.glossyCardBrush(false, false))
                                .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(16.dp))
                                .padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Page couldn't load", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(loadErrorMessage ?: "", color = palette.textSecondary, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                            loadErrorMessage = null
                                            onToggleDesktopUa()
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        if (settings.desktopUserAgent) "Try Mobile Mode" else "Try PC Mode",
                                        color = palette.accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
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
            onToggleAggressive = onToggleAggressive,
            onTogglePopupBlock = onTogglePopupBlock,
            onToggleElementBlock = onToggleElementBlock,
            onClearCustomBlocks = {
                store.clearBlockedSelectors(currentHost)
                customBlockVersion++
                activeWebView?.reload()
            },
            onPlayStream = { media ->
                isRightPanelExpanded = false
                onPlayStreamInPlayer(media)
            },
            onSaveStream = { media ->
                onSaveStreamToPlayer(media)
                Toast.makeText(context, "Saved to Video Player -> Saved Streams", Toast.LENGTH_SHORT).show()
            },
            onDownloadStream = { media ->
                runCatching {
                    val ext = media.format.lowercase().let {
                        when (it) {
                            "hls" -> "m3u8"
                            "dash" -> "mpd"
                            "video", "stream" -> "mp4"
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

        // Floating ShreeVPN Drawer (anchored to right edge when VPN icon is tapped)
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
                onUpdateSettings = onUpdateSettings,
                onToggleBookmarkVpn = onToggleBookmarkVpn,
                onOpenBookmarkWithVpn = { bm -> openBookmarkSmart(bm) },
                onRefreshSystemVpn = {
                    isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                },
                onClose = { showVpnPanel = false }
            )
        }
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
    var newPinUseVpn by remember { mutableStateOf(true) }
    val estimatedMbSaved = "%.1f MB".format(lifetimeBlocked * 0.14f)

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
                onSubmit = { if (query.isNotBlank()) onSearchOrNavigate(query) },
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
                modifier = Modifier.weight(1f)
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

// Compact glossy browser toolbar icon button with active/dimmed tint states
@Composable
private fun GlassToolbarBtn(
    icon: String,
    palette: NexusPalette,
    isActive: Boolean = false,
    enabledTint: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .tvGlassFocusable(
                palette = palette,
                isSelected = isActive,
                cornerRadius = 8.dp,
                borderlessWhenIdle = !isActive,
                onClick = onClick
            )
            .padding(6.dp)
    ) {
        VectorIcon(
            type = icon,
            tint = when {
                isActive -> palette.accent
                enabledTint -> palette.textPrimary
                else -> palette.textMuted
            },
            modifier = Modifier.size(14.dp)
        )
    }
}
