package tv.shree.nexus.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Statistics
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.config.Interface
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import tv.shree.nexus.MainActivity
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/**
 * Foreground Android VpnService hosting WireGuard GoBackend with strict per-app split tunneling.
 * Ensures ONLY this application's package (context.packageName) routes through the WireGuard TUN
 * while maintaining a low-importance ongoing foreground notification and clean OS revoke handling.
 */
class NexusVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        ensureBackend(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                val requestId = intent.getLongExtra(EXTRA_REQUEST_ID, -1L)
                promoteForeground("Disconnecting WireGuard…", "Closing split tunnel")
                serviceScope.launch {
                    val err = tearDownBackend(applicationContext)
                    BrowserVpnManager.onServiceTunnelStopped("ShreeVPN Off")
                    completeRequest(
                        requestId,
                        if (err == null) ServiceCommandResult.Stopped("ShreeVPN Off")
                        else ServiceCommandResult.Failed(err)
                    )
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_CONNECT -> {
                val requestId = intent.getLongExtra(EXTRA_REQUEST_ID, -1L)
                val confText = intent.getStringExtra(EXTRA_WG_QUICK_CONF).orEmpty()
                val label = intent.getStringExtra(EXTRA_TUNNEL_LABEL).orEmpty().ifBlank { "WireGuard Tunnel" }
                val endpoint = intent.getStringExtra(EXTRA_ENDPOINT).orEmpty()
                val signature = intent.getStringExtra(EXTRA_SIGNATURE).orEmpty()

                promoteForeground(label, "App-only split tunnel (${applicationContext.packageName})")
                serviceScope.launch {
                    val result = bringUpBackend(
                        appContext = applicationContext,
                        wgQuickConf = confText,
                        signature = signature,
                        endpoint = endpoint,
                        label = label
                    )
                    when (result) {
                        is ServiceCommandResult.Started -> {
                            promoteForeground(label, "Encrypted • $endpoint • ${applicationContext.packageName}")
                        }
                        is ServiceCommandResult.Failed -> {
                            stopForegroundCompat()
                            stopSelf()
                        }
                        is ServiceCommandResult.Stopped -> {
                            stopForegroundCompat()
                            stopSelf()
                        }
                    }
                    completeRequest(requestId, result)
                }
                return START_STICKY
            }

            else -> {
                if (currentTunnelState == Tunnel.State.UP) {
                    promoteForeground("WireGuard Tunnel Active", "App-only split tunnel (${applicationContext.packageName})")
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
        }
    }

    override fun onRevoke() {
        serviceScope.launch {
            tearDownBackend(applicationContext)
            BrowserVpnManager.onServiceTunnelStopped("VPN revoked by Android")
            stopForegroundCompat()
            stopSelf()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "ShreeVPN WireGuard Tunnel",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows active WireGuard per-app split-tunnel status"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun promoteForeground(title: String, detail: String) {
        ensureNotificationChannel()
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            101,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disconnectIntent = Intent(this, NexusVpnService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPending = PendingIntent.getService(
            this,
            102,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", disconnectPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @Suppress("DEPRECATION")
    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                stopForeground(true)
            }
        }
    }

    sealed class ServiceCommandResult {
        data class Started(val endpoint: String, val label: String) : ServiceCommandResult()
        data class Stopped(val reason: String) : ServiceCommandResult()
        data class Failed(val error: String) : ServiceCommandResult()
    }

    companion object {
        const val ACTION_CONNECT = "tv.shree.nexus.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "tv.shree.nexus.vpn.ACTION_DISCONNECT"

        private const val EXTRA_REQUEST_ID = "extra_request_id"
        private const val EXTRA_WG_QUICK_CONF = "extra_wg_quick_conf"
        private const val EXTRA_TUNNEL_LABEL = "extra_tunnel_label"
        private const val EXTRA_ENDPOINT = "extra_endpoint"
        private const val EXTRA_SIGNATURE = "extra_signature"

        private const val WG_TUNNEL_NAME = "shree_nexus_wg"
        private const val NOTIFICATION_CHANNEL_ID = "shree_nexus_vpn"
        private const val NOTIFICATION_ID = 4109

        private val backendLock = Any()
        private val backendMutex = Mutex()
        private val pendingRequests = java.util.concurrent.ConcurrentHashMap<Long, CompletableDeferred<ServiceCommandResult>>()
        private val requestSeq = java.util.concurrent.atomic.AtomicLong(1L)

        @Volatile
        private var backendInstance: GoBackend? = null

        @Volatile
        var currentTunnelState: Tunnel.State = Tunnel.State.DOWN
            private set

        @Volatile
        var activeSignature: String = ""
            private set

        @Volatile
        var activeEndpoint: String = ""
            private set

        private val wgTunnel = object : Tunnel {
            override fun getName(): String = WG_TUNNEL_NAME
            override fun onStateChange(newState: Tunnel.State) {
                currentTunnelState = newState
            }
        }

        private fun ensureBackend(appContext: Context): GoBackend {
            backendInstance?.let { return it }
            return synchronized(backendLock) {
                backendInstance ?: GoBackend(appContext.applicationContext).also { backendInstance = it }
            }
        }

        fun isTunnelUp(): Boolean = currentTunnelState == Tunnel.State.UP

        fun getStatistics(context: Context): Statistics? {
            if (!isTunnelUp()) return null
            return runCatching {
                ensureBackend(context.applicationContext).getStatistics(wgTunnel)
            }.getOrNull()
        }

        /**
         * Parses a wg-quick configuration and enforces strict per-app split tunneling so GoBackend
         * invokes VpnService.Builder.addAllowedApplication(context.packageName) for this app ONLY.
         */
        fun parseWithAppSplitTunneling(context: Context, wgQuickConf: String): Config {
            val appPackage = context.applicationContext.packageName
            val raw = Config.parse(ByteArrayInputStream(wgQuickConf.trim().toByteArray(StandardCharsets.UTF_8)))
            val srcIf = raw.`interface`
            val ifBuilder = Interface.Builder()
                .setKeyPair(srcIf.keyPair)
                .addAddresses(srcIf.addresses)
                .includeApplication(appPackage)

            if (srcIf.dnsServers.isNotEmpty()) {
                ifBuilder.addDnsServers(srcIf.dnsServers)
            } else {
                ifBuilder.parseDnsServers("1.1.1.1, 1.0.0.1")
            }
            if (srcIf.dnsSearchDomains.isNotEmpty()) {
                ifBuilder.addDnsSearchDomains(srcIf.dnsSearchDomains)
            }
            srcIf.listenPort.ifPresent { ifBuilder.setListenPort(it) }
            ifBuilder.setMtu(srcIf.mtu.orElse(1280))

            return Config.Builder()
                .setInterface(ifBuilder.build())
                .addPeers(raw.peers)
                .build()
        }

        suspend fun startTunnel(
            context: Context,
            wgQuickConf: String,
            label: String,
            endpoint: String,
            signature: String
        ): ServiceCommandResult {
            val appContext = context.applicationContext
            val reqId = requestSeq.getAndIncrement()
            val deferred = CompletableDeferred<ServiceCommandResult>()
            pendingRequests[reqId] = deferred

            val intent = Intent(appContext, NexusVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_REQUEST_ID, reqId)
                putExtra(EXTRA_WG_QUICK_CONF, wgQuickConf)
                putExtra(EXTRA_TUNNEL_LABEL, label)
                putExtra(EXTRA_ENDPOINT, endpoint)
                putExtra(EXTRA_SIGNATURE, signature)
            }
            return try {
                ContextCompat.startForegroundService(appContext, intent)
                withTimeoutOrNull(14_000L) { deferred.await() }
                    ?: ServiceCommandResult.Failed("Timed out waiting for WireGuard VpnService")
            } catch (err: Exception) {
                pendingRequests.remove(reqId)
                ServiceCommandResult.Failed(err.message ?: "Unable to start VpnService")
            }
        }

        suspend fun stopTunnel(context: Context): ServiceCommandResult {
            val appContext = context.applicationContext
            val backend = ensureBackend(appContext)
            if (currentTunnelState == Tunnel.State.DOWN && !backend.runningTunnelNames.contains(WG_TUNNEL_NAME)) {
                activeSignature = ""
                activeEndpoint = ""
                return ServiceCommandResult.Stopped("ShreeVPN Off")
            }
            val reqId = requestSeq.getAndIncrement()
            val deferred = CompletableDeferred<ServiceCommandResult>()
            pendingRequests[reqId] = deferred

            val intent = Intent(appContext, NexusVpnService::class.java).apply {
                action = ACTION_DISCONNECT
                putExtra(EXTRA_REQUEST_ID, reqId)
            }
            return try {
                appContext.startService(intent)
                withTimeoutOrNull(6_000L) { deferred.await() }
                    ?: run {
                        tearDownBackend(appContext)
                        ServiceCommandResult.Stopped("ShreeVPN Off")
                    }
            } catch (_: Exception) {
                pendingRequests.remove(reqId)
                tearDownBackend(appContext)
                ServiceCommandResult.Stopped("ShreeVPN Off")
            }
        }

        private suspend fun bringUpBackend(
            appContext: Context,
            wgQuickConf: String,
            signature: String,
            endpoint: String,
            label: String
        ): ServiceCommandResult = backendMutex.withLock {
            return@withLock runCatching {
                val config = parseWithAppSplitTunneling(appContext, wgQuickConf)
                val backend = ensureBackend(appContext)
                val alreadyUp = backend.runningTunnelNames.contains(WG_TUNNEL_NAME) ||
                    currentTunnelState == Tunnel.State.UP

                if (alreadyUp && activeSignature == signature) {
                    currentTunnelState = Tunnel.State.UP
                    activeEndpoint = endpoint
                    return@runCatching ServiceCommandResult.Started(endpoint, label)
                }
                if (alreadyUp) {
                    runCatching { backend.setState(wgTunnel, Tunnel.State.DOWN, null) }
                    delay(120L)
                }

                val newState = backend.setState(wgTunnel, Tunnel.State.UP, config)
                currentTunnelState = newState
                if (newState != Tunnel.State.UP) {
                    error("WireGuard tunnel did not enter UP state ($newState)")
                }
                activeSignature = signature
                activeEndpoint = endpoint
                ServiceCommandResult.Started(endpoint, label)
            }.getOrElse { err ->
                currentTunnelState = Tunnel.State.DOWN
                activeSignature = ""
                activeEndpoint = ""
                ServiceCommandResult.Failed(err.message ?: "WireGuard activation failed")
            }
        }

        private suspend fun tearDownBackend(appContext: Context): String? = backendMutex.withLock {
            val err = runCatching {
                val backend = ensureBackend(appContext)
                if (currentTunnelState != Tunnel.State.DOWN || backend.runningTunnelNames.contains(WG_TUNNEL_NAME)) {
                    backend.setState(wgTunnel, Tunnel.State.DOWN, null)
                }
            }.exceptionOrNull()?.message
            currentTunnelState = Tunnel.State.DOWN
            activeSignature = ""
            activeEndpoint = ""
            return@withLock err
        }

        private fun completeRequest(requestId: Long, result: ServiceCommandResult) {
            if (requestId <= 0L) return
            pendingRequests.remove(requestId)?.complete(result)
        }
    }
}
