package tv.shree.nexus.ui.screens

import android.net.Uri
import androidx.compose.ui.unit.dp
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import tv.shree.nexus.engine.ActiveDownloadProgress
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.WatchHistoryItem
import androidx.compose.foundation.border
import tv.shree.nexus.ui.components.CinemaCommandBar
import tv.shree.nexus.ui.components.CinemaSectionHeader
import tv.shree.nexus.ui.components.LocalAppUiStyle
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusDisplayFont
import tv.shree.nexus.ui.components.NexusMonoFont
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.SavedStreamThumbnailBox
import tv.shree.nexus.ui.components.ShreeVpnTriggerPill
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvGlassFocusable
import java.io.File

// Focused Hero metadata displayed dynamically at the top of the Android TV Leanback Video Hub
@Immutable
private data class LeanbackSpotlightItem(
    val title: String,
    val badge: String,
    val subtitle: String,
    val hint: String,
    val progress: Float? = null
)

// True 10-foot Android TV Leanback Video Hub with dynamic hero spotlight and horizontal shelf lanes
@Composable
internal fun LeanbackVideoLibraryHub(
    isScreenActive: Boolean,
    folderVideos: Map<String, List<LocalVideoEntry>>,
    savedStreams: List<SavedStream>,
    watchHistory: List<WatchHistoryItem>,
    isScanning: Boolean,
    hasStoragePermission: Boolean,
    customStreamUrl: String,
    settings: NexusSettingsState,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    activeDownloads: Map<String, ActiveDownloadProgress>,
    onCustomUrlChange: (String) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onClearWatchHistory: () -> Unit,
    onOpenLocalVideoMenu: (LocalVideoEntry) -> Unit,
    onOpenSavedStreamMenu: (SavedStream) -> Unit,
    onOpenHistoryMenu: (WatchHistoryItem) -> Unit,
    onOpenVpn: () -> Unit
) {
    val columnState = rememberLazyListState()
    val continueRowState = rememberLazyListState()
    val savedRowState = rememberLazyListState()
    val folderEntries = remember(folderVideos) { folderVideos.entries.toList() }
    val folderRowStates = remember { mutableMapOf<String, LazyListState>() }
    LaunchedEffect(folderVideos) {
        folderRowStates.keys.retainAll(folderVideos.keys)
    }

    val defaultSpotlight = remember(watchHistory.size, savedStreams.size, folderVideos.size) {
        val firstRecent = watchHistory.firstOrNull()
        val firstSaved = savedStreams.firstOrNull()
        val firstLocal = folderVideos.values.firstOrNull()?.firstOrNull()
        when {
            firstRecent != null -> LeanbackSpotlightItem(
                title = firstRecent.title,
                badge = firstRecent.format,
                subtitle = "Resume from ${formatTime(firstRecent.positionMs)}  •  Continue Watching",
                hint = "Press OK to resume playback",
                progress = if (firstRecent.durationMs > 0L) (firstRecent.positionMs.toFloat() / firstRecent.durationMs.toFloat()).coerceIn(0f, 1f) else null
            )
            firstSaved != null -> LeanbackSpotlightItem(
                title = firstSaved.title,
                badge = firstSaved.format,
                subtitle = "Captured ShreeSurf Stream  •  1-click hardware cinema playback",
                hint = "OK Play  •  Hold OK Offline Download"
            )
            firstLocal != null -> LeanbackSpotlightItem(
                title = firstLocal.title,
                badge = firstLocal.formatTag,
                subtitle = "Device & USB Video Library  •  ${folderVideos.values.sumOf { it.size }} videos ready",
                hint = "Use D-Pad arrows to browse shelves • OK to play"
            )
            else -> LeanbackSpotlightItem(
                title = "ShreeNexus Cinema Hub",
                badge = "LEANBACK TV",
                subtitle = "Browse device/USB videos, captured ShreeSurf streams, or paste a direct stream URL below.",
                hint = "Back for Sidebar  •  OK to select"
            )
        }
    }
    var userFocusedSpotlight by remember { mutableStateOf<LeanbackSpotlightItem?>(null) }
    val spotlight = userFocusedSpotlight ?: defaultSpotlight
    val metrics = LocalNexusMetrics.current

    LazyColumn(
        state = columnState,
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(layerId = "video_leanback_hub", isScreenActive = isScreenActive)
            .tvDpadScrollContainer(columnState, isVertical = true),
        contentPadding = PaddingValues(
            start = metrics.padH,
            end = metrics.padH,
            top = metrics.padV,
            bottom = metrics.pctH(0.08f, min = metrics.scaledDp(28f), max = metrics.scaledDp(52f))
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.gapLg)
    ) {
        item(key = "leanback_hero") {
            LeanbackHeroSpotlightCard(
                spotlight = spotlight,
                settings = settings,
                palette = palette,
                onOpenVpn = onOpenVpn
            )
        }

        if (watchHistory.isNotEmpty()) {
            item(key = "shelf_continue") {
                LeanbackContinueWatchingShelf(
                    rowState = continueRowState,
                    watchHistory = watchHistory,
                    palette = palette,
                    onSpotlightChanged = { userFocusedSpotlight = it },
                    onClearWatchHistory = onClearWatchHistory,
                    onOpenHistoryMenu = onOpenHistoryMenu,
                    onPlaySession = onPlaySession
                )
            }
        }

        if (savedStreams.isNotEmpty()) {
            item(key = "shelf_saved_streams") {
                LeanbackSavedStreamsShelf(
                    rowState = savedRowState,
                    savedStreams = savedStreams,
                    watchHistory = watchHistory,
                    palette = palette,
                    downloadManager = downloadManager,
                    activeDownloads = activeDownloads,
                    onSpotlightChanged = { userFocusedSpotlight = it },
                    onOpenSavedStreamMenu = onOpenSavedStreamMenu,
                    onPlaySession = onPlaySession
                )
            }
        }

        if (isScanning) {
            item(key = "scanning_state") {
                GlassEmptyState(palette, "Scanning Device & USB Videos...", "Checking internal storage and attached drives.")
            }
        } else if (folderVideos.isEmpty()) {
            item(key = "empty_videos_state") {
                GlassEmptyState(
                    palette = palette,
                    title = if (!hasStoragePermission) "Video Access Needed" else "No Local Videos Found",
                    subtitle = if (!hasStoragePermission) {
                        "Allow storage access once so Leanback shelves show all your local & USB videos."
                    } else {
                        "Copy videos to storage, download from ShreeSurf, or plug in a USB drive."
                    },
                    actionLabel = if (!hasStoragePermission) "Allow Video Access" else null,
                    onAction = if (!hasStoragePermission) onRequestStoragePermission else null
                )
            }
        } else {
            folderEntries.forEach { (folderName, list) ->
                val folderRowState = folderRowStates.getOrPut(folderName) { LazyListState() }
                item(key = "shelf_folder_$folderName") {
                    LeanbackLocalFolderShelf(
                        folderName = folderName,
                        videos = list,
                        rowState = folderRowState,
                        watchHistory = watchHistory,
                        palette = palette,
                        onSpotlightChanged = { userFocusedSpotlight = it },
                        onOpenLocalVideoMenu = onOpenLocalVideoMenu,
                        onPlaySession = onPlaySession
                    )
                }
            }
        }

        item(key = "shelf_direct_url") {
            LeanbackDirectStreamUrlShelf(
                customStreamUrl = customStreamUrl,
                palette = palette,
                onCustomUrlChange = onCustomUrlChange,
                onPlaySession = onPlaySession
            )
        }
    }
}

