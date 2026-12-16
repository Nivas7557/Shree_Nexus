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
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import tv.shree.nexus.engine.AppUpdaterEngine
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.engine.SmartTubeBridge
import tv.shree.nexus.engine.SmartTubeUpdateUiState
import tv.shree.nexus.engine.TvQrRemoteInputDialog
import tv.shree.nexus.engine.YouTubeHubEngine
import tv.shree.nexus.engine.YouTubePluginLoader
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.YouTubeChannelPin
import tv.shree.nexus.model.YouTubeMode
import tv.shree.nexus.model.YouTubeVideoItem
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusDialogProperties
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.NexusResponsiveDialogHost
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.cinemaCircleFocusable
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.nexusDialogSafePadding
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvFocusTrap
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss

// Curated 1-tap TV discovery pills so YourTube feels alive immediately even before pinning channels
private val YOURTUBE_DISCOVERY_PILLS: List<Pair<String, String>> = listOf(
    "Trending Telugu" to "Telugu trending videos latest",
    "DJ & Music" to "Telugu latest hit songs 4K",
    "4K Trailers" to "Indian movie official trailer 4K",
    "Live News" to "Telugu live news today",
    "Full Movies" to "Telugu full movie HD",
    "Tech & TV" to "Android TV tech review 4K"
)

/**
 * Rebuilt Native Cinema YourTube TV Hub:
 * - Zero-deadlock reactive search & feed pipeline: cancels stale in-flight jobs, updates state
 *   inside try/finally, and scrolls to top ONLY AFTER the results grid is mounted (fixes the
 *   classic Compose LazyGridState.scrollToItem suspend deadlock!).
 * - Streamlined single-strip top command bar (Brand + Mode switch + wide Search + QR / Pin / Engine).
 * - Quick 1-tap discovery pills + pinned channel wall + recent searches + animated shimmer skeleton.
 * - Clean single-focus-node 16:9 cinema cards with crisp thumbnails, resume bars, and Hold-OK actions.
 */
