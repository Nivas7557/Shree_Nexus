package tv.shree.nexus.ui.screens

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size as AndroidSize
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.AudioAttributes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import tv.shree.nexus.engine.BrowserVpnManager
import tv.shree.nexus.engine.ExoPlayerPool
import tv.shree.nexus.engine.OnlineSubtitleEngine
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.engine.StreamThumbnailExtractor
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.engine.TimedSubtitleCue
import tv.shree.nexus.engine.VideoPlayerEngine
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.CentralPlayerFlavor
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.DownloadValidity
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusUserAgents
import tv.shree.nexus.model.PendingRecaptureRequest
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.StreamQualityCap
import tv.shree.nexus.model.VideoQualityVariant
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.WatchHistoryItem
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import tv.shree.nexus.ui.components.AiEnhanceVideoView
import tv.shree.nexus.engine.AudioAiEngine
import tv.shree.nexus.engine.AudioEnhancerEffect
import tv.shree.nexus.ui.components.CinemaCommandBar
import tv.shree.nexus.ui.components.CinemaSectionHeader
import tv.shree.nexus.ui.components.KeepScreenOnEffect
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.SavedStreamThumbnailBox
import tv.shree.nexus.ui.components.SharedShreeVpnDialog
import tv.shree.nexus.ui.components.ShreeVpnTriggerPill
import tv.shree.nexus.ui.components.StreamDownloadValiditySheet
import tv.shree.nexus.ui.components.StreamQualityController
import tv.shree.nexus.ui.components.TvActionMenuItem
import tv.shree.nexus.ui.components.TvConfirmDeleteDialog
import tv.shree.nexus.ui.components.TvGlassTextField
import tv.shree.nexus.ui.components.TvItemActionMenuDialog
import tv.shree.nexus.ui.components.TvItemInfoDialog
import tv.shree.nexus.ui.components.TvModalFocusAnchor
import tv.shree.nexus.ui.components.TvRenameItemDialog
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.ShreePlaybackOverlay
import tv.shree.nexus.ui.components.TvDpadDirection
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.rememberTvDpadLayer
import tv.shree.nexus.ui.components.tvDpadPaneLayer
import tv.shree.nexus.ui.components.tvDpadScrollContainer
import tv.shree.nexus.ui.components.tvDpadWorkspaceLayer
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvModalSurface
import tv.shree.nexus.ui.components.tvScrimDismiss
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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

    // Cap local video thumbnail cache tighter on low-RAM Android TV boxes (12 vs 24 bitmaps)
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

