package tv.shree.nexus.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusDialogProperties
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.cinemaCircleFocusable
import tv.shree.nexus.ui.components.cinemaDialogSurface
import tv.shree.nexus.ui.components.nexusDialogSafePadding
import tv.shree.nexus.ui.components.tvFocusDirections
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class PhoneQrPayload(
    val actionType: String = "open_url",
    val url: String = "",
    val query: String = "",
    val text: String = "",
    val submitAfterFill: Boolean = false,
    val title: String = "",
    val sourceType: String = "m3u",
    val name: String = "",
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
    val useVpn: Boolean = false
)

enum class QrRemoteInputMode {
    BROWSER_URL,
    BROWSER_QUICK_SITE,
    LIVE_TV_PLAYLIST,
    YOUTUBE_SEARCH,
    TEXT_INPUT
}

/**
 * Ephemeral on-LAN HTTP companion server letting a user scan a TV QR code with any phone camera
 * and push URLs, Quick Sites, M3U playlists, Xtream logins, or universal text-field input straight to the TV.
 */
class TvPhoneBridgeServer(
    private val mode: QrRemoteInputMode,
    private val quickSites: List<BrowserBookmark> = emptyList(),
    private val fieldLabel: String = "",
    private val fieldHint: String = "",
    private val initialText: String = "",
    private val singleLine: Boolean = true,
    private val onReceived: (PhoneQrPayload) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var clientPool: ExecutorService? = null
    private val sessionToken = UUID.randomUUID().toString().replace("-", "").take(6)

    @Volatile
    var activeUrl: String? = null
        private set

    // Start ephemeral LAN HTTP companion server with bounded 4-thread worker pool
    fun start(context: Context): String? {
        stop()
        val lanIp = discoverLanIpv4(context) ?: return null
        return runCatching {
            val sock = ServerSocket(0).apply { reuseAddress = true }
            val pool = Executors.newFixedThreadPool(4) { r ->
                Thread(r, "ShreeNexus-PhoneClient").apply { isDaemon = true }
            }
            serverSocket = sock
            clientPool = pool
            running.set(true)
            val url = "http://$lanIp:${sock.localPort}/q/$sessionToken"
            activeUrl = url

            acceptThread = Thread {
                while (running.get() && !sock.isClosed) {
                    val client = runCatching { sock.accept() }.getOrNull() ?: break
                    if (!running.get() || pool.isShutdown) {
                        runCatching { client.close() }
                        break
                    }
                    runCatching {
                        pool.execute { handleClient(client) }
                    }.onFailure {
                        runCatching { client.close() }
                    }
                }
            }.apply {
                name = "ShreeNexus-PhoneBridge"
                isDaemon = true
                start()
            }
            url
        }.getOrNull()
    }

    // Stop listener socket and immediately shut down worker threads
    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        runCatching { clientPool?.shutdownNow() }
        serverSocket = null
        clientPool = null
        acceptThread = null
        activeUrl = null
    }

    private fun handleClient(socket: Socket) {
        runCatching {
            socket.soTimeout = 10_000
            socket.use { client ->
                val input = BufferedInputStream(client.getInputStream())
                val headerBytes = ByteArrayOutputStream()
                var matched = 0
                while (headerBytes.size() < 16384) {
                    val b = input.read()
                    if (b == -1) break
                    headerBytes.write(b)
                    matched = when {
                        (matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
                        (matched == 1 || matched == 3) && b == '\n'.code -> matched + 1
                        b == '\r'.code -> 1
                        else -> 0
                    }
                    if (matched == 4) break
                }
                val headerStr = headerBytes.toString(StandardCharsets.UTF_8.name())
                val lines = headerStr.split("\r\n")
                val requestLine = lines.firstOrNull().orEmpty()
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0)?.uppercase().orEmpty()
                val rawPath = parts.getOrNull(1)?.substringBefore("?").orEmpty()
                val contentLen = lines
                    .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                    ?.substringAfter(":")
                    ?.trim()
                    ?.toIntOrNull()
                    ?.coerceIn(0, 65536)
                    ?: 0

                val bodyStr = if (contentLen > 0) {
                    val buf = ByteArray(contentLen)
                    var readTotal = 0
                    while (readTotal < contentLen) {
                        val n = input.read(buf, readTotal, contentLen - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    String(buf, 0, readTotal, StandardCharsets.UTF_8)
                } else {
                    ""
                }

                // Enforce ephemeral QR sessionToken on both companion form and form submission routes
                val validFormPath = "/q/$sessionToken"
                val validSubmitPath = "/submit/$sessionToken"
                val isFormRoute = method == "GET" && rawPath == validFormPath
                val isSubmitRoute = method == "POST" && rawPath == validSubmitPath

                when {
                    isSubmitRoute -> {
                        val form = parseFormUrlEncoded(bodyStr)
                        val actionType = form["actionType"].orEmpty().ifBlank {
                            when (mode) {
                                QrRemoteInputMode.BROWSER_QUICK_SITE -> "add_quick_site"
                                QrRemoteInputMode.TEXT_INPUT -> "text_input"
                                else -> "open_url"
                            }
                        }
                        val submitMode = form["submitMode"].orEmpty()
                        val rawText = form["text"] ?: form["url"] ?: form["query"].orEmpty()
                        val payload = PhoneQrPayload(
                            actionType = actionType,
                            url = form["url"].orEmpty().trim(),
                            query = form["query"].orEmpty().trim(),
                            text = rawText,
                            submitAfterFill = submitMode.equals("submit", ignoreCase = true) || actionType == "submit_text",
                            title = form["title"].orEmpty().trim(),
                            sourceType = form["sourceType"].orEmpty().ifBlank { "m3u" },
                            name = form["name"].orEmpty().trim(),
                            username = form["username"].orEmpty().trim(),
                            password = form["password"].orEmpty().trim(),
                            epgUrl = form["epgUrl"].orEmpty().trim(),
                            useVpn = form["useVpn"].equals("true", ignoreCase = true) || form["useVpn"] == "on"
                        )
                        // Dispatch callback on Android Main Thread so Compose state mutations are always safe
                        mainHandler.post { onReceived(payload) }
                        writeHttpResponse(client, 200, "text/html; charset=utf-8", renderSuccessHtml())
                    }
                    isFormRoute -> {
                        writeHttpResponse(client, 200, "text/html; charset=utf-8", renderCompanionHtml())
                    }
                    rawPath == "/favicon.ico" -> {
                        writeHttpResponse(client, 204, "image/x-icon", "")
                    }
                    else -> {
                        writeHttpResponse(
                            client,
                            403,
                            "text/plain; charset=utf-8",
                            "Invalid or expired QR session token. Rescan the QR code on your TV."
                        )
                    }
                }
            }
        }
    }

    private fun parseFormUrlEncoded(body: String): Map<String, String> {
        if (body.isBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        body.split("&").forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault("")
                val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
                if (key.isNotBlank()) result[key] = value
            }
        }
        return result
    }

    private fun writeHttpResponse(socket: Socket, code: Int, contentType: String, body: String) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val statusText = when (code) {
            200 -> "200 OK"
            204 -> "204 No Content"
            403 -> "403 Forbidden"
            else -> "$code Error"
        }
        val headers = buildString {
            append("HTTP/1.1 $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Cache-Control: no-store, max-age=0\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        socket.getOutputStream().apply {
            write(headers)
            if (bodyBytes.isNotEmpty()) write(bodyBytes)
            flush()
        }
    }

    private fun escapeHtml(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    private fun renderCompanionHtml(): String {
        val isPlaylist = mode == QrRemoteInputMode.LIVE_TV_PLAYLIST
        val isYouTube = mode == QrRemoteInputMode.YOUTUBE_SEARCH
        val isTextInput = mode == QrRemoteInputMode.TEXT_INPUT
        val pageTitle = when (mode) {
            QrRemoteInputMode.LIVE_TV_PLAYLIST -> "Live TV Playlist Setup"
            QrRemoteInputMode.BROWSER_QUICK_SITE -> "Pin Quick Site to TV"
            QrRemoteInputMode.BROWSER_URL -> "ShreeSurf TV Companion"
            QrRemoteInputMode.YOUTUBE_SEARCH -> "YourTube TV Companion"
            QrRemoteInputMode.TEXT_INPUT -> fieldLabel.ifBlank { "Phone Remote Keyboard" }
        }
        val subtitle = when (mode) {
            QrRemoteInputMode.LIVE_TV_PLAYLIST -> "Send any M3U playlist link or Xtream Codes directly to ShreeNexus TV."
            QrRemoteInputMode.BROWSER_QUICK_SITE -> "Enter site title and URL to pin to your TV Quick Sites."
            QrRemoteInputMode.BROWSER_URL -> "Search, open websites, or launch Quick Sites on your TV."
            QrRemoteInputMode.YOUTUBE_SEARCH -> "Search videos, paste a video link, or type a @channel handle."
            QrRemoteInputMode.TEXT_INPUT -> "Type or paste directly into the active ShreeNexus TV text box."
        }
        val defaultMode = if (mode == QrRemoteInputMode.BROWSER_QUICK_SITE) "add_quick_site" else "open_url"

        val submitAction = "/submit/$sessionToken"
        val quickChips = if (!isPlaylist && !isTextInput && quickSites.isNotEmpty()) {
            quickSites.take(24).joinToString("") { bm ->
                val safeTitle = escapeHtml(bm.title)
                val safeUrl = escapeHtml(bm.url)
                val vpnLabel = if (bm.useVpn) " (VPN)" else ""
                """
                <form method="POST" action="$submitAction" style="margin:0;display:inline-block;">
                  <input type="hidden" name="actionType" value="open_url" />
                  <input type="hidden" name="url" value="$safeUrl" />
                  <input type="hidden" name="useVpn" value="${bm.useVpn}" />
                  <button type="submit" class="chip">$safeTitle$vpnLabel</button>
                </form>
                """.trimIndent()
            }
        } else {
            ""
        }

        val bodyBlock = if (isTextInput) {
            val safeLabel = escapeHtml(fieldLabel.ifBlank { "Text Input" })
            val safeHint = escapeHtml(fieldHint.ifBlank { "Type or paste text here..." })
            val safeInitial = escapeHtml(initialText)
            val inputField = if (singleLine) {
                """<input name="text" type="text" autofocus value="$safeInitial" placeholder="$safeHint" />"""
            } else {
                """<textarea name="text" rows="4" autofocus placeholder="$safeHint" style="width:100%;padding:12px;border-radius:10px;border:1px solid #2a4c44;background:#071311;color:#fff;font-size:15px;">$safeInitial</textarea>"""
            }
            """
            <form method="POST" action="$submitAction">
              <input type="hidden" name="actionType" value="text_input" />
              <label>$safeLabel</label>
              $inputField
              <div style="display:flex;gap:10px;margin-top:16px;">
                <button type="submit" name="submitMode" value="fill" style="margin-top:0;flex:1;background:#132c26;color:#f0fdfa;border:1px solid #2a4c44;">Fill Field</button>
                <button type="submit" name="submitMode" value="submit" style="margin-top:0;flex:1;">Send &amp; Submit</button>
              </div>
            </form>
            """.trimIndent()
        } else if (isPlaylist) {
            """
            <form method="POST" action="$submitAction">
              <input type="hidden" name="actionType" value="playlist" />
              <label>Source Type</label>
              <select name="sourceType" id="stype" onchange="toggleXtream()">
                <option value="m3u">M3U / M3U8 Remote URL</option>
                <option value="xtream">Xtream Codes Login</option>
              </select>
              <label>Playlist Name</label>
              <input name="name" type="text" placeholder="e.g. Telugu Live TV" />
              <label>Playlist / Portal Server URL</label>
              <input name="url" type="url" required placeholder="https://.../playlist.m3u or http://host:port" />
              <div id="xtreamFields" style="display:none;">
                <label>Xtream Username</label>
                <input name="username" type="text" placeholder="Username" />
                <label>Xtream Password</label>
                <input name="password" type="text" placeholder="Password" />
              </div>
              <label>Optional XMLTV EPG URL</label>
              <input name="epgUrl" type="url" placeholder="https://.../epg.xml.gz" />
              <button type="submit">Send Playlist to TV</button>
            </form>
            <script>
              function toggleXtream() {
                var v = document.getElementById('stype').value;
                document.getElementById('xtreamFields').style.display = (v === 'xtream') ? 'block' : 'none';
              }
            </script>
            """.trimIndent()
        } else if (isYouTube) {
            """
            <form method="POST" action="$submitAction">
              <input type="hidden" name="actionType" value="open_url" />
              <label>Search Query, Video URL, or @Channel Handle</label>
              <input name="url" type="text" required autofocus placeholder="e.g. Telugu trailers, https://youtu.be/..., or @MKBHD" />
              <button type="submit">Send to TV YourTube Hub</button>
            </form>
            """.trimIndent()
        } else {
            """
            <div class="tabs">
              <button type="button" id="tOpen" class="tabBtn" onclick="setMode('open_url')">Open / Search</button>
              <button type="button" id="tPin" class="tabBtn" onclick="setMode('add_quick_site')">+ Pin Quick Site</button>
            </div>
            <form method="POST" action="$submitAction">
              <input type="hidden" name="actionType" id="actionType" value="$defaultMode" />
              <div id="titleWrap">
                <label>Site Name</label>
                <input name="title" type="text" placeholder="e.g. Movies Hub" />
              </div>
              <label>Website URL or Search Query</label>
              <input name="url" type="text" required autofocus placeholder="Type search words or paste https://..." />
              <label class="rowCheck">
                <input type="checkbox" name="useVpn" value="true" style="width:auto;margin:0 8px 0 0;" />
                <span>Route via ShreeVPN Pro</span>
              </label>
              <button type="submit" id="submitBtn">Send to TV</button>
            </form>
            ${if (quickChips.isNotEmpty()) "<div class='qbox'><div class='qtitle'>Saved Quick Sites (1-Tap TV Open)</div><div class='chips'>$quickChips</div></div>" else ""}
            <script>
              function setMode(m) {
                document.getElementById('actionType').value = m;
                var isPin = (m === 'add_quick_site');
                document.getElementById('titleWrap').style.display = isPin ? 'block' : 'none';
                document.getElementById('submitBtn').innerText = isPin ? 'Pin Site to TV Speed Dial' : 'Open / Search on TV';
                document.getElementById('tOpen').className = isPin ? 'tabBtn' : 'tabBtn active';
                document.getElementById('tPin').className = isPin ? 'tabBtn active' : 'tabBtn';
              }
              setMode('$defaultMode');
            </script>
            """.trimIndent()
        }

        return """
        <!doctype html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width,initial-scale=1" />
          <title>$pageTitle - ShreeNexus TV</title>
          <style>
            * { box-sizing: border-box; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; }
            body { margin: 0; padding: 20px 14px; background: #071311; color: #f0fdfa; }
            .card { max-width: 480px; margin: 0 auto; background: #0e1e1b; border: 1px solid #1e3b35; border-radius: 16px; padding: 20px; }
            h2 { margin: 0 0 6px; font-size: 20px; color: #34d399; }
            p.sub { margin: 0 0 14px; font-size: 13px; color: #94a3b8; line-height: 1.45; }
            .tabs { display: flex; gap: 8px; margin-bottom: 12px; }
            .tabBtn { flex: 1; padding: 10px 8px; border-radius: 10px; border: 1px solid #264840; background: #071311; color: #cbd5e1; font-weight: 700; font-size: 13px; }
            .tabBtn.active { background: #10b981; color: #052e16; border-color: #34d399; }
            label { display: block; font-size: 12px; font-weight: 600; color: #cbd5e1; margin: 12px 0 6px; }
            .rowCheck { display: flex; align-items: center; margin-top: 12px; font-size: 13px; }
            input, select { width: 100%; padding: 12px; border-radius: 10px; border: 1px solid #2a4c44; background: #071311; color: #fff; font-size: 15px; }
            button[type="submit"] { width: 100%; margin-top: 16px; padding: 14px; border: 0; border-radius: 12px; background: #10b981; color: #052e16; font-size: 15px; font-weight: 800; }
            .qbox { margin-top: 18px; padding-top: 12px; border-top: 1px solid #1e3b35; }
            .qtitle { font-size: 11px; text-transform: uppercase; letter-spacing: 0.6px; color: #94a3b8; font-weight: 700; margin-bottom: 8px; }
            .chips { display: flex; flex-wrap: wrap; gap: 8px; }
            .chip { width: auto; margin-top: 0; padding: 8px 12px; border-radius: 999px; background: #132c26; color: #e2e8f0; border: 1px solid #264d44; font-size: 13px; font-weight: 600; }
          </style>
        </head>
        <body>
          <div class="card">
            <h2>$pageTitle</h2>
            <p class="sub">$subtitle</p>
            $bodyBlock
          </div>
        </body>
        </html>
        """.trimIndent()
    }

    private fun renderSuccessHtml(): String = """
    <!doctype html>
    <html>
    <head>
      <meta name="viewport" content="width=device-width,initial-scale=1" />
      <title>Sent to TV</title>
      <style>
        body { margin: 0; padding: 36px 16px; background: #071311; color: #f0fdfa; font-family: sans-serif; text-align: center; }
        .card { max-width: 420px; margin: 0 auto; background: #0e1e1b; border: 1px solid #34d399; border-radius: 16px; padding: 26px 18px; }
        h2 { color: #34d399; margin: 0 0 8px; }
        a { display: inline-block; margin-top: 14px; color: #34d399; font-weight: 700; text-decoration: none; }
      </style>
    </head>
    <body>
      <div class="card">
        <h2>Sent to ShreeNexus TV</h2>
        <p>Your TV received it immediately. Look at your TV screen now.</p>
        <a href="javascript:history.back()">Send Another</a>
      </div>
    </body>
    </html>
    """.trimIndent()

    companion object {
        // Delegate VPN-safe LAN IPv4 discovery to shared NexusHttpUtils
        fun discoverLanIpv4(context: Context? = null): String? = NexusHttpUtils.discoverLanIpv4(context)
    }
}

@Composable
fun TvQrRemoteInputDialog(
    mode: QrRemoteInputMode,
    palette: NexusPalette,
    quickSites: List<BrowserBookmark> = emptyList(),
    fieldLabel: String = "",
    fieldHint: String = "",
    initialText: String = "",
    singleLine: Boolean = true,
    onReceived: (PhoneQrPayload) -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val latestOnReceived by rememberUpdatedState(onReceived)
    var lanUrl by remember { mutableStateOf<String?>(null) }
    var serverFailed by remember { mutableStateOf(false) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    val server = remember(mode, quickSites, fieldLabel, fieldHint, initialText, singleLine, refreshNonce) {
        TvPhoneBridgeServer(
            mode = mode,
            quickSites = quickSites,
            fieldLabel = fieldLabel,
            fieldHint = fieldHint,
            initialText = initialText,
            singleLine = singleLine
        ) { payload ->
            latestOnReceived(payload)
        }
    }

    LaunchedEffect(server) {
        serverFailed = false
        lanUrl = null
        val url = withContext(Dispatchers.IO) { server.start(context) }
        lanUrl = url
        serverFailed = url == null
    }
    DisposableEffect(server) {
        onDispose { server.stop() }
    }

    val dialogTitle = when (mode) {
        QrRemoteInputMode.LIVE_TV_PLAYLIST -> "Scan with Phone - Live TV Setup"
        QrRemoteInputMode.BROWSER_QUICK_SITE -> "Scan with Phone - Pin Quick Site"
        QrRemoteInputMode.BROWSER_URL -> "Scan with Phone - Browser Companion"
        QrRemoteInputMode.YOUTUBE_SEARCH -> "Scan with Phone - YourTube Hub"
        QrRemoteInputMode.TEXT_INPUT ->
            if (fieldLabel.isNotBlank()) "Phone Keyboard - $fieldLabel" else "Scan with Phone to Type"
    }
    val dialogSubtitle = when (mode) {
        QrRemoteInputMode.LIVE_TV_PLAYLIST -> "Open your phone camera on the same Wi-Fi to paste an M3U URL or Xtream login."
        QrRemoteInputMode.BROWSER_QUICK_SITE -> "Open your phone camera to type a site name and URL and pin it to Quick Sites."
        QrRemoteInputMode.BROWSER_URL -> "Open your phone camera to search, open websites, or launch Quick Sites on TV."
        QrRemoteInputMode.YOUTUBE_SEARCH -> "Open your phone camera to search YourTube, send a video URL, or type a @channel."
        QrRemoteInputMode.TEXT_INPUT -> "Scan with your phone camera on the same Wi-Fi to type or paste directly into this field."
    }

    val closeFocus = remember { FocusRequester() }
    val refreshFocus = remember { FocusRequester() }
    val tokens = LocalNexusTokens.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val metrics = LocalNexusMetrics.current
        BackHandler { onDismiss() }
        TvModalFocusAnchor(focusRequester = closeFocus, enabled = true, keys = arrayOf("phoneQrDialog", mode, fieldLabel))

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC2000000))
                .tvScrimDismiss { onDismiss() }
                .nexusDialogSafePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(metrics.dialogWidthMedium)
                    .heightIn(max = metrics.dialogMaxHeight)
                    .cinemaDialogSurface(
                        palette = palette,
                        cornerRadius = tokens.radiusXl,
                        borderColor = palette.accent.copy(alpha = 0.55f)
                    )
                    .tvModalSurface(onDismiss = onDismiss)
                    .padding(metrics.dialogInnerPad),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = dialogTitle,
                        color = palette.textPrimary,
                        fontSize = metrics.headingSp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(end = tokens.spaceSm)
                    )
                    Box(
                        modifier = Modifier
                            .size(metrics.toolbarBtnHeight)
                            .focusRequester(closeFocus)
                            .tvFocusDirections(down = refreshFocus)
                            .cinemaCircleFocusable(palette.accent) { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
                    }
                }

                Text(
                    text = dialogSubtitle,
                    color = palette.textSecondary,
                    fontSize = metrics.labelSp,
                    textAlign = TextAlign.Center
                )

                val activeLanUrl = lanUrl
                when {
                    activeLanUrl != null -> {
                        TvQrCodeCard(
                            data = activeLanUrl,
                            size = metrics.qrBoxSize,
                            quietZonePadding = tokens.qrQuietZonePadding
                        )
                        Text(
                            text = activeLanUrl,
                            color = palette.accent,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(tokens.radiusSm))
                                .background(palette.accent.copy(alpha = 0.12f))
                                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs)
                        )
                    }
                    serverFailed -> {
                        Box(
                            modifier = Modifier
                                .size(metrics.qrBoxSize)
                                .clip(RoundedCornerShape(tokens.radiusLg))
                                .background(Color(0x28FFFFFF))
                                .border(metrics.hairlineWidth, palette.danger.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusLg))
                                .padding(tokens.spaceMd),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No active Wi-Fi or Ethernet LAN IP found. Connect TV and phone to the same network and tap Refresh QR.",
                                color = palette.textPrimary,
                                fontSize = metrics.labelSp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    else -> {
                        Box(modifier = Modifier.size(metrics.qrBoxSize), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = palette.accent)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(tokens.spaceMd)) {
                    Row(
                        modifier = Modifier
                            .focusRequester(refreshFocus)
                            .tvFocusDirections(up = closeFocus)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd) {
                                refreshNonce++
                            }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm))
                        Text(
                            text = "Refresh QR",
                            color = palette.textPrimary,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .tvFocusDirections(up = closeFocus, left = refreshFocus)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd) {
                                onDismiss()
                            }
                            .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Close",
                            color = palette.textSecondary,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        }
    }
}