@Composable
fun YouTubeScreen(
    isScreenActive: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    store: NexusStore,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val isSmartTubeMode = settings.youtubeMode == YouTubeMode.SMARTTUBE_HYBRID
    val smartTubeUpdateState by SmartTubeBridge.updateState.collectAsStateWithLifecycle()
    val pluginStatus by YouTubePluginLoader.status.collectAsStateWithLifecycle()

    var installInfo by remember {
        mutableStateOf(SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel))
    }
    var pinnedChannels by remember { mutableStateOf(store.loadYouTubeChannels()) }
    var recentSearches by remember { mutableStateOf(store.loadYourTubeSearchHistory()) }
    var recentWatches by remember { mutableStateOf(store.loadYourTubeWatchHistory()) }

    // Restore instant browse state across Back navigation via WorkspaceSessionCache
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
    var selectedChannelForMenu by remember { mutableStateOf<YouTubeChannelPin?>(null) }
    val latestYoutubeMode by rememberUpdatedState(settings.youtubeMode)

    val resultsGridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = WorkspaceSessionCache.yourTubeScrollIndex,
        initialFirstVisibleItemScrollOffset = WorkspaceSessionCache.yourTubeScrollOffset
    )
    val cwOnlyGridState = rememberLazyGridState()
    val pillsRowState = rememberLazyListState()
    val recentRowState = rememberLazyListState()

    // Scroll safely to top AFTER isLoadingFeed clears and LazyVerticalGrid is mounted (prevents scrollToItem deadlock!)
    LaunchedEffect(feedRevision, isLoadingFeed) {
        if (!isLoadingFeed && feedRevision > 0 && videos.isNotEmpty()) {
            runCatching { resultsGridState.scrollToItem(0, 0) }
        }
    }

    // Mirror active browse state to WorkspaceSessionCache so returning from playback feels instantaneous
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

    // Save up to 6 lean recent search queries
    fun recordRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        val updated = (listOf(clean) + recentSearches.filterNot { it.equals(clean, ignoreCase = true) }).take(6)
        recentSearches = updated
        store.saveYourTubeSearchHistory(updated)
    }

    // Remove a single recent search chip
    fun removeRecentSearch(query: String) {
        val updated = recentSearches.filterNot { it.equals(query, ignoreCase = true) }
        recentSearches = updated
        store.saveYourTubeSearchHistory(updated)
    }

    // Clear all recent searches
    fun clearAllRecentSearches() {
        recentSearches = emptyList()
        store.saveYourTubeSearchHistory(emptyList())
    }

    // Record watched video with preserved playback timestamp
    fun recordRecentWatch(item: YouTubeVideoItem) {
        if (item.videoId.isBlank()) return
        val existing = recentWatches.find { it.videoId == item.videoId }
        val merged = item.copy(
            lastPositionMs = if (item.lastPositionMs > 0L) item.lastPositionMs else (existing?.lastPositionMs ?: 0L),
            durationMs = if (item.durationMs > 0L) item.durationMs else (existing?.durationMs ?: 0L)
        )
        val updated = (listOf(merged) + recentWatches.filterNot { it.videoId == item.videoId }).take(6)
        recentWatches = updated
        store.saveYourTubeWatchHistory(updated)
    }

    // Remove one video from Continue Watching
    fun removeRecentWatch(videoId: String) {
        val updated = recentWatches.filterNot { it.videoId == videoId }
        recentWatches = updated
        store.saveYourTubeWatchHistory(updated)
    }

    // Clear Continue Watching shelf
    fun clearAllRecentWatches() {
        recentWatches = emptyList()
        store.saveYourTubeWatchHistory(emptyList())
    }

    // Refresh SmartTube install status on resume from Android package installer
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

    // Refresh recent watches and engine state whenever YourTube screen becomes active
    LaunchedEffect(isScreenActive, settings.youtubeMode, settings.smartTubeChannel) {
        if (!isScreenActive) return@LaunchedEffect
        recentWatches = store.loadYourTubeWatchHistory()
        installInfo = SmartTubeBridge.detectInstalled(context, settings.smartTubeChannel)
        if (isSmartTubeMode) {
            YouTubePluginLoader.unload()
        } else {
            YouTubePluginLoader.refreshLocalStatus(context, store)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            feedJob?.cancel()
            feedJob = null
            resolveStreamJob?.cancel()
            resolveStreamJob = null
            if (latestYoutubeMode == YouTubeMode.SMARTTUBE_HYBRID) {
                YouTubePluginLoader.unload()
            }
        }
    }

    // Fetch RSS uploads from pinned channels cleanly with job cancellation and guaranteed finally cleanup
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
                        async { YouTubeHubEngine.fetchChannelFeed(ch.channelId).getOrDefault(emptyList()) }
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

    // Auto-load pinned channels on first entry when there are no active results
    LaunchedEffect(isScreenActive, pinnedChannels.size, selectedChannelId) {
        if (isScreenActive && activeSearchLabel.isBlank() && videos.isEmpty() && pinnedChannels.isNotEmpty()) {
            launchLoadPinnedFeeds(selectedChannelId)
        }
    }

    // Pin a channel by @handle, URL, or UC... ID and immediately load its feed
    fun pinChannelByInput(raw: String, closePinBar: Boolean) {
        val clean = raw.trim()
        if (isPinning || clean.isBlank()) return
        scope.launch {
            isPinning = true
            errorBanner = null
            YouTubeHubEngine.resolveChannelPin(clean).onSuccess { pin ->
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

    // Execute race-free YourTube search (cancels prior search, never calls scrollToItem while grid is unmounted!)
    fun runSearch(rawInput: String, displayChipLabel: String? = null, saveToHistory: Boolean = true) {
        val q = rawInput.trim()
        if (q.isBlank()) return

        // Direct YouTube video URL -> open/play immediately
        val directVid = SmartTubeBridge.extractYouTubeVideoId(q)
        if (directVid != null) {
            val item = YouTubeVideoItem(
                videoId = directVid,
                title = "YourTube Video ($directVid)",
                channelName = "YourTube"
            )
            recordRecentWatch(item)
            if (isSmartTubeMode && installInfo.installed) {
                SmartTubeBridge.openVideo(context, directVid, settings.smartTubeChannel)
            } else {
                resolveStreamJob?.cancel()
                resolveStreamJob = scope.launch {
                    isResolvingStream = true
                    try {
                        val res = YouTubePluginLoader.extractPlayableSession(
                            context = context,
                            store = store,
                            repoSlugRaw = settings.mediaPluginRepo,
                            video = item,
                            qualityCap = settings.streamQualityCap
                        )
                        res.onSuccess { session ->
                            recordRecentWatch(item.copy(title = session.title.ifBlank { item.title }))
                            onPlaySession(session)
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

        // Handle @channel handle directly in search box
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
            WorkspaceSessionCache.yourTubeScrollIndex = 0
            WorkspaceSessionCache.yourTubeScrollOffset = 0
            try {
                val result = if (!isSmartTubeMode) {
                    YouTubePluginLoader.searchVideos(context, store, settings.mediaPluginRepo, q)
                        .recoverCatching { YouTubeHubEngine.searchLight(q).getOrThrow() }
                } else {
                    YouTubeHubEngine.searchLight(q)
                }
                result.onSuccess { list ->
                    videos = list
                    feedRevision++
                    if (list.isEmpty()) {
                        errorBanner = "No videos found for \"${displayChipLabel ?: q}\""
                    }
                }.onFailure { err ->
                    errorBanner = err.message ?: "Search failed — check connection and try again"
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                // ALWAYS clear spinner before LaunchedEffect(feedRevision) scrolls mounted grid!
                isLoadingFeed = false
            }
        }
    }

    // Play a video via SmartTube or built-in .dex cinema player with resume progress
    fun playVideoItem(item: YouTubeVideoItem) {
        val savedProgress = recentWatches.find { it.videoId == item.videoId }
        val resumeMs = savedProgress?.let { prev ->
            if (prev.lastPositionMs > 5_000L && (prev.durationMs <= 0L || prev.lastPositionMs < prev.durationMs - 10_000L)) {
                prev.lastPositionMs
            } else 0L
        } ?: 0L
        recordRecentWatch(item)
        if (isSmartTubeMode) {
            if (installInfo.installed) {
                SmartTubeBridge.openVideo(context, item.videoId, settings.smartTubeChannel)
            } else {
                Toast.makeText(
                    context,
                    "Tap 'Install SmartTube' above or tap the mode pill to use In-App Engine",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            resolveStreamJob?.cancel()
            resolveStreamJob = scope.launch {
                isResolvingStream = true
                errorBanner = null
                try {
                    val res = YouTubePluginLoader.extractPlayableSession(
                        context = context,
                        store = store,
                        repoSlugRaw = settings.mediaPluginRepo,
                        video = item,
                        qualityCap = settings.streamQualityCap
                    )
                    res.onSuccess { session ->
                        onPlaySession(
                            if (resumeMs > 0L) session.copy(resumePositionMs = resumeMs) else session
                        )
                    }.onFailure { err ->
                        errorBanner = err.message ?: "Failed to extract video stream"
                    }
                } finally {
                    isResolvingStream = false
                }
            }
        }
    }

    // Layered Back handling: Pin bar -> Active search -> Channel filter
    BackHandler(enabled = showPinBar || activeSearchLabel.isNotBlank() || selectedChannelId != null) {
        when {
            showPinBar -> showPinBar = false
            activeSearchLabel.isNotBlank() -> {
                activeSearchLabel = ""
                searchQuery = ""
                WorkspaceSessionCache.yourTubeScrollIndex = 0
                WorkspaceSessionCache.yourTubeScrollOffset = 0
                launchLoadPinnedFeeds(selectedChannelId)
            }
            selectedChannelId != null -> {
                selectedChannelId = null
                launchLoadPinnedFeeds(null)
            }
        }
    }

    // Keep logical row-major table synchronized for lazy scroll-ahead across pills, recent searches & 3-col grids
    val isHomeStartPage = activeSearchLabel.isBlank() && selectedChannelId == null
    val hasClearSearchChip = activeSearchLabel.isNotBlank()
    val hasOpenStChip = hasClearSearchChip && isSmartTubeMode && installInfo.installed && searchQuery.isNotBlank()
    val showRecentStrip = recentSearches.isNotEmpty() && activeSearchLabel.isBlank()
    val cwPreviewList = remember(recentWatches) { recentWatches.take(6) }
    val hasYtModalOpen = showQrDialog || selectedChannelForMenu != null || isResolvingStream

    Column(
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "youtube_workspace",
                isScreenActive = isScreenActive && !hasYtModalOpen,
                entryEnabled = !hasYtModalOpen
            )
            .padding(horizontal = metrics.padH, vertical = metrics.padV),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        // 1. Unified Streamlined Top Command Strip (Search Bar leads as Row 0 Item 0 for instant TV focus!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(metrics.radiusLg))
                .background(palette.cardSurfaceBase.copy(alpha = 0.86f))
                .border(metrics.hairlineWidth, Color.White.copy(alpha = 0.12f), RoundedCornerShape(metrics.radiusLg))
                .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                .focusGroup(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            // Non-focusable YourTube brand crest so Search Bar is deterministically Row 0, Item 0
            Box(
                modifier = Modifier
                    .size(metrics.badgeSquareSize)
                    .clip(RoundedCornerShape(metrics.radiusSm))
                    .background(palette.accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("YOUTUBE", palette.accent, Modifier.size(metrics.iconMd))
            }

            // Wide Cinema Search Input
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(metrics.radiusMd))
                    .background(Color(0x5504080A))
                    .border(metrics.hairlineWidth, Color.White.copy(alpha = 0.12f), RoundedCornerShape(metrics.radiusMd))
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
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
                    onSubmitText = { runSearch(it) },
                    modifier = Modifier.weight(1f)
                )
                if (searchQuery.isNotBlank()) {
                    YouTubeActionChip(
                        label = "Go",
                        icon = "SEARCH",
                        palette = palette,
                        highlighted = true
                    ) {
                        runSearch(searchQuery)
                    }
                }
            }

            // Compact Utility Controls (Phone QR, +Pin, Mode Toggle, and Primary Engine Action)
            YouTubeActionChip(
                label = "QR",
                icon = "QR_CODE",
                palette = palette,
                highlighted = false
            ) {
                showQrDialog = true
            }
            YouTubeActionChip(
                label = if (showPinBar) "Close" else "Pin",
                icon = if (showPinBar) "CLOSE" else "PLUS",
                palette = palette,
                highlighted = showPinBar
            ) {
                showPinBar = !showPinBar
            }

            // Compact Mode Switch Pill (1-click toggle between SmartTube & In-App .dex)
            YouTubeActionChip(
                label = if (isSmartTubeMode) {
                    if (installInfo.installed) "SmartTube" else "ST Mode"
                } else {
                    if (pluginStatus.isInstalled) "In-App" else ".dex Mode"
                },
                icon = "YOUTUBE",
                palette = palette,
                highlighted = true
            ) {
                val nextMode = if (isSmartTubeMode) YouTubeMode.IN_APP_DEX else YouTubeMode.SMARTTUBE_HYBRID
                onUpdateSettings(settings.copy(youtubeModeId = nextMode.id))
                Toast.makeText(context, "YourTube Engine: ${nextMode.label}", Toast.LENGTH_SHORT).show()
            }

            // Single contextual Engine / Update pill
            val engineNodeMod = Modifier
            if (isSmartTubeMode) {
                when (val st = smartTubeUpdateState) {
                    is SmartTubeUpdateUiState.Checking -> {
                        YouTubeActionChip("Checking...", "REFRESH", palette, false, engineNodeMod) {}
                    }
                    is SmartTubeUpdateUiState.Downloading -> {
                        val pct = (st.progress * 100).toInt()
                        YouTubeActionChip("Cancel $pct%", "CLOSE", palette, true, engineNodeMod) {
                            SmartTubeBridge.cancelDownload()
                        }
                    }
                    is SmartTubeUpdateUiState.UpdateAvailable -> {
                        YouTubeActionChip("Update", "DOWNLOAD", palette, true, engineNodeMod) {
                            SmartTubeBridge.startDownloadAndInstall(context, st.release)
                        }
                    }
                    is SmartTubeUpdateUiState.PermissionRequired -> {
                        YouTubeActionChip("Allow", "SETTINGS", palette, true, engineNodeMod) {
                            AppUpdaterEngine.openUnknownSourcesSettings(context)
                        }
                    }
                    else -> {
                        if (installInfo.installed) {
                            YouTubeActionChip("Launch ST", "PLAY", palette, true, engineNodeMod) {
                                SmartTubeBridge.launchHome(context, settings.smartTubeChannel)
                            }
                        } else {
                            YouTubeActionChip("Install ST", "DOWNLOAD", palette, true, engineNodeMod) {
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
                YouTubeActionChip(
                    label = when {
                        pluginStatus.isSyncing -> "Syncing..."
                        pluginStatus.isInstalled -> "Sync .dex"
                        else -> "Get .dex"
                    },
                    icon = if (pluginStatus.isInstalled) "REFRESH" else "DOWNLOAD",
                    palette = palette,
                    highlighted = !pluginStatus.isInstalled,
                    modifier = engineNodeMod
                ) {
                    if (!pluginStatus.isSyncing) {
                        scope.launch {
                            val res = YouTubePluginLoader.ensurePluginSynced(
                                context = context,
                                store = store,
                                repoSlugRaw = settings.mediaPluginRepo,
                                force = true
                            )
                            res.onSuccess {
                                Toast.makeText(context, "YourTube .dex plugin synced", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                errorBanner = err.message ?: "Plugin sync failed"
                            }
                        }
                    }
                }
            }
        }

        // SmartTube APK Download Progress Bar
        if (smartTubeUpdateState is SmartTubeUpdateUiState.Downloading) {
            val dl = smartTubeUpdateState as SmartTubeUpdateUiState.Downloading
            LinearProgressIndicator(
                progress = { dl.progress },
                color = palette.accent,
                trackColor = Color(0x28FFFFFF),
                modifier = Modifier.fillMaxWidth().height(metrics.progressBarHeight).clip(RoundedCornerShape(metrics.radiusSm))
            )
        }

        // Expandable Inline Channel Pin Drawer (Row 5)
        AnimatedVisibility(
            visible = showPinBar,
            enter = fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = fadeOut(tween(110)) + shrinkVertically(tween(140))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(metrics.radiusLg))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.90f))
                    .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(metrics.radiusLg))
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
                    onSubmitText = { raw -> pinChannelByInput(raw, closePinBar = true) },
                    modifier = Modifier.weight(1f)
                )
                YouTubeActionChip(
                    label = if (isPinning) "Pinning..." else "Pin Channel",
                    icon = "CHECK",
                    palette = palette,
                    highlighted = true
                ) {
                    pinChannelByInput(pinInput, closePinBar = true)
                }
            }
        }

        // 2. Discovery Topics, Active Search Filter & Pinned Channels Ribbon
        LazyRow(
            state = pillsRowState,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = metrics.gapSm, vertical = metrics.gapXs),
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
                                searchQuery = ""
                                WorkspaceSessionCache.yourTubeScrollIndex = 0
                                WorkspaceSessionCache.yourTubeScrollOffset = 0
                                launchLoadPinnedFeeds(selectedChannelId)
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        VectorIcon("CLOSE", palette.accent, Modifier.size(metrics.iconXs))
                        Text(
                            text = activeSearchLabel,
                            color = palette.accent,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
                if (hasOpenStChip) {
                    item(key = "open_in_st_chip") {
                        YouTubeActionChip(
                            label = "Open in SmartTube",
                            icon = "PLAY",
                            palette = palette,
                            highlighted = false
                        ) {
                            SmartTubeBridge.openSearch(context, searchQuery, settings.smartTubeChannel)
                        }
                    }
                }
            }

            if (pinnedChannels.isNotEmpty()) {
                item(key = "all_subs_chip") {
                    val allSelected = selectedChannelId == null && activeSearchLabel.isBlank()
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = allSelected, cornerRadius = metrics.scaledDp(99f)) {
                                activeSearchLabel = ""
                                selectedChannelId = null
                                launchLoadPinnedFeeds(null)
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                    ) {
                        Text(
                            text = "Subscriptions (${pinnedChannels.size})",
                            color = if (allSelected) palette.accent else palette.textPrimary,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                itemsIndexed(pinnedChannels, key = { _, ch -> "pin_${ch.channelId}" }) { _, ch ->
                    val active = selectedChannelId == ch.channelId && activeSearchLabel.isBlank()
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = active,
                                cornerRadius = metrics.scaledDp(99f),
                                onLongClick = { selectedChannelForMenu = ch }
                            ) {
                                activeSearchLabel = ""
                                selectedChannelId = ch.channelId
                                launchLoadPinnedFeeds(ch.channelId)
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                    ) {
                        Text(
                            text = ch.title,
                            color = if (active) palette.accent else palette.textPrimary,
                            fontSize = metrics.labelSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            // Curated 1-tap TV Discovery Chips (always available for instant browsing!)
            itemsIndexed(YOURTUBE_DISCOVERY_PILLS, key = { _, pair -> "disc_${pair.first}" }) { _, (label, query) ->
                val isSelected = activeSearchLabel == label
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = metrics.scaledDp(99f)) {
                            searchQuery = query
                            runSearch(rawInput = query, displayChipLabel = label, saveToHistory = false)
                        }
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm)
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) palette.accent else palette.textSecondary,
                        fontSize = metrics.labelSp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        // 3. Compact Recent Searches Strip
        if (showRecentStrip) {
            LazyRow(
                state = recentRowState,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                modifier = Modifier
                    .fillMaxWidth()
                    .tvDpadScrollContainer(recentRowState, isVertical = false)
            ) {
                item(key = "recent_label") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs),
                        modifier = Modifier.padding(end = metrics.gapXs)
                    ) {
                        VectorIcon("HISTORY", palette.textMuted, Modifier.size(metrics.iconXs))
                        Text(
                            text = "Recent:",
                            color = palette.textMuted,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                itemsIndexed(recentSearches, key = { _, q -> "rs_$q" }) { _, queryItem ->
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(
                                palette = palette,
                                cornerRadius = metrics.radiusSm,
                                onLongClick = { removeRecentSearch(queryItem) }
                            ) {
                                searchQuery = queryItem
                                runSearch(queryItem)
                            }
                            .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        VectorIcon("SEARCH", palette.accent, Modifier.size(metrics.iconXs))
                        Text(
                            text = queryItem,
                            color = palette.textPrimary,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = metrics.scaledDp(175f))
                        )
                    }
                }
                item(key = "clear_recent_searches") {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                clearAllRecentSearches()
                            }
                            .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs)
                    ) {
                        Text("Clear", color = palette.danger, fontSize = metrics.captionSp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Error Banner (dismissible)
        if (errorBanner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(metrics.radiusMd))
                    .background(Color(0x447F1D1D))
                    .border(metrics.hairlineWidth, palette.danger.copy(alpha = 0.6f), RoundedCornerShape(metrics.radiusMd))
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = errorBanner.orEmpty(),
                    color = Color(0xFFFCA5A5),
                    fontSize = metrics.labelSp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = metrics.gapSm)
                )
                YouTubeActionChip(
                    label = "Dismiss",
                    icon = "CLOSE",
                    palette = palette,
                    highlighted = false
                ) { errorBanner = null }
            }
        }

        // 4. Main Cinema Feed Canvas (Shimmer Loading / Continue Watching / Search & Subscription Grid)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoadingFeed -> {
                    YourTubeShimmerLoadingGrid(
                        palette = palette,
                        label = if (activeSearchLabel.isNotBlank()) "Searching \"$activeSearchLabel\"..." else "Loading YourTube feed..."
                    )
                }

                videos.isEmpty() && cwPreviewList.isNotEmpty() && isHomeStartPage -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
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
                                Text(
                                    text = "${recentWatches.size}",
                                    color = palette.accent,
                                    fontSize = metrics.captionSp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(metrics.radiusSm))
                                        .background(palette.accent.copy(alpha = 0.16f))
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs / 2)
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
                            gridItemsIndexed(cwPreviewList, key = { _, v -> "rw_${v.videoId}" }) { _, video ->
                                YouTubeVideoCard(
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
                    // Clean, Inviting Cinema Welcome Card with 1-Click Discovery Launch
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(metrics.radiusXl))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.84f))
                            .border(metrics.hairlineWidth, Color.White.copy(alpha = 0.10f), RoundedCornerShape(metrics.radiusXl))
                            .padding(metrics.gapLg),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.Start
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(metrics.scaledDp(38f))
                                    .clip(RoundedCornerShape(metrics.radiusMd))
                                    .background(palette.accent.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("YOUTUBE", palette.accent, Modifier.size(metrics.iconMd))
                            }
                            Column {
                                Text(
                                    text = "YourTube Cinema Hub",
                                    color = palette.textPrimary,
                                    fontSize = metrics.titleSp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isSmartTubeMode) "SmartTube Hybrid Mode • Zero Idle RAM" else "Built-In Cinema Engine • Plays with AI Video & Audio Enhancer",
                                    color = palette.accent,
                                    fontSize = metrics.labelSp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(Modifier.height(metrics.gapMd))
                        Text(
                            text = "Tap any topic pill above (Trending Telugu, DJ & Music, 4K Trailers), search above, or pin your favorite @channels for an ad-free TV feed.",
                            color = palette.textSecondary,
                            fontSize = metrics.bodySp,
                            lineHeight = metrics.scaledSp(18f)
                        )
                        Spacer(Modifier.height(metrics.gapLg))
                        Row(horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)) {
                            YouTubeActionChip(
                                label = "Browse Trending",
                                icon = "PLAY",
                                palette = palette,
                                highlighted = true
                            ) {
                                val first = YOURTUBE_DISCOVERY_PILLS.first()
                                searchQuery = first.second
                                runSearch(rawInput = first.second, displayChipLabel = first.first, saveToHistory = false)
                            }
                            YouTubeActionChip(
                                label = "Pin a Channel",
                                icon = "PLUS",
                                palette = palette,
                                highlighted = false
                            ) {
                                showPinBar = true
                            }
                            YouTubeActionChip(
                                label = "Engine Settings",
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
                            gridItemsIndexed(cwPreviewList, key = { _, v -> "home_rw_${v.videoId}" }) { _, video ->
                                YouTubeVideoCard(
                                    video = video,
                                    palette = palette,
                                    onClick = { playVideoItem(video) },
                                    onLongClick = { removeRecentWatch(video.videoId) }
                                )
                            }
                            item(key = "home_subs_header", span = { GridItemSpan(3) }) {
                                Text(
                                    text = "Latest From Subscriptions",
                                    color = palette.textSecondary,
                                    fontSize = metrics.bodySp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = metrics.gapSm, bottom = metrics.gapXs / 2)
                                )
                            }
                        }

                        gridItemsIndexed(videos, key = { _, v -> v.videoId }) { _, video ->
                            YouTubeVideoCard(
                                video = video,
                                palette = palette,
                                onClick = { playVideoItem(video) }
                            )
                        }
                    }
                }
            }

            // Stream Extraction Overlay (with Back-to-cancel & focus trap)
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
                            .clip(RoundedCornerShape(metrics.radiusLg))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.65f), RoundedCornerShape(metrics.radiusLg))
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

    // Pinned Channel Context Dialog (Hold OK on any pinned channel chip)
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
                            .clip(RoundedCornerShape(menuTokens.radiusXl))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .border(menuMetrics.hairlineWidth, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(menuTokens.radiusXl))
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

