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
import android.webkit.*
import android.widget.Toast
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.engine.MediaSnifferEngine
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.RollingSnifferContainer
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.VirtualCursorOverlay
import tv.shree.nexus.ui.components.tvGlassFocusable
import java.net.URLEncoder

// Standard Mobile & Desktop Chrome User-Agent strings toggleable live via the toolbar PC/Mob button
private const val MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
private const val DESKTOP_CHROME_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

// ShreeSurf — Glossy TV browser with reliable URL & target="_blank" loading,
// ShreeShield ad/element blocking, and right-side rolling StreamRadar media capture.
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    settings: NexusSettingsState,
    palette: NexusPalette,
    store: NexusStore,
    bookmarks: List<BrowserBookmark>,
    onAddBookmark: (title: String, url: String) -> Unit,
    onRemoveBookmark: (id: String) -> Unit,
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
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var tabs by remember { mutableStateOf(listOf(BrowserTab())) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()
    val isStartPage = activeTab.url == BrowserTab.START_PAGE_URL

    var urlInput by remember(activeTab.id, activeTab.url) {
        mutableStateOf(if (isStartPage) "" else activeTab.url)
    }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageProgress by remember { mutableIntStateOf(100) }
    var sessionBlockedCount by remember { mutableIntStateOf(0) }
    var lifetimeBlockedCount by remember { mutableIntStateOf(store.getTotalBlockedCount()) }
    var lifetimeStreamsCount by remember { mutableIntStateOf(store.getTotalStreamsCaptured()) }
    var currentHost by remember { mutableStateOf("") }
    var customBlockVersion by remember { mutableIntStateOf(0) }
    var loadErrorMessage by remember { mutableStateOf<String?>(null) }

    // StreamRadar Right-Side Rolling State
    var detectedMedia by remember { mutableStateOf<List<DetectedMedia>>(emptyList()) }
    var pageHasVideoTag by remember { mutableStateOf(false) }
    var isRightPanelExpanded by remember { mutableStateOf(false) }
    var userDismissedSnifferOnPage by remember { mutableStateOf(false) }
    var activeRightTab by remember { mutableStateOf(RightPanelTab.STREAM_RADAR) }

    val latestSettings by rememberUpdatedState(settings)
    val latestActiveTab by rememberUpdatedState(activeTab)

    val customBlockedCountForHost = remember(currentHost, customBlockVersion) {
        store.getBlockedSelectors(currentHost).size
    }

    LaunchedEffect(settings.shieldEnabled) {
        if (settings.shieldEnabled) EasyListEngine.syncEasyListLight(context)
    }

    // Apply User-Agent live without losing tab state
    LaunchedEffect(settings.desktopUserAgent) {
        webViewRef?.let { wv ->
            wv.settings.userAgentString = if (settings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
            if (!isStartPage) wv.reload()
        }
    }

    LaunchedEffect(settings.elementBlockMode) {
        if (!isStartPage) {
            webViewRef?.evaluateJavascript(
                EasyListEngine.getBlockerScript(
                    interactiveElementMode = settings.elementBlockMode,
                    savedSelectors = store.getBlockedSelectors(currentHost)
                ),
                null
            )
        }
    }

    // Convert raw address-bar text into a full HTTPS URL or dynamic search-engine query
    fun resolveNavigationTarget(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == BrowserTab.START_PAGE_URL) return BrowserTab.START_PAGE_URL
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        // Handle bare domains like "youtube.com", "sub.site.org/watch?v=1", "192.168.1.5:8080"
        val looksLikeDomain = !trimmed.contains(" ") && (
            trimmed.contains(".") || trimmed.startsWith("localhost")
            )
        if (looksLikeDomain) return "https://$trimmed"
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        return "${latestSettings.searchEngine.searchUrlPrefix}$encoded"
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

    // Increment both session and persistent lifetime ShreeShield block counters on the main thread
    fun recordBlock() {
        mainHandler.post {
            sessionBlockedCount++
            lifetimeBlockedCount = store.incrementTotalBlocked(1)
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

    // Navigate the active tab to a URL, search query, or back to the ShreeSurf Start Dashboard
    fun navigateTo(raw: String) {
        val target = resolveNavigationTarget(raw)
        resetSnifferForNewNavigation()
        if (target == BrowserTab.START_PAGE_URL) {
            urlInput = ""
            currentHost = ""
            webViewRef?.stopLoading()
            tabs = tabs.map {
                if (it.id == activeTabId) it.copy(title = "ShreeSurf Start", url = BrowserTab.START_PAGE_URL) else it
            }
            return
        }
        urlInput = target
        val host = runCatching { Uri.parse(target).host.orEmpty() }.getOrDefault("")
        currentHost = host
        tabs = tabs.map {
            if (it.id == activeTabId) it.copy(title = host.ifBlank { target.take(20) }, url = target) else it
        }
        webViewRef?.loadUrl(target)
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

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Brave-Inspired Sleek Tab Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x3A000000))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val isActive = tab.id == activeTabId
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = isActive,
                                    cornerRadius = 10.dp,
                                    borderlessWhenIdle = !isActive
                                ) {
                                    if (activeTabId != tab.id) {
                                        activeTabId = tab.id
                                        resetSnifferForNewNavigation()
                                        if (tab.url != BrowserTab.START_PAGE_URL) {
                                            webViewRef?.loadUrl(tab.url)
                                        }
                                    }
                                }
                                .padding(horizontal = 11.dp, vertical = 5.dp),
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
                                text = tab.title.take(20),
                                color = if (isActive) palette.textPrimary else palette.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (tabs.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = 5.dp, borderlessWhenIdle = true) {
                                            val remaining = tabs.filterNot { it.id == tab.id }
                                            tabs = remaining
                                            if (activeTabId == tab.id) {
                                                activeTabId = remaining.first().id
                                                resetSnifferForNewNavigation()
                                                if (remaining.first().url != BrowserTab.START_PAGE_URL) {
                                                    webViewRef?.loadUrl(remaining.first().url)
                                                }
                                            }
                                        }
                                        .padding(3.dp)
                                ) {
                                    VectorIcon("CLOSE", palette.textMuted, Modifier.size(10.dp))
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                            if (tabs.size < 6) {
                                val newTab = BrowserTab()
                                tabs = tabs + newTab
                                activeTabId = newTab.id
                                resetSnifferForNewNavigation()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    VectorIcon("PLUS", palette.accent, Modifier.size(14.dp))
                }
            }

            // 2. Brave-Inspired Unified Glossy Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x26000000))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GlassToolbarBtn("BACK", palette) {
                    if (!isStartPage && webViewRef?.canGoBack() == true) {
                        resetSnifferForNewNavigation()
                        webViewRef?.goBack()
                    } else if (!isStartPage) {
                        navigateTo(BrowserTab.START_PAGE_URL)
                    }
                }
                GlassToolbarBtn("FORWARD", palette) {
                    if (!isStartPage && webViewRef?.canGoForward() == true) {
                        resetSnifferForNewNavigation()
                        webViewRef?.goForward()
                    }
                }
                GlassToolbarBtn("REFRESH", palette) {
                    if (!isStartPage) {
                        loadErrorMessage = null
                        webViewRef?.reload()
                    }
                }
                GlassToolbarBtn("HOME", palette, isActive = isStartPage) {
                    navigateTo(BrowserTab.START_PAGE_URL)
                }

                // Unified Omnibox Pill with inline Bookmark & Clear
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x4D000000))
                        .border(0.75.dp, palette.glassHairline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VectorIcon(
                        type = if (urlInput.startsWith("https://")) "LOCK" else "BROWSER",
                        tint = if (urlInput.startsWith("https://")) palette.accent else palette.textMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    BasicTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(palette.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { navigateTo(urlInput) }),
                        decorationBox = { inner ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (urlInput.isEmpty()) {
                                    Text(
                                        text = "Search ${settings.searchEngine.label} or enter URL...",
                                        color = palette.textMuted,
                                        fontSize = 12.sp
                                    )
                                }
                                inner()
                            }
                        },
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
                            VectorIcon("CLOSE", palette.textMuted, Modifier.size(11.dp))
                        }
                    }
                    if (!isStartPage) {
                        val bookmarked = bookmarks.any { it.url == activeTab.url }
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = bookmarked, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                    if (!bookmarked) {
                                        onAddBookmark(activeTab.title, activeTab.url)
                                        Toast.makeText(context, "Pinned to ShreeSurf Speed Dial", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(4.dp)
                        ) {
                            VectorIcon("BOOKMARK", if (bookmarked) palette.accent else palette.textSecondary, Modifier.size(13.dp))
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                            navigateTo(urlInput)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Go", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                // ShreeShield Status Pill
                Row(
                    modifier = Modifier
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
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon(
                        type = "SHIELD",
                        tint = if (settings.shieldEnabled) palette.accent else palette.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Text("$sessionBlockedCount", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // StreamRadar Pill
                Row(
                    modifier = Modifier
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
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon(
                        type = "STREAM",
                        tint = if (detectedMedia.isNotEmpty()) palette.secondary else palette.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Text("${detectedMedia.size}", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // Desktop / Mobile Mode Switch (fixes sites that block desktop or mobile UA)
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = settings.desktopUserAgent, cornerRadius = 9.dp) {
                            onToggleDesktopUa()
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (settings.desktopUserAgent) "PC" else "Mob",
                        color = if (settings.desktopUserAgent) palette.accent else palette.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                GlassToolbarBtn("CURSOR", palette, isActive = settings.virtualCursorEnabled) {
                    onToggleCursor()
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

            // 3. Persistent Mounted WebView + Layered ShreeSurf Start Dashboard
            // Keeping WebView mounted eliminates null-WebView bugs when navigating from Start Page!
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                VirtualCursorOverlay(
                    enabled = !isStartPage && settings.virtualCursorEnabled,
                    cursorSpeed = settings.cursorSpeed,
                    accentColor = palette.accent,
                    webView = webViewRef
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                                addJavascriptInterface(jsBridge, "ShreeBridge")
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                                this.settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    allowContentAccess = true
                                    allowFileAccess = true
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    mediaPlaybackRequiresUserGesture = true
                                    setSupportMultipleWindows(true)
                                    javaScriptCanOpenWindowsAutomatically = false
                                    loadWithOverviewMode = true
                                    useWideViewPort = true
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                    userAgentString = if (latestSettings.desktopUserAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                                }

                                // Capture direct file downloads (e.g. "Download file · 1.56 GB"):
                                // Video files roll straight into StreamRadar (Play / Save / DL); other files download via DownloadManager
                                setDownloadListener { dlUrl, userAgent, contentDisposition, mimetype, contentLength ->
                                    if (dlUrl.isNullOrBlank()) return@setDownloadListener
                                    val cookie = CookieManager.getInstance().getCookie(dlUrl).orEmpty()
                                    val headers = buildMap {
                                        if (userAgent.isNotBlank()) put("User-Agent", userAgent)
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

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        pageProgress = newProgress
                                    }

                                    // Smart Popup Filter: Allow legitimate user-clicked target="_blank" links & downloads,
                                    // while blocking non-gesture popups and strict pure-ad domains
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
                                            mainHandler.post { navigateTo(hitUrl) }
                                            return false
                                        }
                                        // Fallback: intercept target URL via temporary WebView transport and route into current tab
                                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                        val tempWebView = WebView(ctx).apply {
                                            webViewClient = object : WebViewClient() {
                                                override fun shouldOverrideUrlLoading(
                                                    v: WebView?,
                                                    req: WebResourceRequest?
                                                ): Boolean {
                                                    val dest = req?.url?.toString().orEmpty()
                                                    val host = req?.url?.host
                                                    if (dest.startsWith("http://") || dest.startsWith("https://")) {
                                                        if (latestSettings.shieldEnabled && EasyListEngine.isStrictAdHost(host)) {
                                                            recordBlock()
                                                        } else {
                                                            mainHandler.post { navigateTo(dest) }
                                                        }
                                                    }
                                                    v?.destroy()
                                                    return true
                                                }
                                            }
                                        }
                                        transport.webView = tempWebView
                                        resultMsg.sendToTarget()
                                        return true
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    // Never block legitimate user-clicked download/play links; only drop strict third-party ad redirects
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
                                            return false // Let WebView load download/play/normal http(s) URLs cleanly
                                        }
                                        // Prevent ERR_UNKNOWN_URL_SCHEME crashes on external app schemes (tg://, intent://, etc.)
                                        return true
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        if (url.isNullOrBlank() || url == "about:blank") return
                                        val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                                        mainHandler.post {
                                            loadErrorMessage = null
                                            currentHost = host
                                            urlInput = url
                                            resetSnifferForNewNavigation()
                                            tabs = tabs.map {
                                                if (it.id == activeTabId) it.copy(url = url) else it
                                            }
                                        }
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            mainHandler.post {
                                                loadErrorMessage = error?.description?.toString() ?: "Unable to load this page"
                                            }
                                        }
                                    }

                                    // Block ONLY third-party ad sub-resources (never main frame, first-party assets, or video streams)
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

                                        return super.shouldInterceptRequest(view, request)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        if (url.isNullOrBlank() || url == "about:blank") return
                                        val finalTitle = view?.title?.takeIf { it.isNotBlank() } ?: currentHost.ifBlank { "Web" }
                                        val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                                        mainHandler.post {
                                            currentHost = host
                                            tabs = tabs.map {
                                                if (it.id == activeTabId) it.copy(title = finalTitle, url = url) else it
                                            }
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

                                webViewRef = this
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
                                            webViewRef?.reload()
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

                // Brave-Inspired Glossy ShreeSurf Start Dashboard Overlay
                androidx.compose.animation.AnimatedVisibility(
                    visible = isStartPage,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(140)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    ShreeSurfStartDashboard(
                        palette = palette,
                        searchEngineLabel = settings.searchEngine.label,
                        lifetimeBlocked = lifetimeBlockedCount,
                        lifetimeStreams = lifetimeStreamsCount,
                        bookmarks = bookmarks,
                        onSearchOrNavigate = { navigateTo(it) },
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
                    webViewRef?.evaluateJavascript(MediaSnifferEngine.getZeroAutoplayAndSnifferJs(), null)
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
                webViewRef?.reload()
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
    }
}

// Glossy ShreeSurf Start Dashboard with lifetime privacy/stream stats, search bar, and Speed Dial pins
@Composable
private fun ShreeSurfStartDashboard(
    palette: NexusPalette,
    searchEngineLabel: String,
    lifetimeBlocked: Int,
    lifetimeStreams: Int,
    bookmarks: List<BrowserBookmark>,
    onSearchOrNavigate: (String) -> Unit,
    onAddBookmark: (title: String, url: String) -> Unit,
    onRemoveBookmark: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var showAddPin by remember { mutableStateOf(false) }
    var newPinTitle by remember { mutableStateOf("") }
    var newPinUrl by remember { mutableStateOf("") }
    val estimatedMbSaved = "%.1f MB".format(lifetimeBlocked * 0.14f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.rootGradient)
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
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
                .clip(RoundedCornerShape(15.dp))
                .background(palette.glossyCardBrush(false, false))
                .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(15.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VectorIcon("SHIELD", palette.accent, Modifier.size(18.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (query.isNotBlank()) onSearchOrNavigate(query)
                }),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (query.isEmpty()) {
                            Text(
                                text = "ShreeSurf  •  Search $searchEngineLabel or enter website URL...",
                                color = palette.textMuted,
                                fontSize = 13.sp
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
                        if (query.isNotBlank()) onSearchOrNavigate(query)
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text("Search", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Dynamic Speed Dial Section Header + Inline Add Site Trigger
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Speed Dial",
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                        showAddPin = !showAddPin
                    }
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                VectorIcon("PLUS", palette.accent, Modifier.size(12.dp))
                Text("Add Site", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (showAddPin) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.glossyCardBrush(false, false))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = newPinTitle,
                    onValueChange = { newPinTitle = it },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 12.sp),
                    cursorBrush = SolidColor(palette.accent),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x45000000))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            if (newPinTitle.isEmpty()) Text("Name (e.g. Movies)", color = palette.textMuted, fontSize = 12.sp)
                            inner()
                        }
                    },
                    modifier = Modifier.weight(0.4f)
                )
                BasicTextField(
                    value = newPinUrl,
                    onValueChange = { newPinUrl = it },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 12.sp),
                    cursorBrush = SolidColor(palette.accent),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x45000000))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            if (newPinUrl.isEmpty()) Text("https://example.com", color = palette.textMuted, fontSize = 12.sp)
                            inner()
                        }
                    },
                    modifier = Modifier.weight(0.6f)
                )
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            val cleanUrl = newPinUrl.trim()
                            if (cleanUrl.isNotEmpty()) {
                                val normalized = if (cleanUrl.startsWith("http")) cleanUrl else "https://$cleanUrl"
                                onAddBookmark(newPinTitle.trim().ifEmpty { cleanUrl }, normalized)
                                newPinTitle = ""
                                newPinUrl = ""
                                showAddPin = false
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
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
                    .padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Tap '+ Add Site' or bookmark any webpage to build your custom Speed Dial.",
                    color = palette.textMuted,
                    fontSize = 12.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(bookmarks, key = { it.id }) { bm ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(palette = palette, cornerRadius = 12.dp) {
                                onSearchOrNavigate(bm.url)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = bm.title.firstOrNull()?.uppercase() ?: "W",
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
                                text = runCatching { Uri.parse(bm.url).host.orEmpty() }.getOrDefault(bm.url),
                                color = palette.textMuted,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
            .clip(RoundedCornerShape(14.dp))
            .background(palette.glossyCardBrush(false, false))
            .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = value, color = valueColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(text = label, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GlassToolbarBtn(
    icon: String,
    palette: NexusPalette,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .tvGlassFocusable(
                palette = palette,
                isSelected = isActive,
                cornerRadius = 9.dp,
                borderlessWhenIdle = !isActive,
                onClick = onClick
            )
            .padding(7.dp)
    ) {
        VectorIcon(icon, if (isActive) palette.accent else palette.textPrimary, Modifier.size(15.dp))
    }
}
