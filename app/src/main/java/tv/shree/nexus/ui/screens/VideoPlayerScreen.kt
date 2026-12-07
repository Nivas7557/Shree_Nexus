package tv.shree.nexus.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size as AndroidSize
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import androidx.media3.common.C
import androidx.media3.common.MediaItem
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.shree.nexus.model.ActiveMediaSession
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.WatchHistoryItem
import tv.shree.nexus.ui.components.NexusPalette
import tv.shree.nexus.ui.components.VectorIcon
import tv.shree.nexus.ui.components.VlcPlaybackOverlay
import tv.shree.nexus.ui.components.formatTime
import tv.shree.nexus.ui.components.tvGlassFocusable

// Represents a local video discovered via Android MediaStore
data class LocalVideoEntry(
    val id: Long,
    val title: String,
    val uri: String,
    val durationMs: Long,
    val formatTag: String
)

// In-memory LRU cache (max 24 bitmaps) to avoid regenerating video thumbnails on scroll
private object VideoThumbCache {
    val cache = LruCache<Long, Bitmap>(24)
}

// Build GPU ColorMatrix paint for real-time AI+ Quality Enhance (+13% contrast, +18% vibrance, +6 shadow lift)
private fun buildAiEnhancePaint(): Paint {
    val contrast = 1.13f
    val translate = ((-0.5f * contrast + 0.5f) * 255f) + 6f
    val contrastMatrix = ColorMatrix(
        floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )
    )
    val saturationMatrix = ColorMatrix().apply { setSaturation(1.18f) }
    contrastMatrix.postConcat(saturationMatrix)
    return Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(contrastMatrix)
    }
}

