package tv.shree.nexus.ui.screens

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.shree.nexus.engine.ActiveDownloadProgress
import tv.shree.nexus.engine.SmartTubeBridge
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.DownloadValidity
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.ui.components.LocalAmbientGlow
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusDisplayFont
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.resolveJewelSwatch
import tv.shree.nexus.ui.components.SavedStreamThumbnailBox
import tv.shree.nexus.ui.components.SharedShreeVpnDialog
import tv.shree.nexus.ui.components.ShreeVpnTriggerPill
import tv.shree.nexus.ui.components.StreamDownloadValiditySheet
import tv.shree.nexus.ui.components.TvActionMenuItem
import tv.shree.nexus.ui.components.TvConfirmDeleteDialog
import tv.shree.nexus.ui.components.TvDpadDirection
import tv.shree.nexus.ui.components.TvDpadLayer
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvItemActionMenuDialog
import tv.shree.nexus.ui.components.TvItemInfoDialog
import tv.shree.nexus.ui.components.TvRenameItemDialog
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.rememberTvDpadLayer
import tv.shree.nexus.ui.components.tvDpadPaneLayer
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.io.File

// Centralized mutable state holder for Video Hub modal dialogs to keep VideoPlayerScreen lean
@Stable
internal class VideoHubDialogState {
    var showVpnSheet by mutableStateOf(false)
    var downloadDialogStream by mutableStateOf<SavedStream?>(null)
    var listDownloadValidity by mutableStateOf(DownloadValidity.ONE_WEEK)
    var menuLocalVideo by mutableStateOf<LocalVideoEntry?>(null)
    var renameLocalVideo by mutableStateOf<LocalVideoEntry?>(null)
    var infoLocalVideo by mutableStateOf<LocalVideoEntry?>(null)
    var deleteLocalVideo by mutableStateOf<LocalVideoEntry?>(null)
    var menuSavedStream by mutableStateOf<SavedStream?>(null)
    var infoSavedStream by mutableStateOf<SavedStream?>(null)
    var deleteSavedStream by mutableStateOf<SavedStream?>(null)
    var menuHistoryItem by mutableStateOf<WatchHistoryItem?>(null)
    var infoHistoryItem by mutableStateOf<WatchHistoryItem?>(null)

    val hasAnyHubDialog: Boolean
        get() = showVpnSheet || downloadDialogStream != null ||
            menuLocalVideo != null || renameLocalVideo != null || infoLocalVideo != null || deleteLocalVideo != null ||
            menuSavedStream != null || infoSavedStream != null || deleteSavedStream != null ||
            menuHistoryItem != null || infoHistoryItem != null

    // Dismisses the topmost modal in priority order when TV Remote Back is pressed
    fun dismissTopDialog() {
        when {
            showVpnSheet -> showVpnSheet = false
            deleteLocalVideo != null -> deleteLocalVideo = null
            renameLocalVideo != null -> renameLocalVideo = null
            infoLocalVideo != null -> infoLocalVideo = null
            menuLocalVideo != null -> menuLocalVideo = null
            deleteSavedStream != null -> deleteSavedStream = null
            infoSavedStream != null -> infoSavedStream = null
            menuSavedStream != null -> menuSavedStream = null
            infoHistoryItem != null -> infoHistoryItem = null
            menuHistoryItem != null -> menuHistoryItem = null
            downloadDialogStream != null -> downloadDialogStream = null
        }
    }
}

// Classic 2-pane Video Library Hub (Floating Left Sub-Menu Rail <-> Dynamic Grid Content Pane)
@Composable
internal fun ClassicVideoLibraryHub(
    activeSubSection: VideoSubSection,
    selectedFolder: String?,
    customStreamUrl: String,
    folderVideos: Map<String, List<LocalVideoEntry>>,
    savedStreams: List<SavedStream>,
    watchHistory: List<WatchHistoryItem>,
    isScanning: Boolean,
    hasStoragePermission: Boolean,
    isScreenActive: Boolean,
    hasAnyHubDialog: Boolean,
    showVpnSheet: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    activeDownloads: Map<String, ActiveDownloadProgress>,
    onSelectSubSection: (VideoSubSection) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onCustomUrlChange: (String) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onClearWatchHistory: () -> Unit,
    onDeleteSavedStream: (String) -> Unit,
    onDeleteWatchHistoryItem: (String) -> Unit,
    onRequestRecapture: (PendingRecaptureRequest) -> Unit,
    onOpenVpn: () -> Unit,
    onOpenDownloadDialog: (SavedStream) -> Unit,
    onOpenLocalVideoMenu: (LocalVideoEntry) -> Unit,
    onOpenSavedStreamMenu: (SavedStream) -> Unit,
    onOpenHistoryMenu: (WatchHistoryItem) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val classicRailLayer = rememberTvDpadLayer("video_classic_rail")
    val classicContentLayer = rememberTvDpadLayer("video_classic_content")
    val railWidth = metrics.scaledDp(60f, 52f, 68f)
    val contentStartPad = railWidth + metrics.gapMd

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .tvDpadPaneLayer(
                    layer = classicContentLayer,
                    isActive = isScreenActive && !hasAnyHubDialog,
                    exitLeftToSidebar = false,
                    onEdgeOverflow = { dir ->
                        if (dir == TvDpadDirection.LEFT) {
                            classicRailLayer.restoreLastOrFirstFocus()
                            true
                        } else {
                            false
                        }
                    }
                )
                .padding(
                    start = contentStartPad,
                    end = metrics.padH,
                    top = metrics.padH,
                    bottom = metrics.gapLg
                ),
            verticalArrangement = Arrangement.spacedBy(metrics.gapLg)
        ) {
            ClassicHubHeaderRow(
                activeSubSection = activeSubSection,
                selectedFolder = selectedFolder,
                folderVideos = folderVideos,
                savedStreamsCount = savedStreams.size,
                watchHistoryNotEmpty = watchHistory.isNotEmpty(),
                showVpnSheet = showVpnSheet,
                settings = settings,
                palette = palette,
                onOpenVpn = onOpenVpn,
                onClearSelectedFolder = { onSelectFolder(null) },
                onClearWatchHistory = onClearWatchHistory
            )

            when (activeSubSection) {
                VideoSubSection.LOCAL_VIDEOS -> ClassicLocalVideosContent(
                    selectedFolder = selectedFolder,
                    folderVideos = folderVideos,
                    watchHistory = watchHistory,
                    isScanning = isScanning,
                    hasStoragePermission = hasStoragePermission,
                    palette = palette,
                    onSelectFolder = onSelectFolder,
                    onRequestStoragePermission = onRequestStoragePermission,
                    onOpenLocalVideoMenu = onOpenLocalVideoMenu,
                    onPlaySession = onPlaySession
                )

                VideoSubSection.SAVED_STREAMS -> ClassicSavedStreamsContent(
                    savedStreams = savedStreams,
                    watchHistory = watchHistory,
                    palette = palette,
                    downloadManager = downloadManager,
                    activeDownloads = activeDownloads,
                    onPlaySession = onPlaySession,
                    onOpenSavedStreamMenu = onOpenSavedStreamMenu,
                    onRequestRecapture = onRequestRecapture,
                    onOpenDownloadDialog = onOpenDownloadDialog,
                    onDeleteSavedStream = onDeleteSavedStream
                )

                VideoSubSection.RECENT -> ClassicWatchHistoryContent(
                    watchHistory = watchHistory,
                    palette = palette,
                    onPlaySession = onPlaySession,
                    onOpenHistoryMenu = onOpenHistoryMenu,
                    onRequestRecapture = onRequestRecapture,
                    onDeleteWatchHistoryItem = onDeleteWatchHistoryItem
                )

                VideoSubSection.CAST_URL -> ClassicCastUrlContent(
                    customStreamUrl = customStreamUrl,
                    palette = palette,
                    onCustomUrlChange = onCustomUrlChange,
                    onPlaySession = onPlaySession
                )
            }
        }

        ClassicHubSubMenuRail(
            railWidth = railWidth,
            activeSubSection = activeSubSection,
            folderVideosCount = folderVideos.values.sumOf { it.size },
            savedStreamsCount = savedStreams.size,
            watchHistoryCount = watchHistory.size,
            isScreenActive = isScreenActive,
            hasAnyHubDialog = hasAnyHubDialog,
            classicRailLayer = classicRailLayer,
            classicContentLayer = classicContentLayer,
            palette = palette,
            onSelectSubSection = { section ->
                onSelectSubSection(section)
                if (section == VideoSubSection.LOCAL_VIDEOS) onSelectFolder(null)
            }
        )
    }
}