// Main Video Player screen: handles unified ExoPlayer playback (with Player Settings & Downloads) and the 4-section media library hub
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
    val scope = rememberCoroutineScope()
    // Single viewport-responsive metrics instance driving playback overlays and the classic video library hub
    val metrics = LocalNexusMetrics.current
    // Collect download & shared ShreeVPN tunnel flows lifecycle-aware so Video Player tracks active relays automatically
    val downloadedRecords by downloadManager.downloads.collectAsStateWithLifecycle()
    val activeDownloads by downloadManager.activeTasks.collectAsStateWithLifecycle()
    val vpnTunnelRevision by BrowserVpnManager.tunnelRevisionFlow.collectAsStateWithLifecycle()
    var showVpnSheet by remember { mutableStateOf(false) }
    var selectedFolder by remember { mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.videoSelectedFolder) }
    var customStreamUrl by remember { mutableStateOf("") }
    var folderVideos by remember { mutableStateOf(tv.shree.nexus.data.WorkspaceSessionCache.videoFolderCache) }
    var isScanning by remember { mutableStateOf(!tv.shree.nexus.data.WorkspaceSessionCache.videoHasScannedOnce) }
    var rescanTrigger by remember { mutableIntStateOf(0) }
    var downloadDialogStream by remember { mutableStateOf<SavedStream?>(null) }
    var listDownloadValidity by remember { mutableStateOf(DownloadValidity.ONE_WEEK) }
    var menuLocalVideo by remember { mutableStateOf<LocalVideoEntry?>(null) }
    var renameLocalVideo by remember { mutableStateOf<LocalVideoEntry?>(null) }
    var infoLocalVideo by remember { mutableStateOf<LocalVideoEntry?>(null) }
    var deleteLocalVideo by remember { mutableStateOf<LocalVideoEntry?>(null) }
    var menuSavedStream by remember { mutableStateOf<SavedStream?>(null) }
    var infoSavedStream by remember { mutableStateOf<SavedStream?>(null) }
    var deleteSavedStream by remember { mutableStateOf<SavedStream?>(null) }
    var menuHistoryItem by remember { mutableStateOf<WatchHistoryItem?>(null) }
    var infoHistoryItem by remember { mutableStateOf<WatchHistoryItem?>(null) }

    val hasAnyHubDialog = showVpnSheet || downloadDialogStream != null ||
        menuLocalVideo != null || renameLocalVideo != null || infoLocalVideo != null || deleteLocalVideo != null ||
        menuSavedStream != null || infoSavedStream != null || deleteSavedStream != null ||
        menuHistoryItem != null || infoHistoryItem != null

    // TV Remote Back dismisses active action/rename/info/delete/download/VPN dialog first, then exits a local folder
    BackHandler(enabled = isScreenActive && activeSession == null && hasAnyHubDialog) {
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
    BackHandler(enabled = isScreenActive && activeSession == null && !hasAnyHubDialog && selectedFolder != null) {
        selectedFolder = null
    }

    // Persist folder selection across tab switches without holding ExoPlayer RAM
    LaunchedEffect(selectedFolder) {
        tv.shree.nexus.data.WorkspaceSessionCache.videoSelectedFolder = selectedFolder
    }

    // Scan device & USB video files asynchronously on Dispatchers.IO (reuse session cache on tab switch unless rescanned!)
    LaunchedEffect(hasStoragePermission, rescanTrigger) {
        val cache = tv.shree.nexus.data.WorkspaceSessionCache
        if (rescanTrigger == 0 && cache.videoHasScannedOnce && (cache.videoFolderCache.isNotEmpty() || !hasStoragePermission)) {
            folderVideos = cache.videoFolderCache
            isScanning = false
            return@LaunchedEffect
        }
        isScanning = folderVideos.isEmpty()
        val scanned = withContext(Dispatchers.IO) {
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
        folderVideos = scanned
        tv.shree.nexus.data.WorkspaceSessionCache.videoFolderCache = scanned
        tv.shree.nexus.data.WorkspaceSessionCache.videoHasScannedOnce = true
        isScanning = false
    }

    // 1. UNIFIED HARDWARE-ACCELERATED CINEMA PLAYBACK WITH REAL-TIME GLSL AI+, STREAM QUALITY, PLAYER SETTINGS & DOWNLOADS
    if (activeSession != null) {
        var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        var speedIdx by remember { mutableIntStateOf(2) }

        // Streaming quality controls apply STRICTLY to active network streams (never local/offline files!)
        val isNetworkStream = activeSession.uri.startsWith("http", ignoreCase = true)
        val isOfflineLocalFile = activeSession.uri.startsWith("file://", ignoreCase = true) ||
            activeSession.uri.startsWith("content://", ignoreCase = true) ||
            activeSession.uri.startsWith("/")
        val isYourTubeSession = activeSession.isYourTube || activeSession.playerFlavor == CentralPlayerFlavor.YOURTUBE
        val isBrowserOrHttpStream = isNetworkStream && !isOfflineLocalFile && !activeSession.isLiveTv

        // Keep source stream URI for watch-progress & offline-copy lookup without exposing Download on local files
        val historyKeyUri = activeSession.sourceStreamUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: activeSession.uri
        // Restrict Download strictly to YourTube and active Browser/HTTP streaming videos
        val canonicalStreamUrl = if (isYourTubeSession || isBrowserOrHttpStream) {
            activeSession.sourceStreamUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: activeSession.uri.takeIf { it.startsWith("http", ignoreCase = true) }
        } else {
            null
        }
        val isDownloadableStream = (isYourTubeSession || isBrowserOrHttpStream) && canonicalStreamUrl != null
        val activeDownload = canonicalStreamUrl?.let { activeDownloads[it] }
        val downloadedRecord = remember(downloadedRecords, historyKeyUri) {
            downloadManager.findOfflineRecord(historyKeyUri)
        }

        // Preserve live playback timestamp across dynamic ExoPlayer rebuilds when user changes buffer/decoder settings
        val livePositionRef = remember(activeSession.uri) {
            mutableLongStateOf(if (settings.autoResumeEnabled) activeSession.resumePositionMs else 0L)
        }
        var watchCountRecorded by remember(activeSession.uri) { mutableStateOf(false) }

        // Experiments Cloud Transcoder Relay: strictly inactive when OFF; active ONLY when enabled + valid URL + non-Auto quality
        val useCloudTranscoder = isNetworkStream &&
            settings.transcoderEnabled &&
            settings.transcoderServerUrl.startsWith("http", ignoreCase = true) &&
            settings.streamQualityCap != StreamQualityCap.AUTO

        val effectiveStreamUri = remember(
            activeSession.uri,
            useCloudTranscoder,
            settings.transcoderServerUrl,
            settings.streamQualityCapId
        ) {
            if (!useCloudTranscoder) {
                activeSession.uri
            } else {
                val base = settings.transcoderServerUrl.trim().trimEnd('/')
                val encodedSrc = runCatching { URLEncoder.encode(activeSession.uri, "UTF-8") }
                    .getOrDefault(activeSession.uri)
                "$base/stream?url=$encodedSrc&q=${settings.streamQualityCap.id}"
            }
        }

        // Detect local 127.0.0.1 Telegram live proxy BEFORE building playerConfigKey so local loopback streams stay undisturbed on VPN toggles
        val isTelegramLiveProxy = remember(effectiveStreamUri) {
            TelegramStreamProxy.isLocalTelegramProxyUrl(effectiveStreamUri)
        }
        val isTelegramProgressiveOnly = remember(effectiveStreamUri) {
            effectiveStreamUri.startsWith("http://127.0.0.1:", ignoreCase = true) &&
                effectiveStreamUri.contains("/tg/p/", ignoreCase = true)
        }
        val isDeadLocalProxy = remember(effectiveStreamUri) {
            TelegramStreamProxy.isDeadLocalProxyUrl(effectiveStreamUri)
        }

        // Only network streams outside localhost Telegram proxies rebuild ExoPlayer DataSource when VPN tunnel route changes
        val activeTunnelRevision = if (isNetworkStream && !isTelegramLiveProxy) vpnTunnelRevision else 0L

        // Include transcoder access token and active VPN tunnel revision so relay/proxy switches re-route ExoPlayer live
        val activeTranscoderToken = if (useCloudTranscoder) settings.transcoderAccessToken else ""
        val playerConfigKey = remember(
            effectiveStreamUri,
            settings.minBufferSec,
            settings.maxBufferSec,
            settings.startBufferMs,
            settings.rebufferMs,
            settings.bufferSizeMb,
            settings.decoderPriorityId,
            activeTranscoderToken,
            activeTunnelRevision
        ) {
            "$effectiveStreamUri|${settings.minBufferSec}|${settings.maxBufferSec}|${settings.startBufferMs}|${settings.rebufferMs}|${settings.bufferSizeMb}|${settings.decoderPriorityId}|$activeTranscoderToken|$activeTunnelRevision"
        }

        var playbackErrorMessage by remember(playerConfigKey) {
            mutableStateOf(
                if (isDeadLocalProxy) {
                    "Local Telegram proxy expired because ShreeSurf was closed. Use Auto Re-Capture to refresh and resume."
                } else {
                    null
                }
            )
        }
        var playerFailureDiagnostic by remember(playerConfigKey) {
            mutableStateOf<BrowserVpnManager.StreamFailureDiagnostic?>(null)
        }

        // Build clean playback session wrapped in RememberObserver so abandoned compositions never leak ExoPlayer codecs
        val builtSessionHolder = remember(playerConfigKey) {
            object : RememberObserver {
                val session = VideoPlayerEngine.createPlaybackSession(
                    context = context,
                    session = activeSession,
                    effectiveStreamUri = effectiveStreamUri,
                    settings = settings,
                    isNetworkStream = isNetworkStream,
                    isTelegramLiveProxy = isTelegramLiveProxy,
                    isTelegramProgressiveOnly = isTelegramProgressiveOnly,
                    isDeadLocalProxy = isDeadLocalProxy,
                    useCloudTranscoder = useCloudTranscoder,
                    initialResumeMs = livePositionRef.longValue
                )
                override fun onRemembered() = Unit
                override fun onForgotten() {
                    // Release ExoPlayer if this composable session leaves composition without re-entering
                    VideoPlayerEngine.releaseSafely(session.player)
                }
                override fun onAbandoned() {
                    // Release ExoPlayer if composition was aborted before committing
                    VideoPlayerEngine.releaseSafely(session.player)
                }
            }
        }
        val builtSession = builtSessionHolder.session
        val exoPlayer = builtSession.player
        val sessionMediaSourceFactory = builtSession.mediaSourceFactory

        // Track currently active resolution variant for multi-resolution streams (e.g. YouTube 4K/2K/1080p/720p/480p/360p/240p/144p)
        var activeQualityVariant by remember(activeSession.uri) {
            mutableStateOf(
                activeSession.qualityVariants.firstOrNull { it.videoUrl == activeSession.uri }
                    ?: activeSession.qualityVariants.firstOrNull()
            )
        }

        fun switchQualityVariant(variant: VideoQualityVariant) {
            if (variant.videoUrl.isBlank()) return
            activeQualityVariant = variant
            livePositionRef.longValue = VideoPlayerEngine.switchQualityVariant(
                player = exoPlayer,
                mediaSourceFactory = sessionMediaSourceFactory,
                variant = variant
            )
        }

        // Checkpoint playback position every 1s in memory (seamless VPN switch resume) and persist history every 5s
        LaunchedEffect(exoPlayer, activeSession.uri) {
            var tickCount = 0
            while (true) {
                delay(1000)
                val posDur = runCatching { exoPlayer.currentPosition to exoPlayer.duration }.getOrNull() ?: break
                val (pos, dur) = posDur
                if (pos > 0L) livePositionRef.longValue = pos
                tickCount++
                if (tickCount % 5 == 0 && pos > 2000L && dur > 0L) {
                    onProgressUpdate(
                        historyKeyUri,
                        activeSession.title,
                        activeSession.format,
                        activeSession.headers,
                        pos,
                        dur,
                        activeSession.originPageUrl,
                        activeSession.telegramSourceUrl
                    )
                    if (!watchCountRecorded && dur > 10_000L && (pos.toFloat() / dur.toFloat()) >= 0.90f) {
                        watchCountRecorded = true
                        downloadManager.recordFullWatch(historyKeyUri)
                    }
                }
            }
        }

        DisposableEffect(playerConfigKey) {
            onDispose {
                onPlaybackTelemetry?.invoke(null, 16, 9, false)
                val posDur = runCatching { exoPlayer.currentPosition to exoPlayer.duration }.getOrNull()
                if (posDur != null) {
                    val (pos, dur) = posDur
                    if (pos > 0L) livePositionRef.longValue = pos
                    if (pos > 2000L && dur > 0L) {
                        onProgressUpdate(
                            historyKeyUri,
                            activeSession.title,
                            activeSession.format,
                            activeSession.headers,
                            pos,
                            dur,
                            activeSession.originPageUrl,
                            activeSession.telegramSourceUrl
                        )
                    }
                }
                VideoPlayerEngine.releaseSafely(exoPlayer)
            }
        }

        // Purge expired downloads and reclaim idle Telegram progressive temp files off the Main Thread on playback exit
        DisposableEffect(activeSession.uri) {
            onDispose {
                val appCtx = context.applicationContext
                val activeUrls = downloadManager.activeTasks.value.keys
                scope.launch(Dispatchers.IO) {
                    downloadManager.purgeExpiredDownloads()
                    TelegramStreamProxy.cleanupIdleCache(appCtx, activeUrls)
                }
            }
        }

        // AspectRatioFrameLayout + Real GPU GLSL AiEnhanceVideoView + Clean Shadow SubtitleView
        var aspectFrameRef by remember { mutableStateOf<AspectRatioFrameLayout?>(null) }
        var aiSurfaceRef by remember { mutableStateOf<AiEnhanceVideoView?>(null) }
        var subtitleViewRef by remember { mutableStateOf<SubtitleView?>(null) }
        var subtitleOffsetMs by remember(playerConfigKey) { mutableLongStateOf(0L) }
        var externalSubtitleCues by remember(playerConfigKey) { mutableStateOf<List<TimedSubtitleCue>>(emptyList()) }
        var externalSubtitleLabel by remember(playerConfigKey) { mutableStateOf<String?>(null) }
        val delayedEmbeddedCues = remember(playerConfigKey) {
            ArrayDeque<Pair<Long, List<androidx.media3.common.text.Cue>>>()
        }
        val subtitleFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pickedUri ->
            if (pickedUri != null) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(pickedUri)?.use { it.readBytes() } ?: ByteArray(0)
                    val cues = OnlineSubtitleEngine.extractSubtitleFromBytes(bytes, pickedUri.lastPathSegment.orEmpty())
                    if (cues.isNotEmpty()) {
                        externalSubtitleCues = cues
                        externalSubtitleLabel = pickedUri.lastPathSegment?.substringAfterLast('/')?.take(32) ?: "Local Subtitle"
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                        Toast.makeText(context, "Loaded ${cues.size} subtitle lines", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "No readable .srt or .vtt cues in file", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    Toast.makeText(context, "Unable to read subtitle file", Toast.LENGTH_SHORT).show()
                }
            }
        }
        var splitCompareEnabled by remember { mutableStateOf(false) }
        var videoIsPlaying by remember { mutableStateOf(true) }
        var videoWidthPx by remember { mutableIntStateOf(16) }
        var videoHeightPx by remember { mutableIntStateOf(9) }
        var videoAudioSessionId by remember { mutableIntStateOf(0) }
        val isLiveTvStreaming by ExoPlayerPool.liveStreamActive.collectAsStateWithLifecycle()

        // Report active Media3 player aspect & playing telemetry to MainActivity for OS PiP controls
        LaunchedEffect(exoPlayer, videoWidthPx, videoHeightPx, videoIsPlaying) {
            onPlaybackTelemetry?.invoke(exoPlayer, videoWidthPx, videoHeightPx, videoIsPlaying)
        }

        // Pause docked In-App Mini Pop-Up cleanly whenever Live TV starts streaming so two audio feeds never collide
        LaunchedEffect(isLiveTvStreaming, isMiniPopupMode, exoPlayer) {
            if (isLiveTvStreaming && isMiniPopupMode) {
                runCatching { exoPlayer.pause() }
            }
        }

        LaunchedEffect(activeSession.uri, activeSession.title, activeSession.playerFlavor) {
            AudioAiEngine.setContextHint(activeSession.playerFlavor, activeSession.title)
        }

        KeepScreenOnEffect(keepOn = videoIsPlaying)
        // Attach native speaker-safe AudioEffect DSP (AI Auto, Pure Hi-Fi, Cinema Surround, Vocal Clarity, Deep Bass Pro, Night Dynamic + Boost dB)
        AudioEnhancerEffect(
            audioSessionId = videoAudioSessionId,
            mode = settings.audioEnhanceMode,
            boostDb = settings.audioBoostDb,
            normalizeLoudness = settings.audioLoudnessNormEnabled
        )

        var liveAutoRetries by remember(playerConfigKey) { mutableIntStateOf(0) }

        DisposableEffect(exoPlayer, aspectFrameRef, aiSurfaceRef, subtitleViewRef, isTelegramLiveProxy) {
            runCatching {
                videoIsPlaying = exoPlayer.isPlaying
                videoAudioSessionId = exoPlayer.audioSessionId
            }
            val listener = object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        videoWidthPx = videoSize.width
                        videoHeightPx = videoSize.height
                        val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                        aspectFrameRef?.setAspectRatio(ratio)
                        aiSurfaceRef?.updateVideoDimensions(videoSize.width, videoSize.height)
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    videoIsPlaying = isPlaying
                    if (isPlaying) {
                        videoAudioSessionId = runCatching { exoPlayer.audioSessionId }.getOrDefault(videoAudioSessionId)
                    }
                }

                override fun onCues(cueGroup: CueGroup) {
                    if (externalSubtitleCues.isNotEmpty()) return
                    if (subtitleOffsetMs > 0L) {
                        val emitAtMs = runCatching { exoPlayer.currentPosition }.getOrDefault(0L) + subtitleOffsetMs
                        delayedEmbeddedCues.addLast(emitAtMs to cueGroup.cues)
                        while (delayedEmbeddedCues.size > 30) delayedEmbeddedCues.removeFirst()
                    } else {
                        subtitleViewRef?.setCues(cueGroup.cues)
                    }
                }

                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    if (audioSessionId > 0) {
                        videoAudioSessionId = audioSessionId
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        playbackErrorMessage = null
                        playerFailureDiagnostic = null
                        videoAudioSessionId = runCatching { exoPlayer.audioSessionId }.getOrDefault(videoAudioSessionId)
                    }
                }

                // Classify playback failures via BrowserVpnManager so relay stalls auto-failover and geo-blocks offer 1-click VPN bypass
                override fun onPlayerError(error: PlaybackException) {
                    val deadProxyNow = TelegramStreamProxy.isDeadLocalProxyUrl(effectiveStreamUri)
                    if (isTelegramLiveProxy && !deadProxyNow && liveAutoRetries < 2) {
                        liveAutoRetries++
                        val resumePos = exoPlayer.currentPosition.coerceAtLeast(livePositionRef.longValue)
                        exoPlayer.prepare()
                        if (!isTelegramProgressiveOnly && resumePos > 3000L) {
                            exoPlayer.seekTo(resumePos)
                        }
                        exoPlayer.playWhenReady = true
                        return
                    }

                    val diag = if (isNetworkStream && !deadProxyNow) {
                        BrowserVpnManager.classifyPlaybackFailure(
                            error = error,
                            vpnEnabled = settings.browserVpnEnabled,
                            activeNode = BrowserVpnManager.activeRelayNode
                        )
                    } else {
                        null
                    }

                    // Auto-rotate stalled VPN relay node on Auto-Country streams before surfacing failure UI
                    if (diag != null &&
                        diag.kind == BrowserVpnManager.StreamFailureKind.PROXY_OR_TUNNEL_ERROR &&
                        settings.browserVpnEnabled &&
                        settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY &&
                        !isTelegramLiveProxy &&
                        liveAutoRetries < 2
                    ) {
                        liveAutoRetries++
                        runCatching { exoPlayer.currentPosition }.getOrNull()?.takeIf { it > 0L }?.let {
                            livePositionRef.longValue = it
                        }
                        val switched = BrowserVpnManager.failoverAndReconnect(context, settings, showToast = false)
                        if (switched != null) {
                            Toast.makeText(
                                context,
                                "Relay stalled — switching to ${switched.flag} ${switched.countryName}...",
                                Toast.LENGTH_SHORT
                            ).show()
                            return
                        }
                    }

                    exoPlayer.stop()
                    playerFailureDiagnostic = diag
                    val detail = error.cause?.message?.take(72) ?: error.errorCodeName
                    playbackErrorMessage = when {
                        isOfflineLocalFile -> "Could not decode or read this local file ($detail)."
                        isTelegramLiveProxy -> "Telegram stream session expired or closed. Tap Auto Re-Capture to refresh."
                        diag != null && diag.kind != BrowserVpnManager.StreamFailureKind.NONE -> diag.detail
                        else -> "Stream link expired or failed to load ($detail)."
                    }
                }
            }
            exoPlayer.addListener(listener)
            onDispose { exoPlayer.removeListener(listener) }
        }

        // Re-bind GPU GLSL surface cleanly whenever ExoPlayer is rebuilt due to live Player Settings changes
        LaunchedEffect(exoPlayer, aiSurfaceRef) {
            aiSurfaceRef?.attachPlayer(exoPlayer)
        }

        // Instant <1ms GPU GLSL shader uniform update for AI+ preset, strength & live Before | After split compare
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

        // Apply streaming quality cap immediately on active adaptive network streams (skip single-track local Telegram proxy)
        LaunchedEffect(exoPlayer, settings.streamQualityCapId, isNetworkStream, isTelegramLiveProxy) {
            if (isNetworkStream && !isTelegramLiveProxy) {
                StreamQualityController.applyQualityCap(exoPlayer, settings.streamQualityCap)
            }
        }

        // Apply live subtitle font scale from Player Settings
        LaunchedEffect(settings.subtitleScale, subtitleViewRef) {
            subtitleViewRef?.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * settings.subtitleScale)
        }

        // Drive external SRT/VTT subtitles or positive-delay embedded subtitles at ~100ms precision
        LaunchedEffect(exoPlayer, subtitleViewRef, externalSubtitleCues, subtitleOffsetMs) {
            if (externalSubtitleCues.isEmpty() && subtitleOffsetMs <= 0L) {
                delayedEmbeddedCues.clear()
                return@LaunchedEffect
            }
            while (true) {
                val pos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
                if (externalSubtitleCues.isNotEmpty()) {
                    val active = OnlineSubtitleEngine.cuesAtPosition(externalSubtitleCues, pos, subtitleOffsetMs)
                    subtitleViewRef?.setCues(OnlineSubtitleEngine.toMedia3Cues(active))
                } else if (subtitleOffsetMs > 0L) {
                    var latestDue: List<androidx.media3.common.text.Cue>? = null
                    while (delayedEmbeddedCues.isNotEmpty() && delayedEmbeddedCues.first().first <= pos) {
                        latestDue = delayedEmbeddedCues.removeFirst().second
                    }
                    if (latestDue != null) {
                        subtitleViewRef?.setCues(latestDue)
                    }
                }
                delay(95L)
            }
        }

        // Sync subtitle bottom clearance when fullscreen, OS PiP, or Mini Pop-Up state toggles without recomposing video
        LaunchedEffect(isFullscreen, isOsPipMode, isMiniPopupMode, subtitleViewRef) {
            val pad = when {
                isOsPipMode || isMiniPopupMode -> 0.08f
                isFullscreen -> 0.27f
                else -> 0.25f
            }
            subtitleViewRef?.setBottomPaddingFraction(pad)
        }

        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            // 1. Isolated Video Surface Layer (completely decoupled from SubtitleView layout & OSD toggles!)
            IsolatedVideoPlaybackSurface(
                player = exoPlayer,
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

            // 2. Independent Subtitle Layer (adjusting subtitle bottom padding NEVER triggers requestLayout on SurfaceView!)
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SubtitleView(ctx).apply {
                        isFocusable = false
                        isFocusableInTouchMode = false
                        setApplyEmbeddedStyles(false)
                        setApplyEmbeddedFontSizes(false)
                        setStyle(
                            CaptionStyleCompat(
                                android.graphics.Color.WHITE,
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                android.graphics.Color.BLACK,
                                null
                            )
                        )
                        setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * settings.subtitleScale)
                        setBottomPaddingFraction(
                            when {
                                isOsPipMode || isMiniPopupMode -> 0.08f
                                isFullscreen -> 0.27f
                                else -> 0.25f
                            }
                        )
                        subtitleViewRef = this
                    }
                }
            )

            // Floating Before | After badge when GPU Split-Screen Compare is enabled (hidden in OS PiP / Mini Pop-Up)
            if (splitCompareEnabled && !isOsPipMode && !isMiniPopupMode) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = metrics.scaledDp(64f)),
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

            if (isMiniPopupMode && !isOsPipMode) {
                MiniPopupPlayerOverlay(
                    player = exoPlayer,
                    title = activeSession.title,
                    isPlaying = videoIsPlaying,
                    hasError = playbackErrorMessage != null,
                    supportsSystemPip = supportsSystemPip,
                    palette = palette,
                    onExpand = onExpandFromMiniPopup,
                    onEnterOsPip = onEnterOsPip,
                    onClose = {
                        exoPlayer.stop()
                        onExitPlayback()
                    }
                )
            } else if (!isOsPipMode) {
                ShreePlaybackOverlay(
                player = exoPlayer,
                title = activeSession.title,
                palette = palette,
                settings = settings,
                isFullscreen = isFullscreen,
                isScreenActive = isScreenActive && playbackErrorMessage == null && !showVpnSheet,
                isLeanbackMode = isLeanbackMode,
                isNetworkStream = isNetworkStream,
                isDownloadableStream = isDownloadableStream,
                activeDownload = activeDownload,
                downloadedRecord = downloadedRecord,
                aspectLabel = when (resizeMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                    else -> "Fit"
                },
                speedLabel = "${speeds[speedIdx]}x",
                splitCompareEnabled = splitCompareEnabled,
                onToggleSplitCompare = { splitCompareEnabled = !splitCompareEnabled },
                onToggleAiEnhance = onToggleAiEnhance,
                onUpdateSettings = onUpdateSettings,
                onStartDownload = { validity ->
                    canonicalStreamUrl?.let { url ->
                        downloadManager.startDownload(
                            sourceUrl = url,
                            title = activeSession.title,
                            format = activeSession.format,
                            headers = activeSession.headers,
                            validity = validity
                        )
                    }
                },
                onCancelDownload = {
                    canonicalStreamUrl?.let { downloadManager.cancelDownload(it) }
                },
                onPauseDownload = {
                    canonicalStreamUrl?.let { downloadManager.pauseDownload(it) }
                },
                onResumeDownload = {
                    canonicalStreamUrl?.let { downloadManager.resumeDownload(it) }
                },
                onUpdateDownloadValidity = { recId, validity ->
                    downloadManager.updateValidity(recId, validity)
                },
                onDeleteDownload = { recId ->
                    downloadManager.deleteDownload(recId)
                },
                subtitleOffsetMs = subtitleOffsetMs,
                externalSubtitleLabel = externalSubtitleLabel,
                onChangeSubtitleOffset = { subtitleOffsetMs = it.coerceIn(-5_000L, 5_000L) },
                onApplyExternalSubtitles = { label, cues ->
                    externalSubtitleCues = cues
                    externalSubtitleLabel = label.takeIf { it.isNotBlank() && cues.isNotEmpty() }
                    if (cues.isNotEmpty()) {
                        runCatching {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                        }
                    } else {
                        subtitleViewRef?.setCues(emptyList())
                    }
                },
                onPickLocalSubtitleFile = {
                    runCatching { subtitleFilePicker.launch(arrayOf("*/*")) }
                },
                onSelectAspect = { label ->
                    resizeMode = when (label.lowercase()) {
                        "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                onSelectSpeed = { targetSpeed ->
                    val found = speeds.indexOfFirst { kotlin.math.abs(it - targetSpeed) < 0.01f }
                    if (found >= 0) speedIdx = found
                    exoPlayer.setPlaybackSpeed(targetSpeed)
                },
                onToggleFullscreen = onToggleFullscreen,
                onStopAndExit = {
                    exoPlayer.stop()
                    onExitPlayback()
                },
                onBackToLibrary = onExitPlayback,
                onOsdVisibilityChanged = { visible ->
                    // Lift subtitles directly on the independent SubtitleView — ZERO VideoPlayerScreen recomposition!
                    val bottomFraction = if (isFullscreen && visible) 0.27f else if (!isFullscreen) 0.25f else 0.08f
                    subtitleViewRef?.setBottomPaddingFraction(bottomFraction)
                },
                qualityVariants = activeSession.qualityVariants,
                activeVariantUrl = activeQualityVariant?.videoUrl ?: activeSession.uri,
                onSelectVariant = if (activeSession.qualityVariants.isNotEmpty()) {
                    { variant -> switchQualityVariant(variant) }
                } else {
                    null
                },
                playerFlavor = activeSession.playerFlavor,
                isYourTube = activeSession.isYourTube,
                isLiveTv = activeSession.isLiveTv,
                supportsSystemPip = supportsSystemPip,
                onEnterOsPip = onEnterOsPip,
                onDockMiniPopup = if (settings.videoMiniPopupEnabled) onDockMiniPopup else null,
                showVpnSheet = showVpnSheet,
                onOpenVpn = if (isNetworkStream) {
                    {
                        // Snapshot exact timestamp before opening VPN so tunnel changes resume seamlessly
                        runCatching { exoPlayer.currentPosition }.getOrNull()?.takeIf { it > 0L }?.let {
                            livePositionRef.longValue = it
                        }
                        showVpnSheet = true
                    }
                } else {
                    null
                }
            )
            }

            // Source-aware playback recovery dialog:
            // - Offline/local files show only Retry & Back (never VPN or Browser Re-Capture)
            // - Direct streams show ShreeVPN & Retry (never Browser Re-Capture unless captured from an HTTP page)
            // - Browser/Telegram web streams additionally surface Auto Re-Capture
            if (!isOsPipMode && !isMiniPopupMode) playbackErrorMessage?.let { errText ->
                val diag = playerFailureDiagnostic
                val offerVpnBypass = isNetworkStream && !isDeadLocalProxy && (diag?.shouldOfferVpnBypass == true || !settings.browserVpnEnabled)
                val canBrowserRecapture = isNetworkStream &&
                    !isOfflineLocalFile &&
                    !activeSession.isYourTube &&
                    (isTelegramLiveProxy || activeSession.originPageUrl.startsWith("http", ignoreCase = true))
                val recaptureOrigin = if (canBrowserRecapture) {
                    activeSession.originPageUrl.ifBlank {
                        if (isTelegramLiveProxy) "https://web.telegram.org/k/" else ""
                    }
                } else {
                    ""
                }
                val errorPrimaryFocus = remember { FocusRequester() }
                val focusRecapture = recaptureOrigin.isNotBlank()
                val focusRetry = !focusRecapture && !isDeadLocalProxy
                val focusBack = !focusRecapture && isDeadLocalProxy

                BackHandler(enabled = isScreenActive && !showVpnSheet) {
                    exoPlayer.stop()
                    onExitPlayback()
                }
                TvModalFocusAnchor(
                    focusRequester = errorPrimaryFocus,
                    enabled = isScreenActive && !showVpnSheet,
                    keys = arrayOf(errText, isDeadLocalProxy, recaptureOrigin, showVpnSheet)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(50f)
                        .background(Color(0xD8050A10))
                        .tvScrimDismiss { },
                    contentAlignment = Alignment.Center
                ) {
                    val errorTokens = LocalNexusTokens.current
                    Column(
                        modifier = Modifier
                            .width(metrics.dialogWidthMedium)
                            .heightIn(max = metrics.dialogMaxHeight)
                            .clip(RoundedCornerShape(errorTokens.radiusXl))
                            .background(palette.glossyCardBrush(true, false))
                            .border(metrics.hairlineWidth, palette.glossyBorderBrush(true, false), RoundedCornerShape(errorTokens.radiusXl))
                            .tvModalSurface(
                                onDismiss = {
                                    exoPlayer.stop()
                                    onExitPlayback()
                                }
                            )
                            .padding(metrics.dialogInnerPad),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(metrics.gapMd)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(metrics.scaledDp(48f))
                                .clip(RoundedCornerShape(metrics.radiusLg))
                                .background(palette.danger.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconLg))
                        }
                        Text(
                            text = when {
                                isOfflineLocalFile -> "Local Video Playback Issue"
                                isTelegramLiveProxy -> "Stream Session Expired"
                                diag != null && diag.kind != BrowserVpnManager.StreamFailureKind.NONE -> diag.headline
                                else -> "Stream Unavailable"
                            },
                            color = palette.textPrimary,
                            fontSize = metrics.titleSp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeSession.title,
                            color = palette.accent,
                            fontSize = metrics.bodySp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = errText,
                            color = palette.textSecondary,
                            fontSize = metrics.bodySp,
                            maxLines = 3
                        )
                        Spacer(Modifier.height(metrics.scaledDp(2f)))
                        // Row 1: Primary Retry / Auto Re-Capture + Back controls
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (recaptureOrigin.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .then(if (focusRecapture) Modifier.focusRequester(errorPrimaryFocus) else Modifier)
                                        .tvGlassFocusable(palette = palette, isSelected = focusRecapture, cornerRadius = metrics.radiusMd) {
                                            exoPlayer.stop()
                                            onRequestRecapture(
                                                PendingRecaptureRequest(
                                                    oldUri = canonicalStreamUrl ?: activeSession.uri,
                                                    title = activeSession.title,
                                                    format = activeSession.format,
                                                    originPageUrl = recaptureOrigin,
                                                    telegramSourceUrl = activeSession.telegramSourceUrl,
                                                    resumePositionMs = livePositionRef.longValue.coerceAtLeast(activeSession.resumePositionMs)
                                                )
                                            )
                                        }
                                        .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    VectorIcon("REFRESH", palette.accent, Modifier.size(metrics.iconSm))
                                    Text(
                                        text = "Auto Re-Capture",
                                        color = palette.textPrimary,
                                        fontSize = metrics.bodySp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (!isDeadLocalProxy) {
                                Row(
                                    modifier = Modifier
                                        .then(if (focusRetry) Modifier.focusRequester(errorPrimaryFocus) else Modifier)
                                        .tvGlassFocusable(palette = palette, isSelected = focusRetry, cornerRadius = metrics.radiusMd) {
                                            playbackErrorMessage = null
                                            playerFailureDiagnostic = null
                                            liveAutoRetries = 0
                                            exoPlayer.prepare()
                                            exoPlayer.playWhenReady = true
                                        }
                                        .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    VectorIcon("PLAY", palette.accent, Modifier.size(metrics.iconSm))
                                    Text("Retry", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .then(if (focusBack) Modifier.focusRequester(errorPrimaryFocus) else Modifier)
                                    .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                                        exoPlayer.stop()
                                        onExitPlayback()
                                    }
                                    .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                            ) {
                                VectorIcon("BACK", palette.textSecondary, Modifier.size(metrics.iconSm))
                                Text("Back", color = palette.textSecondary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        // Row 2: ShreeVPN recovery & country picker directly underneath Retry & Back
                        if (offerVpnBypass) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .testTag("player_error_vpn_bypass_btn")
                                        .tvGlassFocusable(palette = palette, isSelected = settings.browserVpnEnabled, cornerRadius = metrics.radiusMd) {
                                            playbackErrorMessage = null
                                            playerFailureDiagnostic = null
                                            liveAutoRetries = 0
                                            if (settings.browserVpnEnabled && settings.browserVpnMode == BrowserVpnMode.AUTO_COUNTRY) {
                                                val switched = BrowserVpnManager.failoverAndReconnect(context, settings, showToast = false)
                                                if (switched != null) {
                                                    Toast.makeText(
                                                        context,
                                                        "Retrying via ${switched.flag} ${switched.countryName}...",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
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
                                            }
                                        }
                                        .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    VectorIcon("VPN", palette.accent, Modifier.size(metrics.iconSm))
                                    Text(
                                        text = if (settings.browserVpnEnabled) "Switch Relay" else "Bypass w/ ShreeVPN",
                                        color = palette.accent,
                                        fontSize = metrics.bodySp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .testTag("player_error_open_vpn_btn")
                                        .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                                            showVpnSheet = true
                                        }
                                        .padding(horizontal = metrics.padH, vertical = metrics.gapMd),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                                ) {
                                    VectorIcon("SLIDERS", palette.textPrimary, Modifier.size(metrics.iconSm))
                                    Text(
                                        text = "Pick Country",
                                        color = palette.textPrimary,
                                        fontSize = metrics.bodySp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Shared ShreeVPN Command Center dialog accessible directly during Video Player streaming
            if (showVpnSheet) {
                SharedShreeVpnDialog(
                    settings = settings,
                    palette = palette,
                    showSiteRulesTab = false,
                    contextSubtitle = "Video Player Geo-Unlock & Stream Proxy",
                    onUpdateSettings = { updated ->
                        onUpdateSettings(updated)
                        if (playbackErrorMessage != null) {
                            playbackErrorMessage = null
                            playerFailureDiagnostic = null
                        }
                    },
                    onClose = { showVpnSheet = false }
                )
            }
        }
        return
    }

    // 2. VIDEO LIBRARY HUB (Leanback 10-Foot Cinema Hub OR Classic Hub) + Shared Hold-OK Action Dialogs
    Box(modifier = Modifier.fillMaxSize()) {
        if (isLeanbackMode) {
            LeanbackVideoLibraryHub(
                isScreenActive = isScreenActive && !hasAnyHubDialog,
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
                onOpenLocalVideoMenu = { menuLocalVideo = it },
                onOpenSavedStreamMenu = { menuSavedStream = it },
                onOpenHistoryMenu = { menuHistoryItem = it },
                onOpenVpn = { showVpnSheet = true }
            )
        } else {
            // 2B. CLASSIC VIDEO LIBRARY HUB — CENTRALIZED DYNAMIC 2-PANE D-PAD ENGINE (Left Rail <-> Content)
            val classicRailLayer = rememberTvDpadLayer("video_classic_rail")
            val classicContentLayer = rememberTvDpadLayer("video_classic_content")
            val classicFolderGridState = rememberLazyGridState()
            val classicVideoGridState = rememberLazyGridState()
            val classicSavedGridState = rememberLazyGridState()
            val classicHistoryGridState = rememberLazyGridState()
            val folderKeyList = remember(folderVideos) { folderVideos.keys.toList() }
            val activeFolderList = remember(folderVideos, selectedFolder) {
                selectedFolder?.let { folderVideos[it].orEmpty() }.orEmpty()
            }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(metrics.scaledDp(2f))) {
                    val activeFolder = selectedFolder
                    Text(
                        text = if (activeSubSection == VideoSubSection.LOCAL_VIDEOS && activeFolder != null) {
                            activeFolder
                        } else {
                            activeSubSection.label
                        },
                        color = palette.textPrimary,
                        fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
                        fontSize = metrics.heroTitleSp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when (activeSubSection) {
                            VideoSubSection.LOCAL_VIDEOS -> "${folderVideos.size} folders  •  ${folderVideos.values.sumOf { it.size }} videos"
                            VideoSubSection.SAVED_STREAMS -> "${savedStreams.size} captured browser streams"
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
                    // Expose ShreeVPN Pro status pill directly in Classic Video Hub header for network streams
                    ShreeVpnTriggerPill(
                        settings = settings,
                        palette = palette,
                        isActivePanel = showVpnSheet,
                        modifier = Modifier.testTag("video_hub_classic_vpn_btn")
                    ) {
                        showVpnSheet = true
                    }
                    if (activeSubSection == VideoSubSection.LOCAL_VIDEOS && selectedFolder != null) {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                                    selectedFolder = null
                                }
                                .padding(horizontal = metrics.padH, vertical = metrics.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
                        ) {
                            VectorIcon("BACK", palette.accent, Modifier.size(metrics.iconSm))
                            Text("All Folders", color = palette.textPrimary, fontSize = metrics.bodySp, fontWeight = FontWeight.SemiBold)
                        }
                    } else if (activeSubSection == VideoSubSection.RECENT && watchHistory.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusMd) {
                                    onClearWatchHistory()
                                }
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

            when (activeSubSection) {
                VideoSubSection.LOCAL_VIDEOS -> {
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
                        // Dynamically compute responsive folder columns based on active container width
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val folderCols = metrics.gridColumnsFor(
                                availableWidth = maxWidth,
                                targetCardWidth = metrics.scaledDp(200f),
                                minCols = if (maxWidth < metrics.scaledDp(360f)) 1 else 2,
                                maxCols = 4
                            )
                            LazyVerticalGrid(
                                state = classicFolderGridState,
                                columns = GridCells.Fixed(folderCols),
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                contentPadding = PaddingValues(
                                    start = metrics.gapMd,
                                    end = metrics.gapMd,
                                    top = metrics.gapMd,
                                    bottom = metrics.scaledDp(24f)
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .tvDpadScrollContainer(classicFolderGridState, isVertical = true)
                            ) {
                                itemsIndexed(folderKeyList, key = { idx, folder -> "classic_folder_${folder}_$idx" }) { _, folder ->
                                    val list = folderVideos[folder].orEmpty()
                                    val firstVideo = list.firstOrNull()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusLg) {
                                                selectedFolder = folder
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
                            LazyVerticalGrid(
                                state = classicVideoGridState,
                                columns = GridCells.Fixed(videoCols),
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                contentPadding = PaddingValues(
                                    start = metrics.gapMd,
                                    end = metrics.gapMd,
                                    top = metrics.gapMd,
                                    bottom = metrics.scaledDp(24f)
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .tvDpadScrollContainer(classicVideoGridState, isVertical = true)
                            ) {
                                itemsIndexed(activeFolderList, key = { idx, video -> "local_${video.id}_$idx" }) { _, video ->
                                    val savedResume = watchHistory.find { it.uri == video.uri }?.positionMs ?: 0L
                                    VideoThumbnailCard(
                                        video = video,
                                        palette = palette,
                                        modifier = Modifier.fillMaxWidth(),
                                        onLongClick = { menuLocalVideo = video },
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

                VideoSubSection.SAVED_STREAMS -> {
                    if (savedStreams.isEmpty()) {
                        GlassEmptyState(
                            palette = palette,
                            title = "No Saved Streams Yet",
                            subtitle = "Browse in ShreeSurf — when StreamRadar rolls in from the right, tap 'Save' to pin streams here for 1-click cinema playback or offline downloads."
                        )
                    } else {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val streamCols = metrics.gridColumnsFor(
                                availableWidth = maxWidth,
                                targetCardWidth = metrics.scaledDp(220f),
                                minCols = if (maxWidth < metrics.scaledDp(360f)) 1 else 2,
                                maxCols = 4
                            )
                            LazyVerticalGrid(
                                state = classicSavedGridState,
                                columns = GridCells.Fixed(streamCols),
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                contentPadding = PaddingValues(
                                    start = metrics.gapMd,
                                    end = metrics.gapMd,
                                    top = metrics.gapMd,
                                    bottom = metrics.scaledDp(24f)
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .tvDpadScrollContainer(classicSavedGridState, isVertical = true)
                            ) {
                                itemsIndexed(savedStreams, key = { idx, stream -> "saved_${stream.id}_$idx" }) { _, stream ->
                                    val resumeMs = watchHistory.find { it.uri == stream.url }?.positionMs ?: 0L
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
                                        // Main clickable/focusable card body (zero nested focusables inside!)
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    cornerRadius = metrics.radiusMd,
                                                    borderlessWhenIdle = true,
                                                    onLongClick = { menuSavedStream = stream },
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
                                                            .clip(RoundedCornerShape(metrics.radiusSm))
                                                            .background(Color(0xCC000000))
                                                            .border(metrics.hairlineWidth, palette.accent, RoundedCornerShape(metrics.radiusSm))
                                                            .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f))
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
                                                            .clip(RoundedCornerShape(metrics.radiusSm))
                                                            .background(Color(0xCC000000))
                                                            .border(metrics.hairlineWidth, Color(0xFFFFB74D), RoundedCornerShape(metrics.radiusSm))
                                                            .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f))
                                                    ) {
                                                        Text(
                                                            text = "EXPIRED",
                                                            color = Color(0xFFFFB74D),
                                                            fontSize = metrics.microSp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1
                                                        )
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

                                        // Separate sibling action row (clean D-Pad row + 48dp touch targets)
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
                                                            if (dlTask.isPaused) {
                                                                downloadManager.resumeDownload(stream.url)
                                                            } else {
                                                                downloadManager.pauseDownload(stream.url)
                                                            }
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
                                                    ) {
                                                        downloadDialogStream = stream
                                                    }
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
                                                    .tvGlassFocusable(
                                                        palette = palette,
                                                        cornerRadius = metrics.radiusSm,
                                                        borderlessWhenIdle = true
                                                    ) {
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
                }

                VideoSubSection.RECENT -> {
                    if (watchHistory.isEmpty()) {
                        GlassEmptyState(
                            palette = palette,
                            title = "Nothing Watched Yet",
                            subtitle = "Local videos and streams automatically save your position here so you can resume effortlessly."
                        )
                    } else {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val histCols = metrics.gridColumnsFor(
                                availableWidth = maxWidth,
                                targetCardWidth = metrics.scaledDp(220f),
                                minCols = if (maxWidth < metrics.scaledDp(360f)) 1 else 2,
                                maxCols = 4
                            )
                            LazyVerticalGrid(
                                state = classicHistoryGridState,
                                columns = GridCells.Fixed(histCols),
                                horizontalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                verticalArrangement = Arrangement.spacedBy(metrics.gapMd),
                                contentPadding = PaddingValues(
                                    start = metrics.gapMd,
                                    end = metrics.gapMd,
                                    top = metrics.gapMd,
                                    bottom = metrics.scaledDp(24f)
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .tvDpadScrollContainer(classicHistoryGridState, isVertical = true)
                            ) {
                                itemsIndexed(watchHistory, key = { idx, item -> "hist_${item.uri}_$idx" }) { _, item ->
                                    val progress = if (item.durationMs > 0L) {
                                        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                    val isExpiredLocal = TelegramStreamProxy.isDeadLocalProxyUrl(item.uri)
                                    val isHistNetwork = item.uri.startsWith("http", ignoreCase = true)
                                    val isHistYouTube = item.format.equals("YOUTUBE", ignoreCase = true) ||
                                        tv.shree.nexus.engine.SmartTubeBridge.extractYouTubeVideoId(item.originPageUrl) != null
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
                                        // Main clickable/focusable card body (zero nested focusables inside!)
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    cornerRadius = metrics.radiusMd,
                                                    borderlessWhenIdle = true,
                                                    onLongClick = { menuHistoryItem = item },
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
                                                        .background(
                                                            Brush.linearGradient(
                                                                listOf(palette.accent.copy(alpha = 0.22f), Color(0xFF071114))
                                                            )
                                                        ),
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
                                                    Text(
                                                        text = item.format,
                                                        color = Color.Black,
                                                        fontSize = metrics.microSp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1
                                                    )
                                                }
                                                if (isExpiredLocal) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(metrics.gapSm)
                                                            .clip(RoundedCornerShape(metrics.radiusSm))
                                                            .background(Color(0xCC000000))
                                                            .border(metrics.hairlineWidth, Color(0xFFFFB74D), RoundedCornerShape(metrics.radiusSm))
                                                            .padding(horizontal = metrics.gapSm, vertical = metrics.scaledDp(2f))
                                                    ) {
                                                        Text(
                                                            text = "EXPIRED",
                                                            color = Color(0xFFFFB74D),
                                                            fontSize = metrics.microSp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1
                                                        )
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

                                        // Separate sibling action row (clean D-Pad row + 48dp touch targets)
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
                                                        .tvGlassFocusable(
                                                            palette = palette,
                                                            cornerRadius = metrics.radiusSm,
                                                            borderlessWhenIdle = true
                                                        ) {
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
                }

                VideoSubSection.CAST_URL -> {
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
                                    onValueChange = { customStreamUrl = it },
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
            }
        }

        // FLOATING Left Sub-Menu Rail Overlay dissolving gently into the workspace canvas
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
            Spacer(modifier = Modifier.weight(1f))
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
                    VideoSubSection.LOCAL_VIDEOS -> folderVideos.values.sumOf { it.size }
                    VideoSubSection.SAVED_STREAMS -> savedStreams.size
                    VideoSubSection.RECENT -> watchHistory.size
                    VideoSubSection.CAST_URL -> 0
                }
                FloatingRollingSubIcon(
                    section = section,
                    isSelected = activeSubSection == section,
                    count = badgeCount,
                    palette = palette,
                    modifier = Modifier.testTag("video_sub_${section.name.lowercase()}"),
                    onSelect = {
                        onSelectSubSection(section)
                        if (section == VideoSubSection.LOCAL_VIDEOS) selectedFolder = null
                    }
                )
            }
        }

            }
        }

        // Download & Validity Sheet (shared by Leanback & Classic Hubs)
        downloadDialogStream?.let { stream ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(30f)
                    .background(Color(0x4D020706))
                    .tvScrimDismiss { downloadDialogStream = null }
            ) {
                StreamDownloadValiditySheet(
                    title = stream.title,
                    palette = palette,
                    activeDownload = activeDownloads[stream.url],
                    downloadedRecord = downloadManager.findOfflineRecord(stream.url),
                    selectedValidity = listDownloadValidity,
                    onSelectValidity = { listDownloadValidity = it },
                    onStartDownload = {
                        downloadManager.startDownload(
                            sourceUrl = stream.url,
                            title = stream.title,
                            format = stream.format,
                            headers = stream.headers,
                            validity = listDownloadValidity
                        )
                    },
                    onCancelDownload = { downloadManager.cancelDownload(stream.url) },
                    onPauseDownload = { downloadManager.pauseDownload(stream.url) },
                    onResumeDownload = { downloadManager.resumeDownload(stream.url) },
                    onUpdateValidity = { recId, next -> downloadManager.updateValidity(recId, next) },
                    onDeleteDownload = { recId -> downloadManager.deleteDownload(recId) },
                    onClose = { downloadDialogStream = null }
                )
            }
        }
    }

    // Hold-OK Action Menu for Local Videos: Play/Resume, Rename, Video Info, Delete Video
    menuLocalVideo?.let { video ->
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
                    menuLocalVideo = null
                    onPlaySession(
                        ActiveMediaSession(
                            uri = video.uri,
                            title = video.title,
                            format = video.formatTag,
                            resumePositionMs = savedResume
                        )
                    )
                },
                TvActionMenuItem(icon = "EDIT", label = "Rename Video") {
                    menuLocalVideo = null
                    renameLocalVideo = video
                },
                TvActionMenuItem(icon = "INFO", label = "Video Info / Details") {
                    menuLocalVideo = null
                    infoLocalVideo = video
                },
                TvActionMenuItem(icon = "TRASH", label = "Delete Video", isDanger = true) {
                    menuLocalVideo = null
                    deleteLocalVideo = video
                }
            ),
            onDismiss = { menuLocalVideo = null }
        )
    }

    // Rename Local Video Dialog (MediaStore update + File.renameTo fallback)
    renameLocalVideo?.let { video ->
        TvRenameItemDialog(
            title = "Rename Video",
            initialName = video.title,
            palette = palette,
            onConfirmRename = { newName ->
                val safeName = newName.replace("/", "").replace("\\", "").trim()
                renameLocalVideo = null
                if (safeName.isNotEmpty() && safeName != video.title) {
                    // Run MediaStore/filesystem rename on Dispatchers.IO to avoid blocking the UI thread
                    scope.launch(Dispatchers.IO) {
                        var renamed = false
                        runCatching {
                            val values = ContentValues().apply {
                                put(MediaStore.Video.Media.DISPLAY_NAME, safeName)
                            }
                            renamed = context.contentResolver.update(Uri.parse(video.uri), values, null, null) > 0
                        }
                        if (!renamed && video.filePath.isNotBlank()) {
                            runCatching {
                                val src = File(video.filePath)
                                val dst = src.parentFile?.let { File(it, safeName) }
                                if (src.exists() && dst != null && !dst.exists()) {
                                    renamed = src.renameTo(dst)
                                }
                            }
                        }
                        withContext(Dispatchers.Main) {
                            if (renamed) {
                                Toast.makeText(context, "Renamed to $safeName", Toast.LENGTH_SHORT).show()
                                rescanTrigger++
                            } else {
                                Toast.makeText(context, "Could not rename video (check storage permission)", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            },
            onDismiss = { renameLocalVideo = null }
        )
    }

    // Local Video Info Dialog
    infoLocalVideo?.let { video ->
        val dateText = remember(video.dateModifiedSec) {
            if (video.dateModifiedSec > 0L) {
                VideoThumbCache.formatModifiedDate(video.dateModifiedSec * 1000L)
            } else "Unknown"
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
            onDismiss = { infoLocalVideo = null }
        )
    }

    // Delete Local Video Confirmation Dialog (MediaStore delete + File.delete fallback off Main Thread)
    deleteLocalVideo?.let { video ->
        TvConfirmDeleteDialog(
            title = "Delete Video?",
            message = "Permanently delete '${video.title}'${if (video.sizeBytes > 0L) " (${StreamDownloadManager.formatBytes(video.sizeBytes)})" else ""} from device storage?",
            palette = palette,
            confirmLabel = "Delete Video",
            onConfirmDelete = {
                deleteLocalVideo = null
                scope.launch(Dispatchers.IO) {
                    var deleted = false
                    runCatching {
                        deleted = context.contentResolver.delete(Uri.parse(video.uri), null, null) > 0
                    }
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
                            rescanTrigger++
                        } else {
                            Toast.makeText(context, "Could not delete video (allow All Files Access in Settings)", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onDismiss = { deleteLocalVideo = null }
        )
    }

    // Hold-OK Action Menu for Saved Streams: Play, Offline Download/Validity, Info, Delete Saved Stream
    menuSavedStream?.let { stream ->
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
                    menuSavedStream = null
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
                    menuSavedStream = null
                    if (offlineRec != null) listDownloadValidity = offlineRec.validity
                    downloadDialogStream = stream
                },
                TvActionMenuItem(icon = "INFO", label = "Stream Info") {
                    menuSavedStream = null
                    infoSavedStream = stream
                },
                TvActionMenuItem(icon = "TRASH", label = "Delete Saved Stream", isDanger = true) {
                    menuSavedStream = null
                    deleteSavedStream = stream
                }
            ),
            onDismiss = { menuSavedStream = null }
        )
    }

    // Saved Stream Info Dialog
    infoSavedStream?.let { stream ->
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
            onDismiss = { infoSavedStream = null }
        )
    }

    // Delete Saved Stream Confirmation Dialog
    deleteSavedStream?.let { stream ->
        TvConfirmDeleteDialog(
            title = "Delete Saved Stream?",
            message = "Remove '${stream.title}' from your Saved Streams list?",
            palette = palette,
            confirmLabel = "Delete",
            onConfirmDelete = {
                onDeleteSavedStream(stream.id)
                Toast.makeText(context, "Removed '${stream.title}'", Toast.LENGTH_SHORT).show()
                deleteSavedStream = null
            },
            onDismiss = { deleteSavedStream = null }
        )
    }

    // Hold-OK Action Menu for Continue Watching items: Resume, Start Over, Info, Remove
    menuHistoryItem?.let { item ->
        TvItemActionMenuDialog(
            title = item.title,
            subtitle = "Paused at ${formatTime(item.positionMs)} / ${formatTime(item.durationMs)}  •  ${item.format}",
            palette = palette,
            actions = listOf(
                TvActionMenuItem(icon = "PLAY", label = "Resume at ${formatTime(item.positionMs)}", isHighlighted = true) {
                    menuHistoryItem = null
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
                    menuHistoryItem = null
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
                    menuHistoryItem = null
                    infoHistoryItem = item
                },
                TvActionMenuItem(icon = "TRASH", label = "Remove from Continue Watching", isDanger = true) {
                    menuHistoryItem = null
                    onDeleteWatchHistoryItem(item.uri)
                    Toast.makeText(context, "Removed from Continue Watching", Toast.LENGTH_SHORT).show()
                }
            ),
            onDismiss = { menuHistoryItem = null }
        )
    }

    // Continue Watching Info Dialog
    infoHistoryItem?.let { item ->
        TvItemInfoDialog(
            title = "Continue Watching Info",
            infoRows = listOf(
                "Title" to item.title,
                "Format" to item.format,
                "Progress" to "${formatTime(item.positionMs)} / ${formatTime(item.durationMs)}",
                "Source" to item.uri
            ),
            palette = palette,
            onDismiss = { infoHistoryItem = null }
        )
    }

    // Shared ShreeVPN Command Center dialog inside Video Library Hub
    if (showVpnSheet) {
        SharedShreeVpnDialog(
            settings = settings,
            palette = palette,
            showSiteRulesTab = false,
            contextSubtitle = "Video Player Geo-Unlock & Stream Proxy",
            onUpdateSettings = onUpdateSettings,
            onClose = { showVpnSheet = false }
        )
    }
}

// Floating sub-menu icon that smoothly rolls out its label to the right on focus without clipping glow or shifting content
@Composable
private fun FloatingRollingSubIcon(
    section: VideoSubSection,
    isSelected: Boolean,
    count: Int,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit
) {
    // Derive rail icon sizing and label typography dynamically from the active viewport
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
private fun VideoThumbnailCard(
    video: LocalVideoEntry,
    palette: NexusPalette,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onFocused: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    // Scale poster card geometry, badges, and title typography proportionally to viewport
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

            // Bottom cinema vignette for crisp badge legibility
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(vignetteBrush)
            )

            // Focus Play medallion overlay
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .size(metrics.playerControlSize)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("PLAY", Color.Black, Modifier.size(metrics.iconMd))
                }
            }

            Text(
                text = video.formatTag,
                color = Color.White,
                fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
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
                    fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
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
            fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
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

@Composable
private fun GlassEmptyState(
    palette: NexusPalette,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    actionFocusRequester: FocusRequester? = null,
    actionModifier: Modifier = Modifier,
    onAction: (() -> Unit)? = null
) {
    // Bind empty-state card geometry and copy hierarchy to viewport metrics with radial ambient glow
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
            fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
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

// Focused Hero metadata displayed dynamically at the top of the Android TV Leanback Video Hub
@Immutable
private data class LeanbackSpotlightItem(
    val title: String,
    val badge: String,
    val subtitle: String,
    val hint: String,
    val progress: Float? = null
)

// True 10-foot Android TV Leanback Video Hub:
// - Live Hero Spotlight header that updates instantaneously as D-Pad highlights any card
// - Horizontal Leanback swimlanes (Continue Watching, Saved & Offline Streams, Local/USB Folder Shelves)
// - Full D-Pad Left/Right/Up/Down traversal with focus restoration per row + Hold OK for Offline Download!
@Composable
private fun LeanbackVideoLibraryHub(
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
    activeDownloads: Map<String, tv.shree.nexus.engine.ActiveDownloadProgress>,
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
    val tokens = LocalNexusTokens.current

    LazyColumn(
        state = columnState,
        modifier = Modifier
            .fillMaxSize()
            .tvDpadWorkspaceLayer(
                layerId = "video_leanback_hub",
                isScreenActive = isScreenActive
            )
            .tvDpadScrollContainer(columnState, isVertical = true),
        contentPadding = PaddingValues(
            start = metrics.padH,
            end = metrics.padH,
            top = metrics.padV,
            bottom = metrics.pctH(0.08f, min = metrics.scaledDp(28f), max = metrics.scaledDp(52f))
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.gapLg)
    ) {
        // 1. Dynamic Leanback Hero Spotlight Banner (atmospheric gradient bloom + editorial display typography)
        item(key = "leanback_hero") {
            val heroBgBrush = remember(palette) {
                Brush.linearGradient(
                    listOf(
                        palette.cardSurfaceBase.copy(alpha = 0.72f),
                        palette.bgMid.copy(alpha = 0.56f),
                        palette.accent.copy(alpha = 0.20f)
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = metrics.pctH(0.21f, min = metrics.scaledDp(108f), max = metrics.scaledDp(142f)))
                    .clip(RoundedCornerShape(metrics.radiusXl))
                    .background(heroBgBrush)
                    .padding(horizontal = metrics.padH, vertical = metrics.padV)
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
                                        fontFamily = tv.shree.nexus.ui.components.NexusMonoFont,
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
                                // Quick ShreeVPN trigger inside Leanback Hero header for geo-locked streams
                                ShreeVpnTriggerPill(
                                    settings = settings,
                                    palette = palette,
                                    modifier = Modifier.testTag("video_hub_leanback_vpn_btn")
                                ) {
                                    onOpenVpn()
                                }
                            }
                            Text(
                                text = activeSpotlight.title,
                                color = palette.textPrimary,
                                fontFamily = tv.shree.nexus.ui.components.NexusDisplayFont,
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
                        // Permanently reserve proportional progress track slot so rows without resume state never shift page height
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

        // 2. Swimlane: Continue Watching
        if (watchHistory.isNotEmpty()) {
            item(key = "shelf_continue") {
                LeanbackShelfSection(
                    title = "Continue Watching",
                    countLabel = "${watchHistory.size}",
                    palette = palette,
                    headerAction = {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm, borderlessWhenIdle = true) {
                                    onClearWatchHistory()
                                }
                                .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                        ) {
                            VectorIcon("TRASH", palette.danger, Modifier.size(metrics.iconXs))
                            Text("Clear All", color = palette.danger, fontSize = metrics.labelSp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                ) {
                    LazyRow(
                        state = continueRowState,
                        modifier = Modifier.tvDpadScrollContainer(continueRowState, isVertical = false),
                        contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
                    ) {
                        itemsIndexed(watchHistory, key = { idx, item -> "lb_hist_${item.uri}_$idx" }) { _, item ->
                            val frac = if (item.durationMs > 0L) {
                                (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            Column(
                                modifier = Modifier
                                    .width(metrics.shelfCardWidth)
                                    .tvGlassFocusable(
                                        palette = palette,
                                        cornerRadius = metrics.radiusLg,
                                        onFocusStateChanged = { focused ->
                                            if (focused) {
                                                userFocusedSpotlight = LeanbackSpotlightItem(
                                                    title = item.title,
                                                    badge = item.format,
                                                    subtitle = "Paused at ${formatTime(item.positionMs)} / ${formatTime(item.durationMs)}",
                                                    hint = "OK Resume  •  Hold OK for Info / Remove",
                                                    progress = frac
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
        }

        // 3. Swimlane: Saved & Offline Streams
        if (savedStreams.isNotEmpty()) {
            item(key = "shelf_saved_streams") {
                LeanbackShelfSection(
                    title = "Saved & Offline Streams",
                    countLabel = "${savedStreams.size}",
                    palette = palette
                ) {
                    LazyRow(
                        state = savedRowState,
                        modifier = Modifier.tvDpadScrollContainer(savedRowState, isVertical = false),
                        contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
                    ) {
                        itemsIndexed(savedStreams, key = { idx, stream -> "lb_saved_${stream.id}_$idx" }) { _, stream ->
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
                                                userFocusedSpotlight = LeanbackSpotlightItem(
                                                    title = stream.title,
                                                    badge = if (offlineRec != null) "OFFLINE • ${offlineRec.format}" else stream.format,
                                                    subtitle = if (offlineRec != null) {
                                                        "Saved offline (${StreamDownloadManager.formatBytes(offlineRec.fileSizeBytes)}) • ${offlineRec.remainingLabel()}"
                                                    } else {
                                                        stream.url
                                                    },
                                                    hint = "OK Play  •  Hold OK for Download / Info / Delete"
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
                                    Text(
                                        text = "Hold OK = Menu",
                                        color = palette.textMuted,
                                        fontSize = metrics.microSp,
                                        maxLines = 1
                                    )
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
        }

        // 4. Swimlanes: Device & USB Local Video Folders (1 horizontal Leanback shelf per folder!)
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
                    LeanbackShelfSection(
                        title = folderName,
                        countLabel = "${list.size} videos",
                        palette = palette
                    ) {
                        LazyRow(
                            state = folderRowState,
                            modifier = Modifier.tvDpadScrollContainer(folderRowState, isVertical = false),
                            contentPadding = PaddingValues(horizontal = metrics.gapMd, vertical = metrics.gapSm),
                            horizontalArrangement = Arrangement.spacedBy(metrics.gapLg)
                        ) {
                            itemsIndexed(list, key = { idx, video -> "lb_local_${video.id}_$idx" }) { _, video ->
                                val savedResume = watchHistory.find { it.uri == video.uri }?.positionMs ?: 0L
                                VideoThumbnailCard(
                                    video = video,
                                    palette = palette,
                                    modifier = Modifier.width(metrics.shelfCardWidth),
                                    onFocused = {
                                        userFocusedSpotlight = LeanbackSpotlightItem(
                                            title = video.title,
                                            badge = video.formatTag,
                                            subtitle = "$folderName  •  ${if (video.durationMs > 0L) formatTime(video.durationMs) else "Local Video"}",
                                            hint = if (savedResume > 3000L) {
                                                "OK Resume (${formatTime(savedResume)})  •  Hold OK Rename / Info / Delete"
                                            } else {
                                                "OK Play  •  Hold OK Rename / Info / Delete"
                                            }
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
            }
        }

        // 5. Sleek Obsidian Direct Stream URL Command Bar at bottom for TV remote playback
        item(key = "shelf_direct_url") {
            LeanbackShelfSection(
                title = "Play Direct Stream URL",
                countLabel = "HLS • DASH • MKV • MP4",
                palette = palette
            ) {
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
    }
}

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

/**
 * Isolated hardware/GLSL video surface host for VideoPlayerScreen.
 * Decoupled from OSD visibility, timeline ticks, and SubtitleView layout updates so controls
 * appearing or hiding never trigger AndroidView surface churn or frame jitter.
 */
@OptIn(UnstableApi::class)
@Composable
private fun IsolatedVideoPlaybackSurface(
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

/**
 * Compact floating corner Mini Pop-Up Player overlay shown when the user docks a video
 * while browsing ShreeSurf or Live TV (opt-in via Player Settings -> In-App Mini Pop-Up Player).
 */
@Composable
private fun MiniPopupPlayerOverlay(
    player: ExoPlayer,
    title: String,
    isPlaying: Boolean,
    hasError: Boolean,
    supportsSystemPip: Boolean,
    palette: NexusPalette,
    onExpand: () -> Unit,
    onEnterOsPip: () -> Unit,
    onClose: () -> Unit
) {
    val metrics = LocalNexusMetrics.current
    var controlsVisible by remember { mutableStateOf(true) }
    var isMuted by remember(player) {
        mutableStateOf(runCatching { player.volume <= 0.01f }.getOrDefault(false))
    }

    // Auto-hide controls after brief inactivity while video plays cleanly in the corner
    LaunchedEffect(controlsVisible, isPlaying, hasError) {
        if (controlsVisible && isPlaying && !hasError) {
            delay(3200L)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { onExpand() }
                )
            }
    ) {
        AnimatedVisibility(
            visible = controlsVisible || hasError || !isPlaying,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xB8000000), Color(0x30000000), Color(0xCC000000))
                        )
                    )
                    .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs)
            ) {
                // Top bar: Video title + optional System PiP & Close buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                ) {
                    Text(
                        text = if (hasError) "Playback Issue • Tap Expand" else title,
                        color = if (hasError) palette.danger else Color.White,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (supportsSystemPip) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(metrics.controlPillHeight)
                                .testTag("mini_popup_os_pip_btn")
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                    onEnterOsPip()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("PIP", palette.accent, Modifier.size(metrics.iconSm))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(metrics.controlPillHeight)
                            .testTag("mini_popup_close_btn")
                            .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                onClose()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VectorIcon("CLOSE", Color.White, Modifier.size(metrics.iconSm))
                    }
                }

                // Bottom action strip: Expand back to Video Player, Play/Pause, Mute
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("mini_popup_expand_btn")
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = metrics.radiusSm) {
                                onExpand()
                            }
                            .padding(horizontal = metrics.gapSm, vertical = metrics.gapXs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        VectorIcon("FULLSCREEN", palette.accent, Modifier.size(metrics.iconSm))
                        Text(
                            text = "Expand",
                            color = palette.accent,
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(metrics.controlPillHeight)
                                .testTag("mini_popup_play_pause_btn")
                                .tvGlassFocusable(palette = palette, cornerRadius = metrics.radiusSm) {
                                    runCatching {
                                        if (player.isPlaying) player.pause() else player.play()
                                    }
                                    controlsVisible = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(
                                type = if (isPlaying) "PAUSE" else "PLAY",
                                tint = Color.White,
                                modifier = Modifier.size(metrics.iconSm)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(metrics.controlPillHeight)
                                .testTag("mini_popup_mute_btn")
                                .tvGlassFocusable(palette = palette, isSelected = isMuted, cornerRadius = metrics.radiusSm) {
                                    val nextMuted = !isMuted
                                    isMuted = nextMuted
                                    runCatching { player.volume = if (nextMuted) 0f else 1f }
                                    controlsVisible = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon(
                                type = if (isMuted) "MUTE" else "VOLUME",
                                tint = if (isMuted) palette.danger else Color.White,
                                modifier = Modifier.size(metrics.iconSm)
                            )
                        }
                    }
                }
            }
        }
    }
}


