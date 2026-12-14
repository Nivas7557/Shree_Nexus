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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import tv.shree.nexus.engine.ExoPlayerPool
import tv.shree.nexus.engine.StreamDownloadManager
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.engine.VideoPlayerEngine
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.AiEnhanceMode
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
import tv.shree.nexus.engine.AudioEnhancerEffect
import tv.shree.nexus.ui.components.CinemaCommandBar
import tv.shree.nexus.ui.components.CinemaSectionHeader
import tv.shree.nexus.ui.components.KeepScreenOnEffect
import tv.shree.nexus.ui.components.LocalNexusMetrics
import tv.shree.nexus.ui.components.LocalNexusTokens
import tv.shree.nexus.ui.components.NexusPalette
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
import tv.shree.nexus.ui.components.TvChannelRowSpec
import tv.shree.nexus.ui.components.TvWorkspaceEntryFocusEffect
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.rememberTvChannelController
import tv.shree.nexus.ui.components.tvChannelNode
import tv.shree.nexus.ui.components.tvGlassFocusable
import tv.shree.nexus.ui.components.tvLazyFocusMemory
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
    // Collect download flows lifecycle-aware so background app state stops unnecessary recompositions
    val downloadedRecords by downloadManager.downloads.collectAsStateWithLifecycle()
    val activeDownloads by downloadManager.activeTasks.collectAsStateWithLifecycle()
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

    val hasAnyHubDialog = downloadDialogStream != null ||
        menuLocalVideo != null || renameLocalVideo != null || infoLocalVideo != null || deleteLocalVideo != null ||
        menuSavedStream != null || infoSavedStream != null || deleteSavedStream != null ||
        menuHistoryItem != null || infoHistoryItem != null

    // TV Remote Back dismisses active action/rename/info/delete/download dialog first, then exits a local folder
    BackHandler(enabled = isScreenActive && activeSession == null && hasAnyHubDialog) {
        when {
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

        // Resolve original stream URL for download/validity tracking (works even when playing local offline copy)
        val canonicalStreamUrl = activeSession.sourceStreamUrl
            ?: activeSession.uri.takeIf { it.startsWith("http", ignoreCase = true) }
        val isDownloadableStream = canonicalStreamUrl != null
        val activeDownload = canonicalStreamUrl?.let { activeDownloads[it] }
        val downloadedRecord = remember(downloadedRecords, canonicalStreamUrl, activeSession.uri) {
            downloadManager.findOfflineRecord(canonicalStreamUrl ?: activeSession.uri)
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

        // Include transcoder access token in key string so updating token rebuilds player headers reliably
        val activeTranscoderToken = if (useCloudTranscoder) settings.transcoderAccessToken else ""
        val playerConfigKey = remember(
            effectiveStreamUri,
            settings.minBufferSec,
            settings.maxBufferSec,
            settings.startBufferMs,
            settings.rebufferMs,
            settings.bufferSizeMb,
            settings.decoderPriorityId,
            activeTranscoderToken
        ) {
            "$effectiveStreamUri|${settings.minBufferSec}|${settings.maxBufferSec}|${settings.startBufferMs}|${settings.rebufferMs}|${settings.bufferSizeMb}|${settings.decoderPriorityId}|$activeTranscoderToken"
        }

        // Detect local 127.0.0.1 Telegram live proxy:
        // - /tg/r/ = True Range-Seekable (/k/stream/ or blob:) -> Full MKV Cues & random seeking to 20:00/45:00/anywhere!
        // - /tg/p/ = Progressive-Only fallback (/k/d/) -> Disable Cues jump so frame 1 starts immediately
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
        var playbackErrorMessage by remember(playerConfigKey) {
            mutableStateOf(
                if (isDeadLocalProxy) {
                    "Local Telegram proxy expired because ShreeSurf was closed. Use Auto Re-Capture to refresh and resume."
                } else {
                    null
                }
            )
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
                override fun onForgotten() = Unit
                override fun onAbandoned() {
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

        // Periodically checkpoint playback position every 5s and track full-watch completion (>= 90%) for retention cleanup
        LaunchedEffect(exoPlayer, activeSession.uri) {
            while (true) {
                delay(5000)
                val posDur = runCatching { exoPlayer.currentPosition to exoPlayer.duration }.getOrNull() ?: break
                val (pos, dur) = posDur
                if (pos > 0L) livePositionRef.longValue = pos
                if (pos > 2000L && dur > 0L) {
                    onProgressUpdate(
                        canonicalStreamUrl ?: activeSession.uri,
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
                        downloadManager.recordFullWatch(canonicalStreamUrl ?: activeSession.uri)
                    }
                }
            }
        }

        DisposableEffect(playerConfigKey) {
            onDispose {
                val posDur = runCatching { exoPlayer.currentPosition to exoPlayer.duration }.getOrNull()
                if (posDur != null) {
                    val (pos, dur) = posDur
                    if (pos > 0L) livePositionRef.longValue = pos
                    if (pos > 2000L && dur > 0L) {
                        onProgressUpdate(
                            canonicalStreamUrl ?: activeSession.uri,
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
        var splitCompareEnabled by remember { mutableStateOf(false) }
        var videoIsPlaying by remember { mutableStateOf(true) }
        var videoAudioSessionId by remember { mutableIntStateOf(0) }

        KeepScreenOnEffect(keepOn = videoIsPlaying)
        // Attach native Android AudioEffect DSP (Dolby Digital+, Voice Boost, Cinema Bass, Night Loudness + Boost dB)
        AudioEnhancerEffect(
            audioSessionId = videoAudioSessionId,
            mode = settings.audioEnhanceMode,
            boostDb = settings.audioBoostDb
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
                    subtitleViewRef?.setCues(cueGroup.cues)
                }

                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    if (audioSessionId > 0) {
                        videoAudioSessionId = audioSessionId
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        playbackErrorMessage = null
                        videoAudioSessionId = runCatching { exoPlayer.audioSessionId }.getOrDefault(videoAudioSessionId)
                    }
                }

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
                    } else {
                        exoPlayer.stop()
                        val detail = error.cause?.message?.take(72) ?: error.errorCodeName
                        playbackErrorMessage = if (isTelegramLiveProxy) {
                            "Telegram stream session expired or closed. Tap Auto Re-Capture to refresh."
                        } else {
                            "Stream link expired or failed to load ($detail)."
                        }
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

        // Sync subtitle bottom clearance when fullscreen state toggles without recomposing the video surface
        LaunchedEffect(isFullscreen, subtitleViewRef) {
            subtitleViewRef?.setBottomPaddingFraction(if (isFullscreen) 0.27f else 0.25f)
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
                        setBottomPaddingFraction(if (isFullscreen) 0.27f else 0.25f)
                        subtitleViewRef = this
                    }
                }
            )

            // Floating Before | After badge when GPU Split-Screen Compare is enabled
            if (splitCompareEnabled) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 64.dp),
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

            ShreePlaybackOverlay(
                player = exoPlayer,
                title = activeSession.title,
                palette = palette,
                settings = settings,
                isFullscreen = isFullscreen,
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
                onUpdateDownloadValidity = { recId, validity ->
                    downloadManager.updateValidity(recId, validity)
                },
                onDeleteDownload = { recId ->
                    downloadManager.deleteDownload(recId)
                },
                onCycleAspect = {
                    resizeMode = when (resizeMode) {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                onCycleSpeed = {
                    speedIdx = (speedIdx + 1) % speeds.size
                    exoPlayer.setPlaybackSpeed(speeds[speedIdx])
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
                }
            )

            // Non-stuck Stream Expired / Failed Recovery Card (1DM-style Auto Re-Capture, Retry, or Back to Library)
            playbackErrorMessage?.let { errText ->
                val recaptureOrigin = activeSession.originPageUrl.ifBlank {
                    if (isTelegramLiveProxy) "https://web.telegram.org/k/" else ""
                }
                val errorPrimaryFocus = remember { FocusRequester() }
                val focusRecapture = recaptureOrigin.isNotBlank()
                val focusRetry = !focusRecapture && !isDeadLocalProxy
                val focusBack = !focusRecapture && isDeadLocalProxy

                BackHandler(enabled = isScreenActive) {
                    exoPlayer.stop()
                    onExitPlayback()
                }
                TvModalFocusAnchor(
                    focusRequester = errorPrimaryFocus,
                    enabled = isScreenActive,
                    keys = arrayOf(errText, isDeadLocalProxy, recaptureOrigin)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(50f)
                        .background(Color(0xD8050A10))
                        .tvScrimDismiss { },
                    contentAlignment = Alignment.Center
                ) {
                    val errorMetrics = LocalNexusMetrics.current
                    val errorTokens = LocalNexusTokens.current
                    Column(
                        modifier = Modifier
                            .width(errorMetrics.dialogWidthMedium)
                            .heightIn(max = errorMetrics.dialogMaxHeight)
                            .clip(RoundedCornerShape(errorTokens.radiusXl))
                            .background(palette.glossyCardBrush(true, false))
                            .border(1.dp, palette.glossyBorderBrush(true, false), RoundedCornerShape(errorTokens.radiusXl))
                            .tvModalSurface(
                                onDismiss = {
                                    exoPlayer.stop()
                                    onExitPlayback()
                                }
                            )
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.danger.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("REFRESH", palette.accent, Modifier.size(24.dp))
                        }
                        Text(
                            text = if (isTelegramLiveProxy) "Stream Session Expired" else "Stream Unavailable",
                            color = palette.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeSession.title,
                            color = palette.accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = errText,
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 3
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (recaptureOrigin.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .focusRequester(errorPrimaryFocus)
                                        .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 11.dp) {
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
                                        .padding(horizontal = 15.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    VectorIcon("REFRESH", palette.accent, Modifier.size(15.dp))
                                    Text(
                                        text = "Auto Re-Capture",
                                        color = palette.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (!isDeadLocalProxy) {
                                Row(
                                    modifier = Modifier
                                        .then(if (focusRetry) Modifier.focusRequester(errorPrimaryFocus) else Modifier)
                                        .tvGlassFocusable(palette = palette, cornerRadius = 11.dp) {
                                            playbackErrorMessage = null
                                            liveAutoRetries = 0
                                            exoPlayer.prepare()
                                            exoPlayer.playWhenReady = true
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    VectorIcon("PLAY", palette.secondary, Modifier.size(14.dp))
                                    Text("Retry", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .then(if (focusBack) Modifier.focusRequester(errorPrimaryFocus) else Modifier)
                                    .tvGlassFocusable(palette = palette, cornerRadius = 11.dp) {
                                        exoPlayer.stop()
                                        onExitPlayback()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VectorIcon("BACK", palette.textSecondary, Modifier.size(14.dp))
                                Text("Back", color = palette.textSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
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
                palette = palette,
                downloadManager = downloadManager,
                activeDownloads = activeDownloads,
                onCustomUrlChange = { customStreamUrl = it },
                onRequestStoragePermission = onRequestStoragePermission,
                onPlaySession = onPlaySession,
                onClearWatchHistory = onClearWatchHistory,
                onOpenLocalVideoMenu = { menuLocalVideo = it },
                onOpenSavedStreamMenu = { menuSavedStream = it },
                onOpenHistoryMenu = { menuHistoryItem = it }
            )
        } else {
            // 2B. CLASSIC VIDEO LIBRARY HUB — FLOATING ROLLING SUB-MENU + UNIFIED ROW-MAJOR CHANNEL
            val classicChannel = rememberTvChannelController()
            val classicFolderGridState = rememberLazyGridState()
            val classicVideoGridState = rememberLazyGridState()
            val classicSavedListState = rememberLazyListState()
            val classicHistoryListState = rememberLazyListState()
            var classicFolderCols by remember { mutableIntStateOf(3) }
            var classicVideoCols by remember { mutableIntStateOf(3) }
            val folderKeyList = remember(folderVideos) { folderVideos.keys.toList() }
            val activeFolderList = remember(folderVideos, selectedFolder) {
                selectedFolder?.let { folderVideos[it].orEmpty() }.orEmpty()
            }

            TvWorkspaceEntryFocusEffect(
                controller = classicChannel,
                isScreenActive = isScreenActive,
                enabled = !hasAnyHubDialog
            )

            SideEffect {
                val specs = mutableListOf<TvChannelRowSpec>()
                // Row 0: Sub-section switcher icons (4 entries)
                specs += TvChannelRowSpec(rowId = 0, itemCount = VideoSubSection.entries.size, sectionGroup = 0)
                // Row 5: Header action button (All Folders or Clear All)
                val hasHeaderAction = (activeSubSection == VideoSubSection.LOCAL_VIDEOS && selectedFolder != null) ||
                    (activeSubSection == VideoSubSection.RECENT && watchHistory.isNotEmpty())
                if (hasHeaderAction) {
                    specs += TvChannelRowSpec(rowId = 5, itemCount = 1, sectionGroup = 5)
                }
                when (activeSubSection) {
                    VideoSubSection.LOCAL_VIDEOS -> {
                        if (!isScanning && folderVideos.isEmpty() && !hasStoragePermission) {
                            specs += TvChannelRowSpec(rowId = 10, itemCount = 1, sectionGroup = 10)
                        } else if (!isScanning && selectedFolder == null && folderKeyList.isNotEmpty()) {
                            val cols = classicFolderCols.coerceAtLeast(1)
                            val rowCount = (folderKeyList.size + cols - 1) / cols
                            for (r in 0 until rowCount) {
                                val itemsInRow = minOf(cols, folderKeyList.size - r * cols)
                                specs += TvChannelRowSpec(rowId = 100 + r, itemCount = itemsInRow, sectionGroup = 100)
                            }
                        } else if (!isScanning && selectedFolder != null && activeFolderList.isNotEmpty()) {
                            val cols = classicVideoCols.coerceAtLeast(1)
                            val rowCount = (activeFolderList.size + cols - 1) / cols
                            for (r in 0 until rowCount) {
                                val itemsInRow = minOf(cols, activeFolderList.size - r * cols)
                                specs += TvChannelRowSpec(rowId = 200 + r, itemCount = itemsInRow, sectionGroup = 200)
                            }
                        }
                    }
                    VideoSubSection.SAVED_STREAMS -> {
                        savedStreams.forEachIndexed { idx, stream ->
                            val offlineRec = downloadManager.findOfflineRecord(stream.url)
                            val canRefresh = offlineRec == null && (
                                stream.originPageUrl.isNotBlank() || TelegramStreamProxy.isLocalTelegramProxyUrl(stream.url)
                            )
                            specs += TvChannelRowSpec(
                                rowId = 300 + idx,
                                itemCount = if (canRefresh) 4 else 3,
                                sectionGroup = 300 + idx
                            )
                        }
                    }
                    VideoSubSection.RECENT -> {
                        watchHistory.forEachIndexed { idx, item ->
                            val isExpiredLocal = TelegramStreamProxy.isDeadLocalProxyUrl(item.uri)
                            val hasRefresh = isExpiredLocal || item.originPageUrl.isNotBlank()
                            specs += TvChannelRowSpec(
                                rowId = 400 + idx,
                                itemCount = if (hasRefresh) 3 else 2,
                                sectionGroup = 400 + idx
                            )
                        }
                    }
                    VideoSubSection.CAST_URL -> {
                        specs += TvChannelRowSpec(rowId = 500, itemCount = 2, sectionGroup = 500)
                        specs += TvChannelRowSpec(rowId = 501, itemCount = 1, sectionGroup = 501)
                    }
                }
                classicChannel.setRowSpecs(
                    specs = specs,
                    onScrollToRow = { targetRowId, targetCol ->
                        when {
                            targetRowId in 100..199 -> {
                                val idx = ((targetRowId - 100) * classicFolderCols.coerceAtLeast(1) + targetCol)
                                    .coerceIn(0, (folderKeyList.size - 1).coerceAtLeast(0))
                                if (classicFolderGridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                    classicFolderGridState.scrollToItem(idx)
                                }
                            }
                            targetRowId in 200..299 -> {
                                val idx = ((targetRowId - 200) * classicVideoCols.coerceAtLeast(1) + targetCol)
                                    .coerceIn(0, (activeFolderList.size - 1).coerceAtLeast(0))
                                if (classicVideoGridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                    classicVideoGridState.scrollToItem(idx)
                                }
                            }
                            targetRowId in 300..399 -> {
                                val idx = (targetRowId - 300).coerceIn(0, (savedStreams.size - 1).coerceAtLeast(0))
                                if (classicSavedListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                    classicSavedListState.scrollToItem(idx)
                                }
                            }
                            targetRowId in 400..499 -> {
                                val idx = (targetRowId - 400).coerceIn(0, (watchHistory.size - 1).coerceAtLeast(0))
                                if (classicHistoryListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                    classicHistoryListState.scrollToItem(idx)
                                }
                            }
                        }
                    }
                )
            }

            Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 66.dp, end = 20.dp, top = 18.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val activeFolder = selectedFolder
                    Text(
                        text = if (activeSubSection == VideoSubSection.LOCAL_VIDEOS && activeFolder != null) {
                            activeFolder
                        } else {
                            activeSubSection.label
                        },
                        color = palette.textPrimary,
                        fontSize = 21.sp,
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
                        fontSize = 12.sp
                    )
                }

                if (activeSubSection == VideoSubSection.LOCAL_VIDEOS && selectedFolder != null) {
                    Row(
                        modifier = Modifier
                            .tvChannelNode(classicChannel, rowId = 5, colIndex = 0)
                            .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) {
                                selectedFolder = null
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("BACK", palette.accent, Modifier.size(14.dp))
                        Text("All Folders", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else if (activeSubSection == VideoSubSection.RECENT && watchHistory.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .tvChannelNode(classicChannel, rowId = 5, colIndex = 0)
                            .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) {
                                onClearWatchHistory()
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("TRASH", palette.danger, Modifier.size(14.dp))
                        Text("Clear All", color = palette.danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                            actionModifier = if (!hasStoragePermission) Modifier.tvChannelNode(classicChannel, rowId = 10, colIndex = 0) else Modifier,
                            onAction = if (!hasStoragePermission) onRequestStoragePermission else null
                        )
                    } else if (selectedFolder == null) {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val gridMetrics = LocalNexusMetrics.current
                            val folderCols = gridMetrics.gridColumnsFor(maxWidth, targetCardWidth = 200.dp, minCols = 2, maxCols = 4)
                            SideEffect { classicFolderCols = folderCols }
                            LazyVerticalGrid(
                                state = classicFolderGridState,
                                columns = GridCells.Fixed(folderCols),
                                horizontalArrangement = Arrangement.spacedBy(gridMetrics.gapMd),
                                verticalArrangement = Arrangement.spacedBy(gridMetrics.gapMd),
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .tvLazyFocusMemory()
                            ) {
                                itemsIndexed(folderKeyList, key = { _, folder -> "classic_folder_$folder" }) { folderIdx, folder ->
                                    val list = folderVideos[folder].orEmpty()
                                    val firstVideo = list.firstOrNull()
                                    val r = folderIdx / folderCols.coerceAtLeast(1)
                                    val c = folderIdx % folderCols.coerceAtLeast(1)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvChannelNode(classicChannel, rowId = 100 + r, colIndex = c)
                                            .tvGlassFocusable(palette = palette, cornerRadius = 14.dp) {
                                                selectedFolder = folder
                                            }
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(palette.accent.copy(alpha = 0.16f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                VectorIcon("FOLDER", palette.accent, Modifier.size(20.dp))
                                            }
                                            Text(
                                                text = "${list.size} items",
                                                color = palette.accent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Text(
                                            text = folder,
                                            color = palette.textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (firstVideo != null) {
                                            Text(
                                                text = firstVideo.title,
                                                color = palette.textMuted,
                                                fontSize = 11.sp,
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
                            val gridMetrics = LocalNexusMetrics.current
                            val videoCols = gridMetrics.gridColumnsFor(maxWidth, targetCardWidth = 205.dp, minCols = 2, maxCols = 4)
                            SideEffect { classicVideoCols = videoCols }
                            LazyVerticalGrid(
                                state = classicVideoGridState,
                                columns = GridCells.Fixed(videoCols),
                                horizontalArrangement = Arrangement.spacedBy(gridMetrics.gapMd),
                                verticalArrangement = Arrangement.spacedBy(gridMetrics.gapMd),
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .tvLazyFocusMemory()
                            ) {
                                itemsIndexed(activeFolderList, key = { _, video -> "local_${video.id}" }) { vidIdx, video ->
                                    val savedResume = watchHistory.find { it.uri == video.uri }?.positionMs ?: 0L
                                    val r = vidIdx / videoCols.coerceAtLeast(1)
                                    val c = vidIdx % videoCols.coerceAtLeast(1)
                                    VideoThumbnailCard(
                                        video = video,
                                        palette = palette,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvChannelNode(classicChannel, rowId = 200 + r, colIndex = c),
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
                        LazyColumn(
                            state = classicSavedListState,
                            modifier = Modifier.tvLazyFocusMemory(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(savedStreams, key = { _, stream -> "saved_${stream.id}" }) { streamIdx, stream ->
                                val resumeMs = watchHistory.find { it.uri == stream.url }?.positionMs ?: 0L
                                val offlineRec = downloadManager.findOfflineRecord(stream.url)
                                val dlTask = activeDownloads[stream.url]
                                val isExpiredLocal = offlineRec == null && TelegramStreamProxy.isDeadLocalProxyUrl(stream.url)
                                val canRefresh = offlineRec == null && (
                                    stream.originPageUrl.isNotBlank() || TelegramStreamProxy.isLocalTelegramProxyUrl(stream.url)
                                )
                                val rowId = 300 + streamIdx
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(palette.glossyCardBrush(false, false))
                                        .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(13.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .tvChannelNode(classicChannel, rowId = rowId, colIndex = 0)
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    cornerRadius = 10.dp,
                                                    borderlessWhenIdle = true,
                                                    onLongClick = { menuSavedStream = stream }
                                                ) {
                                                    // Play instant offline copy if saved & valid, otherwise stream live with auth headers
                                                    val playUri = offlineRec?.let { Uri.fromFile(File(it.localFilePath)).toString() } ?: stream.url
                                                    onPlaySession(
                                                        ActiveMediaSession(
                                                            uri = playUri,
                                                            title = stream.title,
                                                            format = offlineRec?.format ?: stream.format,
                                                            headers = stream.headers,
                                                            resumePositionMs = resumeMs,
                                                            sourceStreamUrl = stream.url,
                                                            originPageUrl = stream.originPageUrl,
                                                            telegramSourceUrl = stream.telegramSourceUrl
                                                        )
                                                    )
                                                }
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(
                                                        (if (offlineRec != null) palette.accent else palette.secondary).copy(alpha = 0.16f)
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                VectorIcon("PLAY", if (offlineRec != null) palette.accent else palette.secondary, Modifier.size(16.dp))
                                            }
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                                ) {
                                                    Text(
                                                        text = stream.title,
                                                        color = palette.textPrimary,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    Text(
                                                        text = stream.format,
                                                        color = Color.Black,
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier
                                                            .background(palette.accent, RoundedCornerShape(5.dp))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                    if (offlineRec != null) {
                                                        Text(
                                                            text = "OFFLINE • ${offlineRec.remainingLabel()}",
                                                            color = palette.accent,
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier
                                                                .background(palette.accent.copy(alpha = 0.16f), RoundedCornerShape(5.dp))
                                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    } else if (isExpiredLocal) {
                                                        Text(
                                                            text = "EXPIRED",
                                                            color = Color(0xFFFFB74D),
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier
                                                                .background(Color(0x28FFB74D), RoundedCornerShape(5.dp))
                                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = when {
                                                        offlineRec != null -> "Saved locally (${StreamDownloadManager.formatBytes(offlineRec.fileSizeBytes)}) • Zero-buffer playback"
                                                        isExpiredLocal -> "Tap Refresh icon to auto re-capture in ShreeSurf"
                                                        else -> stream.url
                                                    },
                                                    color = palette.textMuted,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        // 1DM-Style Refresh / Re-Capture Button
                                        if (canRefresh) {
                                            Box(
                                                modifier = Modifier
                                                    .tvChannelNode(classicChannel, rowId = rowId, colIndex = 1)
                                                    .tvGlassFocusable(
                                                        palette = palette,
                                                        isSelected = isExpiredLocal,
                                                        cornerRadius = 8.dp,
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
                                                    .padding(8.dp)
                                            ) {
                                                VectorIcon(
                                                    type = "REFRESH",
                                                    tint = if (isExpiredLocal) Color(0xFFFFB74D) else palette.secondary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        // Download / Manage Offline Validity Button
                                        val dlCol = if (canRefresh) 2 else 1
                                        Box(
                                            modifier = Modifier
                                                .tvChannelNode(classicChannel, rowId = rowId, colIndex = dlCol)
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    isSelected = offlineRec != null || (dlTask != null && dlTask.errorMessage == null),
                                                    cornerRadius = 8.dp,
                                                    borderlessWhenIdle = offlineRec == null
                                                ) {
                                                    downloadDialogStream = stream
                                                }
                                                .padding(8.dp)
                                        ) {
                                            VectorIcon(
                                                type = if (offlineRec != null) "CHECK" else "DOWNLOAD",
                                                tint = palette.accent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .tvChannelNode(classicChannel, rowId = rowId, colIndex = dlCol + 1)
                                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                                    onDeleteSavedStream(stream.id)
                                                }
                                                .padding(8.dp)
                                        ) {
                                            VectorIcon("TRASH", palette.danger, Modifier.size(16.dp))
                                        }
                                    }

                                    // Inline live download progress bar when downloading from Saved Streams
                                    if (dlTask != null && dlTask.errorMessage == null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            LinearProgressIndicator(
                                                progress = { dlTask.fraction.coerceIn(0f, 1f) },
                                                color = palette.accent,
                                                trackColor = Color(0x22FFFFFF),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                            )
                                            Text(
                                                text = "${(dlTask.fraction * 100f).roundToInt()}% • ${StreamDownloadManager.formatBytes(dlTask.speedBytesPerSec)}/s",
                                                color = palette.accent,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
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
                        LazyColumn(
                            state = classicHistoryListState,
                            modifier = Modifier.tvLazyFocusMemory(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(watchHistory, key = { _, item -> "hist_${item.uri}" }) { histIdx, item ->
                                val progress = if (item.durationMs > 0L) {
                                    (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                val isExpiredLocal = TelegramStreamProxy.isDeadLocalProxyUrl(item.uri)
                                val histRowId = 400 + histIdx
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(palette.glossyCardBrush(false, false))
                                        .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(13.dp))
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .tvChannelNode(classicChannel, rowId = histRowId, colIndex = 0)
                                            .tvGlassFocusable(
                                                palette = palette,
                                                cornerRadius = 10.dp,
                                                borderlessWhenIdle = true,
                                                onLongClick = { menuHistoryItem = item }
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
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = item.title,
                                                    color = palette.textPrimary,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (isExpiredLocal) {
                                                    Text(
                                                        text = "EXPIRED",
                                                        color = Color(0xFFFFB74D),
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier
                                                            .background(Color(0x28FFB74D), RoundedCornerShape(5.dp))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = "Resume ${formatTime(item.positionMs)}",
                                                color = palette.accent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { progress },
                                            color = palette.accent,
                                            trackColor = Color(0x22FFFFFF),
                                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                                        )
                                    }
                                    val hasHistRefresh = isExpiredLocal || item.originPageUrl.isNotBlank()
                                    if (hasHistRefresh) {
                                        Box(
                                            modifier = Modifier
                                                .tvChannelNode(classicChannel, rowId = histRowId, colIndex = 1)
                                                .tvGlassFocusable(
                                                    palette = palette,
                                                    isSelected = isExpiredLocal,
                                                    cornerRadius = 8.dp,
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
                                                .padding(9.dp)
                                        ) {
                                            VectorIcon(
                                                type = "REFRESH",
                                                tint = if (isExpiredLocal) Color(0xFFFFB74D) else palette.secondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvChannelNode(classicChannel, rowId = histRowId, colIndex = if (hasHistRefresh) 2 else 1)
                                            .tvGlassFocusable(
                                                palette = palette,
                                                cornerRadius = 8.dp,
                                                borderlessWhenIdle = true
                                            ) {
                                                onDeleteWatchHistoryItem(item.uri)
                                            }
                                            .padding(9.dp)
                                    ) {
                                        VectorIcon("TRASH", palette.danger, Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                VideoSubSection.CAST_URL -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.glossyCardBrush(false, false))
                            .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(16.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            "Direct Stream URL (HLS / DASH / MKV / MP4)",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TvGlassTextField(
                                value = customStreamUrl,
                                onValueChange = { customStreamUrl = it },
                                placeholder = "Paste .m3u8, .mpd, or direct video link...",
                                palette = palette,
                                fontSize = 13.sp,
                                cornerRadius = 10.dp,
                                horizontalPadding = 14.dp,
                                verticalPadding = 11.dp,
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
                                modifier = Modifier.weight(1f),
                                focusModifier = Modifier.tvChannelNode(classicChannel, rowId = 500, colIndex = 0)
                            )
                            Row(
                                modifier = Modifier
                                    .tvChannelNode(classicChannel, rowId = 500, colIndex = 1)
                                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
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
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VectorIcon("PLAY", palette.accent, Modifier.size(14.dp))
                                Text("Play", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.75.dp)
                                .background(palette.glassHairline)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Wireless TV Cast", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("Open Android system cast receiver settings", color = palette.textSecondary, fontSize = 12.sp)
                            }
                            Row(
                                modifier = Modifier
                                    .tvChannelNode(classicChannel, rowId = 501, colIndex = 0)
                                    .tvGlassFocusable(palette = palette, cornerRadius = 10.dp) {
                                        runCatching { context.startActivity(Intent("android.settings.CAST_SETTINGS")) }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                VectorIcon("CAST", palette.accent, Modifier.size(15.dp))
                                Text("Cast Settings", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        // FLOATING Left Sub-Menu Rail Overlay (Zero right-side resizing)
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(56.dp)
                .background(Color(0x28000000))
                .align(Alignment.CenterStart)
        )
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .zIndex(20f)
                .padding(start = 8.dp, top = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VideoSubSection.entries.forEachIndexed { secIdx, section ->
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
                    modifier = Modifier.tvChannelNode(classicChannel, rowId = 0, colIndex = secIdx),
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
                            originPageUrl = stream.originPageUrl,
                            telegramSourceUrl = stream.telegramSourceUrl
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
}

// Floating sub-menu icon that smoothly rolls out its label to the right on focus without resizing content
@Composable
private fun FloatingRollingSubIcon(
    section: VideoSubSection,
    isSelected: Boolean,
    count: Int,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isFocused) palette.cardSurfaceBase.copy(alpha = 0.96f) else Color.Transparent,
                RoundedCornerShape(12.dp)
            )
            .tvGlassFocusable(
                palette = palette,
                isSelected = isSelected,
                cornerRadius = 12.dp,
                borderlessWhenIdle = !isSelected,
                onFocusStateChanged = { isFocused = it },
                onClick = onSelect
            )
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VectorIcon(
            type = section.iconType,
            tint = if (isFocused || isSelected) palette.accent else palette.textSecondary,
            modifier = Modifier.size(19.dp)
        )
        AnimatedVisibility(
            visible = isFocused,
            enter = expandHorizontally(animationSpec = tween(210)) + fadeIn(tween(160)),
            exit = shrinkHorizontally(animationSpec = tween(170)) + fadeOut(tween(120))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 10.dp, end = 4.dp)
            ) {
                Text(
                    text = section.label,
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (count > 0) {
                    Text(
                        text = count.toString(),
                        color = Color.Black,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(palette.accent, RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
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
                cornerRadius = 15.dp,
                onFocusStateChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused?.invoke()
                },
                onLongClick = onLongClick,
                onClick = onClick
            )
            .padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(11.dp))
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
                VectorIcon("VIDEO", palette.accent.copy(alpha = 0.65f), Modifier.size(30.dp))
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
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center
                ) {
                    VectorIcon("PLAY", Color.Black, Modifier.size(16.dp))
                }
            }

            Text(
                text = video.formatTag,
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xB804080C))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )

            if (video.durationMs > 0L) {
                Text(
                    text = formatTime(video.durationMs),
                    color = Color.White,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC04080C))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Text(
            text = video.title,
            color = if (isFocused) Color.White else palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 15.sp,
            modifier = Modifier
                .heightIn(min = 30.dp)
                .padding(horizontal = 4.dp)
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.cardSurfaceBase.copy(alpha = 0.86f))
            .border(0.85.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(18.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = palette.textSecondary, fontSize = 12.5.sp, lineHeight = 18.sp)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = actionModifier
                    .then(if (actionFocusRequester != null) Modifier.focusRequester(actionFocusRequester) else Modifier)
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp, onClick = onAction)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VectorIcon("FOLDER", palette.accent, Modifier.size(16.dp))
                Text(actionLabel, color = palette.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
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
    palette: NexusPalette,
    downloadManager: StreamDownloadManager,
    activeDownloads: Map<String, tv.shree.nexus.engine.ActiveDownloadProgress>,
    onCustomUrlChange: (String) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onClearWatchHistory: () -> Unit,
    onOpenLocalVideoMenu: (LocalVideoEntry) -> Unit,
    onOpenSavedStreamMenu: (SavedStream) -> Unit,
    onOpenHistoryMenu: (WatchHistoryItem) -> Unit
) {
    val channel = rememberTvChannelController()
    val columnState = rememberLazyListState()
    val continueRowState = rememberLazyListState()
    val savedRowState = rememberLazyListState()
    val folderEntries = remember(folderVideos) { folderVideos.entries.toList() }
    val folderRowStates = remember { mutableMapOf<String, LazyListState>() }

    TvWorkspaceEntryFocusEffect(
        controller = channel,
        isScreenActive = isScreenActive
    )

    // Register every Leanback swimlane with vertical + horizontal lazy scroll-ahead so 1 single Down/Right ALWAYS moves on click 1
    SideEffect {
        val specs = mutableListOf<TvChannelRowSpec>()
        val rowToColumnIndex = mutableMapOf<Int, Int>()
        var nextLazyIndex = 1 // index 0 = leanback_hero

        if (watchHistory.isNotEmpty()) {
            val lazyIdx = nextLazyIndex++
            rowToColumnIndex[10] = lazyIdx
            specs += TvChannelRowSpec(
                rowId = 10,
                itemCount = watchHistory.size + 1, // cards 0..size-1 + Clear All button at index size
                sectionGroup = 10,
                scrollToItem = { col ->
                    if (col < watchHistory.size && continueRowState.layoutInfo.visibleItemsInfo.none { it.index == col }) {
                        continueRowState.scrollToItem(col)
                    }
                }
            )
        }
        if (savedStreams.isNotEmpty()) {
            val lazyIdx = nextLazyIndex++
            rowToColumnIndex[20] = lazyIdx
            specs += TvChannelRowSpec(
                rowId = 20,
                itemCount = savedStreams.size,
                sectionGroup = 20,
                scrollToItem = { col ->
                    if (savedRowState.layoutInfo.visibleItemsInfo.none { it.index == col }) {
                        savedRowState.scrollToItem(col)
                    }
                }
            )
        }
        if (isScanning) {
            nextLazyIndex++ // scanning_state (non-focusable)
        } else if (folderEntries.isEmpty()) {
            val lazyIdx = nextLazyIndex++
            if (!hasStoragePermission) {
                rowToColumnIndex[800] = lazyIdx
                specs += TvChannelRowSpec(rowId = 800, itemCount = 1, sectionGroup = 800)
            }
        } else {
            folderEntries.forEachIndexed { folderIdx, (folderName, list) ->
                val lazyIdx = nextLazyIndex++
                val rowId = 100 + folderIdx
                rowToColumnIndex[rowId] = lazyIdx
                val rowState = folderRowStates.getOrPut(folderName) { LazyListState() }
                specs += TvChannelRowSpec(
                    rowId = rowId,
                    itemCount = list.size,
                    sectionGroup = rowId,
                    scrollToItem = { col ->
                        if (rowState.layoutInfo.visibleItemsInfo.none { it.index == col }) {
                            rowState.scrollToItem(col)
                        }
                    }
                )
            }
        }
        val directUrlLazyIdx = nextLazyIndex
        rowToColumnIndex[900] = directUrlLazyIdx
        specs += TvChannelRowSpec(rowId = 900, itemCount = 2, sectionGroup = 900)

        channel.setRowSpecs(
            specs = specs,
            onScrollToRow = { targetRowId, _ ->
                val colIdx = rowToColumnIndex[targetRowId] ?: return@setRowSpecs
                if (columnState.layoutInfo.visibleItemsInfo.none { it.index == colIdx }) {
                    columnState.scrollToItem(colIdx)
                }
            }
        )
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
    val hubMetrics = LocalNexusMetrics.current

    LazyColumn(
        state = columnState,
        modifier = Modifier
            .fillMaxSize()
            .tvLazyFocusMemory(),
        contentPadding = PaddingValues(start = hubMetrics.padH, end = hubMetrics.padH, top = hubMetrics.padV, bottom = 44.dp),
        verticalArrangement = Arrangement.spacedBy(hubMetrics.gapLg)
    ) {
        // 1. Dynamic Leanback Hero Spotlight Banner (fixed height prevents layout jump when focus moves between rows with/without resume progress)
        item(key = "leanback_hero") {
            val heroBgBrush = remember(palette) {
                Brush.linearGradient(
                    listOf(
                        palette.cardSurfaceBase.copy(alpha = 0.94f),
                        palette.bgMid.copy(alpha = 0.92f),
                        palette.accent.copy(alpha = 0.14f)
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(122.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(heroBgBrush)
                    .border(1.dp, palette.glossyBorderBrush(focused = false, selected = true), RoundedCornerShape(18.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp)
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
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = activeSpotlight.badge,
                                    color = Color.Black,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.accent)
                                        .padding(horizontal = 8.dp, vertical = 2.5.dp)
                                )
                                Text(
                                    text = activeSpotlight.hint,
                                    color = palette.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = activeSpotlight.title,
                                color = palette.textPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeSpotlight.subtitle,
                                color = palette.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        // Permanently reserve 4.dp progress track slot so rows without resume state never shift page height
                        val progressFraction = activeSpotlight.progress
                        LinearProgressIndicator(
                            progress = { progressFraction ?: 0f },
                            color = palette.accent,
                            trackColor = Color(0x28FFFFFF),
                            modifier = Modifier
                                .fillMaxWidth(0.45f)
                                .height(4.dp)
                                .alpha(if (progressFraction != null) 1f else 0f)
                                .clip(RoundedCornerShape(2.dp))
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
                                .tvChannelNode(channel, rowId = 10, colIndex = watchHistory.size)
                                .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                    onClearWatchHistory()
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            VectorIcon("TRASH", palette.danger, Modifier.size(12.dp))
                            Text("Clear All", color = palette.danger, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                ) {
                    LazyRow(
                        state = continueRowState,
                        modifier = Modifier.tvLazyFocusMemory(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(watchHistory, key = { _, item -> "lb_hist_${item.uri}" }) { histIdx, item ->
                            val frac = if (item.durationMs > 0L) {
                                (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            Column(
                                modifier = Modifier
                                    .width(hubMetrics.shelfCardWidth)
                                    .tvChannelNode(channel, rowId = 10, colIndex = histIdx)
                                    .tvGlassFocusable(
                                        palette = palette,
                                        cornerRadius = 14.dp,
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
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.format,
                                        color = Color.Black,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .background(palette.accent, RoundedCornerShape(5.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                    Text(
                                        text = "Resume ${formatTime(item.positionMs)}",
                                        color = palette.accent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = item.title,
                                    color = palette.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.heightIn(min = 34.dp)
                                )
                                LinearProgressIndicator(
                                    progress = { frac },
                                    color = palette.accent,
                                    trackColor = Color(0x28FFFFFF),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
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
                        modifier = Modifier.tvLazyFocusMemory(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(savedStreams, key = { _, stream -> "lb_saved_${stream.id}" }) { streamIdx, stream ->
                            val resumeMs = watchHistory.find { it.uri == stream.url }?.positionMs ?: 0L
                            val offlineRec = downloadManager.findOfflineRecord(stream.url)
                            val dlTask = activeDownloads[stream.url]
                            Column(
                                modifier = Modifier
                                    .width(hubMetrics.shelfCardWidth)
                                    .tvChannelNode(channel, rowId = 20, colIndex = streamIdx)
                                    .tvGlassFocusable(
                                        palette = palette,
                                        isSelected = offlineRec != null,
                                        cornerRadius = 14.dp,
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
                                                originPageUrl = stream.originPageUrl,
                                                telegramSourceUrl = stream.telegramSourceUrl
                                            )
                                        )
                                    }
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stream.format,
                                        color = Color.Black,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .background(palette.accent, RoundedCornerShape(5.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                    if (offlineRec != null) {
                                        Text(
                                            text = "OFFLINE",
                                            color = palette.accent,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    } else {
                                        Text(
                                            text = "Hold OK = Menu",
                                            color = palette.textMuted,
                                            fontSize = 9.sp
                                        )
                                    }
                                }
                                Text(
                                    text = stream.title,
                                    color = palette.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.heightIn(min = 34.dp)
                                )
                                if (dlTask != null && dlTask.errorMessage == null) {
                                    LinearProgressIndicator(
                                        progress = { dlTask.fraction.coerceIn(0f, 1f) },
                                        color = palette.accent,
                                        trackColor = Color(0x28FFFFFF),
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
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
                    actionModifier = if (!hasStoragePermission) Modifier.tvChannelNode(channel, rowId = 800, colIndex = 0) else Modifier,
                    onAction = if (!hasStoragePermission) onRequestStoragePermission else null
                )
            }
        } else {
            folderEntries.forEachIndexed { folderIdx, (folderName, list) ->
                val folderRowState = folderRowStates.getOrPut(folderName) { LazyListState() }
                val folderRowId = 100 + folderIdx
                item(key = "shelf_folder_$folderName") {
                    LeanbackShelfSection(
                        title = folderName,
                        countLabel = "${list.size} videos",
                        palette = palette
                    ) {
                        LazyRow(
                            state = folderRowState,
                            modifier = Modifier.tvLazyFocusMemory(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            itemsIndexed(list, key = { _, video -> "lb_local_${video.id}" }) { videoIdx, video ->
                                val savedResume = watchHistory.find { it.uri == video.uri }?.positionMs ?: 0L
                                VideoThumbnailCard(
                                    video = video,
                                    palette = palette,
                                    modifier = Modifier
                                        .width(hubMetrics.shelfCardWidth)
                                        .tvChannelNode(channel, rowId = folderRowId, colIndex = videoIdx),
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
                CinemaCommandBar(palette = palette, cornerRadius = 14.dp, verticalPadding = 8.dp) {
                    VectorIcon("STREAM", palette.accent, Modifier.size(16.dp))
                    TvGlassTextField(
                        value = customStreamUrl,
                        onValueChange = onCustomUrlChange,
                        placeholder = "Paste .m3u8, .mpd, .mkv or .mp4 stream URL...",
                        palette = palette,
                        fontSize = 13.sp,
                        cornerRadius = 9.dp,
                        horizontalPadding = 10.dp,
                        verticalPadding = 8.dp,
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
                        modifier = Modifier.weight(1f),
                        focusModifier = Modifier.tvChannelNode(channel, rowId = 900, colIndex = 0)
                    )
                    Row(
                        modifier = Modifier
                            .tvChannelNode(channel, rowId = 900, colIndex = 1)
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp) {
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
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VectorIcon("PLAY", palette.accent, Modifier.size(14.dp))
                        Text("Play", color = palette.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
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
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(9.dp)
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

