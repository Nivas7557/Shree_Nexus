package tv.shree.nexus.ui.screens

import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.data.WorkspaceSessionCache
import tv.shree.nexus.data.db.RecentMediaRepository
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.DeviceHardwareCapabilities
import tv.shree.nexus.engine.ExoPlayerPool
import tv.shree.nexus.engine.LivePlayerPoolConfig
import tv.shree.nexus.engine.LiveTvEngine
import tv.shree.nexus.engine.NexusFormatters
import tv.shree.nexus.engine.PhoneQrPayload
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.engine.TvPhoneBridgeServer
import tv.shree.nexus.engine.TvQrCodeCard
import tv.shree.nexus.engine.TvQrRemoteInputDialog
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.EpgProgram
import tv.shree.nexus.model.IptvPlaylistSource
import tv.shree.nexus.model.IptvSourceType
import tv.shree.nexus.model.LiveTvAspectPreset
import tv.shree.nexus.model.LiveTvBufferProfile
import tv.shree.nexus.model.LiveTvChannel
import tv.shree.nexus.model.LiveTvRemoteAction
import tv.shree.nexus.model.LiveTvStartupMode
import tv.shree.nexus.model.LiveTvUiMode
import tv.shree.nexus.model.LiveTvUserAgentPreset
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.StreamQualityCap
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import tv.shree.nexus.ui.components.AiEnhanceVideoView
import tv.shree.nexus.ui.components.AnchoredRollUpPopover
import tv.shree.nexus.engine.AudioAiEngine
import tv.shree.nexus.engine.AudioEnhancerEffect
import tv.shree.nexus.model.AudioEnhanceMode
import tv.shree.nexus.model.CentralPlayerFlavor
import tv.shree.nexus.ui.components.KeepScreenOnEffect
import tv.shree.nexus.ui.components.LivePlayerStatsHud
import tv.shree.nexus.ui.components.LiveTvAmbientCurtainLayout
import tv.shree.nexus.ui.components.LiveTvCinemaStageLayout
import tv.shree.nexus.ui.components.LiveTvFullscreenControlsOverlay
import tv.shree.nexus.ui.components.LiveTvZenTwoPaneLayout
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusCollapsibleSection
import tv.shree.nexus.ui.components.NexusDialogProperties
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.PopoverAnchorRegistry
import tv.shree.nexus.ui.components.SharedShreeVpnDialog
import tv.shree.nexus.ui.components.ShreeVpnTriggerPill
import tv.shree.nexus.ui.components.nexusDialogSafePadding
import tv.shree.nexus.ui.components.popoverAnchorHost
import tv.shree.nexus.ui.components.rememberPopoverAnchorRegistry
import tv.shree.nexus.ui.components.StreamQualityController
import tv.shree.nexus.ui.components.StreamQualitySheet
import tv.shree.nexus.ui.components.LocalReturnToSidebar
import tv.shree.nexus.ui.components.TvDpadDirection
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.cinemaCircleFocusable
import tv.shree.nexus.ui.components.rememberTvDpadLayer
import tv.shree.nexus.ui.components.tvDpadPaneLayer
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvFocusMemory
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * OwnTV-inspired Live TV Hub (Zero Hardcoded Channels):
 * - Multi-Source IPTV Support: M3U URL, Local M3U File import, Xtream Codes API + XMLTV EPG.
 * - 3-Column Glossy Workspace: Categories | Channel List + Search + Favorites | Live Mini-Preview.
 * - Seamless Fullscreen Live Zapping: CH+/CH- or D-Pad Up/Down + Floating Channel Switcher Drawer.
 */
