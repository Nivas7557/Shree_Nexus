package tv.shree.nexus.engine

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.cinemaCircleFocusable
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.Executors

data class PhoneQrPayload(
    val url: String = "",
    val playlistType: String = "m3u_url", // "m3u_url" or "xtream"
    val playlistName: String = "",
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
    val actionType: String = "open_url", // "open_url" or "add_quick_site"
    val siteTitle: String = "",
    val useVpn: Boolean = false
)

enum class QrRemoteInputMode {
    BROWSER_URL,
    BROWSER_QUICK_SITE,
    LIVE_TV_PLAYLIST
}

/**
 * Ephemeral Zero-Dependency LAN HTTP Companion Server:
 * - Starts ONLY while the QR dialog is open and stops immediately when closed.
 * - Uses a compact URL (http://<tv-lan-ip>:<port>/q/<4char>) so the QR code stays Version 2–3
 *   with huge, crisp black modules easily scannable from 5–8 feet away on Android TV!
 */
class LanRemoteInputServer(
    private val mode: QrRemoteInputMode,
    private val onReceived: (PhoneQrPayload) -> Unit
) {
    private val token = UUID.randomUUID().toString().replace("-", "").take(4)
    private val mainHandler = Handler(Looper.getMainLooper())
    // Bounded small thread pool keeps ephemeral QR companion memory overhead minimal
    private val executor = Executors.newFixedThreadPool(3)

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null

    var lanUrl: String? = null
        private set

    fun start(): String? {
        if (running) return lanUrl
        val ip = resolveLanIpv4() ?: "192.168.1.100"
        return runCatching {
            val ss = ServerSocket(0, 50, java.net.InetAddress.getByName("0.0.0.0"))
            serverSocket = ss
            running = true
            val url = "http://$ip:${ss.localPort}/q/$token"
            lanUrl = url
            executor.execute { acceptLoop(ss) }
            url
        }.getOrNull()
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { executor.shutdownNow() }
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running && !ss.isClosed) {
            val client = runCatching { ss.accept() }.getOrNull() ?: break
            executor.execute { handleClient(client) }
        }
    }

    // Read raw HTTP request headers and exact UTF-8 byte body so non-ASCII text (e.g. Telugu) never hangs
    private fun handleClient(socket: Socket) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 10_000
                val input = BufferedInputStream(s.getInputStream(), 8192)
                val requestLine = readAsciiLine(input) ?: return
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0)?.uppercase() ?: "GET"
                val path = parts.getOrNull(1) ?: "/"

                var contentLength = 0
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }

                if (!path.contains(token)) {
                    writeHttp(s, 404, "text/plain; charset=utf-8", "ShreeNexus TV session expired.")
                    return
                }

                if (method == "POST" && path.startsWith("/submit/$token")) {
                    val targetBytes = contentLength.coerceIn(0, 64_000)
                    val bodyBytes = ByteArray(targetBytes)
                    var readTotal = 0
                    while (readTotal < targetBytes) {
                        val n = input.read(bodyBytes, readTotal, targetBytes - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    val form = parseForm(String(bodyBytes, 0, readTotal, Charsets.UTF_8))
                    val action = form["action"].orEmpty().ifBlank {
                        if (mode == QrRemoteInputMode.BROWSER_QUICK_SITE) "add_quick_site" else "open_url"
                    }
                    val submittedUrl = if (action == "add_quick_site") {
                        form["quick_url"].orEmpty().ifBlank { form["url"].orEmpty() }.trim()
                    } else {
                        form["url"].orEmpty().trim()
                    }
                    val payload = PhoneQrPayload(
                        url = submittedUrl,
                        playlistType = form["type"].orEmpty().ifBlank { "m3u_url" },
                        playlistName = form["name"].orEmpty().trim(),
                        username = form["username"].orEmpty().trim(),
                        password = form["password"].orEmpty().trim(),
                        epgUrl = form["epg"].orEmpty().trim(),
                        actionType = action,
                        siteTitle = form["site_title"].orEmpty().ifBlank { form["name"].orEmpty() }.trim(),
                        useVpn = form["use_vpn"] == "1" || form["use_vpn"].equals("true", ignoreCase = true)
                    )
                    mainHandler.post { onReceived(payload) }
                    writeHttp(s, 200, "text/html; charset=utf-8", buildSuccessHtml(action))
                } else {
                    writeHttp(s, 200, "text/html; charset=utf-8", buildCompanionHtml())
                }
            }
        }
    }

    // Read a single CRLF/LF-terminated HTTP header line directly from the raw byte stream
    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code && baos.size() < 8192) {
                baos.write(b)
            }
            b = input.read()
        }
        return baos.toString("UTF-8")
    }

    private fun parseForm(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        raw.split("&").forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault("")
                val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
                if (k.isNotBlank()) map[k] = v
            }
        }
        return map
    }

    private fun writeHttp(socket: Socket, code: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val statusText = if (code == 200) "OK" else "Not Found"
        val header = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun buildCompanionHtml(): String {
        val isPlaylist = mode == QrRemoteInputMode.LIVE_TV_PLAYLIST
        val heading = when (mode) {
            QrRemoteInputMode.LIVE_TV_PLAYLIST -> "Live TV Playlist Setup"
            QrRemoteInputMode.BROWSER_QUICK_SITE -> "Add Quick Site to TV"
            QrRemoteInputMode.BROWSER_URL -> "ShreeSurf TV Companion"
        }
        val sub = when (mode) {
            QrRemoteInputMode.LIVE_TV_PLAYLIST -> "Paste your M3U URL or Xtream Codes below and send straight to ShreeNexus TV."
            QrRemoteInputMode.BROWSER_QUICK_SITE -> "Type site name and URL to pin favorite sites to your TV Speed Dial."
            QrRemoteInputMode.BROWSER_URL -> "Search, open websites, or pin Quick Sites straight to your TV from your phone."
        }
        val formBody = if (isPlaylist) {
            """
            <div class="tabs">
              <button type="button" id="tM3u" class="tab active" onclick="setMode('m3u_url')">M3U URL</button>
              <button type="button" id="tXt" class="tab" onclick="setMode('xtream')">Xtream Codes</button>
            </div>
            <input type="hidden" id="typeField" name="type" value="m3u_url" />
            <label>Playlist Name</label>
            <input type="text" name="name" placeholder="e.g. Telugu Live TV" autocomplete="off" />
            <label id="urlLabel">M3U / M3U8 Playlist URL</label>
            <input type="url" id="urlInput" name="url" required placeholder="https://example.com/playlist.m3u" autocomplete="off" />
            <div id="xtFields" style="display:none;">
              <label>Xtream Username</label>
              <input type="text" name="username" placeholder="Username" autocomplete="off" />
              <label>Xtream Password</label>
              <input type="text" name="password" placeholder="Password" autocomplete="off" />
            </div>
            <label>Optional XMLTV EPG URL</label>
            <input type="url" name="epg" placeholder="https://example.com/epg.xml (optional)" autocomplete="off" />
            <button type="submit" class="btn">Send Playlist to TV</button>
            <script>
              function setMode(m) {
                document.getElementById('typeField').value = m;
                document.getElementById('tM3u').className = m === 'm3u_url' ? 'tab active' : 'tab';
                document.getElementById('tXt').className = m === 'xtream' ? 'tab active' : 'tab';
                document.getElementById('xtFields').style.display = m === 'xtream' ? 'block' : 'none';
                document.getElementById('urlLabel').textContent = m === 'xtream' ? 'Xtream Portal URL (http://host:port)' : 'M3U / M3U8 Playlist URL';
                document.getElementById('urlInput').placeholder = m === 'xtream' ? 'http://server:8080' : 'https://example.com/playlist.m3u';
              }
            </script>
            """.trimIndent()
        } else {
            val defaultMode = if (mode == QrRemoteInputMode.BROWSER_QUICK_SITE) "add_quick_site" else "open_url"
            """
            <div class="tabs">
              <button type="button" id="tSearch" class="tab ${if (defaultMode == "open_url") "active" else ""}" onclick="setBrowserMode('open_url')">&#128269; Search / Open URL</button>
              <button type="button" id="tQuick" class="tab ${if (defaultMode == "add_quick_site") "active" else ""}" onclick="setBrowserMode('add_quick_site')">&#11088; Add Quick Site</button>
            </div>
            <input type="hidden" id="actionField" name="action" value="$defaultMode" />

            <div id="searchFields" style="${if (defaultMode == "open_url") "display:block;" else "display:none;"}">
              <label>Website URL or Search Query</label>
              <input type="text" id="urlInput" name="url" autofocus placeholder="e.g. movieswood.cloud or Telugu movies..." autocomplete="off" />
              <div class="chips">
                <button type="button" class="chip" onclick="fillUrl('https://movieswood.cloud/')">MoviesWood</button>
                <button type="button" class="chip" onclick="fillUrl('https://www.youtube.com')">YouTube</button>
                <button type="button" class="chip" onclick="fillUrl('https://www.google.com')">Google</button>
                <button type="button" class="chip" onclick="fillUrl('https://web.telegram.org/k/')">Telegram Web</button>
              </div>
              <button type="submit" class="btn">Open on ShreeNexus TV</button>
            </div>

            <div id="quickFields" style="${if (defaultMode == "add_quick_site") "display:block;" else "display:none;"}">
              <label>Site Name / Title</label>
              <input type="text" id="siteTitleInput" name="site_title" placeholder="e.g. MoviesWood" autocomplete="off" />
              <label>Website URL</label>
              <input type="text" id="quickUrlInput" name="quick_url" placeholder="https://movieswood.cloud/" autocomplete="off" />
              <label class="toggle-row">
                <input type="checkbox" name="use_vpn" value="1" />
                <span>Route via ShreeVPN Tunnel (Direct if unchecked)</span>
              </label>
              <button type="submit" class="btn" style="background: linear-gradient(135deg, #0284c7, #10b981);">Add to TV Speed Dial</button>
            </div>

            <script>
              function fillUrl(u) {
                document.getElementById('urlInput').value = u;
              }
              function setBrowserMode(m) {
                document.getElementById('actionField').value = m;
                document.getElementById('tSearch').className = m === 'open_url' ? 'tab active' : 'tab';
                document.getElementById('tQuick').className = m === 'add_quick_site' ? 'tab active' : 'tab';
                document.getElementById('searchFields').style.display = m === 'open_url' ? 'block' : 'none';
                document.getElementById('quickFields').style.display = m === 'add_quick_site' ? 'block' : 'none';
              }
            </script>
            """.trimIndent()
        }

        return """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1" />
          <title>ShreeNexus TV Remote Input</title>
          <style>
            * { box-sizing: border-box; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
            body { margin: 0; min-height: 100vh; background: radial-gradient(circle at top, #0d2a20, #050c0a 70%); color: #eefaf6; display: flex; justify-content: center; padding: 20px 16px; }
            .card { width: 100%; max-width: 440px; background: rgba(12, 28, 24, 0.92); border: 1px solid rgba(52, 211, 153, 0.32); border-radius: 20px; padding: 22px 20px; box-shadow: 0 20px 50px rgba(0,0,0,0.55); align-self: flex-start; }
            .badge { display: inline-block; padding: 4px 10px; border-radius: 8px; background: rgba(16,185,129,0.18); color: #5eead4; font-size: 11px; font-weight: 700; letter-spacing: 0.08em; text-transform: uppercase; margin-bottom: 10px; }
            h1 { margin: 0 0 6px; font-size: 21px; color: #ffffff; }
            p { margin: 0 0 18px; font-size: 13.5px; color: #9ec5ba; line-height: 1.45; }
            label { display: block; font-size: 12px; font-weight: 600; color: #a7f3d0; margin: 12px 0 6px; }
            input[type="text"], input[type="url"] { width: 100%; padding: 13px 14px; border-radius: 12px; border: 1px solid rgba(255,255,255,0.18); background: rgba(0,0,0,0.42); color: #fff; font-size: 15px; outline: none; }
            input:focus { border-color: #34d399; box-shadow: 0 0 0 3px rgba(52,211,153,0.2); }
            .tabs { display: flex; gap: 8px; margin-bottom: 12px; }
            .tab { flex: 1; padding: 10px 6px; border-radius: 10px; border: 1px solid rgba(255,255,255,0.16); background: rgba(0,0,0,0.3); color: #b7d3cb; font-weight: 700; font-size: 12.5px; cursor: pointer; }
            .tab.active { background: rgba(16,185,129,0.25); border-color: #34d399; color: #6ee7b7; }
            .chips { display: flex; flex-wrap: wrap; gap: 6px; margin: 10px 0 16px; }
            .chip { padding: 6px 11px; border-radius: 8px; border: 1px solid rgba(255,255,255,0.18); background: rgba(255,255,255,0.06); color: #a7f3d0; font-size: 12px; font-weight: 600; cursor: pointer; }
            .toggle-row { display: flex; align-items: center; gap: 8px; font-size: 13px; color: #a7f3d0; margin: 14px 0 16px; cursor: pointer; }
            .toggle-row input { width: 18px; height: 18px; accent-color: #10b981; }
            .btn { margin-top: 18px; width: 100%; padding: 14px; border-radius: 13px; border: none; background: linear-gradient(135deg, #10b981, #06b6d4); color: #031510; font-size: 15.5px; font-weight: 800; cursor: pointer; }
          </style>
        </head>
        <body>
          <div class="card">
            <div class="badge">ShreeNexus TV • Phone Input</div>
            <h1>$heading</h1>
            <p>$sub</p>
            <form method="POST" action="/submit/$token">
              $formBody
            </form>
          </div>
        </body>
        </html>
        """.trimIndent()
    }

    private fun buildSuccessHtml(actionType: String = "open_url"): String {
        val title = if (actionType == "add_quick_site") "Pinned to TV Speed Dial!" else "Sent to TV!"
        val desc = if (actionType == "add_quick_site") {
            "Site has been pinned to ShreeSurf Speed Dial on your TV."
        } else {
            "ShreeNexus TV received your input and is loading the page."
        }
        return """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1" />
          <title>$title</title>
          <style>
            body { margin: 0; min-height: 100vh; display: grid; place-items: center; padding: 20px; background: #061410; color: #ecfdf5; font-family: -apple-system, sans-serif; text-align: center; }
            .box { max-width: 360px; padding: 28px 24px; border-radius: 20px; background: rgba(16,185,129,0.14); border: 1px solid #34d399; }
            h2 { margin: 0 0 8px; color: #6ee7b7; font-size: 20px; }
            p { margin: 0; color: #c8e6dd; font-size: 14px; line-height: 1.45; }
          </style>
        </head>
        <body>
          <div class="box">
            <h2>$title</h2>
            <p>$desc You can close this page now.</p>
          </div>
        </body>
        </html>
        """.trimIndent()
    }

    companion object {
        fun resolveLanIpv4(): String? {
            return runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                val candidates = mutableListOf<Pair<Int, String>>()
                for (ni in ifaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    val name = ni.name.orEmpty().lowercase()
                    val priority = when {
                        name.startsWith("wlan") -> 0
                        name.startsWith("eth") -> 1
                        name.startsWith("en") -> 2
                        name.startsWith("ap") -> 3
                        name.startsWith("rndis") -> 4
                        name.startsWith("p2p") -> 5
                        else -> 6
                    }
                    val addrs = ni.inetAddresses?.toList().orEmpty()
                    for (addr in addrs) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                            val ip = addr.hostAddress.orEmpty()
                            if (ip.isNotBlank() && ip != "0.0.0.0") candidates.add(priority to ip)
                        }
                    }
                }
                candidates.minByOrNull { it.first }?.second
            }.getOrNull()
        }
    }
}

