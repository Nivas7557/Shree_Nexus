package tv.shree.nexus.ui.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.VpnExitInfo
import tv.shree.nexus.model.VpnServerNode
import tv.shree.nexus.model.VpnSortOption

// Right-pane sections inside the ShreeVPN Pro command modal.
private enum class VpnWorkspaceTab(val label: String, val icon: String) {
    LOCATIONS("Locations", "VPN"),
    CUSTOM_PROXY("Custom Proxy", "SLIDERS"),
    SYSTEM_VPN("OpenVPN", "LOCK"),
    SITE_RULES("Site Rules", "BOOKMARK")
}

// OpenVPN relay list sorting options inside the OpenVPN tab roll-down menu.
private enum class OpenVpnSortOption(val label: String) {
    PING_ASC("Ping (Lowest)"),
    SPEED_DESC("Speed (Mbps)"),
    COUNTRY_ASC("Country (A → Z)")
}

/**
 * Self-contained, single-source-of-truth ShreeVPN Pro Command Center dialog.
 * Directly observes [BrowserVpnManager] flows so Browser, Live TV, and Video Player share
 * one unified live tunnel state without duplicate ViewModels or per-screen state.
 */
@Composable
fun SharedShreeVpnDialog(
    settings: NexusSettingsState,
    palette: NexusPalette,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onClose: () -> Unit,
    bookmarks: List<BrowserBookmark> = emptyList(),
    showSiteRulesTab: Boolean = bookmarks.isNotEmpty(),
    contextSubtitle: String? = null,
    onToggleBookmarkVpn: (String) -> Unit = {},
    onOpenBookmarkWithVpn: (BrowserBookmark) -> Unit = {}
) {
    val context = LocalContext.current
    val vpnNodes by BrowserVpnManager.nodesFlow.collectAsStateWithLifecycle()
    val activeNode by BrowserVpnManager.activeNodeFlow.collectAsStateWithLifecycle()
    val isPingingNodes by BrowserVpnManager.isPingingFlow.collectAsStateWithLifecycle()
    val tunnelStatusText by BrowserVpnManager.statusTextFlow.collectAsStateWithLifecycle()
    val isSystemVpnActive by BrowserVpnManager.isSystemVpnFlow.collectAsStateWithLifecycle()

    // Restore cached nodes immediately and auto-ping live relays when stale/empty
    androidx.compose.runtime.LaunchedEffect(Unit) {
        BrowserVpnManager.refreshSystemVpnState(context)
        BrowserVpnManager.restoreCachedNodes(context)
        val shouldAutoPing = (BrowserVpnManager.nodesFlow.value.isEmpty() ||
            (settings.browserVpnAutoPingOnOpen && BrowserVpnManager.isNodeCacheStale())) &&
            !BrowserVpnManager.isPingingFlow.value
        if (shouldAutoPing) {
            BrowserVpnManager.refreshNodesAndConnect(
                context = context,
                settings = settings,
                autoConnectIfEnabled = settings.browserVpnEnabled
            )
        }
    }

    BrowserVpnPanel(
        settings = settings,
        palette = palette,
        bookmarks = bookmarks,
        tunnelStatusText = tunnelStatusText,
        isSystemVpnActive = isSystemVpnActive,
        vpnNodes = vpnNodes,
        isPingingNodes = isPingingNodes,
        activeNode = activeNode,
        onRefreshNodes = {
            BrowserVpnManager.refreshNodesAndConnect(
                context = context,
                settings = settings,
                autoConnectIfEnabled = settings.browserVpnEnabled
            )
        },
        onSelectCountry = { code ->
            onUpdateSettings(
                settings.copy(
                    browserVpnEnabled = true,
                    browserVpnModeId = BrowserVpnMode.AUTO_COUNTRY.id,
                    browserVpnCountryCode = code
                )
            )
        },
        onFailoverNode = {
            BrowserVpnManager.failoverAndReconnect(context = context, settings = settings)
        },
        onUpdateSettings = onUpdateSettings,
        onToggleBookmarkVpn = onToggleBookmarkVpn,
        onOpenBookmarkWithVpn = onOpenBookmarkWithVpn,
        onRefreshSystemVpn = { BrowserVpnManager.refreshSystemVpnState(context) },
        onClose = onClose,
        showSiteRulesTab = showSiteRulesTab,
        contextSubtitle = contextSubtitle
    )
}

/**
 * Shared reactive ShreeVPN status/trigger pill for headers, cinema bars, and fullscreen OSDs.
 * Reads live state directly from [BrowserVpnManager] so Browser, Live TV, and Video Player stay 100% synced.
 */