@OptIn(UnstableApi::class)
@Composable
fun LiveTvScreen(
    isScreenActive: Boolean,
    isFullscreen: Boolean,
    isOsPipMode: Boolean = false,
    supportsSystemPip: Boolean = false,
    settings: NexusSettingsState,
    palette: NexusPalette,
    store: NexusStore,
    recentMediaRepo: RecentMediaRepository? = null,
    onToggleAiEnhance: () -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onToggleFullscreen: (Boolean) -> Unit,
    onEnterOsPip: () -> Unit = {},
    onLivePipTelemetry: (ExoPlayer?, Int, Int, Boolean) -> Unit = { _, _, _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = recentMediaRepo ?: remember { RecentMediaRepository.create(context) }
    // Single viewport-responsive metrics instance driving Live TV fullscreen overlays and 3-column hub
    val metrics = LocalNexusMetrics.current

    // Persisted playlist sources & favorite channel stream URLs (hydrated from lightweight session cache for 0ms tab return!)
    var sources by remember { mutableStateOf(store.loadIptvSources()) }
    var activeSourceId by remember {
        mutableStateOf(
            tv.shree.nexus.data.WorkspaceSessionCache.liveSourceId
                ?.takeIf { id -> sources.any { it.id == id } }
                ?: sources.find { it.id == settings.liveTvLastSourceId }?.id
                ?: sources.firstOrNull()?.id
        )
    }
    var favorites by remember { mutableStateOf(store.loadLiveTvFavorites()) }
    val recentLiveEntities by repo.recentLiveChannels.collectAsStateWithLifecycle(initialValue = emptyList())
    var recentChannelUrls by remember { mutableStateOf(store.loadRecentLiveChannels()) }
    var deadChannelUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var channelLatencyMs by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var tuneStartElapsedMs by remember { mutableLongStateOf(0L) }
    var sleepTimerMinutes by remember { mutableIntStateOf(0) }
    var sleepTimerEndMs by remember { mutableLongStateOf(0L) }
    var sleepRemainingMin by remember { mutableIntStateOf(0) }

    // Loaded live channels, XMLTV EPG map, and filter state (hydrated instantly from WorkspaceSessionCache — zero heavy codecs held!)
    val hasWarmLiveCache = tv.shree.nexus.data.WorkspaceSessionCache.liveSourceId == activeSourceId &&
        tv.shree.nexus.data.WorkspaceSessionCache.liveChannels.isNotEmpty()
    var allChannels by remember {
        mutableStateOf(if (hasWarmLiveCache) tv.shree.nexus.data.WorkspaceSessionCache.liveChannels else emptyList())
    }
    var epgMap by remember {
        mutableStateOf(if (hasWarmLiveCache) tv.shree.nexus.data.WorkspaceSessionCache.liveEpgMap else emptyMap())
    }
    var selectedCategory by remember {
        mutableStateOf(
            tv.shree.nexus.data.WorkspaceSessionCache.liveSelectedCategory
                ?: settings.liveTvLastCategory.ifBlank { "All" }
        )
    }
    var favoritesOnlyTab by remember { mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.liveFavoritesOnlyTab) }
    var searchQuery by remember { mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.liveSearchQuery) }
    var activeChannel by remember {
        mutableStateOf(if (hasWarmLiveCache) tv.shree.nexus.data.WorkspaceSessionCache.liveActiveChannel else null)
    }
    var previousChannel by remember {
        mutableStateOf(if (hasWarmLiveCache) tv.shree.nexus.data.WorkspaceSessionCache.livePreviousChannel else null)
    }
    var hasHandledStartupRestore by remember {
        mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.liveHasHandledStartupRestore)
    }

    val latestSettings by rememberUpdatedState(settings)

    // Mirror lightweight Live TV UI state into WorkspaceSessionCache only when values actually change
    LaunchedEffect(
        activeSourceId,
        selectedCategory,
        favoritesOnlyTab,
        searchQuery,
        activeChannel,
        previousChannel,
        hasHandledStartupRestore,
        allChannels,
        epgMap
    ) {
        val cache = tv.shree.nexus.data.WorkspaceSessionCache
        cache.liveSourceId = activeSourceId
        cache.liveSelectedCategory = selectedCategory
        cache.liveFavoritesOnlyTab = favoritesOnlyTab
        cache.liveSearchQuery = searchQuery
        cache.liveActiveChannel = activeChannel
        cache.livePreviousChannel = previousChannel
        cache.liveHasHandledStartupRestore = hasHandledStartupRestore
        if (allChannels.isNotEmpty()) cache.liveChannels = allChannels
        if (epgMap.isNotEmpty()) cache.liveEpgMap = epgMap
    }

    // Loading / error / modal / AI+ / Audio-Sub / VPN / Number-Zap state
    var isLoadingPlaylist by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    var showLiveSettingsSheet by remember { mutableStateOf(false) }
    var showVpnSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showAudioSubSheet by remember { mutableStateOf(false) }
    var showAiMenu by remember { mutableStateOf(false) }
    var showAudioEnhanceMenu by remember { mutableStateOf(false) }
    var showSleepMenu by remember { mutableStateOf(false) }
    var showAspectMenu by remember { mutableStateOf(false) }
    var splitCompareEnabled by remember { mutableStateOf(false) }
    var showFullscreenDrawer by remember { mutableStateOf(false) }
    var fullscreenOsdVisible by remember { mutableStateOf(true) }
    var lastOsdTouchMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var zapBannerText by remember { mutableStateOf<String?>(null) }
    var numberZapBuffer by remember { mutableStateOf("") }
    var reconnectTick by remember { mutableIntStateOf(0) }
    var channelFailCount by remember { mutableIntStateOf(0) }
    var liveFailureDiagnostic by remember { mutableStateOf<BrowserVpnManager.StreamFailureDiagnostic?>(null) }
    var failedChannelForDiagnostic by remember { mutableStateOf<LiveTvChannel?>(null) }
    val vpnTunnelRevision by BrowserVpnManager.tunnelRevisionFlow.collectAsStateWithLifecycle()
    var resizeMode by remember {
        mutableIntStateOf(
            when (settings.liveTvAspectPreset) {
                LiveTvAspectPreset.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                LiveTvAspectPreset.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        )
    }
    var isMuted by remember { mutableStateOf(false) }
    // Tracks the active source-loading job so rapid playlist switching cancels stale network fetches.
    var loadSourceJob by remember { mutableStateOf<Job?>(null) }
    // Track Activity foreground lifecycle so Live TV stops all MediaCodec/AudioTrack/EPG Binder activity when cached
    val liveLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isAppInForeground by remember {
        mutableStateOf(liveLifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
    }
    DisposableEffect(liveLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> isAppInForeground = true
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> isAppInForeground = false
                else -> Unit
            }
        }
        liveLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { liveLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Periodic 30-second clock tick so live EPG "NOW / NEXT" progress bars advance accurately while watching.
    var epgClockTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isScreenActive, isAppInForeground) {
        if (!isScreenActive || !isAppInForeground) return@LaunchedEffect
        while (true) {
            delay(30_000L)
            epgClockTick = System.currentTimeMillis()
        }
    }

    // Resolve Room-persisted Recently Watched channels against current playlist, falling back to saved cross-source metadata
    val recentChannels = remember(allChannels, recentLiveEntities) {
        if (recentLiveEntities.isEmpty()) {
            emptyList()
        } else {
            val byUrl = allChannels.associateBy { it.streamUrl }
            recentLiveEntities
                .map { entity -> byUrl[entity.channelUrl] ?: entity.toLiveTvChannel() }
                .distinctBy { it.streamUrl }
                .take(12)
        }
    }

    // Track whether the Live TV failure recovery dialog is currently open for the active channel
    val isFailureRecoveryOpen = liveFailureDiagnostic != null &&
        failedChannelForDiagnostic?.id == activeChannel?.id &&
        !showVpnSheet &&
        !showLiveSettingsSheet &&
        !showSourcesSheet

    // Apply selected Live TV Sleep Timer duration from smooth roll-down selector (0 turns timer off)
    fun selectSleepTimer(minutes: Int) {
        val clean = minutes.coerceAtLeast(0)
        sleepTimerMinutes = clean
        if (clean > 0) {
            sleepTimerEndMs = System.currentTimeMillis() + clean * 60_000L
            sleepRemainingMin = clean
            zapBannerText = "Sleep Timer: ${clean}m"
        } else {
            sleepTimerEndMs = 0L
            sleepRemainingMin = 0
            zapBannerText = "Sleep Timer OFF"
        }
    }

    // Helper: select a channel cleanly while remembering previousChannel & persisted Room recent channels
    fun tuneChannel(target: LiveTvChannel, enterFullscreen: Boolean = false) {
        val current = activeChannel
        if (current != null && current.id != target.id) {
            previousChannel = current
        }
        channelFailCount = 0
        liveFailureDiagnostic = null
        failedChannelForDiagnostic = null
        tuneStartElapsedMs = SystemClock.elapsedRealtime()
        if (target.sourceId.isNotBlank() && target.sourceId != activeSourceId && sources.any { it.id == target.sourceId }) {
            activeSourceId = target.sourceId
        }
        activeChannel = target
        val updatedRecents = (listOf(target.streamUrl) + recentChannelUrls.filterNot { it == target.streamUrl }).take(12)
        recentChannelUrls = updatedRecents
        store.saveRecentLiveChannels(updatedRecents)
        val resolvedSrcName = sources.find { it.id == target.sourceId }?.name
            ?: sources.find { it.id == activeSourceId }?.name.orEmpty()
        scope.launch {
            repo.recordLiveChannel(target, resolvedSrcName)
        }
        if (enterFullscreen) {
            onToggleFullscreen(true)
        }
    }

    // Sync default Live TV aspect ratio whenever changed inside Live TV Settings
    LaunchedEffect(settings.liveTvAspectPresetId) {
        resizeMode = when (settings.liveTvAspectPreset) {
            LiveTvAspectPreset.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            LiveTvAspectPreset.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    }

    // Debounce persisting last channel & category so rapid D-Pad zapping never triggers root recomposition storms
    LaunchedEffect(activeChannel, selectedCategory, activeSourceId) {
        val ch = activeChannel
        if (ch == null && allChannels.isEmpty()) return@LaunchedEffect
        val cur = latestSettings
        val targetSourceId = ch?.sourceId?.ifBlank { activeSourceId.orEmpty() } ?: cur.liveTvLastSourceId
        val targetUrl = ch?.streamUrl ?: cur.liveTvLastChannelUrl
        val targetName = ch?.name ?: cur.liveTvLastChannelName
        if (
            targetSourceId == cur.liveTvLastSourceId &&
            targetUrl == cur.liveTvLastChannelUrl &&
            targetName == cur.liveTvLastChannelName &&
            selectedCategory == cur.liveTvLastCategory
        ) {
            return@LaunchedEffect
        }
        delay(750L)
        val fresh = latestSettings
        val finalSourceId = ch?.sourceId?.ifBlank { activeSourceId.orEmpty() } ?: fresh.liveTvLastSourceId
        val finalUrl = ch?.streamUrl ?: fresh.liveTvLastChannelUrl
        val finalName = ch?.name ?: fresh.liveTvLastChannelName
        if (
            finalSourceId != fresh.liveTvLastSourceId ||
            finalUrl != fresh.liveTvLastChannelUrl ||
            finalName != fresh.liveTvLastChannelName ||
            selectedCategory != fresh.liveTvLastCategory
        ) {
            onUpdateSettings(
                fresh.copy(
                    liveTvLastSourceId = finalSourceId,
                    liveTvLastChannelUrl = finalUrl,
                    liveTvLastChannelName = finalName,
                    liveTvLastCategory = selectedCategory
                )
            )
        }
    }

    val activeSource = remember(sources, activeSourceId) {
        sources.find { it.id == activeSourceId } ?: sources.firstOrNull()
    }

    // Helper to restore the exact remembered channel on startup ONLY when user selected RESUME_PREVIEW or INSTANT_FULLSCREEN
    fun applyStartupRestoreIfNeeded(channels: List<LiveTvChannel>, sourceId: String) {
        if (hasHandledStartupRestore || channels.isEmpty()) return
        hasHandledStartupRestore = true
        when (settings.liveTvStartupMode) {
            LiveTvStartupMode.MANUAL -> {
                // Respect user choice: never auto-play any channel on launch!
                return
            }
            LiveTvStartupMode.RESUME_PREVIEW, LiveTvStartupMode.INSTANT_FULLSCREEN -> {
                val byUrl = settings.liveTvLastChannelUrl.takeIf { it.isNotBlank() }?.let { savedUrl ->
                    channels.find { it.streamUrl == savedUrl }
                }
                val byName = if (byUrl == null && settings.liveTvLastChannelName.isNotBlank()) {
                    channels.find { it.name.equals(settings.liveTvLastChannelName, ignoreCase = true) }
                } else null
                val restored = byUrl ?: byName
                if (restored != null) {
                    activeChannel = restored
                    if (settings.liveTvStartupMode == LiveTvStartupMode.INSTANT_FULLSCREEN) {
                        onToggleFullscreen(true)
                    }
                }
            }
        }
        if (sourceId.isNotBlank() && settings.liveTvLastSourceId != sourceId) {
            onUpdateSettings(settings.copy(liveTvLastSourceId = sourceId))
        }
    }

    // Instant cached channel load + silent background network refresh & XMLTV EPG sync
    fun loadActiveSource(source: IptvPlaylistSource, forceNetworkBanner: Boolean = false) {
        val cache = tv.shree.nexus.data.WorkspaceSessionCache
        val nowMs = System.currentTimeMillis()
        // If this exact source was already synced in the last 10 minutes and user didn't request a manual refresh, keep 0ms warm state!
        if (!forceNetworkBanner &&
            cache.liveSourceId == source.id &&
            cache.liveChannels.isNotEmpty() &&
            (nowMs - cache.liveLastSyncedAtMs) < 10L * 60L * 1000L
        ) {
            if (allChannels.isEmpty()) allChannels = cache.liveChannels
            if (epgMap.isEmpty() && cache.liveEpgMap.isNotEmpty()) epgMap = cache.liveEpgMap
            applyStartupRestoreIfNeeded(allChannels, source.id)
            return
        }
        // Cancel any previous in-flight playlist fetch before starting a new source sync.
        loadSourceJob?.cancel()
        loadSourceJob = scope.launch {
            val cached = withContext(Dispatchers.IO) { store.loadCachedChannels(source.id) }
            if (cached.isNotEmpty()) {
                allChannels = cached
                if (selectedCategory != "All" && selectedCategory != "Favorites" &&
                    cached.none { it.groupTitle.equals(selectedCategory, ignoreCase = true) }
                ) {
                    selectedCategory = "All"
                }
                applyStartupRestoreIfNeeded(cached, source.id)
                if (forceNetworkBanner) {
                    statusMessage = "Refreshing ${source.name}..."
                }
            } else {
                isLoadingPlaylist = true
                statusMessage = "Loading ${source.name}..."
            }

            runCatching {
                val parsed = LiveTvEngine.loadChannels(source)
                allChannels = parsed.channels
                withContext(Dispatchers.IO) { store.saveCachedChannels(source.id, parsed.channels) }

                val updatedList = sources.map {
                    if (it.id == source.id) {
                        it.copy(
                            lastChannelCount = parsed.channels.size,
                            epgUrl = it.epgUrl.ifBlank { parsed.discoveredEpgUrl },
                            updatedAt = System.currentTimeMillis()
                        )
                    } else it
                }
                sources = updatedList
                store.saveIptvSources(updatedList)

                if (selectedCategory != "All" && selectedCategory != "Favorites" &&
                    parsed.channels.none { it.groupTitle.equals(selectedCategory, ignoreCase = true) }
                ) {
                    selectedCategory = "All"
                }
                applyStartupRestoreIfNeeded(parsed.channels, source.id)
                statusMessage = null

                val effectiveEpg = source.epgUrl.ifBlank { parsed.discoveredEpgUrl }
                epgMap = if (effectiveEpg.isNotBlank()) {
                    val validEpgKeys = buildSet {
                        parsed.channels.forEach { ch ->
                            if (ch.tvgId.isNotBlank()) add(ch.tvgId.lowercase())
                            if (ch.name.isNotBlank()) add(ch.name.lowercase())
                        }
                    }
                    LiveTvEngine.loadXmltvEpg(effectiveEpg, validEpgKeys)
                } else {
                    emptyMap()
                }
                tv.shree.nexus.data.WorkspaceSessionCache.liveSourceId = source.id
                tv.shree.nexus.data.WorkspaceSessionCache.liveChannels = parsed.channels
                tv.shree.nexus.data.WorkspaceSessionCache.liveEpgMap = epgMap
                tv.shree.nexus.data.WorkspaceSessionCache.liveLastSyncedAtMs = System.currentTimeMillis()
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (allChannels.isEmpty()) {
                    statusMessage = err.message ?: "Failed to load playlist"
                } else {
                    statusMessage = null
                }
            }
            isLoadingPlaylist = false
        }
    }

    // Auto-load active playlist (instant cache first, silent refresh in background)
    LaunchedEffect(activeSource?.id) {
        activeSource?.let { loadActiveSource(it) }
    }

    // Clear blocked-channel state whenever ShreeVPN tunnel routes switch so geo-restricted channels can re-tune cleanly
    LaunchedEffect(vpnTunnelRevision) {
        if (vpnTunnelRevision > 0L) {
            deadChannelUrls = emptySet()
            channelFailCount = 0
            liveFailureDiagnostic = null
            failedChannelForDiagnostic = null
            if (allChannels.isEmpty() && !isLoadingPlaylist) {
                activeSource?.let { loadActiveSource(it, forceNetworkBanner = true) }
            }
        }
    }

    // Build dynamic category list (All, Favorites, plus deduplicated group-titles excluding reserved names so LazyRow keys never collide!)
    val categories = remember(allChannels, favorites) {
        val groups = allChannels
            .asSequence()
            .map { it.groupTitle.trim().ifBlank { "General" } }
            .filterNot { it.equals("All", ignoreCase = true) || it.equals("Favorites", ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.US) }
            .toList()
        buildList(groups.size + 2) {
            add("All")
            add("Favorites")
            addAll(groups)
        }
    }

    // Precompute O(1) category counts once per playlist/favorites change instead of rescanning on every scroll frame
    val categoryCounts = remember(allChannels, favorites) {
        val counts = HashMap<String, Int>(64)
        var favCount = 0
        for (ch in allChannels) {
            if (ch.streamUrl in favorites) favCount++
            val groupKey = ch.groupTitle.trim().ifBlank { "General" }.lowercase(Locale.US)
            counts[groupKey] = (counts[groupKey] ?: 0) + 1
        }
        counts["all"] = allChannels.size
        counts["favorites"] = favCount
        counts
    }

    // Filter visible channels smoothly by Favorites Only tab, active category, and search query (name OR category)
    val filteredChannels = remember(allChannels, selectedCategory, favoritesOnlyTab, searchQuery, favorites) {
        val baseList = if (favoritesOnlyTab || selectedCategory == "Favorites") {
            allChannels.filter { it.streamUrl in favorites }
        } else {
            allChannels
        }
        val byCat = when {
            selectedCategory == "All" || selectedCategory == "Favorites" -> baseList
            else -> baseList.filter { it.groupTitle.equals(selectedCategory, ignoreCase = true) }
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) byCat else byCat.filter {
            it.name.contains(q, ignoreCase = true) || it.groupTitle.contains(q, ignoreCase = true)
        }
    }

    // Resolve current and upcoming EPG program using epgClockTick so live progress stays fresh over long sessions.
    fun resolveNowNext(channel: LiveTvChannel?): Pair<EpgProgram?, EpgProgram?> {
        if (channel == null || epgMap.isEmpty()) return null to null
        val key = channel.tvgId.lowercase().takeIf { it.isNotBlank() } ?: channel.name.lowercase()
        val list = epgMap[key] ?: return null to null
        val now = epgClockTick.coerceAtLeast(System.currentTimeMillis())
        val currentIdx = list.indexOfFirst { now in it.startMs..it.endMs }
        return if (currentIdx >= 0) {
            list[currentIdx] to list.getOrNull(currentIdx + 1)
        } else {
            val next = list.firstOrNull { it.startMs > now }
            null to next
        }
    }

    // Toggle Favorite star on any channel and persist immediately
    fun toggleFavorite(channel: LiveTvChannel) {
        val added = channel.streamUrl !in favorites
        val next = if (added) favorites + channel.streamUrl else favorites - channel.streamUrl
        favorites = next
        store.saveLiveTvFavorites(next)
        zapBannerText = if (added) "Pinned ★ ${channel.name}" else "Removed ★ ${channel.name}"
    }

    // Zap to previous or next channel inside the filtered channel list (auto-skipping offline channels when enabled)
    fun zapChannel(delta: Int) {
        val list = if (filteredChannels.isNotEmpty()) filteredChannels else allChannels
        if (list.isEmpty()) return
        val curIdx = list.indexOfFirst { it.id == activeChannel?.id }.coerceAtLeast(0)
        val stepDir = if (delta >= 0) 1 else -1
        var nextIdx = ((curIdx + stepDir) % list.size + list.size) % list.size
        var skippedOffline = 0
        if (settings.liveTvAutoSkipDead && deadChannelUrls.isNotEmpty() && list.size > 1) {
            var foundIdx = -1
            for (step in 1..list.size) {
                val candIdx = ((curIdx + stepDir * step) % list.size + list.size) % list.size
                if (list[candIdx].streamUrl !in deadChannelUrls) {
                    foundIdx = candIdx
                    skippedOffline = (step - 1).coerceAtLeast(0)
                    break
                }
            }
            if (foundIdx >= 0) {
                nextIdx = foundIdx
            }
        }
        val target = list[nextIdx]
        tuneChannel(target)
        zapBannerText = if (skippedOffline > 0) {
            "Skipped $skippedOffline offline • CH ${target.channelNumber.toString().padStart(3, '0')} • ${target.name}"
        } else {
            "CH ${target.channelNumber.toString().padStart(3, '0')}  •  ${target.name}"
        }
    }

    // 1-Click Last Channel recall (instant toggle between current & previous channel)
    fun swapLastChannel() {
        val prev = previousChannel ?: return
        tuneChannel(prev)
        zapBannerText = "Recall CH ${prev.channelNumber.toString().padStart(3, '0')}  •  ${prev.name}"
    }

    // TV Remote 0–9 Number Key Zapping auto-tune after 1.3s pause
    LaunchedEffect(numberZapBuffer) {
        if (numberZapBuffer.isNotEmpty()) {
            delay(1300)
            val num = numberZapBuffer.toIntOrNull()
            numberZapBuffer = ""
            if (num != null) {
                val target = allChannels.find { it.channelNumber == num }
                if (target != null) {
                    tuneChannel(target)
                    zapBannerText = "CH ${target.channelNumber.toString().padStart(3, '0')}  •  ${target.name}"
                } else {
                    zapBannerText = "Channel $num not found"
                }
            }
        }
    }

    // Auto-dismiss transient zapping toast
    LaunchedEffect(zapBannerText) {
        if (zapBannerText != null) {
            delay(1800)
            zapBannerText = null
        }
    }

    // Auto-hide fullscreen Live TV OSD using the user's configured Live TV OSD timeout
    LaunchedEffect(
        isFullscreen,
        fullscreenOsdVisible,
        lastOsdTouchMs,
        showFullscreenDrawer,
        showLiveSettingsSheet,
        showVpnSheet,
        showQualitySheet,
        showAudioSubSheet,
        showAiMenu,
        showAudioEnhanceMenu,
        showSleepMenu,
        showAspectMenu,
        isFailureRecoveryOpen,
        settings.liveTvOsdTimeoutSec
    ) {
        if (isFullscreen && fullscreenOsdVisible &&
            !showFullscreenDrawer && !showLiveSettingsSheet && !showVpnSheet &&
            !showQualitySheet && !showAudioSubSheet && !showAiMenu && !showAudioEnhanceMenu &&
            !showSleepMenu && !showAspectMenu && !isFailureRecoveryOpen
        ) {
            val timeoutMs = settings.liveTvOsdTimeoutSec.coerceIn(3, 15) * 1000L
            delay(timeoutMs)
            if (System.currentTimeMillis() - lastOsdTouchMs >= timeoutMs - 100L) {
                fullscreenOsdVisible = false
            }
        }
    }

    // Back button closes active recovery / VPN / Enhancement / Sleep / Aspect / Settings / Channel drawer first, then exits Live TV fullscreen
    BackHandler(
        enabled = isScreenActive && (
            isFailureRecoveryOpen || showVpnSheet || showAiMenu || showAudioEnhanceMenu ||
                showSleepMenu || showAspectMenu || showAudioSubSheet || showQualitySheet ||
                showLiveSettingsSheet || showSourcesSheet || showFullscreenDrawer || isFullscreen
            )
    ) {
        when {
            isFailureRecoveryOpen -> liveFailureDiagnostic = null
            showVpnSheet -> showVpnSheet = false
            showAiMenu -> showAiMenu = false
            showAudioEnhanceMenu -> showAudioEnhanceMenu = false
            showSleepMenu -> showSleepMenu = false
            showAspectMenu -> showAspectMenu = false
            showAudioSubSheet -> showAudioSubSheet = false
            showQualitySheet -> showQualitySheet = false
            showLiveSettingsSheet -> showLiveSettingsSheet = false
            showSourcesSheet -> showSourcesSheet = false
            showFullscreenDrawer -> showFullscreenDrawer = false
            isFullscreen -> onToggleFullscreen(false)
        }
    }

    // Whether Live TV video should actively stream right now (respects tab visibility, OS foreground/PiP & Mini-Preview setting)
    val shouldPlayLive = isScreenActive && (isAppInForeground || isOsPipMode) && (isFullscreen || settings.liveTvMiniPreviewEnabled)
    val hasActiveChannel = activeChannel != null
    val shouldAcquireLivePlayer = hasActiveChannel && shouldPlayLive

    // Prune stale EPG programmes whenever Live TV becomes active so long sessions stay memory-lean
    LaunchedEffect(isScreenActive) {
        if (isScreenActive) {
            WorkspaceSessionCache.pruneExpiredEpg()
        }
    }

    // Automatically switch Live TV session to SW decoder if HW MediaCodec fails on current channel
    var forceLiveSoftwareFallback by remember(activeChannel?.id) { mutableStateOf(false) }

    val livePoolConfig = remember(
        settings.liveTvBufferProfileId,
        settings.liveTvTimeshiftMinutes,
        settings.liveTvDecoderPriorityId,
        forceLiveSoftwareFallback
    ) {
        LivePlayerPoolConfig.from(
            profile = settings.liveTvBufferProfile,
            timeshiftMinutes = settings.liveTvTimeshiftMinutes,
            decoderPriority = settings.liveTvDecoderPriority,
            forceSoftwareFallback = forceLiveSoftwareFallback
        )
    }

    // Acquire pooled ExoPlayer inside DisposableEffect (never inside remember) so abandoned compositions cannot leak checkouts
    var livePlayerState by remember { mutableStateOf<ExoPlayer?>(null) }
    DisposableEffect(shouldAcquireLivePlayer, livePoolConfig) {
        if (!shouldAcquireLivePlayer) {
            livePlayerState = null
            return@DisposableEffect onDispose {}
        }
        val acquired = ExoPlayerPool.acquireLivePlayer(context.applicationContext, livePoolConfig).apply {
            StreamQualityController.applyQualityCap(this, settings.streamQualityCap)
            runCatching { volume = if (isMuted) 0f else 1f }
        }
        livePlayerState = acquired
        onDispose {
            if (livePlayerState === acquired) livePlayerState = null
            ExoPlayerPool.releaseOrParkLivePlayer(acquired, keepWarm = isAppInForeground)
        }
    }
    val livePlayer: ExoPlayer? = livePlayerState

    // Hot-swap Live TV channel streams on the pooled ExoPlayer instance; re-prepares automatically when VPN tunnel route changes
    LaunchedEffect(livePlayer, activeChannel?.id, settings.liveTvUserAgentId, reconnectTick, vpnTunnelRevision) {
        val player = livePlayer ?: return@LaunchedEffect
        val ch = activeChannel ?: return@LaunchedEffect
        liveFailureDiagnostic = null
        failedChannelForDiagnostic = null
        val headers = ch.headers.toMutableMap()
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            headers["User-Agent"] = settings.liveTvUserAgent.userAgentValue
        }
        ExoPlayerPool.updateLiveHeaders(headers)
        runCatching {
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(MediaItem.fromUri(Uri.parse(ch.streamUrl.trim())))
            player.prepare()
            player.playWhenReady = shouldPlayLive
        }.onFailure {
            zapBannerText = "Unable to open ${ch.name}"
        }
    }

    // Sync playWhenReady when visibility or Mini-Preview changes
    LaunchedEffect(livePlayer, shouldPlayLive) {
        runCatching { livePlayer?.playWhenReady = shouldPlayLive }
    }

    LaunchedEffect(livePlayer, isMuted) {
        runCatching { livePlayer?.volume = if (isMuted) 0f else 1f }
    }

    // Event-driven playback state (0ms polling in LiveTvScreen root so LiveVideoSurface never recomposes!)
    var isBuffering by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var liveVideoWidthPx by remember { mutableIntStateOf(16) }
    var liveVideoHeightPx by remember { mutableIntStateOf(9) }
    var liveAudioSessionId by remember { mutableIntStateOf(0) }
    var liveTracksRevision by remember { mutableIntStateOf(0) }
    var streamTechBadge by remember { mutableStateOf("") }
    var aspectFrameRef by remember { mutableStateOf<AspectRatioFrameLayout?>(null) }
    var aiSurfaceRef by remember { mutableStateOf<AiEnhanceVideoView?>(null) }

    LaunchedEffect(livePlayer, liveVideoWidthPx, liveVideoHeightPx, isPlaying, isFullscreen) {
        if (isFullscreen && livePlayer != null) {
            onLivePipTelemetry(livePlayer, liveVideoWidthPx, liveVideoHeightPx, isPlaying)
        } else {
            onLivePipTelemetry(null, 16, 9, false)
        }
    }
    DisposableEffect(Unit) {
        onDispose { onLivePipTelemetry(null, 16, 9, false) }
    }

    LaunchedEffect(activeChannel?.id, activeChannel?.name, activeChannel?.groupTitle) {
        val ch = activeChannel
        if (ch != null) {
            AudioAiEngine.setContextHint(CentralPlayerFlavor.LIVE_TV, "${ch.name} ${ch.groupTitle}")
        }
    }

    // Keep Android TV screen awake while Live TV is actively playing + apply native AudioEffect DSP
    KeepScreenOnEffect(keepOn = isScreenActive && isPlaying)
    // Attach speaker-safe AudioEffect DSP (AI Auto, Pure Hi-Fi, Cinema Surround, Vocal Clarity, Deep Bass Pro, Night Dynamic + Boost dB) to Live TV audio
    AudioEnhancerEffect(
        audioSessionId = liveAudioSessionId,
        mode = settings.audioEnhanceMode,
        boostDb = settings.audioBoostDb,
        normalizeLoudness = settings.audioLoudnessNormEnabled
    )

    // Sync initial state cleanly when player changes or playback is paused
    LaunchedEffect(livePlayer, shouldPlayLive) {
        if (livePlayer == null || !shouldPlayLive) {
            isBuffering = false
            isPlaying = false
            return@LaunchedEffect
        }
        runCatching {
            isPlaying = livePlayer.isPlaying
            isBuffering = livePlayer.playbackState == Player.STATE_BUFFERING
            liveAudioSessionId = livePlayer.audioSessionId
        }
    }

    // Customizable stream load / buffering stall watchdog using user's Load Check Timeout & Auto-Retry limits
    LaunchedEffect(
        livePlayer,
        activeChannel?.id,
        shouldPlayLive,
        isBuffering,
        isPlaying,
        isFailureRecoveryOpen,
        reconnectTick,
        settings.liveTvLoadTimeoutSec,
        settings.liveTvMaxAutoRetries,
        settings.liveTvAutoRetryDelaySec,
        settings.liveTvAutoReconnect
    ) {
        val player = livePlayer ?: return@LaunchedEffect
        val loadingCh = activeChannel ?: return@LaunchedEffect
        if (!shouldPlayLive || !isBuffering || isPlaying || isFailureRecoveryOpen) return@LaunchedEffect
        val timeoutSec = settings.liveTvLoadTimeoutSec.coerceIn(5, 30)
        delay(timeoutSec * 1000L)
        if (activeChannel?.id != loadingCh.id || !shouldPlayLive || isPlaying || !isBuffering || isFailureRecoveryOpen) {
            return@LaunchedEffect
        }
        val maxRetries = if (settings.liveTvAutoReconnect) settings.liveTvMaxAutoRetries.coerceIn(0, 5) else 0
        val retryDelayMs = settings.liveTvAutoRetryDelaySec.coerceIn(1, 8) * 1000L
        if (channelFailCount < maxRetries) {
            channelFailCount++
            zapBannerText = "Loading timed out (${timeoutSec}s) — retrying ($channelFailCount/$maxRetries)..."
            delay(retryDelayMs)
            if (activeChannel?.id == loadingCh.id && shouldPlayLive && !isPlaying) {
                reconnectTick++
            }
        } else {
            runCatching { player.stop() }
            isBuffering = false
            liveFailureDiagnostic = BrowserVpnManager.StreamFailureDiagnostic(
                kind = BrowserVpnManager.StreamFailureKind.NETWORK_TIMEOUT_OR_DROP,
                httpStatusCode = null,
                headline = "Stream Timed Out (${timeoutSec}s)",
                detail = "Channel did not load within ${timeoutSec}s. Retry directly, go Back, or switch ShreeVPN relay.",
                shouldOfferVpnBypass = true
            )
            failedChannelForDiagnostic = loadingCh
            zapBannerText = "${loadingCh.name}: Stream timed out"
        }
    }

    // Helper for smooth Timeshift relative seeking & GO LIVE catch-up (guarded against release transitions)
    fun seekLiveRelative(deltaMs: Long) {
        val player = livePlayer ?: return
        runCatching {
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val target = if (dur > 0L) {
                (player.currentPosition + deltaMs).coerceIn(0L, dur)
            } else {
                (player.currentPosition + deltaMs).coerceAtLeast(0L)
            }
            player.seekTo(target)
            val sec = (deltaMs / 1000L).toInt()
            zapBannerText = if (sec < 0) "Rewind ${sec}s" else "Forward +${sec}s"
        }
    }

    fun goLiveNow() {
        val player = livePlayer ?: return
        runCatching {
            if (player.isCurrentMediaItemLive) {
                player.seekToDefaultPosition()
            } else {
                val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                if (dur != null) player.seekTo(dur)
            }
            player.play()
            zapBannerText = "● Back to LIVE"
        }
    }

    fun refreshLiveTechBadge(player: ExoPlayer) {
        val vf = runCatching { player.videoFormat }.getOrNull()
        streamTechBadge = if (vf != null && vf.height > 0) {
            val res = if (vf.height >= 2100) "4K" else "${vf.height}p"
            val fps = if (vf.frameRate > 1f) " • ${vf.frameRate.toInt()}fps" else ""
            val codec = when {
                vf.sampleMimeType?.contains("hevc", ignoreCase = true) == true -> " • HEVC"
                vf.sampleMimeType?.contains("av01", ignoreCase = true) == true -> " • AV1"
                vf.sampleMimeType?.contains("avc", ignoreCase = true) == true -> " • H.264"
                else -> ""
            }
            "$res$fps$codec"
        } else {
            ""
        }
    }

    DisposableEffect(
        livePlayer,
        aspectFrameRef,
        aiSurfaceRef,
        settings.liveTvAutoReconnect,
        settings.liveTvMaxAutoRetries,
        settings.liveTvAutoRetryDelaySec
    ) {
        val player = livePlayer ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    liveVideoWidthPx = videoSize.width
                    liveVideoHeightPx = videoSize.height
                    val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                    aspectFrameRef?.setAspectRatio(ratio)
                    aiSurfaceRef?.updateVideoDimensions(videoSize.width, videoSize.height)
                    refreshLiveTechBadge(player)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    liveAudioSessionId = runCatching { player.audioSessionId }.getOrDefault(liveAudioSessionId)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                // Bump track revision so anchored Audio/CC and Quality popovers immediately display parsed live tracks.
                liveTracksRevision++
                refreshLiveTechBadge(player)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId > 0) {
                    liveAudioSessionId = audioSessionId
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    channelFailCount = 0
                    liveFailureDiagnostic = null
                    failedChannelForDiagnostic = null
                    liveAudioSessionId = runCatching { player.audioSessionId }.getOrDefault(liveAudioSessionId)
                    refreshLiveTechBadge(player)
                    val liveUrl = activeChannel?.streamUrl
                    if (liveUrl != null) {
                        if (tuneStartElapsedMs > 0L) {
                            val latency = (SystemClock.elapsedRealtime() - tuneStartElapsedMs).toInt().coerceIn(20, 60_000)
                            val updatedLat = channelLatencyMs + (liveUrl to latency)
                            channelLatencyMs = if (updatedLat.size > 150) {
                                updatedLat.entries.drop(updatedLat.size - 150).associate { it.key to it.value }
                            } else {
                                updatedLat
                            }
                            tuneStartElapsedMs = 0L
                        }
                        if (liveUrl in deadChannelUrls) {
                            deadChannelUrls = deadChannelUrls - liveUrl
                        }
                    }
                }
            }

            // Classify stream errors: auto-fallback to SW on decoder failures, rotate proxy relays, or reconnect transient drops
            override fun onPlayerError(error: PlaybackException) {
                val failing = activeChannel
                if (shouldPlayLive && failing != null) {
                    // Automatically drop to software MediaCodec + FFmpeg if HW decoder or GL pass fails
                    if (DeviceHardwareCapabilities.isDecoderOrVideoProcessingError(error) &&
                        !forceLiveSoftwareFallback &&
                        settings.liveTvDecoderPriority != DecoderPriority.SW_FALLBACK
                    ) {
                        if (DeviceHardwareCapabilities.isVideoProcessingError(error) && settings.aiEnhanceEnabled) {
                            onUpdateSettings(settings.copy(aiEnhanceEnabled = false))
                        }
                        forceLiveSoftwareFallback = true
                        liveFailureDiagnostic = null
                        failedChannelForDiagnostic = null
                        zapBannerText = "${failing.name}: Switched to software decoder fallback"
                        return
                    }
                    val maxRetries = settings.liveTvMaxAutoRetries.coerceIn(0, 5)
                    val retryDelayMs = settings.liveTvAutoRetryDelaySec.coerceIn(1, 8) * 1000L
                    val diag = BrowserVpnManager.classifyPlaybackFailure(
                        error = error,
                        vpnEnabled = settings.browserVpnEnabled,
                        activeNode = BrowserVpnManager.activeRelayNode
                    )

                    // 1. Proxy / relay stall while in Auto-Country VPN -> rotate relay node automatically first
                    if (diag.kind == BrowserVpnManager.StreamFailureKind.PROXY_OR_TUNNEL_ERROR &&
                        settings.browserVpnEnabled &&
                        settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY &&
                        channelFailCount < maxRetries.coerceAtLeast(1)
                    ) {
                        channelFailCount++
                        val switched = BrowserVpnManager.failoverAndReconnect(context, settings, showToast = false)
                        if (switched != null) {
                            zapBannerText = "Relay stalled — switching to ${switched.flag} ${switched.countryName}..."
                            return
                        }
                    }

                    // 2. Definitive Geo-Block / HTTP 403 / 451 -> surface 1-click ShreeVPN bypass card immediately
                    if (diag.kind == BrowserVpnManager.StreamFailureKind.GEO_OR_ACCESS_BLOCKED) {
                        liveFailureDiagnostic = diag
                        failedChannelForDiagnostic = failing
                        zapBannerText = diag.headline
                        return
                    }

                    // 3. Transient network drops -> bounded auto-reconnect using user's retry count & delay, then surface recovery
                    if (settings.liveTvAutoReconnect && channelFailCount < maxRetries) {
                        channelFailCount++
                        val failingId = failing.id
                        zapBannerText = "Stream interrupted — reconnecting ($channelFailCount/$maxRetries)..."
                        scope.launch {
                            delay(retryDelayMs)
                            if (activeChannel?.id == failingId && shouldPlayLive) {
                                reconnectTick++
                            }
                        }
                    } else {
                        val updatedDead = deadChannelUrls + failing.streamUrl
                        deadChannelUrls = if (updatedDead.size > 200) {
                            updatedDead.drop(updatedDead.size - 200).toSet()
                        } else {
                            updatedDead
                        }
                        liveFailureDiagnostic = diag
                        failedChannelForDiagnostic = failing
                        if (isFullscreen && filteredChannels.size > 1 && !diag.shouldOfferVpnBypass) {
                            zapBannerText = "${failing.name} offline — skipping next..."
                            scope.launch {
                                delay(1400)
                                if (activeChannel?.id == failing.id) {
                                    zapChannel(+1)
                                }
                            }
                        } else {
                            zapBannerText = "${failing.name}: ${diag.headline}"
                        }
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose { runCatching { player.removeListener(listener) } }
    }

    // Live TV Sleep Timer background countdown (pauses playback & exits fullscreen smoothly when done)
    LaunchedEffect(sleepTimerEndMs, livePlayer) {
        if (sleepTimerEndMs <= 0L) return@LaunchedEffect
        while (sleepTimerEndMs > 0L) {
            val remMs = sleepTimerEndMs - System.currentTimeMillis()
            if (remMs <= 0L) {
                sleepTimerMinutes = 0
                sleepTimerEndMs = 0L
                sleepRemainingMin = 0
                runCatching { livePlayer?.pause() }
                onToggleFullscreen(false)
                zapBannerText = "Sleep Timer finished — playback paused"
                break
            }
            sleepRemainingMin = ((remMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            delay(15_000)
        }
    }

    // Re-bind GPU GLSL video surface cleanly whenever livePlayer changes
    LaunchedEffect(livePlayer, aiSurfaceRef) {
        aiSurfaceRef?.attachPlayer(livePlayer)
    }

    // Instant <1ms GPU GLSL shader update + automatic SurfaceView downgrade callback on GL failure
    LaunchedEffect(
        settings.aiEnhanceEnabled,
        settings.aiEnhanceModeId,
        settings.aiEnhanceStrength,
        splitCompareEnabled,
        aiSurfaceRef,
        settings
    ) {
        aiSurfaceRef?.onGlFallbackToDirect = {
            if (settings.aiEnhanceEnabled) {
                onUpdateSettings(settings.copy(aiEnhanceEnabled = false))
            }
        }
        aiSurfaceRef?.setEnhanceMode(settings.effectiveAiEnhanceMode)
        aiSurfaceRef?.setEnhanceStrength(settings.aiEnhanceStrength)
        aiSurfaceRef?.setSplitCompare(splitCompareEnabled)
    }

    // Apply streaming quality cap live to the active Live TV stream without restarting player
    LaunchedEffect(livePlayer, settings.streamQualityCapId) {
        livePlayer?.let { StreamQualityController.applyQualityCap(it, settings.streamQualityCap) }
    }

    // Single persistent GPU GLSL surface preserved across Fullscreen <-> Preview and UI Layout switches
    val persistentVideoSurface = remember {
        movableContentOf<LiveVideoSurfaceArgs> { args ->
            LiveVideoSurface(
                player = args.player,
                resizeMode = args.resizeMode,
                aiEnhanceMode = args.aiEnhanceMode,
                aiEnhanceStrength = args.aiEnhanceStrength,
                splitCompare = args.splitCompare,
                onRefsReady = { af, glView ->
                    aspectFrameRef = af
                    aiSurfaceRef = glView
                },
                modifier = args.modifier
            )
        }
    }

    // 1. FULLSCREEN LIVE TV CINEMA ZAPPING MODE
    val fullscreenChannel = activeChannel
    if (isFullscreen && fullscreenChannel != null) {
        val ch = fullscreenChannel
        val (nowProg, nextProg) = resolveNowNext(ch)
        val isFav = ch.streamUrl in favorites
        val fullscreenRootRequester = remember { FocusRequester() }
        val fullscreenPlayRequester = remember { FocusRequester() }
        // Shared anchor registry + per-button focus requesters so every Live TV submenu rolls up directly above its trigger pill.
        val liveAnchorRegistry = rememberPopoverAnchorRegistry()
        val liveChannelsBtnFocus = remember { FocusRequester() }
        val liveAudioBtnFocus = remember { FocusRequester() }
        val liveAiBtnFocus = remember { FocusRequester() }
        val liveAudioEnhanceBtnFocus = remember { FocusRequester() }
        val liveQualityBtnFocus = remember { FocusRequester() }
        val liveAspectBtnFocus = remember { FocusRequester() }
        val liveSleepBtnFocus = remember { FocusRequester() }
        val liveSettingsBtnFocus = remember { FocusRequester() }
        var lastLiveTriggerKey by remember { mutableStateOf<String?>(null) }

        val hasAnySubmenu = showFullscreenDrawer || showLiveSettingsSheet || showVpnSheet || showQualitySheet ||
            showAudioSubSheet || showAiMenu || showAudioEnhanceMenu || showSleepMenu || showAspectMenu || isFailureRecoveryOpen
        val fullscreenIdleFocus = !fullscreenOsdVisible && !hasAnySubmenu

        // Keep TV D-Pad focus naturally anchored on the fullscreen surface whenever OSD/drawers hide.
        TvModalFocusAnchor(
            focusRequester = fullscreenRootRequester,
            enabled = fullscreenIdleFocus,
            keys = arrayOf(isFullscreen, fullscreenOsdVisible, hasAnySubmenu)
        )
        // Restore D-Pad focus directly to the exact trigger pill when a submenu closes, or to Play/Pause on fresh OSD reveal.
        val osdReturnRequester = when (lastLiveTriggerKey) {
            "live_channels" -> liveChannelsBtnFocus
            "live_audio_sub" -> liveAudioBtnFocus
            "live_ai" -> liveAiBtnFocus
            "live_audio_enhance" -> liveAudioEnhanceBtnFocus
            "live_quality" -> liveQualityBtnFocus
            "live_aspect" -> liveAspectBtnFocus
            "live_sleep" -> liveSleepBtnFocus
            "live_settings" -> liveSettingsBtnFocus
            else -> fullscreenPlayRequester
        }
        LaunchedEffect(fullscreenOsdVisible) {
            if (!fullscreenOsdVisible) lastLiveTriggerKey = null
        }
        TvModalFocusAnchor(
            focusRequester = osdReturnRequester,
            enabled = fullscreenOsdVisible && !hasAnySubmenu,
            keys = arrayOf(fullscreenOsdVisible, hasAnySubmenu, lastLiveTriggerKey)
        )

        // Helper ensuring only one Live TV submenu is open at a time and recording the exact trigger pill for focus return.
        fun closeAllLiveSubmenus() {
            showFullscreenDrawer = false
            showAudioSubSheet = false
            showAiMenu = false
            showAudioEnhanceMenu = false
            showQualitySheet = false
            showSleepMenu = false
            showAspectMenu = false
            showLiveSettingsSheet = false
            showVpnSheet = false
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .popoverAnchorHost(liveAnchorRegistry)
                .background(Color.Black)
                .pointerInput(hasAnySubmenu) {
                    detectTapGestures {
                        if (hasAnySubmenu) {
                            closeAllLiveSubmenus()
                        } else {
                            fullscreenOsdVisible = !fullscreenOsdVisible
                            lastOsdTouchMs = System.currentTimeMillis()
                        }
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    // Always honor hardware ChannelUp/Down, MediaPlayPause, Rewind, FastForward, and 0-9 Number Zapping
                    val digitChar = when (event.key) {
                        Key.Zero, Key.NumPad0 -> '0'
                        Key.One, Key.NumPad1 -> '1'
                        Key.Two, Key.NumPad2 -> '2'
                        Key.Three, Key.NumPad3 -> '3'
                        Key.Four, Key.NumPad4 -> '4'
                        Key.Five, Key.NumPad5 -> '5'
                        Key.Six, Key.NumPad6 -> '6'
                        Key.Seven, Key.NumPad7 -> '7'
                        Key.Eight, Key.NumPad8 -> '8'
                        Key.Nine, Key.NumPad9 -> '9'
                        else -> null
                    }
                    if (digitChar != null && !showLiveSettingsSheet && !showSourcesSheet) {
                        numberZapBuffer = (numberZapBuffer + digitChar).takeLast(4)
                        return@onPreviewKeyEvent true
                    }
                    // Execute any user-configured Live TV remote action cleanly without affecting modal sheets
                    fun dispatchLiveRemoteAction(action: LiveTvRemoteAction): Boolean {
                        return when (action) {
                            LiveTvRemoteAction.CHANNEL_UP -> { zapChannel(-1); true }
                            LiveTvRemoteAction.CHANNEL_DOWN -> { zapChannel(+1); true }
                            LiveTvRemoteAction.PLAY_PAUSE -> {
                                livePlayer?.let { if (it.isPlaying) it.pause() else it.play() }
                                lastOsdTouchMs = System.currentTimeMillis()
                                true
                            }
                            LiveTvRemoteAction.TIMESHIFT_BACK -> {
                                seekLiveRelative(-10_000L)
                                lastOsdTouchMs = System.currentTimeMillis()
                                true
                            }
                            LiveTvRemoteAction.TIMESHIFT_FORWARD -> {
                                seekLiveRelative(+10_000L)
                                lastOsdTouchMs = System.currentTimeMillis()
                                true
                            }
                            LiveTvRemoteAction.OPEN_GUIDE -> {
                                showFullscreenDrawer = true
                                lastOsdTouchMs = System.currentTimeMillis()
                                true
                            }
                            LiveTvRemoteAction.OPEN_EPG -> {
                                fullscreenOsdVisible = true
                                lastOsdTouchMs = System.currentTimeMillis()
                                true
                            }
                            LiveTvRemoteAction.SHOW_OSD -> {
                                fullscreenOsdVisible = true
                                lastOsdTouchMs = System.currentTimeMillis()
                                true
                            }
                            LiveTvRemoteAction.TOGGLE_FAVORITE -> {
                                toggleFavorite(ch)
                                true
                            }
                            LiveTvRemoteAction.RELOAD_STREAM -> {
                                channelFailCount = 0
                                reconnectTick++
                                zapBannerText = "Reloading ${ch.name}..."
                                true
                            }
                            LiveTvRemoteAction.SYSTEM_PIP -> {
                                if (supportsSystemPip) onEnterOsPip()
                                true
                            }
                            LiveTvRemoteAction.NONE -> true
                        }
                    }

                    when (event.key) {
                        Key.ChannelUp -> return@onPreviewKeyEvent dispatchLiveRemoteAction(settings.liveKeyChannelUp)
                        Key.ChannelDown -> return@onPreviewKeyEvent dispatchLiveRemoteAction(settings.liveKeyChannelDown)
                        Key.MediaPlayPause -> return@onPreviewKeyEvent dispatchLiveRemoteAction(settings.liveKeyPlayPause)
                        Key.MediaRewind -> return@onPreviewKeyEvent dispatchLiveRemoteAction(settings.liveKeyRewind)
                        Key.MediaFastForward -> return@onPreviewKeyEvent dispatchLiveRemoteAction(settings.liveKeyFastForward)
                        else -> Unit
                    }
                    if (!hasAnySubmenu && !fullscreenOsdVisible) {
                        when (event.key) {
                            Key.DirectionUp -> dispatchLiveRemoteAction(settings.liveKeyUp)
                            Key.DirectionDown -> dispatchLiveRemoteAction(settings.liveKeyDown)
                            Key.DirectionLeft -> dispatchLiveRemoteAction(settings.liveKeyLeft)
                            Key.DirectionRight -> dispatchLiveRemoteAction(settings.liveKeyRight)
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> dispatchLiveRemoteAction(settings.liveKeyOk)
                            Key.Menu, Key.Info -> dispatchLiveRemoteAction(settings.liveKeyMenu)
                            else -> false
                        }
                    } else {
                        lastOsdTouchMs = System.currentTimeMillis()
                        false
                    }
                }
        ) {
            // Dedicated idle fullscreen D-Pad anchor (disabled whenever OSD or any sheet/drawer is visible)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(fullscreenRootRequester)
                    .focusProperties { canFocus = fullscreenIdleFocus }
                    .focusable()
            )
            if (livePlayer != null) {
                persistentVideoSurface(
                    LiveVideoSurfaceArgs(
                        player = livePlayer,
                        resizeMode = resizeMode,
                        aiEnhanceMode = settings.effectiveAiEnhanceMode,
                        aiEnhanceStrength = settings.aiEnhanceStrength,
                        splitCompare = splitCompareEnabled,
                        modifier = Modifier.fillMaxSize()
                    )
                )
            }

            // Floating Split-Compare labels when Before | After comparison is active
            if (splitCompareEnabled) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = metrics.scaledDp(68f)),
                    horizontalArrangement = Arrangement.spacedBy(metrics.scaledDp(24f))
                ) {
                    Text(
                        text = "ORIGINAL",
                        color = Color.White,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(Color(0xA6000000))
                            .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
                    )
                    Text(
                        text = settings.effectiveAiEnhanceMode.shortLabel.uppercase(),
                        color = palette.accent,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(Color(0xA6000000))
                            .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
                    )
                }
            }

            if (!isOsPipMode && settings.showLivePlayerStats && livePlayer != null) {
                LivePlayerStatsHud(
                    visible = true,
                    player = livePlayer,
                    streamUri = ch.streamUrl,
                    decoderPriority = if (forceLiveSoftwareFallback) DecoderPriority.SW_FALLBACK else settings.liveTvDecoderPriority,
                    palette = palette,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = metrics.gapMd, start = metrics.gapMd)
                        .zIndex(14f)
                )
            }

            // TV Remote 0–9 Number Key Zapping floating badge with live channel name preview
            if (numberZapBuffer.isNotEmpty()) {
                val previewMatch = numberZapBuffer.toIntOrNull()?.let { n ->
                    allChannels.find { it.channelNumber == n }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = metrics.scaledDp(24f), end = metrics.scaledDp(28f))
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(Color(0xE6081417))
                        .border(metrics.hairlineWidth, palette.accent, RoundedCornerShape(metrics.radiusLg))
                        .padding(horizontal = metrics.scaledDp(20f), vertical = metrics.gapMd),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(2f))
                ) {
                    Text(
                        text = "CH $numberZapBuffer",
                        color = palette.accent,
                        fontSize = metrics.heroTitleSp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = metrics.scaledSp(2f)
                    )
                    if (previewMatch != null) {
                        Text(
                            text = previewMatch.name,
                            color = Color.White,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Center buffering / channel zap toast
            if (isBuffering || zapBannerText != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0xB8000000), RoundedCornerShape(metrics.scaledDp(24f)))
                        .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(metrics.scaledDp(24f)))
                        .padding(horizontal = metrics.scaledDp(22f), vertical = metrics.gapMd)
                ) {
                    Text(
                        text = zapBannerText ?: "Tuning ${ch.name}...",
                        color = palette.accent,
                        fontSize = metrics.headingSp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Isolated Fullscreen Live TV Controls Overlay (hidden cleanly in OS Android PiP mode)
            LiveTvFullscreenControlsOverlay(
                visible = fullscreenOsdVisible && !isOsPipMode,
                player = livePlayer,
                channel = ch,
                nowProg = nowProg,
                nextProg = nextProg,
                isPlaying = isPlaying,
                isFav = isFav,
                isMuted = isMuted,
                resizeMode = resizeMode,
                sleepTimerMinutes = sleepTimerMinutes,
                sleepRemainingMin = sleepRemainingMin,
                hasPreviousChannel = previousChannel != null,
                showFullscreenDrawer = showFullscreenDrawer,
                showAudioSubSheet = showAudioSubSheet,
                showAiMenu = showAiMenu,
                showAudioEnhanceMenu = showAudioEnhanceMenu,
                showQualitySheet = showQualitySheet,
                showSleepMenu = showSleepMenu,
                showAspectMenu = showAspectMenu,
                showLiveSettingsSheet = showLiveSettingsSheet,
                showVpnSheet = showVpnSheet,
                splitCompareEnabled = splitCompareEnabled,
                settings = settings,
                palette = palette,
                playPauseFocusRequester = fullscreenPlayRequester,
                anchorRegistry = liveAnchorRegistry,
                channelsButtonFocus = liveChannelsBtnFocus,
                audioSubButtonFocus = liveAudioBtnFocus,
                aiButtonFocus = liveAiBtnFocus,
                audioEnhanceButtonFocus = liveAudioEnhanceBtnFocus,
                qualityButtonFocus = liveQualityBtnFocus,
                aspectButtonFocus = liveAspectBtnFocus,
                sleepButtonFocus = liveSleepBtnFocus,
                settingsButtonFocus = liveSettingsBtnFocus,
                onTouchOsd = { lastOsdTouchMs = System.currentTimeMillis() },
                onHideOsd = { fullscreenOsdVisible = false },
                onExitFullscreen = { onToggleFullscreen(false) },
                onToggleSleepMenu = {
                    val open = !showSleepMenu
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_sleep"
                    showSleepMenu = open
                },
                onSelectSleepTimerMin = { mins ->
                    selectSleepTimer(mins)
                    showSleepMenu = false
                },
                onDismissSleepMenu = { showSleepMenu = false },
                onSwapLastChannel = { swapLastChannel() },
                onZapChannel = { delta -> zapChannel(delta) },
                onSeekTo = { target -> livePlayer?.seekTo(target) },
                onSeekRelative = { delta -> seekLiveRelative(delta) },
                onGoLive = { goLiveNow() },
                onToggleDrawer = {
                    val open = !showFullscreenDrawer
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_channels"
                    showFullscreenDrawer = open
                },
                onToggleFavorite = { toggleFavorite(ch) },
                onToggleMute = { isMuted = !isMuted },
                onToggleAudioSub = {
                    val open = !showAudioSubSheet
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_audio_sub"
                    showAudioSubSheet = open
                },
                onToggleAiMenu = {
                    val open = !showAiMenu
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_ai"
                    showAiMenu = open
                },
                onToggleAudioEnhanceMenu = {
                    val open = !showAudioEnhanceMenu
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_audio_enhance"
                    showAudioEnhanceMenu = open
                },
                onToggleQualitySheet = {
                    val open = !showQualitySheet
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_quality"
                    showQualitySheet = open
                },
                onToggleAspectMenu = {
                    val open = !showAspectMenu
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_aspect"
                    showAspectMenu = open
                },
                onSelectResizeMode = { mode ->
                    resizeMode = mode
                    showAspectMenu = false
                },
                onDismissAspectMenu = { showAspectMenu = false },
                onToggleLiveSettings = {
                    val open = !showLiveSettingsSheet
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_settings"
                    showLiveSettingsSheet = open
                },
                onOpenVpn = {
                    val open = !showVpnSheet
                    closeAllLiveSubmenus()
                    showVpnSheet = open
                },
                onSelectAiMode = { mode ->
                    onUpdateSettings(
                        settings.copy(
                            aiEnhanceEnabled = mode != AiEnhanceMode.OFF,
                            aiEnhanceModeId = mode.id
                        )
                    )
                    zapBannerText = "Video Enhancement: ${mode.label}"
                },
                onSelectAiStrength = { lvl ->
                    onUpdateSettings(settings.copy(aiEnhanceStrength = lvl))
                },
                onToggleSplitCompare = { splitCompareEnabled = !splitCompareEnabled },
                onToggleDialogueBoost = {
                    val next = !settings.dialogueBoostEnabled
                    onUpdateSettings(settings.copy(dialogueBoostEnabled = next))
                    zapBannerText = if (next) "Voice Boost ON" else "Voice Boost OFF"
                },
                onSelectAudioEnhanceMode = { mode ->
                    onUpdateSettings(
                        settings.copy(
                            audioEnhanceModeId = mode.id,
                            dialogueBoostEnabled = mode == AudioEnhanceMode.VOICE_CLARITY
                        )
                    )
                    zapBannerText = "Audio Enhancer: ${mode.label}"
                },
                onSelectAudioBoostDb = { db ->
                    onUpdateSettings(settings.copy(audioBoostDb = db))
                    zapBannerText = if (db == 0) "Volume Boost: 0 dB" else "Volume Boost: +${db} dB"
                },
                onDismissAiMenu = { showAiMenu = false },
                onDismissAudioEnhanceMenu = { showAudioEnhanceMenu = false }
            )

            // Floating Quick Channel Switcher Drawer over Live Fullscreen (Dialog-trapped for leak-proof TV D-Pad focus)
            if (showFullscreenDrawer) {
                LiveTvFullscreenChannelDrawer(
                    selectedCategory = selectedCategory,
                    filteredChannels = filteredChannels,
                    recentChannels = recentChannels,
                    activeChannel = activeChannel,
                    favorites = favorites,
                    palette = palette,
                    resolveNowNext = ::resolveNowNext,
                    onSelectChannel = { selected ->
                        tuneChannel(selected)
                        showFullscreenDrawer = false
                        zapBannerText = "CH ${selected.channelNumber.toString().padStart(3, '0')}  •  ${selected.name}"
                    },
                    onToggleFavorite = ::toggleFavorite,
                    onDismiss = { showFullscreenDrawer = false }
                )
            }

            // LIVE TV AUDIO & SUBTITLE TRACK PICKER — Rolls up directly above the clicked Audio/CC pill!
            if (livePlayer != null) {
                LiveAudioSubtitleSheet(
                    visible = showAudioSubSheet,
                    player = livePlayer,
                    tracksRevision = liveTracksRevision,
                    palette = palette,
                    anchorRegistry = liveAnchorRegistry,
                    anchorKey = "live_audio_sub",
                    onTrackPicked = { msg ->
                        zapBannerText = msg
                        showAudioSubSheet = false
                    },
                    onClose = { showAudioSubSheet = false }
                )
            }

            // LIVE TV STREAMING QUALITY POPOVER — Rolls up directly above the clicked Quality pill!
            if (livePlayer != null) {
                StreamQualitySheet(
                    player = livePlayer,
                    currentCap = settings.streamQualityCap,
                    palette = palette,
                    visible = showQualitySheet,
                    anchorRegistry = liveAnchorRegistry,
                    anchorKey = "live_quality",
                    tracksRevision = liveTracksRevision,
                    onSelectCap = { cap ->
                        StreamQualityController.applyQualityCap(livePlayer, cap)
                        onUpdateSettings(settings.copy(streamQualityCapId = cap.id))
                        zapBannerText = "Live Quality: ${cap.label}"
                        showQualitySheet = false
                    },
                    onSelectExactTrack = { tr ->
                        StreamQualityController.selectExactVideoTrack(livePlayer, tr.groupIndex, tr.trackIndex)
                        zapBannerText = "Locked Live Quality: ${tr.height}p"
                        showQualitySheet = false
                    },
                    onClose = { showQualitySheet = false }
                )
            }

            // LIVE TV CUSTOM SETTINGS POPOVER — Rolls up directly above the clicked Settings gear pill!
            LiveTvSettingsDrawer(
                visible = showLiveSettingsSheet,
                settings = settings,
                palette = palette,
                anchorRegistry = liveAnchorRegistry,
                anchorKey = "live_settings",
                onUpdateSettings = { updated ->
                    onUpdateSettings(updated)
                    zapBannerText = "Live TV Settings Applied"
                },
                onOpenVpn = {
                    showLiveSettingsSheet = false
                    showVpnSheet = true
                },
                onClose = { showLiveSettingsSheet = false }
            )

            // Focus-trapped TV Dialog shown when channel playback fails or hits geo-blocks
            val fsDiag = liveFailureDiagnostic
            if (isFailureRecoveryOpen && fsDiag != null && !showFullscreenDrawer && !showLiveSettingsSheet && !showQualitySheet && !showAudioSubSheet && !showAiMenu && !showAudioEnhanceMenu) {
                LiveTvGeoBypassRecoveryCard(
                    diagnostic = fsDiag,
                    channelName = ch.name,
                    settings = settings,
                    palette = palette,
                    hasNextChannel = filteredChannels.size > 1,
                    onToggleAutoRetry = {
                        val next = !settings.liveTvAutoReconnect
                        onUpdateSettings(settings.copy(liveTvAutoReconnect = next))
                        zapBannerText = if (next) "Auto-Retry ON" else "Auto-Retry OFF"
                    },
                    onQuickVpnBypass = {
                        liveFailureDiagnostic = null
                        channelFailCount = 0
                        if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                            val switched = BrowserVpnManager.failoverAndReconnect(context, settings, showToast = false)
                            val msg = switched?.let { "Retrying via ${it.flag} ${it.countryName}..." } ?: "Switching ShreeVPN relay..."
                            zapBannerText = msg
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        } else {
                            val updated = settings.copy(
                                browserVpnEnabled = true,
                                browserVpnModeId = BrowserVpnMode.AUTO_COUNTRY.id
                            )
                            onUpdateSettings(updated)
                            BrowserVpnManager.refreshNodesAndConnect(
                                context = context,
                                settings = updated,
                                autoConnectIfEnabled = true
                            )
                            zapBannerText = "Connecting ShreeVPN bypass..."
                        }
                    },
                    onOpenVpn = { showVpnSheet = true },
                    onRetry = {
                        liveFailureDiagnostic = null
                        channelFailCount = 0
                        reconnectTick++
                    },
                    onNextChannel = {
                        liveFailureDiagnostic = null
                        zapChannel(+1)
                    },
                    onDismiss = { liveFailureDiagnostic = null }
                )
            }

            if (showVpnSheet) {
                SharedShreeVpnDialog(
                    settings = settings,
                    palette = palette,
                    showSiteRulesTab = false,
                    contextSubtitle = "Live TV Geo-Unlock & Stream Routing",
                    onUpdateSettings = onUpdateSettings,
                    onClose = { showVpnSheet = false }
                )
            }
        }
        return
    }

    // 2. MAIN LIVE TV WORKSPACE (Dispatches Cinema Stage / Ambient Curtain / Zen 2-Pane / Classic 3-Col)
    val sharedVideoSurface: @Composable (Modifier) -> Unit = { mod ->
        if (livePlayer != null) {
            persistentVideoSurface(
                LiveVideoSurfaceArgs(
                    player = livePlayer,
                    resizeMode = resizeMode,
                    aiEnhanceMode = settings.effectiveAiEnhanceMode,
                    aiEnhanceStrength = settings.aiEnhanceStrength,
                    splitCompare = false,
                    modifier = mod
                )
            )
        }
    }

    val handleSelectChannel: (LiveTvChannel, Boolean) -> Unit = { item, isCurrent ->
        if (isCurrent) {
            onToggleFullscreen(true)
        } else {
            tuneChannel(
                target = item,
                enterFullscreen = settings.liveTvDirectFullscreenOnSelect
            )
        }
    }

    val handleSelectCategory: (String) -> Unit = { cat ->
        favoritesOnlyTab = (cat == "Favorites")
        selectedCategory = if (cat == "Favorites") "All" else cat
    }

    val isLiveWorkspaceActive = isScreenActive &&
        !isFullscreen &&
        !isFailureRecoveryOpen &&
        !showSourcesSheet &&
        !showLiveSettingsSheet &&
        !showVpnSheet &&
        !showQualitySheet &&
        !showAudioSubSheet

    Box(modifier = Modifier.fillMaxSize()) {
        if (sources.isNotEmpty() && settings.liveTvUiMode != LiveTvUiMode.CLASSIC_SPLIT) {
            when (settings.liveTvUiMode) {
                LiveTvUiMode.CINEMA_STAGE -> {
                    LiveTvCinemaStageLayout(
                        isScreenActive = isLiveWorkspaceActive,
                        activeSource = activeSource,
                        sources = sources,
                        allChannels = allChannels,
                        filteredChannels = filteredChannels,
                        recentChannels = recentChannels,
                        categories = categories,
                        selectedCategory = selectedCategory,
                        favoritesOnlyTab = favoritesOnlyTab,
                        searchQuery = searchQuery,
                        activeChannel = activeChannel,
                        favorites = favorites,
                        deadChannelUrls = deadChannelUrls,
                        channelLatencyMs = channelLatencyMs,
                        isBuffering = isBuffering,
                        isMuted = isMuted,
                        streamTechBadge = streamTechBadge,
                        sleepTimerMinutes = sleepTimerMinutes,
                        sleepRemainingMin = sleepRemainingMin,
                        settings = settings,
                        palette = palette,
                        resolveNowNext = ::resolveNowNext,
                        onSelectSource = { activeSourceId = it },
                        onRefreshSource = { activeSource?.let { loadActiveSource(it, forceNetworkBanner = true) } },
                        onOpenVpn = { showVpnSheet = true },
                        onOpenSettings = { showLiveSettingsSheet = true },
                        onOpenSources = { showSourcesSheet = true },
                        onSearchChange = { searchQuery = it },
                        onSelectCategory = handleSelectCategory,
                        onToggleFavoritesOnly = {
                            favoritesOnlyTab = !favoritesOnlyTab
                            if (favoritesOnlyTab) selectedCategory = "All"
                        },
                        onSelectChannel = handleSelectChannel,
                        onToggleFavorite = ::toggleFavorite,
                        onToggleMute = { isMuted = !isMuted },
                        onSelectSleepTimerMin = ::selectSleepTimer,
                        onEnterFullscreen = { onToggleFullscreen(true) },
                        videoSurface = sharedVideoSurface
                    )
                }
                LiveTvUiMode.GLASS_CURTAIN -> {
                    LiveTvAmbientCurtainLayout(
                        isScreenActive = isLiveWorkspaceActive,
                        activeSource = activeSource,
                        allChannels = allChannels,
                        filteredChannels = filteredChannels,
                        recentChannels = recentChannels,
                        categories = categories,
                        selectedCategory = selectedCategory,
                        favoritesOnlyTab = favoritesOnlyTab,
                        searchQuery = searchQuery,
                        activeChannel = activeChannel,
                        favorites = favorites,
                        deadChannelUrls = deadChannelUrls,
                        channelLatencyMs = channelLatencyMs,
                        isBuffering = isBuffering,
                        isMuted = isMuted,
                        streamTechBadge = streamTechBadge,
                        settings = settings,
                        palette = palette,
                        resolveNowNext = ::resolveNowNext,
                        onRefreshSource = { activeSource?.let { loadActiveSource(it, forceNetworkBanner = true) } },
                        onOpenVpn = { showVpnSheet = true },
                        onOpenSettings = { showLiveSettingsSheet = true },
                        onOpenSources = { showSourcesSheet = true },
                        onSearchChange = { searchQuery = it },
                        onSelectCategory = handleSelectCategory,
                        onToggleFavoritesOnly = {
                            favoritesOnlyTab = !favoritesOnlyTab
                            if (favoritesOnlyTab) selectedCategory = "All"
                        },
                        onSelectChannel = handleSelectChannel,
                        onToggleFavorite = ::toggleFavorite,
                        onToggleMute = { isMuted = !isMuted },
                        onEnterFullscreen = { onToggleFullscreen(true) },
                        videoSurface = sharedVideoSurface
                    )
                }
                LiveTvUiMode.ZEN_TWO_PANE -> {
                    LiveTvZenTwoPaneLayout(
                        isScreenActive = isLiveWorkspaceActive,
                        activeSource = activeSource,
                        sources = sources,
                        allChannels = allChannels,
                        filteredChannels = filteredChannels,
                        recentChannels = recentChannels,
                        categories = categories,
                        selectedCategory = selectedCategory,
                        favoritesOnlyTab = favoritesOnlyTab,
                        searchQuery = searchQuery,
                        activeChannel = activeChannel,
                        favorites = favorites,
                        deadChannelUrls = deadChannelUrls,
                        channelLatencyMs = channelLatencyMs,
                        isBuffering = isBuffering,
                        isMuted = isMuted,
                        streamTechBadge = streamTechBadge,
                        settings = settings,
                        palette = palette,
                        resolveNowNext = ::resolveNowNext,
                        onSelectSource = { activeSourceId = it },
                        onRefreshSource = { activeSource?.let { loadActiveSource(it, forceNetworkBanner = true) } },
                        onOpenVpn = { showVpnSheet = true },
                        onOpenSettings = { showLiveSettingsSheet = true },
                        onOpenSources = { showSourcesSheet = true },
                        onSearchChange = { searchQuery = it },
                        onSelectCategory = handleSelectCategory,
                        onToggleFavoritesOnly = {
                            favoritesOnlyTab = !favoritesOnlyTab
                            if (favoritesOnlyTab) selectedCategory = "All"
                        },
                        onSelectChannel = handleSelectChannel,
                        onToggleFavorite = ::toggleFavorite,
                        onToggleMute = { isMuted = !isMuted },
                        onEnterFullscreen = { onToggleFullscreen(true) },
                        videoSurface = sharedVideoSurface
                    )
                }
                LiveTvUiMode.CLASSIC_SPLIT -> Unit
            }

            // Floating Status / Playlist Loading Toast Pill for Creative Live TV Modes
            if (isLoadingPlaylist || statusMessage != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = metrics.padH)
                        .clip(RoundedCornerShape(metrics.radiusMd))
                        .background(Color(0xDD061015))
                        .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(metrics.radiusMd))
                        .padding(horizontal = metrics.padH, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    if (isLoadingPlaylist) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(metrics.iconSm),
                            color = palette.accent,
                            strokeWidth = metrics.scaledDp(2f)
                        )
                    }
                    Text(
                        text = statusMessage ?: "Syncing playlist...",
                        color = palette.textPrimary,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            LiveTvClassicSplitWorkspace(
                isLiveWorkspaceActive = isLiveWorkspaceActive,
                sources = sources,
                activeSource = activeSource,
                allChannels = allChannels,
                filteredChannels = filteredChannels,
                recentChannels = recentChannels,
                categories = categories,
                categoryCounts = categoryCounts,
                selectedCategory = selectedCategory,
                favoritesOnlyTab = favoritesOnlyTab,
                searchQuery = searchQuery,
                activeChannel = activeChannel,
                favorites = favorites,
                deadChannelUrls = deadChannelUrls,
                channelLatencyMs = channelLatencyMs,
                isLoadingPlaylist = isLoadingPlaylist,
                statusMessage = statusMessage,
                isBuffering = isBuffering,
                isMuted = isMuted,
                hasLivePlayer = livePlayer != null,
                showVpnSheet = showVpnSheet,
                showLiveSettingsSheet = showLiveSettingsSheet,
                settings = settings,
                palette = palette,
                resolveNowNext = ::resolveNowNext,
                onSelectSource = { activeSourceId = it },
                onRefreshSource = { loadActiveSource(it, forceNetworkBanner = true) },
                onOpenVpn = { showVpnSheet = true },
                onOpenSettings = { showLiveSettingsSheet = true },
                onOpenSources = { showSourcesSheet = true },
                onSearchChange = { searchQuery = it },
                onSelectCategory = { selectedCategory = it },
                onShowAllTab = {
                    favoritesOnlyTab = false
                    if (selectedCategory == "Favorites") selectedCategory = "All"
                },
                onToggleFavoritesOnly = {
                    favoritesOnlyTab = !favoritesOnlyTab
                    if (favoritesOnlyTab) selectedCategory = "All"
                },
                onSelectChannel = handleSelectChannel,
                onToggleFavorite = ::toggleFavorite,
                onToggleMute = { isMuted = !isMuted },
                onEnterFullscreen = { onToggleFullscreen(true) },
                videoSurface = sharedVideoSurface
            )
        }

        // ADD / MANAGE IPTV PLAYLISTS MODAL SHEET
        if (showSourcesSheet) {
            IptvSourcesManagerSheet(
                sources = sources,
                activeSourceId = activeSourceId,
                palette = palette,
                onSelectSource = { selectedId ->
                    activeSourceId = selectedId
                    showSourcesSheet = false
                },
                onAddSource = { newSource ->
                    // Persisting and setting activeSourceId automatically triggers LaunchedEffect(activeSource?.id) once (no double load).
                    val updated = listOf(newSource) + sources
                    sources = updated
                    store.saveIptvSources(updated)
                    activeSourceId = newSource.id
                    showSourcesSheet = false
                },
                onDeleteSource = { id ->
                    val updated = sources.filterNot { it.id == id }
                    sources = updated
                    store.saveIptvSources(updated)
                    store.deleteCachedChannels(id)
                    if (activeSourceId == id) {
                        activeSourceId = updated.firstOrNull()?.id
                        if (updated.isEmpty()) {
                            allChannels = emptyList()
                            activeChannel = null
                            epgMap = emptyMap()
                        }
                    }
                },
                onClose = { showSourcesSheet = false }
            )
        }

        // Focus-trapped TV Dialog shown when channel playback fails in Workspace view
        val wsDiag = liveFailureDiagnostic
        val wsFailedCh = activeChannel
        if (isFailureRecoveryOpen && wsDiag != null && wsFailedCh != null) {
            LiveTvGeoBypassRecoveryCard(
                diagnostic = wsDiag,
                channelName = wsFailedCh.name,
                settings = settings,
                palette = palette,
                hasNextChannel = filteredChannels.size > 1,
                onToggleAutoRetry = {
                    val next = !settings.liveTvAutoReconnect
                    onUpdateSettings(settings.copy(liveTvAutoReconnect = next))
                    zapBannerText = if (next) "Auto-Retry ON" else "Auto-Retry OFF"
                },
                onQuickVpnBypass = {
                    liveFailureDiagnostic = null
                    channelFailCount = 0
                    if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                        val switched = BrowserVpnManager.failoverAndReconnect(context, settings, showToast = false)
                        val msg = switched?.let { "Retrying via ${it.flag} ${it.countryName}..." } ?: "Switching ShreeVPN relay..."
                        zapBannerText = msg
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    } else {
                        val updated = settings.copy(
                            browserVpnEnabled = true,
                            browserVpnModeId = BrowserVpnMode.AUTO_COUNTRY.id
                        )
                        onUpdateSettings(updated)
                        BrowserVpnManager.refreshNodesAndConnect(
                            context = context,
                            settings = updated,
                            autoConnectIfEnabled = true
                        )
                        zapBannerText = "Connecting ShreeVPN bypass..."
                    }
                },
                onOpenVpn = { showVpnSheet = true },
                onRetry = {
                    liveFailureDiagnostic = null
                    channelFailCount = 0
                    reconnectTick++
                },
                onNextChannel = {
                    liveFailureDiagnostic = null
                    zapChannel(+1)
                },
                onDismiss = { liveFailureDiagnostic = null }
            )
        }

        // LIVE TV CUSTOM SETTINGS MODAL SHEET (Buffer, Decoder, Aspect, Auto-Reconnect, Mini-Preview, User-Agent, OSD, VPN)
        if (showLiveSettingsSheet) {
            LiveTvSettingsDrawer(
                settings = settings,
                palette = palette,
                onUpdateSettings = { updated -> onUpdateSettings(updated) },
                onOpenVpn = {
                    showLiveSettingsSheet = false
                    showVpnSheet = true
                },
                onClose = { showLiveSettingsSheet = false }
            )
        }

        // Unified ShreeVPN Pro Command Center inside Live TV Workspace
        if (showVpnSheet) {
            SharedShreeVpnDialog(
                settings = settings,
                palette = palette,
                showSiteRulesTab = false,
                contextSubtitle = "Live TV Geo-Unlock & Stream Routing",
                onUpdateSettings = onUpdateSettings,
                onClose = { showVpnSheet = false }
            )
        }
    }
}

