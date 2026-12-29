package tv.shree.nexus.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

/**
 * Shared networking, cross-protocol redirect, ZIP signature, and LAN IP discovery helpers.
 * Fixes HTTP <-> HTTPS redirect failures in standard HttpURLConnection and avoids VPN tun0 IPs.
 */
object NexusHttpUtils {

    // Open an HttpURLConnection that safely follows HTTP <-> HTTPS cross-protocol redirects
    @Throws(IOException::class)
    fun openRedirectSafeConnection(
        initialUrl: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 12_000,
        readTimeoutMs: Int = 25_000,
        maxRedirects: Int = 6,
        requestMethod: String = "GET",
        onConnectionOpened: ((HttpURLConnection) -> Unit)? = null
    ): HttpURLConnection {
        var currentUrl = initialUrl.trim()
        var redirects = 0
        while (true) {
            val activeProxy = BrowserVpnManager.currentJavaProxyForUrl(currentUrl)
            val urlObj = URL(currentUrl)
            fun buildConn(proxy: java.net.Proxy?): HttpURLConnection {
                val rawConn = if (proxy != null) urlObj.openConnection(proxy) else urlObj.openConnection(java.net.Proxy.NO_PROXY)
                return (rawConn as HttpURLConnection).apply {
                    this.requestMethod = requestMethod
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = false
                    useCaches = false
                    headers.forEach { (k, v) ->
                        if (k.isNotBlank() && v.isNotBlank()) {
                            setRequestProperty(k, v)
                        }
                    }
                }
            }
            var attemptConn: HttpURLConnection? = null
            val (activeConn, code) = try {
                val c = buildConn(activeProxy)
                attemptConn = c
                onConnectionOpened?.invoke(c)
                val respCode = c.responseCode
                if (activeProxy != null && (respCode == 407 || respCode == 502 || respCode == 504)) {
                    runCatching { c.disconnect() }
                    val directConn = buildConn(null)
                    attemptConn = directConn
                    onConnectionOpened?.invoke(directConn)
                    directConn to directConn.responseCode
                } else {
                    c to respCode
                }
            } catch (e: IOException) {
                runCatching { attemptConn?.disconnect() }
                if (activeProxy != null && BrowserVpnManager.isProxyTunnelException(e)) {
                    val directConn = buildConn(null)
                    onConnectionOpened?.invoke(directConn)
                    directConn to directConn.responseCode
                } else {
                    throw e
                }
            }
            val isRedirect = code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            if (isRedirect && redirects < maxRedirects) {
                val location = activeConn.getHeaderField("Location")?.trim()
                if (!location.isNullOrBlank()) {
                    val resolved = URL(URL(currentUrl), location).toString()
                    activeConn.disconnect()
                    currentUrl = resolved
                    redirects++
                    continue
                }
            }
            return activeConn
        }
    }

    // Verify ZIP/APK magic header bytes ('P','K',0x03,0x04) so corrupt HTML error pages are rejected
    fun isZipMagic(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return runCatching {
            file.inputStream().use { input ->
                val b0 = input.read()
                val b1 = input.read()
                val b2 = input.read()
                val b3 = input.read()
                b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04
            }
        }.getOrDefault(false)
    }

    // Discover the best non-loopback, non-VPN IPv4 LAN address for local phone/QR bridge servers
    fun discoverLanIpv4(context: Context? = null): String? {
        // 1. Prefer active Wi-Fi/Ethernet LinkProperties via ConnectivityManager when Context is available
        if (context != null) {
            runCatching {
                val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val activeNet = cm?.activeNetwork
                val props: LinkProperties? = if (activeNet != null) cm.getLinkProperties(activeNet) else null
                val ifaceName = props?.interfaceName.orEmpty().lowercase()
                val isVpnIface = isExcludedVirtualInterface(ifaceName)
                if (props != null && !isVpnIface) {
                    val v4 = props.linkAddresses
                        .map { it.address }
                        .filterIsInstance<Inet4Address>()
                        .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    if (v4 != null) return v4.hostAddress
                }
            }
        }

        // 2. Fallback: scan physical network interfaces while skipping VPN tunnels (tun/ppp/wg/docker)
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            var fallbackAddr: String? = null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.orEmpty().lowercase()
                if (isExcludedVirtualInterface(name)) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (addr.isSiteLocalAddress) {
                            // Prefer wlan/eth private LAN address immediately
                            if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("en")) {
                                return@runCatching host
                            }
                            if (fallbackAddr == null) fallbackAddr = host
                        } else if (fallbackAddr == null) {
                            fallbackAddr = host
                        }
                    }
                }
            }
            fallbackAddr
        }.getOrNull()
    }

    // Read an InputStream up to maxBytes so corrupt or oversized HTTP bodies never trigger OOM on low-RAM TVs
    fun readCappedBytes(input: InputStream, maxBytes: Int = 2 * 1024 * 1024): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    // Identify virtual/VPN/container interface names that should never be advertised as a LAN IP
    private fun isExcludedVirtualInterface(lowerName: String): Boolean {
        return lowerName.startsWith("tun") ||
            lowerName.startsWith("tap") ||
            lowerName.startsWith("ppp") ||
            lowerName.startsWith("wg") ||
            lowerName.startsWith("docker") ||
            lowerName.startsWith("veth") ||
            lowerName.startsWith("rmnet") ||
            lowerName.startsWith("dummy")
    }
}
