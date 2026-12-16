package tv.shree.nexus.ui.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.VpnExitInfo
import tv.shree.nexus.model.VpnServerNode

private enum class VpnWorkspaceTab(val label: String, val icon: String) {
    LOCATIONS("Locations", "VPN"),
    CUSTOM_PROXY("Custom Proxy", "SLIDERS"),
    SYSTEM_VPN("System VPN", "LOCK"),
    SITE_RULES("Site Rules", "BOOKMARK")
}

/**
 * Desktop Extension-Grade ShreeVPN Pro Command Center:
 * - Left Telemetry & Control Pane: Hero Connection Switch, Active Relay / Latency Readout,
 *   Auto-Failover trigger, and live Cloudflare Exit-IP Verifier.
 * - Right Workspace Pane: Segmented desktop tabs for Multi-Country Live Relays, Custom HTTP/SOCKS5
 *   Proxy (with Orbot presets), Device System VPN detection, and Per-Bookmark Privacy Rules.
 * - Cleanly wrapped in tvModalSurface for zero-hardcode TvDpadEngine modal traversal.
 */
@Composable
fun BrowserVpnPanel(
    settings: NexusSettingsState,
    palette: NexusPalette,
    bookmarks: List<BrowserBookmark>,
    tunnelStatusText: String,
    isSystemVpnActive: Boolean,
    vpnNodes: List<VpnServerNode>,
    isPingingNodes: Boolean,
    activeNode: VpnServerNode?,
    onRefreshNodes: () -> Unit,
    onSelectCountry: (String) -> Unit,
    onFailoverNode: () -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onToggleBookmarkVpn: (String) -> Unit,
    onOpenBookmarkWithVpn: (BrowserBookmark) -> Unit,
    onRefreshSystemVpn: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalNexusTokens.current
    val scope = rememberCoroutineScope()
    val heroToggleFocus = remember { FocusRequester() }

    var activeTab by remember {
        mutableStateOf(
            when (settings.browserVpnMode) {
                BrowserVpnMode.AUTO_COUNTRY -> VpnWorkspaceTab.LOCATIONS
                BrowserVpnMode.CUSTOM_PROXY -> VpnWorkspaceTab.CUSTOM_PROXY
                BrowserVpnMode.SYSTEM_VPN -> VpnWorkspaceTab.SYSTEM_VPN
            }
        )
    }
    var customHost by remember(settings.browserVpnProxyHost) { mutableStateOf(settings.browserVpnProxyHost) }
    var customPortText by remember(settings.browserVpnProxyPort) { mutableStateOf(settings.browserVpnProxyPort.toString()) }
    var exitInfo by remember { mutableStateOf<VpnExitInfo?>(null) }
    var isVerifyingIp by remember { mutableStateOf(false) }

    val bestByCountry = remember(vpnNodes) { BrowserVpnManager.bestNodePerCountry(vpnNodes) }
    val proxyOverrideSupported = remember { BrowserVpnManager.isProxyOverrideSupported() }
    val fastestGlobal = remember(vpnNodes) { vpnNodes.minByOrNull { it.pingMs } }

    val isTunnelProtected = settings.browserVpnEnabled || isSystemVpnActive
    val statusBadgeText = when {
        settings.browserVpnEnabled && activeNode != null -> "ENCRYPTED TUNNEL • ${activeNode.flag} ${activeNode.pingMs}ms"
        settings.browserVpnEnabled -> "TUNNEL ACTIVE"
        isSystemVpnActive -> "SYSTEM VPN ACTIVE"
        else -> "DIRECT CONNECTION"
    }

    Dialog(
        onDismissRequest = onClose,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
            val safeMetrics = LocalNexusMetrics.current
            val isSplitDesktop = safeMetrics.viewportWidth >= 680.dp
            BackHandler(enabled = true) { onClose() }
            TvModalFocusAnchor(focusRequester = heroToggleFocus, enabled = true, keys = arrayOf("vpnCommandCenter"))

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD4020608))
                    .tvScrimDismiss { onClose() }
                    .nexusDialogSafePadding(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .width(safeMetrics.pctW(0.86f, min = 330.dp, max = 820.dp))
                        .height(safeMetrics.pctH(0.84f, min = 320.dp, max = 560.dp))
                        .cinemaDialogSurface(
                            palette = palette,
                            cornerRadius = tokens.radiusXl,
                            borderColor = if (isTunnelProtected) palette.accent.copy(alpha = 0.62f) else palette.glassHairline
                        )
                        .tvModalSurface(onDismiss = onClose)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Desktop VPN Header Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isTunnelProtected) palette.accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f))
                                    .border(1.dp, if (isTunnelProtected) palette.accent.copy(alpha = 0.55f) else palette.glassHairline, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("VPN", if (isTunnelProtected) palette.accent else palette.textMuted, Modifier.size(18.dp))
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("ShreeVPN Pro", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isTunnelProtected) Color(0x2834D399) else Color.White.copy(alpha = 0.06f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (isTunnelProtected) Color(0xFF34D399) else palette.textMuted)
                                        )
                                        Text(
                                            text = statusBadgeText,
                                            color = if (isTunnelProtected) Color(0xFF6EE7B7) else palette.textMuted,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Text(
                                    text = tunnelStatusText,
                                    color = palette.textSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .testTag("vpn_refresh_relays")
                                    .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) { onRefreshNodes() }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                VectorIcon("REFRESH", palette.accent, Modifier.size(13.dp))
                                Text(
                                    text = if (isPingingNodes) "Pinging..." else "Ping Relays",
                                    color = palette.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .testTag("vpn_close_btn")
                                    .cinemaCircleFocusable(palette.accent) { onClose() },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("CLOSE", Color.White, Modifier.size(14.dp))
                            }
                        }
                    }

                    // 2. Desktop Split Workspace (Left Telemetry/Switch + Right Locations/Config)
                    if (isSplitDesktop) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            VpnControlTelemetryPane(
                                settings = settings,
                                palette = palette,
                                isSystemVpnActive = isSystemVpnActive,
                                activeNode = activeNode,
                                fastestGlobal = fastestGlobal,
                                proxyOverrideSupported = proxyOverrideSupported,
                                exitInfo = exitInfo,
                                isVerifyingIp = isVerifyingIp,
                                heroToggleFocus = heroToggleFocus,
                                onToggleTunnel = {
                                    onUpdateSettings(settings.copy(browserVpnEnabled = !settings.browserVpnEnabled))
                                },
                                onFailoverNode = onFailoverNode,
                                onVerifyExitIp = {
                                    if (!isVerifyingIp) {
                                        isVerifyingIp = true
                                        scope.launch {
                                            val result = BrowserVpnManager.verifyExitIp(
                                                useTunnel = settings.browserVpnEnabled,
                                                mode = settings.browserVpnMode,
                                                customHost = settings.browserVpnProxyHost,
                                                customPort = settings.browserVpnProxyPort
                                            )
                                            exitInfo = result
                                            isVerifyingIp = false
                                            if (result == null) {
                                                Toast.makeText(context, "Exit IP probe failed - try Next Relay or VPN Off", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(0.38f)
                                    .fillMaxHeight()
                            )

                            VpnRightWorkspacePane(
                                activeTab = activeTab,
                                onSelectTab = { activeTab = it },
                                settings = settings,
                                palette = palette,
                                bookmarks = bookmarks,
                                isSystemVpnActive = isSystemVpnActive,
                                vpnNodes = vpnNodes,
                                bestByCountry = bestByCountry,
                                isPingingNodes = isPingingNodes,
                                customHost = customHost,
                                customPortText = customPortText,
                                onCustomHostChange = { customHost = it },
                                onCustomPortChange = { customPortText = it },
                                onSelectCountry = onSelectCountry,
                                onUpdateSettings = onUpdateSettings,
                                onToggleBookmarkVpn = onToggleBookmarkVpn,
                                onOpenBookmarkWithVpn = onOpenBookmarkWithVpn,
                                onRefreshSystemVpn = onRefreshSystemVpn,
                                modifier = Modifier
                                    .weight(0.62f)
                                    .fillMaxHeight()
                            )
                        }
                    } else {
                        val compactScroll = rememberScrollState()
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .tvDpadScrollContainer(compactScroll, isVertical = true)
                                .verticalScroll(compactScroll),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            VpnControlTelemetryPane(
                                settings = settings,
                                palette = palette,
                                isSystemVpnActive = isSystemVpnActive,
                                activeNode = activeNode,
                                fastestGlobal = fastestGlobal,
                                proxyOverrideSupported = proxyOverrideSupported,
                                exitInfo = exitInfo,
                                isVerifyingIp = isVerifyingIp,
                                heroToggleFocus = heroToggleFocus,
                                onToggleTunnel = {
                                    onUpdateSettings(settings.copy(browserVpnEnabled = !settings.browserVpnEnabled))
                                },
                                onFailoverNode = onFailoverNode,
                                onVerifyExitIp = {
                                    if (!isVerifyingIp) {
                                        isVerifyingIp = true
                                        scope.launch {
                                            val result = BrowserVpnManager.verifyExitIp(
                                                useTunnel = settings.browserVpnEnabled,
                                                mode = settings.browserVpnMode,
                                                customHost = settings.browserVpnProxyHost,
                                                customPort = settings.browserVpnProxyPort
                                            )
                                            exitInfo = result
                                            isVerifyingIp = false
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            VpnRightWorkspacePane(
                                activeTab = activeTab,
                                onSelectTab = { activeTab = it },
                                settings = settings,
                                palette = palette,
                                bookmarks = bookmarks,
                                isSystemVpnActive = isSystemVpnActive,
                                vpnNodes = vpnNodes,
                                bestByCountry = bestByCountry,
                                isPingingNodes = isPingingNodes,
                                customHost = customHost,
                                customPortText = customPortText,
                                onCustomHostChange = { customHost = it },
                                onCustomPortChange = { customPortText = it },
                                onSelectCountry = onSelectCountry,
                                onUpdateSettings = onUpdateSettings,
                                onToggleBookmarkVpn = onToggleBookmarkVpn,
                                onOpenBookmarkWithVpn = onOpenBookmarkWithVpn,
                                onRefreshSystemVpn = onRefreshSystemVpn,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VpnControlTelemetryPane(
    settings: NexusSettingsState,
    palette: NexusPalette,
    isSystemVpnActive: Boolean,
    activeNode: VpnServerNode?,
    fastestGlobal: VpnServerNode?,
    proxyOverrideSupported: Boolean,
    exitInfo: VpnExitInfo?,
    isVerifyingIp: Boolean,
    heroToggleFocus: FocusRequester,
    onToggleTunnel: () -> Unit,
    onFailoverNode: () -> Unit,
    onVerifyExitIp: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x36000000))
            .border(0.85.dp, palette.glassHairline, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Master Connect / Disconnect Hero Switch
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(heroToggleFocus)
                .testTag("vpn_master_toggle")
                .tvGlassFocusable(palette = palette, isSelected = settings.browserVpnEnabled, cornerRadius = 12.dp) {
                    onToggleTunnel()
                }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (settings.browserVpnEnabled) "Tunnel Connected" else "Connect ShreeVPN",
                    color = if (settings.browserVpnEnabled) palette.accent else palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        settings.browserVpnEnabled && activeNode != null -> "${activeNode.flag} ${activeNode.countryName} (${activeNode.pingMs}ms)"
                        settings.browserVpnEnabled -> settings.browserVpnMode.label
                        fastestGlobal != null -> "Fastest: ${fastestGlobal.flag} ${fastestGlobal.countryName} (${fastestGlobal.pingMs}ms)"
                        else -> "Browser-scoped proxy + WebRTC guard"
                    },
                    color = palette.textSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = settings.browserVpnEnabled,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = palette.accent,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0xFF1F3834)
                )
            )
        }

        // Failover Switcher when Auto/Country is active
        if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vpn_failover_btn")
                    .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) { onFailoverNode() }
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VectorIcon("REFRESH", palette.secondary, Modifier.size(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Switch Fastest Relay", color = palette.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("Instant failover to next live node", color = palette.textMuted, fontSize = 9.5.sp)
                }
            }
        }

        // Exit IP & Geolocation Verifier
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x45000000))
                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(12.dp))
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Public Exit IP", color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (settings.browserVpnBlockWebRtc) "WebRTC Protected" else "WebRTC Open",
                    color = if (settings.browserVpnBlockWebRtc) Color(0xFF34D399) else palette.textMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (exitInfo != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = exitInfo.ip,
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "${exitInfo.locationLabel.ifBlank { exitInfo.countryCode }} • ${exitInfo.latencyMs}ms • ${if (exitInfo.viaTunnel) "Tunneled" else "Direct"}",
                        color = if (exitInfo.viaTunnel) Color(0xFF6EE7B7) else palette.textMuted,
                        fontSize = 10.sp
                    )
                }
            } else {
                Text(
                    text = "Run live probe to verify routed IP & country.",
                    color = palette.textMuted,
                    fontSize = 10.sp
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vpn_verify_exit_ip")
                    .tvGlassFocusable(palette = palette, isSelected = exitInfo != null, cornerRadius = 9.dp) {
                        onVerifyExitIp()
                    }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isVerifyingIp) "Probing Tunnel..." else "Verify Exit IP",
                    color = palette.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.weight(1f, fill = false))

        // Compact Engine Capabilities Summary
        Text(
            text = buildString {
                append(if (proxyOverrideSupported) "WebView ProxyController: Ready" else "WebView ProxyOverride unsupported")
                if (isSystemVpnActive) append(" • System VPN Detected")
            },
            color = palette.textMuted,
            fontSize = 9.5.sp,
            maxLines = 2
        )
    }
}

