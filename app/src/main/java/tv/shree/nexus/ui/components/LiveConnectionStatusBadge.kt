package tv.shree.nexus.ui.components

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow

/**
 * Snapshot of real Android network connectivity transport & internet validation state.
 */
@Immutable
data class LiveNetworkSnapshot(
    val isConnected: Boolean = true,
    val isValidated: Boolean = true,
    val transportLabel: String = "Online",
    val hasSystemVpn: Boolean = false
)

// Convert already-delivered NetworkCapabilities into a snapshot without making extra ConnectivityManager Binder IPC calls
private fun snapshotFromCapabilities(caps: NetworkCapabilities?): LiveNetworkSnapshot {
    if (caps == null) {
        return LiveNetworkSnapshot(isConnected = false, isValidated = false, transportLabel = "Offline")
    }
    val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    val isValidated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } else {
        hasInternet
    }
    val hasVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    val transport = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
        hasVpn -> "VPN"
        hasInternet -> "Online"
        else -> "Offline"
    }
    return LiveNetworkSnapshot(
        isConnected = hasInternet,
        isValidated = isValidated,
        transportLabel = if (hasInternet) transport else "Offline",
        hasSystemVpn = hasVpn
    )
}

// Query Android ConnectivityManager once on start/resume for current network transport and validated internet status
private fun readCurrentNetworkSnapshot(context: Context): LiveNetworkSnapshot {
    return runCatching {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return LiveNetworkSnapshot(isConnected = false, isValidated = false, transportLabel = "Offline")
        val activeNetwork = cm.activeNetwork
            ?: return LiveNetworkSnapshot(isConnected = false, isValidated = false, transportLabel = "Offline")
        snapshotFromCapabilities(cm.getNetworkCapabilities(activeNetwork))
    }.getOrElse {
        LiveNetworkSnapshot(isConnected = true, isValidated = true, transportLabel = "Online")
    }
}

// Observe live Android network transport strictly while started/foregrounded to eliminate cached-state Binder IPC traffic
@Composable
fun rememberLiveNetworkSnapshot(): State<LiveNetworkSnapshot> {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val state = remember { mutableStateOf(readCurrentNetworkSnapshot(context)) }

    DisposableEffect(context, lifecycleOwner) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            onDispose { }
        } else {
            var registered = false
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val next = readCurrentNetworkSnapshot(context)
                    if (next != state.value) state.value = next
                }

                override fun onLost(network: Network) {
                    val next = LiveNetworkSnapshot(isConnected = false, isValidated = false, transportLabel = "Offline")
                    if (next != state.value) state.value = next
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    val next = snapshotFromCapabilities(networkCapabilities)
                    if (next != state.value) state.value = next
                }
            }
            fun registerIfNeeded() {
                if (registered) return
                registered = runCatching {
                    cm.registerDefaultNetworkCallback(callback)
                    true
                }.getOrDefault(false)
                val next = readCurrentNetworkSnapshot(context)
                if (next != state.value) state.value = next
            }
            fun unregisterIfNeeded() {
                if (!registered) return
                registered = false
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_START -> registerIfNeeded()
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> unregisterIfNeeded()
                    else -> Unit
                }
            }
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                registerIfNeeded()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                unregisterIfNeeded()
            }
        }
    }

    return state
}

/**
 * Sleek glassmorphic Live Connection & Stream Status Indicator Badge shown on the main screen.
 * Displays real-time Android network transport (Wi-Fi / Ethernet / Mobile / Offline) alongside
 * live playback, stream, download, sync, or VPN status with a smooth pulsing indicator dot and
 * subtle hover elevation effect.
 */