/**
 * Dialog-trapped quick channel & category switcher drawer shown over fullscreen Live TV.
 * Extracted from [LiveTvScreen] to isolate recomposition and keep JVM method size lean.
 */
@Composable
private fun LiveTvFullscreenChannelDrawer(
    selectedCategory: String,
    filteredChannels: List<LiveTvChannel>,
    recentChannels: List<LiveTvChannel>,
    activeChannel: LiveTvChannel?,
    favorites: Set<String>,
    palette: NexusPalette,
    resolveNowNext: (LiveTvChannel?) -> Pair<EpgProgram?, EpgProgram?>,
    onSelectChannel: (LiveTvChannel) -> Unit,
    onToggleFavorite: (LiveTvChannel) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
            val drawerSafeMetrics = LocalNexusMetrics.current
            val channelDrawerRequester = remember { FocusRequester() }
            TvModalFocusAnchor(focusRequester = channelDrawerRequester, enabled = true, keys = arrayOf("liveDrawer"))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x55000000))
                    .tvScrimDismiss { onDismiss() }
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .nexusDialogSafePadding()
                        .fillMaxHeight()
                        .width(drawerSafeMetrics.drawerWidthNarrow)
                        .clip(RoundedCornerShape(drawerSafeMetrics.radiusXl))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                        .tvModalSurface(onDismiss = onDismiss)
                        .padding(drawerSafeMetrics.gapLg),
                    verticalArrangement = Arrangement.spacedBy(drawerSafeMetrics.gapSm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$selectedCategory (${filteredChannels.size})",
                            color = palette.accent,
                            fontSize = drawerSafeMetrics.headingSp,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .size(drawerSafeMetrics.tabHeight)
                                .focusRequester(channelDrawerRequester)
                                .cinemaCircleFocusable(palette.accent) { onDismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("CLOSE", Color.White, Modifier.size(drawerSafeMetrics.iconSm))
                        }
                    }
                    val stableDrawerRecent = remember(recentChannels) {
                        recentChannels.distinctBy { "${it.id}_${it.streamUrl}" }
                    }
                    val stableDrawerChannels = remember(filteredChannels) {
                        filteredChannels.distinctBy { "${it.id}_${it.streamUrl}" }
                    }
                    if (stableDrawerRecent.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(drawerSafeMetrics.gapSm),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(
                                items = stableDrawerRecent,
                                key = { _, rec -> "drawer_rec_${rec.id}_${rec.streamUrl}" },
                                contentType = { _, _ -> "live_drawer_recent_pill" }
                            ) { _, rec ->
                                val isCur = rec.id == activeChannel?.id
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, isSelected = isCur, cornerRadius = drawerSafeMetrics.radiusSm) {
                                            onSelectChannel(rec)
                                        }
                                        .padding(horizontal = drawerSafeMetrics.gapSm, vertical = drawerSafeMetrics.gapXs)
                                ) {
                                    Text(
                                        text = rec.name,
                                        color = if (isCur) palette.accent else Color.White,
                                        fontSize = drawerSafeMetrics.captionSp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) {
                                    onDismiss()
                                    true
                                } else {
                                    false
                                }
                            },
                        verticalArrangement = Arrangement.spacedBy(drawerSafeMetrics.gapSm)
                    ) {
                        itemsIndexed(
                            items = stableDrawerChannels,
                            key = { _, item -> "drawer_ch_${item.id}_${item.streamUrl}" },
                            contentType = { _, _ -> "live_drawer_channel_row" }
                        ) { _, item ->
                            val isCurrent = item.id == activeChannel?.id
                            val itemFav = item.streamUrl in favorites
                            val (itemNow, _) = resolveNowNext(item)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = isCurrent,
                                        cornerRadius = drawerSafeMetrics.radiusMd,
                                        onLongClick = { onToggleFavorite(item) }
                                    ) {
                                        onSelectChannel(item)
                                    }
                                    .padding(horizontal = drawerSafeMetrics.gapMd, vertical = drawerSafeMetrics.gapSm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(drawerSafeMetrics.gapSm)
                            ) {
                                Text(
                                    text = item.channelNumber.toString().padStart(3, '0'),
                                    color = palette.accent,
                                    fontSize = drawerSafeMetrics.captionSp,
                                    fontWeight = FontWeight.Bold
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(drawerSafeMetrics.scaledDp(1f))) {
                                    Text(
                                        text = item.name,
                                        color = if (isCurrent) palette.accent else Color.White,
                                        fontSize = drawerSafeMetrics.bodySp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (itemNow != null) {
                                        Text(
                                            text = itemNow.title,
                                            color = palette.textMuted,
                                            fontSize = drawerSafeMetrics.captionSp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (itemFav) {
                                    VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(drawerSafeMetrics.iconXs))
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
 * Classic 3-column Live TV workspace (Categories | Channel List | Mini-Preview & EPG) with TV D-Pad traversal
 * and shared ShreeVPN Pro header access.
 */
@Composable
private fun LiveTvClassicSplitWorkspace(
    isLiveWorkspaceActive: Boolean,
    sources: List<IptvPlaylistSource>,
    activeSource: IptvPlaylistSource?,
    allChannels: List<LiveTvChannel>,
    filteredChannels: List<LiveTvChannel>,
    recentChannels: List<LiveTvChannel>,
    categories: List<String>,
    categoryCounts: Map<String, Int>,
    selectedCategory: String,
    favoritesOnlyTab: Boolean,
    searchQuery: String,
    activeChannel: LiveTvChannel?,
    favorites: Set<String>,
    deadChannelUrls: Set<String>,
    channelLatencyMs: Map<String, Int> = emptyMap(),
    isLoadingPlaylist: Boolean,
    statusMessage: String?,
    isBuffering: Boolean,
    isMuted: Boolean,
    hasLivePlayer: Boolean,
    showVpnSheet: Boolean,
    showLiveSettingsSheet: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    resolveNowNext: (LiveTvChannel?) -> Pair<EpgProgram?, EpgProgram?>,
    onSelectSource: (String) -> Unit,
    onRefreshSource: (IptvPlaylistSource) -> Unit,
    onOpenVpn: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onShowAllTab: () -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onSelectChannel: (LiveTvChannel, Boolean) -> Unit,
    onToggleFavorite: (LiveTvChannel) -> Unit,
    onToggleMute: () -> Unit,
    onEnterFullscreen: () -> Unit,
    videoSurface: @Composable (Modifier) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val classicTopLayer = rememberTvDpadLayer("live_classic_top")
    val classicCatLayer = rememberTvDpadLayer("live_classic_cat")
    val classicChannelLayer = rememberTvDpadLayer("live_classic_ch")
    val classicPreviewLayer = rememberTvDpadLayer("live_classic_preview")
    val classicReturnToSidebar = LocalReturnToSidebar.current
    val classicSourceRowState = rememberLazyListState()
    val classicRecentRowState = rememberLazyListState()
    val classicCatListState = rememberLazyListState()
    val classicChListState = rememberLazyListState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "live_classic_top",
                isScreenActive = isLiveWorkspaceActive,
                externalLayer = classicTopLayer,
                onEdgeOverflow = { dir ->
                    if ((dir == TvDpadDirection.DOWN || dir == TvDpadDirection.RIGHT) && sources.isNotEmpty()) {
                        classicCatLayer.focusFirstItem()
                        true
                    } else {
                        false
                    }
                }
            )
            .padding(horizontal = metrics.padH, vertical = metrics.padV),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        // Header Strip: Playlist Switcher + ShreeVPN + Settings + Playlists
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(1f))) {
                Text(
                    text = "Live TV",
                    color = palette.textPrimary,
                    fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
                    fontSize = metrics.titleSp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = activeSource?.let { "${it.name}  •  ${allChannels.size} channels" }
                        ?: "Connect M3U or Xtream playlist",
                    color = palette.textSecondary,
                    fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
                    fontSize = metrics.labelSp
                )
            }

            Spacer(Modifier.width(metrics.gapXs))

            if (sources.size > 1) {
                val stableClassicSources = remember(sources) { sources.distinctBy { it.id } }
                LazyRow(
                    state = classicSourceRowState,
                    modifier = Modifier
                        .weight(1f)
                        .tvDpadScrollContainer(classicSourceRowState, isVertical = false),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    itemsIndexed(
                        items = stableClassicSources,
                        key = { _, src -> "classic_src_${src.id}" },
                        contentType = { _, _ -> "live_classic_src_pill" }
                    ) { _, src ->
                        val selected = src.id == activeSource?.id
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = metrics.radiusSm) {
                                    onSelectSource(src.id)
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                        ) {
                            Text(
                                text = src.name,
                                color = if (selected) palette.accent else palette.textPrimary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (activeSource != null) {
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                            onRefreshSource(activeSource)
                        }
                        .padding(metrics.gapSm)
                ) {
                    VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm))
                }
            }

            // ShreeVPN Pro Geo-Bypass trigger pill in Classic Live TV header
            ShreeVpnTriggerPill(
                settings = settings,
                palette = palette,
                isActivePanel = showVpnSheet,
                modifier = Modifier.testTag("livetv_classic_vpn_btn")
            ) {
                onOpenVpn()
            }

            Box(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = showLiveSettingsSheet, cornerRadius = metrics.radiusMd) {
                        onOpenSettings()
                    }
                    .padding(metrics.gapSm)
            ) {
                VectorIcon("GEAR", palette.accent, Modifier.size(metrics.iconMd))
            }

            Row(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusMd) {
                        onOpenSources()
                    }
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                VectorIcon("PLUS", palette.accent, Modifier.size(metrics.iconSm))
                Text("Playlists", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
            }
        }

        if (sources.isNotEmpty()) {
            val favCount = categoryCounts["favorites"] ?: 0
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(metrics.radiusPill))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.50f))
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("SEARCH", palette.accent, Modifier.size(metrics.iconSm))
                    TvGlassTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = "Search channels by name or category...",
                        palette = palette,
                        fontSize = metrics.bodySp,
                        cornerRadius = metrics.radiusSm,
                        horizontalPadding = metrics.gapSm,
                        verticalPadding = metrics.scaledDp(3f),
                        backgroundColor = Color.Transparent,
                        imeAction = ImeAction.Search,
                        modifier = Modifier.weight(1f)
                    )
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                    onSearchChange("")
                                }
                                .padding(metrics.gapXs)
                        ) {
                            VectorIcon("CLOSE", palette.textSecondary, Modifier.size(metrics.iconXs))
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = !favoritesOnlyTab,
                            cornerRadius = metrics.radiusMd
                        ) { onShowAllTab() }
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("LIVE_TV", if (!favoritesOnlyTab) palette.accent else palette.textSecondary, Modifier.size(metrics.iconSm))
                    Text(
                        text = "All (${allChannels.size})",
                        color = if (!favoritesOnlyTab) palette.accent else palette.textPrimary,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = favoritesOnlyTab,
                            cornerRadius = metrics.radiusMd
                        ) { onToggleFavoritesOnly() }
                        .padding(horizontal = metrics.padH, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon(
                        type = if (favoritesOnlyTab || favCount > 0) "STAR_FILLED" else "STAR",
                        tint = if (favoritesOnlyTab) Color(0xFFF5D687) else palette.textSecondary,
                        modifier = Modifier.size(metrics.iconSm)
                    )
                    Text(
                        text = "Favorites Only ($favCount)",
                        color = if (favoritesOnlyTab) Color(0xFFF5D687) else palette.textPrimary,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (recentChannels.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        VectorIcon("HISTORY", palette.accent, Modifier.size(metrics.iconSm))
                        Text(
                            text = "Recent",
                            color = palette.textSecondary,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    val stableClassicRecent = remember(recentChannels) {
                        recentChannels.distinctBy { "${it.id}_${it.streamUrl}" }
                    }
                    LazyRow(
                        state = classicRecentRowState,
                        modifier = Modifier
                            .weight(1f)
                            .tvDpadScrollContainer(classicRecentRowState, isVertical = false),
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        itemsIndexed(
                            items = stableClassicRecent,
                            key = { _, rec -> "recent_${rec.id}_${rec.streamUrl}" },
                            contentType = { _, _ -> "live_classic_recent_pill" }
                        ) { _, rec ->
                            val isCur = activeChannel?.id == rec.id
                            Row(
                                modifier = Modifier
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = isCur,
                                        cornerRadius = metrics.radiusSm,
                                        borderlessWhenIdle = !isCur
                                    ) {
                                        onSelectChannel(rec, isCur)
                                    }
                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                            ) {
                                Text(
                                    text = rec.channelNumber.toString().padStart(3, '0'),
                                    color = palette.accent,
                                    fontSize = metrics.microSp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = rec.name,
                                    color = if (isCur) palette.accent else palette.textPrimary,
                                    fontSize = metrics.labelSp,
                                    fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isLoadingPlaylist || statusMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(metrics.radiusMd))
                    .background(palette.accent.copy(alpha = 0.12f))
                    .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(metrics.radiusMd))
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = statusMessage ?: "Loading channels...",
                    color = palette.textPrimary,
                    fontSize = metrics.bodySp
                )
                if (isLoadingPlaylist) {
                    LinearProgressIndicator(
                        color = palette.accent,
                        trackColor = Color(0x28FFFFFF),
                        modifier = Modifier
                            .width(metrics.scaledDp(120f))
                            .height(metrics.scaledDp(4f))
                            .clip(RoundedCornerShape(metrics.scaledDp(2f)))
                    )
                }
            }
        }

        if (sources.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(metrics.radiusXl))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                palette.accent.copy(alpha = 0.14f),
                                palette.cardSurfaceBase.copy(alpha = 0.56f),
                                palette.bgBottom.copy(alpha = 0.68f)
                            )
                        )
                    )
                    .padding(metrics.scaledDp(28f)),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.scaledDp(64f))
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(palette.accent.copy(alpha = 0.28f), palette.secondary.copy(alpha = 0.10f))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("LIVE_TV", palette.accent, Modifier.size(metrics.iconLg))
                }
                Spacer(Modifier.height(metrics.gapLg))
                Text(
                    text = "Bring Your Own Live TV",
                    color = palette.textPrimary,
                    fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
                    fontSize = metrics.heroTitleSp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.height(metrics.gapSm))
                Text(
                    text = "Connect any M3U / M3U8 URL, import a local .m3u playlist from storage, or sign in with Xtream Codes + XMLTV EPG. Zero pre-loaded clutter.",
                    color = palette.textSecondary,
                    fontSize = metrics.bodySp
                )
                Spacer(Modifier.height(metrics.gapLg))
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusPill) {
                            onOpenSources()
                        }
                        .padding(horizontal = metrics.scaledDp(24f), vertical = metrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("PLUS", palette.accent, Modifier.size(metrics.iconMd))
                    Text("Add IPTV Playlist", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
            ) {
                Column(
                    modifier = Modifier
                        .width(metrics.pctW(0.155f, min = metrics.scaledDp(132f), max = metrics.scaledDp(176f)))
                        .fillMaxHeight()
                        .tvDpadPaneLayer(
                            layer = classicCatLayer,
                            isActive = isLiveWorkspaceActive,
                            exitLeftToSidebar = false,
                            wrapRightToNextRow = false,
                            onEdgeOverflow = { dir ->
                                when (dir) {
                                    TvDpadDirection.UP -> {
                                        classicTopLayer.restoreLastOrFirstFocus()
                                        true
                                    }
                                    TvDpadDirection.RIGHT -> {
                                        if (filteredChannels.isNotEmpty()) {
                                            classicChannelLayer.focusFirstItem()
                                        } else {
                                            classicPreviewLayer.focusFirstItem()
                                        }
                                        true
                                    }
                                    TvDpadDirection.LEFT -> {
                                        classicReturnToSidebar()
                                        true
                                    }
                                    else -> false
                                }
                            }
                        )
                        .clip(RoundedCornerShape(metrics.radiusXl))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.44f))
                        .padding(metrics.gapSm),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Text(
                        text = "CATEGORIES",
                        color = palette.textMuted,
                        fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = metrics.scaledSp(1.2f),
                        modifier = Modifier.padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f))
                    )
                    val stableClassicCategories = remember(categories) { categories.distinct() }
                    LazyColumn(
                        state = classicCatListState,
                        modifier = Modifier.tvDpadScrollContainer(classicCatListState, isVertical = true),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        itemsIndexed(
                            items = stableClassicCategories,
                            key = { _, cat -> "classic_cat_$cat" },
                            contentType = { _, _ -> "live_classic_cat_row" }
                        ) { _, cat ->
                            val isSelected = selectedCategory == cat
                            val count = when (cat) {
                                "All" -> categoryCounts["all"] ?: 0
                                "Favorites" -> categoryCounts["favorites"] ?: 0
                                else -> categoryCounts[cat.trim().lowercase(Locale.US)] ?: 0
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = isSelected,
                                        cornerRadius = metrics.radiusSm,
                                        borderlessWhenIdle = !isSelected
                                    ) { onSelectCategory(cat) }
                                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = cat,
                                    color = if (isSelected) palette.accent else palette.textPrimary,
                                    fontSize = metrics.labelSp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = count.toString(),
                                    color = palette.textMuted,
                                    fontSize = metrics.captionSp
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .tvDpadPaneLayer(
                            layer = classicChannelLayer,
                            isActive = isLiveWorkspaceActive,
                            exitLeftToSidebar = false,
                            wrapRightToNextRow = false,
                            onEdgeOverflow = { dir ->
                                when (dir) {
                                    TvDpadDirection.UP -> {
                                        classicTopLayer.restoreLastOrFirstFocus()
                                        true
                                    }
                                    TvDpadDirection.LEFT -> {
                                        classicCatLayer.restoreLastOrFirstFocus()
                                        true
                                    }
                                    TvDpadDirection.RIGHT -> {
                                        classicPreviewLayer.focusFirstItem()
                                        true
                                    }
                                    else -> false
                                }
                            }
                        ),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    if (filteredChannels.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(metrics.radiusLg))
                                .background(palette.glossyCardBrush(false, false))
                                .padding(metrics.padH),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (selectedCategory == "Favorites") {
                                    "Tap the star on any channel to pin it to Favorites."
                                } else {
                                    "No channels match your filter."
                                },
                                color = palette.textSecondary,
                                fontSize = metrics.bodySp
                            )
                        }
                    } else {
                        val stableClassicChannels = remember(filteredChannels) {
                            filteredChannels.distinctBy { "${it.id}_${it.streamUrl}" }
                        }
                        LazyColumn(
                            state = classicChListState,
                            modifier = Modifier.tvDpadScrollContainer(classicChListState, isVertical = true),
                            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            itemsIndexed(
                                items = stableClassicChannels,
                                key = { _, channel -> "classic_ch_${channel.id}_${channel.streamUrl}" },
                                contentType = { _, _ -> "live_classic_channel_row" }
                            ) { _, channel ->
                                val isCurrent = activeChannel?.id == channel.id
                                val isFav = channel.streamUrl in favorites
                                val (nowProg, _) = resolveNowNext(channel)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .tvGlassFocusable(
                                                palette = palette,
                                                isSelected = isCurrent,
                                                cornerRadius = metrics.radiusMd,
                                                onLongClick = { onToggleFavorite(channel) }
                                            ) {
                                                onSelectChannel(channel, isCurrent)
                                            }
                                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                                    ) {
                                        if (settings.liveTvShowChannelNumbers) {
                                            Text(
                                                text = channel.channelNumber.toString().padStart(3, '0'),
                                                color = if (isCurrent) palette.accent else palette.textMuted,
                                                fontSize = metrics.captionSp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        val isDead = channel.streamUrl in deadChannelUrls
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(1f))) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                            ) {
                                                Text(
                                                    text = channel.name,
                                                    color = if (isCurrent) palette.accent else palette.textPrimary,
                                                    fontSize = metrics.bodySp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                val latencyMs = channelLatencyMs[channel.streamUrl]
                                                if (isDead) {
                                                    Text(
                                                        text = "OFFLINE",
                                                        color = Color(0xFFFF8A80),
                                                        fontSize = metrics.microSp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier
                                                            .background(Color(0x28FF5252), RoundedCornerShape(metrics.scaledDp(4f)))
                                                            .padding(horizontal = metrics.gapXs, vertical = metrics.scaledDp(1f))
                                                    )
                                                } else if (latencyMs != null) {
                                                    Text(
                                                        text = "${latencyMs}ms",
                                                        color = Color(0xFF81E6D9),
                                                        fontSize = metrics.microSp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier
                                                            .background(Color(0x2200D4AA), RoundedCornerShape(metrics.scaledDp(4f)))
                                                            .padding(horizontal = metrics.gapXs, vertical = metrics.scaledDp(1f))
                                                    )
                                                }
                                            }
                                            Text(
                                                text = nowProg?.title ?: channel.groupTitle,
                                                color = palette.textMuted,
                                                fontSize = metrics.captionSp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                                onToggleFavorite(channel)
                                            }
                                            .padding(metrics.gapSm),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon(
                                            type = if (isFav) "STAR_FILLED" else "STAR",
                                            tint = if (isFav) Color(0xFFF5D687) else palette.textMuted,
                                            modifier = Modifier.size(metrics.iconSm)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1.05f)
                        .fillMaxHeight()
                        .tvDpadPaneLayer(
                            layer = classicPreviewLayer,
                            isActive = isLiveWorkspaceActive,
                            exitLeftToSidebar = false,
                            onEdgeOverflow = { dir ->
                                when (dir) {
                                    TvDpadDirection.UP -> {
                                        classicTopLayer.restoreLastOrFirstFocus()
                                        true
                                    }
                                    TvDpadDirection.LEFT -> {
                                        if (filteredChannels.isNotEmpty()) {
                                            classicChannelLayer.restoreLastOrFirstFocus()
                                        } else {
                                            classicCatLayer.restoreLastOrFirstFocus()
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                        )
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(Color.White.copy(alpha = 0.032f))
                        .padding(metrics.gapLg),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
                ) {
                    val ch = activeChannel
                    val (nowProg, nextProg) = resolveNowNext(ch)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(metrics.radiusMd))
                            .background(Color.Black)
                            .tvGlassFocusable(
                                palette = palette,
                                cornerRadius = metrics.radiusMd,
                                borderlessWhenIdle = true,
                                scaleOnFocus = 1.03f
                            ) {
                                if (ch != null) onEnterFullscreen()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (ch != null && hasLivePlayer && settings.liveTvMiniPreviewEnabled) {
                            videoSurface(Modifier.fillMaxSize())
                            if (isBuffering) {
                                Text(
                                    text = "Buffering live stream...",
                                    color = palette.accent,
                                    fontSize = metrics.labelSp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .background(Color(0xA6000000), RoundedCornerShape(metrics.radiusLg))
                                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(metrics.gapSm)
                                    .clip(RoundedCornerShape(metrics.radiusSm))
                                    .background(Color(0xCCDC2626))
                                    .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f)),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                            ) {
                                Box(modifier = Modifier.size(metrics.statusDotSize).clip(CircleShape).background(Color.White))
                                Text("LIVE", color = Color.White, fontSize = metrics.microSp, fontWeight = FontWeight.ExtraBold)
                            }
                        } else if (ch != null && !settings.liveTvMiniPreviewEnabled) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(metrics.gapSm),
                                modifier = Modifier.padding(metrics.padH)
                            ) {
                                VectorIcon("LIVE_TV", palette.accent, Modifier.size(metrics.iconLg))
                                Text("Mini-Preview Paused (Data Saver)", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                                Text("Tap Fullscreen to stream ${ch.name}", color = palette.textMuted, fontSize = metrics.labelSp)
                            }
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                VectorIcon("LIVE_TV", palette.textMuted, Modifier.size(metrics.iconLg))
                                Text("Select a channel to preview", color = palette.textMuted, fontSize = metrics.bodySp)
                            }
                        }
                    }

                    if (ch != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ch.name,
                                        color = palette.textPrimary,
                                        fontSize = metrics.headingSp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${ch.groupTitle}  •  CH ${ch.channelNumber.toString().padStart(3, '0')}",
                                        color = palette.textSecondary,
                                        fontSize = metrics.labelSp
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)) {
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                                onOpenSettings()
                                            }
                                            .padding(metrics.gapSm)
                                    ) {
                                        VectorIcon("GEAR", palette.accent, Modifier.size(metrics.iconSm))
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) { onToggleMute() }
                                            .padding(metrics.gapSm)
                                    ) {
                                        VectorIcon(if (isMuted) "MUTE" else "VOLUME", palette.accent, Modifier.size(metrics.iconSm))
                                    }
                                    Row(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) {
                                                onEnterFullscreen()
                                            }
                                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                    ) {
                                        VectorIcon("FULLSCREEN", palette.accent, Modifier.size(metrics.iconSm))
                                        Text("Fullscreen", color = palette.textPrimary, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            if (nowProg != null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(metrics.radiusMd))
                                        .background(Color(0x30000000))
                                        .padding(metrics.gapMd),
                                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("NOW: ${nowProg.title}", color = palette.accent, fontSize = metrics.labelSp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text("${formatClock(nowProg.startMs)} - ${formatClock(nowProg.endMs)}", color = palette.textMuted, fontSize = metrics.captionSp)
                                    }
                                    LinearProgressIndicator(
                                        progress = { nowProg.progressFraction() },
                                        color = palette.accent,
                                        trackColor = Color(0x28FFFFFF),
                                        modifier = Modifier.fillMaxWidth().height(metrics.progressBarHeight).clip(RoundedCornerShape(metrics.scaledDp(2f)))
                                    )
                                    if (nextProg != null) {
                                        Text("NEXT: ${nextProg.title}", color = palette.textSecondary, fontSize = metrics.captionSp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
 * Focus-trapped modal recovery dialog shown on Live TV when a channel fails or hits geo-blocks.
 * Offers clear Live TV actions (Refresh Channel, Auto-Retry toggle, ShreeVPN, Next CH) with guaranteed TV D-Pad operability.
 */
@Composable
private fun LiveTvGeoBypassRecoveryCard(
    diagnostic: BrowserVpnManager.StreamFailureDiagnostic,
    channelName: String,
    settings: NexusSettingsState,
    palette: NexusPalette,
    hasNextChannel: Boolean,
    onToggleAutoRetry: () -> Unit,
    onQuickVpnBypass: () -> Unit,
    onOpenVpn: () -> Unit,
    onRetry: () -> Unit,
    onNextChannel: () -> Unit,
    onDismiss: () -> Unit
) {
    val primaryRefreshFocus = remember { FocusRequester() }
    val activeVpnNode = BrowserVpnManager.activeRelayNode
    val vpnBypassLabel = if (settings.browserVpnEnabled) "Switch Relay" else "Bypass w/ ShreeVPN"
    val vpnCountryLabel = activeVpnNode?.let { "${it.countryCode} • Country" } ?: "Pick Country"

    Dialog(
        onDismissRequest = onDismiss,
        properties = NexusDialogProperties
    ) {
        NexusResponsiveDialogHost {
            val metrics = LocalNexusMetrics.current
            val tokens = LocalNexusTokens.current
            BackHandler(enabled = true) { onDismiss() }
            TvModalFocusAnchor(
                focusRequester = primaryRefreshFocus,
                enabled = true,
                keys = arrayOf("liveRecoveryModal", channelName, diagnostic.headline)
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB803080C))
                    .tvScrimDismiss { onDismiss() }
                    .nexusDialogSafePadding(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = metrics.dialogWidthMedium)
                        .clip(RoundedCornerShape(tokens.radiusXl))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                        .border(
                            width = metrics.hairlineWidth,
                            color = palette.glassHairline,
                            shape = RoundedCornerShape(tokens.radiusXl)
                        )
                        .tvModalSurface(onDismiss = onDismiss, lockFocusExit = true)
                        .padding(metrics.dialogInnerPad),
                    verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.badgeSquareSize)
                                .clip(RoundedCornerShape(tokens.radiusMd))
                                .background(palette.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconMd))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$channelName • ${diagnostic.headline}",
                                color = palette.textPrimary,
                                fontSize = metrics.bodySp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = diagnostic.detail,
                                color = palette.textSecondary,
                                fontSize = metrics.captionSp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(metrics.toolbarBtnHeight)
                                .testTag("livetv_geo_dismiss_btn")
                                .cinemaCircleFocusable(palette.accent) { onDismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
                        }
                    }

                    // Row 1: Primary Retry & Back controls (+ Next CH)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1.1f)
                                .focusRequester(primaryRefreshFocus)
                                .testTag("livetv_geo_retry_btn")
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusMd) {
                                    onRetry()
                                }
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconXs))
                            Spacer(Modifier.width(tokens.spaceXs))
                            Text(
                                text = "Retry",
                                color = palette.textPrimary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .testTag("livetv_geo_back_btn")
                                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd) {
                                    onDismiss()
                                }
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VectorIcon("BACK", palette.textSecondary, Modifier.size(metrics.iconXs))
                            Spacer(Modifier.width(tokens.spaceXs))
                            Text(
                                text = "Back",
                                color = palette.textSecondary,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }

                        if (hasNextChannel) {
                            Row(
                                modifier = Modifier
                                    .weight(0.9f)
                                    .testTag("livetv_geo_next_btn")
                                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusMd) {
                                        onNextChannel()
                                    }
                                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Next CH",
                                    color = palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Row 2: ShreeVPN recovery actions & Auto-Retry toggle directly underneath Retry & Back
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1.25f)
                                .testTag("livetv_geo_vpn_bypass_btn")
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = settings.browserVpnEnabled,
                                    cornerRadius = tokens.radiusMd
                                ) {
                                    onQuickVpnBypass()
                                }
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VectorIcon("VPN", palette.accent, Modifier.size(metrics.iconXs))
                            Spacer(Modifier.width(tokens.spaceXs))
                            Text(
                                text = vpnBypassLabel,
                                color = palette.accent,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .testTag("livetv_geo_open_vpn_btn")
                                .tvGlassFocusable(
                                    palette = palette,
                                    cornerRadius = tokens.radiusMd
                                ) {
                                    onOpenVpn()
                                }
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VectorIcon("SLIDERS", palette.textPrimary, Modifier.size(metrics.iconXs))
                            Spacer(Modifier.width(tokens.spaceXs))
                            Text(
                                text = vpnCountryLabel,
                                color = palette.textPrimary,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier
                                .weight(1.05f)
                                .testTag("livetv_geo_autoretry_btn")
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = settings.liveTvAutoReconnect,
                                    cornerRadius = tokens.radiusMd
                                ) {
                                    onToggleAutoRetry()
                                }
                                .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (settings.liveTvAutoReconnect) "Auto-Retry: ON" else "Auto-Retry: OFF",
                                color = if (settings.liveTvAutoReconnect) Color(0xFF6EE7B7) else palette.textSecondary,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class LiveVideoSurfaceArgs(
    val player: ExoPlayer,
    val resizeMode: Int,
    val aiEnhanceMode: AiEnhanceMode,
    val aiEnhanceStrength: Float,
    val splitCompare: Boolean,
    val modifier: Modifier
)

// Reusable GPU GLSL AI-Enhance ExoPlayer surface host for both Mini-Preview and Fullscreen Live TV
@OptIn(UnstableApi::class)
@Composable
private fun LiveVideoSurface(
    player: ExoPlayer,
    resizeMode: Int,
    aiEnhanceMode: AiEnhanceMode,
    aiEnhanceStrength: Float,
    splitCompare: Boolean,
    onRefsReady: (AspectRatioFrameLayout, AiEnhanceVideoView) -> Unit,
    modifier: Modifier = Modifier
) {
    var localAspect by remember { mutableStateOf<AspectRatioFrameLayout?>(null) }
    var localGlView by remember { mutableStateOf<AiEnhanceVideoView?>(null) }
    var lastAttachedPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FrameLayout(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                keepScreenOn = true
                isFocusable = false
                isFocusableInTouchMode = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                val aspectFrame = AspectRatioFrameLayout(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER
                    )
                    this.resizeMode = resizeMode
                }
                val glVideo = AiEnhanceVideoView(ctx, initialMode = aiEnhanceMode).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    setEnhanceStrength(aiEnhanceStrength)
                    setSplitCompare(splitCompare)
                    attachPlayer(player)
                }
                aspectFrame.addView(glVideo)
                addView(aspectFrame)
                localAspect = aspectFrame
                localGlView = glVideo
                lastAttachedPlayer = player
                onRefsReady(aspectFrame, glVideo)
            }
        },
        update = {
            if (localAspect?.resizeMode != resizeMode) {
                localAspect?.resizeMode = resizeMode
            }
            localGlView?.setEnhanceMode(aiEnhanceMode)
            localGlView?.setEnhanceStrength(aiEnhanceStrength)
            localGlView?.setSplitCompare(splitCompare)
            if (lastAttachedPlayer !== player) {
                localGlView?.attachPlayer(player)
                lastAttachedPlayer = player
            }
        }
    )
}

