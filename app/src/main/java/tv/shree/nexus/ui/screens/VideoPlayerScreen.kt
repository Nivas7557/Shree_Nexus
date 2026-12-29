package tv.shree.nexus.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size as AndroidSize
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import tv.shree.nexus.data.WorkspaceSessionCache
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.ui.components.CrystalCardTextScrim
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.NexusDisplayFont
import tv.shree.nexus.ui.components.NexusMonoFont
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.tvGlassFocusable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Represents a local video discovered via Android MediaStore
data class LocalVideoEntry(
    val id: Long,
    val title: String,
    val uri: String,
    val durationMs: Long,
    val formatTag: String,
    val sizeBytes: Long = 0L,
    val dateModifiedSec: Long = 0L,
    val filePath: String = "",
    val folderName: String = ""
)

// In-memory LRU cache (max 24 bitmaps) + bounded decode semaphore to protect low-RAM TVs during fast scrolls
internal object VideoThumbCache {
    val cache = LruCache<Long, Bitmap>(24)
    val decodeSemaphore = Semaphore(permits = 2)
    private val infoDateFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
    }

    fun formatModifiedDate(epochMs: Long): String =
        infoDateFormatter.get()?.format(Date(epochMs)).orEmpty()

    // Cap local video thumbnail cache strictly by device RAM tier (6 on 1 GB TV, 12 on 2 GB TV, 24 on Standard)
    fun configureForTier(tier: tv.shree.nexus.engine.DeviceRamTier) {
        val target = when (tier) {
            tv.shree.nexus.engine.DeviceRamTier.ULTRA_LEAN_1GB -> 6
            tv.shree.nexus.engine.DeviceRamTier.CONSTRAINED_2GB -> 12
            tv.shree.nexus.engine.DeviceRamTier.STANDARD -> 24
        }
        cache.resize(target)
    }

    fun configureForLowRam(isLowRam: Boolean) {
        cache.resize(if (isLowRam) 12 else 24)
    }

    // Soft-trim half of cached video thumbnails under moderate memory pressure
    fun trimHalf() {
        cache.trimToSize((cache.size() / 2).coerceAtLeast(0))
    }

    fun clear() {
        cache.evictAll()
    }
}

// Queries MediaStore for device and USB video files on an I/O thread
internal suspend fun scanLocalDeviceVideos(context: Context): Map<String, List<LocalVideoEntry>> =
    withContext(Dispatchers.IO) {
        val map = linkedMapOf<String, MutableList<LocalVideoEntry>>()
        @Suppress("DEPRECATION")
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.DATA
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val contentUri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString()).toString()
                    val folder = cursor.getString(bucketCol)?.takeIf { it.isNotBlank() } ?: "Device Videos"
                    val displayName = cursor.getString(nameCol)?.takeIf { it.isNotBlank() } ?: "Video"
                    val ext = displayName.substringAfterLast('.', "MP4").uppercase().take(5)
                    val dur = cursor.getLong(durCol).coerceAtLeast(0L)
                    val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                    val modSec = if (modCol >= 0) cursor.getLong(modCol).coerceAtLeast(0L) else 0L
                    val filePath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    map.getOrPut(folder) { mutableListOf() }.add(
                        LocalVideoEntry(
                            id = id,
                            title = displayName,
                            uri = contentUri,
                            durationMs = dur,
                            formatTag = ext,
                            sizeBytes = sizeBytes,
                            dateModifiedSec = modSec,
                            filePath = filePath,
                            folderName = folder
                        )
                    )
                }
            }
        }
        map.toMap()
    }