@Composable
fun LiveConnectionStatusBadge(
    palette: NexusPalette,
    isLiveTvStreaming: Boolean,
    activeStreamLabel: String?,
    activeDownloadsCount: Int,
    isSyncingLists: Boolean,
    isVpnActive: Boolean,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val network by rememberLiveNetworkSnapshot()
    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()

    // Determine real-time stream & activity label and semantic indicator color
    val streamLabel = when {
        !network.isConnected -> "NO SIGNAL"
        !network.isValidated -> "LIMITED"
        !activeStreamLabel.isNullOrBlank() -> "STREAMING"
        isLiveTvStreaming -> "LIVE TV"
        activeDownloadsCount > 0 -> "DL $activeDownloadsCount"
        isSyncingLists -> "SYNCING"
        isVpnActive || network.hasSystemVpn -> "VPN READY"
        else -> "STREAM READY"
    }

    val isActivelyStreaming = network.isConnected && (isLiveTvStreaming || !activeStreamLabel.isNullOrBlank())
    val targetDotColor = when {
        !network.isConnected -> Color(0xFFEF4444) // Crimson offline alert
        !network.isValidated || isSyncingLists || activeDownloadsCount > 0 -> Color(0xFFF59E0B) // Amber busy/limited
        isActivelyStreaming -> Color(0xFF22C55E) // Vibrant emerald live stream
        else -> palette.accent
    }
    val dotColor by animateColorAsState(
        targetValue = targetDotColor,
        animationSpec = tween(durationMillis = 280),
        label = "statusDotColor"
    )

    val isLiteCrystal = LocalCrystalQualityMode.current == tv.shree.nexus.model.CrystalQualityMode.LITE
    val (pulseScale, pulseAlpha) = if (isLiteCrystal || !network.isConnected) {
        1.0f to 0f
    } else {
        // Smooth subtle pulse animation on the outer halo when connected or streaming
        val pulseTransition = rememberInfiniteTransition(label = "liveStatusPulse")
        val animScale by pulseTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = if (isActivelyStreaming) 1.85f else 1.45f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isActivelyStreaming) 1050 else 1700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulseScale"
        )
        val animAlpha by pulseTransition.animateFloat(
            initialValue = 0.65f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isActivelyStreaming) 1050 else 1700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulseAlpha"
        )
        animScale to animAlpha
    }

    // Subtle GPU-only pointer hover lift animation (no animated shadow elevation thrashing)
    val hoverScale by animateFloatAsState(
        targetValue = if (isHovered) 1.035f else 1.0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
        label = "statusBadgeScale"
    )

    val pillShape = remember(tokens.radiusPill) { RoundedCornerShape(tokens.radiusPill) }

    Row(
        modifier = modifier
            .testTag("live_connection_stream_status_badge")
            .graphicsLayer {
                scaleX = hoverScale
                scaleY = hoverScale
                translationY = if (isHovered) -2f else 0f
            }
            .clip(pillShape)
            .background(palette.cardSurfaceBase.copy(alpha = 0.88f), pillShape)
            .then(
                if (isHovered || isActivelyStreaming) {
                    Modifier.border(
                        width = metrics.scaledDp(1.15f, 0.9f, 1.5f),
                        color = dotColor.copy(alpha = 0.56f),
                        shape = pillShape
                    )
                } else {
                    Modifier
                }
            )
            .hoverable(interactionSource = hoverSource)
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        // Live pulsing indicator dot with concentric halo ring
        Box(
            modifier = Modifier.size(metrics.iconXs),
            contentAlignment = Alignment.Center
        ) {
            if (network.isConnected) {
                Box(
                    modifier = Modifier
                        .size(metrics.statusDotSize)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                            alpha = pulseAlpha
                        }
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Box(
                modifier = Modifier
                    .size(metrics.statusDotSize)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }

        // Network transport label (Wi-Fi / Ethernet / Mobile / Offline)
        Text(
            text = network.transportLabel,
            color = if (network.isConnected) Color.White else Color(0xFFFCA5A5),
            fontSize = metrics.labelSp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Subtle separator bar
        Box(
            modifier = Modifier
                .width(metrics.hairlineWidth)
                .height(metrics.scaledDp(10f, 8f, 13f))
                .background(Color.White.copy(alpha = 0.22f))
        )

        // Smooth crossfade for live stream / sync / download status label
        AnimatedContent(
            targetState = streamLabel,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "streamStatusText"
        ) { label ->
            Text(
                text = label,
                color = dotColor,
                fontSize = metrics.captionSp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = metrics.scaledSp(0.5f, min = 0.3f, max = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
