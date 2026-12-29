package tv.shree.nexus.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.data.WorkspaceSessionCache
import tv.shree.nexus.data.db.RecentMediaRepository
import tv.shree.nexus.engine.AppUpdaterEngine
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.engine.SmartTubeBridge
import tv.shree.nexus.engine.SmartTubeUpdateUiState
import tv.shree.nexus.engine.TvQrRemoteInputDialog
import tv.shree.nexus.engine.YourTubeHubEngine
import tv.shree.nexus.engine.YourTubePluginLoader
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.CentralPlayerFlavor
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.YourTubeChannelPin
import tv.shree.nexus.model.YourTubeMode
import tv.shree.nexus.model.YourTubeVideoItem
import tv.shree.nexus.ui.components.CinemaFloatingTabPill
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusDialogProperties
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.cinemaCircleFocusable
import tv.shree.nexus.ui.components.cinemaDialogSurface
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.nexusDialogSafePadding
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvFocusTrap
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss

// Curated 1-tap SnapTube & SmartTube style dynamic discovery category pills
private val YOURTUBE_DISCOVERY_CATEGORIES: List<Pair<String, String>> = listOf(
    "Trending Telugu" to "Telugu trending videos latest",
    "DJ & Hits" to "Telugu latest hit songs 4K",
    "4K Trailers" to "Indian movie official trailer 4K",
    "Live News" to "Telugu live news today",
    "Full Movies" to "Telugu full movie HD",
    "Comedy Clips" to "Telugu comedy scenes funny",
    "Tech & TV" to "Android TV tech review 4K",
    "Devotional" to "Telugu devotional songs stotram"
)

/**
 * YourTube TV Cinema Hub:
 * - Redesigned with dedicated SmartTube & SnapTube layout styles.
 * - Dynamic category discovery pills ribbon, high-contrast duration badges, channel monogram avatars.
 * - Centered search bar with phone QR remote input support and instant channel pinning drawer.
 * - Zero hardcoded font sizes or dimensions: strictly scaled with LocalNexusMetrics.
 * - Responsive TV layout with D-pad navigation, focus zoom, and auto-scrolling containers.
 */
