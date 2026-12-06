package tv.shree.nexus.ui.screens

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.view.View
import android.webkit.*
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.engine.MediaSnifferEngine
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.BraveRightDrawer
import tv.shree.nexus.ui.components.VirtualCursorOverlay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    settings: NexusSettingsState,
    onToggleAdBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onToggleCursor: () -> Unit,
    onPlayStreamInPlayer: (String, String) -> Unit,
    onBookmarkStream: (String, String) -> Unit
) {
    val context = LocalContext.current
    var tabs by remember { mutableStateOf(listOf(BrowserTab(title = "Brave Search", url = "https://brave.com"))) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()
    var urlInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var blockedCount by remember { mutableIntStateOf(0) }
    var detectedMedia by remember { mutableStateOf<List<DetectedMedia>>(emptyList()) }
    var showRightDrawer by remember { mutableStateOf(false) }

    val quickBookmarks = remember {
        listOf(
            "Brave" to "https://brave.com",
            "YouTube" to "https://youtube.com",
            "Archive" to "https://archive.org",
            "Plex" to "https://plex.tv"
        )
    }

    LaunchedEffect(settings.adBlockEnabled) {
        if (settings.adBlockEnabled) EasyListEngine.syncEasyListLight()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Desktop Brave Tab Strip
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF0B0E14)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(tabs) { tab ->
                        val isActive = tab.id == activeTabId
                        Row(
                            modifier = Modifier
                                .background(if (isActive) Color(0xFF232730) else Color(0xFF141820), RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                .clickable { activeTabId = tab.id; webViewRef?.loadUrl(tab.url) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(tab.title.take(16), color = if (isActive) Color.White else Color.Gray, fontSize = 12.sp)
                            if (tabs.size > 1) {
                                Spacer(Modifier.width(8.dp))
                                Text("✕", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.clickable {
                                    tabs = tabs.filterNot { it.id == tab.id }
                                    if (activeTabId == tab.id) {
                                        activeTabId = tabs.first().id
                                        webViewRef?.loadUrl(tabs.first().url)
                                    }
                                })
                            }
                        }
                    }
                }
                Text(" + ", color = Color(0xFFFF5500), fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable {
                    val newTab = BrowserTab(url = "https://brave.com")
                    tabs = tabs + newTab
                    activeTabId = newTab.id
                    webViewRef?.loadUrl(newTab.url)
                })
            }
            // 2. Brave Navigation, Omnibox & Shield Bar
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF232730)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NavBtn("◀") { if (webViewRef?.canGoBack() == true) webViewRef?.goBack() }
                NavBtn("▶") { if (webViewRef?.canGoForward() == true) webViewRef?.goForward() }
                NavBtn("↻") { webViewRef?.reload() }

                BasicTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(Color(0xFFFF5500)),
                    modifier = Modifier.weight(1f).background(Color(0xFF11151C), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 7.dp)
                )
                Text("GO", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier
                    .background(Color(0xFFFF5500), RoundedCornerShape(14.dp))
                    .clickable {
                        val target = if (urlInput.startsWith("http")) urlInput else "https://brave.com"
                        webViewRef?.loadUrl(target)
                    }.padding(horizontal = 12.dp, vertical = 6.dp))

                Text("🦁 $blockedCount", color = if (settings.adBlockEnabled) Color(0xFFFF5500) else Color.Gray, fontSize = 12.sp,
                    modifier = Modifier.background(Color(0xFF11151C), RoundedCornerShape(8.dp)).clickable { showRightDrawer = !showRightDrawer }.padding(horizontal = 8.dp, vertical = 5.dp))

                Text("🎬 ${detectedMedia.size}", color = if (detectedMedia.isNotEmpty()) Color(0xFF00E5FF) else Color.Gray, fontSize = 12.sp,
                    modifier = Modifier.background(Color(0xFF11151C), RoundedCornerShape(8.dp)).clickable { showRightDrawer = !showRightDrawer }.padding(horizontal = 8.dp, vertical = 5.dp))

                NavBtn(if (settings.virtualCursorEnabled) "🖱️" else "🚫") { onToggleCursor() }
            }

            // 3. Brave Bookmarks Bar
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF1B1F27)).padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                quickBookmarks.forEach { (name, link) ->
                    Text("★ $name", color = Color.LightGray, fontSize = 11.sp, modifier = Modifier.clickable { webViewRef?.loadUrl(link) })
                }
            }

            // 4. WebView + Virtual Mouse Cursor
            VirtualCursorOverlay(settings.virtualCursorEnabled, settings.cursorSpeed, settings.accentColor, webViewRef) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setLayerType(View.LAYER_TYPE_HARDWARE, null)
                            this.settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36"
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString() ?: ""
                                    if (settings.adBlockEnabled && EasyListEngine.isBlocked(request?.url?.host)) {
                                        blockedCount++
                                        return EasyListEngine.emptyResponse()
                                    }
                                    MediaSnifferEngine.detectFromUrl(reqUrl, activeTab.title)?.let { media ->
                                        if (detectedMedia.none { it.url == media.url }) {
                                            detectedMedia = (listOf(media) + detectedMedia).take(10)
                                        }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    tabs = tabs.map { if (it.id == activeTabId) it.copy(title = view?.title ?: "Web", url = url ?: it.url) else it }
                                    view?.evaluateJavascript(EasyListEngine.getBlockerScript(settings.elementBlockMode), null)
                                    view?.evaluateJavascript(MediaSnifferEngine.getDomVideoExtractorJs()) { raw ->
                                        raw?.trim('"')?.split("|")?.filter { it.startsWith("http") }?.forEach { vUrl ->
                                            if (detectedMedia.none { it.url == vUrl }) {
                                                detectedMedia = (listOf(DetectedMedia(vUrl, view.title ?: "Web Video", "STREAM")) + detectedMedia).take(10)
                                            }
                                        }
                                    }
                                }
                            }
                            loadUrl(activeTab.url)
                            webViewRef = this
                        }
                    }
                )
            }
        }

        // Right-Side Brave Shield & IDM Sniffer Drawer
        if (showRightDrawer) {
            Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                BraveRightDrawer(
                    settings = settings,
                    blockedCount = blockedCount,
                    detectedMediaList = detectedMedia,
                    onToggleAdBlock = onToggleAdBlock,
                    onToggleElementBlock = onToggleElementBlock,
                    onPlayStream = { onPlayStreamInPlayer(it.url, it.title) },
                    onBookmarkStream = {
                        onBookmarkStream(it.url, it.title)
                        Toast.makeText(context, "Saved to Video Player -> Network Streams!", Toast.LENGTH_SHORT).show()
                    },
                    onDownloadStream = { media ->
                        val req = DownloadManager.Request(Uri.parse(media.url))
                            .setTitle(media.title)
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "ShreeNexus_${System.currentTimeMillis()}.mp4")
                        (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                        Toast.makeText(context, "Download Started...", Toast.LENGTH_SHORT).show()
                    },
                    onClose = { showRightDrawer = false }
                )
            }
        }
    }
}

@Composable
private fun NavBtn(label: String, onClick: () -> Unit) {
    Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.clickable { onClick() }.padding(horizontal = 6.dp, vertical = 4.dp))
}