@Composable
private fun VpnRightWorkspacePane(
    activeTab: VpnWorkspaceTab,
    onSelectTab: (VpnWorkspaceTab) -> Unit,
    settings: NexusSettingsState,
    palette: NexusPalette,
    bookmarks: List<BrowserBookmark>,
    isSystemVpnActive: Boolean,
    vpnNodes: List<VpnServerNode>,
    bestByCountry: Map<String, VpnServerNode>,
    isPingingNodes: Boolean,
    customHost: String,
    customPortText: String,
    onCustomHostChange: (String) -> Unit,
    onCustomPortChange: (String) -> Unit,
    onSelectCountry: (String) -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onToggleBookmarkVpn: (String) -> Unit,
    onOpenBookmarkWithVpn: (BrowserBookmark) -> Unit,
    onRefreshSystemVpn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val rightScroll = rememberScrollState()
    val fastestGlobal = remember(vpnNodes) { vpnNodes.minByOrNull { it.pingMs } }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Segmented Desktop Tab Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(11.dp))
                .background(Color(0x36000000))
                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(11.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            VpnWorkspaceTab.entries.forEach { tab ->
                val selected = activeTab == tab
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 8.dp, borderlessWhenIdle = !selected) {
                            onSelectTab(tab)
                        }
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VectorIcon(tab.icon, if (selected) palette.accent else palette.textMuted, Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = tab.label,
                        color = if (selected) palette.accent else palette.textPrimary,
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Tab Body
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .tvDpadScrollContainer(rightScroll, isVertical = true)
                .verticalScroll(rightScroll),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (activeTab) {
                VpnWorkspaceTab.LOCATIONS -> {
                    val isAutoSelected = settings.browserVpnEnabled &&
                        settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY &&
                        settings.browserVpnCountryCode.equals("AUTO", ignoreCase = true)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vpn_auto_fastest")
                            .tvGlassFocusable(palette = palette, isSelected = isAutoSelected, cornerRadius = 11.dp) {
                                onSelectCountry("AUTO")
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "⚡ Auto — Fastest Global Relay",
                                color = if (isAutoSelected) palette.accent else palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (fastestGlobal != null) {
                                    "Best measured: ${fastestGlobal.flag} ${fastestGlobal.countryName} (${fastestGlobal.pingMs}ms)"
                                } else {
                                    "Auto-picks lowest latency live node across all regions"
                                },
                                color = palette.textMuted,
                                fontSize = 10.sp
                            )
                        }
                        if (isAutoSelected) {
                            Text("ACTIVE", color = palette.accent, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }

                    // 2-Column Country Relay Matrix
                    val countryRows = remember { BrowserVpnManager.supportedCountries.chunked(2) }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        countryRows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { spec ->
                                    val best = bestByCountry[spec.code]
                                    val selected = settings.browserVpnEnabled &&
                                        settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY &&
                                        settings.browserVpnCountryCode.equals(spec.code, ignoreCase = true)
                                    val pingText = when {
                                        best != null -> "${best.pingMs}ms"
                                        isPingingNodes -> "..."
                                        else -> "—"
                                    }
                                    val pingColor = when {
                                        best != null && best.pingMs < 180 -> Color(0xFF34D399)
                                        best != null -> Color(0xFFFBBF24)
                                        else -> palette.textMuted
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("vpn_country_${spec.code}")
                                            .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 11.dp) {
                                                onSelectCountry(spec.code)
                                            }
                                            .padding(horizontal = 11.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(spec.flag, fontSize = 15.sp)
                                            Text(
                                                text = spec.name,
                                                color = if (selected) palette.accent else palette.textPrimary,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(5.5.dp)
                                                    .clip(CircleShape)
                                                    .background(pingColor)
                                            )
                                            Text(pingText, color = pingColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                VpnWorkspaceTab.CUSTOM_PROXY -> {
                    Text(
                        text = "Route ShreeSurf through your own HTTP/HTTPS/SOCKS5 relay or local Orbot Tor bridge.",
                        color = palette.textSecondary,
                        fontSize = 11.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VpnActionButton("Orbot HTTP :8118", palette, Modifier.weight(1f)) {
                            onCustomHostChange("127.0.0.1")
                            onCustomPortChange("8118")
                            onUpdateSettings(
                                settings.copy(
                                    browserVpnEnabled = true,
                                    browserVpnModeId = BrowserVpnMode.CUSTOM_PROXY.id,
                                    browserVpnProxyHost = "127.0.0.1",
                                    browserVpnProxyPort = 8118
                                )
                            )
                        }
                        VpnActionButton("Orbot SOCKS5 :9050", palette, Modifier.weight(1f)) {
                            onCustomHostChange("socks5://127.0.0.1")
                            onCustomPortChange("9050")
                            onUpdateSettings(
                                settings.copy(
                                    browserVpnEnabled = true,
                                    browserVpnModeId = BrowserVpnMode.CUSTOM_PROXY.id,
                                    browserVpnProxyHost = "socks5://127.0.0.1",
                                    browserVpnProxyPort = 9050
                                )
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TvGlassTextField(
                            value = customHost,
                            onValueChange = onCustomHostChange,
                            placeholder = "Host (e.g. 127.0.0.1 or socks5://ip)",
                            palette = palette,
                            fontSize = 12.sp,
                            cornerRadius = 9.dp,
                            horizontalPadding = 10.dp,
                            verticalPadding = 8.dp,
                            imeAction = ImeAction.Next,
                            modifier = Modifier.weight(0.68f)
                        )
                        TvGlassTextField(
                            value = customPortText,
                            onValueChange = onCustomPortChange,
                            placeholder = "Port",
                            palette = palette,
                            fontSize = 12.sp,
                            cornerRadius = 9.dp,
                            horizontalPadding = 10.dp,
                            verticalPadding = 8.dp,
                            imeAction = ImeAction.Done,
                            modifier = Modifier.weight(0.32f)
                        )
                    }
                    VpnActionButton(
                        label = "Connect Custom Tunnel",
                        palette = palette,
                        highlighted = true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val port = customPortText.toIntOrNull()?.coerceIn(1, 65535) ?: 8118
                        onUpdateSettings(
                            settings.copy(
                                browserVpnEnabled = true,
                                browserVpnModeId = BrowserVpnMode.CUSTOM_PROXY.id,
                                browserVpnProxyHost = customHost.trim(),
                                browserVpnProxyPort = port
                            )
                        )
                    }
                }

                VpnWorkspaceTab.SYSTEM_VPN -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x40000000))
                            .border(
                                1.dp,
                                if (isSystemVpnActive) Color(0x6634D399) else palette.glassHairline,
                                RoundedCornerShape(12.dp)
                            )
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (isSystemVpnActive) Color(0xFF34D399) else palette.textMuted)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isSystemVpnActive) "Device System VPN Detected" else "No System VPN Active",
                                color = palette.textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Detects Android WireGuard, Cloudflare WARP, OpenVPN, or ProtonVPN tunnels.",
                                color = palette.textMuted,
                                fontSize = 10.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VpnActionButton("Use System Tunnel", palette, Modifier.weight(1f), highlighted = settings.browserVpnMode == BrowserVpnMode.SYSTEM_VPN && settings.browserVpnEnabled) {
                            onRefreshSystemVpn()
                            onUpdateSettings(
                                settings.copy(
                                    browserVpnEnabled = true,
                                    browserVpnModeId = BrowserVpnMode.SYSTEM_VPN.id
                                )
                            )
                        }
                        VpnActionButton("Re-check Status", palette, Modifier.weight(1f)) {
                            onRefreshSystemVpn()
                        }
                    }

                    VpnActionButton("Open Android VPN Settings", palette, Modifier.fillMaxWidth(), highlighted = true) {
                        BrowserVpnManager.openSystemVpnSettings(context)
                    }
                }

                VpnWorkspaceTab.SITE_RULES -> {
                    VpnToggleOption(
                        label = "Auto-Enable VPN for Flagged Sites",
                        subtitle = "Automatically turns VPN ON when launching Speed Dial sites tagged with VPN",
                        checked = settings.browserVpnAutoBookmarks,
                        palette = palette
                    ) {
                        onUpdateSettings(settings.copy(browserVpnAutoBookmarks = !settings.browserVpnAutoBookmarks))
                    }

                    VpnToggleOption(
                        label = "WebRTC Local-IP Leak Shield",
                        subtitle = "Blocks RTCPeerConnection IP discovery across browser tabs",
                        checked = settings.browserVpnBlockWebRtc,
                        palette = palette
                    ) {
                        onUpdateSettings(settings.copy(browserVpnBlockWebRtc = !settings.browserVpnBlockWebRtc))
                    }

                    if (bookmarks.isEmpty()) {
                        Text(
                            text = "Pin websites in Speed Dial to configure per-site auto-VPN rules.",
                            color = palette.textMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            bookmarks.forEach { bm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0x36000000))
                                        .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.title, color = palette.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(bm.url, color = palette.textMuted, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, isSelected = bm.useVpn, cornerRadius = 8.dp) {
                                                onToggleBookmarkVpn(bm.id)
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = if (bm.useVpn) "VPN On" else "Direct",
                                            color = if (bm.useVpn) palette.accent else palette.textMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                                                onOpenBookmarkWithVpn(bm)
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    ) {
                                        Text("Open", color = palette.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VpnActionButton(
    label: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .tvGlassFocusable(palette = palette, isSelected = highlighted, cornerRadius = 10.dp, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (highlighted) palette.accent else palette.textPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun VpnToggleOption(
    label: String,
    subtitle: String,
    checked: Boolean,
    palette: NexusPalette,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = checked, cornerRadius = 11.dp, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(label, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = palette.textMuted, fontSize = 10.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFF1F3834)
            )
        )
    }
}