// Header bar inside Classic Video Hub showing section title, ShreeVPN trigger, and context actions
@Composable
private fun ClassicHubHeaderRow(
    activeSubSection: VideoSubSection,
    selectedFolder: String?,
    folderVideos: Map<String, List<LocalVideoEntry>>,
    savedStreamsCount: Int,
    watchHistoryNotEmpty: Boolean,
    showVpnSheet: Boolean,
    settings: NexusSettingsState,
    palette: NexusPalette,
    onOpenVpn: () -> Unit,
    onClearSelectedFolder: () -> Unit,
    onClearWatchHistory: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(2f))) {
            Text(
                text = if (activeSubSection == VideoSubSection.LOCAL_VIDEOS && selectedFolder != null) {
                    selectedFolder
                } else {
                    activeSubSection.label
                },
                color = palette.textPrimary,
                fontFamily = NexusDisplayFont,
                fontSize = metrics.heroTitleSp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = when (activeSubSection) {
                    VideoSubSection.LOCAL_VIDEOS -> "${folderVideos.size} folders  •  ${folderVideos.values.sumOf { it.size }} videos"
                    VideoSubSection.SAVED_STREAMS -> "$savedStreamsCount captured browser streams"
                    VideoSubSection.RECENT -> "Pick up right where you paused"
                    VideoSubSection.CAST_URL -> "Play HLS / DASH / MP4 or cast from phone"
                },
                color = palette.textSecondary,
                fontSize = metrics.bodySp
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
        ) {
            ShreeVpnTriggerPill(
                settings = settings,
                palette = palette,
                isActivePanel = showVpnSheet,
                modifier = Modifier.testTag("video_hub_classic_vpn_btn"),
                onClick = onOpenVpn
            )
            if (activeSubSection == VideoSubSection.LOCAL_VIDEOS && selectedFolder != null) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd, onClick = onClearSelectedFolder)
                        .padding(horizontal = metrics.padH, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("BACK", palette.accent, Modifier.size(metrics.iconSm))
                    Text("All Folders", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                }
            } else if (activeSubSection == VideoSubSection.RECENT && watchHistoryNotEmpty) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd, onClick = onClearWatchHistory)
                        .padding(horizontal = metrics.padH, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("TRASH", palette.danger, Modifier.size(metrics.iconSm))
                    Text("Clear All", color = palette.danger, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// Local device & USB folder browser + video thumbnail grid for Classic Hub
@Composable
private fun ClassicLocalVideosContent(
    selectedFolder: String?,
    folderVideos: Map<String, List<LocalVideoEntry>>,
    watchHistory: List<WatchHistoryItem>,
    isScanning: Boolean,
    hasStoragePermission: Boolean,
    palette: NexusPalette,
    onSelectFolder: (String?) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenLocalVideoMenu: (LocalVideoEntry) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val classicFolderGridState = rememberLazyGridState()
    val classicVideoGridState = rememberLazyGridState()
    val folderKeyList = remember(folderVideos) { folderVideos.keys.toList() }
    val activeFolderList = remember(folderVideos, selectedFolder) {
        selectedFolder?.let { folderVideos[it].orEmpty() }.orEmpty()
    }

    if (isScanning) {
        GlassEmptyState(palette, "Scanning video folders...", "Checking internal storage and USB drives.")
    } else if (folderVideos.isEmpty()) {
        GlassEmptyState(
            palette = palette,
            title = if (!hasStoragePermission) "Video Access Needed" else "No Local Videos Found",
            subtitle = if (!hasStoragePermission) {
                "Allow access once so ShreeNexus can show all your device & USB video folders with thumbnails."
            } else {
                "Copy movies to storage, download from ShreeSurf, or plug in a USB drive."
            },
            actionLabel = if (!hasStoragePermission) "Allow Video Access" else null,
            onAction = if (!hasStoragePermission) onRequestStoragePermission else null
        )
    } else if (selectedFolder == null) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val folderCols = metrics.gridColumnsFor(
                availableWidth = maxWidth,
                targetCardWidth = metrics.scaledDp(200f),
                minCols = if (maxWidth < metrics.scaledDp(360f)) 1 else 2,
                maxCols = 4
            )
            val stableFolders = remember(folderKeyList) { folderKeyList.distinct() }
            LazyVerticalGrid(
                state = classicFolderGridState,
                columns = GridCells.Fixed(folderCols),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapMd, bottom = metrics.scaledDp(24f)),
                modifier = Modifier
                    .fillMaxSize()
                    .tvDpadScrollContainer(classicFolderGridState, isVertical = true)
            ) {
                itemsIndexed(
                    items = stableFolders,
                    key = { _, folder -> "classic_folder_$folder" },
                    contentType = { _, _ -> "classic_folder_card" }
                ) { _, folder ->
                    val list = folderVideos[folder].orEmpty()
                    val firstVideo = list.firstOrNull()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusLg) {
                                onSelectFolder(folder)
                            }
                            .padding(metrics.padH),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(metrics.badgeSquareSize)
                                    .clip(RoundedCornerShape(metrics.radiusMd))
                                    .background(palette.accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("FOLDER", palette.accent, Modifier.size(metrics.iconMd))
                            }
                            Text(
                                text = "${list.size} items",
                                color = palette.accent,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = folder,
                            color = palette.textPrimary,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (firstVideo != null) {
                            Text(
                                text = firstVideo.title,
                                color = palette.textMuted,
                                fontSize = metrics.labelSp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val videoCols = metrics.gridColumnsFor(
                availableWidth = maxWidth,
                targetCardWidth = metrics.scaledDp(205f),
                minCols = if (maxWidth < metrics.scaledDp(360f)) 1 else 2,
                maxCols = 4
            )
            val stableFolderVideos = remember(activeFolderList) {
                activeFolderList.distinctBy { "${it.id}_${it.uri}" }
            }
            // Precompute O(1) resume map to keep grid scroll jitter-free on low-RAM TVs
            val watchPosByUri = remember(watchHistory) {
                watchHistory.associate { it.uri to it.positionMs }
            }
            LazyVerticalGrid(
                state = classicVideoGridState,
                columns = GridCells.Fixed(videoCols),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapMd, bottom = metrics.scaledDp(24f)),
                modifier = Modifier
                    .fillMaxSize()
                    .tvDpadScrollContainer(classicVideoGridState, isVertical = true)
            ) {
                itemsIndexed(
                    items = stableFolderVideos,
                    key = { _, video -> "local_${video.id}_${video.uri}" },
                    contentType = { _, _ -> "classic_local_video_card" }
                ) { _, video ->
                    val savedResume = watchPosByUri[video.uri] ?: 0L
                    VideoThumbnailCard(
                        video = video,
                        palette = palette,
                        modifier = Modifier.fillMaxWidth(),
                        onLongClick = { onOpenLocalVideoMenu(video) },
                        onClick = {
                            onPlaySession(
                                ActiveMediaSession(
                                    uri = video.uri,
                                    title = video.title,
                                    format = video.formatTag,
                                    resumePositionMs = savedResume
                                )
                            )
                        }
                    )
                }
            }
        }
    }
}

// Saved & Offline captured streams grid inside Classic Video Hub
@Composable
private fun ClassicSavedStreamsContent(
    savedStreams: List<SavedStream>,
    watchHistory: List<WatchHistoryItem>,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    activeDownloads: Map<String, ActiveDownloadProgress>,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onOpenSavedStreamMenu: (SavedStream) -> Unit,
    onRequestRecapture: (PendingRecaptureRequest) -> Unit,
    onOpenDownloadDialog: (SavedStream) -> Unit,
    onDeleteSavedStream: (String) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val classicSavedGridState = rememberLazyGridState()

    if (savedStreams.isEmpty()) {
        GlassEmptyState(
            palette = palette,
            title = "No Saved Streams Yet",
            subtitle = "Browse in ShreeSurf — when StreamRadar rolls in from the right, tap 'Save' to pin streams here for 1-click cinema playback or offline downloads."
        )
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val streamCols = metrics.gridColumnsFor(
            availableWidth = maxWidth,
            targetCardWidth = metrics.scaledDp(220f),
            minCols = if (maxWidth < metrics.scaledDp(360f)) 1 else 2,
            maxCols = 4
        )
        val stableSavedStreams = remember(savedStreams) {
            savedStreams.distinctBy { it.id.ifBlank { it.url } }
        }
        // Precompute O(1) resume map for Saved Streams grid items
        val watchPosByUri = remember(watchHistory) {
            watchHistory.associate { it.uri to it.positionMs }
        }
        LazyVerticalGrid(
            state = classicSavedGridState,
            columns = GridCells.Fixed(streamCols),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
            contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapMd, bottom = metrics.scaledDp(24f)),
            modifier = Modifier
                .fillMaxSize()
                .tvDpadScrollContainer(classicSavedGridState, isVertical = true)
        ) {
            itemsIndexed(
                items = stableSavedStreams,
                key = { _, stream -> "saved_${stream.id.ifBlank { stream.url }}" },
                contentType = { _, _ -> "classic_saved_stream_card" }
            ) { _, stream ->
                val resumeMs = watchPosByUri[stream.url] ?: 0L
                val offlineRec = downloadManager.findOfflineRecord(stream.url)
                val dlTask = activeDownloads[stream.url]
                val isExpiredLocal = offlineRec == null && TelegramStreamProxy.isDeadLocalProxyUrl(stream.url)
                val isDirectLocal = stream.url.startsWith("file://", ignoreCase = true) ||
                    stream.url.startsWith("content://", ignoreCase = true)
                val canRefresh = offlineRec == null && !isDirectLocal && (
                    stream.originPageUrl.startsWith("http", ignoreCase = true) ||
                        TelegramStreamProxy.isLocalTelegramProxyUrl(stream.url)
                    )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(palette.glossyCardBrush(focused = false, selected = offlineRec != null))
                        .padding(metrics.gapSm),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    val ambientGlow = LocalAmbientGlow.current
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(
                                palette = palette,
                                cornerRadius = metrics.radiusMd,
                                borderlessWhenIdle = true,
                                onLongClick = { onOpenSavedStreamMenu(stream) },
                                onFocusStateChanged = { focused ->
                                    if (focused) ambientGlow?.publish(resolveJewelSwatch(stream.title).first)
                                },
                                onClick = {
                                    val playUri = offlineRec?.let { Uri.fromFile(File(it.localFilePath)).toString() } ?: stream.url
                                    onPlaySession(
                                        ActiveMediaSession(
                                            uri = playUri,
                                            title = stream.title,
                                            format = offlineRec?.format ?: stream.format,
                                            headers = stream.headers,
                                            resumePositionMs = resumeMs,
                                            sourceStreamUrl = stream.url,
                                            originPageUrl = if (offlineRec != null) "" else stream.originPageUrl,
                                            telegramSourceUrl = if (offlineRec != null) "" else stream.telegramSourceUrl
                                        )
                                    )
                                }
                            )
                            .padding(metrics.gapXs),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(metrics.radiusMd))
                                .background(palette.cardSurfaceBase),
                            contentAlignment = Alignment.Center
                        ) {
                            SavedStreamThumbnailBox(
                                stream = stream,
                                offlineActive = offlineRec != null,
                                palette = palette,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (offlineRec != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(metrics.gapSm)
                                        .clip(RoundedCornerShape(metrics.radiusPill))
                                        .background(palette.cardSurfaceBase.copy(alpha = 0.88f))
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
                                ) {
                                    Text(
                                        text = "OFFLINE • ${offlineRec.remainingLabel()}",
                                        color = palette.accent,
                                        fontSize = metrics.microSp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else if (isExpiredLocal) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(metrics.gapSm)
                                        .clip(RoundedCornerShape(metrics.radiusPill))
                                        .background(palette.cardSurfaceBase.copy(alpha = 0.88f))
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
                                ) {
                                    Text("EXPIRED", color = Color(0xFFFFB74D), fontSize = metrics.microSp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                            if (resumeMs > 0L) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(metrics.gapSm)
                                        .clip(RoundedCornerShape(metrics.radiusSm))
                                        .background(Color(0xB8000000))
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f))
                                ) {
                                    Text(
                                        text = "Resume ${formatTime(resumeMs)}",
                                        color = palette.accent,
                                        fontSize = metrics.microSp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Text(
                            text = stream.title,
                            color = palette.textPrimary,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                dlTask != null && dlTask.errorMessage == null -> {
                                    val pct = (dlTask.fraction * 100f).toInt()
                                    if (dlTask.isPaused) "Paused • $pct%" else "Downloading • $pct%"
                                }
                                offlineRec != null -> "Saved locally (${StreamDownloadManager.formatBytes(offlineRec.fileSizeBytes)})"
                                isExpiredLocal -> "Tap Refresh to auto re-capture"
                                else -> stream.originPageUrl.takeIf { it.isNotBlank() } ?: stream.url
                            },
                            color = if (dlTask?.isPaused == true) Color(0xFFFFB74D) else palette.textMuted,
                            fontSize = metrics.microSp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (dlTask != null && dlTask.errorMessage == null) {
                            LinearProgressIndicator(
                                progress = { dlTask.fraction.coerceIn(0f, 1f) },
                                color = palette.accent,
                                trackColor = Color(0x22FFFFFF),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(metrics.progressBarHeight)
                                    .clip(RoundedCornerShape(metrics.radiusSm))
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (dlTask != null && dlTask.errorMessage == null) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = !dlTask.isPaused,
                                        cornerRadius = metrics.radiusSm,
                                        borderlessWhenIdle = true
                                    ) {
                                        if (dlTask.isPaused) downloadManager.resumeDownload(stream.url)
                                        else downloadManager.pauseDownload(stream.url)
                                    }
                                    .padding(metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon(
                                    type = if (dlTask.isPaused) "PLAY" else "PAUSE",
                                    tint = if (dlTask.isPaused) palette.accent else Color(0xFFFFB74D),
                                    modifier = Modifier.size(metrics.iconSm)
                                )
                            }
                        }
                        if (canRefresh) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = isExpiredLocal,
                                        cornerRadius = metrics.radiusSm,
                                        borderlessWhenIdle = !isExpiredLocal
                                    ) {
                                        onRequestRecapture(
                                            PendingRecaptureRequest(
                                                oldUri = stream.url,
                                                title = stream.title,
                                                format = stream.format,
                                                originPageUrl = stream.originPageUrl.ifBlank { "https://web.telegram.org/k/" },
                                                telegramSourceUrl = stream.telegramSourceUrl,
                                                resumePositionMs = resumeMs
                                            )
                                        )
                                    }
                                    .padding(metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon(
                                    type = "REFRESH",
                                    tint = if (isExpiredLocal) Color(0xFFFFB74D) else palette.secondary,
                                    modifier = Modifier.size(metrics.iconSm)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .tvGlassFocusable(
                                    palette = palette,
                                    isSelected = offlineRec != null || (dlTask != null && dlTask.errorMessage == null),
                                    cornerRadius = metrics.radiusSm,
                                    borderlessWhenIdle = offlineRec == null
                                ) { onOpenDownloadDialog(stream) }
                                .padding(metrics.gapXs),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(
                                type = if (offlineRec != null) "CHECK" else "DOWNLOAD",
                                tint = palette.accent,
                                modifier = Modifier.size(metrics.iconSm)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                    onDeleteSavedStream(stream.id)
                                }
                                .padding(metrics.gapXs),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("TRASH", palette.danger, Modifier.size(metrics.iconSm))
                        }
                    }
                }
            }
        }
    }
}

// Continue Watching grid inside Classic Video Hub
@Composable
private fun ClassicWatchHistoryContent(
    watchHistory: List<WatchHistoryItem>,
    palette: NexusPalette,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onOpenHistoryMenu: (WatchHistoryItem) -> Unit,
    onRequestRecapture: (PendingRecaptureRequest) -> Unit,
    onDeleteWatchHistoryItem: (String) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val classicHistoryGridState = rememberLazyGridState()

    if (watchHistory.isEmpty()) {
        GlassEmptyState(
            palette = palette,
            title = "Nothing Watched Yet",
            subtitle = "Local videos and streams automatically save your position here so you can resume effortlessly."
        )
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val histCols = metrics.gridColumnsFor(
            availableWidth = maxWidth,
            targetCardWidth = metrics.scaledDp(220f),
            minCols = if (maxWidth < metrics.scaledDp(360f)) 1 else 2,
            maxCols = 4
        )
        val stableWatchHistory = remember(watchHistory) { watchHistory.distinctBy { it.uri } }
        LazyVerticalGrid(
            state = classicHistoryGridState,
            columns = GridCells.Fixed(histCols),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
            contentPadding = PaddingValues(start = metrics.gapMd, end = metrics.gapMd, top = metrics.gapMd, bottom = metrics.scaledDp(24f)),
            modifier = Modifier
                .fillMaxSize()
                .tvDpadScrollContainer(classicHistoryGridState, isVertical = true)
        ) {
            itemsIndexed(
                items = stableWatchHistory,
                key = { _, item -> "hist_${item.uri}" },
                contentType = { _, _ -> "classic_history_card" }
            ) { _, item ->
                val progress = if (item.durationMs > 0L) (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                val isExpiredLocal = TelegramStreamProxy.isDeadLocalProxyUrl(item.uri)
                val isHistNetwork = item.uri.startsWith("http", ignoreCase = true)
                val isHistYouTube = item.format.equals("YOUTUBE", ignoreCase = true) ||
                    SmartTubeBridge.extractYouTubeVideoId(item.originPageUrl) != null
                val hasHistRefresh = isHistNetwork && !isHistYouTube &&
                    (isExpiredLocal || item.originPageUrl.startsWith("http", ignoreCase = true))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(metrics.radiusLg))
                        .background(palette.glossyCardBrush(focused = false, selected = false))
                        .padding(metrics.gapSm),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvGlassFocusable(
                                palette = palette,
                                cornerRadius = metrics.radiusMd,
                                borderlessWhenIdle = true,
                                onLongClick = { onOpenHistoryMenu(item) },
                                onClick = {
                                    onPlaySession(
                                        ActiveMediaSession(
                                            uri = item.uri,
                                            title = item.title,
                                            format = item.format,
                                            headers = item.headers,
                                            resumePositionMs = item.positionMs,
                                            originPageUrl = item.originPageUrl,
                                            telegramSourceUrl = item.telegramSourceUrl
                                        )
                                    )
                                }
                            )
                            .padding(metrics.gapXs),
                        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(metrics.radiusMd))
                                .background(palette.cardSurfaceBase),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Brush.linearGradient(listOf(palette.accent.copy(alpha = 0.22f), Color(0xFF071114)))),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconLg))
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(metrics.gapSm)
                                    .clip(RoundedCornerShape(metrics.radiusSm))
                                    .background(palette.accent)
                                    .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f))
                            ) {
                                Text(item.format, color = Color.Black, fontSize = metrics.microSp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            if (isExpiredLocal) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(metrics.gapSm)
                                        .clip(RoundedCornerShape(metrics.radiusPill))
                                        .background(palette.cardSurfaceBase.copy(alpha = 0.88f))
                                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(3f))
                                ) {
                                    Text("EXPIRED", color = Color(0xFFFFB74D), fontSize = metrics.microSp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                color = palette.accent,
                                trackColor = Color(0x33FFFFFF),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(metrics.scaledDp(4f))
                            )
                        }
                        Text(
                            text = item.title,
                            color = palette.textPrimary,
                            fontSize = metrics.headingSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = metrics.gapXs),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Resume ${formatTime(item.positionMs)}",
                            color = palette.accent,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (hasHistRefresh) {
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .tvGlassFocusable(
                                            palette = palette,
                                            isSelected = isExpiredLocal,
                                            cornerRadius = metrics.radiusSm,
                                            borderlessWhenIdle = !isExpiredLocal
                                        ) {
                                            onRequestRecapture(
                                                PendingRecaptureRequest(
                                                    oldUri = item.uri,
                                                    title = item.title,
                                                    format = item.format,
                                                    originPageUrl = item.originPageUrl.ifBlank { "https://web.telegram.org/k/" },
                                                    telegramSourceUrl = item.telegramSourceUrl,
                                                    resumePositionMs = item.positionMs
                                                )
                                            )
                                        }
                                        .padding(metrics.gapXs),
                                    contentAlignment = Alignment.Center
                                ) {
                                    VectorIcon(
                                        type = "REFRESH",
                                        tint = if (isExpiredLocal) Color(0xFFFFB74D) else palette.secondary,
                                        modifier = Modifier.size(metrics.iconSm)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                        onDeleteWatchHistoryItem(item.uri)
                                    }
                                    .padding(metrics.gapXs),
                                contentAlignment = Alignment.Center
                            ) {
                                VectorIcon("TRASH", palette.danger, Modifier.size(metrics.iconSm))
                            }
                        }
                    }
                }
            }
        }
    }
}

