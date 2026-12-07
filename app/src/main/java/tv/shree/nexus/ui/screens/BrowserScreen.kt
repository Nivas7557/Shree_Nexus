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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.NexusColors
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.RollingSnifferContainer
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.VirtualCursorOverlay
import tv.shree.nexus.ui.components.tvFocusable
import java.net.URLEncoder

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    settings: NexusSettingsState,
    store: NexusStore,
    onToggleAdBlock: () -> Unit,
    onTogglePopupBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onToggleCursor: () -> Unit,
    onPlayStreamInPlayer: (DetectedMedia) -> Unit,
    onSaveStreamToPlayer: (DetectedMedia) -> Unit
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var tabs by remember {
        mutableStateOf(listOf(BrowserTab(title = "Brave Search", url = "https://search.brave.com")))
    }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()

    var urlInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageProgress by remember { mutableIntStateOf(100) }
    var blockedCount by remember { mutableIntStateOf(0) }
    var currentHost by remember { mutableStateOf("search.brave.com") }
    var customBlockVersion by remember { mutableIntStateOf(0) }

    // Right-Side Rolling Video Sniffer State
    var detectedMedia by remember { mutableStateOf<List<DetectedMedia>>(emptyList()) }
    var pageHasVideoTag by remember { mutableStateOf(false) }
    var isRightPanelExpanded by remember { mutableStateOf(false) }
    var userDismissedSnifferOnPage by remember { mutableStateOf(false) }
    var activeRightTab by remember { mutableStateOf(RightPanelTab.SNIFFER) }

    // Keep latest settings accessible cleanly inside WebView callbacks without recreating WebView
    val latestSettings by rememberUpdatedState(settings)
    val latestActiveTab by rememberUpdatedState(activeTab)

    val quickBookmarks = remember {
        listOf(
            "Brave Search" to "https://search.brave.com",
            "Archive.org" to "https://archive.org",
            "Wikimedia" to "https://commons.wikimedia.org",
            "Plex Free" to "https://watch.plex.tv"
        )
    }

    val customBlockedCountForHost = remember(currentHost, customBlockVersion) {
        store.getBlockedSelectors(currentHost).size
    }

    LaunchedEffect(settings.adBlockEnabled) {
        if (settings.adBlockEnabled) EasyListEngine.syncEasyListLight(context)
    }

    // Live toggle Element Picker without reloading page
    LaunchedEffect(settings.elementBlockMode) {
        webViewRef?.evaluateJavascript(
            EasyListEngine.getBlockerScript(
                interactiveElementMode = settings.elementBlockMode,
                savedSelectors = store.getBlockedSelectors(currentHost)
            ),
            null
        )
    }

    fun resolveNavigationTarget(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://search.brave.com"
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (!trimmed.contains(" ") && trimmed.contains(".")) return "https://$trimmed"
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        return "https://search.brave.com/search?q=$encoded"
    }

    fun resetSnifferForNewNavigation() {
        detectedMedia = emptyList()
        pageHasVideoTag = false
        userDismissedSnifferOnPage = false
        if (activeRightTab == RightPanelTab.SNIFFER) {
            isRightPanelExpanded = false
        }
    }

    fun registerDetectedMedia(media: DetectedMedia) {
        mainHandler.post {
            if (detectedMedia.none { it.url == media.url }) {
                detectedMedia = (listOf(media) + detectedMedia).take(12)
                // Auto roll-in Right-Side Sniffer Banner on valid stream detection
                if (!userDismissedSnifferOnPage) {
                    activeRightTab = RightPanelTab.SNIFFER
                    isRightPanelExpanded = true
                }
            }
        }
    }

    fun navigateTo(raw: String) {
        val target = resolveNavigationTarget(raw)
        urlInput = target
        resetSnifferForNewNavigation()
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
                mainHandler.post {
                    pageHasVideoTag = true
                }
            }

            @JavascriptInterface
            fun onElementBlocked(host: String, selector: String) {
                if (host.isNotBlank() && selector.isNotBlank()) {
                    store.addBlockedSelector(host, selector)
                    mainHandler.post {
                        customBlockVersion++
                        Toast.makeText(context, "Element blocked permanently on $host", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Multi-Tab Strip (Single Playback Session — Zero In-Tab Video Playback)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NexusColors.BgRoot)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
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
                                .tvFocusable(
                                    accentColor = settings.accentColor,
                                    isSelected = isActive,
                                    cornerRadius = 8.dp,
                                    normalBg = NexusColors.BgRail,
                                    onClick = {
                                        if (activeTabId != tab.id) {
                                            activeTabId = tab.id
                                            resetSnifferForNewNavigation()
                                            webViewRef?.loadUrl(tab.url)
                                        }
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = tab.title.take(18),
                                color = if (isActive) NexusColors.TextPrimary else NexusColors.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (tabs.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .tvFocusable(accentColor = NexusColors.DangerAccent, cornerRadius = 5.dp) {
                                            val remaining = tabs.filterNot { it.id == tab.id }
                                            tabs = remaining
                                            if (activeTabId == tab.id) {
                                                activeTabId = remaining.first().id
                                                resetSnifferForNewNavigation()
                                                webViewRef?.loadUrl(remaining.first().url)
                                            }
                                        }
                                        .padding(3.dp)
                                ) {
                                    VectorIcon("CLOSE", NexusColors.TextMuted, Modifier.size(10.dp))
                                }
                            }
                        }
                    }
                }

                // New Tab Button (Capped at 6 tabs to keep TV RAM ultra-low)
                Box(
                    modifier = Modifier
                        .tvFocusable(accentColor = settings.accentColor, cornerRadius = 8.dp) {
                            if (tabs.size < 6) {
                                val newTab = BrowserTab(title = "Brave Search", url = "https://search.brave.com")
                                tabs = tabs + newTab
                                activeTabId = newTab.id
                                resetSnifferForNewNavigation()
                                webViewRef?.loadUrl(newTab.url)
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    VectorIcon("PLUS", settings.accentColor, Modifier.size(14.dp))
                }
            }

            // 2. Navigation, Omnibox, Shields & Sniffer Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NexusColors.BgCard)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ToolbarIconBtn("BACK", settings.accentColor) {
                    if (webViewRef?.canGoBack() == true) {
                        resetSnifferForNewNavigation()
                        webViewRef?.goBack()
                    }
                }
                ToolbarIconBtn("FORWARD", settings.accentColor) {
                    if (webViewRef?.canGoForward() == true) {
                        resetSnifferForNewNavigation()
                        webViewRef?.goForward()
                    }
                }
                ToolbarIconBtn("REFRESH", settings.accentColor) {
                    webViewRef?.reload()
                }

                BasicTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    textStyle = TextStyle(color = NexusColors.TextPrimary, fontSize = 13.sp),
                    cursorBrush = SolidColor(settings.accentColor),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigateTo(urlInput) }),
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusColors.BgRoot, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )

                Box(
                    modifier = Modifier
                        .tvFocusable(
                            accentColor = settings.accentColor,
                            isSelected = true,
                            cornerRadius = 8.dp
                        ) { navigateTo(urlInput) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("GO", color = NexusColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                // Brave Shields Trigger
                Row(
                    modifier = Modifier
                        .tvFocusable(
                            accentColor = settings.accentColor,
                            isSelected = isRightPanelExpanded && activeRightTab == RightPanelTab.SHIELDS,
                            cornerRadius = 8.dp
                        ) {
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.SHIELDS) {
                                isRightPanelExpanded = false
                            } else {
                                activeRightTab = RightPanelTab.SHIELDS
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon(
                        type = "SHIELD",
                        tint = if (settings.adBlockEnabled) settings.accentColor else NexusColors.TextMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Text("$blockedCount", color = NexusColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // Video Sniffer Trigger
                Row(
                    modifier = Modifier
                        .tvFocusable(
                            accentColor = NexusColors.CyanAccent,
                            isSelected = detectedMedia.isNotEmpty(),
                            cornerRadius = 8.dp
                        ) {
                            if (isRightPanelExpanded && activeRightTab == RightPanelTab.SNIFFER) {
                                isRightPanelExpanded = false
                                userDismissedSnifferOnPage = true
                            } else {
                                activeRightTab = RightPanelTab.SNIFFER
                                isRightPanelExpanded = true
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    VectorIcon(
                        type = "STREAM",
                        tint = if (detectedMedia.isNotEmpty()) NexusColors.CyanAccent else NexusColors.TextMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Text("${detectedMedia.size}", color = NexusColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // Virtual Mouse Toggle
                ToolbarIconBtn(
                    icon = "CURSOR",
                    accentColor = if (settings.virtualCursorEnabled) settings.accentColor else NexusColors.TextMuted,
                    isActive = settings.virtualCursorEnabled
                ) { onToggleCursor() }
            }

            // 3. Slim Page Loading Bar
            if (pageProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { pageProgress / 100f },
                    color = settings.accentColor,
                    trackColor = NexusColors.BgRoot,
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                )
            }

            // 4. Quick Bookmarks Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NexusColors.BgRail)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                quickBookmarks.forEach { (name, link) ->
                    Box(
                        modifier = Modifier
                            .tvFocusable(
                                accentColor = settings.accentColor,
                                cornerRadius = 6.dp,
                                normalBg = Color.Transparent
                            ) { navigateTo(link) }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(name, color = NexusColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // 5. WebView + Accelerated Virtual Cursor
            VirtualCursorOverlay(
                enabled = settings.virtualCursorEnabled,
                cursorSpeed = settings.cursorSpeed,
                accentColor = settings.accentColor,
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
                                // Enforce Zero Autoplay inside Browser tabs!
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

                                // Block spam popup windows automatically when Popup Shield is enabled
                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean {
                                    if (latestSettings.popupBlockEnabled) {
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

                                    if (latestSettings.adBlockEnabled && EasyListEngine.isBlockedHost(reqHost)) {
                                        mainHandler.post { blockedCount++ }
                                        return EasyListEngine.emptyResponse()
                                    }

                                    // Capture valid playable streams WITH request headers (Referer, User-Agent, Cookie)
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
                                    view?.evaluateJavascript(
                                        EasyListEngine.getBlockerScript(
                                            interactiveElementMode = latestSettings.elementBlockMode,
                                            savedSelectors = store.getBlockedSelectors(host)
                                        ),
                                        null
                                    )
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

        // Right-Side Rolling Video Sniffer & Brave Shields Panel
        RollingSnifferContainer(
            modifier = Modifier.align(Alignment.CenterEnd),
            isExpanded = isRightPanelExpanded,
            activeTab = activeRightTab,
            settings = settings,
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
                if (activeRightTab == RightPanelTab.SNIFFER) {
                    userDismissedSnifferOnPage = true
                }
            },
            onRescanPage = {
                webViewRef?.evaluateJavascript(MediaSnifferEngine.getZeroAutoplayAndSnifferJs(), null)
                Toast.makeText(context, "Rescanning page for valid streams...", Toast.LENGTH_SHORT).show()
            },
            onToggleAdBlock = onToggleAdBlock,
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
private fun ToolbarIconBtn(
    icon: String,
    accentColor: Color,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .tvFocusable(
                accentColor = accentColor,
                isSelected = isActive,
                cornerRadius = 8.dp,
                onClick = onClick
            )
            .padding(7.dp)
    ) {
        VectorIcon(icon, if (isActive) accentColor else NexusColors.TextPrimary, Modifier.size(15.dp))
    }
}
