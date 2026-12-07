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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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

/**
 * ShreeSurf — Original zero-copyright TV browser powered by ShreeShield & StreamRadar.
 * Zero hardcoded third-party homepages or bookmarks; zero in-tab video playback.
 */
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
    var blockedCount by remember { mutableIntStateOf(0) }
    var currentHost by remember { mutableStateOf("") }
    var customBlockVersion by remember { mutableIntStateOf(0) }

    // StreamRadar Right-Side Rolling Banner State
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

    fun resolveNavigationTarget(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return BrowserTab.START_PAGE_URL
        if (trimmed == BrowserTab.START_PAGE_URL) return BrowserTab.START_PAGE_URL
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (!trimmed.contains(" ") && trimmed.contains(".")) return "https://$trimmed"
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        return "${latestSettings.searchEngine.searchUrlPrefix}$encoded"
    }

    fun resetSnifferForNewNavigation() {
        detectedMedia = emptyList()
        pageHasVideoTag = false
        userDismissedSnifferOnPage = false
        if (activeRightTab == RightPanelTab.STREAM_RADAR) {
            isRightPanelExpanded = false
        }
    }

    fun registerDetectedMedia(media: DetectedMedia) {
        mainHandler.post {
            if (detectedMedia.none { it.url == media.url }) {
                detectedMedia = (listOf(media) + detectedMedia).take(12)
                if (!userDismissedSnifferOnPage) {
                    activeRightTab = RightPanelTab.STREAM_RADAR
                    isRightPanelExpanded = true
                }
            }
        }
    }

    fun navigateTo(raw: String) {
        val target = resolveNavigationTarget(raw)
        resetSnifferForNewNavigation()
        if (target == BrowserTab.START_PAGE_URL) {
            urlInput = ""
            currentHost = ""
            tabs = tabs.map {
                if (it.id == activeTabId) it.copy(title = "ShreeSurf Start", url = BrowserTab.START_PAGE_URL) else it
            }
            return
        }
        urlInput = target
        tabs = tabs.map {
            if (it.id == activeTabId) it.copy(url = target) else it
        }
        webViewRef?.loadUrl(target)
    }

    val jsBridge = remember {
        object {
            @JavascriptInterface
            fun onMediaFound(url: String, pageTitle: String) {
                val media = MediaSnifferEngine.detectFromUrl(
                    url = url,
                    pageTitle = pageTitle.ifBlank { latestActiveTab.title },
                    requestHeaders = mapOf(
                        "Referer" to latestActiveTab.url,
                        "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36"
                    )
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
            // 1. Sleek Glossy Tab Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x36000000))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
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
                                    cornerRadius = 9.dp,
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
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
                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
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

            // 2. Clean Glossy Navigation, Omnibox, Bookmark, ShreeShield & StreamRadar Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x22000000))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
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
                    if (!isStartPage) webViewRef?.reload()
                }

                // Dynamic Omnibox
                BasicTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigateTo(urlInput) }),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x45000000))
                                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            if (urlInput.isEmpty()) {
                                Text(
                                    text = "Search with ${settings.searchEngine.label} or enter URL...",
                                    color = palette.textMuted,
                                    fontSize = 12.sp
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                            navigateTo(urlInput)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("GO", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                // Dynamic Bookmark Current Page Button
                if (!isStartPage) {
                    val alreadyBookmarked = bookmarks.any { it.url == activeTab.url }
                    GlassToolbarBtn("BOOKMARK", palette, isActive = alreadyBookmarked) {
                        if (!alreadyBookmarked) {
                            onAddBookmark(activeTab.title, activeTab.url)
                            Toast.makeText(context, "Added to ShreeSurf Speed Dial", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                // ShreeShield Trigger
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
                    Text("$blockedCount", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // StreamRadar Trigger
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

            // 3. Native Glossy ShreeSurf Start Page OR Zero-Autoplay WebView
            if (isStartPage) {
                ShreeSurfStartDashboard(
                    palette = palette,
                    searchEngineLabel = settings.searchEngine.label,
                    shieldEnabled = settings.shieldEnabled,
                    blockedTotal = blockedCount,
                    bookmarks = bookmarks,
                    onSearchOrNavigate = { navigateTo(it) },
                    onRemoveBookmark = onRemoveBookmark
                )
            } else {
                VirtualCursorOverlay(
                    enabled = settings.virtualCursorEnabled,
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
                                this.settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    mediaPlaybackRequiresUserGesture = true
                                    setSupportMultipleWindows(true)
                                    javaScriptCanOpenWindowsAutomatically = false
                                    loadWithOverviewMode = true
                                    useWideViewPort = true
                                    userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36"
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        pageProgress = newProgress
                                    }

                                    override fun onCreateWindow(
                                        view: WebView?,
                                        isDialog: Boolean,
                                        isUserGesture: Boolean,
                                        resultMsg: Message?
                                    ): Boolean {
                                        if (latestSettings.shieldEnabled && latestSettings.popupBlockEnabled) {
                                            mainHandler.post { blockedCount++ }
                                            return false
                                        }
                                        return super.onCreateWindow(view, isDialog, isUserGesture, resultMsg)
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        val host = runCatching { Uri.parse(url.orEmpty()).host.orEmpty() }.getOrDefault("")
                                        mainHandler.post {
                                            currentHost = host
                                            if (!url.isNullOrBlank()) urlInput = url
                                            resetSnifferForNewNavigation()
                                        }
                                    }

                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): WebResourceResponse? {
                                        val reqUrl = request?.url?.toString() ?: return null
                                        val reqHost = request.url?.host

                                        if (latestSettings.shieldEnabled && EasyListEngine.isBlockedHost(reqHost)) {
                                            mainHandler.post { blockedCount++ }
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
                                        val finalUrl = url ?: latestActiveTab.url
                                        val finalTitle = view?.title?.takeIf { it.isNotBlank() } ?: "Web"
                                        val host = runCatching { Uri.parse(finalUrl).host.orEmpty() }.getOrDefault("")
                                        mainHandler.post {
                                            currentHost = host
                                            tabs = tabs.map {
                                                if (it.id == activeTabId) it.copy(title = finalTitle, url = finalUrl) else it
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

                                loadUrl(activeTab.url)
                                webViewRef = this
                            }
                        }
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
            blockedCount = blockedCount,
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
                    val ext = media.format.lowercase().let { if (it == "hls") "m3u8" else if (it == "dash") "mpd" else it }
                    val req = DownloadManager.Request(Uri.parse(media.url))
                        .setTitle(media.title)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS,
                            "ShreeNexus_${System.currentTimeMillis()}.$ext"
                        )
                    media.headers.forEach { (k, v) -> req.addRequestHeader(k, v) }
                    (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                    Toast.makeText(context, "Download started in Downloads", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Unable to download this stream URL", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

@Composable
private fun ShreeSurfStartDashboard(
    palette: NexusPalette,
    searchEngineLabel: String,
    shieldEnabled: Boolean,
    blockedTotal: Int,
    bookmarks: List<BrowserBookmark>,
    onSearchOrNavigate: (String) -> Unit,
    onRemoveBookmark: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // Brand Header + Shield Stat Pill
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "ShreeSurf",
                color = palette.textPrimary,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Text(
                text = if (shieldEnabled) {
                    "ShreeShield Active  •  $blockedTotal ads & trackers blocked  •  Zero In-Tab Autoplay"
                } else {
                    "ShreeShield Paused  •  Zero In-Tab Autoplay"
                },
                color = palette.textSecondary,
                fontSize = 12.sp
            )
        }

        // Glossy Centered Search Bar
        Row(
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.glossyCardBrush(false, false))
                .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VectorIcon("BROWSER", palette.accent, Modifier.size(18.dp))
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
                                text = "Search $searchEngineLabel or enter any website URL...",
                                color = palette.textMuted,
                                fontSize = 14.sp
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
                Text("Go", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Dynamic User Speed-Dial Bookmarks (Zero Hardcoded Sites)
        Column(
            modifier = Modifier.fillMaxWidth(0.84f).weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Your Speed Dial",
                color = palette.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )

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
                        text = "No bookmarks yet — open any site and tap the Bookmark icon in the toolbar to pin it here.",
                        color = palette.textMuted,
                        fontSize = 12.sp
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 155.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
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
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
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
