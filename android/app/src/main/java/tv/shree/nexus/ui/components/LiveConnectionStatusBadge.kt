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
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

// Query Android ConnectivityManager for current network transport and validated internet status
private fun readCurrentNetworkSnapshot(context: Context): LiveNetworkSnapshot {
    return runCatching {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return LiveNetworkSnapshot(isConnected = false, isValidated = false, transportLabel = "Offline")
        val activeNetwork = cm.activeNetwork
            ?: return LiveNetworkSnapshot(isConnected = false, isValidated = false, transportLabel = "Offline")
        val caps = cm.getNetworkCapabilities(activeNetwork)
            ?: return LiveNetworkSnapshot(isConnected = false, isValidated = false, transportLabel = "Offline")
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
        LiveNetworkSnapshot(
            isConnected = hasInternet,
            isValidated = isValidated,
            transportLabel = if (hasInternet) transport else "Offline",
            hasSystemVpn = hasVpn
        )
    }.getOrElse {
        LiveNetworkSnapshot(isConnected = true, isValidated = true, transportLabel = "Online")
    }
}

// Observe live Android network transport & connectivity changes via ConnectivityManager.NetworkCallback
@Composable
fun rememberLiveNetworkSnapshot(): State<LiveNetworkSnapshot> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(readCurrentNetworkSnapshot(context)) }

    DisposableEffect(context) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            onDispose { }
        } else {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    state.value = readCurrentNetworkSnapshot(context)
                }

                override fun onLost(network: Network) {
                    state.value = readCurrentNetworkSnapshot(context)
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    state.value = readCurrentNetworkSnapshot(context)
                }
            }
            val registered = runCatching {
                cm.registerDefaultNetworkCallback(callback)
                true
            }.getOrDefault(false)
            state.value = readCurrentNetworkSnapshot(context)
            onDispose {
                if (registered) {
                    runCatching { cm.unregisterNetworkCallback(callback) }
                }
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

    // Smooth subtle pulse animation on the outer halo when connected or streaming
    val pulseTransition = rememberInfiniteTransition(label = "liveStatusPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = if (isActivelyStreaming) 1.85f else if (network.isConnected) 1.45f else 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActivelyStreaming) 1050 else 1700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseScale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = if (network.isConnected) 0.65f else 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActivelyStreaming) 1050 else 1700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseAlpha"
    )

    // Subtle pointer hover lift & elevation animation
    val hoverScale by animateFloatAsState(
        targetValue = if (isHovered) 1.035f else 1.0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
        label = "statusBadgeScale"
    )
    val hoverElevation by animateDpAsState(
        targetValue = if (isHovered) 12.dp else if (isActivelyStreaming) 7.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "statusBadgeElevation"
    )

    val pillShape = remember { RoundedCornerShape(99.dp) }

    Row(
        modifier = modifier
            .testTag("live_connection_stream_status_badge")
            .graphicsLayer {
                scaleX = hoverScale
                scaleY = hoverScale
                translationY = if (isHovered) -2f else 0f
            }
            .shadow(
                elevation = hoverElevation,
                shape = pillShape,
                ambientColor = dotColor,
                spotColor = dotColor
            )
            .clip(pillShape)
            .background(Color(0xD9071211), pillShape)
            .border(
                width = if (isHovered || isActivelyStreaming) 1.15.dp else 0.8.dp,
                color = dotColor.copy(alpha = if (isHovered || isActivelyStreaming) 0.62f else 0.35f),
                shape = pillShape
            )
            .hoverable(interactionSource = hoverSource)
            .padding(horizontal = 11.dp, vertical = 5.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Live pulsing indicator dot with concentric halo ring
        Box(
            modifier = Modifier.size(12.dp),
            contentAlignment = Alignment.Center
        ) {
            if (network.isConnected) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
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
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }

        // Network transport label (Wi-Fi / Ethernet / Mobile / Offline)
        Text(
            text = network.transportLabel,
            color = if (network.isConnected) Color.White else Color(0xFFFCA5A5),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Subtle separator bar
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(10.dp)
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
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
