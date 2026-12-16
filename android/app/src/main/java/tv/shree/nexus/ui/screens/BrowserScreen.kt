package tv.shree.nexus.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.EasyListEngine
import tv.shree.nexus.engine.MediaSnifferEngine
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.engine.ShieldFilterPreset
import tv.shree.nexus.engine.TvQrRemoteInputDialog
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.ui.components.BrowserHistoryDialog
import tv.shree.nexus.ui.components.BrowserVpnPanel
import tv.shree.nexus.ui.components.LocalReturnToSidebar
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.ShreeShieldSettingsDialog
import tv.shree.nexus.ui.components.ShreeSurfDrawerDialog
import tv.shree.nexus.ui.components.ShreeSurfPointerOverlay
import tv.shree.nexus.ui.components.ShreeSurfStartDashboard
import tv.shree.nexus.ui.components.StreamRadarDockHandle
import tv.shree.nexus.ui.components.TvDpadDirection
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.screens.browser.BrowserDesktopChrome
import tv.shree.nexus.ui.screens.browser.BrowserRootOverlays
import tv.shree.nexus.ui.screens.browser.BrowserViewportBanners
import tv.shree.nexus.ui.screens.browser.rememberShreeSurfSession

/**
 * Clean-Slate Desktop ShreeSurf Browser Screen:
 * - Modular desktop tab strip + unified command toolbar (BrowserDesktopChrome)
 * - Clean Desktop New-Tab Start Workspace OR 1:1 WebView + TV Virtual Cursor + StreamRadar Edge Dock
 * - Isolated modal dialogs for ShreeVPN Pro, StreamRadar/ShreeShield Drawer, History, QR Phone Bridge, and Context Menus
 * - Zero D-Pad focus traps; 100% centralized TvDpadEngine navigation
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

    val session = rememberShreeSurfSession(
        isScreenActive = isScreenActive,
        settings = settings,
        store = store,
        onUpdateSettings = onUpdateSettings,
        pendingRecapture = pendingRecapture,
        onRecaptureCompleted = onRecaptureCompleted,
        cacheClearNonce = cacheClearNonce
    )

    val omniboxFocus = remember { FocusRequester() }
    val toolbarShieldFocus = remember { FocusRequester() }
    val toolbarStreamRadarFocus = remember { FocusRequester() }
    val pointerFocus = remember { FocusRequester() }
    val dockFocus = remember { FocusRequester() }
    var isPointerFocused by remember { mutableStateOf(false) }

    val isDialogModalOpen = session.isRightPanelExpanded ||
        session.showVpnPanel ||
        session.showHistoryDialog ||
        session.showQrDialog ||
        session.showShieldSettingsDialog ||
        session.contextMenuTarget != null ||
        session.fullscreenVideoView != null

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
            // 1. Desktop Tab Strip & Command Toolbar
            BrowserDesktopChrome(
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

            // 2. Main Desktop Viewport (Start Workspace OR Live WebView + Virtual Pointer + Edge Dock)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (session.isStartPage) {
                    val vpnSummary = when {
                        settings.browserVpnEnabled && session.activeVpnNode != null ->
                            "${session.activeVpnNode?.flag.orEmpty()} ${session.activeVpnNode?.countryName.orEmpty()} (${session.activeVpnNode?.pingMs ?: 0}ms)"
                        settings.browserVpnEnabled -> settings.browserVpnMode.label
                        session.isSystemVpnActive -> "System VPN Active"
                        else -> ""
                    }
                    ShreeSurfStartDashboard(
                        palette = palette,
                        searchEngineLabel = settings.searchEngine.label,
                        lifetimeBlocked = session.lifetimeBlockedCount,
                        lifetimeStreams = session.lifetimeStreamsCount,
                        bookmarks = bookmarks,
                        historyItems = session.historyItems,
                        isVpnActive = settings.browserVpnEnabled || session.isSystemVpnActive,
                        vpnStatusSummary = vpnSummary,
                        onSearchOrNavigate = { session.navigateTo(it) },
                        onOpenBookmark = { bm -> session.openBookmarkSmart(bm) },
                        onToggleBookmarkVpn = onToggleBookmarkVpn,
                        onOpenVpnPanel = {
                            session.isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                            session.showVpnPanel = true
                            session.isRightPanelExpanded = false
                        },
                        onOpenHistory = {
                            session.historyItems = store.getBrowserHistory()
                            session.showHistoryDialog = true
                            session.showVpnPanel = false
                            session.isRightPanelExpanded = false
                        },
                        onAddBookmark = onAddBookmark,
                        onRemoveBookmark = onRemoveBookmark,
                        onOpenQrDialog = { mode ->
                            session.qrDialogMode = mode
                            session.showQrDialog = true
                        }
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

        // StreamRadar & ShreeShield Isolated Dialog Drawer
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

        // ShreeVPN Pro Desktop Command Dialog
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

        // History Dialog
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

        // Mobile Phone QR Remote Input Dialog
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

        // ShreeShield Filter Customization Dialog
        if (session.showShieldSettingsDialog) {
            ShreeShieldSettingsDialog(
                palette = palette,
                onPresetApplied = { preset -> session.applyShieldPreset(preset) },
                onDismiss = { session.showShieldSettingsDialog = false }
            )
        }

        // Saved Blob Quick-Play, Blocked Popup Toast, Fullscreen HTML5 Video & Long-Press Context Menu
        BrowserRootOverlays(
            session = session,
            settings = settings,
            palette = palette,
            onAddBookmark = onAddBookmark,
            onPlayStreamInPlayer = onPlayStreamInPlayer
        )
    }
}
