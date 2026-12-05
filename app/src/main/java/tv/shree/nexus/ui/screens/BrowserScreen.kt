package tv.shree.nexus.ui.screens

import android.annotation.SuppressLint
import android.webkit.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.NexusSettingsState
import java.io.ByteArrayInputStream

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    settings: NexusSettingsState,
    onToggleAdBlock: () -> Unit,
    onToggleElementBlock: () -> Unit
) {
    var tabs by remember { mutableStateOf(listOf(BrowserTab(title = "Google", url = "https://google.com"))) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.first()
    var urlInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val adHosts = remember { setOf("doubleclick.net", "googlesyndication.com", "https://google.com", "https://youtube.com") }

    Column(modifier = Modifier.fillMaxSize()) {
        // Desktop-style Tab Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF090C10))
                .padding(horizontal = 8.dp, vertical = 4.dp),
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
                            .clickable { activeTabId = tab.id }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tab.title.take(15), color = Color.White, fontSize = 12.sp)
                        if (tabs.size > 1) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close Tab",
                                tint = Color.Gray,
                                modifier = Modifier.size(14.dp).clickable {
                                    tabs = tabs.filterNot { it.id == tab.id }
                                    if (activeTabId == tab.id) activeTabId = tabs.first().id
                                }
                            )
                        }
                    }
                }
            }
            IconButton(onClick = {
                val newTab = BrowserTab()
                tabs = tabs + newTab
                activeTabId = newTab.id
            }) {
                Icon(Icons.Default.Add, contentDescription = "New Tab", tint = settings.accentColor)
            }
        }

        // Brave-style URL & Shield Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF21262D))
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(settings.accentColor),
                modifier = Modifier
                    .weight(1f)
                    .background(Color(0xFF0D1117), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "GO",
                color = Color.Black,
                modifier = Modifier
                    .background(settings.accentColor, RoundedCornerShape(8.dp))
                    .clickable {
                        val formatted = if (urlInput.startsWith("http")) urlInput else "https://google.com"
                        webViewRef?.loadUrl(formatted)
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            IconButton(onClick = onToggleAdBlock) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = "AdBlock",
                    tint = if (settings.adBlockEnabled) Color(0xFFFF5722) else Color.Gray
                )
            }
            IconButton(onClick = onToggleElementBlock) {
                Icon(
                    Icons.Default.Block,
                    contentDescription = "Element Blocker",
                    tint = if (settings.elementBlockMode) settings.accentColor else Color.Gray
                )
            }
        }

        // WebView Engine
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36"
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val host = request?.url?.host ?: ""
                            if (adHosts.any { host.contains(it) }) {
                                return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            tabs = tabs.map { if (it.id == activeTabId) it.copy(title = view?.title ?: "Web", url = url ?: it.url) else it }
                        }
                    }
                    loadUrl(activeTab.url)
                    webViewRef = this
                }
            },
            update = { webView ->
                // Inject JS Element Blocker when active
                if (settings.elementBlockMode) {
                    webView.evaluateJavascript(
                        """
                        document.addEventListener('click', function(e) {
                            e.preventDefault();
                            e.stopPropagation();
                            e.target.style.display = 'none';
                        }, true);
                        """.trimIndent(), null
                    )
                }
            }
        )
    }
}