// Dynamic Hero Spotlight banner that updates live as D-Pad traverses cards
@Composable
private fun LeanbackHeroSpotlightCard(
    spotlight: LeanbackSpotlightItem,
    settings: NexusSettingsState,
    palette: NexusPalette,
    onOpenVpn: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val uiStyle = LocalAppUiStyle.current
    val heroCorner = when (uiStyle) {
        tv.shree.nexus.model.AppUiStyleMode.OPEN_CANVAS -> 0.dp
        tv.shree.nexus.model.AppUiStyleMode.PILL_GLASS -> metrics.radiusXl * 1.45f
        tv.shree.nexus.model.AppUiStyleMode.CINEMA_CLASSIC -> metrics.radiusXl
    }
    val heroShape = remember(heroCorner) { RoundedCornerShape(heroCorner) }
    val heroBgBrush = remember(palette, uiStyle) {
        when (uiStyle) {
            tv.shree.nexus.model.AppUiStyleMode.OPEN_CANVAS -> Brush.horizontalGradient(
                listOf(palette.accent.copy(alpha = 0.08f), Color.Transparent)
            )
            tv.shree.nexus.model.AppUiStyleMode.PILL_GLASS -> Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.065f),
                    palette.accent.copy(alpha = 0.14f)
                )
            )
            tv.shree.nexus.model.AppUiStyleMode.CINEMA_CLASSIC -> Brush.linearGradient(
                listOf(
                    palette.cardSurfaceBase.copy(alpha = 0.78f),
                    palette.bgMid.copy(alpha = 0.60f),
                    palette.accent.copy(alpha = 0.22f)
                )
            )
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = metrics.pctH(0.21f, min = metrics.scaledDp(108f), max = metrics.scaledDp(142f)))
            .clip(heroShape)
            .background(heroBgBrush)
            .then(
                if (uiStyle == tv.shree.nexus.model.AppUiStyleMode.CINEMA_CLASSIC) {
                    Modifier.border(tokens.idleBorderWidth, palette.glassHairline, heroShape)
                } else {
                    Modifier
                }
            )
            .padding(
                horizontal = if (uiStyle == tv.shree.nexus.model.AppUiStyleMode.OPEN_CANVAS) metrics.gapSm else metrics.padH,
                vertical = metrics.padV
            )
    ) {
        Crossfade(
            targetState = spotlight,
            animationSpec = tween(durationMillis = 135),
            label = "leanback_hero_crossfade"
        ) { activeSpotlight ->
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(metrics.gapXs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd)
                        ) {
                            Text(
                                text = activeSpotlight.badge,
                                color = Color.Black,
                                fontFamily = NexusMonoFont,
                                fontSize = metrics.microSp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(metrics.radiusPill))
                                    .background(palette.accent)
                                    .padding(horizontal = metrics.gapMd, vertical = metrics.scaledDp(2.5f))
                            )
                            Text(
                                text = activeSpotlight.hint,
                                color = palette.accent,
                                fontSize = metrics.labelSp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ShreeVpnTriggerPill(
                            settings = settings,
                            palette = palette,
                            modifier = Modifier.testTag("video_hub_leanback_vpn_btn"),
                            onClick = onOpenVpn
                        )
                    }
                    Text(
                        text = activeSpotlight.title,
                        color = palette.textPrimary,
                        fontFamily = NexusDisplayFont,
                        fontSize = metrics.heroTitleSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = activeSpotlight.subtitle,
                        color = palette.textSecondary,
                        fontSize = metrics.bodySp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val progressFraction = activeSpotlight.progress
                LinearProgressIndicator(
                    progress = { progressFraction ?: 0f },
                    color = palette.accent,
                    trackColor = Color(0x28FFFFFF),
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(metrics.progressBarHeight)
                        .alpha(if (progressFraction != null) 1f else 0f)
                        .clip(RoundedCornerShape(metrics.radiusPill))
                )
            }
        }
    }
}