// Lightweight Live TV Audio Language & Closed Captions / Subtitles Track Picker (anchored roll-up popover in fullscreen or modal dialog).
@OptIn(UnstableApi::class)
@Composable
private fun BoxScope.LiveAudioSubtitleSheet(
    visible: Boolean,
    player: ExoPlayer,
    tracksRevision: Int = 0,
    palette: NexusPalette,
    anchorRegistry: PopoverAnchorRegistry? = null,
    anchorKey: String? = null,
    onTrackPicked: (String) -> Unit,
    onClose: () -> Unit
) {
    val sheetFocus = remember { FocusRequester() }

    val audioTracks = remember(player, tracksRevision) {
        buildList {
            player.currentTracks.groups.forEachIndexed { gIdx, grp ->
                if (grp.type == C.TRACK_TYPE_AUDIO) {
                    for (tIdx in 0 until grp.length) {
                        val supported = grp.isTrackSupported(tIdx)
                        val fmt = grp.getTrackFormat(tIdx)
                        val rawLang = fmt.language?.trim().orEmpty()
                        val langName = if (rawLang.isBlank() || rawLang.equals("und", ignoreCase = true)) {
                            null
                        } else {
                            runCatching {
                                Locale.forLanguageTag(rawLang).getDisplayLanguage(Locale.ENGLISH)
                                    .takeIf { it.isNotBlank() && !it.equals(rawLang, ignoreCase = true) }
                                    ?: rawLang.uppercase(Locale.US)
                            }.getOrDefault(rawLang.uppercase(Locale.US))
                        }
                        val labelPart = fmt.label?.trim()?.takeIf { it.isNotBlank() && !it.equals(langName, ignoreCase = true) }
                        val base = when {
                            labelPart != null && langName != null -> "$labelPart ($langName)"
                            labelPart != null -> labelPart
                            langName != null -> langName
                            else -> "Audio Track ${size + 1}"
                        }
                        val ch = when (fmt.channelCount) {
                            6 -> " • 5.1"
                            8 -> " • 7.1"
                            in 1..5, 7 -> " • ${fmt.channelCount}ch"
                            else -> ""
                        }
                        val suffix = if (!supported) " [Unsupported]" else ""
                        add(Triple("$base$ch$suffix", gIdx to tIdx, grp.isTrackSelected(tIdx)))
                    }
                }
            }
        }
    }

    val textTracks = remember(player, tracksRevision) {
        buildList {
            player.currentTracks.groups.forEachIndexed { gIdx, grp ->
                if (grp.type == C.TRACK_TYPE_TEXT) {
                    for (tIdx in 0 until grp.length) {
                        if (grp.isTrackSupported(tIdx)) {
                            val fmt = grp.getTrackFormat(tIdx)
                            val lang = fmt.label ?: fmt.language?.uppercase(Locale.US) ?: "Subtitle ${size + 1}"
                            add(Triple(lang, gIdx to tIdx, grp.isTrackSelected(tIdx)))
                        }
                    }
                }
            }
        }
    }

    // Shared inner content reads active LocalNexusMetrics so both popover and modal dialog scale cleanly
    val sheetContent: @Composable (Modifier) -> Unit = { contentModifier ->
        val m = LocalNexusMetrics.current
        Column(
            modifier = contentModifier,
            verticalArrangement = Arrangement.spacedBy(m.gapMd)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Audio & Subtitles", color = palette.accent, fontSize = m.headingSp, fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .size(m.tabHeight)
                        .focusRequester(sheetFocus)
                        .cinemaCircleFocusable(palette.accent) { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(m.iconSm))
                }
            }

            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(m.gapSm)
            ) {
                Text(
                    text = "AUDIO LANGUAGE",
                    color = palette.textMuted,
                    fontSize = m.captionSp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = m.scaledSp(1f)
                )
                if (audioTracks.isEmpty()) {
                    Text("Single default audio track", color = palette.textSecondary, fontSize = m.labelSp)
                } else {
                    audioTracks.forEach { (label, idxPair, selected) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = m.radiusMd) {
                                    val grp = player.currentTracks.groups.getOrNull(idxPair.first) ?: return@tvGlassFocusable
                                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                        .setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, idxPair.second))
                                        .build()
                                    onTrackPicked("Audio: $label")
                                }
                                .padding(horizontal = m.padH, vertical = m.gapSm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, color = if (selected) palette.accent else Color.White, fontSize = m.bodySp, fontWeight = FontWeight.SemiBold)
                            if (selected) VectorIcon("CHECK", palette.accent, Modifier.size(m.iconSm))
                        }
                    }
                }

                Spacer(Modifier.height(m.gapXs))
                Text(
                    text = "CLOSED CAPTIONS / SUBTITLES",
                    color = palette.textMuted,
                    fontSize = m.captionSp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = m.scaledSp(1f)
                )
                val subsDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvGlassFocusable(palette = palette, isSelected = subsDisabled, cornerRadius = m.radiusMd) {
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .build()
                            onTrackPicked("Subtitles: Off")
                        }
                        .padding(horizontal = m.padH, vertical = m.gapSm),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Off", color = if (subsDisabled) palette.accent else Color.White, fontSize = m.bodySp, fontWeight = FontWeight.SemiBold)
                    if (subsDisabled) VectorIcon("CHECK", palette.accent, Modifier.size(m.iconSm))
                }
                textTracks.forEach { (label, idxPair, selected) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(palette = palette, isSelected = selected && !subsDisabled, cornerRadius = m.radiusMd) {
                                val grp = player.currentTracks.groups.getOrNull(idxPair.first) ?: return@tvGlassFocusable
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, idxPair.second))
                                    .build()
                                onTrackPicked("Subtitles: $label")
                            }
                            .padding(horizontal = m.padH, vertical = m.gapSm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = if (selected && !subsDisabled) palette.accent else Color.White, fontSize = m.bodySp, fontWeight = FontWeight.SemiBold)
                        if (selected && !subsDisabled) VectorIcon("CHECK", palette.accent, Modifier.size(m.iconSm))
                    }
                }
            }
        }
    }

    if (anchorRegistry != null && anchorKey != null) {
        val m = LocalNexusMetrics.current
        AnchoredRollUpPopover(
            visible = visible,
            registry = anchorRegistry,
            anchorKey = anchorKey,
            width = m.drawerWidthMedium.coerceAtLeast(m.scaledDp(310f)),
            palette = palette,
            defaultHorizontalBias = 0.62f,
            onDismiss = onClose,
            modifier = Modifier.zIndex(26f)
        ) {
            TvModalFocusAnchor(focusRequester = sheetFocus, enabled = visible, keys = arrayOf("liveAudioSub"))
            sheetContent(Modifier.fillMaxWidth().padding(m.padH))
        }
    } else if (visible) {
        Dialog(
            onDismissRequest = onClose,
            properties = NexusDialogProperties
        ) {
            NexusResponsiveDialogHost {
                TvModalFocusAnchor(focusRequester = sheetFocus, enabled = true, keys = arrayOf("liveAudioSub"))
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x4D020706))
                        .tvScrimDismiss { onClose() },
                    contentAlignment = Alignment.CenterEnd
                ) {
                    val m = LocalNexusMetrics.current
                    sheetContent(
                        Modifier
                            .nexusDialogSafePadding()
                            .fillMaxHeight()
                            .width(m.drawerWidthMedium)
                            .padding(m.gapMd)
                            .clip(RoundedCornerShape(m.radiusXl))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .tvModalSurface(onDismiss = onClose)
                            .padding(m.gapLg)
                    )
                }
            }
        }
    }
}