@Composable
fun YourTubeScreen(
    isScreenActive: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    store: NexusStore,
    recentMediaRepo: RecentMediaRepository? = null,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val repo = recentMediaRepo ?: remember { RecentMediaRepository.create(context) }

    val isSmartTubeMode = settings.yourTubeMode == YourTubeMode.SMARTTUBE_HYBRID
    val smartTubeUpdateState by SmartTubeBridge.updateState.collectAsStateWithLifecycle()
    val pluginStatus by YourTubePluginLoader.status.collectAsStateWithLifecycle()

    var installInfo by remember {
        mutableStateOf(SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel))
    }
    var pinnedChannels by remember { mutableStateOf(store.loadYouTubeChannels()) }
    var recentSearches by remember { mutableStateOf(store.loadYourTubeSearchHistory()) }
    val recentVideoEntities by repo.recentYourTubeVideos.collectAsStateWithLifecycle(initialValue = emptyList())
    val recentWatches = remember(recentVideoEntities) {
        recentVideoEntities.map { it.toYourTubeVideoItem() }
    }
    val recentWatchesById = remember(recentWatches) {
        recentWatches.associateBy { it.videoId }
    }

    // Instant browse state cached across navigation via WorkspaceSessionCache
    var selectedChannelId by remember { mutableStateOf(WorkspaceSessionCache.yourTubeSelectedChannelId) }
    var searchQuery by remember { mutableStateOf(WorkspaceSessionCache.yourTubeSearchQuery) }
    var activeSearchLabel by remember { mutableStateOf(WorkspaceSessionCache.yourTubeActiveSearchLabel) }
    var videos by remember { mutableStateOf(WorkspaceSessionCache.yourTubeVideos) }

    var isLoadingFeed by remember { mutableStateOf(false) }
    var feedRevision by remember { mutableIntStateOf(0) }
    var feedJob by remember { mutableStateOf<Job?>(null) }

    var isResolvingStream by remember { mutableStateOf(false) }
    var resolveStreamJob by remember { mutableStateOf<Job?>(null) }
    var showPinBar by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var isPinning by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var selectedChannelForMenu by remember { mutableStateOf<YourTubeChannelPin?>(null) }
    val latestYourTubeMode by rememberUpdatedState(settings.yourTubeMode)

    val resultsGridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = WorkspaceSessionCache.yourTubeScrollIndex,
        initialFirstVisibleItemScrollOffset = WorkspaceSessionCache.yourTubeScrollOffset
    )
    val cwOnlyGridState = rememberLazyGridState()
    val pillsRowState = rememberLazyListState()
    val recentRowState = rememberLazyListState()

    // Scroll safely to top after content loads
    LaunchedEffect(feedRevision, isLoadingFeed) {
        if (!isLoadingFeed && feedRevision > 0 && videos.isNotEmpty()) {
            runCatching { resultsGridState.scrollToItem(0, 0) }
        }
    }

    // Keep workspace session cache synced for instantaneous return from player
    LaunchedEffect(searchQuery, activeSearchLabel, videos, selectedChannelId) {
        WorkspaceSessionCache.yourTubeSearchQuery = searchQuery
        WorkspaceSessionCache.yourTubeActiveSearchLabel = activeSearchLabel
        WorkspaceSessionCache.yourTubeVideos = videos
        WorkspaceSessionCache.yourTubeSelectedChannelId = selectedChannelId
    }
    LaunchedEffect(resultsGridState) {
        snapshotFlow {
            resultsGridState.firstVisibleItemIndex to resultsGridState.firstVisibleItemScrollOffset
        }.collect { (idx, off) ->
            WorkspaceSessionCache.yourTubeScrollIndex = idx
            WorkspaceSessionCache.yourTubeScrollOffset = off
        }
    }

    fun recordRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        val updated = (listOf(clean) + recentSearches.filterNot { it.equals(clean, ignoreCase = true) }).take(6)
        recentSearches = updated
        store.saveYourTubeSearchHistory(updated)
    }

    fun removeRecentSearch(query: String) {
        val updated = recentSearches.filterNot { it.equals(query, ignoreCase = true) }
        recentSearches = updated
        store.saveYourTubeSearchHistory(updated)
    }

    fun clearAllRecentSearches() {
        recentSearches = emptyList()
        store.saveYourTubeSearchHistory(emptyList())
    }

    fun recordRecentWatch(item: YourTubeVideoItem) {
        if (item.videoId.isBlank()) return
        scope.launch {
            repo.recordYourTubeWatch(item)
        }
    }

    fun removeRecentWatch(videoId: String) {
        scope.launch {
            repo.removeYourTubeVideo(videoId)
        }
    }

    fun clearAllRecentWatches() {
        scope.launch {
            repo.clearYourTubeVideos()
        }
    }

    // Refresh SmartTube install status on resume
    DisposableEffect(lifecycleOwner, settings.smartTubeChannel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                installInfo = SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel)
                SmartTubeBridge.resumeInstallIfPermitted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Refresh engine status when screen becomes active (watch history streams live from Room)
    LaunchedEffect(isScreenActive, settings.yourTubeMode, settings.smartTubeChannel) {
        if (!isScreenActive) return@LaunchedEffect
        installInfo = SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel)
        if (isSmartTubeMode) {
            YourTubePluginLoader.unload()
        } else {
            YourTubePluginLoader.refreshLocalStatus(context, store)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            feedJob?.cancel()
            feedJob = null
            resolveStreamJob?.cancel()
            resolveStreamJob = null
            if (latestYourTubeMode == YourTubeMode.SMARTTUBE_HYBRID) {
                YourTubePluginLoader.unload()
            }
        }
    }

    // Load RSS feed for pinned channels
    fun launchLoadPinnedFeeds(filterChannelId: String? = selectedChannelId) {
        feedJob?.cancel()
        val targetChannels = if (filterChannelId != null) {
            pinnedChannels.filter { it.channelId == filterChannelId }
        } else {
            pinnedChannels
        }
        if (targetChannels.isEmpty()) {
            videos = emptyList()
            isLoadingFeed = false
            WorkspaceSessionCache.yourTubeScrollIndex = 0
            WorkspaceSessionCache.yourTubeScrollOffset = 0
            return
        }
        feedJob = scope.launch {
            isLoadingFeed = true
            errorBanner = null
            activeSearchLabel = ""
            WorkspaceSessionCache.yourTubeScrollIndex = 0
            WorkspaceSessionCache.yourTubeScrollOffset = 0
            try {
                val fetched = coroutineScope {
                    targetChannels.take(12).map { ch ->
                        async { YourTubeHubEngine.fetchChannelFeed(ch.channelId).getOrDefault(emptyList()) }
                    }.awaitAll().flatten()
                }
                videos = fetched
                    .distinctBy { it.videoId }
                    .sortedByDescending { it.publishedLabel }
                feedRevision++
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                errorBanner = t.message ?: "Unable to refresh subscription feeds"
            } finally {
                isLoadingFeed = false
            }
        }
    }

    // Auto-load on start if empty
    LaunchedEffect(isScreenActive, pinnedChannels.size, selectedChannelId) {
        if (isScreenActive && activeSearchLabel.isBlank() && videos.isEmpty() && pinnedChannels.isNotEmpty()) {
            launchLoadPinnedFeeds(selectedChannelId)
        }
    }

    fun pinChannelByInput(raw: String, closePinBar: Boolean) {
        val clean = raw.trim()
        if (isPinning || clean.isBlank()) return
        scope.launch {
            isPinning = true
            errorBanner = null
            YourTubeHubEngine.resolveChannelPin(clean).onSuccess { pin ->
                val updated = (listOf(pin) + pinnedChannels.filterNot { it.channelId == pin.channelId }).take(50)
                pinnedChannels = updated
                store.saveYouTubeChannels(updated)
                if (closePinBar) {
                    pinInput = ""
                    showPinBar = false
                } else {
                    searchQuery = ""
                }
                selectedChannelId = pin.channelId
                activeSearchLabel = ""
                launchLoadPinnedFeeds(pin.channelId)
                Toast.makeText(context, "Pinned ${pin.title}", Toast.LENGTH_SHORT).show()
            }.onFailure {
                errorBanner = it.message ?: "Failed to pin channel"
            }
            isPinning = false
        }
    }

    fun runSearch(rawInput: String, displayChipLabel: String? = null, saveToHistory: Boolean = true) {
        val q = rawInput.trim()
        if (q.isBlank()) return

        val directVid = SmartTubeBridge.extractYouTubeVideoId(q)
        if (directVid != null) {
            val item = YourTubeVideoItem(
                videoId = directVid,
                title = "YourTube Video ($directVid)",
                channelName = "YourTube"
            )
            if (isSmartTubeMode && installInfo.installed) {
                recordRecentWatch(item)
                SmartTubeBridge.openVideo(context, directVid, settings.smartTubeChannel)
            } else {
                resolveStreamJob?.cancel()
                resolveStreamJob = scope.launch {
                    isResolvingStream = true
                    try {
                        val savedResumeMs = if (settings.autoResumeEnabled) {
                            repo.getYourTubeResumePositionMs(directVid)
                        } else 0L
                        val res = YourTubePluginLoader.extractPlayableSession(
                            context = context,
                            store = store,
                            repoSlugRaw = settings.mediaPluginRepo,
                            video = item,
                            qualityCap = settings.streamQualityCap
                        )
                        res.onSuccess { session ->
                            repo.recordYourTubeWatch(item.copy(title = session.title.ifBlank { item.title }))
                            onPlaySession(
                                session.copy(
                                    playerFlavor = CentralPlayerFlavor.YOURTUBE,
                                    resumePositionMs = savedResumeMs
                                )
                            )
                        }.onFailure {
                            errorBanner = it.message ?: "Unable to extract stream"
                        }
                    } finally {
                        isResolvingStream = false
                    }
                }
            }
            return
        }

        if (q.startsWith("@") || q.contains("youtube.com/@") || q.contains("youtube.com/channel/")) {
            pinChannelByInput(q, closePinBar = false)
            return
        }

        if (saveToHistory) {
            recordRecentSearch(q)
        }

        feedJob?.cancel()
        feedJob = scope.launch {
            isLoadingFeed = true
            errorBanner = null
            activeSearchLabel = displayChipLabel ?: q
            selectedChannelId = null
            WorkspaceSessionCache.yourTubeScrollIndex = 0
            WorkspaceSessionCache.yourTubeScrollOffset = 0
            try {
                val results = if (pluginStatus.isInstalled) {
                    YourTubePluginLoader.searchVideos(context, store, settings.mediaPluginRepo, q)
                        .recoverCatching { YourTubeHubEngine.searchLight(q).getOrThrow() }
                } else {
                    YourTubeHubEngine.searchLight(q)
                }
                results.onSuccess { list ->
                    videos = list
                    feedRevision++
                }.onFailure { err ->
                    errorBanner = err.message ?: "Search yielded no results"
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                errorBanner = t.message ?: "Network error during search"
            } finally {
                isLoadingFeed = false
            }
        }
    }

    fun playVideoItem(item: YourTubeVideoItem) {
        if (isSmartTubeMode && installInfo.installed) {
            recordRecentWatch(item)
            SmartTubeBridge.openVideo(context, item.videoId, settings.smartTubeChannel)
            return
        }

        resolveStreamJob?.cancel()
        resolveStreamJob = scope.launch {
            isResolvingStream = true
            errorBanner = null
            try {
                val savedResumeMs = if (settings.autoResumeEnabled) {
                    repo.getYourTubeResumePositionMs(item.videoId)
                } else 0L
                if (!pluginStatus.isInstalled) {
                    val syncRes = YourTubePluginLoader.ensurePluginSynced(
                        context = context,
                        store = store,
                        repoSlugRaw = settings.mediaPluginRepo,
                        force = false
                    )
                    if (syncRes.isFailure) {
                        errorBanner = "Please sync YourTube engine (.dex) or switch to SmartTube mode."
                        return@launch
                    }
                }

                val res = YourTubePluginLoader.extractPlayableSession(
                    context = context,
                    store = store,
                    repoSlugRaw = settings.mediaPluginRepo,
                    video = item,
                    qualityCap = settings.streamQualityCap
                )
                res.onSuccess { session ->
                    repo.recordYourTubeWatch(item.copy(title = session.title.ifBlank { item.title }))
                    onPlaySession(
                        session.copy(
                            playerFlavor = CentralPlayerFlavor.YOURTUBE,
                            resumePositionMs = savedResumeMs
                        )
                    )
                }.onFailure { err ->
                    errorBanner = err.message ?: "Unable to resolve stream: ${item.title}"
                }
            } finally {
                isResolvingStream = false
            }
        }
    }

    val hasClearSearchChip = activeSearchLabel.isNotBlank() || selectedChannelId != null
    val isHomeStartPage = !isLoadingFeed && videos.isEmpty() && activeSearchLabel.isBlank() && selectedChannelId == null
    val cwPreviewList = remember(recentWatches) { recentWatches.take(6) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "yourtube_screen",
                isScreenActive = isScreenActive
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = metrics.padH, vertical = metrics.padV),
            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            // 1. Top SmartTube / SnapTube Command Bar (Logo + Search Input + QR Remote + Pin + Mode Toggle)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                // Sleek Borderless YourTube Brand Capsule
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(metrics.radiusPill))
                        .background(
                            Brush.horizontalGradient(
                                listOf(palette.accent.copy(alpha = 0.24f), palette.cardSurfaceBase.copy(alpha = 0.56f))
                            )
                        )
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        VectorIcon("YOUTUBE", palette.accent, Modifier.size(metrics.iconSm))
                        Text(
                            text = "YourTube",
                            color = palette.textPrimary,
                            fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Wide Search Capsule with airy frosted glass styling
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(metrics.radiusPill))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.48f))
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs / 2),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("SEARCH", palette.accent, Modifier.size(metrics.iconSm))
                    TvGlassTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "Search videos, paste link, or @channel...",
                        palette = palette,
                        fontSize = metrics.bodySp,
                        cornerRadius = metrics.radiusSm,
                        horizontalPadding = metrics.gapSm,
                        verticalPadding = metrics.gapXs,
                        backgroundColor = Color.Transparent,
                        imeAction = ImeAction.Search,
                        enableQrInput = false,
                        onSubmitText = { runSearch(it) },
                        modifier = Modifier.weight(1f)
                    )
                    if (searchQuery.isNotBlank()) {
                        YourTubeActionChip(
                            label = "Go",
                            icon = "SEARCH",
                            palette = palette,
                            highlighted = true
                        ) {
                            runSearch(searchQuery)
                        }
                    }
                }

                // QR Search Button (Type or paste from Phone via WiFi)
                YourTubeActionChip(
                    label = "QR Search",
                    icon = "QR_CODE",
                    palette = palette,
                    highlighted = false
                ) {
                    showQrDialog = true
                }

                // Channel Pin Toggle Button
                YourTubeActionChip(
                    label = if (showPinBar) "Close" else "Pin",
                    icon = if (showPinBar) "CLOSE" else "PLUS",
                    palette = palette,
                    highlighted = showPinBar
                ) {
                    showPinBar = !showPinBar
                }

                // SmartTube / In-App Mode Toggle Pill
                YourTubeActionChip(
                    label = if (isSmartTubeMode) {
                        if (installInfo.installed) "SmartTube" else "ST Mode"
                    } else {
                        if (pluginStatus.isInstalled) "In-App" else ".dex Mode"
                    },
                    icon = "YOUTUBE",
                    palette = palette,
                    highlighted = true
                ) {
                    val nextMode = if (isSmartTubeMode) YourTubeMode.IN_APP_DEX else YourTubeMode.SMARTTUBE_HYBRID
                    onUpdateSettings(settings.copy(youtubeModeId = nextMode.id))
                    Toast.makeText(context, "YourTube Engine: ${nextMode.label}", Toast.LENGTH_SHORT).show()
                }

                // Engine / Update action
                if (isSmartTubeMode) {
                    when (val st = smartTubeUpdateState) {
                        is SmartTubeUpdateUiState.Checking -> {
                            YourTubeActionChip("Checking...", "REFRESH", palette, false) {}
                        }
                        is SmartTubeUpdateUiState.Downloading -> {
                            val pct = (st.progress * 100).toInt()
                            YourTubeActionChip("Cancel $pct%", "CLOSE", palette, true) {
                                SmartTubeBridge.cancelDownload()
                            }
                        }
                        is SmartTubeUpdateUiState.UpdateAvailable -> {
                            YourTubeActionChip("Update ST", "DOWNLOAD", palette, true) {
                                SmartTubeBridge.startDownloadAndInstall(context, st.release)
                            }
                        }
                        is SmartTubeUpdateUiState.PermissionRequired -> {
                            YourTubeActionChip("Allow", "SETTINGS", palette, true) {
                                AppUpdaterEngine.openUnknownSourcesSettings(context)
                            }
                        }
                        else -> {
                            if (installInfo.installed) {
                                YourTubeActionChip("Launch ST", "PLAY", palette, true) {
                                    SmartTubeBridge.launchHome(context, settings.smartTubeChannel)
                                }
                            } else {
                                YourTubeActionChip("Install ST", "DOWNLOAD", palette, true) {
                                    scope.launch {
                                        val res = SmartTubeBridge.checkLatestRelease(context, settings.smartTubeChannel)
                                        if (res is SmartTubeUpdateUiState.UpdateAvailable) {
                                            SmartTubeBridge.startDownloadAndInstall(context, res.release)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    YourTubeActionChip(
                        label = when {
                            pluginStatus.isSyncing -> "Syncing..."
                            pluginStatus.isInstalled -> "Sync .dex"
                            else -> "Get .dex"
                        },
                        icon = if (pluginStatus.isInstalled) "REFRESH" else "DOWNLOAD",
                        palette = palette,
                        highlighted = !pluginStatus.isInstalled
                    ) {
                        if (!pluginStatus.isSyncing) {
                            scope.launch {
                                val res = YourTubePluginLoader.ensurePluginSynced(
                                    context = context,
                                    store = store,
                                    repoSlugRaw = settings.mediaPluginRepo,
                                    force = true
                                )
                                res.onSuccess {
                                    Toast.makeText(context, "YourTube .dex engine synced", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    errorBanner = err.message ?: "Plugin sync failed"
                                }
                            }
                        }
                    }
                }
            }

            // SmartTube Download Progress
            if (smartTubeUpdateState is SmartTubeUpdateUiState.Downloading) {
                val dl = smartTubeUpdateState as SmartTubeUpdateUiState.Downloading
                LinearProgressIndicator(
                    progress = { dl.progress },
                    color = palette.accent,
                    trackColor = Color(0x28FFFFFF),
                    modifier = Modifier.fillMaxWidth().height(metrics.progressBarHeight).clip(RoundedCornerShape(metrics.radiusSm))
                )
            }

            // Expandable Channel Pin Bar
            AnimatedVisibility(
                visible = showPinBar,
                enter = fadeIn(tween(150)) + expandVertically(tween(180)),
                exit = fadeOut(tween(110)) + shrinkVertically(tween(140))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(metrics.radiusXl))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.84f))
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    TvGlassTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        placeholder = "Enter @handle, youtube.com/@channel, or UC... ID to pin",
                        palette = palette,
                        fontSize = metrics.bodySp,
                        cornerRadius = metrics.radiusSm,
                        horizontalPadding = metrics.gapMd,
                        verticalPadding = metrics.gapSm,
                        backgroundColor = Color(0x4A000000),
                        imeAction = ImeAction.Done,
                        qrFieldLabel = "YourTube Channel",
                        onSubmitText = { raw -> pinChannelByInput(raw, closePinBar = true) },
                        modifier = Modifier.weight(1f)
                    )
                    YourTubeActionChip(
                        label = if (isPinning) "Pinning..." else "Pin Channel",
                        icon = "CHECK",
                        palette = palette,
                        highlighted = true
                    ) {
                        pinChannelByInput(pinInput, closePinBar = true)
                    }
                }
            }

            // 2. SnapTube-style Dynamic Category Discovery Pills & Pinned Channels Ribbon
            LazyRow(
                state = pillsRowState,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                modifier = Modifier
                    .fillMaxWidth()
                    .tvDpadScrollContainer(pillsRowState, isVertical = false)
            ) {
                if (hasClearSearchChip) {
                    item(key = "clear_search_chip") {
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.scaledDp(99f)) {
                                    activeSearchLabel = ""
                                    selectedChannelId = null
                                    searchQuery = ""
                                    if (pinnedChannels.isNotEmpty()) {
                                        launchLoadPinnedFeeds(null)
                                    } else {
                                        videos = emptyList()
                                    }
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            VectorIcon("CLOSE", palette.accent, Modifier.size(metrics.iconSm))
                            Text(
                                text = "Home (${activeSearchLabel.ifBlank { "Channel" }})",
                                color = palette.accent,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Floating Capsule Category Discovery Tabs with Glow Underline
                items(
                    count = YOURTUBE_DISCOVERY_CATEGORIES.size,
                    key = { idx -> "yt_cat_${YOURTUBE_DISCOVERY_CATEGORIES[idx].first}" },
                    contentType = { "yt_discovery_pill" }
                ) { idx ->
                    val (label, query) = YOURTUBE_DISCOVERY_CATEGORIES[idx]
                    val isSelected = activeSearchLabel.equals(label, ignoreCase = true)
                    CinemaFloatingTabPill(
                        label = label,
                        isSelected = isSelected,
                        palette = palette,
                        onClick = {
                            searchQuery = query
                            runSearch(rawInput = query, displayChipLabel = label, saveToHistory = false)
                        }
                    )
                }

                // Pinned Channels in the ribbon with Monogram avatar
                items(
                    count = pinnedChannels.size,
                    key = { idx -> "yt_pin_${pinnedChannels[idx].channelId}" },
                    contentType = { "yt_pinned_channel_pill" }
                ) { idx ->
                    val ch = pinnedChannels[idx]
                    val isSelected = selectedChannelId == ch.channelId
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = isSelected,
                                cornerRadius = metrics.scaledDp(99f),
                                onLongClick = { selectedChannelForMenu = ch }
                            ) {
                                if (isSelected) {
                                    selectedChannelId = null
                                    launchLoadPinnedFeeds(null)
                                } else {
                                    selectedChannelId = ch.channelId
                                    launchLoadPinnedFeeds(ch.channelId)
                                }
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.iconSm)
                                .clip(CircleShape)
                                .background(if (isSelected) palette.accent else Color.White.copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ch.title.firstOrNull()?.uppercase() ?: "Y",
                                color = if (isSelected) Color.Black else Color.White,
                                fontSize = metrics.microSp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = ch.title,
                            color = if (isSelected) palette.accent else palette.textSecondary,
                            fontSize = metrics.labelSp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }

            // Recent Search Chips Row (if any)
            if (recentSearches.isNotEmpty() && activeSearchLabel.isBlank()) {
                LazyRow(
                    state = recentRowState,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvDpadScrollContainer(recentRowState, isVertical = false)
                ) {
                    item(key = "rs_label") {
                        Text(
                            text = "Recent Searches:",
                            color = palette.textMuted,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    items(
                        count = recentSearches.size,
                        key = { idx -> "yt_rs_${recentSearches[idx]}" },
                        contentType = { "yt_recent_search_chip" }
                    ) { idx ->
                        val query = recentSearches[idx]
                        Row(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    cornerRadius = metrics.radiusSm,
                                    borderlessWhenIdle = true,
                                    onLongClick = { removeRecentSearch(query) }
                                ) {
                                    searchQuery = query
                                    runSearch(query)
                                }
                                .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 2),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            VectorIcon("SEARCH", palette.textMuted, Modifier.size(metrics.iconXs))
                            Text(
                                text = query,
                                color = palette.textSecondary,
                                fontSize = metrics.captionSp,
                                maxLines = 1
                            )
                        }
                    }
                    item(key = "clear_rs") {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                    clearAllRecentSearches()
                                }
                                .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 2)
                        ) {
                            Text(
                                text = "Clear",
                                color = palette.danger,
                                fontSize = metrics.captionSp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Error Banner (if any)
            errorBanner?.let { banner ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(palette.danger.copy(alpha = 0.20f))
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = banner,
                        color = palette.danger,
                        fontSize = metrics.bodySp,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) { errorBanner = null }
                            .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs)
                    ) {
                        Text("Dismiss", color = palette.textPrimary, fontSize = metrics.captionSp)
                    }
                }
            }

            // 3. Main Content Area: Feed / Results / Continue Watching
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    isLoadingFeed -> {
                        YourTubeShimmerLoadingGrid(palette = palette, label = "Loading YourTube video feeds...")
                    }

                    videos.isEmpty() && cwPreviewList.isNotEmpty() && activeSearchLabel.isBlank() && selectedChannelId == null -> {
                        // Continue Watching Only Shelf
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = metrics.gapMd),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconSm))
                                    Text(
                                        text = "Continue Watching",
                                        color = palette.textPrimary,
                                        fontSize = metrics.headingSp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                            clearAllRecentWatches()
                                        }
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs)
                                ) {
                                    Text("Clear All", color = palette.danger, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            LazyVerticalGrid(
                                state = cwOnlyGridState,
                                columns = GridCells.Fixed(3),
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapSm, bottom = metrics.gapLg),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .tvDpadScrollContainer(cwOnlyGridState)
                            ) {
                                gridItemsIndexed(
                                    items = cwPreviewList,
                                    key = { _, v -> "cw_${v.videoId}" },
                                    contentType = { _, _ -> "yt_cw_card" }
                                ) { _, video ->
                                    YourTubeVideoCard(
                                        video = video,
                                        palette = palette,
                                        onClick = { playVideoItem(video) },
                                        onLongClick = { removeRecentWatch(video.videoId) }
                                    )
                                }
                            }
                        }
                    }

                    videos.isEmpty() -> {
                        // Radial-lit borderless theater welcome surface with Quick Discovery Options
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(metrics.radiusXl))
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(
                                            palette.accent.copy(alpha = 0.14f),
                                            palette.cardSurfaceBase.copy(alpha = 0.56f),
                                            palette.bgBottom.copy(alpha = 0.70f)
                                        )
                                    )
                                )
                                .padding(metrics.scaledDp(28f)),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.Start
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(metrics.scaledDp(52f))
                                        .clip(CircleShape)
                                        .background(
                                            Brush.radialGradient(
                                                listOf(palette.accent.copy(alpha = 0.28f), palette.secondary.copy(alpha = 0.10f))
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon("YOUTUBE", palette.accent, Modifier.size(metrics.iconMd))
                                }
                                Column {
                                    Text(
                                        text = "YourTube Cinema Hub",
                                        color = palette.textPrimary,
                                        fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
                                        fontSize = metrics.heroTitleSp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = if (isSmartTubeMode) "SmartTube Hybrid • Zero Background RAM" else "Native Engine • AI Video & Audio Enhancer",
                                        color = palette.accent,
                                        fontSize = metrics.labelSp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Spacer(Modifier.height(metrics.gapMd))
                            Text(
                                text = "Select any category pill above, search for videos, or pin your favorite @channels to create your customized TV feed.",
                                color = palette.textSecondary,
                                fontSize = metrics.bodySp,
                                lineHeight = metrics.scaledSp(18f)
                            )
                            Spacer(Modifier.height(metrics.gapLg))
                            Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)) {
                                YourTubeActionChip(
                                    label = "Browse Trending",
                                    icon = "PLAY",
                                    palette = palette,
                                    highlighted = true
                                ) {
                                    val first = YOURTUBE_DISCOVERY_CATEGORIES.first()
                                    searchQuery = first.second
                                    runSearch(rawInput = first.second, displayChipLabel = first.first, saveToHistory = false)
                                }
                                YourTubeActionChip(
                                    label = "Pin a Channel",
                                    icon = "PLUS",
                                    palette = palette,
                                    highlighted = false
                                ) {
                                    showPinBar = true
                                }
                                YourTubeActionChip(
                                    label = "Settings",
                                    icon = "SETTINGS",
                                    palette = palette,
                                    highlighted = false
                                ) {
                                    onOpenSettings()
                                }
                            }
                        }
                    }

                    else -> {
                        LazyVerticalGrid(
                            state = resultsGridState,
                            columns = GridCells.Fixed(3),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                            verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                            contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapSm, bottom = metrics.gapLg),
                            modifier = Modifier
                                .fillMaxSize()
                                .tvDpadScrollContainer(resultsGridState)
                        ) {
                            if (isHomeStartPage && cwPreviewList.isNotEmpty()) {
                                item(key = "home_cw_header", span = { GridItemSpan(3) }) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(bottom = metrics.gapXs / 2),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                        ) {
                                            VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconSm))
                                            Text(
                                                text = "Continue Watching (${recentWatches.size})",
                                                color = palette.textPrimary,
                                                fontSize = metrics.headingSp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                                    clearAllRecentWatches()
                                                }
                                                .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs)
                                        ) {
                                            Text("Clear All", color = palette.danger, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                gridItemsIndexed(
                                    items = cwPreviewList,
                                    key = { _, v -> "home_rw_${v.videoId}" },
                                    contentType = { _, _ -> "yt_cw_card" }
                                ) { _, video ->
                                    YourTubeVideoCard(
                                        video = video,
                                        palette = palette,
                                        onClick = { playVideoItem(video) },
                                        onLongClick = { removeRecentWatch(video.videoId) }
                                    )
                                }
                                item(key = "home_feed_header", span = { GridItemSpan(3) }, contentType = "yt_section_header") {
                                    Text(
                                        text = "Latest Feeds",
                                        color = palette.textSecondary,
                                        fontSize = metrics.bodySp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(top = metrics.gapSm, bottom = metrics.gapXs / 2)
                                    )
                                }
                            }

                            gridItemsIndexed(
                                items = videos,
                                key = { _, v -> v.videoId },
                                contentType = { _, _ -> "yt_feed_card" }
                            ) { _, video ->
                                val savedWatch = recentWatchesById[video.videoId]
                                val displayVideo = if (savedWatch != null && savedWatch.lastPositionMs > 5_000L) {
                                    video.copy(
                                        lastPositionMs = savedWatch.lastPositionMs,
                                        durationMs = maxOf(video.durationMs, savedWatch.durationMs)
                                    )
                                } else {
                                    video
                                }
                                YourTubeVideoCard(
                                    video = displayVideo,
                                    palette = palette,
                                    onClick = { playVideoItem(displayVideo) }
                                )
                            }
                        }
                    }
                }
            }

            // Stream Extraction Overlay
            if (isResolvingStream) {
                val cancelResolveFocus = remember { FocusRequester() }
                BackHandler(enabled = true) {
                    resolveStreamJob?.cancel()
                    resolveStreamJob = null
                    isResolvingStream = false
                }
                TvModalFocusAnchor(focusRequester = cancelResolveFocus, enabled = true, keys = arrayOf("ytResolving"))
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x66020507))
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        }
                        .tvFocusTrap(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                        modifier = Modifier
                            .cinemaDialogSurface(palette = palette, cornerRadius = metrics.radiusXl)
                            .padding(horizontal = metrics.gapLg, vertical = metrics.gapLg)
                    ) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(metrics.badgeSquareSize))
                        Text(
                            text = "Preparing HD/4K cinema stream...",
                            color = palette.textPrimary,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Box(
                            modifier = Modifier
                                .focusRequester(cancelResolveFocus)
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                    resolveStreamJob?.cancel()
                                    resolveStreamJob = null
                                    isResolvingStream = false
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                        ) {
                            Text("Cancel", color = palette.textSecondary, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    // Phone QR Remote Search Dialog
    if (showQrDialog) {
        TvQrRemoteInputDialog(
            mode = QrRemoteInputMode.YOUTUBE_SEARCH,
            palette = palette,
            onReceived = { payload ->
                showQrDialog = false
                val text = payload.url.ifBlank { payload.query }.trim()
                if (text.isNotBlank()) {
                    searchQuery = text
                    runSearch(text)
                }
            },
            onDismiss = { showQrDialog = false }
        )
    }

    // Pinned Channel Context Dialog
    val channelMenuTarget = selectedChannelForMenu
    if (channelMenuTarget != null) {
        val closeFocus = remember { FocusRequester() }
        Dialog(
            onDismissRequest = { selectedChannelForMenu = null },
            properties = NexusDialogProperties
        ) {
            NexusResponsiveDialogHost {
                val menuMetrics = LocalNexusMetrics.current
                val menuTokens = LocalNexusTokens.current
                BackHandler { selectedChannelForMenu = null }
                TvModalFocusAnchor(focusRequester = closeFocus, enabled = true, keys = arrayOf(channelMenuTarget.channelId))
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x66020507))
                        .tvScrimDismiss { selectedChannelForMenu = null }
                        .nexusDialogSafePadding(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .width(menuMetrics.dialogWidthCompact)
                            .heightIn(max = menuMetrics.dialogMaxHeight)
                            .cinemaDialogSurface(palette = palette, cornerRadius = menuTokens.radiusXl)
                            .tvModalSurface(onDismiss = { selectedChannelForMenu = null })
                            .padding(menuMetrics.dialogInnerPad),
                        verticalArrangement = Arrangement.spacedBy(menuMetrics.gapMd)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = channelMenuTarget.title,
                                color = palette.textPrimary,
                                fontSize = menuMetrics.headingSp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(menuMetrics.badgeSquareSize)
                                    .focusRequester(closeFocus)
                                    .cinemaCircleFocusable(palette.accent) { selectedChannelForMenu = null },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("CLOSE", Color.White, Modifier.size(menuMetrics.iconSm))
                            }
                        }
                        if (installInfo.installed) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = menuMetrics.radiusMd) {
                                        selectedChannelForMenu = null
                                        SmartTubeBridge.openChannel(context, channelMenuTarget.channelId, settings.smartTubeChannel)
                                    }
                                    .padding(horizontal = menuMetrics.gapMd, vertical = menuMetrics.gapSm)
                            ) {
                                Text("Open Channel in SmartTube", color = palette.textPrimary, fontSize = menuMetrics.bodySp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, cornerRadius = menuMetrics.radiusMd) {
                                    val updated = pinnedChannels.filterNot { it.channelId == channelMenuTarget.channelId }
                                    pinnedChannels = updated
                                    store.saveYouTubeChannels(updated)
                                    if (selectedChannelId == channelMenuTarget.channelId) selectedChannelId = null
                                    selectedChannelForMenu = null
                                }
                                .padding(horizontal = menuMetrics.gapMd, vertical = menuMetrics.gapSm)
                        ) {
                            Text("Unpin Channel", color = palette.danger, fontSize = menuMetrics.bodySp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

// Shimmer skeleton grid shown while feed or search is fetching
@Composable
private fun YourTubeShimmerLoadingGrid(
    palette: NexusPalette,
    label: String
) {
    val metrics = LocalNexusMetrics.current
    val isLiteCrystal = tv.shree.nexus.ui.components.LocalCrystalQualityMode.current == tv.shree.nexus.model.CrystalQualityMode.LITE
    val pulse = if (isLiteCrystal) {
        0.42f
    } else {
        val transition = rememberInfiniteTransition(label = "ytShimmer")
        val animatedPulse by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.60f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 780, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ytShimmerAlpha"
        )
        animatedPulse
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            CircularProgressIndicator(
                color = palette.accent,
                strokeWidth = metrics.scaledDp(2f),
                modifier = Modifier.size(metrics.iconSm)
            )
            Text(
                text = label,
                color = palette.textSecondary,
                fontSize = metrics.labelSp,
                fontWeight = FontWeight.SemiBold
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
            contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapSm, bottom = metrics.gapLg),
            userScrollEnabled = false,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            items(6) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(Color.White.copy(alpha = 0.035f))
                        .padding(metrics.gapSm),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(Color.White.copy(alpha = pulse * 0.16f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.86f)
                            .height(metrics.scaledDp(11f))
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(Color.White.copy(alpha = pulse * 0.18f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.52f)
                            .height(metrics.scaledDp(9f))
                            .clip(RoundedCornerShape(metrics.radiusSm))
                            .background(palette.accent.copy(alpha = pulse * 0.24f))
                    )
                }
            }
        }
    }
}

