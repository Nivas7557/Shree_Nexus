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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import tv.shree.nexus.model.AppUiStyleMode
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserHistoryItem
import tv.shree.nexus.model.BrowserNavMode
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.DetectedMedia
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.ui.components.BrowserHistoryDialog
import tv.shree.nexus.ui.components.LocalAppUiStyle
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.LocalReturnToSidebar
import tv.shree.nexus.ui.components.NexusDialogProperties
import tv.shree.nexus.ui.components.NexusDisplayFont
import tv.shree.nexus.ui.components.NexusMonoFont
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.RightPanelTab
import tv.shree.nexus.ui.components.SavedStreamThumbnailBox
import tv.shree.nexus.ui.components.SharedShreeVpnDialog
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
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvFocusTrap
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import tv.shree.nexus.ui.components.tvSkipFocus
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
 * - Zero top bar/tabs on Start Page (display-only identity + single-screen dynamic workspace).
 * - Full Desktop Tab Strip & Command Toolbar shown ONLY when browsing an actual website.
 * - Live WebView viewport with TV Virtual Pointer, StreamRadar edge dock, Element Picker, and AdBlock.
 * - 100% viewport-dynamic sizing via BoxWithConstraints + LocalNexusMetrics & LocalNexusTokens.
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
    savedStreams: List<SavedStream> = emptyList(),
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
    onPlaySavedStream: (SavedStream) -> Unit = {},
    onDeleteSavedStream: (String) -> Unit = {},
    onUpdateSavedStreamThumbnail: (streamId: String, thumbPath: String) -> Unit = { _, _ -> },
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
    var wasStartPage by remember { mutableStateOf(session.isStartPage) }

    // Pause workspace D-Pad layer whenever any modal window or fullscreen video overlay is active.
    val isDialogModalOpen = session.isRightPanelExpanded ||
        session.showVpnPanel ||
        session.showHistoryDialog ||
        session.showQrDialog ||
        session.showShieldSettingsDialog ||
        session.contextMenuTarget != null ||
        session.fullscreenVideoView != null

    // Auto-engage Virtual Cursor only when actively entering a webpage in AUTO_CURSOR mode; keep D-Pad focus in DPAD_ONLY mode
    LaunchedEffect(isScreenActive, session.isStartPage, settings.browserNavModeId) {
        if (!isScreenActive) return@LaunchedEffect
        val isAutoCursorMode = settings.browserNavMode == BrowserNavMode.AUTO_CURSOR
        if (!session.isStartPage) {
            if (isAutoCursorMode && !settings.virtualCursorEnabled) {
                onUpdateSettings(settings.copy(virtualCursorEnabled = true))
            } else if (!isAutoCursorMode && settings.virtualCursorEnabled) {
                onUpdateSettings(settings.copy(virtualCursorEnabled = false))
            }
            // When transitioning from Start Page into a webpage, auto-place remote focus onto the webpage viewport
            if (wasStartPage && !isDialogModalOpen) {
                delay(120L)
                if (isAutoCursorMode) {
                    runCatching { pointerFocus.requestFocus() }
                } else {
                    session.activeWebView?.apply {
                        isFocusable = true
                        isFocusableInTouchMode = true
                        requestFocus()
                    }
                }
            }
        }
        wasStartPage = session.isStartPage
    }

    // Hardware Back steps cleanly: Fullscreen video -> Picker -> WebView history -> Webpage-to-Toolbar -> Start Page -> Exit Full-Width.
    BackHandler(
        enabled = isScreenActive && (
            session.fullscreenVideoView != null ||
                settings.elementBlockMode ||
                !session.isStartPage ||
                (isBrowserFullWidth && !isDialogModalOpen)
            )
    ) {
        when {
            session.fullscreenVideoView != null -> session.dismissFullscreenVideo()
            settings.elementBlockMode -> onToggleElementBlock()
            !session.isStartPage && session.activeWebView?.canGoBack() == true -> {
                session.resetSnifferForNewNavigation()
                session.activeWebView?.goBack()
            }
            !session.isStartPage && (isPointerFocused || session.activeWebView?.hasFocus() == true) -> {
                session.activeWebView?.clearFocus()
                runCatching { omniboxFocus.requestFocus() }
            }
            !session.isStartPage -> session.navigateTo(BrowserTab.START_PAGE_URL)
            isBrowserFullWidth -> onToggleFullWidth()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "browser_workspace",
                isScreenActive = isScreenActive && !isDialogModalOpen,
                entryEnabled = !isDialogModalOpen,
                // Allow left-edge jump to Sidebar ONLY on Start Page; never jump to Sidebar while surfing a webpage
                exitLeftToSidebar = session.isStartPage && !isBrowserFullWidth,
                // On live webpages, pressing Down from toolbar enters Virtual Pointer (Auto) or focusable WebView (D-Pad Only)
                onEdgeOverflow = { dir ->
                    if (!session.isStartPage) {
                        when (dir) {
                            TvDpadDirection.DOWN -> {
                                if (settings.browserNavMode == BrowserNavMode.AUTO_CURSOR) {
                                    if (!settings.virtualCursorEnabled) {
                                        onUpdateSettings(settings.copy(virtualCursorEnabled = true))
                                        scope.launch {
                                            delay(60L)
                                            runCatching { pointerFocus.requestFocus() }
                                        }
                                    } else {
                                        runCatching { pointerFocus.requestFocus() }
                                    }
                                } else {
                                    if (settings.virtualCursorEnabled) {
                                        onUpdateSettings(settings.copy(virtualCursorEnabled = false))
                                    }
                                    session.activeWebView?.apply {
                                        isFocusable = true
                                        isFocusableInTouchMode = true
                                        requestFocus()
                                    }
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
            // 1. Desktop Tab Strip & Command Toolbar: rendered ONLY when actively browsing a real site.
            if (!session.isStartPage) {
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
            }

            // 2. Main Desktop Viewport: Single-Screen Start Workspace OR Live WebView + Pointer Overlay + Edge Dock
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
                        savedStreams = savedStreams,
                        onOpenBookmark = { bm -> session.openBookmarkSmart(bm) },
                        onToggleBookmarkVpn = onToggleBookmarkVpn,
                        onAddBookmark = onAddBookmark,
                        onRemoveBookmark = onRemoveBookmark,
                        onPlaySavedStream = onPlaySavedStream,
                        onDeleteSavedStream = onDeleteSavedStream,
                        onUpdateSavedStreamThumbnail = onUpdateSavedStreamThumbnail,
                        onClearAllHistory = {
                            store.clearBrowserHistory()
                            session.historyItems = emptyList()
                            session.tabWebViews.values.forEach { wv -> runCatching { wv.clearHistory() } }
                            session.syncNavButtons()
                            Toast.makeText(context, "Browsing history cleared", Toast.LENGTH_SHORT).show()
                        },
                        onDeleteHistoryItem = { id ->
                            store.deleteBrowserHistoryItem(id)
                            session.historyItems = store.getBrowserHistory()
                        }
                    )
                } else {
                    val blockWebViewFocus = !isScreenActive || isDialogModalOpen || session.loadErrorMessage != null
                    val isCursorSurfActive = isScreenActive &&
                        settings.browserNavMode == BrowserNavMode.AUTO_CURSOR &&
                        settings.virtualCursorEnabled &&
                        !isDialogModalOpen &&
                        session.loadErrorMessage == null
                    ShreeSurfPointerOverlay(
                        enabled = isCursorSurfActive,
                        cursorSpeed = settings.cursorSpeed,
                        accentColor = palette.accent,
                        webView = session.activeWebView,
                        allowWebViewFocus = !blockWebViewFocus,
                        focusRequester = pointerFocus,
                        onExitTop = {
                            session.activeWebView?.clearFocus()
                            runCatching { omniboxFocus.requestFocus() }
                        },
                        onExitRight = { runCatching { dockFocus.requestFocus() } },
                        onExitLeft = { /* Left arrow inside webpage never exits to Sidebar */ },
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
                        onToggleElementBlock = onToggleElementBlock,
                        onOpenVpn = { session.showVpnPanel = true }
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

        // 4. ShreeVPN Pro Command Center Dialog (Single Source of Truth shared with Live TV & Video Player)
        if (session.showVpnPanel) {
            SharedShreeVpnDialog(
                settings = settings,
                palette = palette,
                bookmarks = bookmarks,
                showSiteRulesTab = true,
                contextSubtitle = "ShreeSurf Browser & WebRTC Shield",
                onUpdateSettings = onUpdateSettings,
                onToggleBookmarkVpn = onToggleBookmarkVpn,
                onOpenBookmarkWithVpn = { bm -> session.openBookmarkSmart(bm) },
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
    val browserUiStyle = LocalAppUiStyle.current
    val maxAllowedTabs = settings.browserMaxTabs.coerceIn(1, 3)
    val isStartPage = session.isStartPage
    val barGap = metrics.browserGap
    val tabStripBg = when (browserUiStyle) {
        AppUiStyleMode.OPEN_CANVAS -> Color.Transparent
        AppUiStyleMode.PILL_GLASS -> lerp(palette.bgTop, Color(0xFF040709), 0.25f).copy(alpha = 0.48f)
        AppUiStyleMode.CINEMA_CLASSIC -> lerp(palette.bgTop, Color(0xFF040709), 0.36f).copy(alpha = 0.92f)
    }
    val commandBarBg = when (browserUiStyle) {
        AppUiStyleMode.OPEN_CANVAS -> lerp(palette.cardSurfaceBase, palette.bgMid, 0.30f).copy(alpha = 0.36f)
        AppUiStyleMode.PILL_GLASS -> lerp(palette.cardSurfaceBase, palette.bgMid, 0.22f).copy(alpha = 0.58f)
        AppUiStyleMode.CINEMA_CLASSIC -> lerp(palette.cardSurfaceBase, palette.bgMid, 0.30f).copy(alpha = 0.94f)
    }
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
        // Row 0: Floating Capsule Tab Strip (borderless pills with luminous active indicator bar)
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
                    val tabBg = if (selected) {
                        Brush.horizontalGradient(
                            listOf(
                                palette.accent.copy(alpha = 0.16f),
                                palette.cardSurfaceBase.copy(alpha = 0.88f)
                            )
                        )
                    } else {
                        Brush.horizontalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.05f),
                                Color.White.copy(alpha = 0.03f)
                            )
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .widthIn(min = metrics.browserTabMinWidth, max = metrics.browserTabMaxWidth)
                            .height(metrics.browserTabHeight)
                            .clip(RoundedCornerShape(tokens.radiusPill))
                            .background(tabBg)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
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
                                        cornerRadius = tokens.radiusPill,
                                        borderlessWhenIdle = true
                                    ) { session.selectTab(tab) }
                                    .padding(horizontal = tokens.spaceSm),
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
                                                else -> palette.textMuted.copy(alpha = 0.55f)
                                            }
                                        )
                                )
                                Text(
                                    text = tab.title.ifBlank { "New Tab" },
                                    color = if (selected) palette.textPrimary else palette.textSecondary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
                                            cornerRadius = tokens.radiusPill,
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
                        // Soft luminous bottom underline bar marking the active tab cleanly without a box border
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth(0.56f)
                                    .height(metrics.scaledDp(2f, 1.5f, 3f))
                                    .clip(CircleShape)
                                    .background(Brush.horizontalGradient(listOf(palette.accent, palette.secondary)))
                            )
                        }
                    }
                }
            }

            // Auto (Cursor on Webpage) vs Pure D-Pad Only Surfing Mode Toggle Pill
            val isAutoCursorMode = settings.browserNavMode == BrowserNavMode.AUTO_CURSOR
            Row(
                modifier = Modifier
                    .height(metrics.browserControlHeight)
                    .testTag("surf_cursor_toggle")
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = isAutoCursorMode,
                        cornerRadius = tokens.radiusPill,
                        borderlessWhenIdle = true
                    ) { onToggleCursor() }
                    .padding(horizontal = controlPadH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                VectorIcon(
                    type = "CURSOR",
                    tint = if (isAutoCursorMode) palette.accent else palette.textMuted,
                    modifier = Modifier.size(metrics.iconXs)
                )
                if (!metrics.isCompact) {
                    Text(
                        text = if (isAutoCursorMode) "Auto • Cursor" else "D-Pad Only",
                        color = if (isAutoCursorMode) palette.accent else palette.textSecondary,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Tab quota badge uses crisp tabular monospace numerals inside a pill capsule
            Row(
                modifier = Modifier
                    .height(metrics.browserControlHeight)
                    .testTag("surf_new_tab")
                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusPill) {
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
                    fontFamily = NexusMonoFont,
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

            // Floating translucent smoked-glass omnibox letting backdrop glow breathe through
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(navBtnH)
                    .clip(RoundedCornerShape(tokens.radiusPill))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.50f))
                    .then(
                        if (session.isAddressBarFocused) {
                            Modifier.border(
                                width = tokens.focusBorderWidth,
                                brush = palette.glossyBorderBrush(focused = true, selected = false),
                                shape = RoundedCornerShape(tokens.radiusPill)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = metrics.gapMd),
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

            // Circular Phone QR input launcher button
            Box(
                modifier = Modifier
                    .size(navBtnH)
                    .testTag("surf_toolbar_qr")
                    .tvGlassFocusable(palette = palette, isSelected = session.showQrDialog, cornerRadius = tokens.radiusPill) {
                        session.qrDialogMode = QrRemoteInputMode.BROWSER_URL
                        session.showQrDialog = true
                    },
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("QR_CODE", palette.accent, Modifier.size(navIconSz))
            }

            // Frosted Go action capsule matching the omnibox curvature
            Box(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_go")
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusPill) {
                        session.navigateTo(session.urlInput)
                    }
                    .padding(horizontal = controlPadH),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Go",
                    color = palette.textPrimary,
                    fontFamily = NexusDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = metrics.captionSp
                )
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

            // ShreeVPN Pro extension capsule with tabular ping telemetry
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
                        cornerRadius = tokens.radiusPill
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
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            // ShreeShield AdBlocker extension capsule with blocked counter
            val shieldActive = settings.shieldEnabled && !session.isCurrentSitePaused
            Row(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_shield")
                    .focusRequester(toolbarShieldFocus)
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = session.isRightPanelExpanded && session.activeRightTab == RightPanelTab.SHREE_SHIELD,
                        cornerRadius = tokens.radiusPill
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
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.captionSp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            // StreamRadar Capture extension capsule
            val hasStreams = session.detectedMedia.isNotEmpty()
            Row(
                modifier = Modifier
                    .height(navBtnH)
                    .testTag("surf_toolbar_radar")
                    .focusRequester(toolbarStreamRadarFocus)
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = hasStreams,
                        cornerRadius = tokens.radiusPill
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
                    fontFamily = NexusMonoFont,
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

        // Bottom hairline divider overlaid by a zero-layout-shift smooth loading bar
        BrowserLoadingProgressBar(
            isLoading = isLoadingPage,
            rawProgress = session.pageProgress,
            palette = palette,
            height = metrics.progressBarHeight,
            hairlineHeight = metrics.hairlineWidth
        )
    }
}

/**
 * Smooth, zero-layout-shift browser loading bar replacing Material 3's stepped LinearProgressIndicator.
 * Uses Animatable to glide monotonically across WebView progress ticks, renders a live shimmer sweep
 * across both the active track and filled bar so stalled sites stay visibly alive, and fades out cleanly
 * at 100% without shifting the WebView vertically.
 */
@Composable
private fun BrowserLoadingProgressBar(
    isLoading: Boolean,
    rawProgress: Int,
    palette: NexusPalette,
    height: Dp,
    hairlineHeight: Dp
) {
    val progressAnim = remember { Animatable(0f) }
    val alphaAnim = remember { Animatable(0f) }
    var wasLoading by remember { mutableStateOf(false) }

    LaunchedEffect(isLoading, rawProgress) {
        if (isLoading) {
            val normalized = (rawProgress / 100f).coerceIn(0.08f, 0.96f)
            if (!wasLoading) {
                wasLoading = true
                // Start cleanly from the left edge on every fresh navigation (never rewind from 1f)
                progressAnim.snapTo(0.02f)
                alphaAnim.animateTo(1f, tween(durationMillis = 120, easing = FastOutSlowInEasing))
                progressAnim.animateTo(normalized, tween(durationMillis = 320, easing = FastOutSlowInEasing))
            } else {
                if (alphaAnim.value < 0.99f) {
                    alphaAnim.animateTo(1f, tween(durationMillis = 100, easing = FastOutSlowInEasing))
                }
                if (normalized > progressAnim.value) {
                    progressAnim.animateTo(normalized, tween(durationMillis = 280, easing = FastOutSlowInEasing))
                }
            }
        } else if (wasLoading) {
            wasLoading = false
            progressAnim.animateTo(1f, tween(durationMillis = 190, easing = FastOutSlowInEasing))
            delay(80L)
            alphaAnim.animateTo(0f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
            progressAnim.snapTo(0f)
        }
    }

    val currentProgress = progressAnim.value
    val currentAlpha = alphaAnim.value

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height),
        contentAlignment = Alignment.BottomStart
    ) {
        // Resting hairline divider underneath so toolbar height never jumps
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(hairlineHeight)
                .background(palette.glassHairline)
        )

        if (currentAlpha > 0.01f && currentProgress > 0.005f) {
            val shimmerTransition = rememberInfiniteTransition(label = "browser_load_shimmer")
            val sweepFraction by shimmerTransition.animateFloat(
                initialValue = -0.25f,
                targetValue = 1.25f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1250, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "browser_load_sweep"
            )
            val trackTint = palette.accent.copy(alpha = 0.14f * currentAlpha)
            val trackPulse = palette.focusHaloPrimary.copy(alpha = 0.24f * currentAlpha)
            val fillStart = palette.secondary.copy(alpha = currentAlpha)
            val fillEnd = palette.accent.copy(alpha = currentAlpha)
            val fillSheen = Color.White.copy(alpha = 0.55f * currentAlpha)
            val tipGlow = palette.focusHaloPrimary.copy(alpha = 0.94f * currentAlpha)

            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val fillW = (w * currentProgress.coerceIn(0f, 1f)).coerceAtLeast(h)
                val radius = CornerRadius(h / 2f, h / 2f)

                // Soft full-width active track
                drawRect(color = trackTint, size = size)

                // Subtle full-track traveling pulse so DNS/TLS waits still read as actively loading
                val trackWaveW = (w * 0.22f).coerceAtLeast(72f)
                val trackWaveCenter = w * sweepFraction
                val trackWaveStart = (trackWaveCenter - trackWaveW * 0.5f).coerceAtLeast(0f)
                val trackWaveEnd = (trackWaveCenter + trackWaveW * 0.5f).coerceAtMost(w)
                if (trackWaveEnd > trackWaveStart) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, trackPulse, Color.Transparent),
                            startX = trackWaveStart,
                            endX = trackWaveEnd
                        ),
                        topLeft = Offset(trackWaveStart, 0f),
                        size = Size(trackWaveEnd - trackWaveStart, h)
                    )
                }

                // Gradient progress fill with rounded leading edge
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(fillStart, fillEnd),
                        startX = 0f,
                        endX = fillW
                    ),
                    size = Size(fillW, h),
                    cornerRadius = radius
                )

                // Crisp white light sheen traveling across the loaded portion
                val sheenW = (w * 0.16f).coerceAtLeast(48f)
                val sheenCenter = fillW * sweepFraction
                val sheenStart = (sheenCenter - sheenW * 0.5f).coerceAtLeast(0f)
                val sheenEnd = (sheenCenter + sheenW * 0.5f).coerceAtMost(fillW)
                if (sheenEnd > sheenStart) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, fillSheen, Color.Transparent),
                            startX = sheenStart,
                            endX = sheenEnd
                        ),
                        topLeft = Offset(sheenStart, 0f),
                        size = Size(sheenEnd - sheenStart, h),
                        cornerRadius = radius
                    )
                }

                // Luminous leading spark tip marking current load frontier
                val tipW = (h * 4.5f).coerceAtMost(fillW)
                if (tipW > 1f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, tipGlow),
                            startX = fillW - tipW,
                            endX = fillW
                        ),
                        topLeft = Offset(fillW - tipW, 0f),
                        size = Size(tipW, h),
                        cornerRadius = radius
                    )
                }
            }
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
    // Circular toolbar icon button removing squared idle corners
    Box(
        modifier = modifier
            .size(metrics.browserNavBtnHeight)
            .tvGlassFocusable(
                palette = palette,
                isSelected = isActive,
                cornerRadius = tokens.radiusPill,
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
 * Single-Screen Viewport-Dynamic ShreeSurf Start Page:
 * - Zero top bar/tabs on Start Page; Desktop Header mounts ONLY when browsing an actual website.
 * - Top display-only strip: ShreeSurf identity + non-focusable Info Cards (Shield, Streams, VPN).
 * - Hero Search Bar (`enableQrInput = false` since dedicated Phone QR & VPN pills sit beside it; NO AdBlocker pill).
 * - Saved Streams (StreamRadar-saved only with captured preview thumbnails, or slim "No saved streams yet" strip).
 * - Quick Sites (centered larger heading + "+ Add Quick Site" modal trigger + dynamic pill grid).
 * - History (centered heading + focusable "Clear All" action + recent site pills).
 *
 * Uses dynamic BoxWithConstraints proportions and LocalNexusMetrics/LocalNexusTokens so all sections fit
 * cleanly inside ONE screen with zero vertical scroll traps and seamless 4-way D-Pad traversal.
 */
@Composable
private fun BrowserStartWorkspace(
    session: ShreeSurfSession,
    settings: NexusSettingsState,
    palette: NexusPalette,
    bookmarks: List<BrowserBookmark>,
    savedStreams: List<SavedStream>,
    onOpenBookmark: (BrowserBookmark) -> Unit,
    onToggleBookmarkVpn: (String) -> Unit,
    onAddBookmark: (title: String, url: String, useVpn: Boolean) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onPlaySavedStream: (SavedStream) -> Unit,
    onDeleteSavedStream: (String) -> Unit,
    onUpdateSavedStreamThumbnail: (streamId: String, thumbPath: String) -> Unit,
    onClearAllHistory: () -> Unit,
    onDeleteHistoryItem: (String) -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current

    var query by remember { mutableStateOf("") }
    var showAddQuickSiteDialog by remember { mutableStateOf(false) }
    var menuBookmark by remember { mutableStateOf<BrowserBookmark?>(null) }
    var menuSavedStream by remember { mutableStateOf<SavedStream?>(null) }
    var menuHistoryItem by remember { mutableStateOf<BrowserHistoryItem?>(null) }

    val estimatedMbSaved = remember(session.lifetimeBlockedCount) {
        "%.1f MB".format(session.lifetimeBlockedCount * 0.14f)
    }
    val isVpnActive = settings.browserVpnEnabled || session.isSystemVpnActive
    val vpnTelemetryText = when {
        settings.browserVpnEnabled && session.activeVpnNode != null ->
            "${session.activeVpnNode?.flag.orEmpty()} ${session.activeVpnNode?.countryName.orEmpty()} (${session.activeVpnNode?.pingMs ?: 0}ms)"
        settings.browserVpnEnabled -> settings.browserVpnMode.label
        session.isSystemVpnActive -> "System VPN"
        else -> "Direct"
    }

    // Intercept hardware Back to dismiss local Start Page overlays before navigating back to Sidebar.
    BackHandler(enabled = showAddQuickSiteDialog || menuBookmark != null || menuSavedStream != null || menuHistoryItem != null) {
        when {
            menuHistoryItem != null -> menuHistoryItem = null
            menuSavedStream != null -> menuSavedStream = null
            menuBookmark != null -> menuBookmark = null
            showAddQuickSiteDialog -> showAddQuickSiteDialog = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.TopCenter
    ) {
        // Compute responsive Start Page dimensions proportionally from live container bounds.
        val availW = maxWidth
        val availH = maxHeight
        val isTallViewport = availH >= metrics.scaledDp(500f, 440f, 540f)
        val workspaceMaxW = availW.coerceAtMost(metrics.browserWorkspaceMaxWidth)
        val sidePad = (availW * 0.022f).coerceIn(tokens.spaceSm, tokens.spaceLg * 1.3f)
        val vertPad = (availH * 0.020f).coerceIn(tokens.spaceXs, tokens.spaceMd)
        val sectionGap = (availH * 0.017f).coerceIn(tokens.spaceXs, tokens.spaceMd)
        val innerGap = (availH * 0.010f).coerceIn(tokens.spaceXs * 0.6f, tokens.spaceSm)

        val streamCols = (workspaceMaxW.value / metrics.scaledDp(225f, 175f, 260f).value)
            .toInt()
            .coerceIn(2, 4)
        val streamThumbH = (availH * if (isTallViewport) 0.125f else 0.105f)
            .coerceIn(metrics.scaledDp(50f, 44f, 64f), metrics.scaledDp(86f, 70f, 102f))

        val quickSiteCols = (workspaceMaxW.value / metrics.scaledDp(205f, 155f, 240f).value)
            .toInt()
            .coerceIn(2, 5)
        // Dynamically cap Quick Site rows so Start Page remains a single-screen viewport without scrolling.
        val maxQuickSiteRows = when {
            savedStreams.isEmpty() && isTallViewport -> 2
            availH >= metrics.scaledDp(560f, 500f, 640f) -> 2
            else -> 1
        }
        val visibleBookmarks = remember(bookmarks, quickSiteCols, maxQuickSiteRows) {
            bookmarks.take(quickSiteCols * maxQuickSiteRows)
        }
        val quickSiteCardPadV = (availH * 0.012f).coerceIn(tokens.spaceXs, tokens.spaceSm)

        val historyCols = (workspaceMaxW.value / metrics.scaledDp(200f, 155f, 235f).value)
            .toInt()
            .coerceIn(2, 5)
        val recentHistory = remember(session.historyItems, historyCols) {
            session.historyItems.take(historyCols)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = workspaceMaxW)
                .padding(horizontal = sidePad, vertical = vertPad),
            verticalArrangement = Arrangement.spacedBy(sectionGap)
        ) {
            // 1. Display-Only ShreeSurf Identity & Non-Focusable Telemetry Info Cards
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvSkipFocus(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
            ) {
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                ) {
                    // Luminous gradient orbital emblem beside Outfit hero wordmark
                    Box(
                        modifier = Modifier
                            .size(metrics.badgeSquareSize * 1.08f)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(palette.accent.copy(alpha = 0.28f), palette.secondary.copy(alpha = 0.08f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("BROWSER", palette.accent, Modifier.size(metrics.iconMd))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.25f)) {
                        Text(
                            text = "ShreeSurf",
                            color = palette.textPrimary,
                            fontFamily = NexusDisplayFont,
                            fontSize = metrics.heroTitleSp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = "Desktop TV Web & Stream Engine",
                            color = palette.textMuted,
                            fontSize = metrics.microSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Non-focusable display telemetry info capsules (Shield, StreamRadar, ShreeVPN)
                StartInfoTelemetryCard(
                    icon = "SHIELD",
                    label = "${session.lifetimeBlockedCount} Blocked",
                    subLabel = "$estimatedMbSaved saved",
                    accentColor = palette.accent,
                    palette = palette
                )
                StartInfoTelemetryCard(
                    icon = "STREAM",
                    label = "${savedStreams.size} Saved",
                    subLabel = "${session.lifetimeStreamsCount} captured",
                    accentColor = palette.secondary,
                    palette = palette
                )
                StartInfoTelemetryCard(
                    icon = "VPN",
                    label = vpnTelemetryText,
                    subLabel = if (isVpnActive) "Tunnel Active" else "VPN Ready",
                    accentColor = if (isVpnActive) Color(0xFF34D399) else palette.textMuted,
                    palette = palette
                )
            }

            // 2. Hero Search Capsule: Soft translucent glass bloom + rounded pill Search / QR / VPN buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(tokens.radiusPill))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                palette.cardSurfaceBase.copy(alpha = 0.48f),
                                palette.accent.copy(alpha = 0.10f),
                                palette.cardSurfaceBase.copy(alpha = 0.48f)
                            )
                        )
                    )
                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(metrics.iconMd))
                TvGlassTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search ${settings.searchEngine.label} or enter website URL...",
                    palette = palette,
                    fontSize = metrics.bodySp,
                    cornerRadius = tokens.radiusPill,
                    horizontalPadding = tokens.spaceSm,
                    verticalPadding = tokens.spaceXs,
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    enableQrInput = false, // Dedicated Phone QR pill is rendered right beside this field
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
                        .tvGlassFocusable(palette = palette, isSelected = query.isNotBlank(), cornerRadius = tokens.radiusPill) {
                            if (query.isNotBlank()) session.navigateTo(query)
                        }
                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm)
                ) {
                    Text(
                        text = "Search",
                        color = palette.accent,
                        fontFamily = NexusDisplayFont,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    modifier = Modifier
                        .testTag("surf_hero_qr")
                        .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusPill) {
                            session.qrDialogMode = QrRemoteInputMode.BROWSER_URL
                            session.showQrDialog = true
                        }
                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                ) {
                    VectorIcon("QR_CODE", palette.accent, Modifier.size(metrics.iconSm))
                    Text("QR Search", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                }

                // ShreeVPN Pro quick toggle/panel launcher beside Search
                Row(
                    modifier = Modifier
                        .testTag("surf_hero_vpn")
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = isVpnActive || session.showVpnPanel,
                            cornerRadius = tokens.radiusPill
                        ) {
                            session.isSystemVpnActive = BrowserVpnManager.isSystemVpnActive(context)
                            session.showVpnPanel = true
                        }
                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                ) {
                    Box(
                        modifier = Modifier
                            .size(metrics.statusDotSize)
                            .clip(CircleShape)
                            .background(if (isVpnActive) Color(0xFF34D399) else palette.textMuted.copy(alpha = 0.6f))
                    )
                    VectorIcon("VPN", if (isVpnActive) palette.accent else palette.textMuted, Modifier.size(metrics.iconSm))
                    Text(
                        text = if (isVpnActive) "VPN On" else "VPN",
                        color = if (isVpnActive) palette.accent else palette.textPrimary,
                        fontFamily = NexusMonoFont,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // 3. Saved Streams Section (StreamRadar-captured ONLY with Thumbnail previews; NO manual stream box)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(innerGap)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvSkipFocus(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    VectorIcon("STREAM", palette.secondary, Modifier.size(metrics.iconSm))
                    Spacer(Modifier.width(tokens.spaceXs))
                    Text(
                        text = "Saved Streams",
                        color = palette.textPrimary,
                        fontFamily = NexusDisplayFont,
                        fontSize = metrics.headingSp,
                        fontWeight = FontWeight.Bold
                    )
                    if (savedStreams.isNotEmpty()) {
                        Spacer(Modifier.width(tokens.spaceXs))
                        Text(
                            text = "(${savedStreams.size})",
                            color = palette.accent,
                            fontFamily = NexusMonoFont,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (savedStreams.isEmpty()) {
                    // Slim borderless empty notice when no StreamRadar streams are saved yet
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvSkipFocus()
                            .clip(RoundedCornerShape(tokens.radiusPill))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.44f))
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        VectorIcon("STREAM", palette.textMuted, Modifier.size(metrics.iconSm))
                        Spacer(Modifier.width(tokens.spaceSm))
                        Text(
                            text = "No saved streams yet • Bookmark streams captured by StreamRadar to play here",
                            color = palette.textMuted,
                            fontSize = metrics.captionSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    val visibleStreams = remember(savedStreams, streamCols) { savedStreams.take(streamCols) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceMd)
                    ) {
                        visibleStreams.forEachIndexed { idx, stream ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("surf_saved_stream_$idx")
                                    .tvGlassFocusable(
                                        palette = palette,
                                        cornerRadius = tokens.radiusMd,
                                        onLongClick = { menuSavedStream = stream }
                                    ) { onPlaySavedStream(stream) }
                                    .padding(tokens.spaceSm),
                                verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                            ) {
                                SavedStreamThumbnailBox(
                                    stream = stream,
                                    palette = palette,
                                    onThumbnailCaptured = onUpdateSavedStreamThumbnail,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(streamThumbH)
                                )
                                Text(
                                    text = stream.title,
                                    color = palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        repeat(streamCols - visibleStreams.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            // 4. Quick Sites Section: Centered larger heading + focusable "+ Add Quick Site" button + Dynamic Pill Grid
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(innerGap)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    VectorIcon("BOOKMARK", palette.accent, Modifier.size(metrics.iconMd))
                    Spacer(Modifier.width(tokens.spaceXs))
                    Text(
                        text = "Quick Sites",
                        color = palette.textPrimary,
                        fontFamily = NexusDisplayFont,
                        fontSize = metrics.titleSp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(tokens.spaceMd))
                    Row(
                        modifier = Modifier
                            .testTag("surf_sd_add_site_btn")
                            .tvGlassFocusable(palette = palette, isSelected = showAddQuickSiteDialog, cornerRadius = tokens.radiusPill) {
                                showAddQuickSiteDialog = true
                            }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("PLUS", palette.accent, Modifier.size(metrics.iconXs))
                        Text(
                            text = "Add Quick Site",
                            color = palette.accent,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (visibleBookmarks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .tvSkipFocus()
                            .clip(RoundedCornerShape(tokens.radiusLg))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.44f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No Quick Sites pinned yet • Click 'Add Quick Site' above to add one",
                            color = palette.textMuted,
                            fontSize = metrics.captionSp
                        )
                    }
                } else {
                    val rows = remember(visibleBookmarks, quickSiteCols) { visibleBookmarks.chunked(quickSiteCols) }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(innerGap)
                    ) {
                        rows.forEachIndexed { rowIdx, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                            ) {
                                rowItems.forEachIndexed { colIdx, bm ->
                                    val bmIdx = rowIdx * quickSiteCols + colIdx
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
                                            .padding(horizontal = tokens.spaceSm, vertical = quickSiteCardPadV),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(metrics.badgeSquareSize * 0.86f)
                                                .clip(CircleShape)
                                                .background(tileColor.copy(alpha = 0.22f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = bm.title.firstOrNull()?.uppercaseChar()?.toString() ?: "S",
                                                color = tileColor,
                                                fontFamily = NexusDisplayFont,
                                                fontSize = metrics.bodySp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = bm.title,
                                                color = palette.textPrimary,
                                                fontFamily = NexusDisplayFont,
                                                fontSize = metrics.labelSp,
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
                                                fontFamily = NexusMonoFont,
                                                fontSize = metrics.microSp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(tokens.radiusPill))
                                                    .background(palette.accent)
                                                    .padding(horizontal = tokens.spaceXs * 1.35f, vertical = tokens.spaceXs * 0.35f)
                                            )
                                        }
                                    }
                                }
                                repeat(quickSiteCols - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // 5. History Section: Centered heading + focusable "Clear All" capsule + Recently Visited Pills
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(innerGap)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    VectorIcon("CLOCK", palette.secondary, Modifier.size(metrics.iconSm))
                    Spacer(Modifier.width(tokens.spaceXs))
                    Text(
                        text = "History",
                        color = palette.textPrimary,
                        fontFamily = NexusDisplayFont,
                        fontSize = metrics.headingSp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(tokens.spaceMd))
                    Row(
                        modifier = Modifier
                            .testTag("surf_history_clear_all_btn")
                            .tvGlassFocusable(
                                palette = palette,
                                cornerRadius = tokens.radiusPill,
                                borderlessWhenIdle = recentHistory.isEmpty()
                            ) {
                                if (session.historyItems.isEmpty()) {
                                    Toast.makeText(context, "History is already clear", Toast.LENGTH_SHORT).show()
                                } else {
                                    onClearAllHistory()
                                }
                            }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon(
                            type = "TRASH",
                            tint = if (recentHistory.isNotEmpty()) palette.danger else palette.textMuted,
                            modifier = Modifier.size(metrics.iconXs)
                        )
                        Text(
                            text = "Clear All History",
                            color = if (recentHistory.isNotEmpty()) palette.danger else palette.textMuted,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (recentHistory.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvSkipFocus()
                            .clip(RoundedCornerShape(tokens.radiusPill))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.42f))
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "No browsing history yet",
                            color = palette.textMuted,
                            fontSize = metrics.captionSp
                        )
                    }
                } else {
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
                                    .tvGlassFocusable(
                                        palette = palette,
                                        cornerRadius = tokens.radiusMd,
                                        onLongClick = { menuHistoryItem = item }
                                    ) {
                                        session.navigateTo(item.url)
                                    }
                                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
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
                        repeat(historyCols - recentHistory.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    // Modal Dialog for adding a new Quick Site (keeps Start Page single-screen without layout shifts)
    if (showAddQuickSiteDialog) {
        AddQuickSiteDialog(
            palette = palette,
            onPinSite = { title, url, useVpn ->
                onAddBookmark(title, url, useVpn)
                showAddQuickSiteDialog = false
            },
            onOpenQrPin = {
                showAddQuickSiteDialog = false
                session.qrDialogMode = QrRemoteInputMode.BROWSER_QUICK_SITE
                session.showQrDialog = true
            },
            onDismiss = { showAddQuickSiteDialog = false }
        )
    }

    // Long-OK Action Dialog for Quick Sites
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
                TvActionMenuItem(icon = "TRASH", label = "Remove from Quick Sites", isDanger = true) {
                    menuBookmark = null
                    onRemoveBookmark(bm.id)
                }
            ),
            onDismiss = { menuBookmark = null }
        )
    }

    // Long-OK Action Dialog for Saved Streams
    menuSavedStream?.let { stream ->
        TvItemActionMenuDialog(
            title = stream.title,
            subtitle = stream.url,
            palette = palette,
            actions = listOf(
                TvActionMenuItem(icon = "PLAY", label = "Play Stream", isHighlighted = true) {
                    menuSavedStream = null
                    onPlaySavedStream(stream)
                },
                TvActionMenuItem(icon = "TRASH", label = "Remove Saved Stream", isDanger = true) {
                    menuSavedStream = null
                    onDeleteSavedStream(stream.id)
                }
            ),
            onDismiss = { menuSavedStream = null }
        )
    }

    // Long-OK Action Dialog for History entries
    menuHistoryItem?.let { item ->
        TvItemActionMenuDialog(
            title = item.title.ifBlank { item.url },
            subtitle = item.url,
            palette = palette,
            actions = listOf(
                TvActionMenuItem(icon = "BROWSER", label = "Open Website", isHighlighted = true) {
                    menuHistoryItem = null
                    session.navigateTo(item.url)
                },
                TvActionMenuItem(icon = "TRASH", label = "Remove from History", isDanger = true) {
                    menuHistoryItem = null
                    onDeleteHistoryItem(item.id)
                }
            ),
            onDismiss = { menuHistoryItem = null }
        )
    }
}

/**
 * Display-only non-focusable telemetry chip rendered in the Start Page header.
 */
@Composable
private fun StartInfoTelemetryCard(
    icon: String,
    label: String,
    subLabel: String,
    accentColor: Color,
    palette: NexusPalette
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    // Borderless frosted telemetry capsule in the Start Page header
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(tokens.radiusPill))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        accentColor.copy(alpha = 0.13f),
                        palette.cardSurfaceBase.copy(alpha = 0.62f)
                    )
                )
            )
            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
    ) {
        VectorIcon(icon, accentColor, Modifier.size(metrics.iconSm))
        // Tabular telemetry numbers in Start Page frosted capsule
        Column {
            Text(
                text = label,
                color = palette.textPrimary,
                fontFamily = NexusMonoFont,
                fontSize = metrics.captionSp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = subLabel,
                color = palette.textMuted,
                fontSize = metrics.microSp,
                maxLines = 1
            )
        }
    }
}

/**
 * Clean modal dialog for pinning a Quick Site manually (or switching to Phone QR Pin).
 */
@Composable
private fun AddQuickSiteDialog(
    palette: NexusPalette,
    onPinSite: (title: String, url: String, useVpn: Boolean) -> Unit,
    onOpenQrPin: () -> Unit,
    onDismiss: () -> Unit
) {
    var titleInput by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }
    var useVpn by remember { mutableStateOf(false) }
    val titleFocus = remember { FocusRequester() }

    Dialog(onDismissRequest = onDismiss, properties = NexusDialogProperties) {
        NexusResponsiveDialogHost {
            val metrics = LocalNexusMetrics.current
            val tokens = LocalNexusTokens.current
            BackHandler { onDismiss() }
            TvModalFocusAnchor(focusRequester = titleFocus, enabled = true, keys = arrayOf("addQuickSite"))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xA6020706))
                    .tvScrimDismiss { onDismiss() }
                    .nexusDialogSafePadding(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .width(metrics.dialogWidthMedium)
                        .clip(RoundedCornerShape(tokens.radiusXl))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                        .border(metrics.hairlineWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusXl))
                        .tvModalSurface(onDismiss = onDismiss)
                        .padding(metrics.dialogInnerPad),
                    verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Add Quick Site",
                            color = palette.textPrimary,
                            fontSize = metrics.titleSp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                    onOpenQrPin()
                                }
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            VectorIcon("QR_CODE", palette.accent, Modifier.size(metrics.iconSm))
                            Text("QR Quick Pin", color = palette.accent, fontSize = metrics.captionSp, fontWeight = FontWeight.Bold)
                        }
                    }

                    TvGlassTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        placeholder = "Site Name (e.g. Movies Hub)",
                        palette = palette,
                        focusRequester = titleFocus,
                        qrFieldLabel = "Quick Site Name",
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("surf_add_site_title")
                    )

                    TvGlassTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = "Website URL (e.g. example.com)",
                        palette = palette,
                        imeAction = ImeAction.Done,
                        qrFieldLabel = "Quick Site URL",
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("surf_add_site_url")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .testTag("surf_add_site_vpn_toggle")
                                .tvGlassFocusable(palette = palette, isSelected = useVpn, cornerRadius = tokens.radiusSm) {
                                    useVpn = !useVpn
                                }
                                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            VectorIcon("VPN", if (useVpn) palette.accent else palette.textMuted, Modifier.size(metrics.iconSm))
                            Text(
                                text = if (useVpn) "Auto VPN: ON" else "Auto VPN: OFF",
                                color = if (useVpn) palette.accent else palette.textSecondary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)) {
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) { onDismiss() }
                                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm)
                            ) {
                                Text("Cancel", color = palette.textSecondary, fontSize = metrics.labelSp)
                            }
                            Box(
                                modifier = Modifier
                                    .testTag("surf_add_site_pin_btn")
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                        val cleanUrl = urlInput.trim()
                                        if (cleanUrl.isNotBlank()) {
                                            val normalized = if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                                                cleanUrl
                                            } else {
                                                "https://$cleanUrl"
                                            }
                                            val title = titleInput.trim().ifBlank {
                                                runCatching { Uri.parse(normalized).host.orEmpty() }.getOrDefault(cleanUrl)
                                            }
                                            onPinSite(title, normalized, useVpn)
                                        }
                                    }
                                    .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm)
                            ) {
                                Text("Save Site", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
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
    onToggleElementBlock: () -> Unit,
    onOpenVpn: () -> Unit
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
                    .padding(metrics.dialogInnerPad),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
            ) {
                VectorIcon("BROWSER", palette.accent, Modifier.size(metrics.iconLg))
                Text("Page couldn't load", color = palette.textPrimary, fontSize = metrics.titleSp, fontWeight = FontWeight.Bold)
                Text(session.loadErrorMessage.orEmpty(), color = palette.textSecondary, fontSize = metrics.labelSp)
                // Row 1: Retry & Back
                Row(
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .focusRequester(retryFocus)
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                session.loadErrorMessage = null
                                session.activeWebView?.reload()
                            }
                            .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm))
                        Text("Retry", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                session.loadErrorMessage = null
                                if (session.activeWebView?.canGoBack() == true) {
                                    session.activeWebView?.goBack()
                                } else {
                                    session.navigateTo(BrowserTab.START_PAGE_URL)
                                }
                            }
                            .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("BACK", palette.textSecondary, Modifier.size(metrics.iconSm))
                        Text("Back", color = palette.textSecondary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                    }
                }
                // Row 2: ShreeVPN recovery & Shield options
                Row(
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                    } else {
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                    onOpenVpn()
                                }
                                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                        ) {
                            VectorIcon("VPN", palette.accent, Modifier.size(metrics.iconSm))
                            Text("Bypass w/ ShreeVPN", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                onOpenVpn()
                            }
                            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
                    ) {
                        VectorIcon("SLIDERS", palette.textPrimary, Modifier.size(metrics.iconSm))
                        Text("Pick Country", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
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
                    .clip(RoundedCornerShape(tokens.radiusLg))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                    .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceMd),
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
                .clip(RoundedCornerShape(tokens.radiusXl))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceMd),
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
                .clip(RoundedCornerShape(tokens.radiusXl))
                .background(palette.glossyCardBrush(true, false))
                .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceMd),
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
                .clip(RoundedCornerShape(tokens.radiusXl))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .padding(horizontal = tokens.spaceLg, vertical = tokens.spaceMd),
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
                            .clip(RoundedCornerShape(ctxTokens.radiusXl))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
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