// Direct Stream URL & Wireless TV Cast form inside Classic Video Hub
@Composable
private fun ClassicCastUrlContent(
    customStreamUrl: String,
    palette: NexusPalette,
    onCustomUrlChange: (String) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val castScrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(castScrollState)
            .tvDpadScrollContainer(castScrollState, isVertical = true),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(metrics.radiusXl))
                .background(palette.glossyCardBrush(false, false))
                .padding(metrics.padH),
            verticalArrangement = Arrangement.spacedBy(metrics.gapLg)
        ) {
            Text(
                "Direct Stream URL (HLS / DASH / MKV / MP4)",
                color = palette.textPrimary,
                fontSize = metrics.headingSp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvGlassTextField(
                    value = customStreamUrl,
                    onValueChange = onCustomUrlChange,
                    placeholder = "Paste .m3u8, .mpd, or direct video link...",
                    palette = palette,
                    fontSize = metrics.bodySp,
                    cornerRadius = metrics.radiusMd,
                    horizontalPadding = metrics.padH,
                    verticalPadding = metrics.gapMd,
                    backgroundColor = Color(0x40000000),
                    imeAction = ImeAction.Go,
                    onSubmit = {
                        if (customStreamUrl.isNotBlank()) {
                            onPlaySession(
                                ActiveMediaSession(
                                    uri = customStreamUrl.trim(),
                                    title = "Network Stream",
                                    format = "STREAM"
                                )
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusMd) {
                            if (customStreamUrl.isNotBlank()) {
                                onPlaySession(
                                    ActiveMediaSession(
                                        uri = customStreamUrl.trim(),
                                        title = "Network Stream",
                                        format = "STREAM"
                                    )
                                )
                            }
                        }
                        .padding(horizontal = metrics.scaledDp(16f), vertical = metrics.gapMd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconSm))
                    Text("Play", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.hairlineWidth)
                    .background(palette.glassHairline)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(2f))) {
                    Text("Wireless TV Cast", color = palette.textPrimary, fontSize = metrics.headingSp, fontWeight = FontWeight.SemiBold)
                    Text("Open Android system cast receiver settings", color = palette.textSecondary, fontSize = metrics.bodySp)
                }
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                            runCatching { context.startActivity(Intent("android.settings.CAST_SETTINGS")) }
                        }
                        .padding(horizontal = metrics.padH, vertical = metrics.gapSm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    VectorIcon("CAST", palette.accent, Modifier.size(metrics.iconSm))
                    Text("Cast Settings", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// Floating left sub-menu rail overlay in Classic Video Hub
@Composable
private fun ClassicHubSubMenuRail(
    railWidth: androidx.compose.ui.unit.Dp,
    activeSubSection: VideoSubSection,
    folderVideosCount: Int,
    savedStreamsCount: Int,
    watchHistoryCount: Int,
    isScreenActive: Boolean,
    hasAnyHubDialog: Boolean,
    classicRailLayer: TvDpadLayer,
    classicContentLayer: TvDpadLayer,
    palette: NexusPalette,
    onSelectSubSection: (VideoSubSection) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .width(railWidth)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            palette.solidBg.copy(alpha = 0.44f),
                            palette.bgMid.copy(alpha = 0.18f),
                            Color.Transparent
                        )
                    )
                )
                .align(Alignment.CenterStart)
        ) {
            androidx.compose.foundation.layout.Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .width(metrics.hairlineWidth)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.08f),
                                palette.accent.copy(alpha = 0.16f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .zIndex(20f)
                .tvDpadWorkspaceLayer(
                    layerId = "video_classic_rail",
                    isScreenActive = isScreenActive,
                    entryEnabled = !hasAnyHubDialog,
                    exitLeftToSidebar = true,
                    wrapRightToNextRow = false,
                    externalLayer = classicRailLayer,
                    onEdgeOverflow = { dir ->
                        if (dir == TvDpadDirection.RIGHT) {
                            classicContentLayer.focusFirstItem()
                            true
                        } else {
                            false
                        }
                    }
                )
                .padding(start = metrics.gapSm, top = metrics.padH),
            verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
        ) {
            VideoSubSection.entries.forEach { section ->
                val badgeCount = when (section) {
                    VideoSubSection.LOCAL_VIDEOS -> folderVideosCount
                    VideoSubSection.SAVED_STREAMS -> savedStreamsCount
                    VideoSubSection.RECENT -> watchHistoryCount
                    VideoSubSection.CAST_URL -> 0
                }
                FloatingRollingSubIcon(
                    section = section,
                    isSelected = activeSubSection == section,
                    count = badgeCount,
                    palette = palette,
                    modifier = Modifier.testTag("video_sub_${section.name.lowercase()}"),
                    onSelect = { onSelectSubSection(section) }
                )
            }
        }
    }
}

