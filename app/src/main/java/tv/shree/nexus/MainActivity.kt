package tv.shree.nexus

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Rational
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import androidx.media3.exoplayer.ExoPlayer
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.data.db.RecentMediaRepository
import tv.shree.nexus.engine.AppUpdateUiState
import tv.shree.nexus.engine.AppUpdaterEngine
import tv.shree.nexus.engine.BackgroundSyncEngine
import tv.shree.nexus.engine.CrashLogger
import tv.shree.nexus.engine.ExoPlayerPool
import tv.shree.nexus.engine.MemoryGuardEngine
import tv.shree.nexus.engine.PairingInfo
import tv.shree.nexus.engine.StorageHygieneEngine
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.engine.StreamThumbnailExtractor
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.engine.TvRemoteBridge
import tv.shree.nexus.engine.YourTubeHubEngine
import tv.shree.nexus.engine.YourTubePluginLoader
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserNavMode
import tv.shree.nexus.model.CrystalQualityMode
import tv.shree.nexus.model.NavDestination
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.PipCorner
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.model.YourTubeMode
import tv.shree.nexus.ui.components.AppUpdateDialog
import tv.shree.nexus.ui.components.CalligraphicSAmbientShimmer
import tv.shree.nexus.ui.components.LeanbackRemoteHintsBar
import tv.shree.nexus.ui.components.LiveConnectionStatusBadge
import tv.shree.nexus.ui.components.LocalCrystalQualityMode
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.LocalReturnToSidebar
import tv.shree.nexus.ui.components.LocalTvDpadDirector
import tv.shree.nexus.ui.components.LocalTvWorkspaceFocusGate
import tv.shree.nexus.ui.components.LocalUiIconStyle
import tv.shree.nexus.ui.components.LocalWorkspaceEntryNonce
import tv.shree.nexus.ui.components.NexusDefaultTextStyle
import tv.shree.nexus.ui.components.NexusDisplayFont
import tv.shree.nexus.ui.components.NexusMaterialTypography
import tv.shree.nexus.ui.components.NexusMonoFont
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusPhoneBottomNav
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.NexusSidebar
import tv.shree.nexus.ui.components.ProvideNexusDesignTokens
import tv.shree.nexus.ui.components.TvDpadDirector
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.TvWorkspaceFocusGate
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.WarmBrowserHost
import tv.shree.nexus.ui.components.resolveCrystalQuality
import tv.shree.nexus.ui.components.resolveLeanbackMode
import tv.shree.nexus.ui.components.toPalette
import tv.shree.nexus.ui.components.tvFocusMemory
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import tv.shree.nexus.ui.components.tvWorkspaceFocusLock
import tv.shree.nexus.ui.screens.BrowserScreen
import tv.shree.nexus.ui.screens.FileManagerScreen
import tv.shree.nexus.ui.screens.LiveTvScreen
import tv.shree.nexus.ui.screens.SettingsScreen
import tv.shree.nexus.ui.screens.VideoPlayerScreen
import tv.shree.nexus.ui.screens.VideoThumbCache
import tv.shree.nexus.ui.screens.YourTubeScreen

// Main entry Activity for ShreeNexus TV Suite
class MainActivity : ComponentActivity() {
    companion object {
        private const val ACTION_PIP_CONTROL = "tv.shree.nexus.ACTION_PIP_CONTROL"
        private const val EXTRA_PIP_CMD = "cmd"
        private const val CMD_PLAY_PAUSE = "play_pause"
        private const val CMD_REWIND = "rw"
        private const val CMD_FORWARD = "ff"
    }

    private val osPipModeFlow = MutableStateFlow(false)
    private val remotePairingFlow = MutableStateFlow<PairingInfo?>(null)
    private var activePipPlayer: ExoPlayer? = null
    private var pipWidth: Int = 16
    private var pipHeight: Int = 9
    private var pipIsPlaying: Boolean = false
    private var pipAutoEnterEnabled: Boolean = false
    private var lastPipSignature: String = ""
    private var activityDpadDirector: TvDpadDirector? = null
    private var activeScreenLabel: String = "LIVE_TV"

