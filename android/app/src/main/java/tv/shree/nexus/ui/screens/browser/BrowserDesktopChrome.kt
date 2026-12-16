package tv.shree.nexus.ui.screens.browser

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.tvGlassFocusable

/**
 * Modern Desktop Browser Chrome for ShreeSurf:
 * - Row 0: Sculpted Desktop Tab Strip (flat Row with <=3 tabs for zero-delay D-Pad traversal)
 *          + Virtual Pointer Cursor toggle + "+ New Tab" quota pill.
 * - Row 1: Unified Desktop Command Toolbar (Back / Forward / Reload / Home + Frosted Omnibox
 *          with HTTPS Shield, Clear, Bookmark Star, Phone QR Beam, Go + Desktop Extensions strip:
 *          ShreeVPN, ShreeShield, StreamRadar, History, Full-Width).
 */
@Composable
fun BrowserDesktopChrome(
    session: ShreeSurfSession,
    settings: NexusSettingsState,
    palette: NexusPalette,
    bookmarks: List<BrowserBookmark>,
    isBrowserFullWidth: Boolean,
    omniboxFocus: FocusRequester,
    toolbarShieldFocus: FocusRequester,
    toolbarStreamRadarFocus: FocusRequester,
    onToggleFullWidth: () -> Unit,
    onToggleCursor: () -> Unit,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onRemoveBookmark: (id: String) -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val maxAllowedTabs = settings.browserMaxTabs.coerceIn(1, 3)
    val isStartPage = session.isStartPage
    val isCompact = metrics.isCompact
    val barPadH = metrics.pctW(0.014f, min = 8.dp, max = 16.dp)
    val barGap = metrics.browserGap
    val tabStripBg = lerp(palette.bgTop, Color(0xFF040709), 0.45f).copy(alpha = 0.96f)
    val commandBarBg = lerp(palette.cardSurfaceBase, palette.bgMid, 0.28f).copy(alpha = 0.96f)
    val tabShape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 5.dp, bottomEnd = 5.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(commandBarBg)
    ) {
        // Row 0: Desktop Tab Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(tabStripBg)
                .padding(horizontal = barPadH, vertical = metrics.browserBarPadV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(barGap)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(barGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                session.tabs.forEachIndexed { tabIdx, tab ->
                    val selected = tab.id == session.activeTabId
                    val isTabStart = tab.url == BrowserTab.START_PAGE_URL
                    val tabBg = if (selected) {
                        palette.cardSurfaceBase.copy(alpha = 0.96f)
                    } else {
                        Color.White.copy(alpha = 0.04f)
                    }
                    val tabBorder = if (selected) {
                        palette.accent.copy(alpha = 0.55f)
                    } else {
                        Color.White.copy(alpha = 0.08f)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .widthIn(
                                min = metrics.pctW(0.14f, min = 110.dp, max = 165.dp),
                                max = metrics.pctW(0.28f, min = 180.dp, max = 280.dp)
                            )
                            .height(metrics.browserTabHeight)
                            .clip(tabShape)
                            .background(tabBg)
                            .border(if (selected) 1.dp else 0.7.dp, tabBorder, tabShape)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("surf_tab_$tabIdx")
                                .tvGlassFocusable(
                                    palette = palette,
                                    cornerRadius = 7.dp,
                                    borderlessWhenIdle = true
                                ) { session.selectTab(tab) }
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            selected && !isTabStart -> palette.accent
                                            selected -> palette.secondary
                                            else -> palette.textMuted.copy(alpha = 0.6f)
                                        }
                                    )
                            )
                            Text(
                                text = tab.title.ifBlank { "New Tab" },
                                color = if (selected) palette.textPrimary else palette.textSecondary,
                                fontSize = metrics.captionSp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (session.tabs.size > 1) {
                            Box(
                                modifier = Modifier
                                    .size((metrics.browserTabHeight - 6.dp).coerceAtLeast(20.dp))
                                    .testTag("surf_tab_${tabIdx}_close")
                                    .tvGlassFocusable(
                                        palette = palette,
                                        cornerRadius = 6.dp,
                                        borderlessWhenIdle = true
                                    ) { session.closeTab(tab.id) },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon(
                                    type = "CLOSE",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size((metrics.browserNavIconSize - 4.dp).coerceAtLeast(10.dp))
                                )
                            }
                        }
                    }
                }
            }

            // Desktop Cursor Toggle Pill
            Row(
                modifier = Modifier
                    .height(metrics.browserControlHeight)
                    .testTag("surf_cursor_toggle")
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = settings.virtualCursorEnabled,
                        cornerRadius = 8.dp,
                        borderlessWhenIdle = !settings.virtualCursorEnabled
                    ) { onToggleCursor() }
                    .padding(horizontal = metrics.pctW(0.008f, min = 6.dp, max = 10.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VectorIcon(
                    type = "CURSOR",
                    tint = if (settings.virtualCursorEnabled) palette.accent else palette.textMuted,
                    modifier = Modifier.size((metrics.browserNavIconSize - 2.dp).coerceAtLeast(12.dp))
                )
                if (!isCompact) {
                    Text(
                        text = if (settings.virtualCursorEnabled) "Cursor" else "D-Pad",
                        color = if (settings.virtualCursorEnabled) palette.accent else palette.textMuted,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // New Tab + Quota Pill
            Row(
                modifier = Modifier
                    .height(metrics.browserControlHeight)
                    .testTag("surf_new_tab")
                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                        session.createNewStartTab()
                    }
                    .padding(horizontal = metrics.pctW(0.008f, min = 6.dp, max = 10.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VectorIcon(
                    type = "PLUS",
                    tint = palette.accent,
                    modifier = Modifier.size((metrics.browserNavIconSize - 2.dp).coerceAtLeast(12.dp))
                )
                Text(
                    text = "${session.tabs.size}/$maxAllowedTabs",
                    color = palette.textSecondary,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Row 1: Unified Desktop Command / Address Toolbar
        val navBtnH = metrics.browserNavBtnHeight
        val navIconSz = metrics.browserNavIconSize
        val showClearBtn = (session.isAddressBarFocused || session.isClearBtnFocused) && session.urlInput.isNotEmpty()
        val isLoadingPage = !isStartPage && session.pageProgress in 1..99
        val matchingBookmark = bookmarks.firstOrNull { it.url == session.activeTab.url }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = barPadH, vertical = metrics.browserBarPadV + 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(barGap)
        ) {
            // Left Nav Cluster
            ChromeIconButton(
                icon = "BACK",
                palette = palette,
                enabledTint = !isStartPage,
                modifier = Modifier.testTag("surf_nav_back")
            ) {
                if (!isStartPage && session.activeWebView?.canGoBack() == true) {
                    session.resetSnifferForNewNavigation()
                    session.activeWebView?.goBack()
                } else if (!isStartPage) {
                    session.navigateTo(BrowserTab.START_PAGE_URL)
                }
            }

            if (!isCompact) {
                ChromeIconButton(
                    icon = "FORWARD",
                    palette = palette,
                    enabledTint = session.canGoForward,
                    modifier = Modifier.testTag("surf_nav_forward")
                ) {
                    if (!isStartPage && session.activeWebView?.canGoForward() == true) {
                        session.resetSnifferForNewNavigation()
                        session.activeWebView?.goForward()
                    }
                }
            }

            ChromeIconButton(
                icon = if (isLoadingPage) "CLOSE" else "REFRESH",
                palette = palette,
                enabledTint = !isStartPage,
                modifier = Modifier.testTag("surf_nav_refresh")
            ) {
                if (!isStartPage) {
                    if (isLoadingPage) {
                        session.activeWebView?.stopLoading()
                        session.pageProgress = 100
                    } else {
                        session.loadErrorMessage = null
                        session.activeWebView?.reload()
                    }
                }
            }

            ChromeIconButton(
                icon = "HOME",
                palette = palette,
                isActive = isStartPage,
                modifier = Modifier.testTag("surf_nav_home")
            ) {
                session.navigateTo(BrowserTab.START_PAGE_URL)
            }

            // Desktop Address Omnibox Shell
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(navBtnH)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0x88030608))
                    .border(
                        width = if (session.isAddressBarFocused) 1.4.dp else 0.85.dp,
                        brush = palette.glossyBorderBrush(focused = session.isAddressBarFocused, selected = false),
                        shape = RoundedCornerShape(11.dp)
                    )
                    .padding(horizontal = metrics.pctW(0.010f, min = 7.dp, max = 11.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(barGap)
            ) {
                VectorIcon(
                    type = if (session.urlInput.startsWith("https://")) "LOCK" else "BROWSER",
                    tint = if (session.urlInput.startsWith("https://")) palette.accent else palette.textMuted,
                    modifier = Modifier.size((navIconSz - 2.dp).coerceAtLeast(11.dp))
                )

                TvGlassTextField(
                    value = session.urlInput,
                    onValueChange = { session.urlInput = it },
                    placeholder = "Search ${settings.searchEngine.label} or enter web address...",
                    palette = palette,
                    fontSize = metrics.labelSp,
                    cornerRadius = 7.dp,
                    horizontalPadding = 4.dp,
                    verticalPadding = 2.dp,
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Go,
                    focusRequester = omniboxFocus,
                    onSubmitText = { submitted -> if (submitted.isNotBlank()) session.navigateTo(submitted) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("surf_omnibox_input")
                        .onFocusChanged { session.isAddressBarFocused = it.hasFocus }
                )

                if (showClearBtn) {
                    Box(
                        modifier = Modifier
                            .size((navBtnH - 8.dp).coerceAtLeast(20.dp))
                            .testTag("surf_omnibox_clear")
                            .onFocusChanged { session.isClearBtnFocused = it.isFocused }
                            .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                session.urlInput = ""
                                session.isClearBtnFocused = false
                                runCatching { omniboxFocus.requestFocus() }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", palette.textMuted, Modifier.size((navIconSz - 4.dp).coerceAtLeast(10.dp)))
                    }
                }

                if (!isStartPage) {
                    val isPinned = matchingBookmark != null
                    Box(
                        modifier = Modifier
                            .size((navBtnH - 6.dp).coerceAtLeast(22.dp))
                            .testTag("surf_omnibox_bookmark")
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isPinned,
                                cornerRadius = 6.dp,
                                borderlessWhenIdle = true
                            ) {
                                if (matchingBookmark == null) {
                                    onAddBookmark(session.activeTab.title, session.activeTab.url, settings.browserVpnEnabled)
                                    Toast.makeText(context, "Pinned to Speed Dial", Toast.LENGTH_SHORT).show()
                                } else {
                                    onRemoveBookmark(matchingBookmark.id)
                                    Toast.makeText(context, "Removed from Speed Dial", Toast.LENGTH_SHORT).show()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon(
                            type = if (isPinned) "STAR_FILLED" else "BOOKMARK",
                            tint = if (isPinned) palette.accent else palette.textSecondary,
                            modifier = Modifier.size((navIconSz - 2.dp).coerceAtLeast(11.dp))
                        )
                    }
                }
            }

            // Phone QR Beam Input
            Box(
                modifier = Modifier
                    .size(navBtnH)
                    .testTag("surf_toolbar_qr")
                    .tvGlassFocusable(palette = palette, isSelected = session.showQrDialog, cornerRadius = 9.dp) {
                        session.qrDialogMode = QrRemoteInputMode.BROWSER_URL
                        session.showQrDialog = true
                    },
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("QR_CODE", palette.accent, Modifier.size(navIconSz))
            }

            // Go Action Pill
            Box(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_go")
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                        session.navigateTo(session.urlInput)
                    }
                    .padding(horizontal = metrics.pctW(0.010f, min = 8.dp, max = 12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("Go", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = metrics.captionSp)
            }

            // Desktop Extensions Strip: History | ShreeVPN | ShreeShield | StreamRadar | Split/Full
            ChromeIconButton(
                icon = "HISTORY",
                palette = palette,
                isActive = session.showHistoryDialog,
                modifier = Modifier.testTag("surf_toolbar_history")
            ) {
                session.refreshHistory()
                session.showHistoryDialog = true
                session.showVpnPanel = false
                session.isRightPanelExpanded = false
            }

            // ShreeVPN Extension Pill
            val vpnGlowing = settings.browserVpnEnabled || session.isSystemVpnActive
            val vpnNode = session.activeVpnNode
            val vpnBadgeLabel = when {
                settings.browserVpnEnabled && vpnNode != null -> "${vpnNode.flag} ${vpnNode.pingMs}ms"
                settings.browserVpnEnabled -> settings.browserVpnCountryCode
                session.isSystemVpnActive -> "SYS"
                else -> "VPN"
            }
            Row(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_vpn")
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = session.showVpnPanel || vpnGlowing,
                        cornerRadius = 9.dp
                    ) {
                        session.showVpnPanel = !session.showVpnPanel
                        if (session.showVpnPanel) session.isRightPanelExpanded = false
                    }
                    .padding(horizontal = metrics.pctW(0.008f, min = 6.dp, max = 10.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (vpnGlowing) Color(0xFF34D399) else palette.textMuted.copy(alpha = 0.55f))
                )
                VectorIcon(
                    type = "VPN",
                    tint = if (vpnGlowing) palette.accent else palette.textMuted,
                    modifier = Modifier.size((navIconSz - 1.dp).coerceAtLeast(12.dp))
                )
                Text(
                    text = vpnBadgeLabel,
                    color = if (vpnGlowing) palette.accent else palette.textSecondary,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            // ShreeShield Extension Pill
            val shieldActive = settings.shieldEnabled && !session.isCurrentSitePaused
            Row(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_shield")
                    .focusRequester(toolbarShieldFocus)
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = session.isRightPanelExpanded && session.activeRightTab == RightPanelTab.SHREE_SHIELD,
                        cornerRadius = 9.dp
                    ) {
                        session.showVpnPanel = false
                        session.activeRightTab = RightPanelTab.SHREE_SHIELD
                        session.isRightPanelExpanded = true
                    }
                    .padding(horizontal = metrics.pctW(0.008f, min = 6.dp, max = 9.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VectorIcon(
                    type = "SHIELD",
                    tint = if (shieldActive) palette.accent else palette.textMuted,
                    modifier = Modifier.size((navIconSz - 1.dp).coerceAtLeast(12.dp))
                )
                Text(
                    text = if (session.isCurrentSitePaused) "Paused" else "${session.sessionBlockedCount}",
                    color = if (shieldActive) palette.textPrimary else palette.textMuted,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            // StreamRadar Extension Pill
            val hasStreams = session.detectedMedia.isNotEmpty()
            Row(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_radar")
                    .focusRequester(toolbarStreamRadarFocus)
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = hasStreams,
                        cornerRadius = 9.dp
                    ) {
                        session.showVpnPanel = false
                        session.activeRightTab = RightPanelTab.STREAM_RADAR
                        session.isRightPanelExpanded = true
                    }
                    .padding(horizontal = metrics.pctW(0.008f, min = 6.dp, max = 9.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VectorIcon(
                    type = "STREAM",
                    tint = if (hasStreams) palette.secondary else palette.textMuted,
                    modifier = Modifier.size((navIconSz - 1.dp).coerceAtLeast(12.dp))
                )
                Text(
                    text = "${session.detectedMedia.size}",
                    color = if (hasStreams) palette.accent else palette.textPrimary,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            // Full-Width / Sidebar Split Toggle
            ChromeIconButton(
                icon = if (isBrowserFullWidth) "EXIT_FULLSCREEN" else "FULLSCREEN",
                palette = palette,
                isActive = isBrowserFullWidth,
                modifier = Modifier.testTag("surf_toolbar_fullwidth")
            ) {
                onToggleFullWidth()
            }
        }

        // Sleek bottom hairline + live page load progress bar
        if (isLoadingPage) {
            LinearProgressIndicator(
                progress = { session.pageProgress / 100f },
                color = palette.accent,
                trackColor = palette.glassHairline,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(palette.glassHairline)
            )
        }
    }
}

@Composable
private fun ChromeIconButton(
    icon: String,
    palette: NexusPalette,
    isActive: Boolean = false,
    enabledTint: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Box(
        modifier = modifier
            .size(metrics.browserNavBtnHeight)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isActive,
                cornerRadius = 9.dp,
                borderlessWhenIdle = !isActive,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        VectorIcon(
            type = icon,
            tint = when {
                isActive -> palette.accent
                enabledTint -> palette.textPrimary
                else -> palette.textMuted
            },
            modifier = Modifier.size(metrics.browserNavIconSize)
        )
    }
}
