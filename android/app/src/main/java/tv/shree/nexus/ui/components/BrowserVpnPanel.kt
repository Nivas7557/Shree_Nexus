package tv.shree.nexus.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.VpnExitInfo
import tv.shree.nexus.model.VpnServerNode

// Floating ShreeVPN Pro Drawer:
// - Auto (Fastest) + real multi-country server list with live measured TCP ping (ms)
// - One-click Exit IP verification & Auto-Failover
// - Custom Proxy / Orbot gateway + Device System VPN + Per-Bookmark VPN rules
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
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var proxyHostText by remember(settings.browserVpnProxyHost) { mutableStateOf(settings.browserVpnProxyHost) }
    var proxyPortText by remember(settings.browserVpnProxyPort) { mutableStateOf(settings.browserVpnProxyPort.toString()) }
    var exitInfo by remember { mutableStateOf<VpnExitInfo?>(null) }
    var checkingExitIp by remember { mutableStateOf(false) }
    val proxySupported = remember { BrowserVpnManager.isProxyOverrideSupported() }
    val bestByCountry = remember(vpnNodes) { BrowserVpnManager.bestNodePerCountry(vpnNodes) }
    val fastestOverall = remember(vpnNodes) { vpnNodes.filter { it.reachable }.minByOrNull { it.pingMs } }

    val closeFocusRequester = remember { FocusRequester() }
    var expandedVpnSection by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onClose,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
        val safeMetrics = LocalNexusMetrics.current
        BackHandler { onClose() }
        TvModalFocusAnchor(
            focusRequester = closeFocusRequester,
            enabled = true,
            keys = arrayOf("vpnPanel")
        )

        val vpnScrollState = rememberScrollState()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x4D020706))
                .tvScrimDismiss { onClose() },
            contentAlignment = Alignment.CenterEnd
        ) {
            Column(
                modifier = modifier
                    .nexusDialogSafePadding()
                    .width(safeMetrics.drawerWidthMedium)
                    .fillMaxHeight()
                    .padding(safeMetrics.gapSm)
                    .cinemaDialogSurface(palette = palette, cornerRadius = safeMetrics.radiusXl, borderColor = palette.accent.copy(alpha = 0.52f))
                    .tvModalSurface(onDismiss = onClose)
                    .padding(safeMetrics.gapMd)
                    .tvDpadScrollContainer(vpnScrollState, isVertical = true)
                    .verticalScroll(vpnScrollState),
                verticalArrangement = Arrangement.spacedBy(safeMetrics.gapSm)
            ) {
        // Header with crisp Vector VPN icon & Close button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (settings.browserVpnEnabled || isSystemVpnActive) palette.accent.copy(alpha = 0.22f)
                            else Color(0x26FFFFFF)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon(
                        type = "VPN",
                        tint = if (settings.browserVpnEnabled || isSystemVpnActive) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ShreeVPN Pro",
                        color = palette.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = tunnelStatusText,
                        color = if (settings.browserVpnEnabled || isSystemVpnActive) palette.accent else palette.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .focusRequester(closeFocusRequester)
                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) { onClose() }
                    .padding(6.dp)
            ) {
                VectorIcon("CLOSE", palette.textSecondary, Modifier.size(13.dp))
            }
        }

        // Master Browser VPN ON/OFF Toggle Card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvGlassFocusable(
                    palette = palette,
                    isSelected = settings.browserVpnEnabled,
                    cornerRadius = 12.dp
                ) {
                    onUpdateSettings(settings.copy(browserVpnEnabled = !settings.browserVpnEnabled))
                }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = if (settings.browserVpnEnabled) "Browser VPN Active" else "Enable Browser VPN",
                    color = if (settings.browserVpnEnabled) palette.accent else palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = activeNode?.let { "${it.flag} ${it.countryName} • ${it.host} (${it.pingMs}ms)" }
                        ?: "Routes ShreeSurf tabs via selected country or proxy",
                    color = palette.textMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = settings.browserVpnEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(browserVpnEnabled = it)) },
                modifier = Modifier.tvSkipFocus(),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = palette.accent
                )
            )
        }

        // Real Exit IP & Failover Utility Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x33000000))
                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val info = exitInfo
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        checkingExitIp -> "Verifying exit IP..."
                        info != null -> "${info.ip} • ${info.locationLabel}"
                        else -> "Tap Verify IP to check real exit country"
                    },
                    color = if (info?.viaTunnel == true) Color(0xFF4ADE80) else palette.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (info != null) {
                    Text(
                        text = if (info.viaTunnel) "Tunnel verified (${info.latencyMs}ms)" else "Direct ISP IP (${info.latencyMs}ms)",
                        color = palette.textMuted,
                        fontSize = 9.sp
                    )
                }
            }
            VpnChip("Verify IP", palette) {
                checkingExitIp = true
                scope.launch {
                    exitInfo = BrowserVpnManager.verifyExitIp(
                        useTunnel = settings.browserVpnEnabled,
                        mode = settings.browserVpnMode,
                        customHost = settings.browserVpnProxyHost,
                        customPort = settings.browserVpnProxyPort
                    )
                    checkingExitIp = false
                }
            }
            if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                VpnChip("Next Node", palette) {
                    exitInfo = null
                    onFailoverNode()
                }
            }
        }

        // Compact Mode Switcher Tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                BrowserVpnMode.AUTO_COUNTRY to "Countries",
                BrowserVpnMode.CUSTOM_PROXY to "Proxy",
                BrowserVpnMode.SYSTEM_VPN to "System"
            ).forEach { (mode, shortLabel) ->
                val selected = settings.browserVpnMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 9.dp) {
                            onUpdateSettings(settings.copy(browserVpnModeId = mode.id))
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = shortLabel,
                        color = if (selected) palette.accent else palette.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Collapsible Section 1: Server Locations / Custom Proxy / System VPN
        val routeSummary = when (settings.browserVpnMode) {
            BrowserVpnMode.AUTO_COUNTRY -> settings.browserVpnCountryCode.uppercase()
            BrowserVpnMode.CUSTOM_PROXY -> "${settings.browserVpnProxyHost}:${settings.browserVpnProxyPort}"
            BrowserVpnMode.SYSTEM_VPN -> if (isSystemVpnActive) "Connected" else "System"
        }
        NexusCollapsibleSection(
            title = when (settings.browserVpnMode) {
                BrowserVpnMode.AUTO_COUNTRY -> "Server Locations (Live Ping)"
                BrowserVpnMode.CUSTOM_PROXY -> "Custom Proxy / Orbot"
                BrowserVpnMode.SYSTEM_VPN -> "Android System VPN"
            },
            summary = routeSummary,
            expanded = expandedVpnSection == "servers",
            palette = palette,
            onToggle = { expandedVpnSection = if (expandedVpnSection == "servers") null else "servers" }
        ) {
            // Mode 1: Auto (Fastest) + Live Multi-Country Server Selector with Real TCP Ping
            if (settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isPingingNodes) "PINGING LIVE SERVERS..." else "LIVE RELAYS",
                        color = palette.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = 7.dp) {
                                onRefreshNodes()
                            }
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VectorIcon("REFRESH", palette.accent, Modifier.size(11.dp))
                        Text(
                            text = if (isPingingNodes) "Testing" else "Ping All",
                            color = palette.textPrimary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Auto (Fastest) Card
                val autoSelected = settings.browserVpnCountryCode.equals("AUTO", ignoreCase = true)
                CountryServerRow(
                    flag = "\u26A1",
                    title = "Auto (Fastest)",
                    subtitle = fastestOverall?.let { "Best: ${it.flag} ${it.countryName} • ${it.protocol}" }
                        ?: if (isPingingNodes) "Measuring real TCP latency..." else "Tap Ping All to discover relays",
                    pingMs = fastestOverall?.pingMs ?: -1,
                    isPinging = isPingingNodes,
                    selected = autoSelected && settings.browserVpnEnabled,
                    palette = palette
                ) {
                    onSelectCountry("AUTO")
                }

                val orderedSpecs = remember(bestByCountry) {
                    BrowserVpnManager.supportedCountries.sortedBy { spec ->
                        bestByCountry[spec.code]?.pingMs ?: Int.MAX_VALUE
                    }
                }
                orderedSpecs.forEach { spec ->
                    val best = bestByCountry[spec.code]
                    val isSelected = settings.browserVpnEnabled &&
                        settings.browserVpnCountryCode.equals(spec.code, ignoreCase = true)
                    CountryServerRow(
                        flag = spec.flag,
                        title = spec.name,
                        subtitle = best?.let { "${it.protocol} • ${it.host}" }
                            ?: if (isPingingNodes) "Testing relays..." else "No live relay right now",
                        pingMs = best?.pingMs ?: -1,
                        isPinging = isPingingNodes,
                        selected = isSelected,
                        palette = palette
                    ) {
                        onSelectCountry(spec.code)
                    }
                }
            }

            // Mode 2: Custom Proxy / Orbot Gateway
            if (settings.browserVpnMode == BrowserVpnMode.CUSTOM_PROXY) {
                Text(
                    text = if (proxySupported) "Custom HTTP / SOCKS5 Proxy or Orbot" else "Proxy override unsupported on this WebView",
                    color = palette.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VpnMiniField(
                        value = proxyHostText,
                        placeholder = "Host (127.0.0.1)",
                        palette = palette,
                        modifier = Modifier.weight(0.68f)
                    ) { proxyHostText = it }
                    VpnMiniField(
                        value = proxyPortText,
                        placeholder = "Port",
                        palette = palette,
                        modifier = Modifier.weight(0.32f)
                    ) { proxyPortText = it.filter(Char::isDigit).take(5) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VpnChip("Orbot :8118", palette) {
                        proxyHostText = "127.0.0.1"
                        proxyPortText = "8118"
                        onUpdateSettings(
                            settings.copy(
                                browserVpnEnabled = true,
                                browserVpnModeId = BrowserVpnMode.CUSTOM_PROXY.id,
                                browserVpnProxyHost = "127.0.0.1",
                                browserVpnProxyPort = 8118
                            )
                        )
                    }
                    VpnChip("SOCKS5 :1080", palette) {
                        proxyHostText = "socks5://127.0.0.1"
                        proxyPortText = "1080"
                        onUpdateSettings(
                            settings.copy(
                                browserVpnEnabled = true,
                                browserVpnModeId = BrowserVpnMode.CUSTOM_PROXY.id,
                                browserVpnProxyHost = "socks5://127.0.0.1",
                                browserVpnProxyPort = 1080
                            )
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                                val parsedPort = proxyPortText.toIntOrNull()?.coerceIn(1, 65535) ?: 8118
                                onUpdateSettings(
                                    settings.copy(
                                        browserVpnEnabled = true,
                                        browserVpnModeId = BrowserVpnMode.CUSTOM_PROXY.id,
                                        browserVpnProxyHost = proxyHostText.trim().ifBlank { "127.0.0.1" },
                                        browserVpnProxyPort = parsedPort
                                    )
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text("Apply", color = palette.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Mode 3: Android System VPN (WireGuard / WARP / OpenVPN)
            if (settings.browserVpnMode == BrowserVpnMode.SYSTEM_VPN) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x33000000))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Android VPN Status", color = palette.textSecondary, fontSize = 11.sp)
                    Text(
                        text = if (isSystemVpnActive) "CONNECTED" else "NOT ACTIVE",
                        color = if (isSystemVpnActive) Color(0xFF4ADE80) else palette.textMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                                BrowserVpnManager.openSystemVpnSettings(context)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Open Android VPN Settings", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                onRefreshSystemVpn()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("REFRESH", palette.accent, Modifier.size(14.dp))
                    }
                }
            }
        }

        // Collapsible Section 2: Privacy & Leak Protection
        val leakCount = listOf(settings.browserVpnAutoBookmarks, settings.browserVpnBlockWebRtc).count { it }
        NexusCollapsibleSection(
            title = "Privacy & Leak Protection",
            summary = "$leakCount/2 ON",
            expanded = expandedVpnSection == "privacy",
            palette = palette,
            onToggle = { expandedVpnSection = if (expandedVpnSection == "privacy") null else "privacy" }
        ) {
            VpnMiniToggle(
                label = "Auto-VPN for Bookmarked URLs",
                subtitle = "Auto-enables ShreeVPN whenever opening bookmarked links",
                checked = settings.browserVpnAutoBookmarks,
                palette = palette
            ) { onUpdateSettings(settings.copy(browserVpnAutoBookmarks = it)) }

            VpnMiniToggle(
                label = "Block WebRTC IP Leaks & Trackers",
                subtitle = "Blocks local IP leak at document-start + sends DNT/GPC",
                checked = settings.browserVpnBlockWebRtc,
                palette = palette
            ) { onUpdateSettings(settings.copy(browserVpnBlockWebRtc = it)) }
        }

        // Collapsible Section 3: Per-Bookmark VPN Routing Rules
        NexusCollapsibleSection(
            title = "Per-Site Bookmark Rules",
            summary = "${bookmarks.count { it.useVpn }}/${bookmarks.size} VPN",
            expanded = expandedVpnSection == "bookmarks",
            palette = palette,
            onToggle = { expandedVpnSection = if (expandedVpnSection == "bookmarks") null else "bookmarks" }
        ) {
            if (bookmarks.isEmpty()) {
                Text(
                    text = "Bookmark any website in ShreeSurf to configure per-site VPN rules here.",
                    color = palette.textMuted,
                    fontSize = 11.sp
                )
            } else {
                bookmarks.forEach { bm ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x2E000000))
                            .border(
                                width = 0.75.dp,
                                color = if (bm.useVpn) palette.accent.copy(alpha = 0.45f) else palette.glassHairline,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                    onOpenBookmarkWithVpn(bm)
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = bm.title,
                                color = palette.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = bm.url.removePrefix("https://").removePrefix("http://"),
                                color = palette.textMuted,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = bm.useVpn, cornerRadius = 8.dp) {
                                    onToggleBookmarkVpn(bm.id)
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            VectorIcon(
                                type = "VPN",
                                tint = if (bm.useVpn) palette.accent else palette.textMuted,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (bm.useVpn) "VPN ON" else "Direct",
                                color = if (bm.useVpn) palette.accent else palette.textMuted,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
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
private fun CountryServerRow(
    flag: String,
    title: String,
    subtitle: String,
    pingMs: Int,
    isPinging: Boolean,
    selected: Boolean,
    palette: NexusPalette,
    onClick: () -> Unit
) {
    val pingColor = when {
        pingMs in 1..140 -> Color(0xFF4ADE80)
        pingMs in 141..320 -> Color(0xFFFACC15)
        pingMs > 320 -> Color(0xFFF97316)
        else -> palette.textMuted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 10.dp, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text(text = flag, fontSize = 16.sp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (selected) palette.accent else palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = palette.textMuted,
                fontSize = 9.sp,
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
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (pingMs > 0) pingColor else Color(0x55FFFFFF))
            )
            Text(
                text = when {
                    pingMs > 0 -> "${pingMs}ms"
                    isPinging -> "..."
                    else -> "—"
                },
                color = pingColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun VpnMiniToggle(
    label: String,
    subtitle: String,
    checked: Boolean,
    palette: NexusPalette,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) { onCheckedChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(text = label, color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = palette.textMuted, fontSize = 9.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.tvSkipFocus(),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = palette.accent
            )
        )
    }
}

@Composable
private fun VpnChip(label: String, palette: NexusPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Text(text = label, color = palette.textSecondary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun VpnMiniField(
    value: String,
    placeholder: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit
) {
    TvGlassTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        palette = palette,
        fontSize = 11.sp,
        cornerRadius = 8.dp,
        horizontalPadding = 8.dp,
        verticalPadding = 6.dp,
        backgroundColor = Color(0x52000000),
        modifier = modifier
    )
}