// Download validity modal overlay shared across Leanback and Classic Hubs
@Composable
internal fun VideoDownloadSheetOverlay(
    dialogState: VideoHubDialogState,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    activeDownloads: Map<String, ActiveDownloadProgress>
) {
    dialogState.downloadDialogStream?.let { stream ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(30f)
                .background(Color(0x4D020706))
                .tvScrimDismiss { dialogState.downloadDialogStream = null }
        ) {
            StreamDownloadValiditySheet(
                title = stream.title,
                palette = palette,
                activeDownload = activeDownloads[stream.url],
                downloadedRecord = downloadManager.findOfflineRecord(stream.url),
                selectedValidity = dialogState.listDownloadValidity,
                onSelectValidity = { dialogState.listDownloadValidity = it },
                onStartDownload = {
                    downloadManager.startDownload(
                        sourceUrl = stream.url,
                        title = stream.title,
                        format = stream.format,
                        headers = stream.headers,
                        validity = dialogState.listDownloadValidity
                    )
                },
                onCancelDownload = { downloadManager.cancelDownload(stream.url) },
                onPauseDownload = { downloadManager.pauseDownload(stream.url) },
                onResumeDownload = { downloadManager.resumeDownload(stream.url) },
                onUpdateValidity = { recId, next -> downloadManager.updateValidity(recId, next) },
                onDeleteDownload = { recId -> downloadManager.deleteDownload(recId) },
                onClose = { dialogState.downloadDialogStream = null }
            )
        }
    }
}