    // Runtime permission launcher for BLUETOOTH_CONNECT on Android 12+ (API 31+)
    private val bluetoothConnectPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            TvRemoteBridge.onBluetoothPermissionGranted(this)
        }
    }

    private val pipControlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_CONTROL) return
            val player = activePipPlayer ?: return
            when (intent.getStringExtra(EXTRA_PIP_CMD)) {
                CMD_PLAY_PAUSE -> runCatching {
                    if (player.isPlaying) player.pause() else player.play()
                    pipIsPlaying = !pipIsPlaying
                }
                CMD_REWIND -> runCatching {
                    val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                    player.seekTo(target)
                }
                CMD_FORWARD -> runCatching {
                    val dur = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                    val target = (player.currentPosition + 10_000L).coerceAtMost(dur)
                    player.seekTo(target)
                }
            }
            refreshOsPipParams()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Install offline uncaught exception logger before Compose starts so boot-time crashes are captured too
        CrashLogger.install(applicationContext)

        // Register PiP remote media action receiver safely across Android 8–15
        runCatching {
            ContextCompat.registerReceiver(
                this,
                pipControlReceiver,
                IntentFilter(ACTION_PIP_CONTROL),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        // Enable edge-to-edge layout first and hide system bars once decorView is attached so initial SurfaceSyncGroup never races
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContent {
            val isInOsPipMode by osPipModeFlow.collectAsStateWithLifecycle()
            val remotePairingInfo by remotePairingFlow.collectAsStateWithLifecycle()
            val supportsPip = remember { supportsSystemPip() }
            ShreeNexusApp(
                isInOsPipMode = isInOsPipMode,
                supportsSystemPip = supportsPip,
                remotePairingInfo = remotePairingInfo,
                onEnterOsPip = { enterShreePipMode() },
                onUpdatePipTelemetry = { player, w, h, playing, autoEnter ->
                    activePipPlayer = player
                    pipWidth = w.coerceAtLeast(16)
                    pipHeight = h.coerceAtLeast(9)
                    pipIsPlaying = playing
                    pipAutoEnterEnabled = autoEnter && player != null
                    refreshOsPipParams()
                },
                onBindDpadTelemetry = { director, screenLabel ->
                    activityDpadDirector = director
                    activeScreenLabel = screenLabel
                }
            )
        }

        // Apply transient immersive system bar hiding cleanly after setContent posts the initial window tree
        window.decorView.post { applyImmersiveSystemBars() }

        // Attach external Android TV Remote Simulator bridge with dynamic Wi-Fi port & BT UUID pairing
        TvRemoteBridge.attach(this) { pairingInfo ->
            remotePairingFlow.value = pairingInfo
        }
        requestBluetoothConnectIfNeeded()
    }

    // Request BLUETOOTH_CONNECT at runtime on Android 12+ only when device Bluetooth is enabled
    private fun requestBluetoothConnectIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val btManager = runCatching {
            getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        }.getOrNull() ?: return
        val btEnabled = runCatching { btManager.adapter?.isEnabled == true }.getOrDefault(false)
        if (!btEnabled) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            runCatching {
                bluetoothConnectPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
    }

    // Hide status and navigation bars smoothly without triggering a duplicate pre-draw relayout sync on cold launch
    private fun applyImmersiveSystemBars() {
        runCatching {
            val insetsController = WindowInsetsControllerCompat(window, window.decorView)
            insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onDestroy() {
        TvRemoteBridge.detach(this)
        runCatching { unregisterReceiver(pipControlReceiver) }
        super.onDestroy()
    }

    // Re-hide system bars whenever the window regains focus (e.g., after system dialogs)
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !osPipModeFlow.value) {
            window.decorView.post { applyImmersiveSystemBars() }
        }
    }

    // Defensive TV safety net: prevent Compose FocusOwnerImpl.focusSearch from crashing if an
    // underlying Lazy container recycles an ActiveParent child node mid-DPad dispatch.
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        return try {
            super.dispatchKeyEvent(event)
        } catch (e: IllegalStateException) {
            if (e.message?.contains("ActiveParent must have a focusedChild") == true) {
                CrashLogger.recordEvent(
                    tag = "FOCUS_GUARD",
                    detail = "key=${event.keyCode} action=${event.action} screen=$activeScreenLabel ${activityDpadDirector?.debugFocusState() ?: "director=none"}"
                )
                runCatching { window?.decorView?.clearFocus() }
                true
            } else {
                throw e
            }
        }
    }

    // Handle API 26–30 Home-key auto-PiP when user opted in (API 31+ uses setAutoEnterEnabled natively)
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
            pipAutoEnterEnabled &&
            activePipPlayer != null &&
            !isInPictureInPictureMode
        ) {
            enterShreePipMode()
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        osPipModeFlow.value = isInPictureInPictureMode
        if (!isInPictureInPictureMode) {
            WindowInsetsControllerCompat(window, window.decorView)
                .hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun supportsSystemPip(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun safePipRational(w: Int, h: Int): Rational {
        if (w <= 0 || h <= 0) return Rational(16, 9)
        val ratio = w.toFloat() / h.toFloat()
        return when {
            ratio > 2.35f -> Rational(235, 100)
            ratio < 0.45f -> Rational(45, 100)
            else -> Rational(w, h)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(): PictureInPictureParams {
        val flag = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        fun makeAction(reqCode: Int, cmd: String, iconRes: Int, title: String): RemoteAction {
            val intent = Intent(ACTION_PIP_CONTROL)
                .setPackage(packageName)
                .putExtra(EXTRA_PIP_CMD, cmd)
            val pi = PendingIntent.getBroadcast(this, reqCode, intent, flag)
            return RemoteAction(Icon.createWithResource(this, iconRes), title, title, pi)
        }
        val playIcon = if (pipIsPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playLabel = if (pipIsPlaying) "Pause" else "Play"
        val actions = if (activePipPlayer != null) {
            listOf(
                makeAction(101, CMD_REWIND, android.R.drawable.ic_media_rew, "Rewind"),
                makeAction(102, CMD_PLAY_PAUSE, playIcon, playLabel),
                makeAction(103, CMD_FORWARD, android.R.drawable.ic_media_ff, "Forward")
            )
        } else {
            emptyList()
        }
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(safePipRational(pipWidth, pipHeight))
            .setActions(actions)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(pipAutoEnterEnabled && activePipPlayer != null)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun refreshOsPipParams() {
        if (!supportsSystemPip()) return
        val hasPlayer = activePipPlayer != null
        val sig = "$hasPlayer|$pipWidth|$pipHeight|$pipIsPlaying|$pipAutoEnterEnabled"
        if (sig == lastPipSignature) return
        if (lastPipSignature.isEmpty() && !hasPlayer) {
            lastPipSignature = sig
            return
        }
        lastPipSignature = sig
        runCatching { setPictureInPictureParams(buildPipParams()) }
    }

    private fun enterShreePipMode() {
        if (!supportsSystemPip()) {
            Toast.makeText(
                this,
                "System PiP unsupported on this device — use In-App Mini Pop-Up in Settings",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { enterPictureInPictureMode(buildPipParams()) }
                .onFailure {
                    Toast.makeText(this, "Unable to enter System PiP right now", Toast.LENGTH_SHORT).show()
                }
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
fun ShreeNexusApp(
    isInOsPipMode: Boolean = false,
    supportsSystemPip: Boolean = false,
    remotePairingInfo: PairingInfo? = null,
    onEnterOsPip: () -> Unit = {},
    onUpdatePipTelemetry: (ExoPlayer?, Int, Int, Boolean, Boolean) -> Unit = { _, _, _, _, _ -> },
    onBindDpadTelemetry: (TvDpadDirector, String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val store = remember { NexusStore(context) }
    val recentMediaRepo = remember { RecentMediaRepository.create(context) }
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
    val appScope = rememberCoroutineScope()
    var pendingRecapture by remember { mutableStateOf<PendingRecaptureRequest?>(null) }
    var activeSession by remember { mutableStateOf<ActiveMediaSession?>(null) }
    var isVideoMiniPopupDocked by remember { mutableStateOf(false) }
    var isLiveTvFullscreen by remember { mutableStateOf(false) }
    var isVideoFullscreen by remember { mutableStateOf(false) }
    var isBrowserFullWidth by remember { mutableStateOf(false) }
    var browserCacheClearNonce by remember { mutableIntStateOf(0) }
    // Live PiP telemetry fed by whichever ExoPlayer is currently active (Media3 Video or Fullscreen Live TV)
    var vodPipPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var vodPipWidth by remember { mutableIntStateOf(16) }
    var vodPipHeight by remember { mutableIntStateOf(9) }
    var vodPipPlaying by remember { mutableStateOf(false) }
    var livePipPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var livePipWidth by remember { mutableIntStateOf(16) }
    var livePipHeight by remember { mutableIntStateOf(9) }
    var livePipPlaying by remember { mutableStateOf(false) }
    val latestSettings by rememberUpdatedState(settings)
    val latestDestination by rememberUpdatedState(currentDestination)
    val latestHasMountedBrowser by rememberUpdatedState(hasMountedBrowser)
    val latestActiveSession by rememberUpdatedState(activeSession)
    val latestSavedStreams by rememberUpdatedState(savedStreams)
    val lifecycleOwner = LocalLifecycleOwner.current
    val appUpdateState by AppUpdaterEngine.state.collectAsStateWithLifecycle()
    val showAppUpdatePrompt by AppUpdaterEngine.showPromptModal.collectAsStateWithLifecycle()
    // Collect active download tasks, Live TV playback activity, and background sync status reactively
    val activeDownloadTasks by downloadManager.activeTasks.collectAsStateWithLifecycle()
    val latestActiveDownloads by rememberUpdatedState(activeDownloadTasks)
    val isLiveTvStreaming by ExoPlayerPool.liveStreamActive.collectAsStateWithLifecycle()
    val contentSyncState by BackgroundSyncEngine.syncState.collectAsStateWithLifecycle()

    // Sync background-saved Continue Watching progress into Compose UI once playback closes without 5s root recompositions
    LaunchedEffect(activeSession == null) {
        if (activeSession == null) {
            val persisted = store.loadWatchHistory()
            if (persisted != watchHistory) {
                watchHistory = persisted
            }
        }
    }

    LaunchedEffect(
        activeSession,
        isVideoMiniPopupDocked,
        currentDestination,
        isLiveTvFullscreen,
        settings.pipAutoEnterOnHome,
        settings.liveTvPipOnHome,
        vodPipPlayer, vodPipWidth, vodPipHeight, vodPipPlaying,
        livePipPlayer, livePipWidth, livePipHeight, livePipPlaying
    ) {
        when {
            activeSession != null -> {
                onUpdatePipTelemetry(
                    vodPipPlayer,
                    vodPipWidth,
                    vodPipHeight,
                    vodPipPlaying,
                    settings.pipAutoEnterOnHome && !isVideoMiniPopupDocked
                )
            }
            currentDestination == NavDestination.LIVE_TV && isLiveTvFullscreen -> {
                onUpdatePipTelemetry(
                    livePipPlayer,
                    livePipWidth,
                    livePipHeight,
                    livePipPlaying,
                    settings.liveTvPipOnHome
                )
            }
            else -> onUpdatePipTelemetry(null, 16, 9, false, false)
        }
    }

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
    val activeVpnNode by tv.shree.nexus.engine.BrowserVpnManager.activeNodeFlow.collectAsStateWithLifecycle()
    val isSystemVpnActive by tv.shree.nexus.engine.BrowserVpnManager.isSystemVpnFlow.collectAsStateWithLifecycle()
    var hasSyncedInitialVpn by remember { mutableStateOf(false) }

    // Single-source-of-truth app-wide ShreeVPN tunnel synchronizer across Browser, Live TV & Video Player
    LaunchedEffect(
        settings.browserVpnEnabled,
        settings.browserVpnModeId,
        settings.browserVpnCountryCode,
        settings.browserVpnProxyHost,
        settings.browserVpnProxyPort
    ) {
        if (!settings.browserVpnEnabled && !hasSyncedInitialVpn) {
            hasSyncedInitialVpn = true
            tv.shree.nexus.engine.BrowserVpnManager.refreshSystemVpnState(context)
            return@LaunchedEffect
        }
        hasSyncedInitialVpn = true
        tv.shree.nexus.engine.BrowserVpnManager.syncTunnelFromSettings(context, settings)
    }

    // Release idle hidden WebView renderer when OS or LMKD watchdog reports memory pressure while another tab is active,
    // except while an active Telegram proxy stream or download depends on that live WebView session.
    LaunchedEffect(memoryTrimEpoch) {
        val activeStreamProtected = (latestActiveSession?.uri?.let { uri ->
            TelegramStreamProxy.isLocalTelegramProxyUrl(uri) &&
                (latestDestination == NavDestination.VIDEO || !TelegramStreamProxy.isDeadLocalProxyUrl(uri))
        } == true) || latestActiveDownloads.keys.any { uri ->
            TelegramStreamProxy.isLocalTelegramProxyUrl(uri) && !TelegramStreamProxy.isDeadLocalProxyUrl(uri)
        }
        if (memoryTrimEpoch > 0 && hasMountedBrowser && currentDestination != NavDestination.BROWSER && !activeStreamProtected) {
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
                    tv.shree.nexus.engine.BrowserVpnManager.refreshSystemVpnState(context)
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
                    val activeStreamProtected = (latestActiveSession?.uri?.let { uri ->
                        TelegramStreamProxy.isLocalTelegramProxyUrl(uri) &&
                            (latestDestination == NavDestination.VIDEO || !TelegramStreamProxy.isDeadLocalProxyUrl(uri))
                    } == true) || latestActiveDownloads.keys.any { uri ->
                        TelegramStreamProxy.isLocalTelegramProxyUrl(uri) && !TelegramStreamProxy.isDeadLocalProxyUrl(uri)
                    }
                    if (latestDestination != NavDestination.BROWSER && latestHasMountedBrowser && !activeStreamProtected) {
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

    // Wait until the very first Compose frame completes SurfaceSyncGroup commit, then run heavy WebView/IO initialization strictly on Dispatchers.IO
    LaunchedEffect(Unit) {
        withFrameNanos { }
        delay(250L)
        launch(Dispatchers.IO) {
            CrashLogger.captureSystemExitReasons(context)
            tv.shree.nexus.engine.ShreeSurfCoreEngine.warmUp(context)
            if (latestSettings.browserAutoCleanCache) {
                // Protect both active downloads and current playback streams from cache eviction
                val playingUrls = listOfNotNull(activeSession?.uri, activeSession?.sourceStreamUrl)
                val activeUrls = downloadManager.activeTasks.value.keys + playingUrls
                val protectedTg = TelegramStreamProxy.getProtectedCacheFilePaths(activeUrls)
                StorageHygieneEngine.runSafeAutoHygiene(
                    context = context,
                    store = store,
                    clearWebViewDiskCache = !StorageHygieneEngine.isWebViewProcessActive(),
                    activeDownloadUrls = activeUrls,
                    activeTelegramFiles = protectedTg
                )
            } else {
                StorageHygieneEngine.sanitizeStaleWebViewSeeds(context)
                store.prunePreferencesBounds()
            }

            // Schedule native periodic JobScheduler sync, migrate legacy watch history to Room, and run startup checks
            BackgroundSyncEngine.scheduleOrCancelJob(context, latestSettings)
            recentMediaRepo.migrateLegacyIfNeeded(store)
            BackgroundSyncEngine.syncAllContent(context, store, force = false)
            delay(1_950L)
            AppUpdaterEngine.checkForUpdates(context, store, manual = false)
        }
    }

    // Release download coroutines, pooled ExoPlayer instances, VPN proxy routing, and idle temp files cleanly on app exit
    DisposableEffect(Unit) {
        onDispose {
            val activeUrls = downloadManager.activeTasks.value.keys
            runCatching { tv.shree.nexus.engine.BrowserVpnManager.disconnectTunnel() }
            ExoPlayerPool.evictAll()
            VideoThumbCache.clear()
            YourTubeHubEngine.clearThumbCache()
            YourTubePluginLoader.unload()
            downloadManager.shutdown()
            TelegramStreamProxy.cleanupIdleCache(context, emptySet())
            if (latestSettings.browserAutoCleanCache) {
                val appCtx = context.applicationContext
                // Never delete raw Chromium cache files if WebView ran in this process (prevents native SIGSEGV on exit)
                val safeToPruneWebViewDisk = !StorageHygieneEngine.isWebViewProcessActive()
                ShreeNexusApplication.appScope.launch {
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

    // Resolve palette dynamically from Theme Preset, Surface Style, Vibrance Mode, and OLED Pure Black Mode
    val palette = remember(
        settings.themePresetId,
        settings.themeSurfaceStyleId,
        settings.themeVibranceModeId,
        settings.oledBlackMode
    ) {
        settings.theme.toPalette(
            surfaceStyle = settings.surfaceStyle,
            vibranceMode = settings.vibranceMode,
            oledBlackMode = settings.oledBlackMode
        )
    }
    val ambientGlow = remember { tv.shree.nexus.ui.components.AmbientGlowController(settings.dynamicAmbientTint) }
    ambientGlow.enabled = settings.dynamicAmbientTint
    LaunchedEffect(settings.dynamicAmbientTint, currentDestination) {
        if (!settings.dynamicAmbientTint) ambientGlow.clear()
        else if (currentDestination == NavDestination.SETTINGS || currentDestination == NavDestination.BROWSER) {
            ambientGlow.clear()
        }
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
    val workspaceFocusGate = remember { TvWorkspaceFocusGate() }
    val inputModeManager = LocalInputModeManager.current

    fun returnFocusToSidebar() {
        workspaceFocusGate.allowSidebarExitOnce = true
        runCatching { sidebarFocusRequester.requestFocus() }
        workspaceFocusGate.allowSidebarExitOnce = false
    }

    var videoReturnDestination by remember { mutableStateOf(NavDestination.VIDEO) }

    // Cleanly close active video session, detach surface, and navigate back to caller screen if requested
    fun closeActiveVideoSession(returnToOrigin: Boolean = false) {
        val targetReturn = videoReturnDestination
        isVideoFullscreen = false
        isVideoMiniPopupDocked = false
        activeSession = null
        videoReturnDestination = NavDestination.VIDEO
        TelegramStreamProxy.stopBackgroundBrowserDownloads(
            activeOfflineDownloadUrls = downloadManager.activeTasks.value.keys,
            cancelBubbleDownloads = true
        )
        // If returning to origin and origin is not the video library, return cleanly to that destination
        if (returnToOrigin && targetReturn != NavDestination.VIDEO) {
            if (targetReturn != NavDestination.LIVE_TV) isLiveTvFullscreen = false
            if (targetReturn != NavDestination.BROWSER) isBrowserFullWidth = false
            if (targetReturn == NavDestination.BROWSER) hasMountedBrowser = true
            currentDestination = targetReturn
        }
    }

    // Automatically close docked mini pop-up cleanly if the user disables optional Mini Pop-Up in Settings
    LaunchedEffect(settings.videoMiniPopupEnabled, isVideoMiniPopupDocked) {
        if (!settings.videoMiniPopupEnabled && isVideoMiniPopupDocked) {
            closeActiveVideoSession(returnToOrigin = false)
        }
    }

    // Switch destination cleanly — docks active video into Mini Pop-Up ONLY when optional Mini Pop-Up is enabled
    fun selectDestination(dest: NavDestination) {
        if (dest != NavDestination.LIVE_TV) isLiveTvFullscreen = false
        if (dest != NavDestination.BROWSER) isBrowserFullWidth = false
        if (activeSession != null) {
            if (dest == NavDestination.VIDEO) {
                isVideoMiniPopupDocked = false
            } else if (settings.videoMiniPopupEnabled) {
                isVideoFullscreen = false
                isVideoMiniPopupDocked = true
            } else {
                closeActiveVideoSession(returnToOrigin = false)
            }
        }
        if (dest == NavDestination.BROWSER) {
            hasMountedBrowser = true
        } else if (hasMountedBrowser &&
            MemoryGuardEngine.detectDeviceRamTier(context) == tv.shree.nexus.engine.DeviceRamTier.ULTRA_LEAN_1GB
        ) {
            val activeStreamProtected = (latestActiveSession?.uri?.let { uri ->
                TelegramStreamProxy.isLocalTelegramProxyUrl(uri) &&
                    !TelegramStreamProxy.isDeadLocalProxyUrl(uri)
            } == true) || latestActiveDownloads.keys.any { uri ->
                TelegramStreamProxy.isLocalTelegramProxyUrl(uri) &&
                    !TelegramStreamProxy.isDeadLocalProxyUrl(uri)
            }
            if (!activeStreamProtected) {
                hasMountedBrowser = false
            }
        }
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
            returnFocusToSidebar()
        }
    }

    // TV remote Back key for Video Player: exit fullscreen first, then exit active video playback session cleanly
    BackHandler(enabled = currentDestination == NavDestination.VIDEO && activeSession != null && !isVideoMiniPopupDocked && !isInOsPipMode) {
        if (isVideoFullscreen) {
            isVideoFullscreen = false
        } else {
            closeActiveVideoSession(returnToOrigin = true)
        }
    }

    // Track explicit app exit confirmation and Remote Pairing info modal states
    var showExitConfirmDialog by remember { mutableStateOf(false) }
    var showRemotePairingDialog by remember { mutableStateOf(false) }

    // Update settings in memory and persist immediately to SharedPreferences
    fun updateSettings(newSettings: NexusSettingsState) {
        settings = newSettings
        store.saveSettings(newSettings)
        if (newSettings.yourTubeMode == YourTubeMode.SMARTTUBE_HYBRID) {
            YourTubePluginLoader.unload()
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
        isVideoMiniPopupDocked = false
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

    // Hide left navigation rail in fullscreen cinema/Live TV playback, OS PiP mode, OR full-width browsing
    val showSidebar = !isInOsPipMode && !(
        (currentDestination == NavDestination.LIVE_TV && isLiveTvFullscreen && settings.autoHideSidebarInFullscreen) ||
            (currentDestination == NavDestination.VIDEO && activeSession != null && !isVideoMiniPopupDocked && isVideoFullscreen && settings.autoHideSidebarInFullscreen) ||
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
        !(currentDestination == NavDestination.VIDEO && activeSession != null && !isVideoMiniPopupDocked)

    val dpadDirector = remember { TvDpadDirector() }
    val detectedRamTier = remember(context) { MemoryGuardEngine.detectDeviceRamTier(context) }
    val resolvedCrystalQuality = remember(settings.crystalQualityMode, detectedRamTier) {
        resolveCrystalQuality(settings.crystalQualityMode, detectedRamTier)
    }
    LaunchedEffect(dpadDirector, currentDestination) {
        onBindDpadTelemetry(dpadDirector, currentDestination.name)
    }

    tv.shree.nexus.ui.components.ProvideNexusResponsiveScale(userScaleFactor = settings.effectiveDisplayScale) {
    ProvideNexusDesignTokens(isLeanbackMode = isLeanbackMode) {
    MaterialTheme(typography = NexusMaterialTypography) {
    CompositionLocalProvider(
        LocalTextStyle provides NexusDefaultTextStyle,
        LocalUiIconStyle provides settings.uiIconStyle,
        LocalCrystalQualityMode provides resolvedCrystalQuality,
        tv.shree.nexus.ui.components.LocalAmbientGlow provides ambientGlow,
        LocalTvDpadDirector provides dpadDirector,
        LocalTvWorkspaceFocusGate provides workspaceFocusGate,
        LocalWorkspaceEntryNonce provides workspaceEntryNonce,
        LocalReturnToSidebar provides {
            if (showSidebar) {
                returnFocusToSidebar()
            }
        }
    ) {
    val tokens = LocalNexusTokens.current
    val metrics = LocalNexusMetrics.current
    val usePhoneBottomNav = showSidebar && metrics.isCompact && !isLeanbackMode
    val showLeftRail = showSidebar && !usePhoneBottomNav
    val phoneBottomNavReserve = if (usePhoneBottomNav) metrics.pctH(0.115f, 48.dp, 62.dp) else 0.dp

    // Root step-by-step Back chain: always return to Left Side Panel first across every tab, then prompt before closing
    val isAtRootLevel = !showExitConfirmDialog &&
        !isLiveTvFullscreen &&
        !(currentDestination == NavDestination.VIDEO && activeSession != null && !isVideoMiniPopupDocked && !isInOsPipMode) &&
        !isBrowserFullWidth
    BackHandler(enabled = isAtRootLevel) {
        if (showLeftRail && !isSidebarFocused) {
            returnFocusToSidebar()
        } else {
            showExitConfirmDialog = true
        }
    }
    // Wire Compose keyboard InputMode and initial sidebar focus recovery into TvRemoteBridge
    DisposableEffect(showLeftRail, inputModeManager) {
        TvRemoteBridge.registerComposeHooks(
            onRequestKeyboardMode = {
                runCatching { inputModeManager.requestInputMode(InputMode.Keyboard) }
            },
            onEnsureComposeFocus = {
                if (showLeftRail && !isSidebarFocused && !dpadDirector.hasOpenModal() && !dpadDirector.hasActiveWorkspaceFocus()) {
                    returnFocusToSidebar()
                }
            }
        )
        onDispose {
            TvRemoteBridge.unregisterComposeHooks()
        }
    }

    val workspaceStateHolder = rememberSaveableStateHolder()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.rootGradient)
            // Bubble-up Android TV remote handler: Menu/Guide or truly unfocused D-Pad keys snap cleanly to the rail
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.Menu, Key.Guide -> {
                        if (showLeftRail) {
                            returnFocusToSidebar()
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter -> {
                        if (showLeftRail && !isSidebarFocused && !dpadDirector.hasOpenModal() && !dpadDirector.hasActiveWorkspaceFocus()) {
                            runCatching { inputModeManager.requestInputMode(InputMode.Keyboard) }
                            returnFocusToSidebar()
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
    ) {
        // Feel-good architectural silk aurora wave + ultra-subtle airbrushed calligraphy "S" ambient watermark (GPU-cached)
        FeelGoodAuroraVectorBackground(
            palette = palette,
            showAmbientMonogram = showAmbientMonogram,
            modifier = Modifier.fillMaxSize()
        )

        val overscanMod = if (settings.leanbackOverscanSafeArea && showLeftRail) {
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
                !showLeftRail -> 0.dp
                useOverlayExpandRail -> collapsedRailWidth
                else -> expandedSidebarWidth
            }
            Box(modifier = Modifier.fillMaxSize()) {
                // Pure Single-Active-Screen Workspace with constant bounds & locked directional exits (Back-only Sidebar return)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = workspaceStartPad, bottom = phoneBottomNavReserve)
                        .tvWorkspaceFocusLock(enabled = showLeftRail, focusGate = workspaceFocusGate)
                ) {
                    if (currentDestination != NavDestination.BROWSER && currentDestination != NavDestination.VIDEO) {
                        // Balanced GPU crossfade + gentle directional glide between top-level TV workspaces
                        AnimatedContent(
                            targetState = currentDestination,
                            transitionSpec = {
                                (fadeIn(animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing)) +
                                    slideInHorizontally(
                                        animationSpec = tween(durationMillis = 270, easing = FastOutSlowInEasing),
                                        initialOffsetX = { fullWidth -> (fullWidth / 36).coerceAtLeast(18) }
                                    )) togetherWith (
                                    fadeOut(animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing)) +
                                        slideOutHorizontally(
                                            animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
                                            targetOffsetX = { fullWidth -> -(fullWidth / 52).coerceAtLeast(10) }
                                        )
                                    )
                            },
                            label = "workspaceScreenTransition",
                            modifier = Modifier
                                .fillMaxSize()
                                .tvFocusMemory()
                        ) { screenDest ->
                            val isActiveScreen = screenDest == currentDestination
                            workspaceStateHolder.SaveableStateProvider(key = screenDest.name) {
                                when (screenDest) {
                                    NavDestination.LIVE_TV -> {
                            LiveTvScreen(
                                isScreenActive = isActiveScreen,
                                isFullscreen = isLiveTvFullscreen,
                                isOsPipMode = isInOsPipMode && activeSession == null,
                                supportsSystemPip = supportsSystemPip,
                                settings = settings,
                                palette = palette,
                                store = store,
                                recentMediaRepo = recentMediaRepo,
                                onToggleAiEnhance = {
                                    updateSettings(settings.copy(aiEnhanceEnabled = !settings.aiEnhanceEnabled))
                                },
                                onUpdateSettings = { updated -> updateSettings(updated) },
                                onToggleFullscreen = { full ->
                                    isLiveTvFullscreen = full
                                },
                                onEnterOsPip = onEnterOsPip,
                                onLivePipTelemetry = { player, w, h, playing ->
                                    livePipPlayer = player
                                    livePipWidth = w
                                    livePipHeight = h
                                    livePipPlaying = playing
                                }
                            )
                        }

                        NavDestination.VIDEO -> Unit

                        NavDestination.YOUTUBE -> {
                            YourTubeScreen(
                                isScreenActive = isActiveScreen,
                                settings = settings,
                                palette = palette,
                                store = store,
                                recentMediaRepo = recentMediaRepo,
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
                                    // Launch local file in unified player and preserve return navigation to Files tab
                                    launchInUnifiedPlayer(
                                        ActiveMediaSession(
                                            uri = uri,
                                            title = title,
                                            format = "LOCAL"
                                        ),
                                        returnDestination = NavDestination.FILES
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
                                onToggleCursor = {
                                    // Switch cleanly between Auto (Cursor on Webpages) and pure D-Pad Only mode
                                    val nextMode = if (settings.browserNavMode == BrowserNavMode.AUTO_CURSOR) {
                                        BrowserNavMode.DPAD_ONLY
                                    } else {
                                        BrowserNavMode.AUTO_CURSOR
                                    }
                                    updateSettings(
                                        settings.copy(
                                            browserNavModeId = nextMode.id,
                                            virtualCursorEnabled = nextMode == BrowserNavMode.AUTO_CURSOR
                                        )
                                    )
                                },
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
                                        ),
                                        returnDestination = NavDestination.BROWSER
                                    )
                                },
                                onDismissRecapture = { pendingRecapture = null },
                                cacheClearNonce = browserCacheClearNonce,
                                savedStreams = savedStreams,
                                onPlaySavedStream = { stream ->
                                    val resumeMs = watchHistory.find { it.uri == stream.url }?.positionMs ?: 0L
                                    launchInUnifiedPlayer(
                                        ActiveMediaSession(
                                            uri = stream.url,
                                            title = stream.title,
                                            format = stream.format,
                                            headers = stream.headers,
                                            resumePositionMs = resumeMs,
                                            sourceStreamUrl = stream.url,
                                            originPageUrl = stream.originPageUrl,
                                            telegramSourceUrl = stream.telegramSourceUrl
                                        ),
                                        returnDestination = NavDestination.BROWSER
                                    )
                                },
                                onDeleteSavedStream = { streamId ->
                                    savedStreams.find { it.id == streamId }?.let {
                                        StreamThumbnailExtractor.deleteThumbnail(it.thumbnailPath)
                                    }
                                    val updated = savedStreams.filterNot { it.id == streamId }
                                    savedStreams = updated
                                    store.saveSavedStreams(updated)
                                },
                                onUpdateSavedStreamThumbnail = { streamId, thumbPath ->
                                    val updated = savedStreams.map { item ->
                                        if (item.id == streamId && item.thumbnailPath != thumbPath) {
                                            item.copy(thumbnailPath = thumbPath)
                                        } else {
                                            item
                                        }
                                    }
                                    if (updated != savedStreams) {
                                        savedStreams = updated
                                        store.saveSavedStreams(updated)
                                    }
                                },
                                onPlayStreamInPlayer = { media ->
                                    launchInUnifiedPlayer(
                                        ActiveMediaSession(
                                            uri = media.url,
                                            title = media.title,
                                            format = media.format,
                                            headers = media.headers,
                                            originPageUrl = media.originPageUrl,
                                            telegramSourceUrl = media.telegramSourceUrl
                                        ),
                                        returnDestination = NavDestination.BROWSER
                                    )
                                },
                                onSaveStreamToPlayer = { media ->
                                    if (savedStreams.none { it.url == media.url }) {
                                        val newStream = SavedStream(
                                            title = media.title,
                                            url = media.url,
                                            format = media.format,
                                            headers = media.headers,
                                            originPageUrl = media.originPageUrl,
                                            telegramSourceUrl = media.telegramSourceUrl
                                        )
                                        val updated = listOf(newStream) + savedStreams
                                        savedStreams = updated
                                        store.saveSavedStreams(updated)
                                        // Capture preview thumbnail frame in background for Start Page & Video Hub cards
                                        appScope.launch {
                                            val thumbPath = StreamThumbnailExtractor.captureAndSaveThumbnail(context, newStream)
                                            if (!thumbPath.isNullOrBlank()) {
                                                val patched = latestSavedStreams.map { item ->
                                                    if (item.id == newStream.id) item.copy(thumbnailPath = thumbPath) else item
                                                }
                                                savedStreams = patched
                                                store.saveSavedStreams(patched)
                                            }
                                        }
                                    }
                                }
                            )
                            }
                        }
                    }
                }

                // Left Navigation Rail on TV/Tablets/Wide screens, or sleek Phone Bottom Bar on Compact Phones
                if (showLeftRail) {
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
                        focusGate = workspaceFocusGate,
                        onFocusWithinChanged = { hasFocus -> isSidebarFocused = hasFocus },
                        onSelect = { dest -> selectDestination(dest) },
                        onEnterWorkspace = { dest -> enterWorkspaceFromSidebar(dest) }
                    )
                } else if (usePhoneBottomNav) {
                    NexusPhoneBottomNav(
                        currentDestination = currentDestination,
                        palette = palette,
                        savedStreamsCount = savedStreams.size,
                        onSelect = { dest -> selectDestination(dest) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .zIndex(32f)
                    )
                }

                // Single persistent Media3 VideoPlayer host supporting Full Workspace, OS Android PiP, and optional Mini Pop-Up Corner Player
                val shouldMountVideoHost = currentDestination == NavDestination.VIDEO ||
                    (activeSession != null && isVideoMiniPopupDocked) ||
                    (isInOsPipMode && activeSession != null)
                if (shouldMountVideoHost) {
                    val isVideoOsPip = isInOsPipMode && activeSession != null
                    val isMiniPopupActive = activeSession != null && isVideoMiniPopupDocked && !isVideoOsPip
                    val cornerAlign = when (settings.pipCorner) {
                        PipCorner.TOP_START -> Alignment.TopStart
                        PipCorner.TOP_END -> Alignment.TopEnd
                        PipCorner.BOTTOM_START -> Alignment.BottomStart
                        PipCorner.BOTTOM_END -> Alignment.BottomEnd
                    }
                    val miniWidth = metrics.pctW(0.28f, 210.dp, 336.dp)
                    val startInset = when {
                        isVideoOsPip -> 0.dp
                        isMiniPopupActive -> {
                            if (showLeftRail && (settings.pipCorner == PipCorner.TOP_START || settings.pipCorner == PipCorner.BOTTOM_START)) {
                                workspaceStartPad + metrics.gapMd
                            } else {
                                metrics.padH
                            }
                        }
                        else -> workspaceStartPad
                    }
                    val bottomMiniPad = if (isMiniPopupActive) {
                        phoneBottomNavReserve + metrics.padV
                    } else {
                        phoneBottomNavReserve
                    }
                    val hostMod = when {
                        isVideoOsPip -> Modifier.fillMaxSize().zIndex(65f)
                        isMiniPopupActive -> Modifier
                            .align(cornerAlign)
                            .padding(start = startInset, end = metrics.padH, top = metrics.padV, bottom = bottomMiniPad)
                            .width(miniWidth)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(tokens.radiusLg))
                            .border(tokens.focusBorderWidth, palette.accent.copy(alpha = 0.85f), RoundedCornerShape(tokens.radiusLg))
                            .zIndex(48f)
                        else -> Modifier
                            .fillMaxSize()
                            .padding(start = startInset, bottom = bottomMiniPad)
                            .tvWorkspaceFocusLock(enabled = showLeftRail, focusGate = workspaceFocusGate)
                    }

                    Box(modifier = hostMod) {
                        VideoPlayerScreen(
                            isScreenActive = currentDestination == NavDestination.VIDEO && !isMiniPopupActive && !isVideoOsPip,
                            activeSession = activeSession,
                            activeSubSection = activeVideoSubSection,
                            onSelectSubSection = { section ->
                                activeVideoSubSection = section
                                store.saveLastVideoSubSection(section)
                            },
                            isFullscreen = isVideoFullscreen || isVideoOsPip,
                            isOsPipMode = isVideoOsPip,
                            isMiniPopupMode = isMiniPopupActive,
                            supportsSystemPip = supportsSystemPip,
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
                            onEnterOsPip = onEnterOsPip,
                            onDockMiniPopup = if (settings.videoMiniPopupEnabled && activeSession != null) {
                                {
                                    isVideoFullscreen = false
                                    isVideoMiniPopupDocked = true
                                    if (currentDestination == NavDestination.VIDEO) {
                                        currentDestination = NavDestination.BROWSER
                                        hasMountedBrowser = true
                                    }
                                }
                            } else {
                                null
                            },
                            onExpandFromMiniPopup = {
                                isVideoMiniPopupDocked = false
                                currentDestination = NavDestination.VIDEO
                            },
                            onPlaybackTelemetry = { player, w, h, playing ->
                                vodPipPlayer = player
                                vodPipWidth = w
                                vodPipHeight = h
                                vodPipPlaying = playing
                            },
                            onDeleteSavedStream = { streamId ->
                                savedStreams.find { it.id == streamId }?.let {
                                    StreamThumbnailExtractor.deleteThumbnail(it.thumbnailPath)
                                }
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
                                isVideoMiniPopupDocked = false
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
                                        appScope.launch {
                                            recentMediaRepo.updateYourTubeProgress(
                                                videoId = ytId,
                                                positionMs = posMs,
                                                durationMs = durMs,
                                                fallbackTitle = title
                                            )
                                        }
                                        store.updateYourTubeWatchProgress(ytId, posMs, durMs)
                                    }
                                } else {
                                    val isLocalUri = uri.startsWith("file://", ignoreCase = true) ||
                                        uri.startsWith("content://", ignoreCase = true)
                                    val currentHistory = store.loadWatchHistory()
                                    val existing = currentHistory.find { it.uri == uri }
                                    val entry = WatchHistoryItem(
                                        uri = uri,
                                        title = title,
                                        format = format,
                                        headers = headers,
                                        positionMs = posMs,
                                        durationMs = durMs,
                                        updatedAt = System.currentTimeMillis(),
                                        originPageUrl = if (isLocalUri) "" else originPageUrl.ifBlank { existing?.originPageUrl.orEmpty() },
                                        telegramSourceUrl = if (isLocalUri) "" else telegramSourceUrl.ifBlank { existing?.telegramSourceUrl.orEmpty() }
                                    )
                                    val updated = (listOf(entry) + currentHistory.filterNot { it.uri == uri }).take(40)
                                    store.saveWatchHistory(updated)
                                    if (latestActiveSession == null) {
                                        watchHistory = updated
                                    }
                                }
                            }
                        )
                    }
                }
            }

            // Main-screen Live Connection & Stream Status Indicator Badge + Leanback D-Pad remote legend row
            // Automatically hides during fullscreen playback or full-width browser mode so content stays unobstructed
            val showRemoteHints = !isInOsPipMode && isLeanbackMode &&
                settings.leanbackShowRemoteHints &&
                showSidebar &&
                currentDestination != NavDestination.BROWSER &&
                !(currentDestination == NavDestination.VIDEO && activeSession != null && !isVideoMiniPopupDocked)
            // Show Live Connection & Stream Status Badge exclusively on Live TV (non-fullscreen) so other screens stay uncluttered
            val showLiveStatusBadge = !isInOsPipMode && showSidebar &&
                currentDestination == NavDestination.LIVE_TV &&
                !isLiveTvFullscreen
            val showRemotePairingBadge = remotePairingInfo != null &&
                !isInOsPipMode &&
                showSidebar &&
                currentDestination != NavDestination.BROWSER &&
                !(currentDestination == NavDestination.VIDEO && activeSession != null && !isVideoMiniPopupDocked) &&
                !isLiveTvFullscreen
            if (showLiveStatusBadge || showRemotePairingBadge || showRemoteHints) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = metrics.padH, bottom = metrics.padV + phoneBottomNavReserve)
                        .zIndex(40f),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showRemotePairingBadge && remotePairingInfo != null) {
                        RemotePairingBadge(
                            info = remotePairingInfo,
                            palette = palette,
                            isCompact = metrics.isCompact,
                            onClick = { showRemotePairingDialog = true }
                        )
                    }
                    if (showLiveStatusBadge) {
                        LiveConnectionStatusBadge(
                            palette = palette,
                            isLiveTvStreaming = isLiveTvStreaming,
                            activeStreamLabel = activeSession?.title,
                            activeDownloadsCount = activeDownloadTasks.size,
                            isSyncingLists = contentSyncState.isSyncing,
                            isVpnActive = settings.browserVpnEnabled ||
                                activeVpnNode != null ||
                                isSystemVpnActive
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
                    .padding(top = metrics.padV)
                    .zIndex(55f)
            ) {
                val notice = memoryWarningBanner.orEmpty()
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.radiusPill))
                        .background(palette.solidBg.copy(alpha = 0.92f))
                        .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.48f), RoundedCornerShape(tokens.radiusPill))
                        .padding(horizontal = metrics.padH, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Box(
                        modifier = Modifier
                            .size(metrics.statusDotSize)
                            .clip(RoundedCornerShape(tokens.radiusPill))
                            .background(palette.accent)
                    )
                    Text(
                        text = notice,
                        color = palette.textPrimary,
                        fontSize = metrics.captionSp,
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

            if (showRemotePairingDialog && remotePairingInfo != null) {
                RemotePairingDialog(
                    info = remotePairingInfo,
                    palette = palette,
                    onDismiss = { showRemotePairingDialog = false }
                )
            }

            if (showExitConfirmDialog) {
                ExitAppConfirmDialog(
                    palette = palette,
                    onConfirmExit = {
                        showExitConfirmDialog = false
                        (context as? Activity)?.finish()
                    },
                    onDismiss = { showExitConfirmDialog = false }
                )
            }
        }
    }
    }
    }
    }
    }
}

// Non-intrusive frosted HUD pill showing dynamic Remote Pairing PIN & Wi-Fi endpoint at a glance
@Composable
private fun RemotePairingBadge(
    info: PairingInfo,
    palette: NexusPalette,
    isCompact: Boolean,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val label = if (isCompact) {
        "Pair • ${info.pairCode}"
    } else {
        "Pair ${info.ip}:${info.wifiPort} • PIN ${info.pairCode}"
    }

    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("remote_pairing_badge")
            .tvGlassFocusable(
                palette = palette,
                cornerRadius = tokens.radiusPill,
                onClick = onClick
            )
            .background(palette.cardSurfaceBase.copy(alpha = 0.88f), RoundedCornerShape(tokens.radiusPill))
            .border(
                width = metrics.hairlineWidth,
                color = palette.accent.copy(alpha = 0.42f),
                shape = RoundedCornerShape(tokens.radiusPill)
            )
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        VectorIcon(
            type = "REMOTE",
            tint = palette.accent,
            modifier = Modifier.size(metrics.iconXs)
        )
        Text(
            text = label,
            color = palette.textPrimary,
            fontFamily = NexusMonoFont,
            fontSize = metrics.captionSp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

// Frosted Remote Pairing dialog displaying IP, dynamic Port, 4-digit Pair Code, and Bluetooth UUID with quick Copy actions
@Composable
private fun RemotePairingDialog(
    info: PairingInfo,
    palette: NexusPalette,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val closeFocus = remember { FocusRequester() }

    // Copy any pairing field cleanly to Android system clipboard with short feedback toast
    fun copyPairingValue(label: String, value: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = tv.shree.nexus.ui.components.NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
            BackHandler(enabled = true) { onDismiss() }
            TvModalFocusAnchor(
                focusRequester = closeFocus,
                enabled = true,
                keys = arrayOf("remotePairingDialog")
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD403060A))
                    .tvScrimDismiss { onDismiss() }
                    .padding(metrics.padH),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = metrics.scaledDp(340f), max = metrics.dialogWidthMedium)
                        .clip(RoundedCornerShape(tokens.radiusXl))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    palette.cardSurfaceBase.copy(alpha = 0.96f),
                                    palette.bgBottom.copy(alpha = 0.98f)
                                )
                            )
                        )
                        .tvModalSurface(onDismiss = onDismiss)
                        .padding(metrics.dialogInnerPad),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.badgeSquareSize)
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(palette.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(
                                type = "REMOTE",
                                tint = palette.accent,
                                modifier = Modifier.size(metrics.iconMd)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.35f)) {
                            Text(
                                text = "Remote Pairing",
                                color = palette.textPrimary,
                                fontFamily = NexusDisplayFont,
                                fontSize = metrics.titleSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Enter these details in your mobile TV Remote app",
                                color = palette.textSecondary,
                                fontSize = metrics.captionSp
                            )
                        }
                    }

                    PairingDetailRow(
                        label = "Wi-Fi IP",
                        value = info.ip,
                        palette = palette,
                        testTag = "pairing_copy_ip",
                        onCopy = { copyPairingValue("IP Address", info.ip) }
                    )
                    PairingDetailRow(
                        label = "Wi-Fi Port",
                        value = info.wifiPort.toString(),
                        palette = palette,
                        testTag = "pairing_copy_port",
                        onCopy = { copyPairingValue("Wi-Fi Port", info.wifiPort.toString()) }
                    )
                    PairingDetailRow(
                        label = "Pair Code",
                        value = info.pairCode,
                        palette = palette,
                        highlight = true,
                        testTag = "pairing_copy_code",
                        onCopy = { copyPairingValue("Pair Code", info.pairCode) }
                    )
                    PairingDetailRow(
                        label = "Bluetooth UUID",
                        value = info.btUuid,
                        palette = palette,
                        testTag = "pairing_copy_bt_uuid",
                        onCopy = { copyPairingValue("Bluetooth UUID", info.btUuid) }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(metrics.controlPillHeight)
                                .testTag("pairing_copy_all")
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = false,
                                    cornerRadius = tokens.radiusPill,
                                    borderlessWhenIdle = true,
                                    onClick = {
                                        val payload = "IP: ${info.ip}\nPort: ${info.wifiPort}\nPair Code: ${info.pairCode}\nBT UUID: ${info.btUuid}"
                                        copyPairingValue("Pairing Info", payload)
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Copy All",
                                color = palette.accent,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(metrics.controlPillHeight)
                                .focusRequester(closeFocus)
                                .testTag("pairing_dialog_close")
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = true,
                                    cornerRadius = tokens.radiusPill,
                                    borderlessWhenIdle = true,
                                    onClick = onDismiss
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Close",
                                color = palette.textPrimary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

// Single focusable pairing credential row allowing one-click copy on TV or phone
@Composable
private fun PairingDetailRow(
    label: String,
    value: String,
    palette: NexusPalette,
    testTag: String,
    highlight: Boolean = false,
    onCopy: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag(testTag)
            .tvGlassFocusable(
                palette = palette,
                isSelected = highlight,
                cornerRadius = tokens.radiusMd,
                onClick = onCopy
            )
            .background(
                if (highlight) palette.accent.copy(alpha = 0.14f) else palette.cardSurfaceBase.copy(alpha = 0.55f),
                RoundedCornerShape(tokens.radiusMd)
            )
            .border(
                metrics.hairlineWidth,
                if (highlight) palette.accent.copy(alpha = 0.45f) else palette.glassHairline,
                RoundedCornerShape(tokens.radiusMd)
            )
            .padding(horizontal = metrics.padH * 0.7f, vertical = metrics.gapSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.25f)
        ) {
            Text(
                text = label,
                color = palette.textSecondary,
                fontSize = metrics.microSp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = value,
                color = if (highlight) palette.accent else palette.textPrimary,
                fontFamily = NexusMonoFont,
                fontSize = if (highlight) metrics.titleSp else metrics.captionSp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Text(
            text = "Copy",
            color = palette.accent,
            fontSize = metrics.microSp,
            fontWeight = FontWeight.Bold
        )
    }
}

// Styled borderless frosted Exit Confirmation Dialog that keeps accidental Back presses from closing ShreeNexus
@Composable
private fun ExitAppConfirmDialog(
    palette: NexusPalette,
    onConfirmExit: () -> Unit,
    onDismiss: () -> Unit
) {
    val metrics = tv.shree.nexus.ui.components.LocalNexusMetrics.current
    val tokens = tv.shree.nexus.ui.components.LocalNexusTokens.current
    val cancelFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = tv.shree.nexus.ui.components.NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
            BackHandler(enabled = true) { onDismiss() }
            TvModalFocusAnchor(
                focusRequester = cancelFocus,
                enabled = true,
                keys = arrayOf("exitAppDialog")
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD403060A))
                    .tvScrimDismiss { onDismiss() }
                    .padding(metrics.padH),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = metrics.scaledDp(320f), max = metrics.dialogWidthCompact)
                        .clip(RoundedCornerShape(tokens.radiusXl))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    palette.cardSurfaceBase.copy(alpha = 0.96f),
                                    palette.bgBottom.copy(alpha = 0.98f)
                                )
                            )
                        )
                        .tvModalSurface(onDismiss = onDismiss)
                        .padding(metrics.dialogInnerPad),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.badgeSquareSize)
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(palette.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(
                                type = "POWER",
                                tint = palette.accent,
                                modifier = Modifier.size(metrics.iconMd)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.4f)) {
                            Text(
                                text = "Exit ShreeNexus?",
                                color = palette.textPrimary,
                                fontFamily = NexusDisplayFont,
                                fontSize = metrics.titleSp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Are you sure you want to close the app?",
                                color = palette.textSecondary,
                                fontSize = metrics.bodySp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(metrics.controlPillHeight)
                                .focusRequester(cancelFocus)
                                .testTag("exit_confirm_cancel")
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = true,
                                    cornerRadius = tokens.radiusPill,
                                    borderlessWhenIdle = true,
                                    onClick = onDismiss
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Stay in App",
                                color = palette.textPrimary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(metrics.controlPillHeight)
                                .testTag("exit_confirm_quit")
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = false,
                                    cornerRadius = tokens.radiusPill,
                                    borderlessWhenIdle = true,
                                    onClick = onConfirmExit
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Exit App",
                                color = palette.danger,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

// GPU-cached feel-good ambient wallpaper: flowing layered silk aurora waves, fine luminous contour ribbons,
// diagonal prism light veil, and the animated twin-edge calligraphic "S" rim shimmer watermark
@Composable
private fun FeelGoodAuroraVectorBackground(
    palette: tv.shree.nexus.ui.components.NexusPalette,
    showAmbientMonogram: Boolean = true,
    modifier: Modifier = Modifier
) {
    val crystalQuality = LocalCrystalQualityMode.current
    val auroraBlurMod = if (crystalQuality == CrystalQualityMode.VIVID && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = 22.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(auroraBlurMod)
                .drawWithCache {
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

                    val v = palette.vibranceMultiplier
                    val oledDamp = if (palette.oledBlackMode) 0.72f else 1.0f
                    val glowScale = v * oledDamp

                    // Volumetric jewel-tone radial aurora blooms anchored off-center for crisp TV cinema depth
                    val primaryOrbCenter = Offset(w * 0.78f, h * 0.16f)
                    val primaryOrbRadius = maxOf(w, h) * 0.54f
                    val primaryOrbBrush = Brush.radialGradient(
                        colors = listOf(
                            palette.glow.copy(alpha = (if (palette.isMultiGradient) 0.28f else 0.12f) * glowScale.coerceAtMost(1.4f)),
                            palette.accent.copy(alpha = (if (palette.isMultiGradient) 0.14f else 0.05f) * glowScale.coerceAtMost(1.4f)),
                            Color.Transparent
                        ),
                        center = primaryOrbCenter,
                        radius = primaryOrbRadius
                    )
                    val secondaryOrbCenter = Offset(w * 0.18f, h * 0.82f)
                    val secondaryOrbRadius = maxOf(w, h) * 0.50f
                    val secondaryOrbBrush = Brush.radialGradient(
                        colors = listOf(
                            palette.tertiaryGlow.copy(alpha = (if (palette.isMultiGradient) 0.24f else 0.09f) * glowScale.coerceAtMost(1.4f)),
                            palette.secondary.copy(alpha = (if (palette.isMultiGradient) 0.11f else 0.04f) * glowScale.coerceAtMost(1.4f)),
                            Color.Transparent
                        ),
                        center = secondaryOrbCenter,
                        radius = secondaryOrbRadius
                    )

                    // Rich layered silk aurora fills giving every theme unmistakable personality
                    val upperFillBrush = Brush.linearGradient(
                        colors = listOf(
                            palette.glow.copy(alpha = (if (palette.isMultiGradient) 0.18f else 0.05f) * glowScale.coerceAtMost(1.4f)),
                            palette.tertiaryGlow.copy(alpha = (if (palette.isMultiGradient) 0.11f else 0.03f) * glowScale.coerceAtMost(1.4f)),
                            Color.Transparent
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(w, h * 0.46f)
                    )
                    val midFillBrush = Brush.verticalGradient(
                        colors = listOf(
                            palette.tertiaryGlow.copy(alpha = (if (palette.isMultiGradient) 0.15f else 0.04f) * glowScale.coerceAtMost(1.4f)),
                            palette.glow.copy(alpha = (if (palette.isMultiGradient) 0.08f else 0.02f) * glowScale.coerceAtMost(1.4f)),
                            Color.Transparent
                        ),
                        startY = h * 0.45f,
                        endY = h
                    )
                    val lowerFillBrush = Brush.linearGradient(
                        colors = listOf(
                            palette.secondary.copy(alpha = (if (palette.isMultiGradient) 0.14f else 0.04f) * glowScale.coerceAtMost(1.4f)),
                            palette.accent.copy(alpha = (if (palette.isMultiGradient) 0.08f else 0.02f) * glowScale.coerceAtMost(1.4f)),
                            Color.Transparent
                        ),
                        start = Offset(w * 0.1f, h * 0.70f),
                        end = Offset(w * 0.9f, h)
                    )
                    val prismBrush = Brush.linearGradient(
                        colors = listOf(
                            palette.accent.copy(alpha = (if (palette.isMultiGradient) 0.09f else 0.03f) * glowScale.coerceAtMost(1.4f)),
                            Color.Transparent
                        ),
                        start = Offset(w * 0.72f, 0f),
                        end = Offset(w * 0.36f, h * 0.85f)
                    )
                    val contourBrushA = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            palette.accent.copy(alpha = (if (palette.isMultiGradient) 0.24f else 0.08f) * v.coerceAtMost(1.4f)),
                            palette.secondary.copy(alpha = (if (palette.isMultiGradient) 0.17f else 0.05f) * v.coerceAtMost(1.4f)),
                            Color.Transparent
                        )
                    )
                    val contourBrushB = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            palette.secondary.copy(alpha = (if (palette.isMultiGradient) 0.20f else 0.07f) * v.coerceAtMost(1.4f)),
                            palette.accent.copy(alpha = (if (palette.isMultiGradient) 0.26f else 0.08f) * v.coerceAtMost(1.4f)),
                            Color.Transparent
                        )
                    )
                    val ribbonStroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                    val fineStroke = Stroke(width = 0.95.dp.toPx(), cap = StrokeCap.Round)
                    val crystalSpecularBloom = if (!palette.oledBlackMode) {
                        Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (0.065f * v).coerceAtMost(0.10f)),
                                palette.secondary.copy(alpha = (0.085f * v).coerceAtMost(0.13f)),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.34f, h * 0.24f),
                            radius = maxOf(w, h) * 0.46f
                        )
                    } else null

                    onDrawBehind {
                        drawCircle(brush = primaryOrbBrush, radius = primaryOrbRadius, center = primaryOrbCenter)
                        drawCircle(brush = secondaryOrbBrush, radius = secondaryOrbRadius, center = secondaryOrbCenter)
                        crystalSpecularBloom?.let {
                            drawCircle(brush = it, radius = maxOf(w, h) * 0.46f, center = Offset(w * 0.34f, h * 0.24f))
                        }
                        drawPath(prismBeam, brush = prismBrush)
                        drawPath(upperWaveFill, brush = upperFillBrush)
                        drawPath(midWaveFill, brush = midFillBrush)
                        drawPath(lowerWaveFill, brush = lowerFillBrush)
                        drawPath(upperWaveRibbon, brush = contourBrushA, style = fineStroke)
                        drawPath(midWaveRibbon, brush = contourBrushB, style = ribbonStroke)
                        drawPath(lowerWaveRibbon, brush = contourBrushA, style = fineStroke)
                    }
                }
        )

        // Smooth dynamic ambient color bloom reacting to focused Live TV / Video / YourTube cards
        val ambientController = tv.shree.nexus.ui.components.LocalAmbientGlow.current
        val targetAmbientColor = ambientController?.tintColor ?: Color.Transparent
        val smoothAmbientColor by animateColorAsState(
            targetValue = targetAmbientColor,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
            label = "dynamicAmbientColor"
        )
        if (smoothAmbientColor.alpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val alphaScale = (0.20f * palette.vibranceMultiplier).coerceAtMost(0.30f)
                        val bloom = Brush.radialGradient(
                            colors = listOf(
                                smoothAmbientColor.copy(alpha = alphaScale),
                                smoothAmbientColor.copy(alpha = alphaScale * 0.42f),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.58f, h * 0.36f),
                            radius = maxOf(w, h) * 0.62f
                        )
                        onDrawBehind {
                            drawRect(brush = bloom)
                        }
                    }
            )
        }

        // Animated twin-edge calligraphic "S" rim shimmer (auto-unmounted during fullscreen video & live webpages)
        if (showAmbientMonogram) {
            CalligraphicSAmbientShimmer(
                palette = palette,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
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