@Composable
fun ShreeVpnTriggerPill(
    settings: NexusSettingsState,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    isActivePanel: Boolean = false,
    cinemaStyle: Boolean = false,
    compactLabel: Boolean = false,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val activeNode by BrowserVpnManager.activeNodeFlow.collectAsStateWithLifecycle()
    val isPinging by BrowserVpnManager.isPingingFlow.collectAsStateWithLifecycle()
    val isSystemVpn by BrowserVpnManager.isSystemVpnFlow.collectAsStateWithLifecycle()

    val isProtected = settings.browserVpnEnabled || isSystemVpn
    val badgeText = when {
        isPinging -> if (compactLabel) "..." else "Pinging"
        settings.browserVpnEnabled && activeNode != null -> {
            val node = activeNode!!
            if (compactLabel) "${node.flag} ${node.countryCode}" else "${node.flag} ${node.pingMs}ms"
        }
        settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.CUSTOM_PROXY -> "PROXY"
        settings.browserVpnEnabled -> settings.browserVpnCountryCode
        isSystemVpn -> "SYS VPN"
        else -> "VPN"
    }

    val containerModifier = if (cinemaStyle) {
        modifier
            .height(metrics.controlPillHeight)
            .cinemaCircleFocusable(palette.accent, isActive = isActivePanel || isProtected) { onClick() }
            .padding(horizontal = tokens.spaceSm)
    } else {
        modifier
            .height(metrics.toolbarBtnHeight)
            .tvGlassFocusable(palette = palette, isSelected = isActivePanel || isProtected, cornerRadius = tokens.radiusSm) {
                onClick()
            }
            .padding(horizontal = tokens.spaceSm)
    }

    Row(
        modifier = containerModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
    ) {
        Box(
            modifier = Modifier
                .size(metrics.statusDotSize)
                .clip(CircleShape)
                .background(if (isProtected) Color(0xFF34D399) else palette.textMuted.copy(alpha = 0.55f))
        )
        VectorIcon(
            type = "VPN",
            tint = if (isProtected) palette.accent else if (cinemaStyle) Color.White else palette.textMuted,
            modifier = Modifier.size(metrics.iconSm)
        )
        Text(
            text = badgeText,
            color = if (isProtected) palette.accent else if (cinemaStyle) Color.White else palette.textSecondary,
            fontSize = metrics.microSp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * Desktop Extension-Grade ShreeVPN Pro Command Center:
 * - Left Telemetry & Switch Pane: Hero Connection Switch, Auto-Failover trigger, and live Exit-IP Verifier.
 * - Right Workspace Pane: Segmented tabs for Country Relays, Custom Proxy (with Orbot presets), System VPN, and optional Site Rules.
 * - 100% dynamically sized via LocalNexusMetrics & LocalNexusTokens with zero hardcoded dp/sp values.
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
    onClose: () -> Unit,
    showSiteRulesTab: Boolean = true,
    contextSubtitle: String? = null
) {
    val context = LocalContext.current
    val tokens = LocalNexusTokens.current
    val scope = rememberCoroutineScope()
    val heroToggleFocus = remember { FocusRequester() }

    // Sync initial workspace tab to currently configured VPN routing mode.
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
        settings.browserVpnEnabled && activeNode != null -> "IN-APP TUNNEL • ${activeNode.flag} ${activeNode.pingMs}ms"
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
            val safeTokens = LocalNexusTokens.current
            val isSplitDesktop = !safeMetrics.isCompact

            // Dedicated root modal container plus 4 isolated sub-panes for split-screen TV navigation.
            val vpnModalLayer = rememberTvDpadLayer("vpn_modal_root")
            val vpnHeaderLayer = rememberTvDpadLayer("vpn_header")
            val vpnControlLayer = rememberTvDpadLayer("vpn_control")
            val vpnTabsLayer = rememberTvDpadLayer("vpn_tabs")
            val vpnBodyLayer = rememberTvDpadLayer("vpn_body")
            var lastRightPane by remember { mutableStateOf<TvDpadLayer?>(null) }

            vpnModalLayer.preferredInitialLayer = if (isSplitDesktop) vpnControlLayer else null
            DisposableEffect(vpnModalLayer, vpnHeaderLayer, vpnControlLayer, vpnTabsLayer, vpnBodyLayer, isSplitDesktop) {
                if (isSplitDesktop) {
                    vpnModalLayer.linkSubLayer(vpnHeaderLayer)
                    vpnModalLayer.linkSubLayer(vpnControlLayer)
                    vpnModalLayer.linkSubLayer(vpnTabsLayer)
                    vpnModalLayer.linkSubLayer(vpnBodyLayer)
                } else {
                    vpnModalLayer.unlinkSubLayer(vpnHeaderLayer)
                    vpnModalLayer.unlinkSubLayer(vpnControlLayer)
                    vpnModalLayer.unlinkSubLayer(vpnTabsLayer)
                    vpnModalLayer.unlinkSubLayer(vpnBodyLayer)
                }
                onDispose {
                    vpnModalLayer.unlinkSubLayer(vpnHeaderLayer)
                    vpnModalLayer.unlinkSubLayer(vpnControlLayer)
                    vpnModalLayer.unlinkSubLayer(vpnTabsLayer)
                    vpnModalLayer.unlinkSubLayer(vpnBodyLayer)
                }
            }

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
                        .width(safeMetrics.dialogWidthWide)
                        .height(safeMetrics.dialogMaxHeight)
                        .cinemaDialogSurface(
                            palette = palette,
                            cornerRadius = tokens.radiusXl,
                            borderColor = Color.Transparent
                        )
                        .tvModalSurface(onDismiss = onClose, modalLayer = vpnModalLayer)
                        .padding(safeMetrics.dialogInnerPad),
                    verticalArrangement = Arrangement.spacedBy(safeTokens.spaceMd)
                ) {
                    // 1. Sleek Borderless Command Header Bar (isolated pane in split TV mode)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isSplitDesktop) {
                                    Modifier.tvDpadPaneLayer(
                                        layer = vpnHeaderLayer,
                                        isActive = true,
                                        exitLeftToSidebar = false,
                                        wrapRightToNextRow = false,
                                        parentModalLayer = vpnModalLayer,
                                        onEdgeOverflow = { dir ->
                                            when (dir) {
                                                TvDpadDirection.DOWN -> {
                                                    val target = lastRightPane ?: vpnTabsLayer
                                                    target.restoreLastOrFirstFocus(forceSelfFocus = true)
                                                    true
                                                }
                                                TvDpadDirection.LEFT -> {
                                                    vpnControlLayer.restoreLastOrFirstFocus(forceSelfFocus = true)
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(safeTokens.spaceSm),
                            modifier = Modifier.weight(1f)
                        ) {
                            // Luminous borderless shield orb
                            Box(
                                modifier = Modifier
                                    .size(safeMetrics.badgeSquareSize)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            colors = if (isTunnelProtected) {
                                                listOf(palette.accent.copy(alpha = 0.34f), palette.accent.copy(alpha = 0.10f))
                                            } else {
                                                listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.04f))
                                            }
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("VPN", if (isTunnelProtected) palette.accent else palette.textMuted, Modifier.size(safeMetrics.iconMd))
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(safeTokens.spaceXs * 0.5f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(safeTokens.spaceSm)
                                ) {
                                    Text("ShreeVPN Pro", color = palette.textPrimary, fontSize = safeMetrics.titleSp, fontWeight = FontWeight.Bold)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(safeTokens.spaceXs),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(safeTokens.radiusSm))
                                            .background(if (isTunnelProtected) Color(0x2834D399) else Color.White.copy(alpha = 0.06f))
                                            .padding(horizontal = safeTokens.spaceSm, vertical = safeTokens.spaceXs * 0.5f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(safeMetrics.statusDotSize)
                                                .clip(CircleShape)
                                                .background(if (isTunnelProtected) Color(0xFF34D399) else palette.textMuted)
                                        )
                                        Text(
                                            text = statusBadgeText,
                                            color = if (isTunnelProtected) Color(0xFF6EE7B7) else palette.textMuted,
                                            fontSize = safeMetrics.microSp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Text(
                                    text = contextSubtitle?.takeIf { it.isNotBlank() }?.let { "$it • $tunnelStatusText" } ?: tunnelStatusText,
                                    color = palette.textSecondary,
                                    fontSize = safeMetrics.captionSp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(safeTokens.spaceSm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .testTag("vpn_refresh_relays")
                                    .tvGlassFocusable(palette = palette, cornerRadius = safeTokens.radiusSm) { onRefreshNodes() }
                                    .padding(horizontal = safeTokens.spaceSm, vertical = safeTokens.spaceXs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(safeTokens.spaceXs)
                            ) {
                                VectorIcon("REFRESH", palette.accent, Modifier.size(safeMetrics.iconSm))
                                Text(
                                    text = if (isPingingNodes) "Pinging..." else "Ping Relays",
                                    color = palette.accent,
                                    fontSize = safeMetrics.captionSp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(safeMetrics.toolbarBtnHeight)
                                    .testTag("vpn_close_btn")
                                    .cinemaCircleFocusable(palette.accent) { onClose() },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("CLOSE", Color.White, Modifier.size(safeMetrics.iconSm))
                            }
                        }
                    }

                    // 2. Responsive Split-Pane (TV/Tablet) or Single Scroll Column (Compact Phone)
                    val verifyExitIpAction = {
                        if (!isVerifyingIp) {
                            isVerifyingIp = true
                            scope.launch {
                                val result = BrowserVpnManager.verifyExitIp(
                                    useTunnel = settings.browserVpnEnabled,
                                    mode = settings.browserVpnMode,
                                    customHost = settings.browserVpnProxyHost,
                                    customPort = settings.browserVpnProxyPort,
                                    activeRelay = activeNode
                                )
                                exitInfo = result
                                isVerifyingIp = false
                                if (result == null) {
                                    Toast.makeText(context, "Relay probe failed - try Switch Relay or Direct", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }

                    if (isSplitDesktop) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(safeTokens.spaceMd)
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
                                onVerifyExitIp = verifyExitIpAction,
                                modifier = Modifier
                                    .weight(0.38f)
                                    .fillMaxHeight()
                                    .tvDpadPaneLayer(
                                        layer = vpnControlLayer,
                                        isActive = true,
                                        exitLeftToSidebar = false,
                                        wrapRightToNextRow = false,
                                        parentModalLayer = vpnModalLayer,
                                        onEdgeOverflow = { dir ->
                                            when (dir) {
                                                TvDpadDirection.UP -> {
                                                    vpnHeaderLayer.restoreLastOrFirstFocus(forceSelfFocus = true)
                                                    true
                                                }
                                                TvDpadDirection.RIGHT -> {
                                                    val preferred = lastRightPane ?: vpnTabsLayer
                                                    preferred.restoreLastOrFirstFocus(forceSelfFocus = true)
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                    )
                            )

                            VpnRightWorkspacePane(
                                activeTab = activeTab,
                                showSiteRulesTab = showSiteRulesTab,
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
                                parentModalLayer = vpnModalLayer,
                                headerLayer = vpnHeaderLayer,
                                controlLayer = vpnControlLayer,
                                tabsLayer = vpnTabsLayer,
                                bodyLayer = vpnBodyLayer,
                                onRightPaneActive = { lastRightPane = it },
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
                            verticalArrangement = Arrangement.spacedBy(safeTokens.spaceMd)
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
                                onVerifyExitIp = verifyExitIpAction,
                                modifier = Modifier.fillMaxWidth()
                            )
                            VpnRightWorkspacePane(
                                activeTab = activeTab,
                                showSiteRulesTab = showSiteRulesTab,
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

// Left borderless frosted control & live exit-IP telemetry column with luminous Power-Orb hero trigger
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
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val isProtected = settings.browserVpnEnabled || isSystemVpnActive

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(tokens.radiusLg))
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        if (isProtected) palette.accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f),
                        Color(0x3602060A)
                    )
                )
            )
            .padding(tokens.spaceMd),
        verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
    ) {
        // Master Connect / Disconnect Power-Orb Card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(heroToggleFocus)
                .testTag("vpn_master_toggle")
                .tvGlassFocusable(palette = palette, isSelected = settings.browserVpnEnabled, cornerRadius = tokens.radiusLg) {
                    onToggleTunnel()
                }
                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceMd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            // Glowing Power-Orb indicator reflecting live tunnel protection state
            Box(
                modifier = Modifier
                    .size(metrics.badgeSquareSize)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = if (settings.browserVpnEnabled) {
                                listOf(palette.accent.copy(alpha = 0.85f), palette.accent.copy(alpha = 0.28f))
                            } else {
                                listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.04f))
                            }
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(
                    type = "VPN",
                    tint = if (settings.browserVpnEnabled) Color(0xFF041012) else palette.textPrimary,
                    modifier = Modifier.size(metrics.iconMd)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.5f)
            ) {
                Text(
                    text = if (settings.browserVpnEnabled) "Tunnel Protected" else "Connect ShreeVPN",
                    color = if (settings.browserVpnEnabled) palette.accent else palette.textPrimary,
                    fontSize = metrics.bodySp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        settings.browserVpnEnabled && activeNode != null -> "${activeNode.flag} ${activeNode.countryName} (${activeNode.pingMs}ms)"
                        settings.browserVpnEnabled -> settings.browserVpnMode.label
                        fastestGlobal != null -> "Fastest Ready: ${fastestGlobal.flag} ${fastestGlobal.pingMs}ms"
                        else -> "In-app Browser + Stream tunnel + WebRTC guard"
                    },
                    color = palette.textSecondary,
                    fontSize = metrics.captionSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(tokens.radiusPill))
                    .background(if (settings.browserVpnEnabled) palette.accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
            ) {
                Text(
                    text = if (settings.browserVpnEnabled) "ON" else "OFF",
                    color = if (settings.browserVpnEnabled) palette.accent else palette.textMuted,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        // Instant Auto-Failover Action when Auto/Country Relay is active
        if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vpn_failover_btn")
                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd) { onFailoverNode() }
                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
            ) {
                VectorIcon("REFRESH", palette.secondary, Modifier.size(metrics.iconSm))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Switch Fastest Relay", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                    Text("Instant health-checked failover to next live node", color = palette.textMuted, fontSize = metrics.microSp)
                }
            }
        }

        // Borderless Public Exit IP & Tunnel Integrity Probe Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(tokens.radiusMd))
                .background(Color(0x4202060B))
                .padding(tokens.spaceMd),
            verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Public Exit IP", color = palette.textSecondary, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.radiusPill))
                        .background(if (settings.browserVpnBlockWebRtc) Color(0x2434D399) else Color.White.copy(alpha = 0.06f))
                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs * 0.5f)
                ) {
                    Text(
                        text = if (settings.browserVpnBlockWebRtc) "WebRTC Shielded" else "WebRTC Open",
                        color = if (settings.browserVpnBlockWebRtc) Color(0xFF6EE7B7) else palette.textMuted,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (exitInfo != null) {
                Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.5f)) {
                    Text(
                        text = exitInfo.ip,
                        color = palette.textPrimary,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "${exitInfo.locationLabel.ifBlank { exitInfo.countryCode }} • ${exitInfo.latencyMs}ms • ${if (exitInfo.viaTunnel) "Tunneled" else "Direct"}",
                        color = if (exitInfo.viaTunnel) Color(0xFF6EE7B7) else palette.textMuted,
                        fontSize = metrics.microSp
                    )
                }
            } else {
                Text(
                    text = "Run live probe to verify routed IP & country.",
                    color = palette.textMuted,
                    fontSize = metrics.microSp
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vpn_verify_exit_ip")
                    .tvGlassFocusable(palette = palette, isSelected = exitInfo != null, cornerRadius = tokens.radiusPill) {
                        onVerifyExitIp()
                    }
                    .padding(vertical = tokens.spaceSm),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isVerifyingIp) "Probing Tunnel..." else "Verify Exit IP",
                    color = palette.accent,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.weight(1f, fill = false))

        Text(
            text = buildString {
                append("In-App Scope Only (ShreeSurf + Live TV/Streams)")
                append(if (proxyOverrideSupported) " • ProxyController: Ready" else " • Stream Proxy Only")
                if (isSystemVpnActive) append(" • System VPN Detected")
            },
            color = palette.textMuted,
            fontSize = metrics.microSp,
            maxLines = 2
        )
    }
}

/**
 * Right workspace pane providing Locations grid, Custom HTTP/SOCKS5 Proxy config,
 * System VPN inspector, and Per-Bookmark Privacy Rules.
 */
@Composable
private fun VpnRightWorkspacePane(
    activeTab: VpnWorkspaceTab,
    showSiteRulesTab: Boolean,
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
    modifier: Modifier = Modifier,
    parentModalLayer: TvDpadLayer? = null,
    headerLayer: TvDpadLayer? = null,
    controlLayer: TvDpadLayer? = null,
    tabsLayer: TvDpadLayer? = null,
    bodyLayer: TvDpadLayer? = null,
    onRightPaneActive: ((TvDpadLayer) -> Unit)? = null
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val rightScroll = rememberScrollState()
    val fastestGlobal = remember(vpnNodes) { vpnNodes.minByOrNull { it.pingMs } }
    val visibleTabs = remember(showSiteRulesTab) {
        if (showSiteRulesTab) {
            VpnWorkspaceTab.entries
        } else {
            VpnWorkspaceTab.entries.filterNot { it == VpnWorkspaceTab.SITE_RULES }
        }
    }

    // Reset right-pane scroll position on tab switch so new tab controls start neatly at the top.
    LaunchedEffect(activeTab) {
        rightScroll.scrollTo(0)
    }

    val splitPanesEnabled = parentModalLayer != null && tabsLayer != null && bodyLayer != null

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
    ) {
        // Floating borderless workspace capsule tab strip (isolated pane in split TV mode).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (splitPanesEnabled) {
                        Modifier.tvDpadPaneLayer(
                            layer = tabsLayer!!,
                            isActive = true,
                            exitLeftToSidebar = false,
                            wrapRightToNextRow = false,
                            parentModalLayer = parentModalLayer,
                            onEdgeOverflow = { dir ->
                                when (dir) {
                                    TvDpadDirection.UP -> {
                                        headerLayer?.restoreLastOrFirstFocus(forceSelfFocus = true)
                                        headerLayer != null
                                    }
                                    TvDpadDirection.DOWN -> {
                                        onRightPaneActive?.invoke(bodyLayer!!)
                                        bodyLayer!!.focusFirstItem()
                                        true
                                    }
                                    TvDpadDirection.LEFT -> {
                                        controlLayer?.restoreLastOrFirstFocus(forceSelfFocus = true)
                                        controlLayer != null
                                    }
                                    else -> false
                                }
                            }
                        )
                    } else {
                        Modifier
                    }
                ),
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            visibleTabs.forEach { tab ->
                CinemaFloatingTabPill(
                    label = tab.label,
                    leadingIcon = tab.icon,
                    isSelected = activeTab == tab,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                ) {
                    if (splitPanesEnabled) {
                        onRightPaneActive?.invoke(tabsLayer!!)
                    }
                    onSelectTab(tab)
                }
            }
        }

        // Scrollable Tab Body wired into its own isolated TvDpadLayer in split TV mode.
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .then(
                    if (splitPanesEnabled) {
                        Modifier.tvDpadPaneLayer(
                            layer = bodyLayer!!,
                            isActive = true,
                            exitLeftToSidebar = false,
                            wrapRightToNextRow = true,
                            parentModalLayer = parentModalLayer,
                            onEdgeOverflow = { dir ->
                                when (dir) {
                                    TvDpadDirection.UP -> {
                                        onRightPaneActive?.invoke(tabsLayer!!)
                                        tabsLayer!!.restoreLastOrFirstFocus(forceSelfFocus = true)
                                        true
                                    }
                                    TvDpadDirection.LEFT -> {
                                        controlLayer?.restoreLastOrFirstFocus(forceSelfFocus = true)
                                        controlLayer != null
                                    }
                                    else -> false
                                }
                            }
                        )
                    } else {
                        Modifier
                    }
                )
                .tvDpadScrollContainer(rightScroll, isVertical = true)
                .verticalScroll(rightScroll),
            verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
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
                            .tvGlassFocusable(palette = palette, isSelected = isAutoSelected, cornerRadius = tokens.radiusMd) {
                                onSelectCountry("AUTO")
                            }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "⚡ Auto — Fastest Live Relay",
                                color = if (isAutoSelected) palette.accent else palette.textPrimary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (fastestGlobal != null) {
                                    "Best measured node: ${fastestGlobal.flag} ${fastestGlobal.countryName} (${fastestGlobal.pingMs}ms)"
                                } else {
                                    "Automatically routes ShreeSurf & streams through fastest HTTPS relay"
                                },
                                color = palette.textMuted,
                                fontSize = metrics.microSp
                            )
                        }
                        if (isAutoSelected) {
                            Text("ACTIVE", color = palette.accent, fontSize = metrics.microSp, fontWeight = FontWeight.ExtraBold)
                        }
                    }

                    // Dynamic 2-Column Country Relay Matrix sorted via smooth inline roll-down Sort By picker
                    var showLocationsSortMenu by remember { mutableStateOf(false) }
                    val activeSort = settings.browserVpnSort
                    val displayCountries = remember(vpnNodes, bestByCountry, settings.browserVpnCountryCode, activeSort) {
                        val base = BrowserVpnManager.countrySpecsFromNodes(
                            nodes = vpnNodes,
                            selectedCountryCode = settings.browserVpnCountryCode
                        )
                        when (activeSort) {
                            VpnSortOption.PING_ASC -> base.sortedWith(
                                compareBy<BrowserVpnManager.CountrySpec> { bestByCountry[it.code]?.pingMs ?: Int.MAX_VALUE }
                                    .thenBy { it.name }
                            )
                            VpnSortOption.ONLINE_FIRST -> base.sortedWith(
                                compareBy<BrowserVpnManager.CountrySpec> { if (bestByCountry[it.code] != null) 0 else 1 }
                                    .thenBy { bestByCountry[it.code]?.pingMs ?: Int.MAX_VALUE }
                                    .thenBy { it.name }
                            )
                            VpnSortOption.COUNTRY_ASC -> base.sortedBy { it.name }
                            VpnSortOption.COUNTRY_DESC -> base.sortedByDescending { it.name }
                        }
                    }
                    val countryRows = remember(displayCountries) { displayCountries.chunked(2) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                isPingingNodes -> "Auto-pinging global relays..."
                                bestByCountry.isNotEmpty() -> "${bestByCountry.size} live countries • ${vpnNodes.size} relays"
                                else -> "Global relays (${displayCountries.size} standby)"
                            },
                            color = palette.textSecondary,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            modifier = Modifier
                                .testTag("vpn_locations_sort_btn")
                                .tvGlassFocusable(palette = palette, isSelected = showLocationsSortMenu, cornerRadius = tokens.radiusSm) {
                                    showLocationsSortMenu = !showLocationsSortMenu
                                }
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            VectorIcon("SORT", palette.accent, Modifier.size(metrics.iconXs))
                            Text(
                                text = "Sort: ${activeSort.label} ${if (showLocationsSortMenu) "▾" else "›"}",
                                color = palette.accent,
                                fontSize = metrics.microSp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    // Smooth borderless slide-in Sort & Auto-Ping selector as a true nested modal layer.
                    val locationsSortFirstFocus = remember { FocusRequester() }
                    BackHandler(enabled = showLocationsSortMenu) {
                        showLocationsSortMenu = false
                    }
                    AnimatedVisibility(
                        visible = showLocationsSortMenu,
                        enter = slideInVertically(tween(180)) { -it / 3 } + fadeIn(tween(140)),
                        exit = slideOutVertically(tween(140)) { -it / 3 } + fadeOut(tween(100))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(Color(0xD8050B11))
                                .tvModalSurface(
                                    onDismiss = { showLocationsSortMenu = false },
                                    lockFocusExit = showLocationsSortMenu
                                )
                                .padding(tokens.spaceSm),
                            verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            TvModalFocusAnchor(
                                focusRequester = locationsSortFirstFocus,
                                enabled = showLocationsSortMenu,
                                keys = arrayOf("vpnLocationsSort", showLocationsSortMenu)
                            )
                            VpnSortOption.entries.forEachIndexed { index, option ->
                                val isChosen = activeSort == option
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(if (index == 0) Modifier.focusRequester(locationsSortFirstFocus) else Modifier)
                                        .testTag("vpn_sort_opt_${option.id}")
                                        .tvGlassFocusable(palette = palette, isSelected = isChosen, cornerRadius = tokens.radiusSm) {
                                            onUpdateSettings(settings.copy(browserVpnSortId = option.id))
                                            showLocationsSortMenu = false
                                        }
                                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = option.label,
                                            color = if (isChosen) palette.accent else palette.textPrimary,
                                            fontSize = metrics.captionSp,
                                            fontWeight = if (isChosen) FontWeight.Bold else FontWeight.SemiBold
                                        )
                                        Text(
                                            text = option.subtitle,
                                            color = palette.textMuted,
                                            fontSize = metrics.microSp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isChosen) {
                                        VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconXs))
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("vpn_auto_ping_open_toggle")
                                    .tvGlassFocusable(palette = palette, isSelected = settings.browserVpnAutoPingOnOpen, cornerRadius = tokens.radiusSm) {
                                        onUpdateSettings(settings.copy(browserVpnAutoPingOnOpen = !settings.browserVpnAutoPingOnOpen))
                                    }
                                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Auto-Ping Relays on Open",
                                    color = palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = if (settings.browserVpnAutoPingOnOpen) "ON" else "OFF",
                                    color = if (settings.browserVpnAutoPingOnOpen) palette.accent else palette.textMuted,
                                    fontSize = metrics.microSp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        countryRows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                            ) {
                                pair.forEach { spec ->
                                    val best = bestByCountry[spec.code]
                                    val selected = settings.browserVpnEnabled &&
                                        settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY &&
                                        settings.browserVpnCountryCode.equals(spec.code, ignoreCase = true)
                                    val pingText = when {
                                        best != null -> "${best.pingMs}ms"
                                        isPingingNodes -> "..."
                                        else -> "Standby"
                                    }
                                    val pingColor = when {
                                        best != null && best.pingMs < 400 -> Color(0xFF34D399)
                                        best != null -> Color(0xFFFBBF24)
                                        else -> palette.textMuted
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("vpn_country_${spec.code}")
                                            .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = tokens.radiusMd) {
                                                onSelectCountry(spec.code)
                                            }
                                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(spec.flag, fontSize = metrics.headingSp)
                                            Text(
                                                text = spec.name,
                                                color = if (selected) palette.accent else palette.textPrimary,
                                                fontSize = metrics.labelSp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(metrics.statusDotSize)
                                                    .clip(CircleShape)
                                                    .background(pingColor)
                                            )
                                            Text(pingText, color = pingColor, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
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
                        text = "Route ShreeSurf & in-app streams through Orbot (Tor) or any HTTP/HTTPS/SOCKS5 proxy — zero system-wide VPN.",
                        color = palette.textSecondary,
                        fontSize = metrics.captionSp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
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
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        TvGlassTextField(
                            value = customHost,
                            onValueChange = onCustomHostChange,
                            placeholder = "Proxy Host (e.g. 127.0.0.1 or socks5://ip)",
                            palette = palette,
                            fontSize = metrics.labelSp,
                            cornerRadius = tokens.radiusSm,
                            horizontalPadding = tokens.spaceSm,
                            verticalPadding = tokens.spaceSm,
                            imeAction = ImeAction.Next,
                            modifier = Modifier.weight(0.68f)
                        )
                        TvGlassTextField(
                            value = customPortText,
                            onValueChange = onCustomPortChange,
                            placeholder = "Port",
                            palette = palette,
                            fontSize = metrics.labelSp,
                            cornerRadius = tokens.radiusSm,
                            horizontalPadding = tokens.spaceSm,
                            verticalPadding = tokens.spaceSm,
                            imeAction = ImeAction.Done,
                            qrButtonLabel = "QR",
                            qrFieldLabel = "Proxy Port",
                            modifier = Modifier.weight(0.32f)
                        )
                    }
                    VpnActionButton(
                        label = "Save & Connect Proxy",
                        palette = palette,
                        highlighted = settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.CUSTOM_PROXY,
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
                    val openVpnNodes by BrowserVpnManager.openVpnNodesFlow.collectAsStateWithLifecycle()
                    val isLoadingOpenVpn by BrowserVpnManager.isLoadingOpenVpnFlow.collectAsStateWithLifecycle()
                    val openVpnStatus by BrowserVpnManager.openVpnStatusFlow.collectAsStateWithLifecycle()

                    // Auto-load public VPNGate open-source OpenVPN servers when tab opens
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        if (openVpnNodes.isEmpty() && !isLoadingOpenVpn) {
                            BrowserVpnManager.refreshOpenVpnRelays()
                        }
                    }

                    // Borderless system tunnel detector banner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(tokens.radiusMd))
                            .background(if (isSystemVpnActive) Color(0x2034D399) else Color(0x36050B11))
                            .padding(tokens.spaceMd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.statusDotSize)
                                .clip(CircleShape)
                                .background(if (isSystemVpnActive) Color(0xFF34D399) else palette.textMuted)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isSystemVpnActive) "Device System VPN / OpenVPN Active" else "No System VPN Tunnel Active",
                                color = palette.textPrimary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Detects OpenVPN, WireGuard, Cloudflare WARP, or ProtonVPN tunnels.",
                                color = palette.textMuted,
                                fontSize = metrics.microSp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        VpnActionButton(
                            label = "Use System Tunnel",
                            palette = palette,
                            modifier = Modifier.weight(1f),
                            highlighted = settings.browserVpnMode == BrowserVpnMode.SYSTEM_VPN && settings.browserVpnEnabled
                        ) {
                            onRefreshSystemVpn()
                            onUpdateSettings(
                                settings.copy(
                                    browserVpnEnabled = true,
                                    browserVpnModeId = BrowserVpnMode.SYSTEM_VPN.id
                                )
                            )
                        }
                        VpnActionButton("Android VPN Settings", palette, Modifier.weight(1f)) {
                            BrowserVpnManager.openSystemVpnSettings(context)
                        }
                    }

                    // Open-Source VPNGate OpenVPN Relay Directory (.ovpn 1-click import) + Sort roll-down
                    var openVpnSort by remember { mutableStateOf(OpenVpnSortOption.PING_ASC) }
                    var showOpenVpnSortMenu by remember { mutableStateOf(false) }
                    val sortedOpenVpnNodes = remember(openVpnNodes, openVpnSort) {
                        when (openVpnSort) {
                            OpenVpnSortOption.PING_ASC -> openVpnNodes.sortedWith(
                                compareBy<BrowserVpnManager.OpenVpnRelayNode> { it.pingMs }.thenByDescending { it.speedMbps }
                            )
                            OpenVpnSortOption.SPEED_DESC -> openVpnNodes.sortedWith(
                                compareByDescending<BrowserVpnManager.OpenVpnRelayNode> { it.speedMbps }.thenBy { it.pingMs }
                            )
                            OpenVpnSortOption.COUNTRY_ASC -> openVpnNodes.sortedWith(
                                compareBy<BrowserVpnManager.OpenVpnRelayNode> { it.countryName }.thenBy { it.pingMs }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = tokens.spaceXs),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "VPNGate Open-Source OpenVPN",
                                color = palette.textPrimary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = openVpnStatus,
                                color = palette.textMuted,
                                fontSize = metrics.microSp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .testTag("vpn_openvpn_sort_btn")
                                    .tvGlassFocusable(palette = palette, isSelected = showOpenVpnSortMenu, cornerRadius = tokens.radiusSm) {
                                        showOpenVpnSortMenu = !showOpenVpnSortMenu
                                    }
                                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                            ) {
                                VectorIcon("SORT", palette.accent, Modifier.size(metrics.iconXs))
                                Text(
                                    text = "${openVpnSort.label} ${if (showOpenVpnSortMenu) "▾" else "›"}",
                                    color = palette.accent,
                                    fontSize = metrics.microSp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .testTag("vpn_refresh_openvpn_btn")
                                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                        BrowserVpnManager.refreshOpenVpnRelays()
                                    }
                                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                            ) {
                                VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconXs))
                                Text(
                                    text = if (isLoadingOpenVpn) "Loading..." else "Refresh",
                                    color = palette.accent,
                                    fontSize = metrics.microSp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Borderless OpenVPN sort menu as a true nested modal layer with isolated Back handling.
                    val openVpnSortFirstFocus = remember { FocusRequester() }
                    BackHandler(enabled = showOpenVpnSortMenu) {
                        showOpenVpnSortMenu = false
                    }
                    AnimatedVisibility(
                        visible = showOpenVpnSortMenu,
                        enter = slideInVertically(tween(180)) { -it / 3 } + fadeIn(tween(140)),
                        exit = slideOutVertically(tween(140)) { -it / 3 } + fadeOut(tween(100))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(Color(0xD8050B11))
                                .tvModalSurface(
                                    onDismiss = { showOpenVpnSortMenu = false },
                                    lockFocusExit = showOpenVpnSortMenu
                                )
                                .padding(tokens.spaceXs),
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            TvModalFocusAnchor(
                                focusRequester = openVpnSortFirstFocus,
                                enabled = showOpenVpnSortMenu,
                                keys = arrayOf("vpnOpenVpnSort", showOpenVpnSortMenu)
                            )
                            OpenVpnSortOption.entries.forEachIndexed { index, option ->
                                val isChosen = openVpnSort == option
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(if (index == 0) Modifier.focusRequester(openVpnSortFirstFocus) else Modifier)
                                        .tvGlassFocusable(palette = palette, isSelected = isChosen, cornerRadius = tokens.radiusSm) {
                                            openVpnSort = option
                                            showOpenVpnSortMenu = false
                                        }
                                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = option.label,
                                        color = if (isChosen) palette.accent else palette.textPrimary,
                                        fontSize = metrics.microSp,
                                        fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (sortedOpenVpnNodes.isNotEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            sortedOpenVpnNodes.forEach { ovpn ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("vpn_openvpn_${ovpn.countryCode}_${ovpn.ip}")
                                        .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd) {
                                            BrowserVpnManager.connectViaOpenVpnClient(context, ovpn)
                                            onUpdateSettings(
                                                settings.copy(
                                                    browserVpnEnabled = true,
                                                    browserVpnModeId = BrowserVpnMode.SYSTEM_VPN.id
                                                )
                                            )
                                        }
                                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(ovpn.flag, fontSize = metrics.headingSp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = ovpn.countryName,
                                                color = palette.textPrimary,
                                                fontSize = metrics.labelSp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${String.format(java.util.Locale.US, "%.1f", ovpn.speedMbps)} Mbps • ${ovpn.pingMs}ms • ${ovpn.sessions} users",
                                                color = palette.textMuted,
                                                fontSize = metrics.microSp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        text = "OpenVPN",
                                        color = palette.accent,
                                        fontSize = metrics.microSp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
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
                            fontSize = metrics.captionSp,
                            modifier = Modifier.padding(vertical = tokens.spaceSm)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)) {
                            bookmarks.forEach { bm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(tokens.radiusMd))
                                        .background(Color(0x36050B11))
                                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.title, color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(bm.url, color = palette.textMuted, fontSize = metrics.microSp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, isSelected = bm.useVpn, cornerRadius = tokens.radiusSm) {
                                                onToggleBookmarkVpn(bm.id)
                                            }
                                            .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
                                    ) {
                                        Text(
                                            text = if (bm.useVpn) "VPN On" else "Direct",
                                            color = if (bm.useVpn) palette.accent else palette.textMuted,
                                            fontSize = metrics.microSp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                                onOpenBookmarkWithVpn(bm)
                                            }
                                            .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
                                    ) {
                                        Text("Open", color = palette.textPrimary, fontSize = metrics.microSp, fontWeight = FontWeight.SemiBold)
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

/**
 * Shared dynamic-sized action button used across VPN Proxy and System tabs.
 */
@Composable
private fun VpnActionButton(
    label: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Box(
        modifier = modifier
            .tvGlassFocusable(palette = palette, isSelected = highlighted, cornerRadius = tokens.radiusMd, onClick = onClick)
            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (highlighted) palette.accent else palette.textPrimary,
            fontSize = metrics.labelSp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Shared dynamic-sized toggle switch row for ShreeVPN site privacy flags.
 */
@Composable
private fun VpnToggleOption(
    label: String,
    subtitle: String,
    checked: Boolean,
    palette: NexusPalette,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = checked, cornerRadius = tokens.radiusMd, onClick = onClick)
            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = tokens.spaceSm)) {
            Text(label, color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = palette.textMuted, fontSize = metrics.microSp)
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