// Hold-OK Action, Rename, Info, Delete, and ShreeVPN dialogs for the Video Library Hub
@Composable
internal fun VideoHubActionDialogs(
    dialogState: VideoHubDialogState,
    watchHistory: List<WatchHistoryItem>,
    settings: NexusSettingsState,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onDeleteSavedStream: (String) -> Unit,
    onDeleteWatchHistoryItem: (String) -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onTriggerRescan: () -> Unit
) {
    LocalVideoHubDialogs(
        dialogState = dialogState,
        watchHistory = watchHistory,
        palette = palette,
        onPlaySession = onPlaySession,
        onDeleteWatchHistoryItem = onDeleteWatchHistoryItem,
        onTriggerRescan = onTriggerRescan
    )
    SavedStreamHubDialogs(
        dialogState = dialogState,
        watchHistory = watchHistory,
        palette = palette,
        downloadManager = downloadManager,
        onPlaySession = onPlaySession,
        onDeleteSavedStream = onDeleteSavedStream
    )
    WatchHistoryHubDialogs(
        dialogState = dialogState,
        palette = palette,
        onPlaySession = onPlaySession,
        onDeleteWatchHistoryItem = onDeleteWatchHistoryItem
    )
    if (dialogState.showVpnSheet) {
        SharedShreeVpnDialog(
            settings = settings,
            palette = palette,
            showSiteRulesTab = false,
            contextSubtitle = "Video Player Geo-Unlock & Stream Proxy",
            onUpdateSettings = onUpdateSettings,
            onClose = { dialogState.showVpnSheet = false }
        )
    }
}