// Main Video Player screen: delegates unified playback to ActiveVideoPlaybackStage and library views to Leanback/Classic hubs
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    activeSession: ActiveMediaSession?,
    activeSubSection: VideoSubSection,
    onSelectSubSection: (VideoSubSection) -> Unit,
    isFullscreen: Boolean,
    isOsPipMode: Boolean = false,
    isMiniPopupMode: Boolean = false,
    supportsSystemPip: Boolean = false,
    isLeanbackMode: Boolean = false,
    isScreenActive: Boolean = true,
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
    savedStreams: List<SavedStream>,
    watchHistory: List<WatchHistoryItem>,
    settings: NexusSettingsState,
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    onToggleAiEnhance: () -> Unit,
    onUpdateSettings: (NexusSettingsState) -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onExitPlayback: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterOsPip: () -> Unit = {},
    onDockMiniPopup: (() -> Unit)? = null,
    onExpandFromMiniPopup: () -> Unit = {},
    onPlaybackTelemetry: ((ExoPlayer?, Int, Int, Boolean) -> Unit)? = null,
    onDeleteSavedStream: (String) -> Unit,
    onDeleteWatchHistoryItem: (String) -> Unit,
    onClearWatchHistory: () -> Unit,
    onRequestRecapture: (PendingRecaptureRequest) -> Unit,
    onProgressUpdate: (
        uri: String,
        title: String,
        format: String,
        headers: Map<String, String>,
        posMs: Long,
        durMs: Long,
        originPageUrl: String,
        telegramSourceUrl: String
    ) -> Unit
) {
    val context = LocalContext.current
    val downloadedRecords by downloadManager.downloads.collectAsStateWithLifecycle()
    val activeDownloads by downloadManager.activeTasks.collectAsStateWithLifecycle()
    val vpnTunnelRevision by BrowserVpnManager.tunnelRevisionFlow.collectAsStateWithLifecycle()

    val dialogState = remember { VideoHubDialogState() }
    var selectedFolder by remember { mutableStateOf(WorkspaceSessionCache.videoSelectedFolder) }
    var customStreamUrl by remember { mutableStateOf("") }
    var folderVideos by remember { mutableStateOf(WorkspaceSessionCache.videoFolderCache) }
    var isScanning by remember { mutableStateOf(!WorkspaceSessionCache.videoHasScannedOnce) }
    var rescanTrigger by remember { mutableIntStateOf(0) }

    // TV Remote Back dismisses active action/rename/info/delete/download/VPN dialog first, then exits a local folder
    BackHandler(enabled = isScreenActive && activeSession == null && dialogState.hasAnyHubDialog) {
        dialogState.dismissTopDialog()
    }
    BackHandler(enabled = isScreenActive && activeSession == null && !dialogState.hasAnyHubDialog && selectedFolder != null) {
        selectedFolder = null
    }

    LaunchedEffect(selectedFolder) {
        WorkspaceSessionCache.videoSelectedFolder = selectedFolder
    }

    // Scan device & USB video files asynchronously on Dispatchers.IO, reusing session cache across tab switches
    LaunchedEffect(hasStoragePermission, rescanTrigger) {
        if (rescanTrigger == 0 &&
            WorkspaceSessionCache.videoHasScannedOnce &&
            (WorkspaceSessionCache.videoFolderCache.isNotEmpty() || !hasStoragePermission)
        ) {
            folderVideos = WorkspaceSessionCache.videoFolderCache
            isScanning = false
            return@LaunchedEffect
        }
        isScanning = folderVideos.isEmpty()
        val scanned = scanLocalDeviceVideos(context)
        folderVideos = scanned
        WorkspaceSessionCache.videoFolderCache = scanned
        WorkspaceSessionCache.videoHasScannedOnce = true
        isScanning = false
    }

    if (activeSession != null) {
        ActiveVideoPlaybackStage(
            activeSession = activeSession,
            isFullscreen = isFullscreen,
            isOsPipMode = isOsPipMode,
            isMiniPopupMode = isMiniPopupMode,
            supportsSystemPip = supportsSystemPip,
            isLeanbackMode = isLeanbackMode,
            isScreenActive = isScreenActive,
            settings = settings,
            palette = palette,
            downloadManager = downloadManager,
            downloadedRecords = downloadedRecords,
            activeDownloads = activeDownloads,
            vpnTunnelRevision = vpnTunnelRevision,
            showVpnSheet = dialogState.showVpnSheet,
            onShowVpnSheetChange = { dialogState.showVpnSheet = it },
            onToggleAiEnhance = onToggleAiEnhance,
            onUpdateSettings = onUpdateSettings,
            onExitPlayback = onExitPlayback,
            onToggleFullscreen = onToggleFullscreen,
            onEnterOsPip = onEnterOsPip,
            onDockMiniPopup = onDockMiniPopup,
            onExpandFromMiniPopup = onExpandFromMiniPopup,
            onPlaybackTelemetry = onPlaybackTelemetry,
            onRequestRecapture = onRequestRecapture,
            onProgressUpdate = onProgressUpdate
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isLeanbackMode) {
            LeanbackVideoLibraryHub(
                isScreenActive = isScreenActive && !dialogState.hasAnyHubDialog,
                folderVideos = folderVideos,
                savedStreams = savedStreams,
                watchHistory = watchHistory,
                isScanning = isScanning,
                hasStoragePermission = hasStoragePermission,
                customStreamUrl = customStreamUrl,
                settings = settings,
                palette = palette,
                downloadManager = downloadManager,
                activeDownloads = activeDownloads,
                onCustomUrlChange = { customStreamUrl = it },
                onRequestStoragePermission = onRequestStoragePermission,
                onPlaySession = onPlaySession,
                onClearWatchHistory = onClearWatchHistory,
                onOpenLocalVideoMenu = { dialogState.menuLocalVideo = it },
                onOpenSavedStreamMenu = { dialogState.menuSavedStream = it },
                onOpenHistoryMenu = { dialogState.menuHistoryItem = it },
                onOpenVpn = { dialogState.showVpnSheet = true }
            )
        } else {
            ClassicVideoLibraryHub(
                activeSubSection = activeSubSection,
                selectedFolder = selectedFolder,
                customStreamUrl = customStreamUrl,
                folderVideos = folderVideos,
                savedStreams = savedStreams,
                watchHistory = watchHistory,
                isScanning = isScanning,
                hasStoragePermission = hasStoragePermission,
                isScreenActive = isScreenActive,
                hasAnyHubDialog = dialogState.hasAnyHubDialog,
                showVpnSheet = dialogState.showVpnSheet,
                settings = settings,
                palette = palette,
                downloadManager = downloadManager,
                activeDownloads = activeDownloads,
                onSelectSubSection = onSelectSubSection,
                onSelectFolder = { selectedFolder = it },
                onCustomUrlChange = { customStreamUrl = it },
                onRequestStoragePermission = onRequestStoragePermission,
                onPlaySession = onPlaySession,
                onClearWatchHistory = onClearWatchHistory,
                onDeleteSavedStream = onDeleteSavedStream,
                onDeleteWatchHistoryItem = onDeleteWatchHistoryItem,
                onRequestRecapture = onRequestRecapture,
                onOpenVpn = { dialogState.showVpnSheet = true },
                onOpenDownloadDialog = { dialogState.downloadDialogStream = it },
                onOpenLocalVideoMenu = { dialogState.menuLocalVideo = it },
                onOpenSavedStreamMenu = { dialogState.menuSavedStream = it },
                onOpenHistoryMenu = { dialogState.menuHistoryItem = it }
            )
        }

        VideoDownloadSheetOverlay(
            dialogState = dialogState,
            palette = palette,
            downloadManager = downloadManager,
            activeDownloads = activeDownloads
        )
    }

    VideoHubActionDialogs(
        dialogState = dialogState,
        watchHistory = watchHistory,
        settings = settings,
        palette = palette,
        downloadManager = downloadManager,
        onPlaySession = onPlaySession,
        onDeleteSavedStream = onDeleteSavedStream,
        onDeleteWatchHistoryItem = onDeleteWatchHistoryItem,
        onUpdateSettings = onUpdateSettings,
        onTriggerRescan = { rescanTrigger++ }
    )
}