// Continue Watching horizontal Leanback swimlane
@Composable
private fun LeanbackContinueWatchingShelf(
    rowState: LazyListState,
    watchHistory: List<WatchHistoryItem>,
    palette: NexusPalette,
    onSpotlightChanged: (LeanbackSpotlightItem) -> Unit,
    onClearWatchHistory: () -> Unit,
    onOpenHistoryMenu: (WatchHistoryItem) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    LeanbackShelfSection(
        title = "Continue Watching",
        countLabel = "${watchHistory.size}",
        palette = palette,
        headerAction = {
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true, onClick = onClearWatchHistory)
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                VectorIcon("TRASH", palette.danger, Modifier.size(metrics.iconXs))
                Text("Clear All", color = palette.danger, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
            }
        }
    ) {
        val stableHistory = remember(watchHistory) { watchHistory.distinctBy { it.uri } }
        LazyRow(
            state = rowState,
            modifier = Modifier.tvDpadScrollContainer(rowState, isVertical = false),
            contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
        ) {
            itemsIndexed(stableHistory, key = { _, item -> "lb_hist_${item.uri}" }) { _, item ->
                val frac = if (item.durationMs > 0L) (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                Column(
                    modifier = Modifier
                        .width(metrics.shelfCardWidth)
                        .tvGlassFocusable(
                            palette = palette,
                            cornerRadius = metrics.radiusLg,
                            onFocusStateChanged = { focused ->
                                if (focused) {
                                    onSpotlightChanged(
                                        LeanbackSpotlightItem(
                                            title = item.title,
                                            badge = item.format,
                                            subtitle = "Paused at ${formatTime(item.positionMs)} / ${formatTime(item.durationMs)}",
                                            hint = "OK Resume  •  Hold OK for Info / Remove",
                                            progress = frac
                                        )
                                    )
                                }
                            },
                            onLongClick = { onOpenHistoryMenu(item) }
                        ) {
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
                        .padding(metrics.gapMd),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.format,
                            color = Color.Black,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(palette.accent, RoundedCornerShape(metrics.radiusSm))
                                .padding(horizontal = metrics.gapXs, vertical = metrics.scaledDp(2f))
                        )
                        Text(
                            text = "Resume ${formatTime(item.positionMs)}",
                            color = palette.accent,
                            fontSize = metrics.captionSp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = item.title,
                        color = palette.textPrimary,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.heightIn(min = metrics.scaledDp(34f, min = 26f, max = 44f))
                    )
                    LinearProgressIndicator(
                        progress = { frac },
                        color = palette.accent,
                        trackColor = Color(0x28FFFFFF),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(metrics.progressBarHeight)
                            .clip(RoundedCornerShape(metrics.radiusSm))
                    )
                }
            }
        }
    }
}

