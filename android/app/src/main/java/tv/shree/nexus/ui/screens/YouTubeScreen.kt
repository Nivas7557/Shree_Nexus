package tv.shree.nexus.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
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
import tv.shree.nexus.ui.components.tvFocusTrap
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvLazyFocusMemory
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss

/**
 * Dual-Mode Zero/Low-RAM YourTube TV Hub:
 * 1. SMARTTUBE_HYBRID (Default, 0 MB RAM): Lightweight RSS feeds + light search inside glass UI,
 *    launches 4K ad-free SmartTube directly + built-in yuliskov/SmartTube GitHub auto-updater.
 * 2. IN_APP_DEX (~15 MB Active RAM): CloudStream-style dynamic NewPipeExtractor .dex plugin
 *    hot-swapped from GitHub, playing straight inside ShreeNexus Cinema Player with AI Enhance.
 * Preserves natural Back-navigation state (search results + scroll position) via WorkspaceSessionCache
 * and keeps lean persisted history (max 6 recent searches + max 5 recently watched videos).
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

    // Restore natural Back-navigation state instantaneously from WorkspaceSessionCache
    var selectedChannelId by remember { mutableStateOf(WorkspaceSessionCache.yourTubeSelectedChannelId) }
    var searchQuery by remember { mutableStateOf(WorkspaceSessionCache.yourTubeSearchQuery) }
    var activeSearchLabel by remember { mutableStateOf(WorkspaceSessionCache.yourTubeActiveSearchLabel) }
    var videos by remember { mutableStateOf(WorkspaceSessionCache.yourTubeVideos) }

    var isLoadingFeed by remember { mutableStateOf(false) }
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

    // Continuously mirror YourTube browse state & scroll position so pressing Back from VideoPlayer feels instant & natural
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

    fun removeRecentWatch(videoId: String) {
        val updated = recentWatches.filterNot { it.videoId == videoId }
        recentWatches = updated
        store.saveYourTubeWatchHistory(updated)
    }

    fun clearAllRecentWatches() {
        recentWatches = emptyList()
        store.saveYourTubeWatchHistory(emptyList())
    }

    // Refresh SmartTube package detection + resume pending APK install when returning from settings/installer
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

    // Refresh watch progress + plugin status whenever YourTube becomes active (e.g. returning from player)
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
            // Cancel any in-flight extraction and read latest youtubeMode instead of a stale initial capture
            resolveStreamJob?.cancel()
            resolveStreamJob = null
            if (latestYoutubeMode == YouTubeMode.SMARTTUBE_HYBRID) {
                YouTubePluginLoader.unload()
            }
        }
    }

    suspend fun loadPinnedFeeds(filterChannelId: String? = selectedChannelId) {
        val targetChannels = if (filterChannelId != null) {
            pinnedChannels.filter { it.channelId == filterChannelId }
        } else {
            pinnedChannels
        }
        if (targetChannels.isEmpty()) {
            videos = emptyList()
            WorkspaceSessionCache.yourTubeScrollIndex = 0
            WorkspaceSessionCache.yourTubeScrollOffset = 0
            return
        }
        isLoadingFeed = true
        errorBanner = null
        activeSearchLabel = ""
        val fetched = coroutineScope {
            targetChannels.take(12).map { ch ->
                async { YouTubeHubEngine.fetchChannelFeed(ch.channelId).getOrDefault(emptyList()) }
            }.awaitAll().flatten()
        }
        videos = fetched
            .distinctBy { it.videoId }
            .sortedByDescending { it.publishedLabel }
        isLoadingFeed = false
    }

    // Only auto-load pinned subscription feeds when there are no active search results or cached items
    LaunchedEffect(isScreenActive, pinnedChannels.size, selectedChannelId) {
        if (isScreenActive && activeSearchLabel.isBlank() && videos.isEmpty() && pinnedChannels.isNotEmpty()) {
            loadPinnedFeeds(selectedChannelId)
        }
    }

    // Shared channel-pinning workflow reused by search-bar @handle input and the inline Pin Channel bar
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
                loadPinnedFeeds(pin.channelId)
                Toast.makeText(context, "Pinned ${pin.title}", Toast.LENGTH_SHORT).show()
            }.onFailure {
                errorBanner = it.message ?: "Failed to pin channel"
            }
            isPinning = false
        }
    }

    fun runSearch(rawInput: String) {
        val q = rawInput.trim()
        if (q.isBlank()) return

        // Direct video watch URL -> play/open immediately and save to recent watches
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

        // Handle @channel shortcut directly inside Search bar too
        if (q.startsWith("@") || q.contains("youtube.com/@") || q.contains("youtube.com/channel/")) {
            pinChannelByInput(q, closePinBar = false)
            return
        }

        recordRecentSearch(q)
        scope.launch {
            isLoadingFeed = true
            errorBanner = null
            activeSearchLabel = q
            WorkspaceSessionCache.yourTubeScrollIndex = 0
            WorkspaceSessionCache.yourTubeScrollOffset = 0
            val result = if (!isSmartTubeMode) {
                YouTubePluginLoader.searchVideos(context, store, settings.mediaPluginRepo, q)
                    .recoverCatching { YouTubeHubEngine.searchLight(q).getOrThrow() }
            } else {
                YouTubeHubEngine.searchLight(q)
            }
            result.onSuccess { list ->
                videos = list
                resultsGridState.scrollToItem(0, 0)
                if (list.isEmpty()) errorBanner = "No videos found for \"$q\""
            }.onFailure { err ->
                errorBanner = err.message ?: "Search failed"
            }
            isLoadingFeed = false
        }
    }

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
                    "Install SmartTube above or switch to In-App Engine in Settings",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            resolveStreamJob?.cancel()
            resolveStreamJob = scope.launch {
                isResolvingStream = true
                errorBanner = null
                try {
                    // Always extract fresh video + audio streams via .dex plugin so Continue Watching plays with full synced audio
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

    BackHandler(enabled = showPinBar || activeSearchLabel.isNotBlank() || selectedChannelId != null) {
        when {
            showPinBar -> showPinBar = false
            activeSearchLabel.isNotBlank() -> {
                activeSearchLabel = ""
                searchQuery = ""
                WorkspaceSessionCache.yourTubeScrollIndex = 0
                WorkspaceSessionCache.yourTubeScrollOffset = 0
                scope.launch { loadPinnedFeeds(selectedChannelId) }
            }
            selectedChannelId != null -> {
                selectedChannelId = null
                scope.launch { loadPinnedFeeds(null) }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = metrics.padH, vertical = metrics.padV),
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        // 1. Header Banner: YourTube Hub Mode Indicator + SmartTube / Plugin Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(15.dp))
                .background(palette.glossyCardBrush(false, false))
                .border(0.85.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(15.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 10.dp)
            ) {
                VectorIcon("YOUTUBE", palette.accent, Modifier.size(22.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "YourTube Hub",
                            color = palette.textPrimary,
                            fontSize = metrics.titleSp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = if (isSmartTubeMode) "SMARTTUBE HUB • 0 MB RAM" else "IN-APP ENGINE • ~15 MB",
                            color = Color.Black,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.accent)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    val statusLine = if (isSmartTubeMode) {
                        if (installInfo.installed) {
                            val chLabel = if (installInfo.isBeta) "Beta" else "Stable"
                            "SmartTube $chLabel v${installInfo.versionName.ifBlank { "?" }} ready — clicks play directly in 4K ad-free SmartTube"
                        } else {
                            "SmartTube not installed — tap 'Install SmartTube' to download official ${settings.smartTubeChannel.label} APK"
                        }
                    } else {
                        pluginStatus.statusMessage
                    }
                    Text(
                        text = statusLine,
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSmartTubeMode) {
                    if (installInfo.installed) {
                        YouTubeActionChip(
                            label = "Launch SmartTube",
                            icon = "PLAY",
                            palette = palette,
                            highlighted = true
                        ) {
                            SmartTubeBridge.launchHome(context, settings.smartTubeChannel)
                        }
                    }
                    when (val st = smartTubeUpdateState) {
                        is SmartTubeUpdateUiState.Checking -> {
                            YouTubeActionChip("Checking...", "REFRESH", palette, false) {}
                        }
                        is SmartTubeUpdateUiState.Downloading -> {
                            val pct = (st.progress * 100).toInt()
                            YouTubeActionChip("Cancel ($pct%)", "CLOSE", palette, true) {
                                SmartTubeBridge.cancelDownload()
                            }
                        }
                        is SmartTubeUpdateUiState.UpdateAvailable -> {
                            YouTubeActionChip(
                                label = if (installInfo.installed) "Update v${st.release.versionName}" else "Install v${st.release.versionName}",
                                icon = "DOWNLOAD",
                                palette = palette,
                                highlighted = true
                            ) {
                                SmartTubeBridge.startDownloadAndInstall(context, st.release)
                            }
                        }
                        is SmartTubeUpdateUiState.PermissionRequired -> {
                            YouTubeActionChip("Allow Install", "SETTINGS", palette, true) {
                                AppUpdaterEngine.openUnknownSourcesSettings(context)
                            }
                        }
                        else -> {
                            YouTubeActionChip(
                                label = if (installInfo.installed) "Check Update" else "Install SmartTube",
                                icon = if (installInfo.installed) "REFRESH" else "DOWNLOAD",
                                palette = palette,
                                highlighted = !installInfo.installed
                            ) {
                                scope.launch {
                                    val res = SmartTubeBridge.checkLatestRelease(context, settings.smartTubeChannel)
                                    if (res is SmartTubeUpdateUiState.UpdateAvailable && !installInfo.installed) {
                                        SmartTubeBridge.startDownloadAndInstall(context, res.release)
                                    } else if (res is SmartTubeUpdateUiState.UpToDate) {
                                        Toast.makeText(context, "SmartTube v${res.currentVersion} is up to date", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    }
                } else {
                    YouTubeActionChip(
                        label = when {
                            pluginStatus.isSyncing -> "Syncing .dex..."
                            pluginStatus.isInstalled -> "Update .dex"
                            else -> "Download .dex"
                        },
                        icon = if (pluginStatus.isInstalled) "REFRESH" else "DOWNLOAD",
                        palette = palette,
                        highlighted = !pluginStatus.isInstalled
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

                YouTubeActionChip("Mode", "SLIDERS", palette, false) {
                    val nextMode = if (isSmartTubeMode) YouTubeMode.IN_APP_DEX else YouTubeMode.SMARTTUBE_HYBRID
                    onUpdateSettings(settings.copy(youtubeModeId = nextMode.id))
                    Toast.makeText(context, "YourTube Mode: ${nextMode.label}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        if (smartTubeUpdateState is SmartTubeUpdateUiState.Downloading) {
            val dl = smartTubeUpdateState as SmartTubeUpdateUiState.Downloading
            LinearProgressIndicator(
                progress = { dl.progress },
                color = palette.accent,
                trackColor = Color(0x33FFFFFF),
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
            )
        }

        // 2. Search, URL Launch & Phone QR Companion Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(palette.glossyCardBrush(false, false))
                .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(13.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VectorIcon("SEARCH", palette.accent, Modifier.size(16.dp))
            TvGlassTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search YourTube, paste video link, or type @channel...",
                palette = palette,
                fontSize = 13.sp,
                cornerRadius = 9.dp,
                horizontalPadding = 8.dp,
                verticalPadding = 4.dp,
                backgroundColor = Color.Transparent,
                imeAction = ImeAction.Search,
                onSubmitText = { runSearch(it) },
                modifier = Modifier.weight(1f)
            )
            YouTubeActionChip("Search", "SEARCH", palette, searchQuery.isNotBlank()) {
                runSearch(searchQuery)
            }
            if (isSmartTubeMode && installInfo.installed && searchQuery.isNotBlank()) {
                YouTubeActionChip("In SmartTube", "PLAY", palette, false) {
                    recordRecentSearch(searchQuery)
                    SmartTubeBridge.openSearch(context, searchQuery, settings.smartTubeChannel)
                }
            }
            YouTubeActionChip("Phone QR", "QR_CODE", palette, false) {
                showQrDialog = true
            }
            YouTubeActionChip(if (showPinBar) "Cancel" else "+ Pin Channel", "PLUS", palette, showPinBar) {
                showPinBar = !showPinBar
            }
        }

        // Optional Inline Channel Pin Bar
        if (showPinBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.glossyCardBrush(false, false))
                    .border(0.75.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvGlassTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    placeholder = "Enter @channel, youtube.com/@handle, or UC... channel ID",
                    palette = palette,
                    fontSize = 12.sp,
                    cornerRadius = 8.dp,
                    horizontalPadding = 10.dp,
                    verticalPadding = 6.dp,
                    backgroundColor = Color(0x45000000),
                    imeAction = ImeAction.Done,
                    onSubmitText = { raw -> pinChannelByInput(raw, closePinBar = true) },
                    modifier = Modifier.weight(1f)
                )
                YouTubeActionChip(if (isPinning) "Resolving..." else "Pin Feed", "CHECK", palette, true) {
                    pinChannelByInput(pinInput, closePinBar = true)
                }
            }
        }

        // 3. Pinned Channels & Active Search Ribbon
        if (pinnedChannels.isNotEmpty() || activeSearchLabel.isNotBlank()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().tvLazyFocusMemory()
            ) {
                if (activeSearchLabel.isNotBlank()) {
                    item {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                                    activeSearchLabel = ""
                                    searchQuery = ""
                                    WorkspaceSessionCache.yourTubeScrollIndex = 0
                                    WorkspaceSessionCache.yourTubeScrollOffset = 0
                                    scope.launch { loadPinnedFeeds(selectedChannelId) }
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text("Clear Search: \"$activeSearchLabel\"", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (pinnedChannels.isNotEmpty()) {
                    item {
                        val allSelected = selectedChannelId == null && activeSearchLabel.isBlank()
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, isSelected = allSelected, cornerRadius = 9.dp) {
                                    activeSearchLabel = ""
                                    selectedChannelId = null
                                    scope.launch { loadPinnedFeeds(null) }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("All Subscriptions (${pinnedChannels.size})", color = if (allSelected) palette.accent else palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    items(pinnedChannels, key = { it.channelId }) { ch ->
                        val active = selectedChannelId == ch.channelId && activeSearchLabel.isBlank()
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = active,
                                    cornerRadius = 9.dp,
                                    onLongClick = { selectedChannelForMenu = ch }
                                ) {
                                    activeSearchLabel = ""
                                    selectedChannelId = ch.channelId
                                    scope.launch { loadPinnedFeeds(ch.channelId) }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(ch.title, color = if (active) palette.accent else palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }

        // 4. Top Recents: Lean Recent Searches Strip (max 6) with 1-click re-search, individual remove & Clear All
        if (recentSearches.isNotEmpty() && activeSearchLabel.isBlank()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("HISTORY", palette.accent, Modifier.size(13.dp))
                        Text(
                            text = "Recent Searches (${recentSearches.size}/6)",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                clearAllRecentSearches()
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "Clear All",
                            color = palette.textMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().tvLazyFocusMemory()
                ) {
                    items(recentSearches, key = { "rs_$it" }) { queryItem ->
                        // Sibling non-nested focus targets: main chip re-searches, trailing X removes
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x2E000000))
                                .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                                .padding(horizontal = 3.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                        searchQuery = queryItem
                                        runSearch(queryItem)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                VectorIcon("SEARCH", palette.accent, Modifier.size(11.dp))
                                Text(
                                    text = queryItem,
                                    color = palette.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 180.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                                        removeRecentSearch(queryItem)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("CLOSE", palette.textMuted, Modifier.size(10.dp))
                            }
                        }
                    }
                }
            }
        }

        if (errorBanner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x457F1D1D))
                    .border(0.8.dp, palette.danger.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(errorBanner ?: "", color = Color(0xFFFCA5A5), fontSize = 11.5.sp, modifier = Modifier.weight(1f))
                YouTubeActionChip("Dismiss", "CLOSE", palette, false) { errorBanner = null }
            }
        }

        // 5. Main Content Area: Home Starting Page (Continue Watching 3x2 Thumbnail Grid, max 6) / Search / Pinned Feeds
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isHomeStartPage = activeSearchLabel.isBlank() && selectedChannelId == null
            when {
                isLoadingFeed -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("Loading YourTube feed...", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
                videos.isEmpty() && recentWatches.isNotEmpty() && isHomeStartPage -> {
                    // Home Starting Page: Continue Watching (max 6 = 2 rows x 3 thumbnails) with fresh audio+video resume
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VectorIcon("PLAY", palette.accent, Modifier.size(13.dp))
                                Text(
                                    text = "Continue Watching (${recentWatches.size}/6)",
                                    color = palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isSmartTubeMode && installInfo.installed) {
                                    YouTubeActionChip("SmartTube Home", "PLAY", palette, false) {
                                        SmartTubeBridge.launchHome(context, settings.smartTubeChannel)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                            clearAllRecentWatches()
                                        }
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "Clear All",
                                        color = palette.danger,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        val ytMetrics = LocalNexusMetrics.current
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            horizontalArrangement = Arrangement.spacedBy(ytMetrics.gapSm),
                            verticalArrangement = Arrangement.spacedBy(ytMetrics.gapSm),
                            modifier = Modifier.weight(1f).fillMaxWidth().tvLazyFocusMemory()
                        ) {
                            gridItems(recentWatches.take(6), key = { "rw_${it.videoId}" }) { video ->
                                YouTubeVideoCard(
                                    video = video,
                                    palette = palette,
                                    onClick = { playVideoItem(video) },
                                    onRemove = { removeRecentWatch(video.videoId) }
                                )
                            }
                        }
                    }
                }
                videos.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.glossyCardBrush(false, false))
                            .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(16.dp))
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text(
                            text = if (isSmartTubeMode) {
                                "SmartTube Hybrid Hub (0 MB RAM)"
                            } else {
                                "In-App YourTube Cinema Engine (~15 MB RAM)"
                            },
                            color = palette.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (isSmartTubeMode) {
                                "Search any video above, scan Phone QR to paste links, or tap '+ Pin Channel' to build an ad-free subscription wall. Selecting a video launches 4K SmartTube directly — or tap 'Launch SmartTube' for your full SmartTube home screen."
                            } else {
                                "Tap 'Download .dex' (once) to pull the auto-synced NewPipeExtractor plugin from GitHub. Search or pin channels above to play videos directly inside ShreeNexus Video Player with GPU AI+ Enhance."
                            },
                            color = palette.textSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (isSmartTubeMode && installInfo.installed) {
                                YouTubeActionChip("Open SmartTube Home", "PLAY", palette, true) {
                                    SmartTubeBridge.launchHome(context, settings.smartTubeChannel)
                                }
                            }
                            YouTubeActionChip("Switch Engine Mode", "SETTINGS", palette, false) {
                                onOpenSettings()
                            }
                        }
                    }
                }
                else -> {
                    val ytMetrics = LocalNexusMetrics.current
                    LazyVerticalGrid(
                        state = resultsGridState,
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(ytMetrics.gapSm),
                        verticalArrangement = Arrangement.spacedBy(ytMetrics.gapSm),
                        modifier = Modifier.fillMaxSize().tvLazyFocusMemory()
                    ) {
                        // On Home starting page with pinned channels, keep Continue Watching (max 6, 3/row) right at the top
                        if (isHomeStartPage && recentWatches.isNotEmpty()) {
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
                                            text = "Continue Watching (${recentWatches.size}/6)",
                                            color = palette.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                                clearAllRecentWatches()
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "Clear All",
                                            color = palette.danger,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            gridItems(recentWatches.take(6), key = { "home_rw_${it.videoId}" }) { video ->
                                YouTubeVideoCard(
                                    video = video,
                                    palette = palette,
                                    onClick = { playVideoItem(video) },
                                    onRemove = { removeRecentWatch(video.videoId) }
                                )
                            }
                            item(key = "home_subs_header", span = { GridItemSpan(3) }) {
                                Text(
                                    text = "Latest From Pinned Channels",
                                    color = palette.textSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                )
                            }
                        }
                        gridItems(videos, key = { it.videoId }) { video ->
                            YouTubeVideoCard(
                                video = video,
                                palette = palette,
                                onClick = { playVideoItem(video) }
                            )
                        }
                    }
                }
            }

            if (isResolvingStream) {
                // Trap D-Pad focus, consume touch taps, and allow Back/Cancel to abort in-flight .dex extraction cleanly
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
                        .background(Color(0x52020706))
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
                            .background(Color(0xF50B1615))
                            .border(1.dp, palette.accent.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 24.dp, vertical = 18.dp)
                    ) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(30.dp))
                        Text("Resolving HD/4K stream via .dex plugin...", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Box(
                            modifier = Modifier
                                .focusRequester(cancelResolveFocus)
                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp) {
                                    resolveStreamJob?.cancel()
                                    resolveStreamJob = null
                                    isResolvingStream = false
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("Cancel", color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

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
                    .background(Color(0x5C020706))
                    .tvScrimDismiss { selectedChannelForMenu = null }
                    .nexusDialogSafePadding(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .width(menuMetrics.dialogWidthCompact)
                        .heightIn(max = menuMetrics.dialogMaxHeight)
                        .clip(RoundedCornerShape(menuTokens.radiusXl))
                        .background(Color(0xF5091514))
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
                        Text(channelMenuTarget.title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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

@Composable
private fun YouTubeVideoCard(
    video: YouTubeVideoItem,
    palette: NexusPalette,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null
) {
    var thumb by remember(video.videoId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(video.thumbnailUrl) {
        thumb = YouTubeHubEngine.loadThumbnailBitmap(video.thumbnailUrl)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0x26000000))
            .border(0.75.dp, palette.glassHairline, RoundedCornerShape(11.dp))
            .padding(5.5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Primary focusable playback surface (non-nested with optional remove action below)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .tvGlassFocusable(
                    palette = palette,
                    cornerRadius = 9.dp,
                    borderlessWhenIdle = true,
                    onLongClick = onRemove,
                    onClick = onClick
                )
                .padding(2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x45000000)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumb
                // Memoize ImageBitmap conversion so scrolling or focus animations do not wrap the Bitmap repeatedly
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
                    VectorIcon("YOUTUBE", palette.accent.copy(alpha = 0.65f), Modifier.size(26.dp))
                }

                if (video.lastPositionMs > 5_000L && video.durationMs > 0L) {
                    val progressFrac = (video.lastPositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.03f, 1f)
                    Text(
                        text = "Resume ${formatTime(video.lastPositionMs)}",
                        color = palette.accent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 5.dp, bottom = 7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xD9030A09))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Color(0x66FFFFFF))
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
                            .padding(end = 5.dp, bottom = if (video.lastPositionMs > 5_000L && video.durationMs > 0L) 7.dp else 5.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xCC000000))
                            .padding(horizontal = 4.5.dp, vertical = 1.5.dp)
                    )
                }
            }

            Text(
                text = video.title,
                color = palette.textPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 14.5.sp
            )
        }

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
            if (onRemove != null) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .tvGlassFocusable(palette = palette, cornerRadius = 6.dp, borderlessWhenIdle = true) {
                            onRemove()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", palette.textMuted, Modifier.size(10.dp))
                }
            } else if (video.publishedLabel.isNotBlank()) {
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

@Composable
private fun YouTubeActionChip(
    label: String,
    icon: String,
    palette: NexusPalette,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .tvGlassFocusable(palette = palette, isSelected = highlighted, cornerRadius = 9.dp, onClick = onClick)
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