// Redesigned Cinema-Grade Live TV Setup Hub (Phone QR pairing, Remote M3U/Xtream forms, Local file picker, and Playlist manager)
private enum class LiveTvSetupHubTab(val label: String, val icon: String) {
    PHONE_QR("QR Setup", "QR_CODE"),
    M3U_URL("M3U URL", "LINK"),
    XTREAM("Xtream Codes", "CLOUD"),
    LOCAL_FILE("Local File", "FOLDER"),
    SAVED("Saved Playlists", "LIST")
}

@Composable
private fun IptvSourcesManagerSheet(
    sources: List<IptvPlaylistSource>,
    activeSourceId: String?,
    palette: NexusPalette,
    onSelectSource: (String) -> Unit,
    onAddSource: (IptvPlaylistSource) -> Unit,
    onDeleteSource: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeTab by remember {
        mutableStateOf(if (sources.isEmpty()) LiveTvSetupHubTab.PHONE_QR else LiveTvSetupHubTab.SAVED)
    }

    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var epgUrl by remember { mutableStateOf("") }
    var pickedLocalPath by remember { mutableStateOf("") }
    val pendingLocalId = remember { UUID.randomUUID().toString() }
    var errorNote by remember { mutableStateOf<String?>(null) }
    var successNote by remember { mutableStateOf<String?>(null) }

    // Keep latest onAddSource lambda via rememberUpdatedState so the LAN QR callback never closes over stale playlists.
    val latestOnAddSource by rememberUpdatedState(onAddSource)
    // Ephemeral LAN HTTP Companion Server running exclusively while Phone QR tab is visible
    var lanUrl by remember { mutableStateOf<String?>(null) }
    var lanStarting by remember { mutableStateOf(false) }
    var lanRestartNonce by remember { mutableIntStateOf(0) }
    val qrServer = remember(activeTab, lanRestartNonce) {
        if (activeTab != LiveTvSetupHubTab.PHONE_QR) null
        else TvPhoneBridgeServer(QrRemoteInputMode.LIVE_TV_PLAYLIST) { payload ->
            val cleanUrl = payload.url.trim()
            val cleanName = payload.name.trim().ifBlank { "Live TV Playlist" }
            val cleanEpg = payload.epgUrl.trim()
            if (payload.sourceType == "xtream") {
                if (cleanUrl.startsWith("http", ignoreCase = true) && payload.username.isNotBlank() && payload.password.isNotBlank()) {
                    successNote = "Received from Phone: $cleanName"
                    errorNote = null
                    latestOnAddSource(
                        IptvPlaylistSource(
                            name = cleanName,
                            typeId = IptvSourceType.XTREAM.id,
                            url = cleanUrl,
                            username = payload.username.trim(),
                            password = payload.password.trim(),
                            epgUrl = cleanEpg
                        )
                    )
                }
            } else if (cleanUrl.startsWith("http", ignoreCase = true)) {
                successNote = "Received from Phone: $cleanName"
                errorNote = null
                latestOnAddSource(
                    IptvPlaylistSource(
                        name = cleanName,
                        typeId = IptvSourceType.M3U_URL.id,
                        url = cleanUrl,
                        epgUrl = cleanEpg
                    )
                )
            }
        }
    }
    LaunchedEffect(qrServer) {
        if (qrServer == null) {
            lanUrl = null
            lanStarting = false
            return@LaunchedEffect
        }
        lanStarting = true
        lanUrl = null
        val startedUrl = withContext(Dispatchers.IO) { qrServer.start(context) }
        lanUrl = startedUrl
        lanStarting = false
    }
    DisposableEffect(qrServer) {
        onDispose { qrServer?.stop() }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val copiedPath = LiveTvEngine.importLocalM3uFile(context, uri, pendingLocalId)
                    pickedLocalPath = copiedPath
                    if (name.isBlank()) name = "Local M3U Playlist"
                    errorNote = null
                }.onFailure {
                    errorNote = it.message ?: "Failed to import M3U file"
                }
            }
        }
    }

    val closeFocus = remember { FocusRequester() }
    val tabRequesters = remember { LiveTvSetupHubTab.entries.associateWith { FocusRequester() } }
    val qrRefreshFocus = remember { FocusRequester() }
    val m3uNameFocus = remember { FocusRequester() }
    val xtreamNameFocus = remember { FocusRequester() }
    val localNameFocus = remember { FocusRequester() }
    val savedFirstFocus = remember { FocusRequester() }
    val initialTabAtOpen = remember { activeTab }
    val initialTabRequester = tabRequesters.getValue(initialTabAtOpen)

    Dialog(
        onDismissRequest = onClose,
        properties = NexusDialogProperties
    ) {
    NexusResponsiveDialogHost {
    // Anchor focus INSIDE the real Dialog window once on open (never yanks focus back when user switches tabs!)
    TvModalFocusAnchor(focusRequester = initialTabRequester, enabled = true, keys = arrayOf("iptvSetupHub"))
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x5C020706))
            .tvScrimDismiss { onClose() },
        contentAlignment = Alignment.Center
    ) {
        // Read safe-area-calibrated dialog viewport metrics inside NexusResponsiveDialogHost
        val modalMetrics = LocalNexusMetrics.current
        val modalTokens = LocalNexusTokens.current
        Column(
            modifier = Modifier
                .nexusDialogSafePadding()
                .width(modalMetrics.dialogWidthWide)
                .heightIn(max = modalMetrics.dialogMaxHeight)
                .clip(RoundedCornerShape(modalTokens.radiusXl))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .tvModalSurface(onDismiss = onClose)
                .padding(modalMetrics.dialogInnerPad),
            verticalArrangement = Arrangement.spacedBy(modalMetrics.gapLg)
        ) {
            // Modal Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(modalMetrics.gapMd)
                ) {
                    Box(
                        modifier = Modifier
                            .size(modalMetrics.badgeSquareSize)
                            .clip(RoundedCornerShape(modalMetrics.radiusMd))
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("LIVE_TV", palette.accent, Modifier.size(modalMetrics.iconMd))
                    }
                    Column {
                        Text(
                            text = "Live TV Setup Hub",
                            color = Color.White,
                            fontSize = modalMetrics.titleSp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Add playlists via phone QR scan, remote URL, or local file",
                            color = palette.textMuted,
                            fontSize = modalMetrics.labelSp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(modalMetrics.toolbarBtnHeight)
                        .focusRequester(closeFocus)
                        .focusProperties { down = tabRequesters.getValue(activeTab) }
                        .cinemaCircleFocusable(palette.accent) { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(modalMetrics.iconSm))
                }
            }

            // Top Navigation Tabs (never wrap in focusGroup/focusRestorer so D-Pad Down moves freely into tab forms)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(modalMetrics.radiusLg))
                    .background(Color.White.copy(alpha = 0.035f))
                    .padding(modalMetrics.gapXs),
                horizontalArrangement = Arrangement.spacedBy(modalMetrics.gapSm)
            ) {
                LiveTvSetupHubTab.entries.forEach { tab ->
                    val isSelected = activeTab == tab
                    val tabBadge = if (tab == LiveTvSetupHubTab.SAVED) " (${sources.size})" else ""
                    val activeFirstControl = when (activeTab) {
                        LiveTvSetupHubTab.PHONE_QR -> qrRefreshFocus
                        LiveTvSetupHubTab.M3U_URL -> m3uNameFocus
                        LiveTvSetupHubTab.XTREAM -> xtreamNameFocus
                        LiveTvSetupHubTab.LOCAL_FILE -> localNameFocus
                        LiveTvSetupHubTab.SAVED -> if (sources.isNotEmpty()) savedFirstFocus else FocusRequester.Default
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(tabRequesters.getValue(tab))
                            .focusProperties {
                                up = closeFocus
                                down = activeFirstControl
                            }
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isSelected,
                                cornerRadius = modalMetrics.radiusSm
                            ) {
                                activeTab = tab
                                errorNote = null
                            }
                            .padding(vertical = modalMetrics.gapSm, horizontal = modalMetrics.gapXs),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(modalMetrics.gapXs)
                        ) {
                            VectorIcon(
                                type = tab.icon,
                                tint = if (isSelected) palette.accent else palette.textSecondary,
                                modifier = Modifier.size(modalMetrics.iconSm)
                            )
                            Text(
                                text = "${tab.label}$tabBadge",
                                color = if (isSelected) palette.accent else palette.textPrimary,
                                fontSize = modalMetrics.labelSp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Tab Content
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
            ) {
                when (activeTab) {
                    LiveTvSetupHubTab.PHONE_QR -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = modalMetrics.gapXs),
                            horizontalArrangement = Arrangement.spacedBy(modalMetrics.scaledDp(22f)),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val activeUrl = lanUrl
                            if (activeUrl != null) {
                                TvQrCodeCard(
                                    data = activeUrl,
                                    size = modalMetrics.qrBoxSize,
                                    quietZonePadding = modalTokens.qrQuietZonePadding
                                )
                            } else if (lanStarting) {
                                Box(
                                    modifier = Modifier
                                        .size(modalMetrics.qrBoxSize)
                                        .clip(RoundedCornerShape(modalMetrics.radiusLg))
                                        .background(Color(0x30FFFFFF)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = palette.accent,
                                        strokeWidth = modalMetrics.scaledDp(2f)
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(modalMetrics.qrBoxSize)
                                        .clip(RoundedCornerShape(modalMetrics.radiusLg))
                                        .background(palette.danger.copy(alpha = 0.10f))
                                        .padding(modalMetrics.padH),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Connect TV to Wi-Fi or Ethernet for Phone QR Setup",
                                        color = palette.textPrimary,
                                        fontSize = modalMetrics.bodySp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(modalMetrics.gapMd)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(modalMetrics.radiusSm))
                                        .background(palette.accent.copy(alpha = 0.2f))
                                        .padding(horizontal = modalMetrics.gapSm, vertical = modalMetrics.scaledDp(3f))
                                ) {
                                    Text(
                                        text = "⚡ INSTANT PHONE SETUP",
                                        color = palette.accent,
                                        fontSize = modalMetrics.captionSp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "1. Open camera on your phone or tablet\n2. Scan this QR code (must be on same Wi-Fi)\n3. Paste your M3U link or Xtream login and hit Send",
                                    color = palette.textPrimary,
                                    fontSize = modalMetrics.bodySp,
                                    lineHeight = modalMetrics.scaledSp(18f)
                                )
                                Text(
                                    text = when {
                                        activeUrl != null -> activeUrl
                                        lanStarting -> "Starting LAN companion..."
                                        else -> "No active Wi-Fi / LAN IP found"
                                    },
                                    color = if (activeUrl != null) palette.accent else palette.textMuted,
                                    fontSize = modalMetrics.labelSp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(modalMetrics.radiusMd))
                                        .background(palette.accent.copy(alpha = 0.10f))
                                        .padding(horizontal = modalMetrics.gapMd, vertical = modalMetrics.gapSm)
                                )
                                Row(
                                    modifier = Modifier
                                        .focusRequester(qrRefreshFocus)
                                        .focusProperties { up = tabRequesters.getValue(LiveTvSetupHubTab.PHONE_QR) }
                                        .tvGlassFocusable(palette = palette, cornerRadius = modalMetrics.radiusSm) {
                                            lanRestartNonce++
                                        }
                                        .padding(horizontal = modalMetrics.padH, vertical = modalMetrics.gapSm),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(modalMetrics.gapSm)
                                ) {
                                    VectorIcon("REFRESH", palette.accent, Modifier.size(modalMetrics.iconSm))
                                    Text("Refresh QR", color = palette.textPrimary, fontSize = modalMetrics.labelSp, fontWeight = FontWeight.SemiBold)
                                }
                                if (successNote != null) {
                                    Text(
                                        text = "✓ $successNote",
                                        color = palette.accent,
                                        fontSize = modalMetrics.bodySp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    LiveTvSetupHubTab.M3U_URL -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(modalMetrics.gapMd)
                        ) {
                            GlassInputField(
                                placeholder = "Playlist Name (e.g. Telugu Live TV)",
                                value = name,
                                onValueChange = { name = it },
                                palette = palette,
                                focusRequester = m3uNameFocus,
                                focusModifier = Modifier.focusProperties { up = tabRequesters.getValue(LiveTvSetupHubTab.M3U_URL) }
                            )
                            GlassInputField("M3U / M3U8 URL (https://.../playlist.m3u)", url, { url = it }, palette)
                            GlassInputField("Optional XMLTV EPG URL (.xml / .xml.gz)", epgUrl, { epgUrl = it }, palette)

                            errorNote?.let { note ->
                                Text(note, color = palette.danger, fontSize = modalMetrics.labelSp)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = modalMetrics.radiusMd) {
                                        val cleanName = name.trim().ifBlank { "Live TV Playlist" }
                                        if (!url.trim().startsWith("http", ignoreCase = true)) {
                                            errorNote = "Enter a valid http:// or https:// M3U URL"
                                            return@tvGlassFocusable
                                        }
                                        onAddSource(
                                            IptvPlaylistSource(
                                                name = cleanName,
                                                typeId = IptvSourceType.M3U_URL.id,
                                                url = url.trim(),
                                                epgUrl = epgUrl.trim()
                                            )
                                        )
                                        activeTab = LiveTvSetupHubTab.SAVED
                                    }
                                    .padding(vertical = modalMetrics.gapMd),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(modalMetrics.iconSm))
                                Spacer(Modifier.width(modalMetrics.gapSm))
                                Text("Save & Load Channels", color = Color.White, fontSize = modalMetrics.bodySp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    LiveTvSetupHubTab.XTREAM -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(modalMetrics.gapMd)
                        ) {
                            GlassInputField(
                                placeholder = "Playlist Name (e.g. Xtream IPTV)",
                                value = name,
                                onValueChange = { name = it },
                                palette = palette,
                                focusRequester = xtreamNameFocus,
                                focusModifier = Modifier.focusProperties { up = tabRequesters.getValue(LiveTvSetupHubTab.XTREAM) }
                            )
                            GlassInputField("Portal Server URL (http://host:port)", url, { url = it }, palette)
                            GlassInputField("Xtream Username", username, { username = it }, palette)
                            GlassInputField("Xtream Password", password, { password = it }, palette)
                            GlassInputField("Optional XMLTV EPG URL (.xml / .xml.gz)", epgUrl, { epgUrl = it }, palette)

                            errorNote?.let { note ->
                                Text(note, color = palette.danger, fontSize = modalMetrics.labelSp)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = modalMetrics.radiusMd) {
                                        val cleanName = name.trim().ifBlank { "Xtream Playlist" }
                                        if (!url.trim().startsWith("http", ignoreCase = true) || username.isBlank() || password.isBlank()) {
                                            errorNote = "Enter Portal Server URL, Username, and Password"
                                            return@tvGlassFocusable
                                        }
                                        onAddSource(
                                            IptvPlaylistSource(
                                                name = cleanName,
                                                typeId = IptvSourceType.XTREAM.id,
                                                url = url.trim(),
                                                username = username.trim(),
                                                password = password.trim(),
                                                epgUrl = epgUrl.trim()
                                            )
                                        )
                                        activeTab = LiveTvSetupHubTab.SAVED
                                    }
                                    .padding(vertical = modalMetrics.gapMd),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(modalMetrics.iconSm))
                                Spacer(Modifier.width(modalMetrics.gapSm))
                                Text("Connect & Load Channels", color = Color.White, fontSize = modalMetrics.bodySp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    LiveTvSetupHubTab.LOCAL_FILE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(modalMetrics.gapMd)
                        ) {
                            GlassInputField(
                                placeholder = "Playlist Name",
                                value = name,
                                onValueChange = { name = it },
                                palette = palette,
                                focusRequester = localNameFocus,
                                focusModifier = Modifier.focusProperties { up = tabRequesters.getValue(LiveTvSetupHubTab.LOCAL_FILE) }
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = pickedLocalPath.isNotBlank(),
                                        cornerRadius = modalMetrics.radiusMd
                                    ) {
                                        filePicker.launch(arrayOf("*/*"))
                                    }
                                    .padding(horizontal = modalMetrics.padH, vertical = modalMetrics.gapMd),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(modalMetrics.gapMd)
                            ) {
                                VectorIcon("FOLDER", palette.accent, Modifier.size(modalMetrics.iconMd))
                                Text(
                                    text = if (pickedLocalPath.isNotBlank()) "Selected: ${pickedLocalPath.substringAfterLast('/')}" else "Choose .m3u / .m3u8 file from TV storage...",
                                    color = palette.textPrimary,
                                    fontSize = modalMetrics.bodySp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            GlassInputField("Optional XMLTV EPG URL", epgUrl, { epgUrl = it }, palette)

                            errorNote?.let { note ->
                                Text(note, color = palette.danger, fontSize = modalMetrics.labelSp)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = modalMetrics.radiusMd) {
                                        val cleanName = name.trim().ifBlank { "Local M3U Playlist" }
                                        if (pickedLocalPath.isBlank()) {
                                            errorNote = "Please select a local .m3u file first"
                                            return@tvGlassFocusable
                                        }
                                        onAddSource(
                                            IptvPlaylistSource(
                                                id = pendingLocalId,
                                                name = cleanName,
                                                typeId = IptvSourceType.M3U_LOCAL.id,
                                                localFilePath = pickedLocalPath,
                                                epgUrl = epgUrl.trim()
                                            )
                                        )
                                        activeTab = LiveTvSetupHubTab.SAVED
                                    }
                                    .padding(vertical = modalMetrics.gapMd),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(modalMetrics.iconSm))
                                Spacer(Modifier.width(modalMetrics.gapSm))
                                Text("Import & Load Channels", color = Color.White, fontSize = modalMetrics.bodySp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    LiveTvSetupHubTab.SAVED -> {
                        if (sources.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = modalMetrics.scaledDp(24f)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(modalMetrics.gapSm)
                            ) {
                                Text("No playlists added yet", color = palette.textSecondary, fontSize = modalMetrics.bodySp, fontWeight = FontWeight.SemiBold)
                                Text("Scan the Phone QR code or enter an M3U URL to load your channels.", color = palette.textMuted, fontSize = modalMetrics.labelSp)
                            }
                        } else {
                            val stableSavedSources = remember(sources) { sources.distinctBy { it.id } }
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = modalMetrics.pctH(0.48f, min = modalMetrics.scaledDp(180f), max = modalMetrics.scaledDp(290f))),
                                verticalArrangement = Arrangement.spacedBy(modalMetrics.gapSm)
                            ) {
                                itemsIndexed(
                                    items = stableSavedSources,
                                    key = { _, src -> "saved_src_${src.id}" },
                                    contentType = { _, _ -> "live_saved_source_row" }
                                ) { idx, src ->
                                    val isCurrentSource = src.id == activeSourceId
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(modalMetrics.gapSm)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .then(
                                                    if (idx == 0) {
                                                        Modifier
                                                            .focusRequester(savedFirstFocus)
                                                            .focusProperties { up = tabRequesters.getValue(LiveTvSetupHubTab.SAVED) }
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    isSelected = isCurrentSource,
                                                    cornerRadius = modalMetrics.radiusMd
                                                ) {
                                                    onSelectSource(src.id)
                                                }
                                                .padding(horizontal = modalMetrics.padH, vertical = modalMetrics.gapSm),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = src.name,
                                                    color = if (isCurrentSource) palette.accent else Color.White,
                                                    fontSize = modalMetrics.bodySp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${src.type.label}  •  ${src.lastChannelCount} channels",
                                                    color = palette.textMuted,
                                                    fontSize = modalMetrics.captionSp
                                                )
                                            }
                                            if (isCurrentSource) {
                                                Text(
                                                    text = "ACTIVE",
                                                    color = palette.accent,
                                                    fontSize = modalMetrics.captionSp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .tvGlassFocusable(palette = palette, cornerRadius = modalMetrics.radiusSm, borderlessWhenIdle = true) {
                                                    onDeleteSource(src.id)
                                                }
                                                .padding(modalMetrics.gapSm)
                                        ) {
                                            VectorIcon("TRASH", palette.danger, Modifier.size(modalMetrics.iconSm))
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
    }
    }
}

@Composable
private fun GlassInputField(
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    palette: NexusPalette,
    focusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier
) {
    // Scale dialog text input font size and padding dynamically from active metrics
    val metrics = LocalNexusMetrics.current
    TvGlassTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        palette = palette,
        fontSize = metrics.bodySp,
        cornerRadius = metrics.radiusMd,
        horizontalPadding = metrics.padH,
        verticalPadding = metrics.gapMd,
        backgroundColor = Color(0x45000000),
        focusRequester = focusRequester,
        focusModifier = focusModifier,
        modifier = Modifier.fillMaxWidth()
    )
}

// Formats EPG clock timestamps using the shared ThreadLocal formatter.
private fun formatClock(epochMs: Long): String = NexusFormatters.formatClockHm(epochMs)

// Dedicated Live TV Settings panel: renders as an anchored roll-up popover in fullscreen or a modal drawer from the workspace header.
@Composable
private fun BoxScope.LiveTvSettingsDrawer(
    settings: NexusSettingsState,
    palette: NexusPalette,
    visible: Boolean = true,
    anchorRegistry: PopoverAnchorRegistry? = null,
    anchorKey: String? = null,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onOpenVpn: () -> Unit = {},
    onClose: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val settingsDrawerRequester = remember { FocusRequester() }
    var expandedSection by remember { mutableStateOf<String?>(null) }

    // Shared settings content body rendered either inside AnchoredRollUpPopover or a standalone modal Dialog.
    val settingsBody: @Composable (Modifier) -> Unit = { bodyModifier ->
        Column(
            modifier = bodyModifier,
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            // Drawer Header with crisp Vector Gear icon & protected Close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                ) {
                    Box(
                        modifier = Modifier
                            .size(metrics.badgeSquareSize)
                            .clip(RoundedCornerShape(metrics.radiusMd))
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("GEAR", palette.accent, Modifier.size(metrics.iconMd))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live TV Settings",
                            color = palette.textPrimary,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Tap any section to expand options",
                            color = palette.textMuted,
                            fontSize = metrics.captionSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(metrics.badgeSquareSize)
                        .focusRequester(settingsDrawerRequester)
                        .cinemaCircleFocusable(palette.accent) { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                // Quick-access ShreeVPN Pro row for bypassing geo-blocked Live TV feeds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("livetv_drawer_open_vpn")
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = settings.browserVpnEnabled,
                            cornerRadius = metrics.radiusMd
                        ) {
                            onOpenVpn()
                        }
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VectorIcon(
                        "VPN",
                        if (settings.browserVpnEnabled) palette.accent else palette.textMuted,
                        Modifier.size(metrics.iconMd)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ShreeVPN Pro (Geo-Bypass)",
                            color = palette.textPrimary,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = if (settings.browserVpnEnabled) {
                                BrowserVpnManager.activeRelayNode?.let { "${it.flag} ${it.countryName} (${it.pingMs}ms)" }
                                    ?: settings.browserVpnMode.label
                            } else {
                                "Direct • Tap to unlock region-blocked channels"
                            },
                            color = if (settings.browserVpnEnabled) palette.accent else palette.textMuted,
                            fontSize = metrics.captionSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = if (settings.browserVpnEnabled) "ON" else "OPEN",
                        color = if (settings.browserVpnEnabled) palette.accent else palette.textSecondary,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                // 1. Live TV UI Layout Switcher
                NexusCollapsibleSection(
                    title = "Live TV UI Layout",
                    summary = settings.liveTvUiMode.label,
                    expanded = expandedSection == "layout",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "layout") null else "layout" }
                ) {
                    LiveTvUiMode.entries.forEach { uiMode ->
                        val active = settings.liveTvUiMode == uiMode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusMd) {
                                    onUpdateSettings(settings.copy(liveTvUiModeId = uiMode.id))
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = uiMode.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.bodySp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = uiMode.subtitle,
                                    color = palette.textMuted,
                                    fontSize = metrics.captionSp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (active) {
                                Text(
                                    text = "ACTIVE",
                                    color = palette.accent,
                                    fontSize = metrics.microSp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }

                // 2. Live Buffer & Channel Zapping Speed
                NexusCollapsibleSection(
                    title = "Buffer & Zapping Speed",
                    summary = settings.liveTvBufferProfile.label,
                    expanded = expandedSection == "buffer",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "buffer") null else "buffer" }
                ) {
                    LiveTvBufferProfile.entries.forEach { prof ->
                        val active = settings.liveTvBufferProfile == prof
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusMd) {
                                    onUpdateSettings(settings.copy(liveTvBufferProfileId = prof.id))
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = prof.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.bodySp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = prof.subtitle,
                                    color = palette.textMuted,
                                    fontSize = metrics.captionSp
                                )
                            }
                            if (active) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconSm))
                            }
                        }
                    }
                }

                // 3. Video Decoder & Aspect Ratio
                NexusCollapsibleSection(
                    title = "Decoder & Aspect Ratio",
                    summary = "${settings.liveTvDecoderPriority.label.substringBefore(" ")} • ${settings.liveTvAspectPreset.label}",
                    expanded = expandedSection == "video",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "video") null else "video" }
                ) {
                    val liveHwContext = LocalContext.current
                    val liveHwSnapshot = remember(liveHwContext) { DeviceHardwareCapabilities.inspect(liveHwContext) }
                    Text(
                        text = liveHwSnapshot.capabilitySummary,
                        color = palette.accent,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = liveHwSnapshot.recommendationHint,
                        color = palette.textMuted,
                        fontSize = metrics.microSp
                    )
                    Text("VIDEO DECODER", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        DecoderPriority.entries.forEach { dec ->
                            val active = settings.liveTvDecoderPriority == dec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(liveTvDecoderPriorityId = dec.id))
                                    }
                                    .padding(vertical = metrics.gapSm, horizontal = metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dec.label.replace(" Fallback", "").replace(" Balanced", ""),
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Text("DEFAULT ASPECT RATIO", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        LiveTvAspectPreset.entries.forEach { asp ->
                            val active = settings.liveTvAspectPreset == asp
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(liveTvAspectPresetId = asp.id))
                                    }
                                    .padding(vertical = metrics.gapSm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = asp.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // 4. Stream Quality Cap & AI+ GPU Enhance
                NexusCollapsibleSection(
                    title = "Quality Cap & AI+ Picture",
                    summary = "${settings.streamQualityCap.shortLabel} • ${settings.effectiveAiEnhanceMode.shortLabel.replace("AI+ ", "")}",
                    expanded = expandedSection == "picture",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "picture") null else "picture" }
                ) {
                    Text("STREAM QUALITY CAP", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        StreamQualityCap.entries.forEach { cap ->
                            val active = settings.streamQualityCap == cap
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(streamQualityCapId = cap.id))
                                    }
                                    .padding(vertical = metrics.gapSm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = cap.shortLabel,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Text("AI+ GPU SUPER-RESOLUTION", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    AiEnhanceMode.entries.chunked(3).forEach { rowModes ->
                        Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                            rowModes.forEach { mode ->
                                val active = settings.effectiveAiEnhanceMode == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                            onUpdateSettings(
                                                settings.copy(
                                                    aiEnhanceEnabled = mode != AiEnhanceMode.OFF,
                                                    aiEnhanceModeId = mode.id
                                                )
                                            )
                                        }
                                        .padding(vertical = metrics.gapSm, horizontal = metrics.gapXs),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = mode.shortLabel.replace("AI+ ", ""),
                                        color = if (active) palette.accent else palette.textPrimary,
                                        fontSize = metrics.captionSp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Stream User-Agent & Overlay Auto-Hide
                NexusCollapsibleSection(
                    title = "User-Agent & Overlay Timer",
                    summary = "${settings.liveTvUserAgent.label} • ${settings.liveTvOsdTimeoutSec}s",
                    expanded = expandedSection == "network",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "network") null else "network" }
                ) {
                    Text("IPTV STREAM USER-AGENT", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        LiveTvUserAgentPreset.entries.forEach { ua ->
                            val active = settings.liveTvUserAgent == ua
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(liveTvUserAgentId = ua.id))
                                    }
                                    .padding(vertical = metrics.gapSm, horizontal = metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ua.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text("FULLSCREEN OVERLAY AUTO-HIDE", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        listOf(3, 5, 8, 12).forEach { sec ->
                            val active = settings.liveTvOsdTimeoutSec == sec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(liveTvOsdTimeoutSec = sec))
                                    }
                                    .padding(vertical = metrics.gapSm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${sec}s",
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // 6. Stream Check Timeout & Auto-Retry Tuning
                NexusCollapsibleSection(
                    title = "Stream Check & Auto-Retry",
                    summary = "${settings.liveTvLoadTimeoutSec}s • ${settings.liveTvMaxAutoRetries} retries",
                    expanded = expandedSection == "watchdog",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "watchdog") null else "watchdog" }
                ) {
                    Text("LOAD CHECK TIMEOUT", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        listOf(6, 10, 15, 25).forEach { sec ->
                            val active = settings.liveTvLoadTimeoutSec == sec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(liveTvLoadTimeoutSec = sec))
                                    }
                                    .padding(vertical = metrics.gapSm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${sec}s",
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Text("MAX AUTO-RETRIES ON STALL / DROP", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        listOf(0, 1, 2, 3, 5).forEach { count ->
                            val active = settings.liveTvMaxAutoRetries == count
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(liveTvMaxAutoRetries = count))
                                    }
                                    .padding(vertical = metrics.gapSm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (count == 0) "Off" else "${count}x",
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Text("WAIT BETWEEN RETRIES", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        listOf(1, 2, 4).forEach { delaySec ->
                            val active = settings.liveTvAutoRetryDelaySec == delaySec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(liveTvAutoRetryDelaySec = delaySec))
                                    }
                                    .padding(vertical = metrics.gapSm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${delaySec}s",
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(palette = palette, isSelected = settings.liveTvAutoSkipDead, cornerRadius = metrics.radiusSm) {
                                onUpdateSettings(settings.copy(liveTvAutoSkipDead = !settings.liveTvAutoSkipDead))
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Auto-Skip Offline Channels on Zap",
                            color = palette.textPrimary,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (settings.liveTvAutoSkipDead) "ON" else "OFF",
                            color = if (settings.liveTvAutoSkipDead) palette.accent else palette.textMuted,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // 7. Startup & Timeshift Buffer
                NexusCollapsibleSection(
                    title = "Startup & Timeshift Buffer",
                    summary = "${settings.liveTvStartupMode.label.substringBefore(" ")} • ${if (settings.liveTvTimeshiftMinutes == 0) "Off" else "${settings.liveTvTimeshiftMinutes}m"}",
                    expanded = expandedSection == "startup",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "startup") null else "startup" }
                ) {
                    Text("STARTUP BEHAVIOR ON OPEN", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    LiveTvStartupMode.entries.forEach { mode ->
                        val active = settings.liveTvStartupMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusMd) {
                                    onUpdateSettings(
                                        settings.copy(
                                            liveTvStartupModeId = mode.id,
                                            liveTvAutoPlayLast = mode != LiveTvStartupMode.MANUAL
                                        )
                                    )
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.bodySp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(text = mode.subtitle, color = palette.textMuted, fontSize = metrics.captionSp)
                            }
                            if (active) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(metrics.iconSm))
                            }
                        }
                    }
                    Text("LIVE TIMESHIFT BUFFER", color = palette.textMuted, fontSize = metrics.microSp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                        listOf(0, 3, 5, 10, 15).forEach { mins ->
                            val active = settings.liveTvTimeshiftMinutes == mins
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = metrics.radiusSm) {
                                        onUpdateSettings(settings.copy(liveTvTimeshiftMinutes = mins))
                                    }
                                    .padding(vertical = metrics.gapSm),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (mins == 0) "Off" else "${mins}m",
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = metrics.captionSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // 7. Live TV Behavior Toggles
                val activeTogglesCount = listOf(
                    settings.liveTvDirectFullscreenOnSelect,
                    settings.dialogueBoostEnabled,
                    settings.liveTvAutoReconnect,
                    settings.liveTvMiniPreviewEnabled,
                    settings.liveTvPipOnHome,
                    settings.liveTvShowChannelNumbers,
                    settings.showLivePlayerStats
                ).count { it }
                NexusCollapsibleSection(
                    title = "Playback & HUD Toggles",
                    summary = "$activeTogglesCount/7 ON",
                    expanded = expandedSection == "behavior",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "behavior") null else "behavior" }
                ) {
                    LiveSettingToggleRow(
                        title = "Direct Fullscreen on Channel Click",
                        subtitle = "Jump straight into fullscreen when picking a channel",
                        checked = settings.liveTvDirectFullscreenOnSelect,
                        palette = palette
                    ) { onUpdateSettings(settings.copy(liveTvDirectFullscreenOnSelect = !settings.liveTvDirectFullscreenOnSelect)) }

                    LiveSettingToggleRow(
                        title = "Voice / Dialogue Clarity Boost",
                        subtitle = "Lifts speech & commentary clarity on low-volume feeds",
                        checked = settings.dialogueBoostEnabled,
                        palette = palette
                    ) { onUpdateSettings(settings.copy(dialogueBoostEnabled = !settings.dialogueBoostEnabled)) }

                    LiveSettingToggleRow(
                        title = "Auto-Reconnect Dropped Streams",
                        subtitle = "Automatically retries stalled or broken live feeds",
                        checked = settings.liveTvAutoReconnect,
                        palette = palette
                    ) { onUpdateSettings(settings.copy(liveTvAutoReconnect = !settings.liveTvAutoReconnect)) }

                    LiveSettingToggleRow(
                        title = "Live Mini-Preview While Browsing",
                        subtitle = "Turn off to save Wi-Fi data until opening Fullscreen",
                        checked = settings.liveTvMiniPreviewEnabled,
                        palette = palette
                    ) { onUpdateSettings(settings.copy(liveTvMiniPreviewEnabled = !settings.liveTvMiniPreviewEnabled)) }

                    LiveSettingToggleRow(
                        title = "Android PiP on Home (Fullscreen)",
                        subtitle = "Optional: shrink fullscreen Live TV to OS Picture-in-Picture on Home",
                        checked = settings.liveTvPipOnHome,
                        palette = palette
                    ) { onUpdateSettings(settings.copy(liveTvPipOnHome = !settings.liveTvPipOnHome)) }

                    LiveSettingToggleRow(
                        title = "Show Channel Numbers (001, 002...)",
                        subtitle = "Display channel index numbers in lists & fullscreen",
                        checked = settings.liveTvShowChannelNumbers,
                        palette = palette
                    ) { onUpdateSettings(settings.copy(liveTvShowChannelNumbers = !settings.liveTvShowChannelNumbers)) }

                    LiveSettingToggleRow(
                        title = "Live Player Stats HUD (FPS / Drops / Buffer)",
                        subtitle = "Show real-time codec, fps, dropped frames & buffer depth",
                        checked = settings.showLivePlayerStats,
                        palette = palette
                    ) { onUpdateSettings(settings.copy(showLivePlayerStats = !settings.showLivePlayerStats)) }
                }
            }
        }
    }

    if (anchorRegistry != null && anchorKey != null) {
        AnchoredRollUpPopover(
            visible = visible,
            registry = anchorRegistry,
            anchorKey = anchorKey,
            width = metrics.drawerWidthMedium.coerceAtLeast(metrics.scaledDp(350f, min = 260f, max = 420f)),
            palette = palette,
            defaultHorizontalBias = 0.88f,
            onDismiss = onClose,
            modifier = Modifier.zIndex(27f)
        ) {
            TvModalFocusAnchor(focusRequester = settingsDrawerRequester, enabled = visible, keys = arrayOf("liveTvSettingsPopover"))
            settingsBody(Modifier.fillMaxWidth().padding(metrics.dialogInnerPad))
        }
    } else if (visible) {
        Dialog(
            onDismissRequest = onClose,
            properties = NexusDialogProperties
        ) {
            NexusResponsiveDialogHost {
                TvModalFocusAnchor(focusRequester = settingsDrawerRequester, enabled = true, keys = arrayOf("liveTvSettingsDrawer"))
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x4D020706))
                        .tvScrimDismiss { onClose() },
                    contentAlignment = Alignment.CenterEnd
                ) {
                    val drawerMetrics = LocalNexusMetrics.current
                    settingsBody(
                        Modifier
                            .nexusDialogSafePadding()
                            .fillMaxHeight()
                            .width(drawerMetrics.drawerWidthWide)
                            .padding(drawerMetrics.gapMd)
                            .clip(RoundedCornerShape(drawerMetrics.radiusXl))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .tvModalSurface(onDismiss = onClose)
                            .padding(drawerMetrics.gapLg)
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveSettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    palette: NexusPalette,
    onToggle: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = checked, cornerRadius = metrics.radiusMd) { onToggle() }
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = metrics.gapMd)) {
            Text(text = title, color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = palette.textMuted, fontSize = metrics.captionSp)
        }
        Text(
            text = if (checked) "ON" else "OFF",
            color = if (checked) Color.Black else palette.textMuted,
            fontSize = metrics.microSp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier
                .clip(RoundedCornerShape(metrics.radiusSm))
                .background(if (checked) palette.accent else Color(0x33FFFFFF))
                .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
        )
    }
}