// Saved & Offline Streams horizontal Leanback swimlane
@Composable
private fun LeanbackSavedStreamsShelf(
    rowState: LazyListState,
    savedStreams: List<SavedStream>,
    watchHistory: List<WatchHistoryItem>,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    activeDownloads: Map<String, ActiveDownloadProgress>,
    onSpotlightChanged: (LeanbackSpotlightItem) -> Unit,
    onOpenSavedStreamMenu: (SavedStream) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    LeanbackShelfSection(title = "Saved & Offline Streams", countLabel = "${savedStreams.size}", palette = palette) {
        val stableSavedStreams = remember(savedStreams) {
            savedStreams.distinctBy { it.id.ifBlank { it.url } }
        }
        LazyRow(
            state = rowState,
            modifier = Modifier.tvDpadScrollContainer(rowState, isVertical = false),
            contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
        ) {
            itemsIndexed(stableSavedStreams, key = { _, stream -> "lb_saved_${stream.id.ifBlank { stream.url }}" }) { _, stream ->
                val resumeMs = watchHistory.find { it.uri == stream.url }?.positionMs ?: 0L
                val offlineRec = downloadManager.findOfflineRecord(stream.url)
                val dlTask = activeDownloads[stream.url]
                Column(
                    modifier = Modifier
                        .width(metrics.shelfCardWidth)
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = offlineRec != null,
                            cornerRadius = metrics.radiusLg,
                            onFocusStateChanged = { focused ->
                                if (focused) {
                                    onSpotlightChanged(
                                        LeanbackSpotlightItem(
                                            title = stream.title,
                                            badge = if (offlineRec != null) "OFFLINE • ${offlineRec.format}" else stream.format,
                                            subtitle = if (offlineRec != null) {
                                                "Saved offline (${StreamDownloadManager.formatBytes(offlineRec.fileSizeBytes)}) • ${offlineRec.remainingLabel()}"
                                            } else {
                                                stream.url
                                            },
                                            hint = "OK Play  •  Hold OK for Download / Info / Delete"
                                        )
                                    )
                                }
                            },
                            onLongClick = { onOpenSavedStreamMenu(stream) }
                        ) {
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
                        .padding(metrics.gapMd),
                    verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
                ) {
                    SavedStreamThumbnailBox(
                        stream = stream,
                        offlineActive = offlineRec != null,
                        palette = palette,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(metrics.scaledDp(86f, 64f, 112f))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val statusBadgeText = when {
                            dlTask != null && dlTask.errorMessage == null -> {
                                val pct = (dlTask.fraction * 100f).toInt()
                                if (dlTask.isPaused) "PAUSED • $pct%" else "DL • $pct%"
                            }
                            offlineRec != null -> "OFFLINE • ${offlineRec.remainingLabel()}"
                            else -> "STREAM"
                        }
                        val statusBadgeColor = when {
                            dlTask?.isPaused == true -> Color(0xFFFFB74D)
                            offlineRec != null || dlTask != null -> palette.accent
                            else -> palette.secondary
                        }
                        Text(
                            text = statusBadgeText,
                            color = statusBadgeColor,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text("Hold OK = Menu", color = palette.textMuted, fontSize = metrics.microSp, maxLines = 1)
                    }
                    Text(
                        text = stream.title,
                        color = palette.textPrimary,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.heightIn(min = metrics.scaledDp(34f, min = 26f, max = 44f))
                    )
                    if (dlTask != null && dlTask.errorMessage == null) {
                        LinearProgressIndicator(
                            progress = { dlTask.fraction.coerceIn(0f, 1f) },
                            color = palette.accent,
                            trackColor = Color(0x28FFFFFF),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(metrics.progressBarHeight)
                                .clip(RoundedCornerShape(metrics.radiusSm))
                        )
                    }
                }
            }
        }
    }
}

// Local device/USB folder swimlane inside Leanback Video Hub
@Composable
private fun LeanbackLocalFolderShelf(
    folderName: String,
    videos: List<LocalVideoEntry>,
    rowState: LazyListState,
    watchHistory: List<WatchHistoryItem>,
    palette: NexusPalette,
    onSpotlightChanged: (LeanbackSpotlightItem) -> Unit,
    onOpenLocalVideoMenu: (LocalVideoEntry) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    LeanbackShelfSection(title = folderName, countLabel = "${videos.size} videos", palette = palette) {
        val stableLocalVideos = remember(videos) {
            videos.distinctBy { "${it.id}_${it.uri}" }
        }
        LazyRow(
            state = rowState,
            modifier = Modifier.tvDpadScrollContainer(rowState, isVertical = false),
            contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
            horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
        ) {
            itemsIndexed(stableLocalVideos, key = { _, video -> "lb_local_${video.id}_${video.uri}" }) { _, video ->
                val savedResume = watchHistory.find { it.uri == video.uri }?.positionMs ?: 0L
                VideoThumbnailCard(
                    video = video,
                    palette = palette,
                    modifier = Modifier.width(metrics.shelfCardWidth),
                    onFocused = {
                        onSpotlightChanged(
                            LeanbackSpotlightItem(
                                title = video.title,
                                badge = video.formatTag,
                                subtitle = "$folderName  •  ${if (video.durationMs > 0L) formatTime(video.durationMs) else "Local Video"}",
                                hint = if (savedResume > 3000L) {
                                    "OK Resume (${formatTime(savedResume)})  •  Hold OK Rename / Info / Delete"
                                } else {
                                    "OK Play  •  Hold OK Rename / Info / Delete"
                                }
                            )
                        )
                    },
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

// Bottom direct stream URL command bar inside Leanback Video Hub
@Composable
private fun LeanbackDirectStreamUrlShelf(
    customStreamUrl: String,
    palette: NexusPalette,
    onCustomUrlChange: (String) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit
) {
    val metrics = LocalNexusMetrics.current
    LeanbackShelfSection(title = "Play Direct Stream URL", countLabel = "HLS • DASH • MKV • MP4", palette = palette) {
        CinemaCommandBar(palette = palette, cornerRadius = metrics.radiusLg, verticalPadding = metrics.gapSm) {
            VectorIcon("STREAM", palette.accent, Modifier.size(metrics.iconMd))
            TvGlassTextField(
                value = customStreamUrl,
                onValueChange = onCustomUrlChange,
                placeholder = "Paste .m3u8, .mpd, .mkv or .mp4 stream URL...",
                palette = palette,
                fontSize = metrics.bodySp,
                cornerRadius = metrics.radiusSm,
                horizontalPadding = metrics.gapMd,
                verticalPadding = metrics.gapSm,
                backgroundColor = Color.Transparent,
                imeAction = ImeAction.Go,
                onSubmit = {
                    if (customStreamUrl.isNotBlank()) {
                        onPlaySession(ActiveMediaSession(uri = customStreamUrl.trim(), title = "Network Stream", format = "STREAM"))
                    }
                },
                modifier = Modifier.weight(1f)
            )
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusMd) {
                        if (customStreamUrl.isNotBlank()) {
                            onPlaySession(ActiveMediaSession(uri = customStreamUrl.trim(), title = "Network Stream", format = "STREAM"))
                        }
                    }
                    .padding(horizontal = metrics.padH, vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
            ) {
                VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconSm))
                Text("Play", color = palette.accent, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// Section header wrapper used by horizontal Leanback swimlanes
@Composable
private fun LeanbackShelfSection(
    title: String,
    countLabel: String,
    palette: NexusPalette,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        CinemaSectionHeader(
            title = title,
            countBadge = countLabel,
            palette = palette,
            trailingAction = headerAction
        )
        content()
    }
}
