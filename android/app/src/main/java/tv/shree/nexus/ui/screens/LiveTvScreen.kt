package tv.shree.nexus.ui.screens

import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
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
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.EpgProgram
import tv.shree.nexus.model.IptvPlaylistSource
import tv.shree.nexus.model.IptvSourceType
import tv.shree.nexus.model.LiveTvAspectPreset
import tv.shree.nexus.model.LiveTvBufferProfile
import tv.shree.nexus.model.LiveTvChannel
import tv.shree.nexus.model.LiveTvStartupMode
import tv.shree.nexus.model.LiveTvUiMode
import tv.shree.nexus.model.LiveTvUserAgentPreset
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.StreamQualityCap
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import tv.shree.nexus.ui.components.AiEnhanceVideoView
import tv.shree.nexus.ui.components.AnchoredRollUpPopover
import tv.shree.nexus.engine.AudioEnhancerEffect
import tv.shree.nexus.model.AudioEnhanceMode
import tv.shree.nexus.ui.components.KeepScreenOnEffect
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
    settings: NexusSettingsState,
    palette: NexusPalette,
    store: NexusStore,
    onToggleAiEnhance: () -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onToggleFullscreen: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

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
    var recentChannelUrls by remember { mutableStateOf(store.loadRecentLiveChannels()) }
    var deadChannelUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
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

    // Mirror lightweight Live TV UI state into WorkspaceSessionCache so switching away releases ExoPlayer RAM while returning is 0ms
    SideEffect {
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

    // Loading / error / modal / AI+ / Audio-Sub / Number-Zap state
    var isLoadingPlaylist by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    var showLiveSettingsSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showAudioSubSheet by remember { mutableStateOf(false) }
    var showAiMenu by remember { mutableStateOf(false) }
    var showAudioEnhanceMenu by remember { mutableStateOf(false) }
    var splitCompareEnabled by remember { mutableStateOf(false) }
    var showFullscreenDrawer by remember { mutableStateOf(false) }
    var fullscreenOsdVisible by remember { mutableStateOf(true) }
    var lastOsdTouchMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var zapBannerText by remember { mutableStateOf<String?>(null) }
    var numberZapBuffer by remember { mutableStateOf("") }
    var reconnectTick by remember { mutableIntStateOf(0) }
    var channelFailCount by remember { mutableIntStateOf(0) }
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
    // Periodic 30-second clock tick so live EPG "NOW / NEXT" progress bars advance accurately while watching.
    var epgClockTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isScreenActive) {
        if (!isScreenActive) return@LaunchedEffect
        while (true) {
            delay(30_000L)
            epgClockTick = System.currentTimeMillis()
        }
    }

    // Resolve persisted Recently Watched channels against the loaded playlist (up to 8 quick-switch pills, deduplicated by id)
    val recentChannels = remember(allChannels, recentChannelUrls) {
        if (allChannels.isEmpty() || recentChannelUrls.isEmpty()) emptyList()
        else {
            val byUrl = allChannels.associateBy { it.streamUrl }
            recentChannelUrls.mapNotNull { byUrl[it] }.distinctBy { it.id }.take(8)
        }
    }

    // Cycle Live TV Sleep Timer (Off -> 15m -> 30m -> 60m -> 90m -> Off)
    fun cycleSleepTimer() {
        val nextMin = when (sleepTimerMinutes) {
            0 -> 15
            15 -> 30
            30 -> 60
            60 -> 90
            else -> 0
        }
        sleepTimerMinutes = nextMin
        if (nextMin > 0) {
            sleepTimerEndMs = System.currentTimeMillis() + nextMin * 60_000L
            sleepRemainingMin = nextMin
            zapBannerText = "Sleep Timer: ${nextMin}m"
        } else {
            sleepTimerEndMs = 0L
            sleepRemainingMin = 0
            zapBannerText = "Sleep Timer OFF"
        }
    }

    // Helper: select a channel cleanly while remembering previousChannel & persisted Recent Channels strip
    fun tuneChannel(target: LiveTvChannel, enterFullscreen: Boolean = false) {
        val current = activeChannel
        if (current != null && current.id != target.id) {
            previousChannel = current
        }
        channelFailCount = 0
        activeChannel = target
        val updatedRecents = (listOf(target.streamUrl) + recentChannelUrls.filterNot { it == target.streamUrl }).take(8)
        recentChannelUrls = updatedRecents
        store.saveRecentLiveChannels(updatedRecents)
        onUpdateSettings(
            settings.copy(
                liveTvLastSourceId = target.sourceId.ifBlank { activeSourceId.orEmpty() },
                liveTvLastChannelUrl = target.streamUrl,
                liveTvLastChannelName = target.name,
                liveTvLastCategory = selectedCategory
            )
        )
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

    // Persist active category when user switches categories so next launch remembers it accurately
    LaunchedEffect(selectedCategory) {
        if (selectedCategory != settings.liveTvLastCategory && allChannels.isNotEmpty()) {
            onUpdateSettings(settings.copy(liveTvLastCategory = selectedCategory))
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

    // Zap to previous or next channel inside the filtered channel list
    fun zapChannel(delta: Int) {
        val list = if (filteredChannels.isNotEmpty()) filteredChannels else allChannels
        if (list.isEmpty()) return
        val curIdx = list.indexOfFirst { it.id == activeChannel?.id }.coerceAtLeast(0)
        val nextIdx = (curIdx + delta + list.size) % list.size
        val target = list[nextIdx]
        tuneChannel(target)
        zapBannerText = "CH ${target.channelNumber.toString().padStart(3, '0')}  •  ${target.name}"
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
        showQualitySheet,
        showAudioSubSheet,
        showAiMenu,
        showAudioEnhanceMenu,
        settings.liveTvOsdTimeoutSec
    ) {
        if (isFullscreen && fullscreenOsdVisible &&
            !showFullscreenDrawer && !showLiveSettingsSheet && !showQualitySheet && !showAudioSubSheet && !showAiMenu && !showAudioEnhanceMenu
        ) {
            val timeoutMs = settings.liveTvOsdTimeoutSec.coerceIn(3, 15) * 1000L
            delay(timeoutMs)
            if (System.currentTimeMillis() - lastOsdTouchMs >= timeoutMs - 100L) {
                fullscreenOsdVisible = false
            }
        }
    }

    // Back button closes Video/Audio Enhancement / Audio-Sub / Quality / Settings / Sources / Channel drawer first, then exits Live TV fullscreen
    BackHandler(
        enabled = isScreenActive && (
            showAiMenu || showAudioEnhanceMenu || showAudioSubSheet || showQualitySheet || showLiveSettingsSheet ||
                showSourcesSheet || showFullscreenDrawer || isFullscreen
            )
    ) {
        when {
            showAiMenu -> showAiMenu = false
            showAudioEnhanceMenu -> showAudioEnhanceMenu = false
            showAudioSubSheet -> showAudioSubSheet = false
            showQualitySheet -> showQualitySheet = false
            showLiveSettingsSheet -> showLiveSettingsSheet = false
            showSourcesSheet -> showSourcesSheet = false
            showFullscreenDrawer -> showFullscreenDrawer = false
            isFullscreen -> onToggleFullscreen(false)
        }
    }

    // Whether Live TV video should actively stream right now (respects tab visibility + Mini-Preview setting)
    val shouldPlayLive = isScreenActive && (isFullscreen || settings.liveTvMiniPreviewEnabled)
    val hasActiveChannel = activeChannel != null
    val shouldAcquireLivePlayer = hasActiveChannel && shouldPlayLive

    // Prune stale EPG programmes whenever Live TV becomes active so long sessions stay memory-lean
    LaunchedEffect(isScreenActive) {
        if (isScreenActive) {
            WorkspaceSessionCache.pruneExpiredEpg()
        }
    }

    val livePoolConfig = remember(
        settings.liveTvBufferProfileId,
        settings.liveTvTimeshiftMinutes,
        settings.liveTvDecoderPriorityId
    ) {
        LivePlayerPoolConfig.from(
            profile = settings.liveTvBufferProfile,
            timeshiftMinutes = settings.liveTvTimeshiftMinutes,
            decoderPriority = settings.liveTvDecoderPriority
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
            ExoPlayerPool.releaseOrParkLivePlayer(acquired, keepWarm = true)
        }
    }
    val livePlayer: ExoPlayer? = livePlayerState

    // Hot-swap Live TV channel streams on the pooled ExoPlayer instance for instant zapping and zero MediaCodec churn
    LaunchedEffect(livePlayer, activeChannel?.id, settings.liveTvUserAgentId, reconnectTick) {
        val player = livePlayer ?: return@LaunchedEffect
        val ch = activeChannel ?: return@LaunchedEffect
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
    var liveAudioSessionId by remember { mutableIntStateOf(0) }
    var liveTracksRevision by remember { mutableIntStateOf(0) }
    var streamTechBadge by remember { mutableStateOf("") }
    var aspectFrameRef by remember { mutableStateOf<AspectRatioFrameLayout?>(null) }
    var aiSurfaceRef by remember { mutableStateOf<AiEnhanceVideoView?>(null) }

    // Keep Android TV screen awake while Live TV is actively playing + apply native Dialogue Boost
    KeepScreenOnEffect(keepOn = isScreenActive && isPlaying)
    // Attach native Android AudioEffect DSP (Dolby+, Voice Boost, Cinema Bass, Night Loudness + Boost dB) to Live TV audio
    AudioEnhancerEffect(
        audioSessionId = liveAudioSessionId,
        mode = settings.audioEnhanceMode,
        boostDb = settings.audioBoostDb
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

    DisposableEffect(livePlayer, aspectFrameRef, aiSurfaceRef, settings.liveTvAutoReconnect) {
        val player = livePlayer ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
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
                    liveAudioSessionId = runCatching { player.audioSessionId }.getOrDefault(liveAudioSessionId)
                    refreshLiveTechBadge(player)
                    val liveUrl = activeChannel?.streamUrl
                    if (liveUrl != null && liveUrl in deadChannelUrls) {
                        deadChannelUrls = deadChannelUrls - liveUrl
                    }
                }
            }

            // Auto-reconnect dropped live streams; verify channel didn't change during 2.2s delay before reconnecting
            override fun onPlayerError(error: PlaybackException) {
                val failing = activeChannel
                if (shouldPlayLive && failing != null) {
                    if (settings.liveTvAutoReconnect && channelFailCount < 2) {
                        channelFailCount++
                        val failingId = failing.id
                        zapBannerText = "Stream interrupted — reconnecting ($channelFailCount/2)..."
                        scope.launch {
                            delay(2200)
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
                        if (isFullscreen && filteredChannels.size > 1) {
                            zapBannerText = "${failing.name} offline — skipping next..."
                            scope.launch {
                                delay(1400)
                                if (activeChannel?.id == failing.id) {
                                    zapChannel(+1)
                                }
                            }
                        } else {
                            zapBannerText = "${failing.name} stream offline"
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

    // Instant <1ms GPU GLSL shader update for Live TV AI+ modes, strength, and Before | After Split Compare
    LaunchedEffect(
        settings.aiEnhanceEnabled,
        settings.aiEnhanceModeId,
        settings.aiEnhanceStrength,
        splitCompareEnabled,
        aiSurfaceRef
    ) {
        aiSurfaceRef?.setEnhanceMode(settings.effectiveAiEnhanceMode)
        aiSurfaceRef?.setEnhanceStrength(settings.aiEnhanceStrength)
        aiSurfaceRef?.setSplitCompare(splitCompareEnabled)
    }

    // Apply streaming quality cap live to the active Live TV stream without restarting player
    LaunchedEffect(livePlayer, settings.streamQualityCapId) {
        livePlayer?.let { StreamQualityController.applyQualityCap(it, settings.streamQualityCap) }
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
        val liveSettingsBtnFocus = remember { FocusRequester() }
        var lastLiveTriggerKey by remember { mutableStateOf<String?>(null) }

        val hasAnySubmenu = showFullscreenDrawer || showLiveSettingsSheet || showQualitySheet || showAudioSubSheet || showAiMenu || showAudioEnhanceMenu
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
            showLiveSettingsSheet = false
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
                    when (event.key) {
                        Key.ChannelUp -> {
                            zapChannel(-1)
                            return@onPreviewKeyEvent true
                        }
                        Key.ChannelDown -> {
                            zapChannel(+1)
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaPlayPause -> {
                            livePlayer?.let { if (it.isPlaying) it.pause() else it.play() }
                            lastOsdTouchMs = System.currentTimeMillis()
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaRewind -> {
                            seekLiveRelative(-10_000L)
                            lastOsdTouchMs = System.currentTimeMillis()
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaFastForward -> {
                            seekLiveRelative(+10_000L)
                            lastOsdTouchMs = System.currentTimeMillis()
                            return@onPreviewKeyEvent true
                        }
                        else -> Unit
                    }
                    if (!showFullscreenDrawer && !showLiveSettingsSheet && !showQualitySheet && !showAudioSubSheet && !showAiMenu && !showAudioEnhanceMenu && !fullscreenOsdVisible) {
                        when (event.key) {
                            Key.DirectionUp -> {
                                zapChannel(-1)
                                true
                            }
                            Key.DirectionDown -> {
                                zapChannel(+1)
                                true
                            }
                            Key.DirectionLeft -> {
                                showFullscreenDrawer = true
                                lastOsdTouchMs = System.currentTimeMillis()
                                true
                            }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionRight, Key.Menu, Key.Info -> {
                                fullscreenOsdVisible = true
                                lastOsdTouchMs = System.currentTimeMillis()
                                true
                            }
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
                    .then(if (fullscreenIdleFocus) Modifier.focusable() else Modifier)
            )
            if (livePlayer != null) {
                LiveVideoSurface(
                    player = livePlayer,
                    resizeMode = resizeMode,
                    aiEnhanceMode = settings.effectiveAiEnhanceMode,
                    aiEnhanceStrength = settings.aiEnhanceStrength,
                    splitCompare = splitCompareEnabled,
                    onRefsReady = { af, glView ->
                        aspectFrameRef = af
                        aiSurfaceRef = glView
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Floating Split-Compare labels when Before | After comparison is active
            if (splitCompareEnabled) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 68.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Text(
                        text = "ORIGINAL",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xA6000000))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Text(
                        text = settings.effectiveAiEnhanceMode.shortLabel.uppercase(),
                        color = palette.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xA6000000))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // TV Remote 0–9 Number Key Zapping floating badge with live channel name preview
            if (numberZapBuffer.isNotEmpty()) {
                val previewMatch = numberZapBuffer.toIntOrNull()?.let { n ->
                    allChannels.find { it.channelNumber == n }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 24.dp, end = 28.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xE6081417))
                        .border(1.5.dp, palette.accent, RoundedCornerShape(14.dp))
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "CH $numberZapBuffer",
                        color = palette.accent,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 2.sp
                    )
                    if (previewMatch != null) {
                        Text(
                            text = previewMatch.name,
                            color = Color.White,
                            fontSize = 12.sp,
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
                        .background(Color(0xB8000000), RoundedCornerShape(24.dp))
                        .border(0.9.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                        .padding(horizontal = 22.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = zapBannerText ?: "Tuning ${ch.name}...",
                        color = palette.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Isolated Fullscreen Live TV Controls Overlay (own polling scope, zero offscreen alpha layer, anchored roll-up triggers)
            LiveTvFullscreenControlsOverlay(
                visible = fullscreenOsdVisible,
                player = livePlayer,
                channel = ch,
                nowProg = nowProg,
                nextProg = nextProg,
                isPlaying = isPlaying,
                isFav = isFav,
                isMuted = isMuted,
                resizeMode = resizeMode,
                sleepRemainingMin = sleepRemainingMin,
                hasPreviousChannel = previousChannel != null,
                showFullscreenDrawer = showFullscreenDrawer,
                showAudioSubSheet = showAudioSubSheet,
                showAiMenu = showAiMenu,
                showAudioEnhanceMenu = showAudioEnhanceMenu,
                showQualitySheet = showQualitySheet,
                showLiveSettingsSheet = showLiveSettingsSheet,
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
                settingsButtonFocus = liveSettingsBtnFocus,
                onTouchOsd = { lastOsdTouchMs = System.currentTimeMillis() },
                onHideOsd = { fullscreenOsdVisible = false },
                onExitFullscreen = { onToggleFullscreen(false) },
                onCycleSleepTimer = { cycleSleepTimer() },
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
                onCycleAspect = {
                    resizeMode = when (resizeMode) {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                onToggleLiveSettings = {
                    val open = !showLiveSettingsSheet
                    closeAllLiveSubmenus()
                    lastLiveTriggerKey = "live_settings"
                    showLiveSettingsSheet = open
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
                Dialog(
                    onDismissRequest = { showFullscreenDrawer = false },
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
                            .tvScrimDismiss { showFullscreenDrawer = false }
                    ) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .nexusDialogSafePadding()
                                .fillMaxHeight()
                                .width(drawerSafeMetrics.drawerWidthNarrow)
                                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                                .border(0.8.dp, palette.glassHairline)
                                .tvModalSurface(onDismiss = { showFullscreenDrawer = false })
                                .padding(drawerSafeMetrics.gapMd),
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
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .focusRequester(channelDrawerRequester)
                                        .cinemaCircleFocusable(palette.accent) { showFullscreenDrawer = false },
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon("CLOSE", Color.White, Modifier.size(13.dp))
                                }
                            }
                            if (recentChannels.isNotEmpty()) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    itemsIndexed(recentChannels, key = { idx, rec -> "drawer_rec_${rec.id}_$idx" }) { _, rec ->
                                        val isCur = rec.id == activeChannel?.id
                                        Box(
                                            modifier = Modifier
                                                .tvGlassFocusable(palette = palette, isSelected = isCur, cornerRadius = 8.dp) {
                                                    tuneChannel(rec)
                                                    showFullscreenDrawer = false
                                                    zapBannerText = "CH ${rec.channelNumber.toString().padStart(3, '0')}  •  ${rec.name}"
                                                }
                                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = rec.name,
                                                color = if (isCur) palette.accent else Color.White,
                                                fontSize = 10.sp,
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
                                            showFullscreenDrawer = false
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(filteredChannels, key = { idx, item -> "drawer_ch_${item.id}_$idx" }) { _, item ->
                                    val isCurrent = item.id == activeChannel?.id
                                    val itemFav = item.streamUrl in favorites
                                    val (itemNow, _) = resolveNowNext(item)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvGlassFocusable(
                                                palette = palette,
                                                isSelected = isCurrent,
                                                cornerRadius = 10.dp,
                                                onLongClick = { toggleFavorite(item) }
                                            ) {
                                                tuneChannel(item)
                                                showFullscreenDrawer = false
                                                zapBannerText = "CH ${item.channelNumber.toString().padStart(3, '0')}  •  ${item.name}"
                                            }
                                            .padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = item.channelNumber.toString().padStart(3, '0'),
                                            color = palette.accent,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text(
                                                text = item.name,
                                                color = if (isCurrent) palette.accent else Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (itemNow != null) {
                                                Text(
                                                    text = itemNow.title,
                                                    color = palette.textMuted,
                                                    fontSize = 9.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (itemFav) {
                                            VectorIcon("STAR_FILLED", Color(0xFFF5D687), Modifier.size(12.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                }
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
                onClose = { showLiveSettingsSheet = false }
            )
        }
        return
    }

    // 2. MAIN LIVE TV WORKSPACE (Dispatches Cinema Stage / Ambient Curtain / Zen 2-Pane / Classic 3-Col)
    val sharedVideoSurface: @Composable (Modifier) -> Unit = { mod ->
        if (livePlayer != null) {
            LiveVideoSurface(
                player = livePlayer,
                resizeMode = resizeMode,
                aiEnhanceMode = settings.effectiveAiEnhanceMode,
                aiEnhanceStrength = settings.aiEnhanceStrength,
                splitCompare = false,
                onRefsReady = { af, glView ->
                    aspectFrameRef = af
                    aiSurfaceRef = glView
                },
                modifier = mod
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
        !showSourcesSheet &&
        !showLiveSettingsSheet &&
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
                        isBuffering = isBuffering,
                        isMuted = isMuted,
                        streamTechBadge = streamTechBadge,
                        sleepRemainingMin = sleepRemainingMin,
                        settings = settings,
                        palette = palette,
                        resolveNowNext = ::resolveNowNext,
                        onSelectSource = { activeSourceId = it },
                        onRefreshSource = { activeSource?.let { loadActiveSource(it, forceNetworkBanner = true) } },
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
                        onCycleSleepTimer = ::cycleSleepTimer,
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
                        isBuffering = isBuffering,
                        isMuted = isMuted,
                        streamTechBadge = streamTechBadge,
                        settings = settings,
                        palette = palette,
                        resolveNowNext = ::resolveNowNext,
                        onRefreshSource = { activeSource?.let { loadActiveSource(it, forceNetworkBanner = true) } },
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
                        isBuffering = isBuffering,
                        isMuted = isMuted,
                        streamTechBadge = streamTechBadge,
                        settings = settings,
                        palette = palette,
                        resolveNowNext = ::resolveNowNext,
                        onSelectSource = { activeSourceId = it },
                        onRefreshSource = { activeSource?.let { loadActiveSource(it, forceNetworkBanner = true) } },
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
                        .padding(top = 14.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xDD061015))
                        .border(0.85.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isLoadingPlaylist) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            color = palette.accent,
                            strokeWidth = 2.dp
                        )
                    }
                    Text(
                        text = statusMessage ?: "Syncing playlist...",
                        color = palette.textPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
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
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            // Header Strip: Playlist Switcher + Search + Add Source + Refresh
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "Live TV",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = activeSource?.let { "${it.name}  •  ${allChannels.size} channels" }
                            ?: "Connect M3U or Xtream playlist",
                        color = palette.textSecondary,
                        fontSize = 11.sp
                    )
                }

                Spacer(Modifier.width(4.dp))

                // Quick Playlist Chips (when multiple playlists are saved)
                if (sources.size > 1) {
                    LazyRow(
                        state = classicSourceRowState,
                        modifier = Modifier
                            .weight(1f)
                            .tvDpadScrollContainer(classicSourceRowState, isVertical = false),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(sources, key = { idx, src -> "classic_src_${src.id}_$idx" }) { _, src ->
                            val selected = src.id == activeSource?.id
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 9.dp) {
                                        activeSourceId = src.id
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = src.name,
                                    color = if (selected) palette.accent else palette.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                // Refresh Active Playlist
                if (activeSource != null) {
                    Box(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) {
                                loadActiveSource(activeSource, forceNetworkBanner = true)
                            }
                            .padding(9.dp)
                    ) {
                        VectorIcon("REFRESH", palette.accent, Modifier.size(15.dp))
                    }
                }

                // Live TV Custom Settings Button (Crisp Vector Gear drawn in Canvas)
                Box(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = showLiveSettingsSheet, cornerRadius = 10.dp) {
                            showLiveSettingsSheet = true
                        }
                        .padding(9.dp)
                ) {
                    VectorIcon("GEAR", palette.accent, Modifier.size(16.dp))
                }

                // Add / Manage IPTV Sources Button
                Row(
                    modifier = Modifier
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
                            showSourcesSheet = true
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VectorIcon("PLUS", palette.accent, Modifier.size(14.dp))
                    Text("Playlists", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Prominent Top Search Bar (filters by channel name OR category) + 'All Channels' & 'Favorites Only' Tabs
            if (sources.isNotEmpty()) {
                val favCount = remember(allChannels, favorites) {
                    allChannels.count { it.streamUrl in favorites }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Prominent Channel & Category Search Bar
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x45000000))
                            .border(0.85.dp, palette.glassHairline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VectorIcon("SEARCH", palette.accent, Modifier.size(15.dp))
                        TvGlassTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "Search channels by name or category...",
                            palette = palette,
                            fontSize = 13.sp,
                            cornerRadius = 8.dp,
                            horizontalPadding = 6.dp,
                            verticalPadding = 3.dp,
                            backgroundColor = Color.Transparent,
                            imeAction = ImeAction.Search,
                            modifier = Modifier.weight(1f)
                        )
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .tvGlassFocusable(palette = palette, cornerRadius = 7.dp, borderlessWhenIdle = true) {
                                        searchQuery = ""
                                    }
                                    .padding(4.dp)
                            ) {
                                VectorIcon("CLOSE", palette.textSecondary, Modifier.size(12.dp))
                            }
                        }
                    }

                    // 'All Channels' Tab
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = !favoritesOnlyTab,
                                cornerRadius = 11.dp
                            ) {
                                favoritesOnlyTab = false
                                if (selectedCategory == "Favorites") selectedCategory = "All"
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("LIVE_TV", if (!favoritesOnlyTab) palette.accent else palette.textSecondary, Modifier.size(14.dp))
                        Text(
                            text = "All (${allChannels.size})",
                            color = if (!favoritesOnlyTab) palette.accent else palette.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Dedicated 'Favorites Only' Filter Tab (Persisted Favorites)
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(
                                palette = palette,
                                isSelected = favoritesOnlyTab,
                                cornerRadius = 11.dp
                            ) {
                                favoritesOnlyTab = !favoritesOnlyTab
                                if (favoritesOnlyTab) selectedCategory = "All"
                            }
                            .padding(horizontal = 13.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon(
                            type = if (favoritesOnlyTab || favCount > 0) "STAR_FILLED" else "STAR",
                            tint = if (favoritesOnlyTab) Color(0xFFF5D687) else palette.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Favorites Only ($favCount)",
                            color = if (favoritesOnlyTab) Color(0xFFF5D687) else palette.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Recently Watched Channels Quick-Switch Strip (1-tap jump between recent Cricket / News / Movies)
                if (recentChannels.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            VectorIcon("HISTORY", palette.accent, Modifier.size(13.dp))
                            Text(
                                text = "Recent",
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LazyRow(
                            state = classicRecentRowState,
                            modifier = Modifier
                                .weight(1f)
                                .tvDpadScrollContainer(classicRecentRowState, isVertical = false),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            itemsIndexed(recentChannels, key = { idx, rec -> "recent_${rec.id}_$idx" }) { _, rec ->
                                val isCur = activeChannel?.id == rec.id
                                Row(
                                    modifier = Modifier
                                        .tvGlassFocusable(
                                            palette = palette,
                                            isSelected = isCur,
                                            cornerRadius = 9.dp,
                                            borderlessWhenIdle = !isCur
                                        ) {
                                            if (isCur) {
                                                onToggleFullscreen(true)
                                            } else {
                                                tuneChannel(
                                                    target = rec,
                                                    enterFullscreen = settings.liveTvDirectFullscreenOnSelect
                                                )
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = rec.channelNumber.toString().padStart(3, '0'),
                                        color = palette.accent,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = rec.name,
                                        color = if (isCur) palette.accent else palette.textPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Status / Loading Indicator Strip
            if (isLoadingPlaylist || statusMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accent.copy(alpha = 0.12f))
                        .border(0.75.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = statusMessage ?: "Loading channels...",
                        color = palette.textPrimary,
                        fontSize = 12.sp
                    )
                    if (isLoadingPlaylist) {
                        LinearProgressIndicator(
                            color = palette.accent,
                            trackColor = Color(0x28FFFFFF),
                            modifier = Modifier.width(120.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }

            // Empty State when no IPTV playlists are configured yet (zero hardcoded channels!)
            if (sources.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.glossyCardBrush(false, false))
                        .border(0.8.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(18.dp))
                        .padding(26.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("LIVE_TV", palette.accent, Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Bring Your Own Live TV",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Connect any M3U / M3U8 URL, import a local .m3u playlist from storage, or sign in with Xtream Codes + XMLTV EPG. Zero pre-loaded clutter.",
                        color = palette.textSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 12.dp) {
                                showSourcesSheet = true
                            }
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VectorIcon("PLUS", palette.accent, Modifier.size(16.dp))
                        Text("Add IPTV Playlist", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                // 3-COLUMN TV/TOUCH HUB: Categories | Channel List | Live Mini-Preview
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Column 1: Categories Rail
                    Column(
                        modifier = Modifier
                            .width(152.dp)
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
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x28000000))
                            .border(0.75.dp, palette.glassHairline, RoundedCornerShape(14.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "CATEGORIES",
                            color = palette.textMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        LazyColumn(
                            state = classicCatListState,
                            modifier = Modifier.tvDpadScrollContainer(classicCatListState, isVertical = true),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            itemsIndexed(categories, key = { idx, cat -> "classic_cat_${cat}_$idx" }) { _, cat ->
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
                                            cornerRadius = 9.dp,
                                            borderlessWhenIdle = !isSelected
                                        ) { selectedCategory = cat }
                                        .padding(horizontal = 9.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = cat,
                                        color = if (isSelected) palette.accent else palette.textPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = count.toString(),
                                        color = palette.textMuted,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }

                    // Column 2: Filtered Channel List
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
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (filteredChannels.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.glossyCardBrush(false, false))
                                    .padding(18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (selectedCategory == "Favorites") {
                                        "Tap the star on any channel to pin it to Favorites."
                                    } else {
                                        "No channels match your filter."
                                    },
                                    color = palette.textSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        } else {
                            LazyColumn(
                                state = classicChListState,
                                modifier = Modifier.tvDpadScrollContainer(classicChListState, isVertical = true),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                itemsIndexed(filteredChannels, key = { idx, channel -> "classic_ch_${channel.id}_$idx" }) { _, channel ->
                                    val isCurrent = activeChannel?.id == channel.id
                                    val isFav = channel.streamUrl in favorites
                                    val (nowProg, _) = resolveNowNext(channel)

                                    // Render the channel card and favorite star as focus siblings so TV D-Pad never gets trapped in nested focusables.
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    isSelected = isCurrent,
                                                    cornerRadius = 11.dp,
                                                    onLongClick = { toggleFavorite(channel) }
                                                ) {
                                                    if (isCurrent) {
                                                        onToggleFullscreen(true)
                                                    } else {
                                                        tuneChannel(
                                                            target = channel,
                                                            enterFullscreen = settings.liveTvDirectFullscreenOnSelect
                                                        )
                                                    }
                                                }
                                                .padding(horizontal = 11.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            if (settings.liveTvShowChannelNumbers) {
                                                Text(
                                                    text = channel.channelNumber.toString().padStart(3, '0'),
                                                    color = if (isCurrent) palette.accent else palette.textMuted,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            val isDead = channel.streamUrl in deadChannelUrls
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = channel.name,
                                                        color = if (isCurrent) palette.accent else palette.textPrimary,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (isDead) {
                                                        Text(
                                                            text = "OFFLINE",
                                                            color = Color(0xFFFF8A80),
                                                            fontSize = 8.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier
                                                                .background(Color(0x28FF5252), RoundedCornerShape(4.dp))
                                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = nowProg?.title ?: channel.groupTitle,
                                                    color = palette.textMuted,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                                    toggleFavorite(channel)
                                                }
                                                .padding(8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            VectorIcon(
                                                type = if (isFav) "STAR_FILLED" else "STAR",
                                                tint = if (isFav) Color(0xFFF5D687) else palette.textMuted,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Column 3: Live Mini-Preview Cinema Card + EPG Guide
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
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.glossyCardBrush(false, false))
                            .border(0.8.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(16.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val ch = activeChannel
                        val (nowProg, nextProg) = resolveNowNext(ch)

                        // Live Mini-Preview Viewport (100% TV D-Pad Focusable + Touch Tap to Fullscreen)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black)
                                .tvGlassFocusable(
                                    palette = palette,
                                    cornerRadius = 12.dp,
                                    borderlessWhenIdle = true,
                                    scaleOnFocus = 1.02f
                                ) {
                                    if (ch != null) onToggleFullscreen(true)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (ch != null && livePlayer != null && settings.liveTvMiniPreviewEnabled) {
                                LiveVideoSurface(
                                    player = livePlayer,
                                    resizeMode = resizeMode,
                                    aiEnhanceMode = settings.effectiveAiEnhanceMode,
                                    aiEnhanceStrength = settings.aiEnhanceStrength,
                                    splitCompare = false,
                                    onRefsReady = { af, glView ->
                                        aspectFrameRef = af
                                        aiSurfaceRef = glView
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (isBuffering) {
                                    Text(
                                        text = "Buffering live stream...",
                                        color = palette.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .background(Color(0xA6000000), RoundedCornerShape(14.dp))
                                            .padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xCCDC2626))
                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(Color.White))
                                    Text("LIVE", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            } else if (ch != null && !settings.liveTvMiniPreviewEnabled) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    VectorIcon("LIVE_TV", palette.accent, Modifier.size(28.dp))
                                    Text("Mini-Preview Paused (Data Saver)", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Tap Fullscreen to stream ${ch.name}", color = palette.textMuted, fontSize = 11.sp)
                                }
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    VectorIcon("LIVE_TV", palette.textMuted, Modifier.size(28.dp))
                                    Text("Select a channel to preview", color = palette.textMuted, fontSize = 12.sp)
                                }
                            }
                        }

                        // Channel Info + EPG Now/Next + Fullscreen Action Bar
                        if (ch != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ch.name,
                                            color = palette.textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${ch.groupTitle}  •  CH ${ch.channelNumber.toString().padStart(3, '0')}",
                                            color = palette.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                                    showLiveSettingsSheet = true
                                                }
                                                .padding(8.dp)
                                        ) {
                                            VectorIcon("GEAR", palette.accent, Modifier.size(15.dp))
                                        }
                                        Box(
                                            modifier = Modifier
                                                .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) { isMuted = !isMuted }
                                                .padding(8.dp)
                                        ) {
                                            VectorIcon(if (isMuted) "MUTE" else "VOLUME", palette.accent, Modifier.size(15.dp))
                                        }
                                        Row(
                                            modifier = Modifier
                                                .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 9.dp) {
                                                    onToggleFullscreen(true)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            VectorIcon("FULLSCREEN", palette.accent, Modifier.size(14.dp))
                                            Text("Fullscreen", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                if (nowProg != null) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0x30000000))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("NOW: ${nowProg.title}", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            Text("${formatClock(nowProg.startMs)} - ${formatClock(nowProg.endMs)}", color = palette.textMuted, fontSize = 10.sp)
                                        }
                                        LinearProgressIndicator(
                                            progress = { nowProg.progressFraction() },
                                            color = palette.accent,
                                            trackColor = Color(0x28FFFFFF),
                                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                                        )
                                        if (nextProg != null) {
                                            Text("NEXT: ${nextProg.title}", color = palette.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

        // LIVE TV CUSTOM SETTINGS MODAL SHEET (Buffer, Decoder, Aspect, Auto-Reconnect, Mini-Preview, User-Agent, OSD)
        if (showLiveSettingsSheet) {
            LiveTvSettingsDrawer(
                settings = settings,
                palette = palette,
                onUpdateSettings = { updated -> onUpdateSettings(updated) },
                onClose = { showLiveSettingsSheet = false }
            )
        }
    }
}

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
                        if (grp.isTrackSupported(tIdx)) {
                            val fmt = grp.getTrackFormat(tIdx)
                            val lang = fmt.label ?: fmt.language?.uppercase(Locale.US) ?: "Audio Track ${size + 1}"
                            val ch = if (fmt.channelCount > 0) " (${fmt.channelCount}ch)" else ""
                            add(Triple("$lang$ch", gIdx to tIdx, grp.isTrackSelected(tIdx)))
                        }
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

    // Shared inner content rendered either inside AnchoredRollUpPopover or a standalone modal Dialog.
    val sheetContent: @Composable (Modifier) -> Unit = { contentModifier ->
        Column(
            modifier = contentModifier,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Audio & Subtitles", color = palette.accent, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .focusRequester(sheetFocus)
                        .cinemaCircleFocusable(palette.accent) { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(13.dp))
                }
            }

            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("AUDIO LANGUAGE", color = palette.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                if (audioTracks.isEmpty()) {
                    Text("Single default audio track", color = palette.textSecondary, fontSize = 11.5.sp)
                } else {
                    audioTracks.forEach { (label, idxPair, selected) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = selected, cornerRadius = 10.dp) {
                                    val grp = player.currentTracks.groups.getOrNull(idxPair.first) ?: return@tvGlassFocusable
                                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                        .setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, idxPair.second))
                                        .build()
                                    onTrackPicked("Audio: $label")
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, color = if (selected) palette.accent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            if (selected) VectorIcon("CHECK", palette.accent, Modifier.size(14.dp))
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text("CLOSED CAPTIONS / SUBTITLES", color = palette.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                val subsDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvGlassFocusable(palette = palette, isSelected = subsDisabled, cornerRadius = 10.dp) {
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .build()
                            onTrackPicked("Subtitles: Off")
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Off", color = if (subsDisabled) palette.accent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    if (subsDisabled) VectorIcon("CHECK", palette.accent, Modifier.size(14.dp))
                }
                textTracks.forEach { (label, idxPair, selected) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(palette = palette, isSelected = selected && !subsDisabled, cornerRadius = 10.dp) {
                                val grp = player.currentTracks.groups.getOrNull(idxPair.first) ?: return@tvGlassFocusable
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, idxPair.second))
                                    .build()
                                onTrackPicked("Subtitles: $label")
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = if (selected && !subsDisabled) palette.accent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (selected && !subsDisabled) VectorIcon("CHECK", palette.accent, Modifier.size(14.dp))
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
            width = m.drawerWidthMedium.coerceAtLeast(310.dp),
            palette = palette,
            defaultHorizontalBias = 0.62f,
            onDismiss = onClose,
            modifier = Modifier.zIndex(26f)
        ) {
            TvModalFocusAnchor(focusRequester = sheetFocus, enabled = visible, keys = arrayOf("liveAudioSub"))
            sheetContent(Modifier.fillMaxWidth().padding(14.dp))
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
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                            .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                            .tvModalSurface(onDismiss = onClose)
                            .padding(m.padH)
                    )
                }
            }
        }
    }
}

// Redesigned Cinema-Grade Live TV Setup Hub (Phone QR pairing, Remote M3U/Xtream forms, Local file picker, and Playlist manager)
private enum class LiveTvSetupHubTab(val label: String, val icon: String) {
    PHONE_QR("Phone QR", "QR_CODE"),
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
        val modalMetrics = LocalNexusMetrics.current
        val modalTokens = LocalNexusTokens.current
        Column(
            modifier = Modifier
                .nexusDialogSafePadding()
                .width(modalMetrics.dialogWidthWide)
                .heightIn(max = modalMetrics.dialogMaxHeight)
                .clip(RoundedCornerShape(modalTokens.radiusXl))
                .background(palette.cardSurfaceBase.copy(alpha = 0.96f))
                .border(1.2.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(modalTokens.radiusXl))
                .tvModalSurface(onDismiss = onClose)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Modal Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("LIVE_TV", palette.accent, Modifier.size(18.dp))
                    }
                    Column {
                        Text(
                            text = "Live TV Setup Hub",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Add playlists via phone QR scan, remote URL, or local file",
                            color = palette.textMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .focusRequester(closeFocus)
                        .focusProperties { down = tabRequesters.getValue(activeTab) }
                        .cinemaCircleFocusable(palette.accent) { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(14.dp))
                }
            }

            // Top Navigation Tabs (never wrap in focusGroup/focusRestorer so D-Pad Down moves freely into tab forms)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x35000000))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                                cornerRadius = 9.dp
                            ) {
                                activeTab = tab
                                errorNote = null
                            }
                            .padding(vertical = 9.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            VectorIcon(
                                type = tab.icon,
                                tint = if (isSelected) palette.accent else palette.textSecondary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "${tab.label}$tabBadge",
                                color = if (isSelected) palette.accent else palette.textPrimary,
                                fontSize = 11.5.sp,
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
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(22.dp),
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
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0x30FFFFFF)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp)
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(modalMetrics.qrBoxSize)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0x28FFFFFF))
                                        .border(1.dp, palette.danger.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Connect TV to Wi-Fi or Ethernet for Phone QR Setup",
                                        color = palette.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.accent.copy(alpha = 0.2f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "⚡ INSTANT PHONE SETUP",
                                        color = palette.accent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "1. Open camera on your phone or tablet\n2. Scan this QR code (must be on same Wi-Fi)\n3. Paste your M3U link or Xtream login and hit Send",
                                    color = palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp
                                )
                                Text(
                                    text = when {
                                        activeUrl != null -> activeUrl
                                        lanStarting -> "Starting LAN companion..."
                                        else -> "No active Wi-Fi / LAN IP found"
                                    },
                                    color = if (activeUrl != null) palette.accent else palette.textMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.accent.copy(alpha = 0.10f))
                                        .border(0.75.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                                Row(
                                    modifier = Modifier
                                        .focusRequester(qrRefreshFocus)
                                        .focusProperties { up = tabRequesters.getValue(LiveTvSetupHubTab.PHONE_QR) }
                                        .tvGlassFocusable(palette = palette, cornerRadius = 9.dp) {
                                            lanRestartNonce++
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    VectorIcon("REFRESH", palette.accent, Modifier.size(13.dp))
                                    Text("Refresh QR", color = palette.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                                if (successNote != null) {
                                    Text(
                                        text = "✓ $successNote",
                                        color = palette.accent,
                                        fontSize = 12.sp,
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
                            verticalArrangement = Arrangement.spacedBy(9.dp)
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
                                Text(note, color = palette.danger, fontSize = 11.sp)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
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
                                    .padding(vertical = 11.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(15.dp))
                                Spacer(Modifier.width(7.dp))
                                Text("Save & Load Channels", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    LiveTvSetupHubTab.XTREAM -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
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
                                Text(note, color = palette.danger, fontSize = 11.sp)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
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
                                    .padding(vertical = 11.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(15.dp))
                                Spacer(Modifier.width(7.dp))
                                Text("Connect & Load Channels", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    LiveTvSetupHubTab.LOCAL_FILE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(11.dp)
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
                                        cornerRadius = 10.dp
                                    ) {
                                        filePicker.launch(arrayOf("*/*"))
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                VectorIcon("FOLDER", palette.accent, Modifier.size(18.dp))
                                Text(
                                    text = if (pickedLocalPath.isNotBlank()) "Selected: ${pickedLocalPath.substringAfterLast('/')}" else "Choose .m3u / .m3u8 file from TV storage...",
                                    color = palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            GlassInputField("Optional XMLTV EPG URL", epgUrl, { epgUrl = it }, palette)

                            errorNote?.let { note ->
                                Text(note, color = palette.danger, fontSize = 11.sp)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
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
                                    .padding(vertical = 11.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(15.dp))
                                Spacer(Modifier.width(7.dp))
                                Text("Import & Load Channels", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    LiveTvSetupHubTab.SAVED -> {
                        if (sources.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("No playlists added yet", color = palette.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Scan the Phone QR code or enter an M3U URL to load your channels.", color = palette.textMuted, fontSize = 11.5.sp)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 280.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(sources, key = { idx, src -> "saved_src_${src.id}_$idx" }) { idx, src ->
                                    val isCurrentSource = src.id == activeSourceId
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                                                    cornerRadius = 10.dp
                                                ) {
                                                    onSelectSource(src.id)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = src.name,
                                                    color = if (isCurrentSource) palette.accent else Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${src.type.label}  •  ${src.lastChannelCount} channels",
                                                    color = palette.textMuted,
                                                    fontSize = 10.5.sp
                                                )
                                            }
                                            if (isCurrentSource) {
                                                Text(
                                                    text = "ACTIVE",
                                                    color = palette.accent,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                                    onDeleteSource(src.id)
                                                }
                                                .padding(9.dp)
                                        ) {
                                            VectorIcon("TRASH", palette.danger, Modifier.size(15.dp))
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
    TvGlassTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        palette = palette,
        fontSize = 12.sp,
        cornerRadius = 10.dp,
        horizontalPadding = 12.dp,
        verticalPadding = 10.dp,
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
    onClose: () -> Unit
) {
    val settingsDrawerRequester = remember { FocusRequester() }
    var expandedSection by remember { mutableStateOf<String?>(null) }

    // Shared settings content body rendered either inside AnchoredRollUpPopover or a standalone modal Dialog.
    val settingsBody: @Composable (Modifier) -> Unit = { bodyModifier ->
        Column(
            modifier = bodyModifier,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Drawer Header with crisp Vector Gear icon & protected Close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("GEAR", palette.accent, Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live TV Settings",
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Tap any section to expand options",
                            color = palette.textMuted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .focusRequester(settingsDrawerRequester)
                        .cinemaCircleFocusable(palette.accent) { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("CLOSE", Color.White, Modifier.size(14.dp))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                                .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 11.dp) {
                                    onUpdateSettings(settings.copy(liveTvUiModeId = uiMode.id))
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = uiMode.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = uiMode.subtitle,
                                    color = palette.textMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (active) {
                                Text(
                                    text = "ACTIVE",
                                    color = palette.accent,
                                    fontSize = 9.5.sp,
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
                                .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 11.dp) {
                                    onUpdateSettings(settings.copy(liveTvBufferProfileId = prof.id))
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = prof.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = prof.subtitle,
                                    color = palette.textMuted,
                                    fontSize = 10.sp
                                )
                            }
                            if (active) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(15.dp))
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
                    Text("VIDEO DECODER", color = palette.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DecoderPriority.entries.forEach { dec ->
                            val active = settings.liveTvDecoderPriority == dec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 9.dp) {
                                        onUpdateSettings(settings.copy(liveTvDecoderPriorityId = dec.id))
                                    }
                                    .padding(vertical = 8.dp, horizontal = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dec.label.replace(" Fallback", "").replace(" Balanced", ""),
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 10.5.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Text("DEFAULT ASPECT RATIO", color = palette.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LiveTvAspectPreset.entries.forEach { asp ->
                            val active = settings.liveTvAspectPreset == asp
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 9.dp) {
                                        onUpdateSettings(settings.copy(liveTvAspectPresetId = asp.id))
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = asp.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 10.5.sp,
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
                    Text("STREAM QUALITY CAP", color = palette.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        StreamQualityCap.entries.forEach { cap ->
                            val active = settings.streamQualityCap == cap
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 8.dp) {
                                        onUpdateSettings(settings.copy(streamQualityCapId = cap.id))
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = cap.shortLabel,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Text("AI+ GPU SUPER-RESOLUTION", color = palette.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    AiEnhanceMode.entries.chunked(3).forEach { rowModes ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowModes.forEach { mode ->
                                val active = settings.effectiveAiEnhanceMode == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 9.dp) {
                                            onUpdateSettings(
                                                settings.copy(
                                                    aiEnhanceEnabled = mode != AiEnhanceMode.OFF,
                                                    aiEnhanceModeId = mode.id
                                                )
                                            )
                                        }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = mode.shortLabel.replace("AI+ ", ""),
                                        color = if (active) palette.accent else palette.textPrimary,
                                        fontSize = 10.sp,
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
                    Text("IPTV STREAM USER-AGENT", color = palette.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LiveTvUserAgentPreset.entries.forEach { ua ->
                            val active = settings.liveTvUserAgent == ua
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 9.dp) {
                                        onUpdateSettings(settings.copy(liveTvUserAgentId = ua.id))
                                    }
                                    .padding(vertical = 8.dp, horizontal = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ua.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text("FULLSCREEN OVERLAY AUTO-HIDE", color = palette.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3, 5, 8, 12).forEach { sec ->
                            val active = settings.liveTvOsdTimeoutSec == sec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 9.dp) {
                                        onUpdateSettings(settings.copy(liveTvOsdTimeoutSec = sec))
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${sec}s",
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 10.5.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // 6. Startup & Timeshift Buffer
                NexusCollapsibleSection(
                    title = "Startup & Timeshift Buffer",
                    summary = "${settings.liveTvStartupMode.label.substringBefore(" ")} • ${if (settings.liveTvTimeshiftMinutes == 0) "Off" else "${settings.liveTvTimeshiftMinutes}m"}",
                    expanded = expandedSection == "startup",
                    palette = palette,
                    onToggle = { expandedSection = if (expandedSection == "startup") null else "startup" }
                ) {
                    Text("STARTUP BEHAVIOR ON OPEN", color = palette.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    LiveTvStartupMode.entries.forEach { mode ->
                        val active = settings.liveTvStartupMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 11.dp) {
                                    onUpdateSettings(
                                        settings.copy(
                                            liveTvStartupModeId = mode.id,
                                            liveTvAutoPlayLast = mode != LiveTvStartupMode.MANUAL
                                        )
                                    )
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(text = mode.subtitle, color = palette.textMuted, fontSize = 10.sp)
                            }
                            if (active) {
                                VectorIcon("CHECK", palette.accent, Modifier.size(15.dp))
                            }
                        }
                    }
                    Text("LIVE TIMESHIFT BUFFER", color = palette.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 3, 5, 10, 15).forEach { mins ->
                            val active = settings.liveTvTimeshiftMinutes == mins
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvGlassFocusable(palette = palette, isSelected = active, cornerRadius = 9.dp) {
                                        onUpdateSettings(settings.copy(liveTvTimeshiftMinutes = mins))
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (mins == 0) "Off" else "${mins}m",
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 10.5.sp,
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
                    settings.liveTvShowChannelNumbers
                ).count { it }
                NexusCollapsibleSection(
                    title = "Playback & HUD Toggles",
                    summary = "$activeTogglesCount/5 ON",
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
                        title = "Show Channel Numbers (001, 002...)",
                        subtitle = "Display channel index numbers in lists & fullscreen",
                        checked = settings.liveTvShowChannelNumbers,
                        palette = palette
                    ) { onUpdateSettings(settings.copy(liveTvShowChannelNumbers = !settings.liveTvShowChannelNumbers)) }
                }
            }
        }
    }

    if (anchorRegistry != null && anchorKey != null) {
        val drawerMetrics = LocalNexusMetrics.current
        AnchoredRollUpPopover(
            visible = visible,
            registry = anchorRegistry,
            anchorKey = anchorKey,
            width = drawerMetrics.drawerWidthMedium.coerceAtLeast(350.dp),
            palette = palette,
            defaultHorizontalBias = 0.88f,
            onDismiss = onClose,
            modifier = Modifier.zIndex(27f)
        ) {
            TvModalFocusAnchor(focusRequester = settingsDrawerRequester, enabled = visible, keys = arrayOf("liveTvSettingsPopover"))
            settingsBody(Modifier.fillMaxWidth().padding(14.dp))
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
                            .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(drawerMetrics.radiusXl))
                            .tvModalSurface(onDismiss = onClose)
                            .padding(drawerMetrics.padH)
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, isSelected = checked, cornerRadius = 11.dp) { onToggle() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(text = subtitle, color = palette.textMuted, fontSize = 10.sp)
        }
        Text(
            text = if (checked) "ON" else "OFF",
            color = if (checked) Color.Black else palette.textMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(if (checked) palette.accent else Color(0x33FFFFFF))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
