package tv.shree.nexus.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.MediaSnifferEngine
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.engine.ShreeSurfSession
import tv.shree.nexus.engine.SmartTubeBridge
import tv.shree.nexus.engine.TvQrRemoteInputDialog
import tv.shree.nexus.engine.rememberShreeSurfSession
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserHistoryItem
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.ui.components.BrowserHistoryDialog
import tv.shree.nexus.ui.components.BrowserVpnPanel
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.LocalReturnToSidebar
import tv.shree.nexus.ui.components.NexusDialogProperties
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.ShreeShieldSettingsDialog
import tv.shree.nexus.ui.components.ShreeSurfDrawerDialog
import tv.shree.nexus.ui.components.ShreeSurfPointerOverlay
import tv.shree.nexus.ui.components.StreamRadarDockHandle
import tv.shree.nexus.ui.components.TvActionMenuItem
import tv.shree.nexus.ui.components.TvDpadDirection
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvItemActionMenuDialog
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.nexusDialogSafePadding
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvFocusTrap
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.util.Locale
import kotlin.math.abs

// Dynamic accent palette cycled deterministically for Speed Dial site badges.
private val SPEED_DIAL_ACCENTS = listOf(
    Color(0xFF00F5D4),
    Color(0xFF38BDF8),
    Color(0xFFA78BFA),
    Color(0xFFF472B6),
    Color(0xFFFFD166),
    Color(0xFF34D399)
)

// Picks a stable vibrant accent tint derived from the domain string hash.
private fun speedDialAccentFor(seed: String): Color {
    if (seed.isBlank()) return SPEED_DIAL_ACCENTS.first()
    return SPEED_DIAL_ACCENTS[abs(seed.hashCode()) % SPEED_DIAL_ACCENTS.size]
}

