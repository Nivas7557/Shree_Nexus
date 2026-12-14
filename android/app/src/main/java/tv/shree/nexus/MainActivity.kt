package tv.shree.nexus

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.AppUpdateUiState
import tv.shree.nexus.engine.AppUpdaterEngine
import tv.shree.nexus.engine.BackgroundSyncEngine
import tv.shree.nexus.engine.CrashLogger
import tv.shree.nexus.engine.ExoPlayerPool
import tv.shree.nexus.engine.MemoryGuardEngine
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.engine.YouTubeHubEngine
import tv.shree.nexus.engine.YouTubePluginLoader
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.NavDestination
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.model.YouTubeMode
import tv.shree.nexus.ui.components.AppUpdateDialog
import tv.shree.nexus.ui.components.LeanbackRemoteHintsBar
import tv.shree.nexus.ui.components.LiveConnectionStatusBadge
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.LocalReturnToSidebar
import tv.shree.nexus.ui.components.LocalUiIconStyle
import tv.shree.nexus.ui.components.LocalWorkspaceEntryNonce
import tv.shree.nexus.ui.components.NexusSidebar
import tv.shree.nexus.ui.components.ProvideNexusDesignTokens
import tv.shree.nexus.ui.components.WarmBrowserHost
import tv.shree.nexus.ui.components.resolveLeanbackMode
import tv.shree.nexus.ui.components.toPalette
import tv.shree.nexus.ui.components.tvFocusMemory
import tv.shree.nexus.ui.components.tvWorkspaceFocusLock
import tv.shree.nexus.ui.screens.BrowserScreen
import tv.shree.nexus.ui.screens.FileManagerScreen
import tv.shree.nexus.ui.screens.LiveTvScreen
import tv.shree.nexus.ui.screens.SettingsScreen
import tv.shree.nexus.ui.screens.VideoPlayerScreen
import tv.shree.nexus.ui.screens.VideoThumbCache
import tv.shree.nexus.ui.screens.YouTubeScreen
import kotlin.math.PI
import kotlin.math.sin

// Main entry Activity for ShreeNexus TV Suite
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Install offline uncaught exception logger before Compose starts so boot-time crashes are captured too
        CrashLogger.install(applicationContext)

        // Preserve native OS/hardware display color calibration (never force wide-gamut or HDR display overrides)

        // Enable edge-to-edge full-screen immersive mode by hiding system status & navigation bars
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())

        setContent {
            tv.shree.nexus.ui.components.ProvideNexusResponsiveScale {
                ShreeNexusApp()
            }
        }
    }

    // Re-hide system bars whenever the window regains focus (e.g., after system dialogs)
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            WindowInsetsControllerCompat(window, window.decorView)
                .hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Delegate OS memory trim signals to MemoryGuardEngine for graduated LMKD protection
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        MemoryGuardEngine.handleTrimMemory(applicationContext, level, source = "ACTIVITY")
    }

    // Handle emergency OS low-memory callback before lmkd terminates the TV process
    override fun onLowMemory() {
        super.onLowMemory()
        MemoryGuardEngine.handleLowMemory(applicationContext, source = "ACTIVITY")
    }
}