// Main Video Player screen: handles both unified ExoPlayer playback and the 4-section media library hub
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    activeSession: ActiveMediaSession?,
    isFullscreen: Boolean,
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
    savedStreams: List<SavedStream>,
    watchHistory: List<WatchHistoryItem>,
    settings: NexusSettingsState,
    palette: NexusPalette,
    onToggleAiEnhance: () -> Unit,
    onPlaySession: (ActiveMediaSession) -> Unit,
    onExitPlayback: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onDeleteSavedStream: (String) -> Unit,
    onProgressUpdate: (uri: String, title: String, format: String, headers: Map<String, String>, posMs: Long, durMs: Long) -> Unit
) {
    val context = LocalContext.current
    var activeSubSection by remember { mutableStateOf(VideoSubSection.LOCAL_VIDEOS) }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var customStreamUrl by remember { mutableStateOf("") }
    var folderVideos by remember { mutableStateOf<Map<String, List<LocalVideoEntry>>>(emptyMap()) }
    var isScanning by remember { mutableStateOf(true) }

    // Scan device & USB video files asynchronously on Dispatchers.IO grouped by folder name
    LaunchedEffect(hasStoragePermission) {
        isScanning = true
        val scanned = withContext(Dispatchers.IO) {
            val map = linkedMapOf<String, MutableList<LocalVideoEntry>>()
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME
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
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString()).toString()
                        val folder = cursor.getString(bucketCol)?.takeIf { it.isNotBlank() } ?: "Device Videos"
                        val displayName = cursor.getString(nameCol)?.takeIf { it.isNotBlank() } ?: "Video"
                        val ext = displayName.substringAfterLast('.', "MP4").uppercase().take(5)
                        val dur = cursor.getLong(durCol).coerceAtLeast(0L)
                        map.getOrPut(folder) { mutableListOf() }.add(
                            LocalVideoEntry(id, displayName, contentUri, dur, ext)
                        )
                    }
                }
            }
            map.toMap()
        }
        folderVideos = scanned
        isScanning = false
    }

    // 1. UNIFIED HARDWARE-ACCELERATED CINEMA PLAYBACK WITH REAL-TIME AI+ ENHANCE
    if (activeSession != null) {
        var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
        var speedIdx by remember { mutableIntStateOf(0) }
        var osdVisible by remember { mutableStateOf(true) }
        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)
        val aiEnhancePaint = remember { buildAiEnhancePaint() }

        // Build ExoPlayer with custom HTTP headers, decoder fallback, and smooth TV buffering
        val exoPlayer = remember(activeSession.uri) {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(15_000)

            val headers = activeSession.headers.toMutableMap()
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                headers["User-Agent"] = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36"
            }
            httpFactory.setDefaultRequestProperties(headers)

            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

            val renderersFactory = DefaultRenderersFactory(context).apply {
                setEnableDecoderFallback(true)
                setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            }

            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 50_000, 1_200, 2_200)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()

            ExoPlayer.Builder(context, renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .build()
                .apply {
                    videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                    setMediaItem(MediaItem.fromUri(Uri.parse(activeSession.uri)))
                    prepare()
                    if (activeSession.resumePositionMs > 3000L) {
                        seekTo(activeSession.resumePositionMs)
                    }
                    playWhenReady = true
                }
        }

        // Periodically checkpoint playback position every 5 seconds for Continue Watching resume
        LaunchedEffect(exoPlayer, activeSession.uri) {
            while (true) {
                delay(5000)
                val pos = exoPlayer.currentPosition
                val dur = exoPlayer.duration
                if (pos > 2000L && dur > 0L) {
                    onProgressUpdate(
                        activeSession.uri,
                        activeSession.title,
                        activeSession.format,
                        activeSession.headers,
                        pos,
                        dur
                    )
                }
            }
        }

        DisposableEffect(activeSession.uri) {
            onDispose {
                val pos = exoPlayer.currentPosition
                val dur = exoPlayer.duration
                if (pos > 2000L && dur > 0L) {
                    onProgressUpdate(
                        activeSession.uri,
                        activeSession.title,
                        activeSession.format,
                        activeSession.headers,
                        pos,
                        dur
                    )
                }
                exoPlayer.release()
            }
        }

        // AspectRatioFrameLayout + GPU TextureView (for real-time AI+ ColorMatrix enhance) + Clean Shadow SubtitleView
        var aspectFrameRef by remember { mutableStateOf<AspectRatioFrameLayout?>(null) }
        var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
        var subtitleViewRef by remember { mutableStateOf<SubtitleView?>(null) }

        DisposableEffect(exoPlayer, aspectFrameRef, subtitleViewRef) {
            val listener = object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                        aspectFrameRef?.setAspectRatio(ratio)
                    }
                }

                override fun onCues(cueGroup: CueGroup) {
                    subtitleViewRef?.setCues(cueGroup.cues)
                }
            }
            exoPlayer.addListener(listener)
            onDispose { exoPlayer.removeListener(listener) }
        }

        // Instant zero-stutter GPU AI+ Quality Enhance toggle (ON/OFF)
        LaunchedEffect(settings.aiEnhanceEnabled, textureViewRef) {
            textureViewRef?.setLayerType(
                View.LAYER_TYPE_HARDWARE,
                if (settings.aiEnhanceEnabled) aiEnhancePaint else null
            )
        }

        // Lift subtitles cleanly above bottom controls whenever OSD is visible
        LaunchedEffect(osdVisible, isFullscreen, subtitleViewRef) {
            val bottomFraction = if (isFullscreen && osdVisible) 0.27f else if (!isFullscreen) 0.25f else 0.08f
            subtitleViewRef?.setBottomPaddingFraction(bottomFraction)
        }

        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        keepScreenOn = true

                        val aspectFrame = AspectRatioFrameLayout(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                Gravity.CENTER
                            )
                            this.resizeMode = resizeMode
                        }

                        val texture = TextureView(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                            setLayerType(
                                View.LAYER_TYPE_HARDWARE,
                                if (settings.aiEnhanceEnabled) aiEnhancePaint else null
                            )
                        }
                        aspectFrame.addView(texture)
                        exoPlayer.setVideoTextureView(texture)

                        // Crisp Cinema Subtitles (transparent background + soft drop shadow — zero ugly black box!)
                        val subs = SubtitleView(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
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
                            setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.05f)
                            setBottomPaddingFraction(0.25f)
                        }

                        addView(aspectFrame)
                        addView(subs)

                        aspectFrameRef = aspectFrame
                        textureViewRef = texture
                        subtitleViewRef = subs
                    }
                },
                update = {
                    aspectFrameRef?.resizeMode = resizeMode
                }
            )

            VlcPlaybackOverlay(
                player = exoPlayer,
                title = activeSession.title,
                palette = palette,
                isFullscreen = isFullscreen,
                aiEnhanceEnabled = settings.aiEnhanceEnabled,
                aspectLabel = when (resizeMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                    else -> "Fit"
                },
                speedLabel = "${speeds[speedIdx]}x",
                onToggleAiEnhance = onToggleAiEnhance,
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
                onToggleFullscreen = onToggleFullscreen,
                onStopAndExit = {
                    exoPlayer.stop()
                    onExitPlayback()
                },
                onBackToLibrary = onExitPlayback,
                onOsdVisibilityChanged = { visible -> osdVisible = visible }
            )
        }
        return
    }

    // 2. VIDEO LIBRARY HUB — TRUE FLOATING ROLLING SUB-MENU (Zero Right-Side Resizing!)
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
                    Text(
                        text = if (activeSubSection == VideoSubSection.LOCAL_VIDEOS && selectedFolder != null) {
                            selectedFolder!!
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
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 210.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(folderVideos.keys.toList()) { folder ->
                                val list = folderVideos[folder].orEmpty()
                                val firstVideo = list.firstOrNull()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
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
                    } else {
                        val list = folderVideos[selectedFolder].orEmpty()
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 215.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(list, key = { it.id }) { video ->
                                val savedResume = watchHistory.find { it.uri == video.uri }?.positionMs ?: 0L
                                VideoThumbnailCard(
                                    video = video,
                                    palette = palette,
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

                VideoSubSection.SAVED_STREAMS -> {
                    if (savedStreams.isEmpty()) {
                        GlassEmptyState(
                            palette = palette,
                            title = "No Saved Streams Yet",
                            subtitle = "Browse in ShreeSurf — when StreamRadar rolls in from the right, tap 'Save' to pin streams here for 1-click cinema playback."
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(savedStreams, key = { it.id }) { stream ->
                                val resumeMs = watchHistory.find { it.uri == stream.url }?.positionMs ?: 0L
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvGlassFocusable(palette = palette, cornerRadius = 13.dp) {
                                            onPlaySession(
                                                ActiveMediaSession(
                                                    uri = stream.url,
                                                    title = stream.title,
                                                    format = stream.format,
                                                    headers = stream.headers,
                                                    resumePositionMs = resumeMs
                                                )
                                            )
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(palette.secondary.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VectorIcon("PLAY", palette.secondary, Modifier.size(16.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                                        }
                                        Text(
                                            text = stream.url,
                                            color = palette.textMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .tvGlassFocusable(palette = palette, cornerRadius = 8.dp, borderlessWhenIdle = true) {
                                                onDeleteSavedStream(stream.id)
                                            }
                                            .padding(8.dp)
                                    ) {
                                        VectorIcon("TRASH", palette.danger, Modifier.size(16.dp))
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
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(watchHistory, key = { it.uri }) { item ->
                                val progress = if (item.durationMs > 0L) {
                                    (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvGlassFocusable(palette = palette, cornerRadius = 13.dp) {
                                            onPlaySession(
                                                ActiveMediaSession(
                                                    uri = item.uri,
                                                    title = item.title,
                                                    format = item.format,
                                                    headers = item.headers,
                                                    resumePositionMs = item.positionMs
                                                )
                                            )
                                        }
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.title,
                                            color = palette.textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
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
                            BasicTextField(
                                value = customStreamUrl,
                                onValueChange = { customStreamUrl = it },
                                singleLine = true,
                                textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(palette.accent),
                                decorationBox = { inner ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0x40000000))
                                            .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 14.dp, vertical = 11.dp)
                                    ) {
                                        if (customStreamUrl.isEmpty()) {
                                            Text("Paste .m3u8, .mpd, or direct video link...", color = palette.textMuted, fontSize = 13.sp)
                                        }
                                        inner()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                modifier = Modifier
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
                    onSelect = {
                        activeSubSection = section
                        if (section == VideoSubSection.LOCAL_VIDEOS) selectedFolder = null
                    }
                )
            }
        }
    }
}

// Floating sub-menu icon that smoothly rolls out its label to the right on focus without resizing content
@Composable
private fun FloatingRollingSubIcon(
    section: VideoSubSection,
    isSelected: Boolean,
    count: Int,
    palette: NexusPalette,
    onSelect: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .then(if (isFocused) Modifier.shadow(12.dp, RoundedCornerShape(12.dp)) else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isFocused) palette.bgMid.copy(alpha = 0.96f) else Color.Transparent,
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

// Local video grid card that loads and caches thumbnail bitmaps asynchronously on Dispatchers.IO
@Composable
private fun VideoThumbnailCard(
    video: LocalVideoEntry,
    palette: NexusPalette,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(video.id) { mutableStateOf(VideoThumbCache.cache.get(video.id)) }

    LaunchedEffect(video.id) {
        if (thumb == null) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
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
                }.getOrNull()
            }
            if (loaded != null) {
                VideoThumbCache.cache.put(video.id, loaded)
                thumb = loaded
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tvGlassFocusable(palette = palette, cornerRadius = 14.dp, onClick = onClick)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(106.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.linearGradient(listOf(Color(0x28FFFFFF), Color(0x10000000)))),
            contentAlignment = Alignment.Center
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb!!.asImageBitmap(),
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                VectorIcon("VIDEO", palette.accent.copy(alpha = 0.7f), Modifier.size(32.dp))
            }

            Text(
                text = video.formatTag,
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(Color(0x99000000), RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )

            if (video.durationMs > 0L) {
                Text(
                    text = formatTime(video.durationMs),
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color(0xAA000000), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Text(
            text = video.title,
            color = palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun GlassEmptyState(
    palette: NexusPalette,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.glossyCardBrush(false, false))
            .border(0.75.dp, palette.glossyBorderBrush(false, false), RoundedCornerShape(16.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = palette.textSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier
                    .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = 10.dp, onClick = onAction)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VectorIcon("FOLDER", palette.accent, Modifier.size(16.dp))
                Text(actionLabel, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