// SnapTube / SmartTube style 16:9 Cinema YourTube Video Card
@Composable
private fun YourTubeVideoCard(
    video: YourTubeVideoItem,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val metrics = LocalNexusMetrics.current
    val ambientGlow = tv.shree.nexus.ui.components.LocalAmbientGlow.current
    var thumb by remember(video.videoId) { mutableStateOf<Bitmap?>(null) }
    var dominantTint by remember(video.videoId) { mutableStateOf<Color?>(null) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(video.thumbnailUrl) {
        val loaded = YourTubeHubEngine.loadThumbnailBitmap(video.thumbnailUrl)
        thumb = loaded
        dominantTint = tv.shree.nexus.ui.components.extractVibrantBitmapColor(loaded)
            ?: tv.shree.nexus.ui.components.resolveJewelSwatch(video.channelName.ifBlank { video.title }).first
    }
    LaunchedEffect(isFocused, dominantTint) {
        if (isFocused) {
            ambientGlow?.publish(
                dominantTint ?: tv.shree.nexus.ui.components.resolveJewelSwatch(video.channelName.ifBlank { video.title }).first
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .tvGlassFocusable(
                palette = palette,
                cornerRadius = metrics.radiusMd,
                onLongClick = onLongClick,
                onFocusStateChanged = { isFocused = it },
                onClick = onClick
            )
            .padding(metrics.gapSm),
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        // 16:9 Thumbnail Box
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(metrics.radiusSm))
                .background(palette.cardSurfaceBase),
            contentAlignment = Alignment.Center
        ) {
            val bmp = thumb
            val imageBitmap = remember(bmp) {
                bmp?.takeIf { !it.isRecycled }?.asImageBitmap()
            }
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                VectorIcon("YOUTUBE", palette.accent.copy(alpha = 0.50f), Modifier.size(metrics.iconLg))
            }

            // Bottom gradient scrim
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(metrics.scaledDp(38f))
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))
                    )
            )

            // High-Definition 4K / UHD Capsule (borderless translucent pill)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = metrics.gapXs, end = metrics.gapXs)
                    .clip(RoundedCornerShape(metrics.radiusPill))
                    .background(Color(0xC8020608))
                    .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 3)
            ) {
                Text(
                    text = "4K UHD",
                    color = palette.accent,
                    fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Centered Play symbol when focused with glowing accent ring
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .size(metrics.badgeSquareSize)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.94f)),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("PLAY", Color.Black, Modifier.size(metrics.iconMd))
                }
            }

            // Resume indicator & progress bar
            if (video.lastPositionMs > 5_000L && video.durationMs > 0L) {
                val progressFrac = (video.lastPositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.03f, 1f)
                Text(
                    text = "Resume ${formatTime(video.lastPositionMs)}",
                    color = palette.accent,
                    fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = metrics.gapSm, bottom = metrics.gapSm)
                        .clip(RoundedCornerShape(metrics.radiusPill))
                        .background(Color(0xDD04080A))
                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 2)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(metrics.progressBarHeight)
                        .background(Color(0x55FFFFFF))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFrac)
                            .background(palette.accent)
                    )
                }
            }

            // High contrast duration pill
            if (video.durationLabel.isNotBlank()) {
                Text(
                    text = video.durationLabel,
                    color = Color.White,
                    fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = metrics.gapSm,
                            bottom = if (video.lastPositionMs > 5_000L && video.durationMs > 0L) metrics.gapSm else metrics.gapXs
                        )
                        .clip(RoundedCornerShape(metrics.radiusPill))
                        .background(Color(0xDD04080A))
                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 2)
                )
            }
        }

        // Video metadata row: borderless channel monogram avatar + title & channel subtitle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.gapXs / 2),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
            verticalAlignment = Alignment.Top
        ) {
            // Borderless channel circular monogram badge
            Box(
                modifier = Modifier
                    .size(metrics.scaledDp(24f))
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = video.channelName.firstOrNull()?.uppercase() ?: "Y",
                    color = palette.accent,
                    fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(metrics.gapXs / 3)
            ) {
                Text(
                    text = video.title,
                    color = if (isFocused) Color.White else palette.textPrimary,
                    fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = metrics.scaledSp(14.5f),
                    modifier = Modifier.heightIn(min = metrics.scaledDp(29f))
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = video.channelName,
                        color = palette.accent,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (video.publishedLabel.isNotBlank()) {
                        Text(
                            text = " • ${video.publishedLabel}",
                            color = palette.textMuted,
                            fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
                            fontSize = metrics.microSp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

// Floating capsule action pill button
@Composable
private fun YourTubeActionChip(
    label: String,
    icon: String,
    palette: NexusPalette,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = modifier
            .tvGlassFocusable(palette = palette, isSelected = highlighted, cornerRadius = metrics.radiusPill, onClick = onClick)
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
    ) {
        VectorIcon(icon, if (highlighted) palette.accent else palette.textSecondary, Modifier.size(metrics.iconSm))
        Text(
            text = label,
            color = if (highlighted) palette.accent else palette.textPrimary,
            fontSize = metrics.labelSp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