// Smooth pulsing shimmer skeleton grid shown while YourTube search or subscription feeds fetch
@Composable
private fun YourTubeShimmerLoadingGrid(
    palette: NexusPalette,
    label: String
) {
    val metrics = LocalNexusMetrics.current
    val transition = rememberInfiniteTransition(label = "ytShimmer")
    val pulse by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.60f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 780, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ytShimmerAlpha"
    )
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
                        .clip(RoundedCornerShape(metrics.radiusMd))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.72f))
                        .border(metrics.hairlineWidth, Color.White.copy(alpha = 0.08f), RoundedCornerShape(metrics.radiusMd))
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

// Crisp single-focus-node 16:9 Cinema YourTube Video Card (unified 1.04x focus zoom + elastic edge support)
@Composable
private fun YouTubeVideoCard(
    video: YouTubeVideoItem,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val metrics = LocalNexusMetrics.current
    var thumb by remember(video.videoId) { mutableStateOf<Bitmap?>(null) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(video.thumbnailUrl) {
        thumb = YouTubeHubEngine.loadThumbnailBitmap(video.thumbnailUrl)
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
        // Edge-to-edge 16:9 Thumbnail Viewport with subtle bottom gradient scrim & focus play badge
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

            // Subtle cinema bottom gradient so duration & resume badges stay crisp over bright thumbnails
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(metrics.scaledDp(34f))
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xB8000000)))
                    )
            )

            // Crisp floating Play emblem when focused on Android TV
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .size(metrics.badgeSquareSize)
                        .clip(CircleShape)
                        .background(Color(0xCC060C0E))
                        .border(metrics.scaledDp(1.2f), palette.accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconMd))
                }
            }

            // Resume timestamp + bottom progress bar
            if (video.lastPositionMs > 5_000L && video.durationMs > 0L) {
                val progressFrac = (video.lastPositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.03f, 1f)
                Text(
                    text = "Resume ${formatTime(video.lastPositionMs)}",
                    color = palette.accent,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = metrics.gapSm, bottom = metrics.gapSm)
                        .clip(RoundedCornerShape(metrics.radiusSm))
                        .background(Color(0xDD04080A))
                        .padding(horizontal = metrics.gapXs, vertical = metrics.gapXs / 2)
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

            if (video.durationLabel.isNotBlank()) {
                Text(
                    text = video.durationLabel,
                    color = Color.White,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = metrics.gapSm, bottom = if (video.lastPositionMs > 5_000L && video.durationMs > 0L) metrics.gapSm else metrics.gapXs)
                        .clip(RoundedCornerShape(metrics.radiusSm))
                        .background(Color(0xD6000000))
                        .padding(horizontal = metrics.gapXs, vertical = metrics.gapXs / 2)
                )
            }
        }

        // Fixed 2-line video title height so all grid cards stay aligned symmetrically
        Text(
            text = video.title,
            color = palette.textPrimary,
            fontSize = metrics.labelSp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = metrics.scaledSp(14.5f),
            modifier = Modifier.heightIn(min = metrics.scaledDp(29f)).padding(horizontal = metrics.gapXs / 2)
        )

        // Channel Name + Published Date footer row
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = metrics.gapXs / 2),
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
                modifier = Modifier.weight(1f).padding(end = metrics.gapSm)
            )
            if (video.publishedLabel.isNotBlank()) {
                Text(
                    text = video.publishedLabel,
                    color = palette.textMuted,
                    fontSize = metrics.microSp,
                    maxLines = 1
                )
            }
        }
    }
}

// Compact action pill used in the unified YourTube top bar
@Composable
private fun YouTubeActionChip(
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
            .tvGlassFocusable(palette = palette, isSelected = highlighted, cornerRadius = metrics.radiusMd, onClick = onClick)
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