/**
 * Large 5-Foot Scannable TV QR Phone-Input Modal:
 * Used exclusively for Live TV Playlist Configuration & ShreeSurf Browser Address Bar.
 */
@Composable
fun TvQrRemoteInputDialog(
    mode: QrRemoteInputMode,
    palette: NexusPalette,
    onReceived: (PhoneQrPayload) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalNexusTokens.current
    var lanUrl by remember { mutableStateOf<String?>(null) }
    var receivedNotice by remember { mutableStateOf<String?>(null) }
    val closeBtnRequester = remember { FocusRequester() }

    BackHandler(enabled = true) { onDismiss() }

    DisposableEffect(mode) {
        val server = LanRemoteInputServer(mode) { payload ->
            receivedNotice = "Received from phone!"
            onReceived(payload)
        }
        lanUrl = server.start()
        onDispose { server.stop() }
    }

    TvModalFocusAnchor(focusRequester = closeBtnRequester, enabled = true, keys = arrayOf("qrDialog", mode))

    val title = when (mode) {
        QrRemoteInputMode.LIVE_TV_PLAYLIST -> "Scan with Phone — Live TV Setup"
        QrRemoteInputMode.BROWSER_QUICK_SITE -> "Scan with Phone — Add Quick Site"
        QrRemoteInputMode.BROWSER_URL -> "Scan with Phone — Search & Quick Sites"
    }
    val subtitle = when (mode) {
        QrRemoteInputMode.LIVE_TV_PLAYLIST -> "Scan from 5–8 ft away on the same Wi-Fi to send M3U URL or Xtream Codes."
        QrRemoteInputMode.BROWSER_QUICK_SITE -> "Scan to type site title & URL on your phone and pin it directly to TV Speed Dial."
        QrRemoteInputMode.BROWSER_URL -> "Scan to search, open any URL, or pin Quick Sites directly from your phone."
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(70f)
            .background(Color(0xC2000000))
            .tvScrimDismiss { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(min = 560.dp, max = 760.dp)
                .clip(RoundedCornerShape(tokens.radiusXl))
                .background(Color(0xF6071512))
                .border(1.2.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusXl))
                .tvModalSurface(onDismiss = onDismiss)
                .padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            val activeUrl = lanUrl
            if (activeUrl != null) {
                LargeTvQrCodeCard(
                    data = activeUrl,
                    size = tokens.qrDisplaySize,
                    quietZonePadding = tokens.qrQuietZonePadding
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(tokens.qrDisplaySize)
                        .clip(RoundedCornerShape(tokens.radiusLg))
                        .background(Color(0x28FFFFFF))
                        .border(1.dp, palette.danger.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusLg))
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Connect TV to Wi-Fi or Ethernet to enable Phone QR Input",
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PHONE QR INPUT",
                        color = palette.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .cinemaCircleFocusable(palette.accent) { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", Color.White, Modifier.size(13.dp))
                    }
                }

                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.radiusMd))
                        .background(Color(0x38000000))
                        .border(0.8.dp, palette.glassHairline, RoundedCornerShape(tokens.radiusMd))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("1. Open Phone Camera & point at QR", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("2. Paste URL / Playlist on your phone", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("3. Tap Send — TV updates instantly!", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                if (activeUrl != null) {
                    Text(
                        text = activeUrl,
                        color = palette.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (receivedNotice != null) {
                    Text(
                        text = receivedNotice!!,
                        color = palette.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier
                        .focusRequester(closeBtnRequester)
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusMd) {
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    VectorIcon("BACK", palette.accent, Modifier.size(14.dp))
                    Text("Close & Use TV Keyboard", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
