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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import tv.shree.nexus.ui.components.TvChannelRowSpec
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.TvWorkspaceEntryFocusEffect
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.cinemaCircleFocusable
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.nexusDialogSafePadding
import tv.shree.nexus.ui.components.rememberTvChannelController
import tv.shree.nexus.ui.components.tvChannelNode
import tv.shree.nexus.ui.components.tvFocusTrap
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvLazyFocusMemory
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
    val channelController = rememberTvChannelController()

    // Focus Row 0, Item 0 (Search Bar) immediately whenever user enters YourTube from the Main Sidebar
    TvWorkspaceEntryFocusEffect(
        controller = channelController,
        isScreenActive = isScreenActive,
        enabled = !showQrDialog && selectedChannelForMenu == null && !isResolvingStream
    )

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
    val pillCount = (if (hasClearSearchChip) 1 else 0) +
        (if (hasOpenStChip) 1 else 0) +
        (if (pinnedChannels.isNotEmpty()) 1 + pinnedChannels.size else 0) +
        YOURTUBE_DISCOVERY_PILLS.size
    val showRecentStrip = recentSearches.isNotEmpty() && activeSearchLabel.isBlank()
    val cwPreviewList = remember(recentWatches) { recentWatches.take(6) }

    SideEffect {
        val specs = mutableListOf<TvChannelRowSpec>()
        // Row 0: Search Bar (0) -> [Go] -> QR -> Pin -> Mode -> Engine
        val row0Count = 5 + if (searchQuery.isNotBlank()) 1 else 0
        specs.add(TvChannelRowSpec(rowId = 0, itemCount = row0Count, sectionGroup = 0))
        if (showPinBar) {
            specs.add(TvChannelRowSpec(rowId = 5, itemCount = 2, sectionGroup = 5))
        }
        if (pillCount > 0) {
            specs.add(
                TvChannelRowSpec(
                    rowId = 10,
                    itemCount = pillCount,
                    sectionGroup = 10,
                    scrollToItem = { col -> pillsRowState.scrollToItem(col.coerceIn(0, (pillCount - 1).coerceAtLeast(0))) }
                )
            )
        }
        if (showRecentStrip) {
            val recentFocusCount = recentSearches.size + 1 // chips + Clear
            specs.add(
                TvChannelRowSpec(
                    rowId = 20,
                    itemCount = recentFocusCount,
                    sectionGroup = 20,
                    scrollToItem = { col -> recentRowState.scrollToItem((col + 1).coerceAtLeast(0)) }
                )
            )
        }
        if (errorBanner != null) {
            specs.add(TvChannelRowSpec(rowId = 25, itemCount = 1, sectionGroup = 25))
        }
        if (!isLoadingFeed) {
            when {
                videos.isEmpty() && cwPreviewList.isNotEmpty() && isHomeStartPage -> {
                    specs.add(TvChannelRowSpec(rowId = 30, itemCount = 1, sectionGroup = 30))
                    val cwRows = (cwPreviewList.size + 2) / 3
                    for (r in 0 until cwRows) {
                        val colsInRow = minOf(3, cwPreviewList.size - r * 3)
                        specs.add(TvChannelRowSpec(rowId = 100 + r, itemCount = colsInRow, sectionGroup = 100))
                    }
                }
                videos.isEmpty() -> {
                    specs.add(TvChannelRowSpec(rowId = 30, itemCount = 3, sectionGroup = 30))
                }
                else -> {
                    if (isHomeStartPage && cwPreviewList.isNotEmpty()) {
                        specs.add(TvChannelRowSpec(rowId = 30, itemCount = 1, sectionGroup = 30))
                        val cwRows = (cwPreviewList.size + 2) / 3
                        for (r in 0 until cwRows) {
                            val colsInRow = minOf(3, cwPreviewList.size - r * 3)
                            specs.add(TvChannelRowSpec(rowId = 100 + r, itemCount = colsInRow, sectionGroup = 100))
                        }
                    }
                    val vidRows = (videos.size + 2) / 3
                    for (r in 0 until vidRows) {
                        val colsInRow = minOf(3, videos.size - r * 3)
                        specs.add(TvChannelRowSpec(rowId = 200 + r, itemCount = colsInRow, sectionGroup = 200))
                    }
                }
            }
        }
        channelController.setRowSpecs(
            specs = specs,
            onScrollToRow = { targetRowId, targetCol ->
                if (!isLoadingFeed) {
                    if (videos.isEmpty() && cwPreviewList.isNotEmpty() && isHomeStartPage && targetRowId >= 100) {
                        val idx = ((targetRowId - 100) * 3 + targetCol).coerceIn(0, (cwPreviewList.size - 1).coerceAtLeast(0))
                        cwOnlyGridState.scrollToItem(idx)
                    } else if (videos.isNotEmpty()) {
                        val hasCwBlock = isHomeStartPage && cwPreviewList.isNotEmpty()
                        when {
                            targetRowId == 30 && hasCwBlock -> resultsGridState.scrollToItem(0)
                            targetRowId in 100..199 && hasCwBlock -> {
                                val cwIdx = ((targetRowId - 100) * 3 + targetCol).coerceIn(0, cwPreviewList.size - 1)
                                resultsGridState.scrollToItem(1 + cwIdx)
                            }
                            targetRowId >= 200 -> {
                                val offset = if (hasCwBlock) 2 + cwPreviewList.size else 0
                                val vidIdx = ((targetRowId - 200) * 3 + targetCol).coerceIn(0, (videos.size - 1).coerceAtLeast(0))
                                resultsGridState.scrollToItem(offset + vidIdx)
                            }
                        }
                    }
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = metrics.padH, vertical = metrics.padV),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Unified Streamlined Top Command Strip (Search Bar leads as Row 0 Item 0 for instant TV focus!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(palette.cardSurfaceBase.copy(alpha = 0.86f))
                .border(0.85.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // Non-focusable YourTube brand crest so Search Bar is deterministically Row 0, Item 0
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(palette.accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("YOUTUBE", palette.accent, Modifier.size(16.dp))
            }

            // Wide Cinema Search Input (Row 0, Col 0)
            var row0Col = 0
            val searchCol = row0Col++
            val goCol = if (searchQuery.isNotBlank()) row0Col++ else -1
            val qrCol = row0Col++
            val pinCol = row0Col++
            val modeCol = row0Col++
            val engineCol = row0Col

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0x5504080A))
                    .border(0.75.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(11.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                VectorIcon("SEARCH", palette.accent, Modifier.size(15.dp))
                TvGlassTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "Search videos, paste link, or @channel...",
                    palette = palette,
                    fontSize = 12.5.sp,
                    cornerRadius = 8.dp,
                    horizontalPadding = 6.dp,
                    verticalPadding = 4.dp,
                    backgroundColor = Color.Transparent,
                    imeAction = ImeAction.Search,
                    focusModifier = Modifier.tvChannelNode(channelController, rowId = 0, colIndex = searchCol),
                    onSubmitText = { runSearch(it) },
                    modifier = Modifier.weight(1f)
                )
                if (searchQuery.isNotBlank() && goCol >= 0) {
                    YouTubeActionChip(
                        label = "Go",
                        icon = "SEARCH",
                        palette = palette,
                        highlighted = true,
                        modifier = Modifier.tvChannelNode(channelController, rowId = 0, colIndex = goCol)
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
                highlighted = false,
                modifier = Modifier.tvChannelNode(channelController, rowId = 0, colIndex = qrCol)
            ) {
                showQrDialog = true
            }
            YouTubeActionChip(
                label = if (showPinBar) "Close" else "Pin",
                icon = if (showPinBar) "CLOSE" else "PLUS",
                palette = palette,
                highlighted = showPinBar,
                modifier = Modifier.tvChannelNode(channelController, rowId = 0, colIndex = pinCol)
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
                highlighted = true,
                modifier = Modifier.tvChannelNode(channelController, rowId = 0, colIndex = modeCol)
            ) {
                val nextMode = if (isSmartTubeMode) YouTubeMode.IN_APP_DEX else YouTubeMode.SMARTTUBE_HYBRID
                onUpdateSettings(settings.copy(youtubeModeId = nextMode.id))
                Toast.makeText(context, "YourTube Engine: ${nextMode.label}", Toast.LENGTH_SHORT).show()
            }

            // Single contextual Engine / Update pill
            val engineNodeMod = Modifier.tvChannelNode(channelController, rowId = 0, colIndex = engineCol)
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
                modifier = Modifier.fillMaxWidth().height(3.5.dp).clip(RoundedCornerShape(2.dp))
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
                    .clip(RoundedCornerShape(13.dp))
                    .background(palette.cardSurfaceBase.copy(alpha = 0.90f))
                    .border(0.85.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(13.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvGlassTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    placeholder = "Enter @handle, youtube.com/@channel, or UC... ID to pin",
                    palette = palette,
                    fontSize = 12.sp,
                    cornerRadius = 8.dp,
                    horizontalPadding = 10.dp,
                    verticalPadding = 6.dp,
                    backgroundColor = Color(0x4A000000),
                    imeAction = ImeAction.Done,
                    focusModifier = Modifier.tvChannelNode(channelController, rowId = 5, colIndex = 0),
                    onSubmitText = { raw -> pinChannelByInput(raw, closePinBar = true) },
                    modifier = Modifier.weight(1f)
                )
                YouTubeActionChip(
                    label = if (isPinning) "Pinning..." else "Pin Channel",
                    icon = "CHECK",
                    palette = palette,
                    highlighted = true,
                    modifier = Modifier.tvChannelNode(channelController, rowId = 5, colIndex = 1)
                ) {
                    pinChannelByInput(pinInput, closePinBar = true)
                }
            }
        }

        // 2. Discovery Topics, Active Search Filter & Pinned Channels Ribbon (Row 10)
        val clearSearchCol = if (hasClearSearchChip) 0 else -1
        val openStCol = if (hasOpenStChip) 1 else -1
        val subsBaseCol = (if (hasClearSearchChip) 1 else 0) + (if (hasOpenStChip) 1 else 0)
        val discBaseCol = subsBaseCol + if (pinnedChannels.isNotEmpty()) 1 + pinnedChannels.size else 0

        LazyRow(
            state = pillsRowState,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (hasClearSearchChip) {
                item(key = "clear_search_chip") {
                    Row(
                        modifier = Modifier
                            .tvChannelNode(channelController, rowId = 10, colIndex = clearSearchCol)
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 99.dp) {
                                activeSearchLabel = ""
                                searchQuery = ""
                                WorkspaceSessionCache.yourTubeScrollIndex = 0
                                WorkspaceSessionCache.yourTubeScrollOffset = 0
                                launchLoadPinnedFeeds(selectedChannelId)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("CLOSE", palette.accent, Modifier.size(11.dp))
                        Text(
                            text = activeSearchLabel,
                            color = palette.accent,
                            fontSize = 11.sp,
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
                            highlighted = false,
                            modifier = Modifier.tvChannelNode(channelController, rowId = 10, colIndex = openStCol)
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
                            .tvChannelNode(channelController, rowId = 10, colIndex = subsBaseCol)
                            .tvGlassFocusable(palette = palette, isSelected = allSelected, cornerRadius = 99.dp) {
                                activeSearchLabel = ""
                                selectedChannelId = null
                                launchLoadPinnedFeeds(null)
                            }
                            .padding(horizontal = 13.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Subscriptions (${pinnedChannels.size})",
                            color = if (allSelected) palette.accent else palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                itemsIndexed(pinnedChannels, key = { _, ch -> "pin_${ch.channelId}" }) { idx, ch ->
                    val active = selectedChannelId == ch.channelId && activeSearchLabel.isBlank()
                    Box(
                        modifier = Modifier
                            .tvChannelNode(channelController, rowId = 10, colIndex = subsBaseCol + 1 + idx)
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = active,
                                cornerRadius = 99.dp,
                                onLongClick = { selectedChannelForMenu = ch }
                            ) {
                                activeSearchLabel = ""
                                selectedChannelId = ch.channelId
                                launchLoadPinnedFeeds(ch.channelId)
                            }
                            .padding(horizontal = 13.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = ch.title,
                            color = if (active) palette.accent else palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            // Curated 1-tap TV Discovery Chips (always available for instant browsing!)
            itemsIndexed(YOURTUBE_DISCOVERY_PILLS, key = { _, pair -> "disc_${pair.first}" }) { idx, (label, query) ->
                val isSelected = activeSearchLabel == label
                Box(
                    modifier = Modifier
                        .tvChannelNode(channelController, rowId = 10, colIndex = discBaseCol + idx)
                        .tvGlassFocusable(palette = palette, isSelected = isSelected, cornerRadius = 99.dp) {
                            searchQuery = query
                            runSearch(rawInput = query, displayChipLabel = label, saveToHistory = false)
                        }
                        .padding(horizontal = 13.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) palette.accent else palette.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        // 3. Compact Recent Searches Strip (Row 20)
        if (showRecentStrip) {
            LazyRow(
                state = recentRowState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item(key = "recent_label") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(end = 2.dp)
                    ) {
                        VectorIcon("HISTORY", palette.textMuted, Modifier.size(12.dp))
                        Text(
                            text = "Recent:",
                            color = palette.textMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                itemsIndexed(recentSearches, key = { _, q -> "rs_$q" }) { idx, queryItem ->
                    Row(
                        modifier = Modifier
                            .tvChannelNode(channelController, rowId = 20, colIndex = idx)
                            .tvGlassFocusable(
                                palette = palette,
                                cornerRadius = 9.dp,
                                onLongClick = { removeRecentSearch(queryItem) }
                            ) {
                                searchQuery = queryItem
                                runSearch(queryItem)
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        VectorIcon("SEARCH", palette.accent, Modifier.size(10.dp))
                        Text(
                            text = queryItem,
                            color = palette.textPrimary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 175.dp)
                        )
                    }
                }
                item(key = "clear_recent_searches") {
                    Box(
                        modifier = Modifier
                            .tvChannelNode(channelController, rowId = 20, colIndex = recentSearches.size)
                            .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                clearAllRecentSearches()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("Clear", color = palette.danger, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Error Banner (Row 25, dismissible)
        if (errorBanner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0x447F1D1D))
                    .border(0.85.dp, palette.danger.copy(alpha = 0.6f), RoundedCornerShape(11.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = errorBanner.orEmpty(),
                    color = Color(0xFFFCA5A5),
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                YouTubeActionChip(
                    label = "Dismiss",
                    icon = "CLOSE",
                    palette = palette,
                    highlighted = false,
                    modifier = Modifier.tvChannelNode(channelController, rowId = 25, colIndex = 0)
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
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                VectorIcon("PLAY", palette.accent, Modifier.size(14.dp))
                                Text(
                                    text = "Continue Watching",
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${recentWatches.size}",
                                    color = palette.accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.accent.copy(alpha = 0.16f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .tvChannelNode(channelController, rowId = 30, colIndex = 0)
                                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                        clearAllRecentWatches()
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text("Clear All", color = palette.danger, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        LazyVerticalGrid(
                            state = cwOnlyGridState,
                            columns = GridCells.Fixed(3),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 28.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            gridItemsIndexed(cwPreviewList, key = { _, v -> "rw_${v.videoId}" }) { idx, video ->
                                YouTubeVideoCard(
                                    video = video,
                                    palette = palette,
                                    modifier = Modifier.tvChannelNode(
                                        controller = channelController,
                                        rowId = 100 + idx / 3,
                                        colIndex = idx % 3
                                    ),
                                    onClick = { playVideoItem(video) },
                                    onLongClick = { removeRecentWatch(video.videoId) }
                                )
                            }
                        }
                    }
                }

                videos.isEmpty() -> {
                    // Clean, Inviting Cinema Welcome Card with 1-Click Discovery Launch (Row 30)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.84f))
                            .border(0.85.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                            .padding(26.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.Start
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(palette.accent.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("YOUTUBE", palette.accent, Modifier.size(22.dp))
                            }
                            Column {
                                Text(
                                    text = "YourTube Cinema Hub",
                                    color = palette.textPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isSmartTubeMode) "SmartTube Hybrid Mode • Zero Idle RAM" else "Built-In Cinema Engine • Plays with AI Video & Audio Enhancer",
                                    color = palette.accent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Tap any topic pill above (Trending Telugu, DJ & Music, 4K Trailers), search above, or pin your favorite @channels for an ad-free TV feed.",
                            color = palette.textSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            YouTubeActionChip(
                                label = "Browse Trending",
                                icon = "PLAY",
                                palette = palette,
                                highlighted = true,
                                modifier = Modifier.tvChannelNode(channelController, rowId = 30, colIndex = 0)
                            ) {
                                val first = YOURTUBE_DISCOVERY_PILLS.first()
                                searchQuery = first.second
                                runSearch(rawInput = first.second, displayChipLabel = first.first, saveToHistory = false)
                            }
                            YouTubeActionChip(
                                label = "Pin a Channel",
                                icon = "PLUS",
                                palette = palette,
                                highlighted = false,
                                modifier = Modifier.tvChannelNode(channelController, rowId = 30, colIndex = 1)
                            ) {
                                showPinBar = true
                            }
                            YouTubeActionChip(
                                label = "Engine Settings",
                                icon = "SETTINGS",
                                palette = palette,
                                highlighted = false,
                                modifier = Modifier.tvChannelNode(channelController, rowId = 30, colIndex = 2)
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
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 32.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (isHomeStartPage && cwPreviewList.isNotEmpty()) {
                            item(key = "home_cw_header", span = { GridItemSpan(3) }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        VectorIcon("PLAY", palette.accent, Modifier.size(13.dp))
                                        Text(
                                            text = "Continue Watching (${recentWatches.size})",
                                            color = palette.textPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvChannelNode(channelController, rowId = 30, colIndex = 0)
                                            .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                                clearAllRecentWatches()
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text("Clear All", color = palette.danger, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            gridItemsIndexed(cwPreviewList, key = { _, v -> "home_rw_${v.videoId}" }) { idx, video ->
                                YouTubeVideoCard(
                                    video = video,
                                    palette = palette,
                                    modifier = Modifier.tvChannelNode(
                                        controller = channelController,
                                        rowId = 100 + idx / 3,
                                        colIndex = idx % 3
                                    ),
                                    onClick = { playVideoItem(video) },
                                    onLongClick = { removeRecentWatch(video.videoId) }
                                )
                            }
                            item(key = "home_subs_header", span = { GridItemSpan(3) }) {
                                Text(
                                    text = "Latest From Subscriptions",
                                    color = palette.textSecondary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                )
                            }
                        }

                        gridItemsIndexed(videos, key = { _, v -> v.videoId }) { idx, video ->
                            YouTubeVideoCard(
                                video = video,
                                palette = palette,
                                modifier = Modifier.tvChannelNode(
                                    controller = channelController,
                                    rowId = 200 + idx / 3,
                                    colIndex = idx % 3
                                ),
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
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .border(1.dp, palette.accent.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 26.dp, vertical = 20.dp)
                    ) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(30.dp))
                        Text(
                            text = "Preparing HD/4K cinema stream...",
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Box(
                            modifier = Modifier
                                .focusRequester(cancelResolveFocus)
                                .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                    resolveStreamJob?.cancel()
                                    resolveStreamJob = null
                                    isResolvingStream = false
                                }
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Text("Cancel", color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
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
                            .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(menuTokens.radiusXl))
                            .tvModalSurface(onDismiss = { selectedChannelForMenu = null })
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = channelMenuTarget.title,
                                color = palette.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .focusRequester(closeFocus)
                                    .cinemaCircleFocusable(palette.accent) { selectedChannelForMenu = null },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("CLOSE", Color.White, Modifier.size(13.dp))
                            }
                        }
                        if (installInfo.installed) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
                                        selectedChannelForMenu = null
                                        SmartTubeBridge.openChannel(context, channelMenuTarget.channelId, settings.smartTubeChannel)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text("Open Channel in SmartTube", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) {
                                    val updated = pinnedChannels.filterNot { it.channelId == channelMenuTarget.channelId }
                                    pinnedChannels = updated
                                    store.saveYouTubeChannels(updated)
                                    if (selectedChannelId == channelMenuTarget.channelId) selectedChannelId = null
                                    selectedChannelForMenu = null
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text("Unpin Channel", color = palette.danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(
                color = palette.accent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
            userScrollEnabled = false,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            items(6) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(palette.cardSurfaceBase.copy(alpha = 0.72f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(13.dp))
                        .padding(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color.White.copy(alpha = pulse * 0.16f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.86f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = pulse * 0.18f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.52f)
                            .height(9.dp)
                            .clip(RoundedCornerShape(5.dp))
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
                cornerRadius = 13.dp,
                onLongClick = onLongClick,
                onFocusStateChanged = { isFocused = it },
                onClick = onClick
            )
            .padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Edge-to-edge 16:9 Thumbnail Viewport with subtle bottom gradient scrim & focus play badge
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(9.dp))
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
                VectorIcon("YOUTUBE", palette.accent.copy(alpha = 0.50f), Modifier.size(28.dp))
            }

            // Subtle cinema bottom gradient so duration & resume badges stay crisp over bright thumbnails
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(34.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xB8000000)))
                    )
            )

            // Crisp floating Play emblem when focused on Android TV
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC060C0E))
                        .border(1.2.dp, palette.accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("PLAY", palette.accent, Modifier.size(16.dp))
                }
            }

            // Resume timestamp + bottom progress bar
            if (video.lastPositionMs > 5_000L && video.durationMs > 0L) {
                val progressFrac = (video.lastPositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.03f, 1f)
                Text(
                    text = "Resume ${formatTime(video.lastPositionMs)}",
                    color = palette.accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 6.dp, bottom = 7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xDD04080A))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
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
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 6.dp, bottom = if (video.lastPositionMs > 5_000L && video.durationMs > 0L) 7.dp else 5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xD6000000))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                )
            }
        }

        // Fixed 2-line video title height so all grid cards stay aligned symmetrically
        Text(
            text = video.title,
            color = palette.textPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 14.5.sp,
            modifier = Modifier.heightIn(min = 29.dp).padding(horizontal = 2.dp)
        )

        // Channel Name + Published Date footer row
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = video.channelName,
                color = palette.accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            )
            if (video.publishedLabel.isNotBlank()) {
                Text(
                    text = video.publishedLabel,
                    color = palette.textMuted,
                    fontSize = 9.sp,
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
    Row(
        modifier = modifier
            .tvGlassFocusable(palette = palette, isSelected = highlighted, cornerRadius = 10.dp, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        VectorIcon(icon, if (highlighted) palette.accent else palette.textSecondary, Modifier.size(13.dp))
        Text(
            text = label,
            color = if (highlighted) palette.accent else palette.textPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