// Floating sub-menu icon that smoothly rolls out its label to the right on focus without clipping glow or shifting content
@Composable
internal fun FloatingRollingSubIcon(
    section: VideoSubSection,
    isSelected: Boolean,
    count: Int,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    var isFocused by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tvGlassFocusable(
                palette = palette,
                isSelected = isSelected,
                cornerRadius = metrics.radiusMd,
                borderlessWhenIdle = !isSelected,
                onFocusStateChanged = { isFocused = it },
                onClick = onSelect
            )
            .padding(horizontal = metrics.scaledDp(11f, 9f, 14f), vertical = metrics.scaledDp(11f, 9f, 14f)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VectorIcon(
            type = section.iconType,
            tint = if (isFocused) Color.White else if (isSelected) palette.accent else palette.textSecondary,
            modifier = Modifier.size(metrics.scaledDp(20f, 17f, 24f))
        )
        AnimatedVisibility(
            visible = isFocused,
            enter = expandHorizontally(animationSpec = tween(210)) + fadeIn(tween(160)),
            exit = shrinkHorizontally(animationSpec = tween(170)) + fadeOut(tween(120))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm),
                modifier = Modifier.padding(start = metrics.scaledDp(10f, 8f, 12f), end = metrics.scaledDp(4f, 3f, 6f))
            ) {
                Text(
                    text = section.label,
                    color = palette.textPrimary,
                    fontSize = metrics.headingSp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (count > 0) {
                    Text(
                        text = count.toString(),
                        color = Color.Black,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(palette.accent, RoundedCornerShape(metrics.radiusSm))
                            .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(1f))
                    )
                }
            }
        }
    }
}