// Action, rename, info, and delete confirmation dialogs for local device/USB videos
@Composable
private fun LocalVideoHubDialogs(
    dialogState: VideoHubDialogState,
    watchHistory: List<WatchHistoryItem>,
    palette: NexusPalette,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onDeleteWatchHistoryItem: (String) -> Unit,
    onTriggerRescan: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    dialogState.menuLocalVideo?.let { video ->
        val savedResume = watchHistory.find { it.uri == video.uri }?.positionMs ?: 0L
        val metaParts = buildList {
            if (video.folderName.isNotBlank()) add(video.folderName)
            if (video.durationMs > 0L) add(formatTime(video.durationMs))
            if (video.sizeBytes > 0L) add(StreamDownloadManager.formatBytes(video.sizeBytes))
        }
        TvItemActionMenuDialog(
            title = video.title,
            subtitle = metaParts.joinToString("  •  "),
            palette = palette,
            actions = listOf(
                TvActionMenuItem(
                    icon = "PLAY",
                    label = if (savedResume > 3000L) "Resume (${formatTime(savedResume)})" else "Play Video",
                    isHighlighted = true
                ) {
                    dialogState.menuLocalVideo = null
                    onPlaySession(ActiveMediaSession(uri = video.uri, title = video.title, format = video.formatTag, resumePositionMs = savedResume))
                },
                TvActionMenuItem(icon = "EDIT", label = "Rename Video") {
                    dialogState.menuLocalVideo = null
                    dialogState.renameLocalVideo = video
                },
                TvActionMenuItem(icon = "INFO", label = "Video Info / Details") {
                    dialogState.menuLocalVideo = null
                    dialogState.infoLocalVideo = video
                },
                TvActionMenuItem(icon = "TRASH", label = "Delete Video", isDanger = true) {
                    dialogState.menuLocalVideo = null
                    dialogState.deleteLocalVideo = video
                }
            ),
            onDismiss = { dialogState.menuLocalVideo = null }
        )
    }

    dialogState.renameLocalVideo?.let { video ->
        TvRenameItemDialog(
            title = "Rename Video",
            initialName = video.title,
            palette = palette,
            onConfirmRename = { newName ->
                val safeName = newName.replace("/", "").replace("\\", "").trim()
                dialogState.renameLocalVideo = null
                if (safeName.isNotEmpty() && safeName != video.title) {
                    scope.launch(Dispatchers.IO) {
                        var renamed = false
                        runCatching {
                            val values = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, safeName) }
                            renamed = context.contentResolver.update(Uri.parse(video.uri), values, null, null) > 0
                        }
                        if (!renamed && video.filePath.isNotBlank()) {
                            runCatching {
                                val src = File(video.filePath)
                                val dst = src.parentFile?.let { File(it, safeName) }
                                if (src.exists() && dst != null && !dst.exists()) renamed = src.renameTo(dst)
                            }
                        }
                        withContext(Dispatchers.Main) {
                            if (renamed) {
                                Toast.makeText(context, "Renamed to $safeName", Toast.LENGTH_SHORT).show()
                                onTriggerRescan()
                            } else {
                                Toast.makeText(context, "Could not rename video (check storage permission)", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            },
            onDismiss = { dialogState.renameLocalVideo = null }
        )
    }

    dialogState.infoLocalVideo?.let { video ->
        val dateText = remember(video.dateModifiedSec) {
            if (video.dateModifiedSec > 0L) VideoThumbCache.formatModifiedDate(video.dateModifiedSec * 1000L) else "Unknown"
        }
        TvItemInfoDialog(
            title = "Video Info",
            infoRows = listOf(
                "Title" to video.title,
                "Format" to video.formatTag,
                "Duration" to if (video.durationMs > 0L) formatTime(video.durationMs) else "Unknown",
                "Size" to if (video.sizeBytes > 0L) StreamDownloadManager.formatBytes(video.sizeBytes) else "Unknown",
                "Folder" to video.folderName.ifBlank { "Device Videos" },
                "Modified" to dateText,
                "Location" to video.filePath.ifBlank { video.uri }
            ),
            palette = palette,
            onDismiss = { dialogState.infoLocalVideo = null }
        )
    }

    dialogState.deleteLocalVideo?.let { video ->
        TvConfirmDeleteDialog(
            title = "Delete Video?",
            message = "Permanently delete '${video.title}'${if (video.sizeBytes > 0L) " (${StreamDownloadManager.formatBytes(video.sizeBytes)})" else ""} from device storage?",
            palette = palette,
            confirmLabel = "Delete Video",
            onConfirmDelete = {
                dialogState.deleteLocalVideo = null
                scope.launch(Dispatchers.IO) {
                    var deleted = false
                    runCatching { deleted = context.contentResolver.delete(Uri.parse(video.uri), null, null) > 0 }
                    if (!deleted && video.filePath.isNotBlank()) {
                        runCatching {
                            val f = File(video.filePath)
                            if (f.exists()) deleted = f.delete()
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (deleted) {
                            VideoThumbCache.cache.remove(video.id)
                            onDeleteWatchHistoryItem(video.uri)
                            Toast.makeText(context, "Deleted '${video.title}'", Toast.LENGTH_SHORT).show()
                            onTriggerRescan()
                        } else {
                            Toast.makeText(context, "Could not delete video (allow All Files Access in Settings)", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onDismiss = { dialogState.deleteLocalVideo = null }
        )
    }
}

// Action, info, and delete confirmation dialogs for Saved Streams
@Composable
private fun SavedStreamHubDialogs(
    dialogState: VideoHubDialogState,
    watchHistory: List<WatchHistoryItem>,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onDeleteSavedStream: (String) -> Unit
) {
    val context = LocalContext.current

    dialogState.menuSavedStream?.let { stream ->
        val resumeMs = watchHistory.find { it.uri == stream.url }?.positionMs ?: 0L
        val offlineRec = downloadManager.findOfflineRecord(stream.url)
        TvItemActionMenuDialog(
            title = stream.title,
            subtitle = if (offlineRec != null) {
                "Offline Ready (${StreamDownloadManager.formatBytes(offlineRec.fileSizeBytes)})  •  ${offlineRec.remainingLabel()}"
            } else {
                "${stream.format}  •  ${stream.url}"
            },
            palette = palette,
            actions = listOf(
                TvActionMenuItem(icon = "PLAY", label = "Play Stream", isHighlighted = true) {
                    dialogState.menuSavedStream = null
                    val playUri = offlineRec?.let { Uri.fromFile(File(it.localFilePath)).toString() } ?: stream.url
                    onPlaySession(
                        ActiveMediaSession(
                            uri = playUri,
                            title = stream.title,
                            format = offlineRec?.format ?: stream.format,
                            headers = stream.headers,
                            resumePositionMs = resumeMs,
                            sourceStreamUrl = stream.url,
                            originPageUrl = if (offlineRec != null) "" else stream.originPageUrl,
                            telegramSourceUrl = if (offlineRec != null) "" else stream.telegramSourceUrl
                        )
                    )
                },
                TvActionMenuItem(
                    icon = if (offlineRec != null) "CHECK" else "DOWNLOAD",
                    label = if (offlineRec != null) "Offline Validity / Manage" else "Save Offline Download"
                ) {
                    dialogState.menuSavedStream = null
                    if (offlineRec != null) dialogState.listDownloadValidity = offlineRec.validity
                    dialogState.downloadDialogStream = stream
                },
                TvActionMenuItem(icon = "INFO", label = "Stream Info") {
                    dialogState.menuSavedStream = null
                    dialogState.infoSavedStream = stream
                },
                TvActionMenuItem(icon = "TRASH", label = "Delete Saved Stream", isDanger = true) {
                    dialogState.menuSavedStream = null
                    dialogState.deleteSavedStream = stream
                }
            ),
            onDismiss = { dialogState.menuSavedStream = null }
        )
    }

    dialogState.infoSavedStream?.let { stream ->
        val offlineRec = downloadManager.findOfflineRecord(stream.url)
        TvItemInfoDialog(
            title = "Stream Info",
            infoRows = listOf(
                "Title" to stream.title,
                "Format" to stream.format,
                "Offline" to if (offlineRec != null) {
                    "${StreamDownloadManager.formatBytes(offlineRec.fileSizeBytes)} (${offlineRec.remainingLabel()})"
                } else "Not downloaded",
                "Stream URL" to stream.url,
                "Origin Page" to stream.originPageUrl.ifBlank { "Direct Capture" }
            ),
            palette = palette,
            onDismiss = { dialogState.infoSavedStream = null }
        )
    }

    dialogState.deleteSavedStream?.let { stream ->
        TvConfirmDeleteDialog(
            title = "Delete Saved Stream?",
            message = "Remove '${stream.title}' from your Saved Streams list?",
            palette = palette,
            confirmLabel = "Delete",
            onConfirmDelete = {
                onDeleteSavedStream(stream.id)
                Toast.makeText(context, "Removed '${stream.title}'", Toast.LENGTH_SHORT).show()
                dialogState.deleteSavedStream = null
            },
            onDismiss = { dialogState.deleteSavedStream = null }
        )
    }
}

// Action & info dialogs for Continue Watching items
@Composable
private fun WatchHistoryHubDialogs(
    dialogState: VideoHubDialogState,
    palette: NexusPalette,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onDeleteWatchHistoryItem: (String) -> Unit
) {
    val context = LocalContext.current

    dialogState.menuHistoryItem?.let { item ->
        TvItemActionMenuDialog(
            title = item.title,
            subtitle = "Paused at ${formatTime(item.positionMs)} / ${formatTime(item.durationMs)}  •  ${item.format}",
            palette = palette,
            actions = listOf(
                TvActionMenuItem(icon = "PLAY", label = "Resume at ${formatTime(item.positionMs)}", isHighlighted = true) {
                    dialogState.menuHistoryItem = null
                    onPlaySession(
                        ActiveMediaSession(
                            uri = item.uri,
                            title = item.title,
                            format = item.format,
                            headers = item.headers,
                            resumePositionMs = item.positionMs,
                            originPageUrl = item.originPageUrl,
                            telegramSourceUrl = item.telegramSourceUrl
                        )
                    )
                },
                TvActionMenuItem(icon = "REFRESH", label = "Play from Beginning") {
                    dialogState.menuHistoryItem = null
                    onPlaySession(
                        ActiveMediaSession(
                            uri = item.uri,
                            title = item.title,
                            format = item.format,
                            headers = item.headers,
                            resumePositionMs = 0L,
                            originPageUrl = item.originPageUrl,
                            telegramSourceUrl = item.telegramSourceUrl
                        )
                    )
                },
                TvActionMenuItem(icon = "INFO", label = "Video Info") {
                    dialogState.menuHistoryItem = null
                    dialogState.infoHistoryItem = item
                },
                TvActionMenuItem(icon = "TRASH", label = "Remove from Continue Watching", isDanger = true) {
                    dialogState.menuHistoryItem = null
                    onDeleteWatchHistoryItem(item.uri)
                    Toast.makeText(context, "Removed from Continue Watching", Toast.LENGTH_SHORT).show()
                }
            ),
            onDismiss = { dialogState.menuHistoryItem = null }
        )
    }

    dialogState.infoHistoryItem?.let { item ->
        TvItemInfoDialog(
            title = "Continue Watching Info",
            infoRows = listOf(
                "Title" to item.title,
                "Format" to item.format,
                "Progress" to "${formatTime(item.positionMs)} / ${formatTime(item.durationMs)}",
                "Source" to item.uri
            ),
            palette = palette,
            onDismiss = { dialogState.infoHistoryItem = null }
        )
    }
}