/**
 * Clean Desktop ShreeSurf Browser Screen:
 * - Single unified file matching FileManagerScreen / SettingsScreen / LiveTvScreen architecture.
 * - Top Desktop Tab Strip & Command Toolbar (Back/Forward/Reload/Home, Omnibox, QR, Go, History, ShreeVPN, ShreeShield, StreamRadar, Full-Width).
 * - Integrated Start Page Workspace (Telemetry strip, Search dock, Speed Dial bookmarks, Recent History) inside a single verticalScroll container.
 * - Live WebView viewport with TV Virtual Pointer, StreamRadar edge dock, Element Picker, and Download/AdBlock integration.
 * - 100% viewport-dynamic sizing via LocalNexusMetrics & LocalNexusTokens (zero hardcoded UI or icon sizes).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    isScreenActive: Boolean,
    isBrowserFullWidth: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    store: NexusStore,
    bookmarks: List<BrowserBookmark>,
    onToggleFullWidth: () -> Unit,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onToggleBookmarkVpn: (id: String) -> Unit,
    onRemoveBookmark: (id: String) -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onToggleShield: () -> Unit,
    onToggleAggressive: () -> Unit,
    onTogglePopupBlock: () -> Unit,
    onToggleElementBlock: () -> Unit,
    onToggleCursor: () -> Unit,
    pendingRecapture: PendingRecaptureRequest? = null,
    onRecaptureCompleted: (PendingRecaptureRequest, DetectedMedia) -> Unit = { _, _ -> },
    onDismissRecapture: () -> Unit = {},
    cacheClearNonce: Int = 0,
    onPlayStreamInPlayer: (DetectedMedia) -> Unit,
    onSaveStreamToPlayer: (DetectedMedia) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val returnToSidebar = LocalReturnToSidebar.current

    // Bind WebView, AdBlock, StreamRadar, DownloadManager, and ShreeVPN engine controller.
    val session = rememberShreeSurfSession(
        isScreenActive = isScreenActive,
        settings = settings,
        store = store,
        onUpdateSettings = onUpdateSettings,
        pendingRecapture = pendingRecapture,
        onRecaptureCompleted = onRecaptureCompleted,
        cacheClearNonce = cacheClearNonce
    )

    // Focus anchors used strictly for cross-region handoffs (WebView pointer <-> Toolbar <-> Edge Dock).
    val omniboxFocus = remember { FocusRequester() }
    val toolbarShieldFocus = remember { FocusRequester() }
    val toolbarStreamRadarFocus = remember { FocusRequester() }
    val pointerFocus = remember { FocusRequester() }
    val dockFocus = remember { FocusRequester() }
    var isPointerFocused by remember { mutableStateOf(false) }

    // Pause workspace D-Pad layer whenever any modal window or fullscreen video overlay is active.
    val isDialogModalOpen = session.isRightPanelExpanded ||
        session.showVpnPanel ||
        session.showHistoryDialog ||
        session.showQrDialog ||
        session.showShieldSettingsDialog ||
        session.contextMenuTarget != null ||
        session.fullscreenVideoView != null

    // Hardware Back handles fullscreen exit -> picker exit -> WebView back -> cursor-to-toolbar -> Start page.
    BackHandler(
        enabled = isScreenActive && (session.fullscreenVideoView != null || settings.elementBlockMode || !session.isStartPage)
    ) {
        when {
            session.fullscreenVideoView != null -> session.dismissFullscreenVideo()
            settings.elementBlockMode -> onToggleElementBlock()
            !session.isStartPage && session.activeWebView?.canGoBack() == true -> {
                session.resetSnifferForNewNavigation()
                session.activeWebView?.goBack()
            }
            !session.isStartPage && isPointerFocused -> {
                runCatching { omniboxFocus.requestFocus() }
            }
            !session.isStartPage -> session.navigateTo(BrowserTab.START_PAGE_URL)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "browser_workspace",
                isScreenActive = isScreenActive && !isDialogModalOpen,
                entryEnabled = !isDialogModalOpen,
                exitLeftToSidebar = !isBrowserFullWidth,
                // On live webpages, pressing Down/Right from the top toolbar enters the Virtual Pointer or StreamRadar Dock.
                onEdgeOverflow = { dir ->
                    if (!session.isStartPage) {
                        when (dir) {
                            TvDpadDirection.DOWN -> {
                                if (!settings.virtualCursorEnabled) {
                                    onToggleCursor()
                                    scope.launch {
                                        delay(60L)
                                        runCatching { pointerFocus.requestFocus() }
                                    }
                                } else {
                                    runCatching { pointerFocus.requestFocus() }
                                }
                                true
                            }
                            TvDpadDirection.RIGHT -> {
                                runCatching { dockFocus.requestFocus() }
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
            )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Desktop Tab Strip & Unified Command Toolbar
            BrowserDesktopHeader(
                session = session,
                settings = settings,
                palette = palette,
                bookmarks = bookmarks,
                isBrowserFullWidth = isBrowserFullWidth,
                omniboxFocus = omniboxFocus,
                toolbarShieldFocus = toolbarShieldFocus,
                toolbarStreamRadarFocus = toolbarStreamRadarFocus,
                onToggleFullWidth = onToggleFullWidth,
                onToggleCursor = onToggleCursor,
                onAddBookmark = onAddBookmark,
                onRemoveBookmark = onRemoveBookmark
            )

            // 2. Main Desktop Viewport: Start Workspace OR Live WebView + Pointer Overlay + Edge Dock
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (session.isStartPage) {
                    BrowserStartWorkspace(
                        session = session,
                        settings = settings,
                        palette = palette,
                        bookmarks = bookmarks,
                        onOpenBookmark = { bm -> session.openBookmarkSmart(bm) },
                        onToggleBookmarkVpn = onToggleBookmarkVpn,
                        onAddBookmark = onAddBookmark,
                        onRemoveBookmark = onRemoveBookmark
                    )
                } else {
                    val blockWebViewFocus = !isScreenActive || isDialogModalOpen || session.loadErrorMessage != null
                    ShreeSurfPointerOverlay(
                        enabled = isScreenActive && settings.virtualCursorEnabled && !isDialogModalOpen && session.loadErrorMessage == null,
                        cursorSpeed = settings.cursorSpeed,
                        accentColor = palette.accent,
                        webView = session.activeWebView,
                        allowWebViewFocus = !blockWebViewFocus,
                        focusRequester = pointerFocus,
                        onExitTop = { runCatching { omniboxFocus.requestFocus() } },
                        onExitRight = { runCatching { dockFocus.requestFocus() } },
                        onExitLeft = { if (!isBrowserFullWidth) returnToSidebar() },
                        onFocusStateChanged = { isPointerFocused = it },
                        onLongPressAt = { x, y -> session.inspectCursorTargetForContextMenu(x, y) }
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                FrameLayout(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                }
                            },
                            update = { container ->
                                session.attachActiveWebViewToContainer(container, blockWebViewFocus)
                            }
                        )
                    }

                    StreamRadarDockHandle(
                        streamCount = session.detectedMedia.size,
                        pageHasVideoTag = session.pageHasVideoTag,
                        shieldBlockedCount = session.sessionBlockedCount,
                        palette = palette,
                        focusRequester = dockFocus,
                        upTarget = toolbarStreamRadarFocus,
                        leftTarget = pointerFocus,
                        pointerEnabled = settings.virtualCursorEnabled,
                        onOpenTab = { tab ->
                            session.showVpnPanel = false
                            session.activeRightTab = tab
                            session.isRightPanelExpanded = true
                        },
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )

                    BrowserViewportBanners(
                        session = session,
                        settings = settings,
                        palette = palette,
                        isScreenActive = isScreenActive,
                        isDialogModalOpen = isDialogModalOpen,
                        pendingRecapture = pendingRecapture,
                        onDismissRecapture = onDismissRecapture,
                        onToggleShield = onToggleShield,
                        onToggleElementBlock = onToggleElementBlock
                    )
                }
            }
        }

        // 3. StreamRadar & ShreeShield Side Drawer Dialog
        if (session.isRightPanelExpanded) {
            ShreeSurfDrawerDialog(
                activeTab = session.activeRightTab,
                settings = settings,
                palette = palette,
                blockedCount = session.sessionBlockedCount,
                currentHost = session.currentHost,
                customBlockedCountForHost = session.customBlockedCountForHost,
                isCurrentSitePaused = session.isCurrentSitePaused,
                pageHasVideoTag = session.pageHasVideoTag,
                detectedMediaList = session.detectedMedia,
                onSelectTab = { session.activeRightTab = it },
                onRescanPage = {
                    if (!session.isStartPage) {
                        session.activeWebView?.evaluateJavascript(MediaSnifferEngine.getZeroAutoplayAndSnifferJs(), null)
                        Toast.makeText(context, "StreamRadar rescanning page...", Toast.LENGTH_SHORT).show()
                    }
                },
                onToggleShield = onToggleShield,
                onToggleCurrentSitePause = { session.toggleCurrentSitePause() },
                onToggleAggressive = onToggleAggressive,
                onTogglePopupBlock = onTogglePopupBlock,
                onToggleThirdPartyRedirectBlock = {
                    onUpdateSettings(settings.copy(browserBlockThirdPartyRedirects = !settings.browserBlockThirdPartyRedirects))
                },
                onToggleElementBlock = onToggleElementBlock,
                onClearCustomBlocks = { session.clearCustomBlocksForCurrentHost() },
                onApplyShieldPreset = { preset -> session.applyShieldPreset(preset) },
                onOpenShieldSettings = {
                    session.isRightPanelExpanded = false
                    session.showShieldSettingsDialog = true
                },
                onPlayStream = { media ->
                    session.isRightPanelExpanded = false
                    if (media.format.equals("TG", ignoreCase = true)) {
                        session.navigateTo(MediaSnifferEngine.toTelegramWebUrl(media.url))
                    } else {
                        onPlayStreamInPlayer(media)
                    }
                },
                onSaveStream = { media ->
                    if (media.format.equals("TG", ignoreCase = true)) {
                        onAddBookmark(media.title, media.url, false)
                        Toast.makeText(context, "Bookmarked Telegram link!", Toast.LENGTH_SHORT).show()
                    } else {
                        onSaveStreamToPlayer(media)
                        Toast.makeText(context, "Saved to Video Player -> Saved Streams", Toast.LENGTH_SHORT).show()
                    }
                },
                onDownloadStream = { media -> session.downloadDetectedMedia(media) },
                onClose = {
                    session.isRightPanelExpanded = false
                    if (session.activeRightTab == RightPanelTab.STREAM_RADAR) {
                        session.userDismissedSnifferOnPage = true
                    }
                }
            )
        }

        // 4. ShreeVPN Pro Command Center Dialog
        if (session.showVpnPanel) {
            BrowserVpnPanel(
                settings = settings,
                palette = palette,
                bookmarks = bookmarks,
                tunnelStatusText = session.vpnStatusText,
                isSystemVpnActive = session.isSystemVpnActive,
                vpnNodes = session.vpnNodes,
                isPingingNodes = session.isPingingVpnNodes,
                activeNode = session.activeVpnNode,
                onRefreshNodes = { session.refreshVpnNodesAndConnect(autoConnectIfEnabled = settings.browserVpnEnabled) },
                onSelectCountry = { code ->
                    onUpdateSettings(
                        settings.copy(
                            browserVpnEnabled = true,
                            browserVpnModeId = tv.shree.nexus.model.BrowserVpnMode.AUTO_COUNTRY.id,
                            browserVpnCountryCode = code
                        )
                    )
                },
                onFailoverNode = { session.failoverVpnNode() },
                onUpdateSettings = onUpdateSettings,
                onToggleBookmarkVpn = onToggleBookmarkVpn,
                onOpenBookmarkWithVpn = { bm -> session.openBookmarkSmart(bm) },
                onRefreshSystemVpn = { session.isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context) },
                onClose = { session.showVpnPanel = false }
            )
        }

        // 5. Browsing History Modal Dialog
        if (session.showHistoryDialog) {
            BrowserHistoryDialog(
                palette = palette,
                historyItems = session.historyItems,
                onSelectUrl = { selectedUrl ->
                    session.showHistoryDialog = false
                    session.navigateTo(selectedUrl)
                },
                onDeleteItem = { id ->
                    store.deleteBrowserHistoryItem(id)
                    session.historyItems = store.getBrowserHistory()
                },
                onClearAll = {
                    store.clearBrowserHistory()
                    session.historyItems = emptyList()
                    session.tabWebViews.values.forEach { wv -> runCatching { wv.clearHistory() } }
                    session.syncNavButtons()
                    Toast.makeText(context, "Browsing history cleared", Toast.LENGTH_SHORT).show()
                },
                onDismiss = { session.showHistoryDialog = false }
            )
        }

        // 6. Mobile QR Bridge Dialog (URL Search or Quick Pin)
        if (session.showQrDialog) {
            TvQrRemoteInputDialog(
                mode = session.qrDialogMode,
                palette = palette,
                quickSites = bookmarks.take(12),
                onReceived = { payload ->
                    session.showQrDialog = false
                    if (payload.actionType == "add_quick_site" || session.qrDialogMode == QrRemoteInputMode.BROWSER_QUICK_SITE) {
                        val cleanUrl = payload.url.trim()
                        if (cleanUrl.isNotBlank()) {
                            val normalized = if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) cleanUrl else "https://$cleanUrl"
                            val title = payload.title.ifBlank { payload.name }.ifBlank {
                                runCatching { Uri.parse(normalized).host.orEmpty() }.getOrDefault(cleanUrl)
                            }
                            onAddBookmark(title, normalized, payload.useVpn)
                            Toast.makeText(context, "Pinned '$title' to Speed Dial!", Toast.LENGTH_SHORT).show()
                        }
                    } else if (payload.url.isNotBlank()) {
                        session.urlInput = payload.url
                        session.navigateTo(payload.url)
                    }
                },
                onDismiss = { session.showQrDialog = false }
            )
        }

        // 7. ShreeShield Filter Lists Customization Dialog
        if (session.showShieldSettingsDialog) {
            ShreeShieldSettingsDialog(
                palette = palette,
                onPresetApplied = { preset -> session.applyShieldPreset(preset) },
                onDismiss = { session.showShieldSettingsDialog = false }
            )
        }

        // 8. Root Floating Banners, Fullscreen Video & Link Context Menu
        BrowserRootOverlays(
            session = session,
            settings = settings,
            palette = palette,
            onAddBookmark = onAddBookmark,
            onPlayStreamInPlayer = onPlayStreamInPlayer
        )
    }
}

/**
 * Renders the top Desktop Browser chrome:
 * - Row 0: Open tabs strip (with active dot + close pill) + Virtual Cursor mode + New Tab quota button.
 * - Row 1: Navigation buttons, Frosted URL/Search Omnibox (with clear & bookmark star), QR Beam, Go,
 *   and Desktop Extensions strip (History, ShreeVPN, ShreeShield, StreamRadar, Full-Width toggle).
 */
