package tv.shree.nexus.ui.screens

import android.annotation.SuppressLint
import android.view.View
import android.webkit.*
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.VirtualCursorOverlay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    settings: NexusSettingsState,
    onToggleAdBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onToggleCursor: () -> Unit
) {
    var tabs by remember { mutableStateOf(listOf(BrowserTab(title = "Google", url = "https://google.com"))) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()
    var urlInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var blockedCount by remember { mutableIntStateOf(0) }

    // Background EasyList sync with zero UI/RAM lag
    LaunchedEffect(settings.adBlockEnabled) {
        if (settings.adBlockEnabled) EasyListEngine.syncEasyListLight()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Desktop-style Tab Bar
        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF090C10)).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(tabs) { tab ->
                    Row(
                        modifier = Modifier
                            .background(
                                if (tab.id == activeTabId) Color(0xFF21262D) else Color(0xFF161B22),
                                RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                            )
                            .clickable {
                                activeTabId = tab.id
                                webViewRef?.loadUrl(tab.url)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tab.title.take(15), color = Color.White, fontSize = 12.sp)
                        if (tabs.size > 1) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "✕",
                                color = Color.Gray,
                                fontSize = 12.sp,
                                modifier = Modifier.clickable {
                                    tabs = tabs.filterNot { it.id == tab.id }
                                    if (activeTabId == tab.id) {
                                        activeTabId = tabs.first().id
                                        webViewRef?.loadUrl(tabs.first().url)
                                    }
                                }
                            )
                        }
                    }
                }
            }
            Text(
                text = "+",
                color = settings.accentColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clickable {
                        val newTab = BrowserTab()
                        tabs = tabs + newTab
                        activeTabId = newTab.id
                        webViewRef?.loadUrl(newTab.url)
                    }
                    .padding(horizontal = 10.dp, vertical = 2.dp)
            )
        }

        // Brave-style URL, EasyList Shield, Element Blocker & Cursor Bar
        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF21262D)).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(settings.accentColor),
                modifier = Modifier.weight(1f).background(Color(0xFF0D1117), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
            )
            Text(
                text = "GO",
                color = Color.Black,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(settings.accentColor, RoundedCornerShape(8.dp))
                    .clickable {
                        val formatted = if (urlInput.startsWith("http")) urlInput else "https://google.com"
                        webViewRef?.loadUrl(formatted)
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onToggleAdBlock() }.padding(4.dp)
            ) {
                VectorIcon("SHIELD", if (settings.adBlockEnabled) Color(0xFFFF5722) else Color.Gray, Modifier.size(22.dp))
                if (blockedCount > 0) {
                    Text(" $blockedCount", color = Color(0xFFFF5722), fontSize = 11.sp)
                }
            }
            Box(modifier = Modifier.clickable { onToggleElementBlock() }.padding(4.dp)) {
                VectorIcon("BLOCK", if (settings.elementBlockMode) settings.accentColor else Color.Gray, Modifier.size(22.dp))
            }
            Box(modifier = Modifier.clickable { onToggleCursor() }.padding(4.dp)) {
                VectorIcon("CURSOR", if (settings.virtualCursorEnabled) settings.accentColor else Color.Gray, Modifier.size(22.dp))
            }
        }

        // Hardware Accelerated WebView + Virtual Cursor
        VirtualCursorOverlay(
            enabled = settings.virtualCursorEnabled,
            cursorSpeed = settings.cursorSpeed,
            accentColor = settings.accentColor,
            webView = webViewRef
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        this.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                            userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36"
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                if (settings.adBlockEnabled && EasyListEngine.isBlocked(request?.url?.host)) {
                                    blockedCount++
                                    return EasyListEngine.emptyResponse()
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                tabs = tabs.map { if (it.id == activeTabId) it.copy(title = view?.title ?: "Web", url = url ?: it.url) else it }
                                if (settings.adBlockEnabled || settings.elementBlockMode) {
                                    view?.evaluateJavascript(EasyListEngine.getBlockerScript(settings.elementBlockMode), null)
                                }
                            }
                        }
                        loadUrl(activeTab.url)
                        webViewRef = this
                    }
                },
                update = { view ->
                    if (settings.adBlockEnabled || settings.elementBlockMode) {
                        view.evaluateJavascript(EasyListEngine.getBlockerScript(settings.elementBlockMode), null)
                    }
                }
            )
        }
    }
}
