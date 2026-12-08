package tv.shree.nexus.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.NexusSettingsState

// Floating ShreeVPN Privacy Tunnel drawer for ShreeSurf browsing and per-bookmark VPN routing rules
@Composable
fun BrowserVpnPanel(
    settings: NexusSettingsState,
    palette: NexusPalette,
    bookmarks: List<BrowserBookmark>,
    tunnelStatusText: String,
    isSystemVpnActive: Boolean,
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
    var dohProbeStatus by remember { mutableStateOf<String?>(null) }
    val proxySupported = remember { BrowserVpnManager.isProxyOverrideSupported() }

    val metrics = LocalNexusMetrics.current

    Column(
        modifier = modifier
            .width(metrics.drawerWidthMedium)
            .fillMaxHeight()
            .padding(metrics.gapSm)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xF20A121C))
            .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(metrics.gapMd)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        // Header with crisp Vector VPN icon & Close button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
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
                Column {
                    Text(
                        text = "ShreeVPN Tunnel",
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
                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) { onClose() }
                    .padding(6.dp)
            ) {
                VectorIcon("CLOSE", palette.textSecondary, Modifier.size(12.dp))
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
                    text = "Applies only to ShreeSurf tabs & VPN bookmarks",
                    color = palette.textMuted,
                    fontSize = 10.sp
                )
            }
            Switch(
                checked = settings.browserVpnEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(browserVpnEnabled = it)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = palette.accent
                )
            )
        }

        // Routing Mode Selector (Smart DoH / Proxy VPN Tunnel / Device System VPN)
        Text(
            text = "TUNNEL MODE",
            color = palette.accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp
        )
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            BrowserVpnMode.entries.forEach { mode ->
                val selected = settings.browserVpnMode == mode
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 11.dp) {
                            onUpdateSettings(
                                settings.copy(
                                    browserVpnModeId = mode.id,
                                    browserVpnEnabled = true
                                )
                            )
                        }
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = mode.label,
                            color = if (selected) palette.accent else palette.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (mode == BrowserVpnMode.SYSTEM_VPN) {
                            Text(
                                text = if (isSystemVpnActive) "CONNECTED" else "NOT ACTIVE",
                                color = if (isSystemVpnActive) Color(0xFF4ADE80) else palette.textMuted,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = mode.subtitle,
                        color = palette.textMuted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        // Mode-Specific Controls
        AnimatedVisibility(visible = settings.browserVpnMode == BrowserVpnMode.SMART_DOH) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x33000000))
                    .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = dohProbeStatus ?: "Cloudflare 1.1.1.1 DoH + WebRTC Shield ready",
                    color = palette.textSecondary,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 8.dp) {
                            dohProbeStatus = "Testing DoH..."
                            scope.launch {
                                val start = System.currentTimeMillis()
                                val ip = BrowserVpnManager.resolveHostViaDoH("cloudflare.com")
                                val ms = System.currentTimeMillis() - start
                                dohProbeStatus = if (ip != null) "DoH OK ($ip • ${ms}ms)" else "DoH unreachable"
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text("Test DoH", color = palette.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        AnimatedVisibility(visible = settings.browserVpnMode == BrowserVpnMode.CUSTOM_PROXY) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0x38000000))
                    .border(0.75.dp, palette.glassHairline, RoundedCornerShape(11.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (proxySupported) "Proxy / Local VPN Gateway (HTTP / SOCKS5)" else "Proxy override unsupported on this WebView",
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
        }

        AnimatedVisibility(visible = settings.browserVpnMode == BrowserVpnMode.SYSTEM_VPN) {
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

        // Bookmark & WebRTC Leak Protection Switches
        VpnMiniToggle(
            label = "Auto-VPN for Bookmarked URLs",
            subtitle = "Auto-enables ShreeVPN whenever opening bookmarked links",
            checked = settings.browserVpnAutoBookmarks,
            palette = palette
        ) { onUpdateSettings(settings.copy(browserVpnAutoBookmarks = it)) }

        VpnMiniToggle(
            label = "Block WebRTC IP Leaks & Trackers",
            subtitle = "Prevents webpages from reading local IP via WebRTC + sends DNT/GPC",
            checked = settings.browserVpnBlockWebRtc,
            palette = palette
        ) { onUpdateSettings(settings.copy(browserVpnBlockWebRtc = it)) }

        // Per-Bookmark VPN Routing Rules
        Text(
            text = "BOOKMARKED URLS (${bookmarks.count { it.useVpn }}/${bookmarks.size} VPN)",
            color = palette.accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp
        )
        if (bookmarks.isEmpty()) {
            Text(
                text = "Bookmark any website in ShreeSurf to configure per-site VPN rules here.",
                color = palette.textMuted,
                fontSize = 11.sp
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = palette.textPrimary, fontSize = 11.sp),
        cursorBrush = SolidColor(palette.accent),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x52000000))
                    .border(0.75.dp, palette.glassHairline, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                if (value.isEmpty()) Text(placeholder, color = palette.textMuted, fontSize = 10.sp)
                inner()
            }
        },
        modifier = modifier
    )
}