@Composable
private fun BrowserDesktopHeader(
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
    val tokens = LocalNexusTokens.current
    val maxAllowedTabs = settings.browserMaxTabs.coerceIn(1, 3)
    val isStartPage = session.isStartPage
    val barGap = metrics.browserGap
    val tabStripBg = lerp(palette.bgTop, Color(0xFF040709), 0.45f).copy(alpha = 0.96f)
    val commandBarBg = lerp(palette.cardSurfaceBase, palette.bgMid, 0.28f).copy(alpha = 0.96f)
    val tabShape = RoundedCornerShape(
        topStart = tokens.radiusMd,
        topEnd = tokens.radiusMd,
        bottomStart = tokens.spaceXs,
        bottomEnd = tokens.spaceXs
    )
    val navBtnH = metrics.browserNavBtnHeight
    val navIconSz = metrics.browserNavIconSize
    val tabCloseSize = (metrics.browserTabHeight - tokens.spaceXs * 1.5f).coerceAtLeast(metrics.iconMd)
    val tabCloseIconSz = (navIconSz * 0.72f).coerceAtLeast(metrics.iconXs)
    val controlPadH = metrics.pctW(0.009f, min = tokens.spaceXs, max = tokens.spaceMd)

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
                .padding(horizontal = metrics.padH, vertical = metrics.browserBarPadV),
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
                    val tabBg = if (selected) palette.cardSurfaceBase.copy(alpha = 0.96f) else Color.White.copy(alpha = 0.04f)
                    val tabBorder = if (selected) palette.accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)

                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .widthIn(min = metrics.browserTabMinWidth, max = metrics.browserTabMaxWidth)
                            .height(metrics.browserTabHeight)
                            .clip(tabShape)
                            .background(tabBg)
                            .border(if (selected) metrics.hairlineWidth else metrics.hairlineWidth * 0.8f, tabBorder, tabShape)
                            .padding(horizontal = tokens.spaceXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("surf_tab_$tabIdx")
                                .tvGlassFocusable(
                                    palette = palette,
                                    cornerRadius = tokens.radiusSm,
                                    borderlessWhenIdle = true
                                ) { session.selectTab(tab) }
                                .padding(horizontal = tokens.spaceXs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(metrics.statusDotSize)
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
                                    .size(tabCloseSize)
                                    .testTag("surf_tab_${tabIdx}_close")
                                    .tvGlassFocusable(
                                        palette = palette,
                                        cornerRadius = tokens.radiusSm,
                                        borderlessWhenIdle = true
                                    ) { session.closeTab(tab.id) },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon(
                                    type = "CLOSE",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(tabCloseIconSz)
                                )
                            }
                        }
                    }
                }
            }

            // Virtual Pointer vs D-Pad Mode Toggle Pill
            Row(
                modifier = Modifier
                    .height(metrics.browserControlHeight)
                    .testTag("surf_cursor_toggle")
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = settings.virtualCursorEnabled,
                        cornerRadius = tokens.radiusSm,
                        borderlessWhenIdle = !settings.virtualCursorEnabled
                    ) { onToggleCursor() }
                    .padding(horizontal = controlPadH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                VectorIcon(
                    type = "CURSOR",
                    tint = if (settings.virtualCursorEnabled) palette.accent else palette.textMuted,
                    modifier = Modifier.size(metrics.iconXs)
                )
                if (!metrics.isCompact) {
                    Text(
                        text = if (settings.virtualCursorEnabled) "Cursor" else "D-Pad",
                        color = if (settings.virtualCursorEnabled) palette.accent else palette.textMuted,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // New Tab + Tab Quota Counter Pill
            Row(
                modifier = Modifier
                    .height(metrics.browserControlHeight)
                    .testTag("surf_new_tab")
                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                        session.createNewStartTab()
                    }
                    .padding(horizontal = controlPadH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                VectorIcon(
                    type = "PLUS",
                    tint = palette.accent,
                    modifier = Modifier.size(metrics.iconXs)
                )
                Text(
                    text = "${session.tabs.size}/$maxAllowedTabs",
                    color = palette.textSecondary,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Row 1: Unified Desktop Command Toolbar & Extensions
        val showClearBtn = (session.isAddressBarFocused || session.isClearBtnFocused) && session.urlInput.isNotEmpty()
        val isLoadingPage = !isStartPage && session.pageProgress in 1..99
        val matchingBookmark = bookmarks.firstOrNull { it.url == session.activeTab.url }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.padH, vertical = metrics.browserBarPadV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(barGap)
        ) {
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

            if (!metrics.isCompact) {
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

            // Frosted Desktop Omnibox (Address Bar & Instant Search)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(navBtnH)
                    .clip(RoundedCornerShape(tokens.radiusMd))
                    .background(Color(0x88030608))
                    .border(
                        width = if (session.isAddressBarFocused) tokens.focusBorderWidth else metrics.hairlineWidth,
                        brush = palette.glossyBorderBrush(focused = session.isAddressBarFocused, selected = false),
                        shape = RoundedCornerShape(tokens.radiusMd)
                    )
                    .padding(horizontal = controlPadH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(barGap)
            ) {
                VectorIcon(
                    type = if (session.urlInput.startsWith("https://")) "LOCK" else "BROWSER",
                    tint = if (session.urlInput.startsWith("https://")) palette.accent else palette.textMuted,
                    modifier = Modifier.size(metrics.iconSm)
                )

                TvGlassTextField(
                    value = session.urlInput,
                    onValueChange = { session.urlInput = it },
                    placeholder = "Search ${settings.searchEngine.label} or enter web address...",
                    palette = palette,
                    fontSize = metrics.labelSp,
                    cornerRadius = tokens.radiusSm,
                    horizontalPadding = tokens.spaceXs,
                    verticalPadding = tokens.spaceXs * 0.5f,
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
                            .size(tabCloseSize)
                            .testTag("surf_omnibox_clear")
                            .onFocusChanged { session.isClearBtnFocused = it.isFocused }
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                                session.urlInput = ""
                                session.isClearBtnFocused = false
                                runCatching { omniboxFocus.requestFocus() }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", palette.textMuted, Modifier.size(tabCloseIconSz))
                    }
                }

                if (!isStartPage) {
                    val isPinned = matchingBookmark != null
                    Box(
                        modifier = Modifier
                            .size(tabCloseSize)
                            .testTag("surf_omnibox_bookmark")
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isPinned,
                                cornerRadius = tokens.radiusSm,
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
                            modifier = Modifier.size(metrics.iconXs)
                        )
                    }
                }
            }

            // Phone QR Input Button
            Box(
                modifier = Modifier
                    .size(navBtnH)
                    .testTag("surf_toolbar_qr")
                    .tvGlassFocusable(palette = palette, isSelected = session.showQrDialog, cornerRadius = tokens.radiusSm) {
                        session.qrDialogMode = QrRemoteInputMode.BROWSER_URL
                        session.showQrDialog = true
                    },
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("QR_CODE", palette.accent, Modifier.size(navIconSz))
            }

            // Go Navigation Pill
            Box(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_go")
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                        session.navigateTo(session.urlInput)
                    }
                    .padding(horizontal = controlPadH),
                contentAlignment = Alignment.Center
            ) {
                Text("Go", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = metrics.captionSp)
            }

            // History Dialog Extension Button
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

            // ShreeVPN Pro Extension Pill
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
                        cornerRadius = tokens.radiusSm
                    ) {
                        session.isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                        session.showVpnPanel = !session.showVpnPanel
                        if (session.showVpnPanel) session.isRightPanelExpanded = false
                    }
                    .padding(horizontal = controlPadH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.statusDotSize)
                        .clip(CircleShape)
                        .background(if (vpnGlowing) Color(0xFF34D399) else palette.textMuted.copy(alpha = 0.55f))
                )
                VectorIcon(
                    type = "VPN",
                    tint = if (vpnGlowing) palette.accent else palette.textMuted,
                    modifier = Modifier.size(metrics.iconSm)
                )
                Text(
                    text = vpnBadgeLabel,
                    color = if (vpnGlowing) palette.accent else palette.textSecondary,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            // ShreeShield AdBlocker Extension Pill
            val shieldActive = settings.shieldEnabled && !session.isCurrentSitePaused
            Row(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_shield")
                    .focusRequester(toolbarShieldFocus)
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = session.isRightPanelExpanded && session.activeRightTab == RightPanelTab.SHREE_SHIELD,
                        cornerRadius = tokens.radiusSm
                    ) {
                        session.showVpnPanel = false
                        session.activeRightTab = RightPanelTab.SHREE_SHIELD
                        session.isRightPanelExpanded = true
                    }
                    .padding(horizontal = controlPadH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                VectorIcon(
                    type = "SHIELD",
                    tint = if (shieldActive) palette.accent else palette.textMuted,
                    modifier = Modifier.size(metrics.iconSm)
                )
                Text(
                    text = if (session.isCurrentSitePaused) "Paused" else "${session.sessionBlockedCount}",
                    color = if (shieldActive) palette.textPrimary else palette.textMuted,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            // StreamRadar Capture Extension Pill
            val hasStreams = session.detectedMedia.isNotEmpty()
            Row(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_radar")
                    .focusRequester(toolbarStreamRadarFocus)
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = hasStreams,
                        cornerRadius = tokens.radiusSm
                    ) {
                        session.showVpnPanel = false
                        session.activeRightTab = RightPanelTab.STREAM_RADAR
                        session.isRightPanelExpanded = true
                    }
                    .padding(horizontal = controlPadH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                VectorIcon(
                    type = "STREAM",
                    tint = if (hasStreams) palette.secondary else palette.textMuted,
                    modifier = Modifier.size(metrics.iconSm)
                )
                Text(
                    text = "${session.detectedMedia.size}",
                    color = if (hasStreams) palette.accent else palette.textPrimary,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            // Full-Width vs Sidebar Split-Pane Toggle
            ChromeIconButton(
                icon = if (isBrowserFullWidth) "EXIT_FULLSCREEN" else "FULLSCREEN",
                palette = palette,
                isActive = isBrowserFullWidth,
                modifier = Modifier.testTag("surf_toolbar_fullwidth")
            ) {
                onToggleFullWidth()
            }
        }

        // Bottom Hairline or Dynamic Page Progress Indicator
        if (isLoadingPage) {
            LinearProgressIndicator(
                progress = { session.pageProgress / 100f },
                color = palette.accent,
                trackColor = palette.glassHairline,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.progressBarHeight)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.hairlineWidth)
                    .background(palette.glassHairline)
            )
        }
    }
}

/**
 * Shared dynamic-sized square icon button used inside the desktop command toolbar.
 */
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
    val tokens = LocalNexusTokens.current
    Box(
        modifier = modifier
            .size(metrics.browserNavBtnHeight)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isActive,
                cornerRadius = tokens.radiusSm,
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

/**
 * Integrated Desktop New-Tab Start Workspace inside BrowserScreen:
 * - Telemetry Banner (Shield stats, StreamRadar capture total, live VPN tunnel indicator).
 * - Hero Search / URL Dock with Phone QR input.
 * - Speed Dial Bookmarks Grid (with Hold-OK action sheet & inline Quick Pin).
 * - Recently Visited Strip (plus View All / Clear History shortcut).
 *
 * Uses a single verticalScroll container with no duplicated Toolbar controls so D-Pad Right and Left
 * travel forward and backward through Start Page -> Toolbar -> Tabs -> Sidebar cleanly.
 */
@Composable
private fun BrowserStartWorkspace(
    session: ShreeSurfSession,
    settings: NexusSettingsState,
    palette: NexusPalette,
    bookmarks: List<BrowserBookmark>,
    onOpenBookmark: (BrowserBookmark) -> Unit,
    onToggleBookmarkVpn: (String) -> Unit,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onRemoveBookmark: (String) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val scrollState = rememberScrollState()

    var query by remember { mutableStateOf("") }
    var showAddPin by remember { mutableStateOf(false) }
    var newPinTitle by remember { mutableStateOf("") }
    var newPinUrl by remember { mutableStateOf("") }
    var newPinUseVpn by remember { mutableStateOf(false) }
    var menuBookmark by remember { mutableStateOf<BrowserBookmark?>(null) }

    val estimatedMbSaved = remember(session.lifetimeBlockedCount) {
        "%.1f MB".format(session.lifetimeBlockedCount * 0.14f)
    }
    val recentHistory: List<BrowserHistoryItem> = remember(session.historyItems) {
        session.historyItems.take(4)
    }
    val isVpnActive = settings.browserVpnEnabled || session.isSystemVpnActive
    val vpnTelemetryText = when {
        settings.browserVpnEnabled && session.activeVpnNode != null ->
            "${session.activeVpnNode?.flag.orEmpty()} ${session.activeVpnNode?.countryName.orEmpty()} (${session.activeVpnNode?.pingMs ?: 0}ms)"
        settings.browserVpnEnabled -> settings.browserVpnMode.label
        session.isSystemVpnActive -> "System VPN Protected"
        else -> "Direct Connection"
    }

    // Back dismisses inline pin editor or bookmark action menu before exiting browser screen.
    BackHandler(enabled = showAddPin || menuBookmark != null) {
        if (menuBookmark != null) {
            menuBookmark = null
        } else {
            showAddPin = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = metrics.browserWorkspaceMaxWidth)
                .tvDpadScrollContainer(scrollState, isVertical = true)
                .verticalScroll(scrollState)
                .padding(horizontal = metrics.padH, vertical = metrics.padV),
            verticalArrangement = Arrangement.spacedBy(tokens.spaceLg)
        ) {
            // 1. Telemetry & Identity Strip (read-only desktop header avoiding duplicate Toolbar buttons)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(tokens.radiusLg))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.62f))
                    .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusLg))
                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceMd)
                ) {
                    Box(
                        modifier = Modifier
                            .size(metrics.badgeSquareSize)
                            .clip(RoundedCornerShape(tokens.radiusMd))
                            .background(palette.accent.copy(alpha = 0.14f))
                            .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.42f), RoundedCornerShape(tokens.radiusMd)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("BROWSER", palette.accent, Modifier.size(metrics.iconMd))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.5f)) {
                        Text(
                            text = "ShreeSurf Desktop",
                            color = palette.textPrimary,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                        ) {
                            Text(
                                text = "${session.lifetimeBlockedCount} ads blocked ($estimatedMbSaved)",
                                color = palette.accent,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("•", color = palette.textMuted, fontSize = metrics.captionSp)
                            Text(
                                text = "${session.lifetimeStreamsCount} streams captured",
                                color = palette.textSecondary,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Live Tunnel Status Pill (clicking Toolbar VPN button configures tunnel)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.radiusSm))
                        .background(if (isVpnActive) Color(0x2834D399) else Color.White.copy(alpha = 0.05f))
                        .border(
                            metrics.hairlineWidth,
                            if (isVpnActive) Color(0x6634D399) else palette.glassHairline,
                            RoundedCornerShape(tokens.radiusSm)
                        )
                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                ) {
                    Box(
                        modifier = Modifier
                            .size(metrics.statusDotSize)
                            .clip(CircleShape)
                            .background(if (isVpnActive) Color(0xFF34D399) else palette.textMuted)
                    )
                    VectorIcon("VPN", if (isVpnActive) palette.accent else palette.textMuted, Modifier.size(metrics.iconXs))
                    Text(
                        text = vpnTelemetryText,
                        color = if (isVpnActive) Color(0xFF6EE7B7) else palette.textMuted,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            // 2. Centered Search & Quick Navigation Command Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(tokens.radiusLg))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.86f))
                    .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusLg))
                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(metrics.iconMd))
                TvGlassTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search ${settings.searchEngine.label} or enter any website URL...",
                    palette = palette,
                    fontSize = metrics.bodySp,
                    cornerRadius = tokens.radiusSm,
                    horizontalPadding = tokens.spaceSm,
                    verticalPadding = tokens.spaceXs,
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    onSubmitText = { submitted ->
                        if (submitted.isNotBlank()) session.navigateTo(submitted)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("surf_hero_search_input")
                )
                Box(
                    modifier = Modifier
                        .testTag("surf_hero_go")
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                            if (query.isNotBlank()) session.navigateTo(query)
                        }
                        .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm)
                ) {
                    Text("Search", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                }
                Row(
                    modifier = Modifier
                        .testTag("surf_hero_qr")
                        .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                            session.qrDialogMode = QrRemoteInputMode.BROWSER_URL
                            session.showQrDialog = true
                        }
                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                ) {
                    VectorIcon("QR_CODE", palette.accent, Modifier.size(metrics.iconSm))
                    Text("Phone QR", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                }
            }

            // 3. Speed Dial Bookmarks Header & Quick Pin Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                ) {
                    VectorIcon("BOOKMARK", palette.accent, Modifier.size(metrics.iconMd))
                    Text(
                        text = "Speed Dial",
                        color = palette.textPrimary,
                        fontSize = metrics.headingSp,
                        fontWeight = FontWeight.Bold
                    )
                    if (bookmarks.isNotEmpty()) {
                        Text(
                            text = "${bookmarks.size} pinned • Hold OK for VPN / Remove",
                            color = palette.textMuted,
                            fontSize = metrics.captionSp
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .testTag("surf_sd_qr_pin_btn")
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                session.qrDialogMode = QrRemoteInputMode.BROWSER_QUICK_SITE
                                session.showQrDialog = true
                            }
                            .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("QR_CODE", palette.accent, Modifier.size(metrics.iconXs))
                        Text("QR Pin", color = palette.accent, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier
                            .testTag("surf_sd_add_site_btn")
                            .tvGlassFocusable(palette = palette, isSelected = showAddPin, cornerRadius = tokens.radiusSm) {
                                showAddPin = !showAddPin
                            }
                            .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("PLUS", palette.accent, Modifier.size(metrics.iconXs))
                        Text(
                            text = if (showAddPin) "Cancel" else "Pin Site",
                            color = palette.textPrimary,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Optional Inline Quick-Pin Form
            if (showAddPin) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.radiusMd))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.90f))
                        .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.42f), RoundedCornerShape(tokens.radiusMd))
                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                ) {
                    TvGlassTextField(
                        value = newPinTitle,
                        onValueChange = { newPinTitle = it },
                        placeholder = "Site Name (e.g. News)",
                        palette = palette,
                        fontSize = metrics.labelSp,
                        cornerRadius = tokens.radiusSm,
                        horizontalPadding = tokens.spaceSm,
                        verticalPadding = tokens.spaceXs,
                        backgroundColor = Color(0x52000000),
                        modifier = Modifier
                            .weight(0.28f)
                            .testTag("surf_add_site_title")
                    )
                    TvGlassTextField(
                        value = newPinUrl,
                        onValueChange = { newPinUrl = it },
                        placeholder = "Address (e.g. example.com)",
                        palette = palette,
                        fontSize = metrics.labelSp,
                        cornerRadius = tokens.radiusSm,
                        horizontalPadding = tokens.spaceSm,
                        verticalPadding = tokens.spaceXs,
                        backgroundColor = Color(0x52000000),
                        modifier = Modifier
                            .weight(0.46f)
                            .testTag("surf_add_site_url")
                    )
                    Row(
                        modifier = Modifier
                            .testTag("surf_add_site_vpn_toggle")
                            .tvGlassFocusable(palette = palette, isSelected = newPinUseVpn, cornerRadius = tokens.radiusSm) {
                                newPinUseVpn = !newPinUseVpn
                            }
                            .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("VPN", if (newPinUseVpn) palette.accent else palette.textMuted, Modifier.size(metrics.iconXs))
                        Text(
                            text = if (newPinUseVpn) "VPN" else "Direct",
                            color = if (newPinUseVpn) palette.accent else palette.textMuted,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .testTag("surf_add_site_pin_btn")
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                val cleanUrl = newPinUrl.trim()
                                if (cleanUrl.isNotBlank()) {
                                    val normalized = if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                                        cleanUrl
                                    } else {
                                        "https://$cleanUrl"
                                    }
                                    val title = newPinTitle.trim().ifBlank {
                                        runCatching { Uri.parse(normalized).host.orEmpty() }.getOrDefault(cleanUrl)
                                    }
                                    onAddBookmark(title, normalized, newPinUseVpn)
                                    newPinTitle = ""
                                    newPinUrl = ""
                                    showAddPin = false
                                }
                            }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm)
                    ) {
                        Text("Pin", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 4. Desktop Speed Dial Tiles Grid (chunked Rows ensure clean row-by-row D-Pad navigation)
            if (bookmarks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(metrics.browserEmptyStateHeight)
                        .clip(RoundedCornerShape(tokens.radiusLg))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.56f))
                        .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusLg)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("BOOKMARK", palette.textMuted, Modifier.size(metrics.iconLg))
                        Text("No pinned shortcuts yet", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                        Text("Click 'Pin Site', 'QR Pin', or star any webpage in the address bar.", color = palette.textMuted, fontSize = metrics.captionSp)
                    }
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val dialCols = metrics.gridColumnsFor(
                        availableWidth = maxWidth,
                        targetCardWidth = metrics.browserTileTargetWidth,
                        minCols = 2,
                        maxCols = 4
                    )
                    val rows = remember(bookmarks, dialCols) { bookmarks.chunked(dialCols) }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
                    ) {
                        rows.forEachIndexed { rowIdx, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(tokens.spaceMd)
                            ) {
                                rowItems.forEachIndexed { colIdx, bm ->
                                    val bmIdx = rowIdx * dialCols + colIdx
                                    val cleanDomain = remember(bm.url) {
                                        runCatching { Uri.parse(bm.url).host.orEmpty().removePrefix("www.") }
                                            .getOrDefault(bm.url.removePrefix("https://").removePrefix("http://"))
                                    }
                                    val tileColor = remember(cleanDomain) { speedDialAccentFor(cleanDomain) }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("surf_speed_dial_card_$bmIdx")
                                            .tvGlassFocusable(
                                                palette = palette,
                                                isSelected = bm.useVpn,
                                                cornerRadius = tokens.radiusLg,
                                                onLongClick = { menuBookmark = bm }
                                            ) { onOpenBookmark(bm) }
                                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceMd),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(metrics.badgeSquareSize)
                                                .clip(RoundedCornerShape(tokens.radiusMd))
                                                .background(tileColor.copy(alpha = 0.16f))
                                                .border(metrics.hairlineWidth, tileColor.copy(alpha = 0.42f), RoundedCornerShape(tokens.radiusMd)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = bm.title.firstOrNull()?.uppercaseChar()?.toString() ?: "S",
                                                color = tileColor,
                                                fontSize = metrics.headingSp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.5f)
                                        ) {
                                            Text(
                                                text = bm.title,
                                                color = palette.textPrimary,
                                                fontSize = metrics.bodySp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = cleanDomain,
                                                color = palette.textMuted,
                                                fontSize = metrics.microSp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (bm.useVpn) {
                                            Text(
                                                text = "VPN",
                                                color = Color.Black,
                                                fontSize = metrics.microSp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(tokens.spaceXs))
                                                    .background(palette.accent)
                                                    .padding(horizontal = tokens.spaceXs, vertical = tokens.spaceXs * 0.4f)
                                            )
                                        }
                                    }
                                }
                                repeat(dialCols - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // 5. Recently Visited Strip
            if (recentHistory.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            VectorIcon("CLOCK", palette.secondary, Modifier.size(metrics.iconSm))
                            Text(
                                text = "Recently Visited",
                                color = palette.textSecondary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .testTag("surf_history_view_all_btn")
                                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                                    session.refreshHistory()
                                    session.showHistoryDialog = true
                                }
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
                        ) {
                            Text(
                                text = "View All / Clear",
                                color = palette.accent,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        recentHistory.forEachIndexed { histIdx, item ->
                            val host = remember(item.url) {
                                runCatching { Uri.parse(item.url).host.orEmpty().removePrefix("www.") }.getOrDefault(item.url)
                            }
                            val initial = host.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("surf_history_card_$histIdx")
                                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd) {
                                        session.navigateTo(item.url)
                                    }
                                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(metrics.browserControlHeight)
                                        .clip(CircleShape)
                                        .background(palette.secondary.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = initial,
                                        color = palette.secondary,
                                        fontSize = metrics.captionSp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title.ifBlank { host },
                                        color = palette.textPrimary,
                                        fontSize = metrics.captionSp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = host,
                                        color = palette.textMuted,
                                        fontSize = metrics.microSp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Long-OK Action Dialog for Speed Dial Bookmarks
    menuBookmark?.let { bm ->
        TvItemActionMenuDialog(
            title = bm.title,
            subtitle = bm.url,
            palette = palette,
            actions = listOf(
                TvActionMenuItem(icon = "BROWSER", label = "Open Website", isHighlighted = true) {
                    menuBookmark = null
                    onOpenBookmark(bm)
                },
                TvActionMenuItem(
                    icon = "VPN",
                    label = if (bm.useVpn) "Disable VPN for Site" else "Always Open with VPN"
                ) {
                    menuBookmark = null
                    onToggleBookmarkVpn(bm.id)
                },
                TvActionMenuItem(icon = "TRASH", label = "Remove from Speed Dial", isDanger = true) {
                    menuBookmark = null
                    onRemoveBookmark(bm.id)
                }
            ),
            onDismiss = { menuBookmark = null }
        )
    }
}

/**
 * Floating viewport banners rendered directly over the live WebView:
 * Load-error recovery card, Auto Re-Capture indicator, and Interactive Element Picker toolbar.
 */
@Composable
private fun BoxScope.BrowserViewportBanners(
    session: ShreeSurfSession,
    settings: NexusSettingsState,
    palette: NexusPalette,
    isScreenActive: Boolean,
    isDialogModalOpen: Boolean,
    pendingRecapture: PendingRecaptureRequest?,
    onDismissRecapture: () -> Unit,
    onToggleShield: () -> Unit,
    onToggleElementBlock: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current

    // Main-Frame Load Error Recovery Card
    if (session.loadErrorMessage != null) {
        val retryFocus = remember { FocusRequester() }
        TvModalFocusAnchor(
            focusRequester = retryFocus,
            enabled = isScreenActive && !isDialogModalOpen,
            keys = arrayOf("loadError", session.loadErrorMessage ?: "")
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.rootGradient)
                .tvFocusTrap(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = metrics.dialogWidthMedium)
                    .clip(RoundedCornerShape(tokens.radiusXl))
                    .background(palette.glossyCardBrush(false, false))
                    .border(metrics.hairlineWidth, palette.glossyBorderBrush(false, false), RoundedCornerShape(tokens.radiusXl))
                    .padding(metrics.dialogInnerPad),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
            ) {
                VectorIcon("BROWSER", palette.accent, Modifier.size(metrics.iconLg))
                Text("Page couldn't load", color = palette.textPrimary, fontSize = metrics.titleSp, fontWeight = FontWeight.Bold)
                Text(session.loadErrorMessage.orEmpty(), color = palette.textSecondary, fontSize = metrics.labelSp)
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)) {
                    Box(
                        modifier = Modifier
                            .focusRequester(retryFocus)
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                session.loadErrorMessage = null
                                session.activeWebView?.reload()
                            }
                            .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm)
                    ) {
                        Text("Retry", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                    }
                    if (settings.browserVpnEnabled) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                    session.turnOffVpnAndReload()
                                }
                                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm)
                        ) {
                            Text("VPN Off", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (settings.shieldEnabled && !session.isCurrentSitePaused) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                    session.pauseShieldOnErrorAndReload(onToggleShield)
                                }
                                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm)
                        ) {
                            Text("Pause Shield", color = palette.secondary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    // Auto Re-Capture Status Banner
    AnimatedVisibility(
        visible = pendingRecapture != null,
        enter = fadeIn(tween(tokens.animFadeMs)),
        exit = fadeOut(tween(tokens.animFastMs)),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(horizontal = metrics.padH, vertical = metrics.padV)
    ) {
        val req = pendingRecapture
        if (req != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(tokens.radiusMd))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                    .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.72f), RoundedCornerShape(tokens.radiusMd))
                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
            ) {
                VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconMd))
                Column(modifier = Modifier.widthIn(max = metrics.dialogWidthCompact)) {
                    Text(
                        text = "Auto Re-Capture: ${req.title}",
                        color = palette.textPrimary,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (req.telegramSourceUrl.isNotBlank()) "Waiting for Telegram Web to refresh stream..." else "Tap the video once - StreamRadar will resume",
                        color = palette.textSecondary,
                        fontSize = metrics.captionSp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) { onDismissRecapture() }
                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
                ) {
                    Text("Cancel", color = palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // Interactive DOM Element Picker Control Bar
    AnimatedVisibility(
        visible = settings.elementBlockMode,
        enter = fadeIn(tween(tokens.animFadeMs)),
        exit = fadeOut(tween(tokens.animFastMs)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = metrics.padH, vertical = metrics.padV)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(tokens.radiusLg))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .border(tokens.focusBorderWidth, palette.accent.copy(alpha = 0.72f), RoundedCornerShape(tokens.radiusLg))
                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            Column(modifier = Modifier.widthIn(min = metrics.browserTabMinWidth, max = metrics.browserTabMaxWidth)) {
                Text(
                    text = session.pickerSelector.ifBlank { "Element Picker Active" },
                    color = palette.accent,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (session.pickerSelector.isNotBlank()) "${session.pickerTagLabel} - Matches ${session.pickerMatchCount}" else "Tap any ad or overlay on the page",
                    color = palette.textSecondary,
                    fontSize = metrics.captionSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (session.pickerSelector.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = session.pickerCanExpand, cornerRadius = tokens.radiusSm) {
                            session.activeWebView?.evaluateJavascript("if(window.__shreePickerExpand)window.__shreePickerExpand();", null)
                        }
                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
                ) {
                    Text("Wider", color = if (session.pickerCanExpand) palette.textPrimary else palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = session.pickerCanShrink, cornerRadius = tokens.radiusSm) {
                            session.activeWebView?.evaluateJavascript("if(window.__shreePickerShrink)window.__shreePickerShrink();", null)
                        }
                        .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
                ) {
                    Text("Narrower", color = if (session.pickerCanShrink) palette.textPrimary else palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                            session.activeWebView?.evaluateJavascript("if(window.__shreePickerBlockSelected)window.__shreePickerBlockSelected();", null)
                        }
                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs)
                ) {
                    Text("Block & Save", color = palette.accent, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) { onToggleElementBlock() }
                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
            ) {
                Text("Done", color = palette.textPrimary, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Root-level floating toasts and modals for saved blob playback, cross-domain popups,
 * fullscreen HTML5 video playback, and long-press link/image context menus.
 */
@Composable
private fun BoxScope.BrowserRootOverlays(
    session: ShreeSurfSession,
    settings: NexusSettingsState,
    palette: NexusPalette,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onPlayStreamInPlayer: (DetectedMedia) -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current

    // Saved Telegram Local File Quick-Play Banner
    val savedLocal = session.savedLocalFileBanner
    if (savedLocal != null) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = metrics.padV, start = metrics.padH, end = metrics.padH)
                .clip(RoundedCornerShape(tokens.radiusLg))
                .background(palette.glossyCardBrush(true, false))
                .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.7f), RoundedCornerShape(tokens.radiusLg))
                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconMd))
            Text(
                text = "Saved: ${savedLocal.second}",
                color = palette.textPrimary,
                fontSize = metrics.labelSp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = metrics.browserTabMaxWidth)
            )
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                        session.savedLocalFileBanner = null
                        onPlayStreamInPlayer(
                            DetectedMedia(
                                url = savedLocal.first,
                                title = savedLocal.second,
                                format = savedLocal.second.substringAfterLast('.', "VIDEO").uppercase(Locale.US),
                                headers = emptyMap(),
                                host = "Local Storage"
                            )
                        )
                    }
                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
            ) {
                Text("Play in Player", color = palette.textPrimary, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                        session.savedLocalFileBanner = null
                    }
                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
            ) {
                Text("Dismiss", color = palette.textMuted, fontSize = metrics.captionSp)
            }
        }
    }

    // Blocked Cross-Domain Popup Prompt Bar
    val popupPrompt = session.blockedPopupPrompt
    if (popupPrompt != null) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = metrics.padV, start = metrics.padH, end = metrics.padH)
                .clip(RoundedCornerShape(tokens.radiusLg))
                .background(Color(0xEE071512))
                .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusLg))
                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceMd)
        ) {
            VectorIcon("SHIELD", palette.accent, Modifier.size(metrics.iconMd))
            Text(
                text = "Blocked popup: ${popupPrompt.first}",
                color = palette.textPrimary,
                fontSize = metrics.labelSp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = metrics.browserTabMaxWidth)
            )
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                        val targetUrl = popupPrompt.second
                        session.blockedPopupPrompt = null
                        session.openUrlInNewTab(targetUrl, true)
                    }
                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs)
            ) {
                Text("Allow Once", color = palette.accent, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm, borderlessWhenIdle = true) {
                        session.blockedPopupPrompt = null
                    }
                    .padding(horizontal = tokens.spaceXs, vertical = tokens.spaceXs)
            ) {
                Text("X", color = palette.textMuted, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
            }
        }
    }

    // Fullscreen HTML5 Video Overlay
    val fsView: View? = session.fullscreenVideoView
    if (fsView != null) {
        val fsFocus = remember { FocusRequester() }
        BackHandler(enabled = true) { session.dismissFullscreenVideo() }
        TvModalFocusAnchor(focusRequester = fsFocus, enabled = true, keys = arrayOf(fsView))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(fsFocus)
                .focusable()
                .tvFocusTrap()
        ) {
            key(fsView) {
                AndroidView(
                    factory = {
                        FrameLayout(it).apply {
                            isFocusable = false
                            isFocusableInTouchMode = false
                            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            (fsView.parent as? ViewGroup)?.removeView(fsView)
                            addView(
                                fsView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    },
                    onRelease = { container -> runCatching { container.removeAllViews() } },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    // Long-Press Link & Image Context Menu Dialog
    val menuTarget = session.contextMenuTarget
    if (menuTarget != null) {
        val primaryUrl = menuTarget.linkUrl.ifBlank { menuTarget.imageUrl }
        val isDirectMedia = MediaSnifferEngine.isPotentialMediaUrl(primaryUrl)
        val ctxFocus = remember { FocusRequester() }
        Dialog(
            onDismissRequest = { session.contextMenuTarget = null },
            properties = NexusDialogProperties
        ) {
            NexusResponsiveDialogHost {
                val ctxMetrics = LocalNexusMetrics.current
                val ctxTokens = LocalNexusTokens.current
                BackHandler { session.contextMenuTarget = null }
                TvModalFocusAnchor(focusRequester = ctxFocus, enabled = true, keys = arrayOf(primaryUrl))
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x52020706))
                        .tvScrimDismiss { session.contextMenuTarget = null },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .nexusDialogSafePadding()
                            .width(ctxMetrics.dialogWidthCompact)
                            .clip(RoundedCornerShape(ctxTokens.radiusLg))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .border(ctxMetrics.hairlineWidth, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(ctxTokens.radiusLg))
                            .tvModalSurface(onDismiss = { session.contextMenuTarget = null })
                            .padding(ctxMetrics.dialogInnerPad),
                        verticalArrangement = Arrangement.spacedBy(ctxTokens.spaceSm)
                    ) {
                        Text(
                            text = menuTarget.label.take(70),
                            color = palette.textPrimary,
                            fontSize = ctxMetrics.bodySp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (menuTarget.linkUrl.isNotBlank()) {
                            SurfContextAction("PLUS", "Open in New Tab", palette, true, Modifier.focusRequester(ctxFocus)) {
                                session.contextMenuTarget = null
                                session.openUrlInNewTab(menuTarget.linkUrl, true)
                            }
                            SurfContextAction("BROWSER", "Open in Background Tab", palette) {
                                session.contextMenuTarget = null
                                session.openUrlInNewTab(menuTarget.linkUrl, false)
                            }
                            SurfContextAction("BOOKMARK", "Pin to Speed Dial", palette) {
                                val url = menuTarget.linkUrl
                                val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("Site")
                                onAddBookmark(host, url, settings.browserVpnEnabled)
                                session.contextMenuTarget = null
                                Toast.makeText(context, "Pinned $host to Speed Dial", Toast.LENGTH_SHORT).show()
                            }
                            if (SmartTubeBridge.isYouTubeUrl(menuTarget.linkUrl) &&
                                SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel).installed
                            ) {
                                SurfContextAction("YOUTUBE", "Open in SmartTube (4K Ad-Free)", palette, true) {
                                    val ytUrl = menuTarget.linkUrl
                                    session.contextMenuTarget = null
                                    SmartTubeBridge.openVideo(context, ytUrl, settings.smartTubeChannel)
                                }
                            }
                        }
                        if (isDirectMedia) {
                            SurfContextAction("PLAY", "Play in Video Player", palette, true) {
                                val ua = session.currentResolvedUa()
                                val headers = mapOf("User-Agent" to ua, "Referer" to session.activeTab.url)
                                val media = MediaSnifferEngine.detectFromUrl(primaryUrl, session.activeTab.title, headers)
                                session.contextMenuTarget = null
                                if (media != null) onPlayStreamInPlayer(media)
                            }
                        }
                        SurfContextAction(
                            icon = "EDIT",
                            label = "Copy Address",
                            palette = palette,
                            modifier = if (menuTarget.linkUrl.isBlank()) Modifier.focusRequester(ctxFocus) else Modifier
                        ) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("URL", primaryUrl))
                            session.contextMenuTarget = null
                            Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                        }
                        SurfContextAction("CLOSE", "Cancel", palette) {
                            session.contextMenuTarget = null
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable dynamically-scaled context menu action row.
 */
@Composable
private fun SurfContextAction(
    icon: String,
    label: String,
    palette: NexusPalette,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .tvGlassFocusable(
                palette = palette,
                isSelected = highlighted,
                cornerRadius = tokens.radiusSm,
                borderlessWhenIdle = !highlighted
            ) { onClick() }
            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
    ) {
        VectorIcon(icon, if (highlighted) palette.accent else palette.textSecondary, Modifier.size(metrics.iconSm))
        Text(
            text = label,
            color = if (highlighted) palette.textPrimary else palette.textSecondary,
            fontSize = metrics.labelSp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium
        )
    }
}
