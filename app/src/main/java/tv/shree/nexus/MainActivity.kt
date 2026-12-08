package tv.shree.nexus

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.NavDestination
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.ui.components.NexusSidebar
import tv.shree.nexus.ui.components.toPalette
import tv.shree.nexus.ui.screens.BrowserScreen
import tv.shree.nexus.ui.screens.FileManagerScreen
import tv.shree.nexus.ui.screens.LiveTvScreen
import tv.shree.nexus.ui.screens.SettingsScreen
import tv.shree.nexus.ui.screens.VideoPlayerScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) window.colorMode = ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
        setContent { tv.shree.nexus.ui.components.ProvideNexusResponsiveScale { ShreeNexusApp() } }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
fun ShreeNexusApp() {
    val context = LocalContext.current
    val store = remember { NexusStore(context) }
    val downloadManager = remember { StreamDownloadManager(context, store) }
    var currentDestination by remember { mutableStateOf(NavDestination.LIVE_TV) }
    var mountedDestinations by remember { mutableStateOf(setOf(NavDestination.LIVE_TV)) }
    var settings by remember { mutableStateOf(store.loadSettings()) }
    var bookmarks by remember { mutableStateOf(store.loadBookmarks()) }
    var savedStreams by remember { mutableStateOf(store.loadSavedStreams()) }
    var watchHistory by remember { mutableStateOf(store.loadWatchHistory()) }
    var activeSession by remember { mutableStateOf<ActiveMediaSession?>(null) }
    var isLiveTvFullscreen by remember { mutableStateOf(false) }
    var isVideoFullscreen by remember { mutableStateOf(false) }
    var isBrowserFullWidth by remember { mutableStateOf(false) }
    val palette = remember(settings.themePresetId, settings.themeSurfaceStyleId) { settings.theme.toPalette(settings.surfaceStyle) }

    val requiredPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    var hasStoragePermission by remember {
        mutableStateOf(requiredPermissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED })
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasStoragePermission = result.values.all { it }
    }

    fun selectDestination(dest: NavDestination) {
        if (dest != NavDestination.LIVE_TV) isLiveTvFullscreen = false
        if (dest != NavDestination.VIDEO) isVideoFullscreen = false
        if (dest != NavDestination.BROWSER) isBrowserFullWidth = false
        mountedDestinations = mountedDestinations + dest
        currentDestination = dest
    }

    BackHandler(enabled = currentDestination == NavDestination.VIDEO && activeSession != null) {
        if (isVideoFullscreen) isVideoFullscreen = false else activeSession = null
    }

    fun updateSettings(newSettings: NexusSettingsState) {
        settings = newSettings
        store.saveSettings(newSettings)
    }

    fun launchInUnifiedPlayer(session: ActiveMediaSession) {
        val resumeMs = if (session.resumePositionMs > 0L) session.resumePositionMs
        else watchHistory.find { it.uri == session.uri }?.positionMs ?: 0L
        activeSession = session.copy(resumePositionMs = resumeMs)
        isLiveTvFullscreen = false
        isVideoFullscreen = false
        isBrowserFullWidth = false
        mountedDestinations = mountedDestinations + NavDestination.VIDEO
        currentDestination = NavDestination.VIDEO
    }

    val showSidebar = !(
        (currentDestination == NavDestination.LIVE_TV && isLiveTvFullscreen && settings.autoHideSidebarInFullscreen) ||
        (currentDestination == NavDestination.VIDEO && activeSession != null && isVideoFullscreen && settings.autoHideSidebarInFullscreen) ||
        (currentDestination == NavDestination.BROWSER && isBrowserFullWidth)
    )

    Box(modifier = Modifier.fillMaxSize().background(palette.rootGradient)) {
        FeelGoodAuroraVectorBackground(palette = palette, modifier = Modifier.fillMaxSize())
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val sidebarWidth = maxWidth * settings.sidebarRatio
            Row(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(visible = showSidebar, enter = expandHorizontally(tween(180, easing = FastOutSlowInEasing)), exit = shrinkHorizontally(tween(160, easing = FastOutSlowInEasing))) {
                    NexusSidebar(modifier = Modifier.width(sidebarWidth).fillMaxHeight(), currentDestination = currentDestination, palette = palette, savedStreamsCount = savedStreams.size, onSelect = { dest -> selectDestination(dest) })
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (NavDestination.LIVE_TV in mountedDestinations) KeepAlivePane(isActive = currentDestination == NavDestination.LIVE_TV) {
                        LiveTvScreen(isScreenActive = currentDestination == NavDestination.LIVE_TV, isFullscreen = isLiveTvFullscreen, settings = settings, palette = palette, store = store, onToggleAiEnhance = { updateSettings(settings.copy(aiEnhanceEnabled = !settings.aiEnhanceEnabled)) }, onUpdateSettings = { updated -> updateSettings(updated) }, onToggleFullscreen = { full -> isLiveTvFullscreen = full })
                    }
                    if (NavDestination.VIDEO in mountedDestinations) KeepAlivePane(isActive = currentDestination == NavDestination.VIDEO) {
                        VideoPlayerScreen(activeSession = activeSession, isFullscreen = isVideoFullscreen, hasStoragePermission = hasStoragePermission, onRequestStoragePermission = { permissionLauncher.launch(requiredPermissions) }, savedStreams = savedStreams, watchHistory = watchHistory, settings = settings, palette = palette, downloadManager = downloadManager, onToggleAiEnhance = { updateSettings(settings.copy(aiEnhanceEnabled = !settings.aiEnhanceEnabled)) }, onUpdateSettings = { updated -> updateSettings(updated) }, onPlaySession = { session -> launchInUnifiedPlayer(session) }, onExitPlayback = { isVideoFullscreen = false; activeSession = null }, onToggleFullscreen = { isVideoFullscreen = !isVideoFullscreen }, onDeleteSavedStream = { streamId -> val updated = savedStreams.filterNot { it.id == streamId }; savedStreams = updated; store.saveSavedStreams(updated) }, onProgressUpdate = { uri, title, format, headers, posMs, durMs -> val entry = WatchHistoryItem(uri = uri, title = title, format = format, headers = headers, positionMs = posMs, durationMs = durMs, updatedAt = System.currentTimeMillis()); val updated = (listOf(entry) + watchHistory.filterNot { it.uri == uri }).take(40); watchHistory = updated; store.saveWatchHistory(updated) })
                    }
                    if (NavDestination.FILES in mountedDestinations) KeepAlivePane(isActive = currentDestination == NavDestination.FILES) {
                        FileManagerScreen(palette = palette, hasStoragePermission = hasStoragePermission, onRequestStoragePermission = { permissionLauncher.launch(requiredPermissions) }, onPlayVideo = { uri, title -> launchInUnifiedPlayer(ActiveMediaSession(uri = uri, title = title, format = "LOCAL")) })
                    }
                    if (NavDestination.BROWSER in mountedDestinations) KeepAlivePane(isActive = currentDestination == NavDestination.BROWSER) {
                        BrowserScreen(isScreenActive = currentDestination == NavDestination.BROWSER, isBrowserFullWidth = isBrowserFullWidth, settings = settings, palette = palette, store = store, bookmarks = bookmarks, onToggleFullWidth = { isBrowserFullWidth = !isBrowserFullWidth }, onAddBookmark = { title, url, useVpn -> if (bookmarks.none { it.url == url }) { val updated = listOf(BrowserBookmark(title = title.take(24), url = url, useVpn = useVpn)) + bookmarks; bookmarks = updated; store.saveBookmarks(updated) } }, onToggleBookmarkVpn = { id -> val updated = bookmarks.map { bm -> if (bm.id == id) bm.copy(useVpn = !bm.useVpn) else bm }; bookmarks = updated; store.saveBookmarks(updated) }, onRemoveBookmark = { id -> val updated = bookmarks.filterNot { it.id == id }; bookmarks = updated; store.saveBookmarks(updated) }, onUpdateSettings = { updated -> updateSettings(updated) }, onToggleShield = { updateSettings(settings.copy(shieldEnabled = !settings.shieldEnabled)) }, onToggleAggressive = { updateSettings(settings.copy(aggressiveAdBlock = !settings.aggressiveAdBlock)) }, onTogglePopupBlock = { updateSettings(settings.copy(popupBlockEnabled = !settings.popupBlockEnabled)) }, onToggleElementBlock = { updateSettings(settings.copy(elementBlockMode = !settings.elementBlockMode)) }, onToggleDesktopUa = { updateSettings(settings.copy(desktopUserAgent = !settings.desktopUserAgent)) }, onToggleCursor = { updateSettings(settings.copy(virtualCursorEnabled = !settings.virtualCursorEnabled)) }, onPlayStreamInPlayer = { media -> launchInUnifiedPlayer(ActiveMediaSession(uri = media.url, title = media.title, format = media.format, headers = media.headers)) }, onSaveStreamToPlayer = { media -> if (savedStreams.none { it.url == media.url }) { val updated = listOf(SavedStream(title = media.title, url = media.url, format = media.format, headers = media.headers)) + savedStreams; savedStreams = updated; store.saveSavedStreams(updated) } })
                    }
                    if (NavDestination.SETTINGS in mountedDestinations) KeepAlivePane(isActive = currentDestination == NavDestination.SETTINGS) {
                        SettingsScreen(settings = settings, palette = palette, onUpdateSettings = { updateSettings(it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun KeepAlivePane(isActive: Boolean, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(targetValue = if (isActive) 1f else 0f, animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing), label = "paneAlpha")
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (isActive) 10f else 0f)
            .focusGroup()
            .focusProperties { canFocus = isActive }
            .graphicsLayer { this.alpha = alpha }
            .then(if (alpha <= 0.01f) Modifier.graphicsLayer { translationX = 100_000f } else Modifier)
    ) { content() }
}