// Root composable managing shared state, permissions, sidebar, and Keep-Alive zero-stutter workspace routing
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ShreeNexusApp() {
    val context = LocalContext.current
    val store = remember { NexusStore(context) }
    val downloadManager = remember { StreamDownloadManager(context, store) }

    // Core reactive states loaded dynamically from persistent local storage (Live TV leads as primary tab)
    var currentDestination by remember { mutableStateOf(NavDestination.LIVE_TV) }
    // Keep ONLY WebView-backed Browser warm in memory once visited (zero focus interference when hidden!)
    var hasMountedBrowser by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(store.loadSettings()) }
    var bookmarks by remember { mutableStateOf(store.loadBookmarks()) }
    var savedStreams by remember { mutableStateOf(store.loadSavedStreams()) }
    var watchHistory by remember { mutableStateOf(store.loadWatchHistory()) }
    var activeVideoSubSection by remember { mutableStateOf(store.loadLastVideoSubSection()) }
    var pendingRecapture by remember { mutableStateOf<PendingRecaptureRequest?>(null) }
    var activeSession by remember { mutableStateOf<ActiveMediaSession?>(null) }
    var isLiveTvFullscreen by remember { mutableStateOf(false) }
    var isVideoFullscreen by remember { mutableStateOf(false) }
    var isBrowserFullWidth by remember { mutableStateOf(false) }
    var browserCacheClearNonce by remember { mutableIntStateOf(0) }
    val latestSettings by rememberUpdatedState(settings)
    val lifecycleOwner = LocalLifecycleOwner.current
    val appUpdateState by AppUpdaterEngine.state.collectAsStateWithLifecycle()
    val showAppUpdatePrompt by AppUpdaterEngine.showPromptModal.collectAsStateWithLifecycle()
    // Collect active download tasks, Live TV playback activity, and background sync status reactively
    val activeDownloadTasks by downloadManager.activeTasks.collectAsStateWithLifecycle()
    val isLiveTvStreaming by ExoPlayerPool.liveStreamActive.collectAsStateWithLifecycle()
    val contentSyncState by BackgroundSyncEngine.syncState.collectAsStateWithLifecycle()

    // Record active workspace screen breadcrumbs so crash logs identify where a failure occurred
    LaunchedEffect(currentDestination) {
        CrashLogger.recordScreen(currentDestination.name)
    }

    // Pick Android 13+ scoped media permissions or legacy storage permission dynamically
    val requiredPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    var hasAllFilesAccess by remember {
        mutableStateOf(hasAllFilesStorageAccess())
    }

    var hasStoragePermission by remember {
        mutableStateOf(
            hasAllFilesStorageAccess() || requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    // Launcher to request runtime media/storage permissions from the OS
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val allFilesGranted = hasAllFilesStorageAccess()
        hasAllFilesAccess = allFilesGranted
        hasStoragePermission = allFilesGranted || result.values.all { it }
    }

    val memoryTrimEpoch by MemoryGuardEngine.trimEpoch.collectAsStateWithLifecycle()
    val memoryWarningBanner by MemoryGuardEngine.warningBanner.collectAsStateWithLifecycle()

    // Release idle hidden WebView renderer when OS or LMKD watchdog reports memory pressure while another tab is active
    LaunchedEffect(memoryTrimEpoch) {
        if (memoryTrimEpoch > 0 && hasMountedBrowser && currentDestination != NavDestination.BROWSER) {
            hasMountedBrowser = false
        }
    }

    // Automatically resume APK installs, refresh storage permissions, and run foreground-only LMKD memory guard
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    CrashLogger.recordEvent("LIFECYCLE", "ON_RESUME")
                    MemoryGuardEngine.startAutoMonitor(context)
                    AppUpdaterEngine.resumeInstallIfPermitted(context)
                    val allFilesGranted = hasAllFilesStorageAccess()
                    hasAllFilesAccess = allFilesGranted
                    hasStoragePermission = allFilesGranted || requiredPermissions.all {
                        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    // Stop foreground polling and proactively trim idle TV RAM so 2K Google TV lmkd doesn't SIGKILL us
                    CrashLogger.recordEvent("LIFECYCLE", "ON_STOP")
                    MemoryGuardEngine.stopAutoMonitor()
                    MemoryGuardEngine.handleUiHidden(context)
                    if (currentDestination != NavDestination.BROWSER && hasMountedBrowser) {
                        hasMountedBrowser = false
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            MemoryGuardEngine.stopAutoMonitor()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Pre-warm Chromium UA, record OS exit logs, schedule background sync, & run silent startup updates
    LaunchedEffect(Unit) {
        CrashLogger.captureSystemExitReasons(context)
        tv.shree.nexus.engine.ShreeSurfCoreEngine.warmUp(context)
        if (latestSettings.browserAutoCleanCache) {
            val activeUrls = downloadManager.activeTasks.value.keys
            val protectedTg = TelegramStreamProxy.getProtectedCacheFilePaths(activeUrls)
            StorageHygieneEngine.runSafeAutoHygiene(
                context = context,
                store = store,
                clearWebViewDiskCache = false,
                activeDownloadUrls = activeUrls,
                activeTelegramFiles = protectedTg
            )
        } else {
            store.prunePreferencesBounds()
        }

        // Schedule native periodic JobScheduler sync and run silent startup AdBlock + IPTV + APK checks
        BackgroundSyncEngine.scheduleOrCancelJob(context, latestSettings)
        launch(Dispatchers.IO) {
            BackgroundSyncEngine.syncAllContent(context, store, force = false)
            delay(2_200L)
            AppUpdaterEngine.checkForUpdates(context, store, manual = false)
        }
    }

    // Release download coroutines, pooled ExoPlayer instances, and idle temp files cleanly when ShreeNexus closes
    DisposableEffect(Unit) {
        onDispose {
            val activeUrls = downloadManager.activeTasks.value.keys
            ExoPlayerPool.evictAll()
            VideoThumbCache.clear()
            YouTubeHubEngine.clearThumbCache()
            YouTubePluginLoader.unload()
            downloadManager.shutdown()
            TelegramStreamProxy.cleanupIdleCache(context, emptySet())
            if (latestSettings.browserAutoCleanCache) {
                val appCtx = context.applicationContext
                // Never delete raw Chromium cache files if WebView ran in this process (prevents native SIGSEGV on exit)
                val safeToPruneWebViewDisk = !StorageHygieneEngine.isWebViewProcessActive()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    StorageHygieneEngine.runSafeAutoHygiene(
                        context = appCtx,
                        store = store,
                        clearWebViewDiskCache = safeToPruneWebViewDisk,
                        activeDownloadUrls = activeUrls,
                        activeTelegramFiles = emptySet()
                    )
                }
            }
        }
    }

    // Resolve palette dynamically from both Theme Preset and Surface Style (Multi-Tone Aurora vs Pure Solid Glass)
    val palette = remember(settings.themePresetId, settings.themeSurfaceStyleId) {
        settings.theme.toPalette(settings.surfaceStyle)
    }

    // Storage permission state is initialized above so ON_RESUME refreshes All Files Access immediately

    // Resolve Android TV Leanback UI mode (Auto-detects Android TV devices or follows user override)
    val isLeanbackMode = remember(settings.tvUiModeId) {
        resolveLeanbackMode(context, settings.tvUiMode)
    }
    // Initialize sidebar focus flag to match Leanback TV mode so touch phones never start with a stale focused rail
    var isSidebarFocused by remember(isLeanbackMode) { mutableStateOf(isLeanbackMode) }
    var workspaceEntryNonce by remember { mutableIntStateOf(0) }
    val sidebarFocusRequester = remember { FocusRequester() }
    val inputModeManager = LocalInputModeManager.current

    var videoReturnDestination by remember { mutableStateOf(NavDestination.VIDEO) }

    fun closeActiveVideoSession(returnToOrigin: Boolean = false) {
        val targetReturn = videoReturnDestination
        isVideoFullscreen = false
        activeSession = null
        videoReturnDestination = NavDestination.VIDEO
        TelegramStreamProxy.stopBackgroundBrowserDownloads(
            activeOfflineDownloadUrls = downloadManager.activeTasks.value.keys,
            cancelBubbleDownloads = true
        )
        if (returnToOrigin && targetReturn == NavDestination.YOUTUBE) {
            currentDestination = NavDestination.YOUTUBE
        }
    }

    // Helper to switch destination cleanly — always clears any stale active playback session so clicking Video Player opens the Library!
    fun selectDestination(dest: NavDestination) {
        if (dest != NavDestination.LIVE_TV) isLiveTvFullscreen = false
        if (dest != NavDestination.BROWSER) isBrowserFullWidth = false
        if (activeSession != null) {
            closeActiveVideoSession(returnToOrigin = false)
        }
        if (dest == NavDestination.BROWSER) hasMountedBrowser = true
        currentDestination = dest
    }

    // Activate tab and dispatch one-shot focus entry straight to Row 0, Item 0 of the active screen
    fun enterWorkspaceFromSidebar(dest: NavDestination) {
        selectDestination(dest)
        workspaceEntryNonce++
    }

    // Ensure TV launch starts in Keyboard/D-Pad input mode and highlights the Sidebar rail once on boot
    LaunchedEffect(isLeanbackMode) {
        if (isLeanbackMode) {
            runCatching { inputModeManager.requestInputMode(InputMode.Keyboard) }
        }
    }
    LaunchedEffect(Unit) {
        if (isLeanbackMode) {
            withFrameNanos { }
            runCatching { sidebarFocusRequester.requestFocus() }
        }
    }

    // TV remote Back key for Video Player: exit fullscreen first, then exit active video playback session cleanly
    BackHandler(enabled = currentDestination == NavDestination.VIDEO && activeSession != null) {
        if (isVideoFullscreen) {
            isVideoFullscreen = false
        } else {
            closeActiveVideoSession(returnToOrigin = true)
        }
    }

    // TV remote Leanback Back-to-Sidebar & Double-Back to Exit guard at root
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    val isAtRootLevel = !isLiveTvFullscreen &&
        !(currentDestination == NavDestination.VIDEO && activeSession != null) &&
        !isBrowserFullWidth
    BackHandler(enabled = isAtRootLevel) {
        if (isLeanbackMode && !isSidebarFocused) {
            // Standard Android TV Leanback behavior: Back from content jumps cleanly to the left navigation rail first!
            runCatching { sidebarFocusRequester.requestFocus() }
            return@BackHandler
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs <= 2_000L) {
            (context as? Activity)?.finish()
        } else {
            lastBackPressMs = now
            Toast.makeText(context, "Press Back again to exit ShreeNexus", Toast.LENGTH_SHORT).show()
        }
    }

    // Update settings in memory and persist immediately to SharedPreferences
    fun updateSettings(newSettings: NexusSettingsState) {
        settings = newSettings
        store.saveSettings(newSettings)
        if (newSettings.youtubeMode == YouTubeMode.SMARTTUBE_HYBRID) {
            YouTubePluginLoader.unload()
        }
    }

    // Replace an expired stream URL across Saved Streams & Continue Watching cleanly after rehydration or 1DM re-capture
    fun replaceExpiredStreamUrl(
        oldUri: String,
        newUri: String,
        newHeaders: Map<String, String>,
        originPageUrl: String,
        telegramSourceUrl: String
    ) {
        if (oldUri.isBlank() || newUri.isBlank() || oldUri == newUri) return
        if (savedStreams.any { it.url == oldUri }) {
            val updatedSaved = savedStreams.map { s ->
                if (s.url == oldUri) {
                    s.copy(
                        url = newUri,
                        headers = if (newHeaders.isNotEmpty()) newHeaders else s.headers,
                        originPageUrl = originPageUrl.ifBlank { s.originPageUrl },
                        telegramSourceUrl = telegramSourceUrl.ifBlank { s.telegramSourceUrl }
                    )
                } else s
            }
            savedStreams = updatedSaved
            store.saveSavedStreams(updatedSaved)
        }
        if (watchHistory.any { it.uri == oldUri }) {
            val updatedHistory = watchHistory.map { h ->
                if (h.uri == oldUri) {
                    h.copy(
                        uri = newUri,
                        headers = if (newHeaders.isNotEmpty()) newHeaders else h.headers,
                        originPageUrl = originPageUrl.ifBlank { h.originPageUrl },
                        telegramSourceUrl = telegramSourceUrl.ifBlank { h.telegramSourceUrl }
                    )
                } else h
            }
            watchHistory = updatedHistory
            store.saveWatchHistory(updatedHistory)
        }
    }

    // Launch any local file, saved stream, YouTube stream, or captured URL into the single unified ExoPlayer
    fun launchInUnifiedPlayer(
        session: ActiveMediaSession,
        returnDestination: NavDestination = NavDestination.VIDEO
    ) {
        val savedMatch = savedStreams.find { it.url == session.uri || it.url == session.sourceStreamUrl }
        val historyMatch = watchHistory.find { it.uri == session.uri || it.uri == session.sourceStreamUrl }
        val resolvedOrigin = session.originPageUrl
            .ifBlank { savedMatch?.originPageUrl.orEmpty() }
            .ifBlank { historyMatch?.originPageUrl.orEmpty() }
        val resolvedTgSrc = session.telegramSourceUrl
            .ifBlank { savedMatch?.telegramSourceUrl.orEmpty() }
            .ifBlank { historyMatch?.telegramSourceUrl.orEmpty() }
            .ifBlank { TelegramStreamProxy.getOriginalSourceUrl(session.uri).orEmpty() }

        var resolvedSession = session.copy(
            originPageUrl = resolvedOrigin,
            telegramSourceUrl = resolvedTgSrc
        )

        // Instant 0ms silent rehydration: if local Telegram proxy port changed but Telegram Web tab is open, revive seamlessly!
        if (TelegramStreamProxy.isDeadLocalProxyUrl(resolvedSession.uri) && resolvedTgSrc.isNotBlank()) {
            val rehydrated = TelegramStreamProxy.rehydrateTelegramUrl(
                context = context,
                telegramSourceUrl = resolvedTgSrc,
                fileName = resolvedSession.title,
                originPageUrl = resolvedOrigin
            )
            if (rehydrated != null) {
                replaceExpiredStreamUrl(
                    oldUri = resolvedSession.uri,
                    newUri = rehydrated.url,
                    newHeaders = rehydrated.headers,
                    originPageUrl = resolvedOrigin,
                    telegramSourceUrl = resolvedTgSrc
                )
                resolvedSession = resolvedSession.copy(
                    uri = rehydrated.url,
                    sourceStreamUrl = if (resolvedSession.sourceStreamUrl != null) rehydrated.url else null
                )
            }
        }

        val resumeMs = if (resolvedSession.resumePositionMs > 0L) {
            resolvedSession.resumePositionMs
        } else {
            watchHistory.find { it.uri == resolvedSession.uri }?.positionMs ?: 0L
        }
        videoReturnDestination = returnDestination
        activeSession = resolvedSession.copy(resumePositionMs = resumeMs)
        isLiveTvFullscreen = false
        isVideoFullscreen = false
        isBrowserFullWidth = false
        currentDestination = NavDestination.VIDEO
        // Immediately stop any background Telegram <video> buffering or bubble download so ZERO extra data is wasted!
        val isProgressiveTg = resolvedSession.uri.contains("/tg/p/", ignoreCase = true)
        TelegramStreamProxy.stopBackgroundBrowserDownloads(
            activeOfflineDownloadUrls = downloadManager.activeTasks.value.keys +
                if (isProgressiveTg) setOf(resolvedSession.uri) else emptySet(),
            cancelBubbleDownloads = !isProgressiveTg
        )
    }

    // Hide left navigation rail in fullscreen cinema/Live TV playback OR when user toggles full-width browsing
    val showSidebar = !(
        (currentDestination == NavDestination.LIVE_TV && isLiveTvFullscreen && settings.autoHideSidebarInFullscreen) ||
            (currentDestination == NavDestination.VIDEO && activeSession != null && isVideoFullscreen && settings.autoHideSidebarInFullscreen) ||
            (currentDestination == NavDestination.BROWSER && isBrowserFullWidth)
        )
    val shouldCollapseRail = isLeanbackMode && settings.leanbackAutoCollapseRail && !isSidebarFocused

    // Reset sidebar focus flag whenever the rail is hidden in fullscreen/cinema mode
    LaunchedEffect(showSidebar) {
        if (!showSidebar) isSidebarFocused = false
    }

    // Show ambient airbrushed calligraphy "S" softly on main workspace screens (hidden during fullscreen playback or active webpages)
    val showAmbientMonogram = showSidebar &&
        currentDestination != NavDestination.BROWSER &&
        !(currentDestination == NavDestination.VIDEO && activeSession != null)

    ProvideNexusDesignTokens(isLeanbackMode = isLeanbackMode) {
    CompositionLocalProvider(
        LocalUiIconStyle provides settings.uiIconStyle,
        LocalWorkspaceEntryNonce provides workspaceEntryNonce,
        LocalReturnToSidebar provides {
            if (showSidebar) {
                runCatching { sidebarFocusRequester.requestFocus() }
            }
        }
    ) {
    val tokens = LocalNexusTokens.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.rootGradient)
            // Bubble-up Android TV remote Menu / Guide handler: focused cards consume Menu for context menus first,
            // and unhandled Menu/Guide presses jump cleanly to the left navigation rail
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && (event.key == Key.Menu || event.key == Key.Guide)) {
                    if (showSidebar) {
                        runCatching { sidebarFocusRequester.requestFocus() }
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
    ) {
        // Feel-good architectural silk aurora wave + ultra-subtle airbrushed calligraphy "S" ambient watermark (GPU-cached)
        FeelGoodAuroraVectorBackground(
            palette = palette,
            showAmbientMonogram = showAmbientMonogram,
            modifier = Modifier.fillMaxSize()
        )

        val overscanMod = if (settings.leanbackOverscanSafeArea && showSidebar) {
            Modifier.padding(horizontal = tokens.overscanHorizontal, vertical = tokens.overscanVertical)
        } else {
            Modifier
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(overscanMod)
        ) {
            val expandedSidebarWidth = maxWidth * settings.sidebarRatio
            val collapsedRailWidth = tokens.sidebarCollapsedWidth
            val useOverlayExpandRail = isLeanbackMode && settings.leanbackAutoCollapseRail
            val animatedSidebarWidth by animateDpAsState(
                targetValue = if (shouldCollapseRail) collapsedRailWidth else expandedSidebarWidth,
                animationSpec = tween(durationMillis = tokens.animFastMs, easing = FastOutSlowInEasing),
                label = "sidebarWidth"
            )
            val workspaceStartPad = when {
                !showSidebar -> 0.dp
                useOverlayExpandRail -> collapsedRailWidth
                else -> expandedSidebarWidth
            }
            Box(modifier = Modifier.fillMaxSize()) {
                // Pure Single-Active-Screen Workspace with constant bounds & locked directional exits (Back-only Sidebar return)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = workspaceStartPad)
                        .tvWorkspaceFocusLock(enabled = showSidebar)
                ) {
                    if (currentDestination != NavDestination.BROWSER) {
                        // Smooth 60fps GPU crossfade + subtle slide transition between top-level TV workspaces
                        AnimatedContent(
                            targetState = currentDestination,
                            transitionSpec = {
                                (fadeIn(animationSpec = tween(durationMillis = 175, easing = FastOutSlowInEasing)) +
                                    slideInHorizontally(
                                        animationSpec = tween(durationMillis = 195, easing = FastOutSlowInEasing),
                                        initialOffsetX = { fullWidth -> fullWidth / 44 }
                                    )) togetherWith fadeOut(animationSpec = tween(durationMillis = 105))
                            },
                            label = "workspaceScreenTransition",
                            modifier = Modifier
                                .fillMaxSize()
                                .tvFocusMemory()
                        ) { screenDest ->
                            val isActiveScreen = screenDest == currentDestination
                            when (screenDest) {
                                    NavDestination.LIVE_TV -> {
                            LiveTvScreen(
                                isScreenActive = isActiveScreen,
                                isFullscreen = isLiveTvFullscreen,
                                settings = settings,
                                palette = palette,
                                store = store,
                                onToggleAiEnhance = {
                                    updateSettings(settings.copy(aiEnhanceEnabled = !settings.aiEnhanceEnabled))
                                },
                                onUpdateSettings = { updated -> updateSettings(updated) },
                                onToggleFullscreen = { full ->
                                    isLiveTvFullscreen = full
                                }
                            )
                        }

                        NavDestination.VIDEO -> {
                            VideoPlayerScreen(
                                isScreenActive = isActiveScreen,
                                activeSession = activeSession,
                                activeSubSection = activeVideoSubSection,
                                onSelectSubSection = { section ->
                                    activeVideoSubSection = section
                                    store.saveLastVideoSubSection(section)
                                },
                                isFullscreen = isVideoFullscreen,
                                isLeanbackMode = isLeanbackMode,
                                hasStoragePermission = hasStoragePermission,
                                onRequestStoragePermission = { permissionLauncher.launch(requiredPermissions) },
                                savedStreams = savedStreams,
                                watchHistory = watchHistory,
                                settings = settings,
                                palette = palette,
                                downloadManager = downloadManager,
                                onToggleAiEnhance = {
                                    updateSettings(settings.copy(aiEnhanceEnabled = !settings.aiEnhanceEnabled))
                                },
                                onUpdateSettings = { updated -> updateSettings(updated) },
                                onPlaySession = { session -> launchInUnifiedPlayer(session) },
                                onExitPlayback = {
                                    closeActiveVideoSession(returnToOrigin = true)
                                },
                                onToggleFullscreen = {
                                    isVideoFullscreen = !isVideoFullscreen
                                },
                                onDeleteSavedStream = { streamId ->
                                    val updated = savedStreams.filterNot { it.id == streamId }
                                    savedStreams = updated
                                    store.saveSavedStreams(updated)
                                },
                                onDeleteWatchHistoryItem = { uri ->
                                    val updated = watchHistory.filterNot { it.uri == uri }
                                    watchHistory = updated
                                    store.saveWatchHistory(updated)
                                },
                                onClearWatchHistory = {
                                    watchHistory = emptyList()
                                    store.saveWatchHistory(emptyList())
                                    Toast.makeText(context, "Cleared Continue Watching", Toast.LENGTH_SHORT).show()
                                },
                                onRequestRecapture = { req ->
                                    isVideoFullscreen = false
                                    activeSession = null
                                    pendingRecapture = req
                                    selectDestination(NavDestination.BROWSER)
                                },
                                onProgressUpdate = { uri, title, format, headers, posMs, durMs, originPageUrl, telegramSourceUrl ->
                                    val isYourTube = videoReturnDestination == NavDestination.YOUTUBE ||
                                        store.isYourTubeMedia(uri, format, originPageUrl)
                                    if (isYourTube) {
                                        val ytId = tv.shree.nexus.engine.SmartTubeBridge.extractYouTubeVideoId(originPageUrl)
                                            ?: tv.shree.nexus.engine.SmartTubeBridge.extractYouTubeVideoId(uri)
                                        if (!ytId.isNullOrBlank()) {
                                            store.updateYourTubeWatchProgress(ytId, posMs, durMs)
                                        }
                                    } else {
                                        val existing = watchHistory.find { it.uri == uri }
                                        val entry = WatchHistoryItem(
                                            uri = uri,
                                            title = title,
                                            format = format,
                                            headers = headers,
                                            positionMs = posMs,
                                            durationMs = durMs,
                                            updatedAt = System.currentTimeMillis(),
                                            originPageUrl = originPageUrl.ifBlank { existing?.originPageUrl.orEmpty() },
                                            telegramSourceUrl = telegramSourceUrl.ifBlank { existing?.telegramSourceUrl.orEmpty() }
                                        )
                                        val updated = (listOf(entry) + watchHistory.filterNot { it.uri == uri }).take(40)
                                        watchHistory = updated
                                        store.saveWatchHistory(updated)
                                    }
                                }
                            )
                        }

                        NavDestination.YOUTUBE -> {
                            YouTubeScreen(
                                isScreenActive = isActiveScreen,
                                settings = settings,
                                palette = palette,
                                store = store,
                                onUpdateSettings = { updated -> updateSettings(updated) },
                                onPlaySession = { session -> launchInUnifiedPlayer(session, returnDestination = NavDestination.YOUTUBE) },
                                onOpenSettings = { selectDestination(NavDestination.SETTINGS) }
                            )
                        }

                        NavDestination.FILES -> {
                            FileManagerScreen(
                                isScreenActive = isActiveScreen,
                                palette = palette,
                                hasStoragePermission = hasStoragePermission,
                                hasAllFilesAccess = hasAllFilesAccess,
                                onRequestStoragePermission = { permissionLauncher.launch(requiredPermissions) },
                                onRequestAllFilesAccess = { openAllFilesAccessSettings(context) },
                                onPlayVideo = { uri, title ->
                                    launchInUnifiedPlayer(
                                        ActiveMediaSession(
                                            uri = uri,
                                            title = title,
                                            format = "LOCAL"
                                        )
                                    )
                                }
                            )
                        }

                        NavDestination.SETTINGS -> {
                            SettingsScreen(
                                isScreenActive = isActiveScreen,
                                settings = settings,
                                palette = palette,
                                store = store,
                                activeDownloadUrls = activeDownloadTasks.keys,
                                onClearBrowserCacheNow = { browserCacheClearNonce++ },
                                onUpdateSettings = { updateSettings(it) }
                            )
                        }

                                NavDestination.BROWSER -> Unit
                            }
                        }
                    }

                    if (hasMountedBrowser) {
                        WarmBrowserHost(
                            isVisible = currentDestination == NavDestination.BROWSER,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                BrowserScreen(
                                isScreenActive = currentDestination == NavDestination.BROWSER,
                                isBrowserFullWidth = isBrowserFullWidth,
                                settings = settings,
                                palette = palette,
                                store = store,
                                bookmarks = bookmarks,
                                onToggleFullWidth = { isBrowserFullWidth = !isBrowserFullWidth },
                                onAddBookmark = { title, url, useVpn ->
                                    if (bookmarks.none { it.url == url }) {
                                        val updated = listOf(
                                            BrowserBookmark(title = title.take(24), url = url, useVpn = useVpn)
                                        ) + bookmarks
                                        bookmarks = updated
                                        store.saveBookmarks(updated)
                                    }
                                },
                                onToggleBookmarkVpn = { id ->
                                    val updated = bookmarks.map { bm ->
                                        if (bm.id == id) bm.copy(useVpn = !bm.useVpn) else bm
                                    }
                                    bookmarks = updated
                                    store.saveBookmarks(updated)
                                },
                                onRemoveBookmark = { id ->
                                    val updated = bookmarks.filterNot { it.id == id }
                                    bookmarks = updated
                                    store.saveBookmarks(updated)
                                },
                                onUpdateSettings = { updated -> updateSettings(updated) },
                                onToggleShield = { updateSettings(settings.copy(shieldEnabled = !settings.shieldEnabled)) },
                                onToggleAggressive = { updateSettings(settings.copy(aggressiveAdBlock = !settings.aggressiveAdBlock)) },
                                onTogglePopupBlock = { updateSettings(settings.copy(popupBlockEnabled = !settings.popupBlockEnabled)) },
                                onToggleElementBlock = { updateSettings(settings.copy(elementBlockMode = !settings.elementBlockMode)) },
                                onToggleCursor = { updateSettings(settings.copy(virtualCursorEnabled = !settings.virtualCursorEnabled)) },
                                pendingRecapture = pendingRecapture,
                                onRecaptureCompleted = { req, freshMedia ->
                                    pendingRecapture = null
                                    replaceExpiredStreamUrl(
                                        oldUri = req.oldUri,
                                        newUri = freshMedia.url,
                                        newHeaders = freshMedia.headers,
                                        originPageUrl = freshMedia.originPageUrl.ifBlank { req.originPageUrl },
                                        telegramSourceUrl = freshMedia.telegramSourceUrl.ifBlank { req.telegramSourceUrl }
                                    )
                                    Toast.makeText(context, "Fresh stream captured — resuming ${freshMedia.title}", Toast.LENGTH_SHORT).show()
                                    launchInUnifiedPlayer(
                                        ActiveMediaSession(
                                            uri = freshMedia.url,
                                            title = freshMedia.title.ifBlank { req.title },
                                            format = freshMedia.format,
                                            headers = freshMedia.headers,
                                            resumePositionMs = req.resumePositionMs,
                                            sourceStreamUrl = freshMedia.url,
                                            originPageUrl = freshMedia.originPageUrl.ifBlank { req.originPageUrl },
                                            telegramSourceUrl = freshMedia.telegramSourceUrl.ifBlank { req.telegramSourceUrl }
                                        )
                                    )
                                },
                                onDismissRecapture = { pendingRecapture = null },
                                cacheClearNonce = browserCacheClearNonce,
                                onPlayStreamInPlayer = { media ->
                                    launchInUnifiedPlayer(
                                        ActiveMediaSession(
                                            uri = media.url,
                                            title = media.title,
                                            format = media.format,
                                            headers = media.headers,
                                            originPageUrl = media.originPageUrl,
                                            telegramSourceUrl = media.telegramSourceUrl
                                        )
                                    )
                                },
                                onSaveStreamToPlayer = { media ->
                                    if (savedStreams.none { it.url == media.url }) {
                                        val updated = listOf(
                                            SavedStream(
                                                title = media.title,
                                                url = media.url,
                                                format = media.format,
                                                headers = media.headers,
                                                originPageUrl = media.originPageUrl,
                                                telegramSourceUrl = media.telegramSourceUrl
                                            )
                                        ) + savedStreams
                                        savedStreams = updated
                                        store.saveSavedStreams(updated)
                                    }
                                }
                            )
                            }
                        }
                    }
                }

                // Left Navigation Rail: stays expanded by default, or overlays smoothly on workspace gutter when Auto-Collapse is enabled
                if (showSidebar) {
                    val railBgMod = if (useOverlayExpandRail && !shouldCollapseRail) {
                        Modifier.background(
                            Brush.horizontalGradient(
                                listOf(
                                    palette.solidBg.copy(alpha = 0.96f),
                                    palette.bgMid.copy(alpha = 0.88f)
                                )
                            )
                        )
                    } else {
                        Modifier
                    }
                    NexusSidebar(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(if (useOverlayExpandRail) animatedSidebarWidth else expandedSidebarWidth)
                            .fillMaxHeight()
                            .zIndex(30f)
                            .then(railBgMod),
                        currentDestination = currentDestination,
                        palette = palette,
                        savedStreamsCount = savedStreams.size,
                        isCollapsed = shouldCollapseRail,
                        animateLogo = settings.sidebarAnimateLogo,
                        externalFocusRequester = sidebarFocusRequester,
                        onFocusWithinChanged = { hasFocus -> isSidebarFocused = hasFocus },
                        onSelect = { dest -> selectDestination(dest) },
                        onEnterWorkspace = { dest -> enterWorkspaceFromSidebar(dest) }
                    )
                }
            }

            // Main-screen Live Connection & Stream Status Indicator Badge + Leanback D-Pad remote legend row
            // Automatically hides during fullscreen playback or full-width browser mode so content stays unobstructed
            val showRemoteHints = isLeanbackMode &&
                settings.leanbackShowRemoteHints &&
                showSidebar &&
                currentDestination != NavDestination.BROWSER &&
                !(currentDestination == NavDestination.VIDEO && activeSession != null)
            // Show Live Connection & Stream Status Badge exclusively on Live TV (non-fullscreen) so other screens stay uncluttered
            val showLiveStatusBadge = showSidebar &&
                currentDestination == NavDestination.LIVE_TV &&
                !isLiveTvFullscreen
            if (showLiveStatusBadge || showRemoteHints) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 10.dp)
                        .zIndex(40f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showLiveStatusBadge) {
                        LiveConnectionStatusBadge(
                            palette = palette,
                            isLiveTvStreaming = isLiveTvStreaming,
                            activeStreamLabel = activeSession?.title,
                            activeDownloadsCount = activeDownloadTasks.size,
                            isSyncingLists = contentSyncState.isSyncing,
                            isVpnActive = settings.browserVpnEnabled ||
                                tv.shree.nexus.engine.BrowserVpnManager.activeRelayNode != null
                        )
                    }
                    if (showRemoteHints) {
                        val contextHints = when (currentDestination) {
                            NavDestination.LIVE_TV -> listOf("Back" to "Sidebar", "OK" to "Watch", "Hold OK" to "Favorite")
                            NavDestination.VIDEO -> listOf("Back" to "Sidebar", "OK" to "Play", "Hold OK" to "Rename / Info / Del")
                            NavDestination.YOUTUBE -> listOf("Back" to "Sidebar", "OK" to "Watch", "Hold OK" to "Channel Menu")
                            NavDestination.FILES -> listOf("Back" to "Up / Sidebar", "OK" to "Open", "Hold OK" to "Rename / Info / Del")
                            NavDestination.BROWSER -> listOf("D-Pad" to "Pointer", "OK" to "Click", "Hold OK" to "Link Menu", "Back" to "Toolbar")
                            else -> listOf("Back" to "Sidebar", "OK" to "Select")
                        }
                        LeanbackRemoteHintsBar(
                            palette = palette,
                            hints = contextHints
                        )
                    }
                }
            }

            // Subtle non-focusable LMKD low-RAM protection notice (appears briefly only when critical auto-trim runs)
            AnimatedVisibility(
                visible = memoryWarningBanner != null,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(240)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .zIndex(55f)
            ) {
                val notice = memoryWarningBanner.orEmpty()
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.solidBg.copy(alpha = 0.92f))
                        .border(1.dp, palette.accent.copy(alpha = 0.48f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.accent)
                    )
                    Text(
                        text = notice,
                        color = palette.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            if (showAppUpdatePrompt &&
                appUpdateState !is AppUpdateUiState.Idle &&
                appUpdateState !is AppUpdateUiState.Checking &&
                appUpdateState !is AppUpdateUiState.UpToDate
            ) {
                AppUpdateDialog(
                    updateState = appUpdateState,
                    palette = palette,
                    onDownloadAndInstall = { rel ->
                        AppUpdaterEngine.startDownloadAndInstall(context, rel)
                    },
                    onGrantInstallPermission = {
                        AppUpdaterEngine.openUnknownSourcesSettings(context)
                    },
                    onInstallDownloaded = { ready ->
                        AppUpdaterEngine.launchPackageInstaller(context, ready.apkFile)
                    },
                    onCancelDownload = {
                        AppUpdaterEngine.cancelActiveDownload()
                    },
                    onSkipVersion = { tag ->
                        AppUpdaterEngine.skipVersion(store, settings, tag) { updated ->
                            updateSettings(updated)
                        }
                    },
                    onDismiss = {
                        AppUpdaterEngine.dismissPromptModal()
                    }
                )
            }
        }
    }
    }
    }
}