// Cinema 16:9 Local Video Poster Card with async thumbnail decode, theater vignette, and focus Play badge
@Composable
internal fun VideoThumbnailCard(
    video: LocalVideoEntry,
    palette: NexusPalette,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onFocused: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    var thumb by remember(video.id) { mutableStateOf(VideoThumbCache.cache.get(video.id)) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(video.id) {
        if (thumb == null || thumb?.isRecycled == true) {
            val cachedAgain = VideoThumbCache.cache.get(video.id)
            if (cachedAgain != null && !cachedAgain.isRecycled) {
                thumb = cachedAgain
                return@LaunchedEffect
            }
            val loaded = VideoThumbCache.decodeSemaphore.withPermit {
                withContext(Dispatchers.IO) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            context.contentResolver.loadThumbnail(Uri.parse(video.uri), AndroidSize(320, 180), null)
                        } else {
                            @Suppress("DEPRECATION")
                            MediaStore.Video.Thumbnails.getThumbnail(
                                context.contentResolver,
                                video.id,
                                MediaStore.Video.Thumbnails.MINI_KIND,
                                null
                            )
                        }
                    } catch (_: Throwable) {
                        null
                    }
                }
            }
            if (loaded != null && !loaded.isRecycled) {
                VideoThumbCache.cache.put(video.id, loaded)
                thumb = loaded
            }
        }
    }

    val vignetteBrush = remember {
        Brush.verticalGradient(listOf(Color.Transparent, Color(0x30000000), Color(0xCC04070A)))
    }

    Column(
        modifier = modifier
            .tvGlassFocusable(
                palette = palette,
                cornerRadius = metrics.radiusLg,
                onFocusStateChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused?.invoke()
                },
                onLongClick = onLongClick,
                onClick = onClick
            )
            .padding(metrics.gapSm),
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
            val safeThumb = thumb
            if (safeThumb != null && !safeThumb.isRecycled) {
                val cachedThumbBitmap = remember(safeThumb) { safeThumb.asImageBitmap() }
                Image(
                    bitmap = cachedThumbBitmap,
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                VectorIcon("VIDEO", palette.accent.copy(alpha = 0.65f), Modifier.size(metrics.iconLg))
            }

            CrystalCardTextScrim(
                modifier = Modifier.fillMaxSize(),
                strength = 0.90f
            )

            // Fade focused play badge in the GPU render layer so rapid D-pad sweeps avoid node mount/unmount churn
            val focusedBadgeAlphaState = animateFloatAsState(
                targetValue = if (isFocused) 1f else 0f,
                animationSpec = tween(durationMillis = 120),
                label = "video_card_play_badge_alpha"
            )
            Box(
                modifier = Modifier
                    .size(metrics.playerControlSize)
                    .graphicsLayer { alpha = focusedBadgeAlphaState.value }
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon("PLAY", Color.Black, Modifier.size(metrics.iconMd))
            }

            Text(
                text = video.formatTag,
                color = Color.White,
                fontFamily = NexusMonoFont,
                fontSize = metrics.microSp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(metrics.gapSm)
                    .clip(RoundedCornerShape(metrics.radiusPill))
                    .background(Color(0xB804080C))
                    .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f))
            )

            if (video.durationMs > 0L) {
                Text(
                    text = formatTime(video.durationMs),
                    color = Color.White,
                    fontFamily = NexusMonoFont,
                    fontSize = metrics.microSp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(metrics.gapSm)
                        .clip(RoundedCornerShape(metrics.radiusPill))
                        .background(Color(0xCC04080C))
                        .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f))
                )
            }
        }

        Text(
            text = video.title,
            color = if (isFocused) Color.White else palette.textPrimary,
            fontFamily = NexusDisplayFont,
            fontSize = metrics.bodySp,
            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = metrics.scaledSp(15f),
            modifier = Modifier
                .heightIn(min = metrics.scaledDp(30f))
                .padding(horizontal = metrics.gapXs)
        )
    }
}

// Empty state card used across Leanback and Classic Video Hub sections
@Composable
internal fun GlassEmptyState(
    palette: NexusPalette,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    actionFocusRequester: FocusRequester? = null,
    actionModifier: Modifier = Modifier,
    onAction: (() -> Unit)? = null
) {
    val metrics = LocalNexusMetrics.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(metrics.radiusXl))
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        palette.accent.copy(alpha = 0.12f),
                        palette.cardSurfaceBase.copy(alpha = 0.56f),
                        palette.bgBottom.copy(alpha = 0.72f)
                    )
                )
            )
            .padding(metrics.scaledDp(26f)),
        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
    ) {
        Text(
            text = title,
            color = palette.textPrimary,
            fontFamily = NexusDisplayFont,
            fontSize = metrics.titleSp,
            fontWeight = FontWeight.Bold
        )
        Text(subtitle, color = palette.textSecondary, fontSize = metrics.bodySp, lineHeight = metrics.scaledSp(18f))
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(metrics.scaledDp(2f)))
            Row(
                modifier = actionModifier
                    .then(if (actionFocusRequester != null) Modifier.focusRequester(actionFocusRequester) else Modifier)
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusPill, onClick = onAction)
                    .padding(horizontal = metrics.scaledDp(18f), vertical = metrics.gapSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
            ) {
                VectorIcon("FOLDER", palette.accent, Modifier.size(metrics.iconMd))
                Text(actionLabel, color = palette.accent, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