// GPU-cached feel-good ambient wallpaper: flowing layered silk aurora waves, fine luminous contour ribbons,
// diagonal prism light veil, and an ultra-subtle airbrushed calligraphy "S" mist watermark (zero hard strokes!)
@Composable
private fun FeelGoodAuroraVectorBackground(
    palette: tv.shree.nexus.ui.components.NexusPalette,
    showAmbientMonogram: Boolean = true,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height

            // Flowing upper-sky silk ribbon sweeping gracefully from left to right
            val upperWaveRibbon = Path().apply {
                moveTo(0f, h * 0.24f)
                cubicTo(w * 0.26f, h * 0.06f, w * 0.56f, h * 0.34f, w, h * 0.14f)
            }
            val upperWaveFill = Path().apply {
                moveTo(0f, 0f)
                lineTo(w, 0f)
                lineTo(w, h * 0.28f)
                cubicTo(w * 0.68f, h * 0.42f, w * 0.34f, h * 0.14f, 0f, h * 0.32f)
                close()
            }

            // Serene rolling mid-horizon mountain/aurora silk wave
            val midWaveRibbon = Path().apply {
                moveTo(0f, h * 0.70f)
                cubicTo(w * 0.28f, h * 0.48f, w * 0.64f, h * 0.80f, w, h * 0.56f)
            }
            val midWaveFill = Path().apply {
                moveTo(0f, h * 0.70f)
                cubicTo(w * 0.28f, h * 0.48f, w * 0.64f, h * 0.80f, w, h * 0.56f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }

            // Deep foreground velvet wave horizon for rich multi-plane depth
            val lowerWaveRibbon = Path().apply {
                moveTo(0f, h * 0.84f)
                cubicTo(w * 0.35f, h * 0.94f, w * 0.66f, h * 0.66f, w, h * 0.78f)
            }
            val lowerWaveFill = Path().apply {
                moveTo(0f, h * 0.84f)
                cubicTo(w * 0.35f, h * 0.94f, w * 0.66f, h * 0.66f, w, h * 0.78f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }

            // Soft diagonal architectural prism light beam from top-right
            val prismBeam = Path().apply {
                moveTo(w * 0.52f, 0f)
                lineTo(w * 0.88f, 0f)
                lineTo(w * 0.56f, h)
                lineTo(w * 0.22f, h)
                close()
            }

            // Pre-compute feathered airbrush mist clouds along a graceful calligraphic "S" spine
            // Pure multi-layered radial mist puffs — zero sharp edges, zero hard pen lines
            data class AirbrushPuff(
                val center: Offset,
                val radius: Float,
                val brush: Brush
            )

            val airbrushPuffs: List<AirbrushPuff> = if (showAmbientMonogram && w > 0f && h > 0f) {
                val sHeight = minOf(h * 0.68f, w * 0.42f)
                val sWidth = sHeight * 0.66f
                val originX = w * 0.66f - sWidth * 0.5f
                val originY = h * 0.50f - sHeight * 0.5f

                // Evaluate a cubic Bezier in normalized [0..1] calligraphic S coordinates
                fun evalCubic(
                    t: Float,
                    p0x: Float, p0y: Float,
                    p1x: Float, p1y: Float,
                    p2x: Float, p2y: Float,
                    p3x: Float, p3y: Float
                ): Offset {
                    val u = 1f - t
                    val tt = t * t
                    val uu = u * u
                    val uuu = uu * u
                    val ttt = tt * t
                    val nx = uuu * p0x + 3f * uu * t * p1x + 3f * u * tt * p2x + ttt * p3x
                    val ny = uuu * p0y + 3f * uu * t * p1y + 3f * u * tt * p2y + ttt * p3y
                    return Offset(originX + nx * sWidth, originY + ny * sHeight)
                }

                // Flowing Spencerian-style calligraphic "S" built from 3 smooth C1-continuous cubic segments:
                // Seg 0: Delicate upper-right entry curl sweeping into upper crest
                // Seg 1: Expressive calligraphic S-belly sweeping down-right across the center
                // Seg 2: Generous lower bowl curving gracefully into a wispy lower-left tail
                val totalSamples = 54
                val puffs = ArrayList<AirbrushPuff>(totalSamples * 3)
                for (i in 0..totalSamples) {
                    val uGlobal = i.toFloat() / totalSamples.toFloat()
                    val center = when {
                        uGlobal < 0.34f -> {
                            val t = uGlobal / 0.34f
                            evalCubic(
                                t,
                                0.86f, 0.21f,
                                0.90f, 0.04f,
                                0.48f, -0.02f,
                                0.28f, 0.16f
                            )
                        }
                        uGlobal < 0.68f -> {
                            val t = (uGlobal - 0.34f) / 0.34f
                            evalCubic(
                                t,
                                0.28f, 0.16f,
                                0.08f, 0.34f,
                                0.88f, 0.54f,
                                0.76f, 0.78f
                            )
                        }
                        else -> {
                            val t = (uGlobal - 0.68f) / 0.32f
                            evalCubic(
                                t,
                                0.76f, 0.78f,
                                0.64f, 1.00f,
                                0.16f, 0.98f,
                                0.08f, 0.77f
                            )
                        }
                    }

                    // Calligraphic pressure envelope: wispy thin at entry/exit terminals, lush & airy across curves
                    val terminalFade = sin(uGlobal * PI).toFloat().coerceIn(0f, 1f)
                    val swell = 0.48f + 0.52f * terminalFade
                    val baseR = (sHeight * 0.052f * swell).coerceAtLeast(10f)

                    // Smoothly blend accent -> secondary along the S-flow
                    val mistTint = if (uGlobal < 0.5f) palette.accent else palette.secondary
                    val alphaBoost = if (palette.isMultiGradient) 1.0f else 0.78f

                    // Layer 1: Wide atmospheric airbrush mist halo (completely feathered into background)
                    val outerR = baseR * 2.45f
                    puffs.add(
                        AirbrushPuff(
                            center = center,
                            radius = outerR,
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.0f to mistTint.copy(alpha = 0.0085f * terminalFade * alphaBoost),
                                    0.45f to mistTint.copy(alpha = 0.0040f * terminalFade * alphaBoost),
                                    1.0f to Color.Transparent
                                ),
                                center = center,
                                radius = outerR
                            )
                        )
                    )

                    // Layer 2: Soft vaporous airbrush body shaping the calligraphic S silhouette
                    val midR = baseR * 1.32f
                    puffs.add(
                        AirbrushPuff(
                            center = center,
                            radius = midR,
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.0f to mistTint.copy(alpha = 0.0155f * terminalFade * alphaBoost),
                                    0.55f to mistTint.copy(alpha = 0.0065f * terminalFade * alphaBoost),
                                    1.0f to Color.Transparent
                                ),
                                center = center,
                                radius = midR
                            )
                        )
                    )

                    // Layer 3: Gossamer luminous mist core (no hard stroke, purely soft airbrush glow)
                    val innerR = baseR * 0.68f
                    puffs.add(
                        AirbrushPuff(
                            center = center,
                            radius = innerR,
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = 0.0110f * terminalFade * alphaBoost),
                                    0.60f to mistTint.copy(alpha = 0.0045f * terminalFade * alphaBoost),
                                    1.0f to Color.Transparent
                                ),
                                center = center,
                                radius = innerR
                            )
                        )
                    )
                }
                puffs
            } else {
                emptyList()
            }

            val upperFillBrush = Brush.linearGradient(
                colors = listOf(
                    palette.glow.copy(alpha = if (palette.isMultiGradient) 0.065f else 0.02f),
                    palette.tertiaryGlow.copy(alpha = if (palette.isMultiGradient) 0.045f else 0.01f),
                    Color.Transparent
                ),
                start = Offset(0f, 0f),
                end = Offset(w, h * 0.42f)
            )
            val midFillBrush = Brush.verticalGradient(
                colors = listOf(
                    palette.tertiaryGlow.copy(alpha = if (palette.isMultiGradient) 0.065f else 0.02f),
                    palette.glow.copy(alpha = if (palette.isMultiGradient) 0.03f else 0.01f),
                    Color.Transparent
                ),
                startY = h * 0.48f,
                endY = h
            )
            val lowerFillBrush = Brush.linearGradient(
                colors = listOf(
                    palette.secondary.copy(alpha = if (palette.isMultiGradient) 0.055f else 0.018f),
                    palette.accent.copy(alpha = if (palette.isMultiGradient) 0.025f else 0.008f),
                    Color.Transparent
                ),
                start = Offset(w * 0.1f, h * 0.72f),
                end = Offset(w * 0.9f, h)
            )
            val prismBrush = Brush.linearGradient(
                colors = listOf(
                    palette.accent.copy(alpha = if (palette.isMultiGradient) 0.035f else 0.01f),
                    Color.Transparent
                ),
                start = Offset(w * 0.70f, 0f),
                end = Offset(w * 0.38f, h * 0.85f)
            )
            val contourBrushA = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    palette.accent.copy(alpha = if (palette.isMultiGradient) 0.14f else 0.05f),
                    palette.secondary.copy(alpha = if (palette.isMultiGradient) 0.11f else 0.04f),
                    Color.Transparent
                )
            )
            val contourBrushB = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    palette.secondary.copy(alpha = if (palette.isMultiGradient) 0.12f else 0.04f),
                    palette.accent.copy(alpha = if (palette.isMultiGradient) 0.15f else 0.05f),
                    Color.Transparent
                )
            )
            val ribbonStroke = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round)
            val fineStroke = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round)

            onDrawBehind {
                // Soft architectural prism light veil
                drawPath(prismBeam, brush = prismBrush)
                // Layered feel-good aurora silk wave planes
                drawPath(upperWaveFill, brush = upperFillBrush)
                drawPath(midWaveFill, brush = midFillBrush)
                drawPath(lowerWaveFill, brush = lowerFillBrush)
                // Fine glowing vector contour threads along the wave ridges
                drawPath(upperWaveRibbon, brush = contourBrushA, style = fineStroke)
                drawPath(midWaveRibbon, brush = contourBrushB, style = ribbonStroke)
                drawPath(lowerWaveRibbon, brush = contourBrushA, style = fineStroke)
                // Ultra-subtle airbrushed calligraphy "S" ambient watermark (pure feathered mist, zero hard lines)
                for (puff in airbrushPuffs) {
                    drawCircle(brush = puff.brush, radius = puff.radius, center = puff.center)
                }
            }
        }
    )
}

private fun hasAllFilesStorageAccess(): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
}

private fun openAllFilesAccessSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val appIntent = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val launched = runCatching {
        context.startActivity(appIntent)
        true
    }.getOrDefault(false)
    if (!launched) {
        val fallbackIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallbackIntent) }
            .onFailure {
                Toast.makeText(
                    context,
                    "Open Android Settings → Apps → Special app access → All files access → ShreeNexus",
                    Toast.LENGTH_LONG
                ).show()
            }
    }
}

